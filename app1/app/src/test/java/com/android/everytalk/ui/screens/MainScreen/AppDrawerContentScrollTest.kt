package com.android.everytalk.ui.screens.MainScreen

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.everytalk.R
import com.android.everytalk.data.DataClass.Message
import com.android.everytalk.data.DataClass.Sender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
// 只验证侧栏界面，不启动真实应用的后台同步任务。
@Config(sdk = [34], application = android.app.Application::class)
class AppDrawerContentScrollTest {

    @get:Rule
    val composeRule = createComposeRule()

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun `重新打开侧栏保留选中会话的位置和像素偏移`() {
        stopKoin()
        val conversations = List(40) { index ->
            listOf(Message(id = "message_$index", text = "Message $index", sender = Sender.User))
        }
        var drawerSessionKey by mutableIntStateOf(0)
        var loadedHistoryIndex by mutableStateOf<Int?>(null)
        lateinit var drawerListState: LazyListState
        lateinit var scope: CoroutineScope
        var appInfoClickCount = 0
        var searchClickCount = 0
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appInfoContentDescription = context.getString(R.string.drawer_app_info_content_description)
        val searchContentDescription = context.getString(R.string.drawer_conversation_search_content_description)

        composeRule.setContent {
            MaterialTheme {
                // 与主界面一致：只重建抽屉内容，列表状态保留在 key 外。
                drawerListState = rememberLazyListState()
                scope = rememberCoroutineScope()
                key(drawerSessionKey) {
                    AppDrawerContent(
                        listState = drawerListState,
                        historicalConversations = conversations,
                        loadedHistoryIndex = loadedHistoryIndex,
                        currentConversationId = loadedHistoryIndex?.let { "message_$it" }.orEmpty(),
                        onConversationSearchClick = { searchClickCount++ },
                        onConversationClick = { index, _ -> loadedHistoryIndex = index },
                        onImageGenerationConversationClick = { _, _ -> },
                        onNewChatClick = {},
                        onRenameRequest = { _, _ -> },
                        onDeleteRequest = {},
                        onClearAllConversationsRequest = {},
                        onClearAllImageGenerationConversationsRequest = {},
                        showClearImageHistoryDialog = false,
                        onShowClearImageHistoryDialog = {},
                        onDismissClearImageHistoryDialog = {},
                        getPreviewForIndex = { index -> "Conversation $index" },
                        getFullTextForIndex = { index -> "Conversation $index" },
                        onAppInfoClick = { appInfoClickCount++ },
                        onImageGenerationClick = {},
                        isLoadingHistoryData = false,
                        isImageGenerationMode = false,
                        expandedItemIndex = null,
                        onExpandItem = {},
                        pinnedIds = emptySet(),
                        onTogglePin = {},
                        conversationGroups = emptyMap(),
                        onCreateGroup = {},
                        onRenameGroup = { _, _ -> },
                        onDeleteGroup = {},
                        onMoveConversationToGroup = { _, _, _ -> },
                        expandedGroups = emptySet(),
                        onToggleGroup = {},
                        modifier = Modifier.height(640.dp),
                    )
                }
            }
        }

        composeRule.onNodeWithContentDescription(searchContentDescription).assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, searchClickCount) }
        composeRule.onNodeWithContentDescription(appInfoContentDescription).assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, appInfoClickCount) }

        // 侧栏先只显示 10 个会话：点底部“加载更多”把 40 个都加载出来，再滚到深处。
        val loadMore = context.getString(R.string.drawer_load_more).substringBefore("%")
        repeat(3) {
            // “加载更多”在列表最后一项，懒加载列表要先滚到它才会组合出来。
            val lastIndex = composeRule.runOnIdle { drawerListState.layoutInfo.totalItemsCount - 1 }
            composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(lastIndex)
            composeRule.onNodeWithText(loadMore, substring = true).performClick()
            composeRule.waitForIdle()
        }
        composeRule.runOnIdle { assertEquals(0, composeRule.onAllNodesWithText(loadMore, substring = true).fetchSemanticsNodes().size) }
        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(33)
        composeRule.runOnIdle { scope.launch { drawerListState.scrollToItem(33, 17) } }
        composeRule.onNodeWithText("Conversation 30").assertIsDisplayed()
        composeRule.onNodeWithText("新建会话").assertIsNotDisplayed()
        composeRule.onNodeWithContentDescription(searchContentDescription).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(appInfoContentDescription).assertIsDisplayed()

        composeRule.onNodeWithText("Conversation 30").performTouchInput { click() }
        composeRule.waitForIdle()
        val selectedPosition = composeRule.runOnIdle {
            assertEquals(30, loadedHistoryIndex)
            assertEquals(17, drawerListState.firstVisibleItemScrollOffset)
            drawerListState.firstVisibleItemIndex to drawerListState.firstVisibleItemScrollOffset
        }

        repeat(3) {
            composeRule.runOnUiThread { drawerSessionKey++ }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Conversation 30").assertIsDisplayed()
            composeRule.onNodeWithText("新建会话").assertIsNotDisplayed()
            composeRule.runOnIdle {
                assertEquals(selectedPosition.first, drawerListState.firstVisibleItemIndex)
                assertEquals(selectedPosition.second, drawerListState.firstVisibleItemScrollOffset)
            }
        }
    }

    @Test
    fun `最近区域位于分组上方支持展开收起并按最新顺序显示最多十个会话`() {
        stopKoin()
        val conversations = List(15) { index ->
            listOf(Message(id = "session_$index", text = "Session $index", sender = Sender.User))
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recentLabel = context.getString(R.string.drawer_recent)
        val groupsLabel = context.getString(R.string.drawer_groups)
        var expandedGroups by mutableStateOf(emptySet<String>())
        var clickedSessionId by mutableStateOf<String?>(null)

        composeRule.setContent {
            MaterialTheme {
                AppDrawerContent(
                    historicalConversations = conversations,
                    loadedHistoryIndex = null,
                    currentConversationId = "",
                    onConversationSearchClick = {},
                    onConversationClick = { _, sessionId -> clickedSessionId = sessionId },
                    onImageGenerationConversationClick = { _, _ -> },
                    onNewChatClick = {},
                    onRenameRequest = { _, _ -> },
                    onDeleteRequest = {},
                    onClearAllConversationsRequest = {},
                    onClearAllImageGenerationConversationsRequest = {},
                    showClearImageHistoryDialog = false,
                    onShowClearImageHistoryDialog = {},
                    onDismissClearImageHistoryDialog = {},
                    getPreviewForIndex = { index -> "Recent Item $index" },
                    getFullTextForIndex = { index -> "Recent Item $index" },
                    onAppInfoClick = {},
                    onImageGenerationClick = {},
                    isLoadingHistoryData = false,
                    isImageGenerationMode = false,
                    expandedItemIndex = null,
                    onExpandItem = {},
                    pinnedIds = setOf("session_1"),
                    onTogglePin = {},
                    // 将前 12 条会话都放进分组中，验证不展开分组时“最近”仍能直达最新 10 条。
                    conversationGroups = mapOf("项目A" to (0 until 12).map { "session_$it" }),
                    onCreateGroup = {},
                    onRenameGroup = { _, _ -> },
                    onDeleteGroup = {},
                    onMoveConversationToGroup = { _, _, _ -> },
                    expandedGroups = expandedGroups,
                    onToggleGroup = { key ->
                        expandedGroups = if (key in expandedGroups) expandedGroups - key else expandedGroups + key
                    },
                    modifier = Modifier.height(1200.dp),
                )
            }
        }

        val recentTop = composeRule.onNodeWithText(recentLabel).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        val groupsTop = composeRule.onNodeWithText(groupsLabel).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        org.junit.Assert.assertTrue("最近区域必须位于分组上方", recentTop < groupsTop)
        // 默认收起：分组内的第 0 条不在列表中。
        assertEquals(0, composeRule.onAllNodesWithText("Recent Item 0").fetchSemanticsNodes().size)

        // 点击展开“最近”：显示最新 10 条（0..9），第 0 条最靠上，第 10 条不在最近内。
        composeRule.onNodeWithText(recentLabel).performClick()
        composeRule.waitForIdle()
        val itemTops = (0 until 10).map { i ->
            composeRule.onNodeWithText("Recent Item $i").fetchSemanticsNode().positionInRoot.y
        }
        composeRule.onNodeWithText("Recent Item 0").assertIsDisplayed()
        org.junit.Assert.assertTrue("最新的会话必须在最上面", itemTops.zipWithNext().all { (a, b) -> a < b })
        assertEquals(0, composeRule.onAllNodesWithText("Recent Item 10").fetchSemanticsNodes().size)

        // 点击最近条目可正常切换会话。
        composeRule.onNodeWithText("Recent Item 0").performTouchInput { click() }
        composeRule.runOnIdle { assertEquals("session_0", clickedSessionId) }

        // 再次点击“最近”收起。
        composeRule.onNodeWithText(recentLabel).performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText("Recent Item 0").fetchSemanticsNodes().size)
    }
}
