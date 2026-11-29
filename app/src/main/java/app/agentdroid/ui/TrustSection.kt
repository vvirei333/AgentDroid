package app.agentdroid.ui

import android.app.Application
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.permission.Grant
import app.agentdroid.permission.PermissionManager
import app.agentdroid.permission.PlatformCapabilities
import app.agentdroid.permission.Preset
import app.agentdroid.permission.ToolPolicy
import app.agentdroid.permission.TrustPresets
import app.agentdroid.ui.i18n.LocalStrings
import app.agentdroid.ui.i18n.Strings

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
    val s = LocalStrings.current
    val permissions = remember { PermissionManager.get(context) }
    var revision by remember { mutableStateOf(0) } // force recompose on edits

    // Preview state: shown as a dialog before anything is applied.
    var previewLines by remember { mutableStateOf<List<String>?>(null) }
    var previewTitle by remember { mutableStateOf("") }
    var previewAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    Text(s.autonomousMode, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp))
    Text(
        s.autonomousBody,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // -- Batch presets (M5) ---------------------------------------------------

    Text(s.trustPresets, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    val toolNames = knownTools.map { it.name }
    val activePreset = remember(revision) { Preset.entries.firstOrNull { matchesPreset(permissions, it, toolNames) } }
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Preset.entries.forEach { preset ->
            FilterChip(
                selected = preset == activePreset,
                onClick = {
                    previewTitle = s.presetTitle(s.presetLabel(preset.name))
                    previewLines = s.presetDesc(preset.name)
                        .let { listOf(it, "") } +
                        TrustPresets.policies(preset, toolNames)
                            .map { "• ${it.first} → ${describeGrant(it.second, s)}" } +
                        listOf("", s.presetSensitiveNote)
                    previewAction = {
                        TrustPresets.policies(preset, toolNames).forEach { (tool, grant) ->
                            permissions.setPolicy(tool, ToolPolicy(grant))
                        }
                        revision++
                    }
                },
                label = { Text(s.presetLabel(preset.name), maxLines = 1, softWrap = false) },
            )
        }
    }
    Text(
        activePreset?.let { s.presetDesc(it.name) }
            ?: s.customMix,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )

    // -- Per-tool grants ------------------------------------------------------

    Text(s.toolGrants, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    knownTools.forEach { tool ->
        val policy = remember(revision, tool.name) { permissions.getPolicy(tool.name) }
        val capability = PlatformCapabilities.capabilityFor(tool.name)
        val capabilityOn = capability == null ||
            remember(revision, capability) { permissions.isCapabilityEnabled(capability) }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(tool.name, style = MaterialTheme.typography.bodyMedium)
                Text(
                    describeGrant(policy.grant, s),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // A grant without its platform capability is a promise the
                // tool cannot keep: say so where the grant is displayed.
                if (!capabilityOn && policy.grant != Grant.DENY) {
                    Text(
                        s.capabilityOff,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
            TextButton(onClick = {
                permissions.setPolicy(tool.name, ToolPolicy(nextGrant(policy.grant)))
                revision++
            }) { Text(s.change) }
        }
    }

    // -- Per-target grants (device actions: this site / this app) -------------

    Text(s.targetGrants, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    val targetGrants = remember(revision) { permissions.listTargetGrants() }
    if (targetGrants.isEmpty()) {
        Text(s.noneGranted, style = MaterialTheme.typography.bodySmall)
    } else {
        Text(
            s.targetGrantsBody,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        targetGrants.forEach { (tool, target) ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(target, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        s.targetToolName(tool),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = {
                    permissions.revokeTargetGrant(tool, target)
                    revision++
                }) { Text(s.revoke) }
            }
        }
    }

    // -- Granted directories (per-directory scopes, M5) -----------------------

    Text(s.grantedDirs, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    val trees = remember(revision) { permissions.listTreeGrants() }
    if (trees.isEmpty()) {
        Text(s.noneGranted, style = MaterialTheme.typography.bodySmall)
    } else {
        trees.forEach { uri ->
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(treeLabel(permissions, uri), style = MaterialTheme.typography.bodySmall)
                    Text(
                        s.fsHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = {
                    previewTitle = s.revoke
                    previewLines = listOf(s.fsHint)
                    previewAction = {
                        permissions.revokeTree(uri)
                        revision++
                    }
                }) { Text(s.revoke) }
            }
        }
    }

    // -- Platform capabilities --------------------------------------------------

    Text(s.capabilities, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    val capabilities = listOf(
        Triple("downloads_mediastore", s.downloads, s.downloadsDesc),
        Triple("termux_enabled", s.termux, s.termuxDesc),
        Triple("accessibility_enabled", s.accessibility, s.accessibilityDesc),
        Triple("accessibility_actions_enabled", s.accessibilityActions, s.accessibilityActionsDesc),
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

    // The app capability only makes the tool usable; the OS service is a
    // separate, stronger switch owned by Android Settings. Poll it while the
    // screen is visible: the user may enable it and come straight back.
    val a11ySwitchOn = remember(revision) {
        permissions.isCapabilityEnabled("accessibility_enabled") ||
            permissions.isCapabilityEnabled("accessibility_actions_enabled")
    }
    if (a11ySwitchOn) {
        val serviceOn by produceState(initialValue = AccessibilityStatus.isServiceEnabled(context)) {
            while (true) {
                value = AccessibilityStatus.isServiceEnabled(context)
                delay(2_000)
            }
        }
        Text(
            if (serviceOn) s.accessibilityServiceOn else s.accessibilityServiceOff,
            style = MaterialTheme.typography.labelSmall,
            color = if (serviceOn) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(top = 4.dp),
        )
        TextButton(onClick = {
            val intent = android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }) { Text(s.openAccessibilitySettings) }
    }

    // -- Revoke everything (M5) --------------------------------------------------

    val capabilitiesList = capabilities.map { it.first }

    OutlinedButton(
        onClick = {
            previewTitle = s.revokeAllTitle
            previewLines = listOf(
                s.revokeAllBody1,
                s.revokeAllBody2,
                "",
                s.revokeAllBody3,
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
    ) { Text(s.revokeAll) }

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
                }) { Text(s.apply) }
            },
            dismissButton = {
                TextButton(onClick = { previewLines = null; previewAction = null }) { Text(s.cancel) }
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

private fun describeGrant(g: Grant, s: Strings): String = when (g) {
    Grant.ASK -> s.grantedAsk
    Grant.DENY -> s.grantedDenied
    Grant.ALLOW_SESSION -> s.grantedSession
    Grant.ALLOW_PERSISTENT -> s.grantedPersistent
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
