package com.android.everytalk.ui.screens.MainScreen.chat.text.ui
import com.android.everytalk.statecontroller.*

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.android.everytalk.R
import com.android.everytalk.models.ImageSourceOption
import com.android.everytalk.models.MoreOptionsType
import com.android.everytalk.models.SelectedMediaItem
import com.android.everytalk.data.database.entities.PendingMessageEntity
import com.android.everytalk.statecontroller.ChatRunState
import com.android.everytalk.statecontroller.ComposerMode
import com.android.everytalk.statecontroller.PENDING_MESSAGE_STATUS_PENDING
import com.android.everytalk.ui.components.ImagePreviewDialog
import com.android.everytalk.ui.components.rememberMessageFileOpener
import com.android.everytalk.ui.theme.SeaBlue

internal val ChatAgentColor = Color(0xFF009688)
internal val ChatMcpColor = Color(0xFFFF6B00)
internal val ChatWarningDotColor = Color(0xFFFF3B30)

internal enum class AgentToggleAction {
    DISABLE,
    OPEN_SERVER_PICKER,
    CONFIRM_WORKSPACE_RECREATION,
    ENABLE_SELECTED,
}

internal enum class ComposerPrimaryAction {
    VOICE,
    SEND,
    RESTORE,
    PAUSE,
    RESUME,
    // 已登记消息但没有暂停控制器（准备请求、审批等待）时，通过完整取消流程退出。
    STOP,
    // 远端未确认的取消屏障仍存在，只重试确认，不允许发送新任务。
    // 外观仍是加载圈，但只在等待安全暂停时允许再次点击强停。
    FORCE_STOP,
    LOADING,
}

/** 主按钮完全由运行状态、编辑模式和草稿派生，避免互相冲突的布尔判断。 */
internal fun resolveComposerPrimaryAction(
    runState: ChatRunState,
    composerMode: ComposerMode,
    hasDraft: Boolean,
    isRemoteCancellationPending: Boolean,
    isConvertingLongText: Boolean = false,
    isRunControllable: Boolean = true,
    canRestoreMessage: Boolean = false,
    hasActiveMessage: Boolean = false,
): ComposerPrimaryAction = when {
    isConvertingLongText -> ComposerPrimaryAction.LOADING
    isRemoteCancellationPending -> ComposerPrimaryAction.LOADING
    // 编辑队列消息时清空了内容，按钮回到执行中的图标，不再显示一个点了只会提示"内容为空"的发送。
    composerMode is ComposerMode.EditingPending && hasDraft -> ComposerPrimaryAction.SEND
    canRestoreMessage && runState == ChatRunState.Idle -> ComposerPrimaryAction.RESTORE
    hasDraft -> ComposerPrimaryAction.SEND
    // ponytail: 复用已有停止流程，不为准备和审批等待另外创建暂停控制器。
    // 只有可见消息已登记才允许取消；Pending 尚未登记消息的短窗口仍保持禁用。
    runState != ChatRunState.Idle && !isRunControllable ->
        if (hasActiveMessage) ComposerPrimaryAction.STOP else ComposerPrimaryAction.LOADING
    runState == ChatRunState.PauseRequested -> ComposerPrimaryAction.FORCE_STOP
    runState == ChatRunState.Streaming -> ComposerPrimaryAction.PAUSE
    runState == ChatRunState.Paused -> ComposerPrimaryAction.RESUME
    else -> ComposerPrimaryAction.VOICE
}

/** 短按 Agent 的决定保持纯函数，避免准备中重复发起连接。 */
internal fun resolveAgentToggleAction(
    isEnabled: Boolean,
    isPreparing: Boolean,
    hasSelectedComputer: Boolean,
    requiresWorkspaceRecreation: Boolean = false,
): AgentToggleAction = when {
    isEnabled || isPreparing -> AgentToggleAction.DISABLE
    !hasSelectedComputer -> AgentToggleAction.OPEN_SERVER_PICKER
    requiresWorkspaceRecreation -> AgentToggleAction.CONFIRM_WORKSPACE_RECREATION
    else -> AgentToggleAction.ENABLE_SELECTED
}

/**
 * 仅当主服务器仍存在于当前本地服务器列表中时，会话的服务器选择才有效。
 * 发送阶段以主服务器是否存在为准，主选择缺失时一并忽略残留的附加服务器 ID。
 */
internal fun activeSelectedComputerIds(
    selectedComputerId: String?,
    additionalComputerIds: Collection<String>,
    availableComputerIds: Set<String>,
): Set<String> {
    if (selectedComputerId == null || selectedComputerId !in availableComputerIds) {
        return emptySet()
    }
    return buildSet {
        add(selectedComputerId)
        additionalComputerIds.forEach { id ->
            if (id in availableComputerIds) add(id)
        }
    }
}

/** Agent 已开启但当前会话未绑定任何有效服务器时，在标签右上角显示红点提示。 */
internal fun shouldShowAgentMissingServerDot(
    isAgentEnabled: Boolean,
    selectedComputerId: String?,
    additionalComputerIds: Collection<String>,
    availableComputerIds: Set<String>,
): Boolean = isAgentEnabled &&
    activeSelectedComputerIds(
        selectedComputerId = selectedComputerId,
        additionalComputerIds = additionalComputerIds,
        availableComputerIds = availableComputerIds,
    ).isEmpty()

internal fun webSearchToggleLabelRes(isSupported: Boolean, isEnabled: Boolean): Int {
    return if (!isSupported) {
        R.string.chat_input_search_unavailable
    } else if (isEnabled) {
        R.string.chat_input_disable_search
    } else {
        R.string.chat_input_web_search
    }
}

/** 输入框内共用的紧凑功能标签，三项同时开启时仍保持短文本。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ActiveFunctionTag(
    iconRes: Int,
    label: String,
    tint: Color,
    lightBackground: Color,
    closeContentDescription: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    showCloseIcon: Boolean = true,
    showWarningDot: Boolean = false,
) {
    val background = if (isSystemInDarkTheme()) Color(0xFF2A2A2A) else lightBackground
    Box(modifier = Modifier.wrapContentSize()) {
        Surface(
            shape = RoundedCornerShape(percent = 50),
            color = background,
        ) {
            Row(
                modifier = Modifier
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                    .padding(horizontal = 5.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(2.dp))
                Text(text = label, fontSize = 13.sp, color = tint, maxLines = 1)
                if (showCloseIcon) {
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = closeContentDescription,
                        tint = tint,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        if (showWarningDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(7.dp)
                    .background(ChatWarningDotColor, CircleShape),
            )
        }
    }
}

/**
 * 提取已选图片附件的预览地址，非图片附件返回 null。
 */
internal fun previewableImageUrl(mediaItem: SelectedMediaItem): String? = when (mediaItem) {
    is SelectedMediaItem.ImageFromUri -> mediaItem.filePath?.takeIf { it.isNotBlank() } ?: mediaItem.uri.toString()
    is SelectedMediaItem.ImageFromBitmap -> mediaItem.model
    is SelectedMediaItem.GenericFile -> if (mediaItem.mimeType.startsWith("image/")) {
        mediaItem.filePath?.takeIf { it.isNotBlank() } ?: mediaItem.uri.toString()
    } else {
        null
    }
    is SelectedMediaItem.Audio -> null
}

/**
 * 优化的媒体项预览组件 - 使用记忆化避免重复渲染
 */
@Composable
fun OptimizedSelectedItemPreview(
    mediaItem: SelectedMediaItem,
    onRemoveClicked: () -> Unit,
    onItemClicked: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val audioLabel = stringResource(R.string.attachment_audio)
    // 记忆化图标和文本，避免重复计算
    val (icon, text) = remember(mediaItem, audioLabel) {
        when (mediaItem) {
            is SelectedMediaItem.GenericFile -> {
                val iconRes = com.android.everytalk.ui.components.attachmentFileIcon(mediaItem.mimeType, mediaItem.displayName)
                iconRes to mediaItem.displayName
            }
            is SelectedMediaItem.Audio -> R.drawable.ic_gpt_file_audio to audioLabel
            else -> null to ""
        }
    }

    Box(
        modifier = modifier
            .size(width = 100.dp, height = 80.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface)
            .then(
                if (onItemClicked != null) {
                    Modifier.clickable(onClick = onItemClicked)
                } else {
                    Modifier
                }
            )
    ) {
        when (mediaItem) {
            is SelectedMediaItem.ImageFromUri -> AsyncImage(
                model = mediaItem.uri,
                contentDescription = stringResource(R.string.attachment_selected_gallery_image),
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            is SelectedMediaItem.ImageFromBitmap -> {
                val imageModel = remember(mediaItem) { mediaItem.model }
                AsyncImage(
                    model = imageModel,
                    contentDescription = stringResource(R.string.attachment_selected_camera_image),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            is SelectedMediaItem.GenericFile -> {
                if (mediaItem.mimeType.startsWith("image/")) {
                    AsyncImage(
                        model = mediaItem.uri,
                        contentDescription = mediaItem.displayName,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        icon?.let {
                            Icon(
                                painter = painterResource(it),
                                contentDescription = text,
                                modifier = Modifier.size(32.dp),
                                // 彩色文件图标保留原始配色，其余图标继续跟随主题。
                                tint = com.android.everytalk.ui.components.attachmentIconTint(it)
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = text,
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            is SelectedMediaItem.Audio -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    icon?.let {
                        Icon(
                            painter = painterResource(it),
                            contentDescription = text,
                            modifier = Modifier.size(32.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = text,
                        fontSize = 12.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = (-2).dp, y = 2.dp)
                .size(22.dp)
                .background(
                    color = Color(0xFF616161),
                    shape = CircleShape
                )
                .clip(CircleShape)
                .clickable(onClick = onRemoveClicked),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = androidx.compose.ui.res.painterResource(com.android.everytalk.R.drawable.ic_close_bold),
                contentDescription = stringResource(R.string.attachment_remove),
                tint = Color.White,
                modifier = Modifier.size(12.dp)
            )
        }
    }
}

/**
 * 优化的图像选择面板组件 - 减少动画时间和记忆化回调
 */
@Composable
fun OptimizedImageSelectionPanel(
    modifier: Modifier = Modifier,
    onOptionSelected: (ImageSourceOption) -> Unit
) {
    var activeOption by remember { mutableStateOf<ImageSourceOption?>(null) }
    val panelBackgroundColor = Color.Transparent
    val darkerBackgroundColor = MaterialTheme.colorScheme.surfaceVariant

    Column(
        modifier = modifier
            .width(150.dp)
            .wrapContentHeight(),
    ) {
        ImageSourceOption.values().forEach { option ->
            val isSelected = activeOption == option
            val animatedBackgroundColor by animateColorAsState(
                targetValue = if (isSelected) darkerBackgroundColor else panelBackgroundColor,
                animationSpec = tween(durationMillis = 150), // 减少动画时间
                label = "ImageOptionPanelItemBackground"
            )

            // 记忆化点击回调
            val onClickCallback = remember(option) {
                {
                    activeOption = option
                    onOptionSelected(option)
                    Unit
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClickCallback)
                    .background(animatedBackgroundColor)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 为每个选项设置不同颜色
                val iconTint = when (option) {
                    ImageSourceOption.ALBUM -> Color(0xff2cb334)  // 绿色
                    ImageSourceOption.CAMERA -> Color(0xff2196F3) // 蓝色
                }
                Icon(
                    painter = painterResource(option.icon),
                    contentDescription = stringResource(option.labelRes),
                    tint = iconTint,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(text = stringResource(option.labelRes), color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp)
            }
        }
    }
}

/**
 * 优化的更多选项面板组件 - 减少动画时间和记忆化回调
 */
@Composable
fun OptimizedMoreOptionsPanel(
    modifier: Modifier = Modifier,
    isMcpEnabled: Boolean = false,
    onOptionSelected: (MoreOptionsType) -> Unit
) {
    var activeOption by remember { mutableStateOf<MoreOptionsType?>(null) }
    val panelBackgroundColor = Color.Transparent
    val darkerBackgroundColor = MaterialTheme.colorScheme.surfaceVariant

    Column(
        modifier = modifier
            .width(150.dp)
            .wrapContentHeight(),
    ) {
        MoreOptionsType.values().forEach { option ->
            val isSelected = activeOption == option
            val shouldHighlightBackground = option != MoreOptionsType.MCP && isSelected
            val animatedBackgroundColor by animateColorAsState(
                targetValue = if (shouldHighlightBackground) darkerBackgroundColor else panelBackgroundColor,
                animationSpec = tween(durationMillis = 150), // 减少动画时间
                label = "MoreOptionPanelItemBackground"
            )
            var isPressed by remember(option) { mutableStateOf(false) }
            val scale by animateFloatAsState(
                targetValue = if (isPressed) 0.92f else 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                ),
                label = "MoreOptionPanelItemScale"
            )

            // 记忆化点击回调
            val onClickCallback = remember(option) {
                {
                    activeOption = option
                    isPressed = true
                    onOptionSelected(option)
                    Unit
                }
            }

            Surface(
                onClick = onClickCallback,
                shape = RoundedCornerShape(12.dp),
                color = animatedBackgroundColor,
                modifier = Modifier.graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val iconTint = when (option) {
                        MoreOptionsType.ATTACHMENT -> Color(0xff607D8B)
                        MoreOptionsType.MCP -> if (isMcpEnabled) Color(0xff9C27B0) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    }
                    Icon(
                        painter = painterResource(option.icon),
                        contentDescription = stringResource(option.labelRes),
                        tint = iconTint,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(text = stringResource(option.labelRes), color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp)
                }
            }

            LaunchedEffect(isPressed) {
                if (isPressed) {
                    kotlinx.coroutines.delay(150)
                    isPressed = false
                }
            }
        }
    }
}

// noRippleClickable 函数在 ChatInputArea.kt 中定义，避免重复
@Composable
fun OptimizedMediaItemsList(
    selectedMediaItems: List<SelectedMediaItem>,
    onRemoveMediaItemAtIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val openFile = rememberMessageFileOpener()
    var previewImages by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }

    if (selectedMediaItems.isNotEmpty()) {
        LazyRow(
            modifier = modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(
                items = selectedMediaItems,
                key = { _, item -> item.id } // 使用稳定的key
            ) { index, media ->
                OptimizedSelectedItemPreview(
                    mediaItem = media,
                    onRemoveClicked = { onRemoveMediaItemAtIndex(index) },
                    onItemClicked = {
                        // 输入框传入的是原地修改的 SnapshotStateList，点击时读取最新顺序，不按列表对象缓存。
                        if (previewableImageUrl(media) != null) {
                            val images = selectedMediaItems.mapNotNull { item -> previewableImageUrl(item)?.let { item.id to it } }
                            val clicked = images.indexOfFirst { it.first == media.id }
                            if (clicked >= 0) previewImages = images.map { it.second } to clicked
                        } else if (media is SelectedMediaItem.GenericFile) {
                            openFile(media)
                        }
                    },
                )
            }
        }
    }

    previewImages?.let { (urls, index) ->
        ImagePreviewDialog(urls = urls, initialIndex = index, onDismiss = { previewImages = null })
    }
}

/** 输入框上方的紧凑 Pending 队列，最多占用约三行高度。 */
@Composable
internal fun PendingMessageQueue(
    messages: List<PendingMessageEntity>,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit,
    onSendNow: (String) -> Unit,
) {
    if (messages.isEmpty()) return

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 142.dp)
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(messages, key = PendingMessageEntity::id) { message ->
            val editable = message.status == PENDING_MESSAGE_STATUS_PENDING
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = message.content.ifBlank {
                            stringResource(R.string.pending_message_attachments_only)
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = { onEdit(message.id) },
                        enabled = editable,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_gpt_edit),
                            contentDescription = stringResource(R.string.pending_message_edit),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(
                        onClick = { onDelete(message.id) },
                        enabled = editable,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_trash),
                            contentDescription = stringResource(R.string.pending_message_delete),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    if (editable) {
                        IconButton(
                            onClick = { onSendNow(message.id) },
                            enabled = editable,
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_gpt_play),
                                contentDescription = stringResource(R.string.pending_message_send_now),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                            com.android.everytalk.ui.components.EveryTalkLoadingIndicator(
                                size = 16.dp,
                                strokeWidth = 2.dp,
                                contentDescription = stringResource(R.string.pending_message_dispatching),
                            )
                        }
                    }
                }
            }
        }
    }
}
