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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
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
    val scope = rememberCoroutineScope()
    // The screen-reading quick prompt only appears when BOTH locks are open;
    // suggesting it while the tool would refuse is worse than not suggesting.
    val screenReady by produceState(false) {
        while (true) {
            value = app.agentdroid.permission.PermissionManager.get(shareContext)
                .isCapabilityEnabled("accessibility_enabled") &&
                AccessibilityStatus.isServiceEnabled(shareContext)
            delay(3_000)
        }
    }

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
                val toolLabel = s.toolLabels[conf.toolName] ?: conf.toolName
                Column(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                Text(
                    when {
                        conf.needsDirectory ->
                            s.permissionDirBody(toolLabel, s.confirmationReason(conf.reason))
                        conf.detail != null && conf.toolName == "open_url" ->
                            s.permissionOpenUrl(conf.detail)
                        conf.detail != null && conf.toolName == "open_app" ->
                            s.permissionOpenApp(conf.detail)
                        conf.detail != null && conf.toolName == "set_alarm" ->
                            s.permissionSetAlarm(conf.detail)
                        conf.detail != null && conf.toolName == "screen_tap" ->
                            s.permissionTap(conf.detail)
                        conf.detail != null && conf.toolName == "screen_type" ->
                            s.permissionType(conf.detail)
                        conf.detail != null && conf.toolName == "screen_scroll" ->
                            s.permissionScroll(conf.detail.removePrefix("scroll "))
                        conf.detail != null && conf.toolName == "fs_delete" ->
                            s.permissionDeleteFile(conf.detail)
                        conf.detail != null && conf.toolName == "fs_rename" &&
                            conf.detail.contains(" → ") ->
                            s.permissionRenameFile(
                                conf.detail.substringBefore(" → "),
                                conf.detail.substringAfter(" → "),
                            )
                        conf.detail != null && conf.toolName == "fs_copy" &&
                            conf.detail.contains(" → ") ->
                            s.permissionCopyFile(
                                conf.detail.substringBefore(" → "),
                                conf.detail.substringAfter(" → "),
                            )
                        conf.detail != null && conf.toolName == "fs_move" &&
                            conf.detail.contains(" → ") ->
                            s.permissionMoveFile(
                                conf.detail.substringBefore(" → "),
                                conf.detail.substringAfter(" → "),
                            )
                        conf.detail != null && conf.toolName == "clipboard_write" ->
                            s.permissionClipboardWrite(conf.detail)
                        conf.toolName == "clipboard_read" -> s.permissionClipboardRead()
                        else ->
                            s.permissionRunBody(toolLabel, s.confirmationReason(conf.reason))
                    }
                )
                }
            },
            confirmButton = {
                Row {
                    if (conf.needsDirectory) {
                        TextButton(onClick = { dirPicker.launch(null) }) { Text(s.grant) }
                    } else {
                        TextButton(onClick = { viewModel.denyConfirmation() }) { Text(s.deny) }
                        TextButton(onClick = { viewModel.approveConfirmation() }) { Text(s.allow) }
                        // Persistent grant binds to THIS tool (or target); a
                        // Sensitive action with no concrete target can only be
                        // allowed once, so the button would lie.
                        if (conf.canPersist) {
                            TextButton(onClick = { viewModel.approveConfirmation(always = true) }) {
                                Text(s.always)
                            }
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
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                item {
                    ListItem(
                        headlineContent = { Text(s.newChat) },
                        leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
                        modifier = Modifier.clickable {
                            viewModel.newSession()
                            showSessions = false
                        },
                    )
                }
                item {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                if (sessions.isEmpty()) {
                    item {
                        Text(
                            s.sessionsEmpty,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                        )
                    }
                }
                items(sessions, key = { it.id }) { session ->
                    val isActive = session.id == currentSession
                    ListItem(
                        headlineContent = {
                            Text(
                                sessionTitle(session.title, s),
                                fontWeight = if (isActive) FontWeight.SemiBold else null,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        },
                        supportingContent = {
                            Text(
                                SimpleDateFormat("dd.MM HH:mm", Locale.US)
                                    .format(Date(session.updatedAt)),
                            )
                        },
                        leadingContent = {
                            RadioButton(selected = isActive, onClick = null)
                        },
                        trailingContent = {
                            Row {
                                IconButton(onClick = {
                                    renameTarget = session.id to sessionTitle(session.title, s)
                                }) {
                                    Icon(Icons.Filled.Edit, contentDescription = s.rename)
                                }
                                IconButton(onClick = {
                                    deleteTarget = session.id to sessionTitle(session.title, s)
                                }) {
                                    Icon(Icons.Filled.Delete, contentDescription = s.delete)
                                }
                            }
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = if (isActive)
                                MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surface,
                        ),
                        modifier = Modifier.clickable {
                            viewModel.selectSession(session.id)
                            showSessions = false
                        },
                    )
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
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.small,
                )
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
            icon = {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteSession(id)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text(s.delete) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(s.cancel) }
            },
        )
    }

    // Follow the stream only while the user is already at the bottom: pulling
    // the list away from under a reading thumb is the classic chat bug.
    val atBottom by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            last == null || last.index >= info.totalItemsCount - 1
        }
    }
    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.text?.length) {
        if (state.messages.isNotEmpty() && atBottom) {
            listState.animateScrollToItem(state.messages.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .testTag("screen_chat")
    ) {
        // M3 top app bar. Insets are already consumed by the app Scaffold, so
        // the bar itself must not add the status-bar inset again.
        val sessionName = sessions.firstOrNull { it.id == currentSession }
            ?.let { sessionTitle(it.title, s) }
        TopAppBar(
            title = {
                Column {
                    Text("AgentDroid", style = MaterialTheme.typography.titleLarge)
                    if (!sessionName.isNullOrBlank()) {
                        Text(
                            sessionName,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            },
            actions = {
                IconButton(onClick = { showSessions = true }) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = s.sessions)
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
                    Icon(Icons.Default.Share, contentDescription = s.shareChat)
                }
                IconButton(onClick = { viewModel.newSession() }) {
                    Icon(Icons.Filled.Add, contentDescription = s.newChat)
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
        )
        state.notice?.let { notice ->
            val text = when (notice) {
                ChatNotice.STOPPED -> s.stoppedByUser
            }
            Text(
                text,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        state.failure?.let { failure ->
            var showDetails by remember(failure) { mutableStateOf(false) }
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("chat_error"),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        s.errorTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        s.errorBody(failure.code, failure.detail),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (failure.code == "config" || failure.code == "network" ||
                            failure.code == "provider"
                        ) {
                            TextButton(onClick = onOpenSettings) { Text(s.openSettings) }
                        }
                        TextButton(onClick = { showDetails = !showDetails }) {
                            Text(if (showDetails) s.hideDetails else s.details)
                        }
                    }
                    if (showDetails) {
                        Text(
                            failure.detail,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.messages.isEmpty()) {
                item {
                    Column(modifier = Modifier.padding(top = 24.dp)) {
                        Text(s.welcomeTitle, style = MaterialTheme.typography.headlineSmall)
                        Text(
                            s.welcomeBody,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
                        )
                        if (!state.isConfigured) {
                            Button(onClick = onOpenSettings) { Text(s.openSettings) }
                        } else {
                            Text(
                                s.tryAsking,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                            val examples = buildList {
                                add(s.example1)
                                add(s.example2)
                                add(s.example3)
                                if (screenReady) add(s.exampleScreen)
                            }
                            examples.forEach { example ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp)
                                        .clickable { input = example },
                                    colors = CardDefaults.cardColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                                    ),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            example,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Icon(
                                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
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
                        message.role == "assistant" &&
                        MessageText.segments(message.text).none { it is MessageSegment.Prose },
                )
                if (isLast && !state.streaming && viewModel.lastReplyFailed()) {
                    TextButton(
                        onClick = { viewModel.retryLast() },
                        modifier = Modifier.padding(start = 16.dp),
                    ) { Text("↻ " + s.retry) }
                }
            }
        }
            if (state.messages.isNotEmpty() && !atBottom) {
                androidx.compose.material3.SmallFloatingActionButton(
                    onClick = {
                        scope.launch { listState.animateScrollToItem(state.messages.lastIndex) }
                    },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = s.scrollToBottom,
                    )
                }
            }
        }

        // M3 bottom input bar: one text field plus the primary action, on a
        // filled surface so it reads as a separate region of the screen.
        Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(if (state.isConfigured) s.message else s.configureFirst) },
                    // Typing stays possible while the model streams: the send
                    // button becomes Stop, but composing the next message is fine.
                    enabled = state.isConfigured,
                    maxLines = 5,
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    ),
                )
                if (state.streaming) {
                    FilledTonalIconButton(
                        onClick = { viewModel.stop() },
                        modifier = Modifier.size(48.dp),
                    ) {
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
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = s.send)
                    }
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
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = if (isUser) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (isUser) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurface,
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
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
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                if (showTypingIndicator) {
                    TypingIndicator()
                }
                MessageText.segments(message.text).forEach { segment ->
                    when (segment) {
                        is MessageSegment.Prose -> MarkdownText(segment.text, onUserBubble = isUser)
                        is MessageSegment.Tool -> ToolChip(segment.name)
                    }
                }
                // Meta text sits on the bubble itself, so its color must
                // follow the bubble content color, not the page background.
                val metaColor = if (isUser) {
                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                if (copied) {
                    Text(
                        s.copied,
                        style = MaterialTheme.typography.labelSmall,
                        color = metaColor,
                    )
                } else if (showTokens) {
                    message.totalTokens?.let {
                        Text(
                            s.tokens(it),
                            style = MaterialTheme.typography.labelSmall,
                            color = metaColor,
                        )
                    }
                }
            }
        }
    }
}

/** Assistant prose with the small Markdown subset models actually emit. */
@Composable
private fun MarkdownText(text: String, onUserBubble: Boolean = false) {
    // Inline code needs its own surface; on a primary user bubble the page
    // surface would clash, so use a translucent onPrimary overlay instead.
    val codeBackground = if (onUserBubble) {
        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.16f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val codeColor = if (onUserBubble) MaterialTheme.colorScheme.onPrimary
    else MaterialTheme.colorScheme.onSurface
    MarkdownLite.blocks(text).forEach { block ->
        when (block) {
            is MdBlock.Paragraph -> Text(
                buildAnnotatedString {
                    block.runs.forEach { run ->
                        withStyle(
                            SpanStyle(
                                fontWeight = if (run.bold) FontWeight.SemiBold else null,
                                fontFamily = if (run.code) FontFamily.Monospace else null,
                                background = if (run.code) codeBackground
                                else androidx.compose.ui.graphics.Color.Unspecified,
                                color = if (run.code) codeColor
                                else androidx.compose.ui.graphics.Color.Unspecified,
                            ),
                        ) { append(run.text) }
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            is MdBlock.Code -> Text(
                block.text,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(codeBackground)
                    .padding(8.dp)
                    .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
            )
        }
    }
}

/** Compact chip for one tool invocation inside an assistant message. */
@Composable
private fun ToolChip(name: String) {
    val s = LocalStrings.current
    Surface(
        modifier = Modifier.padding(top = 6.dp),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                Icons.Filled.Build,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
            )
            Text(
                s.toolLabels[name] ?: name,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

/**
 * Sessions created before 0.1.4 stored the literal placeholder "New chat",
 * which leaked English into the Russian UI; blank titles get the localized
 * name and the legacy placeholder is folded into the same branch.
 */
private fun sessionTitle(title: String, s: app.agentdroid.ui.i18n.Strings): String =
    if (title.isBlank() || title == "New chat") s.newChat else title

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
