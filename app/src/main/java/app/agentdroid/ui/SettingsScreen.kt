package app.agentdroid.ui

import android.app.Application
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.agentdroid.core.ffi.FfiChatClient
import app.agentdroid.core.storage.ApiSecretStore
import app.agentdroid.core.storage.ChatSettings
import app.agentdroid.ui.i18n.AppLocale
import app.agentdroid.ui.i18n.Lang
import app.agentdroid.ui.i18n.LocalStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Model names people actually type first; the field stays free-form. */
private val MODEL_SUGGESTIONS = listOf(
    "gpt-4o-mini",
    "gpt-4o",
    "openai/gpt-4o-mini",
    "claude-3-5-sonnet",
    "llama3.1:8b",
)

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val s = LocalStrings.current
    val settings = remember { ChatSettings(context.applicationContext as Application) }
    val secrets = remember { ApiSecretStore(context.applicationContext as Application) }
    val scope = rememberCoroutineScope()

    var baseUrl by remember { mutableStateOf(settings.baseUrl) }
    var model by remember { mutableStateOf(settings.model) }
    var systemPrompt by remember { mutableStateOf(settings.systemPrompt) }
    var temperature by remember { mutableStateOf(settings.temperature) }
    var apiKey by remember { mutableStateOf("") }
    var savedNotice by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        // -- Language ---------------------------------------------------------
        Text(s.language, style = MaterialTheme.typography.titleMedium)
        Text(
            s.languageBody,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Lang.entries.forEach { lang ->
                FilterChip(
                    selected = AppLocale.current == lang,
                    onClick = { AppLocale.set(lang) },
                    label = { Text(lang.nativeName) },
                )
            }
        }

        // -- Provider ---------------------------------------------------------
        Text(s.provider, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp))
        Text(
            s.providerBody,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it; testResult = null },
            label = { Text(s.baseUrlLabel + " (https://api.openai.com/v1)") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            singleLine = true,
        )

        Text(
            s.modelSuggestions,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 12.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MODEL_SUGGESTIONS.forEach { suggestion ->
                FilterChip(
                    selected = model == suggestion,
                    onClick = { model = suggestion },
                    label = { Text(suggestion, style = MaterialTheme.typography.labelSmall) },
                )
            }
        }
        OutlinedTextField(
            value = model,
            onValueChange = { model = it; testResult = null },
            label = { Text(s.modelLabel) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )

        // -- Temperature ------------------------------------------------------
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(s.temperature, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                s.temperatureValue(temperature),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = temperature.toFloat(),
            onValueChange = { temperature = (Math.round(it * 100) / 100.0) },
            valueRange = 0f..2f,
            steps = 19,
        )


        // -- API key ----------------------------------------------------------
        Text(s.apiKey, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp))
        Text(
            s.apiKeyBody,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it; testResult = null },
            label = {
                Text(
                    if (secrets.loadKey(FfiChatClient.SECRET_ALIAS) != null) s.replaceKey else s.apiKey,
                )
            },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            singleLine = true,
        )

        // -- System prompt ----------------------------------------------------
        Text(
            s.systemPrompt + " (" + s.optional + ")",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 24.dp),
        )
        OutlinedTextField(
            value = systemPrompt,
            onValueChange = { systemPrompt = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
        )

        Row(
            modifier = Modifier.padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    settings.baseUrl = baseUrl
                    settings.model = model
                    settings.systemPrompt = systemPrompt
                    settings.temperature = temperature
                    if (apiKey.isNotBlank()) secrets.saveKey(FfiChatClient.SECRET_ALIAS, apiKey.trim())
                    apiKey = ""
                    savedNotice = s.saved
                },
            ) { Text(s.save) }

            OutlinedButton(
                enabled = !testing && baseUrl.isNotBlank() && (apiKey.isNotBlank() || secrets.loadKey(FfiChatClient.SECRET_ALIAS) != null),
                onClick = {
                    val key = apiKey.trim().ifBlank { secrets.loadKey(FfiChatClient.SECRET_ALIAS) ?: "" }
                    val url = baseUrl.trimEnd('/')
                    testing = true
                    testResult = null
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { probeEndpoint(url, key) }
                        testing = false
                        testOk = result == null
                        testResult = result?.let { s.testFail(it) } ?: s.testOk
                    }
                },
            ) { Text(if (testing) s.testing else s.testConnection) }
        }

        testResult?.let {
            Text(
                it,
                color = if (testOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        if (secrets.loadKey(FfiChatClient.SECRET_ALIAS) != null) {
            OutlinedButton(
                onClick = {
                    secrets.deleteKey(FfiChatClient.SECRET_ALIAS)
                    savedNotice = s.keyDeleted
                },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text(s.deleteKey) }
        }

        savedNotice?.let {
            Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
        }

        // Same Activity-scoped ViewModel as the chat: its registry holds the
        // tool list (fs tools included only when the module is in the build).
        val chatViewModel: ChatViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
        TrustSection(knownTools = chatViewModel.toolRegistry.all())
    }
}

/**
 * Cheap liveness probe: GET {base}/models with the key. Returns null on
 * success, or a short human-readable reason on failure. Costs no tokens.
 */
private fun probeEndpoint(baseUrl: String, apiKey: String): String? = try {
    val url = URL(baseUrl.trimEnd('/') + "/models")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("Authorization", "Bearer " + apiKey)
    }
    val code = conn.responseCode
    val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
        ?.bufferedReader()?.use { it.readText() }?.take(300).orEmpty()
    conn.disconnect()
    if (code in 200..299) null else "HTTP " + code + (if (body.isNotBlank()) " — " + body else "")
} catch (e: Exception) {
    e.message ?: e.javaClass.simpleName
}