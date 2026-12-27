package io.github.colonelpanic8.freefall.skydive

import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack.MediaType
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RTCStatsReport
import org.webrtc.RtpParameters
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoFrame
import java.io.Closeable
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class SkydiveMediaStats(
    val sentFrames: Long?,
    val sentAudioPackets: Long?,
    val hasAudioSignal: Boolean?,
    val framesEncoded: Long? = null,
    val keyFramesEncoded: Long? = null,
    val bytesSent: Long? = null,
    val pliCount: Long? = null,
    val firCount: Long? = null,
) {
    fun problem(
        listening: Boolean,
        localSignal: Boolean,
    ): String? =
        when {
            sentFrames == 0L -> "No video sent"
            listening && sentAudioPackets == 0L -> "No audio sent"
            listening && !localSignal && hasAudioSignal == false -> "No microphone signal"
            else -> null
        }

    companion object {
        fun from(report: RTCStatsReport): SkydiveMediaStats {
            val items = report.statsMap.values

            fun count(
                kind: String,
                key: String,
            ) = items
                .filter { it.type == "outbound-rtp" && it.members["kind"] == kind }
                .mapNotNull { (it.members[key] as? Number)?.toLong() }
                .takeIf { it.isNotEmpty() }
                ?.sum()
            val energy =
                items.firstNotNullOfOrNull {
                    if (it.type == "media-source" && it.members["kind"] == "audio") it.members["totalAudioEnergy"] as? Number else null
                }
            return SkydiveMediaStats(
                sentFrames = count("video", "framesSent"),
                sentAudioPackets = count("audio", "packetsSent"),
                hasAudioSignal = energy?.let { it.toDouble() > 0 },
                framesEncoded = count("video", "framesEncoded"),
                keyFramesEncoded = count("video", "keyFramesEncoded"),
                bytesSent = count("video", "bytesSent"),
                pliCount = count("video", "pliCount"),
                firCount = count("video", "firCount"),
            )
        }
    }
}

internal class IceGathering {
    private val firstCandidate = CompletableDeferred<Unit>()
    private val completedWithCandidates = CompletableDeferred<Boolean>()

    fun candidate() {
        firstCandidate.complete(Unit)
    }

    fun complete() {
        completedWithCandidates.complete(firstCandidate.isCompleted)
    }

    fun fail(error: Throwable) {
        completedWithCandidates.completeExceptionally(error)
        firstCandidate.completeExceptionally(error)
    }

    suspend fun await(): Boolean =
        withTimeoutOrNull(3_000L) {
            // Android can report COMPLETE before delivering the initial interfaces and never repeat it.
            if (!completedWithCandidates.await()) {
                firstCandidate.await()
                // Allow the remaining addresses to join the single, non-trickled offer.
                delay(150L)
            }
        } != null
}

/**
 * One Skydive WebRTC connection. With [holdRecording], native recording stays off until the data
 * channel is open and `session.created` arrived, so audio queued during startup is not consumed early.
 */
internal class SkydivePeer(
    private val factory: PeerConnectionFactory,
    private val holdRecording: Boolean = false,
) : Closeable {
    private val gathering = IceGathering()
    private val opened = CompletableDeferred<Unit>()
    private val created = CompletableDeferred<Unit>()
    private val closed = AtomicBoolean()
    private val handler = Handler(Looper.getMainLooper())
    private val disconnectTimeout = Runnable { if (!closed.get()) disconnected() }
    val events = Channel<String>(Channel.UNLIMITED)

    @Volatile var connected = false
        private set

    @Volatile var mediaStats: SkydiveMediaStats? = null
        private set

    @Volatile var mediaStatsGeneration: Long = 0L
        private set

    @Volatile private var sessionCreated = false

    private var recording = true

    /** True once the channel is open and Skydive confirmed the session. */
    val ready get() = connected && sessionCreated && !closed.get()

    fun sampleMedia() {
        if (connected && !closed.get()) {
            connection.getStats { report ->
                mediaStats = SkydiveMediaStats.from(report)
                mediaStatsGeneration++
            }
        }
    }

    private fun disconnected(error: SkydiveFailure = SkydiveDisconnected()) {
        handler.removeCallbacks(disconnectTimeout)
        connected = false
        gathering.fail(error)
        opened.completeExceptionally(error)
        created.completeExceptionally(error)
        events.close(error)
    }

    private val observer =
        object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit

            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                Log.i(TAG, "ICE state=$state")
                when (state) {
                    PeerConnection.IceConnectionState.FAILED, PeerConnection.IceConnectionState.CLOSED -> {
                        disconnected()
                    }

                    PeerConnection.IceConnectionState.DISCONNECTED -> {
                        startDisconnectTimer()
                    }

                    PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> {
                        handler.removeCallbacks(
                            disconnectTimeout,
                        )
                    }

                    else -> {
                        return
                    }
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit

            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
                if (state == PeerConnection.IceGatheringState.COMPLETE) gathering.complete()
            }

            override fun onIceCandidate(candidate: IceCandidate) {
                gathering.candidate()
            }

            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit

            override fun onAddStream(stream: MediaStream) = Unit

            override fun onRemoveStream(stream: MediaStream) = Unit

            override fun onDataChannel(channel: DataChannel) = Unit

            override fun onRenegotiationNeeded() = Unit

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                Log.i(TAG, "PeerConnection state=$newState")
                when (newState) {
                    PeerConnection.PeerConnectionState.FAILED, PeerConnection.PeerConnectionState.CLOSED -> disconnected()
                    PeerConnection.PeerConnectionState.DISCONNECTED -> startDisconnectTimer()
                    PeerConnection.PeerConnectionState.CONNECTED -> handler.removeCallbacks(disconnectTimeout)
                    else -> Unit
                }
            }
        }

    private fun startDisconnectTimer() {
        if (!closed.get()) {
            handler.removeCallbacks(disconnectTimeout)
            handler.postDelayed(disconnectTimeout, DISCONNECT_GRACE_MS)
        }
    }

    private val connection =
        factory.createPeerConnection(PeerConnection.RTCConfiguration(emptyList()), observer)
            ?: throw SkydiveFailure("Android could not create the Skydive WebRTC connection.")
    private val source = factory.createVideoSource(true)
    private val track = factory.createVideoTrack("freefall-screen", source)
    private val audioSource = factory.createAudioSource(MediaConstraints())
    private val audio = factory.createAudioTrack("freefall-audio", audioSource)
    private var channel: DataChannel? = null

    suspend fun connect(
        signaler: SkydiveSignaler,
        goal: String,
        display: SkydiveDisplay,
        supportsPinch: Boolean,
        budget: StartupBudget,
    ) {
        connection.setAudioPlayout(false)
        if (holdRecording) {
            recording = false
            connection.setAudioRecording(false)
        }
        listen(false)
        connection.addTransceiver(audio)
        val video =
            connection.addTransceiver(
                track,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY),
            )
        val codecs =
            factory.getRtpSenderCapabilities(MediaType.MEDIA_TYPE_VIDEO).codecs.filter {
                it.name.equals("rtx", true) || (it.name.equals("H264", true) && it.parameters["packetization-mode"] == "1")
            }
        if (codecs.none { it.name.equals("H264", true) } || video.setCodecPreferences(codecs).isError) {
            throw SkydiveFailure("Freefall needs an H.264 screen encoder. WebRTC found none on this phone.")
        }
        val videoParams = video.sender.parameters
        videoParams.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
        videoParams.encodings?.forEach { encoding -> encoding.maxFramerate = MAX_VIDEO_FRAMERATE }
        video.sender.parameters = videoParams
        val dc =
            connection.createDataChannel(
                "",
                DataChannel.Init().apply {
                    negotiated = true
                    ordered = true
                    id = 0
                },
            )
        channel = dc
        dc.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) = Unit

                override fun onStateChange() {
                    if (closed.get()) return
                    when (dc.state()) {
                        DataChannel.State.OPEN -> {
                            connected = true
                            opened.complete(Unit)
                        }

                        DataChannel.State.CLOSING, DataChannel.State.CLOSED -> {
                            disconnected()
                        }

                        else -> {
                            return
                        }
                    }
                }

                override fun onMessage(buffer: DataChannel.Buffer) {
                    val bytes = ByteArray(buffer.data.remaining())
                    buffer.data.get(bytes)
                    val message = bytes.toString(Charsets.UTF_8)
                    if (!created.isCompleted) {
                        val event = runCatching { Json.parseToJsonElement(message) as? JsonObject }.getOrNull()
                        when ((event?.get("type") as? JsonPrimitive)?.content) {
                            "session.created" -> {
                                sessionCreated = true
                                created.complete(Unit)
                            }

                            "error" -> {
                                disconnected(SkydiveFailure("Skydive rejected the session during startup."))
                            }

                            "session.closed" -> {
                                disconnected(SkydiveFailure("Skydive closed the session during startup."))
                            }
                        }
                    }
                    events.trySend(message)
                }
            },
        )
        val sdp =
            budget.run("Preparing WebRTC", 5_000L) {
                val offer = createDescription { connection.createOffer(it, MediaConstraints()) }
                applyDescription { connection.setLocalDescription(it, offer) }
                val complete = gathering.await()
                if (opened.isCancelled) throw SkydiveDisconnected()
                val description = connection.localDescription?.description ?: throw SkydiveFailure("WebRTC did not produce a screen offer.")
                val count = description.lineSequence().count { it.startsWith("a=candidate:") }
                Log.i(TAG, "ICE gathering complete=$complete candidates=$count")
                if (count == 0) throw OfferNotSent()
                description
            }
        val answer =
            budget.run("Connecting to Skydive", 12_000L) {
                signaler.answer(sdp, goal, display, supportsPinch)
            }
        budget.run("Opening the secure connection", 9_000L) {
            applyDescription { connection.setRemoteDescription(it, SessionDescription(SessionDescription.Type.ANSWER, answer)) }
            opened.await()
            created.await()
        }
        Log.i(TAG, "WebRTC data channel opened and session.created received")
        source.capturerObserver.onCapturerStarted(true)
    }

    fun listen(enabled: Boolean) {
        synchronized(audio) {
            if (closed.get()) return
            if (!holdRecording) {
                audio.setEnabled(enabled && ready)
                return
            }
            if (enabled && ready) {
                // Enable recording before the track so either unmute path initializes the recorder.
                if (!recording) connection.setAudioRecording(true)
                recording = true
                audio.setEnabled(true)
            } else {
                audio.setEnabled(false)
                if (recording) connection.setAudioRecording(false)
                recording = false
            }
        }
    }

    fun frame(frame: VideoFrame) {
        source.capturerObserver.onFrameCaptured(frame)
    }

    fun send(text: String): Boolean = channel?.send(DataChannel.Buffer(ByteBuffer.wrap(text.toByteArray()), false)) == true

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        handler.removeCallbacks(disconnectTimeout)
        connected = false
        channel?.run {
            unregisterObserver()
            close()
            dispose()
        }
        events.close()
        source.capturerObserver.onCapturerStopped()
        // Serialize final muting and disposal of the audio track.
        synchronized(audio) {
            connection.close()
            connection.dispose()
            track.dispose()
            source.dispose()
            audio.dispose()
            audioSource.dispose()
        }
    }

    private companion object {
        const val TAG = "FreefallPeer"
        const val DISCONNECT_GRACE_MS = 8_000L
        const val MAX_VIDEO_FRAMERATE = 10
    }
}

private suspend fun createDescription(start: (SdpObserver) -> Unit): SessionDescription =
    suspendCancellableCoroutine { continuation ->
        start(
            object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription) {
                    continuation.resume(description)
                }

                override fun onSetSuccess() = Unit

                override fun onCreateFailure(error: String?) {
                    continuation.resumeWithException(IllegalStateException(error ?: "Offer creation failed."))
                }

                override fun onSetFailure(error: String?) = Unit
            },
        )
    }

private suspend fun applyDescription(start: (SdpObserver) -> Unit) {
    suspendCancellableCoroutine { continuation ->
        start(
            object : SdpObserver {
                override fun onCreateSuccess(description: SessionDescription) = Unit

                override fun onSetSuccess() {
                    continuation.resume(Unit)
                }

                override fun onCreateFailure(error: String?) = Unit

                override fun onSetFailure(error: String?) {
                    continuation.resumeWithException(IllegalStateException(error ?: "Session description was rejected."))
                }
            },
        )
    }
}
