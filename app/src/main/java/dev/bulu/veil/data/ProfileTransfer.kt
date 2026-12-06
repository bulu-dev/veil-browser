package dev.bulu.veil.data

import android.content.Context
import java.io.File

/**
 * Moves logins (cookies, site storage, site permissions) between devices by copying the relevant
 * files of the GeckoView profile. Gecko cannot swap its profile while running, so an import is
 * staged in a private folder and applied on the next start, before the engine starts.
 */
object ProfileTransfer {
    /** Files and folders (relative to the profile) that hold logins and site data. */
    private val FILES = listOf(
        "cookies.sqlite", "cookies.sqlite-wal",
        "permissions.sqlite", "permissions.sqlite-wal",
        "webappsstore.sqlite", "webappsstore.sqlite-wal",
        "storage.sqlite", "storage.sqlite-wal",
        "cert_override.txt", "SiteSecurityServiceState.bin",
        "content-prefs.sqlite",
    )
    private val DIRS = listOf("storage/default", "storage/permanent")
    const val MAX_BYTES = 200L * 1024 * 1024

    fun profileDir(context: Context): File? {
        val root = File(context.filesDir, "mozilla")
        if (!root.isDirectory) return null
        return root.walkTopDown().maxDepth(3).firstOrNull { it.isDirectory && (File(it, "prefs.js").exists() || File(it, "times.json").exists()) }
    }

    /** Relative path -> file. Skips extension storage (extension ids differ per install). */
    fun collect(context: Context): Map<String, File> {
        val p = profileDir(context) ?: return emptyMap()
        val out = linkedMapOf<String, File>()
        FILES.forEach { n -> File(p, n).takeIf { it.isFile }?.let { out[n] = it } }
        DIRS.forEach { d ->
            val dir = File(p, d)
            if (dir.isDirectory) dir.walkTopDown().filter { it.isFile }.forEach { f ->
                val rel = f.relativeTo(p).invariantSeparatorsPath
                if (!rel.contains("moz-extension") && !f.name.endsWith("-shm") && !f.name.endsWith(".lock")) out[rel] = f
            }
        }
        return out
    }

    fun size(files: Map<String, File>) = files.values.sumOf { it.length() }

    private fun pendingDir(context: Context) = File(context.filesDir, "pending_profile")

    fun hasPending(context: Context) = pendingDir(context).isDirectory

    /** Stores imported files until the next start. Paths are validated against zip-slip. */
    fun stage(context: Context, entries: Map<String, ByteArray>) {
        val dir = pendingDir(context)
        dir.deleteRecursively()
        dir.mkdirs()
        entries.forEach { (rel, data) ->
            val f = File(dir, rel)
            if (!f.canonicalPath.startsWith(dir.canonicalPath + File.separator)) return@forEach
            f.parentFile?.mkdirs()
            f.writeBytes(data)
        }
    }

    /** Call before GeckoRuntime is created. Replaces login data with the staged import. */
    fun applyPending(context: Context) {
        val pending = pendingDir(context)
        if (!pending.isDirectory) return
        val profile = profileDir(context)
        if (profile == null) {
            // Engine never ran on this device: keep the files staged until a profile exists.
            return
        }
        runCatching {
            // Remove the current login data so nothing old mixes with the imported state.
            FILES.forEach { File(profile, it).delete() }
            FILES.forEach { File(profile, "$it-shm").delete(); File(profile, "$it-wal").delete() }
            DIRS.forEach { d ->
                File(profile, d).listFiles()?.filter { !it.name.contains("moz-extension") }?.forEach { it.deleteRecursively() }
            }
            pending.walkTopDown().filter { it.isFile }.forEach { f ->
                val target = File(profile, f.relativeTo(pending).invariantSeparatorsPath)
                target.parentFile?.mkdirs()
                f.copyTo(target, overwrite = true)
            }
        }
        pending.deleteRecursively()
    }
}
