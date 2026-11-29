//! Tool calling fixture tests: streamed tool-call deltas, finish_reason,
//! and request-body serialization for the agent loop.

use provider_traits::{ContentBlock, CoreMessage, Role};
use providers::openai_compatible::{
    build_request_body, classify_sse_line, parse_sse_data, CompatProfile, ParsedEvent,
    ToolCallAccumulator,
};
use providers::ProviderRequest;
use serde_json::json;

fn acc() -> ToolCallAccumulator {
    ToolCallAccumulator::default()
}

fn chunk(delta: serde_json::Value, finish: Option<&str>) -> String {
    let mut c = json!({ "choices": [{ "delta": delta }] });
    if let Some(r) = finish {
        c["choices"][0]["finish_reason"] = json!(r);
    }
    format!("data: {c}")
}

fn run(lines: &[String]) -> (ToolCallAccumulator, bool, bool) {
    let mut usage = None;
    let mut tools = acc();
    let mut done = false;
    let mut finished = false;
    for line in lines {
        let data = classify_sse_line(line).expect("data");
        match parse_sse_data(&data, &mut usage, &mut tools).expect("parse") {
            ParsedEvent::Finish(r) if r == "tool_calls" => finished = true,
            ParsedEvent::Done => done = true,
            _ => {}
        }
    }
    (tools, done, finished)
}

#[test]
fn streamed_tool_call_deltas_accumulate() {
    // OpenAI-style: id+name arrive first, arguments stream in pieces.
    let lines = vec![
        chunk(
            json!({"tool_calls": [{"index": 0, "id": "call_1", "function": {"name": "get_device_info", "arguments": ""}}]}),
            None,
        ),
        chunk(
            json!({"tool_calls": [{"index": 0, "function": {"arguments": "{\"brand\":"}}]}),
            None,
        ),
        chunk(
            json!({"tool_calls": [{"index": 0, "function": {"arguments": "\"xiaomi\"}"}}]}),
            None,
        ),
        chunk(json!({}), Some("tool_calls")),
        "data: [DONE]".to_string(),
    ];
    let (tools, done, finished) = run(&lines);
    assert!(finished && done);
    assert_eq!(
        tools.finish(),
        vec![(
            "call_1".to_string(),
            "get_device_info".to_string(),
            r#"{"brand":"xiaomi"}"#.to_string()
        )]
    );
}

#[test]
fn multiple_tool_calls_in_one_turn() {
    let lines = vec![
        chunk(
            json!({"tool_calls": [{"index": 0, "id": "a", "function": {"name": "t1", "arguments": "{}"}}]}),
            None,
        ),
        chunk(
            json!({"tool_calls": [{"index": 1, "id": "b", "function": {"name": "t2", "arguments": "{\"x\":1}"}}]}),
            None,
        ),
        chunk(json!({}), Some("tool_calls")),
    ];
    let (tools, _, _) = run(&lines);
    let out = tools.finish();
    assert_eq!(out.len(), 2);
    assert_eq!(out[0].0, "a");
    assert_eq!(out[1].2, r#"{"x":1}"#);
}

#[test]
fn missing_id_gets_synthetic_call_id() {
    let lines = vec![
        chunk(
            json!({"tool_calls": [{"index": 0, "function": {"name": "t1", "arguments": "{}"}}]}),
            None,
        ),
        chunk(json!({}), Some("tool_calls")),
    ];
    let (tools, _, _) = run(&lines);
    assert_eq!(tools.finish()[0].0, "call_t1");
}

#[test]
fn empty_arguments_become_empty_object() {
    let lines = vec![
        chunk(
            json!({"tool_calls": [{"index": 0, "id": "c", "function": {"name": "noargs"}}]}),
            None,
        ),
        chunk(json!({}), Some("tool_calls")),
    ];
    let (tools, _, _) = run(&lines);
    assert_eq!(tools.finish()[0].2, "{}");
}

#[test]
fn usage_only_chunk_between_tool_deltas_is_fine() {
    // OpenRouter sends usage-only chunks with empty choices.
    let lines = vec![
        chunk(
            json!({"tool_calls": [{"index": 0, "id": "a", "function": {"name": "t1", "arguments": "{}"}}]}),
            None,
        ),
        format!(
            "data: {}",
            json!({"choices": [], "usage": {"prompt_tokens": 5, "completion_tokens": 1, "total_tokens": 6}})
        ),
        chunk(json!({}), Some("tool_calls")),
    ];
    let (tools, _, _) = run(&lines);
    assert_eq!(tools.finish().len(), 1);
}

#[test]
fn request_body_serializes_tools_and_tool_messages() {
    let req = ProviderRequest {
        base_url: "https://example.com/v1".into(),
        api_key: "k".into(),
        model: "m".into(),
        params: Default::default(),
        system_prompt: None,
        messages: vec![
            CoreMessage::user_text("what device is this?"),
            CoreMessage {
                role: Role::Assistant,
                content: vec![ContentBlock::ToolUse {
                    call_id: "c1".into(),
                    tool_name: "get_device_info".into(),
                    arguments_json: "{}".into(),
                }],
            },
            CoreMessage {
                role: Role::Tool,
                content: vec![ContentBlock::ToolResult {
                    call_id: "c1".into(),
                    content_json: r#"{"brand":"xiaomi"}"#.into(),
                    is_error: false,
                }],
            },
        ],
        tools: vec![provider_traits::ToolDescriptor {
            name: "get_device_info".into(),
            description: "Returns device info".into(),
            parameters_json: json!({"type": "object", "properties": {}}),
        }],
    };
    let body = build_request_body(&req, CompatProfile::LENIENT).unwrap();
    let msgs = body["messages"].as_array().unwrap();
    assert_eq!(msgs.len(), 3);
    assert_eq!(msgs[1]["tool_calls"][0]["id"], "c1");
    assert_eq!(
        msgs[1]["tool_calls"][0]["function"]["name"],
        "get_device_info"
    );
    assert!(msgs[1]["content"].is_null());
    assert_eq!(msgs[2]["role"], "tool");
    assert_eq!(msgs[2]["tool_call_id"], "c1");
    assert_eq!(msgs[2]["content"], json!(r#"{"brand":"xiaomi"}"#));

    let tools = body["tools"].as_array().unwrap();
    assert_eq!(tools.len(), 1);
    assert_eq!(tools[0]["type"], "function");
    assert_eq!(tools[0]["function"]["name"], "get_device_info");
    assert_eq!(tools[0]["function"]["parameters"]["type"], "object");
}

#[test]
fn error_tool_result_is_wrapped() {
    let req = ProviderRequest {
        base_url: "https://example.com/v1".into(),
        api_key: "k".into(),
        model: "m".into(),
        params: Default::default(),
        system_prompt: None,
        messages: vec![CoreMessage {
            role: Role::Tool,
            content: vec![ContentBlock::ToolResult {
                call_id: "c1".into(),
                content_json: "boom".into(),
                is_error: true,
            }],
        }],
        tools: vec![],
    };
    let body = build_request_body(&req, CompatProfile::LENIENT).unwrap();
    assert_eq!(
        body["messages"][0]["content"],
        json!(json!({"error": "boom"}).to_string())
    );
}
