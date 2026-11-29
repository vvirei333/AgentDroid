package app.agentdroid

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.agentdroid.plugin.InstalledPluginPackageSource
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real PackageManager signing/APK metadata; no fake plugin needed. */
@RunWith(AndroidJUnit4::class)
class PluginPackageInstrumentedTest {

    @Test
    fun readsOwnSignerAndApk() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pkg = InstalledPluginPackageSource(context).load(context.packageName)
        assertNotNull(pkg)
        assertTrue(pkg!!.signerDigests.single().matches(Regex("^[0-9a-f]{64}$")))
        assertTrue(File(pkg.apkPath).isFile)
        assertTrue(pkg.debuggable)
    }
}
