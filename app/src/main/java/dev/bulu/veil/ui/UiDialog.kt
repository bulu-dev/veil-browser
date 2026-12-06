package dev.bulu.veil.ui

import dev.bulu.veil.browser.Tab

data class ChoiceItem(val id: String, val label: String, val selected: Boolean, val enabled: Boolean, val header: Boolean)

/** Dialogs requested by web pages or the browser, shown one at a time. */
sealed class UiDialog {
    /** Called by Gecko when the page itself cancels the prompt. */
    var closedByPage: Boolean = false

    class Message(
        val title: String, val text: String, val confirm: String = "OK", val dismiss: String? = null,
        val onConfirm: () -> Unit = {}, val onDismiss: () -> Unit = {},
    ) : UiDialog()

    class Input(
        val title: String, val message: String, val initial: String, val onConfirm: (String) -> Unit,
        val onDismiss: () -> Unit = {}, val confirm: String = "OK", val singleLine: Boolean = true,
    ) : UiDialog()

    class Auth(
        val title: String, val message: String, val onlyPassword: Boolean, val user: String,
        val onConfirm: (String, String) -> Unit, val onDismiss: () -> Unit,
    ) : UiDialog()

    class Choice(
        val title: String, val items: List<ChoiceItem>, val multiple: Boolean,
        val onConfirm: (List<String>) -> Unit, val onDismiss: () -> Unit,
    ) : UiDialog()

    class ContextMenu(val tab: Tab, val link: String?, val src: String?, val type: Int, val label: String?) : UiDialog()
}
