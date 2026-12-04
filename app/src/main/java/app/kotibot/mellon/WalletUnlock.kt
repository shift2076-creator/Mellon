package app.kotibot.mellon

import android.app.Activity
import android.app.AlertDialog
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.LocalSocket
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.spec.MGF1ParameterSpec
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

private const val TAG = "mellon-wallet"
private const val ALIAS = "wallet-unlock"
private const val WALLET_KEY_SIZE = 56

// Short, so the wait plus the 60 s prompt stays inside the PC's 75 s socket timeout.
private const val TURN_WAIT_MS = 10_000L

/** mellon-wallet.py matches this text and retries later (PHONE_BUSY). */
internal const val BUSY_REPLY = "busy: another fingerprint prompt is open"

/**
 * Lets the PC unlock KDE Wallet with a fingerprint. The PC keeps the wallet key
 * encrypted to a Keystore key that never leaves the phone and needs a fresh
 * fingerprint per use. Answers on @mellon-wallet (a [PhoneSocket]: adb only).
 *
 * Request 'P': show the key code and return the public key.
 * Request 'U' + blob + one-time PC public key + a signature over both from the PC key
 * the owner trusted in `ControlsLink` ([walletMessage]): after the fingerprint, return the
 * wallet key re-encrypted to the PC key. Fields are 2-byte length + bytes. An unsigned or
 * wrongly signed request is refused before any prompt is shown, so only the trusted PC can
 * make the phone ask for a fingerprint at all.
 * Reply: status byte (0 = ok) + one field.
 */
internal class WalletUnlockServer(
    private val activity: Activity,
    private val arch: AuthArchView,
    private val screen: PromptScreen,
) : PhoneSocket.Handler {

    private val ks by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    override fun answer(client: LocalSocket) {
        val input = DataInputStream(client.inputStream)
        var ok = false
        val body = try {
            when (input.readUnsignedByte().toChar()) {
                'P' -> publicKey().also { showKeyCode(shortCode(it)) }.also { ok = true }
                'U' -> {
                    val blob = input.readField()
                    val replyKey = input.readField()
                    val sig = input.readField()
                    val pinned = TrustedPc.der()
                        ?: throw IllegalStateException("no trusted PC yet; run mellon-ctl.py enroll")
                    check(signedByPc(pinned, walletMessage(blob, replyKey), sig)) {
                        "not the trusted PC"
                    }
                    unlock(blob, replyKey).also { ok = true }
                }
                else -> "unknown request".encodeToByteArray()
            }
        } catch (e: Exception) {
            Log.w(TAG, "request failed", e)
            (e.message ?: e.javaClass.simpleName).encodeToByteArray()
        }
        DataOutputStream(client.outputStream).run {
            writeByte(if (ok) 0 else 1)
            writeShort(body.size)
            write(body)
            flush()
        }
    }

    private fun DataInputStream.readField(): ByteArray {
        val size = readUnsignedShort()
        if (size > 1024) throw IOException("field too large")
        return ByteArray(size).also(::readFully)
    }

    private fun publicKey(): ByteArray {
        if (!ks.containsAlias(ALIAS)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").run {
                initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_DECRYPT)
                    .setAlgorithmParameterSpec(RSAKeyGenParameterSpec(3072, RSAKeyGenParameterSpec.F4))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                    .setUserAuthenticationRequired(true)
                    .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                    .build())
                generateKeyPair()
            }
        }
        return ks.getCertificate(ALIAS).publicKey.encoded
    }

    private fun showKeyCode(code: String) = activity.runOnUiThread {
        AlertDialog.Builder(activity)
            .setTitle("Wallet key code")
            .setMessage(code)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun unlock(blob: ByteArray, replyKey: ByteArray): ByteArray {
        check(PromptTurn.shared.take(this, TURN_WAIT_MS)) { BUSY_REPLY }
        return try {
            unlockInTurn(blob, replyKey)
        } finally {
            PromptTurn.shared.release(this)
        }
    }

    private fun unlockInTurn(blob: ByteArray, replyKey: ByteArray): ByteArray {
        val cipher = oaep(Cipher.DECRYPT_MODE, ks.getKey(ALIAS, null) as? PrivateKey
            ?: throw IllegalStateException("no wallet key on phone; enroll again"))
        val walletKey = fingerprint(cipher, shortCode(replyKey)).doFinal(blob)
        try {
            check(walletKey.size == WALLET_KEY_SIZE) { "unexpected data" }
            val pc = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(replyKey))
            return oaep(Cipher.ENCRYPT_MODE, pc).doFinal(walletKey)
        } finally {
            walletKey.fill(0)
        }
    }

    /** Blocks the server thread until the finger is accepted. */
    private fun fingerprint(cipher: Cipher, code: String): Cipher {
        val finished = CountDownLatch(1)
        val cancel = CancellationSignal()
        // Written on the UI thread (the biometric callback), read on this one after the
        // await below: atomic references so a result set just before a timeout is still
        // visible here, instead of relying on unsynchronized plain variables.
        val unlocked = AtomicReference<Cipher?>(null)
        val reason = AtomicReference("timed out")
        activity.runOnUiThread {
            screen.open(cancel, expire = { cancel.cancel() }) {
                arch.show()
                activity.vibratePrompt()
                chirpPrompt()
                fun refuse(why: CharSequence) {
                    reason.set(why.toString())
                    arch.fail()
                    screen.done(cancel, accepted = false)
                    finished.countDown()
                }
                BiometricPrompt.Builder(activity)
                    .setTitle("Unlock KDE Wallet")
                    .setSubtitle("Request code $code")
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .setNegativeButton("Cancel", activity.mainExecutor) { _, _ -> refuse("cancelled") }
                    .build()
                    .authenticate(BiometricPrompt.CryptoObject(cipher), cancel, activity.mainExecutor,
                        object : BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                                unlocked.set(result.cryptoObject?.cipher)
                                arch.flare()
                                screen.done(cancel, accepted = true)
                                finished.countDown()
                            }

                            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) =
                                refuse(errString)
                        })
            }
        }
        if (!finished.await(60, TimeUnit.SECONDS)) {
            activity.runOnUiThread {
                cancel.cancel()
                arch.fail()
                screen.done(cancel, accepted = false)
            }
        }
        return unlocked.get() ?: throw IllegalStateException(reason.get())
    }

    // MGF1 stays SHA-1: it is what Android Keystore authorises by default.
    private fun oaep(mode: Int, key: java.security.Key): Cipher =
        Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding").apply {
            init(mode, key, OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1,
                PSource.PSpecified.DEFAULT))
        }
}

/** First 8 hex digits of SHA-256, so a person can compare phone and PC. */
internal fun shortCode(data: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(data).copyOf(4)
        .toHexString().uppercase().chunked(4).joinToString(" ")
