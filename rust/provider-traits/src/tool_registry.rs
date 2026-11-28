//! Tool Registry: descriptors for tools the model may call.
//!
//! Descriptors come from the platform side (Kotlin); the registry only
//! validates and stores them. Execution never happens here — the platform
//! resolves tool calls (see agentdroid-ffi driver).

use serde_json::Value;

#[derive(Debug, Clone, PartialEq)]
pub struct ToolDescriptor {
    pub name: String,
    pub description: String,
    /// JSON Schema object describing parameters (passed through to providers).
    pub parameters_json: Value,
}

#[derive(Debug, thiserror::Error, Clone, PartialEq)]
pub enum RegistryError {
    #[error("tool name is empty")]
    EmptyName,
    #[error("duplicate tool name: {0}")]
    Duplicate(String),
    #[error("tool '{0}': parameters_json is not a JSON object")]
    InvalidSchema(String),
}

/// Validates and stores tool descriptors exposed to the model.
#[derive(Debug, Clone, Default)]
pub struct ToolRegistry {
    tools: Vec<ToolDescriptor>,
}

impl ToolRegistry {
    pub fn new() -> Self {
        Self::default()
    }

    /// Validates descriptors and returns an error on the first invalid one.
    pub fn new_validated(descriptors: &[ToolDescriptor]) -> Result<Self, RegistryError> {
        let mut seen = std::collections::HashSet::new();
        for d in descriptors {
            if d.name.trim().is_empty() {
                return Err(RegistryError::EmptyName);
            }
            if !seen.insert(d.name.clone()) {
                return Err(RegistryError::Duplicate(d.name.clone()));
            }
            if !d.parameters_json.is_object() {
                return Err(RegistryError::InvalidSchema(d.name.clone()));
            }
        }
        Ok(Self {
            tools: descriptors.to_vec(),
        })
    }

    pub fn is_empty(&self) -> bool {
        self.tools.is_empty()
    }

    pub fn descriptors(&self) -> &[ToolDescriptor] {
        &self.tools
    }

    pub fn get(&self, name: &str) -> Option<&ToolDescriptor> {
        self.tools.iter().find(|t| t.name == name)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn desc(name: &str) -> ToolDescriptor {
        ToolDescriptor {
            name: name.to_string(),
            description: format!("the {name} tool"),
            parameters_json: json!({"type": "object", "properties": {}}),
        }
    }

    #[test]
    fn accepts_valid_descriptors() {
        let reg = ToolRegistry::new_validated(&[desc("a"), desc("b")]).unwrap();
        assert_eq!(reg.descriptors().len(), 2);
        assert!(reg.get("b").is_some());
        assert!(reg.get("c").is_none());
    }

    #[test]
    fn rejects_empty_name() {
        assert_eq!(
            ToolRegistry::new_validated(&[desc("")]).unwrap_err(),
            RegistryError::EmptyName
        );
    }

    #[test]
    fn rejects_duplicates() {
        assert_eq!(
            ToolRegistry::new_validated(&[desc("a"), desc("a")]).unwrap_err(),
            RegistryError::Duplicate("a".into())
        );
    }

    #[test]
    fn rejects_non_object_schema() {
        let bad = ToolDescriptor {
            name: "x".into(),
            description: "d".into(),
            parameters_json: json!([1, 2]),
        };
        assert_eq!(
            ToolRegistry::new_validated(&[bad]).unwrap_err(),
            RegistryError::InvalidSchema("x".into())
        );
    }

    #[test]
    fn empty_registry_is_allowed() {
        let reg = ToolRegistry::new_validated(&[]).unwrap();
        assert!(reg.is_empty());
    }
}
