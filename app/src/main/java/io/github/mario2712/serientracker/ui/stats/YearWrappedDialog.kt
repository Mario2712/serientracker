package io.github.mario2712.serientracker.ui.stats

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.mario2712.serientracker.data.stats.YearWrapped
import kotlin.math.roundToInt

private class WrappedCard(val colors: List<Color>, val kicker: String, val big: String, val lines: List<String>)

private val PALETTES = listOf(
    listOf(Color(0xFF1DB954), Color(0xFF0B5C2A)),
    listOf(Color(0xFF8E24AA), Color(0xFF3F1D6B)),
    listOf(Color(0xFFFF7043), Color(0xFFB71C1C)),
    listOf(Color(0xFF1E88E5), Color(0xFF0D2B66)),
    listOf(Color(0xFFFFB300), Color(0xFFE65100)),
    listOf(Color(0xFF00897B), Color(0xFF004D40)),
    listOf(Color(0xFFD81B60), Color(0xFF4A148C)),
)

private fun pct(now: Double, before: Double): String {
    if (before <= 0) return ""
    val p = ((now - before) / before * 100).roundToInt()
    return if (p >= 0) "+$p %" else "$p %"
}

private fun cards(w: YearWrapped): List<WrappedCard> {
    val list = mutableListOf<WrappedCard>()
    list += WrappedCard(
        emptyList(), "Dein Serienjahr ${w.year}", "${w.hours.fmt()} Stunden",
        listOf("${w.episodes} Folgen aus ${w.seriesCount} Serien", "≈ ${(w.hours / 24).fmt(1)} Tage am Stück"),
    )
    w.topSeries.firstOrNull()?.let { top ->
        list += WrappedCard(
            emptyList(), "Deine Serie des Jahres", top.label,
            listOf("${top.value.fmt()} Folgen") + w.topSeries.drop(1).mapIndexed { i, b -> "${i + 2}. ${b.label} · ${b.value.fmt()}" },
        )
    }
    w.topGenre?.let { list += WrappedCard(emptyList(), "Dein Lieblingsgenre", it, emptyList()) }
    val record = buildList {
        w.recordMonth?.let { add("Rekord-Monat: ${it.label} (${it.value.fmt()} Folgen)") }
        w.recordDay?.let { add("Rekord-Tag: ${dayText(it)}") }
        if (w.longestStreak.days > 1) add("Längste Streak: ${w.longestStreak.days} Tage")
        w.favoriteWeekday?.let { add("Lieblingstag: $it") }
    }
    w.binge?.let { b ->
        list += WrappedCard(emptyList(), "Dein größter Binge", "${b.episodes} Folgen", listOf(b.title.orEmpty(), "am ${b.date.format(dayFormat)}") + record)
    } ?: run { if (record.isNotEmpty()) list += WrappedCard(emptyList(), "Deine Rekorde", "🏆", record) }
    list += WrappedCard(
        emptyList(), "Neu dabei & abgeschlossen", "${w.started} neu · ${w.finished.size} fertig",
        w.finished.take(6).map { "✓ $it" } + if (w.finished.size > 6) listOf("… und ${w.finished.size - 6} weitere") else emptyList(),
    )
    w.bestEpisode?.let { e ->
        list += WrappedCard(emptyList(), "Deine bestbewertete Folge", "★ ${e.rating.fmt()}", listOf(e.title, e.subtitle).filter { it.isNotBlank() })
    }
    list += WrappedCard(
        emptyList(), "Dein Seh-Typ", w.persona,
        listOf("${w.nightShare} % deiner Folgen nach 22 Uhr", "${w.togetherShare} % gemeinsam mit Johanna"),
    )
    if (w.previousEpisodes != null && w.previousHours != null) {
        list += WrappedCard(
            emptyList(), "Im Vergleich zu ${w.year - 1}", pct(w.hours, w.previousHours).ifEmpty { "–" },
            listOf(
                "${w.hours.fmt()} h statt ${w.previousHours.fmt()} h",
                "${w.episodes} statt ${w.previousEpisodes} Folgen",
            ),
        )
    }
    return list.mapIndexed { i, c -> WrappedCard(PALETTES[i % PALETTES.size], c.kicker, c.big, c.lines) }
}

/** Full-screen "Wrapped" for one year: swipe cards, years selectable at the top. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun YearWrappedDialog(years: List<YearWrapped>, year: Int, onYear: (Int) -> Unit, onDismiss: () -> Unit) {
    val w = years.firstOrNull { it.year == year } ?: years.firstOrNull() ?: run { onDismiss(); return }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color(0xFF121212)) {
            Column(Modifier.fillMaxSize().padding(vertical = 12.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        years.forEach { y ->
                            FilterChip(
                                selected = y.year == w.year,
                                onClick = { onYear(y.year) },
                                label = { Text(y.year.toString(), color = Color.White) },
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Schließen", tint = Color.White) }
                }
                val cards = cards(w)
                // key: a new year starts again at the first card.
                androidx.compose.runtime.key(w.year) {
                    val pager = rememberPagerState { cards.size }
                    HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp), pageSpacing = 12.dp) { page ->
                        WrappedPage(cards[page])
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.Center) {
                        repeat(cards.size) { i ->
                            Box(
                                Modifier.padding(3.dp).size(if (i == pager.currentPage) 10.dp else 7.dp).clip(CircleShape)
                                    .background(if (i == pager.currentPage) Color.White else Color.White.copy(alpha = 0.35f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WrappedPage(c: WrappedCard) {
    Box(
        Modifier.fillMaxSize().padding(vertical = 16.dp).clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(c.colors)),
    ) {
        Column(
            Modifier.fillMaxSize().padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        ) {
            Text(c.kicker, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.titleMedium)
            Text(
                c.big, color = Color.White, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            Box(Modifier.height(4.dp))
            c.lines.forEach {
                Text(it, color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Start, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
