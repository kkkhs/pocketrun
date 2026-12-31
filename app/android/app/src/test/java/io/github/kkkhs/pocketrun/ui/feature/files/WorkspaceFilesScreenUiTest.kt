package io.github.kkkhs.pocketrun.ui.feature.files

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import io.github.kkkhs.pocketrun.ThemePreference
import io.github.kkkhs.pocketrun.WorkspaceFileItem
import io.github.kkkhs.pocketrun.ui.feature.sheets.ArtifactSheetContent
import io.github.kkkhs.pocketrun.ui.feature.sheets.ArtifactUiState
import io.github.kkkhs.pocketrun.ui.theme.PocketRunTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class WorkspaceFilesScreenUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun emptyFileListShowsGuidanceMessage() {
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                WorkspaceFilesScreenContent(
                    state = WorkspaceFilesUiState(files = emptyList()),
                    notice = null,
                    onBack = {},
                    onOpenFile = {},
                    onAskInChat = {},
                    onAction = {},
                )
            }
        }

        composeRule.onNodeWithText("本机私有笔记与文档 · 0 个文件").assertIsDisplayed()
        composeRule.onNodeWithText("还没有保存的文件").assertIsDisplayed()
    }

    @Test
    fun fileListDisplaysEntriesAndDispatchesOpenCallback() {
        val opened = mutableListOf<String>()
        val files = listOf(
            WorkspaceFileItem(path = "todo.md", bytes = 128L),
            WorkspaceFileItem(path = "meeting.txt", bytes = 2048L),
        )

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                WorkspaceFilesScreenContent(
                    state = WorkspaceFilesUiState(files = files),
                    notice = null,
                    onBack = {},
                    onOpenFile = { opened += it },
                    onAskInChat = {},
                    onAction = {},
                )
            }
        }

        composeRule.onNodeWithText("本机私有笔记与文档 · 2 个文件").assertIsDisplayed()
        composeRule.onNodeWithText("todo.md").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("meeting.txt").assertIsDisplayed()
        assertEquals(listOf("todo.md"), opened)
    }

    @Test
    fun askInChatChipDispatchesPromptReferencingFile() {
        val prompts = mutableListOf<String>()
        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                WorkspaceFilesScreenContent(
                    state = WorkspaceFilesUiState(
                        files = listOf(WorkspaceFileItem(path = "brief.md", bytes = 512L)),
                    ),
                    notice = null,
                    onBack = {},
                    onOpenFile = {},
                    onAskInChat = { prompts += it },
                    onAction = {},
                )
            }
        }

        composeRule.onAllNodesWithText("对话处理")[0].performClick()
        assertEquals(1, prompts.size)
        assertTrue(prompts.single().contains("brief.md"))
    }

    @Test
    fun openingFileLaunchesArtifactEditorAndSavesUpdatedContent() {
        var openedArtifact by mutableStateOf<ArtifactUiState?>(null)
        var savedContent: String? = null

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                WorkspaceFilesScreenContent(
                    state = WorkspaceFilesUiState(
                        files = listOf(WorkspaceFileItem(path = "todo.md", bytes = 128L)),
                    ),
                    notice = null,
                    onBack = {},
                    onOpenFile = { path ->
                        openedArtifact = ArtifactUiState(
                            filePath = path,
                            content = "# 待办列表",
                            bytes = 128,
                            loading = false,
                        )
                    },
                    onAskInChat = {},
                    onAction = {},
                )
                openedArtifact?.let { artifact ->
                    ArtifactSheetContent(
                        state = artifact,
                        onDismiss = { openedArtifact = null },
                        onEditModeChange = { edit -> openedArtifact = artifact.copy(editMode = edit) },
                        onContentChange = { text -> openedArtifact = artifact.copy(content = text) },
                        onCopyCode = {},
                        onCopyAll = {},
                        onShare = {},
                        onSave = {
                            savedContent = artifact.content
                            openedArtifact = null
                        },
                    )
                }
            }
        }

        composeRule.onNodeWithText("todo.md").performClick()
        composeRule.onNodeWithText("编辑内容").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        composeRule.onNodeWithTag("artifact_editor_input").performTextInput("\n- 完成 Phase 5")
        composeRule.onNodeWithText("保存").performSemanticsAction(SemanticsActions.OnClick)
        assertTrue(savedContent.orEmpty().contains("完成 Phase 5"))
    }

    @Test
    fun newNoteDialogCreatesNoteWithTypedNameAndBody() {
        var uiState by mutableStateOf(WorkspaceFilesUiState())

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                WorkspaceFilesScreenContent(
                    state = uiState,
                    notice = null,
                    onBack = {},
                    onOpenFile = {},
                    onAskInChat = {},
                    onAction = { action ->
                        when (action) {
                            WorkspaceFilesAction.OpenNewNoteDialog -> uiState = uiState.copy(showNewNoteDialog = true)
                            WorkspaceFilesAction.DismissNewNoteDialog -> uiState = uiState.copy(showNewNoteDialog = false)
                            is WorkspaceFilesAction.UpdateNewFileName -> uiState = uiState.copy(newFileName = action.value)
                            is WorkspaceFilesAction.UpdateNewFileBody -> uiState = uiState.copy(newFileBody = action.value)
                            WorkspaceFilesAction.SaveNewNote -> {
                                val item = WorkspaceFileItem(
                                    path = uiState.newFileName.ifBlank { "note.md" },
                                    bytes = uiState.newFileBody.length.toLong(),
                                )
                                uiState = uiState.copy(
                                    files = listOf(item) + uiState.files,
                                    showNewNoteDialog = false,
                                )
                            }
                            else -> Unit
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText("新建笔记").performClick()
        composeRule.onNodeWithTag("new_note_name_input").performTextInput("plan.md")
        composeRule.onNodeWithTag("new_note_body_input").performTextInput("测试正文")
        composeRule.onNodeWithText("保存").performClick()

        composeRule.onNodeWithText("plan.md").assertIsDisplayed()
    }

    @Test
    fun deleteFileRequiresConfirmationAndRemovesOnConfirm() {
        val deletedPaths = mutableListOf<String>()
        var uiState by mutableStateOf(
            WorkspaceFilesUiState(
                files = listOf(WorkspaceFileItem(path = "meeting.txt", bytes = 1024L)),
            ),
        )

        composeRule.setContent {
            PocketRunTheme(preference = ThemePreference.LIGHT) {
                WorkspaceFilesScreenContent(
                    state = uiState,
                    notice = null,
                    onBack = {},
                    onOpenFile = {},
                    onAskInChat = {},
                    onAction = { action ->
                        when (action) {
                            is WorkspaceFilesAction.RequestDeleteFile -> uiState = uiState.copy(pendingDeletePath = action.path)
                            WorkspaceFilesAction.CancelDeleteFile -> uiState = uiState.copy(pendingDeletePath = null)
                            WorkspaceFilesAction.ConfirmDeleteFile -> {
                                uiState.pendingDeletePath?.let { target ->
                                    deletedPaths += target
                                    uiState = uiState.copy(
                                        files = uiState.files.filterNot { it.path == target },
                                        pendingDeletePath = null,
                                    )
                                }
                            }
                            else -> Unit
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithContentDescription("删除文件 meeting.txt").performClick()
        composeRule.onNodeWithText("删除这个文件？").assertIsDisplayed()
        composeRule.onNodeWithText("取消").performClick()
        composeRule.onNodeWithText("meeting.txt").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("删除文件 meeting.txt").performClick()
        composeRule.onNodeWithText("确认删除").performClick()
        assertEquals(listOf("meeting.txt"), deletedPaths)
        composeRule.onNodeWithText("meeting.txt").assertDoesNotExist()
    }
}
