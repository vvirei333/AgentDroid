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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun ChatScreen(viewModel: ChatViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsState()
    val confirmation by viewModel.confirmation.collectAsState()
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
                    Text(
                        "Configure a provider (base URL, model, API key) in Settings to start chatting.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 32.dp),
                    )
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

@Composable
private fun MessageBubble(message: ChatMessage, showTypingIndicator: Boolean = false) {
    val isUser = message.role == "user"
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (isUser) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant
            ),
            modifier = Modifier.widthIn(max = 340.dp),
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                if (showTypingIndicator) {
                    TypingIndicator()
                } else {
                    Text(message.text, style = MaterialTheme.typography.bodyMedium)
                }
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
