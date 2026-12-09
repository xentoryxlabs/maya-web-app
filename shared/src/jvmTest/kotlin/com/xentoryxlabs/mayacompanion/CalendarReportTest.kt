package com.xentoryxlabs.mayacompanion

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CalendarReportTest {
    @Test fun weekdaysAndEpoch() {
        assertEquals(4, Cal.weekday(1970, 1, 1)) // Thursday
        assertEquals(3, Cal.weekday(2026, 12, 9)) // Wednesday
        assertEquals(1, Cal.weekday(2024, 1, 1)) // Monday
        assertEquals(7, Cal.weekday(2023, 12, 31)) // Sunday
        assertEquals(Triple(2024, 2, 29), Cal.fromEpoch(Cal.toEpoch(2024, 2, 29)))
        assertEquals(Triple(1969, 12, 31), Cal.fromEpoch(-1))
        assertEquals(29, Cal.daysIn(2024, 2)); assertEquals(28, Cal.daysIn(2100, 2))
        assertEquals(Pair(2025, 12), Cal.monthBack(2026, 1, 1)); assertEquals(Pair(2025, 2), Cal.monthBack(2026, 2, 12))
        assertEquals("2026-12-09", Cal.keyOf(Cal.toEpoch(2026, 12, 9)))
    }

    @Test fun pdfIsWellFormed() {
        val stats = FocusStatsDto(focusMinutesToday = 25, streakDays = 3, totalFocusHours = 12.5, completedSessions = 40, weekMinutes = listOf(10, 40, 0, 90, 30, 0, 5), lastWeekMinutes = 200, dayMinutes = mapOf("2026-12-01" to 45, "2026-12-02" to 100))
        val bytes = focusReportPdf("Tanha (Beats) – test", stats, 40)
        val text = bytes.decodeToString()
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        // every xref offset points at "N 0 obj"
        val xref = text.substringAfter("xref\n").lines()
        val offsets = xref.drop(2).takeWhile { it.endsWith(" n ") }.map { it.take(10).toInt() }
        assertEquals(6, offsets.size)
        offsets.forEachIndexed { i, o -> assertTrue(text.substring(o).startsWith("${i + 1} 0 obj"), "object ${i + 1} at $o") }
        val startxref = text.substringAfter("startxref\n").lines().first().toInt()
        assertTrue(text.substring(startxref).startsWith("xref"))
        val len = Regex("""/Length (\d+)""").find(text)!!.groupValues[1].toInt()
        val stream = text.substringAfter("stream\n").substringBefore("\nendstream")
        assertEquals(len, stream.length)
        java.io.File(System.getenv("TEMP") ?: ".", "maya-report-test.pdf").writeBytes(bytes)
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    @Test fun cardImageMatchesFirmwareFormat() {
        val m = androidx.compose.ui.text.TextMeasurer(androidx.compose.ui.text.font.createFontFamilyResolver(), androidx.compose.ui.unit.Density(1f), androidx.compose.ui.unit.LayoutDirection.Ltr)
        val img = renderDialogueCard("Hello Maya, I love you so much!", m)
        val bytes = kotlin.io.encoding.Base64.decode(img.base64)
        assertEquals(8 + 24 * 120, bytes.size) // palette + 188px rows padded to 24 bytes
        assertEquals(listOf<Byte>(0, 0, 0, -1, -1, -1, -1, -1), bytes.take(8))
        assertTrue(img.textHeight in 10..44, "height ${img.textHeight}")
        var white = 0
        for (i in 8 until bytes.size) white += Integer.bitCount(bytes[i].toInt() and 255)
        assertTrue(white in 100..6000, "white pixels $white")
        // draw it as text to look at
        val rows = (0 until 120).filter { y -> (0 until 24).any { bytes[8 + y * 24 + it].toInt() != 0 } }
        println("TEXT ROWS ${rows.first()}..${rows.last()} height=${img.textHeight} white=$white")
        for (y in rows.first()..rows.last() step 2) println((0 until 188 step 2).joinToString("") { x -> if ((bytes[8 + y * 24 + x / 8].toInt() shr (7 - x % 8)) and 1 == 1) "#" else "." })
        val long = renderDialogueCard("x ".repeat(80), m)
        assertTrue(!long.fits, "a long line must not fit")
    }
}
