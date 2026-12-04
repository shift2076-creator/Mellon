package app.kotibot.mellon

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.util.Base64

/**
 * The PC key the owner trusted on the "Trust this PC" screen (`ControlsLink`'s enrollment).
 * Shared with wallet unlock, so a request only reaches a fingerprint prompt once it is
 * signed by that same PC: both features trust one enrolled PC, not an arbitrary adb peer.
 */
internal object TrustedPc {
    private const val FILE = "link"
    private const val KEY = "pc-key"

    private lateinit var prefs: SharedPreferences

    /** Safe to call more than once; later calls are no-ops. */
    fun init(context: Context) {
        if (!::prefs.isInitialized) {
            prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        }
    }

    fun pin(der: ByteArray) {
        prefs.edit { putString(KEY, Base64.getEncoder().encodeToString(der)) }
    }

    /** DER SubjectPublicKeyInfo of the trusted PC, or null before enrollment. */
    fun der(): ByteArray? = prefs.getString(KEY, null)?.let(Base64.getDecoder()::decode)
}
