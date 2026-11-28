package app.agentdroid.ui

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.agentdroid.permission.Grant
import app.agentdroid.permission.PermissionManager
import app.agentdroid.permission.ToolPolicy

/**
 * Autonomous Mode / trusted permissions screen (M4).
 *
 * Shows per-tool grant policies, granted SAF directories with revoke, and
 * platform capability switches (MediaStore Downloads). Every change here is
 * user-driven; the model has no path into this screen.
 */
@Composable
fun TrustSection() {
    val context = LocalContextApplication()
    val permissions = remember { PermissionManager.get(context) }
    var revision by remember { mutableStateOf(0) } // force recompose on edits

    Text("Autonomous Mode", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp))
    Text(
        "Set trust boundaries per tool. The agent works inside them without " +
            "repeated confirmations. Grants are scoped: file tools can only " +
            "touch granted directories, Downloads tool — the Downloads collection.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    val tools = listOf(
        "get_device_info",
        "fs_list",
        "fs_read",
        "fs_create",
        "downloads_create",
    )
    Text("Tool grants", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    tools.forEach { tool ->
        val policy = remember(revision) { permissions.getPolicy(tool) }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(tool, style = MaterialTheme.typography.bodyMedium)
                Text(
                    describeGrant(policy.grant),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = {
                permissions.setPolicy(tool, ToolPolicy(nextGrant(policy.grant)))
                revision++
            }) { Text("Change") }
        }
    }

    Text("Granted directories (SAF)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    val trees = remember(revision) { permissions.listTreeGrants() }
    if (trees.isEmpty()) {
        Text("None granted", style = MaterialTheme.typography.bodySmall)
    } else {
        trees.forEach { uri: Uri ->
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(shortUri(uri), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    permissions.revokeTrees()
                    revision++
                }) { Text("Revoke") }
            }
        }
    }

    Text("Platform capabilities", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    val downloadsEnabled = remember(revision) { permissions.isCapabilityEnabled("downloads_mediastore") }
    Row(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text("MediaStore Downloads", style = MaterialTheme.typography.bodyMedium)
            Text(
                "Allows downloads_create to write into the public Downloads collection",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = downloadsEnabled, onCheckedChange = {
            permissions.setCapabilityEnabled("downloads_mediastore", it)
            revision++
        })
    }
}

private fun describeGrant(g: Grant): String = when (g) {
    Grant.ASK -> "Confirm each time"
    Grant.DENY -> "Denied"
    Grant.ALLOW_SESSION -> "Allowed (this session)"
    Grant.ALLOW_PERSISTENT -> "Allowed (persistent, scoped)"
}

private fun nextGrant(current: Grant): Grant = when (current) {
    Grant.ASK -> Grant.ALLOW_PERSISTENT
    Grant.ALLOW_PERSISTENT -> Grant.DENY
    Grant.DENY -> Grant.ASK
    Grant.ALLOW_SESSION -> Grant.ALLOW_PERSISTENT
}

private fun shortUri(uri: Uri): String =
    java.net.URLDecoder.decode(uri.toString(), Charsets.UTF_8.name())
        .replace("content://com.android.externalstorage.documents/tree/", "")

@Composable
private fun LocalContextApplication(): Application {
    val context = androidx.compose.ui.platform.LocalContext.current
    return context.applicationContext as Application
}
