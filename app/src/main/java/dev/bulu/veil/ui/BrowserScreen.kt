package dev.bulu.veil.ui

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.bulu.veil.MainActivity
import dev.bulu.veil.Screen
import dev.bulu.veil.browser.Tab
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.StorageController

/** Holds the address bar EditText so other parts of the UI can focus it. */
class UrlBarRef { var edit: EditText? = null }

@Composable
fun BrowserScreen(activity: MainActivity) {
    val b = activity.browser
    val settings by b.settings.flow.collectAsState()
    val tab = b.tabs.selected
    val fullScreen = b.fullScreenTab != null
    val urlRef = remember { UrlBarRef() }
    var editing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var siteInfo by remember { mutableStateOf(false) }

    BackHandler(enabled = b.screen == Screen.BROWSER) {
        when {
            fullScreen -> b.exitFullScreen()
            editing -> urlRef.edit?.clearFocus()
            b.findOpen -> { tab?.session?.finder?.clear(); b.findOpen = false }
            tab != null && tab.canGoBack && !tab.isHome -> tab.session?.goBack()
            tab != null && tab.parentId != null && b.tabs.tabs.any { it.id == tab.parentId } -> b.tabs.close(tab)
            else -> activity.moveTaskToBack(true)
        }
    }

    // Re-attach the GeckoView whenever the visible tab changes.
    LaunchedEffect(tab?.id, tab?.isHome, tab?.crashed) { activity.attachSelected() }

    val toolbar: @Composable () -> Unit = {
        Toolbar(activity, tab, urlRef, editing, onEditing = { editing = it; if (it) query = urlRef.edit?.text?.toString() ?: "" },
            onQuery = { query = it }, onSiteInfo = { siteInfo = true })
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
            .let { if (fullScreen) it else it.windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding() }
    ) {
        if (!fullScreen && !settings.toolbarBottom) {
            toolbar()
            ProgressLine(tab)
        }
        if (!fullScreen && b.findOpen && tab != null) FindBar(activity, tab)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                tab == null || tab.isHome -> StartPage(activity) { focusUrl(urlRef) }
                tab.crashed -> CrashView { tab.crashed = false; b.tabs.ensureSession(tab); activity.attachSelected() }
                else -> GeckoHost(activity)
            }
            if (editing && !fullScreen) {
                Suggestions(activity, query, onPick = { url -> urlRef.edit?.clearFocus(); b.go(url) },
                    onSwitchTab = { t -> urlRef.edit?.clearFocus(); b.tabs.select(t) })
            }
        }
        if (!fullScreen && settings.toolbarBottom) {
            ProgressLine(tab)
            toolbar() // the bar itself reaches under the navigation bar
        } else if (!fullScreen) {
            Spacer(Modifier.navigationBarsPadding())
        }
    }

    if (siteInfo && tab != null) SiteInfoDialog(activity, tab) { siteInfo = false }
}

private fun focusUrl(ref: UrlBarRef) {
    val e = ref.edit ?: return
    e.requestFocus()
    val imm = e.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    e.post { imm.showSoftInput(e, InputMethodManager.SHOW_IMPLICIT) }
}

@Composable
private fun ProgressLine(tab: Tab?) {
    Box(Modifier.fillMaxWidth().height(2.dp)) {
        if (tab != null && tab.loading && !tab.isHome) {
            LinearProgressIndicator(progress = { tab.progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp))
        }
    }
}

@Composable
private fun GeckoHost(activity: MainActivity) {
    AndroidView(
        factory = { activity.geckoView.also { (it.parent as? ViewGroup)?.removeView(it) } },
        modifier = Modifier.fillMaxSize(),
        onRelease = { (it.parent as? ViewGroup)?.removeView(it) },
    )
}

fun displayUrl(url: String): String = url.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

@Composable
private fun Toolbar(
    activity: MainActivity, tab: Tab?, urlRef: UrlBarRef, editing: Boolean,
    onEditing: (Boolean) -> Unit, onQuery: (String) -> Unit, onSiteInfo: () -> Unit,
) {
    val b = activity.browser
    val settings by b.settings.flow.collectAsState()
    val adBlock by b.engine.adBlock.collectAsState()
    var menu by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val textColor = colors.onSurface.toArgb()
    val hintColor = colors.onSurfaceVariant.toArgb()
    val display = when {
        tab == null || tab.isHome -> ""
        else -> displayUrl(tab.url)
    }

    // One bar, by default at the bottom: a soft panel with a pill-shaped address field.
    val barShape = if (settings.toolbarBottom) RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
        else RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
    Surface(color = colors.surfaceContainer, shape = barShape, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
    Row(
        Modifier.let { if (settings.toolbarBottom) it.navigationBarsPadding() else it }
            .fillMaxWidth().height(64.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!editing) {
            IconButton(onClick = onSiteInfo, enabled = tab != null && !tab.isHome) {
                BadgedBox(badge = { if ((tab?.blocked ?: 0) > 0) Badge { Text(minOf(tab?.blocked ?: 0, 99).toString()) } }) {
                    Icon(Icons.Filled.Shield, "Site protection",
                        tint = if (adBlock.enabled || settings.tracking.name == "STRICT") colors.primary else colors.onSurfaceVariant)
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(24.dp), color = colors.surfaceContainerHighest,
            modifier = Modifier.weight(1f).height(46.dp).padding(horizontal = if (editing) 8.dp else 0.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, end = 4.dp)) {
                if (!editing && tab != null && !tab.isHome) {
                    Icon(if (tab.secure) Icons.Filled.Lock else Icons.Filled.LockOpen, null, Modifier.size(16.dp),
                        tint = if (tab.secure) colors.onSurfaceVariant else colors.error)
                    Spacer(Modifier.size(6.dp))
                } else if (!editing) {
                    Icon(Icons.Filled.Search, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                    Spacer(Modifier.size(6.dp))
                }
                AndroidView(
                    modifier = Modifier.weight(1f),
                    factory = { ctx ->
                        EditText(ctx).apply {
                            background = null
                            isSingleLine = true
                            setPadding(0, 0, 0, 0)
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                            hint = "Search or enter address"
                            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                            setSelectAllOnFocus(true)
                            setOnEditorActionListener { v, actionId, _ ->
                                if (actionId == EditorInfo.IME_ACTION_GO) {
                                    val text = v.text.toString()
                                    v.clearFocus()
                                    if (text.isNotBlank()) b.go(text)
                                    true
                                } else false
                            }
                            addTextChangedListener(object : TextWatcher {
                                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                                override fun onTextChanged(s: CharSequence?, st: Int, bf: Int, c: Int) {}
                                override fun afterTextChanged(s: Editable?) { if (hasFocus()) onQuery(s?.toString() ?: "") }
                            })
                            setOnFocusChangeListener { v, has ->
                                onEditing(has)
                                if (has) {
                                    val t = b.tabs.selected
                                    val full = if (t == null || t.isHome) "" else t.url
                                    (v as EditText).setText(full); v.selectAll()
                                } else {
                                    val imm = v.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                                    imm.hideSoftInputFromWindow(v.windowToken, 0)
                                }
                            }
                            urlRef.edit = this
                        }
                    },
                    update = { e ->
                        e.setTextColor(textColor)
                        e.setHintTextColor(hintColor)
                        var opts = EditorInfo.IME_ACTION_GO
                        if (settings.incognitoKeyboard) opts = opts or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
                        if (e.imeOptions != opts) e.imeOptions = opts
                        if (!e.hasFocus() && e.text.toString() != display) e.setText(display)
                        urlRef.edit = e
                    },
                )
                if (editing) {
                    IconButton(onClick = { urlRef.edit?.setText("") }) { Icon(Icons.Filled.Close, "Clear") }
                } else if (tab != null && !tab.isHome) {
                    IconButton(onClick = { if (tab.loading) tab.session?.stop() else tab.session?.reload() }) {
                        Icon(if (tab.loading) Icons.Filled.Close else Icons.Filled.Refresh, if (tab.loading) "Stop" else "Reload",
                            tint = colors.onSurfaceVariant)
                    }
                }
            }
        }
        if (!editing) {
            IconButton(onClick = { activity.captureThumbnail(); b.screen = Screen.TABS }) {
                Surface(shape = RoundedCornerShape(6.dp), color = Color.Transparent,
                    border = androidx.compose.foundation.BorderStroke(2.dp, colors.onSurface), modifier = Modifier.size(22.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        val n = b.tabs.tabs.size
                        Text(if (n > 99) "∞" else n.toString(), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Menu") }
                BrowserMenu(activity, tab, menu) { menu = false }
            }
        }
    }
    }
}

@Composable
private fun BrowserMenu(activity: MainActivity, tab: Tab?, expanded: Boolean, onClose: () -> Unit) {
    val b = activity.browser
    val web = tab != null && !tab.isHome
    DropdownMenu(expanded = expanded, onDismissRequest = onClose) {
        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(enabled = tab?.canGoBack == true && web, onClick = { tab?.session?.goBack(); onClose() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
            }
            IconButton(enabled = tab?.canGoForward == true, onClick = { tab?.let { b.tabs.ensureSession(it).goForward() }; onClose() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, "Forward")
            }
            IconButton(enabled = web, onClick = { tab?.let { b.toggleBookmark(it) }; onClose() }) {
                Icon(if (tab != null && b.isBookmarked(tab.url)) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, "Bookmark")
            }
            IconButton(enabled = web, onClick = { tab?.let { b.tabs.goHome(it) }; onClose() }) {
                Icon(Icons.Filled.Home, "Start page")
            }
        }
        HorizontalDivider()
        Item("New tab", Icons.Filled.Add) { onClose(); b.newTab() }
        Item("Bookmarks", Icons.Filled.Bookmarks) { onClose(); b.screen = Screen.BOOKMARKS }
        Item("Downloads", Icons.Filled.Download) { onClose(); b.screen = Screen.DOWNLOADS }
        if (web) {
            Item("Find in page", Icons.Filled.FindInPage) { onClose(); b.findOpen = true }
            DropdownMenuItem(
                text = { Text("Desktop site") },
                leadingIcon = { Icon(Icons.Filled.DesktopWindows, null) },
                trailingIcon = { Checkbox(checked = tab!!.desktop, onCheckedChange = null) },
                onClick = { onClose(); b.tabs.setDesktop(tab!!, !tab.desktop) },
            )
            Item("Share", Icons.Filled.Share) { onClose(); share(activity, tab!!.url, tab.title) }
            Item("Copy link", Icons.Filled.ContentCopy) { onClose(); copy(activity, tab!!.url); b.toast("Link copied") }
            Item("Save as PDF", Icons.Filled.PictureAsPdf) { onClose(); b.savePageAsPdf(tab!!) }
        }
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("Close tabs & clear data", color = MaterialTheme.colorScheme.error) },
            leadingIcon = { Icon(Icons.Filled.LocalFireDepartment, null, tint = MaterialTheme.colorScheme.error) },
            onClick = {
                onClose()
                b.dialogs.add(UiDialog.Message("Close all tabs and clear data?",
                    "All tabs are closed and cookies, logins and site data are deleted. Bookmarks, downloads and settings are kept.",
                    "Clear", "Cancel", onConfirm = { b.quickClear() }))
            },
        )
        Item("Lock now", Icons.Filled.Lock) { onClose(); b.lock.lock() }
        Item("Settings", Icons.Filled.Settings) { onClose(); b.screen = Screen.SETTINGS }
    }
}

@Composable
private fun Item(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

@Composable
private fun FindBar(activity: MainActivity, tab: Tab) {
    val b = activity.browser
    var text by remember { mutableStateOf("") }
    var result by remember { mutableStateOf("") }
    fun find(t: String?, backwards: Boolean = false) {
        val f = tab.session?.finder ?: return
        f.displayFlags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL
        f.find(t, if (backwards) GeckoSession.FINDER_FIND_BACKWARDS else 0).accept({ r ->
            result = if (r == null || !r.found) (if (text.isBlank()) "" else "0/0") else "${r.current}/${r.total}"
        }, { })
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            value = text, onValueChange = { text = it; if (it.isBlank()) { tab.session?.finder?.clear(); result = "" } else find(it) },
            placeholder = { Text("Find in page") }, singleLine = true, modifier = Modifier.weight(1f),
            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent),
        )
        Text(result, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp))
        IconButton(onClick = { find(null, true) }) { Icon(Icons.Filled.KeyboardArrowUp, "Previous") }
        IconButton(onClick = { find(null) }) { Icon(Icons.Filled.KeyboardArrowDown, "Next") }
        IconButton(onClick = { tab.session?.finder?.clear(); b.findOpen = false }) { Icon(Icons.Filled.Close, "Close") }
    }
}

@Composable
private fun Suggestions(activity: MainActivity, query: String, onPick: (String) -> Unit, onSwitchTab: (Tab) -> Unit) {
    val b = activity.browser
    val q = query.trim().lowercase()
    val bookmarks = if (q.isEmpty()) b.bookmarks.take(8) else b.bookmarks.filter { it.title.lowercase().contains(q) || it.url.lowercase().contains(q) }.take(8)
    val tabs = if (q.isEmpty()) emptyList() else b.tabs.tabs.filter { !it.isHome && it.id != b.tabs.selectedId &&
        (it.title.lowercase().contains(q) || it.url.lowercase().contains(q)) }.take(4)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
            if (q.isNotEmpty()) item {
                SuggestionRow(Icons.Filled.Search, query.trim(), "Search with ${engineName(b.settings.value)}") { onPick(query) }
            }
            items(tabs) { t -> SuggestionRow(Icons.Filled.Tab, t.displayTitle, "Switch to tab") { onSwitchTab(t) } }
            items(bookmarks) { bm -> SuggestionRow(Icons.Filled.Bookmark, bm.title, displayUrl(bm.url)) { onPick(bm.url) } }
            if (q.isEmpty() && bookmarks.isEmpty()) item {
                Text("Nothing you type here leaves your phone until you press Go. No search suggestions are fetched.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp))
            }
        }
    }
}

fun engineName(s: dev.bulu.veil.data.Settings) =
    dev.bulu.veil.data.SEARCH_ENGINES.firstOrNull { it.id == s.searchEngine }?.name ?: "search engine"

@Composable
private fun SuggestionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.padding(start = 16.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun StartPage(activity: MainActivity, onSearch: () -> Unit) {
    val b = activity.browser
    val cols = MaterialTheme.colorScheme
    val settings by b.settings.flow.collectAsState()
    val adBlock by b.engine.adBlock.collectAsState()
    LazyVerticalGrid(
        columns = GridCells.Adaptive(84.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().padding(top = 32.dp, bottom = 8.dp)
                    .clickable(interactionSource = null, indication = null, onClick = onSearch)) {
                // Same artwork as the app icon.
                Box(Modifier.size(84.dp).clip(CircleShape)) {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(dev.bulu.veil.R.drawable.ic_launcher_background), null, Modifier.fillMaxSize())
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(dev.bulu.veil.R.drawable.ic_launcher_foreground), null,
                        Modifier.fillMaxSize().graphicsLayer(scaleX = 1.45f, scaleY = 1.45f))
                }
                Spacer(Modifier.height(14.dp))
                Text("Veil", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                Text("Private · Locked · Yours", style = MaterialTheme.typography.bodyMedium, color = cols.onSurfaceVariant)
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            // Small privacy status instead of a second search field.
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                StatusChip(Icons.Filled.Lock, "Locked")
                StatusChip(Icons.Filled.Shield, "${b.tabs.blockedTotal} blocked")
                StatusChip(if (adBlock.enabled) Icons.Filled.Block else Icons.Filled.Warning, if (adBlock.enabled) "No ads" else "Ads allowed")
            }
        }
        if (b.bookmarks.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("Bookmarks", style = MaterialTheme.typography.titleSmall, color = cols.primary, modifier = Modifier.padding(top = 12.dp, start = 4.dp))
            }
            items(b.bookmarks.take(16), key = { it.id }) { bm ->
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable { b.go(bm.url) }.padding(vertical = 8.dp, horizontal = 4.dp)) {
                    LetterTile(bm.title.ifBlank { bm.url }, bm.url, 52)
                    Spacer(Modifier.height(6.dp))
                    Text(bm.title.ifBlank { displayUrl(bm.url) }, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
        } else {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(shape = RoundedCornerShape(20.dp), color = cols.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    Text("Search or type an address in the bar ${if (settings.toolbarBottom) "below" else "above"}. " +
                        "Pages you save with the star in the menu appear here.",
                        style = MaterialTheme.typography.bodyMedium, color = cols.onSurfaceVariant, textAlign = TextAlign.Center,
                        modifier = Modifier.padding(20.dp))
                }
            }
        }
    }
}

@Composable
private fun StatusChip(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String) {
    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
            Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.size(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** Colored square with the first letter of the site; no favicons are fetched. */
@Composable
fun LetterTile(title: String, url: String, sizeDp: Int) {
    val host = displayUrl(url).substringBefore('/')
    val letter = (host.firstOrNull { it.isLetterOrDigit() } ?: title.firstOrNull() ?: '?').uppercaseChar()
    val palette = listOf(0xFF5546C8, 0xFF00897B, 0xFFD81B60, 0xFF6D4C41, 0xFF1E88E5, 0xFFF4511E, 0xFF7CB342, 0xFF8E24AA)
    val c = Color(palette[(host.hashCode() and 0x7fffffff) % palette.size])
    Box(Modifier.size(sizeDp.dp).clip(RoundedCornerShape((sizeDp / 4).dp)).background(c), contentAlignment = Alignment.Center) {
        Text(letter.toString(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = (sizeDp / 2.2).sp)
    }
}

@Composable
private fun CrashView(onReload: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(Icons.Filled.Warning, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.height(12.dp))
        Text("This tab stopped working", style = MaterialTheme.typography.titleMedium)
        Text("The page used too much memory or crashed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onReload) { Text("Reload tab") }
    }
}

@Composable
private fun SiteInfoDialog(activity: MainActivity, tab: Tab, onClose: () -> Unit) {
    val b = activity.browser
    val adBlock by b.engine.adBlock.collectAsState()
    val host = android.net.Uri.parse(tab.url).host ?: tab.url
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(host, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (tab.secure) Icons.Filled.Lock else Icons.Filled.LockOpen, null,
                        tint = if (tab.secure) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    Text(if (tab.secure) "Connection is secure" else "Connection is not secure", Modifier.padding(start = 12.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Shield, null, tint = MaterialTheme.colorScheme.primary)
                    Text("${tab.blocked} trackers blocked on this page" +
                        if (adBlock.enabled) "\nAds filtered by uBlock Origin" else "\nAd blocker is off",
                        Modifier.padding(start = 12.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.DesktopWindows, null)
                    Text("Desktop site", Modifier.padding(start = 12.dp).weight(1f))
                    Switch(checked = tab.desktop, onCheckedChange = { b.tabs.setDesktop(tab, it) })
                }
                OutlinedButton(onClick = {
                    if (b.engine.started) b.engine.runtime.storageController.clearDataFromBaseDomain(host.removePrefix("www."), StorageController.ClearFlags.ALL)
                    b.toast("Cookies and data of $host deleted")
                    tab.session?.reload()
                    onClose()
                }, modifier = Modifier.fillMaxWidth()) { Text("Delete cookies & data of this site") }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}
