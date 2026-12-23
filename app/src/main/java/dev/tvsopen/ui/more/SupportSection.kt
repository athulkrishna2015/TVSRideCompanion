package dev.tvsopen.ui.more

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.tvsopen.R
import dev.tvsopen.log.Log
import dev.tvsopen.nav.maps.KofiWidget

/** Support (Ko-fi) card in More. The widget loads only in its dialog. */
internal fun LazyListScope.supportSection() {
    item { SupportCard() }
}

@Composable
internal fun SupportCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var showWidget by remember { mutableStateOf(false) }
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.more_support_title), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.more_support_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { showWidget = true }) {
                Text(stringResource(R.string.more_support_open))
            }
        }
    }
    if (showWidget) {
        AlertDialog(
            onDismissRequest = { showWidget = false },
            title = { Text(stringResource(R.string.more_support_title)) },
            text = {
                Column {
                    // Ko-fi's own widget script (see KofiWidget): it draws
                    // the support button and links to the Ko-fi page. It
                    // loads from ko-fi.com only while this dialog is open.
                    AndroidView(
                        factory = { context ->
                            WebView(context).apply {
                                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                                settings.javaScriptEnabled = true
                                loadDataWithBaseURL(
                                    KofiWidget.BASE_URL,
                                    KofiWidget.html(),
                                    "text/html",
                                    "UTF-8",
                                    null,
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                        onRelease = { it.destroy() },
                    )
                    Text(
                        stringResource(R.string.more_support_script_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                OutlinedButton(onClick = {
                    showWidget = false
                    openKofiPage(ctx)
                }) { Text(stringResource(R.string.more_support_page)) }
            },
            dismissButton = {
                OutlinedButton(onClick = { showWidget = false }) {
                    Text(stringResource(R.string.more_support_close))
                }
            },
        )
    }
}

private fun openKofiPage(ctx: Context) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KofiWidget.PAGE_URL))) }
        .onFailure { Log.w("Support", "could not open Ko-fi page: ${it.message}") }
}
