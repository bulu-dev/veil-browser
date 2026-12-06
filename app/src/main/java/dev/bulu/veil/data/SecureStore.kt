package dev.bulu.veil.data

import android.content.Context
import dev.bulu.veil.security.Aes
import dev.bulu.veil.security.Files
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Bookmark(val id: String = UUID.randomUUID().toString(), val title: String, val url: String,
                    val created: Long = System.currentTimeMillis()) {
    fun toJson() = JSONObject().put("id", id).put("title", title).put("url", url).put("created", created)

    companion object {
        fun fromJson(o: JSONObject) = Bookmark(o.optString("id", UUID.randomUUID().toString()),
            o.optString("title"), o.getString("url"), o.optLong("created", System.currentTimeMillis()))
    }
}

data class SavedTab(val id: String, val url: String, val title: String, val state: String?,
                    val desktop: Boolean, val parentId: String?) {
    fun toJson() = JSONObject().put("id", id).put("url", url).put("title", title)
        .put("state", state ?: JSONObject.NULL).put("desktop", desktop).put("parentId", parentId ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = SavedTab(o.optString("id", UUID.randomUUID().toString()), o.optString("url"),
            o.optString("title"), if (o.isNull("state")) null else o.optString("state"),
            o.optBoolean("desktop"), if (o.isNull("parentId")) null else o.optString("parentId"))
    }
}

data class DownloadItem(val id: String = UUID.randomUUID().toString(), val fileName: String, val path: String,
                        val mime: String, val size: Long, val time: Long = System.currentTimeMillis(),
                        val sourceUrl: String) {
    fun toJson() = JSONObject().put("id", id).put("fileName", fileName).put("path", path).put("mime", mime)
        .put("size", size).put("time", time).put("sourceUrl", sourceUrl)

    companion object {
        fun fromJson(o: JSONObject) = DownloadItem(o.getString("id"), o.getString("fileName"), o.getString("path"),
            o.optString("mime", "application/octet-stream"), o.optLong("size"), o.optLong("time"), o.optString("sourceUrl"))
    }
}

data class SessionSnapshot(val tabs: List<SavedTab>, val selectedId: String?)

/**
 * Everything personal Veil writes itself goes through here, AES-GCM encrypted with the vault's data key.
 */
class SecureStore(context: Context) {
    private val dir = File(context.filesDir, "vault").apply { mkdirs() }

    private fun read(name: String, key: ByteArray): JSONObject? {
        val f = File(dir, name)
        if (!f.exists()) return null
        return runCatching { JSONObject(String(Aes.decrypt(key, f.readBytes()))) }.getOrNull()
    }

    private fun write(name: String, key: ByteArray, o: JSONObject) {
        Files.atomicWrite(File(dir, name), Aes.encrypt(key, o.toString().toByteArray()))
    }

    fun loadSession(key: ByteArray): SessionSnapshot {
        val o = read("tabs.enc", key) ?: return SessionSnapshot(emptyList(), null)
        val arr = o.optJSONArray("tabs") ?: JSONArray()
        val tabs = (0 until arr.length()).mapNotNull { runCatching { SavedTab.fromJson(arr.getJSONObject(it)) }.getOrNull() }
        return SessionSnapshot(tabs, if (o.isNull("selected")) null else o.optString("selected"))
    }

    fun saveSession(key: ByteArray, snap: SessionSnapshot) {
        val arr = JSONArray().apply { snap.tabs.forEach { put(it.toJson()) } }
        write("tabs.enc", key, JSONObject().put("tabs", arr).put("selected", snap.selectedId ?: JSONObject.NULL))
    }

    fun loadBookmarks(key: ByteArray): List<Bookmark> {
        val arr = read("bookmarks.enc", key)?.optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { runCatching { Bookmark.fromJson(arr.getJSONObject(it)) }.getOrNull() }
    }

    fun saveBookmarks(key: ByteArray, list: List<Bookmark>) {
        write("bookmarks.enc", key, JSONObject().put("items", JSONArray().apply { list.forEach { put(it.toJson()) } }))
    }

    fun loadDownloads(key: ByteArray): List<DownloadItem> {
        val arr = read("downloads.enc", key)?.optJSONArray("items") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { runCatching { DownloadItem.fromJson(arr.getJSONObject(it)) }.getOrNull() }
    }

    fun saveDownloads(key: ByteArray, list: List<DownloadItem>) {
        write("downloads.enc", key, JSONObject().put("items", JSONArray().apply { list.forEach { put(it.toJson()) } }))
    }
}
