package app.agentdroid

import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device smoke test: the real activity inflates Compose content and the Rust
 * runtime loads on the device ABI. Catches packaging/R8/native-lib breakage
 * that JVM tests cannot see.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityLaunchTest {

    @Test
    fun activityLaunchesAndAttachesComposeContent() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            // Deliberately do not require RESUMED: a locked screen stops the
            // activity, but the smoke test only cares that content inflated and
            // the native runtime did not crash the process.
            scenario.onActivity { activity ->
                assertFalse(activity.isFinishing)
                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                assertTrue(content.childCount > 0)
            }
        }
    }
}
