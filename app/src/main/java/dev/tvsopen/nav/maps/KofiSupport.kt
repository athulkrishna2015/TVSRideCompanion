// The Ko-fi support widget, as the snippet Ko-fi gives site owners: a
// transparent page whose only job is loading Ko-fi's Widget_2.js, which
// draws the "Support me on Ko-fi" button for [WIDGET_ID].
//
// The HTML is built here, in nav.maps with the rest of the app's outbound
// URLs, and handed to a WebView by the More screen's Support card. It
// loads only while that card's dialog is open, so opening the app (or the
// More screen) contacts nobody; the disclosure lives with the About text.

package dev.tvsopen.nav.maps

/** Ko-fi page and widget script for project support. */
object KofiWidget {

    /** The Ko-fi page the button leads to. */
    const val PAGE_URL = "https://ko-fi.com/D1D01W6NQT"

    /** Base URL the widget page is loaded against (its script is absolute). */
    const val BASE_URL = "https://ko-fi.com/"

    /** Ko-fi account id the widget draws for. */
    const val WIDGET_ID = "D1D01W6NQT"

    /** Full widget HTML document, ready for `WebView.loadDataWithBaseURL`. */
    fun html(): String = """
        <html>
        <head>
        <style>
          body { background-color: transparent; margin: 0; padding: 0; overflow: hidden; text-align: center; line-height: 42px; }
          .kofi-button-col { display: inline-block; vertical-align: middle; }
        </style>
        </head>
        <body>
        <script type='text/javascript' src='https://storage.ko-fi.com/cdn/widget/Widget_2.js'></script>
        <script type='text/javascript'>
          kofiwidget2.init('Support me on Ko-fi', '#72a4f2', '$WIDGET_ID');
          kofiwidget2.draw();
        </script>
        </body>
        </html>
    """.trimIndent()
}
