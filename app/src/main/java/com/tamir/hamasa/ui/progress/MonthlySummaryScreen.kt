package com.tamir.hamasa.ui.progress

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamir.hamasa.data.AppGraph
import com.tamir.hamasa.data.prefs.ProgressMarks
import com.tamir.hamasa.data.repo.EnergyData
import com.tamir.hamasa.domain.energy.GoalDirection
import com.tamir.hamasa.data.repo.MonthSummary
import com.tamir.hamasa.data.repo.MonthlyStats
import com.tamir.hamasa.domain.Days
import com.tamir.hamasa.domain.game.Voice
import com.tamir.hamasa.domain.progress.WeightForecast
import com.tamir.hamasa.ui.theme.HColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.util.Locale

data class MonthlySummaryState(
    val loading: Boolean = true,
    val month: YearMonth = YearMonth.now(),
    val summary: MonthSummary? = null,
    val closingHe: String = "",
    /** "הכיוון" in force (cut / maintain / gain): decides which weight change is the good one. */
    val direction: GoalDirection = GoalDirection.CUT,
    /** What he burned against what he ate over the finished days of the month. */
    val energy: com.tamir.hamasa.data.repo.EnergyTotals = com.tamir.hamasa.data.repo.EnergyTotals(0, 0, 0, 0),
    /** The month's progress per exercise that repeated. */
    val progress: List<com.tamir.hamasa.domain.coach.MonthProgress.Row> = emptyList()
)

class MonthlySummaryViewModel : ViewModel() {
    private val _state = MutableStateFlow(MonthlySummaryState())
    val state: StateFlow<MonthlySummaryState> = _state
    private var started = false

    /** [ym] = year*12 + (month-1); negative = the previous month. Runs once per screen. */
    fun start(ym: Int) {
        if (started) return
        started = true
        val m = if (ym < 0) YearMonth.now().minusMonths(1) else YearMonth.of(ym / 12, ym % 12 + 1)
        load(m)
    }

    fun shift(by: Long) {
        val next = _state.value.month.plusMonths(by)
        if (next.isAfter(YearMonth.now())) return
        load(next)
    }

    private fun load(m: YearMonth) {
        _state.value = _state.value.copy(loading = true, month = m)
        viewModelScope.launch {
            val s = runCatching { MonthlyStats.summary(m) }.getOrNull()
            val direction = runCatching {
                val p = AppGraph.prefs.current()
                EnergyData.directionOf(p, s?.endKg ?: p.startWeightKg)
            }.getOrDefault(GoalDirection.CUT)
            // seeing the previous month's summary retires the Home card for it
            if (m == YearMonth.now().minusMonths(1)) ProgressMarks.summarySeenMonth = ProgressMarks.monthKey(m.year, m.monthValue)
            _state.value = MonthlySummaryState(
                loading = false,
                month = m,
                summary = s,
                closingHe = if (s == null) "" else Voice.monthClosing(s.sessions, s.kgChange, s.records, gainGoal = direction == GoalDirection.GAIN),
                direction = direction,
                energy = runCatching { MonthlyStats.energy(m) }.getOrDefault(com.tamir.hamasa.data.repo.EnergyTotals(0, 0, 0, 0)),
                progress = runCatching { MonthlyStats.exerciseProgress(m) }.getOrDefault(emptyList())
            )
        }
    }
}

private val MonthCardShape = RoundedCornerShape(20.dp)

private fun n(v: Int): String = String.format(Locale.US, "%,d", v)

/** "סיכום חודש <שם>": the month in numbers, bosses and badges, and a closing line from Shambiuluk. */
@Composable
fun MonthlySummaryScreen(initialYm: Int) {
    val vm: MonthlySummaryViewModel = viewModel()
    LaunchedEffect(initialYm) { vm.start(initialYm) }
    val st by vm.state.collectAsStateWithLifecycle()

    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF26203A), HColors.Slate, Color(0xFF1B2A2E))))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // the month name sits on a gradient banner (owner feedback 2026-12-02: the summary looked bare)
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.horizontalGradient(listOf(HColors.Sky, Color(0xFF7B5BD6), HColors.Ember)))
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Column {
                Text("סיכום חודש", color = HColors.Ink.copy(alpha = 0.75f), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${WeightForecast.monthHe(st.month.monthValue)} ${st.month.year}",
                    color = HColors.Ink, fontSize = 30.sp, fontWeight = FontWeight.Black
                )
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.shift(-1) }, enabled = !st.loading) { Text("החודש הקודם", color = HColors.Gold) }
            Spacer(Modifier.weight(1f))
            val canNext = !st.month.plusMonths(1).isAfter(YearMonth.now())
            TextButton(onClick = { vm.shift(1) }, enabled = !st.loading && canNext) { Text("החודש הבא", color = if (canNext) HColors.Gold else HColors.ParchmentDim) }
        }

        val s = st.summary
        if (st.loading) {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = HColors.Gold) }
            return@Column
        }
        if (s == null || s.isEmpty) {
            AccentCard(HColors.Sky) {
                Text("חודש בלי רישומים. הדף נשאר נקי. יש עוד חודשים.", color = HColors.Parchment, style = MaterialTheme.typography.titleMedium)
            }
            return@Column
        }

        // keyed by the month, so every month plays its entrance again
        androidx.compose.runtime.key(st.month) {
            // the story: one loud slide per number, tap to advance; the full details follow below
            Appear(0) {
                com.tamir.hamasa.ui.common.WrappedStory(
                    slides = MonthlyWrapped.slides(s, WeightForecast.monthHe(st.month.monthValue), st.direction, st.closingHe),
                    modifier = Modifier.fillMaxWidth().height(520.dp),
                    testTag = "monthly_wrapped"
                )
            }
            Appear(1) { MonthLiftCard(s.liftedKg, s.liftedPrevKg, WeightForecast.monthHe(st.month.minusMonths(1).monthValue)) }

            Text("הפרטים המלאים", color = HColors.Gold, style = MaterialTheme.typography.titleLarge)
            Appear(2) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(MonthCardShape)
                        .background(Brush.horizontalGradient(listOf(HColors.Ink, Color(0xFF2A2440))))
                        .padding(16.dp)
                ) {
                    Text(st.closingHe, color = HColors.Parchment, style = MaterialTheme.typography.titleMedium)
                }
            }

            val kg = s.kgChange
            val (kgValue, kgLabel) = when {
                kg == null -> "-" to "שינוי במשקל"
                kg <= -0.05f -> WeightForecast.fmt1(kg) to "ק\"ג ירדו"
                kg >= 0.05f -> WeightForecast.fmt1(kg) to "ק\"ג עלו"
                else -> "0" to "ק\"ג, יציב"
            }
            // gold for a change toward the goal: down when cutting, up when gaining, nothing when maintaining
            val kgGood = kg != null && when (st.direction) {
                GoalDirection.CUT -> kg <= -0.05f
                GoalDirection.GAIN -> kg >= 0.05f
                GoalDirection.MAINTAIN -> false
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MonthTile(kgLabel, kgValue, null, if (kgGood) HColors.Moss else Color(0xFF55606C), HColors.Parchment, 3, Modifier.weight(1f))
                MonthTile("אימונים", s.sessions.toString(), s.sessions, HColors.Sky, HColors.Ink, 4, Modifier.weight(1f))
                MonthTile("שיאים", s.records.toString(), s.records, HColors.Legendary, HColors.Ink, 5, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MonthTile("בוסים", s.bossesDefeated.size.toString(), s.bossesDefeated.size, HColors.Danger, HColors.Parchment, 6, Modifier.weight(1f))
                MonthTile("תגים", s.badges.size.toString(), s.badges.size, Color(0xFF7B5BD6), HColors.Parchment, 7, Modifier.weight(1f))
                MonthTile("הרצף הטוב", s.bestStreak.toString(), s.bestStreak, HColors.Ember, HColors.Ink, 8, Modifier.weight(1f))
            }
            if (kg != null && s.startKg != null && s.endKg != null) {
                Text(
                    "מ-${WeightForecast.fmt1(s.startKg)} ל-${WeightForecast.fmt1(s.endKg)} ק\"ג.",
                    color = HColors.ParchmentDim, style = MaterialTheme.typography.bodyMedium
                )
            }

            Appear(9) {
                AccentCard(HColors.Sky) {
                    Text("קלוריות", color = HColors.Sky, style = MaterialTheme.typography.titleMedium)
                    if (s.kcalDays == 0) {
                        Text("לא נרשמו ארוחות החודש.", color = HColors.ParchmentDim)
                    } else {
                        Text("ממוצע יומי ${n(s.kcalAvg)} מול יעד ${n(s.kcalGoal)}.", color = HColors.Parchment, fontWeight = FontWeight.Bold)
                        Text("לפי ${s.kcalDays} ימים עם רישום.", color = HColors.ParchmentDim, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            Appear(10) { MonthSleepCard(s.sleepAvgMin, s.sleepNights, s.sleepPrevAvgMin, WeightForecast.monthHe(st.month.minusMonths(1).monthValue)) }
            Appear(10) { MonthEnergyCard(st.energy) }
            Appear(11) { MonthProgressCard(st.progress) }

            if (s.bossesDefeated.isNotEmpty()) Appear(12) { ListCard("בוסים שהובסו", s.bossesDefeated, HColors.Danger) }
            if (s.badges.isNotEmpty()) Appear(13) { ListCard("תגים שנפתחו", s.badges, Color(0xFF7B5BD6)) }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** Slides in from below and fades in, [order] steps after the screen opens. */
@Composable
private fun Appear(order: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(order * 90L)
        p.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
    }
    Box(
        modifier.graphicsLayer {
            alpha = p.value
            translationY = (1f - p.value) * 28.dp.toPx()
        }
    ) { content() }
}

/** A dark card with a thick colored stripe on the right edge and a faint wash of the same color. */
@Composable
private fun AccentCard(color: Color, content: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MonthCardShape)
            .background(Brush.horizontalGradient(listOf(color.copy(alpha = 0.28f), HColors.SlateLight)))
            .height(IntrinsicSize.Min)
    ) {
        Box(Modifier.width(8.dp).fillMaxHeight().background(color))
        Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

/** A colored tile; a whole [count] counts up from zero, and the tile pops in [order] steps after the screen. */
@Composable
private fun MonthTile(label: String, value: String, count: Int?, bg: Color, fg: Color, order: Int, modifier: Modifier = Modifier) {
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(order * 90L)
        p.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    val pop = (0.7f + 0.3f * p.value).coerceAtMost(1f)
    Column(
        modifier
            .graphicsLayer {
                alpha = p.value
                scaleX = pop
                scaleY = pop
            }
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.verticalGradient(listOf(bg, bg.copy(alpha = 0.72f))))
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val shown = if (count != null) Math.round(count * p.value).toString() else value
        Text(shown, color = fg, fontSize = 28.sp, fontWeight = FontWeight.Black)
        Text(label, color = fg.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ListCard(title: String, items: List<String>, color: Color) {
    AccentCard(color) {
        Text(title, color = color, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        items.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(50)).background(color))
                Text(com.tamir.hamasa.domain.game.Addr.x(item), color = HColors.Parchment, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** Key of the previous calendar month, for the Home card. */
fun previousMonth(): YearMonth = MonthlyStats.monthOf(Days.today()).minusMonths(1)
