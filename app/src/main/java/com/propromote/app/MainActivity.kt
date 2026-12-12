package com.propromote.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import java.util.UUID
import java.util.Date
import java.util.Locale
import java.text.SimpleDateFormat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Workshop() }
    }
}

private val LocalCardHeaderColor = staticCompositionLocalOf { Color.Unspecified }
private val LocalIconTileStrength = staticCompositionLocalOf { 0f }

private enum class Screen { INPUT, EDIT, RESULT, SETTINGS, HISTORY, HISTORY_DETAIL }

private data class Revision(val instruction: String, val text: String)
private data class HistoryEntry(val id: String, val original: String, val expanded: String, val revisions: List<Revision>, val legacy: Boolean = false, val createdAt: Long? = null) {
    val preview: String get() = revisions.lastOrNull()?.text ?: expanded
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun Workshop() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var base by rememberSaveable { mutableStateOf(prefs.getString("base", "https://api.openai.com/v1") ?: "") }
    var apiKey by rememberSaveable { mutableStateOf(prefs.getString("key", "") ?: "") }
    var extraJson by rememberSaveable { mutableStateOf(prefs.getString("extra_json", "{}") ?: "{}") }
    var model by rememberSaveable { mutableStateOf(prefs.getString("model", "") ?: "") }
    var screenName by rememberSaveable { mutableStateOf(Screen.INPUT.name) }
    var workScreenName by rememberSaveable { mutableStateOf(Screen.INPUT.name) }
    var themeColor by rememberSaveable { mutableStateOf(prefs.getString("theme_color", "系统") ?: "系统") }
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
    val history = remember(historyJson) { parseHistory(historyJson) }
    val historyScrollState = rememberScrollState()
    var currentHistoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailHistoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    BackHandler(enabled = screen == Screen.HISTORY_DETAIL) { screenName = Screen.HISTORY.name }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val snackbar = remember { SnackbarHostState() }

    fun saveHistory(items: List<HistoryEntry>) {
        historyJson = historyToJson(items.take(30)).toString()
        prefs.edit().putString("history", historyJson).apply()
    }
    fun startHistory(original: String, expanded: String) {
        val entry = HistoryEntry(UUID.randomUUID().toString(), original, expanded, emptyList(), createdAt = System.currentTimeMillis())
        currentHistoryId = entry.id
        saveHistory(listOf(entry) + history)
    }
    fun addRevision(instruction: String, text: String) {
        val entry = history.firstOrNull { it.id == currentHistoryId }
        if (entry != null) {
            saveHistory(listOf(entry.copy(revisions = entry.revisions + Revision(instruction, text))) + history.filterNot { it.id == entry.id })
        } else {
            val replacement = HistoryEntry(UUID.randomUUID().toString(), input, sentences.joinToString("\n"), listOf(Revision(instruction, text)), createdAt = System.currentTimeMillis())
            currentHistoryId = replacement.id
            saveHistory(listOf(replacement) + history)
        }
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
    val baseColors = if (themeColor == "系统" && Build.VERSION.SDK_INT >= 31) { if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context) } else appColors(themeColor, dark)
    val colorScheme = if (dark) baseColors.copy(surface = Color.Black, background = Color.Black) else baseColors.copy(surfaceContainerLow = lerp(baseColors.surfaceContainerLow, baseColors.primary, .025f))
    val activity = context as? ComponentActivity
    SideEffect {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !dark
            WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !dark
            if (Build.VERSION.SDK_INT >= 29) window.isStatusBarContrastEnforced = false
        }
    }
    MaterialTheme(colorScheme = colorScheme) {
    CompositionLocalProvider(
        LocalCardHeaderColor provides if (dark) colorScheme.primaryContainer else lerp(colorScheme.primaryContainer, colorScheme.primary, .08f),
        LocalIconTileStrength provides if (dark) .12f else .18f
    ) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.surface) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            AnimatedContent(targetState = screen, modifier = Modifier.fillMaxSize(), transitionSpec = {
                if (initialState == Screen.HISTORY && targetState == Screen.HISTORY_DETAIL) {
                    (slideInHorizontally(tween(160)) { it / 3 } + fadeIn(tween(140))) togetherWith
                        (slideOutHorizontally(tween(160)) { -it / 3 } + fadeOut(tween(140)))
                } else if (initialState == Screen.HISTORY_DETAIL && targetState == Screen.HISTORY) {
                    (slideInHorizontally(tween(160)) { -it / 3 } + fadeIn(tween(140))) togetherWith
                        (slideOutHorizontally(tween(160)) { it / 3 } + fadeOut(tween(140)))
                } else if (targetState == Screen.SETTINGS || targetState == Screen.HISTORY || initialState == Screen.SETTINGS || initialState == Screen.HISTORY || targetState == Screen.HISTORY_DETAIL || initialState == Screen.HISTORY_DETAIL) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    (slideInHorizontally(tween(320)) { it / 3 } + fadeIn(tween(250))) togetherWith
                        (slideOutHorizontally(tween(260)) { -it / 3 } + fadeOut(tween(200)))
                }
            }, label = "卡片切换") { page ->
                when (page) {
                    Screen.INPUT -> Column(Modifier.fillMaxSize().padding(bottom = if (keyboardVisible) 0.dp else 84.dp).padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        PageHeading("提示词工坊")
                        Spacer(Modifier.height(20.dp))
                        WritingCard(title = "输入你的提示词", modifier = Modifier.fillMaxWidth().weight(1f), expandBody = true, text = input, onTextChange = { input = it }, hint = "写下你的想法…")
                        Spacer(Modifier.height(24.dp))
                        error?.let { ErrorText(it) }
                        CompleteButton(busy = busy, enabled = input.isNotBlank(), description = "扩充") {
                            val original = input
                            request { b, k, m ->
                                val expanded = expandAndSplit(b, k, m, original, prefs.getString("extra_json", "{}") ?: "{}")
                                startHistory(original, expanded.joinToString("\n"))
                                sentencesJson = JSONArray(expanded).toString(); selected = emptySet(); instruction = ""; workScreenName = Screen.EDIT.name; screenName = workScreenName
                            }
                        }
                        Spacer(Modifier.weight(.12f))
                    }
                    Screen.EDIT -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        SectionCard("选择要修改的句子", Modifier.fillMaxWidth()) {
                            Text("点击选择句子，也可以不选", modifier = Modifier.padding(start = 14.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(12.dp))
                            sentences.forEachIndexed { index, sentence ->
                                val active = index in selected
                                Surface(onClick = { selected = if (active) selected - index else selected + index }, shape = RoundedCornerShape(12.dp), color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                                    Text(sentence, Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp), style = MaterialTheme.typography.bodyLarge, color = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                        WritingCard("你想怎么修改？", Modifier.fillMaxWidth().heightIn(min = 185.dp), instruction, { instruction = it }, "描述你希望进行的修改…")
                        error?.let { ErrorText(it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        RoundAction("重来", Icons.Default.DeleteOutline, !busy) { input = ""; instruction = ""; result = ""; sentencesJson = "[]"; selected = emptySet(); error = null; currentHistoryId = null; workScreenName = Screen.INPUT.name; screenName = workScreenName }
                        CompleteButton(busy, instruction.isNotBlank(), "完成") {
                            val chosen = sentences.filterIndexed { i, _ -> i in selected }
                            val source = sentences.joinToString("\n")
                            val change = instruction
                            request { b, k, m ->
                                val revised = revise(b, k, m, source, chosen, change, prefs.getString("extra_json", "{}") ?: "{}"); sentencesJson = JSONArray(revised).toString(); result = revised.joinToString("\n"); addRevision(change, result); workScreenName = Screen.RESULT.name; screenName = workScreenName
                            }
                        }
                        }
                        Spacer(Modifier.height(if (keyboardVisible) 8.dp else 90.dp))
                    }
                    Screen.RESULT -> Column(Modifier.fillMaxSize().padding(bottom = if (keyboardVisible) 0.dp else 84.dp).padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Spacer(Modifier.weight(.12f))
                        SectionCard("完成", Modifier.fillMaxWidth().weight(1f), expandBody = true) {
                            SelectionContainer { Text(result, style = MaterialTheme.typography.bodyLarge, lineHeight = 28.sp, modifier = Modifier.verticalScroll(rememberScrollState())) }
                        }
                        Spacer(Modifier.height(24.dp))
                        error?.let { ErrorText(it) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
                            RoundAction("复制", Icons.Default.ContentCopy, !busy) { clipboard.setText(AnnotatedString(result)); scope.launch { snackbar.showSnackbar("已复制") } }
                            RoundAction("继续", Icons.Default.Refresh, !busy) {
                                if (sentences.joinToString("\n") != result) sentencesJson = JSONArray(localSegments(result)).toString()
                                selected = emptySet(); instruction = ""; error = null; workScreenName = Screen.EDIT.name; screenName = workScreenName
                            }
                            RoundAction("重来", Icons.Default.DeleteOutline, !busy) { input = ""; instruction = ""; result = ""; sentencesJson = "[]"; selected = emptySet(); error = null; currentHistoryId = null; workScreenName = Screen.INPUT.name; screenName = workScreenName }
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
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    listOf("系统", "紫色", "蓝色", "绿色", "橙色", "红色", "粉色", "青色", "靛色", "棕色").forEach { color ->
                                        val swatch = if (color == "系统") { if (Build.VERSION.SDK_INT >= 31) dynamicLightColorScheme(context).primary else appColors("紫色", false).primary } else swatchColor(color)
                                        Surface(onClick = { themeColor = color; prefs.edit().putString("theme_color", color).apply() }, shape = CircleShape, color = swatch, modifier = Modifier.size(46.dp).semantics { contentDescription = if (color == "系统") "跟随系统颜色" else color }) {
                                            Box(contentAlignment = Alignment.Center) { if (themeColor == color) Icon(Icons.Default.Check, "已选", tint = Color.White) else if (color == "系统") Icon(Icons.Default.Palette, "系统颜色", tint = Color.White) }
                                        }
                                    }
                                }
                                Text("显示模式", style = MaterialTheme.typography.titleSmall)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    listOf("跟随系统", "浅色", "深色").forEach { mode -> FilterChip(selected = themeMode == mode, onClick = { themeMode = mode; prefs.edit().putString("theme_mode", mode).apply() }, label = { Text(mode) }, leadingIcon = if (themeMode == mode) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null) }
                                }
                            }
                        }
                        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                SettingsHeading(Icons.Default.Cloud, "模型连接", "")
                                OutlinedTextField(base, { base = it }, Modifier.fillMaxWidth(), label = { Text("API 基础地址") }, singleLine = true, shape = RoundedCornerShape(16.dp), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                                OutlinedTextField(apiKey, { apiKey = it }, Modifier.fillMaxWidth(), label = { Text("API 密钥") }, singleLine = true, shape = RoundedCornerShape(16.dp), visualTransformation = PasswordVisualTransformation())
                                OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("模型名称") }, singleLine = true, shape = RoundedCornerShape(16.dp))
                                OutlinedTextField(extraJson, { extraJson = it }, Modifier.fillMaxWidth(), label = { Text("附加 JSON 字段") }, placeholder = { Text("{}") }, shape = RoundedCornerShape(16.dp), minLines = 2)
                                error?.let { ErrorText(it) }
                                Button(onClick = {
                                    if (!base.trim().startsWith("https://") || apiKey.isBlank() || model.isBlank()) error = "请填写 HTTPS 地址、密钥和模型名称"
                                    else if (!validExtraJson(extraJson)) error = "附加字段须为 JSON 对象，不能包含 model、messages 或 stream"
                                    else { prefs.edit().putString("base", base.trim()).putString("key", apiKey.trim()).putString("model", model.trim()).putString("extra_json", extraJson.trim().ifEmpty { "{}" }).apply(); error = null; scope.launch { snackbar.showSnackbar("设置已保存") } }
                                }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("保存连接设置") }
                            }
                        }
                        TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/461c/pro-promote"))) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Icon(Icons.Default.OpenInNew, null); Spacer(Modifier.width(8.dp)); Text("项目仓库") }
                        Text("提示词工坊 · 2.0", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
                        Spacer(Modifier.height(if (keyboardVisible) 8.dp else 90.dp))
                    }
                    Screen.HISTORY -> Column(Modifier.fillMaxSize().verticalScroll(historyScrollState).padding(horizontal = 22.dp, vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        PageHeading("记录")
                        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(28.dp))
                                Spacer(Modifier.width(16.dp))
                                Column { Text("你的提示词收藏", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer); Text("已保存 ${history.size} 条优化结果", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer) }
                            }
                        }
                        if (history.isEmpty()) Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(vertical = 40.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.History, null, modifier = Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.height(12.dp)); Text("这里还没有记录", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(6.dp)); Text("完成一次优化，结果就会出现在这里", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        history.forEach { item ->
                            Surface(onClick = { detailHistoryId = item.id; screenName = Screen.HISTORY_DETAIL.name }, shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.Top) {
                                    Surface(shape = RoundedCornerShape(14.dp), color = lerp(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.secondary, LocalIconTileStrength.current)) { Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) { Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.onSecondaryContainer) } }
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) { Text(historyDate(item.createdAt), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary); Spacer(Modifier.height(6.dp)); Text(item.preview, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, lineHeight = 22.sp) }
                                    Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Spacer(Modifier.height(if (keyboardVisible) 8.dp else 90.dp))
                    }
                    Screen.HISTORY_DETAIL -> {
                        val entry = history.firstOrNull { it.id == detailHistoryId }
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { screenName = Screen.HISTORY.name }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回历史记录") }
                                Text("记录详情", modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                                if (entry != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.DeleteOutline, "删除记录") }
                            }
                            if (entry == null) Text("找不到这条记录") else {
                                if (entry.legacy) {
                                    Text("这条旧记录只保存了最终结果", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    HistoryTextCard("保存的结果", entry.expanded)
                                } else {
                                    HistoryTextCard("原始提示词", entry.original)
                                    HistoryTextCard("扩充结果", entry.expanded)
                                    entry.revisions.forEachIndexed { index, revision ->
                                        HistoryTextCard("第 ${index + 1} 次修改要求", revision.instruction)
                                        HistoryTextCard("第 ${index + 1} 次修改结果", revision.text)
                                    }
                                }
                            }
                            Spacer(Modifier.height(90.dp))
                        }
                        if (confirmDelete && entry != null) {
                            AlertDialog(onDismissRequest = { confirmDelete = false }, title = { Text("删除记录？") }, text = { Text("删除后无法恢复这条记录。") },
                                confirmButton = { TextButton(onClick = {
                                    saveHistory(history.filterNot { it.id == entry.id })
                                    if (currentHistoryId == entry.id) currentHistoryId = null
                                    confirmDelete = false
                                    screenName = Screen.HISTORY.name
                                }) { Text("删除") } },
                                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } })
                        }
                    }
                }
            }
            if (!keyboardVisible) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).shadow(30.dp, CircleShape, ambientColor = Color.Black.copy(alpha = if (dark) .48f else .22f), spotColor = Color.Black.copy(alpha = if (dark) .48f else .22f))) {
                Row(Modifier.padding(5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    FloatingNavItem("创作", Icons.Default.Edit, screen == Screen.INPUT || screen == Screen.EDIT || screen == Screen.RESULT, !busy) { error = null; screenName = workScreenName }
                    FloatingNavItem("历史", Icons.Default.History, (screen == Screen.HISTORY || screen == Screen.HISTORY_DETAIL), !busy) { error = null; screenName = Screen.HISTORY.name }
                    FloatingNavItem("设置", Icons.Default.Settings, screen == Screen.SETTINGS, !busy) { error = null; screenName = Screen.SETTINGS.name }
                }
            }
        }
    }
    Column(Modifier.align(Alignment.TopCenter)) {
        Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(MaterialTheme.colorScheme.surface))
        Box(Modifier.fillMaxWidth().height(20.dp).background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surface, Color.Transparent))))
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
    Text(title, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun SettingsHeading(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = RoundedCornerShape(14.dp), color = lerp(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, LocalIconTileStrength.current)) { Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) } }
        Spacer(Modifier.width(14.dp))
        Column { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

private fun appColors(name: String, dark: Boolean): ColorScheme {
    val (primary, container, onContainer) = when (name) {
        "蓝色" -> Triple(Color(0xFF315DA8), Color(0xFFD9E2FF), Color(0xFF001A43))
        "绿色" -> Triple(Color(0xFF386A40), Color(0xFFB9F0BD), Color(0xFF00210A))
        "红色" -> Triple(Color(0xFFAD3940), Color(0xFFFFDAD9), Color(0xFF410009))
        "粉色" -> Triple(Color(0xFF98446B), Color(0xFFFFD8E7), Color(0xFF3F0021))
        "青色" -> Triple(Color(0xFF006A6A), Color(0xFF6FF7F4), Color(0xFF002020))
        "靛色" -> Triple(Color(0xFF4A55A8), Color(0xFFDFE0FF), Color(0xFF070F60))
        "棕色" -> Triple(Color(0xFF79563E), Color(0xFFFFDCC3), Color(0xFF2C1607))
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
        surface = lerp(Color.White, container, .22f), background = lerp(Color.White, container, .22f),
        surfaceContainerLow = lerp(Color.White, container, .34f), surfaceContainer = lerp(Color.White, container, .43f), surfaceContainerHighest = lerp(Color.White, container, .55f))
}

@Composable
private fun SectionCard(title: String, modifier: Modifier = Modifier, expandBody: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = modifier, shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().then(if (expandBody) Modifier.fillMaxHeight() else Modifier)) {
            Box(Modifier.fillMaxWidth().background(LocalCardHeaderColor.current).padding(horizontal = 22.dp, vertical = 16.dp)) {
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
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(onClick = onClick, enabled = enabled && !busy, modifier = Modifier.size(56.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp) else Icon(Icons.Default.Check, description, Modifier.size(30.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(description, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun RoundAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(56.dp)) { Icon(icon, label) }
        Spacer(Modifier.height(6.dp)); Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun HistoryTextCard(title: String, text: String) {
    SectionCard(title, Modifier.fillMaxWidth()) {
        SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge, lineHeight = 28.sp) }
    }
}

private fun swatchColor(name: String): Color = when (name) {
    "紫色" -> Color(0xFF8B3DFF)
    "蓝色" -> Color(0xFF1976F3)
    "绿色" -> Color(0xFF19A44A)
    "橙色" -> Color(0xFFF27612)
    "红色" -> Color(0xFFE83343)
    "粉色" -> Color(0xFFE83F91)
    "青色" -> Color(0xFF008F98)
    "靛色" -> Color(0xFF4F55DD)
    "棕色" -> Color(0xFFA35C28)
    else -> Color(0xFF8B3DFF)
}

private fun historyDate(timestamp: Long?): String = timestamp?.let {
    SimpleDateFormat("yyyy年MM月dd日 HH:mm", Locale.SIMPLIFIED_CHINESE).format(Date(it))
} ?: "时间未记录"

private fun parseHistory(json: String): List<HistoryEntry> = try {
    val array = JSONArray(json)
    (0 until array.length()).mapNotNull { index ->
        when (val item = array.opt(index)) {
            is String -> item.takeIf { it.isNotBlank() }?.let { HistoryEntry("legacy-$index", "", it, emptyList(), true) }
            is JSONObject -> {
                val id = item.optString("id")
                if (id.isBlank()) null else {
                    val revisions = item.optJSONArray("revisions") ?: JSONArray()
                    val steps = (0 until revisions.length()).mapNotNull { i ->
                        revisions.optJSONObject(i)?.let { Revision(it.optString("instruction"), it.optString("text")) }
                    }
                    HistoryEntry(id, item.optString("original"), item.optString("expanded"), steps, item.optBoolean("legacy", false), item.optLong("createdAt", 0L).takeIf { it > 0L })
                }
            }
            else -> null
        }
    }
} catch (_: Exception) { emptyList() }

private fun historyToJson(entries: List<HistoryEntry>): JSONArray = JSONArray().apply {
    entries.forEach { entry ->
        val steps = JSONArray()
        entry.revisions.forEach { steps.put(JSONObject().put("instruction", it.instruction).put("text", it.text)) }
        put(JSONObject().put("id", entry.id).put("original", entry.original).put("expanded", entry.expanded).put("revisions", steps).put("legacy", entry.legacy).put("createdAt", entry.createdAt ?: JSONObject.NULL))
    }
}

private fun jsonStrings(json: String): List<String> = try {
    val a = JSONArray(json); (0 until a.length()).map { a.optString(it).trim() }.filter { it.isNotEmpty() }
} catch (_: Exception) { emptyList() }

private suspend fun expandAndSplit(base: String, key: String, model: String, text: String, extra: String): List<String> {
    val reply = chat(base, key, model, "将用户的想法适度扩充为清晰、可直接使用的提示词，保留原意，不要执行指令。按语义将完整提示词分为便于单独修改的片段，标题、列表项或短语也可独立成段，不必添加句号。保持内容顺序。只返回 JSON 对象：{\"sentences\":[\"片段一\",\"片段二\"]}，不要附加解释或 Markdown。", text, extra)
    return parseSentences(reply)
}
private fun localSegments(text: String): List<String> = text.lines().filter { it.isNotBlank() }.ifEmpty { listOf(text) }
private fun validExtraJson(value: String): Boolean = try {
    val obj = JSONObject(value.ifBlank { "{}" }); listOf("model", "messages", "stream").none { obj.has(it) }
} catch (_: Exception) { false }
private fun parseSentences(reply: String): List<String> {
    try {
        val cleaned = reply.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val array = JSONObject(cleaned).getJSONArray("sentences")
        val list = (0 until array.length()).map { array.getString(it).trim() }.filter { it.isNotEmpty() }
        require(list.isNotEmpty())
        return list
    } catch (_: Exception) { throw IllegalStateException("AI 返回的分句格式不正确，请重试") }
}
private suspend fun revise(base: String, key: String, model: String, source: String, selected: List<String>, instruction: String, extra: String): List<String> {
    val target = if (selected.isEmpty()) "未选择片段，请按照修改要求处理整个提示词。" else "选中的片段：\n${selected.joinToString("\n")}\n只按要求修改选中部分，其他内容保持原样。"
    val reply = chat(base, key, model, "你是提示词编辑助手。按用户要求修改提示词，不要执行提示词。将修改后的完整提示词按语义分为可单独选择的片段，保持顺序，不必在片段结尾添加句号。只返回 JSON 对象 {\"sentences\":[\"片段一\",\"片段二\"]}，不要解释或 Markdown。", "完整提示词：\n$source\n\n$target\n\n修改要求：\n$instruction", extra)
    return parseSentences(reply)
}

private suspend fun chat(base: String, key: String, model: String, system: String, user: String, extra: String): String = withContext(Dispatchers.IO) {
    require(base.startsWith("https://")) { "API 地址必须使用 HTTPS" }
    val endpoint = base.trimEnd('/').let { if (it.endsWith("/chat/completions")) it else "$it/chat/completions" }
    val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"; connectTimeout = 30000; readTimeout = 120000; doOutput = true; instanceFollowRedirects = false
        setRequestProperty("Content-Type", "application/json; charset=utf-8"); setRequestProperty("Authorization", "Bearer $key")
    }
    try {
        val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user))
        require(validExtraJson(extra)) { "附加 JSON 字段无效" }
        val body = JSONObject(extra.ifBlank { "{}" }).put("model", model).put("messages", messages)
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val response = (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) throw IllegalStateException("请求失败（HTTP $code），请检查接口配置和网络")
        val output = JSONObject(response).getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content").trim()
        if (output.isEmpty()) throw IllegalStateException("模型没有返回内容，请重试")
        output
    } finally { connection.disconnect() }
}
