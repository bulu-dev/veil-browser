package dev.bulu.veil.browser

import android.content.Context
import android.util.Log
import dev.bulu.veil.data.CookiePolicy
import dev.bulu.veil.data.Settings
import dev.bulu.veil.data.ThemeMode
import dev.bulu.veil.data.TrackingLevel
import dev.bulu.veil.data.WebTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File

data class AdBlockInfo(val installed: Boolean, val enabled: Boolean, val version: String, val optionsUrl: String?)

/**
 * Owns the single GeckoRuntime and maps Veil settings onto Gecko.
 */
class Engine(private val context: Context) {
    private var _runtime: GeckoRuntime? = null
    val runtime: GeckoRuntime
        get() = _runtime ?: error("Engine not started")
    val started: Boolean get() = _runtime != null

    private val _adBlock = MutableStateFlow(AdBlockInfo(false, false, "", null))
    val adBlock: StateFlow<AdBlockInfo> = _adBlock
    private var uBlock: WebExtension? = null

    fun start(s: Settings, systemDark: Boolean) {
        if (_runtime != null) return
        // An imported profile (logins from another device) must be in place before Gecko starts.
        dev.bulu.veil.data.ProfileTransfer.applyPending(context)
        val builder = GeckoRuntimeSettings.Builder()
            .contentBlocking(buildContentBlocking(s))
            .javaScriptEnabled(s.javascript)
            .globalPrivacyControlEnabled(s.gpc)
            .preferredColorScheme(colorScheme(s, systemDark))
            .fontSizeFactor(s.textScale / 100f)
            .automaticFontSizeAdjustment(false)
            .forceUserScalableEnabled(s.forceZoom)
            .allowInsecureConnections(if (s.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL)
            .loginAutofillEnabled(false)
            .remoteDebuggingEnabled(false)
            .aboutConfigEnabled(false)
            .consoleOutput(false)
            .translationsOfferPopup(false)
            .extensionsWebAPIEnabled(false)
        val doh = s.dohUri()
        if (doh.isNotBlank()) {
            builder.trustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_ONLY)
            builder.trustedRecursiveResolverUri(doh)
        } else {
            builder.trustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_OFF)
        }
        val rt = GeckoRuntime.create(context, builder.build())
        rt.settings.setFingerprintingProtection(s.fingerprinting)
        _runtime = rt
        setupExtensions(s.adBlock)
    }

    private fun buildContentBlocking(s: Settings): ContentBlocking.Settings {
        val b = ContentBlocking.Settings.Builder()
            .antiTracking(antiTracking(s))
            .enhancedTrackingProtectionLevel(if (s.tracking == TrackingLevel.STRICT) ContentBlocking.EtpLevel.STRICT else ContentBlocking.EtpLevel.DEFAULT)
            .strictSocialTrackingProtection(s.tracking == TrackingLevel.STRICT)
            .cookieBehavior(cookieBehavior(s.cookies))
            .cookieBehaviorPrivateMode(cookieBehavior(s.cookies))
            .cookiePurging(true)
            .queryParameterStrippingEnabled(s.stripTrackingParams)
            .safeBrowsing(if (s.safeBrowsing) ContentBlocking.SafeBrowsing.DEFAULT else ContentBlocking.SafeBrowsing.NONE)
        return b.build()
    }

    private fun antiTracking(s: Settings): Int =
        if (s.tracking == TrackingLevel.STRICT) ContentBlocking.AntiTracking.STRICT else ContentBlocking.AntiTracking.DEFAULT

    private fun cookieBehavior(p: CookiePolicy) = when (p) {
        CookiePolicy.BLOCK_CROSS_SITE -> ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
        CookiePolicy.BLOCK_THIRD_PARTY -> ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY
        CookiePolicy.BLOCK_ALL -> ContentBlocking.CookieBehavior.ACCEPT_NONE
        CookiePolicy.ALLOW_ALL -> ContentBlocking.CookieBehavior.ACCEPT_ALL
    }

    fun colorScheme(s: Settings, systemDark: Boolean): Int = when (s.webTheme) {
        WebTheme.LIGHT -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
        WebTheme.DARK -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
        WebTheme.FOLLOW_APP -> when (s.theme) {
            ThemeMode.LIGHT -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            ThemeMode.DARK -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
            ThemeMode.SYSTEM -> if (systemDark) GeckoRuntimeSettings.COLOR_SCHEME_DARK else GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
        }
    }

    /** Applies everything that Gecko can change while running. */
    fun apply(s: Settings, systemDark: Boolean) {
        val rt = _runtime ?: return
        val g = rt.settings
        g.setJavaScriptEnabled(s.javascript)
        g.setGlobalPrivacyControl(s.gpc)
        g.setPreferredColorScheme(colorScheme(s, systemDark))
        g.setFontSizeFactor(s.textScale / 100f)
        g.setForceUserScalableEnabled(s.forceZoom)
        g.setAllowInsecureConnections(if (s.httpsOnly) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL)
        g.setFingerprintingProtection(s.fingerprinting)
        val doh = s.dohUri()
        if (doh.isNotBlank()) {
            g.setTrustedRecursiveResolverUri(doh)
            g.setTrustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_ONLY)
        } else {
            g.setTrustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_OFF)
        }
        val cb = g.contentBlocking
        cb.setAntiTracking(antiTracking(s))
        cb.setEnhancedTrackingProtectionLevel(if (s.tracking == TrackingLevel.STRICT) ContentBlocking.EtpLevel.STRICT else ContentBlocking.EtpLevel.DEFAULT)
        cb.setStrictSocialTrackingProtection(s.tracking == TrackingLevel.STRICT)
        cb.setCookieBehavior(cookieBehavior(s.cookies))
        cb.setCookieBehaviorPrivateMode(cookieBehavior(s.cookies))
        cb.setQueryParameterStrippingEnabled(s.stripTrackingParams)
        cb.setSafeBrowsing(if (s.safeBrowsing) ContentBlocking.SafeBrowsing.DEFAULT else ContentBlocking.SafeBrowsing.NONE)
        setAdBlockEnabled(s.adBlock)
    }

    // ---------------- uBlock Origin ----------------

    private fun setupExtensions(enabled: Boolean) {
        val ctl = runtime.webExtensionController
        ctl.promptDelegate = object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension, permissions: Array<out String>, origins: Array<out String>,
                dataCollection: Array<out String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse> =
                // Only our bundled uBlock Origin is ever installed.
                GeckoResult.fromValue(WebExtension.PermissionPromptResponse(extension.id == UBO_ID, true, false))

            override fun onUpdatePrompt(
                extension: WebExtension, newPermissions: Array<out String>, newOrigins: Array<out String>,
                newDataCollection: Array<out String>,
            ) = GeckoResult.allow()
        }
        ctl.list().accept({ list ->
            val existing = list?.firstOrNull { it.id == UBO_ID }
            if (existing != null) {
                onUbo(existing)
                if (!enabled) setAdBlockEnabled(false)
                maybeUpdate(existing)
            } else {
                installBundled(enabled)
            }
        }, { e -> Log.w(TAG, "extension list failed", e) })
    }

    private fun installBundled(enabled: Boolean) {
        val f = File(context.cacheDir, "ublock_origin.xpi")
        Thread {
            runCatching { context.assets.open("ublock_origin.xpi").use { input -> f.outputStream().use { input.copyTo(it) } } }
            android.os.Handler(android.os.Looper.getMainLooper()).post { installFile(f, enabled) }
        }.start()
    }

    private fun installFile(f: File, enabled: Boolean) {
        runtime.webExtensionController.install("file://" + f.absolutePath).accept({ ext ->
            f.delete()
            if (ext != null) {
                onUbo(ext)
                if (!enabled) setAdBlockEnabled(false)
            }
        }, { e ->
            Log.w(TAG, "uBO install failed", e)
            f.delete()
        })
    }

    private fun maybeUpdate(ext: WebExtension) {
        val prefs = context.getSharedPreferences("veil_engine", Context.MODE_PRIVATE)
        val last = prefs.getLong("ubo_update", 0L)
        if (System.currentTimeMillis() - last < 24L * 3600_000L) return
        prefs.edit().putLong("ubo_update", System.currentTimeMillis()).apply()
        runtime.webExtensionController.update(ext).accept({ updated -> if (updated != null) onUbo(updated) }, { })
    }

    private fun onUbo(ext: WebExtension) {
        uBlock = ext
        _adBlock.value = AdBlockInfo(true, ext.metaData.enabled, ext.metaData.version, ext.metaData.optionsPageUrl)
    }

    fun setAdBlockEnabled(on: Boolean) {
        val ext = uBlock ?: return
        if (ext.metaData.enabled == on) return
        val ctl = runtime.webExtensionController
        val r = if (on) ctl.enable(ext, WebExtensionController.EnableSource.USER)
        else ctl.disable(ext, WebExtensionController.EnableSource.USER)
        r.accept({ e -> if (e != null) onUbo(e) }, { })
    }

    companion object {
        const val UBO_ID = "uBlock0@raymondhill.net"
        private const val TAG = "VeilEngine"
    }
}
