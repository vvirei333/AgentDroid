package app.agentdroid.plugin

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PluginGrantsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val first = "ab".repeat(32)
    private val second = "cd".repeat(32)

    @Before
    fun clear() {
        PluginGrants(context).enabledPackages().forEach { PluginGrants(context).disable(it) }
    }

    @Test
    fun persistsPinnedSigners() {
        val grants = PluginGrants(context)
        grants.enable("com.example.weather", setOf(first, second))
        assertTrue(grants.isEnabled("com.example.weather"))
        assertEquals(setOf(first, second), PluginGrants(context).signers("com.example.weather"))
        assertEquals(setOf(first, second), PluginGrants(context).allSigners())
        assertEquals(listOf("com.example.weather"), PluginGrants(context).enabledPackages())
    }

    @Test
    fun disableRemovesTheGrant() {
        val grants = PluginGrants(context)
        grants.enable("com.example.weather", setOf(first))
        grants.disable("com.example.weather")
        assertFalse(grants.isEnabled("com.example.weather"))
        assertTrue(grants.allSigners().isEmpty())
    }

    @Test
    fun malformedPersistedGrantFailsClosed() {
        PluginGrants(context).enable("com.example.weather", setOf(first))
        context.getSharedPreferences("agentdroid_plugins", Context.MODE_PRIVATE)
            .edit().putString("grant_com.example.weather", "not-json").commit()
        assertFalse(PluginGrants(context).isEnabled("com.example.weather"))
        assertTrue(PluginGrants(context).allSigners().isEmpty())
    }
}
