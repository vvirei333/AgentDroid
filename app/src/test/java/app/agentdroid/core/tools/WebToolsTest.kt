package app.agentdroid.core.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetAddress

/** The network-facing tools must fail closed without touching the network. */
@RunWith(RobolectricTestRunner::class)
class WebToolsTest {

    @Test
    fun `search queries are normalized and bounded`() {
        assertEquals("pancake recipe", WebQueryValidation.normalizeQuery("  pancake\n recipe  "))
        assertNull(WebQueryValidation.normalizeQuery("   "))
        assertNull(WebQueryValidation.normalizeQuery("x".repeat(301)))
    }

    @Test
    fun `loopback and private addresses are blocked`() {
        listOf("127.0.0.1", "10.1.2.3", "172.16.0.1", "192.168.1.1", "169.254.1.1",
            "100.64.0.1", "198.18.0.1", "0.0.0.0", "0.1.2.3", "255.255.255.255",
            "::1", "fc00::1",
        ).forEach { assertTrue(it, WebAddressGuard.isBlocked(InetAddress.getByName(it))) }
        assertFalse(WebAddressGuard.isBlocked(InetAddress.getByName("8.8.8.8")))
        assertFalse(WebAddressGuard.isBlocked(InetAddress.getByName("1.1.1.1")))
    }

    @Test
    fun `non-web and malformed urls are rejected before fetching`() {
        listOf("file:///etc/passwd", "javascript:alert(1)", "not a url",
            "http://localhost:8080/", "http://127.0.0.1/", "http://192.168.0.1/",
            "http://user:password@example.com/",
        ).forEach {
            val error = runCatching { WebAddressGuard.validate(it) }.exceptionOrNull()
            assertTrue("must reject $it", error is IllegalArgumentException)
        }
    }

    @Test
    fun `html becomes readable text without scripts`() {
        val html = "<html><head><title>Hi &amp; bye</title>" +
            "<style>body{display:none}</style><script>steal()</script></head>" +
            "<body><h1>Heading</h1><p>Hello&nbsp;world &amp; friends.</p></body></html>"
        assertEquals("Hi & bye", WebContent.title(html))
        val text = WebContent.readable(html, 1000)
        assertTrue(text, text.contains("Heading"))
        assertTrue(text, text.contains("Hello world & friends."))
        assertFalse(text, text.contains("steal"))
        assertFalse(text, text.contains("display:none"))
    }

    @Test
    fun `long text is truncated on a boundary`() {
        val text = WebContent.readable("<p>" + ("word ".repeat(100)) + "</p>", 80)
        assertTrue(text, text.length <= 81)
        assertTrue(text, text.endsWith("…"))
    }
}