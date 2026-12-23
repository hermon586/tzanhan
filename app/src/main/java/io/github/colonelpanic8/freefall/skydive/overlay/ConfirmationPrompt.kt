package io.github.colonelpanic8.freefall.skydive.overlay

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.github.colonelpanic8.freefall.skydive.ActionConfirmation
import kotlinx.coroutines.CompletableDeferred
import android.app.AlertDialog as OverlayDialog

/** One object per question. A delayed click can only resolve its original request. */
internal class ConfirmationPrompt(
    val request: ActionConfirmation,
) {
    val answer = CompletableDeferred<Boolean>()
    private val message = listOfNotNull(request.title, request.detail).joinToString("\n\n")

    fun showOverlay(context: Context): OverlayDialog? {
        if (Build.VERSION.SDK_INT < 26 || !overlayPermissionGranted(context) || !unlocked(context)) return null
        return runCatching {
            val dialog =
                OverlayDialog
                    .Builder(context)
                    .setTitle("צנחן · נדרש אישור")
                    .setMessage(message)
                    .setPositiveButton("אישור") { _, _ -> answer.complete(unlocked(context)) }
                    .setNegativeButton("ביטול") { _, _ -> answer.complete(false) }
                    .setOnCancelListener { answer.complete(false) }
                    .create()
            val window = checkNotNull(dialog.window)
            window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
            dialog.setCanceledOnTouchOutside(false)
            dialog.show()
            dialog.getButton(OverlayDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true
            dialog
        }.getOrNull()
    }

    @Composable
    fun InApp(onApprove: () -> Unit) {
        AlertDialog(
            onDismissRequest = { answer.complete(false) },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false),
            title = { Text("נדרש אישור") },
            text = { Text(message, Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = { if (answer.complete(true)) onApprove() }) { Text("אישור") }
            },
            dismissButton = {
                TextButton(onClick = { answer.complete(false) }) { Text("ביטול") }
            },
        )
    }

    fun unlocked(context: Context): Boolean =
        context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false &&
            context.getSystemService(PowerManager::class.java)?.isInteractive == true
}
