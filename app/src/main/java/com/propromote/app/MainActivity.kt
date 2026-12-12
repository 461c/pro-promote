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
import androidx.compose.animation.core.CubicBezierEasing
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
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(ui.ready) { if (ui.ready) loaded = true }
    val historyState = rememberLazyListState()
    val favoriteState = rememberLazyListState()
    val detailScroll = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val settingsScroll = rememberScrollState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val travel = with(density) { 32.dp.roundToPx() }
    val ime = WindowInsets.ime
    val keyboardVisible by remember(ime,density) { derivedStateOf { ime.getBottom(density) > 0 } }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { vm.persist() }
    BackHandler(enabled = ui.cancellable || screen in listOf(Screen.HISTORY_DETAIL, Screen.FAVORITES, Screen.HISTORY, Screen.SETTINGS, Screen.CONNECTION, Screen.BACKUP)) {
        when {
            ui.cancellable -> vm.cancel()
            screen == Screen.HISTORY_DETAIL -> vm.closeDetail()
            screen == Screen.FAVORITES -> vm.navigate(Screen.HISTORY)
            screen == Screen.CONNECTION || screen == Screen.BACKUP -> vm.navigate(Screen.SETTINGS)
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
                key(ui.tabEpoch) {
                val resultDraft = if (screen == Screen.RESULT) vm.draft.collectAsStateWithLifecycle().value else null
                AnimatedContent(
                    targetState = screen to resultDraft,
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopStart,
                    transitionSpec = {
                        val direction = when {
                            !loaded -> 0
                            targetState.first == Screen.INPUT && (initialState.first == Screen.EDIT || initialState.first == Screen.RESULT) -> -2
                            targetState.first == Screen.HISTORY_DETAIL -> 1
                            initialState.first == Screen.HISTORY_DETAIL -> -1
                            initialState.first == Screen.HISTORY && targetState.first == Screen.FAVORITES -> 1
                            initialState.first == Screen.FAVORITES && targetState.first == Screen.HISTORY -> -1
                            initialState.first == Screen.SETTINGS && targetState.first.isSettingsChild -> 1
                            initialState.first.isSettingsChild && targetState.first == Screen.SETTINGS -> -1
                            initialState.first == Screen.INPUT && targetState.first == Screen.EDIT -> 1
                            initialState.first == Screen.EDIT && targetState.first == Screen.RESULT -> 1
                            initialState.first == Screen.RESULT && targetState.first == Screen.EDIT -> -1
                            else -> 0
                        }
                        if (direction == 0) {
                            (EnterTransition.None togetherWith ExitTransition.None).using(null)
                        } else if (direction == -2) {
                            val curve = CubicBezierEasing(.2f, 0f, 0f, 1f)
                            val enter = slideInHorizontally(tween(310, easing = curve)) { -it / 2 } + fadeIn(tween(220))
                            val exit = slideOutHorizontally(tween(270, easing = curve)) { it } + fadeOut(tween(210))
                            (enter togetherWith exit).using(null)
                        } else {
                            // Material shared axis X. Fade through the surface, with no scaling.
                            val distance = direction * travel
                            val motion = CubicBezierEasing(.2f, 0f, 0f, 1f)
                            val enter = slideInHorizontally(tween(300, easing = motion)) { distance } +
                                fadeIn(tween(195, delayMillis = 90, easing = motion))
                            val exit = slideOutHorizontally(tween(300, easing = motion)) { -distance } +
                                fadeOut(tween(95, easing = CubicBezierEasing(.3f, 0f, 1f, 1f)))
                            (enter togetherWith exit).using(null)
                        }
                    }, label = "页面切换"
                ) { page ->
                    when (page.first) {
                        Screen.INPUT -> InputScreen(vm,ui,keyboardVisible)
                        Screen.EDIT -> EditScreen(vm,ui,keyboardVisible)
                        Screen.RESULT -> ResultScreen(vm,ui,keyboardVisible,requireNotNull(page.second)) {
                            scope.launch { snackbar.showSnackbar("已复制") }
                        }
                        Screen.SETTINGS -> SettingsScreen(vm,ui,settingsScroll,themeColor,themeMode,
                            { themeColor = it; prefs.edit().putString("theme_color",it).apply() },
                            { themeMode = it; prefs.edit().putString("theme_mode",it).apply() })
                        Screen.BACKUP -> BackupScreen(vm,ui)
                        Screen.CONNECTION -> ConnectionScreen(vm,ui,keyboardVisible)
                        Screen.HISTORY -> HistoryScreen(vm,ui,historyState,false)
                        Screen.FAVORITES -> HistoryScreen(vm,ui,favoriteState,true)
                        Screen.HISTORY_DETAIL -> {
                            val initial = remember { ui.detail }
                            (ui.detail ?: initial)?.let { record ->
                                detailScroll.SaveableStateProvider(record.entry.id) {
                                    DetailScreen(vm,ui,record,rememberLazyListState()) {
                                        scope.launch { snackbar.showSnackbar("已复制") }
                                    }
                                }
                            }
                        }
                    }
                }
                }
                if (!keyboardVisible) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).shadow(30.dp, CircleShape, ambientColor = Color.Black.copy(alpha = if (dark) .48f else .22f), spotColor = Color.Black.copy(alpha = if (dark) .48f else .22f))) {
                    Row(Modifier.padding(5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        FloatingNavItem("创作", Icons.Default.Edit, screen == Screen.INPUT || screen == Screen.EDIT || screen == Screen.RESULT, !ui.busy && ui.ready) { vm.tab(Screen.INPUT) }
                        FloatingNavItem("历史", Icons.Default.History, (screen == Screen.HISTORY || screen == Screen.FAVORITES || screen == Screen.HISTORY_DETAIL), !ui.busy && ui.ready) { vm.tab(Screen.HISTORY) }
                        FloatingNavItem("设置", Icons.Default.Settings, screen == Screen.SETTINGS || screen == Screen.CONNECTION || screen == Screen.BACKUP, !ui.busy && ui.ready) { vm.tab(Screen.SETTINGS) }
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


private val Screen.isSettingsChild: Boolean
    get() = this == Screen.CONNECTION || this == Screen.BACKUP
