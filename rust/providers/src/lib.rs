//! Provider adapters.
//!
//! Each adapter translates the canonical CoreMessage format to its wire
//! format and back, and drives HTTP/SSE streaming. Errors and cancellation
//! are reported through the sink; `stream` itself never fails (a failed
//! spawn is an invariant violation, not a runtime condition).

pub mod openai_compatible;
use provider_traits::{CoreError, RequestId};

use std::sync::Arc;

/// Sink receiving normalized stream events.
pub trait StreamEventSink: Send + Sync {
    fn on_text_delta(&self, delta: String);
    /// Complete tool call, emitted after the model finishes requesting tools.
    fn on_tool_use(&self, call_id: String, tool_name: String, arguments_json: String);
    fn on_usage(&self, usage: provider_traits::Usage);
    fn on_done(&self);
    fn on_error(&self, err: CoreError);
}

/// Full request to a provider. The api key travels per-request and is never
/// retained by the adapter after the request completes.
#[derive(Debug, Clone)]
pub struct ProviderRequest {
    pub base_url: String,
    pub api_key: String,
    pub model: String,
    pub params: provider_traits::GenerationParams,
    pub system_prompt: Option<String>,
    pub messages: Vec<provider_traits::CoreMessage>,
    /// Tools the model may call (empty = plain chat).
    pub tools: Vec<provider_traits::ToolDescriptor>,
}

pub trait LlmProvider: Send + Sync {
    /// Start a streaming request. Returns a RequestId usable with `cancel`
    /// plus the cancellation token driving the request.
    fn stream(
        &self,
        req: ProviderRequest,
        sink: Arc<dyn StreamEventSink>,
    ) -> (RequestId, tokio_util::sync::CancellationToken);
    /// Cancel an in-flight request. Idempotent; unknown ids are ignored.
    fn cancel(&self, id: &RequestId);
}
