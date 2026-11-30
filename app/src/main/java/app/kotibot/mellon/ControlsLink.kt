package app.kotibot.mellon

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.BufferedReader
import java.io.IOException
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val HELLO_TIMEOUT_MS = 10_000

/**
 * The `@mellon-ctl` socket the PC connects to. One per process, so a recreated
 * Activity attaches to the running server instead of failing to bind the name again.
 *
 * The PC speaks first. Commands flow only after the app has answered `AUTH` with a
 * [LinkKey] signature (`A <base64>`); `KEY` returns the public key (`K <base64>`).
 */
internal object ControlsLink {
    /** Called on the UI thread. */
    interface Listener {
        fun onConnected()
        fun onDisconnected()
        fun onMessage(message: PcMessage)
        fun onKeyRequested(code: String)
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
                            if (isAdbPeer(it)) session(it)
                        }
                    } catch (e: IOException) {
                        Log.d(TAG, "PC went away; waiting for the next connection", e)
                    } catch (e: GeneralSecurityException) {
                        Log.e(TAG, "link key unavailable", e)
                    }
                }
            }
        } catch (e: IOException) {
            Log.e(TAG, "controls server stopped", e)
        } finally {
            serving.set(false)
        }
    }

    private fun session(client: LocalSocket) {
        val input = client.inputStream.bufferedReader()
        client.soTimeout = HELLO_TIMEOUT_MS
        when (val hello = input.readLine()?.let(::parseHello)) {
            is Hello.Auth -> {
                client.outputStream.reply("A", LinkKey.sign(linkMessage(hello.nonce)))
                client.soTimeout = 0 // commands arrive whenever the PC has news
                relay(input, client.outputStream)
            }
            Hello.KeyRequest -> {
                val key = LinkKey.publicKey()
                client.outputStream.reply("K", key)
                ui.post { listener?.onKeyRequested(shortCode(key)) }
            }
            null -> Log.w(TAG, "the PC did not authenticate; is mellon-ctl.py up to date?")
        }
    }

    private fun OutputStream.reply(tag: String, data: ByteArray) {
        write("$tag ${Base64.getEncoder().encodeToString(data)}\n".toByteArray(Charsets.US_ASCII))
        flush()
    }

    private fun relay(input: BufferedReader, output: OutputStream) {
        try {
            out = output
            ui.post { listener?.onConnected() }
            input.forEachLine(::dispatch)
        } finally {
            out = null
            ui.post { listener?.onDisconnected() }
        }
    }

    private fun dispatch(line: String) {
        val message = parsePcLine(line)
        if (message != null) ui.post { listener?.onMessage(message) }
        else if (line != "OK") Log.w(TAG, "unrecognised line from the PC: $line")
    }
}
