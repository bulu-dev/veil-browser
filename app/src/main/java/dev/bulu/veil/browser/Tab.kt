package dev.bulu.veil.browser

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.bulu.veil.data.SavedTab
import org.mozilla.geckoview.GeckoSession
import java.util.UUID

/** One browser tab. Its GeckoSession is opened lazily and may be closed again to save memory. */
class Tab(
    val id: String = UUID.randomUUID().toString(),
    url: String = "",
    title: String = "",
    var savedState: String? = null,
    desktop: Boolean = false,
    var parentId: String? = null,
) {
    var session: GeckoSession? = null
    var url by mutableStateOf(url)
    var title by mutableStateOf(title)
    var progress by mutableIntStateOf(100)
    var loading by mutableStateOf(false)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var secure by mutableStateOf(false)
    var desktop by mutableStateOf(desktop)
    var blocked by mutableIntStateOf(0)
    var thumbnail by mutableStateOf<Bitmap?>(null)
    var crashed by mutableStateOf(false)
    var lastActive = System.currentTimeMillis()

    /** Tab shows Veil's own start page instead of a web page. */
    val isHome: Boolean get() = url.isBlank() || url == HOME

    val displayTitle: String
        get() = when {
            isHome -> "Start page"
            title.isNotBlank() -> title
            else -> url
        }

    fun toSaved() = SavedTab(id, url, title, savedState, desktop, parentId)

    companion object {
        const val HOME = "veil:home"
        fun fromSaved(s: SavedTab) = Tab(s.id, s.url, s.title, s.state, s.desktop, s.parentId)
    }
}
