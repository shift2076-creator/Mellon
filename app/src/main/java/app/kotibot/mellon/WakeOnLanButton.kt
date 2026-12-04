package app.kotibot.mellon

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * The "Wake PC" button: sends a Wake-on-LAN magic packet to [PcProfile.mac]. Tap sends it, or
 * asks for the PC's name and MAC the first time; long-press always reopens that prompt, so
 * changing PCs or fixing a typo never needs anything outside the app.
 */
internal class WakeOnLanButton(private val context: Context, private val profile: PcProfile) {
    private val worker = Executors.newSingleThreadExecutor()

    fun attach(view: View) {
        view.setOnClickListener { onTap() }
        view.setOnLongClickListener { promptForDetails(); true }
    }

    private fun onTap() {
        val mac = profile.mac?.let(WakeOnLan::parseMac)
        if (mac == null) {
            promptForDetails()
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

    private fun promptForDetails() {
        val name = EditText(context).apply {
            hint = "PC name (e.g. the hostname)"
            setText(profile.label.orEmpty())
        }
        val mac = EditText(context).apply {
            hint = "AA:BB:CC:DD:EE:FF"
            setText(profile.mac.orEmpty())
        }
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(20), context.dp(8), context.dp(20), 0)
            addView(name)
            addView(mac)
        }
        AlertDialog.Builder(context)
            .setTitle("Wake-on-LAN")
            .setMessage(
                "The MAC is needed to wake the PC over Wi-Fi (find it with `ip link` on the " +
                    "PC); Wake-on-LAN must also be enabled in its BIOS/UEFI and network settings.",
            )
            .setView(layout)
            .setPositiveButton("Save") { _, _ -> save(name.text.toString(), mac.text.toString()) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun save(name: String, mac: String) {
        if (WakeOnLan.parseMac(mac) == null) {
            Toast.makeText(context, "Not a MAC address; nothing saved", Toast.LENGTH_SHORT).show()
            return
        }
        profile.label = name.trim().takeIf { it.isNotEmpty() }
        profile.mac = mac
    }
}
