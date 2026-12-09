package com.xentoryxlabs.mayacompanion

/** Plain calendar maths (no date library): a day is counted from 1970-01-01. */
object Cal {
    fun isLeap(y: Int) = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0
    fun daysIn(y: Int, m: Int) = when (m) { 1, 3, 5, 7, 8, 10, 12 -> 31; 4, 6, 9, 11 -> 30; else -> if (isLeap(y)) 29 else 28 }

    fun toEpoch(y: Int, m: Int, d: Int): Long {
        val yy = (if (m <= 2) y - 1 else y).toLong()
        val era = (if (yy >= 0) yy else yy - 399) / 400
        val yoe = yy - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }
    fun fromEpoch(z0: Long): Triple<Int, Int, Int> {
        val z = z0 + 719468
        val era = (if (z >= 0) z else z - 146096) / 146097
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        return Triple((if (m <= 2) y + 1 else y).toInt(), m, d)
    }
    /** Monday = 1 … Sunday = 7. */
    fun weekday(y: Int, m: Int, d: Int): Int = (((toEpoch(y, m, d) + 3) % 7 + 7) % 7).toInt() + 1
    fun key(y: Int, m: Int, d: Int) = "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
    fun keyOf(epoch: Long) = fromEpoch(epoch).let { key(it.first, it.second, it.third) }

    /** The month [back] months before (y, m). */
    fun monthBack(y: Int, m: Int, back: Int): Pair<Int, Int> { val i = y * 12 + (m - 1) - back; return Pair(i / 12, i % 12 + 1) }

    val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
}

/** Minutes of focus for each day of the week, from the server's per-day map when it has it, else from this week's list. */
fun focusByDay(stats: FocusStatsDto?, today: Triple<Int, Int, Int>): Map<String, Int> {
    if (stats == null) return emptyMap()
    if (stats.dayMinutes.isNotEmpty()) return stats.dayMinutes
    val t = Cal.toEpoch(today.first, today.second, today.third)
    val monday = t - (Cal.weekday(today.first, today.second, today.third) - 1)
    return stats.weekMinutes.take(7).mapIndexedNotNull { i, v -> if (monday + i <= t) Cal.keyOf(monday + i) to v else null }.toMap()
}

/** 0 = none, 1..4 = more and more focus. */
fun heatLevel(m: Int) = when { m <= 0 -> 0; m < 30 -> 1; m < 60 -> 2; m < 90 -> 3; else -> 4 }
