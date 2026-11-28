@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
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
import app.agentdroid.ui.i18n.LocalStrings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(onOpenSettings: () -> Unit = {}, viewModel: ChatViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsState()
    val confirmation by viewModel.confirmation.collectAsState()
    val sessions by viewModel.sessions.collectAsState()
    val currentSession by viewModel.currentSessionId.collectAsState()
    val s = LocalStrings.current
    var showSessions by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
    var deleteTarget by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val shareContext = androidx.compose.ui.platform.LocalContext.current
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
            title = { Text(s.permissionRequired) },
            text = {
                Text(
                    when {
                        conf.needsDirectory ->
                            s.permissionDirBody(conf.toolName, s.confirmationReason(conf.reason))
                        conf.detail != null && conf.toolName == "open_url" ->
                            s.permissionOpenUrl(conf.detail)
                        conf.detail != null && conf.toolName == "open_app" ->
                            s.permissionOpenApp(conf.detail)
                        conf.detail != null && conf.toolName == "set_alarm" ->
                            s.permissionSetAlarm(conf.detail)
                        else ->
                            s.permissionRunBody(conf.toolName, s.confirmationReason(conf.reason))
                    }
                )
            },
            confirmButton = {
                Row {
                    if (conf.needsDirectory) {
                        TextButton(onClick = { dirPicker.launch(null) }) { Text(s.grant) }
                    } else {
                        TextButton(onClick = { viewModel.denyConfirmation() }) { Text(s.deny) }
                        TextButton(onClick = { viewModel.approveConfirmation() }) { Text(s.allow) }
                        // Persistent grant binds to THIS tool only; scope is
                        // still limited by the tool's own restrictions.
                        TextButton(onClick = { viewModel.approveConfirmation(always = true) }) {
                            Text(s.always)
                        }
                    }
                }
            },
        )
    }

    // Session switcher (M7-lite) + rename/delete dialogs (polish).
    if (showSessions) {
        ModalBottomSheet(onDismissRequest = { showSessions = false }) {
            Text(
                s.sessions,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyColumn(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.newSession()
                                showSessions = false
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Text(
                            s.newChat,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
                if (sessions.isEmpty()) {
                    item { Text(s.sessionsEmpty, modifier = Modifier.padding(16.dp)) }
                }
                items(sessions, key = { it.id }) { session ->
                    val isActive = session.id == currentSession
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(
                                if (isActive) MaterialTheme.colorScheme.surfaceVariant
                                else androidx.compose.ui.graphics.Color.Transparent
                            ),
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
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    session.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isActive) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
                                )
                                if (isActive) {
                                    Text(
                                        "  " + s.current,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            Text(
                                SimpleDateFormat("dd.MM HH:mm", Locale.US)
                                    .format(Date(session.updatedAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = {
                            renameTarget = session.id to session.title
                        }) {
                            Icon(Icons.Filled.Edit, contentDescription = s.rename)
                        }
                        IconButton(onClick = { deleteTarget = session.id to session.title }) {
                            Icon(Icons.Filled.Delete, contentDescription = s.delete)
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { (id, title) ->
        var newTitle by remember(title) { mutableStateOf(title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(s.rename) },
            text = {
                OutlinedTextField(value = newTitle, onValueChange = { newTitle = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.renameSession(id, newTitle)
                    renameTarget = null
                }) { Text(s.save) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text(s.cancel) }
            },
        )
    }

    deleteTarget?.let { (id, title) ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(s.deleteTitle) },
            text = { Text(s.deleteBody(title)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteSession(id)
                    deleteTarget = null
                }) { Text(s.delete) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(s.cancel) }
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
        // Top bar: sessions switcher + new chat (M7-lite). Labeled buttons —
        // icon-only actions proved hard to discover.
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
                Icon(
                    Icons.AutoMirrored.Filled.List,
                    contentDescription = s.sessions,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = {
                    val text = viewModel.exportCurrentChat()
                    if (!text.isNullOrBlank()) {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(android.content.Intent.EXTRA_TEXT, text)
                        }
                        shareContext.startActivity(
                            android.content.Intent.createChooser(send, s.shareChat)
                        )
                    }
                },
            ) {
                Icon(
                    Icons.Default.Share,
                    contentDescription = s.shareChat,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { viewModel.newSession() }) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = s.newChat,
                    tint = MaterialTheme.colorScheme.primary,
                )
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
            if (state.messages.isEmpty()) {
                item {
                    Column(modifier = Modifier.padding(top = 40.dp, start = 8.dp, end = 8.dp)) {
                        Text(s.welcomeTitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            s.welcomeBody,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                        )
                        if (!state.isConfigured) {
                            Button(onClick = onOpenSettings) { Text(s.openSettings) }
                        } else {
                            Text(
                                s.tryAsking,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            listOf(s.example1, s.example2, s.example3).forEach { example ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp)
                                        .clickable { input = example },
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                                    ),
                                ) {
                                    Text(
                                        example,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }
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
                if (isLast && !state.streaming && viewModel.lastReplyFailed()) {
                    TextButton(
                        onClick = { viewModel.retryLast() },
                        modifier = Modifier.padding(start = 16.dp),
                    ) { Text("↻ " + s.retry) }
                }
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
                placeholder = { Text(if (state.isConfigured) s.message else s.configureFirst) },
                enabled = state.isConfigured && !state.streaming,
                maxLines = 5,
            )
            if (state.streaming) {
                IconButton(onClick = { viewModel.stop() }) {
                    Icon(Icons.Filled.Stop, contentDescription = s.stop)
                }
            } else {
                val canSend = state.isConfigured && input.isNotBlank()
                FilledIconButton(
                    onClick = {
                        viewModel.send(input)
                        input = ""
                    },
                    enabled = canSend,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    ),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = s.send)
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage, showTypingIndicator: Boolean = false) {
    val isUser = message.role == "user"
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val view = androidx.compose.ui.platform.LocalView.current
    val s = LocalStrings.current
    var copied by remember { mutableStateOf(false) }
    // Token counts are diagnostic noise: hidden until the bubble is tapped.
    var showTokens by remember { mutableStateOf(false) }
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
                    onClick = { showTokens = !showTokens },
                    onLongClick = {
                        if (message.text.isNotEmpty()) {
                            clipboard.setText(AnnotatedString(message.text))
                            copied = true
                            view?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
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
                        s.copied,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (showTokens) {
                    message.totalTokens?.let {
                        Text(
                            s.tokens(it),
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
