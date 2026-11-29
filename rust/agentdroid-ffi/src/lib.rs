//! UniFFI boundary between the Kotlin Android client and the Rust runtime.
//!
//! M2: agent loop — model → tool call → Kotlin executes → result → model.
//!
//! Design notes:
//! - No callback interfaces across the boundary (UniFFI limitation
//!   mozilla/uniffi-rs#2797). Everything is pull-based: Kotlin consumes
//!   ChatEvent from the stream, and *resolves* tool calls by calling
//!   ChatStream.complete_tool_call(). This also makes the future Permission
//!   Manager a natural interception point (M3).
//! - No panic crosses the boundary: fallible ops return typed errors.
//! - The api key travels per request and is never retained.

uniffi::setup_scaffolding!();

use agent_core::ContextComposer;
use provider_traits::{
    ContentBlock, CoreError, CoreMessage, GenerationParams, Role, ToolDescriptor, ToolRegistry,
};
use providers::openai_compatible::OpenAiCompatibleProvider;
use providers::{LlmProvider, ProviderRequest, StreamEventSink};
use std::collections::HashMap;
use std::sync::{Arc, LazyLock, Mutex};
use tokio::sync::oneshot;

// ---------------------------------------------------------------------------
// FFI types
// ---------------------------------------------------------------------------

#[derive(uniffi::Record, Debug, Clone)]
pub struct UsageInfo {
    pub prompt_tokens: u64,
    pub completion_tokens: u64,
    pub total_tokens: u64,
}

#[derive(uniffi::Record, Debug, Clone)]
pub struct ToolDescriptorFfi {
    pub name: String,
    pub description: String,
    /// JSON Schema object (serialized string).
    pub parameters_json: String,
}

#[derive(uniffi::Enum, Debug, Clone)]
pub enum RoleFfi {
    System,
    User,
    Assistant,
    Tool,
}

/// Extensible content model (§10.3 of ARCHITECTURE.md).
#[derive(uniffi::Enum, Debug, Clone)]
pub enum ContentBlockFfi {
    Text {
        text: String,
    },
    ToolUse {
        call_id: String,
        tool_name: String,
        arguments_json: String,
    },
    ToolResult {
        call_id: String,
        content_json: String,
        is_error: bool,
    },
    Image {
        media_type: String,
        data_ref: String,
    },
    Metadata {
        key: String,
        value_json: String,
    },
    Error {
        code: String,
        message: String,
    },
}

#[derive(uniffi::Record, Debug, Clone)]
pub struct MessageFfi {
    pub role: RoleFfi,
    pub content: Vec<ContentBlockFfi>,
}

/// Chat endpoint configuration. `api_key` is an opaque per-request secret.
#[derive(uniffi::Record, Debug, Clone)]
pub struct ChatConfig {
    pub base_url: String,
    pub api_key: String,
    pub model: String,
    pub temperature: Option<f64>,
    pub max_tokens: Option<u64>,
    pub system_prompt: Option<String>,
}

/// One event pulled from a ChatStream. After `Done` or `Error`, the stream
/// yields `None`. `ToolRequested` pauses the loop until the platform calls
/// `complete_tool_call` (or the stream is cancelled / times out).
#[derive(uniffi::Enum, Debug, Clone)]
pub enum ChatEvent {
    TextDelta {
        delta: String,
    },
    ToolRequested {
        call_id: String,
        tool_name: String,
        arguments_json: String,
    },
    Usage {
        usage: UsageInfo,
    },
    Done,
    Error {
        code: String,
        message: String,
    },
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum FfiError {
    #[error("network error: {detail}")]
    Network { detail: String },
    #[error("provider error (status {status}): {detail}")]
    Provider { status: u16, detail: String },
    #[error("cancelled")]
    Cancelled,
    #[error("config error: {detail}")]
    Config { detail: String },
    #[error("internal error: {detail}")]
    Internal { detail: String },
}

impl From<CoreError> for FfiError {
    fn from(e: CoreError) -> Self {
        match e {
            CoreError::Network { message } => FfiError::Network { detail: message },
            CoreError::Provider { status, message } => FfiError::Provider {
                status,
                detail: message,
            },
            CoreError::Cancelled => FfiError::Cancelled,
            CoreError::Config { message } => FfiError::Config { detail: message },
            CoreError::Internal { message } => FfiError::Internal { detail: message },
        }
    }
}

impl ChatEvent {
    fn error(code: &str, message: String) -> ChatEvent {
        ChatEvent::Error {
            code: code.to_string(),
            message,
        }
    }
}

fn chat_event_from_error(e: CoreError) -> ChatEvent {
    match &e {
        CoreError::Network { message } => ChatEvent::error("network", message.clone()),
        CoreError::Provider { status, message } => {
            ChatEvent::error("provider", format!("status {status}: {message}"))
        }
        CoreError::Cancelled => ChatEvent::error("cancelled", String::new()),
        CoreError::Config { message } => ChatEvent::error("config", message.clone()),
        CoreError::Internal { message } => ChatEvent::error("internal", message.clone()),
    }
}

// ---------------------------------------------------------------------------
// Conversions
// ---------------------------------------------------------------------------

fn role_from_ffi(r: &RoleFfi) -> Role {
    match r {
        RoleFfi::System => Role::System,
        RoleFfi::User => Role::User,
        RoleFfi::Assistant => Role::Assistant,
        RoleFfi::Tool => Role::Tool,
    }
}

fn block_from_ffi(b: &ContentBlockFfi) -> Result<ContentBlock, FfiError> {
    Ok(match b {
        ContentBlockFfi::Text { text } => ContentBlock::Text { text: text.clone() },
        ContentBlockFfi::ToolUse {
            call_id,
            tool_name,
            arguments_json,
        } => ContentBlock::ToolUse {
            call_id: call_id.clone(),
            tool_name: tool_name.clone(),
            arguments_json: arguments_json.clone(),
        },
        ContentBlockFfi::ToolResult {
            call_id,
            content_json,
            is_error,
        } => ContentBlock::ToolResult {
            call_id: call_id.clone(),
            content_json: content_json.clone(),
            is_error: *is_error,
        },
        ContentBlockFfi::Image { .. }
        | ContentBlockFfi::Metadata { .. }
        | ContentBlockFfi::Error { .. } => {
            return Err(FfiError::Internal {
                detail: "Image/Metadata/Error content blocks are declared but not supported yet"
                    .into(),
            })
        }
    })
}

fn message_from_ffi(m: &MessageFfi) -> Result<CoreMessage, FfiError> {
    Ok(CoreMessage {
        role: role_from_ffi(&m.role),
        content: m
            .content
            .iter()
            .map(block_from_ffi)
            .collect::<Result<Vec<_>, _>>()?,
    })
}

fn tool_from_ffi(t: &ToolDescriptorFfi) -> Result<ToolDescriptor, FfiError> {
    let parameters_json: serde_json::Value =
        serde_json::from_str(&t.parameters_json).map_err(|e| FfiError::Config {
            detail: format!("tool '{}': invalid parameters_json: {e}", t.name),
        })?;
    Ok(ToolDescriptor {
        name: t.name.clone(),
        description: t.description.clone(),
        parameters_json,
    })
}

// ---------------------------------------------------------------------------
// Global tokio runtime
// ---------------------------------------------------------------------------

static RUNTIME: LazyLock<tokio::runtime::Runtime> = LazyLock::new(|| {
    tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .build()
        .expect("global tokio runtime must build")
});

// ---------------------------------------------------------------------------
// Shared loop core: pending tool resolvers + cancellation
// ---------------------------------------------------------------------------

struct ToolOutcome {
    result_json: String,
    is_error: bool,
}

#[derive(Default)]
struct LoopCore {
    pending_tools: Mutex<HashMap<String, oneshot::Sender<ToolOutcome>>>,
}

impl LoopCore {
    fn complete(&self, call_id: &str, result_json: String, is_error: bool) {
        if let Some(tx) = self
            .pending_tools
            .lock()
            .expect("pending_tools lock poisoned")
            .remove(call_id)
        {
            let _ = tx.send(ToolOutcome {
                result_json,
                is_error,
            });
        }
        // Unknown/expired ids are ignored (e.g. after cancellation/timeout).
    }
}

// ---------------------------------------------------------------------------
// ChatStream: pull-based handle to one agent task
// ---------------------------------------------------------------------------

/// Handle to one in-flight agent task. Consume events with `next_event()`
/// until None. Resolve ToolRequested via `complete_tool_call`. Drop or
/// `cancel()` to abort everything (model request AND parked tool waits).
#[derive(uniffi::Object)]
pub struct ChatStream {
    rx: tokio::sync::Mutex<tokio::sync::mpsc::UnboundedReceiver<ChatEvent>>,
    core: Arc<LoopCore>,
    token: tokio_util::sync::CancellationToken,
}

#[uniffi::export]
impl ChatStream {
    /// Pull the next event. Returns None when the stream is finished.
    pub async fn next_event(&self) -> Option<ChatEvent> {
        self.rx.lock().await.recv().await
    }

    /// Abort the whole agent task. Idempotent. Any parked tool wait is
    /// cancelled and reported as Error("cancelled").
    pub fn cancel(&self) {
        self.token.cancel();
    }

    /// Deliver a tool execution result to the agent loop.
    /// Unknown/expired call ids are ignored (e.g. after cancellation).
    pub fn complete_tool_call(&self, call_id: String, result_json: String, is_error: bool) {
        self.core.complete(&call_id, result_json, is_error);
    }
}

// ---------------------------------------------------------------------------
// Per-turn sink: relays events to Kotlin, collects tool uses for the driver
// ---------------------------------------------------------------------------

type ToolUseRecord = (String, String, String); // (call_id, tool_name, arguments_json)

struct TurnSink {
    tx: tokio::sync::mpsc::UnboundedSender<ChatEvent>,
    tool_uses: Arc<Mutex<Vec<ToolUseRecord>>>,
    completion: Arc<Mutex<Option<oneshot::Sender<Result<Vec<ToolUseRecord>, CoreError>>>>>,
}

impl StreamEventSink for TurnSink {
    fn on_text_delta(&self, delta: String) {
        let _ = self.tx.send(ChatEvent::TextDelta { delta });
    }

    fn on_tool_use(&self, call_id: String, tool_name: String, arguments_json: String) {
        self.tool_uses
            .lock()
            .expect("tool_uses lock poisoned")
            .push((call_id, tool_name, arguments_json));
    }

    fn on_usage(&self, usage: provider_traits::Usage) {
        let _ = self.tx.send(ChatEvent::Usage {
            usage: UsageInfo {
                prompt_tokens: usage.prompt_tokens,
                completion_tokens: usage.completion_tokens,
                total_tokens: usage.total_tokens,
            },
        });
    }

    fn on_done(&self) {
        // NOTE: Done is per-provider-turn; the driver decides when the whole
        // task is done (after a turn with no tool calls) and emits Done itself.
        if let Some(tx) = self
            .completion
            .lock()
            .expect("completion lock poisoned")
            .take()
        {
            let uses =
                std::mem::take(&mut *self.tool_uses.lock().expect("tool_uses lock poisoned"));
            let _ = tx.send(Ok(uses));
        }
    }

    fn on_error(&self, err: CoreError) {
        let _ = self.tx.send(chat_event_from_error(err.clone()));
        if let Some(tx) = self
            .completion
            .lock()
            .expect("completion lock poisoned")
            .take()
        {
            let _ = tx.send(Err(err));
        }
    }
}

// ---------------------------------------------------------------------------
// ChatRuntime object
// ---------------------------------------------------------------------------

#[derive(uniffi::Object)]
pub struct ChatRuntime {
    provider: Arc<OpenAiCompatibleProvider>,
}

#[uniffi::export]
impl ChatRuntime {
    #[uniffi::constructor]
    pub fn new() -> Arc<Self> {
        Arc::new(Self {
            provider: Arc::new(OpenAiCompatibleProvider::new(
                providers::openai_compatible::CompatProfile::LENIENT,
            )),
        })
    }

    /// Validate config + tools, then run the agent loop in the background.
    /// The loop: model → (stream deltas) → tool calls → ToolRequested events
    /// → platform resolves via ChatStream.complete_tool_call → next model
    /// turn → ... until Done/Error, or max_iterations is exceeded.
    /// `max_iterations == 0` selects the default (8).
    pub fn send_message(
        &self,
        config: ChatConfig,
        history: Vec<MessageFfi>,
        content: String,
        tools: Vec<ToolDescriptorFfi>,
        max_iterations: u32,
    ) -> Result<Arc<ChatStream>, FfiError> {
        if config.base_url.trim().is_empty() {
            return Err(FfiError::Config {
                detail: "base_url is empty".into(),
            });
        }
        if config.model.trim().is_empty() {
            return Err(FfiError::Config {
                detail: "model is empty".into(),
            });
        }
        if content.trim().is_empty() {
            return Err(FfiError::Config {
                detail: "message content is empty".into(),
            });
        }

        let registry = ToolRegistry::new_validated(
            &tools
                .iter()
                .map(tool_from_ffi)
                .collect::<Result<Vec<_>, _>>()?,
        )
        .map_err(|e| FfiError::Config {
            detail: e.to_string(),
        })?;

        let history: Vec<CoreMessage> = history
            .iter()
            .map(message_from_ffi)
            .collect::<Result<Vec<_>, _>>()?;

        let composer = ContextComposer::new();
        let initial_messages = composer.compose(
            config.system_prompt.as_deref(),
            &history,
            CoreMessage::user_text(content),
        );

        let (tx, rx) = tokio::sync::mpsc::unbounded_channel::<ChatEvent>();
        let token = tokio_util::sync::CancellationToken::new();
        let core = Arc::new(LoopCore::default());
        let stream = Arc::new(ChatStream {
            rx: tokio::sync::Mutex::new(rx),
            core: Arc::clone(&core),
            token: token.clone(),
        });

        let provider = Arc::clone(&self.provider);
        let max_iterations = if max_iterations == 0 {
            DEFAULT_MAX_ITERATIONS
        } else {
            max_iterations
        };

        let _guard = RUNTIME.handle().enter();
        RUNTIME.spawn(run_agent_loop(
            provider,
            config,
            initial_messages,
            registry,
            max_iterations,
            tx,
            core,
            token,
        ));

        Ok(stream)
    }
}

const DEFAULT_MAX_ITERATIONS: u32 = 8;
/// How long the loop waits for the platform to resolve a tool call.
const TOOL_WAIT_TIMEOUT: std::time::Duration = std::time::Duration::from_secs(120);

/// The agent loop. Runs entirely inside the tokio runtime.
async fn run_agent_loop(
    provider: Arc<OpenAiCompatibleProvider>,
    config: ChatConfig,
    initial_messages: Vec<CoreMessage>,
    registry: ToolRegistry,
    max_iterations: u32,
    tx: tokio::sync::mpsc::UnboundedSender<ChatEvent>,
    core: Arc<LoopCore>,
    token: tokio_util::sync::CancellationToken,
) {
    let mut messages = initial_messages;

    for _iteration in 0..max_iterations {
        if token.is_cancelled() {
            let _ = tx.send(ChatEvent::error("cancelled", String::new()));
            return;
        }

        let turn_token = token.child_token();
        let (result_tx, result_rx) = oneshot::channel();
        let sink: Arc<dyn StreamEventSink> = Arc::new(TurnSink {
            tx: tx.clone(),
            tool_uses: Arc::new(Mutex::new(Vec::new())),
            completion: Arc::new(Mutex::new(Some(result_tx))),
        });

        let request = ProviderRequest {
            base_url: config.base_url.clone(),
            api_key: config.api_key.clone(),
            model: config.model.clone(),
            params: GenerationParams {
                temperature: config.temperature,
                max_tokens: config.max_tokens,
                top_p: None,
            },
            system_prompt: None, // already composed into messages
            messages: messages.clone(),
            tools: registry.descriptors().to_vec(),
        };

        {
            let _guard = tokio::runtime::Handle::current().enter();
            let (_request_id, request_token) = provider.stream(request, sink);
            // Tie the request lifetime to the outer token as well: cancelling
            // the stream aborts any in-flight model request.
            let outer = token.clone();
            tokio::spawn(async move {
                outer.cancelled().await;
                request_token.cancel();
            });
        }

        let turn_outcome: Result<Result<Vec<ToolUseRecord>, CoreError>, ()> = tokio::select! {
            r = result_rx => r.map_err(|_| ()),
            _ = turn_token.cancelled() => Err(()),
        };

        let tool_uses = match turn_outcome {
            Ok(Ok(uses)) => uses,
            Ok(Err(_e)) => {
                // on_error already relayed the event to Kotlin.
                return;
            }
            Err(_) => {
                let _ = tx.send(ChatEvent::error("cancelled", String::new()));
                return;
            }
        };

        if tool_uses.is_empty() {
            // Plain answer — the whole task is done.
            let _ = tx.send(ChatEvent::Done);
            return;
        }

        // Assistant message that requested the tools.
        let assistant_content: Vec<ContentBlock> = tool_uses
            .iter()
            .map(|(call_id, name, args)| ContentBlock::ToolUse {
                call_id: call_id.clone(),
                tool_name: name.clone(),
                arguments_json: args.clone(),
            })
            .collect();
        messages.push(CoreMessage {
            role: Role::Assistant,
            content: assistant_content,
        });

        for (call_id, tool_name, arguments_json) in &tool_uses {
            // Ask the platform to execute. The event is also relayed to UI.
            let _ = tx.send(ChatEvent::ToolRequested {
                call_id: call_id.clone(),
                tool_name: tool_name.clone(),
                arguments_json: arguments_json.clone(),
            });

            let (resp_tx, resp_rx) = oneshot::channel();
            core.pending_tools
                .lock()
                .expect("pending_tools lock poisoned")
                .insert(call_id.clone(), resp_tx);

            let outcome: Result<Option<ToolOutcome>, &'static str> = tokio::select! {
                r = resp_rx => Ok(r.ok()),
                _ = tokio::time::sleep(TOOL_WAIT_TIMEOUT) => {
                    core.pending_tools
                        .lock()
                        .expect("pending_tools lock poisoned")
                        .remove(call_id);
                    Ok(Some(ToolOutcome {
                        result_json: format!("tool '{tool_name}' timed out after {}s", TOOL_WAIT_TIMEOUT.as_secs()),
                        is_error: true,
                    }))
                }
                _ = token.cancelled() => {
                    core.pending_tools
                        .lock()
                        .expect("pending_tools lock poisoned")
                        .remove(call_id);
                    Err("cancelled")
                }
            };

            let tool_result = match outcome {
                Ok(Some(o)) => o,
                Ok(None) => ToolOutcome {
                    result_json: "tool channel dropped without a result".into(),
                    is_error: true,
                },
                Err("cancelled") => {
                    let _ = tx.send(ChatEvent::error("cancelled", String::new()));
                    return;
                }
                Err(other) => ToolOutcome {
                    result_json: format!("tool wait failed: {other}"),
                    is_error: true,
                },
            };

            messages.push(CoreMessage {
                role: Role::Tool,
                content: vec![ContentBlock::ToolResult {
                    call_id: call_id.clone(),
                    content_json: tool_result.result_json,
                    is_error: tool_result.is_error,
                }],
            });
        }
    }

    // Iterations exhausted.
    let _ = tx.send(ChatEvent::error(
        "limit",
        format!("agent exceeded the maximum of {max_iterations} iterations"),
    ));
}
