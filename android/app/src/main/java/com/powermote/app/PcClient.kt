package com.powermote.app

import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException

/** Lowest PC server API version this app can fully drive. */
const val MIN_SERVER_API = 3

/** The PC refuses uploads larger than this. */
const val MAX_UPLOAD_BYTES = 200L * 1024 * 1024

/** A command the PC server understands that goes through the confirmation dialog. */
enum class PcAction(val wire: String) {
    SLEEP("sleep"),
    HIBERNATE("hibernate"),
    SHUTDOWN("shutdown"),
    RESTART("restart"),
    SIGNOUT("signout"),
    LOCK("lock"),
    MONITOR_OFF("monitoroff"),
}

/** Fire-and-forget media / volume keys sent from the media row on the home screen. */
enum class MediaKey(val wire: String) {
    PLAY_PAUSE("media_play_pause"),
    NEXT("media_next"),
    PREVIOUS("media_previous"),
    VOLUME_UP("volume_up"),
    VOLUME_DOWN("volume_down"),
    MUTE("volume_mute"),
}

/** A delayed action waiting on the PC (sleep, hibernate, shutdown or restart timer). */
data class PendingAction(val action: String, val runAtMs: Long)

/** A recurring schedule defined in pc_server_config.json. */
data class PcSchedule(
    val id: String,
    val label: String?,
    val action: String,
    val at: String,
    val days: String,
    val nextRunAtMs: Long,
)

/** A named one-tap routine from pc_server_config.json (a list of action wires). */
data class PcScene(
    val id: String,
    val label: String,
    val steps: List<String>,
)

data class LastAction(val action: String, val atMs: Long, val client: String?)

/** PC snapshot from GET /stats. Everything except hostname is best-effort and nullable. */
data class PcStats(
    val hostname: String? = null,
    val os: String? = null,
    val user: String? = null,
    val uptimeSeconds: Long? = null,
    val cpuPercent: Double? = null,
    val memTotalMb: Double? = null,
    val memFreeMb: Double? = null,
    val diskTotalGb: Double? = null,
    val diskFreeGb: Double? = null,
    val batteryPercent: Int? = null,
    val batteryPlugged: Boolean? = null,
    val lastAction: LastAction? = null,
)

/** What the PC reports about itself in /ping (and /pair, which also returns the token). */
data class PcInfo(
    val hostname: String? = null,
    val os: String? = null,
    val mac: String? = null,
    val actions: List<String> = emptyList(),
    val customActions: List<String> = emptyList(),
    val pending: PendingAction? = null,
    val token: String? = null,
    val apiVersion: Int = 0,
    val serverVersion: String? = null,
    val schedules: List<PcSchedule> = emptyList(),
    val scenes: List<PcScene> = emptyList(),
    val batteryPercent: Int? = null,
    val batteryPlugged: Boolean? = null,
    val uptimeSeconds: Long? = null,
) {
    val isOutdated: Boolean get() = apiVersion < MIN_SERVER_API
}

/** Where the PowerMote PC server is and the shared secret used to talk to it. */
data class PcTarget(
    val host: String,
    val port: Int,
    val token: String,
    val mac: String? = null,
    val https: Boolean = false,
    val basePath: String = "",
) {
    val isValid: Boolean
        get() = host.isNotBlank() && port in 1..65535 && token.isNotBlank()

    /** Host:port as shown in the app; includes https:// and any path when remote. */
    val displayAddress: String
        get() {
            val cleanPath = basePath.trim('/').let { if (it.isEmpty()) "" else "/$it" }
            return if (https) "https://$host:$port$cleanPath" else "$host:$port"
        }

    /** Base URL without a trailing slash, e.g. "http://192.168.1.50:8765" or "https://pc.tail.ts.net". */
    val baseUrl: String
        get() {
            val scheme = if (https) "https" else "http"
            val cleanPath = basePath.trim('/').let { if (it.isEmpty()) "" else "/$it" }
            return "$scheme://$host:$port$cleanPath"
        }

    fun url(path: String): String = baseUrl + path
}

sealed interface PcResult {
    data class Ok(
        val message: String,
        val info: PcInfo = PcInfo(),
        val scheduledForMs: Long? = null,
        val stats: PcStats? = null,
    ) : PcResult

    data class Error(val message: String) : PcResult
}

/**
 * Turns what the user typed into a [PcTarget], or null when something is missing.
 * [useHttps] + [basePathRaw] are for Tailscale serve, tunnels and reverse proxies.
 */
fun parseTarget(
    hostRaw: String,
    portRaw: String,
    tokenRaw: String,
    useHttps: Boolean = false,
    basePathRaw: String = "",
): PcTarget? {
    var host = hostRaw.trim()
    for (prefix in listOf("http://", "https://")) {
        if (host.startsWith(prefix, ignoreCase = true)) {
            host = host.substring(prefix.length)
            break
        }
    }
    host = host.trimEnd('/')
    val port = portRaw.trim().toIntOrNull() ?: return null
    val token = tokenRaw.trim()
    val basePath = basePathRaw.trim().trim('/')

    if (host.isBlank()) return null
    if (host.any { it.isWhitespace() || it == '/' || it == '\\' || it == '@' || it == ':' }) return null
    if (port !in 1..65535) return null
    if (token.isBlank() || token.any { it.isWhitespace() }) return null
    if (basePath.any { it.isWhitespace() || it == '?' || it == '#' || it == '\\' }) return null
    if (basePath.length > 100) return null

    return PcTarget(host, port, token, https = useHttps, basePath = basePath)
}

/** "aa-bb-cc-dd-ee-ff", "AABBCCDDEEFF" or "AA:BB:CC:DD:EE:FF" -> "AA:BB:CC:DD:EE:FF". */
fun normalizeMac(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val hex = raw.filter { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }.uppercase()
    if (hex.length != 12) return null
    return hex.chunked(2).joinToString(":")
}

/** The 102-byte Wake-on-LAN magic packet for [mac], or null if the MAC is invalid. */
fun buildMagicPacket(mac: String): ByteArray? {
    val normalized = normalizeMac(mac) ?: return null
    val macBytes = normalized.split(":").map { it.toInt(16).toByte() }
    val packet = ByteArray(102)
    for (i in 0 until 6) packet[i] = 0xFF.toByte()
    for (repeat in 0 until 16) {
        for (j in 0 until 6) {
            packet[6 + repeat * 6 + j] = macBytes[j]
        }
    }
    return packet
}

/**
 * Minimal HTTP/1.1 client for the PowerMote PC server.
 *
 *   GET  /ping               PC info, custom buttons, pending timer, schedules, API version
 *   GET  /stats              PC status card (battery, CPU, memory, disk, last action)
 *   POST /action             run an action, schedule a delayed one, cancel, run a custom button
 *   POST /clipboard          {"text": ...}  -> PC clipboard
 *   POST /open               {"url": ...}   -> default browser on the PC
 *   POST /upload?name=...    raw file body  -> Downloads\PowerMote on the PC
 *   POST /schedules/skip     {"id": ...}    -> skip a recurring schedule's next run
 *   POST /pair               {"code": ...}  -> exchange the pairing code for the token
 *
 * The token travels in the X-Auth-Token header. Blocking: call off the main thread.
 */
object PcClient {
    private const val CONNECT_TIMEOUT_MS = 4_000
    private const val READ_TIMEOUT_MS = 6_000
    private const val UPLOAD_READ_TIMEOUT_MS = 60_000

    fun ping(target: PcTarget): PcResult =
        request(target, method = "GET", path = "/ping", body = null)

    fun send(target: PcTarget, action: PcAction, delaySeconds: Int? = null): PcResult {
        val body = JSONObject().put("action", action.wire)
        if (delaySeconds != null) body.put("delaySeconds", delaySeconds)
        return request(target, method = "POST", path = "/action", body = body.toString())
    }

    fun sendMedia(target: PcTarget, key: MediaKey): PcResult =
        request(target, method = "POST", path = "/action", body = JSONObject().put("action", key.wire).toString())

    fun sendCustom(target: PcTarget, name: String): PcResult =
        request(
            target,
            method = "POST",
            path = "/action",
            body = JSONObject().put("action", "custom").put("name", name).toString(),
        )

    fun cancelPending(target: PcTarget): PcResult =
        request(
            target,
            method = "POST",
            path = "/action",
            body = JSONObject().put("action", "cancel").toString(),
        )

    fun skipSchedule(target: PcTarget, id: String): PcResult =
        request(
            target,
            method = "POST",
            path = "/schedules/skip",
            body = JSONObject().put("id", id).toString(),
        )

    fun runScene(target: PcTarget, id: String): PcResult =
        request(
            target,
            method = "POST",
            path = "/scene",
            body = JSONObject().put("id", id).toString(),
        )

    fun openUrl(target: PcTarget, url: String): PcResult =
        request(
            target,
            method = "POST",
            path = "/open",
            body = JSONObject().put("url", url).toString(),
        )

    fun setClipboard(target: PcTarget, text: String): PcResult =
        request(
            target,
            method = "POST",
            path = "/clipboard",
            body = JSONObject().put("text", text).toString(),
        )

    fun stats(target: PcTarget): PcResult {
        if (!target.isValid) return PcResult.Error("Enter your PC's address, port and token first.")
        return requestUrl(
            urlString = target.url("/stats"),
            token = target.token,
            method = "GET",
            body = null,
            wantStats = true,
        )
    }

    /** Upload a local file (already cached on the phone) to the PC's upload folder. */
    fun uploadFile(
        target: PcTarget,
        fileName: String,
        file: File,
        onProgress: ((Long, Long) -> Unit)? = null,
    ): PcResult {
        if (!target.isValid) return PcResult.Error("Enter your PC's address, port and token first.")
        if (!file.isFile) return PcResult.Error("Could not read the selected file.")
        return try {
            FileInputStream(file).use { input -> uploadStream(target, fileName, input, file.length(), onProgress) }
        } catch (e: IOException) {
            PcResult.Error("Could not read the selected file: ${e.message ?: "I/O error"}")
        }
    }

    /** Stream [length] bytes from [input] to the PC (fixed Content-Length, so big files work). */
    fun uploadStream(
        target: PcTarget,
        fileName: String,
        input: java.io.InputStream,
        length: Long,
        onProgress: ((Long, Long) -> Unit)? = null,
    ): PcResult {
        if (!target.isValid) return PcResult.Error("Enter your PC's address, port and token first.")
        if (length <= 0L) return PcResult.Error("That file is empty.")
        if (length > MAX_UPLOAD_BYTES) {
            return PcResult.Error("That file is larger than ${MAX_UPLOAD_BYTES / (1024 * 1024)} MB.")
        }
        val encoded = URLEncoder.encode(fileName, "UTF-8")
        val urlString = target.url("/upload?name=$encoded")
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = UPLOAD_READ_TIMEOUT_MS
                useCaches = false
                instanceFollowRedirects = false
                doOutput = true
                setFixedLengthStreamingMode(length)
                setRequestProperty("X-Auth-Token", target.token)
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/octet-stream")
            }
            connection.outputStream.use { output ->
                val buffer = ByteArray(64 * 1024)
                var sent = 0L
                while (sent < length) {
                    val wanted = minOf(buffer.size.toLong(), length - sent).toInt()
                    val read = input.read(buffer, 0, wanted)
                    if (read < 0) break
                    if (read == 0) continue
                    output.write(buffer, 0, read)
                    sent += read
                    onProgress?.invoke(sent, length)
                }
            }
            readResponse(connection, urlString)
        } catch (e: IOException) {
            networkError(e, urlString)
        } catch (e: Exception) {
            PcResult.Error("Something went wrong: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            connection?.disconnect()
        }
    }

    /** Exchange the pairing code shown on the PC for the token. No token (or HTTPS) needed yet. */
    fun pair(host: String, port: Int, code: String): PcResult {
        val cleanHost = host.trim()
        val cleanCode = code.trim()
        if (cleanHost.isBlank() || port !in 1..65535 || cleanCode.isBlank()) {
            return PcResult.Error("Enter the 6-digit pairing code shown on the PC.")
        }
        return requestUrl(
            urlString = "http://$cleanHost:$port/pair",
            token = null,
            method = "POST",
            body = JSONObject().put("code", cleanCode).toString(),
        )
    }

    /**
     * Send a Wake-on-LAN magic packet for [mac] to the local broadcast address.
     * No reply is expected, so this cannot confirm the PC actually woke up.
     */
    fun wake(mac: String): PcResult {
        val packet = buildMagicPacket(mac)
            ?: return PcResult.Error("No valid MAC address saved for your PC. Connect once while it is awake.")
        return try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                val address = InetAddress.getByName("255.255.255.255")
                for (port in intArrayOf(9, 7)) {
                    socket.send(DatagramPacket(packet, packet.size, address, port))
                }
            }
            PcResult.Ok("Wake packet sent. Your PC should start waking up — it may take a few seconds to answer.")
        } catch (e: IOException) {
            PcResult.Error("Could not send the wake packet: ${e.message ?: "network error"}")
        }
    }

    private fun request(target: PcTarget, method: String, path: String, body: String?): PcResult {
        if (!target.isValid) return PcResult.Error("Enter your PC's address, port and token first.")
        return requestUrl(target.url(path), target.token, method, body)
    }

    private fun requestUrl(
        urlString: String,
        token: String?,
        method: String,
        body: String?,
        wantStats: Boolean = false,
    ): PcResult {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Accept", "application/json")
                if (token != null) setRequestProperty("X-Auth-Token", token)
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
            }
            readResponse(connection, urlString, wantStats)
        } catch (e: IOException) {
            networkError(e, urlString)
        } catch (e: Exception) {
            PcResult.Error("Something went wrong: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            connection?.disconnect()
        }
    }

    private fun readResponse(connection: HttpURLConnection, urlString: String, wantStats: Boolean = false): PcResult {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        val json = try {
            if (text.isBlank()) null else JSONObject(text)
        } catch (_: Exception) {
            null
        }
        return when {
            code in 200..299 && json?.optBoolean("ok") == true -> PcResult.Ok(
                message = json.optString("message", "OK"),
                info = if (wantStats) PcInfo() else parseInfo(json),
                scheduledForMs = json.optLong("scheduledFor", 0L).takeIf { it > 0L },
                stats = if (wantStats) parseStats(json) else null,
            )

            code == 401 -> PcResult.Error(
                json?.optString("error")?.takeIf { it.isNotBlank() && !it.contains("Invalid or missing token") }
                    ?: "Wrong token. Check the token shown in the PC server window.",
            )

            else -> {
                val serverError = json?.optString("error")?.takeIf { it.isNotBlank() }
                PcResult.Error(
                    serverError
                        ?: "Your PC answered with HTTP $code. Is the PowerMote server running on port ${urlPort(urlString)}?",
                )
            }
        }
    }

    private fun networkError(error: IOException, urlString: String): PcResult.Error = when (error) {
        is SocketTimeoutException ->
            PcResult.Error("Your PC did not answer. Is it on and reachable from this phone?")
        is UnknownHostException ->
            PcResult.Error("Can't find \"${urlHost(urlString)}\". Check the PC address.")
        is NoRouteToHostException ->
            PcResult.Error("No route to the PC. Check your network or Tailscale connection.")
        is ConnectException ->
            PcResult.Error(
                "Could not reach ${urlHost(urlString)}:${urlPort(urlString)}. " +
                    "Is the PC server running and allowed through the firewall?",
            )
        else ->
            PcResult.Error("Network error: ${error.message ?: "connection failed"}")
    }

    private fun urlHost(urlString: String): String = try {
        URL(urlString).host
    } catch (_: Exception) {
        urlString
    }

    private fun urlPort(urlString: String): Int = try {
        URL(urlString).port.takeIf { it > 0 } ?: if (URL(urlString).protocol == "https") 443 else 80
    } catch (_: Exception) {
        0
    }

    private fun parseInfo(json: JSONObject): PcInfo {
        val pendingJson = json.optJSONObject("pending")
        val pending = pendingJson?.let {
            val action = it.optString("action")
            val runAt = it.optLong("runAt", 0L)
            if (action.isNotBlank() && runAt > 0L) PendingAction(action, runAt) else null
        }
        return PcInfo(
            hostname = json.optString("hostname").takeIf { it.isNotBlank() },
            os = json.optString("os").takeIf { it.isNotBlank() },
            mac = normalizeMac(json.optString("mac")),
            actions = stringList(json, "actions"),
            customActions = stringList(json, "customActions"),
            pending = pending,
            token = json.optString("token").takeIf { it.isNotBlank() },
            apiVersion = json.optInt("apiVersion", 0),
            serverVersion = json.optString("serverVersion").takeIf { it.isNotBlank() },
            schedules = parseSchedules(json),
            scenes = parseScenes(json),
            batteryPercent = if (json.has("batteryPercent") && !json.isNull("batteryPercent")) json.optInt("batteryPercent") else null,
            batteryPlugged = if (json.has("batteryPlugged") && !json.isNull("batteryPlugged")) json.optBoolean("batteryPlugged") else null,
            uptimeSeconds = if (json.has("uptimeSeconds") && !json.isNull("uptimeSeconds")) json.optLong("uptimeSeconds") else null,
        )
    }

    private fun parseScenes(json: JSONObject): List<PcScene> {
        val array = json.optJSONArray("scenes") ?: return emptyList()
        val result = ArrayList<PcScene>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id")
            val label = item.optString("label").takeIf { it.isNotBlank() } ?: id
            val stepsArray = item.optJSONArray("steps") ?: continue
            val steps = (0 until stepsArray.length()).mapNotNull { i ->
                stepsArray.optString(i).takeIf { it.isNotBlank() }
            }
            if (id.isBlank() || steps.isEmpty()) continue
            result.add(PcScene(id = id, label = label, steps = steps))
        }
        return result
    }

    private fun parseSchedules(json: JSONObject): List<PcSchedule> {
        val array = json.optJSONArray("schedules") ?: return emptyList()
        val result = ArrayList<PcSchedule>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString("id")
            val action = item.optString("action")
            val nextRun = item.optLong("nextRunAt", 0L)
            if (id.isBlank() || action.isBlank() || nextRun <= 0L) continue
            result.add(
                PcSchedule(
                    id = id,
                    label = item.optString("label").takeIf { it.isNotBlank() },
                    action = action,
                    at = item.optString("at"),
                    days = item.optString("days"),
                    nextRunAtMs = nextRun,
                ),
            )
        }
        return result
    }

    private fun parseStats(json: JSONObject): PcStats {
        val lastJson = json.optJSONObject("lastAction")
        val lastAction = lastJson?.let {
            val action = it.optString("action")
            if (action.isBlank()) null else LastAction(
                action = action,
                atMs = it.optLong("at", 0L),
                client = it.optString("client").takeIf { value -> value.isNotBlank() },
            )
        }
        fun optLongOrNull(key: String): Long? =
            if (json.has(key) && !json.isNull(key)) json.optLong(key) else null
        fun optDoubleOrNull(key: String): Double? =
            if (json.has(key) && !json.isNull(key)) json.optDouble(key) else null
        fun optIntOrNull(key: String): Int? =
            if (json.has(key) && !json.isNull(key)) json.optInt(key) else null
        return PcStats(
            hostname = json.optString("hostname").takeIf { it.isNotBlank() },
            os = json.optString("os").takeIf { it.isNotBlank() },
            user = json.optString("user").takeIf { it.isNotBlank() },
            uptimeSeconds = optLongOrNull("uptimeSeconds"),
            cpuPercent = optDoubleOrNull("cpuPercent"),
            memTotalMb = optDoubleOrNull("memTotalMb"),
            memFreeMb = optDoubleOrNull("memFreeMb"),
            diskTotalGb = optDoubleOrNull("diskTotalGb"),
            diskFreeGb = optDoubleOrNull("diskFreeGb"),
            batteryPercent = optIntOrNull("batteryPercent"),
            batteryPlugged = if (json.has("batteryPlugged") && !json.isNull("batteryPlugged")) json.optBoolean("batteryPlugged") else null,
            lastAction = lastAction,
        )
    }

    private fun stringList(json: JSONObject, key: String): List<String> {
        val array = json.optJSONArray(key) ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            array.optString(index).takeIf { it.isNotBlank() }
        }
    }
}
