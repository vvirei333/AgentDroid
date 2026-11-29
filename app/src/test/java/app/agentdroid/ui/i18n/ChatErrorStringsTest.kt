package app.agentdroid.ui.i18n

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatErrorStringsTest {

    @Test
    fun networkFailurePointsAtConnectionAndBaseUrl() {
        val text = Lang.RU.strings.errorBody("network", "error sending request for url (http://x)")
        assertTrue(text, text.contains("интернет"))
        assertTrue(text, text.contains("Base URL"))
    }

    @Test
    fun authAndRateLimitAreExplainedWithoutRawStatus() {
        val ru = Lang.RU.strings
        val auth = ru.errorBody("provider", "status 401: invalid api key")
        assertTrue(auth, auth.contains("ключ"))
        assertFalse(auth, auth.contains("status 401"))

        val limited = ru.errorBody("provider", "status 429: slow down")
        assertTrue(limited, limited.contains("запрос"))
    }

    @Test
    fun everyCodeGetsAHumanBodyInBothLanguages() {
        for (lang in Lang.entries) {
            for (code in listOf("config", "network", "provider", "internal", "cancelled", "other")) {
                val text = lang.strings.errorBody(code, "technical detail")
                assertTrue("${lang.code}/$code must not be blank", text.isNotBlank())
                assertFalse("${lang.code}/$code leaked the raw detail", text.contains("technical detail"))
            }
        }
    }
}