package dev.bulu.veil.data

import android.text.Html
import dev.bulu.veil.security.Aes
import dev.bulu.veil.security.Vault
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

data class BackupContent(
    val settings: Settings?,
    val bookmarks: List<Bookmark>,
    val tabs: List<SavedTab>,
    /** Logins and site data: relative profile path -> file content. */
    val profile: Map<String, ByteArray> = emptyMap(),
)

/**
 * End-to-end encrypted transfer file. Format v2:
 * "VEILBAK2" + 16-byte salt + AES-256-GCM(key = PBKDF2-SHA256(password, salt, 600k), ZIP)
 * The ZIP holds backup.json and, optionally, profile/... (cookies, site storage, permissions).
 * The file is useless without the password, wherever it is stored or sent.
 * v1 files ("VEILBAK1", JSON only) can still be imported.
 */
object Backup {
    private val MAGIC1 = "VEILBAK1".toByteArray()
    private val MAGIC2 = "VEILBAK2".toByteArray()
    private const val ITER_V1 = 200_000
    private const val ITER_V2 = 600_000

    fun export(password: String, content: BackupContent, profileFiles: Map<String, java.io.File> = emptyMap()): ByteArray {
        val json = JSONObject()
            .put("format", 2)
            .put("created", System.currentTimeMillis())
            .put("app", "Veil Browser")
        content.settings?.let { json.put("settings", it.toJson()) }
        json.put("bookmarks", JSONArray().apply { content.bookmarks.forEach { put(it.toJson()) } })
        json.put("tabs", JSONArray().apply { content.tabs.forEach { put(it.toJson()) } })
        json.put("hasProfile", profileFiles.isNotEmpty())
        val zipBytes = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(zipBytes).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("backup.json"))
            zip.write(json.toString().toByteArray())
            zip.closeEntry()
            profileFiles.forEach { (rel, f) ->
                val data = runCatching { f.readBytes() }.getOrNull() ?: return@forEach
                zip.putNextEntry(java.util.zip.ZipEntry("profile/$rel"))
                zip.write(data)
                zip.closeEntry()
            }
        }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val key = Vault.derive(password, salt, ITER_V2)
        return MAGIC2 + salt + Aes.encrypt(key, zipBytes.toByteArray())
    }

    sealed class Result {
        class Ok(val content: BackupContent) : Result()
        data object WrongPassword : Result()
        data object NotABackup : Result()
    }

    /** Never throws: damaged files are reported as [Result.NotABackup]. */
    fun import(password: String, data: ByteArray): Result = try {
        importUnchecked(password, data)
    } catch (e: Exception) {
        Result.NotABackup
    } catch (e: OutOfMemoryError) {
        Result.NotABackup
    }

    private const val MAX_UNPACKED = 400L * 1024 * 1024

    private fun importUnchecked(password: String, data: ByteArray): Result {
        if (data.size < 8 + 16 + 28) return Result.NotABackup
        val magic = data.copyOfRange(0, 8)
        val v2 = magic.contentEquals(MAGIC2)
        if (!v2 && !magic.contentEquals(MAGIC1)) return Result.NotABackup
        val salt = data.copyOfRange(8, 24)
        val blob = data.copyOfRange(24, data.size)
        val plain = try {
            Aes.decrypt(Vault.derive(password, salt, if (v2) ITER_V2 else ITER_V1), blob)
        } catch (e: Exception) {
            return Result.WrongPassword
        }
        var jsonText: String? = null
        val profile = linkedMapOf<String, ByteArray>()
        if (v2) {
            java.util.zip.ZipInputStream(plain.inputStream()).use { zip ->
                var total = 0L
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    val bytes = zip.readBytes()
                    total += bytes.size
                    if (total > MAX_UNPACKED) return Result.NotABackup
                    when {
                        e.name == "backup.json" -> jsonText = String(bytes)
                        e.name.startsWith("profile/") && !e.name.contains("..") -> profile[e.name.removePrefix("profile/")] = bytes
                    }
                }
            }
        } else jsonText = String(plain)
        val o = JSONObject(jsonText ?: return Result.NotABackup)
        val settings = o.optJSONObject("settings")?.let { Settings.fromJson(it) }
        val bm = o.optJSONArray("bookmarks") ?: JSONArray()
        val tabs = o.optJSONArray("tabs") ?: JSONArray()
        return Result.Ok(BackupContent(
            settings,
            (0 until bm.length()).mapNotNull { runCatching { Bookmark.fromJson(bm.getJSONObject(it)) }.getOrNull() },
            (0 until tabs.length()).mapNotNull { runCatching { SavedTab.fromJson(tabs.getJSONObject(it)) }.getOrNull() },
            profile,
        ))
    }

    // ---------- Bookmarks as HTML (works with Chrome, Brave, Firefox, Edge) ----------

    fun bookmarksToHtml(list: List<Bookmark>): String = buildString {
        append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
        append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
        append("<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n")
        list.forEach {
            append("    <DT><A HREF=\"").append(esc(it.url)).append("\" ADD_DATE=\"").append(it.created / 1000)
                .append("\">").append(esc(it.title)).append("</A>\n")
        }
        append("</DL><p>\n")
    }

    fun bookmarksFromHtml(html: String): List<Bookmark> {
        val re = Regex("<A\\s[^>]*HREF\\s*=\\s*\"([^\"]+)\"[^>]*>(.*?)</A>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        return re.findAll(html).mapNotNull { m ->
            val url = unesc(m.groupValues[1]).trim()
            if (!(url.startsWith("http://") || url.startsWith("https://"))) return@mapNotNull null
            val title = unesc(m.groupValues[2].replace(Regex("<[^>]+>"), "")).trim().ifBlank { url }
            Bookmark(title = title, url = url)
        }.toList()
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun unesc(s: String) = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString()
}
