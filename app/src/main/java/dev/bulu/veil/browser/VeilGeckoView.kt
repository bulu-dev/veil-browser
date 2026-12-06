package dev.bulu.veil.browser

import android.content.Context
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import org.mozilla.geckoview.GeckoView

/** GeckoView that asks the keyboard not to learn from what is typed into web pages. */
class VeilGeckoView(context: Context) : GeckoView(context) {
    var incognitoKeyboard = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val ic = super.onCreateInputConnection(outAttrs)
        if (incognitoKeyboard) outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        return ic
    }
}
