package dev.bulu.veil

import dev.bulu.veil.data.Backup
import dev.bulu.veil.data.BackupContent
import dev.bulu.veil.data.Bookmark
import dev.bulu.veil.data.CookiePolicy
import dev.bulu.veil.data.SavedTab
import dev.bulu.veil.data.Settings
import dev.bulu.veil.data.ThemeMode
import dev.bulu.veil.security.Aes
import dev.bulu.veil.security.Vault
import dev.bulu.veil.update.Updater
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CoreTest {
    @Test
    fun aesRoundTripAndTamperDetection() {
        val key = ByteArray(32) { it.toByte() }
        val blob = Aes.encrypt(key, "secret tabs".toByteArray())
        assertEquals("secret tabs", String(Aes.decrypt(key, blob)))
        // Same plaintext twice must give different ciphertexts (fresh IV).
        assertFalse(blob.contentEquals(Aes.encrypt(key, "secret tabs".toByteArray())))
        blob[blob.size - 1] = (blob[blob.size - 1] + 1).toByte()
        try { Aes.decrypt(key, blob); fail("tampered data must not decrypt") } catch (_: Exception) {}
    }

    @Test
    fun pbkdf2IsDeterministicPerSalt() {
        val salt = ByteArray(16) { 7 }
        assertArrayEquals(Vault.derive("1234", salt, 1000), Vault.derive("1234", salt, 1000))
        assertFalse(Vault.derive("1234", salt, 1000).contentEquals(Vault.derive("1235", salt, 1000)))
    }

    @Test
    fun transferFileRoundTripWithLogins() {
        val dir = Files.createTempDirectory("veil").toFile()
        val cookies = File(dir, "cookies.sqlite").apply { writeBytes(ByteArray(5000) { (it % 251).toByte() }) }
        val ls = File(dir, "ls.sqlite").apply { writeText("localstorage") }
        val content = BackupContent(
            Settings(theme = ThemeMode.DARK, cookies = CookiePolicy.BLOCK_THIRD_PARTY, searchEngine = "brave"),
            listOf(Bookmark(title = "Example", url = "https://example.com")),
            listOf(SavedTab("t1", "https://a.example", "A", "{\"state\":1}", true, null)),
        )
        val bytes = Backup.export("correct horse battery", content,
            mapOf("cookies.sqlite" to cookies, "storage/default/https+++a.example/ls/data.sqlite" to ls))
        assertEquals("VEILBAK2", String(bytes.copyOfRange(0, 8)))
        // The file must not contain readable data.
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("example.com"))

        val r = Backup.import("correct horse battery", bytes)
        assertTrue(r is Backup.Result.Ok)
        val c = (r as Backup.Result.Ok).content
        assertEquals(ThemeMode.DARK, c.settings!!.theme)
        assertEquals(CookiePolicy.BLOCK_THIRD_PARTY, c.settings!!.cookies)
        assertEquals("brave", c.settings!!.searchEngine)
        assertEquals("https://example.com", c.bookmarks.single().url)
        assertEquals("{\"state\":1}", c.tabs.single().state)
        assertTrue(c.tabs.single().desktop)
        assertArrayEquals(cookies.readBytes(), c.profile["cookies.sqlite"])
        assertEquals("localstorage", String(c.profile["storage/default/https+++a.example/ls/data.sqlite"]!!))
        dir.deleteRecursively()
    }

    @Test
    fun transferFileRejectsWrongPasswordAndJunk() {
        val bytes = Backup.export("right password!", BackupContent(null, emptyList(), emptyList()))
        assertTrue(Backup.import("wrong password!", bytes) is Backup.Result.WrongPassword)
        assertTrue(Backup.import("x", "hello world, not a backup at all.....".toByteArray()) is Backup.Result.NotABackup)
    }

    @Test
    fun settingsJsonKeepsDefaultsForUnknownKeys() {
        val s = Settings(lockDelay = 60_000L, wipeAfter = 10, textScale = 130)
        assertEquals(s, Settings.fromJson(s.toJson()))
        val partial = Settings.fromJson(JSONObject().put("theme", "LIGHT").put("tracking", "NONSENSE"))
        assertEquals(ThemeMode.LIGHT, partial.theme)
        assertEquals(Settings().tracking, partial.tracking)
    }

    @Test
    fun versionCompare() {
        assertTrue(Updater.isNewer("0.2.0", "0.1.0"))
        assertTrue(Updater.isNewer("1.0", "0.9.9"))
        assertFalse(Updater.isNewer("0.1.0", "0.1.0"))
        assertFalse(Updater.isNewer("0.1.0", "0.1.1"))
    }

    @Test
    fun weakPins() {
        for (p in listOf("123456", "654321", "111111", "121212", "123123", "112233", "890123", "000000", "159753"))
            assertTrue(p, dev.bulu.veil.ui.isWeakPin(p))
        for (p in listOf("482915", "730264", "5918370"))
            assertFalse(p, dev.bulu.veil.ui.isWeakPin(p))
    }
}
