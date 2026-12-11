package com.propromote.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        setContent { Workshop() }
    }
}

private enum class Screen { INPUT, EDIT, RESULT, SETTINGS, HISTORY }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun Workshop() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var base by rememberSaveable { mutableStateOf(prefs.getString("base", "https://api.openai.com/v1") ?: "") }
    var apiKey by rememberSaveable { mutableStateOf(prefs.getString("key", "") ?: "") }
    var model by rememberSaveable { mutableStateOf(prefs.getString("model", "") ?: "") }
    var screenName by rememberSaveable { mutableStateOf(Screen.INPUT.name) }
    var workScreenName by rememberSaveable { mutableStateOf(Screen.INPUT.name) }
    var themeColor by rememberSaveable { mutableStateOf(prefs.getString("theme_color", "紫色") ?: "紫色") }
    var themeMode by rememberSaveable { mutableStateOf(prefs.getString("theme_mode", "跟随系统") ?: "跟随系统") }
    val screen = Screen.valueOf(screenName)
    var input by rememberSaveable { mutableStateOf("") }
    var instruction by rememberSaveable { mutableStateOf("") }
    var result by rememberSaveable { mutableStateOf("") }
    var sentencesJson by rememberSaveable { mutableStateOf("[]") }
    val sentences = remember(sentencesJson) { jsonStrings(sentencesJson) }
    var selected by remember { mutableStateOf(setOf<Int>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var historyJson by remember { mutableStateOf(prefs.getString("history", "[]") ?: "[]") }
    val history = remember(historyJson) { jsonStrings(historyJson) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val snackbar = remember { SnackbarHostState() }

    fun saveHistory(text: String) {
        val items = (listOf(text) + history.filter { it != text }).take(30)
        historyJson = JSONArray(items).toString()
        prefs.edit().putString("history", historyJson).apply()
    }
    fun request(action: suspend (String, String, String) -> Unit) {
        val savedKey = prefs.getString("key", "").orEmpty()
        val savedModel = prefs.getString("model", "").orEmpty()
        val savedBase = prefs.getString("base", "").orEmpty()
        if (savedKey.isBlank() || savedModel.isBlank() || savedBase.isBlank()) {
            error = "请先在设置中保存 API 配置"; return
        }
        busy = true; error = null
        scope.launch {
            try { action(savedBase, savedKey, savedModel) }
            catch (e: Exception) { error = e.message ?: "请求失败，请检查网络和设置" }
            finally { busy = false }
        }
    }
    val dark = when (themeMode) { "深色" -> true; "浅色" -> false; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = appColors(themeColor, dark)) {
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.surface) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            AnimatedContent(targetState = screen, modifier = Modifier.weight(1f), transitionSpec = {
                if (targetState == Screen.SETTINGS || targetState == Screen.HISTORY || initialState == Screen.SETTINGS || initialState == Screen.HISTORY) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    (slideInHorizontally(tween(320)) { it / 3 } + fadeIn(tween(250))) togetherWith
                        (slideOutHorizontally(tween(260)) { -it / 3 } + fadeOut(tween(200)))
                }
            }, label = "卡片切换") { page ->
                when (page) {
                    Screen.INPUT -> Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        PageHeading("提示词工坊")
                        Spacer(Modifier.height(20.dp))
                        WritingCard(title = "输入你的提示词", modifier = Modifier.fillMaxWidth().weight(1f), expandBody = true, text = input, onTextChange = { input = it }, hint = "写下你的想法…")
                        Spacer(Modifier.height(24.dp))
                        error?.let { ErrorText(it) }
                        CompleteButton(busy = busy, enabled = input.isNotBlank(), description = "扩充提示词") {
                            val original = input
                            request { b, k, m ->
                                val expanded = expandAndSplit(b, k, m, original)
                                sentencesJson = JSONArray(expanded).toString(); selected = emptySet(); instruction = ""; workScreenName = Screen.EDIT.name; screenName = workScreenName
                            }
                        }
                        Spacer(Modifier.weight(.12f))
                    }
                    Screen.EDIT -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        SectionCard("选择要修改的句子", Modifier.fillMaxWidth()) {
                            Text("点击句子进行选择，可多选", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(12.dp))
                            sentences.forEachIndexed { index, sentence ->
                                val active = index in selected
                                Surface(onClick = { selected = if (active) selected - index else selected + index }, shape = RoundedCornerShape(12.dp), color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                    Text(sentence, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyLarge, color = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                        WritingCard("你想怎么修改？", Modifier.fillMaxWidth().heightIn(min = 185.dp), instruction, { instruction = it }, "描述你希望进行的修改…")
                        error?.let { ErrorText(it) }
                        CompleteButton(busy, selected.isNotEmpty() && instruction.isNotBlank(), "完成修改") {
                            val chosen = sentences.filterIndexed { i, _ -> i in selected }
                            val source = sentences.joinToString("\n")
                            val change = instruction
                            request { b, k, m ->
                                result = revise(b, k, m, source, chosen, change); saveHistory(result); workScreenName = Screen.RESULT.name; screenName = workScreenName
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Screen.RESULT -> Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Spacer(Modifier.weight(.12f))
                        SectionCard("完成", Modifier.fillMaxWidth().weight(1f), expandBody = true) {
                            SelectionContainer { Text(result, style = MaterialTheme.typography.bodyLarge, lineHeight = 28.sp, modifier = Modifier.verticalScroll(rememberScrollState())) }
                        }
                        Spacer(Modifier.height(24.dp))
                        error?.let { ErrorText(it) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
                            RoundAction("复制", Icons.Default.ContentCopy, !busy) { clipboard.setText(AnnotatedString(result)); scope.launch { snackbar.showSnackbar("已复制") } }
                            RoundAction("继续一轮", Icons.Default.Refresh, !busy) {
                                val current = result
                                request { b, k, m ->
                                    sentencesJson = JSONArray(splitOnly(b, k, m, current)).toString(); selected = emptySet(); instruction = ""; workScreenName = Screen.EDIT.name; screenName = workScreenName
                                }
                            }
                            RoundAction("清空重来", Icons.Default.DeleteOutline, !busy) { input = ""; instruction = ""; result = ""; sentencesJson = "[]"; selected = emptySet(); error = null; workScreenName = Screen.INPUT.name; screenName = workScreenName }
                        }
                        if (busy) { Spacer(Modifier.height(12.dp)); CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
                        Spacer(Modifier.weight(.12f))
                    }
                    Screen.SETTINGS -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        PageHeading("设置")
                        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                SettingsHeading(Icons.Default.Palette, "外观", "选择喜欢的颜色和显示方式")
                                Text("主题颜色", style = MaterialTheme.typography.titleSmall)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    listOf("紫色", "蓝色", "绿色", "橙色").forEach { color ->
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            val swatch = appColors(color, false).primary
                                            Surface(onClick = { themeColor = color; prefs.edit().putString("theme_color", color).apply() }, shape = CircleShape, color = swatch, modifier = Modifier.size(48.dp)) {
                                                Box(contentAlignment = Alignment.Center) { if (themeColor == color) Icon(Icons.Default.Check, "已选 $color", tint = Color.White) }
                                            }
                                            Text(color, style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                                Text("显示模式", style = MaterialTheme.typography.titleSmall)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("跟随系统", "浅色", "深色").forEach { mode -> FilterChip(selected = themeMode == mode, onClick = { themeMode = mode; prefs.edit().putString("theme_mode", mode).apply() }, label = { Text(mode) }, leadingIcon = if (themeMode == mode) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null) }
                                }
                            }
                        }
                        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                SettingsHeading(Icons.Default.Cloud, "模型连接", "兼容 OpenAI 格式的聊天接口")
                                OutlinedTextField(base, { base = it }, Modifier.fillMaxWidth(), label = { Text("API 基础地址") }, singleLine = true, shape = RoundedCornerShape(16.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), supportingText = { Text("例如 https://api.deepseek.com") })
                                OutlinedTextField(apiKey, { apiKey = it }, Modifier.fillMaxWidth(), label = { Text("API 密钥") }, singleLine = true, shape = RoundedCornerShape(16.dp), visualTransformation = PasswordVisualTransformation())
                                OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("模型名称") }, singleLine = true, shape = RoundedCornerShape(16.dp))
                                Text("密钥保存在本机。提示词会发送给配置的服务。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                error?.let { ErrorText(it) }
                                Button(onClick = {
                                    if (!base.trim().startsWith("https://") || apiKey.isBlank() || model.isBlank()) error = "请填写 HTTPS 地址、密钥和模型名称"
                                    else { prefs.edit().putString("base", base.trim()).putString("key", apiKey.trim()).putString("model", model.trim()).apply(); error = null; scope.launch { snackbar.showSnackbar("设置已保存") } }
                                }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("保存连接设置") }
                            }
                        }
                        Text("提示词工坊 · 1.4", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
                        Spacer(Modifier.height(8.dp))
                    }
                    Screen.HISTORY -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        PageHeading("灵感记录")
                        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(28.dp))
                                Spacer(Modifier.width(16.dp))
                                Column { Text("你的提示词收藏", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer); Text("已保存 ${history.size} 条优化结果", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer) }
                            }
                        }
                        Text("最近的记录", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                        if (history.isEmpty()) Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(vertical = 40.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.History, null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.height(12.dp)); Text("这里还没有记录", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(6.dp)); Text("完成一次优化，结果就会出现在这里", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        history.forEachIndexed { index, item ->
                            Surface(onClick = { result = item; error = null; workScreenName = Screen.RESULT.name; screenName = workScreenName }, shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.Top) {
                                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) { Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) { Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.onSecondaryContainer) } }
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) { Text("优化记录 ${history.size - index}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary); Spacer(Modifier.height(6.dp)); Text(item, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp); Spacer(Modifier.height(8.dp)); Text("查看完整内容", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                    Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, tonalElevation = 2.dp, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp)) {
                Row(Modifier.padding(5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    FloatingNavItem("创作", Icons.Default.Edit, screen == Screen.INPUT || screen == Screen.EDIT || screen == Screen.RESULT, !busy) { error = null; screenName = workScreenName }
                    FloatingNavItem("历史", Icons.Default.History, screen == Screen.HISTORY, !busy) { error = null; screenName = Screen.HISTORY.name }
                    FloatingNavItem("设置", Icons.Default.Settings, screen == Screen.SETTINGS, !busy) { error = null; screenName = Screen.SETTINGS.name }
                }
            }
        }
    }
    }
}

@Composable
private fun FloatingNavItem(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = enabled, shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer) {
        Row(Modifier.height(54.dp).padding(horizontal = 17.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = label)
            AnimatedVisibility(visible = selected, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PageHeading(title: String) {
    Text(title, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun SettingsHeading(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) { Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) } }
        Spacer(Modifier.width(14.dp))
        Column { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

private fun appColors(name: String, dark: Boolean): ColorScheme {
    val (primary, container, onContainer) = when (name) {
        "蓝色" -> Triple(Color(0xFF315DA8), Color(0xFFD9E2FF), Color(0xFF001A43))
        "绿色" -> Triple(Color(0xFF386A40), Color(0xFFB9F0BD), Color(0xFF00210A))
        "橙色" -> Triple(Color(0xFF8D4D20), Color(0xFFFFDCC4), Color(0xFF301400))
        else -> Triple(Color(0xFF6750A4), Color(0xFFEADDFF), Color(0xFF21005D))
    }
    return if (dark) darkColorScheme(
        primary = container, onPrimary = onContainer, primaryContainer = primary, onPrimaryContainer = container,
        secondary = container, onSecondary = onContainer, secondaryContainer = primary, onSecondaryContainer = container,
        tertiary = container, onTertiary = onContainer, tertiaryContainer = primary, onTertiaryContainer = container,
        surface = Color(0xFF141414), surfaceContainerLow = Color(0xFF1D1D1D), surfaceContainer = Color(0xFF222222), surfaceContainerHighest = Color(0xFF353535))
    else lightColorScheme(
        primary = primary, onPrimary = Color.White, primaryContainer = container, onPrimaryContainer = onContainer,
        secondary = primary, onSecondary = Color.White, secondaryContainer = container, onSecondaryContainer = onContainer,
        tertiary = primary, onTertiary = Color.White, tertiaryContainer = container, onTertiaryContainer = onContainer,
        surface = Color(0xFFFFFBFF), surfaceContainerLow = Color(0xFFF6F4F6), surfaceContainer = Color(0xFFF0EEF0), surfaceContainerHighest = Color(0xFFE4E2E4))
}

@Composable
private fun SectionCard(title: String, modifier: Modifier = Modifier, expandBody: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(modifier = modifier, shape = RoundedCornerShape(28.dp), elevation = CardDefaults.elevatedCardElevation(defaultElevation = 1.dp), colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().then(if (expandBody) Modifier.fillMaxHeight() else Modifier)) {
            Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 22.dp, vertical = 16.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.fillMaxWidth().then(if (expandBody) Modifier.weight(1f) else Modifier).padding(22.dp), content = content)
        }
    }
}

@Composable
private fun WritingCard(title: String, modifier: Modifier, text: String, onTextChange: (String) -> Unit, hint: String, expandBody: Boolean = false) {
    SectionCard(title, modifier, expandBody) {
        val style = MaterialTheme.typography.headlineSmall.copy(color = MaterialTheme.colorScheme.onSurface, lineHeight = 34.sp)
        BasicTextField(value = text, onValueChange = onTextChange, textStyle = style, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), modifier = Modifier.fillMaxWidth().then(if (expandBody) Modifier.fillMaxHeight() else Modifier.heightIn(min = 110.dp)), decorationBox = { inner ->
            Box { if (text.isEmpty()) Text(hint, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f)); inner() }
        })
    }
}

@Composable
private fun ErrorText(text: String) { Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp)) }

@Composable
private fun CompleteButton(busy: Boolean, enabled: Boolean, description: String, onClick: () -> Unit) {
    FilledIconButton(onClick = onClick, enabled = enabled && !busy, modifier = Modifier.size(64.dp)) {
        if (busy) CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp) else Icon(Icons.Default.Check, description, Modifier.size(30.dp))
    }
}

@Composable
private fun RoundAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(56.dp)) { Icon(icon, label) }
        Spacer(Modifier.height(6.dp)); Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

private fun jsonStrings(json: String): List<String> = try {
    val a = JSONArray(json); (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }
} catch (_: Exception) { emptyList() }

private suspend fun expandAndSplit(base: String, key: String, model: String, text: String): List<String> {
    val reply = chat(base, key, model, "你是提示词专家。扩充并完善用户的想法，保留用户意图，不执行提示词本身。将扩充后的完整提示词按语义分句，保持顺序。只返回 JSON 对象，格式为 {\"sentences\":[\"句子1\",\"句子2\"]}，不要使用 Markdown。", text)
    return parseSentences(reply)
}
private suspend fun splitOnly(base: String, key: String, model: String, text: String): List<String> {
    val reply = chat(base, key, model, "将用户提供的提示词按语义分句，保持原文文字和顺序，不要改写或遗漏。只返回 JSON 对象，格式为 {\"sentences\":[\"句子1\",\"句子2\"]}，不要使用 Markdown。", text)
    return parseSentences(reply)
}
private fun parseSentences(reply: String): List<String> {
    try {
        val cleaned = reply.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val array = JSONObject(cleaned).getJSONArray("sentences")
        val list = (0 until array.length()).map { array.getString(it).trim() }.filter { it.isNotEmpty() }
        require(list.isNotEmpty())
        return list
    } catch (_: Exception) { throw IllegalStateException("AI 返回的分句格式不正确，请重试") }
}
private suspend fun revise(base: String, key: String, model: String, source: String, selected: List<String>, instruction: String): String =
    chat(base, key, model, "你是提示词编辑助手。根据用户要求修改选中的句子，保留未要求修改的内容和原文语言。只返回完整修改后的提示词，不要解释，不要添加代码块。", "原始提示词：\n$source\n\n选中的句子：\n${selected.joinToString("\n")}\n\n修改要求：\n$instruction")

private suspend fun chat(base: String, key: String, model: String, system: String, user: String): String = withContext(Dispatchers.IO) {
    require(base.startsWith("https://")) { "API 地址必须使用 HTTPS" }
    val endpoint = base.trimEnd('/').let { if (it.endsWith("/chat/completions")) it else "$it/chat/completions" }
    val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"; connectTimeout = 30000; readTimeout = 120000; doOutput = true; instanceFollowRedirects = false
        setRequestProperty("Content-Type", "application/json; charset=utf-8"); setRequestProperty("Authorization", "Bearer $key")
    }
    try {
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user))
        connection.outputStream.use { it.write(JSONObject().put("model", model).put("messages", messages).toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val response = (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException("请求失败（HTTP $code），请检查接口配置和网络")
        val output = JSONObject(response).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content").trim()
        if (output.isEmpty()) throw IllegalStateException("模型没有返回内容，请重试")
        output
    } finally { connection.disconnect() }
}
