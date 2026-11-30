package app.kotibot.mellon

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import android.util.Log
import java.io.IOException
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

private const val TAG = "mellon"
private const val READ_TIMEOUT_MS = 5_000

/** adb forwards arrive from adbd (shell, or root after `adb root`). Other apps are refused. */
internal fun isAdbPeer(client: LocalSocket): Boolean {
    val uid = client.peerCredentials.uid
    if (uid == Process.SHELL_UID || uid == Process.ROOT_UID) return true
    Log.w(TAG, "rejected uid $uid")
    return false
}

/**
 * A request/reply socket for the PC. The listening socket lives as long as the process,
 * so a recreated Activity attaches to it instead of failing to bind the name again.
 * Each connection gets its own thread and a read timeout, so an idle one cannot
 * stall the others; at most [maxClients] are open at once.
 */
internal class PhoneSocket(private val name: String, maxClients: Int) {
    fun interface Handler {
        fun answer(client: LocalSocket)
    }

    private val serving = AtomicBoolean()
    private val slots = Semaphore(maxClients)

    @Volatile private var handler: Handler? = null

    /** Routes new connections to [newHandler], starting the server if it is not running. */
    fun attach(newHandler: Handler) {
        handler = newHandler
        if (serving.compareAndSet(false, true)) thread(name = name) { serve() }
    }

    /** Drops [oldHandler] unless a newer one has already replaced it. */
    fun detach(oldHandler: Handler) {
        if (handler === oldHandler) handler = null
    }

    private fun serve() {
        try {
            LocalServerSocket(name).use { server ->
                // If accept() fails, stop instead of spinning.
                while (true) dispatch(server.accept())
            }
        } catch (e: IOException) {
            Log.e(TAG, "$name server stopped", e)
        } finally {
            serving.set(false)
        }
    }

    private fun dispatch(client: LocalSocket) {
        if (!slots.tryAcquire()) {
            Log.w(TAG, "$name busy; dropped a connection")
            client.close()
            return
        }
        thread(name = "$name-client") {
            try {
                client.use {
                    if (isAdbPeer(it)) {
                        it.soTimeout = READ_TIMEOUT_MS
                        handler?.answer(it)
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "$name: connection failed; still serving", e)
            } finally {
                slots.release()
            }
        }
    }
}
