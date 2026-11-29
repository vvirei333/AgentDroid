package app.agentdroid.permission

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Trust presets and SAF tree grants on API 28. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class TrustPresetsApi28Test : TrustPresetsTest()
