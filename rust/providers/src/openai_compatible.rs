//! OpenAI-compatible chat-completions adapter.
//!
//! "Compatible" APIs are NOT assumed identical: differences are handled via
//! [CompatProfile] and verified against fixture streams in tests. Known
//! divergences covered:
//! - OpenAI: `stream_options.include_usage` yields a final usage-only chunk.
//! - OpenRouter: chunks with empty `choices` and top-level `usage` mid-stream;
//!   comments (`: OPENROUTER PROCESSING`) appear in the SSE stream.
//! - llama.cpp server / minimal servers: no `usage` at all, no `stream_options`.

use crate::{LlmProvider, ProviderRequest, StreamEventSink};
use futures::StreamExt;
use provider_traits::{
    ContentBlock, CoreError, GenerationParams, RequestId, Role, ToolDescriptor, Usage,
};
use reqwest::header::{HeaderMap, HeaderValue, AUTHORIZATION, CONTENT_TYPE};
use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use std::time::Duration;
use tokio_util::sync::CancellationToken;

/// Compatibility switches for non-identical OpenAI-compatible servers.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct CompatProfile {
    /// Send `stream_options: {"include_usage": true}` (OpenAI-style).
    /// Servers that reject unknown fields must disable this.
    pub send_stream_options: bool,
    /// Authorization header: Bearer (OpenAI style) vs raw key (rare servers).
    pub bearer_auth: bool,
}

impl CompatProfile {
    /// OpenAI itself and close clones.
    pub const OPENAI: Self = Self {
        send_stream_options: true,
        bearer_auth: true,
    };
    /// Most third-party servers (OpenRouter, llama.cpp, vLLM, LM Studio, Ollama).
    /// Omitting stream_options is safe everywhere; including it is not.
    pub const LENIENT: Self = Self {
        send_stream_options: false,
        bearer_auth: true,
    };
}

impl Default for CompatProfile {
    fn default() -> Self {
        Self::LENIENT
    }
}

// ---------------------------------------------------------------------------
// Wire types (subset used for streaming)
// ---------------------------------------------------------------------------

#[derive(serde::Deserialize)]
struct WireChunk {
    #[serde(default)]
    choices: Vec<WireChoice>,
    #[serde(default)]
    usage: Option<WireUsage>,
}

#[derive(serde::Deserialize)]
struct WireChoice {
    #[serde(default)]
    delta: WireDelta,
    #[serde(default)]
    finish_reason: Option<String>,
}

#[derive(serde::Deserialize, Default)]
struct WireDelta {
    #[serde(default)]
    content: Option<String>,
    #[serde(default)]
    tool_calls: Vec<WireToolCallDelta>,
}

#[derive(serde::Deserialize)]
struct WireToolCallDelta {
    index: u32,
    #[serde(default)]
    id: Option<String>,
    #[serde(default)]
    function: Option<WireFunctionDelta>,
}

#[derive(serde::Deserialize)]
struct WireFunctionDelta {
    #[serde(default)]
    name: Option<String>,
    #[serde(default)]
    arguments: Option<String>,
}

#[derive(serde::Deserialize)]
struct WireUsage {
    prompt_tokens: Option<u64>,
    completion_tokens: Option<u64>,
    total_tokens: Option<u64>,
}

#[derive(serde::Deserialize)]
struct WireErrorEnvelope {
    error: WireErrorBody,
}

#[derive(serde::Deserialize)]
struct WireErrorBody {
    message: serde_json::Value,
}

/// Build the wire request body. Public for compatibility tests.
pub fn build_request_body(
    req: &ProviderRequest,
    profile: CompatProfile,
) -> Result<serde_json::Value, CoreError> {
    let mut messages: Vec<serde_json::Value> = Vec::with_capacity(req.messages.len() + 1);
    if let Some(sp) = &req.system_prompt {
        if !sp.trim().is_empty() {
            messages.push(serde_json::json!({ "role": "system", "content": sp }));
        }
    }
    for m in &req.messages {
        // Assistant message with tool requests → tool_calls wire format.
        let tool_uses: Vec<&ContentBlock> = m
            .content
            .iter()
            .filter(|b| matches!(b, ContentBlock::ToolUse { .. }))
            .collect();
        let tool_results: Vec<&ContentBlock> = m
            .content
            .iter()
            .filter(|b| matches!(b, ContentBlock::ToolResult { .. }))
            .collect();

        if m.role == Role::Assistant && !tool_uses.is_empty() {
            let text = m.joined_text();
            let calls: Vec<serde_json::Value> = tool_uses
                .iter()
                .filter_map(|b| match b {
                    ContentBlock::ToolUse {
                        call_id,
                        tool_name,
                        arguments_json,
                    } => Some(serde_json::json!({
                        "id": call_id,
                        "type": "function",
                        "function": {
                            "name": tool_name,
                            "arguments": arguments_json,
                        },
                    })),
                    _ => None,
                })
                .collect();
            let content = if text.is_empty() {
                serde_json::Value::Null
            } else {
                serde_json::json!(text)
            };
            messages.push(serde_json::json!({
                "role": "assistant",
                "content": content,
                "tool_calls": calls,
            }));
            continue;
        }

        if m.role == Role::Tool && !tool_results.is_empty() {
            // One wire message per tool result (OpenAI format).
            for b in tool_results {
                if let ContentBlock::ToolResult {
                    call_id,
                    content_json,
                    is_error,
                } = b
                {
                    // OpenRouter (and friends) require tool content to be a
                    // STRING; embed valid JSON compactly, keep plain text as-is.
                    let parsed: Option<serde_json::Value> =
                        serde_json::from_str(content_json).ok();
                    let payload = match (is_error, parsed) {
                        (true, Some(v)) => serde_json::json!({ "error": v }).to_string(),
                        (true, None) => serde_json::json!({ "error": content_json }).to_string(),
                        (false, Some(v)) => v.to_string(),
                        (false, None) => content_json.clone(),
                    };
                    let content = serde_json::json!(payload);
                    messages.push(serde_json::json!({
                        "role": "tool",
                        "tool_call_id": call_id,
                        "content": content,
                    }));
                }
            }
            continue;
        }

        // Plain text path (user/system/assistant chat).
        let text = m.joined_text();
        messages.push(serde_json::json!({ "role": wire_role(m.role), "content": text }));
    }
    let mut body = serde_json::json!({
        "model": req.model,
        "messages": messages,
        "stream": true,
    });
    // Tool declarations for the model.
    if !req.tools.is_empty() {
        let tools: Vec<serde_json::Value> = req
            .tools
            .iter()
            .map(|t: &ToolDescriptor| {
                serde_json::json!({
                    "type": "function",
                    "function": {
                        "name": t.name,
                        "description": t.description,
                        "parameters": t.parameters_json,
                    },
                })
            })
            .collect();
        body["tools"] = serde_json::Value::Array(tools);
    }
    let p: &GenerationParams = &req.params;
    if let Some(t) = p.temperature {
        body["temperature"] = serde_json::json!(t);
    }
    if let Some(t) = p.top_p {
        body["top_p"] = serde_json::json!(t);
    }
    if let Some(mt) = p.max_tokens {
        body["max_tokens"] = serde_json::json!(mt);
    }
    if profile.send_stream_options {
        body["stream_options"] = serde_json::json!({ "include_usage": true });
    }
    Ok(body)
}

fn wire_role(r: Role) -> &'static str {
    match r {
        Role::System => "system",
        Role::User => "user",
        Role::Assistant => "assistant",
        Role::Tool => "tool",
    }
}

// ---------------------------------------------------------------------------
// SSE line parsing (extracted from the transport for fixture testing)
// ---------------------------------------------------------------------------

/// Outcome of parsing one SSE `data:` payload.
#[derive(Debug, PartialEq)]
pub enum ParsedEvent {
    TextDelta(String),
    Usage(Usage),
    /// finish_reason from the last choice of the chunk.
    Finish(String),
    Done,
    /// Well-formed JSON but nothing of interest (e.g. empty choices).
    Ignored,
}

/// Accumulates streamed tool-call fragments (id/name/args arrive in pieces).
#[derive(Debug, Default)]
pub struct ToolCallAccumulator {
    calls: std::collections::BTreeMap<u32, PartialToolCall>,
}

#[derive(Debug, Default)]
struct PartialToolCall {
    id: String,
    name: String,
    args: String,
}

impl ToolCallAccumulator {
    pub fn apply(&mut self, delta: &WireToolCallDelta) {
        let entry = self.calls.entry(delta.index).or_default();
        if let Some(id) = &delta.id {
            entry.id = id.clone();
        }
        if let Some(f) = &delta.function {
            if let Some(n) = &f.name {
                entry.name.push_str(n);
            }
            if let Some(a) = &f.arguments {
                entry.args.push_str(a);
            }
        }
    }

    /// Finalized tool calls in index order. Empty names are dropped
    /// (some servers send empty placeholder entries).
    pub fn finish(&self) -> Vec<(String, String, String)> {
        self.calls
            .values()
            .filter(|c| !c.name.is_empty())
            .map(|c| {
                (
                    if c.id.is_empty() {
                        format!("call_{}", c.name)
                    } else {
                        c.id.clone()
                    },
                    c.name.clone(),
                    if c.args.trim().is_empty() {
                        "{}".to_string()
                    } else {
                        c.args.clone()
                    },
                )
            })
            .collect()
    }

    pub fn is_empty(&self) -> bool {
        self.calls.is_empty()
    }
}

/// Parse a single SSE data payload.
pub fn parse_sse_data(
    data: &str,
    usage_acc: &mut Option<Usage>,
    tools_acc: &mut ToolCallAccumulator,
) -> Result<ParsedEvent, CoreError> {
    if data.trim() == "[DONE]" {
        return Ok(ParsedEvent::Done);
    }
    let chunk: WireChunk = serde_json::from_str(data)
        .map_err(|e| CoreError::Provider {
            status: 200,
            message: format!("malformed chunk: {e}"),
        })?;

    if let Some(u) = &chunk.usage {
        let usage = Usage {
            prompt_tokens: u.prompt_tokens.unwrap_or(0),
            completion_tokens: u.completion_tokens.unwrap_or(0),
            total_tokens: u.total_tokens.unwrap_or(0),
        };
        *usage_acc = Some(usage);
    }

    // OpenRouter-style: usage-only chunk with empty choices.
    if chunk.choices.is_empty() {
        return Ok(match usage_acc {
            Some(u) => ParsedEvent::Usage(*u),
            None => ParsedEvent::Ignored,
        });
    }

    let choice = &chunk.choices[0];
    for tc in &choice.delta.tool_calls {
        tools_acc.apply(tc);
    }
    if let Some(reason) = &choice.finish_reason {
        return Ok(ParsedEvent::Finish(reason.clone()));
    }

    if let Some(text) = choice.delta.content.as_deref() {
        if !text.is_empty() {
            return Ok(ParsedEvent::TextDelta(text.to_string()));
        }
    }
    Ok(ParsedEvent::Ignored)
}

/// Classify a raw SSE line. Returns `Some(data)` for `data:` lines, filtering
/// comments (OpenRouter `: OPENROUTER PROCESSING`) and empty lines.
pub fn classify_sse_line(line: &str) -> Option<String> {
    let line = line.trim_end_matches('\r');
    if line.is_empty() || line.starts_with(':') {
        return None;
    }
    line.strip_prefix("data:")
        .map(|d| d.trim().to_string())
}

// ---------------------------------------------------------------------------
// Provider implementation
// ---------------------------------------------------------------------------

pub struct OpenAiCompatibleProvider {
    client: reqwest::Client,
    profile: CompatProfile,
    in_flight: Arc<Mutex<HashMap<RequestId, CancellationToken>>>,
    counter: std::sync::atomic::AtomicU64,
}

impl OpenAiCompatibleProvider {
    pub fn new(profile: CompatProfile) -> Self {
        Self {
            client: reqwest::Client::builder()
                .connect_timeout(Duration::from_secs(15))
                .build()
                .expect("reqwest client with default options must build"),
            profile,
            in_flight: Arc::new(Mutex::new(HashMap::new())),
            counter: std::sync::atomic::AtomicU64::new(0),
        }
    }
}

impl LlmProvider for OpenAiCompatibleProvider {
    fn stream(
        &self,
        req: ProviderRequest,
        sink: Arc<dyn StreamEventSink>,
    ) -> (RequestId, tokio_util::sync::CancellationToken) {
        let id = format!(
            "req-{}",
            self.counter
                .fetch_add(1, std::sync::atomic::Ordering::Relaxed)
        );
        let token = CancellationToken::new();
        let token_for_return = token.clone();
        self.in_flight
            .lock()
            .expect("in_flight lock poisoned")
            .insert(id.clone(), token.clone());

        let client = self.client.clone();
        let profile = self.profile;
        let registry = Arc::clone(&self.in_flight);
        let id_for_task = id.clone();

        tokio::spawn(async move {
            let result = run_stream(client, req, profile, token, Arc::clone(&sink)).await;
            // Deliver outcome; report usage/done only on success.
            match result {
                Ok((usage, completed)) => {
                    if let Some(u) = usage {
                        sink.on_usage(u);
                    }
                    if completed {
                        sink.on_done();
                    } else {
                        sink.on_error(CoreError::Cancelled);
                    }
                }
                Err(e) => sink.on_error(e),
            }
            registry
                .lock()
                .expect("in_flight lock poisoned")
                .remove(&id_for_task);
        });

        (id, token_for_return)
    }

    fn cancel(&self, id: &RequestId) {
        if let Some(t) = self
            .in_flight
            .lock()
            .expect("in_flight lock poisoned")
            .remove(id)
        {
            t.cancel();
        }
    }
}

type StreamOutcome = (Option<Usage>, bool);

async fn run_stream(
    client: reqwest::Client,
    req: ProviderRequest,
    profile: CompatProfile,
    token: CancellationToken,
    sink: Arc<dyn StreamEventSink>,
) -> Result<StreamOutcome, CoreError> {
    let url = format!("{}/chat/completions", req.base_url.trim_end_matches('/'));
    let mut headers = HeaderMap::new();
    headers.insert(CONTENT_TYPE, HeaderValue::from_static("application/json"));
    if !req.api_key.is_empty() {
        let v = if profile.bearer_auth {
            format!("Bearer {}", req.api_key)
        } else {
            req.api_key.clone()
        };
        if let Ok(hv) = HeaderValue::from_str(&v) {
            headers.insert(AUTHORIZATION, hv);
        }
    }

    let body = build_request_body(&req, profile)?;
    let resp_result = tokio::select! {
        r = client.post(&url).headers(headers).json(&body).send() => r,
        _ = token.cancelled() => return Ok((None, false)),
    };
    let resp = resp_result.map_err(|e| CoreError::Network {
        message: e.to_string(),
    })?;

    let status = resp.status();
    if !status.is_success() {
        // Read a bounded error body; provider errors are user-facing.
        let bytes_result = tokio::select! {
            b = resp.bytes() => b,
            _ = token.cancelled() => return Ok((None, false)),
        };
        let bytes = bytes_result.unwrap_or_default();
        let text = String::from_utf8_lossy(&bytes);
        let message = serde_json::from_str::<WireErrorEnvelope>(&text)
            .ok()
            .and_then(|env| match env.error.message {
                serde_json::Value::String(s) => Some(s),
                other => Some(other.to_string()),
            })
            .unwrap_or_else(|| {
                text.chars().take(2048).collect()
            });
        return Err(CoreError::Provider {
            status: status.as_u16(),
            message,
        });
    }

    let mut stream = resp.bytes_stream();
    let mut buf = String::new();
    let mut usage_acc: Option<Usage> = None;
    let mut tools_acc = ToolCallAccumulator::default();
    // Some providers repeat finish_reason/[DONE]; flush exactly once.
    let mut tools_flushed = false;

    let flush_tools = |tools_acc: &mut ToolCallAccumulator, flushed: &mut bool, sink: &Arc<dyn StreamEventSink>| {
        if *flushed {
            return;
        }
        *flushed = true;
        for (call_id, name, args) in tools_acc.finish() {
            sink.on_tool_use(call_id, name, args);
        }
    };

    loop {
        let chunk = tokio::select! {
            c = stream.next() => c,
            _ = token.cancelled() => return Ok((None, false)),
        };
        let Some(chunk) = chunk else {
            break;
        };
        let bytes = chunk.map_err(|e| CoreError::Network {
            message: e.to_string(),
        })?;
        buf.push_str(&String::from_utf8_lossy(&bytes));

        // Process complete lines; keep the tail in the buffer.
        while let Some(pos) = buf.find('\n') {
            let line = buf[..pos].to_string();
            buf.drain(..=pos);
            if let Some(data) = classify_sse_line(&line) {
                match parse_sse_data(&data, &mut usage_acc, &mut tools_acc)? {
                    ParsedEvent::TextDelta(t) => sink.on_text_delta(t),
                    ParsedEvent::Usage(u) => {
                        usage_acc = Some(u);
                        sink.on_usage(u);
                    }
                    ParsedEvent::Finish(reason) => {
                        // Tool calls are complete once the model finishes the turn.
                        if reason == "tool_calls" {
                            flush_tools(&mut tools_acc, &mut tools_flushed, &sink);
                        }
                    }
                    ParsedEvent::Done => {
                        // Some servers send [DONE] without finish_reason —
                        // still flush whatever accumulated.
                        flush_tools(&mut tools_acc, &mut tools_flushed, &sink);
                        return Ok((usage_acc, true));
                    }
                    ParsedEvent::Ignored => {}
                }
            }
        }
    }

    // Stream ended without [DONE]: if we saw any usage, still complete
    // gracefully (some servers close without a DONE marker).
    Ok((usage_acc, true))
}
