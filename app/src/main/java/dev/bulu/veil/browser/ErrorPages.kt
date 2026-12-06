package dev.bulu.veil.browser

import android.util.Base64
import org.mozilla.geckoview.WebRequestError

/** Small self-contained error page returned to Gecko as a data: URI. */
object ErrorPages {
    fun build(uri: String, error: WebRequestError): String {
        val (title, text) = describe(error)
        val safeUri = escape(uri)
        val html = """
            <!DOCTYPE html><html><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <meta name="color-scheme" content="light dark">
            <title>${escape(title)}</title>
            <style>
              body{font-family:sans-serif;margin:0;padding:48px 24px;max-width:560px;margin:auto;line-height:1.5}
              h1{font-size:22px;margin:0 0 12px}
              p{opacity:.8}
              code{word-break:break-all;opacity:.7;font-size:13px}
              a.btn{display:inline-block;margin-top:20px;padding:10px 20px;border-radius:20px;background:#6750A4;color:#fff;text-decoration:none}
            </style></head><body>
            <h1>${escape(title)}</h1>
            <p>${escape(text)}</p>
            <code>$safeUri</code><br>
            <a class="btn" href="$safeUri">Try again</a>
            </body></html>
        """.trimIndent()
        return "data:text/html;charset=utf-8;base64," + Base64.encodeToString(html.toByteArray(), Base64.NO_WRAP)
    }

    private fun describe(e: WebRequestError): Pair<String, String> = when (e.category) {
        WebRequestError.ERROR_CATEGORY_SECURITY ->
            "Connection is not secure" to "The site's security certificate could not be verified. Veil stopped loading it to protect you."
        WebRequestError.ERROR_CATEGORY_NETWORK ->
            "No connection" to "Check your internet connection. If you use a custom DNS-over-HTTPS server, it might be unreachable."
        WebRequestError.ERROR_CATEGORY_URI ->
            if (e.code == WebRequestError.ERROR_UNKNOWN_HOST) "Site not found" to "The server could not be found. Check the address for typos."
            else "Invalid address" to "This address cannot be opened."
        WebRequestError.ERROR_CATEGORY_PROXY -> "Proxy error" to "The proxy server refused the connection."
        WebRequestError.ERROR_CATEGORY_SAFEBROWSING ->
            "Dangerous site blocked" to "This site was reported as deceptive or harmful."
        WebRequestError.ERROR_CATEGORY_CONTENT -> "Content error" to "The page could not be displayed."
        else -> "Page could not be loaded" to "Something went wrong while loading this page."
    }.let { (t, d) ->
        if (e.code == WebRequestError.ERROR_HTTPS_ONLY) "Secure version not available" to
            "This site does not support HTTPS. You can allow insecure sites in Settings › Privacy › HTTPS-only mode."
        else t to d
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
