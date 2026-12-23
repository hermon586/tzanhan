package io.github.colonelpanic8.freefall.skydive

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.MediaRecorder
import org.webrtc.PeerConnectionFactory
import org.webrtc.ScreenEncoderFactory
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.locks.LockSupport

internal const val LISTENING_AUDIO_SOURCE = MediaRecorder.AudioSource.VOICE_RECOGNITION

/** Lazily owns native WebRTC PeerConnectionFactories for screen-only and listening sessions. */
class ScreenWebRtcFactory(
    context: Context,
) {
    private val appContext = context.applicationContext

    private val initialized by lazy {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions
                .builder(appContext)
                .createInitializationOptions(),
        )
    }

    internal val screenFactory: PeerConnectionFactory by lazy {
        initialized
        var nextBuffer = 0L
        val silence =
            JavaAudioDeviceModule
                .builder(appContext)
                .setSampleRate(48_000)
                .setAudioSource(LISTENING_AUDIO_SOURCE)
                .setUseHardwareAcousticEchoCanceler(false)
                .setUseHardwareNoiseSuppressor(false)
                .setEnableVolumeLogger(false)
                .setAudioBufferCallback { _, _, _, _, _, _ ->
                    val now = System.nanoTime()
                    nextBuffer = maxOf(now, nextBuffer + 10_000_000L)
                    LockSupport.parkNanos(nextBuffer - now)
                    nextBuffer
                }.createAudioDeviceModule()
        silence.setAudioRecordEnabled(false)
        silence.setMicrophoneMute(true)
        silence.setSpeakerMute(true)
        try {
            PeerConnectionFactory
                .builder()
                .setAudioDeviceModule(silence)
                .setVideoEncoderFactory(ScreenEncoderFactory())
                .createPeerConnectionFactory()
        } finally {
            silence.release()
        }
    }

    /** Loads the native WebRTC library ahead of a likely session without touching the microphone. */
    internal fun warmUp() {
        initialized
    }

    /**
     * Builds the session-owned microphone ADM. With [early], frames pass through it before
     * native delivery, and [ListeningAudio.startEarly] can start the recorder ahead of WebRTC.
     */
    internal fun createListeningAudio(
        screenLevel: MicrophoneLevel,
        preferredInput: AudioDeviceInfo?,
        early: EarlyAudio? = null,
    ): ListeningAudio {
        initialized
        val observe: (ByteBuffer, Int) -> Unit = screenLevel::observePcm16
        val ignore: (ByteBuffer, Int) -> Unit = { _, _ -> }
        val microphone =
            JavaAudioDeviceModule
                .builder(appContext)
                .setInputSampleRate(48_000)
                .setAudioSource(LISTENING_AUDIO_SOURCE)
                .setEnableVolumeLogger(false)
                .setAudioBufferCallback { buffer, format, channels, rate, bytes, timestamp ->
                    val pcm = format == AudioFormat.ENCODING_PCM_16BIT
                    when {
                        early == null -> if (pcm) observe(buffer, bytes)
                        pcm -> early.process(buffer, bytes, channels == 1 && rate == EarlyAudio.SAMPLE_RATE, observe)
                        else -> early.process(buffer, bytes, false, ignore)
                    }
                    timestamp
                }.setUseHardwareAcousticEchoCanceler(false)
                .setUseHardwareNoiseSuppressor(true)
                .setAudioRecordErrorCallback(
                    object : JavaAudioDeviceModule.AudioRecordErrorCallback {
                        override fun onWebRtcAudioRecordInitError(message: String?) {
                            screenLevel.failed = true
                        }

                        override fun onWebRtcAudioRecordStartError(
                            code: JavaAudioDeviceModule.AudioRecordStartErrorCode?,
                            message: String?,
                        ) {
                            screenLevel.failed = true
                        }

                        override fun onWebRtcAudioRecordError(message: String?) {
                            screenLevel.failed = true
                        }
                    },
                ).setAudioRecordStateCallback(
                    object : JavaAudioDeviceModule.AudioRecordStateCallback {
                        override fun onWebRtcAudioRecordStart() {
                            screenLevel.reset()
                            screenLevel.failed = false
                        }

                        override fun onWebRtcAudioRecordStop() = screenLevel.reset()
                    },
                ).createAudioDeviceModule()
        microphone.setSpeakerMute(true)
        preferredInput?.let(microphone::setPreferredInputDevice)
        return ListeningAudio(microphone, early)
    }

    /**
     * One session's listening [PeerConnectionFactory] and its ADM. Early recorder start and stop
     * run in order on one thread; [close] stops the recorder before the factory is disposed.
     */
    internal class ListeningAudio(
        private val microphone: JavaAudioDeviceModule,
        private val early: EarlyAudio?,
    ) {
        private val lock = Any()
        private var built: PeerConnectionFactory? = null

        @Volatile private var released = false
        private var nativeReferenceReleased = false
        private var clientStarted = false
        private val control by lazy {
            Executors.newSingleThreadExecutor { task -> Thread(task, "FreefallEarlyMic").apply { isDaemon = true } }
        }

        /** Builds the native factory once and drops the ADM's own native reference. */
        val factory: PeerConnectionFactory
            get() =
                synchronized(lock) {
                    built?.let { return it }
                    check(!released) { "The listening factory was already disposed." }
                    try {
                        PeerConnectionFactory
                            .builder()
                            .setAudioDeviceModule(microphone)
                            .setVideoEncoderFactory(ScreenEncoderFactory())
                            .createPeerConnectionFactory()
                            .also { built = it }
                    } finally {
                        releaseNativeReference()
                    }
                }

        private fun releaseNativeReference() {
            if (nativeReferenceReleased) return
            nativeReferenceReleased = true
            microphone.release()
        }

        /**
         * Starts the recorder for [early] ahead of WebRTC. Blocks; call off the main thread.
         * Returns false when the queue was discarded first or Android refused the recorder.
         */
        fun startEarly(): Boolean {
            val queue = early ?: return false
            return control
                .submit<Boolean> {
                    if (released || clientStarted || !queue.holding) return@submit false
                    clientStarted = true
                    val running = microphone.requestStartRecording()
                    // requestStartRecording leaves its client claim set even when the start fails.
                    if (!running) stopClient()
                    // Recorder effects are created before native setup, so request platform NS here.
                    if (running) microphone.setNoiseSuppressorEnabled(true)
                    running && queue.holding
                }.get()
        }

        /** Releases the early recorder claim without blocking the caller. */
        fun stopEarly() {
            if (early == null) return
            runCatching { control.execute(::stopClient) }
        }

        private fun stopClient() {
            if (!clientStarted) return
            clientStarted = false
            microphone.requestStopRecording()
        }

        /** Stops early capture, then disposes the factory. Blocks; call off the main thread. */
        fun close() {
            if (early != null) {
                runCatching { control.submit(::stopClient).get() }
                control.shutdown()
            }
            synchronized(lock) {
                if (released) return
                released = true
                built?.dispose()
                built = null
                releaseNativeReference()
            }
        }
    }
}
