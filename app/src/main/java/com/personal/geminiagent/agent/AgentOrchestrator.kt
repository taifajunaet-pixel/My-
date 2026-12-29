package com.personal.geminiagent.agent

import android.content.Context
import android.content.Intent
import com.personal.geminiagent.data.LocalStore
import com.personal.geminiagent.data.ScheduledTask
import com.personal.geminiagent.scheduler.TaskScheduler
import com.personal.geminiagent.service.AgentAccessibilityService
import org.json.JSONObject

class AgentOrchestrator(
    private val context: Context,
    private val store: LocalStore
) {
    private fun resolvePackage(appQuery: String): String? {
        val pm = context.packageManager
        // Direct package name check
        if (pm.getLaunchIntentForPackage(appQuery) != null) return appQuery
        // Search installed launcher apps by display label
        val mainIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(mainIntent, 0)
        return apps.firstOrNull {
            it.loadLabel(pm).toString().contains(appQuery, ignoreCase = true)
        }?.activityInfo?.packageName
    }

    fun executeAction(json: JSONObject): String {
        val action = json.optString("action", "")
        val svc = AgentAccessibilityService.instance

        return when (action) {
            "open_app" -> {
                val appName = json.optString("app")
                val pkg = resolvePackage(appName)
                val launch = pkg?.let { context.packageManager.getLaunchIntentForPackage(it) }
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launch)
                    "$appName খোলা হয়েছে।"
                } else {
                    "$appName অ্যাপটি খুঁজে পাওয়া যায়নি।"
                }
            }
            "schedule_daily_task" -> {
                val task = ScheduledTask(
                    taskType = json.optString("task_type", "prompt"),
                    target = json.optString("target", "Daily Task"),
                    instruction = json.optString("instruction"),
                    hour = json.optInt("hour", 9),
                    minute = json.optInt("minute", 0),
                    repeatDaily = true,
                    enabled = true
                )
                store.addTask(task)
                TaskScheduler.scheduleTask(context, task)
                val formatted = String.format("%02d:%02d", task.hour, task.minute)
                "প্রতিদিন $formatted সময়ে টাস্কটি সেট হয়েছে।"
            }
            "tap_text" -> {
                val ok = svc?.clickByText(json.optString("text")) == true
                if (ok) "বাটনে ক্লিক করা হয়েছে।" else "স্ক্রিনে ওই টেক্সট পাওয়া যায়নি।"
            }
            "tap_xy" -> {
                val ok = svc?.tapAt(json.optDouble("x").toFloat(), json.optDouble("y").toFloat()) == true
                if (ok) "স্ক্রিনে ট্যাপ করা হয়েছে।" else "Accessibility চালু নেই।"
            }
            "type_text" -> {
                val ok = svc?.typeIntoFocused(json.optString("text")) == true
                if (ok) "টেক্সট লেখা হয়েছে।" else "কোনো ইনপুট বক্স ফোকাসে নেই।"
            }
            "scroll" -> {
                val ok = svc?.scrollScreen(json.optString("direction", "down")) == true
                if (ok) "স্ক্রোল করা হয়েছে।" else "Accessibility চালু নেই।"
            }
            "go_home" -> {
                svc?.pressHome()
                "হোম স্ক্রিনে ফিরে গিয়েছি।"
            }
            "go_back" -> {
                svc?.pressBack()
                "পেছনে ফিরে গিয়েছি।"
            }
            "read_screen" -> {
                svc?.dumpScreenSummary()?.take(300) ?: "Accessibility চালু নেই।"
            }
            "list_tasks" -> {
                val tasks = store.getTasks()
                if (tasks.isEmpty()) "কোনো সেভ করা টাস্ক নেই।"
                else tasks.joinToString("\n") {
                    String.format("• %02d:%02d - %s (%s)", it.hour, it.minute, it.target, it.instruction)
                }
            }
            "cancel_task" -> {
                val id = json.optString("id")
                TaskScheduler.cancelTask(context, id)
                store.removeTask(id)
                "টাস্কটি বাতিল করা হয়েছে।"
            }
            else -> "অজানা অ্যাকশন: $action"
        }
    }
}
