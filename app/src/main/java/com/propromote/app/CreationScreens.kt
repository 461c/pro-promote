package com.propromote.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun InputScreen(vm: WorkshopViewModel,ui: Ui, keyboardVisible: Boolean) {
    if (!ui.ready) {
        Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (ui.busy) CircularProgressIndicator() else {
                ErrorText(ui.error.orEmpty())
                Button(onClick = vm::reload) { Text("重试") }
            }
        }
        return
    }
    val d by vm.draft.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().padding(bottom = if (keyboardVisible) 0.dp else 84.dp)
        .padding(horizontal = 24.dp,vertical = 20.dp),horizontalAlignment = Alignment.CenterHorizontally) {
        PageHeading("提示词工坊")
        Spacer(Modifier.height(20.dp))
        WritingCard("输入你想优化的提示词",Modifier.fillMaxWidth().weight(1f),d.input,
            { vm.change(d.copy(input = it)) },"写下你的想法…",true,!ui.busy)
        Spacer(Modifier.height(12.dp))
        Feedback(vm,ui)
        CompleteButton(ui.busy,d.input.isNotBlank(),if (ui.error == null) "扩充" else "重试",vm::generate)
        Spacer(Modifier.weight(.12f))
    }
}

@Composable
private fun VersionBar(vm: WorkshopViewModel,ui: Ui,d: Draft) {
    if (d.version == 0 && d.redo.isEmpty()) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton(onClick = { vm.step(false) },enabled = !ui.busy && d.version > 0) { Text("撤销") }
        TextButton(onClick = { vm.step(true) },enabled = !ui.busy && d.redo.isNotEmpty()) { Text("重做") }
        if (ui.before.isNotEmpty()) {
            var compare by remember { mutableStateOf(false) }
            TextButton(onClick = { compare = true }) { Text("对比") }
            if (compare) CompareDialog(ui.before,d.parts) { compare = false }
        }
    }
}

@Composable
private fun CompareDialog(before: List<String>,after: List<String>,dismiss: () -> Unit) {
    val changes = remember(before,after) {
        (0 until maxOf(before.size,after.size)).filter { before.getOrNull(it) != after.getOrNull(it) }
    }
    AlertDialog(onDismissRequest = dismiss,title = { Text("按位置对比 · ${changes.size} 处变化") },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(changes,key = { it }) { i ->
                    Column {
                        Text("第 ${i+1} 段",style = MaterialTheme.typography.labelLarge)
                        Text("修改前　" + (before.getOrNull(i) ?: "（无）"),color = MaterialTheme.colorScheme.error)
                        Text("修改后　" + (after.getOrNull(i) ?: "（无）"),color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        },confirmButton = { TextButton(onClick = dismiss) { Text("完成") } })
}

@Composable
internal fun EditScreen(vm: WorkshopViewModel,ui: Ui,keyboardVisible: Boolean) {
    val d by vm.draft.collectAsStateWithLifecycle()
    val state = rememberLazyListState()
    LaunchedEffect(ui.cancellable) {
        if (ui.cancellable) state.animateScrollToItem(d.parts.size + 2)
    }
    LazyColumn(Modifier.fillMaxSize(),state = state,
        contentPadding = PaddingValues(start = 24.dp,end = 24.dp,top = 20.dp,bottom = if (keyboardVisible) 12.dp else 100.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        item(key = "header") {
            VersionBar(vm,ui,d)
            SectionCard("选择要修改的句子",Modifier.fillMaxWidth()) {
                Text(if (d.selected.isEmpty()) "点击选择句子，不选则修改全文" else "仅修改选中的 ${d.selected.size} 段",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        itemsIndexed(d.parts,key = { index,_ -> index }) { index,sentence ->
            val active = index in d.selected
            Surface(onClick = {
                vm.change(d.copy(selected = if (active) d.selected - index else d.selected + index))
            },enabled = !ui.busy,shape = RoundedCornerShape(12.dp),
                color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(sentence,Modifier.padding(horizontal = 14.dp,vertical = 10.dp),style = MaterialTheme.typography.bodyLarge,
                    color = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface)
            }
        }
        item(key = "instruction") {
            Spacer(Modifier.height(18.dp))
            WritingCard("你想怎么修改？",Modifier.fillMaxWidth().heightIn(min = 185.dp),d.instruction,
                { vm.change(d.copy(instruction = it)) },"描述你希望进行的修改…",enabled = !ui.busy)
        }
        item(key = "actions") {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(12.dp))
                Feedback(vm,ui)
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp),verticalAlignment = Alignment.CenterVertically) {
                    RoundAction("重来",Icons.Default.DeleteOutline,!ui.busy,vm::reset)
                    CompleteButton(ui.busy,d.instruction.isNotBlank(),if (ui.error == null) "完成" else "重试",vm::generate)
                }
            }
        }
    }
}

@Composable
internal fun ResultScreen(vm: WorkshopViewModel,ui: Ui,keyboardVisible: Boolean,copied: () -> Unit) {
    val d by vm.draft.collectAsStateWithLifecycle()
    val result = remember(d.parts) { d.parts.fullText() }
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxSize().padding(bottom = if (keyboardVisible) 0.dp else 84.dp)
        .padding(horizontal = 24.dp,vertical = 20.dp),horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(.12f))
        SectionCard("完成",Modifier.fillMaxWidth().weight(1f),expandBody = true) {
            SelectionContainer { Text(result,style = MaterialTheme.typography.bodyLarge,lineHeight = 28.sp,
                modifier = Modifier.verticalScroll(rememberScrollState())) }
        }
        VersionBar(vm,ui,d)
        Feedback(vm,ui)
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceEvenly,verticalAlignment = Alignment.Top) {
            RoundAction("复制",Icons.Default.ContentCopy,!ui.busy) { clipboard.setText(AnnotatedString(result)); copied() }
            RoundAction("继续",Icons.Default.Refresh,!ui.busy,vm::edit)
            RoundAction("重来",Icons.Default.DeleteOutline,!ui.busy,vm::reset)
        }
        Spacer(Modifier.weight(.12f))
    }
}
