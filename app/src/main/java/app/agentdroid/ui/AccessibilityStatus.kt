package app.agentdroid.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.accessibility.AccessibilityManager

/**
 * Reads whether OUR accessibility service is enabled in Android settings.
 *
 * Lives in the app on purpose: the accessibility module is optional, so the
 * Trust screen must not link against its classes. Any enabled service that
 * belongs to this package counts — the app ships exactly one.
 */
object AccessibilityStatus {

    fun isServiceEnabled(context: Context): Boolean {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            ?: return false
        return try {
            manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { it.resolveInfo?.serviceInfo?.packageName == context.packageName }
        } catch (e: Exception) {
            false
        }
    }
}
