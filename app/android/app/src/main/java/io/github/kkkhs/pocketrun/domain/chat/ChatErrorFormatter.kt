package io.github.kkkhs.pocketrun.domain.chat

/** Pure user-facing error message formatter for chat and model configuration operations. */
internal object ChatErrorFormatter {
    private val ERROR_CODE_REGEX = Regex("[A-Z][A-Z0-9_]{0,63}")

    fun friendlyChatError(error: Throwable): String {
        val code = error.message?.takeIf { ERROR_CODE_REGEX.matches(it) }
            ?: return error.message ?: "对话操作失败。"
        return when (code) {
            "MODEL_CREDENTIAL_REQUIRED" -> "请先在「设置」中保存模型地址、模型名和 API Key。"
            "CONVERSATION_STORE_CORRUPT" -> "本地对话记录不可读取，可在「设置」中重置。"
            "CONVERSATION_NOT_FOUND" -> "该对话已不存在，请刷新列表或新建对话。"
            "INVALID_CHAT_PROMPT" -> "请输入 1～2048 字节以内的有效消息。"
            else -> "对话操作失败（$code），请检查配置或稍后重试。"
        }
    }

    fun friendlyModelError(error: Throwable): String = when (error.message) {
        "Invalid API credential." -> "API Key 格式无效（至少需要 16 位可见字符，且不能包含空格或换行）。"
        "MODEL_CREDENTIAL_REQUIRED" -> "请先粘贴有效的 API Key。"
        "Invalid model endpoint." -> "API 地址长度或格式无效。"
        "Invalid model identifier." -> "模型名称格式无效，请检查是否包含非法空格或字符。"
        "Unsupported model protocol." -> "不支持的模型协议类型。"
        "MODEL_PROFILE_LIMIT" -> "最多可保存 8 个模型配置，请先删除不再使用的配置。"
        "MODEL_PROFILE_NOT_FOUND" -> "未找到对应的模型配置，请刷新后重试。"
        "Use HTTPS, or the fixed loopback gateway in a debug build; credentials, query and fragment are forbidden." ->
            "请使用 HTTPS 接口地址。"
        else -> error.message ?: "模型配置保存失败，请检查地址、模型名和 API Key。"
    }
}
