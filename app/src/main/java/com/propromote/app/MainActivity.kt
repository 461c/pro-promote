package com.propromote.app

import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Workshop(androidx.lifecycle.viewmodel.compose.viewModel()) }
    }
}

@Composable
private fun Workshop(vm: WorkshopViewModel) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    var themeColor by remember { mutableStateOf(prefs.getString("theme_color","系统") ?: "系统") }
    var themeMode by remember { mutableStateOf(prefs.getString("theme_mode","跟随系统") ?: "跟随系统") }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val screen = ui.page
    val historyState = rememberLazyListState()
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var stars by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val keyboardVisible by remember(ime,density) { derivedStateOf { ime.getBottom(density) > 0 } }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { vm.persist() }
    BackHandler(enabled = ui.cancellable || screen == Screen.HISTORY_DETAIL || screen == Screen.HISTORY || screen == Screen.SETTINGS) {
        when {
            ui.cancellable -> vm.cancel()
            screen == Screen.HISTORY_DETAIL -> vm.navigate(Screen.HISTORY)
            else -> vm.work()
        }
    }
    val dark = when (themeMode) { "深色" -> true; "浅色" -> false; else -> isSystemInDarkTheme() }
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val colorScheme = remember(themeColor,dark,config,context) {
        val baseColors = if (themeColor == "系统" && Build.VERSION.SDK_INT >= 31) { if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context) } else appColors(themeColor, dark)
        if (dark) baseColors.copy(surface = Color.Black, background = Color.Black) else baseColors.copy(surfaceContainerLow = lerp(baseColors.surfaceContainerLow, baseColors.primary, .025f))
    }
    val activity = context as? ComponentActivity
    LaunchedEffect(activity,dark) {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = !dark
            WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = !dark
            if (Build.VERSION.SDK_INT >= 29) window.isStatusBarContrastEnforced = false
        }
    }
    MaterialTheme(colorScheme = colorScheme) {
        CompositionLocalProvider(
            LocalCardHeaderColor provides if (dark) colorScheme.primaryContainer else lerp(colorScheme.primaryContainer, colorScheme.primary, .08f)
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
                        Screen.INPUT -> InputScreen(vm,ui,keyboardVisible)
                        Screen.EDIT -> EditScreen(vm,ui,keyboardVisible)
                        Screen.RESULT -> ResultScreen(vm,ui,keyboardVisible) {
                            scope.launch { snackbar.showSnackbar("已复制") }
                        }
                        Screen.SETTINGS -> SettingsScreen(vm,ui,keyboardVisible,themeColor,themeMode,
                            { themeColor = it; prefs.edit().putString("theme_color",it).apply() },
                            { themeMode = it; prefs.edit().putString("theme_mode",it).apply() })
                        Screen.HISTORY -> HistoryScreen(vm,ui,historyState,query,stars,
                            { query = it },{ stars = it },keyboardVisible)
                        Screen.HISTORY_DETAIL -> ui.detail?.let { DetailScreen(vm,ui,it) }
                    }
                }
                if (!keyboardVisible) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).shadow(30.dp, CircleShape, ambientColor = Color.Black.copy(alpha = if (dark) .48f else .22f), spotColor = Color.Black.copy(alpha = if (dark) .48f else .22f))) {
                    Row(Modifier.padding(5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        FloatingNavItem("创作", Icons.Default.Edit, screen == Screen.INPUT || screen == Screen.EDIT || screen == Screen.RESULT, !ui.busy && ui.ready) { vm.work() }
                        FloatingNavItem("历史", Icons.Default.History, (screen == Screen.HISTORY || screen == Screen.HISTORY_DETAIL), !ui.busy && ui.ready) { vm.navigate(Screen.HISTORY) }
                        FloatingNavItem("设置", Icons.Default.Settings, screen == Screen.SETTINGS, !ui.busy && ui.ready) { vm.navigate(Screen.SETTINGS) }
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
