package app.agentdroid.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.room.Room
import app.agentdroid.core.storage.ChatDatabase
import kotlinx.coroutines.flow.flowOf
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Audit trail viewer (M4): what the agent did, when, and with what permission. */
@Composable
fun ActivityScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val db = remember { Room.databaseBuilder(context.applicationContext as Application, ChatDatabase::class.java, ChatDatabase.NAME).build() }
    val events by remember { db.auditDao().recent() }.collectAsState(initial = emptyList())

    val fmt = remember { SimpleDateFormat("HH:mm:ss dd.MM", Locale.US) }
    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Text("Audit Log", style = MaterialTheme.typography.titleMedium)
        Text(
            "Every permission decision and tool execution. The model cannot write here.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LazyColumn(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            items(events) { e ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(
                        "${fmt.format(Date(e.ts))}  [${e.action}] ${e.tool}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (e.detail.isNotBlank()) {
                        Text(
                            e.detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (events.isEmpty()) {
                item { Text("No events yet.", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
