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
    ContentBlock, CoreError, GenerationParams, RequestId, Role, Usage,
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
}

#[derive(serde::Deserialize, Default)]
struct WireDelta {
    #[serde(default)]
    content: Option<String>,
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
        // M1 chat: text content only. Tool/image blocks must not silently
        // vanish — they are rejected at the boundary for now (M2 wires them).
        for b in &m.content {
            if !matches!(b, ContentBlock::Text { .. }) {
                return Err(CoreError::Internal {
                    message: "non-text content blocks are not supported before M2".into(),
                });
            }
        }
        let text = m.joined_text();
        messages.push(serde_json::json!({ "role": wire_role(m.role), "content": text }));
    }
    let mut body = serde_json::json!({
        "model": req.model,
        "messages": messages,
        "stream": true,
    });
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
    Done,
    /// Well-formed JSON but nothing of interest (e.g. empty choices).
    Ignored,
}

/// Parse a single SSE data payload. `have_usage` tracks whether usage fields
/// were seen before, so the cumulative usage event fires once.
pub fn parse_sse_data(data: &str, usage_acc: &mut Option<Usage>) -> Result<ParsedEvent, CoreError> {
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

    if let Some(text) = chunk.choices[0].delta.content.as_deref() {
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
                match parse_sse_data(&data, &mut usage_acc)? {
                    ParsedEvent::TextDelta(t) => sink.on_text_delta(t),
                    ParsedEvent::Usage(u) => {
                        usage_acc = Some(u);
                        sink.on_usage(u);
                    }
                    ParsedEvent::Done => return Ok((usage_acc, true)),
                    ParsedEvent::Ignored => {}
                }
            }
        }
    }

    // Stream ended without [DONE]: if we saw any usage, still complete
    // gracefully (some servers close without a DONE marker).
    Ok((usage_acc, true))
}
