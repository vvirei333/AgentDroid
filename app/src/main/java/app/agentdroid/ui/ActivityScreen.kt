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

    val fmt = remember { SimpleDateFormat("dd.MM HH:mm:ss", Locale.US) }
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("Audit Log", style = MaterialTheme.typography.titleMedium)
        Text(
            "Every permission decision and tool execution. The model cannot write here.",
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
                        actionLabel(e.action),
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
                                humanDetail(e.detail),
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
                        "Nothing recorded yet. Tool activity shows up here as soon as the agent acts.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

/** Event type → short verb. Unknown actions are shown as-is (never hidden). */
private fun actionLabel(action: String): String = when (action) {
    "EXECUTED" -> "ran"
    "DENIED" -> "denied"
    "TOOL_REQUESTED" -> "asked"
    "GRANT_SET" -> "grant"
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
private fun humanDetail(detail: String): String = when {
    detail.startsWith("Allow(") -> "allowed"
    detail.startsWith("Deny(") -> "denied by policy"
    detail.startsWith("NeedsUser(") -> "waiting for the user"
    detail.contains("ALLOW_PERSISTENT set by user") -> "granted persistently by the user"
    detail == "policy DENY" -> "denied by policy"
    else -> detail
}