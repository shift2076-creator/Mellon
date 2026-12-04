package app.kotibot.mellon

import android.util.Log
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/**
 * Wakes the PC over the LAN with a standard Wake-on-LAN magic packet, sent as a UDP broadcast
 * outside the adb/ControlsLink link entirely: the PC is asleep or off, so neither is reachable
 * yet. Needs the phone on the same Wi-Fi network as the PC, and WoL enabled on the PC's NIC
 * and in its BIOS/UEFI.
 *
 * A magic packet is unauthenticated by design: anything on the LAN that knows the MAC address
 * can send one (and the MAC itself is visible to anything on the LAN via ARP). That is true of
 * every Wake-on-LAN sender, not something specific to this app, so it is not treated as a gap
 * to close here.
 */
internal object WakeOnLan {
    private const val TAG = "mellon"
    private const val PORT = 9

    /** "AA:BB:CC:DD:EE:FF", with ':', '-', or no separator (case-insensitive); null if invalid. */
    fun parseMac(text: String): ByteArray? {
        val hex = text.trim().replace(Regex("[:-]"), "")
        if (hex.length != 12 || hex.any { it.digitToIntOrNull(16) == null }) return null
        return ByteArray(6) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /** 6 bytes of 0xFF, then the MAC repeated 16 times: the standard magic packet. */
    fun magicPacket(mac: ByteArray): ByteArray {
        require(mac.size == 6) { "a MAC address is 6 bytes" }
        return ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { mac[it % 6] }
    }

    /**
     * Sends the packet as a limited broadcast. True on success. Does network I/O: call this
     * off the main thread.
     */
    fun send(mac: ByteArray, broadcast: String = "255.255.255.255"): Boolean =
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                val packet = magicPacket(mac)
                socket.send(DatagramPacket(packet, packet.size, InetAddress.getByName(broadcast), PORT))
            }
            true
        } catch (e: IOException) {
            Log.w(TAG, "Wake-on-LAN send failed", e)
            false
        }
}
