package app.resonance.discord

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import com.discord.socialsdk.rpc.IDiscordRpcCallback
import com.discord.socialsdk.rpc.IDiscordRpcConnection
import com.discord.socialsdk.rpc.IDiscordRpcService
import org.json.JSONObject

/**
 * Small client for the local RPC binder service exposed by Discord's Android Social SDK.
 *
 * The connection needs no Discord account token: Discord supplies the signed-in profile, and
 * the application ID only identifies which rich-presence application is being rendered.
 * The binder contract is documented in docs/DISCORD_RPC.md.
 */
internal class DiscordIpcClient(
    context: Context,
    private val listener: Listener
) {
    internal interface Listener {
        fun onReady()
        fun onUnavailable(reason: String)
        fun onClosed(code: Int, reason: String?)
    }

    private val context: Context = context.applicationContext ?: context
    private val handler = Handler(Looper.getMainLooper())

    private var rpcConnection: IDiscordRpcConnection? = null
    private var applicationId: Long = 0L
    private var bound = false
    private var ready = false
    private var closed = false
    private var pendingFrame: String? = null

    private val readyTimeout = Runnable {
        if (closed || ready) return@Runnable
        Log.w(TAG, "Discord RPC did not become ready")
        listener.onUnavailable("Discord did not respond")
        disconnect()
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (closed) {
                unbindQuietly()
                return
            }

            val service = IDiscordRpcService.Stub.asInterface(binder)
            if (service == null) {
                fail("Discord RPC service was unavailable")
                return
            }

            val appId = applicationId
            if (appId <= 0L) {
                fail("Missing Discord application ID")
                return
            }

            try {
                val connection = service.connect(appId, RPC_VERSION, callback)
                if (connection == null) {
                    fail("Discord rejected the RPC connection")
                    return
                }
                rpcConnection = connection
                scheduleReadyTimeout()
            } catch (e: RemoteException) {
                Log.w(TAG, "Unable to connect to Discord RPC", e)
                fail("Could not connect to Discord")
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            handler.post {
                if (closed) return@post
                listener.onClosed(CLOSE_ABNORMAL, "Discord RPC service disconnected")
                disconnect()
            }
        }

        override fun onBindingDied(name: ComponentName?) {
            handler.post {
                if (closed) return@post
                listener.onClosed(CLOSE_ABNORMAL, "Discord RPC binding died")
                disconnect()
            }
        }
    }

    private val callback = object : IDiscordRpcCallback.Stub() {
        override fun onFrame(frame: String?) {
            if (frame.isNullOrBlank()) return
            handler.post {
                if (closed) return@post
                val payload = runCatching { JSONObject(frame) }.getOrNull() ?: return@post
                when {
                    payload.optString("evt") == "READY" -> markReady()
                    payload.optString("evt") == "ERROR" -> {
                        Log.w(TAG, "Discord rejected the RPC activity: ${payload.optJSONObject("data")}")
                    }
                }
            }
        }

        override fun onClose(code: Int, reason: String?) {
            handler.post {
                if (closed) return@post
                Log.w(TAG, "Discord RPC closed ($code): ${reason.orEmpty()}")
                listener.onClosed(code, reason)
                disconnect()
            }
        }
    }

    fun isReady(): Boolean = ready && !closed

    fun connect(appId: Long) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { connect(appId) }
            return
        }
        if (appId <= 0L) {
            listener.onUnavailable("Missing Discord application ID")
            return
        }
        if (bound && applicationId == appId) return
        if (bound) disconnect()

        val intent = resolveServiceIntent(context)
        if (intent == null) {
            listener.onUnavailable("Discord app not found")
            return
        }

        applicationId = appId
        closed = false
        ready = false

        val didBind = runCatching {
            context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        }.getOrElse { error ->
            Log.w(TAG, "Unable to bind Discord RPC", error)
            false
        }
        if (!didBind) {
            applicationId = 0L
            listener.onUnavailable("Discord RPC service unavailable")
            return
        }
        bound = true
        scheduleReadyTimeout()
    }

    /**
     * Queues [frame] as the latest activity frame. The most recent frame wins while the
     * connection is still handshaking, and null sends a clear frame if one was supplied.
     */
    fun setActivity(frame: String?) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { setActivity(frame) }
            return
        }
        pendingFrame = frame
        if (ready) sendPendingFrame()
    }

    fun disconnect() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { disconnect() }
            return
        }
        if (closed && !bound) return
        closed = true
        ready = false
        applicationId = 0L
        pendingFrame = null
        handler.removeCallbacks(readyTimeout)

        val connection = rpcConnection
        rpcConnection = null
        if (connection != null) {
            runCatching { connection.disconnect() }
                .onFailure { Log.w(TAG, "Unable to close Discord RPC connection", it) }
        }
        unbindQuietly()
    }

    private fun markReady() {
        if (closed || ready) return
        ready = true
        handler.removeCallbacks(readyTimeout)
        listener.onReady()
        sendPendingFrame()
    }

    private fun sendPendingFrame() {
        val frame = pendingFrame ?: return
        val connection = rpcConnection ?: return
        try {
            connection.sendFrame(frame)
        } catch (e: RemoteException) {
            Log.w(TAG, "Unable to send Discord RPC frame", e)
            listener.onClosed(CLOSE_ABNORMAL, "Discord RPC send failed")
            disconnect()
        }
    }

    private fun scheduleReadyTimeout() {
        handler.removeCallbacks(readyTimeout)
        handler.postDelayed(readyTimeout, READY_TIMEOUT_MS)
    }

    private fun fail(reason: String) {
        listener.onUnavailable(reason)
        disconnect()
    }

    private fun unbindQuietly() {
        if (!bound) return
        bound = false
        runCatching { context.unbindService(serviceConnection) }
            .onFailure { Log.w(TAG, "Unable to unbind Discord RPC", it) }
    }

    companion object {
        private const val TAG = "DiscordRpc"
        private const val RPC_VERSION = "1"
        private const val READY_TIMEOUT_MS = 15_000L
        private const val CLOSE_ABNORMAL = 1006
        private const val RPC_SERVICE_ACTION = "com.discord.socialsdk.rpc.IDiscordRpcService"

        // Official Discord plus the common Android client mods that expose the same service.
        private val DISCORD_PACKAGES = listOf(
            "com.discord",
            "app.revenge",
            "cocobo1.pupu.app"
        )

        fun isDiscordInstalled(context: Context): Boolean = resolveServiceIntent(context) != null

        private fun resolveServiceIntent(context: Context): Intent? {
            for (packageName in DISCORD_PACKAGES) {
                val intent = Intent(RPC_SERVICE_ACTION).setPackage(packageName)
                if (context.packageManager.resolveService(intent, 0) != null) return intent
            }
            return null
        }
    }
}
