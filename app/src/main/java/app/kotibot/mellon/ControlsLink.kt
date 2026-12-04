package app.kotibot.mellon

import android.content.Context
import android.net.LocalSocket
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.BufferedReader
import java.io.IOException
import java.io.OutputStream
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executors

private const val HANDSHAKE_LIMIT_MS = 10_000L
private const val MAX_HELLO = 512

/**
 * The `@mellon-ctl` socket the PC connects to. One per process, so a recreated
 * Activity attaches to the running server instead of failing to bind the name again.
 *
 * Both ends prove who they are before any command flows:
 * PC `AUTH <nonce>`, phone `A <signature> <its nonce>` ([LinkKey]), PC `P <signature>`
 * over both nonces, checked against the PC key the owner trusted on this screen.
 * Enrolling: PC `KEY <its public key>`, phone `K <its public key>`.
 *
 * Handshakes run in parallel, so a stalled one cannot keep the real PC out.
 */
internal object ControlsLink : PhoneSocket.Handler {
    /** Called on the UI thread. */
    interface Listener {
        fun onConnected()
        fun onDisconnected()
        fun onMessage(message: PcMessage)

        /** Show both codes; call [trust] only if the owner accepts this PC. */
        fun onTrustRequested(phoneCode: String, pcCode: String, trust: () -> Unit)
    }

    private const val TAG = "mellon"
    private val ui = Handler(Looper.getMainLooper())
    private val writer = Executors.newSingleThreadExecutor() // one thread keeps commands in order
    private val socket = PhoneSocket("mellon-ctl", maxClients = 4)
    private val session = Any() // guards current and out

    private var current: LocalSocket? = null
    @Volatile private var out: OutputStream? = null

    var listener: Listener? = null // UI thread only

    /**
     * True once a PC has proved itself and is still connected. For a [Listener] that attaches
     * after the fact (e.g. the Activity was recreated while the PC stayed connected): no
     * [Listener.onConnected] is replayed, so check this once instead of assuming disconnected.
     */
    val connected: Boolean
        get() = synchronized(session) { current != null }

    /** Starts the server if it is not running. */
    fun start(context: Context) {
        TrustedPc.init(context)
        socket.attach(this)
    }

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

    override fun answer(client: LocalSocket) {
        val input = client.inputStream.bufferedReader()
        // The read timeout is per read; this also stops a peer that trickles bytes.
        val deadline = Runnable { hangUp(client) }
        ui.postDelayed(deadline, HANDSHAKE_LIMIT_MS)
        val trusted = try {
            handshake(input, client.outputStream)
        } finally {
            ui.removeCallbacks(deadline)
        }
        if (trusted) {
            client.soTimeout = 0 // commands arrive whenever the PC has news
            relay(client, input)
        }
    }

    /** True once the peer has proved it is the trusted PC. */
    private fun handshake(input: BufferedReader, output: OutputStream): Boolean {
        when (val hello = readBoundedLine(input, MAX_HELLO)?.let(::parseHello)) {
            is Hello.Auth -> {
                val pinned = TrustedPc.der()
                if (pinned == null) {
                    Log.w(TAG, "no trusted PC yet; run mellon-ctl.py enroll")
                    output.line("NO")
                    return false
                }
                val nonce = ByteArray(32).also { SecureRandom().nextBytes(it) }
                val signature = LinkKey.sign(linkMessage(hello.nonce))
                output.line("A ${encode(signature)} ${nonce.toHexString()}")
                val proof = readBoundedLine(input, MAX_HELLO)?.let { tagged("P", it) }
                if (proof != null && signedByPc(pinned, pcMessage(hello.nonce, nonce), proof)) {
                    return true
                }
                Log.w(TAG, "refused: the PC did not prove it is the trusted one")
                output.line("NO")
            }
            is Hello.Enroll -> {
                val phoneKey = LinkKey.publicKey()
                output.line("K ${encode(phoneKey)}")
                val pcKey = hello.pcKey
                ui.post {
                    listener?.onTrustRequested(shortCode(phoneKey), shortCode(pcKey)) {
                        TrustedPc.pin(pcKey)
                    }
                }
            }
            null -> Log.w(TAG, "the PC did not authenticate; is mellon-ctl.py up to date?")
        }
        return false
    }

    private fun encode(data: ByteArray): String = Base64.getEncoder().encodeToString(data)

    private fun OutputStream.line(text: String) {
        write("$text\n".toByteArray(Charsets.US_ASCII))
        flush()
    }

    /** Ends a connection from another thread; closing alone may not wake a blocked read. */
    private fun hangUp(client: LocalSocket) {
        try {
            client.shutdownInput()
            client.shutdownOutput()
        } catch (e: IOException) {
            Log.d(TAG, "connection already closed", e)
        }
    }

    private fun relay(client: LocalSocket, input: BufferedReader) {
        synchronized(session) {
            current?.let(::hangUp) // the newest proven connection wins over a stale one
            current = client
            out = client.outputStream
        }
        try {
            ui.post { listener?.onConnected() }
            input.forEachLine(::dispatch)
        } finally {
            synchronized(session) {
                if (current === client) {
                    current = null
                    out = null
                    ui.post { listener?.onDisconnected() }
                }
            }
        }
    }

    private fun dispatch(line: String) {
        val message = parsePcLine(line)
        if (message != null) ui.post { listener?.onMessage(message) }
        else if (line != "OK") Log.w(TAG, "unrecognised line from the PC: $line")
    }
}
