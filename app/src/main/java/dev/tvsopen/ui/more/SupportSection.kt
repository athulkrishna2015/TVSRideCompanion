package dev.tvsopen.ui.more

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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
            // Near-full-width dialog so the QR codes fill the page instead
            // of floating small in a narrow card.
            modifier = Modifier.fillMaxWidth(0.95f),
            onDismissRequest = { showWidget = false },
            title = { Text(stringResource(R.string.more_support_title)) },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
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
                    Text(
                        stringResource(R.string.more_support_qr_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    SupportQr(R.drawable.support_qr_upi, R.string.more_support_qr_upi)
                    SupportQr(R.drawable.support_qr_bitcoin, R.string.more_support_qr_bitcoin)
                    SupportQr(
                        R.drawable.support_qr_ethereum_base,
                        R.string.more_support_qr_ethereum_base,
                    )
                    Text(
                        stringResource(R.string.more_support_qr_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { openUrl(ctx, GITHUB_SPONSORS_URL) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.more_support_github_sponsors))
                    }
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

/** One labelled support QR code (bundled image; nothing is downloaded). */
@Composable
private fun SupportQr(@DrawableRes drawable: Int, labelRes: Int) {
    val label = stringResource(labelRes)
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Image(
            painter = painterResource(drawable),
            contentDescription = label,
            // Full dialog width at the QR cards' portrait aspect, so the
            // codes are scannable at a glance instead of thumbnail-sized.
            modifier = Modifier.fillMaxWidth().aspectRatio(SUPPORT_QR_ASPECT),
        )
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

private const val GITHUB_SPONSORS_URL = "https://github.com/sponsors/athulkrishna2015"

/** Portrait aspect (w/h ≈ 0.72) shared by the three bundled QR card images. */
private const val SUPPORT_QR_ASPECT = 0.72f

private fun openKofiPage(ctx: Context) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KofiWidget.PAGE_URL))) }
        .onFailure { Log.w("Support", "could not open Ko-fi page: ${it.message}") }
}

private fun openUrl(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        .onFailure { Log.w("Support", "could not open $url: ${it.message}") }
}
