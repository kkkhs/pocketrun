package io.github.kkkhs.pocketrun

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import io.github.kkkhs.pocketrun.di.PocketRunViewModelFactory
import io.github.kkkhs.pocketrun.ui.navigation.PocketRunApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val openPhoneTwinTrigger = MutableStateFlow(0)
    private val openTasksTrigger = MutableStateFlow(0)
    private val openConversationRequest = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleLaunchIntent(intent)
        val container = (application as MainApplication).container
        val viewModelFactory = PocketRunViewModelFactory(container)
        setContent {
            PocketRunApp(
                container = container,
                activity = this,
                viewModelFactory = viewModelFactory,
                openPhoneTwinTrigger = openPhoneTwinTrigger,
                openTasksTrigger = openTasksTrigger,
                openConversationRequest = openConversationRequest,
                onConversationRequestConsumed = { openConversationRequest.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(EXTRA_OPEN_PHONE_TWIN, false) ||
            intent.action == ACTION_OPEN_PHONE_TWIN
        ) {
            openPhoneTwinTrigger.value = openPhoneTwinTrigger.value + 1
        }
        if (intent.getBooleanExtra(EXTRA_OPEN_TASKS, false) ||
            intent.action == ACTION_OPEN_TASKS
        ) {
            openTasksTrigger.value = openTasksTrigger.value + 1
        }
        val convId = intent.getStringExtra(EXTRA_OPEN_CONVERSATION_ID)?.trim().orEmpty()
        if (convId.isNotEmpty()) {
            openConversationRequest.value = convId
        }
    }

    override fun onResume() {
        super.onResume()
        val container = (application as MainApplication).container
        lifecycleScope.launch {
            runCatching { container.readinessRepository.refresh() }
        }
    }

    companion object {
        const val EXTRA_OPEN_PHONE_TWIN = "open_phone_twin"
        const val EXTRA_OPEN_TASKS = "open_tasks"
        const val EXTRA_OPEN_CONVERSATION_ID = "open_conversation_id"
        const val ACTION_OPEN_PHONE_TWIN = "io.github.kkkhs.pocketrun.OPEN_PHONE_TWIN"
        const val ACTION_OPEN_TASKS = "io.github.kkkhs.pocketrun.OPEN_TASKS"
    }
}
