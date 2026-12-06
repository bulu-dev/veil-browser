package dev.bulu.veil.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.TabUnselected
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.bulu.veil.BuildConfig
import dev.bulu.veil.MainActivity
import dev.bulu.veil.Screen
import dev.bulu.veil.security.LockState
import dev.bulu.veil.update.UpdateInfo
import dev.bulu.veil.update.Updater
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoSession

@Composable
fun VeilRoot(activity: MainActivity) {
    val b = activity.browser
    val settings by b.settings.flow.collectAsState()
    val lockState by b.lock.state.collectAsState()
    val dark = isDark(settings)

    LaunchedEffect(dark) { activity.setLightStatusBar(!dark) }

    VeilTheme(settings) {
      // Surface provides the right content color for icons/text in light and dark mode.
      Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (lockState) {
            LockState.NEEDS_SETUP -> { LaunchedEffect(Unit) { activity.detachSession() }; SetupScreen(activity) }
            LockState.LOCKED -> {
                LaunchedEffect(Unit) {
                    activity.detachSession()
                    b.dismissAllDialogs()
                    b.exitFullScreen()
                    activity.setFullScreen(false)
                }
                LockScreen(activity)
            }
            LockState.UNLOCKED -> Unlocked(activity)
        }
      }
    }
}

@Composable
private fun Unlocked(activity: MainActivity) {
    val b = activity.browser
    val snackbar = remember { SnackbarHostState() }
    var offerBio by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<UpdateInfo?>(null) }
    var shortPin by remember { mutableStateOf(false) }
    var changePin by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        activity.attachSelected()
        shortPin = b.lock.vault.pinIsShort
        val prefs = activity.getSharedPreferences("veil_ui", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("bio_offered", false) && activity.biometricAvailable() && !b.settings.value.biometric) {
            prefs.edit().putBoolean("bio_offered", true).apply()
            offerBio = true
        }
        if (b.settings.value.checkUpdates) {
            val last = prefs.getLong("update_check", 0L)
            if (System.currentTimeMillis() - last > 24L * 3600_000L) {
                prefs.edit().putLong("update_check", System.currentTimeMillis()).apply()
                Updater.check()?.let { if (Updater.isNewer(it.version, BuildConfig.VERSION_NAME)) update = it }
            }
        }
    }
    LaunchedEffect(Unit) { b.messages.collect { snackbar.showSnackbar(it) } }

    val fullScreen = b.fullScreenTab != null
    LaunchedEffect(fullScreen) { activity.setFullScreen(fullScreen) }

    BackHandler(enabled = b.screen != Screen.BROWSER) { b.screen = Screen.BROWSER }

    Box(Modifier.fillMaxSize()) {
        BrowserScreen(activity)
        when (b.screen) {
            Screen.TABS -> TabsScreen(activity)
            Screen.BOOKMARKS -> BookmarksScreen(activity)
            Screen.DOWNLOADS -> DownloadsScreen(activity)
            Screen.SETTINGS -> SettingsScreen(activity)
            Screen.BROWSER -> {}
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 64.dp)) {
            Snackbar(it)
        }
    }

    b.dialogs.firstOrNull()?.let { DialogHost(activity, it) }

    if (offerBio) {
        AlertDialog(
            onDismissRequest = { offerBio = false },
            title = { Text("Unlock with fingerprint?") },
            text = { Text("You can open Veil with your fingerprint instead of typing the PIN. The PIN always works as a backup.") },
            confirmButton = { TextButton(onClick = { offerBio = false; activity.biometricEnroll { ok -> if (ok) b.toast("Fingerprint unlock is on") } }) { Text("Turn on") } },
            dismissButton = { TextButton(onClick = { offerBio = false }) { Text("Not now") } },
        )
    }
    update?.let { UpdateDialog(activity, it) { update = null } }
    if (shortPin) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Please choose a 6-digit PIN") },
            text = { Text("Your PIN has fewer than 6 digits. A 4-digit PIN has only 10,000 combinations; 6 digits have 1,000,000. It takes a few seconds.") },
            confirmButton = { TextButton(onClick = { shortPin = false; changePin = true }) { Text("Change PIN") } },
            dismissButton = { TextButton(onClick = { shortPin = false }) { Text("Later") } },
        )
    }
    if (changePin) ChangePinDialog(activity) { changePin = false }
}

@Composable
fun UpdateDialog(activity: MainActivity, info: UpdateInfo, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    AlertDialog(
        onDismissRequest = { if (progress == null) onClose() },
        title = { Text("Update available: ${info.version}") },
        text = {
            Column {
                Text("You have ${BuildConfig.VERSION_NAME}. Updates bring the latest security fixes of the browser engine.")
                if (info.notes.isNotBlank()) {
                    Text(info.notes.take(600), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 12.dp).heightIn(max = 200.dp))
                }
                progress?.let { LinearProgressIndicator(progress = { it }, Modifier.fillMaxWidth().padding(top = 16.dp)) }
            }
        },
        confirmButton = {
            TextButton(enabled = progress == null, onClick = {
                val url = info.apkUrl
                if (url == null) { activity.browser.openInNewTab(info.pageUrl); onClose(); return@TextButton }
                if (!Updater.canInstall(activity)) {
                    activity.browser.lock.suppressLockFor()
                    activity.startActivity(Updater.installPermissionIntent(activity))
                    activity.browser.toast("Allow Veil to install updates, then tap Install again")
                    return@TextButton
                }
                progress = 0f
                scope.launch {
                    val f = Updater.downloadApk(activity, url) { p -> activity.runOnUiThread { progress = p } }
                    progress = null
                    if (f != null) {
                        activity.browser.saveNow()
                        activity.browser.lock.suppressLockFor(300_000)
                        Updater.install(activity, f)
                        onClose()
                    } else activity.browser.toast("Update download failed")
                }
            }) { Text("Install") }
        },
        dismissButton = { TextButton(enabled = progress == null, onClick = onClose) { Text("Later") } },
    )
}

/** Renders the first queued dialog. */
@Composable
private fun DialogHost(activity: MainActivity, d: UiDialog) {
    val b = activity.browser
    fun close(action: () -> Unit) {
        b.dialogs.remove(d)
        if (!d.closedByPage) action()
    }
    when (d) {
        is UiDialog.Message -> AlertDialog(
            onDismissRequest = { close(d.onDismiss) },
            title = { Text(d.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Box(Modifier.heightIn(max = 360.dp)) { LazyColumn { item { Text(d.text) } } } },
            confirmButton = { TextButton(onClick = { close(d.onConfirm) }) { Text(d.confirm) } },
            dismissButton = d.dismiss?.let { label -> { TextButton(onClick = { close(d.onDismiss) }) { Text(label) } } },
        )

        is UiDialog.Input -> {
            var text by remember(d) { mutableStateOf(d.initial) }
            AlertDialog(
                onDismissRequest = { close(d.onDismiss) },
                title = { Text(d.title) },
                text = {
                    Column {
                        if (d.message.isNotBlank()) Text(d.message, Modifier.padding(bottom = 8.dp))
                        OutlinedTextField(text, { text = it }, singleLine = d.singleLine, modifier = Modifier.fillMaxWidth())
                    }
                },
                confirmButton = { TextButton(onClick = { close { d.onConfirm(text) } }) { Text(d.confirm) } },
                dismissButton = { TextButton(onClick = { close(d.onDismiss) }) { Text("Cancel") } },
            )
        }

        is UiDialog.Auth -> {
            var user by remember(d) { mutableStateOf(d.user) }
            var pass by remember(d) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { close(d.onDismiss) },
                title = { Text(d.title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (d.message.isNotBlank()) Text(d.message)
                        if (!d.onlyPassword) OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true)
                        OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    }
                },
                confirmButton = { TextButton(onClick = { close { d.onConfirm(user, pass) } }) { Text("Sign in") } },
                dismissButton = { TextButton(onClick = { close(d.onDismiss) }) { Text("Cancel") } },
            )
        }

        is UiDialog.Choice -> {
            val chosen = remember(d) { mutableStateListOf<String>().apply { addAll(d.items.filter { it.selected }.map { it.id }) } }
            AlertDialog(
                onDismissRequest = { close(d.onDismiss) },
                title = if (d.title.isNotBlank()) ({ Text(d.title) }) else null,
                text = {
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(d.items) { item ->
                            if (item.header) {
                                Text(item.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(vertical = 8.dp))
                            } else {
                                Surface(onClick = {
                                    if (d.multiple) { if (item.id in chosen) chosen.remove(item.id) else chosen.add(item.id) }
                                    else close { d.onConfirm(listOf(item.id)) }
                                }, enabled = item.enabled) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                        if (d.multiple) Checkbox(item.id in chosen, null, enabled = item.enabled)
                                        else RadioButton(item.selected, null, enabled = item.enabled)
                                        Text(item.label, Modifier.padding(start = 8.dp))
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = { if (d.multiple) TextButton(onClick = { close { d.onConfirm(chosen.toList()) } }) { Text("OK") } },
                dismissButton = { TextButton(onClick = { close(d.onDismiss) }) { Text("Cancel") } },
            )
        }

        is UiDialog.ContextMenu -> ContextMenuDialog(activity, d) { b.dialogs.remove(d) }
    }
}

@Composable
private fun ContextMenuDialog(activity: MainActivity, d: UiDialog.ContextMenu, onClose: () -> Unit) {
    val b = activity.browser
    val isImage = d.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE
    val isMedia = d.type == GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO || d.type == GeckoSession.ContentDelegate.ContextElement.TYPE_AUDIO
    data class Entry(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector, val action: () -> Unit)
    val entries = buildList {
        d.link?.takeIf { it.isNotBlank() }?.let { link ->
            add(Entry("Open in new tab", Icons.Filled.Tab) { b.openInNewTab(link, parent = d.tab) })
            add(Entry("Open in background tab", Icons.Filled.TabUnselected) { b.openInNewTab(link, background = true, parent = d.tab) })
            add(Entry("Copy link", Icons.Filled.ContentCopy) { copy(activity, link); b.toast("Link copied") })
            add(Entry("Share link", Icons.Filled.Share) { share(activity, link) })
            add(Entry("Download link", Icons.Filled.Download) { b.downloadUrl(link) })
        }
        d.src?.takeIf { it.isNotBlank() && (isImage || isMedia) }?.let { src ->
            add(Entry(if (isImage) "Open image in new tab" else "Open media in new tab", Icons.Filled.Image) { b.openInNewTab(src, parent = d.tab) })
            add(Entry(if (isImage) "Download image" else "Download media", Icons.Filled.Download) { b.downloadUrl(src) })
            if (!src.startsWith("data:")) add(Entry(if (isImage) "Copy image link" else "Copy media link", Icons.Filled.ContentCopy) { copy(activity, src); b.toast("Link copied") })
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Text(d.link?.takeIf { it.isNotBlank() } ?: d.src ?: "", style = MaterialTheme.typography.bodyMedium,
                maxLines = 3, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Normal)
        },
        text = {
            Column {
                HorizontalDivider()
                entries.forEach { e ->
                    ListItem(
                        headlineContent = { Text(e.label) },
                        leadingContent = { Icon(e.icon, null) },
                        modifier = Modifier.fillMaxWidth().clickable { onClose(); e.action() },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

fun copy(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("link", text)
    if (android.os.Build.VERSION.SDK_INT >= 33) {
        clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    }
    cm.setPrimaryClip(clip)
}

fun share(activity: MainActivity, text: String, subject: String? = null) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    subject?.let { i.putExtra(Intent.EXTRA_SUBJECT, it) }
    activity.browser.lock.suppressLockFor()
    activity.startActivity(Intent.createChooser(i, null))
}
