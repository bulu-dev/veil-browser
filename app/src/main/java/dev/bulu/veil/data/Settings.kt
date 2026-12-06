package dev.bulu.veil.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class WebTheme { FOLLOW_APP, LIGHT, DARK }
enum class TrackingLevel { STANDARD, STRICT }
enum class CookiePolicy { BLOCK_CROSS_SITE, BLOCK_THIRD_PARTY, BLOCK_ALL, ALLOW_ALL }
enum class ExternalApps { ASK, NEVER }

data class SearchEngine(val id: String, val name: String, val template: String)

val SEARCH_ENGINES = listOf(
    SearchEngine("ddg", "DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    SearchEngine("brave", "Brave Search", "https://search.brave.com/search?q=%s"),
    SearchEngine("startpage", "Startpage", "https://www.startpage.com/do/search?q=%s"),
    SearchEngine("mojeek", "Mojeek", "https://www.mojeek.com/search?q=%s"),
    SearchEngine("qwant", "Qwant", "https://www.qwant.com/?q=%s"),
    SearchEngine("ecosia", "Ecosia", "https://www.ecosia.org/search?q=%s"),
    SearchEngine("google", "Google", "https://www.google.com/search?q=%s"),
    SearchEngine("bing", "Bing", "https://www.bing.com/search?q=%s"),
    SearchEngine("custom", "Custom", ""),
)

data class DohProvider(val id: String, val name: String, val uri: String)

val DOH_PROVIDERS = listOf(
    DohProvider("off", "Off (system DNS)", ""),
    DohProvider("quad9", "Quad9", "https://dns.quad9.net/dns-query"),
    DohProvider("mullvad", "Mullvad (ad blocking)", "https://adblock.dns.mullvad.net/dns-query"),
    DohProvider("cloudflare", "Cloudflare", "https://mozilla.cloudflare-dns.com/dns-query"),
    DohProvider("adguard", "AdGuard (ad blocking)", "https://dns.adguard-dns.com/dns-query"),
    DohProvider("custom", "Custom", ""),
)

/** Options shown in the UI with their values. */
val LOCK_DELAYS = listOf(0L to "Immediately", 15_000L to "After 15 seconds", 60_000L to "After 1 minute",
    300_000L to "After 5 minutes", 900_000L to "After 15 minutes")
val WIPE_AFTER = listOf(0 to "Never", 10 to "After 10 wrong PINs", 15 to "After 15 wrong PINs", 20 to "After 20 wrong PINs")
val AUTO_WIPE_DAYS = listOf(0 to "Never", 1 to "After 1 day unused", 7 to "After 7 days unused", 30 to "After 30 days unused")

/**
 * Non-secret preferences. Stored in plain SharedPreferences because some of them (theme, biometrics,
 * lock delay) are needed before the vault is unlocked. No browsing data lives here.
 */
data class Settings(
    // Look
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val webTheme: WebTheme = WebTheme.FOLLOW_APP,
    val toolbarBottom: Boolean = true,
    val textScale: Int = 100,
    val forceZoom: Boolean = true,
    // Search & start
    val searchEngine: String = "ddg",
    val customSearch: String = "",
    val homepage: String = "", // empty = Veil start page
    val openLinksInBackground: Boolean = false,
    // Lock
    val biometric: Boolean = false,
    val lockDelay: Long = 0L,
    val lockOnScreenOff: Boolean = true,
    val wipeAfter: Int = 0,
    val autoWipeDays: Int = 0,
    val hideFromScreenshots: Boolean = true,
    // Privacy
    val adBlock: Boolean = true,
    val tracking: TrackingLevel = TrackingLevel.STRICT,
    val cookies: CookiePolicy = CookiePolicy.BLOCK_CROSS_SITE,
    val httpsOnly: Boolean = true,
    val doh: String = "quad9",
    val customDoh: String = "",
    val gpc: Boolean = true,
    val fingerprinting: Boolean = true,
    val stripTrackingParams: Boolean = true,
    val safeBrowsing: Boolean = false,
    val incognitoKeyboard: Boolean = true,
    // Content
    val javascript: Boolean = true,
    val blockAutoplay: Boolean = true,
    val blockPopups: Boolean = true,
    val externalApps: ExternalApps = ExternalApps.ASK,
    val desktopDefault: Boolean = false,
    // Updates
    val checkUpdates: Boolean = true,
) {
    fun searchUrl(query: String): String {
        val t = if (searchEngine == "custom" && customSearch.contains("%s")) customSearch
        else (SEARCH_ENGINES.firstOrNull { it.id == searchEngine && it.template.isNotEmpty() } ?: SEARCH_ENGINES[0]).template
        return t.replace("%s", android.net.Uri.encode(query))
    }

    fun dohUri(): String = if (doh == "custom") customDoh else DOH_PROVIDERS.firstOrNull { it.id == doh }?.uri ?: ""

    fun toJson(): JSONObject = JSONObject().apply {
        put("theme", theme.name); put("dynamicColor", dynamicColor); put("webTheme", webTheme.name)
        put("toolbarBottom", toolbarBottom); put("textScale", textScale); put("forceZoom", forceZoom)
        put("searchEngine", searchEngine); put("customSearch", customSearch); put("homepage", homepage)
        put("openLinksInBackground", openLinksInBackground)
        put("biometric", biometric); put("lockDelay", lockDelay); put("lockOnScreenOff", lockOnScreenOff)
        put("wipeAfter", wipeAfter); put("autoWipeDays", autoWipeDays); put("hideFromScreenshots", hideFromScreenshots)
        put("adBlock", adBlock); put("tracking", tracking.name); put("cookies", cookies.name)
        put("httpsOnly", httpsOnly); put("doh", doh); put("customDoh", customDoh); put("gpc", gpc)
        put("fingerprinting", fingerprinting); put("stripTrackingParams", stripTrackingParams)
        put("safeBrowsing", safeBrowsing); put("incognitoKeyboard", incognitoKeyboard)
        put("javascript", javascript); put("blockAutoplay", blockAutoplay); put("blockPopups", blockPopups)
        put("externalApps", externalApps.name); put("desktopDefault", desktopDefault)
        put("checkUpdates", checkUpdates); put("v", 2)
    }

    companion object {
        private inline fun <reified E : Enum<E>> JSONObject.enum(key: String, def: E): E =
            optString(key, def.name).let { v -> enumValues<E>().firstOrNull { it.name == v } ?: def }

        /** Missing keys keep defaults, so old backups and new versions stay compatible. */
        fun fromJson(o: JSONObject, base: Settings = Settings()): Settings = Settings(
            theme = o.enum("theme", base.theme),
            dynamicColor = o.optBoolean("dynamicColor", base.dynamicColor),
            webTheme = o.enum("webTheme", base.webTheme),
            toolbarBottom = o.optBoolean("toolbarBottom", base.toolbarBottom),
            textScale = o.optInt("textScale", base.textScale).coerceIn(50, 200),
            forceZoom = o.optBoolean("forceZoom", base.forceZoom),
            searchEngine = o.optString("searchEngine", base.searchEngine),
            customSearch = o.optString("customSearch", base.customSearch),
            homepage = o.optString("homepage", base.homepage),
            openLinksInBackground = o.optBoolean("openLinksInBackground", base.openLinksInBackground),
            biometric = o.optBoolean("biometric", base.biometric),
            lockDelay = o.optLong("lockDelay", base.lockDelay),
            lockOnScreenOff = o.optBoolean("lockOnScreenOff", base.lockOnScreenOff),
            wipeAfter = o.optInt("wipeAfter", base.wipeAfter),
            autoWipeDays = o.optInt("autoWipeDays", base.autoWipeDays),
            hideFromScreenshots = o.optBoolean("hideFromScreenshots", base.hideFromScreenshots),
            adBlock = o.optBoolean("adBlock", base.adBlock),
            tracking = o.enum("tracking", base.tracking),
            cookies = o.enum("cookies", base.cookies),
            httpsOnly = o.optBoolean("httpsOnly", base.httpsOnly),
            doh = o.optString("doh", base.doh),
            customDoh = o.optString("customDoh", base.customDoh),
            gpc = o.optBoolean("gpc", base.gpc),
            fingerprinting = o.optBoolean("fingerprinting", base.fingerprinting),
            stripTrackingParams = o.optBoolean("stripTrackingParams", base.stripTrackingParams),
            safeBrowsing = o.optBoolean("safeBrowsing", base.safeBrowsing),
            incognitoKeyboard = o.optBoolean("incognitoKeyboard", base.incognitoKeyboard),
            javascript = o.optBoolean("javascript", base.javascript),
            blockAutoplay = o.optBoolean("blockAutoplay", base.blockAutoplay),
            blockPopups = o.optBoolean("blockPopups", base.blockPopups),
            externalApps = o.enum("externalApps", base.externalApps),
            desktopDefault = o.optBoolean("desktopDefault", base.desktopDefault),
            checkUpdates = o.optBoolean("checkUpdates", base.checkUpdates),
        )
    }
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("veil_settings", Context.MODE_PRIVATE)
    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<Settings> = _flow
    val value: Settings get() = _flow.value

    private fun load(): Settings {
        val o = prefs.getString("json", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return Settings()
        // v2 (Veil 0.3): address bar moved to the bottom and Veil colors became the default.
        if (o.optInt("v", 1) < 2) { o.put("toolbarBottom", true); o.put("dynamicColor", false); o.put("v", 2) }
        return runCatching { Settings.fromJson(o) }.getOrNull() ?: Settings()
    }

    fun update(block: (Settings) -> Settings) {
        val n = block(_flow.value)
        _flow.value = n
        prefs.edit().putString("json", n.toJson().toString()).apply()
    }

    fun replace(s: Settings) = update { s }

    fun reset() {
        prefs.edit().clear().apply()
        _flow.value = Settings()
    }
}
