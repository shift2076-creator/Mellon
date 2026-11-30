package app.kotibot.mellon

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * The key that proves to the PC it is talking to this app. Non-exportable, and needs no
 * fingerprint because it is used on every connect; it only ever signs [linkMessage].
 */
internal object LinkKey {
    private const val ALIAS = "ctl-link" // U2F aliases are 32 hex digits, so no clash

    private val ks by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    /** DER SubjectPublicKeyInfo; creates the key on first use. */
    @Synchronized
    fun publicKey(): ByteArray {
        if (!ks.containsAlias(ALIAS)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run {
                initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .build())
                generateKeyPair()
            }
        }
        return ks.getCertificate(ALIAS).publicKey.encoded
    }

    fun sign(message: ByteArray): ByteArray {
        publicKey()
        return Signature.getInstance("SHA256withECDSA").run {
            initSign(ks.getKey(ALIAS, null) as PrivateKey)
            update(message)
            sign()
        }
    }
}
