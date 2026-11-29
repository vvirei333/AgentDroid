package app.agentdroid.permission

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Permission decisions and persistence on API 28. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PermissionManagerApi28Test : PermissionManagerTest()
