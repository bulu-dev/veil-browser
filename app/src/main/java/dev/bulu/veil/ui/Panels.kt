package dev.bulu.veil.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.bulu.veil.Browser
import dev.bulu.veil.MainActivity
import dev.bulu.veil.Screen
import dev.bulu.veil.data.Bookmark
import dev.bulu.veil.data.DownloadItem
import java.io.File
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PanelScaffold(
    activity: MainActivity, title: String, actions: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = { activity.browser.screen = Screen.BROWSER }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                },
                actions = { actions() },
            )
        },
        content = content,
    )
}

// ---------------------------------------------------------------- Tabs

@Composable
fun TabsScreen(activity: MainActivity) {
    val b = activity.browser
    var confirmCloseAll by remember { mutableStateOf(false) }
    PanelScaffold(activity, "${b.tabs.tabs.size} open tabs", actions = {
        IconButton(onClick = { confirmCloseAll = true }, enabled = b.tabs.tabs.isNotEmpty()) { Icon(Icons.Filled.DeleteSweep, "Close all tabs") }
        IconButton(onClick = { b.newTab() }) { Icon(Icons.Filled.Add, "New tab") }
    }) { pad ->
        if (b.tabs.tabs.isEmpty()) {
            Empty(pad, "No open tabs")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(160.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(pad).fillMaxSize(),
            ) {
                items(b.tabs.tabs, key = { it.id }) { t ->
                    val selected = t.id == b.tabs.selectedId
                    Surface(
                        onClick = { b.tabs.select(t); b.screen = Screen.BROWSER },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp)) {
                                Text(t.displayTitle, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelLarge)
                                IconButton(onClick = { b.tabs.close(t) }) { Icon(Icons.Filled.Close, "Close tab", Modifier.size(18.dp)) }
                            }
                            Box(Modifier.fillMaxWidth().height(180.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                contentAlignment = Alignment.Center) {
                                val thumb = t.thumbnail
                                if (thumb != null) {
                                    Image(thumb.asImageBitmap(), null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                                        modifier = Modifier.fillMaxSize())
                                } else {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        LetterTile(t.displayTitle, if (t.isHome) "veil" else t.url, 48)
                                        Text(if (t.isHome) "Start page" else displayUrl(t.url).substringBefore('/'),
                                            style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(8.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmCloseAll) {
        AlertDialog(
            onDismissRequest = { confirmCloseAll = false },
            title = { Text("Close all ${b.tabs.tabs.size} tabs?") },
            text = { Text("Logins and cookies stay. Use \"Close tabs & clear data\" in the menu to delete them too.") },
            confirmButton = { TextButton(onClick = { confirmCloseAll = false; b.tabs.closeAll(); b.newTab() }) { Text("Close all") } },
            dismissButton = { TextButton(onClick = { confirmCloseAll = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Empty(pad: PaddingValues, text: String, sub: String? = null) {
    Column(Modifier.padding(pad).fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Text(text, style = MaterialTheme.typography.titleMedium)
        sub?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp)) }
    }
}

// ---------------------------------------------------------------- Bookmarks

@Composable
fun BookmarksScreen(activity: MainActivity) {
    val b = activity.browser
    var filter by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Bookmark?>(null) }
    val tab = b.tabs.selected
    PanelScaffold(activity, "Bookmarks", actions = {
        if (tab != null && !tab.isHome && !b.isBookmarked(tab.url)) {
            TextButton(onClick = { b.toggleBookmark(tab) }) { Text("Add current page") }
        }
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (b.bookmarks.size > 6) {
                OutlinedTextField(filter, { filter = it }, placeholder = { Text("Search bookmarks") }, singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
            }
            val q = filter.trim().lowercase()
            val list = b.bookmarks.filter { q.isEmpty() || it.title.lowercase().contains(q) || it.url.lowercase().contains(q) }
            if (b.bookmarks.isEmpty()) {
                Empty(PaddingValues(), "No bookmarks yet", "Use the star in the menu to save a page. You can also import bookmarks from another browser in Settings › Data.")
            } else LazyColumn {
                items(list, key = { it.id }) { bm ->
                    var menu by remember { mutableStateOf(false) }
                    ListItem(
                        headlineContent = { Text(bm.title.ifBlank { bm.url }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(displayUrl(bm.url), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { LetterTile(bm.title, bm.url, 40) },
                        trailingContent = {
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem({ Text("Open in new tab") }, { menu = false; b.openInNewTab(bm.url) })
                                    DropdownMenuItem({ Text("Open in background tab") }, { menu = false; b.openInNewTab(bm.url, background = true) })
                                    DropdownMenuItem({ Text("Edit") }, { menu = false; editing = bm })
                                    DropdownMenuItem({ Text("Copy link") }, { menu = false; copy(activity, bm.url); b.toast("Link copied") })
                                    val idx = b.bookmarks.indexOf(bm)
                                    if (q.isEmpty() && idx > 0) DropdownMenuItem({ Text("Move up") }, { menu = false; b.moveBookmark(idx, idx - 1) })
                                    if (q.isEmpty() && idx < b.bookmarks.size - 1) DropdownMenuItem({ Text("Move down") }, { menu = false; b.moveBookmark(idx, idx + 1) })
                                    DropdownMenuItem({ Text("Delete", color = MaterialTheme.colorScheme.error) }, { menu = false; b.deleteBookmark(bm) })
                                }
                            }
                        },
                        modifier = Modifier.clickable { b.go(bm.url) },
                    )
                }
            }
        }
    }
    editing?.let { bm ->
        var title by remember(bm) { mutableStateOf(bm.title) }
        var url by remember(bm) { mutableStateOf(bm.url) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit bookmark") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(url, { url = it }, label = { Text("Address") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = url.isNotBlank(), onClick = {
                    b.updateBookmark(bm.copy(title = title.trim(), url = b.toUrl(url))); editing = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}

// ---------------------------------------------------------------- Downloads

@Composable
fun DownloadsScreen(activity: MainActivity) {
    val b = activity.browser
    var exporting by remember { mutableStateOf<DownloadItem?>(null) }
    var confirmDelete by remember { mutableStateOf<DownloadItem?>(null) }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val d = exporting; exporting = null
        if (uri != null && d != null) {
            runCatching {
                activity.contentResolver.openOutputStream(uri)?.use { out -> File(d.path).inputStream().use { it.copyTo(out) } }
            }.onSuccess { b.toast("Saved to device") }.onFailure { b.toast("Could not save file") }
        }
    }
    PanelScaffold(activity, "Downloads") { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            b.activeDownloads.forEach { a ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(a.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (a.total > 0) LinearProgressIndicator(progress = { (a.done.toFloat() / a.total).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 4.dp))
                    else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                    Text(Browser.formatSize(a.done) + if (a.total > 0) " of " + Browser.formatSize(a.total) else "",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (b.downloads.isEmpty() && b.activeDownloads.isEmpty()) {
                Empty(PaddingValues(), "No downloads",
                    "Downloads stay inside Veil, invisible to other apps. Use \"Save to device\" to put a copy in a normal folder.")
            } else LazyColumn {
                item {
                    Text("Files are kept inside Veil. Other apps cannot see them unless you open, share or save them.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                items(b.downloads, key = { it.id }) { d ->
                    var menu by remember { mutableStateOf(false) }
                    val exists = File(d.path).exists()
                    ListItem(
                        headlineContent = { Text(d.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(if (exists) Browser.formatSize(d.size) + " · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(d.time))
                            else "File missing")
                        },
                        leadingContent = { Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null) },
                        trailingContent = {
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                                DropdownMenu(menu, { menu = false }) {
                                    if (exists) {
                                        DropdownMenuItem({ Text("Open") }, { menu = false; openFile(activity, d) })
                                        DropdownMenuItem({ Text("Share") }, { menu = false; shareFile(activity, d) })
                                        DropdownMenuItem({ Text("Save to device") }, {
                                            menu = false; exporting = d; b.lock.suppressLockFor(); saveAs.launch(d.fileName)
                                        })
                                    }
                                    DropdownMenuItem({ Text("Delete", color = MaterialTheme.colorScheme.error) }, { menu = false; confirmDelete = d })
                                }
                            }
                        },
                        modifier = Modifier.clickable(enabled = exists) { openFile(activity, d) },
                    )
                }
            }
        }
    }
    confirmDelete?.let { d ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete ${d.fileName}?") },
            text = { Text("The file is removed from Veil. Copies you saved to the device are not affected.") },
            confirmButton = { TextButton(onClick = { b.deleteDownload(d); confirmDelete = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

private fun fileUri(activity: MainActivity, d: DownloadItem) =
    FileProvider.getUriForFile(activity, activity.packageName + ".files", File(d.path))

private fun openFile(activity: MainActivity, d: DownloadItem) {
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(fileUri(activity, d), d.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    activity.browser.lock.suppressLockFor()
    runCatching { activity.startActivity(Intent.createChooser(i, d.fileName)) }.onFailure { activity.browser.toast("No app can open this file") }
}

private fun shareFile(activity: MainActivity, d: DownloadItem) {
    val i = Intent(Intent.ACTION_SEND).setType(d.mime).putExtra(Intent.EXTRA_STREAM, fileUri(activity, d))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    activity.browser.lock.suppressLockFor()
    activity.startActivity(Intent.createChooser(i, d.fileName))
}
