package app.kotibot.mellon

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class PcProtocolTest {
    @Test
    fun hello() {
        val auth = parseHello("AUTH " + "0f".repeat(32))
        assertArrayEquals(ByteArray(32) { 0x0f }, (auth as Hello.Auth).nonce)
        assertArrayEquals(pcKey, (parseHello("KEY " + b64(pcKey)) as Hello.Enroll).pcKey)
        assertNull(parseHello("KEY")) // the old one-way enrollment
        assertNull(parseHello("KEY " + b64(byteArrayOf(1, 2, 3)))) // not a public key
        assertNull(parseHello("KEY not-base64!"))
        assertNull(parseHello("AUTH " + "0f".repeat(31)))
        assertNull(parseHello("AUTH " + "zz".repeat(32)))
        assertNull(parseHello("SHUTDOWN"))
    }

    // Signed by Python `cryptography`, as mellon-ctl.py does, over nonces of 1s and 2s.
    private val pcKey = decode(
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEfwU6Zkxm8xdd7mNNrXz6xedRBT9iVjXakzwvOqU5MN/RRA4+oOhKn6oB2xrXkHgxxPMUtvPOa/S3RvupRmatdQ==",
    )
    private val pcProof = decode(
        "MEYCIQCbvwmDPMqEmXEsIIESDviJfHLIjCakqVtg8NH2oKl5ZgIhAN52wHHQ7wfgSWEfiwRqgsBAcM0mW4TDC8Sb67g78qMn",
    )
    private val pcNonce = ByteArray(32) { 1 }
    private val phoneNonce = ByteArray(32) { 2 }

    private fun decode(text: String) = Base64.getDecoder().decode(text)

    private fun b64(data: ByteArray) = Base64.getEncoder().encodeToString(data)

    @Test
    fun acceptsTheTrustedPcsProof() {
        assertTrue(signedByPc(pcKey, pcMessage(pcNonce, phoneNonce), pcProof))
    }

    @Test
    fun refusesReplayedForgedOrMalformedProofs() {
        val newNonce = ByteArray(32) { 3 }
        assertFalse(signedByPc(pcKey, pcMessage(pcNonce, newNonce), pcProof)) // replay
        assertFalse(signedByPc(pcKey, linkMessage(pcNonce), pcProof))
        assertFalse(signedByPc(pcKey, pcMessage(pcNonce, phoneNonce), byteArrayOf(0x30, 1, 0)))
        assertFalse(signedByPc(byteArrayOf(1), pcMessage(pcNonce, phoneNonce), pcProof))
        val otherKey = KeyPairGenerator.getInstance("EC").run {
            initialize(ECGenParameterSpec("secp256r1"))
            generateKeyPair().public.encoded
        }
        assertFalse(signedByPc(otherKey, pcMessage(pcNonce, phoneNonce), pcProof))
    }

    @Test
    fun taggedLinesAndBoundedReads() {
        assertArrayEquals(byteArrayOf(7), tagged("P", "P " + b64(byteArrayOf(7))))
        assertNull(tagged("P", "A " + b64(byteArrayOf(7))))
        assertNull(tagged("P", "P "))
        assertNull(tagged("P", "NO"))
        val input = "ab\nabcd\n".reader()
        assertEquals("ab", readBoundedLine(input, 3))
        assertNull(readBoundedLine(input, 3)) // too long
        assertNull(readBoundedLine("no newline".reader(), 64))
    }

    @Test
    fun linkMessageIsLabelled() {
        assertArrayEquals(
            "mellon-ctl-v1".encodeToByteArray() + byteArrayOf(0, 7),
            linkMessage(byteArrayOf(7)),
        )
    }

    @Test
    fun walletMessageAcceptsOnlyTheTrustedPcAndRejectsSplicing() {
        val pc = KeyPairGenerator.getInstance("EC").run {
            initialize(ECGenParameterSpec("secp256r1"))
            generateKeyPair()
        }
        val blob = byteArrayOf(1, 2, 3)
        val replyKey = byteArrayOf(4, 5)
        val sig = java.security.Signature.getInstance("SHA256withECDSA").run {
            initSign(pc.private)
            update(walletMessage(blob, replyKey))
            sign()
        }
        assertTrue(signedByPc(pc.public.encoded, walletMessage(blob, replyKey), sig))
        assertFalse(signedByPc(pcKey, walletMessage(blob, replyKey), sig)) // not the trusted PC
        // Moving the boundary between blob and replyKey must not produce the same signed bytes.
        assertFalse(
            walletMessage(byteArrayOf(1, 2), byteArrayOf(3, 4, 5))
                .contentEquals(walletMessage(blob, replyKey)),
        )
    }

    @Test
    fun track() {
        assertEquals(
            PcMessage.Track("playing", "Song", "Band", canNext = false),
            parsePcLine("M\tplaying\tSong\tBand\t0"),
        )
        // can_next is optional and defaults to true; empty fields survive
        assertEquals(PcMessage.Track("paused", "", "", canNext = true), parsePcLine("M\tpaused\t\t"))
        assertNull(parsePcLine("M\tplaying\tSong"))
    }

    @Test
    fun trackState() {
        assertTrue(PcMessage.Track().isIdle)
        assertTrue(PcMessage.Track("stopped").isIdle)
        assertFalse(PcMessage.Track("paused").isIdle)
        assertTrue(PcMessage.Track("playing").isPlaying)
    }

    @Test
    fun levels() {
        assertEquals(PcMessage.Levels(40, false, 75, true), parsePcLine("S 40 0 75 1"))
        assertNull(parsePcLine("S x 0 75 1"))
        assertNull(parsePcLine("S 40 0 75"))
    }

    @Test
    fun statsErrorsAndNoise() {
        assertEquals(PcMessage.Stats("{\"gpus\":[]}"), parsePcLine("G\t{\"gpus\":[]}"))
        assertEquals(PcMessage.Failed, parsePcLine("ERR"))
        assertNull(parsePcLine("OK"))
        assertNull(parsePcLine(""))
    }

    @Test
    fun throttleAlwaysSendsFinalValue() {
        val t = Throttle(60)
        assertTrue(t.allow(1000, final = false))
        assertFalse(t.allow(1059, final = false))
        assertTrue(t.allow(1059, final = true))
        assertTrue(t.allow(1060, final = false)) // a new drag starts at once
        assertTrue(t.allow(1120, final = false))
    }
}
