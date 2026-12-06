package dev.bulu.veil

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.bulu.veil.browser.Engine
import dev.bulu.veil.browser.PermissionHandler
import dev.bulu.veil.browser.PromptHandler
import dev.bulu.veil.browser.Tab
import dev.bulu.veil.browser.TabHost
import dev.bulu.veil.browser.TabManager
import dev.bulu.veil.data.Bookmark
import dev.bulu.veil.data.DownloadItem
import dev.bulu.veil.data.ExternalApps
import dev.bulu.veil.data.SecureStore
import dev.bulu.veil.data.SettingsStore
import dev.bulu.veil.security.AppLock
import dev.bulu.veil.security.LockState
import dev.bulu.veil.ui.UiDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.InputStream

enum class Screen { BROWSER, TABS, BOOKMARKS, DOWNLOADS, SETTINGS }

class ActiveDownload(val id: String, val fileName: String, val total: Long) {
    var done by mutableStateOf(0L)
}

/**
 * App-wide state. Lives in the Application so tabs survive activity recreation (rotation, theme change).
 */
class Browser(val context: Context) : TabHost {
    val settings = SettingsStore(context)
    val lock = AppLock(context)
    override val engine = Engine(context)
    private val store = SecureStore(context)
    val tabs = TabManager(this)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())

    val bookmarks = mutableStateListOf<Bookmark>()
    val downloads = mutableStateListOf<DownloadItem>()
    val activeDownloads = mutableStateListOf<ActiveDownload>()
    val dialogs = mutableStateListOf<UiDialog>()
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 8)

    var screen by mutableStateOf(Screen.BROWSER)
    var fullScreenTab by mutableStateOf<Tab?>(null)
    var findOpen by mutableStateOf(false)

    /** Set by MainActivity: opens the system file picker. */
    var filePicker: ((mimeTypes: Array<String>, multiple: Boolean, result: (List<Uri>?) -> Unit) -> Unit)? = null
    /** Set by MainActivity: Android runtime permissions. */
    var permissionRequester: ((perms: Array<String>, result: (Boolean) -> Unit) -> Unit)? = null
    /** Set by MainActivity: needs an activity context (date pickers, external intents). */
    var activityProvider: (() -> android.app.Activity?)? = null

    private var dataLoaded = false
    private val pendingUrls = mutableListOf<String>()
    private val prompts = PromptHandler(this)
    private val permissions = PermissionHandler(this)

    private val downloadDir get() = File(context.filesDir, "downloads").apply { mkdirs() }


    fun systemDark(): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    // ---------------- Lock / data lifecycle ----------------

    private fun onUnlocked() {
        context.getSharedPreferences("veil_lock", Context.MODE_PRIVATE).edit()
            .putLong("last_used", System.currentTimeMillis()).apply()
        if (!engine.started) engine.start(settings.value, systemDark())
        val key = lock.dek ?: return
        if (!dataLoaded) {
            dataLoaded = true
            bookmarks.clear(); bookmarks.addAll(store.loadBookmarks(key))
            downloads.clear(); downloads.addAll(store.loadDownloads(key).filter { File(it.path).exists() })
            tabs.restore(store.loadSession(key))
            if (tabs.tabs.isEmpty()) tabs.addTab(settings.value.homepage)
        }
        pendingUrls.toList().forEach { openInNewTab(it) }
        pendingUrls.clear()
        tabs.resumeSelected()
    }

    private fun checkAutoWipe() {
        val days = settings.value.autoWipeDays
        if (days <= 0 || !lock.vault.isSetUp) return
        val last = context.getSharedPreferences("veil_lock", Context.MODE_PRIVATE).getLong("last_used", 0L)
        if (last > 0 && System.currentTimeMillis() - last > days * 86_400_000L) wipeEverything(restartSetup = true)
    }

    private val saveRunnable = Runnable { saveNow() }

    init {
        lock.onBeforeLock = {
            saveNow()
            dismissAllDialogs()
            tabs.pauseAll()
            fullScreenTab = null
            findOpen = false
        }
        lock.onUnlocked = { onUnlocked() }
        checkAutoWipe()
    }

    /** Answers every open web dialog with "cancel", so no page stays blocked behind the lock. */
    fun dismissAllDialogs() {
        val open = dialogs.toList()
        dialogs.clear()
        open.forEach { d ->
            if (d.closedByPage) return@forEach
            runCatching {
                when (d) {
                    is UiDialog.Message -> d.onDismiss()
                    is UiDialog.Input -> d.onDismiss()
                    is UiDialog.Auth -> d.onDismiss()
                    is UiDialog.Choice -> d.onDismiss()
                    is UiDialog.ContextMenu -> {}
                }
            }
        }
    }

    override fun onStateChanged() {
        main.removeCallbacks(saveRunnable)
        main.postDelayed(saveRunnable, 1500)
    }

    fun saveNow() {
        main.removeCallbacks(saveRunnable)
        val key = lock.dek ?: return
        if (!dataLoaded) return
        runCatching { store.saveSession(key, tabs.snapshot()) }
    }

    private fun saveBookmarks() { lock.dek?.let { k -> runCatching { store.saveBookmarks(k, bookmarks.toList()) }.onFailure { toast("Could not save bookmarks") } } }
    private fun saveDownloads() { lock.dek?.let { k -> runCatching { store.saveDownloads(k, downloads.toList()) } } }

    /** Deletes tabs, cookies, site data, bookmarks, downloads and the PIN. */
    fun wipeEverything(restartSetup: Boolean) {
        main.removeCallbacks(saveRunnable)
        dismissAllDialogs()
        tabs.closeAll()
        bookmarks.clear()
        downloads.clear()
        if (engine.started) {
            engine.runtime.storageController.clearData(StorageController.ClearFlags.ALL)
        } else {
            // Engine not running (e.g. erased from the lock screen): delete its profile files directly.
            File(context.filesDir, "mozilla").deleteRecursively()
        }
        File(context.filesDir, "pending_profile").deleteRecursively()
        downloadDir.deleteRecursively()
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        lock.vault.wipe()
        dataLoaded = false
        if (restartSetup) {
            settings.reset()
            lock.resetToSetup()
        }
    }

    /** "Fire" button: close tabs and clear cookies/site data, keep bookmarks and settings. */
    fun quickClear() {
        tabs.closeAll()
        if (engine.started) engine.runtime.storageController.clearData(StorageController.ClearFlags.ALL)
        tabs.addTab(settings.value.homepage)
        saveNow()
        toast("Tabs closed and site data deleted")
    }

    fun clearSiteData() {
        if (engine.started) engine.runtime.storageController.clearData(StorageController.ClearFlags.SITE_DATA or StorageController.ClearFlags.ALL_CACHES)
        toast("Cookies and site data deleted")
    }

    fun clearCache() {
        if (engine.started) engine.runtime.storageController.clearData(StorageController.ClearFlags.ALL_CACHES)
        toast("Cache cleared")
    }

    fun toast(msg: String) { messages.tryEmit(msg) }

    // ---------------- Navigation ----------------

    fun handleIntent(intent: Intent?) {
        intent ?: return
        val url: String? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { toUrl(it) }
            Intent.ACTION_WEB_SEARCH -> intent.getStringExtra("query")?.let { toUrl(it) }
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.let { toUrl(it) }
            else -> null
        }
        if (url.isNullOrBlank()) return
        if (lock.state.value == LockState.UNLOCKED && dataLoaded) openInNewTab(url) else pendingUrls.add(url)
    }

    fun openInNewTab(url: String, background: Boolean = false, parent: Tab? = null) {
        tabs.addTab(url, parent = parent, select = !background)
        if (!background) screen = Screen.BROWSER
        else toast("Opened in background tab")
    }

    fun newTab() {
        tabs.addTab(settings.value.homepage)
        screen = Screen.BROWSER
    }

    /** Turns text from the address bar into a URL (or a search). */
    fun toUrl(input: String): String {
        val t = input.trim()
        if (t.isEmpty()) return ""
        val lower = t.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("about:") ||
            lower.startsWith("data:") || lower.startsWith("view-source:")) return t
        if (!t.contains(' ') && (Regex("^[\\w.-]+\\.[a-z]{2,}(:\\d+)?(/.*)?$", RegexOption.IGNORE_CASE).matches(t) ||
                Regex("^(localhost|\\d{1,3}(\\.\\d{1,3}){3})(:\\d+)?(/.*)?$").matches(t))) return "https://$t"
        return settings.value.searchUrl(t)
    }

    fun go(input: String) {
        val url = toUrl(input)
        if (url.isBlank()) return
        val tab = tabs.selected ?: tabs.addTab()
        tabs.load(tab, url)
        screen = Screen.BROWSER
    }

    // ---------------- Bookmarks ----------------

    fun isBookmarked(url: String) = bookmarks.any { it.url == url }

    fun toggleBookmark(tab: Tab) {
        if (tab.isHome) return
        val existing = bookmarks.firstOrNull { it.url == tab.url }
        if (existing != null) {
            bookmarks.remove(existing); toast("Bookmark removed")
        } else {
            bookmarks.add(Bookmark(title = tab.title.ifBlank { tab.url }, url = tab.url)); toast("Bookmark added")
        }
        saveBookmarks()
    }

    fun updateBookmark(b: Bookmark) {
        val i = bookmarks.indexOfFirst { it.id == b.id }
        if (i >= 0) bookmarks[i] = b else bookmarks.add(b)
        saveBookmarks()
    }

    fun deleteBookmark(b: Bookmark) { bookmarks.removeAll { it.id == b.id }; saveBookmarks() }

    fun moveBookmark(from: Int, to: Int) {
        if (from !in bookmarks.indices || to !in bookmarks.indices) return
        val b = bookmarks.removeAt(from); bookmarks.add(to, b); saveBookmarks()
    }

    /** Adds bookmarks, skipping URLs that already exist. Returns the number added. */
    fun addBookmarks(list: List<Bookmark>): Int {
        val known = bookmarks.map { it.url }.toMutableSet()
        var n = 0
        // Fresh ids: imported bookmarks may carry ids that already exist here.
        list.forEach { if (known.add(it.url)) { bookmarks.add(it.copy(id = java.util.UUID.randomUUID().toString())); n++ } }
        saveBookmarks()
        return n
    }

    // ---------------- Downloads ----------------

    override fun onDownload(tab: Tab, response: WebResponse) {
        val cd = response.headers.entries.firstOrNull { it.key.equals("Content-Disposition", true) }?.value
        val type = response.headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value?.substringBefore(';')?.trim()
        val len = response.headers.entries.firstOrNull { it.key.equals("Content-Length", true) }?.value?.toLongOrNull() ?: -1L
        val name = URLUtil.guessFileName(response.uri, cd, type)
        val body = response.body
        if (body == null) { toast("Download failed"); return }
        dialogs.add(UiDialog.Message(
            title = "Download file?",
            text = name + (if (len > 0) "  (${formatSize(len)})" else ""),
            confirm = "Download",
            dismiss = "Cancel",
            onConfirm = { saveStream(name, type, len, response.uri, body) },
            onDismiss = { runCatching { body.close() } },
        ))
    }

    private fun uniqueFile(name: String): File {
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "download" }
        var f = File(downloadDir, safe)
        var i = 1
        val base = safe.substringBeforeLast('.', safe)
        val ext = safe.substringAfterLast('.', "").let { if (it.isNotEmpty() && it != safe) ".$it" else "" }
        while (f.exists()) { f = File(downloadDir, "$base ($i)$ext"); i++ }
        return f
    }

    private fun saveStream(name: String, mime: String?, len: Long, source: String, input: InputStream) {
        val file = uniqueFile(name)
        val active = ActiveDownload(file.name + System.nanoTime(), file.name, len)
        activeDownloads.add(active)
        toast("Downloading ${file.name}")
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    input.use { inp ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var total = 0L
                            var lastUi = 0L
                            while (true) {
                                val r = inp.read(buf)
                                if (r < 0) break
                                out.write(buf, 0, r)
                                total += r
                                if (total - lastUi > 256 * 1024) {
                                    lastUi = total
                                    val t = total
                                    main.post { active.done = t }
                                }
                            }
                        }
                    }
                }.isSuccess
            }
            activeDownloads.remove(active)
            if (ok) {
                val m = mime?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                    ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
                downloads.add(0, DownloadItem(fileName = file.name, path = file.absolutePath, mime = m, size = file.length(), sourceUrl = source))
                saveDownloads()
                toast("Downloaded ${file.name}")
            } else {
                file.delete()
                toast("Download failed: ${file.name}")
            }
        }
    }

    /** Downloads a URL with the page's cookies (images from the context menu, links). */
    fun downloadUrl(url: String) {
        if (url.startsWith("data:")) {
            runCatching {
                val meta = url.substringAfter("data:").substringBefore(',')
                val payload = url.substringAfter(',')
                val mime = meta.substringBefore(';').ifBlank { "application/octet-stream" }
                val bytes = if (meta.contains("base64")) Base64.decode(payload, Base64.DEFAULT) else Uri.decode(payload).toByteArray()
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
                saveStream("image.$ext", mime, bytes.size.toLong(), "data:", bytes.inputStream())
            }.onFailure { toast("Download failed") }
            return
        }
        if (!engine.started) return
        GeckoWebExecutor(engine.runtime).fetch(WebRequest.Builder(url).build()).accept({ resp ->
            val body = resp?.body
            if (resp == null || body == null || resp.statusCode >= 400) { toast("Download failed"); return@accept }
            val cd = resp.headers.entries.firstOrNull { it.key.equals("Content-Disposition", true) }?.value
            val type = resp.headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value?.substringBefore(';')?.trim()
            val len = resp.headers.entries.firstOrNull { it.key.equals("Content-Length", true) }?.value?.toLongOrNull() ?: -1L
            saveStream(URLUtil.guessFileName(url, cd, type), type, len, url, body)
        }, { toast("Download failed") })
    }

    fun deleteDownload(d: DownloadItem) {
        File(d.path).delete()
        downloads.removeAll { it.id == d.id }
        saveDownloads()
    }

    fun forgetMissingDownloads() {
        downloads.removeAll { !File(it.path).exists() }
        saveDownloads()
    }

    fun savePageAsPdf(tab: Tab) {
        val s = tab.session ?: return
        val name = (tab.title.ifBlank { "page" }.take(60)) + ".pdf"
        s.saveAsPdf().accept({ stream ->
            if (stream != null) saveStream(name, "application/pdf", -1, tab.url, stream) else toast("Could not save PDF")
        }, { toast("Could not save PDF") })
    }

    // ---------------- TabHost ----------------

    override fun promptDelegate(tab: Tab): GeckoSession.PromptDelegate = prompts.forTab(tab)
    override fun permissionDelegate(tab: Tab): GeckoSession.PermissionDelegate = permissions.forTab(tab)
    override fun desktopDefault() = settings.value.desktopDefault

    override fun onContextMenu(tab: Tab, element: GeckoSession.ContentDelegate.ContextElement) {
        val link = element.linkUri
        val src = element.srcUri
        if (link.isNullOrBlank() && src.isNullOrBlank()) return
        dialogs.add(UiDialog.ContextMenu(tab, link, src, element.type, element.title ?: element.altText ?: element.linkText))
    }

    override fun onFullScreen(tab: Tab, fullScreen: Boolean) {
        fullScreenTab = if (fullScreen) tab else null
    }

    fun exitFullScreen() {
        fullScreenTab?.session?.exitFullScreen()
        fullScreenTab = null
    }

    override fun onNonWebUri(tab: Tab, uri: String, userGesture: Boolean): Boolean {
        if (settings.value.externalApps == ExternalApps.NEVER) {
            if (userGesture) toast("Opening other apps is turned off")
            return true
        }
        if (!userGesture) return true // never let a page jump into another app on its own
        val intent = runCatching {
            if (uri.startsWith("intent:")) Intent.parseUri(uri, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        }.getOrNull() ?: return true
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        intent.component = null
        intent.selector = null
        val fallback = intent.getStringExtra("browser_fallback_url")
        val canHandle = intent.resolveActivity(context.packageManager) != null
        if (!canHandle) {
            if (!fallback.isNullOrBlank() && (fallback.startsWith("https://") || fallback.startsWith("http://"))) {
                main.post { tabs.load(tab, fallback) }
            } else {
                toast("No app found to open this link")
            }
            return true
        }
        val scheme = uri.substringBefore(':')
        dialogs.add(UiDialog.Message(
            title = "Open in another app?",
            text = "This page wants to open a \"$scheme\" link outside Veil. The other app is not private.",
            confirm = "Open", dismiss = "Cancel",
            onConfirm = {
                lock.suppressLockFor()
                runCatching { activityProvider?.invoke()?.startActivity(intent) }
                    .onFailure { toast("Could not open app") }
            },
        ))
        return true
    }

    companion object {
        fun formatSize(b: Long): String = when {
            b < 1024 -> "$b B"
            b < 1024 * 1024 -> "%.1f KB".format(b / 1024.0)
            b < 1024L * 1024 * 1024 -> "%.1f MB".format(b / 1048576.0)
            else -> "%.2f GB".format(b / 1073741824.0)
        }
    }
}
