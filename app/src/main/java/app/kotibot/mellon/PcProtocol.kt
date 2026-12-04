package app.kotibot.mellon

import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** The first line of a `@mellon-ctl` connection, before any command is accepted. */
internal sealed interface Hello {
    /** `AUTH <64 hex digits>`: a PC asks the app to sign this fresh nonce. */
    class Auth(val nonce: ByteArray) : Hello

    /** `KEY <base64>`: a PC is enrolling; it sends its public key and wants the phone's. */
    class Enroll(val pcKey: ByteArray) : Hello
}

private val AUTH_LINE = Regex("AUTH ([0-9a-f]{64})")

internal fun parseHello(line: String): Hello? {
    AUTH_LINE.matchEntire(line)?.let { return Hello.Auth(it.groupValues[1].hexToByteArray()) }
    return tagged("KEY", line)?.takeIf(::isPublicKey)?.let { Hello.Enroll(it) }
}

/** The bytes of a `<tag> <base64>` line, or null. */
internal fun tagged(tag: String, line: String): ByteArray? {
    if (!line.startsWith("$tag ")) return null
    return try {
        Base64.getDecoder().decode(line.substring(tag.length + 1)).takeIf { it.isNotEmpty() }
    } catch (e: IllegalArgumentException) {
        null
    }
}

/** What the phone's link key signs. The label keeps the signature from meaning anything else. */
internal fun linkMessage(nonce: ByteArray): ByteArray =
    "mellon-ctl-v1\u0000".encodeToByteArray() + nonce

/** What the PC's key signs: both fresh nonces, so an old proof cannot be replayed. */
internal fun pcMessage(pcNonce: ByteArray, phoneNonce: ByteArray): ByteArray =
    "mellon-ctl-pc-v1\u0000".encodeToByteArray() + pcNonce + phoneNonce

/**
 * What the PC's key signs before a wallet-unlock request: only the PC the owner already
 * trusted (via `ControlsLink` enrollment) can make `@mellon-wallet` show a fingerprint prompt.
 * Length-prefixed so two different (blob, replyKey) pairs can never sign the same bytes.
 */
internal fun walletMessage(blob: ByteArray, replyKey: ByteArray): ByteArray =
    "mellon-wallet-v1\u0000".encodeToByteArray() +
        bigEndian(blob.size, 2) + blob + bigEndian(replyKey.size, 2) + replyKey

private fun publicKeyFrom(der: ByteArray) =
    KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(der))

private fun isPublicKey(der: ByteArray): Boolean = try {
    publicKeyFrom(der)
    true
} catch (e: GeneralSecurityException) {
    false
}

/** True if [signature] over [message] was made with the pinned PC key [der]. */
internal fun signedByPc(der: ByteArray, message: ByteArray, signature: ByteArray): Boolean = try {
    Signature.getInstance("SHA256withECDSA").run {
        initVerify(publicKeyFrom(der))
        update(message)
        verify(signature)
    }
} catch (e: GeneralSecurityException) {
    false
}

/** One line of at most [max] characters, or null on end of stream or a longer line. */
internal fun readBoundedLine(input: java.io.Reader, max: Int): String? {
    val line = StringBuilder()
    while (true) {
        val c = input.read()
        if (c < 0) return null
        if (c == '\n'.code) return line.toString()
        if (line.length >= max) return null
        line.append(c.toChar())
    }
}

/** One line from the PC's mellon-ctl daemon. */
internal sealed interface PcMessage {
    data class Track(
        val status: String = "",
        val title: String = "",
        val artist: String = "",
        val canNext: Boolean = false,
    ) : PcMessage {
        val isPlaying get() = status == "playing"
        val isIdle get() = !isPlaying && status != "paused"
    }

    data class Levels(
        val volume: Int,
        val volumeMuted: Boolean,
        val mic: Int,
        val micMuted: Boolean,
    ) : PcMessage

    /** Raw STATS JSON, handed to [SystemGaugesView]. */
    data class Stats(val json: String) : PcMessage

    data object Failed : PcMessage
}

/** Formats: `M\tstatus\ttitle\tartist[\tcan_next]`, `G\tjson`, `S vol muted mic muted`, `ERR`. */
internal fun parsePcLine(line: String): PcMessage? = when {
    line.startsWith("M\t") -> {
        val f = line.split('\t')
        if (f.size < 4) null
        else PcMessage.Track(f[1], f[2], f[3], canNext = f.getOrNull(4) != "0")
    }
    line.startsWith("G\t") -> PcMessage.Stats(line.substring(2))
    line.startsWith("S ") -> parseLevels(line.split(' '))
    line == "ERR" -> PcMessage.Failed
    else -> null // "OK" and anything unknown
}

private fun parseLevels(f: List<String>): PcMessage.Levels? {
    if (f.size != 5) return null
    val volume = f[1].toIntOrNull() ?: return null
    val mic = f[3].toIntOrNull() ?: return null
    return PcMessage.Levels(volume, f[2] == "1", mic, f[4] == "1")
}

/**
 * What to poll for. Track info is only on page 1; the gauges show on both pages, but
 * only in portrait.
 */
internal fun pollCommands(visible: Boolean, page: Int, landscape: Boolean): List<String> =
    buildList {
        if (!visible) return@buildList
        if (page == 0) add("NOW")
        if (!landscape) add("STATS")
    }

/** Limits how often a dragged dial sends; the final value always goes through. */
internal class Throttle(private val intervalMs: Long) {
    private var last: Long? = null

    fun allow(nowMs: Long, final: Boolean): Boolean {
        val previous = last
        if (!final && previous != null && nowMs - previous < intervalMs) return false
        last = if (final) null else nowMs
        return true
    }
}
