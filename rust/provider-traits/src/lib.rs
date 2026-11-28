//! Core types shared by the agent runtime and provider adapters.
//!
//! This crate defines the single canonical message format ("CoreMessage").
//! Provider adapters translate between this format and their wire format in
//! both directions. The core must never know a provider wire format.

pub mod tool_registry;
pub use tool_registry::{RegistryError, ToolDescriptor, ToolRegistry};

use serde::{Deserialize, Serialize};
use thiserror::Error;

/// Message role in the canonical format.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Role {
    System,
    User,
    Assistant,
    Tool,
}

/// A single block of message content.
///
/// Extensibility: new variants are added here; UniFFI exposes them as a
/// sealed Kotlin class, extended by adding variants (breaking change is
/// acceptable pre-1.0, documented in ADR-0002).
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum ContentBlock {
    Text {
        text: String,
    },
    /// The model requests a tool execution. (Defined now, used from M2.)
    ToolUse {
        call_id: String,
        tool_name: String,
        arguments_json: String,
    },
    /// The result of a tool execution. (Defined now, used from M2.)
    ToolResult {
        call_id: String,
        content_json: String,
        is_error: bool,
    },
    /// Binary/inline image reference. (Defined now, not used in M1.)
    Image {
        media_type: String,
        /// Base64-encoded payload or a platform URI; adapters decide encoding.
        data_ref: String,
    },
    /// Provider/task metadata attached to a message. (Defined now, not used in M1.)
    Metadata {
        key: String,
        value_json: String,
    },
    /// Terminal error attached to a message. (Defined now, not used in M1.)
    Error {
        code: String,
        message: String,
    },
}

impl ContentBlock {
    pub fn text(s: impl Into<String>) -> Self {
        ContentBlock::Text { text: s.into() }
    }
}

/// Canonical message.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CoreMessage {
    pub role: Role,
    pub content: Vec<ContentBlock>,
}

impl CoreMessage {
    pub fn user_text(s: impl Into<String>) -> Self {
        CoreMessage {
            role: Role::User,
            content: vec![ContentBlock::text(s)],
        }
    }

    pub fn assistant_text(s: impl Into<String>) -> Self {
        CoreMessage {
            role: Role::Assistant,
            content: vec![ContentBlock::text(s)],
        }
    }

    /// Plain-text projection of all Text blocks (used by M1 chat transport).
    pub fn joined_text(&self) -> String {
        self.content
            .iter()
            .filter_map(|b| match b {
                ContentBlock::Text { text } => Some(text.as_str()),
                _ => None,
            })
            .collect::<Vec<_>>()
            .join("\n")
    }
}

/// Token usage reported by a provider.
#[derive(Debug, Clone, Copy, Default, Serialize, Deserialize, PartialEq)]
pub struct Usage {
    pub prompt_tokens: u64,
    pub completion_tokens: u64,
    pub total_tokens: u64,
}

/// Generation parameters.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GenerationParams {
    pub temperature: Option<f64>,
    pub max_tokens: Option<u64>,
    pub top_p: Option<f64>,
}

impl Default for GenerationParams {
    fn default() -> Self {
        Self {
            temperature: Some(0.7),
            max_tokens: None,
            top_p: None,
        }
    }
}

/// Errors crossing the FFI boundary. Typed — never panics across UniFFI.
#[derive(Debug, Error, Clone, PartialEq)]
pub enum CoreError {
    /// Network/transport failure.
    #[error("network error: {message}")]
    Network { message: String },
    /// Provider returned a non-2xx or malformed response.
    #[error("provider error (status {status}): {message}")]
    Provider { status: u16, message: String },
    /// The request was cancelled by the user.
    #[error("cancelled")]
    Cancelled,
    /// Invalid configuration (bad URL, empty model, missing key).
    #[error("config error: {message}")]
    Config { message: String },
    /// Internal invariant violation. Treated as a bug.
    #[error("internal error: {message}")]
    Internal { message: String },
}

/// Identifier of an in-flight streaming request (used for cancellation).
pub type RequestId = String;
