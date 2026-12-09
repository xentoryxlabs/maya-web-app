package com.xentoryxlabs.mayacompanion

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val SEL = Color.White

/** A month calendar of focus (the same idea as the phone app): darker means more focus; tap a day for its minutes. */
@Composable
fun FocusCalendar(name: String, stats: FocusStatsDto?, goal: Int) {
    val scope = rememberCoroutineScope()
    val today = remember { todayYmd() }
    val days = remember(stats) { focusByDay(stats, today) }
    var back by remember { mutableStateOf(0) }
    val (y, m) = Cal.monthBack(today.first, today.second, back)
    val dim = Cal.daysIn(y, m)
    var sel by remember(back) { mutableStateOf(if (back == 0) today.third else dim) }
    var note by remember { mutableStateOf<String?>(null) }
    fun minutesOn(d: Int) = days[Cal.key(y, m, d)] ?: 0
    fun future(d: Int) = back == 0 && d > today.third
    val inMonth = (1..dim).filter { !future(it) }.map { minutesOn(it) }
    fun shade(v: Int) = when (heatLevel(v)) { 0 -> Color.White.copy(alpha = .08f); 1 -> Pal.Lime.copy(alpha = .35f); 2 -> Pal.Lime.copy(alpha = .6f); 3 -> Pal.Lime.copy(alpha = .85f); else -> Pal.Lime }
    val lightText = Color.White.copy(alpha = .7f)

    Card(Modifier.fillMaxWidth(), Color(0xFF0E0F10)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                T("Focus calendar", 16.sp, FontWeight.Bold, Color.White)
                T(name.ifBlank { "Maya" }, 12.5.sp, color = Color.White.copy(alpha = .6f))
            }
            Chip("‹", dark = true, enabled = back < 11, onClick = { back++ })
            T(Cal.MONTHS[m - 1].uppercase() + " " + y, 12.5.sp, FontWeight.Bold, Color.White, Modifier.padding(horizontal = 4.dp))
            Chip("›", dark = true, enabled = back > 0, onClick = { back-- })
        }
        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Cal.DAYS.forEach { d -> Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { T(d.take(1), 10.5.sp, color = lightText) } }
            }
            val lead = Cal.weekday(y, m, 1) - 1
            val cells: List<Int?> = List(lead) { null } + (1..dim).toList()
            cells.chunked(7).forEach { week ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (i in 0 until 7) {
                        val d = week.getOrNull(i)
                        if (d == null) Spacer(Modifier.weight(1f).aspectRatio(1f))
                        else {
                            val fut = future(d); val v = minutesOn(d); val on = d == sel
                            Box(
                                Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(10.dp))
                                    .background(if (fut) Color.Transparent else shade(v))
                                    .border(if (on) 2.dp else if (fut) 1.dp else 0.dp, if (on) SEL else Color.White.copy(alpha = .12f), RoundedCornerShape(10.dp))
                                    .let { if (fut) it else it.clickable { sel = d } },
                                contentAlignment = Alignment.Center,
                            ) { T("$d", 11.sp, FontWeight.Bold, if (fut) Color.White.copy(alpha = .25f) else if (heatLevel(v) >= 3) Pal.OnLime else lightText) }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                T("Less ", 10.sp, color = lightText)
                for (l in 0..4) Box(Modifier.padding(horizontal = 2.dp).size(12.dp).clip(RoundedCornerShape(3.dp)).background(shade(listOf(0, 10, 40, 70, 100)[l])))
                T(" More", 10.sp, color = lightText)
            }
        }
        val sm = minutesOn(sel)
        Row(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = .08f)).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(shade(sm)))
            Column(Modifier.weight(1f)) {
                val wd = Cal.DAYS[Cal.weekday(y, m, sel) - 1]
                T("$wd $sel ${Cal.MONTHS[m - 1]}" + if (back == 0 && sel == today.third) " · today" else "", 14.sp, FontWeight.Bold, Color.White)
                T(if (sm == 0) "No focus this day" else if (sm >= goal) "Goal reached" else "Below the daily goal", 12.sp, color = lightText)
            }
            T(mins(sm), 22.sp, FontWeight.Bold, Color.White)
        }
        FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("This month: " + mins(inMonth.sum()), dark = true)
            Chip("Goal days: " + inMonth.count { it >= goal }, dark = true)
            Chip("Best day: " + mins(inMonth.maxOrNull() ?: 0), dark = true)
        }
        if (stats != null && stats.dayMinutes.isEmpty()) T("This server only sends this week's days, so older days show empty.", 11.5.sp, color = lightText, modifier = Modifier.padding(top = 10.dp))
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn("Download report (PDF)", {
                scope.launch { note = if (saveFile("maya-focus-report.pdf", "application/pdf", focusReportPdf(name, stats, goal))) "Report saved." else null }
            }, dark = false)
            note?.let { T(it, 12.5.sp, color = lightText) }
        }
    }
}
