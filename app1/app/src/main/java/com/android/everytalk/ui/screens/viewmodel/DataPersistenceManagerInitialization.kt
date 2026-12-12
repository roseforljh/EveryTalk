package com.android.everytalk.ui.screens.viewmodel
import com.android.everytalk.statecontroller.*

import android.content.Context
import android.util.Log
import com.android.everytalk.data.DataClass.ApiConfig
import java.io.File
import com.android.everytalk.data.DataClass.Message
import com.android.everytalk.data.database.RoomDataSource
import com.android.everytalk.models.SelectedMediaItem
import com.android.everytalk.statecontroller.ViewModelStateHolder
import com.android.everytalk.statecontroller.ConversationScrollState
import com.android.everytalk.statecontroller.rethrowIfCancellation
import com.android.everytalk.statecontroller.safeApiConfigSummary
import com.android.everytalk.data.DataClass.GenerationConfig
import com.android.everytalk.data.DataClass.VoiceBackendConfig
import com.android.everytalk.ui.components.toRecoveredMarkdown
import com.android.everytalk.ui.components.MarkdownPart
import com.android.everytalk.util.ConversationNameHelper
import com.android.everytalk.util.message.findMarkdownImageReferences
import com.android.everytalk.util.message.replaceMarkdownImageSources
import com.android.everytalk.util.storage.FileManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import coil3.ImageLoader
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.net.URI
import java.nio.file.Files
import androidx.compose.runtime.snapshots.Snapshot

internal fun DataPersistenceManager.loadInitialDataInternal(
        loadLastChat: Boolean = true,
        onLoadWarning: (String) -> Unit = {},
        onLoadingComplete: (initialConfigPresent: Boolean, initialHistoryPresent: Boolean) -> Unit
    ) {
        stateHolder._isLoadingHistoryData.value = true
        val navigationAtStart = stateHolder.textNavigationGeneration
        viewModelScope.launch(Dispatchers.IO) {
            cleanupExpiredCameraFiles()
            Log.d(TAG, "loadInitialData: 开始加载初始数据 (IO Thread)... loadLastChat: $loadLastChat")
            var initialConfigPresent = false
            var initialHistoryPresent = false
            var historyLoadingJob: Job? = null
            var loadingCompleteNotified = false
            var imageConfigIdMigrations: Map<String, String> = emptyMap()
            val emittedLoadWarnings = mutableSetOf<String>()
            fun notifyLoadingComplete(configPresent: Boolean, historyPresent: Boolean) {
                if (loadingCompleteNotified) return
                loadingCompleteNotified = true
                onLoadingComplete(configPresent, historyPresent)
            }
            suspend fun warnOnce(message: String) {
                val shouldEmit = synchronized(emittedLoadWarnings) { emittedLoadWarnings.add(message) }
                if (shouldEmit) {
                    withContext(Dispatchers.Main.immediate) { onLoadWarning(message) }
                }
            }

            try {
                // 第一阶段：快速加载API配置（优先级最高）
                Log.d(TAG, "loadInitialData: 阶段1 - 加载API配置...")
                var loadedConfigs: List<ApiConfig> = if (stateHolder._apiConfigs.value.isEmpty()) {
                    Log.d(TAG, "loadInitialData: API配置缓存未命中。从RoomDataSource加载...")
                    roomDataSource.loadApiConfigs()
                } else {
                    Log.d(TAG, "loadInitialData: API配置缓存命中。使用现有数据。")
                    stateHolder._apiConfigs.value
                }
                
                // 清理旧的默认文本配置（如果存在）
                val hasLegacyDefaultConfigs = loadedConfigs.any {
                    it.provider.trim().lowercase() in listOf("默认", "default") &&
                    it.modalityType == com.android.everytalk.data.DataClass.ModalityType.TEXT
                }
                if (hasLegacyDefaultConfigs) {
                    loadedConfigs = loadedConfigs.filter {
                        !(it.provider.trim().lowercase() in listOf("默认", "default") &&
                          it.modalityType == com.android.everytalk.data.DataClass.ModalityType.TEXT)
                    }
                    roomDataSource.saveApiConfigs(loadedConfigs)
                    Log.i(TAG, "loadInitialData: 已清理旧的默认文本配置")
                }

                initialConfigPresent = loadedConfigs.isNotEmpty()

                Log.d(TAG, "loadInitialData: 调用 roomDataSource.loadSelectedConfigId()...")
                val selectedConfigId: String? = roomDataSource.loadSelectedConfigId()
                var selectedConfigFromDataSource: ApiConfig? = null
                if (selectedConfigId != null) {
                    selectedConfigFromDataSource = (loadedConfigs + roomDataSource.loadImageGenApiConfigs()).find { it.id == selectedConfigId }
                    // 同步分页可能先到选中 ID、后到模型配置；暂缺时保留引用，不能反写默认选择。
                }

                var finalSelectedConfig = selectedConfigFromDataSource
                if (finalSelectedConfig == null && loadedConfigs.isNotEmpty()) {
                    finalSelectedConfig = loadedConfigs.first()
                    Log.i(TAG, "loadInitialData: 无有效选中配置或之前未选中，默认选择第一个: ${safeApiConfigSummary(finalSelectedConfig)}。将保存此选择。")
                    if (selectedConfigId == null) roomDataSource.saveSelectedConfigId(finalSelectedConfig.id)
                }

                // 立即更新API配置到UI，让用户可以开始使用
                withContext(Dispatchers.Main.immediate) {
                    Log.d(TAG, "loadInitialData: 阶段1完成 - 更新API配置到UI...")
                    stateHolder._apiConfigs.value = loadedConfigs
                    stateHolder._selectedApiConfig.value = finalSelectedConfig
                }

                // Load image generation configs
                var loadedImageGenConfigs: List<ApiConfig> = roomDataSource.loadImageGenApiConfigs()

                // 内置项由公共存储层补齐；旧版本的“已初始化”标记不再影响可用性。
                roomDataSource.saveImageGenApiConfigs(loadedImageGenConfigs)

                // 修复：去重时记录旧ID到保留ID的映射，避免历史会话继续引用已删除ID。
                val retainedByKey = linkedMapOf<String, ApiConfig>()
                val duplicateImageConfigIds = linkedMapOf<String, String>()
                loadedImageGenConfigs.forEach { config ->
                    val isDefaultProvider = config.provider.trim().lowercase() in listOf("默认", "default")
                    val key = if (isDefaultProvider) {
                        "default|${config.model}|${config.modalityType}"
                    } else {
                        "${config.provider}|${config.address}|${config.key}|${config.model}|${config.channel}|${config.modalityType}"
                    }
                    val retained = retainedByKey[key]
                    if (retained == null) {
                        retainedByKey[key] = config
                    } else {
                        duplicateImageConfigIds[config.id] = retained.id
                    }
                }
                val uniqueImageConfigs = retainedByKey.values.toList()
                imageConfigIdMigrations = duplicateImageConfigIds
                if (uniqueImageConfigs.size < loadedImageGenConfigs.size) {
                    Log.i(TAG, "loadInitialData: 移除 ${loadedImageGenConfigs.size - uniqueImageConfigs.size} 个重复的图像配置")
                    loadedImageGenConfigs = uniqueImageConfigs
                    // 同时保存去重后的配置
                    roomDataSource.saveImageGenApiConfigs(loadedImageGenConfigs)
                }

                val selectedImageGenConfigId: String? = roomDataSource.loadSelectedImageGenConfigId()
                val retainedSelectedImageGenConfigId = selectedImageGenConfigId?.let {
                    duplicateImageConfigIds[it] ?: it
                }
                var selectedImageGenConfig: ApiConfig? = null
                if (retainedSelectedImageGenConfigId != null) {
                    selectedImageGenConfig = loadedImageGenConfigs.find { it.id == retainedSelectedImageGenConfigId }
                }
                if (selectedImageGenConfig == null && loadedImageGenConfigs.isNotEmpty()) {
                    selectedImageGenConfig = loadedImageGenConfigs.first()
                    if (retainedSelectedImageGenConfigId == null) roomDataSource.saveSelectedImageGenConfigId(selectedImageGenConfig.id)
                } else if (retainedSelectedImageGenConfigId != selectedImageGenConfigId) {
                    roomDataSource.saveSelectedImageGenConfigId(retainedSelectedImageGenConfigId)
                }
 
                 withContext(Dispatchers.Main.immediate) {
                     stateHolder._imageGenApiConfigs.value = loadedImageGenConfigs
                     stateHolder._selectedImageGenApiConfig.value = selectedImageGenConfig
                     if (stateHolder._selectedApiConfig.value == null) stateHolder._selectedApiConfig.value = selectedImageGenConfig
                 }

                val defaultConfigsInitialized = roomDataSource.getSetting(KEY_DEFAULT_CONFIGS_INITIALIZED, "false") == "true"
                // 加载语音后端配置
                var loadedVoiceConfigs = roomDataSource.loadVoiceBackendConfigs()
                
                // 自动创建默认语音配置（如果不存在且未初始化过）
                // 注意：语音配置暂时复用同一个初始化标志位，或者如果需要独立控制可以新加
                val hasDefaultVoiceConfig = loadedVoiceConfigs.any {
                    it.provider.trim().lowercase() in listOf("默认", "default")
                }
                if (!hasDefaultVoiceConfig && !defaultConfigsInitialized) {
                    Log.i(TAG, "loadInitialData: 未找到默认语音配置且首次初始化，自动创建...")
                    val defaultVoiceConfig = com.android.everytalk.data.DataClass.VoiceBackendConfig.createDefault()
                    loadedVoiceConfigs = loadedVoiceConfigs + listOf(defaultVoiceConfig)
                    roomDataSource.saveVoiceBackendConfigs(loadedVoiceConfigs)
                    Log.i(TAG, "loadInitialData: 已创建默认语音配置")
                }
                
                if (!defaultConfigsInitialized) roomDataSource.setSetting(KEY_DEFAULT_CONFIGS_INITIALIZED, "true")
                val selectedVoiceConfigId: String? = roomDataSource.loadSelectedVoiceConfigId()
                var selectedVoiceConfig: com.android.everytalk.data.DataClass.VoiceBackendConfig? = null
                if (selectedVoiceConfigId != null) {
                    selectedVoiceConfig = loadedVoiceConfigs.find { it.id == selectedVoiceConfigId }
                }
                if (selectedVoiceConfig == null && loadedVoiceConfigs.isNotEmpty()) {
                    selectedVoiceConfig = loadedVoiceConfigs.first()
                    if (selectedVoiceConfigId == null) roomDataSource.saveSelectedVoiceConfigId(selectedVoiceConfig.id)
                }
                
                withContext(Dispatchers.Main.immediate) {
                    stateHolder._voiceBackendConfigs.value = loadedVoiceConfigs
                    stateHolder._selectedVoiceConfig.value = selectedVoiceConfig
                }
                Log.i(TAG, "loadInitialData: 已加载 ${loadedVoiceConfigs.size} 个语音配置")

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "loadInitialData: 加载配置时发生错误", e)
                warnOnce("部分初始数据加载失败，原数据已保留")
            }

            try {
                // 第二阶段：异步加载历史数据（延迟加载）
                historyLoadingJob = launch {
                    Log.d(TAG, "loadInitialData: 阶段2 - 开始异步加载历史数据...")

                    try {
                        // 必须先收尾上次进程的草稿，再读预览和恢复 Agent；避免残留草稿成为孤儿。
                        roomDataSource.recoverInterruptedDrafts()
                        // 检查是否需要加载历史数据
                        val shouldLoadHistory = stateHolder._historicalConversations.value.isEmpty()
                        var textHistoryLoadedCompletely = false
                        val loadedHistory = if (shouldLoadHistory) {
                            Log.d(TAG, "loadInitialData: 从 Room 加载历史数据...")
                            val loadResult = roomDataSource.loadChatHistoryPreviewResult()
                            textHistoryLoadedCompletely = loadResult.failedSessionIds.isEmpty()
                            loadResult.sessions.map(com.android.everytalk.data.database.LoadedHistorySession::messages)
                        } else {
                            Log.d(TAG, "loadInitialData: 使用缓存的历史数据。")
                            stateHolder._historicalConversations.value
                        }
                        
                        initialHistoryPresent = loadedHistory.isNotEmpty()
                        Log.i(TAG, "loadInitialData: 历史数据加载完成。数量: ${loadedHistory.size}")

                        // 加载会话配置映射
                        try {
                            val mapping = roomDataSource.loadConversationApiConfigIds()
                            val migratedMapping = migrateApiConfigIds(mapping, imageConfigIdMigrations)
                            val toggleStates = loadConversationFunctionToggleStates()
                            val groupComputerIds = loadConversationGroupComputerIds()
                            withContext(Dispatchers.Main.immediate) {
                                stateHolder.conversationApiConfigIds.value = migratedMapping
                                stateHolder.conversationFunctionToggleStates.value = toggleStates
                                stateHolder.conversationGroupComputerIds.value = groupComputerIds
                            }
                            if (migratedMapping != mapping) {
                                roomDataSource.saveConversationApiConfigIds(migratedMapping)
                                val migratedCount = mapping.count { (conversationId, configId) ->
                                    migratedMapping[conversationId] != configId
                                }
                                Log.i(TAG, "loadInitialData: 已迁移 $migratedCount 条图像配置会话映射")
                            }
                            Log.d(TAG, "loadInitialData: 会话配置映射已加载 - 共 ${migratedMapping.size} 条")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed to load conversation api config mapping", e)
                        }

                        // 自动修复消息parts - 检查并修复有问题的AI消息
                        val repairedHistory = loadedHistory.map { conversation ->
                            conversation.map { message ->
                                if (message.sender == com.android.everytalk.data.DataClass.Sender.AI &&
                                    message.text.isNotBlank() && 
                                    (message.parts.isEmpty() || 
                                     !message.parts.any { part ->
                                         when (part) {
                                             is com.android.everytalk.ui.components.MarkdownPart.Text -> part.content.isNotBlank()
                                             is com.android.everytalk.ui.components.MarkdownPart.CodeBlock -> part.content.isNotBlank()
                                             // Math blocks removed
                                             // is com.android.everytalk.ui.components.MarkdownPart.Table -> part.tableData.headers.isNotEmpty()
                                             else -> false
                                         }
                                     })) {
                                    // 需要修复的消息
                                    Log.d(TAG, "自动修复消息parts: messageId=${message.id}")
                                    // 这里可以调用MessageProcessor.finalizeMessageProcessing
                                    // 暂时先标记，稍后在渲染时修复
                                    message
                                } else {
                                    message
                                }
                            }
                        }

                        // 在 IO 线程一次性加载会话设置与 UUID 映射，避免主线程逐条查库和 O(n²) 扫描。
                        val conversationSettings = loadConversationSettings()
                        val uuidToLocalId = if (conversationSettings.isNotEmpty()) {
                            roomDataSource.loadSessionUuidToLocalIdMap()
                        } else emptyMap()

                        // 更新历史数据到UI
                        withContext(Dispatchers.Main.immediate) {
                            Log.d(TAG, "loadInitialData: 阶段2完成 - 更新历史数据到UI...")
                            stateHolder._historicalConversations.value = repairedHistory
                            repairedHistory.forEach { conversation ->
                                val id = ConversationNameHelper.resolveStableId(conversation)
                                if (id != null) {
                                    val prompt = conversation.firstOrNull { it.sender == com.android.everytalk.data.DataClass.Sender.System }?.text ?: ""
                                    stateHolder.systemPrompts[id] = prompt
                                }
                            }
                            // 新版设置优先于历史 System 消息，确保编辑后重启不会恢复旧提示词。
                            conversationSettings.forEach { (sessionUuid, setting) ->
                                val targetId = uuidToLocalId[sessionUuid] ?: sessionUuid
                                stateHolder.systemPrompts[targetId] = setting.first
                                stateHolder.systemPromptEngagedState[targetId] = setting.second
                            }
                            if (textHistoryLoadedCompletely) {
                                stateHolder.markTextHistoryReadyForStateCleanup()
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "loadInitialData: 加载历史数据时发生错误", e)
                        warnOnce("部分历史加载失败，原数据已保留")
                    }

                    // 旧图片历史已由统一历史查询加载，禁止再保留第二份可写快照。
                    // 否则生命周期保存可能把同一会话较新的文本/图片混合结果写回旧图片列表。
                    withContext(Dispatchers.Main.immediate) {
                        stateHolder._imageGenerationHistoricalConversations.value = emptyList()
                    }
                }

                // Phase 3: Load last open chats if needed
                if (loadLastChat) {
                    Log.d(TAG, "loadInitialData: Phase 3 - Loading last open chats...")
                    var lastOpenChat: List<Message>? = null
                    var lastOpenImageGenChat: List<Message>? = null

                    var loadedOriginalTextChat: List<Message>? = null
                    try {
                        val original = roomDataSource.loadLastOpenChat()
                        loadedOriginalTextChat = original
                        val migration = migrateConversationInlineImages(
                            messages = original,
                            persistSource = ::persistGeneratedImagePath,
                            deletePersistedSource = ::deleteMigratedImageFile,
                        )
                        if (migration.failed) {
                            protectLastOpenTextSession = false
                            lastOpenChat = original
                            warnOnce("部分历史图片迁移失败，原数据已保留")
                        } else {
                            try {
                                if (migration.changed) {
                                    roomDataSource.saveLastOpenChat(migration.messages)
                                }
                                lastOpenChat = migration.messages
                                protectLastOpenTextSession = false
                            } catch (exception: CancellationException) {
                                throw exception
                            } catch (exception: Exception) {
                                migration.persistedSources.forEach(::deleteMigratedImageFile)
                                lastOpenChat = original
                                protectLastOpenTextSession = false
                                Log.w(TAG, "Last-open text migration writeback failed: type=${exception::class.simpleName}")
                                warnOnce("部分历史图片迁移失败，原数据已保留")
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastOpenChat = loadedOriginalTextChat
                        protectLastOpenTextSession = loadedOriginalTextChat == null
                        Log.w(TAG, "Last-open text load or migration failed: type=${e::class.simpleName}")
                        warnOnce("部分历史加载失败，原数据已保留")
                    }

                    var loadedOriginalImageChat: List<Message>? = null
                    try {
                        val original = roomDataSource.loadLastOpenImageGenerationChat()
                        loadedOriginalImageChat = original
                        val migration = migrateConversationInlineImages(
                            messages = original,
                            persistSource = ::persistGeneratedImagePath,
                            deletePersistedSource = ::deleteMigratedImageFile,
                        )
                        if (migration.failed) {
                            protectLastOpenImageSession = false
                            lastOpenImageGenChat = original
                            warnOnce("部分历史图片迁移失败，原数据已保留")
                        } else {
                            try {
                                if (migration.changed) {
                                    roomDataSource.saveLastOpenImageGenerationChat(migration.messages)
                                }
                                lastOpenImageGenChat = migration.messages
                                protectLastOpenImageSession = false
                            } catch (exception: CancellationException) {
                                throw exception
                            } catch (exception: Exception) {
                                migration.persistedSources.forEach(::deleteMigratedImageFile)
                                lastOpenImageGenChat = original
                                protectLastOpenImageSession = false
                                Log.w(TAG, "Last-open image migration writeback failed: type=${exception::class.simpleName}")
                                warnOnce("部分历史图片迁移失败，原数据已保留")
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastOpenImageGenChat = loadedOriginalImageChat
                        protectLastOpenImageSession = loadedOriginalImageChat == null
                        Log.w(TAG, "Last-open image load or migration failed: type=${e::class.simpleName}")
                        warnOnce("部分历史加载失败，原数据已保留")
                    }

                    // 此处仍在 IO 协程：先过滤消息并建立推理状态表，主线程只批量提交结果。
                    val visibleTextMessages = lastOpenChat?.let(ConversationNameHelper::withoutStoredConversationTitle)
                    val visibleImageMessages = lastOpenImageGenChat?.let(ConversationNameHelper::withoutStoredConversationTitle)
                    val textReasoningStates = visibleTextMessages.orEmpty().asSequence()
                        .filter { it.sender == com.android.everytalk.data.DataClass.Sender.AI && !it.reasoning.isNullOrBlank() }
                        .associate { it.id to true }
                    val imageReasoningStates = visibleImageMessages.orEmpty().asSequence()
                        .filter { it.sender == com.android.everytalk.data.DataClass.Sender.AI && !it.reasoning.isNullOrBlank() }
                        .associate { it.id to true }
                    val textSessionId = ConversationNameHelper.resolveStableId(lastOpenChat)
                    val imageSessionId = ConversationNameHelper.resolveStableId(lastOpenImageGenChat)
                    withContext(Dispatchers.Main.immediate) {
                        // 启动加载很慢时用户可能已经点开了别的会话：再写“上次会话”会把它冲回首页，
                        // 并让用户那次加载因会话 ID 变化被丢弃（表现为第一次点进去还是首页）。
                        if (stateHolder.textNavigationGeneration != navigationAtStart) return@withContext
                        Snapshot.withMutableSnapshot {
                            visibleTextMessages?.let { visibleMessages ->
                                // 文本列表按会话保存，必须先切到恢复的会话再填充，否则内容落进旧会话的列表。
                                stateHolder._currentConversationId.value =
                                    textSessionId
                                        ?: "new_chat_${System.currentTimeMillis()}"
                                stateHolder.messages.clear()
                                stateHolder.messages.addAll(visibleMessages)
                                stateHolder.rememberSeenTextMessages(visibleMessages)
                                stateHolder.textReasoningCompleteMap.clear()
                                stateHolder.textReasoningCompleteMap.putAll(textReasoningStates)
                                stateHolder.applyCurrentConversationFunctionToggleState()
                                stateHolder._loadedHistoryIndex.value = null
                            }
                            // 文本上次会话为空时，把旧图片会话恢复到同一个聊天状态。
                            if (stateHolder.messages.isEmpty() && !visibleImageMessages.isNullOrEmpty()) {
                                stateHolder.messages.addAll(visibleImageMessages)
                                stateHolder.textReasoningCompleteMap.putAll(imageReasoningStates)
                                stateHolder.setCurrentConversationId(imageSessionId ?: "chat_resume_${System.currentTimeMillis()}")
                                stateHolder._loadedHistoryIndex.value = null
                            }
                        }
                        // 写在 withMutableSnapshot 之外看不到提交时机，统一在块结束后通知列表重读。
                        stateHolder.notifyTextConversationLoaded()
                    }
                    Log.i(
                        TAG,
                        "loadInitialData: Last open chats loaded. Text: ${lastOpenChat?.size ?: -1}, Image: ${lastOpenImageGenChat?.size ?: -1}",
                    )
                } else {
                    withContext(Dispatchers.Main.immediate) {
                        stateHolder.messages.clear()
                        stateHolder.imageGenerationMessages.clear()
                        stateHolder._loadedHistoryIndex.value = null
                        stateHolder._loadedImageGenerationHistoryIndex.value = null
                        // 若未加载"last open chat"，也重置推理完成映射
                        stateHolder.textReasoningCompleteMap.clear()
                        stateHolder.imageReasoningCompleteMap.clear()
                    }
                    Log.i(TAG, "loadInitialData: Skipped loading last open chats.")
                }
                historyLoadingJob.join()
                // 最近页身份与逐会话设置并行加载；两者齐备后再套用，避免重启显示全局模型和空标签。
                withContext(Dispatchers.Main.immediate) {
                    stateHolder.conversationApiConfigIds.value[stateHolder._currentConversationId.value]?.let { modelId ->
                        stateHolder._selectedApiConfig.value = (stateHolder._apiConfigs.value + stateHolder._imageGenApiConfigs.value).find { it.id == modelId }
                    }
                    if (stateHolder.messages.isNotEmpty()) stateHolder.applyCurrentConversationFunctionToggleState()
                    else if (stateHolder.imageGenerationMessages.isNotEmpty()) stateHolder.applyCurrentImageConversationFunctionToggleState()
                }
                notifyLoadingComplete(initialConfigPresent, initialHistoryPresent)

            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "loadInitialData: 加载初始数据时发生严重错误", e)
                withContext(NonCancellable) {
                    historyLoadingJob?.cancelAndJoin()
                }
                warnOnce("部分初始数据加载失败，原数据已保留")
                notifyLoadingComplete(initialConfigPresent, initialHistoryPresent)
            } finally {
                withContext(NonCancellable) {
                    historyLoadingJob?.cancelAndJoin()
                    notifyLoadingComplete(initialConfigPresent, initialHistoryPresent)
                    withContext(Dispatchers.Main.immediate) {
                        stateHolder._isLoadingHistoryData.value = false
                    }
                }
                Log.d(TAG, "loadInitialData: 初始数据加载的IO线程任务结束。")
            }
        }
    }


