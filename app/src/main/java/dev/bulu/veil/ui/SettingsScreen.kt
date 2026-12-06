package dev.bulu.veil.ui

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.bulu.veil.BuildConfig
import dev.bulu.veil.MainActivity
import dev.bulu.veil.Screen
import dev.bulu.veil.data.AUTO_WIPE_DAYS
import dev.bulu.veil.data.Backup
import dev.bulu.veil.data.BackupContent
import dev.bulu.veil.data.CookiePolicy
import dev.bulu.veil.data.DOH_PROVIDERS
import dev.bulu.veil.data.ExternalApps
import dev.bulu.veil.data.LOCK_DELAYS
import dev.bulu.veil.data.SEARCH_ENGINES
import dev.bulu.veil.data.SavedTab
import dev.bulu.veil.data.Settings
import dev.bulu.veil.data.ThemeMode
import dev.bulu.veil.data.TrackingLevel
import dev.bulu.veil.data.WIPE_AFTER
import dev.bulu.veil.data.WebTheme
import dev.bulu.veil.update.UpdateInfo
import dev.bulu.veil.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID


@Composable
fun SettingsScreen(activity: MainActivity) {
    val b = activity.browser
    val s by b.settings.flow.collectAsState()
    val adBlock by b.engine.adBlock.collectAsState()
    val scope = rememberCoroutineScope()
    fun set(block: (Settings) -> Settings) = b.settings.update(block)

    var input by remember { mutableStateOf<UiDialog.Input?>(null) }
    var changePin by remember { mutableStateOf(false) }
    var exportDialog by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<ByteArray?>(null) }
    var importBytes by remember { mutableStateOf<ByteArray?>(null) }
    var importResult by remember { mutableStateOf<BackupContent?>(null) }
    var confirmWipe by remember { mutableStateOf(false) }
    var permissions by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    var checking by remember { mutableStateOf(false) }

    val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val data = pendingExport; pendingExport = null
        if (uri != null && data != null) runCatching {
            activity.contentResolver.openOutputStream(uri)?.use { it.write(data) }
        }.onSuccess { b.toast("Backup saved") }.onFailure { b.toast("Could not save backup") }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { activity.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
            .getOrNull()?.let { importBytes = it } ?: run { if (uri != null) b.toast("Could not read file") }
    }
    val saveHtml = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri != null) runCatching {
            activity.contentResolver.openOutputStream(uri)?.use { it.write(Backup.bookmarksToHtml(b.bookmarks.toList()).toByteArray()) }
        }.onSuccess { b.toast("Bookmarks exported") }.onFailure { b.toast("Export failed") }
    }
    val openHtml = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val html = runCatching { activity.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } }.getOrNull()
            val list = html?.let { Backup.bookmarksFromHtml(it) } ?: emptyList()
            if (list.isEmpty()) b.toast("No bookmarks found in this file")
            else b.toast("${b.addBookmarks(list)} bookmarks imported")
        }
    }

    PanelScaffold(activity, "Settings") { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            // ---------------- Appearance
            item { Section("Appearance") }
            item {
                ChoiceRow("App theme", s.theme, listOf(ThemeMode.SYSTEM to "Follow system", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark")) { p -> set { it.copy(theme = p) } }
            }
            if (Build.VERSION.SDK_INT >= 31) item {
                SwitchRow("Colors from wallpaper", "Material You colors instead of Veil's violet", s.dynamicColor) { v -> set { it.copy(dynamicColor = v) } }
            }
            item {
                ChoiceRow("Website appearance", s.webTheme, listOf(WebTheme.FOLLOW_APP to "Same as app", WebTheme.LIGHT to "Light", WebTheme.DARK to "Dark"),
                    sub = "Sites that offer a dark design use it. Sites without one stay as they are.") { p -> set { it.copy(webTheme = p) } }
            }
            item { SwitchRow("Address bar at the bottom", "Easier to reach with one hand", s.toolbarBottom) { v -> set { it.copy(toolbarBottom = v) } } }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Text size: ${s.textScale} %")
                    Slider(value = s.textScale.toFloat(), onValueChange = { v -> set { it.copy(textScale = (v / 10).toInt() * 10) } },
                        valueRange = 50f..200f, steps = 14)
                }
            }
            item { SwitchRow("Always allow zoom", "Pinch to zoom even when a site forbids it", s.forceZoom) { v -> set { it.copy(forceZoom = v) } } }

            // ---------------- Search & start
            item { Section("Search & start") }
            item {
                ChoiceRow("Search engine", s.searchEngine, SEARCH_ENGINES.map { it.id to it.name }) { id ->
                        set { it.copy(searchEngine = id) }
                        if (id == "custom") input = UiDialog.Input("Custom search", "Address with %s where the search words go, e.g. https://example.com/search?q=%s",
                            s.customSearch, onConfirm = { v -> set { it.copy(customSearch = v.trim()) } })
                }
            }
            item {
                ClickRow("Start page", s.homepage.ifBlank { "Veil start page with bookmarks" }) {
                    input = UiDialog.Input("Start page", "Leave empty for Veil's start page, or enter an address.", s.homepage,
                        onConfirm = { v -> set { it.copy(homepage = if (v.isBlank()) "" else b.toUrl(v)) } })
                }
            }

            // ---------------- Lock & security
            item { Section("Lock & security") }
            item { ClickRow("Change PIN", "") { changePin = true } }
            item {
                val available = activity.biometricAvailable()
                SwitchRow("Unlock with fingerprint", if (available) "The PIN always works as a backup" else "No fingerprint set up on this device",
                    s.biometric && b.lock.vault.hasBiometric, enabled = available) { v ->
                    if (v) activity.biometricEnroll { ok -> if (!ok) b.toast("Fingerprint unlock was not turned on") }
                    else { b.lock.vault.disableBio(); set { it.copy(biometric = false) } }
                }
            }
            item { ChoiceRow("Lock when leaving Veil", s.lockDelay, LOCK_DELAYS) { p -> set { it.copy(lockDelay = p) } } }
            item { SwitchRow("Lock when the screen turns off", null, s.lockOnScreenOff) { v -> set { it.copy(lockOnScreenOff = v) } } }
            item {
                ChoiceRow("Erase after wrong PINs", s.wipeAfter, WIPE_AFTER,
                    sub = "After 5 wrong PINs Veil always waits longer between tries.") { p -> set { it.copy(wipeAfter = p) } }
            }
            item { ChoiceRow("Erase if not used", s.autoWipeDays, AUTO_WIPE_DAYS, sub = "Deletes everything when Veil was not unlocked for this long") { p -> set { it.copy(autoWipeDays = p) } } }
            item { SwitchRow("Block screenshots", "Also hides Veil's content in the recent apps view", s.hideFromScreenshots) { v -> set { it.copy(hideFromScreenshots = v) } } }
            item { SwitchRow("Incognito keyboard", "Asks your keyboard not to learn what you type in Veil", s.incognitoKeyboard) { v -> set { it.copy(incognitoKeyboard = v) } } }

            // ---------------- Privacy
            item { Section("Privacy & blocking") }
            item {
                SwitchRow("Block ads (uBlock Origin)",
                    if (adBlock.installed) "uBlock Origin ${adBlock.version}" else "Installing…", s.adBlock, enabled = adBlock.installed) { v ->
                    set { it.copy(adBlock = v) }
                }
            }
            if (adBlock.installed && adBlock.optionsUrl != null) item {
                ClickRow("Ad blocker filter lists", "Choose extra lists, e.g. cookie banners or regional ads") {
                    b.openInNewTab(adBlock.optionsUrl!!)
                }
            }
            item {
                ChoiceRow("Tracking protection", s.tracking, listOf(TrackingLevel.STANDARD to "Standard", TrackingLevel.STRICT to "Strict (recommended)"),
                    sub = "Strict blocks more trackers; rarely a site may not work") { p -> set { it.copy(tracking = p) } }
            }
            item {
                ChoiceRow("Cookies", s.cookies, listOf(
                    CookiePolicy.BLOCK_CROSS_SITE to "Isolate cross-site cookies (recommended)",
                    CookiePolicy.BLOCK_THIRD_PARTY to "Block all third-party cookies",
                    CookiePolicy.BLOCK_ALL to "Block all cookies (logins will not work)",
                    CookiePolicy.ALLOW_ALL to "Allow all cookies",
                )) { p -> set { it.copy(cookies = p) } }
            }
            item { SwitchRow("HTTPS-only mode", "Only connect to sites over encrypted connections", s.httpsOnly) { v -> set { it.copy(httpsOnly = v) } } }
            item {
                ChoiceRow("Secure DNS", s.doh, DOH_PROVIDERS.map { it.id to it.name }, sub = "Hides which sites you visit from your network provider") { id ->
                        set { it.copy(doh = id) }
                        if (id == "custom") input = UiDialog.Input("Custom DNS-over-HTTPS", "Server address, e.g. https://dns.example.com/dns-query",
                            s.customDoh, onConfirm = { v -> set { it.copy(customDoh = v.trim()) } })
                }
            }
            item { SwitchRow("Tell sites not to sell my data", "Sends the Global Privacy Control signal", s.gpc) { v -> set { it.copy(gpc = v) } } }
            item { SwitchRow("Fingerprinting protection", "Makes your device harder to recognize", s.fingerprinting) { v -> set { it.copy(fingerprinting = v) } } }
            item { SwitchRow("Remove tracking from links", "Strips tracking parameters such as utm_ and fbclid", s.stripTrackingParams) { v -> set { it.copy(stripTrackingParams = v) } } }
            item {
                SwitchRow("Warn about dangerous sites", "Uses Google Safe Browsing lists (checked with partial hashes)", s.safeBrowsing) { v -> set { it.copy(safeBrowsing = v) } }
            }
            item { ClickRow("Site permissions", "Location, camera, microphone and more") { permissions = true } }

            // ---------------- Content
            item { Section("Content") }
            item { SwitchRow("JavaScript", "Many sites do not work without it", s.javascript) { v -> set { it.copy(javascript = v) } } }
            item { SwitchRow("Block autoplay with sound", null, s.blockAutoplay) { v -> set { it.copy(blockAutoplay = v) } } }
            item { SwitchRow("Block pop-ups", null, s.blockPopups) { v -> set { it.copy(blockPopups = v) } } }
            item {
                ChoiceRow("Links to other apps", s.externalApps, listOf(ExternalApps.ASK to "Ask every time", ExternalApps.NEVER to "Never open other apps")) { p ->
                    set { it.copy(externalApps = p) }
                }
            }
            item { SwitchRow("Desktop sites by default", "New tabs request the desktop version", s.desktopDefault) { v -> set { it.copy(desktopDefault = v) } } }

            // ---------------- Data
            item { Section("Data") }
            item { ClickRow("Export / move to another phone", "Encrypted file with tabs, logins, bookmarks and settings") { exportDialog = true } }
            item { ClickRow("Import", "From a Veil export file (e.g. from your old phone)") { b.lock.suppressLockFor(); openBackup.launch(arrayOf("*/*")) } }
            item { ClickRow("Export bookmarks as HTML", "Readable by Chrome, Brave, Firefox, Edge") { b.lock.suppressLockFor(); saveHtml.launch("veil-bookmarks-$day.html") } }
            item { ClickRow("Import bookmarks from HTML", "From another browser's bookmark export") { b.lock.suppressLockFor(); openHtml.launch(arrayOf("text/html", "*/*")) } }
            item {
                ClickRow("Delete cookies & site data", "Signs you out of all sites; tabs stay open") {
                    b.dialogs.add(UiDialog.Message("Delete cookies & site data?", "You will be signed out of all sites.", "Delete", "Cancel", onConfirm = { b.clearSiteData() }))
                }
            }
            item { ClickRow("Clear cache", "Frees space; logins stay") { b.clearCache() } }
            item { ClickRow("Erase everything", "Tabs, logins, bookmarks, downloads, PIN", danger = true) { confirmWipe = true } }

            // ---------------- About
            item { Section("Updates & about") }
            item { SwitchRow("Check for updates", "Asks GitHub once a day if a new version exists", s.checkUpdates) { v -> set { it.copy(checkUpdates = v) } } }
            item {
                ClickRow("Check now", if (checking) "Checking…" else "Installed: Veil ${BuildConfig.VERSION_NAME}") {
                    if (checking) return@ClickRow
                    checking = true
                    scope.launch {
                        val info = Updater.check()
                        checking = false
                        when {
                            info == null -> b.toast("Could not reach GitHub")
                            Updater.isNewer(info.version, BuildConfig.VERSION_NAME) -> update = info
                            else -> b.toast("Veil is up to date")
                        }
                    }
                }
            }
            item {
                ClickRow("Browser engine", "GeckoView ${org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION} (Firefox)") {}
            }
            item {
                ClickRow("Source code", "github.com/bulu-dev/veil-browser") {
                    b.openInNewTab("https://github.com/bulu-dev/veil-browser")
                }
            }
            item {
                Text(
                    "What Veil protects: your open tabs, bookmarks and download list are encrypted with a key that only " +
                        "your PIN or fingerprint unlocks. Cookies and logins live inside the browser engine in Veil's private app storage, " +
                        "which Android encrypts and no other app can read. Downloaded files stay in that private storage too. " +
                        "Veil keeps no history and sends no analytics.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }

    // ---------------- dialogs
    input?.let { d ->
        var text by remember(d) { mutableStateOf(d.initial) }
        AlertDialog(
            onDismissRequest = { input = null },
            title = { Text(d.title) },
            text = { Column { Text(d.message, Modifier.padding(bottom = 8.dp)); OutlinedTextField(text, { text = it }, singleLine = true) } },
            confirmButton = { TextButton(onClick = { input = null; d.onConfirm(text) }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { input = null }) { Text("Cancel") } },
        )
    }
    if (changePin) ChangePinDialog(activity) { changePin = false }
    if (exportDialog) ExportDialog(activity, onClose = { exportDialog = false }) { bytes ->
        exportDialog = false
        pendingExport = bytes
        b.lock.suppressLockFor()
        saveBackup.launch("veil-backup-$day.veil")
    }
    importBytes?.let { bytes -> ImportPasswordDialog(activity, bytes, onClose = { importBytes = null }) { importBytes = null; importResult = it } }
    importResult?.let { c -> ImportApplyDialog(activity, c) { importResult = null } }
    if (permissions) PermissionsDialog(activity) { permissions = false }
    update?.let { UpdateDialog(activity, it) { update = null } }
    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Erase everything?") },
            text = { Text("All tabs, logins, cookies, bookmarks, downloads and your PIN are deleted. This cannot be undone. Export a backup first if you want to keep bookmarks.") },
            confirmButton = { TextButton(onClick = { confirmWipe = false; b.screen = Screen.BROWSER; b.wipeEverything(true) }) { Text("Erase everything", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun <T> ChoiceRow(title: String, current: T, options: List<Pair<T, String>>, sub: String? = null, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = options.firstOrNull { it.first == current }?.second ?: current.toString()
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(if (sub != null) label + "\n" + sub else label) },
        modifier = Modifier.clickable { open = true },
    )
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(options) { (v, l) ->
                        Row(Modifier.fillMaxWidth().clickable { open = false; onPick(v) }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(v == current, null)
                            Text(l, Modifier.padding(start = 8.dp))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Section(title: String) {
    Column {
        HorizontalDivider(Modifier.padding(top = 8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
    }
}

@Composable
private fun SwitchRow(title: String, sub: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = sub?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = if (enabled) onChange else null, enabled = enabled) },
        modifier = Modifier.clickable(enabled = enabled) { onChange(!checked) },
    )
}

@Composable
private fun ClickRow(title: String, sub: String, danger: Boolean = false, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) },
        supportingContent = if (sub.isNotBlank()) ({ Text(sub) }) else null,
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
private fun PinField(value: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value, { v -> onChange(v.filter { it.isDigit() }.take(PIN_MAX)) }, label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
    )
}

@Composable
fun ChangePinDialog(activity: MainActivity, onClose: () -> Unit) {
    val b = activity.browser
    val scope = rememberCoroutineScope()
    var old by remember { mutableStateOf("") }
    var new1 by remember { mutableStateOf("") }
    var new2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Change PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PinField(old, "Current PIN") { old = it }
                PinField(new1, "New PIN ($PIN_MIN–$PIN_MAX digits)") { new1 = it }
                PinField(new2, "Repeat new PIN") { new2 = it }
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && old.length >= PIN_MIN_UNLOCK && new1.length >= PIN_MIN && new2.isNotEmpty(), onClick = {
                if (new1 != new2) { error = "New PINs do not match"; return@TextButton }
                if (isWeakPin(new1)) { error = "This PIN is too easy to guess"; return@TextButton }
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.Default) { runCatching { b.lock.vault.unlockWithPin(old) != null }.getOrDefault(false) }
                    val dek = b.lock.dek?.copyOf()
                    if (!ok || dek == null) { error = "Current PIN is wrong"; busy = false; return@launch }
                    withContext(Dispatchers.Default) { b.lock.vault.changePin(new1, dek) }
                    dek.fill(0)
                    busy = false
                    b.toast("PIN changed")
                    onClose()
                }
            }) { Text(if (busy) "Please wait…" else "Change") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
private fun ExportDialog(activity: MainActivity, onClose: () -> Unit, onReady: (ByteArray) -> Unit) {
    val b = activity.browser
    val scope = rememberCoroutineScope()
    var pw1 by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var withTabs by remember { mutableStateOf(true) }
    var withBookmarks by remember { mutableStateOf(true) }
    var withSettings by remember { mutableStateOf(true) }
    var withLogins by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    val profileFiles = remember { dev.bulu.veil.data.ProfileTransfer.collect(activity) }
    val profileSize = remember { dev.bulu.veil.data.ProfileTransfer.size(profileFiles) }
    val tooBig = profileSize > dev.bulu.veil.data.ProfileTransfer.MAX_BYTES
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Export / move to another phone") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Everything is encrypted on this phone with a password you choose now and only decrypted on the " +
                    "phone where you import it. Send the file any way you like (cable, cloud, messenger) and tell the password separately.",
                    style = MaterialTheme.typography.bodySmall)
                CheckRow("Open tabs (${b.tabs.tabs.size})", withTabs) { withTabs = it }
                CheckRow("Bookmarks (${b.bookmarks.size})", withBookmarks) { withBookmarks = it }
                CheckRow("Settings", withSettings) { withSettings = it }
                if (profileFiles.isNotEmpty()) {
                    CheckRow(if (tooBig) "Logins & site data (too large: ${dev.bulu.veil.Browser.formatSize(profileSize)})"
                        else "Logins & site data (${dev.bulu.veil.Browser.formatSize(profileSize)})", withLogins && !tooBig) { if (!tooBig) withLogins = it }
                    if (withLogins && !tooBig) Text("Keeps you signed in on the new phone. Some sites (e.g. banks) may still ask you to sign in again.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedTextField(pw1, { pw1 = it }, label = { Text("Password (min. 10 characters)") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                OutlinedTextField(pw2, { pw2 = it }, label = { Text("Repeat password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = pw2.isNotEmpty() && pw1 != pw2)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && pw1.length >= 10 && pw1 == pw2 && (withTabs || withBookmarks || withSettings || withLogins), onClick = {
                busy = true
                val content = BackupContent(
                    if (withSettings) b.settings.value else null,
                    if (withBookmarks) b.bookmarks.toList() else emptyList(),
                    if (withTabs) b.tabs.snapshot().tabs.filter { !it.url.isBlank() && it.url != dev.bulu.veil.browser.Tab.HOME } else emptyList(),
                )
                scope.launch {
                    b.saveNow()
                    val files = if (withLogins && !tooBig) profileFiles else emptyMap()
                    val bytes = withContext(Dispatchers.Default) { Backup.export(pw1, content, files) }
                    busy = false
                    onReady(bytes)
                }
            }) { Text(if (busy) "Encrypting…" else "Save file") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange); Text(label)
    }
}

@Composable
private fun ImportPasswordDialog(activity: MainActivity, bytes: ByteArray, onClose: () -> Unit, onOk: (BackupContent) -> Unit) {
    val scope = rememberCoroutineScope()
    var pw by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("Import backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(pw, { pw = it; error = "" }, label = { Text("Backup password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy && pw.isNotEmpty(), onClick = {
                busy = true
                scope.launch {
                    val r = withContext(Dispatchers.Default) { Backup.import(pw, bytes) }
                    busy = false
                    when (r) {
                        is Backup.Result.Ok -> onOk(r.content)
                        Backup.Result.WrongPassword -> error = "Wrong password"
                        Backup.Result.NotABackup -> error = "This is not a Veil backup file"
                    }
                }
            }) { Text(if (busy) "Decrypting…" else "Next") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
private fun ImportApplyDialog(activity: MainActivity, c: BackupContent, onClose: () -> Unit) {
    val b = activity.browser
    val onlyStartPages = b.tabs.tabs.all { it.isHome }
    var tabs by remember { mutableStateOf(c.tabs.isNotEmpty()) }
    var replaceTabs by remember { mutableStateOf(onlyStartPages) }
    var bookmarks by remember { mutableStateOf(c.bookmarks.isNotEmpty()) }
    var settings by remember { mutableStateOf(c.settings != null) }
    var logins by remember { mutableStateOf(c.profile.isNotEmpty()) }
    var restartNeeded by remember { mutableStateOf(false) }
    if (restartNeeded) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Restart to finish") },
            text = { Text("Logins and site data are applied when Veil starts. Veil restarts now; unlock it again with your PIN.") },
            confirmButton = { TextButton(onClick = { activity.restartApp() }) { Text("Restart") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("What should be restored?") },
        text = {
            Column {
                if (c.tabs.isNotEmpty()) {
                    CheckRow("${c.tabs.size} tabs", tabs) { tabs = it }
                    if (tabs) CheckRow("Close my current tabs first", replaceTabs) { replaceTabs = it }
                }
                if (c.bookmarks.isNotEmpty()) CheckRow("${c.bookmarks.size} bookmarks (duplicates skipped)", bookmarks) { bookmarks = it }
                if (c.settings != null) CheckRow("Settings", settings) { settings = it }
                if (c.profile.isNotEmpty()) {
                    CheckRow("Logins & site data", logins) { logins = it }
                    if (logins) Text("Replaces the logins and cookies on this phone. Veil restarts afterwards.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (c.tabs.isEmpty() && c.bookmarks.isEmpty() && c.settings == null && c.profile.isEmpty()) Text("The backup is empty.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val msg = mutableListOf<String>()
                if (bookmarks) msg.add("${b.addBookmarks(c.bookmarks)} bookmarks")
                if (settings && c.settings != null) {
                    // Fingerprint keys never leave a device; keep this phone's fingerprint state.
                    val cur = b.settings.value
                    b.settings.replace(c.settings.copy(biometric = cur.biometric && b.lock.vault.hasBiometric))
                    msg.add("settings")
                }
                if (tabs) {
                    if (replaceTabs) b.tabs.closeAll()
                    c.tabs.forEach { t ->
                        b.tabs.tabs.add(dev.bulu.veil.browser.Tab.fromSaved(SavedTab(UUID.randomUUID().toString(), t.url, t.title, t.state, t.desktop, null)))
                    }
                    if (b.tabs.selected == null) b.tabs.tabs.lastOrNull()?.let { b.tabs.select(it) }
                    msg.add("${c.tabs.size} tabs")
                }
                b.saveNow()
                if (logins && c.profile.isNotEmpty()) {
                    dev.bulu.veil.data.ProfileTransfer.stage(activity, c.profile)
                    restartNeeded = true
                } else {
                    b.toast(if (msg.isEmpty()) "Nothing imported" else "Imported " + msg.joinToString(", "))
                    onClose()
                }
            }) { Text("Import") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    )
}

@Composable
private fun PermissionsDialog(activity: MainActivity, onClose: () -> Unit) {
    val b = activity.browser
    val list = remember { mutableStateListOf<PermissionDelegate.ContentPermission>() }
    LaunchedEffect(Unit) {
        if (b.engine.started) b.engine.runtime.storageController.allPermissions.accept({ all ->
            list.clear()
            all?.filter { it.value == PermissionDelegate.ContentPermission.VALUE_ALLOW && it.permission in SHOWN }?.let { list.addAll(it) }
        }, { })
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Allowed permissions") },
        text = {
            if (list.isEmpty()) Text("No site has extra permissions. Veil asks every time a site wants your location, camera or microphone, and never allows notifications.")
            else LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(list.toList()) { p ->
                    ListItem(
                        headlineContent = { Text(android.net.Uri.parse(p.uri).host ?: p.uri) },
                        supportingContent = { Text(permName(p.permission)) },
                        trailingContent = {
                            TextButton(onClick = {
                                b.engine.runtime.storageController.setPermission(p, PermissionDelegate.ContentPermission.VALUE_PROMPT)
                                list.remove(p)
                            }) { Text("Revoke") }
                        },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}

private val SHOWN = setOf(
    PermissionDelegate.PERMISSION_GEOLOCATION, PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS,
    PermissionDelegate.PERMISSION_STORAGE_ACCESS, PermissionDelegate.PERMISSION_TRACKING,
    PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS, PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS,
    PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
)

private fun permName(p: Int) = when (p) {
    PermissionDelegate.PERMISSION_GEOLOCATION -> "Location"
    PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> "Protected content (DRM)"
    PermissionDelegate.PERMISSION_STORAGE_ACCESS, PermissionDelegate.PERMISSION_TRACKING -> "Cross-site cookies"
    PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS, PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS -> "Local network"
    PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE -> "Autoplay with sound"
    else -> "Permission $p"
}
