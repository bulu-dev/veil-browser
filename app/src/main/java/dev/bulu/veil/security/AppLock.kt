package dev.bulu.veil.security

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class LockState { NEEDS_SETUP, LOCKED, UNLOCKED }

/**
 * Holds the unlocked data key and decides when the app locks.
 */
class AppLock(context: Context) {
    val vault = Vault(context)
    private val prefs = context.getSharedPreferences("veil_lock", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(if (vault.isSetUp) LockState.LOCKED else LockState.NEEDS_SETUP)
    val state: StateFlow<LockState> = _state

    /** Data key; only non-null while unlocked. */
    var dek: ByteArray? = null
        private set

    private var backgroundSince = 0L
    private var suppressUntil = 0L

    /** Listeners run right before the key is dropped (to flush encrypted state) and after unlock. */
    var onBeforeLock: (() -> Unit)? = null
    var onUnlocked: (() -> Unit)? = null

    val failedAttempts: Int get() = prefs.getInt("fails", 0)

    /** Wall-clock based so it survives restarts; returns remaining millis. */
    fun lockoutRemaining(): Long {
        val until = prefs.getLong("lockout_until", 0L)
        return (until - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    /** Slow (PBKDF2 + Keystore): call off the main thread, then [unlockWith] the key on the main thread. */
    fun createVault(pin: String): ByteArray {
        prefs.edit().putInt("fails", 0).putLong("lockout_until", 0L).apply()
        return vault.setup(pin)
    }

    sealed class PinResult {
        class Ok(val key: ByteArray) : PinResult()
        data class Wrong(val attempts: Int) : PinResult()
        data class LockedOut(val millis: Long) : PinResult()
        data object Wiped : PinResult()
        /** The Keystore key of this device is gone (e.g. after a system reset of credentials). */
        data object KeyLost : PinResult()
        data class Error(val message: String) : PinResult()
    }

    /**
     * Slow (PBKDF2): call off the main thread, then [unlockWith] the key on the main thread.
     * wipeAfter = 0 disables the wipe; [PinResult.Wiped] means the caller must erase all data now.
     */
    fun tryPin(pin: String, wipeAfter: Int): PinResult {
        lockoutRemaining().let { if (it > 0) return PinResult.LockedOut(it) }
        val key = try {
            vault.unlockWithPin(pin)
        } catch (e: Vault.KeyLostException) {
            return PinResult.KeyLost
        } catch (e: Exception) {
            return PinResult.Error(e.message ?: e.javaClass.simpleName)
        }
        if (key != null) return PinResult.Ok(key)
        val fails = failedAttempts + 1
        prefs.edit().putInt("fails", fails).apply()
        if (wipeAfter in 1..fails) return PinResult.Wiped
        if (fails >= 5) {
            val secs = (30L shl (fails - 5).coerceAtMost(5)).coerceAtMost(900L)
            prefs.edit().putLong("lockout_until", System.currentTimeMillis() + secs * 1000).apply()
            return PinResult.LockedOut(secs * 1000)
        }
        return PinResult.Wrong(fails)
    }

    fun unlockWith(key: ByteArray) {
        dek = key
        prefs.edit().putInt("fails", 0).putLong("lockout_until", 0L).apply()
        _state.value = LockState.UNLOCKED
        onUnlocked?.invoke()
    }

    fun lock() {
        if (_state.value != LockState.UNLOCKED) return
        onBeforeLock?.invoke()
        dek?.fill(0)
        dek = null
        _state.value = LockState.LOCKED
    }

    fun resetToSetup() {
        dek?.fill(0)
        dek = null
        prefs.edit().clear().apply()
        _state.value = LockState.NEEDS_SETUP
    }

    /** Opening a file picker, share sheet, installer... should not lock the app on return. */
    fun suppressLockFor(millis: Long = 120_000L) {
        suppressUntil = SystemClock.elapsedRealtime() + millis
    }

    fun onAppBackground(delayMillis: Long) {
        backgroundSince = SystemClock.elapsedRealtime()
        if (delayMillis == 0L && backgroundSince >= suppressUntil) lock()
    }

    /** Screen turned off: always lock unless a picker/installer is open. */
    fun onScreenOff() {
        if (SystemClock.elapsedRealtime() >= suppressUntil) lock()
    }

    /** delayMillis: 0 = lock immediately on leaving the app. */
    fun onAppForeground(delayMillis: Long) {
        if (_state.value != LockState.UNLOCKED || backgroundSince == 0L) return
        val now = SystemClock.elapsedRealtime()
        val suppressed = now < suppressUntil
        suppressUntil = 0L
        if (!suppressed && now - backgroundSince >= delayMillis) lock()
        backgroundSince = 0L
    }
}
