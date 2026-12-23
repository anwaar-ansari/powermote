package com.powermote.app

import android.content.Context
import android.net.wifi.WifiManager
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/** A PC that answered the PowerMote LAN discovery broadcast. */
data class DiscoveredPc(
    val hostname: String,
    val address: String,
    val port: Int,
    val addresses: List<String> = emptyList(),
) {
    val displayAddress: String get() = "$address:$port"
}

/**
 * Finds PowerMote servers on the local network: broadcasts a small UDP probe to
 * port 8766 and collects the JSON replies (name, TCP port, addresses).
 */
object PcDiscovery {
    const val DISCOVERY_PORT = 8766
    private const val PROBE = "POWERMOTE_DISCOVER_V1"

    fun discover(context: Context, timeoutMs: Long = 2800L): List<DiscoveredPc> {
        // Some phones drop broadcast/multicast traffic while the Wi-Fi radio is idle.
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = try {
            wifi?.createMulticastLock("powermote-discovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
            null
        }
        return try {
            probe(timeoutMs)
        } finally {
            try {
                if (lock?.isHeld == true) lock.release()
            } catch (_: Exception) {
                // Nothing else to clean up.
            }
        }
    }

    internal fun probe(timeoutMs: Long): List<DiscoveredPc> {
        val found = LinkedHashMap<String, DiscoveredPc>()
        val socket = DatagramSocket()
        try {
            socket.broadcast = true
            socket.soTimeout = 300
            val payload = PROBE.toByteArray(Charsets.UTF_8)
            try {
                socket.send(
                    DatagramPacket(payload, payload.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT),
                )
            } catch (_: Exception) {
                // No network / broadcast not permitted; the caller shows "no PC found".
            }
            val deadline = System.currentTimeMillis() + timeoutMs
            val buffer = ByteArray(2048)
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                } catch (_: Exception) {
                    break
                }
                val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                val pc = parseReply(text, packet.address?.hostAddress) ?: continue
                found["${pc.address}:${pc.port}"] = pc
            }
        } finally {
            socket.close()
        }
        return found.values.toList()
    }

    /** Parses one discovery reply, using [fallbackAddress] when the reply has no addresses. */
    internal fun parseReply(text: String, fallbackAddress: String?): DiscoveredPc? {
        val json = try {
            JSONObject(text)
        } catch (_: Exception) {
            return null
        }
        if (json.optString("service") != "powermote") return null
        val port = json.optInt("port", 0)
        if (port !in 1..65535) return null

        val addresses = buildList {
            val array = json.optJSONArray("addresses")
            if (array != null) {
                for (index in 0 until array.length()) {
                    val value = array.optString(index).trim()
                    if (value.isNotBlank()) add(value)
                }
            }
        }
        val primary = addresses.firstOrNull() ?: fallbackAddress?.takeIf { it.isNotBlank() } ?: return null
        val hostname = json.optString("hostname").takeIf { it.isNotBlank() } ?: "PC"
        return DiscoveredPc(hostname = hostname, address = primary, port = port, addresses = addresses)
    }
}
