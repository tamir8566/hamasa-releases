package com.tamir.hamasa.ui.sleep

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tamir.hamasa.data.repo.MonthlyStats
import com.tamir.hamasa.domain.progress.WeightForecast
import com.tamir.hamasa.domain.sleep.SleepStats
import com.tamir.hamasa.ui.theme.HColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.YearMonth

/** Route of the sleep screen (opened through ProgressNav from the history hub and the monthly summary). */
const val SLEEP_ROUTE = "sleep"

data class SleepUi(
    val loading: Boolean = true,
    /** Months with nights, newest first. */
    val months: List<SleepStats.Month> = emptyList()
)

class SleepViewModel : ViewModel() {
    private val _state = MutableStateFlow(SleepUi())
    val state: StateFlow<SleepUi> = _state

    init {
        viewModelScope.launch {
            val nights = withContext(Dispatchers.IO) { runCatching { MonthlyStats.sleepNights() }.getOrDefault(emptyMap()) }
            _state.value = SleepUi(loading = false, months = SleepStats.months(nights))
        }
    }
}

private val SleepBlue = Color(0xFF6C8CFF)
private val SleepViolet = Color(0xFF7B5BD6)

/**
 * "שינה" (owner request 2026-12-10): the average hours of sleep in every month. The newest month on top with the
 * change against the month before, a bar per month for the last year, and every month as a line.
 */
@Composable
fun SleepScreen() {
    val vm: SleepViewModel = viewModel()
    val st by vm.state.collectAsStateWithLifecycle()
    Column(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1B2140), HColors.Slate)))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (st.loading) {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = HColors.Gold) }
            return@Column
        }
        if (st.months.isEmpty()) {
            Text(
                "עוד אין לילות רשומים. השעון, או המחוון של השינה בבוקר, ממלאים את הדף הזה.",
                color = HColors.Parchment, fontSize = 18.sp, modifier = Modifier.testTag("sleep_empty")
            )
            return@Column
        }

        val now = YearMonth.now()
        val top = st.months.first()
        val before = st.months.firstOrNull { it.month == top.month.minusMonths(1) }
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(SleepViolet, SleepBlue)))
                .padding(18.dp)
                .testTag("sleep_top")
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    (if (top.month == now) "החודש: " else "") + "${WeightForecast.monthHe(top.month.monthValue)} ${top.month.year}",
                    color = HColors.Ink.copy(alpha = 0.8f), fontSize = 16.sp, fontWeight = FontWeight.Bold
                )
                Text(SleepStats.clock(top.avgMinutes), color = HColors.Ink, fontSize = 54.sp, fontWeight = FontWeight.Black)
                Text("ממוצע של ${SleepStats.hoursHe(top.avgMinutes)} בלילה, לפי ${SleepStats.nightsHe(top.nights)}.", color = HColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                val change = SleepStats.changeMinutes(top, before)
                if (change != null) {
                    val text = when {
                        change > 0 -> "${SleepStats.hoursHe(change)} יותר מחודש ${WeightForecast.monthHe(before!!.month.monthValue)}"
                        change < 0 -> "${SleepStats.hoursHe(-change)} פחות מחודש ${WeightForecast.monthHe(before!!.month.monthValue)}"
                        else -> "בדיוק כמו בחודש ${WeightForecast.monthHe(before!!.month.monthValue)}"
                    }
                    Box(Modifier.clip(RoundedCornerShape(50)).background(HColors.Ink).padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(text, color = if (change >= 0) HColors.Gold else HColors.Parchment, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("sleep_change"))
                    }
                }
            }
        }

        MonthBars(st.months, now)

        Text("כל החודשים", color = HColors.Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        for (m in st.months) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(HColors.SlateLight)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("sleep_month_${m.month.year}_${m.month.monthValue}"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("${WeightForecast.monthHe(m.month.monthValue)} ${m.month.year}", color = HColors.Parchment, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(SleepStats.nightsHe(m.nights), color = HColors.ParchmentDim, fontSize = 13.sp)
                }
                Text(SleepStats.hoursHe(m.avgMinutes), color = SleepBlue, fontSize = 17.sp, fontWeight = FontWeight.Black)
            }
        }
        Text(
            "לילה שייך לחודש של הבוקר שבו התעוררת. ערך שהזנת ביד גובר על השעון באותו לילה.",
            color = HColors.ParchmentDim, fontSize = 13.sp
        )
        Spacer(Modifier.height(16.dp))
    }
}

/** A bar per month for the last 12 months, height = average hours (a 4..9 hour scale), right to left in time. */
@Composable
private fun MonthBars(months: List<SleepStats.Month>, now: YearMonth) {
    val byMonth = months.associateBy { it.month }
    val shown = (11 downTo 0).map { now.minusMonths(it.toLong()) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(HColors.SlateLight)
            .padding(12.dp)
            .testTag("sleep_bars"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text("שנה אחרונה", color = HColors.Parchment, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
            for (ym in shown) {
                val m = byMonth[ym]
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                    if (m != null) {
                        Text(SleepStats.clock(m.avgMinutes), color = HColors.Parchment, fontSize = 9.sp, textAlign = TextAlign.Center, maxLines = 1)
                        val frac = ((m.avgMinutes - 240f) / (300f)).coerceIn(0.08f, 1f)
                        Box(
                            Modifier
                                .width(18.dp)
                                .fillMaxHeight(frac * 0.82f)
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                .background(Brush.verticalGradient(listOf(SleepBlue, SleepViolet)))
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (ym in shown) {
                Text(
                    WeightForecast.monthHe(ym.monthValue).take(3),
                    color = HColors.ParchmentDim, fontSize = 9.sp, textAlign = TextAlign.Center, maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
