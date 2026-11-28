# AgentDroid

Open-source agentic client for Android. The user brings their own LLM API key — all inference runs on the user's API, the app itself is just a client / orchestrator.

## Concept

- **BYOK (Bring Your Own Key)**: OpenAI / Anthropic / Gemini / OpenRouter / on-device models.
- **Permissions-based automation**: the user grants Accessibility, Storage, Notifications, etc. — the agent acts within those permissions.
- **No backend**: no servers, no accounts, no data collection.

## Architecture (planned)

```
[UI: chat + action feed]
        |
[Agent Loop: plan -> tool call -> observe -> next step]
        |
[Tool Layer]:
  - AccessibilityService (taps, swipes, screen reading)
  - Intents (open app, share, send)
  - Storage / Contacts / Notifications (opt-in)
  - HTTP tools (fetch, parsing)
        |
[LLM Provider adapter] (OpenAI-compatible, Anthropic, Gemini, local)
```

## Roadmap

- [ ] Project skeleton (Kotlin + Compose)
- [ ] LLM provider adapter (OpenAI-compatible first)
- [ ] Agent loop + tool interface
- [ ] AccessibilityService screen-to-XML representation
- [ ] Confirmation mode for dangerous actions
- [ ] First milestone: 3-5 tasks automated in one target app

## Safety

Agent has high privileges (Accessibility can read screen and interact with UI).
Dangerous actions (payments, messages, deletions) require explicit user confirmation.

## License

TBD (MIT / Apache-2.0)
