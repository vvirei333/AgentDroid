package app.agentdroid.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.permission.Grant
import app.agentdroid.permission.PermissionManager
import app.agentdroid.permission.Preset
import app.agentdroid.permission.ToolPolicy
import app.agentdroid.permission.TrustPresets

/**
 * Autonomous Mode / trusted permissions screen (M4+M5).
 *
 * M5 additions: per-directory grants with individual revoke, batch trust
 * presets with FULL preview before apply, and a one-tap "revoke everything"
 * — also previewed. No preset can grant Sensitive tools persistently.
 */
@Composable
fun TrustSection(knownTools: List<Tool>) {
    val context = LocalContextApplication()
    val permissions = remember { PermissionManager.get(context) }
    var revision by remember { mutableStateOf(0) } // force recompose on edits

    // Preview state: shown as a dialog before anything is applied.
    var previewLines by remember { mutableStateOf<List<String>?>(null) }
    var previewTitle by remember { mutableStateOf("") }
    var previewAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    Text("Autonomous Mode", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp))
    Text(
        "Set trust boundaries per tool and per directory. The agent works inside " +
            "them without repeated confirmations. Revoke anything at any time.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // -- Batch presets (M5) ---------------------------------------------------

    Text("Trust presets", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    val toolNames = knownTools.map { it.name }
    val activePreset = remember(revision) { Preset.entries.firstOrNull { matchesPreset(permissions, it, toolNames) } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Preset.entries.forEach { preset ->
            FilterChip(
                selected = preset == activePreset,
                onClick = {
                    previewTitle = "Apply preset: ${preset.name.lowercase().replaceFirstChar { it.uppercase() }}"
                    previewLines = TrustPresets.describe(preset)
                        .let { listOf(it, "") } +
                        TrustPresets.policies(preset, toolNames)
                            .map { "• ${it.first} → ${describeGrant(it.second)}" } +
                        listOf("", "Sensitive tools always require confirmation regardless.")
                    previewAction = {
                        TrustPresets.policies(preset, toolNames).forEach { (tool, grant) ->
                            permissions.setPolicy(tool, ToolPolicy(grant))
                        }
                        revision++
                    }
                },
                label = { Text(preset.name.lowercase().replaceFirstChar { it.uppercase() }) },
            )
        }
    }
    Text(
        activePreset?.let { TrustPresets.describe(it) }
            ?: "Custom mix — the current grants do not match any preset.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )

    // -- Per-tool grants ------------------------------------------------------

    Text("Tool grants", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    knownTools.forEach { tool ->
        val policy = remember(revision, tool.name) { permissions.getPolicy(tool.name) }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(tool.name, style = MaterialTheme.typography.bodyMedium)
                Text(
                    describeGrant(policy.grant),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = {
                permissions.setPolicy(tool.name, ToolPolicy(nextGrant(policy.grant)))
                revision++
            }) { Text("Change") }
        }
    }

    // -- Granted directories (per-directory scopes, M5) -----------------------

    Text("Granted directories (SAF)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    val trees = remember(revision) { permissions.listTreeGrants() }
    if (trees.isEmpty()) {
        Text("None granted", style = MaterialTheme.typography.bodySmall)
    } else {
        trees.forEach { uri ->
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(treeLabel(permissions, uri), style = MaterialTheme.typography.bodySmall)
                    Text(
                        "fs tools can read and write here",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = {
                    previewTitle = "Revoke directory"
                    previewLines = listOf("Revoke access to '${treeLabel(permissions, uri)}'? " +
                        "fs tools will no longer reach it.")
                    previewAction = {
                        permissions.revokeTree(uri)
                        revision++
                    }
                }) { Text("Revoke") }
            }
        }
    }

    // -- Platform capabilities --------------------------------------------------

    Text("Platform capabilities", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    val capabilities = listOf(
        Triple(
            "downloads_mediastore",
            "Downloads",
            "Lets downloads_create save files into the public Downloads collection " +
                "(MediaStore, so any file manager can open them).",
        ),
        Triple(
            "termux_enabled",
            "Termux",
            "Lets the agent run a short allowlisted set of commands " +
                "(uname, whoami, df, echo, ls) inside the Termux app. " +
                "Requires Termux installed and its RUN_COMMAND permission granted.",
        ),
    )
    capabilities.forEach { (id, title, description) ->
        val enabled = remember(revision, id) { permissions.isCapabilityEnabled(id) }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = enabled, onCheckedChange = {
                permissions.setCapabilityEnabled(id, it)
                revision++
            })
        }
    }

    // -- Revoke everything (M5) --------------------------------------------------

    val capabilitiesList = capabilities.map { it.first }

    OutlinedButton(
        onClick = {
            previewTitle = "Revoke all trust"
            previewLines = listOf(
                "This resets ALL tool grants to \"Confirm each time\",",
                "revokes ALL granted directories, and disables ALL capabilities.",
                "",
                "The agent will ask for confirmation on the next action.",
            )
            previewAction = {
                permissions.revokeAllTrust(
                    toolNames,
                    capabilitiesList,
                )
                revision++
            }
        },
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
        modifier = Modifier.padding(top = 12.dp),
    ) { Text("Revoke all trust") }

    // -- Preview dialog -----------------------------------------------------------

    previewLines?.let { lines ->
        AlertDialog(
            onDismissRequest = { previewLines = null; previewAction = null },
            title = { Text(previewTitle) },
            text = {
                Column {
                    lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    previewAction?.invoke()
                    previewLines = null
                    previewAction = null
                }) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { previewLines = null; previewAction = null }) { Text("Cancel") }
            },
        )
    }
}

private fun treeLabel(permissions: PermissionManager, uri: android.net.Uri): String =
    permissions.treePath(uri).ifBlank { uri.toString() }

/** True when every tool's current grant equals what the preset would set. */
private fun matchesPreset(
    permissions: PermissionManager,
    preset: Preset,
    tools: List<String>,
): Boolean {
    val expected = TrustPresets.policies(preset, tools).toMap()
    return tools.all { permissions.getPolicy(it).grant == (expected[it] ?: Grant.ASK) }
}

private fun describeGrant(g: Grant): String = when (g) {
    Grant.ASK -> "Confirm each time"
    Grant.DENY -> "Denied"
    Grant.ALLOW_SESSION -> "Allowed (this session)"
    Grant.ALLOW_PERSISTENT -> "Allowed (persistent)"
}

private fun nextGrant(current: Grant): Grant = when (current) {
    Grant.ASK -> Grant.ALLOW_PERSISTENT
    Grant.ALLOW_PERSISTENT -> Grant.DENY
    Grant.DENY -> Grant.ASK
    Grant.ALLOW_SESSION -> Grant.ALLOW_PERSISTENT
}

@Composable
private fun LocalContextApplication(): Application {
    val context = androidx.compose.ui.platform.LocalContext.current
    return context.applicationContext as Application
}
