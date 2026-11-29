package app.agentdroid.ui.i18n

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/** Supported UI languages. Adding one = one more object below + a Lang entry. */
enum class Lang(val code: String, val nativeName: String, val strings: Strings) {
    EN("en", "English", En),
    RU("ru", "Русский", Ru),

    ;

    companion object {
        fun from(code: String?): Lang? = entries.firstOrNull { it.code == code }
    }
}

/**
 * The whole user-facing UI vocabulary in one typed table.
 *
 * Why not strings.xml + locale qualifiers: the app keeps its UI language
 * independent of the system locale (a phone set to English should still be
 * able to run the agent in Russian), and switching must not recreate the
 * Activity in the middle of a streaming reply. Model-facing strings (tool
 * descriptions, JSON errors) deliberately stay English.
 */
interface Strings {
    // Tabs
    val tabChat: String
    val tabActivity: String
    val tabSettings: String

    // Chat
    val sessions: String
    val share: String
    val newChat: String
    val shareChat: String
    val message: String
    val configureFirst: String
    val send: String
    val stop: String
    val copied: String
    val retry: String
    fun tokens(n: Long): String
    val welcomeTitle: String
    val welcomeBody: String
    val openSettings: String
    val tryAsking: String
    val example1: String
    val example2: String
    val example3: String

    // Chat failures
    val errorTitle: String
    fun errorBody(code: String, detail: String): String
    val details: String
    val hideDetails: String

    // Sessions sheet
    val sessionsEmpty: String
    val rename: String
    val delete: String
    val deleteTitle: String
    fun deleteBody(title: String): String
    val save: String
    val cancel: String
    val current: String

    // Permission dialog
    val permissionRequired: String
    fun permissionDirBody(tool: String, reason: String): String
    fun permissionRunBody(tool: String, reason: String): String

    /** Localizes canonical decision reasons coming from PermissionManager. */
    fun confirmationReason(raw: String): String

    fun permissionOpenUrl(url: String): String
    fun permissionOpenApp(app: String): String
    fun permissionSetAlarm(time: String): String
    fun permissionTap(label: String): String
    fun permissionType(field: String): String
    fun permissionScroll(direction: String): String
    fun permissionDeleteFile(name: String): String
    fun permissionRenameFile(from: String, to: String): String
    fun permissionCopyFile(from: String, to: String): String
    fun permissionMoveFile(from: String, to: String): String
    fun permissionClipboardWrite(text: String): String
    fun permissionClipboardRead(): String
    val grant: String
    val deny: String
    val allow: String
    val always: String

    // Settings
    val provider: String
    val providerBody: String
    val baseUrlLabel: String
    val modelLabel: String
    val modelSuggestions: String
    val temperature: String
    fun temperatureValue(v: Double): String
    val apiKey: String
    val apiKeyBody: String
    val replaceKey: String
    val newKey: String
    val systemPrompt: String
    val optional: String
    val testConnection: String
    val testing: String
    val testOk: String
    fun testFail(detail: String): String
    val language: String
    val languageBody: String
    val appearance: String
    val appearanceBody: String
    val themeSystem: String
    val themeLight: String
    val themeDark: String
    val materialYou: String
    val materialYouBody: String
    val saved: String
    val keyDeleted: String
    val deleteKey: String

    // Trust / autonomous mode
    val autonomousMode: String
    val autonomousBody: String
    val trustPresets: String
    val customMix: String
    val toolGrants: String
    val change: String
    val targetGrants: String
    val targetGrantsBody: String
    fun targetToolName(tool: String): String
    val grantedDirs: String
    val noneGranted: String
    val fsHint: String
    val revoke: String
    val capabilities: String
    val downloads: String
    val downloadsDesc: String
    val termux: String
    val termuxDesc: String
    val accessibility: String
    val accessibilityDesc: String
    val accessibilityActions: String
    val accessibilityActionsDesc: String
    val openAccessibilitySettings: String
    val accessibilityServiceOn: String
    val accessibilityServiceOff: String
    /** Shown under a tool whose platform capability switch is off. */
    val capabilityOff: String
    fun capabilityOffDetail(tool: String): String

    // Plugins (M14)
    val plugins: String
    val pluginsBody: String
    val pluginsEmpty: String
    val pluginEnable: String
    val pluginDisable: String
    val pluginSigner: String
    val pluginSignerChanged: String
    val pluginUpdateTrust: String
    fun pluginToolCount(count: Int): String
    val pluginConfirmTitle: String
    fun pluginConfirmBody(name: String, fingerprint: String): String

    /** Friendly names for tool chips in chat; unknown tools fall back to raw. */
    val toolLabels: Map<String, String>
    val stoppedByUser: String
    val exampleScreen: String
    val scrollToBottom: String
    val revokeAll: String
    val revokeAllTitle: String
    val revokeAllBody1: String
    val revokeAllBody2: String
    val revokeAllBody3: String
    val apply: String
    val grantedAsk: String
    val grantedDenied: String
    val grantedSession: String
    val grantedPersistent: String
    fun presetTitle(name: String): String

    /** Localized preset label for [app.agentdroid.permission.Preset] names. */
    fun presetLabel(key: String): String

    /** Localized one-line description of a preset. */
    fun presetDesc(key: String): String
    val presetSensitiveNote: String

    // Activity / audit
    val auditTitle: String
    val auditBody: String
    val auditEmpty: String
    val actRan: String
    val actDenied: String
    val actAsked: String
    val actGrant: String
    val detailAllowed: String
    val detailDenied: String
    val detailWaiting: String
    val detailGranted: String
    fun detailGrantedFor(target: String): String
    val detailConfirmed: String
    val detailAllowedPersistent: String
    val detailAllowedSession: String
}

object En : Strings {
    override val tabChat = "Chat"
    override val tabActivity = "Activity"
    override val tabSettings = "Settings"

    override val sessions = "Sessions"
    override val share = "Share"
    override val newChat = "New chat"
    override val shareChat = "Share chat"
    override val message = "Message"
    override val configureFirst = "Configure a provider first"
    override val send = "Send"
    override val stop = "Stop generation"
    override val copied = "Copied"
    override val retry = "Retry"
    override fun tokens(n: Long) = "$n tokens"
    override val welcomeTitle = "Welcome to AgentDroid"
    override val welcomeBody =
        "Connect any OpenAI-compatible provider (base URL, model, API key) to start " +
            "chatting, then grant the agent capabilities in Settings → Autonomous Mode " +
            "at your own pace."
    override val openSettings = "Open Settings"
    override val tryAsking = "Try asking"
    override val example1 = "What device am I running on?"
    override val example2 = "List the files in my granted folder"
    override val example3 = "Create notes.txt with a summary of this chat"

    override val errorTitle = "Couldn't get a response"
    override fun errorBody(code: String, detail: String): String = when {
        code == "config" ->
            "The provider setup is incomplete. Check the Base URL, model and API key in Settings."
        code == "network" ->
            "Couldn't reach the provider. Check your connection, VPN and Base URL. " +
                "If you use a local server, make sure it is running."
        detail.contains("status 401") || detail.contains("status 403") ->
            "The provider rejected the API key. Check it in Settings."
        detail.contains("status 404") ->
            "The provider couldn't find that model or endpoint. Check the model name and Base URL."
        detail.contains("status 429") ->
            "Too many requests. Wait a moment and try again."
        code == "provider" ->
            "The provider returned an error. Check the model, key and account balance."
        code == "internal" -> "The app hit an internal error. Try again."
        code == "cancelled" -> "The request was cancelled."
        else -> "The turn failed. Try again."
    }
    override val details = "Details"
    override val hideDetails = "Hide details"

    override val sessionsEmpty = "No sessions yet."
    override val rename = "Rename session"
    override val delete = "Delete"
    override val deleteTitle = "Delete session?"
    override fun deleteBody(title: String) = "\"$title\" and all of its messages will be removed permanently."
    override val save = "Save"
    override val cancel = "Cancel"
    override val current = "current"

    override val permissionRequired = "Permission required"
    override fun permissionDirBody(tool: String, reason: String) =
        "The agent wants to use '$tool' but needs access to a directory. Grant opens the " +
            "system folder picker (Storage Access Framework); the picked directory is the " +
            "only one the agent can touch. You can revoke it in Settings later.\n\n$reason"
    override fun permissionRunBody(tool: String, reason: String) =
        "The agent wants to run '$tool'.\n\n$reason"
    override fun confirmationReason(raw: String): String = raw

    override fun permissionOpenUrl(url: String) =
        "The agent wants to open this link in your browser:\n\n$url\n\n" +
            "Allow once, or Always to let the agent open this site without asking again."
    override fun permissionOpenApp(app: String) =
        "The agent wants to launch this app:\n\n$app\n\n" +
            "Allow once, or Always to let the agent open this app without asking again."
    override fun permissionSetAlarm(time: String) =
        "The agent wants to set an alarm for $time.\n\n" +
            "Allow once, or Always to let the agent set alarms without asking again."
    override fun permissionTap(label: String) =
        "The agent wants to tap \"$label\" on your screen.\n\n" +
            "Allow once, or Always to let it tap this exact label without asking again."
    override fun permissionType(field: String) =
        "The agent wants to enter text into \"$field\".\n\n" +
            "Allow once, or Always to let it type into this exact field without asking again."
    override fun permissionScroll(direction: String) =
        "The agent wants to scroll the screen $direction."
    override fun permissionDeleteFile(name: String) =
        "The agent wants to delete \"$name\" from a folder you granted.\n\n" +
            "Allow once, or Always to let it delete files with this exact name " +
            "without asking again. There is no undo."
    override fun permissionRenameFile(from: String, to: String) =
        "The agent wants to rename \"$from\" to \"$to\" in a folder you granted."
    override fun permissionCopyFile(from: String, to: String) =
        "The agent wants to copy \"$from\" to \"$to\" in a folder you granted."
    override fun permissionMoveFile(from: String, to: String) =
        "The agent wants to move \"$from\" to \"$to\". The original is deleted " +
            "after the copy succeeds."
    override fun permissionClipboardWrite(text: String) =
        "The agent wants to put this on your clipboard:\n\n\"$text\""
    override fun permissionClipboardRead() =
        "The agent wants to read your current clipboard. It may contain a " +
            "password or a private message."
    override val grant = "Grant"
    override val deny = "Deny"
    override val allow = "Allow"
    override val always = "Always"

    override val provider = "Provider"
    override val providerBody = "Any OpenAI-compatible endpoint (OpenAI, OpenRouter, llama.cpp, LM Studio…)."
    override val baseUrlLabel = "Base URL"
    override val modelLabel = "Model"
    override val modelSuggestions = "Common models"
    override val temperature = "Temperature"
    override fun temperatureValue(v: Double) = String.format(java.util.Locale.US, "%.2f", v)
    override val apiKey = "API key"
    override val apiKeyBody = "Stored encrypted (Android Keystore). Never logged, never included in chat history."
    override val replaceKey = "Replace stored key"
    override val newKey = "New key"
    override val systemPrompt = "System prompt"
    override val optional = "optional"
    override val testConnection = "Test connection"
    override val testing = "Testing…"
    override val testOk = "Connection works"
    override fun testFail(detail: String) = "Connection failed: $detail"
    override val language = "Language"
    override val languageBody = "Interface language. Independent of the system language."
    override val appearance = "Appearance"
    override val appearanceBody = "The theme follows the system by default."
    override val themeSystem = "System"
    override val themeLight = "Light"
    override val themeDark = "Dark"
    override val materialYou = "Material You colors"
    override val materialYouBody = "Use the wallpaper palette (Android 12+)."
    override val saved = "Saved"
    override val keyDeleted = "API key deleted"
    override val deleteKey = "Delete stored API key"

    override val autonomousMode = "Autonomous Mode"
    override val autonomousBody =
        "Set trust boundaries per tool and per directory. The agent works inside them " +
            "without repeated confirmations. Revoke anything at any time."
    override val trustPresets = "Trust presets"
    override val customMix = "Custom mix — the current grants do not match any preset."
    override val toolGrants = "Tool grants"
    override val change = "Change"
    override val targetGrants = "Always allowed: sites and apps"
    override val targetGrantsBody =
        "Grants you gave with \"Always\" in the confirmation dialog. Each one covers only that site or that app."
    override fun targetToolName(tool: String) = when (tool) {
        "open_url" -> "Site"
        "open_app" -> "App"
        "set_alarm" -> "Alarm"
        else -> tool
    }
    override val grantedDirs = "Granted directories (SAF)"
    override val noneGranted = "None granted"
    override val fsHint = "File tools can read and write here"
    override val revoke = "Revoke"
    override val capabilities = "Platform capabilities"
    override val downloads = "Downloads"
    override val downloadsDesc =
        "Lets the agent save files into the public Downloads collection " +
            "(MediaStore, so any file manager can open them)."
    override val termux = "Termux"
    override val termuxDesc =
        "Lets the agent run a short allowlisted set of commands " +
            "(uname, whoami, df, echo, ls) inside the Termux app. Requires Termux " +
            "installed and its RUN_COMMAND permission granted."
    override val accessibility = "Screen reading (Accessibility)"
    override val accessibilityDesc =
        "Lets the agent read what is on screen as text. Read-only: no taps, no " +
            "typing, password fields masked. The AgentDroid service must also be " +
            "enabled in Android Accessibility settings."
    override val accessibilityActions = "Screen actions (tap, type, scroll)"
    override val accessibilityActionsDesc =
        "Lets the agent tap visible elements, type into fields and scroll. Every " +
            "new label is confirmed first; \"Always\" applies to that one label only. " +
            "Keep this off unless you need it."
    override val openAccessibilitySettings = "Open Android Accessibility settings"
    override val accessibilityServiceOn = "Android service: on"
    override val accessibilityServiceOff = "Android service: off — the tool will refuse"
    override val capabilityOff = "Capability is off — this tool will refuse"
    override fun capabilityOffDetail(tool: String) = "capability off for '$tool'"
    override val plugins = "Plugins"
    override val pluginsBody =
        "Installed apps can add tools through a signed v1 plugin. Only enable a " +
            "plugin whose developer and signer you trust; its tools run in its own process."
    override val pluginsEmpty = "No plugin apps installed. Install a signed plugin APK, then return here."
    override val pluginEnable = "Enable"
    override val pluginDisable = "Disable"
    override val pluginSigner = "Signer"
    override val pluginSignerChanged =
        "The signing key changed. Review the new fingerprint before enabling this plugin again."
    override val pluginUpdateTrust = "Review"
    override fun pluginToolCount(count: Int) = if (count == 1) "1 tool" else "$count tools"
    override val pluginConfirmTitle = "Enable this plugin?"
    override fun pluginConfirmBody(name: String, fingerprint: String) =
        "$name will be allowed to run the tools listed in its signed manifest.\n\n" +
            "Signer SHA-256:\n$fingerprint\n\n" +
            "Enable only if you trust this signer. You can disable it at any time."
    override val toolLabels = mapOf(
        "get_device_info" to "Device info",
        "list_apps" to "List apps",
        "open_url" to "Open link",
        "open_app" to "Open app",
        "set_alarm" to "Set alarm",
        "read_screen" to "Read screen",
        "screen_tap" to "Tap on screen",
        "screen_type" to "Type on screen",
        "screen_scroll" to "Scroll screen",
        "fs_list" to "List files",
        "fs_read" to "Read file",
        "fs_create" to "Create file",
        "fs_delete" to "Delete file",
        "fs_rename" to "Rename file",
        "fs_mkdir" to "Create folder",
    "fs_copy" to "Copy file",
    "fs_move" to "Move file",
    "fs_tree" to "Folder tree",
    "clipboard_read" to "Read clipboard",
    "clipboard_write" to "Copy to clipboard",
        "downloads_create" to "Save to Downloads",
        "termux_status" to "Termux status",
        "termux_run" to "Run in Termux",
    )
    override val stoppedByUser = "Stopped by you"
    override val exampleScreen = "What is on my screen right now?"
    override val scrollToBottom = "Scroll to the newest message"
    override val revokeAll = "Revoke all trust"
    override val revokeAllTitle = "Revoke all trust"
    override val revokeAllBody1 = "This resets ALL tool grants to \"Confirm each time\","
    override val revokeAllBody2 = "revokes ALL granted directories, and disables ALL capabilities."
    override val revokeAllBody3 = "The agent will ask for confirmation on the next action."
    override val apply = "Apply"
    override val grantedAsk = "Confirm each time"
    override val grantedDenied = "Denied"
    override val grantedSession = "Allowed (this session)"
    override val grantedPersistent = "Allowed (persistent)"
    override fun presetTitle(name: String) = "Apply preset: $name"
    override fun presetLabel(key: String) = key.lowercase().replaceFirstChar { it.uppercase() }
    override fun presetDesc(key: String) = when (key) {
        "CONSERVATIVE" -> "Read-only tools run autonomously; anything that writes requires confirmation."
        "BALANCED" ->
            "Read and write tools run autonomously inside granted scopes; new capabilities " +
                "ask first. Sensitive actions always confirm."
        else ->
            "All non-sensitive tools run autonomously inside granted scopes. " +
                "Sensitive actions always confirm."
    }
    override val presetSensitiveNote = "Sensitive tools always require confirmation regardless."

    override val auditTitle = "Audit Log"
    override val auditBody = "Every permission decision and tool execution. The model cannot write here."
    override val auditEmpty = "Nothing recorded yet. Tool activity shows up here as soon as the agent acts."
    override val actRan = "ran"
    override val actDenied = "denied"
    override val actAsked = "asked"
    override val actGrant = "grant"
    override val detailAllowed = "allowed"
    override val detailDenied = "denied by policy"
    override val detailWaiting = "waiting for the user"
    override val detailGranted = "granted persistently by the user"
    override fun detailGrantedFor(target: String) = "permanent grant for '$target'"
    override val detailConfirmed = "confirmed by the user"
    override val detailAllowedPersistent = "allowed by persistent grant"
    override val detailAllowedSession = "allowed by session grant"
}

object Ru : Strings {
    override val tabChat = "Чат"
    override val tabActivity = "Журнал"
    override val tabSettings = "Настройки"

    override val sessions = "Сессии"
    override val share = "Поделиться"
    override val newChat = "Новый чат"
    override val shareChat = "Поделиться чатом"
    override val message = "Сообщение"
    override val configureFirst = "Сначала настройте провайдера"
    override val send = "Отправить"
    override val stop = "Остановить генерацию"
    override val copied = "Скопировано"
    override val retry = "Повторить"
    override fun tokens(n: Long) = "$n токенов"
    override val welcomeTitle = "Добро пожаловать в AgentDroid"
    override val welcomeBody =
        "Подключите любой OpenAI-совместимый провайдер (base URL, модель, ключ), " +
            "чтобы начать общение. Потом в Настройках → Автономный режим выдайте агенту " +
            "права — по одному, в своём темпе."
    override val openSettings = "Открыть настройки"
    override val tryAsking = "Попробуйте спросить"
    override val example1 = "На каком устройстве я работаю?"
    override val example2 = "Покажи файлы в моей разрешённой папке"
    override val example3 = "Создай notes.txt с кратким содержанием этого чата"

    override val errorTitle = "Не удалось получить ответ"
    override fun errorBody(code: String, detail: String): String = when {
        code == "config" ->
            "Провайдер настроен не полностью. Проверьте Base URL, модель и API-ключ в настройках."
        code == "network" ->
            "Не удалось связаться с провайдером. Проверьте интернет, VPN и Base URL. " +
                "Если используете локальный сервер, убедитесь, что он запущен."
        detail.contains("status 401") || detail.contains("status 403") ->
            "Провайдер отклонил API-ключ. Проверьте его в настройках."
        detail.contains("status 404") ->
            "Провайдер не нашёл такую модель или адрес. Проверьте название модели и Base URL."
        detail.contains("status 429") ->
            "Слишком много запросов. Подождите немного и попробуйте снова."
        code == "provider" ->
            "Провайдер вернул ошибку. Проверьте модель, ключ и баланс аккаунта."
        code == "internal" -> "Внутренняя ошибка приложения. Попробуйте ещё раз."
        code == "cancelled" -> "Запрос отменён."
        else -> "Не удалось выполнить запрос. Попробуйте ещё раз."
    }
    override val details = "Подробности"
    override val hideDetails = "Скрыть подробности"

    override val sessionsEmpty = "Сессий пока нет."
    override val rename = "Переименовать сессию"
    override val delete = "Удалить"
    override val deleteTitle = "Удалить сессию?"
    override fun deleteBody(title: String) = "\"$title\" и все её сообщения будут удалены навсегда."
    override val save = "Сохранить"
    override val cancel = "Отмена"
    override val current = "текущая"

    override val permissionRequired = "Требуется разрешение"
    override fun permissionDirBody(tool: String, reason: String) =
        "Агент хочет использовать '$tool', но ему нужен доступ к папке. Кнопка «Разрешить» " +
            "откроет системный выбор папки (Storage Access Framework); только выбранная папка " +
            "будет доступна агенту. Отозвать можно позже в Настройках.\n\n$reason"
    override fun permissionRunBody(tool: String, reason: String) =
        "Агент хочет запустить '$tool'.\n\n$reason"
    override fun confirmationReason(raw: String): String {
        Regex("tool '([^']+)' requires confirmation before execution").find(raw)?.let {
            return "инструмент '${it.groupValues[1]}' требует подтверждения перед запуском"
        }
        Regex("sensitive action '([^']+)' always requires confirmation").find(raw)?.let {
            return "чувствительное действие '${it.groupValues[1]}' всегда требует подтверждения"
        }
        return raw
    }

    override fun permissionOpenUrl(url: String) =
        "Агент хочет открыть эту ссылку в браузере:\n\n$url\n\n" +
            "«Разрешить» — один раз. «Всегда» — открывать этот сайт без вопросов."
    override fun permissionOpenApp(app: String) =
        "Агент хочет запустить это приложение:\n\n$app\n\n" +
            "«Разрешить» — один раз. «Всегда» — запускать это приложение без вопросов."
    override fun permissionSetAlarm(time: String) =
        "Агент хочет поставить будильник на $time.\n\n" +
            "«Разрешить» — один раз. «Всегда» — ставить будильники без вопросов."
    override fun permissionTap(label: String) =
        "Агент хочет нажать «$label» на экране.\n\n" +
            "«Разрешить» — один раз. «Всегда» — нажимать эту подпись без вопросов."
    override fun permissionType(field: String) =
        "Агент хочет ввести текст в поле «$field».\n\n" +
            "«Разрешить» — один раз. «Всегда» — вводить в это поле без вопросов."
    override fun permissionScroll(direction: String) =
        "Агент хочет прокрутить экран " +
            if (direction == "up") "вверх." else "вниз."
    override fun permissionDeleteFile(name: String) =
        "Агент хочет удалить «$name» из папки, которую вы разрешили.\n\n" +
            "«Разрешить» — один раз. «Всегда» — удалять файлы с этим именем без " +
            "вопросов. Отменить удаление нельзя."
    override fun permissionRenameFile(from: String, to: String) =
        "Агент хочет переименовать «$from» в «$to» в папке, которую вы разрешили."
    override fun permissionCopyFile(from: String, to: String) =
        "Агент хочет скопировать «$from» в «$to» в папке, которую вы разрешили."
    override fun permissionMoveFile(from: String, to: String) =
        "Агент хочет переместить «$from» в «$to». Оригинал будет удалён после " +
            "успешного копирования."
    override fun permissionClipboardWrite(text: String) =
        "Агент хочет скопировать в буфер обмена:\n\n«$text»"
    override fun permissionClipboardRead() =
        "Агент хочет прочитать текущий буфер обмена. Там может быть пароль " +
            "или личное сообщение."
    override val grant = "Разрешить"
    override val deny = "Запретить"
    override val allow = "Разрешить"
    override val always = "Всегда"

    override val provider = "Провайдер"
    override val providerBody = "Любой OpenAI-совместимый эндпоинт (OpenAI, OpenRouter, llama.cpp, LM Studio…)."
    override val baseUrlLabel = "Base URL"
    override val modelLabel = "Модель"
    override val modelSuggestions = "Популярные модели"
    override val temperature = "Температура"
    override fun temperatureValue(v: Double) = String.format(java.util.Locale.US, "%.2f", v)
    override val apiKey = "API-ключ"
    override val apiKeyBody = "Хранится в зашифрованном виде (Android Keystore). Не логируется и не попадает в историю чата."
    override val replaceKey = "Заменить сохранённый ключ"
    override val newKey = "Новый ключ"
    override val systemPrompt = "Системный промпт"
    override val optional = "необязательно"
    override val testConnection = "Проверить подключение"
    override val testing = "Проверяем…"
    override val testOk = "Подключение работает"
    override fun testFail(detail: String) = "Не удалось подключиться: $detail"
    override val language = "Язык"
    override val languageBody = "Язык интерфейса. Не зависит от языка системы."
    override val appearance = "Оформление"
    override val appearanceBody = "По умолчанию тема следует системе."
    override val themeSystem = "Системная"
    override val themeLight = "Светлая"
    override val themeDark = "Тёмная"
    override val materialYou = "Цвета Material You"
    override val materialYouBody = "Палитра обоев (Android 12+)."
    override val saved = "Сохранено"
    override val keyDeleted = "API-ключ удалён"
    override val deleteKey = "Удалить сохранённый ключ"

    override val autonomousMode = "Автономный режим"
    override val autonomousBody =
        "Задайте границы доверия для каждого инструмента и каждой папки. Внутри них агент " +
            "работает без постоянных подтверждений. Отозвать можно в любой момент."
    override val trustPresets = "Пресеты доверия"
    override val customMix = "Своя настройка — текущие права не совпадают ни с одним пресетом."
    override val toolGrants = "Права инструментов"
    override val change = "Изменить"
    override val targetGrants = "Разрешено навсегда: сайты и приложения"
    override val targetGrantsBody =
        "Права, выданные кнопкой «Всегда» в диалоге. Каждое действует только для " +
            "этого сайта или этого приложения."
    override fun targetToolName(tool: String) = when (tool) {
        "open_url" -> "Сайт"
        "open_app" -> "Приложение"
        "set_alarm" -> "Будильник"
        else -> tool
    }
    override val grantedDirs = "Разрешённые папки (SAF)"
    override val noneGranted = "Пока нет"
    override val fsHint = "Файловые инструменты могут читать и писать здесь"
    override val revoke = "Отозвать"
    override val capabilities = "Возможности платформы"
    override val downloads = "Загрузки"
    override val downloadsDesc =
        "Позволяет агенту сохранять файлы в общую папку «Загрузки» " +
            "(MediaStore — файл будет виден любому файловому менеджеру)."
    override val termux = "Termux"
    override val termuxDesc =
        "Позволяет агенту выполнять короткий белый список команд " +
            "(uname, whoami, df, echo, ls) внутри приложения Termux. Нужен установленный " +
            "Termux и выданное разрешение RUN_COMMAND."
    override val accessibility = "Чтение экрана (доступность)"
    override val accessibilityDesc =
        "Агент видит, что сейчас на экране, в виде текста. Только чтение: без " +
            "нажатий и ввода, поля паролей скрыты. Службу AgentDroid нужно включить " +
            "в настройках доступности Android."
    override val accessibilityActions = "Действия на экране (тап, ввод, скролл)"
    override val accessibilityActionsDesc =
        "Агент может нажимать видимые элементы, вводить текст в поля и " +
            "прокручивать экран. Каждая новая подпись сначала подтверждается; " +
            "«Всегда» относится только к этой одной подписи. Держите выключенным, " +
            "если это не нужно."
    override val openAccessibilitySettings = "Открыть настройки доступности"
    override val accessibilityServiceOn = "Служба в Android: включена"
    override val accessibilityServiceOff = "Служба в Android: выключена — инструмент откажет"
    override val capabilityOff = "Возможность выключена — инструмент откажет"
    override fun capabilityOffDetail(tool: String) = "возможность выключена для '$tool'"
    override val plugins = "Плагины"
    override val pluginsBody =
        "Установленные приложения могут добавлять инструменты через подписанный плагин v1. " +
            "Включайте только плагины, разработчику и подписи которых вы доверяете: их инструменты " +
            "работают в отдельном процессе."
    override val pluginsEmpty =
        "Плагинов нет. Установите подписанный APK плагина и вернитесь сюда."
    override val pluginEnable = "Включить"
    override val pluginDisable = "Выключить"
    override val pluginSigner = "Подпись"
    override val pluginSignerChanged =
        "Ключ подписи изменился. Проверьте новый отпечаток, прежде чем включать плагин снова."
    override val pluginUpdateTrust = "Проверить"
    override fun pluginToolCount(count: Int) = when {
        count % 10 == 1 && count % 100 != 11 -> "$count инструмент"
        count % 10 in 2..4 && count % 100 !in 12..14 -> "$count инструмента"
        else -> "$count инструментов"
    }
    override val pluginConfirmTitle = "Включить плагин?"
    override fun pluginConfirmBody(name: String, fingerprint: String) =
        "$name сможет запускать инструменты, перечисленные в подписанном манифесте.\n\n" +
            "SHA-256 подписи:\n$fingerprint\n\n" +
            "Включайте, только если доверяете этой подписи. Выключить можно в любой момент."
    override val toolLabels = mapOf(
        "get_device_info" to "Об устройстве",
        "list_apps" to "Список приложений",
        "open_url" to "Открыть ссылку",
        "open_app" to "Запустить приложение",
        "set_alarm" to "Будильник",
        "read_screen" to "Чтение экрана",
        "screen_tap" to "Нажатие на экране",
        "screen_type" to "Ввод на экране",
        "screen_scroll" to "Прокрутка экрана",
        "fs_list" to "Список файлов",
        "fs_read" to "Чтение файла",
        "fs_create" to "Создание файла",
        "fs_delete" to "Удаление файла",
        "fs_rename" to "Переименование",
        "fs_mkdir" to "Создание папки",
    "fs_copy" to "Копирование файла",
    "fs_move" to "Перемещение файла",
    "fs_tree" to "Дерево папок",
    "clipboard_read" to "Чтение буфера",
    "clipboard_write" to "Копирование в буфер",
        "downloads_create" to "Сохранить в Загрузки",
        "termux_status" to "Состояние Termux",
        "termux_run" to "Команда в Termux",
    )
    override val stoppedByUser = "Остановлено вами"
    override val exampleScreen = "Что у меня сейчас на экране?"
    override val scrollToBottom = "К последнему сообщению"
    override val revokeAll = "Отозвать все права"
    override val revokeAllTitle = "Отозвать все права"
    override val revokeAllBody1 = "Все права инструментов вернутся к «Спрашивать каждый раз»,"
    override val revokeAllBody2 = "все разрешённые папки будут отозваны, возможности отключены."
    override val revokeAllBody3 = "Следующее действие агент будет подтверждать у вас."
    override val apply = "Применить"
    override val grantedAsk = "Спрашивать каждый раз"
    override val grantedDenied = "Запрещено"
    override val grantedSession = "Разрешено (до перезапуска)"
    override val grantedPersistent = "Разрешено (постоянно)"
    override fun presetTitle(name: String) = "Применить пресет: $name"
    override fun presetLabel(key: String) = when (key) {
        "CONSERVATIVE" -> "Осторожный"
        "BALANCED" -> "Сбалансированный"
        "ADVANCED" -> "Продвинутый"
        else -> key
    }
    override fun presetDesc(key: String) = when (key) {
        "CONSERVATIVE" ->
            "Инструменты только для чтения работают сами; всё, что пишет, требует подтверждения."
        "BALANCED" ->
            "Чтение и запись работают сами внутри выданных папок; новые возможности сначала " +
                "спрашивают. Чувствительные действия всегда подтверждаются."
        else ->
            "Все нечувствительные инструменты работают сами внутри выданных папок. " +
                "Чувствительные действия всегда подтверждаются."
    }
    override val presetSensitiveNote = "Чувствительные действия всегда требуют подтверждения."

    override val auditTitle = "Журнал действий"
    override val auditBody = "Каждое решение о доступе и запуск инструмента. Модель не может сюда писать."
    override val auditEmpty = "Пока пусто. Активность агента появится здесь, как только он что-то сделает."
    override val actRan = "выполнено"
    override val actDenied = "запрещено"
    override val actAsked = "запрос"
    override val actGrant = "право"
    override val detailAllowed = "разрешено"
    override val detailDenied = "запрещено политикой"
    override val detailWaiting = "ждёт ответа пользователя"
    override val detailGranted = "право выдано пользователем (постоянно)"
    override fun detailGrantedFor(target: String) = "постоянное право для '$target'"
    override val detailConfirmed = "подтверждено пользователем"
    override val detailAllowedPersistent = "разрешено постоянным правом"
    override val detailAllowedSession = "разрешено правом на сессию"
}

/** Current UI vocabulary; provided at the Compose root. */
val LocalStrings = staticCompositionLocalOf<Strings> { En }

/**
 * App-wide UI language: independent of the system locale, survives restarts,
 * and is observable from Compose (changing it re-renders, no Activity restart).
 */
object AppLocale {
    private const val KEY = "ui_language"
    private var prefs: SharedPreferences? = null

    var current: Lang by mutableStateOf(Lang.EN)
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.getSharedPreferences("agentdroid_ui", Context.MODE_PRIVATE)
        prefs = p
        // Default to the system language when it is one we speak.
        val stored = p.getString(KEY, null)
        val system = Lang.from(java.util.Locale.getDefault().language)
        current = Lang.from(stored) ?: system ?: Lang.EN
    }

    fun set(lang: Lang) {
        current = lang
        prefs?.edit()?.putString(KEY, lang.code)?.apply()
    }
}