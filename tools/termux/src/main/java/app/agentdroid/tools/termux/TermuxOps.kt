package app.agentdroid.tools.termux

import org.json.JSONObject

/**
 * Strict allowlist of operations Termux may run on behalf of the agent.
 *
 * SECURITY MODEL (M6):
 * - Only the operations listed here can ever be executed. There is no
 *   free-form shell execution and no "run arbitrary command" tool.
 * - Commands are sent to Termux via RUN_COMMAND as an exec-style argv ARRAY
 *   (RUN_COMMAND_ARGUMENTS). Termux executes it without a shell, so model
 *   arguments can never be interpreted as shell syntax.
 * - Every argument value is validated against per-op rules below BEFORE the
 *   intent is built. Validation failures return structured errors.
 * - Binary paths are fixed constants derived from the op, never from input.
 */
object TermuxOps {

    const val TERMUX_PACKAGE = "com.termux"
    const val TERMUX_PREFIX = "/data/data/com.termux/files/usr/bin"
    const val RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND"
    const val EXTRA_PATH = "com.termux.RUN_COMMAND_PATH"
    const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"

    /** Fixed wrapper deployed to the granted SAF directory (see TermuxRunTool). */
    const val WRAPPER_FILE_NAME = "agentdroid_termux_wrapper.sh"

    data class Op(
        val name: String,
        val binary: String, // absolute termux path, constant
        val argRules: List<ArgRule>,
        val maxArgs: Int,
        val description: String,
    )

    /**
     * Validation rule for one argument position.
     * `pattern` is a full-match whitelist; anything else is rejected.
     */
    data class ArgRule(val name: String, val pattern: Regex, val required: Boolean, val maxLen: Int)

    /** Allowed operations. Keep this list SHORT and reviewed. */
    val OPS: Map<String, Op> = listOf(
        Op(
            name = "uname",
            binary = "$TERMUX_PREFIX/uname",
            argRules = emptyList(),
            maxArgs = 0,
            description = "Prints Termux/Android system information (uname -a style).",
        ),
        Op(
            name = "whoami",
            binary = "$TERMUX_PREFIX/whoami",
            argRules = emptyList(),
            maxArgs = 0,
            description = "Prints the Termux user name.",
        ),
        Op(
            name = "df",
            binary = "$TERMUX_PREFIX/df",
            argRules = emptyList(),
            maxArgs = 0,
            description = "Prints Termux filesystem usage summary (df -h).",
        ),
        Op(
            name = "echo",
            binary = "$TERMUX_PREFIX/echo",
            argRules = listOf(ArgRule("text", Regex("""[A-Za-z0-9 .,!?:;()\-_+=@#%\[\]]*"""), required = true, maxLen = 1000)),
            maxArgs = 1,
            description = "Echoes the given 'text' argument back (max 1000 chars).",
        ),
        Op(
            name = "ls",
            binary = "$TERMUX_PREFIX/ls",
            argRules = listOf(ArgRule("path", Regex("""/[A-Za-z0-9._/\-]+"""), required = false, maxLen = 300)),
            maxArgs = 1,
            description = "Lists a directory inside the Termux environment " +
                "(absolute path; \".\" and \"..\" segments are rejected).",
        ),
    ).associateBy { it.name }

    /** Result of validating a structured tool call. */
    sealed interface Validation {
        /** Fully validated argv: [binary, args...] — ready for RUN_COMMAND. */
        data class Ok(val op: Op, val argv: List<String>) : Validation
        data class Rejected(val reason: String) : Validation
    }

    /**
     * Validates the structured arguments JSON against the allowlist and
     * builds the argv array. No shell metacharacter handling is needed:
     * arguments are never interpreted by a shell, but value patterns still
     * restrict what can be passed (defense in depth).
     */
    fun validate(argumentsJson: String): Validation {
        val args = runCatching { JSONObject(argumentsJson) }.getOrNull()
            ?: return Validation.Rejected("invalid JSON arguments")
        val op = args.optString("op").takeIf { it.isNotBlank() }
            ?: return Validation.Rejected("missing required argument 'op'")
        val known = OPS[op] ?: return Validation.Rejected("op '$op' is not in the allowlist")

        val argValues = args.optJSONArray("args")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        if (argValues.size > known.maxArgs) {
            return Validation.Rejected("op '$op' accepts at most ${known.maxArgs} argument(s)")
        }
        val argv = mutableListOf(known.binary)
        known.argRules.forEachIndexed { index, rule ->
            val value = argValues.getOrNull(index)
            if (value.isNullOrEmpty()) {
                if (rule.required) return Validation.Rejected("missing required argument '${rule.name}'")
                return@forEachIndexed
            }
            if (value.length > rule.maxLen) {
                return Validation.Rejected("argument '${rule.name}' exceeds ${rule.maxLen} chars")
            }
            if (!rule.pattern.matches(value)) {
                return Validation.Rejected("argument '${rule.name}' contains characters outside the allowed set")
            }
            // A path pattern of [A-Za-z0-9._/-] still admits ".." and "//",
            // so paths get an explicit traversal check (TECH_DEBT #26).
            if (op == "ls" && !isSafePath(value)) {
                return Validation.Rejected("argument 'path' must be a plain absolute path: no '..', '.' or '//' segments")
            }
            argv.add(value)
        }
        // Reject any extra unnamed args beyond declared rules.
        if (argValues.size > known.argRules.size) {
            return Validation.Rejected("unexpected extra arguments for op '$op'")
        }
        return Validation.Ok(known, argv)
    }

    /** Absolute, normalized path with no "." / ".." / empty segments. */
    fun isSafePath(path: String): Boolean {
        if (!path.startsWith("/")) return false
        if (path.contains("//")) return false
        if (path.length > 1 && path.endsWith("/")) return false
        return path.split('/').drop(1).all { it.isNotEmpty() && it != "." && it != ".." }
    }

    /**
     * The fixed wrapper script. Contains NO model data: it receives the
     * argv positionally and forwards it with "$@" (no shell re-parsing).
     * Writes stdout/stderr/exit-code next to itself for the app to read.
     */
    // Built from a list to avoid Kotlin string-template collisions with
    // shell "$" variables.
    val WRAPPER_SCRIPT: String = listOf(
        "#!/data/data/com.termux/files/usr/bin/sh",
        "# AgentDroid termux runner — fixed template, data flows via argv.",
        "D=\$(dirname \"\$0\")",
        "OUT=\"\$D/termux_out.txt\"",
        "ERR=\"\$D/termux_err.txt\"",
        "CODE=\"\$D/termux_code.txt\"",
        "\"\$@\" > \"\$OUT\" 2> \"\$ERR\"",
        "echo \$? > \"\$CODE\"",
    ).joinToString("\n")
}
