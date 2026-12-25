package app.aeri.mobile.domain

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class AiTrackSuggestion(
    val title: String,
    val artist: String,
    val reason: String
)

interface AiMusicProvider {
    suspend fun suggestTracks(
        prompt: String,
        recentArtists: List<String>,
        endpoint: String,
        apiKey: String,
        model: String
    ): Result<List<AiTrackSuggestion>>

    suspend fun translateLyrics(
        lines: List<String>,
        targetLanguage: String,
        endpoint: String,
        apiKey: String,
        model: String
    ): Result<List<String>>
}

class OpenAiCompatibleProvider : AiMusicProvider {
    override suspend fun suggestTracks(
        prompt: String,
        recentArtists: List<String>,
        endpoint: String,
        apiKey: String,
        model: String
    ): Result<List<AiTrackSuggestion>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("No AI API key configured in Settings"))
        }
        runCatching {
            val contextHint = if (recentArtists.isNotEmpty()) {
                "User recently listened to: ${recentArtists.take(5).joinToString(", ")}."
            } else ""

            val system = "You are a music curation assistant. Return ONLY a JSON array of 8 objects with keys: title, artist, reason. No markdown."
            val user = "$contextHint Request: $prompt"
            val content = callChatCompletions(endpoint, apiKey, model, system, user)
            parseSuggestionsJson(content)
        }
    }

    override suspend fun translateLyrics(
        lines: List<String>,
        targetLanguage: String,
        endpoint: String,
        apiKey: String,
        model: String
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("No AI API key configured in Settings"))
        }
        runCatching {
            val system = "Translate each lyric line into $targetLanguage. Return ONLY a JSON array of strings matching the exact input length."
            val user = JSONArray(lines).toString()
            val content = callChatCompletions(endpoint, apiKey, model, system, user)
            val cleaned = content.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val arr = JSONArray(cleaned)
            buildList {
                for (i in 0 until arr.length()) {
                    add(arr.optString(i, lines.getOrElse(i) { "" }))
                }
            }
        }
    }

    private fun callChatCompletions(
        endpoint: String,
        apiKey: String,
        model: String,
        system: String,
        user: String
    ): String {
        val url = URL(endpoint.trim())
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
        }
        val body = JSONObject().apply {
            put("model", model.ifBlank { "gpt-4o-mini" })
            put("temperature", 0.7)
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", system))
                put(JSONObject().put("role", "user").put("content", user))
            })
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        if (code !in 200..299) {
            throw RuntimeException("AI HTTP $code")
        }
        val root = JSONObject(raw)
        return root.getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")
    }

    internal fun parseSuggestionsJson(raw: String): List<AiTrackSuggestion> {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val arr = JSONArray(cleaned)
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val title = o.optString("title", "").trim()
                val artist = o.optString("artist", "").trim()
                val reason = o.optString("reason", "").trim()
                if (title.isNotEmpty()) {
                    add(AiTrackSuggestion(title, artist, reason))
                }
            }
        }
    }
}
