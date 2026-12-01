package app.agentdroid.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.agentdroid.core.ffi.FfiChatClient
import app.agentdroid.core.ffi.ToolHost
import app.agentdroid.core.ffi.toFfiHistory
import app.agentdroid.core.log.AppLog
import app.agentdroid.core.model.RiskLevel
import app.agentdroid.core.model.Tool
import app.agentdroid.core.model.ToolResult
import app.agentdroid.core.storage.ApiSecretStore
import app.agentdroid.core.storage.ChatDatabase
import app.agentdroid.core.storage.ChatSettings
import app.agentdroid.core.storage.MessageEntity
import app.agentdroid.core.storage.Redactor
import app.agentdroid.core.storage.SessionEntity
import app.agentdroid.core.tools.ClipboardReadTool
import app.agentdroid.core.tools.ClipboardWriteTool
import app.agentdroid.core.tools.ComposeSmsTool
import app.agentdroid.core.tools.CreateCalendarEventTool
import app.agentdroid.core.tools.GetDeviceInfoTool
import app.agentdroid.core.tools.GetDeviceStatusTool
import app.agentdroid.core.tools.ListAppsTool
import app.agentdroid.core.tools.OpenAppTool
import app.agentdroid.core.tools.OpenDialerTool
import app.agentdroid.core.tools.OpenMapsTool
import app.agentdroid.core.tools.OpenSettingsTool
import app.agentdroid.core.tools.OpenUrlTool
import app.agentdroid.core.tools.SearchWebTool
import app.agentdroid.core.tools.SetAlarmTool
import app.agentdroid.core.tools.SetTimerTool
import app.agentdroid.core.tools.ShareTextTool
import app.agentdroid.core.tools.WebFetchTool
import app.agentdroid.core.tools.ToolTargets
import app.agentdroid.core.storage.AuditLog
import app.agentdroid.core.tools.ToolRegistry
import app.agentdroid.plugin.PluginRuntime
import app.agentdroid.plugin.PluginTargetExtractor
import app.agentdroid.plugin.PluginTool
import app.agentdroid.permission.Decision
import app.agentdroid.permission.Grant
import app.agentdroid.permission.PermissionManager
import app.agentdroid.permission.PlatformCapabilities
import app.agentdroid.permission.ToolPolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

data class ChatMessage(
    val role: String, // "user" | "assistant"
    val text: String,
    val totalTokens: Long? = null,
)

/** Non-error notices that must be shown in the UI language, not as raw codes. */
enum class ChatNotice { STOPPED }

/** A failed turn. The UI localizes [code]; [detail] is redacted technical text. */
data class ChatFailure(val code: String, val detail: String)

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val streaming: Boolean = false,
    val isConfigured: Boolean = false,
    /** Localized by the UI layer — the ViewModel has no strings. */
    val failure: ChatFailure? = null,
    /** Localized by the UI layer — the ViewModel has no strings. */
    val notice: ChatNotice? = null,
)

/** A permission prompt the user must answer before a tool call proceeds. */
data class ConfirmationUi(
    val callId: String,
    val toolName: String,
    val reason: String,
    /** True when the user must pick a directory via the SAF picker. */
    val needsDirectory: Boolean,
    /** Per-call target for scoped grants (app package / site host / "alarm"). */
    val target: String? = null,
    /** Human-readable target for the dialog (URL, "WhatsApp (com.whatsapp)", "07:45"). */
    val detail: String? = null,
    /**
     * False when "Always" cannot mean anything: a Sensitive action without a
     * concrete target is asked per call by design, so offering a persistent
     * button would lie to the user.
     */
    val canPersist: Boolean = true,
    val deferred: CompletableDeferred<Boolean>,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModel(application: Application) : AndroidViewModel(application) {

    init { AppLog.init(application) }

    private val db = ChatDatabase.get(application)
    private val settings = ChatSettings(application)
    private val secrets = ApiSecretStore(application)
    private val permissions = PermissionManager.get(application)
    private val plugins = PluginRuntime(application)

    private val _toolRegistry = MutableStateFlow(ToolRegistry(loadTools(application)))
    val toolRegistry: StateFlow<ToolRegistry> = _toolRegistry.asStateFlow()
    private val audit = AuditLog(db.auditDao())
    private val client = FfiChatClient(settings, secrets)

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val _confirmation = MutableStateFlow<ConfirmationUi?>(null)
    val confirmation: StateFlow<ConfirmationUi?> = _confirmation.asStateFlow()

    private val messageIdCounter = AtomicLong(0)
    private var streamJob: Job? = null

    // -- Sessions (M7-lite) ---------------------------------------------------

    private val _currentSessionId = MutableStateFlow<Long?>(null)
    val currentSessionId: StateFlow<Long?> = _currentSessionId.asStateFlow()

    private val _sessions = MutableStateFlow<List<SessionEntity>>(emptyList())
    val sessions: StateFlow<List<SessionEntity>> = _sessions.asStateFlow()

    /** Opens the most recent session (or none — created on first message). */
    init {
        viewModelScope.launch {
            _currentSessionId.value = db.sessionDao().latestSessionOnce()?.id
            db.sessionDao().all().collect { list ->
                _sessions.value = list
                // Keep a dangling selection from pointing at a deleted session.
                val current = _currentSessionId.value
                if (current != null && list.none { it.id == current }) {
                    _currentSessionId.value = list.firstOrNull()?.id
                }
            }
        }
        viewModelScope.launch {
            _currentSessionId
                .flatMapLatest { id ->
                    if (id != null) db.messageDao().forSession(id)
                    else flowOf(emptyList())
                }
                .collect { entities ->
                    _uiState.value = _uiState.value.copy(
                        messages = entities.map { ChatMessage(it.role, it.text, it.totalTokens) },
                        isConfigured = settings.isConfigured() && secrets.loadKey(FfiChatClient.SECRET_ALIAS) != null,
                    )
                }
        }
    }

    fun selectSession(id: Long) {
        streamJob?.cancel()
        _uiState.value = _uiState.value.copy(streaming = false, failure = null, notice = null)
        _currentSessionId.value = id
    }

    fun newSession() {
        streamJob?.cancel()
        _uiState.value = _uiState.value.copy(streaming = false, failure = null, notice = null)
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            // Collapse an empty placeholder instead of stacking new ones. The
            // title is blank on purpose: the UI renders it in the app language.
            val currentId = _currentSessionId.value
            val current = currentId?.let { db.sessionDao().byId(it) }
            if (current != null && db.messageDao().forSessionOnce(current.id).isEmpty() &&
                current.title.isBlank()
            ) {
                return@launch
            }
            val id = db.sessionDao().insert(SessionEntity(title = "", createdAt = now, updatedAt = now))
            _currentSessionId.value = id
        }
    }

    fun deleteSession(id: Long) {
        streamJob?.cancel()
        _uiState.value = _uiState.value.copy(streaming = false)
        viewModelScope.launch {
            db.sessionDao().deleteMessagesOf(id)
            db.sessionDao().deleteSession(id)
            // The sessions collector fixes the dangling selection.
        }
    }

    fun renameSession(id: Long, title: String) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { db.sessionDao().rename(id, trimmed.take(64)) }
    }

    /** Builds the current chat as plain text for the system share sheet. */
    fun exportCurrentChat(): String? {
        val sessionId = _currentSessionId.value ?: return null
        val session = kotlinx.coroutines.runBlocking { db.sessionDao().byId(sessionId) } ?: return null
        val titlePart = session.title.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
        val sb = StringBuilder("AgentDroid$titlePart\n\n")
        _uiState.value.messages.forEach {
            sb.append(if (it.role == "user") "You: " else "Agent: ")
                .append(it.text.replace('\n', ' ')).append('\n')
        }
        return sb.toString()
    }

    /**
     * Retries the last exchange: removes the failed assistant reply and the
     * matching user message, then re-sends the same prompt.
     */
    fun retryLast() {
        val sessionId = _currentSessionId.value ?: return
        viewModelScope.launch {
            val messages = db.messageDao().forSessionOnce(sessionId)
            val lastUser = messages.lastOrNull { it.role == "user" } ?: return@launch
            // Remove trailing messages after the last user message (failed attempt).
            messages.filter { it.id > lastUser.id }.forEach { db.messageDao().delete(it) }
            db.messageDao().delete(lastUser)
            send(lastUser.text)
        }
    }

    /** True when the last assistant message is an error — drives the Retry chip. */
    fun lastReplyFailed(): Boolean {
        val messages = _uiState.value.messages
        val last = messages.lastOrNull() ?: return false
        return last.role == "assistant" && last.text.contains("⚠️")
    }

    /**
     * Tool loading. The fs tools are resolved REFLECTIVELY: if the optional
     * module :tools:fs is excluded from the build, the provider class does
     * not exist and no file tools are registered — genuine modularity.
     */
    private fun loadTools(context: Context): List<Tool> {
        val tools = mutableListOf<Tool>(
            GetDeviceInfoTool(),
            OpenUrlTool(context),
            OpenAppTool(context),
            SetAlarmTool(context),
            ListAppsTool(context),
            ClipboardWriteTool(context),
            ClipboardReadTool(context),
            SearchWebTool(context),
            WebFetchTool(),
            CreateCalendarEventTool(context),
            ShareTextTool(context),
            OpenMapsTool(context),
            GetDeviceStatusTool(context),
            SetTimerTool(context),
            OpenDialerTool(context),
            ComposeSmsTool(context),
            OpenSettingsTool(context),
        )
        try {
            val providerClass = Class.forName("app.agentdroid.tools.fs.FsToolsProvider")
            // Kotlin object: methods live on the INSTANCE, not on the class.
            val instance = providerClass.getDeclaredField("INSTANCE").get(null)
            val provide = providerClass.getDeclaredMethod(
                "provide",
                Context::class.java,
                kotlin.jvm.functions.Function0::class.java,
                kotlin.jvm.functions.Function1::class.java,
            )
            @Suppress("UNCHECKED_CAST")
            val fsTools = provide.invoke(
                instance, context,
                { permissions.grantedTree() },
                { label: String -> permissions.findTreeByLabel(label) },
            ) as List<Tool>
            tools += fsTools
            AppLog.i("ChatViewModel", "fs tools registered: ${fsTools.map { it.name }}")
        } catch (e: ClassNotFoundException) {
            AppLog.i("ChatViewModel", "fs module not present in this build — file tools disabled")
        } catch (e: Throwable) {
            // A broken optional module must never crash the app: start without it.
            AppLog.e("ChatViewModel", "fs module failed to load — file tools disabled", e)
        }
        // Optional :tools:termux (requires the fs module for SAF I/O).
        try {
            val providerClass = Class.forName("app.agentdroid.tools.termux.TermuxToolsProvider")
            val instance = providerClass.getDeclaredField("INSTANCE").get(null)
            val provide = providerClass.getDeclaredMethod(
                "provide",
                Context::class.java,
                kotlin.jvm.functions.Function0::class.java,
                kotlin.jvm.functions.Function0::class.java,
            )
            @Suppress("UNCHECKED_CAST")
            val termuxTools = provide.invoke(
                instance, context,
                { permissions.grantedTree() },
                { permissions.isCapabilityEnabled("termux_enabled") },
            ) as List<Tool>
            tools += termuxTools
            AppLog.i("ChatViewModel", "termux tools registered: ${termuxTools.map { it.name }}")
        } catch (e: ClassNotFoundException) {
            AppLog.i("ChatViewModel", "termux module not present in this build — termux tools disabled")
        } catch (e: Throwable) {
            AppLog.e("ChatViewModel", "termux module failed to load — termux tools disabled", e)
        }
        // Optional :tools:accessibility (screen reading, user-enabled in OS settings).
        try {
            val providerClass = Class.forName("app.agentdroid.tools.accessibility.AccessibilityToolsProvider")
            val instance = providerClass.getDeclaredField("INSTANCE").get(null)
            val provide = providerClass.getDeclaredMethod(
                "provide",
                Context::class.java,
                kotlin.jvm.functions.Function0::class.java,
                kotlin.jvm.functions.Function0::class.java,
            )
            @Suppress("UNCHECKED_CAST")
            val a11yTools = provide.invoke(
                instance, context,
                { permissions.isCapabilityEnabled("accessibility_enabled") },
                { permissions.isCapabilityEnabled("accessibility_actions_enabled") },
            ) as List<Tool>
            tools += a11yTools
            AppLog.i("ChatViewModel", "accessibility tools registered: ${a11yTools.map { it.name }}")
        } catch (e: ClassNotFoundException) {
            AppLog.i("ChatViewModel", "accessibility module not present in this build — screen tools disabled")
        } catch (e: Throwable) {
            AppLog.e("ChatViewModel", "accessibility module failed to load — screen tools disabled", e)
        }
        // Enabled plugins are validated again on every load. A tool whose name
        // already exists never replaces a core tool; the first registration
        // wins and the collision is logged instead of crashing the registry.
        val names = tools.mapTo(mutableSetOf()) { it.name }
        try {
            plugins.tools().forEach { tool ->
                if (names.add(tool.name)) tools += tool
                else AppLog.w("ChatViewModel", "plugin tool name collision ignored: ${tool.name}")
            }
        } catch (e: Throwable) {
            AppLog.e("ChatViewModel", "plugin tools failed to load — plugins disabled", e)
        }
        return tools
    }

    /** Rebuilds the tool set after a plugin is enabled or disabled. */
    fun reloadTools() {
        viewModelScope.launch {
            try {
                val rebuilt = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    ToolRegistry(loadTools(getApplication()))
                }
                _toolRegistry.value = rebuilt
                AppLog.i("ChatViewModel", "tool registry reloaded: ${rebuilt.size} tools")
            } catch (e: Exception) {
                AppLog.e("ChatViewModel", "tool registry reload failed", e)
            }
        }
    }

    /** The ToolHost — the ONLY path from the agent loop to tool execution. */
    private val toolHost = object : ToolHost {
        override fun descriptors() = toolRegistry.value.specs().map {
            uniffi.agentdroid_ffi.ToolDescriptorFfi(it.name, it.description, it.parametersJson)
        }

        override suspend fun resolve(callId: String, toolName: String, argumentsJson: String): ToolResult {
            val tool = toolRegistry.value.get(toolName)
                ?: return ToolResult("""{"error": "unknown tool '$toolName'"}""", isError = true)

            val spec = tool.spec()
            val isPlugin = tool is PluginTool
            val target = if (isPlugin) {
                PluginTargetExtractor.target(spec.targetKind, argumentsJson)
            } else {
                ToolTargets.of(toolName, argumentsJson)
            }
            val platformOk = platformGrantOk(tool)
            // A missing capability switch cannot be fixed by answering the
            // dialog: the tool would run and fail. Fail closed right here with
            // a reason the model can relay. (Not applied to fs_*/termux_run —
            // there the dialog also collects the missing folder.)
            if (!platformOk && !toolRequiresTree(toolName)) {
                val reason = "platform capability off: '$toolName' is disabled in Settings → Trust"
                AppLog.w("ChatViewModel", reason)
                audit.append("DENIED", toolName, reason)
                return ToolResult("""{"error": ${jsonStr(reason)}}""", isError = true)
            }
            val decision = permissions.evaluate(
                toolName,
                tool.riskLevel,
                hasPlatformGrant = platformOk,
                target = target,
            )
            AppLog.i("ChatViewModel", "permission for $toolName: $decision")
            audit.append(
                when (decision) {
                    is Decision.Allow -> "EXECUTED"
                    is Decision.Deny -> "DENIED"
                    is Decision.NeedsUser -> "TOOL_REQUESTED"
                },
                toolName, describeDecision(decision).take(200),
            )

            return when (decision) {
                is Decision.Allow -> executeTool(tool, argumentsJson)

                is Decision.Deny -> {
                    AppLog.w("ChatViewModel", "denied: $toolName — ${decision.reason}")
                    ToolResult("""{"error": ${jsonStr(decision.reason)}}""", isError = true)
                }

                is Decision.NeedsUser -> {
                    val approved = askUser(
                        callId,
                        toolName,
                        decision.reason,
                        toolRequiresTree(toolName) && permissions.grantedTree() == null,
                        riskLevel = tool.riskLevel,
                        target = target,
                        detail = if (isPlugin) {
                            PluginTargetExtractor.detail(spec.targetKind, argumentsJson)
                        } else {
                            ToolTargets.detail(toolName, argumentsJson)
                        },
                    )
                    if (!approved) {
                        AppLog.i("ChatViewModel", "user denied: $toolName")
                        audit.append("DENIED", toolName, "user denied confirmation")
                        ToolResult("""{"error": "user denied permission for '$toolName'"}""", isError = true)
                    } else {
                        // The user's explicit approval IS the grant for this
                        // call (ASK cleared by the dialog + SAF pick). Only a
                        // hard DENY can still block it.
                        if (permissions.getPolicy(toolName).grant == Grant.DENY) {
                            audit.append("DENIED", toolName, "denied by policy")
                            ToolResult("""{"error": "tool '$toolName' is denied by the user"}""", isError = true)
                        } else {
                            audit.append("EXECUTED", toolName, "confirmed by user")
                            executeTool(tool, argumentsJson)
                        }
                    }
                }
            }
        }
    }

    /** Human-readable audit detail — never a Kotlin toString() of a sealed type. */
    private fun describeDecision(decision: Decision): String = when (decision) {
        is Decision.Allow ->
            if (decision.viaPersistentGrant) "allowed by persistent grant" else "allowed by session grant"
        is Decision.Deny -> "denied: " + decision.reason
        is Decision.NeedsUser -> decision.reason
    }

    /** Tools that need a granted SAF directory for their I/O. */
    private fun toolRequiresTree(toolName: String) =
        toolName.startsWith("fs_") || toolName == "termux_run"

    /**
     * Platform-side capability check per tool (M4/M6/M7: scoped grants).
     * A validated, user-enabled plugin is itself the platform grant; the
     * per-tool risk policy and confirmation dialog still apply on top.
     */
    private fun platformGrantOk(tool: Tool): Boolean =
        if (tool is PluginTool) {
            true
        } else {
            PlatformCapabilities.hasGrant(
                tool.name,
                hasTree = permissions.grantedTree() != null,
                isCapabilityEnabled = permissions::isCapabilityEnabled,
            )
        }

    private suspend fun executeTool(tool: Tool, argumentsJson: String): ToolResult {
        AppLog.i("ChatViewModel", "executing tool: ${tool.name} [${tool.riskLevel}]")
        return try {
            tool.execute(argumentsJson)
        } catch (e: Exception) {
            AppLog.e("ChatViewModel", "tool ${tool.name} crashed", e)
            ToolResult(e.message ?: "tool crashed", isError = true)
        }
    }

    /**
     * Raises a confirmation dialog and suspends the tool call until the user
     * answers. NEVER reachable from model output — only the UI completes it.
     */
    private suspend fun askUser(
        callId: String,
        toolName: String,
        reason: String,
        needsDirectory: Boolean,
        riskLevel: RiskLevel,
        target: String? = null,
        detail: String? = null,
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        _confirmation.value = ConfirmationUi(
            callId, toolName, reason, needsDirectory, target, detail,
            canPersist = target != null || riskLevel != RiskLevel.Sensitive,
            deferred = deferred,
        )
        return deferred.await().also { _confirmation.value = null }
    }

    /** Called from the UI: user approved the confirmation (optionally persistent). */
    fun approveConfirmation(always: Boolean = false) {
        val conf = _confirmation.value ?: return
        if (always && !conf.needsDirectory) {
            if (conf.target != null) {
                // Device action: the grant is tied to THIS app / site only.
                permissions.setTargetGrant(conf.toolName, conf.target, Grant.ALLOW_PERSISTENT)
                AppLog.i("ChatViewModel", "persistent grant for ${conf.toolName}/${conf.target}")
                audit.append("GRANT_SET", conf.toolName, "granted persistently for '${conf.target}'")
            } else {
                // "Always allow" binds to THIS tool only, never to other tools.
                permissions.setPolicy(conf.toolName, ToolPolicy(Grant.ALLOW_PERSISTENT))
                AppLog.i("ChatViewModel", "persistent grant set for ${conf.toolName}")
                audit.append("GRANT_SET", conf.toolName, "granted persistently by the user")
            }
        }
        conf.deferred.complete(true)
    }

    /** Called from the UI: user denied the confirmation. */
    fun denyConfirmation() {
        _confirmation.value?.deferred?.complete(false)
    }

    /** Called from the UI after a SAF directory pick. */
    fun onDirectoryPicked(uri: Uri) {
        permissions.addTreeGrant(getApplication(), uri)
        AppLog.i("ChatViewModel", "directory granted: $uri")
        approveConfirmation()
    }

    /** Re-check configuration (called on screen resume, e.g. after Settings). */
    fun refresh() {
        _uiState.value = _uiState.value.copy(
            isConfigured = settings.isConfigured() && secrets.loadKey(FfiChatClient.SECRET_ALIAS) != null
        )
    }

    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _uiState.value.streaming) return

        viewModelScope.launch {
            val session = currentSession() ?: createSession(trimmed.take(32))
            if (session.title.isBlank()) {
                db.sessionDao().rename(session.id, trimmed.take(32))
            }
            val userEntity = MessageEntity(
                sessionId = session.id, role = "user",
                text = trimmed, createdAt = System.currentTimeMillis(),
            )
            db.messageDao().insert(userEntity)

            val assistantEntity = MessageEntity(
                sessionId = session.id, role = "assistant",
                text = "", createdAt = System.currentTimeMillis() + 1,
            )
            val assistantId = db.messageDao().insert(assistantEntity)

            _uiState.value = _uiState.value.copy(streaming = true, failure = null, notice = null)

            val history = db.messageDao().forSessionOnce(session.id)
                .filter { it.id != assistantId }
                .toFfiHistory()

            when (val outcome = client.send(history, trimmed, toolHost)) {
                is FfiChatClient.SendOutcome.Rejected -> {
                    AppLog.w("ChatViewModel", "send rejected: ${outcome.code} ${outcome.message}")
                    // Remove the empty placeholder: the actionable card below
                    // the chat is the error surface, not a fake assistant turn.
                    db.messageDao().delete(assistantEntity.copy(id = assistantId))
                    _uiState.value = _uiState.value.copy(
                        streaming = false,
                        failure = ChatFailure(
                            outcome.code,
                            Redactor.redactKeyShaped(outcome.message),
                        ),
                    )
                }
                is FfiChatClient.SendOutcome.Started -> {
                    val deltaCounter = AtomicLong(0)
                    streamJob = launch {
                        var accumulated = StringBuilder()
                        val toolLines = StringBuilder()
                        var tokens: Long? = null
                        var streamFailure: FfiChatClient.StreamEvent.Error? = null
                        outcome.stream.collect { event ->
                            when (event) {
                                is FfiChatClient.StreamEvent.TextDelta -> {
                                    accumulated.append(event.delta)
                                    // Throttle DB writes: update on every 8th delta.
                                    if (deltaCounter.incrementAndGet() % DELTA_FLUSH_EVERY == 0L) {
                                        updateAssistantMessage(session.id, assistantId, accumulated.toString() + toolLines.toString(), tokens)
                                    }
                                }
                                is FfiChatClient.StreamEvent.ToolRequested -> {
                                    toolLines.append("\n🔧 ${event.toolName}")
                                    updateAssistantMessage(session.id, assistantId, accumulated.toString() + toolLines.toString(), tokens)
                                    AppLog.i("ChatViewModel", "tool requested: ${event.toolName} (${event.callId})")
                                }
                                is FfiChatClient.StreamEvent.Usage -> tokens = event.totalTokens
                                is FfiChatClient.StreamEvent.Error -> {
                                    streamFailure = event
                                    AppLog.e("ChatViewModel", "stream error [${event.code}]: ${event.message}")
                                }
                                is FfiChatClient.StreamEvent.Done -> Unit
                            }
                        }
                        val finalText = accumulated.toString() + toolLines.toString()
                        if (finalText.isBlank() && streamFailure != null) {
                            db.messageDao().delete(assistantEntity.copy(id = assistantId))
                        } else {
                            updateAssistantMessage(session.id, assistantId, finalText, tokens)
                        }
                        _uiState.value = _uiState.value.copy(
                            streaming = false,
                            failure = streamFailure?.let { f ->
                                ChatFailure(f.code, Redactor.redactKeyShaped(f.message))
                            },
                        )
                    }
                }
            }
        }
    }

    /** Emergency stop: cancels the in-flight HTTP request. */
    fun stop() {
        AppLog.i("ChatViewModel", "generation stopped by user")
        // If a confirmation is pending, deny it so the loop unwinds.
        _confirmation.value?.deferred?.complete(false)
        streamJob?.cancel()
        streamJob = null
        _uiState.value = _uiState.value.copy(
            streaming = false,
            failure = null,
            notice = ChatNotice.STOPPED,
        )
    }

    private suspend fun updateAssistantMessage(sessionId: Long, messageId: Long, text: String, tokens: Long?) {
        val existing = db.messageDao().forSessionOnce(sessionId).find { it.id == messageId }
        if (existing != null) {
            db.messageDao().update(existing.copy(text = text, totalTokens = tokens))
        }
        db.sessionDao().touch(sessionId, System.currentTimeMillis())
    }

    private suspend fun currentSession(): SessionEntity? {
        val id = _currentSessionId.value ?: return null
        return db.sessionDao().byId(id)
    }

    private suspend fun createSession(title: String): SessionEntity {
        val now = System.currentTimeMillis()
        val id = db.sessionDao().insert(SessionEntity(title = title, createdAt = now, updatedAt = now))
        _currentSessionId.value = id
        return db.sessionDao().byId(id) ?: error("session vanished after insert")
    }

    private fun jsonStr(s: String): String {
        val escaped = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        return "\"$escaped\""
    }

    companion object {
        private const val DELTA_FLUSH_EVERY = 8L
    }
}
