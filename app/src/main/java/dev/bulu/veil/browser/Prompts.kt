package dev.bulu.veil.browser

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import dev.bulu.veil.Browser
import dev.bulu.veil.ui.ChoiceItem
import dev.bulu.veil.ui.UiDialog
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse
import java.util.Calendar
import java.util.Locale

/** Turns Gecko prompts (alert, confirm, select, file upload...) into Veil dialogs. */
class PromptHandler(private val b: Browser) {
    private val main = Handler(Looper.getMainLooper())

    private fun host(uri: String?): String = runCatching { Uri.parse(uri).host }.getOrNull() ?: "This page"

    /** Shows the dialog and removes it again if the page cancels the prompt. */
    private fun show(prompt: PromptDelegate.BasePrompt, d: UiDialog) {
        prompt.delegate = object : PromptDelegate.PromptInstanceDelegate {
            override fun onPromptDismiss(p: PromptDelegate.BasePrompt) {
                main.post { d.closedByPage = true; b.dialogs.remove(d) }
            }
        }
        b.dialogs.add(d)
    }

    fun forTab(tab: Tab): PromptDelegate = object : PromptDelegate {
        private val site get() = host(tab.url)

        override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt): GeckoResult<PromptResponse> {
            val r = GeckoResult<PromptResponse>()
            show(prompt, UiDialog.Message(site, prompt.message ?: "", onConfirm = { r.complete(prompt.dismiss()) },
                onDismiss = { r.complete(prompt.dismiss()) }))
            return r
        }

        override fun onButtonPrompt(session: GeckoSession, prompt: PromptDelegate.ButtonPrompt): GeckoResult<PromptResponse> {
            val r = GeckoResult<PromptResponse>()
            show(prompt, UiDialog.Message(site, prompt.message ?: "", confirm = "OK", dismiss = "Cancel",
                onConfirm = { r.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.POSITIVE)) },
                onDismiss = { r.complete(prompt.confirm(PromptDelegate.ButtonPrompt.Type.NEGATIVE)) }))
            return r
        }

        override fun onTextPrompt(session: GeckoSession, prompt: PromptDelegate.TextPrompt): GeckoResult<PromptResponse> {
            val r = GeckoResult<PromptResponse>()
            show(prompt, UiDialog.Input(site, prompt.message ?: "", prompt.defaultValue ?: "",
                onConfirm = { r.complete(prompt.confirm(it)) }, onDismiss = { r.complete(prompt.dismiss()) }))
            return r
        }

        override fun onAuthPrompt(session: GeckoSession, prompt: PromptDelegate.AuthPrompt): GeckoResult<PromptResponse> {
            val r = GeckoResult<PromptResponse>()
            val onlyPw = prompt.authOptions.flags and PromptDelegate.AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD != 0
            show(prompt, UiDialog.Auth(prompt.title ?: "Sign in", prompt.message ?: "", onlyPw, prompt.authOptions.username ?: "",
                onConfirm = { u, p -> r.complete(if (onlyPw) prompt.confirm(p) else prompt.confirm(u, p)) },
                onDismiss = { r.complete(prompt.dismiss()) }))
            return r
        }

        override fun onChoicePrompt(session: GeckoSession, prompt: PromptDelegate.ChoicePrompt): GeckoResult<PromptResponse> {
            val r = GeckoResult<PromptResponse>()
            val items = mutableListOf<ChoiceItem>()
            fun walk(list: Array<PromptDelegate.ChoicePrompt.Choice>?) {
                list?.forEach { c ->
                    if (c.separator) return@forEach
                    if (c.items != null) {
                        items.add(ChoiceItem(c.id, c.label, false, false, true)); walk(c.items)
                    } else items.add(ChoiceItem(c.id, c.label, c.selected, !c.disabled, false))
                }
            }
            walk(prompt.choices)
            val multiple = prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE
            show(prompt, UiDialog.Choice(prompt.title ?: prompt.message ?: "", items, multiple,
                onConfirm = { ids ->
                    r.complete(if (multiple) prompt.confirm(ids.toTypedArray()) else if (ids.isEmpty()) prompt.dismiss() else prompt.confirm(ids.first()))
                },
                onDismiss = { r.complete(prompt.dismiss()) }))
            return r
        }

        override fun onColorPrompt(session: GeckoSession, prompt: PromptDelegate.ColorPrompt): GeckoResult<PromptResponse> {
            val r = GeckoResult<PromptResponse>()
            show(prompt, UiDialog.Input("Pick a color", "Enter a color as #RRGGBB", prompt.defaultValue ?: "#000000",
                onConfirm = { v ->
                    val c = if (Regex("^#[0-9a-fA-F]{6}$").matches(v.trim())) v.trim() else prompt.defaultValue ?: "#000000"
                    r.complete(prompt.confirm(c))
                }, onDismiss = { r.complete(prompt.dismiss()) }))
            return r
        }

        override fun onDateTimePrompt(session: GeckoSession, prompt: PromptDelegate.DateTimePrompt): GeckoResult<PromptResponse> {
            val r = GeckoResult<PromptResponse>()
            val act = b.activityProvider?.invoke() ?: return GeckoResult.fromValue(prompt.dismiss())
            val cal = Calendar.getInstance()
            val def = prompt.defaultValue ?: ""
            val type = prompt.type
            fun parseDate(s: String) {
                Regex("^(\\d{4})-(\\d{2})(?:-(\\d{2}))?").find(s)?.let { m ->
                    cal.set(m.groupValues[1].toInt(), m.groupValues[2].toInt() - 1, m.groupValues[3].ifEmpty { "1" }.toInt())
                }
            }
            fun parseTime(s: String) {
                Regex("(\\d{2}):(\\d{2})").find(s)?.let { m ->
                    cal.set(Calendar.HOUR_OF_DAY, m.groupValues[1].toInt()); cal.set(Calendar.MINUTE, m.groupValues[2].toInt())
                }
            }
            parseDate(def); parseTime(def)
            var done = false
            fun finish(v: String?) { if (!done) { done = true; r.complete(if (v == null) prompt.dismiss() else prompt.confirm(v)) } }
            fun pickTime(prefix: String) {
                val tp = TimePickerDialog(act, { _, h, m -> finish(prefix + String.format(Locale.US, "%02d:%02d", h, m)) },
                    cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true)
                tp.setOnCancelListener { finish(null) }
                tp.show()
            }
            if (type == PromptDelegate.DateTimePrompt.Type.TIME) {
                pickTime("")
            } else {
                val dp = DatePickerDialog(act, { _, y, mo, d ->
                    val date = String.format(Locale.US, "%04d-%02d-%02d", y, mo + 1, d)
                    when (type) {
                        PromptDelegate.DateTimePrompt.Type.MONTH -> finish(date.substring(0, 7))
                        PromptDelegate.DateTimePrompt.Type.WEEK -> {
                            val c = Calendar.getInstance(Locale.GERMANY).apply { set(y, mo, d) }
                            finish(String.format(Locale.US, "%04d-W%02d", c.getWeekYear(), c.get(Calendar.WEEK_OF_YEAR)))
                        }
                        PromptDelegate.DateTimePrompt.Type.DATETIME_LOCAL -> pickTime(date + "T")
                        else -> finish(date)
                    }
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH))
                dp.setOnCancelListener { finish(null) }
                dp.show()
            }
            return r
        }

        override fun onFilePrompt(session: GeckoSession, prompt: PromptDelegate.FilePrompt): GeckoResult<PromptResponse> {
            val picker = b.filePicker ?: return GeckoResult.fromValue(prompt.dismiss())
            val r = GeckoResult<PromptResponse>()
            val mimes = prompt.mimeTypes?.filter { it.contains('/') }?.toTypedArray()?.takeIf { it.isNotEmpty() } ?: arrayOf("*/*")
            b.lock.suppressLockFor()
            picker(mimes, prompt.type == PromptDelegate.FilePrompt.Type.MULTIPLE) { uris ->
                r.complete(if (uris.isNullOrEmpty()) prompt.dismiss() else prompt.confirm(b.context, uris.toTypedArray()))
            }
            return r
        }

        override fun onPopupPrompt(session: GeckoSession, prompt: PromptDelegate.PopupPrompt): GeckoResult<PromptResponse> {
            if (!b.settings.value.blockPopups) return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))
            b.toast("Pop-up blocked")
            return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
        }

        override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: PromptDelegate.BeforeUnloadPrompt): GeckoResult<PromptResponse> {
            val r = GeckoResult<PromptResponse>()
            show(prompt, UiDialog.Message("Leave this page?", "Changes you made may not be saved.", "Leave", "Stay",
                onConfirm = { r.complete(prompt.confirm(AllowOrDeny.ALLOW)) },
                onDismiss = { r.complete(prompt.confirm(AllowOrDeny.DENY)) }))
            return r
        }

        override fun onRepostConfirmPrompt(session: GeckoSession, prompt: PromptDelegate.RepostConfirmPrompt): GeckoResult<PromptResponse> {
            val r = GeckoResult<PromptResponse>()
            show(prompt, UiDialog.Message("Resend form data?", "This page needs to send the form again. This may repeat an action like a purchase.",
                "Resend", "Cancel",
                onConfirm = { r.complete(prompt.confirm(AllowOrDeny.ALLOW)) },
                onDismiss = { r.complete(prompt.confirm(AllowOrDeny.DENY)) }))
            return r
        }

        override fun onSharePrompt(session: GeckoSession, prompt: PromptDelegate.SharePrompt): GeckoResult<PromptResponse> {
            val act = b.activityProvider?.invoke() ?: return GeckoResult.fromValue(prompt.confirm(PromptDelegate.SharePrompt.Result.FAILURE))
            val text = listOfNotNull(prompt.text, prompt.uri).joinToString("\n")
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            prompt.title?.let { send.putExtra(Intent.EXTRA_SUBJECT, it) }
            b.lock.suppressLockFor()
            act.startActivity(Intent.createChooser(send, null))
            return GeckoResult.fromValue(prompt.confirm(PromptDelegate.SharePrompt.Result.SUCCESS))
        }
    }
}

/** Site permissions: location, camera, microphone, DRM... Always asks; notifications are never allowed. */
class PermissionHandler(private val b: Browser) {
    fun forTab(tab: Tab): PermissionDelegate = object : PermissionDelegate {
        override fun onAndroidPermissionsRequest(session: GeckoSession, permissions: Array<out String>?, callback: PermissionDelegate.Callback) {
            val req = b.permissionRequester
            if (permissions.isNullOrEmpty() || req == null) { callback.reject(); return }
            req(permissions.map { it }.toTypedArray()) { ok -> if (ok) callback.grant() else callback.reject() }
        }

        override fun onContentPermissionRequest(session: GeckoSession, perm: PermissionDelegate.ContentPermission): GeckoResult<Int> {
            val site = runCatching { Uri.parse(perm.uri).host }.getOrNull() ?: perm.uri
            val what = when (perm.permission) {
                PermissionDelegate.PERMISSION_GEOLOCATION -> "know your location"
                PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> "play DRM-protected content"
                PermissionDelegate.PERMISSION_STORAGE_ACCESS, PermissionDelegate.PERMISSION_TRACKING ->
                    "use cookies on ${runCatching { Uri.parse(perm.thirdPartyOrigin).host }.getOrNull() ?: "another site"}"
                PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS, PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS ->
                    "access devices in your local network"
                PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> return GeckoResult.fromValue(PermissionDelegate.ContentPermission.VALUE_ALLOW)
                PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE -> return GeckoResult.fromValue(PermissionDelegate.ContentPermission.VALUE_ALLOW)
                PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ->
                    return GeckoResult.fromValue(if (b.settings.value.blockAutoplay) PermissionDelegate.ContentPermission.VALUE_DENY else PermissionDelegate.ContentPermission.VALUE_ALLOW)
                else -> return GeckoResult.fromValue(PermissionDelegate.ContentPermission.VALUE_DENY) // notifications, XR
            }
            val r = GeckoResult<Int>()
            b.dialogs.add(UiDialog.Message("Permission request", "$site wants to $what.", "Allow", "Block",
                onConfirm = { r.complete(PermissionDelegate.ContentPermission.VALUE_ALLOW) }, onDismiss = { r.complete(PermissionDelegate.ContentPermission.VALUE_DENY) }))
            return r
        }

        override fun onMediaPermissionRequest(
            session: GeckoSession, uri: String, video: Array<out PermissionDelegate.MediaSource>?,
            audio: Array<out PermissionDelegate.MediaSource>?, callback: PermissionDelegate.MediaCallback,
        ) {
            val site = runCatching { Uri.parse(uri).host }.getOrNull() ?: uri
            val cam = video?.firstOrNull { it.source == PermissionDelegate.MediaSource.SOURCE_CAMERA } ?: video?.firstOrNull()
            val mic = audio?.firstOrNull()
            if (cam == null && mic == null) { callback.reject(); return }
            val what = listOfNotNull(cam?.let { "camera" }, mic?.let { "microphone" }).joinToString(" and ")
            val needed = listOfNotNull(cam?.let { Manifest.permission.CAMERA }, mic?.let { Manifest.permission.RECORD_AUDIO })
            b.dialogs.add(UiDialog.Message("Permission request", "$site wants to use your $what.", "Allow", "Block",
                onConfirm = {
                    val req = b.permissionRequester
                    if (req == null) callback.reject()
                    else req(needed.toTypedArray()) { ok -> if (ok) callback.grant(cam, mic) else callback.reject() }
                },
                onDismiss = { callback.reject() }))
        }
    }
}
