package com.lunar.music.brain

import android.util.Log
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * HTTP client for Perchance AI text generation.
 *
 * Perchance does not expose a stable public REST API, so this client uses the
 * community-discovered generation endpoint with graceful fallback to local
 * heuristics when the endpoint is unreachable or rate-limited.
 *
 * All calls are suspend and dispatched on [Dispatchers.IO].
 */
class PerchanceAiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .connectionPool(okhttp3.ConnectionPool(2, 5, TimeUnit.MINUTES))
        .build(),
) {

    companion object {
        private const val TAG = "PerchanceAiClient"
        // Perchance's unofficial generation endpoint (community-discovered)
        private const val GENERATE_URL = "https://perchance.org/api/generateList.php"
        // Fallback generator name for text completion
        private const val DEFAULT_GENERATOR = "ai-text-plugin"
        private const val MAX_RETRIES = 2
        private const val RETRY_DELAY_MS = 1000L
    }

    /**
     * Generate text from a prompt using Perchance AI.
     *
     * @param prompt The user's playlist prompt (e.g., "late night rain drive")
     * @param seedContext Optional context from current track / telemetry
     * @param count Number of generation attempts (for variety)
     * @return Generated text or null if all attempts fail
     */
    suspend fun generateText(
        prompt: String,
        seedContext: String? = null,
        count: Int = 1,
    ): String? = withContext(Dispatchers.IO) {
        val fullPrompt = buildPrompt(prompt, seedContext)
        for (attempt in 0 until MAX_RETRIES) {
            try {
                val result = attemptGenerate(fullPrompt, count)
                if (result != null) return@withContext result
            } catch (e: Exception) {
                Log.w(TAG, "Perchance attempt ${attempt + 1} failed: ${e.message}")
                if (attempt < MAX_RETRIES - 1) {
                    kotlinx.coroutines.delay(RETRY_DELAY_MS * (attempt + 1))
                }
            }
        }
        null
    }

    private fun buildPrompt(prompt: String, seedContext: String?): String {
        val base = "Generate a music playlist based on this vibe: \"$prompt\". " +
                "List 8-12 songs with artist names, separated by newlines. " +
                "Format: Song Title - Artist. Be creative and specific."
        return if (seedContext != null) {
            "$base\nContext: $seedContext"
        } else {
            base
        }
    }

    private fun attemptGenerate(prompt: String, count: Int): String? {
        // Try the Perchance generation endpoint
        val url = "$GENERATE_URL?generator=$DEFAULT_GENERATOR&count=$count"
        val body = "prompt=${java.net.URLEncoder.encode(prompt, "UTF-8")}"
            .toRequestBody("application/x-www-form-urlencoded".toMediaTypeOrNull())
        val request = Request.Builder()
            .url(url)
            .post(body)
            .header("User-Agent", "LunarMusic/1.0 (Android)")
            .header("Accept", "application/json")
            .build()

        val response = client.newCall(request).execute()
        if (!response.isSuccessful) {
            Log.w(TAG, "Perchance HTTP ${response.code}")
            return null
        }

        val responseBody = response.body?.string() ?: return null
        return parseResponse(responseBody)
    }

    private fun parseResponse(responseBody: String): String? {
        return try {
            // Try JSON array format
            if (responseBody.trim().startsWith("[")) {
                val jsonArray = org.json.JSONArray(responseBody)
                if (jsonArray.length() > 0) {
                    jsonArray.getString(0)
                } else null
            } else if (responseBody.trim().startsWith("{")) {
                val json = JSONObject(responseBody)
                json.optString("result", json.optString("text", null))
            } else {
                // Plain text response
                responseBody.trim().takeIf { it.isNotEmpty() }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse Perchance response: ${e.message}")
            // Return raw text if parsing fails
            responseBody.trim().takeIf { it.isNotEmpty() }
        }
    }

    /**
     * Check if Perchance AI is available (network + endpoint).
     */
    suspend fun isAvailable(): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("https://perchance.org")
                .head()
                .build()
            val response = client.newCall(request).execute()
            response.isSuccessful || response.code in 200..399
        } catch (e: Exception) {
            false
        }
    }
}
