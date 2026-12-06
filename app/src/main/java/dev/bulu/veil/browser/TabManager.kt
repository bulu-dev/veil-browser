package dev.bulu.veil.browser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.bulu.veil.data.SessionSnapshot
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.WebResponse

/** What the tab layer needs from the app (dialogs, downloads, new windows...). */
interface TabHost {
    val engine: Engine
    fun promptDelegate(tab: Tab): GeckoSession.PromptDelegate
    fun permissionDelegate(tab: Tab): GeckoSession.PermissionDelegate
    fun onContextMenu(tab: Tab, element: GeckoSession.ContentDelegate.ContextElement)
    fun onDownload(tab: Tab, response: WebResponse)
    fun onFullScreen(tab: Tab, fullScreen: Boolean)
    /** Return true if Veil handled the uri itself (external app etc.) and Gecko must not load it. */
    fun onNonWebUri(tab: Tab, uri: String, userGesture: Boolean): Boolean
    fun onStateChanged()
    fun desktopDefault(): Boolean
}

class TabManager(private val host: TabHost) {
    val tabs = mutableStateListOf<Tab>()
    var selectedId by mutableStateOf<String?>(null)
        private set

    val selected: Tab? get() = tabs.firstOrNull { it.id == selectedId }

    /** Trackers blocked since Veil was unlocked (shown on the start page). */
    var blockedTotal by mutableStateOf(0)
        private set

    /** Called when the visible session changes, so the GeckoView can be re-attached. */
    var onSelectionChanged: (() -> Unit)? = null
    /** Called before a session is closed so the GeckoView can let go of it first. */
    var onBeforeSessionClose: ((GeckoSession) -> Unit)? = null

    private fun closeSession(t: Tab) {
        val s = t.session ?: return
        onBeforeSessionClose?.invoke(s)
        if (s.isOpen) { s.flushSessionState(); s.close() }
        t.session = null
    }

    /** Pauses all pages (used when Veil locks). */
    fun pauseAll() { tabs.forEach { t -> t.session?.takeIf { it.isOpen }?.setActive(false) } }

    fun resumeSelected() { selected?.session?.takeIf { it.isOpen }?.setActive(true) }

    fun restore(snap: SessionSnapshot) {
        closeAllSessions()
        tabs.clear()
        snap.tabs.forEach { tabs.add(Tab.fromSaved(it)) }
        selectedId = snap.selectedId?.takeIf { id -> tabs.any { it.id == id } } ?: tabs.lastOrNull()?.id
        selected?.let { ensureSession(it) }
        onSelectionChanged?.invoke()
    }

    fun snapshot(): SessionSnapshot {
        tabs.forEach { t -> t.session?.takeIf { it.isOpen }?.flushSessionState() }
        return SessionSnapshot(tabs.map { it.toSaved() }, selectedId)
    }

    fun addTab(url: String = "", parent: Tab? = null, select: Boolean = true, index: Int? = null): Tab {
        val tab = Tab(url = url, desktop = host.desktopDefault(), parentId = parent?.id)
        val at = index ?: parent?.let { p -> tabs.indexOf(p) + 1 + tabs.count { it.parentId == p.id } } ?: tabs.size
        tabs.add(at.coerceIn(0, tabs.size), tab)
        if (url.isNotBlank() && url != Tab.HOME) ensureSession(tab) // loads tab.url
        if (select) select(tab)
        host.onStateChanged()
        return tab
    }

    fun select(tab: Tab) {
        if (selectedId == tab.id) return
        selected?.session?.takeIf { it.isOpen }?.setActive(false)
        selectedId = tab.id
        tab.lastActive = System.currentTimeMillis()
        if (!tab.isHome || tab.session != null) ensureSession(tab).takeIf { it.isOpen }?.setActive(true)
        onSelectionChanged?.invoke() // re-attach first, so trimming never closes the displayed session
        trimSessions()
        host.onStateChanged()
    }

    fun close(tab: Tab) {
        val idx = tabs.indexOf(tab)
        if (idx < 0) return
        val wasSelected = tab.id == selectedId
        closeSession(tab)
        tabs.removeAt(idx)
        if (wasSelected) {
            val next = tabs.firstOrNull { it.id == tab.parentId } ?: tabs.getOrNull(idx) ?: tabs.getOrNull(idx - 1)
            selectedId = null
            if (next != null) select(next) else onSelectionChanged?.invoke()
        }
        host.onStateChanged()
    }

    fun closeAll() {
        closeAllSessions()
        tabs.clear()
        selectedId = null
        onSelectionChanged?.invoke()
        host.onStateChanged()
    }

    fun closeAllSessions() {
        tabs.forEach { closeSession(it) }
    }

    /** Navigate the tab; opens a session if the tab was on the start page. */
    fun load(tab: Tab, url: String) {
        tab.url = url
        val existing = tab.session
        if (existing != null && existing.isOpen) existing.loadUri(url)
        else { tab.savedState = null; ensureSession(tab) } // a fresh session loads tab.url itself
        if (tab.id == selectedId) onSelectionChanged?.invoke()
        host.onStateChanged()
    }

    fun goHome(tab: Tab) {
        closeSession(tab)
        tab.savedState = null
        tab.canGoBack = false
        tab.canGoForward = false
        tab.url = Tab.HOME
        tab.title = ""
        tab.loading = false
        tab.progress = 100
        onSelectionChanged?.invoke()
        host.onStateChanged()
    }

    fun setDesktop(tab: Tab, on: Boolean) {
        tab.desktop = on
        tab.session?.let { s ->
            s.settings.userAgentMode = if (on) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            s.settings.viewportMode = if (on) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            s.reload()
        }
        host.onStateChanged()
    }

    fun ensureSession(tab: Tab): GeckoSession {
        tab.session?.let { return it }
        val s = newSession(tab)
        s.open(host.engine.runtime)
        tab.crashed = false
        val state = tab.savedState?.let { runCatching { GeckoSession.SessionState.fromString(it) }.getOrNull() }
        if (state != null && state.size > 0) s.restoreState(state)
        else if (tab.url.isNotBlank() && tab.url != Tab.HOME) s.loadUri(tab.url)
        return s
    }

    /** Creates an unopened session with all delegates wired to the tab. */
    fun newSession(tab: Tab): GeckoSession {
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(false)
            .useTrackingProtection(true)
            .suspendMediaWhenInactive(true)
            .userAgentMode(if (tab.desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .viewportMode(if (tab.desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
            .build()
        val s = GeckoSession(settings)
        attach(tab, s)
        tab.session = s
        return s
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private fun selectWhenOpen(tab: Tab, s: GeckoSession, tries: Int) {
        main.postDelayed({
            if (tab.session !== s || tabs.none { it.id == tab.id }) return@postDelayed
            when {
                s.isOpen -> select(tab)
                tries < 40 -> selectWhenOpen(tab, s, tries + 1)
                else -> {
                    // Gecko did not take the session: open it ourselves and load the address.
                    s.open(host.engine.runtime)
                    if (tab.url.isNotBlank()) s.loadUri(tab.url)
                    select(tab)
                }
            }
        }, 25)
    }

    /** Keep only a few live sessions; the rest stay as saved state and reopen on demand. */
    private fun trimSessions(max: Int = 5) {
        val live = tabs.filter { it.session?.isOpen == true && it.id != selectedId }.sortedByDescending { it.lastActive }
        live.drop(max - 1).forEach { closeSession(it) }
    }

    private fun attach(tab: Tab, s: GeckoSession) {
        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                tab.loading = true; tab.progress = 5; tab.blocked = 0
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                tab.loading = false; tab.progress = 100
                host.onStateChanged()
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                tab.progress = progress
            }

            override fun onSecurityChange(session: GeckoSession, securityInfo: GeckoSession.ProgressDelegate.SecurityInformation) {
                tab.secure = securityInfo.isSecure
            }

            override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
                tab.savedState = sessionState.toString()
                host.onStateChanged()
            }
        }
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(session: GeckoSession, url: String?, perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                if (url != null && url != "about:blank") tab.url = url
                else if (url == "about:blank" && tab.url.isBlank()) tab.url = url
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { tab.canGoBack = canGoBack }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { tab.canGoForward = canGoForward }

            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> {
                val scheme = request.uri.substringBefore(':', "").lowercase()
                if (scheme in WEB_SCHEMES) return GeckoResult.allow()
                return if (host.onNonWebUri(tab, request.uri, request.hasUserGesture)) GeckoResult.deny() else GeckoResult.allow()
            }

            override fun onSubframeLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> {
                val scheme = request.uri.substringBefore(':', "").lowercase()
                return if (scheme in WEB_SCHEMES) GeckoResult.allow() else GeckoResult.deny()
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession> {
                val child = Tab(url = uri, desktop = tab.desktop, parentId = tab.id)
                val idx = tabs.indexOf(tab) + 1
                tabs.add(idx.coerceIn(0, tabs.size), child)
                val newSession = newSession(child)
                // Gecko opens the returned session itself; only show it once that has happened,
                // otherwise GeckoView would try to open it with a second (default) runtime.
                selectWhenOpen(child, newSession, 0)
                host.onStateChanged()
                return GeckoResult.fromValue(newSession)
            }

            override fun onLoadError(session: GeckoSession, uri: String?, error: org.mozilla.geckoview.WebRequestError): GeckoResult<String>? =
                GeckoResult.fromValue(ErrorPages.build(uri ?: "", error))
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) { tab.title = title ?: "" }
            override fun onCloseRequest(session: GeckoSession) { close(tab) }
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { host.onFullScreen(tab, fullScreen) }
            override fun onContextMenu(session: GeckoSession, screenX: Int, screenY: Int, element: GeckoSession.ContentDelegate.ContextElement) {
                host.onContextMenu(tab, element)
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) { host.onDownload(tab, response) }

            override fun onCrash(session: GeckoSession) {
                closeSession(tab); tab.crashed = true
                if (tab.id == selectedId) onSelectionChanged?.invoke()
            }

            override fun onKill(session: GeckoSession) {
                closeSession(tab); tab.crashed = true
                if (tab.id == selectedId) onSelectionChanged?.invoke()
            }
        }
        s.contentBlockingDelegate = object : ContentBlocking.Delegate {
            override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) { tab.blocked++; blockedTotal++ }
        }
        s.promptDelegate = host.promptDelegate(tab)
        s.permissionDelegate = host.permissionDelegate(tab)
        s.historyDelegate = object : GeckoSession.HistoryDelegate {
            // No global history is kept: report nothing as visited.
            override fun onVisited(session: GeckoSession, url: String, lastVisitedURL: String?, flags: Int): GeckoResult<Boolean> =
                GeckoResult.fromValue(false)
        }
    }

    companion object {
        val WEB_SCHEMES = setOf("http", "https", "about", "data", "blob", "file", "moz-extension", "resource", "view-source", "javascript")
    }
}
