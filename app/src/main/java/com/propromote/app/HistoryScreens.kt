package com.propromote.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

private val dateFormatter = DateTimeFormatter.ofPattern("yyyy年MM月dd日 HH:mm",Locale.SIMPLIFIED_CHINESE)

@Composable
internal fun HistoryScreen(vm: WorkshopViewModel,ui: Ui,state: LazyListState,query: String,stars: Boolean,
                          changeQuery: (String) -> Unit,changeStars: (Boolean) -> Unit,keyboard: Boolean) {
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        it?.let { uri -> vm.backup(uri,false) }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        it?.let { uri -> vm.backup(uri,true) }
    }
    val rows by remember(query,stars) { vm.historyRows(query.trim(),stars) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize(),state = state,
        contentPadding = PaddingValues(start = 22.dp,end = 22.dp,top = 22.dp,bottom = if (keyboard) 12.dp else 100.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(key = "history-header") {
            PageHeading("历史")
            Spacer(Modifier.height(14.dp))
            Surface(shape = RoundedCornerShape(24.dp),color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text("你的提示词收藏 · ${rows.size} 条",style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(query,{ changeQuery(it); scope.launch { state.scrollToItem(0) } },
                        Modifier.fillMaxWidth(),label = { Text("搜索提示词或修改要求") },singleLine = true)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = stars,onClick = { changeStars(!stars) },label = { Text("仅收藏") })
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { importer.launch(arrayOf("application/json","text/plain")) },enabled = !ui.busy) { Text("导入") }
                        TextButton(onClick = { export.launch("提示词工坊-历史.json") },enabled = !ui.busy) { Text("导出") }
                    }
                    Text("导出全部历史明文，不含密钥。导入将追加记录。",style = MaterialTheme.typography.bodySmall)
                    Feedback(vm,ui)
                }
            }
        }
        if (rows.isEmpty()) item { Text("没有符合条件的记录",Modifier.padding(16.dp)) }
        items(rows,key = { it.id }) { item ->
            Surface(onClick = { vm.openDetail(item.id) },enabled = !ui.busy,shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(18.dp),verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.star(item.id) },enabled = !ui.busy) {
                        Icon(if (item.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                            if (item.favorite) "取消收藏" else "收藏",tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        val date = remember(item.createdAt) {
                            if (item.createdAt <= 0) "时间未记录" else
                                Instant.ofEpochMilli(item.createdAt).atZone(ZoneId.systemDefault()).format(dateFormatter)
                        }
                        Text(date,style = MaterialTheme.typography.labelLarge,color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(6.dp))
                        Text(item.preview,maxLines = 3,overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,lineHeight = 22.sp)
                    }
                    Icon(Icons.Default.ChevronRight,null)
                }
            }
        }
    }
}

@Composable
internal fun DetailScreen(vm: WorkshopViewModel,ui: Ui,detail: Detail) {
    val entry = detail.entry
    var confirmDelete by remember { mutableStateOf(false) }
    var resume by remember { mutableStateOf<Int?>(null) }
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(start = 22.dp,end = 22.dp,top = 22.dp,bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.navigate(Screen.HISTORY) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"返回历史记录") }
                Text("记录详情",Modifier.weight(1f),style = MaterialTheme.typography.headlineSmall)
                IconButton(onClick = { confirmDelete = true },enabled = !ui.busy) { Icon(Icons.Default.DeleteOutline,"删除记录") }
            }
            Feedback(vm,ui)
            Button(onClick = { resume = entry.latest },enabled = !ui.busy) { Text("继续编辑最新版本") }
        }
        if (!entry.legacy) item { HistoryTextCard("原始提示词",entry.original) }
        item {
            HistoryTextCard(if (entry.legacy) "保存的结果" else "扩充结果",remember(entry) { detail.parts(0).fullText() })
            if (entry.latest > 0) TextButton(onClick = { resume = 0 }) { Text("从此版本编辑") }
        }
        items(detail.versions,key = { it.number }) { v ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HistoryTextCard("第 ${v.number} 次修改要求 · 基于版本 ${v.parent}",v.instruction)
                HistoryTextCard("第 ${v.number} 次修改结果",remember(v) { decode(v.parts).fullText() })
                TextButton(onClick = { resume = v.number }) { Text("从此版本编辑") }
            }
        }
    }
    if (confirmDelete) Confirm("删除记录？","将同时删除所有版本。若正在编辑此记录，当前草稿也会清除。","删除",
        { confirmDelete = false }) { confirmDelete = false; vm.delete(entry.id) }
    resume?.let { n ->
        Confirm("继续编辑？","将替换当前创作草稿，已保存的历史版本仍会保留。","继续",
            { resume = null }) { resume = null; vm.resume(detail,n) }
    }
}

@Composable
internal fun Confirm(title: String,message: String,action: String,dismiss: () -> Unit,accept: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss,title = { Text(title) },text = { Text(message) },
        confirmButton = { TextButton(onClick = accept) { Text(action) } },
        dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
}
