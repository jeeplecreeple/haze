package haze.dj

import haze.model.HazeJson
import haze.settings.DjConfig
import haze.settings.LlmProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class LlmError(message: String) : Exception(message)

/** What the DJ thinks with: sends the instructions and returns the model's reply. */
interface DjBrain {
    suspend fun complete(config: DjConfig, system: String, user: String): String
}

/** Talks to the DJ's language model: OpenAI-style APIs (Groq, Ollama, Mistral...), Claude and Gemini. As on the desktop. */
class Llm(http: OkHttpClient) : DjBrain {
    private val http = http.newBuilder().readTimeout(120, TimeUnit.SECONDS).callTimeout(150, TimeUnit.SECONDS).build()
    private val substitutes = ConcurrentHashMap<String, String>()

    override suspend fun complete(config: DjConfig, system: String, user: String): String = withContext(Dispatchers.IO) {
        if (config.provider.needsKey && config.apiKey.isBlank()) {
            throw LlmError("The DJ needs an API key. Add one in Settings > DJ (Groq's is free).")
        }
        when (config.provider) {
            LlmProvider.Anthropic -> anthropic(config, system, user)
            LlmProvider.Gemini -> gemini(config, system, user)
            else -> openAi(config, system, user)
        }
    }

    private class Busy(message: String) : Exception(message)

    private fun post(url: String, body: JsonElement, headers: Map<String, String>): JsonElement {
        val req = Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType()))
        headers.forEach { (k, v) -> req.header(k, v) }
        return execute(req.build())
    }

    private fun execute(req: Request): JsonElement = http.newCall(req).execute().use { resp ->
        val text = resp.body.string()
        val json = runCatching { HazeJson.parseToJsonElement(text) }.getOrDefault(JsonNull)
        if (resp.isSuccessful) return json
        val obj = json as? JsonObject
        val msg = ((obj?.get("error") as? JsonObject)?.get("message") ?: obj?.get("message") ?: obj?.get("detail"))
            ?.let { (it as? JsonPrimitive)?.content } ?: text.take(200)
        if (resp.code in listOf(502, 503, 529)) throw Busy(msg)
        throw LlmError("The DJ's AI said no (${resp.code}): $msg")
    }

    /** Retries when the provider is overloaded: after 2 s, then 6 s. */
    private suspend fun send(url: String, body: JsonElement, headers: Map<String, String>): JsonElement {
        var wait = 2_000L
        repeat(3) { attempt ->
            try {
                return post(url, body, headers)
            } catch (e: Busy) {
                if (attempt == 2) throw LlmError("The AI provider is too busy right now (${e.message}). Try again soon, or pick another one in Settings > DJ.")
                delay(wait)
                wait *= 3
            }
        }
        throw LlmError("unreachable")
    }

    private fun looksLikeBadModel(e: Exception): Boolean {
        val m = e.message.orEmpty().lowercase()
        return "model" in m && listOf("404", "not found", "not exist", "invalid", "decommissioned", "unknown").any { it in m }
    }

    /** When a model is retired, picks a similar one from the provider's list instead. */
    private fun pickModel(base: String, key: String?, wanted: String): String? = runCatching {
        val req = Request.Builder().url("$base/models").apply { if (key != null) header("Authorization", "Bearer $key") }.build()
        val list = execute(req).jsonObject
        val ids = (list["data"] ?: list["models"])?.jsonArray.orEmpty().mapNotNull { m ->
            val o = m.jsonObject
            ((o["id"] ?: o["name"]) as? JsonPrimitive)?.content
        }.filter { id ->
            val l = id.lowercase()
            listOf("embed", "whisper", "tts", "audio", "image", "vision", "moderation", "guard", "ocr", "transcribe", "realtime").none { it in l }
        }
        val family = wanted.split('-', '/', ':').first().lowercase()
        ids.firstOrNull { family in it.lowercase() } ?: ids.firstOrNull()
    }.getOrNull()

    private suspend fun openAi(config: DjConfig, system: String, user: String): String {
        val base = config.baseUrlOrDefault()
        val key = config.apiKey.trim().ifEmpty { null }
        val headers = key?.let { mapOf("Authorization" to "Bearer $it") }.orEmpty()
        val url = "$base/chat/completions"
        var model = substitutes[base] ?: config.modelOrDefault()
        fun body(model: String, plain: Boolean) = buildJsonObject {
            put("model", model)
            if (!plain) put("temperature", config.temperature)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", system) })
                add(buildJsonObject { put("role", "user"); put("content", user) })
            })
            if (!plain) put("response_format", buildJsonObject { put("type", "json_object") })
        }
        val resp = try {
            send(url, body(model, false), headers)
        } catch (first: LlmError) {
            if (looksLikeBadModel(first)) {
                val other = pickModel(base, key, model)?.takeIf { it != model } ?: throw first
                model = other
                send(url, body(other, false), headers).also { substitutes[base] = other }
            } else {
                // Some servers don't do JSON mode or a temperature; try once without them.
                runCatching { send(url, body(model, true), headers) }.getOrElse { throw first }
            }
        }
        return resp.jsonObject["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject?.get("content")
            ?.let { (it as? JsonPrimitive)?.content } ?: throw LlmError("The DJ's AI sent back nothing")
    }

    private suspend fun anthropic(config: DjConfig, system: String, user: String): String {
        val model = config.modelOrDefault()
        val official = config.baseUrlOrDefault() == LlmProvider.Anthropic.defaultBaseUrl
        val fallbacks = official && model in listOf("claude-fable-5-1", "claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5")
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", 8000)
            put("system", system)
            put("messages", buildJsonArray { add(buildJsonObject { put("role", "user"); put("content", user) }) })
            if (fallbacks) put("fallbacks", "default")
        }
        val headers = buildMap {
            put("x-api-key", config.apiKey.trim())
            put("anthropic-version", "2023-06-01")
            if (fallbacks) put("anthropic-beta", "server-side-fallback-2026-07-01")
        }
        val resp = send("${config.baseUrlOrDefault()}/messages", body, headers).jsonObject
        if ((resp["stop_reason"] as? JsonPrimitive)?.content == "refusal") throw LlmError("Claude declined this request")
        val text = (resp["content"] as? JsonArray).orEmpty().mapNotNull { b ->
            val o = b.jsonObject
            if ((o["type"] as? JsonPrimitive)?.content == "text") (o["text"] as? JsonPrimitive)?.content else null
        }.joinToString("")
        return text.ifEmpty { throw LlmError("Claude sent back nothing") }
    }

    private suspend fun gemini(config: DjConfig, system: String, user: String): String {
        val url = "${config.baseUrlOrDefault()}/models/${config.modelOrDefault()}:generateContent"
        val body = buildJsonObject {
            put("systemInstruction", buildJsonObject { put("parts", buildJsonArray { add(buildJsonObject { put("text", system) }) }) })
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray { add(buildJsonObject { put("text", user) }) })
                })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", config.temperature)
                put("responseMimeType", "application/json")
            })
        }
        val resp = send(url, body, mapOf("x-goog-api-key" to config.apiKey.trim())).jsonObject
        val parts = resp["candidates"]?.jsonArray?.firstOrNull()?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray.orEmpty()
        val text = parts.mapNotNull { (it.jsonObject["text"] as? JsonPrimitive)?.content }.joinToString("")
        return text.ifEmpty { throw LlmError("Gemini sent back nothing") }
    }
}

