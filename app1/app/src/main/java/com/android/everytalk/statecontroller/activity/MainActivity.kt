package com.android.everytalk.statecontroller

import com.android.everytalk.util.locale.localizeUiMessage
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.android.everytalk.ui.screens.settings.SettingsImportExportHost
import com.android.everytalk.ui.screens.settings.hierarchicalEnterTransition
import com.android.everytalk.ui.screens.settings.hierarchicalExitTransition
import com.android.everytalk.ui.screens.settings.hierarchicalPopEnterTransition
import com.android.everytalk.ui.screens.settings.hierarchicalPopExitTransition
import com.android.everytalk.ui.screens.settings.settingsRouteEnterTransition
import com.android.everytalk.ui.screens.settings.settingsRouteExitTransition
import com.android.everytalk.ui.screens.settings.settingsRoutePopEnterTransition
import com.android.everytalk.ui.screens.settings.settingsRoutePopExitTransition
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.android.everytalk.util.AppToast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
// Removed SharedPreferencesDataSource import
import com.android.everytalk.navigation.Screen
import com.android.everytalk.ui.screens.MainScreen.AppDrawerContent
import com.android.everytalk.ui.screens.MainScreen.ChatScreen
import com.android.everytalk.ui.screens.ImageGeneration.ImageGenerationScreen
import com.android.everytalk.ui.screens.appinfo.AppInfoScreen
import com.android.everytalk.ui.screens.appinfo.DataManagementScreen
import com.android.everytalk.ui.screens.appinfo.PrivacyPolicyScreen
import com.android.everytalk.ui.screens.appinfo.SubscriptionScreen
import com.android.everytalk.ui.screens.settings.SettingsScreen
import com.android.everytalk.ui.components.splash.PixelPenguinSplash
import com.android.everytalk.ui.components.auth.AccountSwitchProtectionDialog
import com.android.everytalk.ui.components.auth.FeatureGatePromptHost
import com.android.everytalk.data.auth.Feature
import com.android.everytalk.ui.theme.App1Theme
import com.android.everytalk.util.AgentNotificationManager
import com.android.everytalk.util.message.MAX_EXTERNAL_TRANSFER_BYTES
import com.android.everytalk.util.storage.readAtMost
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

class AppViewModelFactory(
    private val application: Application
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(AppViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return AppViewModel(application) as T
        }
        throw IllegalArgumentException("未知的 ViewModel 类: ${modelClass.name}")
    }
}

private val defaultDrawerWidth = 320.dp
private const val NAVIGATION_ROUTE_WAIT_TIMEOUT_MS = 1_000L
private const val TRIM_MEMORY_RUNNING_LOW_LEVEL = 10
private const val SHARED_TEXT_TOO_LARGE_MESSAGE = "分享文本过大（最大 256KB）"

/**
 * 首次打开前只保留抽屉宽度，避免冷启动同时创建屏幕外的历史列表。
 * 拖动开始、点击打开或恢复为打开状态时立即挂载；之后保持内容，关闭动画和对话框不受影响。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeferredDrawerContent(drawerState: DrawerState, content: @Composable () -> Unit) {
    var mounted by remember(drawerState) { mutableStateOf(false) }
    val widthPx = with(LocalDensity.current) { defaultDrawerWidth.toPx() }
    val opening by remember(drawerState, widthPx) {
        derivedStateOf {
            drawerState.currentValue != DrawerValue.Closed ||
                drawerState.targetValue != DrawerValue.Closed ||
                (drawerState.currentOffset.isFinite() && drawerState.currentOffset > -widthPx + 1f)
        }
    }
    if (mounted || opening) {
        SideEffect { mounted = true }
        content()
    } else {
        Spacer(Modifier.width(defaultDrawerWidth).fillMaxHeight())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberDrawerSessionKey(drawerState: DrawerState): Int {
    var drawerSessionKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(drawerState) {
        var wasDrawerActive = drawerState.currentValue != DrawerValue.Closed ||
            drawerState.targetValue != DrawerValue.Closed
        var wasDrawerTargetClosed = drawerState.targetValue == DrawerValue.Closed

        snapshotFlow { drawerState.currentValue to drawerState.targetValue }.collect { (currentValue, targetValue) ->
            val isDrawerActive = currentValue != DrawerValue.Closed || targetValue != DrawerValue.Closed
            val isDrawerTargetClosed = targetValue == DrawerValue.Closed
            if ((!wasDrawerActive && isDrawerActive) || (wasDrawerTargetClosed && !isDrawerTargetClosed)) {
                drawerSessionKey += 1
            }
            wasDrawerActive = isDrawerActive
            wasDrawerTargetClosed = isDrawerTargetClosed
        }
    }

    return drawerSessionKey
}

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : AppCompatActivity() {

    private var fileContentToSave: String? = null
    private lateinit var appViewModel: AppViewModel
    // 主题在 ViewModel 创建前就要组合，强调色先放在 Activity 级状态里，ViewModel 就绪后同步。
    private val accentState = androidx.compose.runtime.mutableStateOf(com.android.everytalk.ui.theme.AccentColor.Default)
    /** 浏览器回调只请求打开账户页；是否登录成功仍由认证层核验。 */
    private var openAccountAfterCallback by mutableStateOf(false)
    private val createDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        val content = fileContentToSave.also { fileContentToSave = null }
        if (uri != null && content != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val outputStream = contentResolver.openOutputStream(uri)
                        ?: throw IOException("无法打开导出文件")
                    outputStream.use {
                        it.write(content.toByteArray(Charsets.UTF_8))
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("MainActivity", "Failed to save file content", e)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 部分系统只输出首帧时间。冷进程调试时从进程创建计时，不记录账号或会话内容。
        if (com.android.everytalk.BuildConfig.DEBUG) {
            fullyDrawnReporter.addOnReportDrawnListener {
                val elapsed = android.os.SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()
                android.util.Log.i("EveryTalkStartup", "fullyDrawnSinceProcessMs=$elapsed")
            }
        }
        // 两台手机都停在前台时也要获知对方的更改；原先只能等回前台或后台 15 分钟任务。
        // 后台立即停止轮询；调度层继续校验登录、联网、限流和唯一任务，本地模式不会发请求。
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // 实时通道在线时修改靠 changed 推送；整轮同步要读几千条记录，只隔 5 分钟兜底一次。
                var lastPoll = System.currentTimeMillis()
                while (true) {
                    delay(30_000)
                    if (com.android.everytalk.data.sync.LiveSync.connected && System.currentTimeMillis() - lastPoll < 5 * 60_000L) continue
                    lastPoll = System.currentTimeMillis()
                    com.android.everytalk.service.SyncScheduler.request(applicationContext)
                }
            }
        }
        intent.data?.let(com.android.everytalk.data.computer.CloudflareOAuthCallbackBus::publish)
        intent.data?.let(com.android.everytalk.data.mcp.McpOAuthCallbackBus::publish)
        intent.data?.let { uri ->
            if (com.android.everytalk.data.account.AccountOAuthCallbackBus.publish(uri)) openAccountAfterCallback = true
        }
        
        // 处理分享过来的内容（首次启动）
        handleIncomingShareIntent(intent)
        
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // 首帧即按当前深浅色配置透明系统栏样式，避免无参 enableEdgeToEdge 默认遮罩与后续 Compose 图标切换产生闪烁。
        val isNightMode = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val transparentBarStyle = if (isNightMode) {
            androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = transparentBarStyle,
            navigationBarStyle = transparentBarStyle,
        )
        
        // 强制设置导航栏完全透明
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        
        setContent {
            App1Theme(dynamicColor = false, accentColor = accentState.value) {
                // 根据当前主题动态设置状态栏和导航栏图标颜色
                var showAnimatedSplash by remember { mutableStateOf(savedInstanceState == null) }
                // 冷启动等 GIF 解码成功再加载聊天页，避免抢占开屏首帧；恢复时直接挂载主界面。
                var mainContentStarted by remember { mutableStateOf(!showAnimatedSplash) }
                val isDarkTheme = isSystemInDarkTheme()
                val windowInsetsController = WindowInsetsControllerCompat(window, window.decorView)
                // 深色模式下开屏背景为纯黑，系统栏图标全程跟随主题，不在开屏期间切黑并在退出时闪回白色。
                val useDarkSystemBarIcons = !isDarkTheme
                SideEffect {
                    windowInsetsController.isAppearanceLightNavigationBars = useDarkSystemBarIcons
                    windowInsetsController.isAppearanceLightStatusBars = useDarkSystemBarIcons
                }

                Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    if (showAnimatedSplash) {
                        PixelPenguinSplash(
                            modifier = Modifier.zIndex(1f),
                            onImageReady = { mainContentStarted = true },
                            onFinished = {
                                showAnimatedSplash = false
                                mainContentStarted = true
                            },
                        )
                    }

                    if (mainContentStarted) {
                    val navController = rememberNavController()
                    // 导入导出是覆盖当前页面的操作，不改变导航栈或当前设置页签。
                    var showImportExportDialog by rememberSaveable { mutableStateOf(false) }
                    val openImportExport: () -> Unit = { showImportExportDialog = true }
                    val coroutineScope = rememberCoroutineScope()

                    appViewModel = viewModel(
                        factory = AppViewModelFactory(
                            application
                        )
                    )
                    val currentAccent by appViewModel.accentColor.collectAsStateWithLifecycle()
                    LaunchedEffect(currentAccent) { accentState.value = currentAccent }
                    val downloadPermission by appViewModel.computerManager.downloadPermissionRequest.collectAsStateWithLifecycle()
                    val downloadPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                        appViewModel.computerManager.downloadPermissionRequest.value?.complete(granted)
                    }
                    LaunchedEffect(downloadPermission) {
                        if (downloadPermission != null) downloadPermissionLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    }
                    val authState by appViewModel.authRepository.state.collectAsStateWithLifecycle()
                    val subscriptionLocked = remember(authState) {
                        appViewModel.featureGate.isLocked(Feature.MEMBERSHIP)
                    }

                    // 即使浏览器授权期间进程被回收，也把回调结果展示在账户页，而不是停留在聊天首页。
                    LaunchedEffect(openAccountAfterCallback) {
                        if (openAccountAfterCallback) {
                            // 启动登录页尚未挂载主导航时，由启动入口等待认证结果后直接进入 App。
                            if (navController.currentDestination != null) {
                                navController.navigate(Screen.ACCOUNT_SCREEN) { launchSingleTop = true }
                            }
                            openAccountAfterCallback = false
                        }
                    }

                    val expandedDrawerItemIndex by appViewModel.expandedDrawerItemIndex.collectAsStateWithLifecycle()
                    val isLoadingHistoryData by appViewModel.isLoadingHistoryData.collectAsStateWithLifecycle()

                    LaunchedEffect(appViewModel.snackbarMessage) {
                        appViewModel.snackbarMessage.collectLatest { message ->
                            AppToast.show(this@MainActivity, message)
                        }
                    }

                    LaunchedEffect(Unit) {
                        appViewModel.exportRequest.collectLatest { (fileName, content) ->
                            fileContentToSave = content
                            createDocument.launch(fileName)
                        }
                    }

                    com.android.everytalk.ui.screens.account.AccountEntryGate(
                        manager = appViewModel.accountManager,
                        authRepository = appViewModel.authRepository,
                    ) {
                    // 系统首帧可能只是开屏。账号入口放行、开屏消失且历史加载结束后，才报告主界面绘制完成。
                    androidx.activity.compose.ReportDrawnWhen { !showAnimatedSplash && !isLoadingHistoryData }
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = MaterialTheme.colorScheme.background,
                        contentWindowInsets = WindowInsets(0, 0, 0, 0), // 允许内容延伸到系统栏区域
                    ) { contentPadding ->
                        val density = LocalDensity.current
                        val screenWidthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }

                        // 处理抽屉的返回键逻辑 - 最低优先级，只在抽屉打开时有效
                        BackHandler(enabled = !appViewModel.drawerState.isClosed) {
                            coroutineScope.launch {
                                appViewModel.drawerState.close()
                            }
                        }

                        // 🎯 根据代码块滚动状态动态控制抽屉手势
                        val isCodeBlockScrolling by appViewModel.gestureManager.isCodeBlockScrolling.collectAsStateWithLifecycle()
                        val drawerSessionKey = rememberDrawerSessionKey(appViewModel.drawerState)

                        DismissibleNavigationDrawer(
                            drawerState = appViewModel.drawerState,
                            gesturesEnabled = !isCodeBlockScrolling, // 代码块滚动时禁用抽屉手势
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(contentPadding),
                            drawerContent = {
                                DeferredDrawerContent(appViewModel.drawerState) {
                                    val navBackStackEntryState = navController.currentBackStackEntryAsState()
                                    val currentRoute = navBackStackEntryState.value?.destination?.route
                                    val isImageGenerationMode = false

                                    suspend fun waitForRoute(route: String) {
                                        withTimeoutOrNull(NAVIGATION_ROUTE_WAIT_TIMEOUT_MS) {
                                            snapshotFlow { navBackStackEntryState.value?.destination?.route }
                                                .filter { it == route }
                                                .first()
                                        }
                                    }

                                    LaunchedEffect(drawerSessionKey, isImageGenerationMode) {
                                        if (drawerSessionKey > 0 && expandedDrawerItemIndex != null) {
                                            appViewModel.setExpandedDrawerItemIndex(null)
                                        }
                                    }

                                    // 置顶集合状态
                                    val pinnedIds = if (isImageGenerationMode) {
                                        appViewModel.stateHolder.pinnedImageConversationIds.collectAsStateWithLifecycle().value
                                    } else {
                                        appViewModel.stateHolder.pinnedTextConversationIds.collectAsStateWithLifecycle().value
                                    }

                                    // 侧栏内容常驻组合，不再每次打开整棵重建；临时状态由 sessionKey 在内部重置，
                                    // 打开时把当前会话滚到列表中部。
                                    val drawerListState = rememberLazyListState()
                                    key(isImageGenerationMode) {
                                        // 监听同一个账户状态，修改头像或昵称后侧栏立即更新，无需重启。
                                        val accountState by appViewModel.accountManager.state.collectAsStateWithLifecycle()
                                        AppDrawerContent(
                                            listState = drawerListState,
                                            sessionKey = drawerSessionKey,
                                            runningConversationIds = appViewModel.runningConversationIds.collectAsStateWithLifecycle().value,
                                            accountAvatarUrl = accountState.user?.avatarUrl,
                                            accountName = accountState.user?.displayName,
                                            historicalConversations = if (isImageGenerationMode) appViewModel.imageGenerationHistoricalConversations.collectAsStateWithLifecycle().value else appViewModel.historicalConversations.collectAsStateWithLifecycle().value,
                                            loadedHistoryIndex = if (isImageGenerationMode) appViewModel.loadedImageGenerationHistoryIndex.collectAsStateWithLifecycle().value else appViewModel.loadedHistoryIndex.collectAsStateWithLifecycle().value,
                                            currentConversationId = if (isImageGenerationMode) appViewModel.stateHolder._currentImageGenerationConversationId.collectAsStateWithLifecycle().value else appViewModel.stateHolder._currentConversationId.collectAsStateWithLifecycle().value,
                                            onConversationSearchClick = {
                                                appViewModel.simpleModeManager.setIntendedMode(
                                                    SimpleModeManager.ModeType.TEXT,
                                                    showToast = false,
                                                )
                                                appViewModel.setConversationSearchActive(true)
                                                navController.navigate(Screen.CHAT_SCREEN) {
                                                    popUpTo(navController.graph.startDestinationRoute!!) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                                coroutineScope.launch {
                                                    appViewModel.drawerState.close()
                                                }
                                            },
                                            onImageGenerationConversationClick = { index, targetSessionId ->
                                            // 先声明意图模式，避免因内容/索引造成的误判
                                            // 跨模式点击时显示 Toast 提示
                                            appViewModel.simpleModeManager.setIntendedMode(SimpleModeManager.ModeType.IMAGE, showToast = !isImageGenerationMode)
                                            // 跨模式点击时，先跳转到图像生成页
                                            if (!isImageGenerationMode) {
                                                navController.navigate(Screen.IMAGE_GENERATION_SCREEN) {
                                                    popUpTo(navController.graph.startDestinationRoute!!) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                                coroutineScope.launch {
                                                    // 等待目标 route 生效，超时后仍加载以避免操作卡住。
                                                    waitForRoute(Screen.IMAGE_GENERATION_SCREEN)
                                                    // 🔥 修复：不清除文本模式索引，保持两个模式独立
                                                    // appViewModel.stateHolder._loadedHistoryIndex.value = null
                                                    appViewModel.loadImageGenerationConversationFromHistory(index, targetSessionId)
                                                    appViewModel.drawerState.close()
                                                }
                                            } else {
                                                // 同模式内点击，直接加载
                                                // 🔥 修复：不清除文本模式索引，保持两个模式独立
                                                // appViewModel.stateHolder._loadedHistoryIndex.value = null
                                                appViewModel.loadImageGenerationConversationFromHistory(index, targetSessionId)
                                                coroutineScope.launch { appViewModel.drawerState.close() }
                                            }
                                        },
                                        onConversationClick = { index, targetSessionId ->
                                            // 先声明意图模式，避免因内容/索引造成的误判
                                            // 跨模式点击时显示 Toast 提示
                                            appViewModel.simpleModeManager.setIntendedMode(SimpleModeManager.ModeType.TEXT, showToast = isImageGenerationMode)
                                            // 跨模式点击时，先跳转到文本聊天页
                                            if (isImageGenerationMode) {
                                                navController.navigate(Screen.CHAT_SCREEN) {
                                                    popUpTo(navController.graph.startDestinationRoute!!) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                                coroutineScope.launch {
                                                    // 等待目标 route 生效，超时后仍加载以避免操作卡住。
                                                    waitForRoute(Screen.CHAT_SCREEN)
                                                    // 🔥 修复：不清除图像模式索引，保持两个模式独立
                                                    // appViewModel.stateHolder._loadedImageGenerationHistoryIndex.value = null
                                                    appViewModel.loadConversationFromHistory(index, targetSessionId)
                                                    appViewModel.drawerState.close()
                                                }
                                            } else {
                                                // 同模式内点击，直接加载
                                                // 🔥 修复：不清除图像模式索引，保持两个模式独立
                                                // appViewModel.stateHolder._loadedImageGenerationHistoryIndex.value = null
                                                appViewModel.loadConversationFromHistory(index, targetSessionId)
                                                coroutineScope.launch { appViewModel.drawerState.close() }
                                            }
                                        },
                                        onNewChatClick = {
                                            if (isImageGenerationMode) {
                                                // 从图像模式切换到文本模式，显示 Toast
                                                appViewModel.simpleModeManager.setIntendedMode(SimpleModeManager.ModeType.TEXT, showToast = true)
                                                coroutineScope.launch { appViewModel.drawerState.close() }
                                                // 🔥 修复：不清除图像模式索引，保持两个模式独立
                                                // appViewModel.stateHolder._loadedImageGenerationHistoryIndex.value = null
                                                navController.navigate(Screen.CHAT_SCREEN) {
                                                    popUpTo(navController.graph.startDestinationRoute!!) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                                appViewModel.startNewChat()
                                            } else {
                                                appViewModel.startNewChat()
                                            }
                                            coroutineScope.launch { appViewModel.drawerState.close() }
                                        },
                                        onCreateConversationInGroup = { groupName ->
                                            if (isImageGenerationMode) {
                                                appViewModel.simpleModeManager.setIntendedMode(
                                                    SimpleModeManager.ModeType.TEXT,
                                                    showToast = true,
                                                )
                                                coroutineScope.launch { appViewModel.drawerState.close() }
                                                navController.navigate(Screen.CHAT_SCREEN) {
                                                    popUpTo(navController.graph.startDestinationRoute!!) {
                                                        saveState = true
                                                    }
                                                    launchSingleTop = true
                                                    restoreState = true
                                                }
                                            } else {
                                                coroutineScope.launch { appViewModel.drawerState.close() }
                                            }
                                            appViewModel.startNewChatInGroup(groupName)
                                        },
                                        onRenameRequest = { index, newName ->
                                            appViewModel.renameConversation(
                                                index,
                                                newName,
                                                isImageGeneration = isImageGenerationMode
                                            )
                                        },
                                        onDeleteRequest = { index ->
                                            if (isImageGenerationMode) {
                                                appViewModel.deleteImageGenerationConversation(index)
                                            } else {
                                                appViewModel.deleteConversation(index)
                                            }
                                        },
                                        onClearAllConversationsRequest = appViewModel::clearAllConversations,
                                        onClearAllImageGenerationConversationsRequest = appViewModel::clearAllImageGenerationConversations,
                                        showClearImageHistoryDialog = appViewModel.showClearImageHistoryDialog.collectAsStateWithLifecycle().value,
                                        onShowClearImageHistoryDialog = appViewModel::showClearImageHistoryDialog,
                                        onDismissClearImageHistoryDialog = appViewModel::dismissClearImageHistoryDialog,
                                        getPreviewForIndex = { index ->
                                            appViewModel.getConversationPreviewText(
                                                index,
                                                isImageGenerationMode
                                            )
                                        },
                                        getFullTextForIndex = { index ->
                                            appViewModel.getConversationFullText(
                                                index,
                                                isImageGenerationMode
                                            )
                                        },
                                        onAppInfoClick = {
                                            navController.navigate(Screen.APP_INFO_SCREEN) {
                                                launchSingleTop = true
                                            }
                                            coroutineScope.launch {
                                                appViewModel.drawerState.close()
                                            }
                                        },
                                        onImageGenerationClick = {
                                            // 从文本模式切换到图像模式，显示 Toast
                                            appViewModel.simpleModeManager.setIntendedMode(SimpleModeManager.ModeType.IMAGE, showToast = !isImageGenerationMode)
                                            coroutineScope.launch { appViewModel.drawerState.close() }
                                            // 🔥 修复：不清除文本模式索引，保持两个模式独立
                                            // appViewModel.stateHolder._loadedHistoryIndex.value = null
                                            navController.navigate(Screen.IMAGE_GENERATION_SCREEN) {
                                                popUpTo(navController.graph.startDestinationRoute!!) {
                                                    saveState = true
                                                }
                                                launchSingleTop = true
                                                restoreState = true
                                            }
                                            appViewModel.startNewImageGeneration()
                                        },
                                        isLoadingHistoryData = isLoadingHistoryData,
                                        isImageGenerationMode = isImageGenerationMode,
                                        expandedItemIndex = expandedDrawerItemIndex,
                                        onExpandItem = { index -> appViewModel.setExpandedDrawerItemIndex(index) },
                                        pinnedIds = pinnedIds,
                                        onTogglePin = { index ->
                                            appViewModel.togglePinForConversation(index, isImageGenerationMode)
                                        },
                                        conversationGroups = appViewModel.stateHolder.conversationGroups.collectAsStateWithLifecycle().value,
                                        onCreateGroup = { groupName -> appViewModel.createGroup(groupName) },
                                        onRenameGroup = { oldName, newName -> appViewModel.renameGroup(oldName, newName) },
                                        onDeleteGroup = { groupName -> appViewModel.deleteGroup(groupName) },
                                        onMoveConversationToGroup = { index, groupName, isImageGen -> appViewModel.moveConversationToGroup(index, groupName, isImageGen) },
                                        expandedGroups = appViewModel.stateHolder.expandedGroups.collectAsStateWithLifecycle().value,
                                        onToggleGroup = { groupKey -> appViewModel.toggleGroupExpanded(groupKey) },
                                        isGroupSectionExpanded = appViewModel.stateHolder.isGroupSectionExpanded.collectAsStateWithLifecycle().value,
                                        onToggleGroupSection = { appViewModel.toggleGroupSectionExpanded() },
                                        computers = appViewModel.computers.collectAsStateWithLifecycle().value,
                                        groupComputerIds = appViewModel.stateHolder.conversationGroupComputerIds.collectAsStateWithLifecycle().value,
                                        onSelectGroupComputer = { groupName, computerId ->
                                            appViewModel.setConversationGroupComputer(groupName, computerId)
                                        },
                                        onShareConversation = { index ->
                                            appViewModel.shareConversation(index, isImageGenerationMode)
                                        }
                                        )
                                    }
                                }
                            }
                        ) {
                            NavHost(
                                navController = navController,
                                startDestination = Screen.CHAT_SCREEN,
                                modifier = Modifier
                                    .fillMaxSize(),
                                // navigation-compose 2.10 起侧滑手势预览不再使用页面的 popEnter/popExit，
                                // 而是这两个参数（默认淡入+缩小）。沿用层级动画，侧滑时实时预览横向推出。
                                predictivePopEnterTransition = {
                                    settingsRoutePopEnterTransition(initialState.destination.route, targetState.destination.route)
                                },
                                predictivePopExitTransition = {
                                    settingsRoutePopExitTransition(initialState.destination.route, targetState.destination.route)
                                },
                            ) {
                                composable(
                                    route = Screen.CHAT_SCREEN,
                                    enterTransition = {
                                        androidx.compose.animation.fadeIn(
                                            animationSpec = tween(
                                                durationMillis = 280,
                                                easing = FastOutSlowInEasing
                                            )
                                        )
                                    },
                                    exitTransition = {
                                        androidx.compose.animation.fadeOut(
                                            animationSpec = tween(
                                                durationMillis = 220,
                                                easing = FastOutSlowInEasing
                                            )
                                        )
                                    },
                                    popEnterTransition = {
                                        androidx.compose.animation.fadeIn(
                                            animationSpec = tween(
                                                durationMillis = 280,
                                                easing = FastOutSlowInEasing
                                            )
                                        )
                                    },
                                    popExitTransition = {
                                        androidx.compose.animation.fadeOut(
                                            animationSpec = tween(
                                                durationMillis = 220,
                                                easing = FastOutSlowInEasing
                                            )
                                        )
                                    }
                                ) {
                                    ChatScreen(viewModel = appViewModel, navController = navController)
                                }
                               composable(
                                   route = Screen.IMAGE_GENERATION_SCREEN,
                                   enterTransition = {
                                       androidx.compose.animation.fadeIn(
                                           animationSpec = tween(
                                               durationMillis = 280,
                                               easing = FastOutSlowInEasing
                                           )
                                       )
                                   },
                                   exitTransition = {
                                       androidx.compose.animation.fadeOut(
                                           animationSpec = tween(
                                               durationMillis = 220,
                                               easing = FastOutSlowInEasing
                                           )
                                       )
                                   },
                                   popEnterTransition = {
                                       androidx.compose.animation.fadeIn(
                                           animationSpec = tween(
                                               durationMillis = 280,
                                               easing = FastOutSlowInEasing
                                           )
                                       )
                                   },
                                   popExitTransition = {
                                       androidx.compose.animation.fadeOut(
                                           animationSpec = tween(
                                               durationMillis = 220,
                                               easing = FastOutSlowInEasing
                                           )
                                       )
                                   }
                               ) {
                                    // 兼容升级前恢复的旧路由，统一回到聊天页。
                                    LaunchedEffect(Unit) {
                                        appViewModel.simpleModeManager.setIntendedMode(SimpleModeManager.ModeType.TEXT)
                                        navController.navigate(Screen.CHAT_SCREEN) { popUpTo(Screen.IMAGE_GENERATION_SCREEN) { inclusive = true }; launchSingleTop = true }
                                    }
                               }
                                composable(
                                    route = Screen.SETTINGS_SCREEN,
                                    enterTransition = {
                                        settingsRouteEnterTransition(initialState.destination.route, targetState.destination.route)
                                    },
                                    exitTransition = {
                                        settingsRouteExitTransition(initialState.destination.route, targetState.destination.route)
                                    },
                                    popEnterTransition = {
                                        settingsRoutePopEnterTransition(initialState.destination.route, targetState.destination.route)
                                    },
                                    popExitTransition = {
                                        settingsRoutePopExitTransition(initialState.destination.route, targetState.destination.route)
                                    }
                                 ) {
                                     SettingsScreen(
                                         viewModel = appViewModel,
                                         navController = navController,
                                         onImportExport = openImportExport,
                                     )
                                 }
                                composable(
                                    route = Screen.ACCOUNT_SCREEN,
                                    enterTransition = { hierarchicalEnterTransition() },
                                    exitTransition = { hierarchicalExitTransition() },
                                    popEnterTransition = { hierarchicalPopEnterTransition() },
                                    popExitTransition = { hierarchicalPopExitTransition() },
                                ) {
                                    // 进入登录页时记住来源；认证协调器可能先消费动作，不能再读 hasPendingLogin。
                                    val returnAfterLogin = remember { appViewModel.featureGateCoordinator.hasPendingLogin() }
                                    DisposableEffect(Unit) {
                                        onDispose {
                                            if (appViewModel.accountManager.state.value.user == null) {
                                                appViewModel.featureGateCoordinator.cancel()
                                            }
                                        }
                                    }
                                    com.android.everytalk.ui.screens.account.AccountScreen(
                                        manager = appViewModel.accountManager,
                                        onBack = {
                                            appViewModel.featureGateCoordinator.cancel()
                                            navController.popBackStack()
                                        },
                                        onPrivacy = { navController.navigate(Screen.PRIVACY_POLICY_SCREEN) },
                                        onContinueWithoutAccount = {
                                            appViewModel.authRepository.chooseLocalOnly()
                                            appViewModel.featureGateCoordinator.cancel()
                                            navController.popBackStack()
                                        },
                                        showBackButton = true,
                                        onSignedIn = {
                                            if (returnAfterLogin) {
                                                navController.popBackStack()
                                            }
                                        },
                                        onLogout = { appViewModel.authRepository.logout() },
                                        accountDataActions = {
                                            com.android.everytalk.ui.screens.settings.AccountDataActions(
                                                controller = appViewModel.syncController,
                                                onResumeUpload = { appViewModel.syncController.decideEpoch(true) },
                                            )
                                        },
                                    )
                                }
                                composable(
                                    route = Screen.COMPUTER_SCREEN,
                                    enterTransition = {
                                        settingsRouteEnterTransition(initialState.destination.route, targetState.destination.route)
                                    },
                                    exitTransition = {
                                        settingsRouteExitTransition(initialState.destination.route, targetState.destination.route)
                                    },
                                    popEnterTransition = {
                                        settingsRoutePopEnterTransition(initialState.destination.route, targetState.destination.route)
                                    },
                                    popExitTransition = {
                                        settingsRoutePopExitTransition(initialState.destination.route, targetState.destination.route)
                                    },
                                ) {
                                    com.android.everytalk.ui.screens.computer.ComputerNeutralTheme {
                                        com.android.everytalk.ui.screens.computer.ComputerScreen(
                                            viewModel = appViewModel,
                                            navController = navController,
                                            onImportExport = openImportExport,
                                        )
                                    }
                                }
                                composable(
                                    route = Screen.COMPUTER_DETAIL_SCREEN,
                                    arguments = listOf(
                                        androidx.navigation.navArgument("computerId") {
                                            type = androidx.navigation.NavType.StringType
                                        },
                                    ),
                                    enterTransition = { hierarchicalEnterTransition() },
                                    exitTransition = { hierarchicalExitTransition() },
                                    popEnterTransition = { hierarchicalPopEnterTransition() },
                                    popExitTransition = { hierarchicalPopExitTransition() },
                                ) { entry ->
                                    val computerId = entry.arguments?.getString("computerId").orEmpty()
                                    com.android.everytalk.ui.screens.computer.ComputerNeutralTheme {
                                        com.android.everytalk.ui.screens.computer.ComputerDetailScreen(
                                            viewModel = appViewModel,
                                            navController = navController,
                                            computerId = computerId,
                                        )
                                    }
                                }
                                composable(
                                    route = Screen.SKILL_SCREEN,
                                    enterTransition = {
                                        settingsRouteEnterTransition(initialState.destination.route, targetState.destination.route)
                                    },
                                    exitTransition = {
                                        settingsRouteExitTransition(initialState.destination.route, targetState.destination.route)
                                    },
                                    popEnterTransition = {
                                        settingsRoutePopEnterTransition(initialState.destination.route, targetState.destination.route)
                                    },
                                    popExitTransition = {
                                        settingsRoutePopExitTransition(initialState.destination.route, targetState.destination.route)
                                    },
                                ) {
                                    com.android.everytalk.ui.screens.skill.SkillScreen(
                                        navController = navController,
                                        onImportExport = openImportExport,
                                    )
                                }
                                composable(
                                    route = Screen.SKILL_DOWNLOAD_SCREEN,
                                    enterTransition = { hierarchicalEnterTransition() },
                                    exitTransition = { hierarchicalExitTransition() },
                                    popEnterTransition = { hierarchicalPopEnterTransition() },
                                    popExitTransition = { hierarchicalPopExitTransition() },
                                ) {
                                    com.android.everytalk.ui.screens.skill.SkillDownloadScreen(navController = navController)
                                }
                                composable(
                                    route = Screen.SKILL_DETAIL_SCREEN,
                                    enterTransition = { hierarchicalEnterTransition() },
                                    exitTransition = { hierarchicalExitTransition() },
                                    popEnterTransition = { hierarchicalPopEnterTransition() },
                                    popExitTransition = { hierarchicalPopExitTransition() },
                                ) { entry ->
                                    com.android.everytalk.ui.screens.skill.SkillDetailScreen(
                                        navController = navController,
                                        skillId = entry.arguments?.getString("skillId").orEmpty(),
                                    )
                                }
                                composable(
                                    route = Screen.APP_INFO_SCREEN,
                                    enterTransition = { hierarchicalEnterTransition() },
                                    exitTransition = { hierarchicalExitTransition() },
                                    popEnterTransition = { hierarchicalPopEnterTransition() },
                                    popExitTransition = { hierarchicalPopExitTransition() },
                                ) {
                                    val accentColor by appViewModel.accentColor.collectAsStateWithLifecycle()
                                    val accountState by appViewModel.accountManager.state.collectAsStateWithLifecycle()
                                    val avatarPicker = rememberLauncherForActivityResult(
                                        ActivityResultContracts.PickVisualMedia(),
                                    ) { uri ->
                                        if (uri != null) appViewModel.accountManager.updateAvatar(this@MainActivity, uri)
                                    }
                                    // 只提示进入本页后新产生的消息（如换头像结果），不重放上一次账号操作的旧消息。
                                    val staleAccountMessage = remember { accountState.message }
                                    LaunchedEffect(accountState.message) {
                                        accountState.message?.takeIf { it != staleAccountMessage }?.let {
                                            android.widget.Toast.makeText(
                                                this@MainActivity,
                                                localizeUiMessage(it),
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                    AppInfoScreen(
                                        onBack = { navController.popBackStack() },
                                        onOpenAccountManagement = {
                                            navController.navigate(Screen.ACCOUNT_SCREEN) { launchSingleTop = true }
                                        },
                                        onOpenSubscription = {
                                            navController.navigate(Screen.SUBSCRIPTION_SCREEN) { launchSingleTop = true }
                                        },
                                        onOpenDataManagement = {
                                            navController.navigate(Screen.DATA_MANAGEMENT_SCREEN) {
                                                launchSingleTop = true
                                            }
                                        },
                                        onOpenMemoryManagement = {
                                            navController.navigate(Screen.MEMORY_MANAGEMENT_SCREEN) { launchSingleTop = true }
                                        },
                                        onOpenPrivacyPolicy = {
                                            navController.navigate(Screen.PRIVACY_POLICY_SCREEN) {
                                                launchSingleTop = true
                                            }
                                        },
                                        subscriptionLocked = subscriptionLocked,
                                        accentColor = accentColor,
                                        onSelectAccent = {
                                            // 立即更新主题状态；持久化异步进行，不能等重启后才生效。
                                            accentState.value = it
                                            appViewModel.setAccentColor(it)
                                        },
                                        accountAvatarUrl = accountState.user?.avatarUrl,
                                        accountName = accountState.user?.displayName,
                                        avatarEditingEnabled = !accountState.busy,
                                        onEditAvatar = {
                                            if (accountState.user == null) {
                                                navController.navigate(Screen.ACCOUNT_SCREEN) { launchSingleTop = true }
                                            } else {
                                                avatarPicker.launch(
                                                    androidx.activity.result.PickVisualMediaRequest(
                                                        ActivityResultContracts.PickVisualMedia.ImageOnly,
                                                    ),
                                                )
                                            }
                                        },
                                    )
                                }
                                composable(
                                    route = Screen.SUBSCRIPTION_SCREEN,
                                    enterTransition = { hierarchicalEnterTransition() },
                                    exitTransition = { hierarchicalExitTransition() },
                                    popEnterTransition = { hierarchicalPopEnterTransition() },
                                    popExitTransition = { hierarchicalPopExitTransition() },
                                ) {
                                    SubscriptionScreen(
                                        onBack = { navController.popBackStack() },
                                        featureGate = appViewModel.featureGate,
                                        featureGateCoordinator = appViewModel.featureGateCoordinator,
                                    )
                                }
                                composable(
                                    route = Screen.MEMORY_MANAGEMENT_SCREEN,
                                    enterTransition = { hierarchicalEnterTransition() },
                                    exitTransition = { hierarchicalExitTransition() },
                                    popEnterTransition = { hierarchicalPopEnterTransition() },
                                    popExitTransition = { hierarchicalPopExitTransition() },
                                ) {
                                    com.android.everytalk.ui.screens.appinfo.MemoryManagementScreen(onBack = { navController.popBackStack() })
                                }
                                composable(
                                    route = Screen.DATA_MANAGEMENT_SCREEN,
                                    enterTransition = { hierarchicalEnterTransition() },
                                    exitTransition = { hierarchicalExitTransition() },
                                    popEnterTransition = { hierarchicalPopEnterTransition() },
                                    popExitTransition = { hierarchicalPopExitTransition() },
                                ) {
                                    DataManagementScreen(
                                        onBack = { navController.popBackStack() },
                                        onDeleteConversations = { selectedIds ->
                                            val textIndexes = appViewModel.historicalConversations.value
                                                .mapIndexedNotNull { index, conversation ->
                                                    index.takeIf {
                                                        appViewModel.resolveStableConversationId(conversation) in selectedIds
                                                    }
                                                }
                                                .sortedDescending()
                                            val imageIndexes = appViewModel.imageGenerationHistoricalConversations.value
                                                .mapIndexedNotNull { index, conversation ->
                                                    index.takeIf {
                                                        appViewModel.resolveStableConversationId(conversation) in selectedIds
                                                    }
                                                }
                                                .sortedDescending()
                                            // 先删较大的索引，前面的索引不会因列表收缩而漂移。
                                            textIndexes.forEach(appViewModel::deleteConversation)
                                            imageIndexes.forEach(appViewModel::deleteImageGenerationConversation)
                                            delay(500)
                                        },
                                    )
                                }
                                composable(
                                    route = Screen.PRIVACY_POLICY_SCREEN,
                                    enterTransition = { hierarchicalEnterTransition() },
                                    exitTransition = { hierarchicalExitTransition() },
                                    popEnterTransition = { hierarchicalPopEnterTransition() },
                                    popExitTransition = { hierarchicalPopExitTransition() },
                                ) {
                                    PrivacyPolicyScreen(
                                        onBack = { navController.popBackStack() },
                                    )
                                }
                                 composable(
                                     route = Screen.IMAGE_GENERATION_SETTINGS_SCREEN,
                                    enterTransition = { hierarchicalEnterTransition() },
                                    exitTransition = { hierarchicalExitTransition() },
                                    popEnterTransition = { hierarchicalPopEnterTransition() },
                                    popExitTransition = { hierarchicalPopExitTransition() },
                                ) {
                                    com.android.everytalk.ui.screens.ImageGeneration.ImageGenerationSettingsScreen(
                                        viewModel = appViewModel,
                                        navController = navController
                                    )
                                }
                               composable(
                                   route = Screen.VOICE_INPUT_SCREEN,
                                   enterTransition = { hierarchicalEnterTransition() },
                                   exitTransition = { hierarchicalExitTransition() },
                                   popEnterTransition = { hierarchicalPopEnterTransition() },
                                   popExitTransition = { hierarchicalPopExitTransition() },
                               ) {
                                   val selectedApiConfig by appViewModel.selectedApiConfig.collectAsStateWithLifecycle()
                                   com.android.everytalk.ui.screens.MainScreen.chat.voice.ui.VoiceInputScreen(
                                      onClose = { navController.popBackStack() },
                                      selectedApiConfig = selectedApiConfig,
                                      viewModel = appViewModel
                                   )
                               }
                            }
                            FeatureGatePromptHost(
                                prompt = appViewModel.featureGateCoordinator.prompt,
                                coordinator = appViewModel.featureGateCoordinator,
                                onOpenLogin = {
                                    navController.navigate(Screen.ACCOUNT_SCREEN) { launchSingleTop = true }
                                },
                            )
                            AccountSwitchProtectionDialog(
                                protection = appViewModel.accountSwitchProtection,
                            )
                            com.android.everytalk.ui.screens.settings.SyncEpochNotice(appViewModel.syncController) {
                                // 用户已经处于账号页对应的登录态；云端清空后的重新上传是数据恢复操作，
                                // 不再经过商业功能门禁，也不弹出“开启云同步”之类的入口。
                                appViewModel.syncController.decideEpoch(true)
                            }
                            SettingsImportExportHost(
                                viewModel = appViewModel,
                                visible = showImportExportDialog,
                                onDismissRequest = { showImportExportDialog = false },
                            )
                            com.android.everytalk.ui.screens.computer.ComputerNeutralTheme {
                                com.android.everytalk.ui.screens.computer.ComputerPublicPreviewConfirmationDialog(
                                    viewModel = appViewModel,
                                )
                            }
                        }
               }
                    }
                    }
                }
           }
       }
   }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.data?.let(com.android.everytalk.data.computer.CloudflareOAuthCallbackBus::publish)
        intent.data?.let(com.android.everytalk.data.mcp.McpOAuthCallbackBus::publish)
        intent.data?.let { uri ->
            if (com.android.everytalk.data.account.AccountOAuthCallbackBus.publish(uri)) openAccountAfterCallback = true
        }
        // 处理分享过来的内容（应用已在运行时）
        handleIncomingShareIntent(intent)
    }
    
    /**
     * 处理系统分享过来的文本内容
     * 支持两种方式：
     * 1. 直接分享文本（EXTRA_TEXT）
     * 2. 分享文本文件（EXTRA_STREAM）- 读取文件内容
     */
    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return

        val streamUri: Uri? = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        when {
            streamUri != null && intent.type?.startsWith("text/") == true -> {
                lifecycleScope.launch(Dispatchers.IO) {
                    readSharedTextFile(streamUri)
                }
            }
            // 处理直接分享的文本
            intent.type == "text/plain" -> {
                intent.getStringExtra(Intent.EXTRA_TEXT)?.let { sharedText ->
                    if (sharedText.isNotBlank()) {
                        lifecycleScope.launch {
                            // 等待 ViewModel 初始化完成
                            while (!::appViewModel.isInitialized) {
                                kotlinx.coroutines.delay(50)
                            }
                            if (
                                sharedText.length > MAX_EXTERNAL_TRANSFER_BYTES ||
                                sharedText.toByteArray(Charsets.UTF_8).size > MAX_EXTERNAL_TRANSFER_BYTES
                            ) {
                                appViewModel.showSnackbar(SHARED_TEXT_TOO_LARGE_MESSAGE)
                            } else {
                                appViewModel.onTextChange(sharedText)
                                appViewModel.showSnackbar("已接收分享内容")
                            }
                        }
                    }
                }
            }
            // 处理分享的文本文件
            intent.type?.startsWith("text/") == true -> {
                // 兼容只声明 text/* 但没有正文/文件流的分享 Intent。
            }
        }
    }

    private suspend fun readSharedTextFile(fileUri: Uri) {
        try {
            val content = contentResolver.openInputStream(fileUri)?.use { inputStream ->
                readAtMost(inputStream, MAX_EXTERNAL_TRANSFER_BYTES.toLong()).toString(Charsets.UTF_8)
            }
            if (!content.isNullOrBlank()) {
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    while (!::appViewModel.isInitialized) {
                        kotlinx.coroutines.delay(50)
                    }
                    appViewModel.onTextChange(content)
                    appViewModel.showSnackbar("已接收分享文件内容")
                }
            }
        } catch (e: IllegalArgumentException) {
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                if (::appViewModel.isInitialized) {
                    appViewModel.showSnackbar(SHARED_TEXT_TOO_LARGE_MESSAGE)
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "读取分享文件失败", e)
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                if (::appViewModel.isInitialized) {
                    appViewModel.showSnackbar("读取文件失败: ${e.message}")
                }
            }
        }
    }
   
   override fun onStart() {
       super.onStart()
       // 实时通道持续在线时，对方设备的变更已通过 changed 事件推送；切回前台仅检查本机待传，避免重复空拉。
       com.android.everytalk.service.SyncScheduler.request(
           applicationContext,
           dataChanged = com.android.everytalk.data.sync.LiveSync.connected,
       )
       // 前台时接收其他设备的运行状态和云端变更通知。
       com.android.everytalk.data.sync.LiveSync.setForeground(applicationContext, true)
       // 先立即禁止新的事件通知，再在后台清理通知栏。
       // 系统通知查询属于跨进程调用，放在主线程会让回前台动画和整个聊天页面一起卡住。
       AgentNotificationManager.markAppForeground()
       lifecycleScope.launch(Dispatchers.IO) {
           AgentNotificationManager.clearForegroundEventNotifications(applicationContext)
       }
       if (this::appViewModel.isInitialized) {
           appViewModel.retryPendingAiContentReports()
           appViewModel.reconcileVisibleAgentState()
       }
   }

   override fun onStop() {
       super.onStop()
       AgentNotificationManager.onAppBackground()
       if (this::appViewModel.isInitialized) {
           appViewModel.onAppStop()
       }
       com.android.everytalk.service.SyncScheduler.flushPending(applicationContext)
       com.android.everytalk.data.sync.LiveSync.setForeground(applicationContext, false)
   }
   
   /**
    *  低内存回调 - 清理缓存
    */
   override fun onTrimMemory(level: Int) {
       super.onTrimMemory(level)
       
       // 中等及以上内存压力时清理缓存
       if (level >= TRIM_MEMORY_RUNNING_LOW_LEVEL) {
           if (this::appViewModel.isInitialized) {
               appViewModel.onLowMemory()
           }
       }
   }
   
}
