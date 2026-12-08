package io.github.mario2712.serientracker.ui.serieslist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mario2712.serientracker.data.local.SeriesEntity
import io.github.mario2712.serientracker.data.local.displayTitle

/**
 * One-time question after 1.4.0: series that earlier versions paused automatically only because new
 * episodes came out. The selected ones go back to "Aufgeholt".
 */
@Composable
fun PausedReviewDialog(
    candidates: List<SeriesEntity>,
    onConfirm: (List<Long>) -> Unit,
    onDismiss: () -> Unit,
    /** Tapping outside: ask again on the next start. */
    onLater: () -> Unit = {},
) {
    val selected = remember(candidates) { mutableStateListOf<Long>().apply { addAll(candidates.map { it.id }) } }
    AlertDialog(
        onDismissRequest = onLater,
        title = { Text("Laufende Serien") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Neue Folgen setzen eine aufgeholte Serie nicht mehr auf „Pausiert“; sie bleibt „Aufgeholt“ und " +
                        "zeigt „neue Folgen“ an. Diese Serien wurden früher nur deshalb pausiert. Wieder auf „Aufgeholt“ setzen?",
                    style = MaterialTheme.typography.bodySmall,
                )
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    candidates.forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (s.id in selected) selected.remove(s.id) else selected.add(s.id)
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = s.id in selected, onCheckedChange = null)
                            Text(s.displayTitle, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                FilledTonalButton(
                    onClick = { onConfirm(selected.toList()) },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("${selected.size} auf „Aufgeholt“ setzen") }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Alle pausiert lassen") }
            }
        },
        confirmButton = {},
    )
}
