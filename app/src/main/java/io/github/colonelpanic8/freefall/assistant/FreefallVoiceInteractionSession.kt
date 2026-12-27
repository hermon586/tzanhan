package io.github.colonelpanic8.freefall.assistant

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.service.voice.VoiceInteractionSession
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.colonelpanic8.freefall.AssistantLaunchResult
import io.github.colonelpanic8.freefall.FreefallApplication
import io.github.colonelpanic8.freefall.MainActivity
import io.github.colonelpanic8.freefall.SessionUiState
import io.github.colonelpanic8.freefall.data.TtsMode
import io.github.colonelpanic8.freefall.skydive.FreefallTts
import io.github.colonelpanic8.freefall.skydive.SessionPhase
import io.github.colonelpanic8.freefall.ui.FreefallDark
import io.github.colonelpanic8.freefall.ui.hebrewStatusText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class FreefallVoiceInteractionSession(
    context: Context,
) : VoiceInteractionSession(context) {
    private val card = AssistantCard(context, ::hide)
    private val controller get() = (context.applicationContext as FreefallApplication).controller

    override fun onCreateContentView(): View = card.createView()

    override fun onShow(
        args: Bundle?,
        showFlags: Int,
    ) {
        super.onShow(args, showFlags)
        controller.registerAssistantSurface(this, ::hide)
        card.show()
    }

    override fun onHide() {
        controller.unregisterAssistantSurface(this)
        card.dismiss()
        super.onHide()
    }

    override fun onDestroy() {
        controller.unregisterAssistantSurface(this)
        card.destroy()
        super.onDestroy()
    }
}

@SuppressLint("SetTextI18n")
internal class AssistantCard(
    private val context: Context,
    private val hide: () -> Unit,
) {
    private val app get() = context.applicationContext as FreefallApplication
    private val controller get() = app.controller
    private val keyguard get() = context.getSystemService(KeyguardManager::class.java)
    private val power get() = context.getSystemService(PowerManager::class.java)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var collectJob: Job? = null
    private var noticeTts: FreefallTts? = null

    // Keep the same contrast as the floating controls over arbitrary apps and the lock screen.
    private val cardColors = FreefallDark
    private var statusDot: GradientDrawable? = null
    private var titleView: TextView? = null
    private var bodyView: TextView? = null
    private var interruptButton: TextView? = null
    private var muteButton: TextView? = null
    private var endButton: TextView? = null
    private var setupMessage: String? = null
    private var awaitingReady = false

    fun createView(): View {
        val dp = context.resources.displayMetrics.density

        fun px(value: Float): Int = (value * dp).toInt()

        val scroll = ScrollView(context)
        val root =
            object : FrameLayout(context) {
                override fun onMeasure(
                    widthMeasureSpec: Int,
                    heightMeasureSpec: Int,
                ) {
                    // The unfolded Pixel taskbar can intercept touches above the navigation inset.
                    val width = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
                    val expanded = minOf(width, MeasureSpec.getSize(heightMeasureSpec)) >= px(600f)
                    val params = scroll.layoutParams as FrameLayout.LayoutParams
                    params.width = if (expanded) px(504f) else ViewGroup.LayoutParams.MATCH_PARENT
                    params.gravity = if (expanded) Gravity.CENTER else Gravity.BOTTOM
                    super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                }
            }.apply {
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                setBackgroundColor(Color.argb(96, 0, 0, 0))
                setOnClickListener { hide() }
                ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
                    val safe =
                        insets.getInsetsIgnoringVisibility(
                            WindowInsetsCompat.Type.systemBars() or
                                WindowInsetsCompat.Type.displayCutout() or
                                WindowInsetsCompat.Type.tappableElement(),
                        )
                    view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                    insets
                }
            }

        val cardBackground =
            GradientDrawable().apply {
                setColor(cardColors.surfaceContainer.toArgb())
                setStroke(px(0.5f).coerceAtLeast(1), cardColors.onSurface.copy(alpha = 0.16f).toArgb())
                cornerRadius = px(24f).toFloat()
            }

        val card =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                background = cardBackground
                setPadding(px(12f), px(16f), px(12f), px(12f))
                isClickable = true
                layoutParams =
                    FrameLayout
                        .LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.BOTTOM,
                        ).apply {
                            setMargins(px(12f), px(8f), px(12f), px(16f))
                        }
            }

        val title =
            TextView(context).apply {
                text = "צנחן"
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                textAlignment = View.TEXT_ALIGNMENT_TEXT_START
                setTextColor(cardColors.onSurface.toArgb())
                setPadding(px(4f), 0, px(4f), 0)
                compoundDrawablePadding = px(8f)
                statusDot =
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setSize(px(8f), px(8f))
                        setColor(cardColors.outline.toArgb())
                    }
                setCompoundDrawablesRelativeWithIntrinsicBounds(statusDot, null, null, null)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                setTypeface(typeface, Typeface.BOLD)
            }
        val body =
            TextView(context).apply {
                text = "מפעיל את צנחן…"
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                textAlignment = View.TEXT_ALIGNMENT_TEXT_START
                setTextColor(cardColors.onSurfaceVariant.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setLineSpacing(px(4f).toFloat(), 1f)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setPadding(px(4f), px(4f), px(4f), px(16f))
            }

        fun buttonRow() =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isBaselineAligned = false
            }

        fun actionButton(
            label: String,
            fill: Int,
            textColor: Int,
            onClick: () -> Unit,
        ): TextView =
            TextView(context).apply {
                text = label
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(typeface, Typeface.BOLD)
                maxLines = 1
                if (Build.VERSION.SDK_INT >= 26) {
                    setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1, TypedValue.COMPLEX_UNIT_SP)
                }
                gravity = Gravity.CENTER
                minHeight = px(48f)
                setPadding(px(4f), px(8f), px(4f), px(8f))
                val base =
                    GradientDrawable().apply {
                        setColor(fill)
                        cornerRadius = px(14f).toFloat()
                    }
                background = RippleDrawable(ColorStateList.valueOf(cardColors.onSurface.copy(alpha = 0.12f).toArgb()), base, null)
                layoutParams =
                    LinearLayout
                        .LayoutParams(
                            0,
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            1f,
                        ).apply {
                            setMargins(px(4f), 0, px(4f), 0)
                        }
                setOnClickListener { onClick() }
            }

        val interrupt =
            actionButton("עצור", cardColors.primary.toArgb(), cardColors.onPrimary.toArgb()) {
                controller.interruptCurrentOutput()
            }.apply {
                visibility = View.GONE
            }
        val mute =
            actionButton("השתק", cardColors.secondaryContainer.toArgb(), cardColors.onSecondaryContainer.toArgb()) {
                controller.toggleMute()
            }
        val end =
            actionButton("סיום", cardColors.errorContainer.toArgb(), cardColors.onErrorContainer.toArgb()) {
                controller.endSession()
                hide()
            }
        val close =
            actionButton("הסתר", cardColors.surfaceContainerLow.toArgb(), cardColors.onSurfaceVariant.toArgb()) {
                hide()
            }

        card.addView(title)
        card.addView(body)
        card.addView(
            buttonRow().apply {
                addView(interrupt)
                addView(mute)
                addView(close)
                addView(end)
            },
        )
        scroll.addView(card)
        root.addView(
            scroll,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM),
        )

        titleView = title
        bodyView = body
        interruptButton = interrupt
        muteButton = mute
        endButton = end
        if (collectJob != null || setupMessage != null) renderSession(controller.sessionState.value)
        return root
    }

    fun show(
        fromKeyguard: Boolean = false,
        headset: HeadsetRequest? = null,
    ) {
        dismiss()
        setupMessage = null
        val locked = fromKeyguard || keyguard?.isKeyguardLocked == true || keyguard?.isDeviceLocked == true || power?.isInteractive == false
        when (val result = controller.startFromAssistant(locked, headset)) {
            is AssistantLaunchResult.Started -> {
                if (!locked && !result.virtualDisplay) {
                    hide()
                    return
                }
                awaitingReady = result.assistantMode
                observe()
            }

            AssistantLaunchResult.AlreadyActive -> {
                val state = controller.sessionState.value
                if (!state.assistantMode) {
                    if (!locked) openMainApp()
                    hide()
                    return
                }
                if (controller.settings.current.assistantRetriggerInterrupt && state.canInterrupt) {
                    controller.interruptCurrentOutput()
                }
                observe()
            }

            is AssistantLaunchResult.NeedsSetup -> {
                if (!locked) {
                    controller.showSetupError(result.reason)
                    openMainApp()
                    hide()
                    return
                }
                setupMessage = hebrewStatusText(result.reason)
                renderSetupNotice(hebrewStatusText(result.reason))
                if (controller.settings.current.ttsMode != TtsMode.OFF) {
                    noticeTts?.close()
                    noticeTts = FreefallTts(context).also { it.speak(hebrewStatusText(result.reason)) }
                }
            }
        }
    }

    fun dismiss() {
        awaitingReady = false
        collectJob?.cancel()
        collectJob = null
        noticeTts?.close()
        noticeTts = null
    }

    fun destroy() {
        dismiss()
        scope.cancel()
    }

    fun observe() {
        collectJob?.cancel()
        collectJob =
            scope.launch {
                controller.sessionState.collect { state ->
                    renderSession(state)
                }
            }
    }

    private fun renderSession(state: SessionUiState) {
        val message = setupMessage
        if (message != null) {
            renderSetupNotice(message)
            return
        }
        // Dismiss the translucent FLAG_SECURE assistant surface once a live session switches to the unlocked main display.
        if (state.active && !state.virtualDisplay && keyguard?.isKeyguardLocked != true && power?.isInteractive != false) {
            hide()
            return
        }
        if (state.active && state.assistantMode && state.phase == SessionPhase.CONNECTING && !state.earlyListening) awaitingReady = true
        if (awaitingReady && state.active && (state.earlyListening || state.phase == SessionPhase.LISTENING) && !state.micMuted &&
            state.micIssue == null
        ) {
            awaitingReady = false
            titleView?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
        val suffix =
            when {
                state.assistantMode -> " · עוזר קולי"
                state.virtualDisplay -> " · מסך ברקע"
                else -> ""
            }
        statusDot?.setColor(
            when {
                state.earlyListening -> cardColors.primary
                !state.active || state.phase == SessionPhase.CONNECTING -> cardColors.outline
                state.streamIssue != null || state.micIssue != null || state.micMuted -> cardColors.tertiary
                else -> cardColors.primary
            }.toArgb(),
        )
        titleView?.text =
            when {
                !state.active -> "צנחן נעצר"
                state.earlyListening -> "מקשיב · מתחבר ל־Skydive"
                state.phase == SessionPhase.CONNECTING -> "מתחבר$suffix"
                state.speaking -> "מדבר$suffix"
                state.phase == SessionPhase.ACTING -> "פועל$suffix"
                state.streamIssue != null -> "בעיה בשיתוף המסך"
                state.micIssue != null -> "מיקרופון לא זמין"
                state.phase == SessionPhase.THINKING -> "חושב$suffix"
                state.micMuted -> "מיקרופון מושתק$suffix"
                else -> "מקשיב$suffix"
            }
        bodyView?.text =
            when {
                !state.active -> {
                    val raw = state.errorBanner ?: state.latestReply ?: state.lastResult?.summary ?: "הסשן הסתיים."
                    hebrewStatusText(raw)
                }

                state.streamIssue != null -> {
                    hebrewStatusText(state.streamIssue)
                }

                state.micIssue != null -> {
                    hebrewStatusText(state.micIssue)
                }

                state.phase == SessionPhase.CONNECTING -> {
                    hebrewStatusText(state.statusLine)
                }

                !state.latestReply.isNullOrBlank() -> {
                    state.latestReply
                }

                state.statusLine.isNotBlank() -> {
                    hebrewStatusText(state.statusLine)
                }

                else -> {
                    "דבר אל צנחן…"
                }
            }
        interruptButton?.visibility = if (state.canInterrupt) View.VISIBLE else View.GONE
        muteButton?.visibility = if (state.active) View.VISIBLE else View.GONE
        muteButton?.text = if (state.micMuted) "הפעל" else "השתק"
        muteButton?.contentDescription = if (state.micMuted) "בטל השתקת מיקרופון" else "השתק מיקרופון"
        endButton?.visibility = if (state.active) View.VISIBLE else View.GONE
    }

    private fun renderSetupNotice(reason: String) {
        statusDot?.setColor(cardColors.tertiary.toArgb())
        titleView?.text = "צנחן"
        bodyView?.text = reason
        interruptButton?.visibility = View.GONE
        muteButton?.visibility = View.GONE
        endButton?.visibility = View.GONE
    }

    private fun openMainApp() {
        try {
            val intent =
                Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
            context.startActivity(intent)
        } catch (error: RuntimeException) {
            Log.w("FreefallAssistant", "Could not open Freefall", error)
        }
    }
}
