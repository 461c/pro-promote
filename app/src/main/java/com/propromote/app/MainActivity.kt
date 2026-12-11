package com.propromote.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = lightColorScheme()) { App() } }
    }
}

private enum class Step { INPUT, EDIT, RESULT }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun App() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var base by rememberSaveable { mutableStateOf(prefs.getString("base", "https://api.openai.com/v1") ?: "") }
    var key by rememberSaveable { mutableStateOf(prefs.getString("key", "") ?: "") }
    var model by rememberSaveable { mutableStateOf(prefs.getString("model", "") ?: "") }
    var settings by rememberSaveable { mutableStateOf(false) }
    var stepName by rememberSaveable { mutableStateOf(Step.INPUT.name) }
    val step = Step.valueOf(stepName)
    var prompt by rememberSaveable { mutableStateOf("") }
    var instruction by rememberSaveable { mutableStateOf("") }
    var result by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<Int>()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val snackbar = remember { SnackbarHostState() }
    val sentences = remember(prompt) { splitSentences(prompt) }
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(if (settings) "设置" else "提示词工坊") },
                navigationIcon = { if (settings) IconButton(onClick = { settings = false }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
                actions = { if (!settings) IconButton(onClick = { settings = true }) { Icon(Icons.Default.Settings, "设置") } })
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        AnimatedContent(targetState = settings, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "页面切换", modifier = Modifier.padding(padding)) { showingSettings ->
            if (showingSettings) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("连接你的模型", style = MaterialTheme.typography.headlineSmall)
                    Text("配置兼容 OpenAI 的聊天补全接口。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(base, { base = it }, Modifier.fillMaxWidth(), label = { Text("API 基础地址") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), supportingText = { Text("例如 https://api.openai.com/v1") })
                    OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth(), label = { Text("API 密钥") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("模型名称") }, singleLine = true)
                    Text("密钥保存在本机应用私有存储中。优化时，提示词和修改要求会发送给所配置的服务。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = {
                        if (!base.trim().startsWith("https://") || key.isBlank() || model.isBlank()) { error = "请填写 HTTPS 地址、密钥和模型名称" } else {
                            prefs.edit().putString("base", base.trim()).putString("key", key.trim()).putString("model", model.trim()).apply()
                            error = null; settings = false; scope.launch { snackbar.showSnackbar("设置已保存") }
                        }
                    }, modifier = Modifier.fillMaxWidth()) { Text("保存设置") }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            } else {
                Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp)) {
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(progress = { (step.ordinal + 1) / 3f }, modifier = Modifier.fillMaxWidth(), strokeCap = androidx.compose.ui.graphics.StrokeCap.Round)
                    Spacer(Modifier.height(12.dp))
                    Text("${step.ordinal + 1} / 3", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    AnimatedContent(targetState = step, modifier = Modifier.weight(1f), transitionSpec = {
                        if (targetState.ordinal > initialState.ordinal) (slideInHorizontally(tween(350)) { it / 3 } + fadeIn()) togetherWith (slideOutHorizontally(tween(300)) { -it / 3 } + fadeOut())
                        else (slideInHorizontally(tween(350)) { -it / 3 } + fadeIn()) togetherWith (slideOutHorizontally(tween(300)) { it / 3 } + fadeOut())
                    }, label = "步骤切换") { current ->
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            when (current) {
                                Step.INPUT -> {
                                    Text("写下你的提示词", style = MaterialTheme.typography.headlineMedium)
                                    Text("从一个想法开始，接下来选择想要改进的部分。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    ElevatedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
                                        OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth().heightIn(min = 260.dp).padding(16.dp), label = { Text("原始提示词") }, placeholder = { Text("在这里输入或粘贴提示词…") })
                                    }
                                    Button(onClick = { selected = emptySet(); error = null; stepName = Step.EDIT.name }, enabled = prompt.isNotBlank(), modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("完成，选择句子") ; Spacer(Modifier.width(8.dp)); Icon(Icons.Default.ArrowForward, null) }
                                }
                                Step.EDIT -> {
                                    Text("告诉我怎么改", style = MaterialTheme.typography.headlineMedium)
                                    Text("点击选择一个或多个句子。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    ElevatedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
                                        Column(Modifier.padding(20.dp)) {
                                            Text("选择要修改的句子", style = MaterialTheme.typography.titleMedium)
                                            Spacer(Modifier.height(8.dp))
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                sentences.forEachIndexed { index, sentence ->
                                                    FilterChip(selected = index in selected, onClick = { selected = if (index in selected) selected - index else selected + index }, label = { Text(sentence) }, leadingIcon = if (index in selected) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null)
                                                }
                                            }
                                        }
                                    }
                                    ElevatedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
                                        OutlinedTextField(instruction, { instruction = it }, Modifier.fillMaxWidth().heightIn(min = 150.dp).padding(16.dp), label = { Text("希望如何修改？") }, placeholder = { Text("例如：让语气更清晰，补充具体的输出格式") })
                                    }
                                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                    Button(onClick = {
                                        if (prefs.getString("key", "").isNullOrBlank() || prefs.getString("model", "").isNullOrBlank()) { error = "请先在设置中保存 API 配置" }
                                        else {
                                            loading = true; error = null
                                            val chosen = sentences.filterIndexed { i, _ -> i in selected }
                                            val savedBase = prefs.getString("base", "") ?: ""
                                            val savedKey = prefs.getString("key", "") ?: ""
                                            val savedModel = prefs.getString("model", "") ?: ""
                                            scope.launch {
                                                try { result = optimize(savedBase, savedKey, savedModel, prompt, chosen, instruction); stepName = Step.RESULT.name }
                                                catch (e: Exception) { error = e.message ?: "请求失败，请检查网络和设置" }
                                                finally { loading = false }
                                            }
                                        }
                                    }, enabled = selected.isNotEmpty() && instruction.isNotBlank() && !loading, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                                        if (loading) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Spacer(Modifier.width(12.dp)); Text("正在优化…") } else Text("完成，开始优化")
                                    }
                                    TextButton(onClick = { stepName = Step.INPUT.name }, enabled = !loading, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("返回修改原文") }
                                }
                                Step.RESULT -> {
                                    Text("优化完成", style = MaterialTheme.typography.headlineMedium)
                                    Text("看看新的表达，也可以继续打磨。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    ElevatedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) { Column(Modifier.padding(24.dp)) { Text("优化后的提示词", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary); Spacer(Modifier.height(16.dp)); SelectionContainerText(result) } }
                                    Button(onClick = { clipboard.setText(AnnotatedString(result)); scope.launch { snackbar.showSnackbar("已复制") } }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(8.dp)); Text("复制") }
                                    OutlinedButton(onClick = { prompt = result; instruction = ""; selected = emptySet(); error = null; stepName = Step.EDIT.name }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(8.dp)); Text("继续再来一轮") }
                                    TextButton(onClick = { prompt = ""; result = ""; instruction = ""; selected = emptySet(); error = null; stepName = Step.INPUT.name }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.DeleteOutline, null); Spacer(Modifier.width(8.dp)); Text("清空重新开始") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionContainerText(text: String) { androidx.compose.foundation.text.selection.SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge) } }

private fun splitSentences(text: String): List<String> = Regex("[^。！？!?；;\\n]+[。！？!?；;]*|[^\\n]+")
    .findAll(text).map { it.value.trim() }.filter { it.isNotEmpty() }.toList()

private suspend fun optimize(base: String, key: String, model: String, prompt: String, selected: List<String>, instruction: String): String = withContext(Dispatchers.IO) {
    require(base.startsWith("https://")) { "API 地址必须使用 HTTPS" }
    val endpoint = base.trimEnd('/').let { if (it.endsWith("/chat/completions")) it else "$it/chat/completions" }
    val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"; connectTimeout = 30000; readTimeout = 120000; doOutput = true
        instanceFollowRedirects = false
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        setRequestProperty("Authorization", "Bearer $key")
    }
    try {
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", "你是提示词编辑助手。根据用户要求修改选中的句子，保留未要求修改的内容和原文语言。只返回完整修改后的提示词，不要解释，不要添加代码块。"))
            .put(JSONObject().put("role", "user").put("content", "原始提示词：\n$prompt\n\n选中的句子：\n${selected.joinToString("\n")}\n\n修改要求：\n$instruction"))
        val body = JSONObject().put("model", model).put("messages", messages).toString()
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val response = (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException("请求失败（HTTP $code），请检查接口配置和网络")
        val output = JSONObject(response).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content").trim()
        if (output.isEmpty()) throw IllegalStateException("模型没有返回内容，请重试")
        output
    } finally { connection.disconnect() }
}
