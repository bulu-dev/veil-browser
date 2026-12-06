package dev.bulu.veil

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import dev.bulu.veil.browser.VeilGeckoView
import dev.bulu.veil.security.Vault
import dev.bulu.veil.ui.VeilRoot
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    lateinit var browser: Browser
    lateinit var geckoView: VeilGeckoView
    private var attachedSessionTab: String? = null

    private var fileCallback: ((List<Uri>?) -> Unit)? = null
    private var permCallback: ((Boolean) -> Unit)? = null

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        fileCallback?.invoke(uris); fileCallback = null
    }
    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        fileCallback?.invoke(uri?.let { listOf(it) }); fileCallback = null
    }
    private val requestPerms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        permCallback?.invoke(res.values.all { it }); permCallback = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        browser = VeilApp.browser(this)
        geckoView = VeilGeckoView(this).apply { coverUntilFirstPaint(0x00000000) }

        browser.activityProvider = { this }
        browser.filePicker = { mimes, multiple, cb ->
            fileCallback = cb
            if (multiple) pickFiles.launch(mimes) else pickFile.launch(mimes)
        }
        browser.permissionRequester = { perms, cb ->
            val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isEmpty()) cb(true) else {
                permCallback = cb
                browser.lock.suppressLockFor(60_000)
                requestPerms.launch(missing.toTypedArray())
            }
        }
        browser.tabs.onSelectionChanged = { attachSelected() }
        browser.tabs.onBeforeSessionClose = { s -> if (geckoView.session === s) geckoView.releaseSession() }

        lifecycleScope.launch {
            browser.settings.flow.collect { s ->
                applySecureFlag(s.hideFromScreenshots)
                geckoView.incognitoKeyboard = s.incognitoKeyboard
                browser.engine.apply(s, browser.systemDark())
            }
        }

        setContent { VeilRoot(this) }
        if (savedInstanceState == null) browser.handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        browser.handleIntent(intent)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        browser.engine.apply(browser.settings.value, browser.systemDark())
    }

    override fun onDestroy() {
        if (browser.activityProvider?.invoke() === this) {
            browser.activityProvider = null
            browser.filePicker = null
            browser.permissionRequester = null
            browser.tabs.onSelectionChanged = null
            browser.tabs.onBeforeSessionClose = null
        }
        // Pending pickers can never answer after the activity is gone.
        fileCallback?.invoke(null); fileCallback = null
        permCallback?.invoke(false); permCallback = null
        geckoView.releaseSession()
        super.onDestroy()
    }

    private fun applySecureFlag(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!on)
    }

    /** Puts the selected tab's session into the single GeckoView. */
    fun attachSelected() {
        val tab = browser.tabs.selected
        val unlocked = browser.lock.dek != null
        // Never hand an unopened session to GeckoView: it would open it with a second default runtime.
        val session = (if (unlocked && tab != null && !tab.isHome && !tab.crashed) browser.tabs.ensureSession(tab) else null)
            ?.takeIf { it.isOpen }
        if (geckoView.session === session) return
        if (geckoView.session != null) geckoView.releaseSession()
        if (session != null) {
            geckoView.setSession(session)
            attachedSessionTab = tab?.id
        } else attachedSessionTab = null
    }

    fun detachSession() {
        if (geckoView.session != null) geckoView.releaseSession()
        attachedSessionTab = null
    }

    fun setFullScreen(on: Boolean) {
        val c = WindowInsetsControllerCompat(window, window.decorView)
        if (on) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else c.show(WindowInsetsCompat.Type.systemBars())
    }

    fun setLightStatusBar(light: Boolean) {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }

    /** Captures a small preview of the visible page for the tab overview (kept in memory only). */
    fun captureThumbnail() {
        val tab = browser.tabs.selected ?: return
        if (geckoView.session == null || tab.isHome) return
        geckoView.capturePixels().accept({ bmp ->
            if (bmp != null && bmp.width > 0) {
                val w = 360
                val scaled = Bitmap.createScaledBitmap(bmp, w, (bmp.height * w / bmp.width).coerceAtLeast(1), true)
                tab.thumbnail = Bitmap.createBitmap(scaled, 0, 0, w, scaled.height.coerceAtMost(480))
            }
        }, { })
    }

    /** Restarts the process (needed after importing logins, which Gecko only reads on start). */
    fun restartApp() {
        browser.saveNow()
        val i = Intent.makeRestartActivityTask(android.content.ComponentName(this, MainActivity::class.java))
        val pi = android.app.PendingIntent.getActivity(this, 1, i,
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_CANCEL_CURRENT)
        val am = getSystemService(ALARM_SERVICE) as android.app.AlarmManager
        am.set(android.app.AlarmManager.RTC, System.currentTimeMillis() + 400, pi)
        finishAffinity()
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    // ---------------- Biometrics ----------------

    fun biometricAvailable(): Boolean =
        BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    fun biometricUnlock(onError: (String) -> Unit) {
        when (val bc = browser.lock.vault.bioDecryptCipher()) {
            is Vault.BioCipher.Ok -> prompt("Unlock Veil", bc.cipher, onError) { c ->
                val key = browser.lock.vault.finishBioUnlock(c)
                if (key != null) browser.lock.unlockWith(key) else onError("Fingerprint unlock failed. Use your PIN.")
            }
            Vault.BioCipher.Invalidated -> {
                browser.settings.update { it.copy(biometric = false) }
                onError("Fingerprints changed on this device. Enter your PIN and turn fingerprint unlock on again.")
            }
            Vault.BioCipher.Unavailable -> onError("Fingerprint unlock is not available. Use your PIN.")
        }
    }

    fun biometricEnroll(done: (Boolean) -> Unit) {
        // Copy: locking zeroes the live key array in place.
        val dek = browser.lock.dek?.copyOf() ?: return done(false)
        val cipher = browser.lock.vault.bioEncryptCipher() ?: return done(false)
        prompt("Turn on fingerprint unlock", cipher, { done(false) }) { c ->
            if (browser.lock.dek == null) { dek.fill(0); done(false); return@prompt }
            browser.lock.vault.finishBioEnroll(c, dek)
            dek.fill(0)
            browser.settings.update { it.copy(biometric = true) }
            done(true)
        }
    }

    private fun prompt(title: String, cipher: javax.crypto.Cipher, onError: (String) -> Unit, onOk: (javax.crypto.Cipher) -> Unit) {
        val p = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val c = result.cryptoObject?.cipher
                if (c != null) onOk(c) else onError("Fingerprint unlock failed.")
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (errorCode != BiometricPrompt.ERROR_USER_CANCELED && errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                    errorCode != BiometricPrompt.ERROR_CANCELED) onError(errString.toString())
                else onError("")
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setNegativeButtonText("Use PIN")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        p.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }
}
