package io.github.mario2712.serientracker.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mario2712.serientracker.data.stats.Bar
import io.github.mario2712.serientracker.data.stats.RatingMore
import io.github.mario2712.serientracker.data.stats.Records
import io.github.mario2712.serientracker.data.stats.SeriesMore
import io.github.mario2712.serientracker.data.stats.Streak
import io.github.mario2712.serientracker.data.stats.TimeMore
import io.github.mario2712.serientracker.data.stats.WirStats
import io.github.mario2712.serientracker.data.stats.YearWrapped

internal fun streakText(s: Streak): String =
    if (s.days == 0 || s.from == null || s.to == null) "–"
    else "${s.days} Tage (${s.from.format(dayFormat)} – ${s.to.format(dayFormat)})"

/** Card at the top of the overview that opens the year in review. */
@Composable
internal fun WrappedTeaser(w: YearWrapped, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Dein Jahr ${w.year}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "${w.episodes} Folgen · ${w.hours.fmt()} Stunden · ${w.persona}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text("▸", style = MaterialTheme.typography.headlineMedium)
        }
    }
}

@Composable
internal fun WrappedYears(years: List<YearWrapped>, onOpen: (Int) -> Unit) {
    Section("Jahresrückblick") {
        if (years.isEmpty()) {
            Hint("Sobald du Folgen in der App abhakst, entsteht hier dein Jahresrückblick.")
            return@Section
        }
        years.forEach { w ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(w.year) }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(w.year.toString(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(64.dp))
                Text("${w.episodes} Folgen · ${w.hours.fmt()} h", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text("▸", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

internal fun LazyListScope.streakSection(t: TimeMore) {
    item {
        Section("Streaks & Tempo") {
            KeyValue("Aktuelle Streak", if (t.currentStreak == 1) "1 Tag" else "${t.currentStreak} Tage")
            KeyValue("Längste Streak", if (t.longestStreak.days == 0) "–" else "${t.longestStreak.days} Tage")
            if (t.longestStreak.days > 0) Hint(streakText(t.longestStreak))
            t.avgPerActiveDay?.let { KeyValue("Ø Folgen pro Sehtag", it.fmt(1)) }
            Hint("Streak = Tage in Folge mit mindestens einer abgehakten Folge (ohne Excel-Daten).")
        }
    }
    item {
        Section("Sehzeit pro Monat") {
            Bars(t.hoursPerMonth, unit = "h")
        }
    }
    item {
        Section("Wochentage") {
            Bars(t.weekdays, unit = "Folgen")
        }
    }
}

internal fun LazyListScope.ratingMoreSections(r: RatingMore, onOpenSeries: (Long) -> Unit) {
    item {
        Section("Bewertungsverteilung") {
            if (r.histogram.all { it.value == 0.0 }) {
                Hint("Noch keine Folgen bewertet.")
                return@Section
            }
            Histogram(r.histogram)
        }
    }
    item {
        Section("Ø Bewertung pro Genre") {
            Bars(r.byGenre, unit = "★")
            Hint("Genres mit mindestens 3 bewerteten Folgen.")
        }
    }
    item {
        Section("Staffel-Kurve") {
            Bars(r.seasonCurves, unit = "Diff.", onClick = onOpenSeries)
            Hint("Serien mit mindestens 2 bewerteten Staffeln, größter Abstand zwischen bester und schwächster Staffel zuerst.")
        }
    }
}

/** Vertical bars 1..10. */
@Composable
private fun Histogram(bars: List<Bar>) {
    val max = bars.maxOf { it.value }.takeIf { it > 0 } ?: 1.0
    Row(Modifier.fillMaxWidth().height(120.dp), verticalAlignment = Alignment.Bottom) {
        bars.forEach { bar ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (bar.value > 0) Text(bar.value.fmt(), style = MaterialTheme.typography.labelSmall)
                Box(
                    Modifier.padding(horizontal = 2.dp).fillMaxWidth()
                        .height((90 * bar.value / max).dp.coerceAtLeast(2.dp))
                        .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                        .background(MaterialTheme.colorScheme.primary),
                )
                Text(bar.label, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

internal fun LazyListScope.seriesMoreSections(m: SeriesMore, onOpenSeries: (Long) -> Unit) {
    item {
        Section("Abschluss & Abbruch") {
            KeyValue("Fertig geschaut", m.finished.toString())
            KeyValue("Abgebrochen", m.dropped.toString())
            m.completionRate?.let { KeyValue("Abschlussquote", "$it %") }
            m.avgEpisodesBeforeDrop?.let { KeyValue("Ø Folgen bis zum Abbruch", it.fmt(1)) }
            if (m.fastestFinished.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text("Am schnellsten durchgeschaut (Tage)", style = MaterialTheme.typography.labelLarge)
                Bars(m.fastestFinished, unit = "Tage", onClick = onOpenSeries)
            }
        }
    }
    if (m.forecasts.isNotEmpty()) item {
        Section("Prognose: fertig in …") {
            Bars(m.forecasts, unit = "Wochen", onClick = onOpenSeries)
            Hint("Für „Schaue ich“-Serien nach deinem Tempo der letzten 8 Wochen, nur bereits ausgestrahlte Folgen.")
        }
    }
    item {
        Section("Serien-Alter & Länge") {
            Text("nach Jahrzehnt der Erstausstrahlung", style = MaterialTheme.typography.labelLarge)
            Bars(m.decades, unit = "Serien")
            Spacer(Modifier.height(8.dp))
            Text("nach Folgenzahl", style = MaterialTheme.typography.labelLarge)
            Bars(m.lengths, unit = "Serien")
            m.avgRuntime?.let { KeyValue("Ø Folgenlänge", "${it.fmt()} min") }
            m.shortestFinished?.let { KeyValue("Kürzeste fertige Serie", "${it.label} (${it.detail})") }
            m.longestFinished?.let { KeyValue("Längste fertige Serie", "${it.label} (${it.detail})") }
        }
    }
}

internal fun LazyListScope.wirTab(w: WirStats, onOpenSeries: (Long) -> Unit) {
    item {
        Section("Sehzeit pro Monat (Stunden)") {
            Legend()
            val max = w.months.maxOf { it.together + it.me + it.johanna }.takeIf { it > 0 } ?: 1.0
            w.months.forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.width(44.dp))
                    Row(Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        listOf(m.together to TOGETHER_COLOR, m.me to ME_COLOR, m.johanna to JOHANNA_COLOR).forEach { (v, c) ->
                            if (v > 0) Box(Modifier.weight((v / max).toFloat()).height(12.dp).background(c))
                        }
                        val rest = 1 - (m.together + m.me + m.johanna) / max
                        if (rest > 0.0001) Spacer(Modifier.weight(rest.toFloat()))
                    }
                    Text(
                        (m.together + m.me + m.johanna).fmt(),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.width(36.dp).padding(start = 4.dp),
                    )
                }
            }
            Hint("Nach dem „Wer“ jeder Sichtung, nur echte Abhak-Zeitpunkte.")
        }
    }
    item {
        Section("Lieblingsgenres") {
            Text("Ich", style = MaterialTheme.typography.labelLarge)
            Bars(w.genresMe, unit = "Folgen")
            Spacer(Modifier.height(8.dp))
            Text("Johanna", style = MaterialTheme.typography.labelLarge)
            Bars(w.genresJohanna, unit = "Folgen")
            Hint("Gemeinsam geschaute Folgen zählen für beide.")
        }
    }
    item {
        Section("Getrennte Wege") {
            if (w.splits.isEmpty()) {
                Hint("Keine Serie, bei der ihr an unterschiedlichen Stellen steht. Wer bei einer Folge „Wer schaut?“ ändert oder „Ab dieser Folge nur noch …“ wählt, taucht hier auf.")
                return@Section
            }
            w.splits.forEach { b ->
                Column(Modifier.fillMaxWidth().clickable { b.seriesId?.let(onOpenSeries) }.padding(vertical = 4.dp)) {
                    Text(b.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Hint(b.detail)
                }
            }
        }
    }
}

private val TOGETHER_COLOR = Color(0xFF7E57C2)
private val ME_COLOR = Color(0xFF42A5F5)
private val JOHANNA_COLOR = Color(0xFFEF5350)

@Composable
private fun Legend() {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf("Gemeinsam" to TOGETHER_COLOR, "Ich" to ME_COLOR, "Johanna" to JOHANNA_COLOR).forEach { (l, c) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(10.dp).height(10.dp).clip(RoundedCornerShape(2.dp)).background(c))
                Text(" $l", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

internal fun LazyListScope.recordsTab(r: Records, onOpenSeries: (Long) -> Unit) {
    item {
        Section("Meilensteine") {
            if (r.milestones.isEmpty()) {
                Hint("Ab 100 in der App abgehakten Folgen erscheinen hier deine Meilensteine.")
            }
            r.milestones.forEach { (n, date) -> KeyValue("$n. Folge", date.format(dayFormat)) }
        }
    }
    item {
        Section("Rekorde") {
            KeyValue("Längste Streak", if (r.longestStreak.days == 0) "–" else "${r.longestStreak.days} Tage")
            if (r.longestStreak.days > 0) Hint(streakText(r.longestStreak))
            r.recordDay?.let { KeyValue("Rekord-Tag", dayText(it)) }
            r.recordMonth?.let { KeyValue("Rekord-Monat", "${it.label} · ${it.value.fmt()} Folgen") }
            r.binge?.let { RecordRow("Größter Binge", "${it.title}: ${dayText(it)}", it.seriesId, onOpenSeries) }
            r.rewatchKing?.let { RecordRow("Rewatch-König", "${it.label} (${it.detail})", it.seriesId, onOpenSeries) }
            r.longestFinished?.let { RecordRow("Längste fertige Serie", "${it.label} (${it.detail})", it.seriesId, onOpenSeries) }
            r.firstViewing?.let { RecordRow("Erste Sichtung in der App", "${it.label} · ${it.detail}", it.seriesId, onOpenSeries) }
            Hint("Nur echte Abhak-Zeitpunkte, nicht die aus der Excel übernommenen.")
        }
    }
}

@Composable
private fun RecordRow(key: String, value: String, seriesId: Long?, onOpenSeries: (Long) -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(enabled = seriesId != null) { seriesId?.let(onOpenSeries) }.padding(vertical = 2.dp)) {
        Text(key, style = MaterialTheme.typography.labelLarge)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
