package dev.tvsopen.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.tvsopen.R

/**
 * The short first-run intro: why permissions are asked, how to put the
 * scooter into pair mode, and where the log lives when something fails.
 *
 * One scrollable screen, shown once before the permission prompts and
 * re-openable from More → Help. [steps] is the pair-mode sequence the
 * Scan screen already shows (`ScooterPairing.pairModeInstructions`), so
 * the two explanations cannot drift apart. Purely presentational: the
 * caller decides when it shows and what continuing does.
 */
@Composable
fun IntroScreen(
    steps: List<String>,
    continueLabel: String,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.intro_title),
            style = MaterialTheme.typography.headlineSmall,
        )
        IntroCard(
            title = stringResource(R.string.intro_permissions_title),
            body = stringResource(R.string.intro_permissions_body),
        )
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.intro_scooter_title),
                    style = MaterialTheme.typography.bodyLarge,
                )
                steps.forEachIndexed { index, step ->
                    Text(
                        "${index + 1}. $step",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        IntroCard(
            title = stringResource(R.string.intro_problems_title),
            body = stringResource(R.string.intro_problems_body),
        )
        Button(
            onClick = onContinue,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(continueLabel)
        }
        Text(
            stringResource(R.string.intro_footer_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun IntroCard(title: String, body: String, modifier: Modifier = Modifier) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
