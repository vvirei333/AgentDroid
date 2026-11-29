package app.agentdroid.tools.termux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.test.core.app.ApplicationProvider
import org.junit.Test

/**
 * Security tests for the allowlist and argv construction: the model can
 * only trigger the fixed ops with whitelisted argument shapes; nothing is
 * ever concatenated into a shell string.
 */
//@RunWith(RobolectricTestRunner::class)
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35])
class TermuxOpsTest {

    @Test
    fun `allowlist contains exactly the reviewed ops`() {
        assertEquals(setOf("uname", "whoami", "df", "echo", "ls"), TermuxOps.OPS.keys)
    }

    @Test
    fun `unknown op is rejected`() {
        val v = TermuxOps.validate("""{"op":"rm","args":["-rf","/"]}""")
        assertTrue(v is TermuxOps.Validation.Rejected)
    }

    @Test
    fun `missing op is rejected`() {
        assertTrue(TermuxOps.validate("""{"args":[]}""") is TermuxOps.Validation.Rejected)
    }

    @Test
    fun `uname builds argv with fixed binary path`() {
        val v = TermuxOps.validate("""{"op":"uname","args":[]}""")
        val ok = v as TermuxOps.Validation.Ok
        assertEquals(listOf("/data/data/com.termux/files/usr/bin/uname"), ok.argv)
    }

    @Test
    fun `echo validates text against the whitelist`() {
        val v = TermuxOps.validate("""{"op":"echo","args":["hello world, ok!"]}""")
        assertEquals(
            listOf("/data/data/com.termux/files/usr/bin/echo", "hello world, ok!"),
            (v as TermuxOps.Validation.Ok).argv,
        )
    }

    @Test
    fun `echo rejects shell metacharacters in text`() {
        // Backticks/quotes/$ are NOT in the whitelist pattern.
        val v = TermuxOps.validate("""{"op":"echo","args":["`id`"]}""")
        assertTrue(v is TermuxOps.Validation.Rejected)
    }

    @Test
    fun `echo rejects overlong text`() {
        val long = "a".repeat(1001)
        assertTrue(TermuxOps.validate("""{"op":"echo","args":["$long"]}""") is TermuxOps.Validation.Rejected)
    }

    @Test
    fun `ls rejects traversal and relative paths`() {
        assertTrue(TermuxOps.validate("""{"op":"ls","args":["../../etc"]}""") is TermuxOps.Validation.Rejected)
        assertTrue(TermuxOps.validate("""{"op":"ls","args":["relative/path"]}""") is TermuxOps.Validation.Rejected)
        assertTrue(TermuxOps.validate("""{"op":"ls","args":["/data/data/com.termux/files/home;rm"]}""") is TermuxOps.Validation.Rejected)
        // Absolute clean paths pass.
        assertTrue(
            TermuxOps.validate("""{"op":"ls","args":["/data/data/com.termux/files/home"]}""")
                is TermuxOps.Validation.Ok
        )
    }

    @Test
    fun `ls rejects traversal hiding inside a longer path`() {
        // TECH_DEBT #26: the character whitelist admits "..", so the path
        // needs an explicit segment check.
        listOf(
            "/data/data/com.termux/files/home/../../etc",
            "/data/data/./com.termux",
            "/data/data/com.termux//files",
            "/data/data/com.termux/files/..",
        ).forEach { path ->
            assertTrue(
                "should reject $path",
                TermuxOps.validate("""{"op":"ls","args":["$path"]}""") is TermuxOps.Validation.Rejected,
            )
        }
        // A dotted-but-legitimate name is still fine.
        assertTrue(
            TermuxOps.validate("""{"op":"ls","args":["/data/data/com.termux/files/home/x..y"]}""")
                is TermuxOps.Validation.Ok,
        )
    }

    @Test
    fun `extra arguments are rejected`() {
        assertTrue(TermuxOps.validate("""{"op":"uname","args":["a","b"]}""") is TermuxOps.Validation.Rejected)
    }

    @Test
    fun `required arg missing is rejected`() {
        assertTrue(TermuxOps.validate("""{"op":"echo","args":[]}""") is TermuxOps.Validation.Rejected)
    }
}
