package io.github.colonelpanic8.freefall.assistant

import android.content.Intent
import android.service.voice.VoiceInteractionService
import android.util.Log
import io.github.colonelpanic8.freefall.FreefallApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class FreefallVoiceInteractionService : VoiceInteractionService() {
    private val warmup = CoroutineScope(Dispatchers.Default)

    override fun onReady() {
        super.onReady()
        warmup.launch {
            runCatching { (application as FreefallApplication).webRtcFactory.warmUp() }
                .onFailure { Log.w("FreefallAssistant", "WebRTC warmup unavailable") }
        }
    }

    override fun onDestroy() {
        warmup.cancel()
        super.onDestroy()
    }

    override fun onLaunchVoiceAssistFromKeyguard() {
        try {
            startActivity(
                Intent(this, AssistantActivity::class.java)
                    .putExtra(AssistantActivity.EXTRA_FROM_KEYGUARD, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        } catch (error: RuntimeException) {
            Log.w("FreefallAssistant", "Unable to show the lock-screen activity", error)
            showSession(null, 0)
        }
    }
}
