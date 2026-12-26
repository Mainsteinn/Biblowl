package dev.mainstein.biblowl.ui

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.mainstein.biblowl.App
import dev.mainstein.biblowl.S
import dev.mainstein.biblowl.data.Book
import dev.mainstein.biblowl.data.Stats
import java.time.LocalDate
import java.time.format.TextStyle
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

object StatsMath {
    fun perDay(stats: Stats): Map<LocalDate, Long> = stats.seconds.entries.groupBy({ LocalDate.parse(it.key.substringBefore('|')) }, { it.value })
        .mapValues { it.value.sum() }

    fun streak(days: Map<LocalDate, Long>, today: LocalDate = LocalDate.now()): Int {
        var d = if ((days[today] ?: 0) >= 60) today else today.minusDays(1)
        var n = 0
        while ((days[d] ?: 0) >= 60) { n++; d = d.minusDays(1) }
        return n
    }

    fun minutes(s: Long) = (s / 60).toInt()
}

@Composable
fun StatsScreen() {
    val store = App.get(LocalContext.current).store
    val stats by store.stats.collectAsStateWithLifecycle()
    val library by store.library.collectAsStateWithLifecycle()
    val days = StatsMath.perDay(stats)
    val today = LocalDate.now()
    val todayMin = StatsMath.minutes(days[today] ?: 0)
    val week = (6 downTo 0).map { today.minusDays(it.toLong()) }
    val weekMax = week.maxOf { days[it] ?: 0 }.coerceAtLeast(60)
    val year = today.year
    val finished = library.books.filter { !it.deleted && it.status == Book.STATUS_FINISHED && it.finishedAt > 0 &&
        Instant.ofEpochMilli(it.finishedAt).atZone(ZoneId.systemDefault()).year == year }
    val totalHours = stats.seconds.values.sum() / 3600.0
    val pagesTotal = stats.pages.values.sum()
    val yearMin = days.filterKeys { it.year == year }.values.sum() / 60

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp + LocalNavPad.current),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(S.stats, style = MaterialTheme.typography.headlineMedium)
        Card {
            Text(S.today, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$todayMin", style = MaterialTheme.typography.displaySmall)
                Text(" ${S.minutesShort}", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(S.streak(StatsMath.streak(days)), fontSize = 14.sp)
        }
        Card {
            Text(S.lastSevenDays, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            // Bars of a fixed height and labels that take what room the font size needs.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                for (d in week) {
                    val v = days[d] ?: 0
                    val day = d.dayOfWeek.getDisplayName(TextStyle.SHORT, dev.mainstein.biblowl.Lang.locale)
                    val full = d.dayOfWeek.getDisplayName(TextStyle.FULL, dev.mainstein.biblowl.Lang.locale)
                    Column(
                        Modifier.weight(1f).clearAndSetSemantics { contentDescription = "$full: ${StatsMath.minutes(v)} ${S.minutesShort}" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(if (v >= 60) "${v / 60}" else "", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Box(Modifier.fillMaxWidth().height(88.dp), contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.fillMaxWidth().height((88f * v / weekMax).dp.coerceAtLeast(3.dp)).clip(RoundedCornerShape(4.dp))
                                .background(if (d == today) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(day, fontSize = 10.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Tile(Modifier.weight(1f), "%.1f".format(totalHours), S.hoursTotal)
            Tile(Modifier.weight(1f), "${yearMin / 60}", S.hoursThisYear(year))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Tile(Modifier.weight(1f), "$pagesTotal", S.pagesTurned)
            Tile(Modifier.weight(1f), "${finished.size}", S.finishedThisYear)
        }
        if (finished.isNotEmpty()) Card {
            Text(S.finishedThisYear, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            for (b in finished.sortedByDescending { it.finishedAt }) Text("• " + b.title + (if (b.author.isNotBlank()) " — ${b.author}" else ""), modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).padding(16.dp)) { content() }
}

@Composable
private fun Tile(modifier: Modifier, value: String, label: String) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Text(value, style = MaterialTheme.typography.headlineSmall)
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 15.sp)
    }
}
