package com.propromote.app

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
internal fun SettingsScreen(vm: WorkshopViewModel,ui: Ui,keyboardVisible: Boolean,themeColor: String,
                            themeMode: String,colorChange: (String) -> Unit,modeChange: (String) -> Unit) {
    val context = LocalContext.current
    val p = ui.profile
    var remove by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    var reset by remember { mutableStateOf(false) }
    var switchTo by remember { mutableStateOf<Int?>(null) }
    val dirty = ui.settings.current != p
    fun activate(i: Int) {
        if (i < 0) vm.addProfile() else vm.switch(i)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(22.dp),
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
        SectionCard("模型连接",Modifier.fillMaxWidth()) {
            if (ui.locked) {
                Text("无法读取加密配置，请稍后重新打开应用。也可清空连接配置并重新填写，历史记录不受影响。")
                TextButton(onClick = { reset = true }) { Text("重置连接配置") }
                Feedback(vm,ui)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ui.settings.profiles.forEachIndexed { index, profile ->
                            FilterChip(selected = index == ui.settings.active,enabled = !ui.busy,
                                onClick = { if (dirty) switchTo = index else activate(index) },
                                label = { Text(profile.name) })
                        }
                        TextButton(onClick = { if (dirty) switchTo = -1 else activate(-1) },enabled = !ui.busy) { Text("＋ 新增") }
                    }
                    if (dirty) Text("当前修改尚未保存，创作仍使用已保存的配置。",style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(p.name,{ vm.profile(p.copy(name = it)) },Modifier.fillMaxWidth(),
                        label = { Text("配置名称") },singleLine = true)
                    OutlinedTextField(p.base,{ vm.profile(p.copy(base = it)) },Modifier.fillMaxWidth(),
                        label = { Text("API 基础地址") },singleLine = true,keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                    OutlinedTextField(p.key,{ vm.profile(p.copy(key = it)) },Modifier.fillMaxWidth(),
                        label = { Text("API 密钥") },singleLine = true,visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    OutlinedTextField(p.model,{ vm.profile(p.copy(model = it)) },Modifier.fillMaxWidth(),
                        label = { Text("模型名称") },singleLine = true)
                    Row {
                        TextButton(onClick = { vm.connect(true) },enabled = !ui.busy) { Text("获取模型") }
                        if (ui.models.isNotEmpty()) TextButton(onClick = { pick = true }) { Text("选择模型") }
                    }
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
                    Text("测试会发送一次简短模型请求，可能产生费用。",style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { vm.connect(false) },enabled = !ui.busy) { Text("测试连接") }
                    Feedback(vm,ui)
                    Button(onClick = vm::saveProfile,enabled = !ui.busy,modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text("保存连接设置")
                    }
                    FlowRow {
                        TextButton(onClick = vm::clearKey,enabled = !ui.busy) { Text("清除密钥") }
                        TextButton(onClick = { remove = true },enabled = !ui.busy) { Text("删除配置") }
                    }
                }
            }
        }
        TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/461c/pro-promote"))) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Icon(Icons.Default.OpenInNew, null); Spacer(Modifier.width(8.dp)); Text("项目仓库") }
        Text("提示词工坊 · ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(if (keyboardVisible) 8.dp else 90.dp))
    }
    if (pick) AlertDialog(onDismissRequest = { pick = false },title = { Text("选择模型") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(ui.models,key = { it }) { model ->
                    Text(model,Modifier.fillMaxWidth().clickable { vm.profile(p.copy(model = model)); pick = false }.padding(14.dp))
                }
            }
        },confirmButton = { TextButton(onClick = { pick = false }) { Text("关闭") } })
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
