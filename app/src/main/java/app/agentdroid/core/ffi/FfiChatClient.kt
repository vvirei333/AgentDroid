package app.agentdroid.core.ffi

import app.agentdroid.core.log.AppLog
import app.agentdroid.core.storage.ApiSecretStore
import app.agentdroid.core.storage.ChatSettings
import app.agentdroid.core.storage.Redactor
import app.agentdroid.core.tools.ToolRegistry
import app.agentdroid.core.tools.ToolResult
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import uniffi.agentdroid_ffi.ChatConfig
import uniffi.agentdroid_ffi.ChatRuntime
import uniffi.agentdroid_ffi.ContentBlockFfi
import uniffi.agentdroid_ffi.MessageFfi
import uniffi.agentdroid_ffi.RoleFfi
import uniffi.agentdroid_ffi.ToolDescriptorFfi

/**
 * Kotlin bridge over the UniFFI ChatRuntime.
 *
 * Responsibilities:
 * - Wrap the pull-based UniFFI stream into a cold Flow.
 * - Act as the ToolHost: on ToolRequested, execute the tool locally and
 *   resolve it back into the Rust agent loop via completeToolCall.
 *   (M3 will insert the Permission Manager here before execution.)
 * - Apply redaction to every error string before it can reach logs/UI.
 * - The api key is passed per request and never stored here.
 */
class FfiChatClient(
    private val settings: ChatSettings,
    private val apiSecretStore: ApiSecretStore,
    private val toolRegistry: ToolRegistry,
) {
    private val runtime: ChatRuntime by lazy { ChatRuntime() }

    /** Sealed UI-facing stream events (decoupled from generated bindings). */
    sealed interface StreamEvent {
        data class TextDelta(val delta: String) : StreamEvent
        /** The model asked to run a tool; execution is handled internally. */
        data class ToolRequested(val callId: String, val toolName: String, val argumentsJson: String) : StreamEvent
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
     * Runs the agent task: model → tools → model → answer.
     * [history] is the persisted conversation (user + assistant messages).
     * Cancelling the collecting coroutine cancels the whole agent loop.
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
        val tools = toolRegistry.toFfiTools()

        return try {
            val chatStream = runtime.sendMessage(config, history, content, tools, DEFAULT_MAX_ITERATIONS)
            SendOutcome.Started(
                flow {
                    try {
                        while (currentCoroutineContext().isActive) {
                            val event = chatStream.nextEvent() ?: break
                            when (event) {
                                is uniffi.agentdroid_ffi.ChatEvent.TextDelta ->
                                    emit(StreamEvent.TextDelta(event.delta))

                                is uniffi.agentdroid_ffi.ChatEvent.ToolRequested -> {
                                    emit(
                                        StreamEvent.ToolRequested(
                                            event.callId,
                                            event.toolName,
                                            event.argumentsJson,
                                        )
                                    )
                                    executeAndResolve(chatStream, event.toolName, event.callId, event.argumentsJson)
                                }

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

    /**
     * ToolHost execution path. In M2 the mock toolset is always allowed;
     * in M3 the Permission Manager gates this method.
     */
    private suspend fun executeAndResolve(
        chatStream: uniffi.agentdroid_ffi.ChatStream,
        toolName: String,
        callId: String,
        argumentsJson: String,
    ) {
        val tool = toolRegistry.get(toolName)
        val result = if (tool == null) {
            ToolResult(
                json = """{"error": "unknown tool '$toolName'"}""",
                isError = true,
            )
        } else {
            try {
                tool.execute(argumentsJson)
            } catch (e: Exception) {
                AppLog.e("FfiChatClient", "tool $toolName threw", e)
                ToolResult(e.message ?: "tool crashed", isError = true)
            }
        }
        AppLog.i("FfiChatClient", "tool $toolName resolved (error=${result.isError})")
        chatStream.completeToolCall(callId, result.json, result.isError)
    }

    fun close() {
        runtime.close()
    }

    companion object {
        const val SECRET_ALIAS = "default"
        /** M2 safety bound for the agent loop. */
        const val DEFAULT_MAX_ITERATIONS: UInt = 8u
    }
}

/** Maps domain chat messages to the FFI message format. */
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

/** Maps the Kotlin tool registry to UniFFI descriptors. */
fun ToolRegistry.toFfiTools(): List<ToolDescriptorFfi> =
    all().map { ToolDescriptorFfi(it.name, it.description, it.parametersJson) }
