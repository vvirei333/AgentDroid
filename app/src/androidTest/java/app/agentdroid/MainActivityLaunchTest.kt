package app.agentdroid

import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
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
            assertTrue(scenario.state == Lifecycle.State.RESUMED)
            scenario.onActivity { activity ->
                assertFalse(activity.isFinishing)
                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                assertTrue(content.childCount > 0)
            }
        }
    }
}
