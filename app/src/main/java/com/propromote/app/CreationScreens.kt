package com.propromote.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextLayoutResult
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
    if (!ui.ready && ui.busy) return
    if (!ui.ready) {
        Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            ErrorText(ui.error.orEmpty())
            Button(onClick = vm::reload) { Text("重试") }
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
        Submit(vm, ui, d.input.isNotBlank(), "扩充")
        Spacer(Modifier.weight(.12f))
    }
}

@Composable
private fun Submit(vm: WorkshopViewModel, ui: Ui, enabled: Boolean, label: String) {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Top) {
        CompleteButton(ui.busy, enabled, if (ui.error == null) label else "重试") {
            focus.clearFocus(force = true)
            vm.generate()
        }
        if (ui.task == Task.GENERATE) StopButton(vm)
    }
}

@Composable
private fun SentenceRow(text: String, active: Boolean, enabled: Boolean, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = toggle, enabled = enabled, shape = RoundedCornerShape(12.dp),
        color = if (active) colors.secondaryContainer else colors.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = if (active) colors.onSecondaryContainer else colors.onSurface)
    }
}

@Composable
internal fun EditScreen(vm: WorkshopViewModel, ui: Ui, keyboardVisible: Boolean) {
    val live by vm.draft.collectAsStateWithLifecycle()
    val last = remember { mutableStateOf(live) }
    if (ui.page == Screen.EDIT && live.parts.isNotEmpty()) SideEffect { last.value = live }
    val d = if (ui.page == Screen.EDIT && live.parts.isNotEmpty()) live else last.value
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val state = rememberScrollState()
    LaunchedEffect(ui.cancellable, state.maxValue) {
        if (ui.cancellable && state.maxValue != Int.MAX_VALUE) state.animateScrollTo(state.maxValue)
    }
    Column(Modifier.fillMaxSize().verticalScroll(state)
        .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = if (keyboardVisible) 12.dp else 100.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        SectionCard("选择要修改的句子", Modifier.fillMaxWidth(), tokens = d.tokens) {
            Text(if (d.selected.isEmpty()) "点击选择句子，不选则修改全文" else "只修改选中的 ${d.selected.size} 句",
                Modifier.padding(start = 14.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            val row: @Composable (Int, String) -> Unit = { index, sentence ->
                SentenceRow(sentence, index in d.selected, !ui.busy) {
                    val current = vm.draft.value
                    if (index !in current.parts.indices) return@SentenceRow
                    val selected = current.selected
                    vm.change(current.copy(selected = if (index in selected) selected - index else selected + index))
                }
            }
            if (d.parts.size <= 20) {
                d.parts.forEachIndexed { i, text -> row(i, text) }
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                    itemsIndexed(d.parts, key = { i, _ -> i }) { i, text -> row(i, text) }
                }
            }
        }
        WritingCard("你想怎么修改？", Modifier.fillMaxWidth().heightIn(min = 185.dp), d.instruction,
            { if (vm.ui.value.page == Screen.EDIT) vm.change(vm.draft.value.copy(instruction = it)) }, "描述你希望进行的修改…", enabled = !ui.busy)
        if (ui.error != null || ui.note.isNotEmpty() || ui.cancellable) Feedback(vm,ui)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundAction("清空", Icons.Default.DeleteOutline, !ui.busy && ui.page == Screen.EDIT) { focus.clearFocus(force = true); vm.reset() }
            Submit(vm, ui, d.instruction.isNotBlank(), "完成")
        }
    }
}

@Composable
internal fun ResultScreen(vm: WorkshopViewModel,ui: Ui,keyboardVisible: Boolean,d: Draft,copied: () -> Unit) {
    val result = remember(d.parts) { d.parts.fullText() }
    val ranges = remember(d.parts) { changedRanges(ui.before, d.parts) }
    val underline = MaterialTheme.colorScheme.primary
    var layout by remember(result) { mutableStateOf<TextLayoutResult?>(null) }
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxSize().padding(bottom = if (keyboardVisible) 0.dp else 84.dp)
        .padding(horizontal = 24.dp,vertical = 20.dp),horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(.12f))
        SectionCard("完成", Modifier.fillMaxWidth().weight(1f), expandBody = true, tokens = d.tokens) {
            SelectionContainer {
                Text(result, style = MaterialTheme.typography.bodyLarge, lineHeight = 28.sp,
                    onTextLayout = { layout = it },
                    modifier = Modifier.verticalScroll(rememberScrollState()).drawBehind {
                        val text = layout ?: return@drawBehind
                        // Each sentence begins on its own line. Draw only beneath its visible glyph runs.
                        for (range in ranges) {
                            if (range.last >= text.layoutInput.text.length) continue
                            val first = text.getLineForOffset(range.first)
                            val last = text.getLineForOffset(range.last)
                            for (line in first..last) {
                                val left = text.getLineLeft(line)
                                val right = text.getLineRight(line)
                                if (right <= left) continue
                                val y = minOf(text.getLineBottom(line) - 1.dp.toPx(),
                                    text.getLineBaseline(line) + 3.sp.toPx())
                                drawLine(underline, Offset(left,y), Offset(right,y), strokeWidth = 1.dp.toPx())
                            }
                        }
                    })
            }
        }
        Spacer(Modifier.height(18.dp))
        Feedback(vm,ui)
        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceEvenly,verticalAlignment = Alignment.Top) {
            RoundAction("复制",Icons.Default.ContentCopy,!ui.busy) { clipboard.setText(AnnotatedString(result)); copied() }
            RoundAction("继续",Icons.Default.Refresh,!ui.busy,vm::edit)
            RoundAction("清空",Icons.Default.DeleteOutline,!ui.busy && ui.page == Screen.RESULT,vm::reset)
        }
        Spacer(Modifier.weight(.12f))
    }
}
