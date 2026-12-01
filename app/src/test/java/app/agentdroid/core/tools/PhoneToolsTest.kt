package app.agentdroid.core.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PhoneToolsTest {

    @Test
    fun `phone numbers are canonicalized and bounded`() {
        assertEquals("+79991234567", PhoneValidation.normalizeNumber("+7 (999) 123-45-67"))
        assertEquals("112", PhoneValidation.normalizeNumber(" 112 "))
        assertEquals("88005553535", PhoneValidation.normalizeNumber("8-800-555-35-35"))
        assertNull(PhoneValidation.normalizeNumber(""))
        assertNull(PhoneValidation.normalizeNumber("12"))
        assertNull(PhoneValidation.normalizeNumber("call me"))
        assertNull(PhoneValidation.normalizeNumber("+7+999"))
        assertNull(PhoneValidation.normalizeNumber("7+999"))
        assertNull(PhoneValidation.normalizeNumber("123456789012345678901"))
    }

    @Test
    fun `sms text keeps line breaks and rejects empty or huge bodies`() {
        assertEquals("line one\nline two", PhoneValidation.normalizeSmsText(" line one\nline two "))
        assertNull(PhoneValidation.normalizeSmsText("   "))
        assertNull(PhoneValidation.normalizeSmsText("x".repeat(1001)))
    }

    @Test
    fun `settings pages are a closed whitelist`() {
        listOf("settings", "wifi", "bluetooth", "mobile_data", "battery",
            "display", "sound", "notifications", "apps", "accessibility").forEach {
            assertEquals(it, SettingsValidation.normalizePage("  ${it.uppercase()}  "))
        }
        assertNull(SettingsValidation.normalizePage("developer"))
        assertNull(SettingsValidation.normalizePage(""))
    }

    @Test
    fun `phone targets are scoped to the number and page`() {
        assertEquals(
            "+79991234567",
            ToolTargets.of("open_dialer", """{"phone_number":"+7 (999) 123-45-67"}"""),
        )
        assertEquals(
            "+79991234567",
            ToolTargets.of("compose_sms", """{"phone_number":"+79991234567","text":"hi"}"""),
        )
        assertEquals("timer", ToolTargets.of("set_timer", """{"seconds":600}"""))
        assertEquals("wifi", ToolTargets.of("open_settings", """{"page":"wifi"}"""))
        assertTrue(ToolTargets.detail("set_timer", """{"seconds":600,"label":"tea"}""")
            ?.contains("10 min") == true)
        assertTrue(ToolTargets.detail(
            "compose_sms",
            """{"phone_number":"+79991234567","text":"hello there"}""",
        )?.contains("hello there") == true)
    }

}