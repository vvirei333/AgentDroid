package app.agentdroid.ui

import android.app.Application
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.agentdroid.core.ffi.FfiChatClient
import app.agentdroid.core.storage.ApiSecretStore
import app.agentdroid.core.storage.ChatSettings
import app.agentdroid.ui.i18n.AppLocale
import app.agentdroid.ui.i18n.Lang
import app.agentdroid.ui.i18n.LocalStrings
import app.agentdroid.ui.theme.Appearance
import app.agentdroid.ui.theme.ThemeMode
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

@OptIn(ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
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
    // Keystore decryption is not cheap; re-read only when the key changes.
    var keyRevision by remember { mutableStateOf(0) }
    val hasKey = remember(keyRevision) { secrets.loadKey(FfiChatClient.SECRET_ALIAS) != null }
    // Saving with no pending change previously flashed "Saved" while doing nothing.
    val hasChanges = apiKey.isNotBlank() ||
        baseUrl != settings.baseUrl ||
        model != settings.model ||
        systemPrompt != settings.systemPrompt ||
        temperature != settings.temperature

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .testTag("screen_settings"),
    ) {
        TopAppBar(
            title = { Text(s.tabSettings, style = MaterialTheme.typography.titleLarge) },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            // -- Language ---------------------------------------------------
            SectionTitle(s.language)
            Text(
                s.languageBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Lang.entries.forEachIndexed { index, lang ->
                    SegmentedButton(
                        selected = AppLocale.current == lang,
                        onClick = { AppLocale.set(lang) },
                        shape = SegmentedButtonDefaults.itemShape(index, Lang.entries.size),
                    ) { Text(lang.nativeName) }
                }
            }

            // -- Appearance -------------------------------------------------
            SectionTitle(s.appearance)
            Text(
                s.appearanceBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                val modes = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)
                modes.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = Appearance.mode == mode,
                        onClick = { Appearance.setMode(context, mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                    ) {
                        Text(
                            when (mode) {
                                ThemeMode.SYSTEM -> s.themeSystem
                                ThemeMode.LIGHT -> s.themeLight
                                ThemeMode.DARK -> s.themeDark
                            },
                        )
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ListItem(
                    headlineContent = { Text(s.materialYou) },
                    supportingContent = { Text(s.materialYouBody) },
                    trailingContent = {
                        Switch(
                            checked = Appearance.dynamicColor,
                            onCheckedChange = { Appearance.setDynamicColor(context, it) },
                        )
                    },
                    
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(top = 20.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            // -- Provider ---------------------------------------------------
            SectionTitle(s.provider)
            Text(
                s.providerBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it; testResult = null },
                label = { Text(s.baseUrlLabel) },
                supportingText = { Text("https://api.openai.com/v1") },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                singleLine = true,
                shape = MaterialTheme.shapes.small,
            )

            Text(
                s.modelSuggestions,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MODEL_SUGGESTIONS.forEach { suggestion ->
                    SuggestionChip(
                        onClick = { model = suggestion },
                        label = { Text(suggestion, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
            OutlinedTextField(
                value = model,
                onValueChange = { model = it; testResult = null },
                label = { Text(s.modelLabel) },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                singleLine = true,
                shape = MaterialTheme.shapes.small,
            )

            // -- Temperature ------------------------------------------------
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    s.temperature,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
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
                // Continuous: the value is rounded to 0.01 in onValueChange.
            )

            HorizontalDivider(
                modifier = Modifier.padding(top = 20.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            // -- API key ----------------------------------------------------
            SectionTitle(s.apiKey)
            Text(
                s.apiKeyBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it; testResult = null },
                label = { Text(s.newKey) },
                supportingText = if (hasKey) { { Text(s.replaceKey) } } else null,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                visualTransformation = PasswordVisualTransformation(),
            )

            // -- System prompt ----------------------------------------------
            SectionTitle(s.systemPrompt + " (" + s.optional + ")")
            OutlinedTextField(
                value = systemPrompt,
                onValueChange = { systemPrompt = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                shape = MaterialTheme.shapes.small,
            )

            Row(
                modifier = Modifier.padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    enabled = hasChanges,
                    onClick = {
                        settings.baseUrl = baseUrl
                        settings.model = model
                        settings.systemPrompt = systemPrompt
                        settings.temperature = temperature
                        if (apiKey.isNotBlank()) {
                            secrets.saveKey(FfiChatClient.SECRET_ALIAS, apiKey.trim())
                            keyRevision++
                        }
                        apiKey = ""
                        savedNotice = s.saved
                    },
                ) { Text(s.save) }

                OutlinedButton(
                    enabled = !testing && baseUrl.isNotBlank() &&
                        (apiKey.isNotBlank() || hasKey),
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
                Surface(
                    modifier = Modifier.padding(top = 12.dp),
                    shape = MaterialTheme.shapes.small,
                    color = if (testOk) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.errorContainer,
                    contentColor = if (testOk) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            if (hasKey) {
                TextButton(
                    onClick = {
                        secrets.deleteKey(FfiChatClient.SECRET_ALIAS)
                        keyRevision++
                        savedNotice = s.keyDeleted
                    },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text(s.deleteKey) }
            }

            savedNotice?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(top = 20.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            val chatViewModel: ChatViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
            val toolRegistry by chatViewModel.toolRegistry.collectAsState()
            TrustSection(knownTools = toolRegistry.all())

            HorizontalDivider(
                modifier = Modifier.padding(top = 20.dp, bottom = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            PluginsSection(onToolsChanged = chatViewModel::reloadTools)

            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 24.dp, bottom = 4.dp),
    )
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