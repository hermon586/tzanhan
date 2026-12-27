package io.github.colonelpanic8.freefall

import android.app.Application
import android.os.Build
import io.github.colonelpanic8.freefall.auth.ChatGptAccountStore
import io.github.colonelpanic8.freefall.control.ShizukuControlHost
import io.github.colonelpanic8.freefall.data.FreefallMemoryStore
import io.github.colonelpanic8.freefall.data.FreefallSettings
import io.github.colonelpanic8.freefall.service.FreefallService
import io.github.colonelpanic8.freefall.service.FreefallServiceHost
import io.github.colonelpanic8.freefall.service.NotificationSnapshot
import io.github.colonelpanic8.freefall.skydive.ScreenWebRtcFactory
import kotlinx.coroutines.flow.MutableStateFlow

class FreefallApplication :
    Application(),
    FreefallServiceHost {
    /** Null while Freefall's MainActivity is visible; epoch ms once user leaves Freefall. */
    val backgroundSince = MutableStateFlow<Long?>(0L)

    private val backgroundLock = Any()
    private var mainActivityStarted = false
    private var dictatingInMain = false

    fun onMainActivityStarted() {
        synchronized(backgroundLock) {
            mainActivityStarted = true
            dictatingInMain = false
            backgroundSince.value = null
        }
    }

    fun onMainActivityDictationStarted() {
        synchronized(backgroundLock) {
            dictatingInMain = true
        }
    }

    fun onMainActivityDictationEnded() {
        synchronized(backgroundLock) {
            dictatingInMain = false
            if (!mainActivityStarted && backgroundSince.value == null) {
                backgroundSince.value = System.currentTimeMillis()
            }
        }
    }

    fun onMainActivityStopped() {
        synchronized(backgroundLock) {
            mainActivityStarted = false
            if (!dictatingInMain) {
                backgroundSince.value = System.currentTimeMillis()
            }
        }
    }

    fun onMainActivityDestroyed(changingConfigurations: Boolean) {
        synchronized(backgroundLock) {
            mainActivityStarted = false
            dictatingInMain = false
            if (!changingConfigurations && backgroundSince.value == null) {
                backgroundSince.value = System.currentTimeMillis()
            }
        }
    }

    fun recoverBackgroundIfNotStarted() {
        synchronized(backgroundLock) {
            if (!mainActivityStarted && !dictatingInMain && backgroundSince.value == null) {
                backgroundSince.value = System.currentTimeMillis()
            }
        }
    }

    val settings by lazy { FreefallSettings(this) }
    val memoryStore by lazy { FreefallMemoryStore(this) }
    val accountStore by lazy { ChatGptAccountStore(this) }
    val webRtcFactory by lazy { ScreenWebRtcFactory(this) }

    val shizukuHost: ShizukuControlHost? by lazy {
        if (Build.VERSION.SDK_INT >= 30) {
            ShizukuControlHost(this)
        } else {
            null
        }
    }

    val controller: FreefallController by lazy {
        FreefallController(
            app = this,
            settings = settings,
            memoryStore = memoryStore,
            accountStore = accountStore,
            shizukuHost = shizukuHost,
            webRtcFactory = webRtcFactory,
            backgroundSince = backgroundSince,
            recoverBackgroundIfNotStarted = ::recoverBackgroundIfNotStarted,
        )
    }

    override fun onCreate() {
        super.onCreate()
        FreefallService.ensureChannel(this)
    }

    override fun isSessionActive(): Boolean = controller.isSessionActive()

    override fun wantsMicrophone(): Boolean = controller.wantsMicrophone()

    override fun wantsWakeLock(): Boolean = controller.wantsWakeLock()

    override fun notificationSnapshot(): NotificationSnapshot = controller.notificationSnapshot()

    override fun onEndFromNotification() = controller.endSession()

    override fun onToggleMuteFromNotification() = controller.toggleMute()

    override fun onInterruptFromNotification() = controller.interruptCurrentOutput()

    override fun onServiceStoppedUnexpectedly(reason: String) = controller.interruptSession(reason)
}
