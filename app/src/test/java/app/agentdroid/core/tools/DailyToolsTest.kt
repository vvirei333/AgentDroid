package app.agentdroid.core.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DailyToolsTest {

    @Test
    fun `calendar accepts local minutes and optional seconds`() {
        assertEquals(
            "2026-12-31T23:45",
            CalendarValidation.parseLocalDateTime("2026-12-31T23:45")?.toString(),
        )
        assertEquals(
            "2026-12-31T23:45",
            CalendarValidation.parseLocalDateTime("2026-12-31T23:45:00")?.toString(),
        )
        assertNull(CalendarValidation.parseLocalDateTime("2026-12-31 23:45"))
        assertNull(CalendarValidation.parseLocalDateTime("2026-12-31T23:45:00Z"))
        assertNull(CalendarValidation.parseLocalDateTime("not a date"))
    }

    @Test
    fun `calendar titles are collapsed and bounded`() {
        assertEquals("Dentist", CalendarValidation.normalizeTitle("  Dentist  "))
        assertEquals("Dentist appointment", CalendarValidation.normalizeTitle("Dentist\n appointment"))
        assertNull(CalendarValidation.normalizeTitle("   "))
        assertNull(CalendarValidation.normalizeTitle("x".repeat(201)))
    }

    @Test
    fun `new tools have useful confirmation details`() {
        assertEquals("pancake recipe", ToolTargets.of("search_web", """{"query":"pancake recipe"}"""))
        assertEquals("Eiffel Tower", ToolTargets.of("open_maps", """{"query":"Eiffel Tower"}"""))
        val longQuery = "a".repeat(200)
        assertEquals(longQuery, ToolTargets.of("search_web", """{"query":"$longQuery"}"""))
        assertEquals("calendar", ToolTargets.of("create_calendar_event", """{"title":"Dentist","start":"2026-12-31T23:45"}"""))
        assertEquals(
            "Dentist · 2026-12-31T23:45",
            ToolTargets.detail("create_calendar_event", """{"title":"Dentist","start":"2026-12-31T23:45"}"""),
        )
        assertEquals(
            "https://example.com/a",
            ToolTargets.detail("web_fetch", """{"url":"https://example.com/a"}"""),
        )
        assertTrue(ToolTargets.detail("share_text", """{"text":"hello   world"}""") == "hello world")
    }
}