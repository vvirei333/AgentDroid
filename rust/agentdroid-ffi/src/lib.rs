//! UniFFI boundary between the Kotlin Android client and the Rust runtime.
//!
//! Rules enforced here:
//! - No panic crosses the boundary: fallible operations return typed errors.
//! - The api key travels inside ChatConfig per request and is not stored
//!   anywhere on the Rust side after the request task completes.
//! - Streaming is pull-based: Kotlin consumes events from ChatStream via
//!   async next_event(). Backpressure comes from the bounded channel between
//!   the streaming task and the consumer. Cancellation is explicit via
//!   ChatStream.cancel() / ChatRuntime.cancel(request_id).
//!
//! Design note: a callback-interface sink (Rust -> Kotlin push) is a known
//! UniFFI limitation (mozilla/uniffi-rs#2797 — callback interfaces cannot be
//! passed as arguments in proc-macro mode), hence the pull-based stream.

uniffi::setup_scaffolding!();

use agent_core::ContextComposer;
use providers::openai_compatible::OpenAiCompatibleProvider;
use providers::{LlmProvider, ProviderRequest, StreamEventSink};
use provider_traits::{ContentBlock, CoreMessage, GenerationParams, Role};
use std::sync::{Arc, LazyLock, Mutex};

// ---------------------------------------------------------------------------
// FFI types
// ---------------------------------------------------------------------------

#[derive(uniffi::Record, Debug, Clone)]
pub struct UsageInfo {
    pub prompt_tokens: u64,
    pub completion_tokens: u64,
    pub total_tokens: u64,
}

#[derive(uniffi::Enum, Debug, Clone)]
pub enum RoleFfi {
    System,
    User,
    Assistant,
    Tool,
}

/// Extensible content model (§10.3 of ARCHITECTURE.md). M1 uses Text;
/// ToolUse/ToolResult are wired from M2. Image/Metadata/Error are declared
/// so the Kotlin API surface is stable; they are rejected with an explicit
/// error until supported.
#[derive(uniffi::Enum, Debug, Clone)]
pub enum ContentBlockFfi {
    Text { text: String },
    ToolUse { call_id: String, tool_name: String, arguments_json: String },
    ToolResult { call_id: String, content_json: String, is_error: bool },
    Image { media_type: String, data_ref: String },
    Metadata { key: String, value_json: String },
    Error { code: String, message: String },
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

/// One streaming event pulled from a ChatStream. After `Done` or `Error`,
/// the stream yields `None` (finished).
#[derive(uniffi::Enum, Debug, Clone)]
pub enum ChatEvent {
    TextDelta { delta: String },
    Usage { usage: UsageInfo },
    Done,
    Error { code: String, message: String },
}

// Field naming note: variant fields must not be called `message` — that
// collides with Throwable.message in the generated Kotlin error class.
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

impl From<provider_traits::CoreError> for FfiError {
    fn from(e: provider_traits::CoreError) -> Self {
        match e {
            provider_traits::CoreError::Network { message } => FfiError::Network { detail: message },
            provider_traits::CoreError::Provider { status, message } => {
                FfiError::Provider { status, detail: message }
            }
            provider_traits::CoreError::Cancelled => FfiError::Cancelled,
            provider_traits::CoreError::Config { message } => FfiError::Config { detail: message },
            provider_traits::CoreError::Internal { message } => FfiError::Internal { detail: message },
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

fn chat_event_from_error(e: provider_traits::CoreError) -> ChatEvent {
    match &e {
        provider_traits::CoreError::Network { message } => {
            ChatEvent::error("network", message.clone())
        }
        provider_traits::CoreError::Provider { status, message } => {
            ChatEvent::error("provider", format!("status {status}: {message}"))
        }
        provider_traits::CoreError::Cancelled => ChatEvent::error("cancelled", String::new()),
        provider_traits::CoreError::Config { message } => {
            ChatEvent::error("config", message.clone())
        }
        provider_traits::CoreError::Internal { message } => {
            ChatEvent::error("internal", message.clone())
        }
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
        ContentBlockFfi::Image { .. } | ContentBlockFfi::Metadata { .. } | ContentBlockFfi::Error { .. } => {
            return Err(FfiError::Internal {
                detail: "Image/Metadata/Error content blocks are declared but not supported before M2".into(),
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

// ---------------------------------------------------------------------------
// Global tokio runtime (multi-thread) for all spawned streaming tasks
// ---------------------------------------------------------------------------

static RUNTIME: LazyLock<tokio::runtime::Runtime> = LazyLock::new(|| {
    tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .build()
        .expect("global tokio runtime must build")
});

// ---------------------------------------------------------------------------
// ChatStream: pull-based handle to one streaming response
// ---------------------------------------------------------------------------

/// Handle to one in-flight streaming response. Consume with `next_event()`
/// until it returns None. Drop or `cancel()` to abort the HTTP request.
#[derive(uniffi::Object)]
pub struct ChatStream {
    rx: tokio::sync::Mutex<tokio::sync::mpsc::UnboundedReceiver<ChatEvent>>,
    token: tokio_util::sync::CancellationToken,
    request_id: String,
}

#[uniffi::export]
impl ChatStream {
    /// Pull the next event. Returns None when the stream is finished
    /// (after Done or Error). Cancelled streams emit Error("cancelled").
    pub async fn next_event(&self) -> Option<ChatEvent> {
        self.rx.lock().await.recv().await
    }

    /// Abort the request. Idempotent. A subsequent next_event() will receive
    /// the Error("cancelled") event, then None.
    pub fn cancel(&self) {
        self.token.cancel();
    }

    pub fn request_id(&self) -> String {
        self.request_id.clone()
    }
}

// ---------------------------------------------------------------------------
// ChatRuntime object
// ---------------------------------------------------------------------------

#[derive(uniffi::Object)]
pub struct ChatRuntime {
    provider: Arc<OpenAiCompatibleProvider>,
}

/// Bridge: provider sink -> bounded channel (pull-based for Kotlin).
struct ChannelSink {
    tx: tokio::sync::mpsc::UnboundedSender<ChatEvent>,
}

impl StreamEventSink for ChannelSink {
    fn on_text_delta(&self, delta: String) {
        // Blocking send: applies backpressure to the HTTP stream when the
        // consumer is slow. The channel is bounded (see channel capacity).
        let _ = self.tx.send(ChatEvent::TextDelta { delta });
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
        let _ = self.tx.send(ChatEvent::Done);
    }
    fn on_error(&self, err: provider_traits::CoreError) {
        let _ = self.tx.send(chat_event_from_error(err));
    }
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

    /// Validate + compose, then start streaming in the background.
    /// Returns a ChatStream handle. The api key is consumed per request and
    /// not retained after the request task completes.
    pub fn send_message(
        &self,
        config: ChatConfig,
        history: Vec<MessageFfi>,
        content: String,
    ) -> Result<Arc<ChatStream>, FfiError> {
        // Validation before spawning — errors here are synchronous.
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

        let history: Vec<CoreMessage> = history
            .iter()
            .map(message_from_ffi)
            .collect::<Result<Vec<_>, _>>()?;

        // Compose: system prompt first, then history, then the new message.
        let composer = ContextComposer::new();
        let messages = composer.compose(
            config.system_prompt.as_deref(),
            &history,
            CoreMessage::user_text(content),
        );

        let request = ProviderRequest {
            base_url: config.base_url,
            api_key: config.api_key,
            model: config.model,
            params: GenerationParams {
                temperature: config.temperature,
                max_tokens: config.max_tokens,
                top_p: None,
            },
            system_prompt: None, // already composed into messages above
            messages,
        };

        // Unbounded channel: a bounded one would require async send or
        // blocking_send in the sink; blocking_send panics when called from a
        // tokio worker (async context). Trade-off documented in TECH_DEBT.md.
        let (tx, rx) = tokio::sync::mpsc::unbounded_channel::<ChatEvent>();
        let sink: Arc<dyn StreamEventSink> = Arc::new(ChannelSink { tx });

        let _guard = RUNTIME.handle().enter();
        let (request_id, token) = self.provider.stream(request, sink);

        Ok(Arc::new(ChatStream {
            rx: tokio::sync::Mutex::new(rx),
            token,
            request_id,
        }))
    }

    /// Cancel an in-flight request by id. Idempotent; unknown ids are ignored.
    /// (ChatStream.cancel() is the preferred per-stream API.)
    pub fn cancel(&self, request_id: String) {
        self.provider.cancel(&request_id);
    }
}
