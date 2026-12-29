package com.personal.geminiagent.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.personal.geminiagent.MainActivity
import com.personal.geminiagent.data.ScheduledTask

class ScheduledTaskReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra("task_id") ?: return
        val taskType = intent.getStringExtra("task_type") ?: "prompt"
        val target = intent.getStringExtra("target").orEmpty()
        val instruction = intent.getStringExtra("instruction").orEmpty()
        val hour = intent.getIntExtra("hour", 9)
        val minute = intent.getIntExtra("minute", 0)
        val repeatDaily = intent.getBooleanExtra("repeat_daily", true)

        when (taskType) {
            "open_app" -> {
                val launch = context.packageManager.getLaunchIntentForPackage(target)
                launch?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (launch != null) context.startActivity(launch)
            }
            else -> {
                // Launch the Personal AI Agent with the scheduled prompt/instruction
                val agentIntent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("scheduled_prompt", instruction)
                }
                context.startActivity(agentIntent)
            }
        }

        // Re-schedule for tomorrow if repeatDaily is enabled
        if (repeatDaily) {
            TaskScheduler.scheduleTask(
                context,
                ScheduledTask(
                    id = taskId,
                    taskType = taskType,
                    target = target,
                    instruction = instruction,
                    hour = hour,
                    minute = minute,
                    repeatDaily = true,
                    enabled = true
                )
            )
        }
    }
}
