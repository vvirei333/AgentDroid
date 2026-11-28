package app.agentdroid.core.ffi

import app.agentdroid.core.storage.ChatSettings
import app.agentdroid.core.storage.Redactor
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import uniffi.agentdroid_ffi.ChatConfig
import uniffi.agentdroid_ffi.ChatRuntime
import uniffi.agentdroid_ffi.ContentBlockFfi
import uniffi.agentdroid_ffi.MessageFfi
import uniffi.agentdroid_ffi.RoleFfi

/**
 * Kotlin bridge over the UniFFI ChatRuntime.
 *
 * Responsibilities:
 * - Wrap the pull-based UniFFI stream into a cold Flow.
 * - Apply redaction to every error string before it can reach logs/UI
 *   (errors can echo request URLs, not keys, but we redact defensively).
 * - The api key is passed per request and never stored here.
 */
class FfiChatClient(
    private val settings: ChatSettings,
    private val apiSecretStore: app.agentdroid.core.storage.ApiSecretStore,
) {
    private val runtime: ChatRuntime by lazy { ChatRuntime() }

    /** Sealed UI-facing stream events (decoupled from generated bindings). */
    sealed interface StreamEvent {
        data class TextDelta(val delta: String) : StreamEvent
        data class Usage(val promptTokens: Long, val completionTokens: Long, val totalTokens: Long) : StreamEvent
        data object Done : StreamEvent
        data class Error(val code: String, val message: String) : StreamEvent
    }

    sealed interface SendOutcome {
        /** Stream is running; collect [stream] until Done/Error. */
        data class Started(val stream: Flow<StreamEvent>) : SendOutcome
        /** Validation failed before any request was made. */
        data class Rejected(val code: String, val message: String) : SendOutcome
    }

    /**
     * Starts a chat completion for [content], streaming deltas.
     * [history] is the persisted conversation (user + assistant messages).
     * Cancelling the collecting coroutine cancels the HTTP request.
     */
    fun send(history: List<MessageFfi>, content: String): SendOutcome {
        val apiKey = apiSecretStore.loadKey(SECRET_ALIAS)
            ?: return SendOutcome.Rejected(
                "config",
                "No API key configured. Add one in Settings."
            )
        val config = ChatConfig(
            baseUrl = settings.baseUrl,
            apiKey = apiKey,
            model = settings.model,
            temperature = settings.temperature.takeIf { it > 0.0 },
            maxTokens = null,
            systemPrompt = settings.systemPrompt.takeIf { it.isNotBlank() },
        )
        return try {
            val chatStream = runtime.sendMessage(config, history, content)
            SendOutcome.Started(
                flow {
                    try {
                        while (currentCoroutineContext().isActive) {
                            val event = chatStream.nextEvent() ?: break
                            when (event) {
                                is uniffi.agentdroid_ffi.ChatEvent.TextDelta ->
                                    emit(StreamEvent.TextDelta(event.delta))
                                is uniffi.agentdroid_ffi.ChatEvent.Usage ->
                                    emit(
                                        StreamEvent.Usage(
                                            event.usage.promptTokens.toLong(),
                                            event.usage.completionTokens.toLong(),
                                            event.usage.totalTokens.toLong(),
                                        )
                                    )
                                is uniffi.agentdroid_ffi.ChatEvent.Done -> {
                                    emit(StreamEvent.Done)
                                    break
                                }
                                is uniffi.agentdroid_ffi.ChatEvent.Error ->
                                    emit(
                                        StreamEvent.Error(
                                            event.code,
                                            Redactor.redact(event.message, listOf(apiKey))
                                        )
                                    )
                            }
                        }
                    } finally {
                        chatStream.cancel()
                        chatStream.close()
                    }
                }
            )
        } catch (e: uniffi.agentdroid_ffi.FfiException) {
            // Config errors arrive synchronously as exceptions (UniFFI).
            SendOutcome.Rejected("config", Redactor.redactKeyShaped(e.message ?: "unknown"))
        }
    }

    fun close() {
        runtime.close()
    }

    companion object {
        const val SECRET_ALIAS = "default"
    }
}

/** Maps domain chat messages to the FFI message format (text-only in M1). */
fun List<app.agentdroid.core.storage.MessageEntity>.toFfiHistory(): List<MessageFfi> =
    map { entity ->
        MessageFfi(
            role = when (entity.role) {
                "user" -> RoleFfi.USER
                "assistant" -> RoleFfi.ASSISTANT
                else -> RoleFfi.SYSTEM
            },
            content = listOf(ContentBlockFfi.Text(entity.text)),
        )
    }
