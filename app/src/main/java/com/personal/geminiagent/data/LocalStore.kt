package com.personal.geminiagent.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ScheduledTask(
    val id: String = UUID.randomUUID().toString(),
    val taskType: String, // "open_app" | "prompt"
    val target: String,   // package name or label
    val instruction: String, // task instruction or prompt to execute
    val hour: Int,
    val minute: Int,
    val repeatDaily: Boolean = true,
    val enabled: Boolean = true
)

data class ChatMessage(
    val role: String, // "user" | "assistant" | "system"
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Fully local SharedPreferences storage. No server, no cloud database.
 */
class LocalStore(context: Context) {
    private val prefs = context.getSharedPreferences("personal_ai_agent_store", Context.MODE_PRIVATE)

    var provider: String
        get() = prefs.getString("provider", "gemini") ?: "gemini"
        set(value) = prefs.edit().putString("provider", value).apply()

    var geminiApiKey: String
        get() = prefs.getString("gemini_api_key", "") ?: ""
        set(value) = prefs.edit().putString("gemini_api_key", value.trim()).apply()

    var openaiApiKey: String
        get() = prefs.getString("openai_api_key", "") ?: ""
        set(value) = prefs.edit().putString("openai_api_key", value.trim()).apply()

    var geminiModel: String
        get() = prefs.getString("gemini_model", "gemini-2.5-flash") ?: "gemini-2.5-flash"
        set(value) = prefs.edit().putString("gemini_model", value.trim()).apply()

    var voiceLanguage: String
        get() = prefs.getString("voice_lang", "bn-BD") ?: "bn-BD"
        set(value) = prefs.edit().putString("voice_lang", value).apply()

    var autoSpeakReplies: Boolean
        get() = prefs.getBoolean("auto_speak", true)
        set(value) = prefs.edit().putBoolean("auto_speak", value).apply()

    var maxMessagesPerChat: Int
        get() = prefs.getInt("max_messages_per_chat", 24)
        set(value) = prefs.edit().putInt("max_messages_per_chat", value).apply()

    var activeSessionNumber: Int
        get() = prefs.getInt("active_session_number", 1)
        set(value) = prefs.edit().putInt("active_session_number", value).apply()

    fun getTasks(): MutableList<ScheduledTask> {
        val raw = prefs.getString("scheduled_tasks_json", "[]") ?: "[]"
        val list = mutableListOf<ScheduledTask>()
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(
                ScheduledTask(
                    id = o.getString("id"),
                    taskType = o.getString("taskType"),
                    target = o.optString("target", ""),
                    instruction = o.optString("instruction", ""),
                    hour = o.getInt("hour"),
                    minute = o.getInt("minute"),
                    repeatDaily = o.optBoolean("repeatDaily", true),
                    enabled = o.optBoolean("enabled", true)
                )
            )
        }
        return list
    }

    fun saveTasks(tasks: List<ScheduledTask>) {
        val arr = JSONArray()
        tasks.forEach { t ->
            arr.put(
                JSONObject().apply {
                    put("id", t.id)
                    put("taskType", t.taskType)
                    put("target", t.target)
                    put("instruction", t.instruction)
                    put("hour", t.hour)
                    put("minute", t.minute)
                    put("repeatDaily", t.repeatDaily)
                    put("enabled", t.enabled)
                }
            )
        }
        prefs.edit().putString("scheduled_tasks_json", arr.toString()).apply()
    }

    fun addTask(task: ScheduledTask) {
        val tasks = getTasks()
        tasks.add(task)
        saveTasks(tasks)
    }

    fun removeTask(id: String) {
        saveTasks(getTasks().filterNot { it.id == id })
    }
}
