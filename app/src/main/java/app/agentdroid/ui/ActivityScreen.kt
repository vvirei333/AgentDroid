package app.agentdroid.ui

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import app.agentdroid.ui.i18n.Strings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Audit trail viewer (M4): what the agent did, when, and with what permission.
 *
 * Rendering rules: the DB stores the decision, the UI owns the wording — no
 * Kotlin toString() output ever reaches the user. Colors come from M3 roles,
 * so status badges stay legible in light, dark and dynamic themes.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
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
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(s.auditTitle, style = MaterialTheme.typography.titleLarge) },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        Text(
            s.auditBody,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (events.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    Text(
                        s.auditEmpty,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 32.dp),
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                items(events) { e ->
                    ListItem(
                        leadingContent = {
                            StatusBadge(actionLabel(e.action, s), e.action)
                        },
                        headlineContent = { Text(e.tool) },
                        supportingContent = {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (e.detail.isNotBlank()) {
                                    Text(humanDetail(e.detail, s))
                                }
                                Text(
                                    fmt.format(Date(e.ts)),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = Color.Transparent,
                        ),
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
        }
    }
}

/** One audit action as an M3 tonal badge. */
@Composable
private fun StatusBadge(label: String, action: String) {
    val scheme = MaterialTheme.colorScheme
    val container = when (action) {
        "EXECUTED" -> scheme.primaryContainer
        "DENIED" -> scheme.errorContainer
        "TOOL_REQUESTED" -> scheme.tertiaryContainer
        "GRANT_SET" -> scheme.secondaryContainer
        else -> scheme.surfaceContainerHighest
    }
    val content = when (action) {
        "EXECUTED" -> scheme.onPrimaryContainer
        "DENIED" -> scheme.onErrorContainer
        "TOOL_REQUESTED" -> scheme.onTertiaryContainer
        "GRANT_SET" -> scheme.onSecondaryContainer
        else -> scheme.onSurfaceVariant
    }
    Surface(shape = MaterialTheme.shapes.small, color = container, contentColor = content) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/** Event type → short verb. Unknown actions are shown as-is (never hidden). */
private fun actionLabel(action: String, s: Strings): String = when (action) {
    "EXECUTED" -> s.actRan
    "DENIED" -> s.actDenied
    "TOOL_REQUESTED" -> s.actAsked
    "GRANT_SET" -> s.actGrant
    else -> action.lowercase()
}

/**
 * Cleans legacy rows written before the wording fix (raw toString output) and
 * keeps new rows untouched.
 */
private fun humanDetail(detail: String, s: Strings): String = when {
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