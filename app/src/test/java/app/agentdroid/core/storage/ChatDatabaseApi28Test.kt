package app.agentdroid.core.storage

import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Same storage suite on API 28 (Android 9), the oldest widely used target. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ChatDatabaseApi28Test : ChatDatabaseTest()
