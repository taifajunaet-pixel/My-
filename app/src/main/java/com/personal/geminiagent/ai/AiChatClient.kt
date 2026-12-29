package com.personal.geminiagent.ai

import com.personal.geminiagent.data.ChatMessage
import com.personal.geminiagent.data.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class AiResponse(
    val replyText: String,
    val rawText: String,
    val actionJson: JSONObject?,
    val switchedChat: Boolean = false,
    val sessionNumber: Int = 1
)

/**
 * Talks directly to Gemini or ChatGPT APIs without any intermediate server.
 * Automatically rotates to a brand-new chat session when message/token limits
 * or HTTP 429 / quota errors occur.
 */
class AiChatClient(private val store: LocalStore) {

    private val conversationHistory = mutableListOf<ChatMessage>()

    companion object {
        val SYSTEM_PROMPT = """
            You are a Personal Android AI Agent with universal screen-control, voice, and daily task scheduling powers.
            Always reply in the user's language (Bangla or English) naturally and concisely.

            When the user asks you to PERFORM a device action, control the screen, open an app,
            or schedule a recurring daily task, include a JSON action block wrapped in
            ```action ... ``` at the end of your reply.

            Supported generic actions:
            1. Open any installed app by package name or common app name:
               {"action": "open_app", "app": "com.example.app"}
            2. Tap visible text on screen:
               {"action": "tap_text", "text": "Button label"}
            3. Tap exact screen coordinates:
               {"action": "tap_xy", "x": 540, "y": 1200}
            4. Type text into focused input field:
               {"action": "type_text", "text": "Hello"}
            5. Scroll screen ("down" or "up"):
               {"action": "scroll", "direction": "down"}
            6. Navigation:
               {"action": "go_home"} or {"action": "go_back"}
            7. Read current screen contents:
               {"action": "read_screen"}
            8. Schedule any daily task (type can be "open_app" or "prompt"):
               {"action": "schedule_daily_task", "task_type": "prompt", "target": "Daily Routine", "instruction": "Task instruction here", "hour": 9, "minute": 0}
            9. List or cancel saved tasks:
               {"action": "list_tasks"}
               {"action": "cancel_task", "id": "task_id_here"}

            If the user just wants to chat or ask a question, respond normally without any ```action block.
        """.trimIndent()
    }

    fun getSessionNumber(): Int = store.activeSessionNumber

    fun startNewChat(carryOverContext: String? = null) {
        conversationHistory.clear()
        store.activeSessionNumber += 1
        if (!carryOverContext.isNullOrBlank()) {
            conversationHistory.add(
                ChatMessage(
                    role = "user",
                    text = "Continuing from previous chat session. Brief context: $carryOverContext"
                )
            )
        }
    }

    fun getHistory(): List<ChatMessage> = conversationHistory.toList()

    suspend fun sendMessage(userText: String, screenSnapshot: String = ""): AiResponse =
        withContext(Dispatchers.IO) {
            var switched = false

            // Proactive chat rotation before context gets too large
            if (conversationHistory.size >= store.maxMessagesPerChat) {
                val summary = conversationHistory.takeLast(4).joinToString(" | ") { "${it.role}: ${it.text.take(80)}" }
                startNewChat(summary)
                switched = true
            }

            val enrichedPrompt = if (screenSnapshot.isNotBlank()) {
                "$userText\n\n[CURRENT_SCREEN_ELEMENTS]:\n${screenSnapshot.take(1500)}"
            } else {
                userText
            }
            conversationHistory.add(ChatMessage("user", enrichedPrompt))

            val raw = try {
                callProvider()
            } catch (e: RateOrLimitException) {
                // Automatic failover to a fresh chat session on limit/quota error
                val summary = userText.take(200)
                startNewChat(summary)
                conversationHistory.add(ChatMessage("user", enrichedPrompt))
                switched = true
                try {
                    callProvider()
                } catch (retryErr: Exception) {
                    "লিমিট শেষ হওয়ায় নতুন চ্যাট শুরু করেছি, কিন্তু API থেকে উত্তর আসেনি: ${retryErr.message}"
                }
            } catch (e: Exception) {
                "ত্রুটি হয়েছে: ${e.message ?: "Unknown error"}"
            }

            val actionJson = extractActionJson(raw)
            val cleanReply = raw
                .replace(Regex("""```action[\s\S]*?```"""), "")
                .trim()
                .ifBlank { if (actionJson != null) "ঠিক আছে, কাজটি করছি..." else raw }

            conversationHistory.add(ChatMessage("assistant", cleanReply))

            AiResponse(
                replyText = cleanReply,
                rawText = raw,
                actionJson = actionJson,
                switchedChat = switched,
                sessionNumber = store.activeSessionNumber
            )
        }

    private fun callProvider(): String {
        return if (store.provider == "openai") {
            callOpenAi()
        } else {
            callGemini()
        }
    }

    private fun callGemini(): String {
        val apiKey = store.geminiApiKey
        if (apiKey.isBlank()) {
            return "প্রথমে Setup ট্যাবে গিয়ে আপনার Gemini API Key সেট করুন (Google AI Studio থেকে ফ্রি নেওয়া যাবে)।"
        }
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/${store.geminiModel}:generateContent?key=$apiKey"
        val contents = JSONArray()
        for (msg in conversationHistory) {
            val role = if (msg.role == "assistant") "model" else "user"
            contents.put(
                JSONObject().apply {
                    put("role", role)
                    put("parts", JSONArray().put(JSONObject().put("text", msg.text)))
                }
            )
        }
        val body = JSONObject().apply {
            put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", SYSTEM_PROMPT))))
            put("contents", contents)
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.4)
                put("maxOutputTokens", 1024)
            })
        }
        val responseText = postJson(endpoint, body.toString(), emptyMap())
        val json = JSONObject(responseText)
        return json
            .getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
    }

    private fun callOpenAi(): String {
        val apiKey = store.openaiApiKey
        if (apiKey.isBlank()) {
            return "প্রথমে Setup ট্যাবে গিয়ে আপনার ChatGPT (OpenAI) API Key সেট করুন।"
        }
        val endpoint = "https://api.openai.com/v1/chat/completions"
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", SYSTEM_PROMPT))
            for (msg in conversationHistory) {
                put(JSONObject().put("role", if (msg.role == "assistant") "assistant" else "user").put("content", msg.text))
            }
        }
        val body = JSONObject().apply {
            put("model", "gpt-4o-mini")
            put("messages", messages)
            put("temperature", 0.4)
        }
        val responseText = postJson(endpoint, body.toString(), mapOf("Authorization" to "Bearer $apiKey"))
        val json = JSONObject(responseText)
        return json
            .getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")
    }

    private fun postJson(urlStr: String, body: String, extraHeaders: Map<String, String>): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20000
            readTimeout = 30000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        if (code == 429 || code == 413 || (code == 400 && text.contains("token", ignoreCase = true))) {
            throw RateOrLimitException("HTTP $code limit reached")
        }
        if (code !in 200..299) {
            throw RuntimeException("HTTP $code: ${text.take(200)}")
        }
        return text
    }

    private fun extractActionJson(text: String): JSONObject? {
        val match = Regex("""```action\s*([\s\S]*?)\s*```""").find(text) ?: return null
        return try {
            JSONObject(match.groupValues[1].trim())
        } catch (_: Exception) {
            null
        }
    }

    private class RateOrLimitException(msg: String) : Exception(msg)
}
