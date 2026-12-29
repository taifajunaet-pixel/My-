package com.personal.geminiagent

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.geminiagent.agent.AgentOrchestrator
import com.personal.geminiagent.ai.AiChatClient
import com.personal.geminiagent.data.ChatMessage
import com.personal.geminiagent.data.LocalStore
import com.personal.geminiagent.data.ScheduledTask
import com.personal.geminiagent.scheduler.TaskScheduler
import com.personal.geminiagent.service.AgentAccessibilityService
import com.personal.geminiagent.voice.VoiceAssistantManager
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var store: LocalStore
    private lateinit var aiClient: AiChatClient
    private lateinit var orchestrator: AgentOrchestrator
    private lateinit var voiceManager: VoiceAssistantManager

    private val micPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = LocalStore(this)
        aiClient = AiChatClient(store)
        orchestrator = AgentOrchestrator(this, store)

        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)

        val initialPrompt = intent?.getStringExtra("scheduled_prompt").orEmpty()

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF4F8CFF),
                    secondary = Color(0xFF2DD4BF),
                    background = Color(0xFF0E1117),
                    surface = Color(0xFF161B22)
                )
            ) {
                AgentAppScreen(initialScheduledPrompt = initialPrompt)
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun AgentAppScreen(initialScheduledPrompt: String) {
        val scope = rememberCoroutineScope()
        var activeTab by remember { mutableIntStateOf(0) }
        var statusText by remember { mutableStateOf("প্রস্তুত — কথা বলুন বা লিখুন") }
        var inputText by remember { mutableStateOf("") }
        var sessionNum by remember { mutableIntStateOf(aiClient.getSessionNumber()) }
        var messages by remember { mutableStateOf(listOf<ChatMessage>()) }
        var tasks by remember { mutableStateOf(store.getTasks().toList()) }
        var isSending by remember { mutableStateOf(false) }

        DisposableEffect(Unit) {
            voiceManager = VoiceAssistantManager(
                context = this@MainActivity,
                onResult = { spoken ->
                    statusText = "আপনি বললেন: $spoken"
                    scope.launch {
                        sendToAgent(spoken) { updated, status, sNum ->
                            messages = updated
                            statusText = status
                            sessionNum = sNum
                            tasks = store.getTasks().toList()
                        }
                    }
                },
                onStatus = { statusText = it }
            )
            onDispose { voiceManager.release() }
        }

        LaunchedEffect(initialScheduledPrompt) {
            if (initialScheduledPrompt.isNotBlank()) {
                sendToAgent(initialScheduledPrompt) { updated, status, sNum ->
                    messages = updated
                    statusText = status
                    sessionNum = sNum
                    tasks = store.getTasks().toList()
                }
            }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Personal AI Agent", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text(
                                "Chat #$sessionNum • ${store.provider.uppercase()} • No Server",
                                fontSize = 11.sp,
                                color = Color(0xFF9CA3AF)
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            aiClient.startNewChat()
                            sessionNum = aiClient.getSessionNumber()
                            messages = emptyList()
                            statusText = "নতুন চ্যাট সেশন (#$sessionNum) শুরু হয়েছে"
                        }) {
                            Icon(Icons.Default.AddComment, contentDescription = "New Chat")
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        icon = { Icon(Icons.Default.Mic, contentDescription = null) },
                        label = { Text("Agent") }
                    )
                    NavigationBarItem(
                        selected = activeTab == 1,
                        onClick = {
                            tasks = store.getTasks().toList()
                            activeTab = 1
                        },
                        icon = { Icon(Icons.Default.Schedule, contentDescription = null) },
                        label = { Text("Tasks") }
                    )
                    NavigationBarItem(
                        selected = activeTab == 2,
                        onClick = { activeTab = 2 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                        label = { Text("Setup") }
                    )
                }
            }
        ) { padding ->
            Box(modifier = Modifier.padding(padding).fillMaxSize()) {
                when (activeTab) {
                    0 -> ChatTab(
                        messages = messages,
                        statusText = statusText,
                        inputText = inputText,
                        isSending = isSending,
                        onInputChange = { inputText = it },
                        onMicClick = { voiceManager.startListening(store.voiceLanguage) },
                        onSendClick = {
                            val text = inputText.trim()
                            if (text.isNotEmpty() && !isSending) {
                                inputText = ""
                                isSending = true
                                scope.launch {
                                    sendToAgent(text) { updated, status, sNum ->
                                        messages = updated
                                        statusText = status
                                        sessionNum = sNum
                                        tasks = store.getTasks().toList()
                                    }
                                    isSending = false
                                }
                            }
                        }
                    )
                    1 -> TasksTab(
                        tasks = tasks,
                        onDelete = { task ->
                            TaskScheduler.cancelTask(this@MainActivity, task.id)
                            store.removeTask(task.id)
                            tasks = store.getTasks().toList()
                        }
                    )
                    2 -> SetupTab()
                }
            }
        }
    }

    private suspend fun sendToAgent(
        userText: String,
        onUpdate: (List<ChatMessage>, String, Int) -> Unit
    ) {
        val screenInfo = AgentAccessibilityService.instance?.dumpScreenSummary().orEmpty()
        val response = aiClient.sendMessage(userText, screenInfo)
        var status = if (response.switchedChat) {
            "লিমিট/কনটেক্সট পূর্ণ হওয়ায় অটোমেটিক নতুন চ্যাটে (#${response.sessionNumber}) শিফট হয়েছে"
        } else {
            "উত্তর সম্পন্ন"
        }
        if (response.actionJson != null) {
            val actionResult = orchestrator.executeAction(response.actionJson)
            status = actionResult
        }
        if (store.autoSpeakReplies) {
            voiceManager.speak(response.replyText, store.voiceLanguage)
        }
        onUpdate(aiClient.getHistory(), status, response.sessionNumber)
    }

    @Composable
    fun ChatTab(
        messages: List<ChatMessage>,
        statusText: String,
        inputText: String,
        isSending: Boolean,
        onInputChange: (String) -> Unit,
        onMicClick: () -> Unit,
        onSendClick: () -> Unit
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Surface(
                color = Color(0xFF1F2937),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = statusText,
                    modifier = Modifier.padding(10.dp),
                    fontSize = 12.sp,
                    color = Color(0xFF93C5FD)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                items(messages) { msg ->
                    val isUser = msg.role == "user"
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            color = if (isUser) Color(0xFF2563EB) else Color(0xFF1F2937),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(
                                text = msg.text.substringBefore("\n\n[CURRENT_SCREEN_ELEMENTS]"),
                                modifier = Modifier.padding(12.dp).widthIn(max = 280.dp),
                                color = Color.White,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            ) {
                FloatingActionButton(
                    onClick = onMicClick,
                    containerColor = Color(0xFF2DD4BF),
                    contentColor = Color.Black,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = "Speak")
                }
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedTextField(
                    value = inputText,
                    onValueChange = onInputChange,
                    placeholder = { Text("বলুন বা লিখুন...", fontSize = 13.sp) },
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(onClick = onSendClick, enabled = !isSending) {
                    Icon(Icons.Default.Send, contentDescription = "Send", tint = Color(0xFF4F8CFF))
                }
            }
        }
    }

    @Composable
    fun TasksTab(tasks: List<ScheduledTask>, onDelete: (ScheduledTask) -> Unit) {
        Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
            Text("সেভ করা অটোমেটেড টাস্কসমূহ (লোকাল)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(modifier = Modifier.height(10.dp))
            if (tasks.isEmpty()) {
                Text(
                    "এখনো কোনো টাস্ক নেই। Agent ট্যাবে যেকোনো দৈনিক কাজের নির্দেশনা ভয়েসে বলুন বা লিখুন।",
                    color = Color(0xFF9CA3AF),
                    fontSize = 13.sp
                )
            } else {
                LazyColumn {
                    items(tasks) { task ->
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF1F2937))
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp).fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        String.format("%02d:%02d • %s", task.hour, task.minute, task.taskType.uppercase()),
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF2DD4BF)
                                    )
                                    Text(task.target, fontSize = 13.sp)
                                    Text(task.instruction, fontSize = 12.sp, color = Color(0xFFD1D5DB))
                                }
                                IconButton(onClick = { onDelete(task) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFF87171))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun SetupTab() {
        var provider by remember { mutableStateOf(store.provider) }
        var geminiKey by remember { mutableStateOf(store.geminiApiKey) }
        var openaiKey by remember { mutableStateOf(store.openaiApiKey) }
        var autoSpeak by remember { mutableStateOf(store.autoSpeakReplies) }
        var savedMsg by remember { mutableStateOf("") }

        Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
            Text("সেটিংস ও পারমিশন (সার্ভার ছাড়াই)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(modifier = Modifier.height(10.dp))

            Row {
                FilterChip(
                    selected = provider == "gemini",
                    onClick = { provider = "gemini"; store.provider = "gemini" },
                    label = { Text("Gemini") }
                )
                Spacer(modifier = Modifier.width(8.dp))
                FilterChip(
                    selected = provider == "openai",
                    onClick = { provider = "openai"; store.provider = "openai" },
                    label = { Text("ChatGPT") }
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = geminiKey,
                onValueChange = { geminiKey = it },
                label = { Text("Gemini API Key (ফ্রি Google AI Studio)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = openaiKey,
                onValueChange = { openaiKey = it },
                label = { Text("OpenAI / ChatGPT API Key (ঐচ্ছিক)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = autoSpeak, onCheckedChange = {
                    autoSpeak = it
                    store.autoSpeakReplies = it
                })
                Text("উত্তর ভয়েসে পড়ে শোনান (TTS)")
            }

            Button(
                onClick = {
                    store.geminiApiKey = geminiKey
                    store.openaiApiKey = openaiKey
                    savedMsg = "সেভ হয়েছে! (শুধু আপনার ফোনে লোকালি সংরক্ষিত)"
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("API Key সেভ করুন")
            }
            if (savedMsg.isNotEmpty()) {
                Text(savedMsg, color = Color(0xFF2DD4BF), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            }

            Spacer(modifier = Modifier.height(16.dp))
            Text("প্রয়োজনীয় পারমিশনসমূহ:", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Spacer(modifier = Modifier.height(8.dp))

            val accOn = AgentAccessibilityService.isRunning()
            OutlinedButton(
                onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (accOn) "✓ Accessibility চালু আছে" else "১. Accessibility (স্ক্রিন কন্ট্রোল) চালু করুন")
            }
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedButton(
                onClick = {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("২. Display Over Other Apps চালু করুন")
            }
            Spacer(modifier = Modifier.height(6.dp))
            OutlinedButton(
                onClick = { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("৩. Battery Optimization বন্ধ করুন (অটো টাস্কের জন্য)")
            }
        }
    }
}
