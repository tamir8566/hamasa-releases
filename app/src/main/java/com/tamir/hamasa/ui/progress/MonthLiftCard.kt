package com.tamir.hamasa.ui.progress

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamir.hamasa.domain.progress.LiftCompare
import com.tamir.hamasa.ui.theme.HColors
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.ceil

/** Most plates drawn; above it a "+N" says the rest. */
private const val MAX_PLATES = 20
private const val PLATES_PER_ROW = 10

/**
 * "כמה הרמת החודש" (owner request 2026-12-02): the month's lifted weight on a hot gradient, the number counts up,
 * the comparison ("כמו 8.3 אוטובוסים עירוניים") and a row of weight plates, one per thing, that pop in one by one.
 * [prevKg] is last month's total for the change chip; [prevMonthHe] its Hebrew name.
 */
@Composable
internal fun MonthLiftCard(kg: Double, prevKg: Double, prevMonthHe: String) {
    val shine = rememberInfiniteTransition(label = "lift_shine")
    val shift by shine.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(4_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "lift_shine_shift"
    )
    val grad = Brush.linearGradient(
        colors = listOf(HColors.Ember, HColors.Gold, HColors.Legendary),
        start = Offset(0f, 0f),
        end = Offset(900f + 700f * shift, 700f - 400f * shift)
    )
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(grad)
            .testTag("month_lift")
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("כמה הרמת החודש", color = HColors.Ink.copy(alpha = 0.8f), fontSize = 16.sp, fontWeight = FontWeight.Bold)

            // the number counts up from zero, in the final unit (tons stay tons all the way)
            val p = remember(kg) { Animatable(0f) }
            LaunchedEffect(kg) { p.animateTo(1f, tween(1_400, easing = FastOutSlowInEasing)) }
            val shown = kg * p.value
            val number = when {
                kg <= 0.0 -> "0"
                kg < 1_000.0 -> String.format(Locale.US, "%,d", Math.round(shown))
                kg >= 100_000.0 -> String.format(Locale.US, "%,d", Math.round(shown / 1_000.0))
                else -> String.format(Locale.US, "%.1f", shown / 1_000.0)
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(number, color = HColors.Ink, fontSize = 54.sp, lineHeight = 58.sp, fontWeight = FontWeight.Black, modifier = Modifier.testTag("month_lift_number"))
                Text(if (kg <= 0.0) "ק\"ג" else LiftCompare.amountUnit(kg), color = HColors.Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
            }

            val r = LiftCompare.compare(kg)
            if (r == null) {
                Text(LiftCompare.lineHe(kg), color = HColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                return@Column
            }
            Text("כמו ${r.main.text}", color = HColors.Ink, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Black, modifier = Modifier.testTag("month_lift_compare"))
            r.second?.let { Text("או ${it.text}", color = HColors.Ink.copy(alpha = 0.85f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }

            Plates(r.main.count)
            Text("כל עיגול: ${r.main.thing.one}", color = HColors.Ink.copy(alpha = 0.7f), fontSize = 12.sp)

            Text(LiftCompare.lineHe(kg), color = HColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            val pct = LiftCompare.changePercent(kg, prevKg)
            if (pct != null) {
                val sign = if (pct > 0) "+" else if (pct < 0) "-" else ""
                val word = if (pct > 0) "יותר" else if (pct < 0) "פחות" else "כמו"
                val text = if (pct == 0) "בדיוק כמו בחודש $prevMonthHe" else "‎$sign${kotlin.math.abs(pct)}%‏ $word מחודש $prevMonthHe"
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(HColors.Ink)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(text, color = if (pct >= 0) HColors.Gold else HColors.Parchment, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("month_lift_change"))
                }
            }
        }
    }
}

/** One weight plate per thing; the last one is filled only by its fraction. They pop in one after another. */
@Composable
private fun Plates(count: Double) {
    val total = ceil(count).toInt().coerceIn(1, MAX_PLATES)
    val rows = (total + PLATES_PER_ROW - 1) / PLATES_PER_ROW
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
        for (row in 0 until rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val from = row * PLATES_PER_ROW
                val to = minOf(total, from + PLATES_PER_ROW)
                for (i in from until to) {
                    val fill = if (count >= MAX_PLATES) 1f else (count - i).coerceIn(0.0, 1.0).toFloat()
                    Plate(i, fill)
                }
                if (row == rows - 1 && count > MAX_PLATES) {
                    Text("+${Math.round(count) - MAX_PLATES}", color = HColors.Ink, fontSize = 16.sp, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

@Composable
private fun Plate(index: Int, fill: Float) {
    val pop = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(600L + index * 70L)
        pop.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
    }
    Canvas(
        Modifier
            .size(24.dp)
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
                alpha = pop.value
            }
    ) {
        val r = size.minDimension / 2f
        drawCircle(color = HColors.Ink.copy(alpha = 0.22f), radius = r)
        drawArc(color = HColors.Ink, startAngle = -90f, sweepAngle = 360f * fill, useCenter = true)
        drawCircle(color = Color.White.copy(alpha = 0.35f), radius = r * 0.62f, style = Stroke(width = r * 0.12f))
        drawCircle(color = HColors.Gold, radius = r * 0.2f)
    }
}
