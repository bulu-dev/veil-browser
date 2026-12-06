package dev.bulu.veil.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bulu.veil.MainActivity
import dev.bulu.veil.security.AppLock
import kotlinx.coroutines.delay

/** New PINs need 6+ digits; unlocking still accepts the 4-digit PINs of Veil 0.1.0. */
const val PIN_MIN = 6
const val PIN_MIN_UNLOCK = 4
const val PIN_MAX = 12

/** Rejects PINs that are among the first ones anybody would try. */
fun isWeakPin(pin: String): Boolean {
    if (pin.toSet().size <= 1) return true
    val digits = pin.map { it - '0' }
    val steps = digits.zipWithNext { a, b -> (b - a + 10) % 10 }.toSet()
    if (steps == setOf(1) || steps == setOf(9)) return true // 123456, 987654, 890123
    for (len in 1..pin.length / 2) {
        if (pin.length % len == 0 && pin.chunked(len).toSet().size == 1) return true // 121212, 123123
    }
    if (pin.chunked(2).all { it.length == 2 && it[0] == it[1] } && pin.length >= 4) return true // 112233
    return pin in setOf("159753", "147258", "123321", "696969", "102030", "112358", "314159", "142536", "753951", "258456")
}

@Composable
fun SetupScreen(activity: MainActivity) {
    val b = activity.browser
    var step by remember { mutableStateOf(0) } // 0 intro, 1 create, 2 confirm
    var first by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }

    LaunchedEffect(creating) {
        if (!creating) return@LaunchedEffect
        val key = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { b.lock.createVault(pin) }.getOrNull() }
        if (key != null) b.lock.unlockWith(key) else { error = "Could not create the key store on this device."; pin = ""; first = ""; step = 1 }
        creating = false
    }

    LockScaffold {
        if (creating) {
            Text("Setting up encryption…", style = MaterialTheme.typography.titleMedium)
        } else if (step == 0) {
            Icon(Icons.Filled.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text("Welcome to Veil", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(16.dp))
            Text(
                "Veil is always private: no history, ads and trackers blocked.\n\n" +
                    "Your open tabs and logins stay where you left them, encrypted and locked behind a PIN " +
                    "(and your fingerprint, if you like).\n\n" +
                    "Important: if you forget the PIN, nobody can recover your tabs, not even you. " +
                    "The only way back in is erasing everything.",
                textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.widthIn(max = 420.dp),
            )
            Spacer(Modifier.height(32.dp))
            androidx.compose.material3.Button(onClick = { step = 1 }) { Text("Create PIN") }
        } else {
            Text(if (step == 1) "Create a PIN" else "Confirm your PIN", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(
                error.ifEmpty { if (step == 1) "$PIN_MIN to $PIN_MAX digits" else "Enter the same PIN again" },
                color = if (error.isNotEmpty()) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            PinDots(pin.length)
            Spacer(Modifier.height(24.dp))
            Keypad(
                onDigit = { if (pin.length < PIN_MAX) { pin += it; error = "" } },
                onDelete = { pin = pin.dropLast(1) },
                okEnabled = pin.length >= PIN_MIN,
                onOk = {
                    if (step == 1) {
                        if (isWeakPin(pin)) {
                            error = "Too easy to guess. Try another PIN."; pin = ""
                        } else { first = pin; pin = ""; step = 2 }
                    } else if (pin == first) {
                        creating = true
                    } else {
                        error = "PINs did not match. Start again."; pin = ""; first = ""; step = 1
                    }
                },
            )
        }
    }
}

@Composable
fun LockScreen(activity: MainActivity) {
    val b = activity.browser
    val settings = b.settings.value
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var lockout by remember { mutableLongStateOf(b.lock.lockoutRemaining()) }
    var confirmErase by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    val bio = remember { settings.biometric && b.lock.vault.hasBiometric && activity.biometricAvailable() }

    LaunchedEffect(lockout > 0) {
        while (lockout > 0) { delay(1000); lockout = b.lock.lockoutRemaining() }
    }
    LaunchedEffect(Unit) {
        if (bio && lockout == 0L) activity.biometricUnlock { if (it.isNotEmpty()) message = it }
    }
    LaunchedEffect(checking) {
        if (!checking) return@LaunchedEffect
        // PBKDF2 takes a moment; let the UI show the progress text first.
        delay(16)
        val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            b.lock.tryPin(pin, settings.wipeAfter)
        }
        when (r) {
            is AppLock.PinResult.Ok -> b.lock.unlockWith(r.key)
            AppLock.PinResult.Wiped -> b.wipeEverything(true)
            else -> {}
        }
        pin = ""
        checking = false
        message = when (r) {
            is AppLock.PinResult.Ok, AppLock.PinResult.Wiped -> ""
            is AppLock.PinResult.Wrong -> {
                val left = if (settings.wipeAfter > 0) "  ·  ${settings.wipeAfter - r.attempts} tries before everything is erased" else ""
                "Wrong PIN$left"
            }
            is AppLock.PinResult.LockedOut -> { lockout = r.millis; "Too many wrong PINs" }
            AppLock.PinResult.KeyLost -> "This phone's security key was reset, so the data can no longer be decrypted. Use \"Forgot PIN?\" to erase and start fresh."
            is AppLock.PinResult.Error -> "Could not check the PIN (${r.message})"
        }
    }

    LockScaffold {
        Icon(Icons.Filled.Lock, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Text("Veil is locked", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        val info = when {
            lockout > 0 -> "Try again in ${(lockout + 999) / 1000} s"
            checking -> "Checking…"
            message.isNotEmpty() -> message
            else -> "Enter your PIN"
        }
        Text(info, color = if (message.isNotEmpty() || lockout > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp))
        Spacer(Modifier.height(24.dp))
        PinDots(pin.length)
        Spacer(Modifier.height(24.dp))
        Keypad(
            enabled = lockout == 0L && !checking,
            onDigit = { if (pin.length < PIN_MAX) { pin += it; message = "" } },
            onDelete = { pin = pin.dropLast(1) },
            okEnabled = pin.length >= PIN_MIN_UNLOCK,
            onOk = { checking = true },
            extra = if (bio) ({
                IconButton(onClick = { activity.biometricUnlock { if (it.isNotEmpty()) message = it } }, Modifier.size(72.dp)) {
                    Icon(Icons.Filled.Fingerprint, "Unlock with fingerprint", Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }) else null,
        )
        Spacer(Modifier.height(16.dp))
        TextButton(onClick = { confirmErase = true }) { Text("Forgot PIN?") }
    }

    if (confirmErase) {
        AlertDialog(
            onDismissRequest = { confirmErase = false },
            title = { Text("Erase everything?") },
            text = { Text("Without the PIN your data cannot be decrypted. You can erase all tabs, logins, bookmarks and downloads and start fresh. This cannot be undone.") },
            confirmButton = { TextButton(onClick = { confirmErase = false; b.wipeEverything(true) }) { Text("Erase", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmErase = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LockScaffold(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) { content() }
    }
}

@Composable
private fun PinDots(count: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.height(16.dp)) {
        val shown = maxOf(count, PIN_MIN)
        repeat(shown) { i ->
            Box(
                Modifier.size(14.dp).clip(CircleShape).background(
                    if (i < count) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                )
            )
        }
    }
}

@Composable
private fun Keypad(
    onDigit: (String) -> Unit, onDelete: () -> Unit, okEnabled: Boolean, onOk: () -> Unit,
    enabled: Boolean = true, extra: (@Composable () -> Unit)? = null,
) {
    val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        rows.forEach { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) { r.forEach { KeyButton(it, enabled) { onDigit(it) } } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                if (extra != null) extra() else IconButton(onClick = onDelete, enabled = enabled, modifier = Modifier.size(72.dp)) {
                    Icon(Icons.AutoMirrored.Filled.Backspace, "Delete")
                }
            }
            KeyButton("0", enabled) { onDigit("0") }
            Box(Modifier.size(72.dp), contentAlignment = Alignment.Center) {
                FilledIconButton(onClick = onOk, enabled = enabled && okEnabled, modifier = Modifier.size(64.dp),
                    colors = IconButtonDefaults.filledIconButtonColors()) { Text("OK", fontWeight = FontWeight.Bold) }
            }
        }
        if (extra != null) {
            Row(Modifier.fillMaxWidth().widthIn(max = 280.dp), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = onDelete, enabled = enabled) { Text("Delete") }
            }
        }
    }
}

@Composable
private fun KeyButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, enabled = enabled, shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.size(72.dp),
    ) {
        Box(contentAlignment = Alignment.Center) { Text(label, fontSize = 28.sp, fontWeight = FontWeight.Medium) }
    }
}
