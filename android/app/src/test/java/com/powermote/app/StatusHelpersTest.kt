package com.powermote.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusHelpersTest {

    @Test
    fun themeModeDarkness() {
        assertTrue(ThemeMode.System.isDark(systemDark = true))
        assertFalse(ThemeMode.System.isDark(systemDark = false))
        assertTrue(ThemeMode.Dark.isDark(false))
        assertTrue(ThemeMode.Black.isDark(false))
        assertFalse(ThemeMode.Light.isDark(true))
    }

    @Test
    fun uptimeShortFormatting() {
        assertEquals("2d 4h", formatUptimeShort(2 * 86400L + 4 * 3600L + 120))
        assertEquals("3h 12m", formatUptimeShort(3 * 3600L + 12 * 60L))
        assertEquals("45m", formatUptimeShort(45 * 60L))
    }

    @Test
    fun widgetStatusFormatting() {
        val info = PcInfo(batteryPercent = 87, batteryPlugged = true, uptimeSeconds = 2 * 86400L + 4 * 3600L)
        assertEquals("Online · 87% charging · up 2d 4h", WidgetStatus.format(info, true))
        assertEquals("Online · 87% · up 2d 4h", WidgetStatus.format(info.copy(batteryPlugged = false), true))
        assertEquals("Online", WidgetStatus.format(PcInfo(), true))
        assertEquals("Offline", WidgetStatus.format(info, false))
        assertEquals("PowerMote", WidgetStatus.format(null, null))
    }

    @Test
    fun statusMetaLineFormatting() {
        val target = PcTarget("192.168.0.5", 8765, "tok")
        val info = PcInfo(batteryPercent = 87, batteryPlugged = true, uptimeSeconds = 2 * 86400L + 4 * 3600L)
        assertEquals("192.168.0.5:8765 · 87% charging · up 2d 4h", statusMetaLine(target, info, true))
        assertEquals("192.168.0.5:8765", statusMetaLine(target, info, false))
        assertEquals("192.168.0.5:8765", statusMetaLine(target, null, true))
        assertEquals("Connect in settings", statusMetaLine(PcTarget("", 0, ""), info, true))
    }

    @Test
    fun remainingTimeFormatting() {
        assertEquals("moments", formatRemaining(0))
        assertEquals("less than a minute", formatRemaining(30_000))
        assertEquals("less than a minute", formatRemaining(20_000))
        assertEquals("1 min", formatRemaining(60_000))
        assertEquals("30 min", formatRemaining(29 * 60_000L + 500))
        assertEquals("1h", formatRemaining(60 * 60_000L))
        assertEquals("1h 30m", formatRemaining(90 * 60_000L))
        assertEquals("1d 2h", formatRemaining((86400 + 7200) * 1000L))
    }

    @Test
    fun sceneStepsAndDoctorReportText() {
        assertEquals("Lock → Monitor off → Play/Pause", sceneStepsText(listOf("lock", "monitoroff", "media_play_pause")))
        val report = buildDoctorReport(
            PcTarget("192.168.0.5", 8765, "tok"),
            listOf(
                DoctorCheck("Server reachable", "Answered in 12 ms", DoctorState.PASS),
                DoctorCheck("Wi-Fi discovery", "No reply", DoctorState.WARN),
            ),
        )
        assertTrue(report.contains("Target: 192.168.0.5:8765 (HTTP)"))
        assertTrue(report.contains("[PASS] Server reachable: Answered in 12 ms"))
        assertTrue(report.contains("[WARN] Wi-Fi discovery: No reply"))
    }

}
