package app.agentdroid.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.agentdroid.core.ffi.FfiChatClient
import app.agentdroid.core.storage.ApiSecretStore
import app.agentdroid.core.storage.ChatSettings

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val settings = remember { ChatSettings(context.applicationContext as Application) }
    val secrets = remember { ApiSecretStore(context.applicationContext as Application) }

    var baseUrl by remember { mutableStateOf(settings.baseUrl) }
    var model by remember { mutableStateOf(settings.model) }
    var systemPrompt by remember { mutableStateOf(settings.systemPrompt) }
    var temperature by remember { mutableStateOf(String.format(java.util.Locale.US, "%.2f", settings.temperature)) }
    var apiKey by remember { mutableStateOf("") }
    var savedNotice by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text("Provider", style = MaterialTheme.typography.titleMedium)
        Text(
            "Any OpenAI-compatible endpoint (OpenAI, OpenRouter, llama.cpp, LM Studio…).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it },
            label = { Text("Base URL (e.g. https://api.openai.com/v1)") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            singleLine = true,
        )
        OutlinedTextField(
            value = model,
            onValueChange = { model = it },
            label = { Text("Model (e.g. gpt-4o-mini)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        OutlinedTextField(
            value = temperature,
            onValueChange = { temperature = it },
            label = { Text("Temperature") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )

        Text("API key", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp))
        Text(
            "Stored encrypted (Android Keystore). Never logged, never included in chat history.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = apiKey,
            onValueChange = { apiKey = it },
            label = { Text(if (secrets.loadKey(FfiChatClient.SECRET_ALIAS) != null) "Replace stored key" else "API key") },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            singleLine = true,
        )

        Text("System prompt (optional)", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp))
        OutlinedTextField(
            value = systemPrompt,
            onValueChange = { systemPrompt = it },
            modifier = Modifier.fillMaxWidth(),
        )

        Button(
            onClick = {
                settings.baseUrl = baseUrl
                settings.model = model
                settings.systemPrompt = systemPrompt
                settings.temperature = temperature.toDoubleOrNull() ?: 0.7
                if (apiKey.isNotBlank()) secrets.saveKey(FfiChatClient.SECRET_ALIAS, apiKey.trim())
                apiKey = ""
                savedNotice = "Saved"
            },
            modifier = Modifier.padding(top = 16.dp),
        ) { Text("Save") }

        if (secrets.loadKey(FfiChatClient.SECRET_ALIAS) != null) {
            OutlinedButton(
                onClick = {
                    secrets.deleteKey(FfiChatClient.SECRET_ALIAS)
                    savedNotice = "API key deleted"
                },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text("Delete stored API key") }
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
