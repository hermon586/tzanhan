package io.github.colonelpanic8.freefall.control

import android.annotation.SuppressLint
import android.content.ClipData
import android.os.IBinder
import android.util.Log
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/** Updates the system clipboard as `com.android.shell` inside the Shizuku helper for Unicode paste input. */
@SuppressLint("PrivateApi", "DiscouragedPrivateApi", "BlockedPrivateApi")
internal object ShellClipboard {
    private const val TAG = "FreefallClipboard"
    private const val SHELL_PACKAGE = "com.android.shell"
    private const val DEFAULT_DEVICE_ID = 0

    private class ClipboardHandle(
        val binder: IBinder,
        val service: Any,
        val setPrimaryClip: Method,
    )

    private val getServiceMethod: Method? by lazy {
        runCatching { Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java) }.getOrNull()
    }
    private val asInterfaceMethod: Method? by lazy {
        runCatching { Class.forName("android.content.IClipboard\$Stub").getMethod("asInterface", IBinder::class.java) }.getOrNull()
    }
    private val getCurrentUserMethod: Method? by lazy {
        runCatching { Class.forName("android.app.ActivityManager").getMethod("getCurrentUser") }.getOrNull()
    }

    @Volatile private var cached: ClipboardHandle? = null

    private fun resolveHandle(
        clip: ClipData,
        userId: Int,
    ): ClipboardHandle? {
        cached?.takeIf { it.binder.isBinderAlive }?.let { return it }
        synchronized(this) {
            cached?.takeIf { it.binder.isBinderAlive }?.let { return it }
            val binder = getServiceMethod?.invoke(null, "clipboard") as? IBinder ?: return null
            val service = asInterfaceMethod?.invoke(null, binder) ?: return null
            val method =
                service.javaClass.methods.firstOrNull { candidate ->
                    candidate.name == "setPrimaryClip" && buildArgs(candidate.parameterTypes, clip, userId) != null
                } ?: return null
            return ClipboardHandle(binder, service, method).also { cached = it }
        }
    }

    fun setText(text: String): Boolean =
        runCatching {
            val clip = ClipData.newPlainText("freefall", text)
            val userId = currentUserId()
            val handle = resolveHandle(clip, userId) ?: return false
            val args = buildArgs(handle.setPrimaryClip.parameterTypes, clip, userId) ?: return false
            try {
                handle.setPrimaryClip.invoke(handle.service, *args)
            } catch (error: InvocationTargetException) {
                cached = null
                throw error.targetException
            }
            true
        }.onFailure {
            Log.w(TAG, "Could not update clipboard for Unicode input", it)
        }.getOrDefault(false)

    internal fun buildArgs(
        parameterTypes: Array<Class<*>>,
        clip: Any,
        userId: Int,
    ): Array<Any?>? {
        if (parameterTypes.size < 2 || parameterTypes[0] != ClipData::class.java || parameterTypes[1] != String::class.java) {
            return null
        }
        return when (parameterTypes.size) {
            2 -> {
                arrayOf(clip, SHELL_PACKAGE)
            }

            3 -> {
                if (parameterTypes[2] == Int::class.javaPrimitiveType) arrayOf(clip, SHELL_PACKAGE, userId) else null
            }

            4 -> {
                if (parameterTypes[2] == String::class.java && parameterTypes[3] == Int::class.javaPrimitiveType) {
                    arrayOf(clip, SHELL_PACKAGE, null, userId)
                } else {
                    null
                }
            }

            5 -> {
                if (
                    parameterTypes[2] == String::class.java &&
                    parameterTypes[3] == Int::class.javaPrimitiveType &&
                    parameterTypes[4] == Int::class.javaPrimitiveType
                ) {
                    arrayOf(clip, SHELL_PACKAGE, null, userId, DEFAULT_DEVICE_ID)
                } else {
                    null
                }
            }

            else -> {
                null
            }
        }
    }

    private fun currentUserId(): Int =
        runCatching {
            getCurrentUserMethod?.invoke(null) as? Int ?: 0
        }.getOrDefault(0)
}
