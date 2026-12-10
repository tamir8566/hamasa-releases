package com.tamir.hamasa.ui.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamir.hamasa.domain.sleep.SleepStats
import com.tamir.hamasa.ui.theme.HColors

/**
 * The month's sleep in the monthly summary (owner request 2026-12-10): the average per night, how many nights
 * it rests on, and the change against the month before. A tap opens the sleep screen with every month.
 */
@Composable
internal fun MonthSleepCard(avgMin: Int, nights: Int, prevAvgMin: Int, prevMonthHe: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF7B5BD6), Color(0xFF6C8CFF))))
            .clickable { ProgressNav.open(com.tamir.hamasa.ui.sleep.SLEEP_ROUTE) }
            .padding(16.dp)
            .testTag("month_sleep"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text("שינה", color = HColors.Ink.copy(alpha = 0.8f), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        if (nights == 0) {
            Text("לא נרשמו לילות החודש.", color = HColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        } else {
            Text(SleepStats.clock(avgMin), color = HColors.Ink, fontSize = 40.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.testTag("month_sleep_avg"))
            Text("ממוצע של ${SleepStats.hoursHe(avgMin)} בלילה, לפי ${SleepStats.nightsHe(nights)}.", color = HColors.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            if (prevAvgMin > 0) {
                val d = avgMin - prevAvgMin
                val line = when {
                    d > 0 -> "${SleepStats.hoursHe(d)} יותר מחודש $prevMonthHe."
                    d < 0 -> "${SleepStats.hoursHe(-d)} פחות מחודש $prevMonthHe."
                    else -> "בדיוק כמו בחודש $prevMonthHe."
                }
                Text(line, color = HColors.Ink.copy(alpha = 0.85f), fontSize = 14.sp)
            }
        }
        Text("כל החודשים בדף השינה", color = HColors.Ink.copy(alpha = 0.7f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}
