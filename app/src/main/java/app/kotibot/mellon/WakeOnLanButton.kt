package app.kotibot.mellon

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.core.content.edit
import java.util.concurrent.Executors

/**
 * The "Wake PC" button: sends a Wake-on-LAN magic packet to the MAC address stored here.
 * Tap sends it, or asks for the MAC the first time; long-press always reopens that prompt,
 * so changing PCs or fixing a typo never needs anything outside the app.
 */
internal class WakeOnLanButton(private val context: Context) {
    private val prefs = context.getSharedPreferences("wol", Context.MODE_PRIVATE)
    private val worker = Executors.newSingleThreadExecutor()

    fun attach(view: View) {
        view.setOnClickListener { onTap() }
        view.setOnLongClickListener { promptForMac(); true }
    }

    private fun onTap() {
        val mac = storedMac()
        if (mac == null) {
            promptForMac()
            return
        }
        worker.execute {
            if (!WakeOnLan.send(mac)) {
                (context as? Activity)?.runOnUiThread {
                    Toast.makeText(context, "Wake-on-LAN packet failed to send", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun storedMac(): ByteArray? = prefs.getString(MAC_KEY, null)?.let(WakeOnLan::parseMac)

    private fun promptForMac() {
        val input = EditText(context).apply {
            hint = "AA:BB:CC:DD:EE:FF"
            setText(prefs.getString(MAC_KEY, ""))
        }
        AlertDialog.Builder(context)
            .setTitle("PC's MAC address")
            .setMessage(
                "Needed to wake it over Wi-Fi. Find it with `ip link` on the PC. Wake-on-LAN " +
                    "must also be enabled in the PC's BIOS/UEFI and its network settings.",
            )
            .setView(input)
            .setPositiveButton("Save") { _, _ -> save(input.text.toString()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun save(text: String) {
        if (WakeOnLan.parseMac(text) == null) {
            Toast.makeText(context, "Not a MAC address; nothing saved", Toast.LENGTH_SHORT).show()
            return
        }
        prefs.edit { putString(MAC_KEY, text) }
    }

    private companion object {
        const val MAC_KEY = "mac"
    }
}
