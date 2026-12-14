package io.github.kkkhs.pocketrun

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import io.github.kkkhs.pocketrun.ui.PocketRunApp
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
        val runtime = (application as MainApplication).runtime
        setContent {
            PocketRunApp(
                runtime = runtime,
                activity = this,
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
        isInForeground = true
        val runtime = (application as MainApplication).runtime
        lifecycleScope.launch {
            runCatching { runtime.agent.refreshReadiness() }
        }
    }

    override fun onPause() {
        isInForeground = false
        super.onPause()
    }

    companion object {
        const val EXTRA_OPEN_PHONE_TWIN = "open_phone_twin"
        const val EXTRA_OPEN_TASKS = "open_tasks"
        const val EXTRA_OPEN_CONVERSATION_ID = "open_conversation_id"
        const val ACTION_OPEN_PHONE_TWIN = "io.github.kkkhs.pocketrun.OPEN_PHONE_TWIN"
        const val ACTION_OPEN_TASKS = "io.github.kkkhs.pocketrun.OPEN_TASKS"

        @Volatile
        var isInForeground: Boolean = false
            private set
    }
}
