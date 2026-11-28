package app.agentdroid.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(onOpenSettings: () -> Unit = {}, viewModel: ChatViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsState()
    val confirmation by viewModel.confirmation.collectAsState()
    val sessions by viewModel.sessions.collectAsState()
    var showSessions by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    // SAF directory picker: launched when the user approves a fs_* tool that
    // has no granted directory yet.
    val dirPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) viewModel.onDirectoryPicked(uri)
        else viewModel.denyConfirmation()
    }

    confirmation?.let { conf ->
        AlertDialog(
            onDismissRequest = { viewModel.denyConfirmation() },
            title = { Text("Permission required") },
            text = {
                Text(
                    if (conf.needsDirectory) {
                        "The agent wants to use '${conf.toolName}' but needs access to a " +
                            "directory. Grant opens the system folder picker (Storage " +
                            "Access Framework); the picked directory is the only one the " +
                            "agent can touch. You can revoke it in Settings later.\n\n" + conf.reason
                    } else {
                        "The agent wants to run '${conf.toolName}'.\n\n${conf.reason}"
                    }
                )
            },
            confirmButton = {
                Row {
                    if (conf.needsDirectory) {
                        TextButton(onClick = { dirPicker.launch(null) }) { Text("Grant") }
                    } else {
                        TextButton(onClick = { viewModel.denyConfirmation() }) { Text("Deny") }
                        TextButton(onClick = { viewModel.approveConfirmation() }) { Text("Allow") }
                        // Persistent grant binds to THIS tool only; scope is
                        // still limited by the tool's own restrictions.
                        TextButton(onClick = { viewModel.approveConfirmation(always = true) }) {
                            Text("Always")
                        }
                    }
                }
            },
        )
    }

    // Session switcher (M7-lite).
    if (showSessions) {
        ModalBottomSheet(onDismissRequest = { showSessions = false }) {
            Text(
                "Sessions",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                if (sessions.isEmpty()) {
                    item { Text("No sessions yet.", modifier = Modifier.padding(16.dp)) }
                }
                items(sessions, key = { it.id }) { session ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clickable {
                                    viewModel.selectSession(session.id)
                                    showSessions = false
                                }
                                .padding(8.dp),
                        ) {
                            Text(session.title, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                SimpleDateFormat("dd.MM HH:mm", Locale.US)
                                    .format(Date(session.updatedAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { viewModel.deleteSession(session.id) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete session")
                        }
                    }
                }
            }
        }
    }

    // Auto-scroll to the newest message while streaming.
    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.text?.length) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 8.dp)
    ) {
        // Top bar: sessions switcher + new chat (M7-lite).
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "AgentDroid",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { showSessions = true }) {
                Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Sessions")
            }
            IconButton(onClick = { viewModel.newSession() }) {
                Icon(Icons.Filled.Add, contentDescription = "New chat")
            }
        }
        state.status?.let { status ->
            Text(
                status,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!state.isConfigured && state.messages.isEmpty()) {
                item {
                    Column(modifier = Modifier.padding(top = 48.dp)) {
                        Text(
                            "Welcome to AgentDroid",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "Connect any OpenAI-compatible provider (base URL, model, " +
                                "API key) to start chatting, then grant the agent " +
                                "capabilities in Settings → Autonomous Mode at your own pace.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                        )
                        Button(onClick = onOpenSettings) { Text("Open Settings") }
                    }
                }
            }
            itemsIndexed(state.messages) { index, message ->
                val isLast = index == state.messages.lastIndex
                MessageBubble(
                    message,
                    showTypingIndicator = state.streaming && isLast &&
                        message.role == "assistant" && message.text.isEmpty(),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(if (state.isConfigured) "Message" else "Configure provider first") },
                enabled = state.isConfigured && !state.streaming,
                maxLines = 5,
            )
            if (state.streaming) {
                IconButton(onClick = { viewModel.stop() }) {
                    Icon(Icons.Filled.Stop, contentDescription = "Stop generation")
                }
            } else {
                IconButton(
                    onClick = {
                        viewModel.send(input)
                        input = ""
                    },
                    enabled = state.isConfigured && input.isNotBlank(),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(message: ChatMessage, showTypingIndicator: Boolean = false) {
    val isUser = message.role == "user"
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (isUser) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            ),
            modifier = Modifier
                .widthIn(max = 340.dp)
                .combinedClickable(
                    onClick = {},
                    onLongClick = {
                        if (message.text.isNotEmpty()) {
                            clipboard.setText(AnnotatedString(message.text))
                            copied = true
                        }
                    },
                ),
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                if (showTypingIndicator) {
                    TypingIndicator()
                } else {
                    Text(message.text, style = MaterialTheme.typography.bodyMedium)
                }
                if (copied) {
                    Text(
                        "Copied",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    message.totalTokens?.let {
                        Text(
                            "$it tokens",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

/** Three bouncing dots shown while the model is writing. */
@Composable
private fun TypingIndicator(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "typing")
    Row(
        modifier = modifier.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        repeat(3) { index ->
            val bounce by transition.animateFloat(
                initialValue = 0f,
                targetValue = -7f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                    // Phase-shift the dots so they chase each other.
                    initialStartOffset = StartOffset(index * 150),
                ),
                label = "dot$index",
            )
            Box(
                modifier = Modifier
                    .offset(y = bounce.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant)
            )
        }
    }
}
