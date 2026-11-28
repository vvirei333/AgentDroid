//! agent-core: platform-independent agent logic.
//!
//! In M1 this is the context composer (system prompt + history assembly with
//! a message budget). The full agent loop arrives in M2 and lives here too —
//! this crate must stay free of Android dependencies so it can be tested on
//! desktop with mock tools.
use provider_traits::{CoreMessage, Role};

pub use provider_traits::{RegistryError, ToolDescriptor, ToolRegistry};
/// Assembles the request message list from a system prompt and session history.
#[derive(Debug, Clone)]
pub struct ContextComposer {
    /// Maximum number of history messages sent before the newest user turn.
    /// `None` = unlimited. This is a crude M1 budget; token-based budgeting
    /// arrives in M2 (tracked in TECH_DEBT.md).
    pub max_history: Option<usize>,
}
impl ContextComposer {
    pub fn new() -> Self {
        Self { max_history: None }
    }
    pub fn with_max_history(n: usize) -> Self {
        Self {
            max_history: Some(n),
        }
    }
    /// Build the outgoing message list: system prompt first (if present),
    /// then trimmed history, then the newest message last.
    pub fn compose(
        &self,
        system_prompt: Option<&str>,
        history: &[CoreMessage],
        current: CoreMessage,
    ) -> Vec<CoreMessage> {
        let mut out = Vec::with_capacity(history.len() + 2);
        if let Some(sp) = system_prompt {
            if !sp.trim().is_empty() {
                out.push(CoreMessage {
                    role: Role::System,
                    content: vec![provider_traits::ContentBlock::text(sp)],
                });
            }
        }
        let hist: Vec<CoreMessage> = history.iter().cloned().collect();
        if let Some(max) = self.max_history {
            // Keep the newest `max` messages. Never split: if we trim, we trim
            // whole messages.
            let skip = hist.len().saturating_sub(max);
            out.extend(hist.into_iter().skip(skip));
        } else {
            out.extend(hist);
        }
        out.push(current);
        out
    }
}
impl Default for ContextComposer {
    fn default() -> Self {
        Self::new()
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    use provider_traits::ContentBlock;
    fn msg(role: Role, text: &str) -> CoreMessage {
        CoreMessage {
            role,
            content: vec![ContentBlock::text(text)],
        }
    }
    #[test]
    fn system_prompt_goes_first() {
        let c = ContextComposer::new();
        let out = c.compose(
            Some("You are helpful."),
            &[msg(Role::User, "hi")],
            msg(Role::User, "again"),
        );
        assert_eq!(out.len(), 3);
        assert_eq!(out[0].role, Role::System);
        assert_eq!(out[0].joined_text(), "You are helpful.");
        assert_eq!(out[1].joined_text(), "hi");
        assert_eq!(out[2].joined_text(), "again");
    }
    #[test]
    fn empty_system_prompt_is_dropped() {
        let c = ContextComposer::new();
        let out = c.compose(Some("   "), &[], msg(Role::User, "hi"));
        assert_eq!(out.len(), 1);
        assert_eq!(out[0].role, Role::User);
    }
    #[test]
    fn trims_oldest_history_first() {
        let c = ContextComposer::with_max_history(2);
        let history = vec![
            msg(Role::User, "m1"),
            msg(Role::Assistant, "m2"),
            msg(Role::User, "m3"),
        ];
        let out = c.compose(None, &history, msg(Role::User, "m4"));
        let texts: Vec<_> = out.iter().map(|m| m.joined_text()).collect();
        assert_eq!(texts, vec!["m2", "m3", "m4"]);
    }
    #[test]
    fn keeps_everything_under_budget() {
        let c = ContextComposer::with_max_history(10);
        let history = vec![msg(Role::User, "a"), msg(Role::Assistant, "b")];
        let out = c.compose(None, &history, msg(Role::User, "c"));
        assert_eq!(out.len(), 3);
    }
}
