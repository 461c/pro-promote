package com.propromote.app

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

internal val LocalCardHeaderColor = staticCompositionLocalOf { Color.Unspecified }
@Composable
internal fun FloatingNavItem(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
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
internal fun PageHeading(title: String) {
    Text(title, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun SettingsHeading(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) { Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) } }
        Spacer(Modifier.width(14.dp))
        Column { Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
internal fun SectionCard(title: String, modifier: Modifier = Modifier, expandBody: Boolean = false, tokens: Int? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = modifier, shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().then(if (expandBody) Modifier.fillMaxHeight() else Modifier)) {
            Row(Modifier.fillMaxWidth().background(LocalCardHeaderColor.current).padding(horizontal = 22.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                if (tokens != null) {
                    Spacer(Modifier.width(10.dp))
                    Text("$tokens Tokens", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .76f))
                }
            }
            Column(Modifier.fillMaxWidth().then(if (expandBody) Modifier.weight(1f) else Modifier).padding(22.dp), content = content)
        }
    }
}

@Composable
internal fun WritingCard(title: String, modifier: Modifier, text: String, onTextChange: (String) -> Unit, hint: String, expandBody: Boolean = false, enabled: Boolean = true) {
    SectionCard(title, modifier, expandBody) {
        val style = MaterialTheme.typography.headlineSmall.copy(color = MaterialTheme.colorScheme.onSurface, lineHeight = 34.sp)
        BasicTextField(enabled = enabled, value = text, onValueChange = onTextChange, textStyle = style, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary), modifier = Modifier.fillMaxWidth().then(if (expandBody) Modifier.fillMaxHeight() else Modifier.heightIn(min = 110.dp)), decorationBox = { inner ->
            Box { if (text.isEmpty()) Text(hint, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .55f)); inner() }
        })
    }
}

@Composable
internal fun ErrorText(text: String) { Text(text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp)) }

@Composable
internal fun CompleteButton(busy: Boolean, enabled: Boolean, description: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(onClick = onClick, enabled = enabled && !busy, modifier = Modifier.size(56.dp)) {
            if (busy) CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp) else Icon(Icons.Default.Check, description, Modifier.size(30.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(description, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun RoundAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(56.dp)) { Icon(icon, label) }
        Spacer(Modifier.height(6.dp)); Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun HistoryTextCard(title: String, text: String) {
    SectionCard(title, Modifier.fillMaxWidth()) {
        SelectionContainer { Text(text, style = MaterialTheme.typography.bodyLarge, lineHeight = 28.sp) }
    }
}

@Composable
internal fun Feedback(vm: WorkshopViewModel, ui: Ui) {
    val clipboard = LocalClipboardManager.current
    if (ui.note.isNotEmpty()) Text(ui.note, style = MaterialTheme.typography.bodySmall)
    ui.error?.let { ErrorText(it) }
    if (ui.raw.isNotEmpty()) {
        Text(ui.raw.take(350), maxLines = 4, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = { clipboard.setText(AnnotatedString(ui.raw)) }) { Text("复制原始回复") }
    }
    if (ui.cancellable) {
        val preview by vm.preview.collectAsStateWithLifecycle()
        if (preview.isNotBlank()) Text(preview, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (ui.task == Task.CONNECT) StopButton(vm)
    }
}

@Composable
internal fun StopButton(vm: WorkshopViewModel) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        FilledIconButton(onClick = vm::cancel, modifier = Modifier.size(56.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer)) {
            Icon(Icons.Default.Stop, "中止", modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text("中止", style = MaterialTheme.typography.labelMedium)
    }
}
