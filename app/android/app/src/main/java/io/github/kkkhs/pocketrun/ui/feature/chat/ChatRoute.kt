package io.github.kkkhs.pocketrun.ui.feature.chat

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.kkkhs.pocketrun.VoiceInputSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun ChatRoute(
    viewModelFactory: ViewModelProvider.Factory,
    activity: Activity?,
    prefillPrompt: String?,
    onPrefillConsumed: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenWireless: () -> Unit,
    onOpenLiveScreen: () -> Unit,
    onOpenVirtualDisplay: (Int) -> Unit,
    onOpenArtifact: (String) -> Unit,
    onOpenMemory: () -> Unit,
    onOpenModelSwitcher: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onLaunchQuickPopup: () -> Unit,
) {
    val viewModel: ChatViewModel = viewModel(factory = viewModelFactory)
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val listState = rememberLazyListState()

    var autoFollowBottom by remember(state.activeConversation?.id) { mutableStateOf(true) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var voiceListening by remember { mutableStateOf(false) }
    var voicePartial by remember { mutableStateOf("") }
    var voiceBaseDraft by remember { mutableStateOf("") }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    var toastNonce by remember { mutableIntStateOf(0) }

    fun dismissKeyboard() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            viewModel.onAction(ChatAction.ImportImageUri(uri.toString(), fromCamera = false))
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (captured && uri != null) {
            viewModel.onAction(ChatAction.ImportImageUri(uri.toString(), fromCamera = true))
        }
    }

    val voiceSession = remember(context) {
        VoiceInputSession(
            context = context,
            onListeningChanged = { listening ->
                voiceListening = listening
                if (!listening) voicePartial = ""
            },
            onPartialText = { partial ->
                voicePartial = partial
                viewModel.onAction(ChatAction.ApplyVoiceTranscript(voiceBaseDraft, partial))
            },
            onFinalText = { finalText ->
                voicePartial = ""
                viewModel.onAction(ChatAction.ApplyVoiceTranscript(voiceBaseDraft, finalText))
            },
            onError = { err ->
                voicePartial = ""
                viewModel.onAction(ChatAction.ShowToast(err))
            },
        )
    }
    DisposableEffect(voiceSession) {
        onDispose { voiceSession.destroy() }
    }

    val speechIntentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val text = res.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
            ?.trim()
            .orEmpty()
        if (text.isNotEmpty()) {
            viewModel.onAction(ChatAction.ApplyVoiceTranscript(voiceBaseDraft, text))
        }
    }

    val audioPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            voiceSession.start()
        } else {
            viewModel.onAction(ChatAction.ShowToast("需要麦克风权限才能使用语音输入"))
        }
    }

    fun toggleVoiceInput() {
        if (voiceListening) {
            voiceSession.stop()
            return
        }
        dismissKeyboard()
        voiceBaseDraft = state.draft
        voicePartial = ""
        when {
            VoiceInputSession.isDirectRecognitionAvailable(context) -> {
                val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    voiceSession.start()
                } else {
                    audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            VoiceInputSession.hasRecognizerActivity(context) -> {
                runCatching {
                    speechIntentLauncher.launch(VoiceInputSession.buildRecognizerIntent(partial = false))
                }.onFailure {
                    viewModel.onAction(ChatAction.ShowToast("当前设备无法打开系统语音识别"))
                }
            }
            else -> {
                viewModel.onAction(ChatAction.ShowToast("当前设备未启用语音服务，可用键盘语音输入"))
            }
        }
    }

    fun dispatchAction(action: ChatAction) {
        val stopsVoice = action is ChatAction.SendPrompt ||
            action is ChatAction.ContinueAfterBudget ||
            action is ChatAction.AcceptClipboardSuggestion ||
            action is ChatAction.RegenerateFromMessage ||
            action is ChatAction.RetryLastUserMessage
        if (stopsVoice && voiceListening) {
            voiceSession.stop()
        }
        viewModel.onAction(action)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onAction(ChatAction.RefreshClipboardSuggestion(delayMs = 260L))
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        viewModel.onAction(ChatAction.RefreshClipboardSuggestion(delayMs = 320L))
    }

    LaunchedEffect(prefillPrompt) {
        if (!prefillPrompt.isNullOrBlank()) {
            viewModel.onAction(ChatAction.ConsumePrefill(prefillPrompt))
            onPrefillConsumed()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ChatUiEffect.ShowToast -> {
                    toastMessage = effect.message
                    toastNonce++
                }
                ChatUiEffect.LaunchGalleryPicker -> {
                    runCatching {
                        galleryPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    }.onFailure {
                        viewModel.onAction(ChatAction.ReportSendError("无法打开系统相册：${it.message}"))
                    }
                }
                is ChatUiEffect.LaunchCameraCapture -> {
                    val uri = Uri.parse(effect.uriString)
                    pendingCameraUri = uri
                    runCatching {
                        cameraLauncher.launch(uri)
                    }.onFailure {
                        pendingCameraUri = null
                        viewModel.onAction(ChatAction.ReportSendError("无法调用系统相机：${it.message}"))
                    }
                }
                ChatUiEffect.ScrollToBottom -> {
                    autoFollowBottom = true
                }
                ChatUiEffect.CloseDrawer -> {
                    if (drawerState.isOpen) drawerState.close()
                }
                ChatUiEffect.DismissKeyboard -> dismissKeyboard()
            }
        }
    }

    LaunchedEffect(toastNonce) {
        if (toastMessage != null) {
            delay(1800)
            toastMessage = null
        }
    }

    LaunchedEffect(state.chatRuntime.pendingApproval?.requestNonce) {
        if (state.chatRuntime.pendingApproval != null) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    ChatScaffold(
        state = state,
        drawerState = drawerState,
        listState = listState,
        autoFollowBottom = autoFollowBottom,
        voiceListening = voiceListening,
        voicePartial = voicePartial,
        toastMessage = toastMessage,
        activity = activity,
        onAutoFollowChanged = { autoFollowBottom = it },
        onDismissKeyboard = ::dismissKeyboard,
        onOpenDrawer = {
            dismissKeyboard()
            scope.launch { drawerState.open() }
        },
        onCloseDrawer = { scope.launch { drawerState.close() } },
        onJumpToBottom = {
            dismissKeyboard()
            autoFollowBottom = true
            scope.launch { runCatching { listState.scrollChatToBottom(smooth = true) } }
        },
        onApproveWithHaptics = { nonce ->
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            dispatchAction(ChatAction.DecideApproval(nonce, approve = true))
        },
        onToggleVoice = ::toggleVoiceInput,
        onStopVoice = { voiceSession.stop() },
        onOpenTasks = onOpenTasks,
        onOpenSettings = onOpenSettings,
        onOpenFiles = onOpenFiles,
        onOpenWireless = onOpenWireless,
        onOpenLiveScreen = onOpenLiveScreen,
        onOpenVirtualDisplay = onOpenVirtualDisplay,
        onOpenArtifact = onOpenArtifact,
        onOpenMemory = onOpenMemory,
        onOpenModelSwitcher = onOpenModelSwitcher,
        onOpenDiagnostics = onOpenDiagnostics,
        onLaunchQuickPopup = onLaunchQuickPopup,
        onAction = ::dispatchAction,
    )
}
