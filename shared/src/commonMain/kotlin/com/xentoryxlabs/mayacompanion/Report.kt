package com.xentoryxlabs.mayacompanion

/** A one-page PDF built by hand (only plain letters: the built-in Helvetica font). */
private class PdfPage {
    private val sb = StringBuilder()
    private val H = 842f
    private fun n(v: Float): String { val r = (v * 100).toInt(); return (r / 100).toString() + "." + (kotlin.math.abs(r) % 100).toString().padStart(2, '0') }
    private fun clean(t: String) = buildString { t.forEach { c -> append(if (c.code in 32..126) c else if (c == '\u00B7' || c == '\u2013' || c == '\u2014') '-' else '?') } }
        .replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
    private fun col(c: Int) = n(((c shr 16) and 255) / 255f) + " " + n(((c shr 8) and 255) / 255f) + " " + n((c and 255) / 255f)
    /** x, y from the top-left, in points. */
    fun rect(x: Float, y: Float, w: Float, h: Float, color: Int) { sb.append(col(color)).append(" rg ").append(n(x)).append(' ').append(n(H - y - h)).append(' ').append(n(w)).append(' ').append(n(h)).append(" re f\n") }
    fun text(x: Float, y: Float, size: Float, s: String, color: Int = 0x111111, bold: Boolean = false) {
        sb.append("BT ").append(col(color)).append(" rg /").append(if (bold) "F2" else "F1").append(' ').append(n(size)).append(" Tf ").append(n(x)).append(' ').append(n(H - y - size)).append(" Td (").append(clean(s)).append(") Tj ET\n")
    }
    fun build(): ByteArray {
        val content = sb.toString()
        val objs = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R /F2 5 0 R >> >> /Contents 6 0 R >>",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>",
            "<< /Length ${content.length} >>\nstream\n$content\nendstream",
        )
        val out = StringBuilder("%PDF-1.4\n")
        val offsets = ArrayList<Int>()
        objs.forEachIndexed { i, o -> offsets.add(out.length); out.append("${i + 1} 0 obj\n").append(o).append("\nendobj\n") }
        val xref = out.length
        out.append("xref\n0 ${objs.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { out.append(it.toString().padStart(10, '0')).append(" 00000 n \n") }
        out.append("trailer\n<< /Size ${objs.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toString().encodeToByteArray()
    }
}

private val HEAT = listOf(0xEDEEF0, 0xD6E88A, 0xB5D84A, 0x8DBB1E, 0x5C8A0C)

/** The focus report as a PDF: totals, the week, and two month calendars. */
fun focusReportPdf(mayaName: String, stats: FocusStatsDto?, goalMinutes: Int): ByteArray {
    val today = todayYmd()
    val days = focusByDay(stats, today)
    val p = PdfPage()
    p.rect(0f, 0f, 595f, 110f, 0x0E0F10)
    p.text(40f, 34f, 26f, "MAYA focus report", 0xFFFFFF, true)
    p.text(40f, 70f, 13f, "${mayaName.ifBlank { "Maya" }}  -  ${today.third} ${Cal.MONTHS[today.second - 1]} ${today.first}", 0xC9CCD1)

    // totals
    val totals = listOf(
        "Today" to mins(stats?.focusMinutesToday ?: 0),
        "This week" to mins(stats?.weekMinutes?.sum() ?: 0),
        "Last week" to mins(stats?.lastWeekMinutes ?: 0),
        "All time" to ((stats?.totalFocusHours ?: 0.0).let { if (it >= 10) "${it.toInt()}h" else "${(it * 10).toInt() / 10.0}h" }),
    )
    totals.forEachIndexed { i, (label, value) ->
        val x = 40f + i * 133f
        p.rect(x, 135f, 123f, 70f, 0xF3F4F6)
        p.text(x + 12f, 147f, 10f, label, 0x6B7077)
        p.text(x + 12f, 168f, 20f, value, 0x111111, true)
    }
    p.text(40f, 222f, 11f, "Day streak: ${stats?.streakDays ?: 0}      Completed sessions: ${stats?.completedSessions ?: 0}      Daily goal: $goalMinutes min", 0x44484D)

    // this week bars
    p.text(40f, 252f, 15f, "This week", 0x111111, true)
    val week = (stats?.weekMinutes ?: emptyList()).let { it + List((7 - it.size).coerceAtLeast(0)) { 0 } }.take(7)
    val top = maxOf(week.maxOrNull() ?: 0, goalMinutes, 1)
    val baseY = 400f; val maxH = 110f
    week.forEachIndexed { i, v ->
        val x = 50f + i * 74f; val h = (v.toFloat() / top * maxH).coerceAtLeast(if (v > 0) 3f else 0f)
        p.rect(x, baseY - maxH, 52f, maxH, 0xF3F4F6)
        if (h > 0) p.rect(x, baseY - h, 52f, h, if (v >= goalMinutes) 0x8DBB1E else 0xB5D84A)
        p.text(x + 10f, baseY + 6f, 10f, Cal.DAYS[i], 0x6B7077)
        p.text(x + 4f, baseY + 20f, 10f, mins(v), 0x111111)
    }

    // two months
    for (k in 0..1) {
        val (y, m) = Cal.monthBack(today.first, today.second, 1 - k)
        val x0 = 40f + k * 270f; val y0 = 470f
        val dim = Cal.daysIn(y, m)
        var sum = 0; var best = 0; var goalDays = 0
        for (d in 1..dim) { val v = days[Cal.key(y, m, d)] ?: 0; sum += v; if (v > best) best = v; if (v >= goalMinutes) goalDays++ }
        p.text(x0, y0, 14f, "${Cal.MONTHS[m - 1]} $y", 0x111111, true)
        p.text(x0, y0 + 20f, 9.5f, "Total ${mins(sum)}   Goal days $goalDays   Best ${mins(best)}", 0x6B7077)
        Cal.DAYS.forEachIndexed { i, dn -> p.text(x0 + i * 36f + 8f, y0 + 40f, 8f, dn.take(2), 0x6B7077) }
        val lead = Cal.weekday(y, m, 1) - 1
        for (d in 1..dim) {
            val idx = lead + d - 1; val cx = x0 + (idx % 7) * 36f; val cy = y0 + 56f + (idx / 7) * 34f
            val isFuture = y == today.first && m == today.second && d > today.third
            val v = days[Cal.key(y, m, d)] ?: 0
            p.rect(cx, cy, 32f, 30f, if (isFuture) 0xFAFAFB else HEAT[heatLevel(v)])
            p.text(cx + 4f, cy + 4f, 9f, "$d", if (heatLevel(v) >= 3) 0xFFFFFF else 0x44484D, true)
            if (v > 0 && !isFuture) p.text(cx + 4f, cy + 17f, 8f, mins(v), if (heatLevel(v) >= 3) 0xFFFFFF else 0x44484D)
        }
    }
    p.text(40f, 800f, 9f, "Made with the MAYA companion app. Darker green means more focus that day.", 0x9AA0A6)
    return p.build()
}
