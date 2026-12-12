package com.propromote.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(vm: WorkshopViewModel,ui: Ui,scroll: ScrollState,themeColor: String,
                            themeMode: String,colorChange: (String) -> Unit,modeChange: (String) -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        PageHeading("设置")
        Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                SettingsHeading(Icons.Default.Palette, "外观", "选择喜欢的颜色和显示方式")
                Text("主题颜色", style = MaterialTheme.typography.titleSmall)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf("系统", "紫色", "蓝色", "绿色", "橙色", "红色", "粉色", "青色", "靛色", "棕色").forEach { color ->
                        val swatch = if (color == "系统") { if (Build.VERSION.SDK_INT >= 31) remember(context) { dynamicLightColorScheme(context).primary } else appColors("紫色", false).primary } else swatchColor(color)
                        Surface(onClick = { colorChange(color) }, shape = CircleShape, color = swatch, modifier = Modifier.size(46.dp).semantics { contentDescription = if (color == "系统") "跟随系统颜色" else color }) {
                            Box(contentAlignment = Alignment.Center) { if (themeColor == color) Icon(Icons.Default.Check, "已选", tint = Color.White) else if (color == "系统") Icon(Icons.Default.Palette, "系统颜色", tint = Color.White) }
                        }
                    }
                }
                Text("显示模式", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("跟随系统", "浅色", "深色").forEach { mode -> FilterChip(selected = themeMode == mode, onClick = { modeChange(mode) }, label = { Text(mode) }, leadingIcon = if (themeMode == mode) ({ Icon(Icons.Default.Check, null, Modifier.size(18.dp)) }) else null) }
                }
            }
        }
        val current = ui.settings.current
        Surface(onClick = { vm.navigate(Screen.CONNECTION) }, enabled = !ui.busy,
            shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SettingsHeading(Icons.Default.Cloud, "模型连接", when {
                        ui.locked -> "需要重新配置"
                        ui.profile != current -> "有未保存的修改"
                        current.model.isBlank() -> "配置 API 密钥和模型"
                        else -> "${current.name} · ${current.model}"
                    })
                }
                Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Surface(onClick = { vm.navigate(Screen.BACKUP) }, enabled = !ui.busy,
            shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SettingsHeading(Icons.Default.Folder, "历史备份", "导入或导出历史记录和收藏")
                }
                Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/461c/pro-promote"))) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Spacer(Modifier.width(8.dp)); Text("项目仓库") }
        Text("提示词工坊 · ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(90.dp))
    }
}

@Composable
private fun SettingsBlock(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConnectionScreen(vm: WorkshopViewModel, ui: Ui, keyboardVisible: Boolean) {
    val p = ui.profile
    var remove by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var switchTo by remember { mutableStateOf<Int?>(null) }
    val dirty = ui.settings.current != p
    fun activate(i: Int) {
        if (i < 0) vm.addProfile() else vm.switch(i)
    }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var manage by rememberSaveable { mutableStateOf(false) }
    var fetching by rememberSaveable { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val keyboard = androidx.compose.ui.platform.LocalFocusManager.current
    val ready = p.base.isNotBlank() && p.key.isNotBlank()
    LaunchedEffect(ui.task, ui.models, fetching) {
        if (fetching && !ui.busy) {
            pick = ui.models.isNotEmpty()
            fetching = false
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.navigate(Screen.SETTINGS) }, enabled = !ui.busy) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回设置")
            }
            Text("模型连接", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            if (!ui.locked) TextButton(onClick = { manage = true }, enabled = !ui.busy) { Text("管理连接") }
        }
        if (ui.locked) {
            SettingsBlock {
                Text("无法读取连接配置。重置后需要重新填写密钥，历史记录会保留。")
                TextButton(onClick = { reset = true }) { Text("重置连接") }
                Feedback(vm,ui)
            }
        } else {
            SettingsBlock {
                SettingsHeading(Icons.Default.Cloud, "1  连接服务", "使用服务商提供的地址和密钥")
                OutlinedTextField(p.base,{ vm.profile(p.copy(base = it)) },Modifier.fillMaxWidth(),
                    enabled = !ui.busy, label = { Text("服务地址") }, singleLine = true,
                    placeholder = { Text("https://api.openai.com/v1") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                OutlinedTextField(p.key,{ vm.profile(p.copy(key = it)) },Modifier.fillMaxWidth(),
                    enabled = !ui.busy, label = { Text("API 密钥") },singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            }
            SettingsBlock {
                SettingsHeading(Icons.Default.AutoAwesome, "2  选择模型", "从列表选择，或直接填写模型名称")
                OutlinedTextField(p.model,{ vm.profile(p.copy(model = it)) },Modifier.fillMaxWidth(),
                    enabled = !ui.busy, label = { Text("模型名称") },singleLine = true,
                    trailingIcon = {
                        TextButton(enabled = ready && !ui.busy, onClick = {
                            keyboard.clearFocus()
                            if (ui.models.isNotEmpty()) pick = true else {
                                fetching = true
                                vm.connect(true)
                            }
                        }) { Text(if (ui.models.isEmpty()) "获取列表" else "选择模型") }
                    })
                if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Feedback(vm,ui)
                if (dirty && ui.note.isBlank()) Text("尚未保存 · ${p.name}", style = MaterialTheme.typography.bodySmall)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { keyboard.clearFocus(); vm.connect(false) },
                        enabled = ready && p.model.isNotBlank() && !ui.busy, modifier = Modifier.weight(1f)) { Text("测试连接") }
                    Button(onClick = { keyboard.clearFocus(); vm.saveProfile() },
                        enabled = !ui.busy, modifier = Modifier.weight(1.3f)) { Text("保存并使用") }
                }
                Text("测试为可选操作，可能产生少量费用。",style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SettingsBlock {
                Row(Modifier.fillMaxWidth().clickable { advanced = !advanced },
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        SettingsHeading(Icons.Default.Tune, "高级设置", "通常无需修改")
                    }
                    Icon(if (advanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore, "展开或收起")
                }
                if (advanced) {
                    OutlinedTextField(p.system,{ vm.profile(p.copy(system = it)) },Modifier.fillMaxWidth(),
                        label = { Text("自定义系统提示词（可选）") },minLines = 2)
                    OutlinedTextField(p.extra,{ vm.profile(p.copy(extra = it)) },Modifier.fillMaxWidth(),
                        label = { Text("附加 JSON 字段") },minLines = 2)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("流式生成",Modifier.weight(1f))
                        Switch(p.stream,{ vm.profile(p.copy(stream = it)) },enabled = !ui.busy)
                    }
                    Text("结构化输出",style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("自动","Schema","JSON","提示词").forEach { format ->
                            FilterChip(selected = format == p.format,onClick = { vm.profile(p.copy(format = format)) },
                                label = { Text(format) },enabled = !ui.busy)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(if (keyboardVisible) 8.dp else 90.dp))
    }
    if (manage) AlertDialog(onDismissRequest = { manage = false },title = { Text("管理连接") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ui.settings.profiles.forEachIndexed { index, profile ->
                    Row(Modifier.fillMaxWidth().clickable {
                        manage = false
                        if (dirty || ui.adding) switchTo = index else activate(index)
                    }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(profile.name,Modifier.weight(1f))
                        if (index == ui.settings.active) Icon(Icons.Default.Check,"使用中")
                    }
                }
                TextButton(onClick = {
                    manage = false
                    if (dirty || ui.adding) switchTo = -1 else activate(-1)
                }) { Text("＋ 新增连接") }
                HorizontalDivider()
                OutlinedTextField(p.name,{ vm.profile(p.copy(name = it)) },Modifier.fillMaxWidth(),
                    label = { Text("连接名称") },singleLine = true)
                if (!ui.adding) Row {
                    TextButton(onClick = { manage = false; clear = true }) { Text("清除密钥") }
                    TextButton(onClick = { manage = false; remove = true }) { Text("删除连接",color = MaterialTheme.colorScheme.error) }
                }
            }
        }, confirmButton = { TextButton(onClick = { manage = false }) { Text("返回配置") } })
    if (clear) Confirm("清除密钥？","此连接需要重新填写密钥才能使用。","清除",{ clear = false }) {
        clear = false; vm.clearKey()
    }
    if (pick) AlertDialog(onDismissRequest = { pick = false },title = { Text("选择模型") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(ui.models,key = { it }) { model ->
                    Text(model,Modifier.fillMaxWidth().clickable { vm.profile(p.copy(model = model)); pick = false }.padding(14.dp))
                }
            }
        },dismissButton = { TextButton(onClick = { pick = false; fetching = true; vm.connect(true) }) { Text("刷新列表") } },
        confirmButton = { TextButton(onClick = { pick = false }) { Text("关闭") } })
    if (remove) Confirm("删除此连接？","已保存的密钥和模型设置将一起删除。","删除",{ remove = false }) {
        remove = false; vm.removeProfile()
    }
    if (reset) Confirm("清除所有连接配置？","操作无法撤销。","重置",{ reset = false }) {
        reset = false; vm.resetProfiles()
    }
    switchTo?.let { i ->
        Confirm("放弃未保存的修改？","切换配置将丢弃当前编辑。","切换",{ switchTo = null }) {
            switchTo = null; activate(i)
        }
    }
}

@Composable
internal fun BackupScreen(vm: WorkshopViewModel, ui: Ui) {
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        it?.let { uri -> vm.backup(uri,false) }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        it?.let { uri -> vm.backup(uri,true) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.navigate(Screen.SETTINGS) }, enabled = !ui.busy) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回设置")
            }
            Text("历史备份", style = MaterialTheme.typography.headlineSmall)
        }
        SettingsBlock {
            SettingsHeading(Icons.Default.FileUpload, "导出历史", "保存全部历史、修改版本和收藏，不含密钥")
            Text("导出的 JSON 文件为明文，请妥善保管。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilledTonalButton(onClick = { export.launch("提示词工坊-历史.json") },
                enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text("导出") }
        }
        SettingsBlock {
            SettingsHeading(Icons.Default.FileDownload, "导入历史", "从 JSON 备份中追加记录")
            Text("不会覆盖已有记录。重复导入会生成副本。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilledTonalButton(onClick = { importer.launch(arrayOf("application/json","text/plain")) },
                enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text("导入") }
        }
        if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Feedback(vm,ui)
        Spacer(Modifier.height(90.dp))
    }
}
