package app.agentdroid.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.room.Room
import app.agentdroid.core.storage.ChatDatabase
import app.agentdroid.ui.i18n.LocalStrings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Audit trail viewer (M4): what the agent did, when, and with what permission.
 *
 * Rendering rules: the DB stores the decision, the UI owns the wording — no
 * Kotlin toString() output ever reaches the user.
 */
@Composable
fun ActivityScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val db = remember {
        Room.databaseBuilder(
            context.applicationContext as Application,
            ChatDatabase::class.java,
            ChatDatabase.NAME,
        ).build()
    }
    val events by remember { db.auditDao().recent() }.collectAsState(initial = emptyList())
    val s = LocalStrings.current

    val fmt = remember { SimpleDateFormat("dd.MM HH:mm:ss", Locale.US) }
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(s.auditTitle, style = MaterialTheme.typography.titleMedium)
        Text(
            s.auditBody,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 32.dp),
        ) {
            items(events) { e ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        actionLabel(e.action, s),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier
                            .background(
                                actionColor(e.action, MaterialTheme.colorScheme.error),
                                RoundedCornerShape(4.dp),
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(e.tool, style = MaterialTheme.typography.bodyMedium)
                        if (e.detail.isNotBlank()) {
                            Text(
                                humanDetail(e.detail, s),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            fmt.format(Date(e.ts)),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
            if (events.isEmpty()) {
                item {
                    Text(
                        s.auditEmpty,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

/** Event type → short verb. Unknown actions are shown as-is (never hidden). */
private fun actionLabel(action: String, s: app.agentdroid.ui.i18n.Strings): String = when (action) {
    "EXECUTED" -> s.actRan
    "DENIED" -> s.actDenied
    "TOOL_REQUESTED" -> s.actAsked
    "GRANT_SET" -> s.actGrant
    else -> action.lowercase()
}

private fun actionColor(action: String, errorColor: Color): Color = when (action) {
    "EXECUTED" -> Color(0xFF2E7D32)
    "DENIED" -> Color(0xFFB3261E)
    "TOOL_REQUESTED" -> Color(0xFF8D6E00)
    "GRANT_SET" -> Color(0xFF1E5F8D)
    else -> errorColor
}

/**
 * Cleans legacy rows written before the wording fix (raw toString output) and
 * keeps new rows untouched.
 */
private fun humanDetail(detail: String, s: app.agentdroid.ui.i18n.Strings): String = when {
    detail.startsWith("Allow(") || detail == "allowed" -> s.detailAllowed
    detail.startsWith("Deny(") || detail == "policy DENY" || detail == "denied by policy" -> s.detailDenied
    detail.startsWith("NeedsUser(") -> s.detailWaiting
    detail == "confirmed by user" -> s.detailConfirmed
    detail.contains("ALLOW_PERSISTENT set by user") || detail == "granted persistently by the user" ->
        s.detailGranted
    detail.startsWith("granted persistently for '") ->
        s.detailGrantedFor(detail.removePrefix("granted persistently for '").removeSuffix("'"))
    detail == "allowed by persistent grant" -> s.detailAllowedPersistent
    detail == "allowed by session grant" -> s.detailAllowedSession
    detail.startsWith("platform capability off: '") ->
        s.capabilityOffDetail(detail.substringAfter("off: '").substringBefore("'"))
    detail.startsWith("denied: ") -> s.detailDenied + ": " + detail.removePrefix("denied: ")
    detail.contains("requires confirmation before execution") ||
        detail.contains("always requires confirmation") -> s.confirmationReason(detail)
    else -> detail
}