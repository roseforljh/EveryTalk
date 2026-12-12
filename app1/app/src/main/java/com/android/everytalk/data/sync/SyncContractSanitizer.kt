package com.android.everytalk.data.sync

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** 合同 0.2.0 的配置字段扫描；只处理配置 value，不扫描消息正文中的 tokenUsage 等合法统计字段。 */
internal object SyncContractSanitizer {
    private val forbiddenNameParts = listOf(
        "key", "token", "secret", "password", "authorization", "cookie", "headers", "privatekey",
    )
    private val apiKey = Regex("(?i)\\bsk-[A-Za-z0-9][A-Za-z0-9_-]{7,}\\b")
    private val bearer = Regex("(?i)\\bBearer[ \\t]+[A-Za-z0-9._~+/=-]{8,}\\b")
    private val jwt = Regex("\\beyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\b")
    private val pem = Regex("-----BEGIN [A-Z0-9][A-Z0-9 ]+-----")
    private val userInfo = Regex("(?i)\\b[a-z][a-z0-9+.-]*://[^/\\s:@]+:[^/\\s@]+@")

    /** 只按正则必含的字面量排除不可能匹配的值，避免在长模型名、UUID 或普通文本上反复跑正则。 */
    private fun containsSecret(text: String): Boolean =
        (text.contains("sk-", ignoreCase = true) && apiKey.containsMatchIn(text)) ||
            (text.contains("bearer", ignoreCase = true) && (' ' in text || '\t' in text) && bearer.containsMatchIn(text)) ||
            ("eyJ" in text && jwt.containsMatchIn(text)) ||
            ("-----BEGIN " in text && pem.containsMatchIn(text)) ||
            ('@' in text && "://" in text && userInfo.containsMatchIn(text))

    private val envelopeFields = setOf("\$enc", "alg", "nonce", "ct", "keyVersion")

    fun containsSecret(value: JsonElement): Boolean = value is JsonPrimitive && value.isString &&
        containsSecret(value.content)

    fun isForbiddenFieldName(name: String): Boolean {
        val normalized = name.filter(Char::isLetterOrDigit).lowercase()
        return forbiddenNameParts.any(normalized::contains)
    }

    fun isValidEnvelope(value: JsonElement): Boolean {
        if (value !is JsonObject || value.keys != envelopeFields) return false
        val marker = value["\$enc"] as? JsonPrimitive ?: return false
        if (marker.isString || marker.content != "1") return false
        val alg = value["alg"] as? JsonPrimitive ?: return false
        if (!alg.isString || alg.content != "AES-256-GCM") return false
        val keyVersion = value["keyVersion"] as? JsonPrimitive ?: return false
        if (keyVersion.isString || (keyVersion.content.toLongOrNull() ?: 0L) <= 0L) return false
        val nonce = (value["nonce"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return false
        val ct = (value["ct"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return false
        if (nonce.length + ct.length > 8192 || value.toString().toByteArray(Charsets.UTF_8).size > 8192) return false
        return runCatching {
            SyncCrypto.decodeCanonicalBase64(nonce).size == 12 &&
                SyncCrypto.decodeCanonicalBase64(ct).size >= 16
        }.getOrDefault(false)
    }

    /** 逐层检查合同，不构造不参与校验的字段路径；加密时的认证路径由 syncProtectSettings 独立计算。 */
    fun validate(value: JsonElement) {
        when (value) {
            is JsonObject -> {
                if (value.containsKey("\$enc")) require(isValidEnvelope(value)) { "INVALID_ENVELOPE" }
                else value.forEach { (name, child) ->
                    // 合同允许凭据字段名，但整个值必须是严格的密文信封。
                    if (isForbiddenFieldName(name)) require(isValidEnvelope(child)) { "FORBIDDEN_FIELD_NAME" }
                    else validate(child)
                }
            }
            is JsonArray -> value.forEach(::validate)
            is JsonPrimitive -> value.contentOrNull?.let { text ->
                require(!containsSecret(text)) { "CONTAINS_SECRET" }
            }
        }
    }

}

/** 合同允许的传输字段名，避免 maxTokens/maxContextTokens 被名称扫描误判。 */
internal object SyncWireFieldNames {
    const val OUTPUT_LIMIT = "outputLimit"
    const val CONTEXT_LIMIT = "contextLimit"
    const val CAPABILITY_CONTEXT_LIMIT = "contextWindowLimit"
    const val CAPABILITY_INPUT_LIMIT = "inputLimit"
    const val CAPABILITY_OUTPUT_LIMIT = "outputLimit"

    fun fromLocal(name: String): String = when (name) {
        "maxTokens" -> OUTPUT_LIMIT
        "maxContextTokens" -> CONTEXT_LIMIT
        else -> name
    }

    fun toLocal(name: String): String = when (name) {
        OUTPUT_LIMIT -> "maxTokens"
        CONTEXT_LIMIT -> "maxContextTokens"
        else -> name
    }

    /** 能力对象也包含 token 数值，但字段名不能直接进入同步合同。 */
    fun capabilityToWire(value: JsonObject): JsonObject = JsonObject(value.mapKeys { (name, _) ->
        when (name) {
            "contextWindowTokens" -> CAPABILITY_CONTEXT_LIMIT
            "maxInputTokens" -> CAPABILITY_INPUT_LIMIT
            "maxOutputTokens" -> CAPABILITY_OUTPUT_LIMIT
            else -> name
        }
    })

    fun capabilityFromWire(value: JsonObject): JsonObject = JsonObject(value.mapKeys { (name, _) ->
        when (name) {
            CAPABILITY_CONTEXT_LIMIT -> "contextWindowTokens"
            CAPABILITY_INPUT_LIMIT -> "maxInputTokens"
            CAPABILITY_OUTPUT_LIMIT -> "maxOutputTokens"
            else -> name
        }
    })
}
