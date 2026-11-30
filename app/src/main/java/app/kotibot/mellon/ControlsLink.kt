package app.kotibot.mellon

import android.net.LocalServerSocket
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The `@mellon-ctl` socket the PC connects to. One per process, so a recreated
 * Activity attaches to the running server instead of failing to bind the name again.
 */
internal object ControlsLink {
    /** Called on the UI thread. */
    interface Listener {
        fun onConnected()
        fun onDisconnected()
        fun onMessage(message: PcMessage)
    }

    private const val TAG = "mellon"
    private val ui = Handler(Looper.getMainLooper())
    private val writer = Executors.newSingleThreadExecutor() // one thread keeps commands in order
    private val serving = AtomicBoolean()

    @Volatile private var out: OutputStream? = null

    var listener: Listener? = null // UI thread only

    /** Drops the command if the PC is not connected. */
    fun send(command: String) {
        writer.execute {
            try {
                out?.run {
                    write("$command\n".toByteArray(Charsets.US_ASCII))
                    flush()
                }
            } catch (e: IOException) {
                Log.d(TAG, "send failed; the reader will notice the disconnect", e)
            }
        }
    }

    /** Blocks while serving. Returns at once if another thread is already serving. */
    fun serve() {
        if (!serving.compareAndSet(false, true)) return
        try {
            LocalServerSocket("mellon-ctl").use { server ->
                while (true) {
                    // Outside the inner try: if accept() fails, stop instead of spinning.
                    val client = server.accept()
                    try {
                        client.use {
                            if (!isAdbPeer(it)) return@use
                            out = it.outputStream
                            ui.post { listener?.onConnected() }
                            it.inputStream.bufferedReader().forEachLine(::dispatch)
                        }
                    } catch (e: IOException) {
                        Log.d(TAG, "PC went away; waiting for the next connection", e)
                    } finally {
                        out = null
                        ui.post { listener?.onDisconnected() }
                    }
                }
            }
        } catch (e: IOException) {
            Log.e(TAG, "controls server stopped", e)
        } finally {
            serving.set(false)
        }
    }

    private fun dispatch(line: String) {
        val message = parsePcLine(line)
        if (message != null) ui.post { listener?.onMessage(message) }
        else if (line != "OK") Log.w(TAG, "unrecognised line from the PC: $line")
    }
}
