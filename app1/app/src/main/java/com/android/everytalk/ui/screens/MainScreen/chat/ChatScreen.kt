package com.android.everytalk.ui.screens.MainScreen
import com.android.everytalk.data.database.entities.toMessage
import com.android.everytalk.data.DataClass.isBuiltinModel
import com.android.everytalk.statecontroller.*

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.navigation.NavController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.android.everytalk.R
import com.android.everytalk.data.DataClass.Message
import com.android.everytalk.navigation.Screen
import com.android.everytalk.statecontroller.AppViewModel
import com.android.everytalk.statecontroller.ConversationScrollState
import com.android.everytalk.statecontroller.SimpleModeManager
import com.android.everytalk.ui.components.AppTopBar
import com.android.everytalk.ui.components.modelsInSelectedConfig
import com.android.everytalk.ui.components.AnimatedWebSourcesDialog
import com.android.everytalk.ui.components.EveryTalkLoadingIndicator
import com.android.everytalk.ui.components.ScrollToBottomButton
import com.android.everytalk.ui.components.WebSourcesDialogEdgeGap
import com.android.everytalk.ui.components.ImagePreviewDialog
import com.android.everytalk.ui.components.dialog.AppDialogShape
import com.android.everytalk.ui.components.dialog.appDialogBorderColor
import com.android.everytalk.ui.components.dialog.appDialogCancelColor
import com.android.everytalk.ui.components.dialog.appDialogContainerColor
import com.android.everytalk.ui.components.dialog.appDialogContentColor
import com.android.everytalk.ui.screens.MainScreen.chat.text.ui.ChatInputArea
import com.android.everytalk.ui.screens.MainScreen.chat.text.ui.ChatMessagesList
import com.android.everytalk.ui.screens.MainScreen.chat.text.ui.AgentTaskOverlay
import com.android.everytalk.ui.screens.MainScreen.chat.text.ui.buildAgentTaskItems
import com.android.everytalk.ui.screens.MainScreen.chat.text.ui.taskApprovalsForDisplay
import com.android.everytalk.ui.screens.MainScreen.chat.text.ui.buildForkTaskItem
import com.android.everytalk.ui.screens.MainScreen.chat.text.ui.FORK_TASK_ID
import com.android.everytalk.ui.screens.MainScreen.chat.text.ui.ComposerForkTarget
import com.android.everytalk.ui.components.content.LocalStickyHeaderTop
import com.android.everytalk.ui.components.image.buildImagePreviewSelection
import com.android.everytalk.ui.screens.MainScreen.chat.dialog.SystemPromptDialog
import com.android.everytalk.ui.screens.MainScreen.chat.text.ui.EmptyChatView
import com.android.everytalk.ui.screens.MainScreen.chat.models.ModelSelectionBottomSheet
import com.android.everytalk.ui.screens.MainScreen.chat.text.state.rememberChatScrollStateManager
import com.android.everytalk.ui.screens.MainScreen.chat.core.ChatListItem
import com.android.everytalk.ui.screens.MainScreen.chat.core.PlaceholderRole
import com.android.everytalk.ui.screens.MainScreen.search.ConversationSearchContent
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    viewModel: AppViewModel,
    navController: NavController,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val messages: List<Message> = viewModel.messages
    val text by viewModel.text.collectAsStateWithLifecycle()
    val isConversationSearchActive by viewModel.isConversationSearchActive.collectAsStateWithLifecycle()
    val conversationSearchQuery by viewModel.conversationSearchQuery.collectAsStateWithLifecycle()
    val historicalConversations by viewModel.historicalConversations.collectAsStateWithLifecycle()

    // 模型类型只决定下一次请求；页面、消息和会话 ID 始终保持同一份状态。
    val selectedApiConfig by viewModel.selectedApiConfig.collectAsStateWithLifecycle()

    val isRemoteCancellationPending by viewModel.isRemoteCancellationPending.collectAsStateWithLifecycle()
    val currentStreamingAiMessageId by viewModel.currentTextStreamingAiMessageId.collectAsStateWithLifecycle()
    val isCodeExecutionEnabled by viewModel.isCodeExecutionEnabled.collectAsStateWithLifecycle()
    val selectedMediaItems = viewModel.selectedMediaItems
    val isLoadingHistory by viewModel.isLoadingHistory.collectAsStateWithLifecycle()
    val historyLoadGeneration by viewModel.historyLoadGeneration.collectAsStateWithLifecycle()
    val isMcpEnabled by viewModel.stateHolder._isMcpEnabledForNextRequest.collectAsStateWithLifecycle()
    val isLoadingHistoryData by viewModel.isLoadingHistoryData.collectAsStateWithLifecycle()
    val conversationId by viewModel.currentConversationId.collectAsStateWithLifecycle()
    val observedTaskRun by viewModel.currentTaskRun.collectAsStateWithLifecycle()
    val taskRun = observedTaskRun?.takeIf { it.sessionId == conversationId }
    val taskApprovals by viewModel.pendingComputerAgentApprovals.collectAsStateWithLifecycle()
    val taskInterventions by viewModel.pendingInterventions.collectAsStateWithLifecycle()
    // Run 切换或同步账本到达后刷新；已结束任务不再依赖完整请求快照。
    val taskTargetsRevision by com.android.everytalk.data.sync.SyncLocalChanges.revision.collectAsStateWithLifecycle()
    val taskTargetsSnapshot by produceState<Pair<String, List<com.android.everytalk.data.agent.AgentTaskTarget>>?>(null, taskRun?.id, taskTargetsRevision) {
        value = null
        val run = taskRun ?: return@produceState
        value = withContext(Dispatchers.IO) {
            val store = com.android.everytalk.data.agent.AgentRunStore(
                com.android.everytalk.data.database.AppDatabase.getDatabase(context).agentDao(),
            )
            try {
                val database = com.android.everytalk.data.database.AppDatabase.getDatabase(context)
                run.id to store.taskTargets(run).map { target ->
                    // 旧任务只有服务器 ID 时用本机记录补名称，不能据此更改历史执行目标。
                    if (target.displayName != target.computerId) target else target.copy(
                        displayName = database.computerDao().getComputer(target.computerId)?.displayName ?: target.displayName,
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // 快照不可读时保留原聊天审批入口，不能因任务面板加载失败丢失待确认操作。
                android.util.Log.w("AgentTasks", "无法读取任务目标快照", error)
                run.id to emptyList()
            }
        }
    }
    val taskTargets = taskTargetsSnapshot?.takeIf { it.first == taskRun?.id }?.second.orEmpty()
    val taskMessage = messages.firstOrNull { it.id == taskRun?.visibleAssistantMessageId }
    val needsTaskTrace = taskMessage?.executionTrace.isNullOrEmpty() && taskMessage?.executionSteps.isNullOrEmpty() ||
        taskRun?.terminalReason == "SYNC_HISTORY_ONLY"
    // 历史消息可能尚未分页加载，抽屉仍直接从任务账本恢复过程；实时记录始终优先。
    val storedTaskTrace by produceState<Pair<String, List<com.android.everytalk.data.DataClass.ExecutionTraceEvent>>?>(
        null, taskRun?.id, taskRun?.status, needsTaskTrace, taskTargetsRevision,
    ) {
        value = null
        val run = taskRun?.takeIf { needsTaskTrace } ?: return@produceState
        value = withContext(Dispatchers.IO) {
            try {
                val store = com.android.everytalk.data.agent.AgentRunStore(
                    com.android.everytalk.data.database.AppDatabase.getDatabase(context).agentDao(),
                )
                val database = com.android.everytalk.data.database.AppDatabase.getDatabase(context)
                val stored = database.chatDao().getStoredMessage(run.visibleAssistantMessageId, run.visibleAssistantMessageId)
                run.id to if (stored != null && run.terminalReason == "SYNC_HISTORY_ONLY") {
                    store.archivedExecution(stored.toMessage()).executionTrace
                } else store.executionTrace(run.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("AgentTasks", "无法读取任务执行记录", error)
                run.id to emptyList()
            }
        }
    }
    val currentTaskApprovals = taskApprovals.filter { it.runId == taskRun?.id }
    val userMessagesMap = remember(messages.size, messages.lastOrNull()?.id) {
        messages.associateBy { it.id }
    }
    val taskItems = if (taskRun == null || taskTargets.size < 2) emptyList() else buildAgentTaskItems(
        status = taskRun.status,
        message = taskMessage?.let { message ->
            storedTaskTrace?.takeIf { it.first == taskRun.id && needsTaskTrace }?.let { message.copy(executionTrace = it.second) } ?: message
        },
        targets = taskTargets,
        fallbackTrace = storedTaskTrace?.takeIf { it.first == taskRun.id }?.second.orEmpty(),
        approvals = currentTaskApprovals,
        waitingComputerIds = taskInterventions.filter {
            it.runId == taskRun.id && it.state in setOf(
                com.android.everytalk.data.agent.SuspensionState.WAITING_USER,
                com.android.everytalk.data.agent.SuspensionState.WAITING_USER_REENTRY,
                com.android.everytalk.data.agent.SuspensionState.USER_DECISION_REQUIRED,
            )
        }.mapNotNull { it.parameters["computer_id"] }.toSet(),
    ).map { it.copy(userMessages = userMessagesMap) }
    // Fork 分支是一条真实会话；抽屉按它的消息实时生成时间线。
    val forkConversationIds by viewModel.forkConversationIds.collectAsStateWithLifecycle()
    val forkComposerText by viewModel.forkComposerText.collectAsStateWithLifecycle()
    val forkDrawerOpenRequestVersion by viewModel.forkDrawerOpenRequestVersion.collectAsStateWithLifecycle()
    val textApiRunVersion by viewModel.textApiRunVersion.collectAsStateWithLifecycle()
    val forkConversationId = forkConversationIds[conversationId]
    LaunchedEffect(forkConversationId) {
        forkConversationId?.let { viewModel.loadForkConversationIfNeeded(it) }
    }
    val forkCloudRuns by viewModel.stateHolder._forkCloudRuns.collectAsStateWithLifecycle()
    val forkRunningMessageId = remember(forkConversationId, textApiRunVersion, forkCloudRuns) {
        forkConversationId?.let { viewModel.stateHolder.textApiMessageIds[it] ?: forkCloudRuns[it] }
    }
    val forkMessages = forkConversationId?.let { viewModel.stateHolder.textMessagesForConversation(it) }
    val currentForkTask = forkMessages?.let { buildForkTaskItem(it.toList(), forkRunningMessageId) }
    val allDrawerTasks = taskItems + listOfNotNull(currentForkTask)
    val taskPanelApprovals = taskApprovalsForDisplay(taskItems, currentTaskApprovals)
    val pendingHostCommand by viewModel.pendingComputerHostCommand.collectAsStateWithLifecycle()
    val pendingAgentEnableApproval by viewModel.pendingAgentEnableApproval.collectAsStateWithLifecycle()
    val pendingMcpEnableApproval by viewModel.pendingMcpEnableApproval.collectAsStateWithLifecycle()
    val pendingSkillSecretApproval by viewModel.pendingSkillSecretApproval.collectAsStateWithLifecycle()
    val currentHostCommand = pendingHostCommand?.takeIf { request ->
        request.context.conversationId == conversationId
    }
    val systemPrompt by viewModel.systemPrompt.collectAsStateWithLifecycle()
    val isSystemPromptEngaged by viewModel.isSystemPromptEngaged.collectAsStateWithLifecycle()
    val isSystemPromptExpanded by remember(conversationId) {
        derivedStateOf {
            viewModel.systemPromptExpandedState[conversationId] ?: false
        }
    }

     val coroutineScope = rememberCoroutineScope()
     val loadedHistoryIndex by viewModel.loadedHistoryIndex.collectAsStateWithLifecycle()
    val chatListItems by viewModel.chatListItems.collectAsStateWithLifecycle()
    var observedHistoryLoadGeneration by remember {
        mutableLongStateOf(historyLoadGeneration)
    }
    var historyLoadingOverlayKey by remember { mutableStateOf<String?>(null) }
    var isHostCommandCardRendered by remember(conversationId) { mutableStateOf(false) }

    LaunchedEffect(historyLoadGeneration) {
        if (shouldStartHistoryConversationLoadingOverlay(
                observedLoadGeneration = observedHistoryLoadGeneration,
                currentLoadGeneration = historyLoadGeneration,
            )
        ) {
            historyLoadingOverlayKey = "history-load-$historyLoadGeneration"
            observedHistoryLoadGeneration = historyLoadGeneration
        }
    }

    val isLoadingHistoryState = rememberUpdatedState(isLoadingHistory)
    LaunchedEffect(historyLoadingOverlayKey) {
        val key = historyLoadingOverlayKey ?: return@LaunchedEffect
        delay(15_000L)
        if (historyLoadingOverlayKey == key && !isLoadingHistoryState.value) {
            historyLoadingOverlayKey = null
        }
    }

    val isHistoryLoadingOverlayVisible = shouldShowHistoryConversationLoadingOverlay(
        isLoadingHistory = isLoadingHistory,
        overlayKey = historyLoadingOverlayKey,
        observedLoadGeneration = observedHistoryLoadGeneration,
        currentLoadGeneration = historyLoadGeneration,
    )
    val isHistoryLoadingOverlayVisibleState = rememberUpdatedState(isHistoryLoadingOverlayVisible)
    val historyLoadingOverlayKeyState = rememberUpdatedState(historyLoadingOverlayKey)
    val observedHistoryLoadGenerationState = rememberUpdatedState(observedHistoryLoadGeneration)
    val historyLoadGenerationState = rememberUpdatedState(historyLoadGeneration)
    val chatListItemsState = rememberUpdatedState(chatListItems)
    // 必须用 SnapshotStateList 自带的 toList：返回不可变快照，内容不变时是同一个对象。
    // 经 List 类型调用的是标准库扩展，每次重组复制一份，remember/rememberUpdatedState 只能逐条深比较
    // 几百条带执行轨迹的消息，长会话主线程被它占满，骨架屏迟迟撤不掉。
    val messageSnapshot = viewModel.messages.toList()
    val messagesState = rememberUpdatedState(messageSnapshot)
    val conversationIdState = rememberUpdatedState(conversationId)
    val isLoadingHistoryDataState = rememberUpdatedState(isLoadingHistoryData)

    // 获取抽屉相关状态
    val isDrawerOpen = !viewModel.drawerState.isClosed
    val expandedDrawerItemIndex by viewModel.expandedDrawerItemIndex.collectAsStateWithLifecycle()

    // 处理返回键逻辑 - 优先处理抽屉相关操作，再处理页面导航
    BackHandler(enabled = isDrawerOpen && expandedDrawerItemIndex != null) {
        // 最高优先级：收起展开的历史项
        viewModel.setExpandedDrawerItemIndex(null)
    }

    BackHandler(enabled = isDrawerOpen && expandedDrawerItemIndex == null) {
        // 低优先级：关闭抽屉
        coroutineScope.launch {
            viewModel.drawerState.close()
        }
    }

    BackHandler(enabled = !isDrawerOpen && isConversationSearchActive) {
        viewModel.setConversationSearchActive(false)
    }


    var scrollSessionKey by remember { mutableStateOf(conversationId) }
    var previousConversationIdForScroll by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(
        conversationId,
        messages.size,
        messages.firstOrNull()?.id,
        isHistoryLoadingOverlayVisible,
    ) {
        val shouldPreserveScrollSession = shouldPreserveScrollSessionOnConversationIdChange(
            previousConversationId = previousConversationIdForScroll,
            newConversationId = conversationId,
            messages = messages.toList(),
            isHistoryConversationLoad = isHistoryLoadingOverlayVisible,
        )

        if (!shouldPreserveScrollSession) {
            scrollSessionKey = conversationId
        }

        previousConversationIdForScroll = conversationId
    }

    var initialListIndex by remember(scrollSessionKey) { mutableStateOf<Int?>(null) }
    var initialScrollHandled by remember(scrollSessionKey) { mutableStateOf(false) }
    var initialReadyToken by remember(scrollSessionKey) {
        mutableStateOf<Pair<Long, String?>?>(null)
    }
    val initialContentReady = initialListIndex != null
    val messageItemsMatch = rememberHistoryMessageItemsMatch(
        messages = messageSnapshot,
        chatItems = chatListItems,
        enabled = !initialScrollHandled || isHistoryLoadingOverlayVisible,
    )
    val messageItemsMatchState = rememberUpdatedState(messageItemsMatch)
    val listState = remember(scrollSessionKey, initialListIndex) {
        LazyListState(firstVisibleItemIndex = initialListIndex ?: 0)
    }
    val scrollStateManager = rememberChatScrollStateManager(listState, coroutineScope)
    // 每个会话一份置顶状态。切换会话时消息列表会整个卸载，两个会话都在回复时来回切，
    // 底部空间不能随列表一起丢；没有保留价值的旧状态在切换时顺手清掉。
    val topAnchorEngines = remember { mutableMapOf<String, com.android.everytalk.ui.topanchor.TopAnchorReserveEngineState>() }
    val topAnchorEngine = remember(scrollSessionKey) {
        topAnchorEngines.entries.removeAll { (key, engine) -> key != scrollSessionKey && !engine.keepsReserveOnReattach }
        topAnchorEngines.getOrPut(scrollSessionKey) { com.android.everytalk.ui.topanchor.TopAnchorReserveEngineState() }
    }

    val suppressScrollButtonForHostCard =
        currentHostCommand != null ||
            isHostCommandCardRendered

    LaunchedEffect(scrollSessionKey, historyLoadGeneration) {
        initialListIndex = null
        initialReadyToken = null
        initialScrollHandled = false
        val effectGeneration = historyLoadGeneration
        val readyToken = snapshotFlow {
            val currentGeneration = historyLoadGenerationState.value
            if (currentGeneration != effectGeneration) return@snapshotFlow null

            val generationObserved = !shouldStartHistoryConversationLoadingOverlay(
                observedLoadGeneration = observedHistoryLoadGenerationState.value,
                currentLoadGeneration = currentGeneration,
            )
            if (!generationObserved) return@snapshotFlow null

            val overlayVisible = isHistoryLoadingOverlayVisibleState.value
            val ready = isHistoryConversationReadyForInitialBottom(
                currentConversationId = conversationIdState.value,
                scrollSessionKey = scrollSessionKey,
                isLoadingHistory = isLoadingHistoryState.value,
                isLoadingHistoryData = isLoadingHistoryDataState.value,
                requireMatchingScrollSession = overlayVisible,
                messages = messagesState.value,
                chatItems = chatListItemsState.value,
                laidOutItemCount = 0,
                requireLaidOutItemCount = false,
                messageItemsMatch = messageItemsMatchState.value,
            )
            if (ready) currentGeneration to historyLoadingOverlayKeyState.value else null
        }
            .filterNotNull()
            .first()

        // 先让加载圆圈完整提交一帧，再挂载消息列表，避免两次重工作落在同一帧。
        withFrameNanos { }
        initialListIndex = chatListItemsState.value.lastIndex.coerceAtLeast(0)
        initialReadyToken = readyToken
    }

    LaunchedEffect(scrollSessionKey, listState, initialReadyToken) {
        val readyToken = initialReadyToken ?: return@LaunchedEffect
        if (chatListItemsState.value.isNotEmpty()) {
            // 切回仍保留底部空间的会话时由置顶引擎把问题放回顶部；这里再钉底部会和它互相拉扯。
            if (!topAnchorEngine.keepsReserveOnReattach) {
                scrollStateManager.pinToRealBottomUntilUserScroll()
            }
            val layoutReadyGeneration = snapshotFlow {
                val currentGeneration = historyLoadGenerationState.value
                if (currentGeneration != readyToken.first) {
                    currentGeneration
                } else {
                    val currentChatItems = chatListItemsState.value
                    val expectedItemCount = currentChatItems.size
                    val layoutInfo = listState.layoutInfo
                    val lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index
                    val layoutReady = isHistoryConversationReadyForInitialBottom(
                        currentConversationId = conversationIdState.value,
                        scrollSessionKey = scrollSessionKey,
                        isLoadingHistory = isLoadingHistoryState.value,
                        isLoadingHistoryData = isLoadingHistoryDataState.value,
                        requireMatchingScrollSession = readyToken.second != null ||
                            isHistoryLoadingOverlayVisibleState.value,
                        messages = messagesState.value,
                        chatItems = currentChatItems,
                        laidOutItemCount = layoutInfo.totalItemsCount,
                        messageItemsMatch = messageItemsMatchState.value,
                    ) &&
                        lastVisibleIndex == expectedItemCount - 1 &&
                        !listState.canScrollForward
                    if (layoutReady) currentGeneration else null
                }
            }
                .filterNotNull()
                .first()
            if (layoutReadyGeneration != readyToken.first) return@LaunchedEffect
        }

        if (shouldClearHistoryLoadingOverlay(
                completedGeneration = readyToken.first,
                currentGeneration = historyLoadGenerationState.value,
                completedOverlayKey = readyToken.second,
                currentOverlayKey = historyLoadingOverlayKeyState.value,
            )
        ) {
            historyLoadingOverlayKey = null
        }
        initialScrollHandled = true
    }

    val isInitialConversationLoading = shouldShowInitialConversationLoadingOverlay(
        isHistoryLoadingOverlayVisible = isHistoryLoadingOverlayVisible,
        initialScrollHandled = initialScrollHandled,
    )

    val density = LocalDensity.current
    val windowSize = LocalWindowInfo.current.containerSize
    val keyboardController = LocalSoftwareKeyboardController.current


    val isAtBottom by scrollStateManager.isAtBottom
    val isAtBottomState = rememberUpdatedState(isAtBottom)

    // 登录后回复由云端任务或另一台设备流式写入：本机发送链路交接后 currentStreamingAiMessageId 就清空了，
    // 必须把远端仍在运行的回复也算作流式，否则后续轮次不会自动跟随到底部。
    val remoteLiveRun by viewModel.stateHolder._remoteLiveRun.collectAsStateWithLifecycle()
    val streamingMessageId = currentStreamingAiMessageId ?: remoteLiveRun?.takeIf { it.running }?.message?.id
    LaunchedEffect(scrollStateManager, streamingMessageId) {
        scrollStateManager.updateStreamingState(streamingMessageId != null)
    }



    LaunchedEffect(conversationId, listState) {
        snapshotFlow {
            Triple(
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
                listState.isScrollInProgress
            )
        }
            .distinctUntilChanged()
            .filter { (_, _, isScrolling) ->
                !isScrolling && !isLoadingHistoryState.value && !isHistoryLoadingOverlayVisibleState.value
            }
            .collect { (index, offset, _) ->
                if (listState.layoutInfo.totalItemsCount > 0) {
                    val existing = viewModel.getScrollState(conversationId)
                    viewModel.cacheScrollState(
                        conversationId,
                        ConversationScrollState(
                            firstVisibleItemIndex = index,
                            firstVisibleItemScrollOffset = offset,
                            userScrolledAway = !isAtBottomState.value,
                            firstBubbleScreenY = existing?.firstBubbleScreenY ?: -1
                        )
                    )
                }
            }
    }

    DisposableEffect(conversationId, listState) {
        val idToSaveFor = conversationId
        onDispose {
            val existing = viewModel.getScrollState(idToSaveFor)
            val stateToSave = ConversationScrollState(
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset,
                userScrolledAway = !isAtBottomState.value,
                firstBubbleScreenY = existing?.firstBubbleScreenY ?: -1
            )
            viewModel.saveScrollState(idToSaveFor, stateToSave)
        }
    }


    LaunchedEffect(scrollStateManager) {
        viewModel.scrollToBottomEvent.collect {
            scrollStateManager.jumpToBottom()
        }
    }

    // 监听滚动到指定消息的事件
    LaunchedEffect(scrollStateManager) {
        viewModel.scrollToItemEvent.collect { messageId ->
            android.util.Log.d("ChatScreen", "scrollToItemEvent received: messageId=$messageId")
            var attempts = 0
            var targetIndex = -1
            while (attempts < 20) {
                val currentItems = viewModel.chatListItems.value
                targetIndex = currentItems.indexOfFirst {
                    when (it) {
                        is com.android.everytalk.ui.screens.MainScreen.chat.core.ChatListItem.UserMessage -> it.messageId == messageId
                        is com.android.everytalk.ui.screens.MainScreen.chat.core.ChatListItem.AiMessage -> it.messageId == messageId
                        is com.android.everytalk.ui.screens.MainScreen.chat.core.ChatListItem.AiMessageCode -> it.messageId == messageId
                        is com.android.everytalk.ui.screens.MainScreen.chat.core.ChatListItem.AiMessageSources -> it.messageId == messageId
                        is com.android.everytalk.ui.screens.MainScreen.chat.core.ChatListItem.AiMarkdownNode -> it.messageId == messageId
                        is com.android.everytalk.ui.screens.MainScreen.chat.core.ChatListItem.AiMessageReasoning -> it.message.id == messageId
                        is com.android.everytalk.ui.screens.MainScreen.chat.core.ChatListItem.AiMessageContentSegment -> it.sourceMessageId == messageId
                        is com.android.everytalk.ui.screens.MainScreen.chat.core.ChatListItem.AiMessageProcessSegment -> it.messageId == messageId
                        is com.android.everytalk.ui.screens.MainScreen.chat.core.ChatListItem.AiMessageExecutionGroup -> it.messageId == messageId
                        else -> false
                    }
                }

                if (targetIndex != -1) {
                    break
                }
                delay(50)
                attempts++
            }

            android.util.Log.d("ChatScreen", "scrollToItemEvent: targetIndex=$targetIndex, totalItems=${listState.layoutInfo.totalItemsCount}")
            if (targetIndex != -1) {
                scrollStateManager.scrollItemToTop(targetIndex)
            } else {
                scrollStateManager.smoothScrollToBottom(isUserAction = true)
            }
        }
    }

    val focusRequester = remember { FocusRequester() }


    val bottomSheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true
    )
    var showModelSelectionBottomSheet by remember { mutableStateOf(false) }
    var showEditConfigDialog by remember { mutableStateOf(false) }
    var modelParametersTarget by remember { mutableStateOf<com.android.everytalk.data.DataClass.ApiConfig?>(null) }

    val textModels by viewModel.apiConfigs.collectAsStateWithLifecycle()
    val imageModels by viewModel.imageGenApiConfigs.collectAsStateWithLifecycle()

    val availableModels = remember(textModels, imageModels) { textModels + imageModels }

    var showAiMessageOptionsBottomSheet by remember { mutableStateOf(false) }
    var selectedMessageForOptions by remember { mutableStateOf<Message?>(null) }
    val aiMessageOptionsBottomSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val filteredModelsForBottomSheet = remember(availableModels, selectedApiConfig) {
        availableModels.modelsInSelectedConfig(selectedApiConfig)
    }

    val screenWidth = with(density) { windowSize.width.toDp() }
    // 放宽列表传入的上限为整屏，由子项根据角色再做 60%/80% 约束
    val bubbleMaxWidth = remember(screenWidth) { screenWidth }




    val showSourcesDialog by viewModel.showSourcesDialog.collectAsStateWithLifecycle()
    val sourcesForDialog by viewModel.sourcesForDialog.collectAsStateWithLifecycle()
    val imeInsets = WindowInsets.ime

    // 获取输入法高度用于整体布局偏移
    val imeHeightPx by remember {
        derivedStateOf { imeInsets.getBottom(density) }
    }
    val imeHeightDp = with(density) { imeHeightPx.toDp() }

    // 计算输入法是否可见
    val isKeyboardVisible by remember {
        derivedStateOf { imeHeightPx > 0 }
    }

    var inputAreaHeightPx by remember { mutableIntStateOf(0) }
    var taskDrawerComposerProgress by remember(conversationId) { mutableFloatStateOf(0f) }
    var topControlsBottomPx by remember { mutableIntStateOf(0) }
    val inputAreaHeightDp = with(density) { inputAreaHeightPx.toDp() }
    val topControlsBottomDp = with(density) { topControlsBottomPx.toDp() }
    val statusBarHeightDp = with(density) { WindowInsets.statusBars.getTop(density).toDp() }
    val inputBaseBottomInsetDp = with(density) {
        WindowInsets.navigationBarsIgnoringVisibility.getBottom(density).toDp() + 12.dp
    }
    val inputBottomInsetDp = if (imeHeightDp > inputBaseBottomInsetDp) {
        imeHeightDp
    } else {
        inputBaseBottomInsetDp
    }
    val sourcesDialogBottomAvoidance = calculateSourcesDialogBottomAvoidance(
        inputAreaHeight = inputAreaHeightDp,
        inputBottomInset = inputBottomInsetDp
    )
    val sourcesDialogTopAvoidance = calculateSourcesDialogTopAvoidance(
        topControlsBottom = topControlsBottomDp,
        statusBarHeight = statusBarHeightDp
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
    ) { scaffoldPaddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(scaffoldPaddingValues)
        ) {
            if (isConversationSearchActive) {
                ConversationSearchContent(
                    query = conversationSearchQuery,
                    conversations = historicalConversations,
                    getConversationTitle = { index ->
                        viewModel.getConversationPreviewText(index, isImageGeneration = false)
                    },
                    onQueryChange = viewModel::onConversationSearchQueryChange,
                    onSnippetClick = viewModel::openConversationSearchHit,
                )
            } else {
            // 主内容区域 - 消息列表填满整个区域
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.BottomCenter
            ) {
                when {
                    // 初始历史与上次会话仍在加载时保持底色占位，避免先闪出欢迎页再跳到上次对话。
                    messages.isEmpty() && isLoadingHistoryData -> {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                    messages.isEmpty() && !isHistoryLoadingOverlayVisible -> {
                        EmptyChatView(
                            onNavigateToImageGen = { showModelSelectionBottomSheet = true },
                            onNavigateToVoice = {
                                navController.navigate(Screen.VOICE_INPUT_SCREEN)
                            },
                            onNavigateToSettings = {
                                navController.navigate(Screen.SETTINGS_SCREEN) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onShowSystemPrompt = {
                                viewModel.toggleSystemPromptExpanded()
                                viewModel.showSystemPromptDialog()
                            },
                            hasSelectedModel = selectedApiConfig != null,
                        )
                    }
                    !initialContentReady -> {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                    else -> {

                        var stickyHeaderTopPx by remember { mutableFloatStateOf(0f) }
                        val contentPaddingTopPx = with(density) { 8.dp.toPx() }
                        // 添加顶栏高度偏移：AppTopBar 是 85dp 高，浮动在内容上方
                        // 代码块 Header 需要吸附在顶栏下方，而不是屏幕顶部
                        val topBarHeightPx = with(density) { 85.dp.toPx() }

                        CompositionLocalProvider(LocalStickyHeaderTop provides stickyHeaderTopPx) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .onGloballyPositioned { coordinates ->
                                        val y = coordinates.positionInWindow().y
                                        if (y.isFinite() && y >= 0f) {
                                            // 吸顶位置 = 容器顶部 + 顶栏高度 + 内容 padding
                                            stickyHeaderTopPx = y + topBarHeightPx + contentPaddingTopPx
                                        }
                                    }
                            ) {
                                ChatMessagesList(
                                chatItems = chatListItems,
                                viewModel = viewModel,
                                listState = listState,
                                scrollStateManager = scrollStateManager,
                                scrollSessionKey = scrollSessionKey,
                                conversationId = conversationId,
                                topAnchorEngineState = topAnchorEngine,
                                bubbleMaxWidth = bubbleMaxWidth,
                                onShowAiMessageOptions = { msg ->
                                    selectedMessageForOptions = msg
                                    showAiMessageOptionsBottomSheet = true
                                },
                                onImageLoaded = {
                                    if (scrollStateManager.isAtBottom.value) {
                                        scrollStateManager.jumpToBottom()
                                    }
                                },
                                onImageClick = { imageUrl ->
                                    val messageSnapshot = messages.toList()
                                    coroutineScope.launch {
                                        val selection = withContext(Dispatchers.Default) {
                                            buildImagePreviewSelection(imageUrl, messageSnapshot)
                                        }
                                        viewModel.showImageViewer(
                                            urls = selection.candidates,
                                            index = selection.initialIndex,
                                        )
                                    }
                                },
                                additionalBottomPadding = inputAreaHeightDp
                            )
                            }
                        }
                    }
                }
                // 加载指示只盖住消息区：顶栏、侧边栏入口和输入框都在它上层，加载慢时仍可切走。
                AnimatedVisibility(
                    visible = isInitialConversationLoading,
                    modifier = Modifier.fillMaxSize(),
                    enter = fadeIn(animationSpec = tween(durationMillis = 90)),
                    exit = fadeOut(animationSpec = tween(durationMillis = 120)),
                ) {
                    // 仅点击历史会话加载时显示聊天气泡骨架；冷启动首屏已有开屏动画，用纯底色遮罩避免开屏淡出时闪出灰色骨架。
                    if (isHistoryLoadingOverlayVisible) {
                        HistoryConversationLoadingOverlay()
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background),
                        )
                    }
                }
            }

            // 保持主输入框及草稿存活，透明度和轻微位移跟随抽屉进度，不在收起末尾突然重建。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = 1f - taskDrawerComposerProgress
                        translationY = 20.dp.toPx() * taskDrawerComposerProgress
                    }
                    // 输入层始终盖在消息列表上方，消息列表的滚动和吸顶项不能遮住它。
                    .zIndex(2f),
                contentAlignment = Alignment.BottomCenter
            ) {
                ChatInputArea(
                text = text,
                onTextChange = {
                    viewModel.onTextChange(it)
                },
                onSendMessageRequest = { messageText, _, attachments, mimeType, contentParts, onMessageDisplayed, onSendRejected ->
                    scrollStateManager.lockAutoScroll()
                    viewModel.onSendMessage(
                        messageText = messageText,
                        attachments = attachments,
                        audioBase64 = null,
                        mimeType = mimeType,
                        contentParts = contentParts,
                        onUserMessageDisplayed = onMessageDisplayed,
                        onSendRejected = onSendRejected,
                    )
                    keyboardController?.hide()
                },
                selectedMediaItems = selectedMediaItems,
                onAddMediaItem = { viewModel.addMediaItem(it) },
                onRemoveMediaItemAtIndex = { viewModel.removeMediaItemAtIndex(it) },
                onClearMediaItems = { viewModel.clearMediaItems() },
                isRemoteCancellationPending = isRemoteCancellationPending,
                isCodeExecutionEnabled = isCodeExecutionEnabled,
                onToggleCodeExecution = {
                    viewModel.toggleCodeExecutionEnabled()
                },
                onPauseStreaming = viewModel::pauseStreaming,
                onResumeStreaming = viewModel::resumeStreaming,
                focusRequester = focusRequester,
                selectedApiConfig = selectedApiConfig,
                onShowSnackbar = { viewModel.showSnackbar(it) },
                imeInsets = imeInsets,
                density = density,
                keyboardController = keyboardController,
                onFocusChange = {
                    scrollStateManager.jumpToBottom()
                },
                onSendMessage = { messageText, isFromRegeneration, attachments, audioBase64, mimeType ->
                    viewModel.onSendMessage(
                        messageText = messageText,
                        isFromRegeneration = isFromRegeneration,
                        attachments = attachments,
                        audioBase64 = audioBase64,
                        mimeType = mimeType
                    )
                },
                viewModel = viewModel,
                onShowVoiceInput = { navController.navigate(Screen.VOICE_INPUT_SCREEN) },
                onHeightChange = { height -> inputAreaHeightPx = height },
                // 只有抽屉确实能展示这一条申请时才交接；旧任务和未匹配服务器的审批保留原卡片。
                hostCommandConfirmationRequest = currentHostCommand.takeUnless { request ->
                    taskPanelApprovals.any { it.approvalRequestId == request?.requestId }
                },
                agentEnableApprovalRequest = pendingAgentEnableApproval,
                mcpEnableApprovalRequest = pendingMcpEnableApproval,
                skillSecretApprovalRequest = pendingSkillSecretApproval,
                onOpenComputerSettings = { navController.navigate(Screen.COMPUTER_SCREEN) },
                onHostCommandCardVisibilityChange = { isVisible ->
                    isHostCommandCardRendered = isVisible
                },
                quotes = viewModel.composerQuoteReferences,
                onAddQuote = viewModel::addQuoteToCurrentChat,
                onRemoveQuote = viewModel::removeQuoteFromCurrentChat,
                onClearQuotes = viewModel::clearQuotesFromCurrentChat,
            )
            }

            ScrollToBottomButton(
                scrollStateManager = scrollStateManager,
                bottomPadding = inputAreaHeightDp + 12.dp,
                suppressed = suppressScrollButtonForHostCard,
            )
            if (taskRun != null || currentForkTask != null) {
                val overlaySessionKey = if (taskRun != null) {
                    "$conversationId:${taskRun.id}"
                } else {
                    "$conversationId:fork"
                }
                val activeModelLabel = selectedApiConfig?.name?.takeIf { it.isNotBlank() }
                    ?: selectedApiConfig?.model
                AgentTaskOverlay(
                    sessionKey = overlaySessionKey,
                    tasks = allDrawerTasks,
                    approvals = taskPanelApprovals,
                    // 抽屉位于整屏坐标系，不能像弹窗一样再减一次状态栏高度。
                    topAvoidance = maxOf(topControlsBottomDp, statusBarHeightDp) + 8.dp,
                    bottomAvoidance = inputAreaHeightDp + 72.dp,
                    onApproval = { pending, decision, onHandled ->
                        viewModel.apiHandler.respondToAgentApproval(pending.runId, pending.approvalRequestId, decision, onHandled)
                    },
                    allowSingleOrForkTask = currentForkTask != null,
                    openRequestVersion = forkDrawerOpenRequestVersion,
                    preferredTabId = if (currentForkTask != null) FORK_TASK_ID else null,
                    modelName = activeModelLabel,
                    onQuoteClick = viewModel::jumpToQuotedMessage,
                    onComposerOpenProgress = { taskDrawerComposerProgress = it },
                    forkComposer = forkConversationId?.let { forkId ->
                        { drawerBackground ->
                            val forkFocusRequester = remember { FocusRequester() }
                            ChatInputArea(
                                text = forkComposerText,
                                inputBackgroundColor = drawerBackground,
                                onTextChange = viewModel::onForkComposerTextChange,
                                onSendMessageRequest = { messageText, _, attachments, mimeType, contentParts, onMessageDisplayed, onSendRejected ->
                                    viewModel.sendForkMessage(messageText, attachments, mimeType, contentParts, onMessageDisplayed, onSendRejected)
                                    keyboardController?.hide()
                                },
                                selectedMediaItems = viewModel.forkSelectedMediaItems,
                                onAddMediaItem = { viewModel.forkSelectedMediaItems.add(it) },
                                onRemoveMediaItemAtIndex = { index ->
                                    if (index in viewModel.forkSelectedMediaItems.indices) viewModel.forkSelectedMediaItems.removeAt(index)
                                },
                                onClearMediaItems = { viewModel.forkSelectedMediaItems.clear() },
                                isCodeExecutionEnabled = isCodeExecutionEnabled,
                                onToggleCodeExecution = { viewModel.toggleCodeExecutionEnabled() },
                                onPauseStreaming = { viewModel.stopForkRun() },
                                onResumeStreaming = {},
                                focusRequester = forkFocusRequester,
                                selectedApiConfig = selectedApiConfig,
                                onShowSnackbar = { viewModel.showSnackbar(it) },
                                imeInsets = imeInsets,
                                density = density,
                                keyboardController = keyboardController,
                                onFocusChange = {},
                                onSendMessage = { _, _, _, _, _ -> },
                                viewModel = viewModel,
                                onShowVoiceInput = { navController.navigate(Screen.VOICE_INPUT_SCREEN) },
                                onOpenComputerSettings = { navController.navigate(Screen.COMPUTER_SCREEN) },
                                quotes = viewModel.forkQuoteReferences,
                                onAddQuote = { viewModel.forkQuoteReferences.add(it) },
                                onRemoveQuote = viewModel::removeForkQuote,
                                onClearQuotes = viewModel::clearForkQuotes,
                                forkTarget = ComposerForkTarget(
                                    conversationId = forkId,
                                    runningMessageId = forkRunningMessageId,
                                    onStop = viewModel::stopForkRun,
                                ),
                            )
                        }
                    },
                )
            }
            }

            // 浮动顶栏 - 覆盖在内容上方
            AppTopBar(
                selectedConfigName = selectedApiConfig?.name?.takeIf { it.isNotBlank() }
                    ?: selectedApiConfig?.model ?: stringResource(R.string.chat_select_configuration),
                onMenuClick = { coroutineScope.launch { viewModel.drawerState.open() } },
                onSettingsClick = {
                    navController.navigate(Screen.SETTINGS_SCREEN) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                onTitleClick = {
                    coroutineScope.launch {
                        if (filteredModelsForBottomSheet.isNotEmpty()) {
                            showModelSelectionBottomSheet = true
                        } else {
                            viewModel.showSnackbar(context.getString(R.string.chat_no_available_model_configuration))
                        }
                    }
                },
                onSystemPromptClick = {
                    viewModel.toggleSystemPromptExpanded()
                    viewModel.showSystemPromptDialog()
                },
                systemPrompt = systemPrompt,
                isSystemPromptExpanded = isSystemPromptExpanded,
                isSystemPromptEngaged = isSystemPromptEngaged,
                onToggleSystemPromptEngaged = { viewModel.toggleSystemPromptEngaged() },
                hasContent = messages.isNotEmpty(),
                onNewChat = { viewModel.startNewChat() },
                onShareChat = {
                    val idx = viewModel.loadedHistoryIndex.value
                    if (idx != null) viewModel.shareConversation(idx, false)
                },
                onPinChat = {
                    val idx = viewModel.loadedHistoryIndex.value
                    if (idx != null) viewModel.togglePinForConversation(idx, false)
                },
                onDeleteChat = {
                    val idx = viewModel.loadedHistoryIndex.value
                    if (idx != null) {
                        viewModel.deleteConversation(idx)
                        viewModel.startNewChat()
                    }
                },
                showModelSelection = showModelSelectionBottomSheet,
                modelList = filteredModelsForBottomSheet,
                selectedApiConfig = selectedApiConfig,
                onModelSelected = { modelConfig ->
                    viewModel.selectConfig(modelConfig, modelConfig.modalityType == com.android.everytalk.data.DataClass.ModalityType.IMAGE)
                    showModelSelectionBottomSheet = false
                },
                onModelLongClick = { modelConfig ->
                    if (!modelConfig.isBuiltinModel()) modelParametersTarget = modelConfig
                },
                onDismissModelSelection = { showModelSelectionBottomSheet = false },
                allApiConfigs = availableModels,
                onConfigModelSelected = { config ->
                    viewModel.selectConfig(config, config.modalityType == com.android.everytalk.data.DataClass.ModalityType.IMAGE)
                },
                onTitleLongClick = {
                    if (selectedApiConfig != null && selectedApiConfig?.provider !in listOf("默认", "default")) {
                        showEditConfigDialog = true
                    }
                },
                onControlsBottomChange = { bottom ->
                    if (topControlsBottomPx != bottom) {
                        topControlsBottomPx = bottom
                    }
                }
            )
        }


        AnimatedWebSourcesDialog(
            visible = showSourcesDialog,
            sources = sourcesForDialog,
            topAvoidance = sourcesDialogTopAvoidance,
            bottomAvoidance = sourcesDialogBottomAvoidance,
            onDismissRequest = { viewModel.dismissSourcesDialog() }
        )

        if (showEditConfigDialog && selectedApiConfig != null) {
            com.android.everytalk.ui.screens.settings.EditConfigDialog(
                representativeConfig = selectedApiConfig!!,
                allProviders = availableModels.map { it.provider }.distinct(),
                onDismissRequest = { showEditConfigDialog = false },
                onConfirm = { newProvider, newAddress, newKey, newChannel, _, _ ->
                    viewModel.updateConfigGroup(
                        representativeConfig = selectedApiConfig!!,
                        newProvider = newProvider,
                        newAddress = newAddress,
                        newKey = newKey,
                        newChannel = newChannel
                    )
                    showEditConfigDialog = false
                }
            )
        }

        modelParametersTarget?.let { target ->
            com.android.everytalk.ui.screens.settings.ModelParametersDialog(
                config = target,
                onDismissRequest = { modelParametersTarget = null },
                onConfirm = { updatedConfig ->
                    viewModel.updateConfig(
                        config = updatedConfig,
                        isImageGen = updatedConfig.modalityType == com.android.everytalk.data.DataClass.ModalityType.IMAGE,
                    )
                    modelParametersTarget = null
                },
                onAutoLoad = { config -> viewModel.loadModelParameters(config) },
            )
        }

        if (showAiMessageOptionsBottomSheet && selectedMessageForOptions != null) {
            AiMessageOptionsBottomSheet(
                onDismissRequest = { showAiMessageOptionsBottomSheet = false },
                sheetState = aiMessageOptionsBottomSheetState,
                onOptionSelected = { option ->
                    // 🔥 关键修复：从 ViewModel 获取最新的消息对象，而不是使用长按时捕获的可能已过期的快照
                    // 这解决了"刚生成的消息内容为空"的问题，因为长按时的 Message 对象可能尚未包含流式传输完成后的最终文本
                    val latestMessage = viewModel.getMessageById(selectedMessageForOptions!!.id) ?: selectedMessageForOptions!!

                    when (option) {
                        AiMessageOption.COPY_FULL_TEXT -> viewModel.copyToClipboard(latestMessage.text)
                        AiMessageOption.REGENERATE -> {
                            keyboardController?.hide()
                            scrollStateManager.lockAutoScroll()
                            viewModel.regenerateAiResponse(latestMessage, scrollToNewMessage = true)
                        }
                        AiMessageOption.EXPORT_TEXT -> viewModel.exportMessageText(latestMessage.text)
                    }
                    coroutineScope.launch {
                        aiMessageOptionsBottomSheetState.hide()
                    }.invokeOnCompletion {
                        if (!aiMessageOptionsBottomSheetState.isVisible) {
                            showAiMessageOptionsBottomSheet = false
                        }
                    }
                }
            )
        }
    }

    val showAboutDialog by viewModel.showAboutDialog.collectAsStateWithLifecycle()

    if (showAboutDialog) {
        AboutDialog(
            onDismiss = { viewModel.dismissAboutDialog() }
        )
    }

    // 图片查看器
    val showImageViewer by viewModel.showImageViewer.collectAsStateWithLifecycle()
    val imageViewerUrls by viewModel.imageViewerUrls.collectAsStateWithLifecycle()
    val imageViewerIndex by viewModel.imageViewerIndex.collectAsStateWithLifecycle()

    if (showImageViewer && imageViewerUrls.isNotEmpty()) {
        ImagePreviewDialog(
            urls = imageViewerUrls,
            initialIndex = imageViewerIndex,
            onDismiss = { viewModel.dismissImageViewer() }
        )
    }

   val showSystemPromptDialog by viewModel.showSystemPromptDialog.collectAsStateWithLifecycle()

   if (showSystemPromptDialog) {
       SystemPromptDialog(
           prompt = systemPrompt,
           isEngaged = isSystemPromptEngaged,
           onToggleEngaged = { viewModel.toggleSystemPromptEngaged() },
           onDismissRequest = { viewModel.dismissSystemPromptDialog() },
           onPromptChange = { newPrompt -> viewModel.onSystemPromptChange(newPrompt) },
           onConfirm = { viewModel.saveSystemPrompt() },
           onClear = { viewModel.clearSystemPrompt() }
       )
   }
}
