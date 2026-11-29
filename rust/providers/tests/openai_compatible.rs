//! Compatibility tests for the OpenAI-compatible adapter.
//!
//! Fixtures encode real wire behavior of OpenAI, OpenRouter and minimal
//! (llama.cpp-style) servers. Any future adapter change must keep these
//! green; new server quirks get new fixtures, not silent assumptions.

use provider_traits::{CoreError, Usage};
use providers::openai_compatible::{
    classify_sse_line, parse_sse_data, ParsedEvent, ToolCallAccumulator,
};

fn usage(p: u64, c: u64, t: u64) -> Usage {
    Usage {
        prompt_tokens: p,
        completion_tokens: c,
        total_tokens: t,
    }
}

#[test]
fn openai_stream_options_usage_chunk() {
    // OpenAI final chunk (include_usage=true): empty choices + usage, then DONE.
    let mut acc = None;
    let mut tools_acc = ToolCallAccumulator::default();
    let mut events = vec![];
    for line in [
        "data: {\"choices\":[{\"delta\":{\"content\":\"Hel\"}}]}",
        "data: {\"choices\":[{\"delta\":{\"content\":\"lo\"}}]}",
        "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":2,\"total_tokens\":12}}",
        "data: [DONE]",
    ] {
        let data = classify_sse_line(line).expect("data line");
        events.push(parse_sse_data(&data, &mut acc, &mut tools_acc).expect("parse"));
    }
    assert_eq!(
        events,
        vec![
            ParsedEvent::TextDelta("Hel".into()),
            ParsedEvent::TextDelta("lo".into()),
            ParsedEvent::Usage(usage(10, 2, 12)),
            ParsedEvent::Done,
        ]
    );
}

#[test]
fn openrouter_empty_choices_with_usage_midstream() {
    // OpenRouter can send usage in a chunk with empty choices BEFORE content
    // deltas; empty choices without usage must be Ignored.
    let mut acc = None;
    let mut tools_acc = ToolCallAccumulator::default();
    let mut events = vec![];
    for line in [
        "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":5,\"completion_tokens\":1,\"total_tokens\":6}}",
        "data: {\"choices\":[{\"delta\":{\"content\":\"x\"}}]}",
    ] {
        let data = classify_sse_line(line).expect("data line");
        events.push(parse_sse_data(&data, &mut acc, &mut tools_acc).expect("parse"));
    }
    assert_eq!(
        events,
        vec![
            ParsedEvent::Usage(usage(5, 1, 6)),
            ParsedEvent::TextDelta("x".into()),
        ]
    );
}

#[test]
fn llama_cpp_no_usage_at_all() {
    // Minimal servers: no usage field anywhere; stream ends without [DONE].
    let mut acc = None;
    let mut tools_acc = ToolCallAccumulator::default();
    for line in [
        "data: {\"choices\":[{\"delta\":{\"content\":\"a\"}}]}",
        "data: {\"choices\":[{\"delta\":{\"content\":null}}]}",
        "data: {\"choices\":[{\"delta\":{}}]}",
    ] {
        let data = classify_sse_line(line).expect("data line");
        let ev = parse_sse_data(&data, &mut acc, &mut tools_acc).expect("parse");
        assert_ne!(ev, ParsedEvent::Done);
    }
    assert_eq!(acc, None);
}

#[test]
fn openrouter_comments_and_empty_lines_filtered() {
    assert_eq!(classify_sse_line(": OPENROUTER PROCESSING"), None);
    assert_eq!(classify_sse_line(""), None);
    assert_eq!(classify_sse_line("data: [DONE]"), Some("[DONE]".into()));
}

#[test]
fn malformed_json_is_provider_error_not_panic() {
    let mut acc = None;
    let mut tools_acc = ToolCallAccumulator::default();
    let err = parse_sse_data("data: {not json", &mut acc, &mut tools_acc).unwrap_err();
    assert!(matches!(err, CoreError::Provider { status: 200, .. }));
}

#[test]
fn null_content_and_empty_deltas_ignored() {
    let mut acc = None;
    let mut tools_acc = ToolCallAccumulator::default();
    for line in [
        "data: {\"choices\":[{\"delta\":{\"content\":null}}]}",
        "data: {\"choices\":[{\"delta\":{\"content\":\"\"}}]}",
        "data: {\"choices\":[{\"delta\":{\"role\":\"assistant\"}}]}",
    ] {
        let data = classify_sse_line(line).expect("data line");
        assert_eq!(
            parse_sse_data(&data, &mut acc, &mut tools_acc).expect("parse"),
            ParsedEvent::Ignored
        );
    }
}

#[test]
fn openai_request_body_shape() {
    use provider_traits::{GenerationParams, Role};
    use providers::openai_compatible::CompatProfile;
    use providers::ProviderRequest;

    let req = ProviderRequest {
        base_url: "https://api.openai.com/v1/".into(),
        api_key: "sk-test".into(),
        model: "gpt-4o-mini".into(),
        params: GenerationParams {
            temperature: Some(0.5),
            max_tokens: Some(128),
            top_p: None,
        },
        system_prompt: Some("be brief".into()),
        tools: vec![],
        messages: vec![provider_traits::CoreMessage {
            role: Role::User,
            content: vec![provider_traits::ContentBlock::text("hi")],
        }],
    };
    let body =
        providers::openai_compatible::build_request_body(&req, CompatProfile::OPENAI).unwrap();
    assert_eq!(body["stream"], serde_json::json!(true));
    assert_eq!(body["model"], "gpt-4o-mini");
    assert_eq!(body["max_tokens"], 128);
    // System prompt is injected first, then history.
    let msgs = body["messages"].as_array().unwrap();
    assert_eq!(msgs[0]["role"], "system");
    assert_eq!(msgs[1]["role"], "user");
    // OPENAI profile includes stream_options; LENIENT must not.
    assert!(body["stream_options"].is_object());
    let lenient =
        providers::openai_compatible::build_request_body(&req, CompatProfile::LENIENT).unwrap();
    assert!(lenient["stream_options"].is_null());
}
