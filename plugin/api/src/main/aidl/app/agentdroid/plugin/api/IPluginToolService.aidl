package app.agentdroid.plugin.api;

/**
 * v1 execution contract. The host binds with an explicit package and calls
 * [execute] once per tool call; the plugin must not spawn UI or return before
 * the result is ready.
 */
interface IPluginToolService {
    /** Returns the JSON envelope {"result": "<string>", "is_error": <bool>}. */
    String execute(String callId, String toolName, String argumentsJson);
}
