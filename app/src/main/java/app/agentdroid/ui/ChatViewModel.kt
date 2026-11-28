package app.agentdroid.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.agentdroid.core.ffi.FfiChatClient
import app.agentdroid.core.ffi.toFfiHistory
import app.agentdroid.core.log.AppLog
import app.agentdroid.core.storage.ApiSecretStore
import app.agentdroid.core.storage.ChatDatabase
import app.agentdroid.core.storage.ChatSettings
import app.agentdroid.core.storage.MessageEntity
import app.agentdroid.core.storage.Redactor
import app.agentdroid.core.storage.SessionEntity
import app.agentdroid.core.tools.ToolRegistry
import androidx.room.Room
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

data class ChatMessage(
    val role: String, // "user" | "assistant"
    val text: String,
    val totalTokens: Long? = null,
)

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val streaming: Boolean = false,
    val isConfigured: Boolean = false,
    /** Transient status/errors; never contains secrets (redacted upstream). */
    val status: String? = null,
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {

    init { app.agentdroid.core.log.AppLog.init(application) }

    private val db = Room.databaseBuilder(application, ChatDatabase::class.java, ChatDatabase.NAME)
        .fallbackToDestructiveMigration()
        .build()
    private val settings = ChatSettings(application)
    private val secrets = ApiSecretStore(application)
    private val toolRegistry = ToolRegistry.defaultMock()
    private val client = FfiChatClient(settings, secrets, toolRegistry)

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val messageIdCounter = AtomicLong(0)
    private var streamJob: Job? = null

    init {
        viewModelScope.launch {
            db.sessionDao().latestSession()
                .flatMapLatest { session ->
                    if (session != null) db.messageDao().forSession(session.id)
                    else kotlinx.coroutines.flow.flowOf(emptyList())
                }
                .collect { entities ->
                    _uiState.value = _uiState.value.copy(
                        messages = entities.map { ChatMessage(it.role, it.text, it.totalTokens) },
                        isConfigured = settings.isConfigured() && secrets.hasKey(),
                    )
                }
        }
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
            val session = getOrCreateSession()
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

            _uiState.value = _uiState.value.copy(streaming = true, status = null)

            val history = db.messageDao().forSessionOnce(session.id)
                .filter { it.id != assistantId }
                .toFfiHistory()

            when (val outcome = client.send(history, trimmed)) {
                is FfiChatClient.SendOutcome.Rejected -> {
                    AppLog.w("ChatViewModel", "send rejected: ${outcome.code} ${outcome.message}")
                    db.messageDao().insert(
                        assistantEntity.copy(
                            id = assistantId,
                            text = "⚠️ ${outcome.message}",
                            createdAt = System.currentTimeMillis() + 2,
                        )
                    )
                    _uiState.value = _uiState.value.copy(streaming = false)
                }
                is FfiChatClient.SendOutcome.Started -> {
                    val deltaCounter = AtomicLong(0)
                    streamJob = launch {
                        var accumulated = StringBuilder()
                        val toolLines = StringBuilder()
                        var tokens: Long? = null
                        var failure: FfiChatClient.StreamEvent.Error? = null
                        outcome.stream.collect { event ->
                            when (event) {
                                is FfiChatClient.StreamEvent.TextDelta -> {
                                    accumulated.append(event.delta)
                                    // Throttle DB writes: update on every 8th delta.
                                    if (deltaCounter.incrementAndGet() % DELTA_FLUSH_EVERY == 0L) {
                                        updateAssistantMessage(session.id, assistantId, accumulated.toString(), tokens)
                                    }
                                }
                                is FfiChatClient.StreamEvent.ToolRequested -> {
                                    toolLines.append("\n🔧 ${event.toolName}")
                                    updateAssistantMessage(session.id, assistantId, accumulated.toString() + toolLines.toString(), tokens)
                                    AppLog.i("ChatViewModel", "tool requested: ${event.toolName} (${event.callId})")
                                }
                                is FfiChatClient.StreamEvent.Usage -> tokens = event.totalTokens
                                is FfiChatClient.StreamEvent.Error -> {
                                    failure = event
                                    AppLog.e("ChatViewModel", "stream error [${event.code}]: ${event.message}")
                                }
                                is FfiChatClient.StreamEvent.Done -> Unit
                            }
                        }
                        val finalText = accumulated.toString() + toolLines.toString() +
                            (failure?.let { f -> "\n\n⚠️ [${f.code}] ${f.message}" } ?: "")
                        updateAssistantMessage(session.id, assistantId, finalText, tokens)
                        _uiState.value = _uiState.value.copy(
                            streaming = false,
                            status = failure?.let { Redactor.redactKeyShaped("[${it.code}] ${it.message}") },
                        )
                    }
                }
            }
        }
    }

    /** Emergency stop: cancels the in-flight HTTP request. */
    fun stop() {
        AppLog.i("ChatViewModel", "generation stopped by user")
        streamJob?.cancel()
        streamJob = null
        _uiState.value = _uiState.value.copy(streaming = false, status = "Stopped by user")
    }

    private suspend fun updateAssistantMessage(sessionId: Long, messageId: Long, text: String, tokens: Long?) {
        val existing = db.messageDao().forSessionOnce(sessionId).find { it.id == messageId }
        if (existing != null) {
            db.messageDao().update(existing.copy(text = text, totalTokens = tokens))
        }
        db.sessionDao().touch(sessionId, System.currentTimeMillis())
    }

    private suspend fun getOrCreateSession(): SessionEntity {
        val latest = db.sessionDao().latestSessionOnce()
        if (latest != null) return latest
        val now = System.currentTimeMillis()
        val id = db.sessionDao().insert(SessionEntity(title = "Chat $now", createdAt = now, updatedAt = now))
        return db.sessionDao().latestSessionOnce() ?: error("session vanished after insert")
    }

    private fun ApiSecretStore.hasKey(): Boolean =
        loadKey(FfiChatClient.SECRET_ALIAS) != null

    companion object {
        private const val DELTA_FLUSH_EVERY = 8L
    }
}
