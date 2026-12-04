package app.kotibot.mellon

import android.app.Activity
import android.app.KeyguardManager
import android.content.SharedPreferences
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.LocalSocket
import android.os.Bundle
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.core.content.edit
import java.io.DataInputStream
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.Certificate
import java.security.spec.ECGenParameterSpec
import javax.security.auth.x500.X500Principal

/**
 * Minimal U2F authenticator. Each credential is its own Android Keystore key
 * that needs a fresh fingerprint per signature. Serves "2-byte length + APDU"
 * requests on the abstract socket @mellon, from adb connections only.
 * U2F hosts poll: we answer 0x6985 while the fingerprint prompt is open.
 */
class MainActivity : Activity() {

    private val ks by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }
    private lateinit var prefs: SharedPreferences
    private lateinit var arch: AuthArchView

    private val host = ActivityPromptHost(this)
    private val screen = PromptScreen(host)

    private val apdus = PhoneSocket.Handler(::answerApdu)
    private val wallet by lazy { WalletUnlockServer(this, arch, screen) }

    // Guarded by [lock]; hosts poll every ~100 ms, so keep this tiny.
    private val lock = Any()
    private var pending: ByteArray? = null   // request waiting on a fingerprint
    private var state = 0                    // 0 waiting, 1 approved, -1 refused
    private var approved: Signature? = null  // signature unlocked by the fingerprint
    private var cancel: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val c = Controls(this)
        val root = FrameLayout(this)
        fun add(v: View) = root.addView(
            v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT))
        add(c.build())
        arch = AuthArchView(this).also { add(it) } // glowing arch over the controls while the prompt is open
        setContentView(root)
        prefs = getSharedPreferences("m", MODE_PRIVATE)
        TrustedPc.init(this) // wallet unlock needs it; ControlsLink.start() below would do it too
        apduSocket.attach(apdus)
        walletSocket.attach(wallet)
        ControlsLink.start(this) // does nothing more if already serving
        if (savedInstanceState == null) askToBeHome(prefs)
    }

    override fun onResume() {
        super.onResume()
        host.resumed = true
        screen.onResume()
    }

    override fun onPause() {
        host.resumed = false
        super.onPause()
    }

    /** Over the lock screen only the system's fingerprint prompt takes input, not the controls. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
            super.dispatchTouchEvent(event)

    override fun onDestroy() {
        screen.destroy()
        apduSocket.detach(apdus)
        walletSocket.detach(wallet)
        synchronized(lock) {
            cancel?.cancel()
            PromptTurn.shared.release(lock) // its callback may never reach this instance
        }
        super.onDestroy()
    }

    private fun answerApdu(client: LocalSocket) {
        val input = DataInputStream(client.inputStream)
        val req = ByteArray(input.readUnsignedShort()).also(input::readFully)
        val res = try {
            synchronized(handling) { handle(req) } // one request at a time, as before
        } catch (e: Exception) {
            Log.e("mellon", "request failed", e)
            sw(0x6F00)
        }
        client.outputStream.run {
            write(bigEndian(res.size, 2) + res)
            flush()
        }
    }

    private fun handle(a: ByteArray): ByteArray {
        if (a.size < 4) return sw(0x6700)
        var off = 4
        var lc = 0
        if (a.size >= 7 && a[4] == 0.toByte()) {
            lc = ((a[5].toInt() and 0xFF) shl 8) or (a[6].toInt() and 0xFF)
            off = 7
        } else if (a.size > 4) {
            lc = a[4].toInt() and 0xFF
            off = 5
        }
        if (off + lc > a.size) return sw(0x6700)
        val d = a.copyOfRange(off, off + lc)
        return when (a[1].toInt()) {
            3 -> "U2F_V2".encodeToByteArray() + OK
            1 -> if (d.size == 64) register(a, d) else sw(0x6700)
            2 -> if (d.size > 65) auth(a, d) else sw(0x6700)
            else -> sw(0x6D00)
        }
    }

    private fun register(a: ByteArray, d: ByteArray): ByteArray {
        val r = gate(a, null)
        if (r != 1) return sw(if (r == 0) 0x6985 else 0x6A80)
        val app = d.copyOfRange(32, 64)
        val kh = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val alias = kh.toHexString()
        val g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        g.initialize(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            .build())
        val enc = g.generateKeyPair().public.encoded
        val pub = enc.copyOfRange(enc.size - 65, enc.size) // 04||X||Y
        prefs.edit { putString(alias, app.toHexString()) }
        val cert = attestation()
        val signed = byteArrayOf(0) + app + d.copyOfRange(0, 32) + kh + pub
        val s = Signature.getInstance("SHA256withECDSA")
        s.initSign(ks.getKey("att", null) as PrivateKey)
        s.update(signed)
        return byteArrayOf(5) + pub + byteArrayOf(16) + kh + cert.encoded + s.sign() + OK
    }

    private fun auth(a: ByteArray, d: ByteArray): ByteArray {
        val kl = d[64].toInt() and 0xFF
        if (d.size != 65 + kl) return sw(0x6700)
        val app = d.copyOfRange(32, 64)
        val kh = d.copyOfRange(65, 65 + kl)
        val alias = kh.toHexString()
        if (app.toHexString() != prefs.getString(alias, null) || !ks.containsAlias(alias)) {
            return sw(0x6A80)
        }
        if (a[2].toInt() == 7) return sw(0x6985) // check-only: key is ours
        val r = gate(a, alias)
        if (r != 1) return sw(if (r == 0) 0x6985 else 0x6A80)
        val ctr = prefs.getLong("ctr", 0L) + 1
        prefs.edit { putLong("ctr", ctr) }
        val c = bigEndian(ctr.toInt(), 4)
        val u = approved ?: return sw(0x6F00)
        u.update(app)
        u.update(1)
        u.update(c)
        u.update(d, 0, 32)
        return byteArrayOf(1) + c + u.sign() + OK
    }

    private fun attestation(): Certificate {
        if (!ks.containsAlias("att")) {
            val g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            g.initialize(KeyGenParameterSpec.Builder("att", KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setCertificateSubject(X500Principal("CN=Mellon"))
                .build())
            g.generateKeyPair()
        }
        return ks.getCertificate("att") as Certificate
    }

    /** 1 = fingerprint accepted, 0 = waiting (prompt open), -1 = refused. */
    private fun gate(req: ByteArray, alias: String?): Int {
        synchronized(lock) {
            pending?.let { p ->
                if (p.contentEquals(req)) {
                    if (state == 0) return 0
                    pending = null
                    return state
                }
            }
            // A wallet prompt is open: keep answering "waiting", so the host asks again.
            if (!PromptTurn.shared.tryTake(lock)) return 0
            // Start the Keystore operation once per prompt: hosts poll every ~100 ms,
            // and Keystore prunes old operations, which would invalidate this one.
            val s: Signature? = try {
                alias?.let { a ->
                    Signature.getInstance("SHA256withECDSA").apply {
                        initSign(ks.getKey(a, null) as PrivateKey)
                    }
                }
            } catch (e: Exception) {
                PromptTurn.shared.release(lock) // no prompt will open
                throw e
            }
            cancel?.cancel()
            val mine = req.copyOf()
            val cs = CancellationSignal()
            pending = mine
            cancel = cs
            state = 0
            approved = null
            runOnUiThread {
                screen.open(mine, expire = { cs.cancel() }) { prompt(s, mine, cs) }
            }
            return 0
        }
    }

    private fun prompt(s: Signature?, mine: ByteArray, cs: CancellationSignal) {
        Log.i("mellon", "showing fingerprint prompt")
        arch.show()
        vibratePrompt()
        chirpPrompt()
        val cb = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                done(mine, 1, result.cryptoObject?.signature) // null when registering
            }

            override fun onAuthenticationError(code: Int, msg: CharSequence) {
                Log.w("mellon", "fingerprint error $code: $msg")
                done(mine, -1, null)
            }
        }
        val p = BiometricPrompt.Builder(this)
            .setTitle(promptTitle(mine[1].toInt()))
            .setSubtitle("Mellon security key")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButton("Cancel", mainExecutor) { _, _ -> done(mine, -1, null) }
            .build()
        val crypto = s?.let { BiometricPrompt.CryptoObject(it) }
        if (crypto == null) {
            p.authenticate(cs, mainExecutor, cb)
        } else {
            p.authenticate(crypto, cs, mainExecutor, cb)
        }
    }

    private fun done(mine: ByteArray, st: Int, s: Signature?) {
        synchronized(lock) {
            if (pending === mine) { // ignore callbacks from superseded prompts
                state = st
                approved = s
                PromptTurn.shared.release(lock)
                if (st == 1) arch.flare() else arch.fail() // always on the UI thread (main executor)
                screen.done(mine, accepted = st == 1)
            }
        }
    }

    private companion object {
        private val apduSocket = PhoneSocket("mellon", maxClients = 8)
        private val walletSocket = PhoneSocket("mellon-wallet", maxClients = 1) // one prompt at a time
        private val handling = Any() // shared, so an old and a new Activity never sign at once
        private val OK = byteArrayOf(0x90.toByte(), 0)

        private fun sw(s: Int): ByteArray = bigEndian(s, 2)
    }
}

/** Says what a U2F instruction will do: 1 registers a new key, 2 signs in. */
internal fun promptTitle(instruction: Int): String =
    if (instruction == 1) "Register a new key" else "Sign in"

/** The low [size] bytes of [value], most significant first. */
internal fun bigEndian(value: Int, size: Int): ByteArray =
    ByteArray(size) { (value ushr (8 * (size - 1 - it))).toByte() }
