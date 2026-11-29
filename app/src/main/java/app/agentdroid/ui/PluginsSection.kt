package app.agentdroid.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.agentdroid.plugin.InstalledPlugin
import app.agentdroid.plugin.PluginRuntime
import app.agentdroid.ui.i18n.LocalStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Plugin trust UI. Nothing is listed unless the APK declares the v1 bind
 * action; nothing is executed until the user enables the exact signer shown
 * here. Enabling pins the current signer set, so an APK update signed by a
 * different key is rejected until the user reviews it again.
 */
@Composable
fun PluginsSection(onToolsChanged: () -> Unit) {
    val context = LocalContext.current
    val s = LocalStrings.current
    val runtime = remember { PluginRuntime(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var plugins by remember { mutableStateOf<List<InstalledPlugin>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<InstalledPlugin?>(null) }

    LaunchedEffect(revision) {
        loading = true
        plugins = withContext(Dispatchers.IO) { runtime.installed() }
        loading = false
    }

    Text(s.plugins, style = MaterialTheme.typography.titleSmall)
    Text(
        s.pluginsBody,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )

    if (loading) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.Center,
        ) { CircularProgressIndicator(modifier = Modifier.padding(8.dp)) }
    } else if (plugins.isEmpty()) {
        Text(
            s.pluginsEmpty,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(top = 12.dp),
        )
    } else {
        plugins.forEach { plugin ->
            HorizontalDivider(
                modifier = Modifier.padding(top = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            PluginRow(
                plugin = plugin,
                busy = busy,
                onEnable = { pending = plugin },
                onDisable = {
                    busy = true
                    scope.launch {
                        withContext(Dispatchers.IO) { runtime.disable(plugin.packageName) }
                        busy = false
                        revision++
                        onToolsChanged()
                    }
                },
            )
        }
    }

    pending?.let { plugin ->
        val candidate = plugin.candidate
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(s.pluginConfirmTitle) },
            text = {
                Text(
                    s.pluginConfirmBody(
                        candidate?.manifest?.plugin?.name ?: plugin.packageName,
                        candidate?.signerDigests?.sorted()
                            ?.joinToString("\n") { digest -> digest.chunked(8).joinToString(":") }
                            ?: "",
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pending = null
                        busy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) { runtime.enable(plugin.packageName) }
                            busy = false
                            revision++
                            if (ok) onToolsChanged()
                        }
                    },
                ) { Text(s.pluginEnable) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(s.cancel) } },
        )
    }
}

@Composable
private fun PluginRow(
    plugin: InstalledPlugin,
    busy: Boolean,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
) {
    val s = LocalStrings.current
    val candidate = plugin.candidate
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                candidate?.manifest?.plugin?.name ?: plugin.packageName,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                plugin.packageName +
                    (candidate?.let { " · v${it.versionName}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (candidate != null) {
                Text(
                    s.pluginSigner + ": " + candidate.signerDigests.sorted()
                        .joinToString(", ") { it.take(16) + "…" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    s.pluginToolCount(candidate.manifest.tools.size),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            if (plugin.signerChanged) {
                Text(
                    s.pluginSignerChanged,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                plugin.rejection?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (plugin.signerChanged && candidate != null) {
                Button(onClick = onEnable, enabled = !busy) { Text(s.pluginUpdateTrust) }
            } else if (!plugin.enabled && candidate != null) {
                Button(onClick = onEnable, enabled = !busy) { Text(s.pluginEnable) }
            }
            if (plugin.enabled) {
                OutlinedButton(onClick = onDisable, enabled = !busy) { Text(s.pluginDisable) }
            }
        }
    }
}
