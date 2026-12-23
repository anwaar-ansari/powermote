package com.powermote.app

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Exercises [PcClient] against a real local HTTP server that behaves like pc_server.py.
 */
class PcClientTest {

    private lateinit var server: FakePcServer
    private lateinit var target: PcTarget

    private val mac = "AA:BB:CC:DD:EE:FF"

    @Before
    fun setUp() {
        server = FakePcServer()
        target = PcTarget("127.0.0.1", server.port, "secret-token")
    }

    @After
    fun tearDown() {
        server.close()
    }

    // -- ping -------------------------------------------------------------

    @Test
    fun pingReturnsPcDetails() {
        val result = PcClient.ping(target)

        assertTrue("Expected Ok but was $result", result is PcResult.Ok)
        result as PcResult.Ok
        assertEquals("TEST-PC", result.info.hostname)
        assertEquals("Windows 11", result.info.os)
        assertEquals(mac, result.info.mac)
        assertEquals(3, result.info.apiVersion)
        assertEquals("1.4", result.info.serverVersion)
        assertFalse(result.info.isOutdated)
        assertEquals(listOf("Mute", "Open Notes"), result.info.customActions)
        assertEquals(13, result.info.actions.size)
        assertTrue(result.info.schedules.isEmpty())
        assertEquals(listOf(PcScene("movie", "Movie night", listOf("lock", "monitoroff"))), result.info.scenes)
        assertEquals(93784L, result.info.uptimeSeconds)
        assertEquals(87, result.info.batteryPercent)
        assertEquals(true, result.info.batteryPlugged)
        assertNull(result.info.pending)
        assertNull(result.scheduledForMs)
        val request = server.requests.single()
        assertEquals("GET", request.method)
        assertEquals("/ping", request.path)
        assertEquals("secret-token", request.token)
    }

    @Test
    fun pingSendsTokenInHeader() {
        // The fake server only answers 200 when X-Auth-Token matches.
        assertTrue(PcClient.ping(PcTarget("127.0.0.1", server.port, "secret-token")) is PcResult.Ok)
    }

    @Test
    fun pingParsesPendingAction() {
        server.pingResponse = 200 to """
            {"ok":true,"message":"PowerMote server is running","hostname":"TEST-PC","os":"Windows 11",
             "mac":"aa-bb-cc-dd-ee-ff","actions":["sleep"],"customActions":[],
             "apiVersion":2,"serverVersion":"1.3",
             "pending":{"action":"shutdown","runAt":1766001800000}}
        """.trimIndent()
        val result = PcClient.ping(target) as PcResult.Ok
        assertEquals(mac, result.info.mac)
        assertEquals(PendingAction("shutdown", 1766001800000L), result.info.pending)
    }

    @Test
    fun pingParsesSchedulesAndMarksOldServersOutdated() {
        server.pingResponse = 200 to """
            {"ok":true,"apiVersion":1,"hostname":"OLD-PC",
             "schedules":[
               {"id":"night","label":"Nightly sleep","action":"sleep","at":"23:30","days":"daily","nextRunAt":1766100000000},
               {"id":"fri","action":"shutdown","at":"19:00","days":"fri","nextRunAt":1766180000000},
               {"id":"bad","action":"sleep","at":"","days":"daily","nextRunAt":0}
             ],
             "scenes":[],
             "batteryPercent":null}
             "schedules":[
               {"id":"night","label":"Nightly sleep","action":"sleep","at":"23:30","days":"daily","nextRunAt":1766100000000},
               {"id":"fri","action":"shutdown","at":"19:00","days":"fri","nextRunAt":1766180000000},
               {"id":"bad","action":"sleep","at":"","days":"daily","nextRunAt":0}
             ]}
        """.trimIndent()
        val info = (PcClient.ping(target) as PcResult.Ok).info
        assertTrue(info.isOutdated)
        assertEquals(2, info.schedules.size)
        assertEquals(PcSchedule("night", "Nightly sleep", "sleep", "23:30", "daily", 1766100000000L), info.schedules[0])
        assertEquals(PcSchedule("fri", null, "shutdown", "19:00", "fri", 1766180000000L), info.schedules[1])
        assertTrue(PcInfo(apiVersion = 3).isOutdated.not())
        assertTrue(PcInfo(apiVersion = 2).isOutdated)
        assertTrue(PcInfo().isOutdated)
    }

    @Test
    fun pingToleratesMissingOptionalFields() {
        server.pingResponse = 200 to """{"ok":true}"""
        val result = PcClient.ping(target) as PcResult.Ok
        assertEquals("OK", result.message)
        assertEquals(PcInfo(), result.info)
        assertNull(result.info.hostname)
        assertNull(result.info.mac)
        assertTrue(result.info.customActions.isEmpty())
        assertNull(result.info.pending)
    }

    @Test
    fun wrongTokenGivesHelpfulMessage() {
        val result = PcClient.ping(target.copy(token = "wrong"))
        assertTrue(result is PcResult.Error)
        assertTrue((result as PcResult.Error).message.contains("token", ignoreCase = true))
    }

    // -- actions ----------------------------------------------------------

    @Test
    fun sendPostsActionAsJson() {
        for (action in PcAction.entries) {
            server.requests.clear()
            val result = PcClient.send(target, action)
            assertTrue("Expected Ok for $action but was $result", result is PcResult.Ok)
            val request = server.requests.single()
            assertEquals("POST", request.method)
            assertEquals("/action", request.path)
            assertEquals("secret-token", request.token)
            assertEquals(action.wire, JSONObject(request.body).getString("action"))
        }
        assertEquals(
            listOf("sleep", "hibernate", "shutdown", "restart", "signout", "lock", "monitoroff"),
            PcAction.entries.map { it.wire },
        )
    }

    @Test
    fun mediaKeysPostTheirWireActions() {
        val expected = listOf(
            "media_play_pause", "media_next", "media_previous", "volume_up", "volume_down", "volume_mute",
        )
        assertEquals(expected, MediaKey.entries.map { it.wire })
        for (key in MediaKey.entries) {
            server.requests.clear()
            val result = PcClient.sendMedia(target, key)
            assertTrue("Expected Ok for $key but was $result", result is PcResult.Ok)
            assertEquals(key.wire, JSONObject(server.requests.single().body).getString("action"))
        }
    }

    @Test
    fun delayedSleepSendsDelaySecondsAndParsesScheduledTime() {
        server.actionResponse = 200 to """{"ok":true,"action":"sleep","scheduledFor":1766001800000}"""
        val result = PcClient.send(target, PcAction.SLEEP, delaySeconds = 1800)

        assertTrue(result is PcResult.Ok)
        result as PcResult.Ok
        assertEquals(1766001800000L, result.scheduledForMs)
        val body = JSONObject(server.requests.single().body)
        assertEquals("sleep", body.getString("action"))
        assertEquals(1800, body.getInt("delaySeconds"))
    }

    @Test
    fun delayedShutdownIsSentTheSameWay() {
        server.actionResponse = 200 to """{"ok":true,"action":"shutdown","scheduledFor":1766000900000}"""
        val result = PcClient.send(target, PcAction.SHUTDOWN, delaySeconds = 900)
        result as PcResult.Ok
        assertEquals(1766000900000L, result.scheduledForMs)
        val body = JSONObject(server.requests.single().body)
        assertEquals("shutdown", body.getString("action"))
        assertEquals(900, body.getInt("delaySeconds"))
    }

    @Test
    fun plainSendHasNoDelayField() {
        PcClient.send(target, PcAction.SLEEP)
        assertFalse(JSONObject(server.requests.single().body).has("delaySeconds"))
    }

    @Test
    fun customButtonPostsName() {
        server.actionResponse = 200 to """{"ok":true,"action":"custom","name":"Mute"}"""
        val result = PcClient.sendCustom(target, "Mute")
        assertTrue(result is PcResult.Ok)
        val body = JSONObject(server.requests.single().body)
        assertEquals("custom", body.getString("action"))
        assertEquals("Mute", body.getString("name"))
    }

    @Test
    fun cancelPendingPostsCancelAction() {
        server.actionResponse = 200 to """{"ok":true,"action":"cancel"}"""
        val result = PcClient.cancelPending(target)
        assertTrue(result is PcResult.Ok)
        assertEquals("cancel", JSONObject(server.requests.single().body).getString("action"))
    }

    @Test
    fun skipSchedulePostsId() {
        server.skipResponse = 200 to """{"ok":true,"action":"skip_schedule","id":"night","nextRunAt":1766180000000}"""
        val result = PcClient.skipSchedule(target, "night")
        assertTrue("Expected Ok but was $result", result is PcResult.Ok)
        val request = server.requests.single()
        assertEquals("/schedules/skip", request.path)
        assertEquals("night", JSONObject(request.body).getString("id"))
    }

    @Test
    fun runScenePostsId() {
        val result = PcClient.runScene(target, "movie")
        assertEquals(PcResult.Ok("Running scene: Movie night"), result)
        val request = server.requests.single()
        assertEquals("POST", request.method)
        assertEquals("/scene", request.path)
        assertEquals("movie", JSONObject(request.body).getString("id"))
    }

    @Test
    fun runSceneErrorFromServerIsShown() {
        server.sceneResponse = 404 to """{"ok":false,"error":"No such scene in pc_server_config.json."}"""
        assertEquals(PcResult.Error("No such scene in pc_server_config.json."), PcClient.runScene(target, "nope"))
    }

    @Test
    fun uploadStreamReportsProgressAndSendsBytes() {
        val payload = "streamed bytes for the PC".toByteArray()
        val progress = mutableListOf<Long>()
        val result = PcClient.uploadStream(
            target,
            "stream file.txt",
            payload.inputStream(),
            payload.size.toLong(),
        ) { sent, _ -> progress.add(sent) }

        assertTrue("Expected Ok but was $result", result is PcResult.Ok)
        val request = server.requests.single()
        assertEquals("/upload?name=stream+file.txt", request.rawPath)
        assertEquals("streamed bytes for the PC", request.body)
        assertEquals(payload.size.toLong(), progress.last())
        assertTrue(progress.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test
    fun uploadStreamRejectsEmptyAndOversizedBeforeNetworkCall() {
        assertTrue(PcClient.uploadStream(target, "empty.txt", ByteArray(0).inputStream(), 0) is PcResult.Error)
        assertTrue(
            PcClient.uploadStream(target, "huge.bin", ByteArray(0).inputStream(), MAX_UPLOAD_BYTES + 1) is PcResult.Error,
        )
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun openUrlPostsUrl() {
        server.openResponse = 200 to """{"ok":true,"action":"open","message":"Opening the link on your PC."}"""
        val result = PcClient.openUrl(target, "https://example.com/a?b=1")
        assertEquals(PcResult.Ok("Opening the link on your PC."), result)
        val request = server.requests.single()
        assertEquals("/open", request.path)
        assertEquals("https://example.com/a?b=1", JSONObject(request.body).getString("url"))
    }

    @Test
    fun setClipboardPostsText() {
        server.clipboardResponse = 200 to """{"ok":true,"action":"clipboard","message":"Copied to your PC's clipboard."}"""
        val result = PcClient.setClipboard(target, "hello from the phone")
        assertTrue(result is PcResult.Ok)
        val request = server.requests.single()
        assertEquals("/clipboard", request.path)
        assertEquals("hello from the phone", JSONObject(request.body).getString("text"))
    }

    @Test
    fun openAndClipboardErrorsFromServerAreShown() {
        server.openResponse = 400 to """{"ok":false,"error":"Only http:// and https:// links can be opened."}"""
        assertEquals(
            PcResult.Error("Only http:// and https:// links can be opened."),
            PcClient.openUrl(target, "file:///etc/passwd"),
        )
        server.clipboardResponse = 500 to """{"ok":false,"error":"Could not write to the PC clipboard: nope"}"""
        assertEquals(
            PcResult.Error("Could not write to the PC clipboard: nope"),
            PcClient.setClipboard(target, "hi"),
        )
    }

    // -- upload -----------------------------------------------------------

    @Test
    fun uploadFileStreamsBytesAndEncodesName() {
        val file = File.createTempFile("powermote-upload-test", ".txt").apply { deleteOnExit() }
        file.writeText("hello upload")
        val result = PcClient.uploadFile(target, "my note.txt", file)

        assertTrue("Expected Ok but was $result", result is PcResult.Ok)
        result as PcResult.Ok
        assertTrue(result.message.startsWith("Saved to "))
        val request = server.requests.single()
        assertEquals("POST", request.method)
        assertEquals("/upload", request.path)
        assertEquals("/upload?name=my+note.txt", request.rawPath)
        assertEquals("secret-token", request.token)
        assertEquals("hello upload", request.body)
        file.delete()
    }

    @Test
    fun uploadFileRejectsMissingFileWithoutNetworkCall() {
        val result = PcClient.uploadFile(target, "x.txt", File("definitely-not-here-12345.txt"))
        assertTrue(result is PcResult.Error)
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun uploadErrorsFromServerAreShown() {
        val file = File.createTempFile("powermote-upload-test", ".txt").apply { deleteOnExit() }
        file.writeText("data")
        server.uploadResponse = 413 to """{"ok":false,"error":"File is too large (limit 200 MB)."}"""
        assertEquals(PcResult.Error("File is too large (limit 200 MB)."), PcClient.uploadFile(target, "big.bin", file))
        file.delete()
    }

    // -- stats ------------------------------------------------------------

    @Test
    fun statsParsesSnapshot() {
        server.statsResponse = 200 to """
            {"ok":true,"hostname":"TEST-PC","os":"Windows 11","user":"tester","uptimeSeconds":93784,
             "cpuPercent":12.5,"memTotalMb":16300,"memFreeMb":8200,"diskTotalGb":476.0,"diskFreeGb":210.5,
             "batteryPercent":87,"batteryPlugged":true,
             "lastAction":{"action":"sleep","at":1766000000000,"client":"192.168.0.5"}}
        """.trimIndent()
        val result = PcClient.stats(target)
        assertTrue("Expected Ok but was $result", result is PcResult.Ok)
        val stats = (result as PcResult.Ok).stats
        assertNotNull(stats)
        stats!!
        assertEquals("TEST-PC", stats.hostname)
        assertEquals("tester", stats.user)
        assertEquals(93784L, stats.uptimeSeconds)
        assertEquals(12.5, stats.cpuPercent!!, 0.001)
        assertEquals(16300.0, stats.memTotalMb!!, 0.001)
        assertEquals(210.5, stats.diskFreeGb!!, 0.001)
        assertEquals(87, stats.batteryPercent)
        assertEquals(true, stats.batteryPlugged)
        assertEquals(LastAction("sleep", 1766000000000L, "192.168.0.5"), stats.lastAction)
        val request = server.requests.single()
        assertEquals("GET", request.method)
        assertEquals("/stats", request.path)
    }

    @Test
    fun statsToleratesMissingFields() {
        server.statsResponse = 200 to """{"ok":true,"hostname":"TEST-PC"}"""
        val stats = (PcClient.stats(target) as PcResult.Ok).stats
        assertEquals("TEST-PC", stats?.hostname)
        assertNull(stats?.cpuPercent)
        assertNull(stats?.batteryPercent)
        assertNull(stats?.lastAction)
    }

    // -- errors -----------------------------------------------------------

    @Test
    fun rejectedActionShowsServerError() {
        server.actionResponse = 401 to """{"ok":false,"error":"Invalid or missing token"}"""
        val result = PcClient.send(target, PcAction.SHUTDOWN)
        assertTrue(result is PcResult.Error)
        assertTrue((result as PcResult.Error).message.contains("token", ignoreCase = true))
    }

    @Test
    fun unknownActionErrorFromServerIsShown() {
        server.actionResponse = 400 to """{"ok":false,"error":"Unknown action. Use one of: sleep"}"""
        assertEquals(PcResult.Error("Unknown action. Use one of: sleep"), PcClient.send(target, PcAction.LOCK))
    }

    @Test
    fun nonJsonErrorFallsBackToHttpCode() {
        server.actionResponse = 500 to "<html>oops</html>"
        val result = PcClient.send(target, PcAction.SLEEP)
        assertTrue(result is PcResult.Error)
        assertTrue((result as PcResult.Error).message.contains("HTTP 500"))
    }

    @Test
    fun okStatusWithoutOkFlagIsAnError() {
        server.pingResponse = 200 to """{"ok":false,"error":"Something is off"}"""
        assertEquals(PcResult.Error("Something is off"), PcClient.ping(target))
    }

    // -- pairing ----------------------------------------------------------

    @Test
    fun pairExchangesCodeForTokenWithoutSendingOne() {
        server.pairResponse = 200 to """
            {"ok":true,"message":"Paired","token":"paired-token","hostname":"TEST-PC","os":"Windows 11",
             "mac":"AA:BB:CC:DD:EE:FF","actions":["sleep"],"customActions":["Mute"],"pending":null,
             "apiVersion":3,"serverVersion":"1.4","schedules":[],"scenes":[]}
        """.trimIndent()
        val result = PcClient.pair("127.0.0.1", server.port, "123456")

        assertTrue("Expected Ok but was $result", result is PcResult.Ok)
        result as PcResult.Ok
        assertEquals("paired-token", result.info.token)
        assertEquals("TEST-PC", result.info.hostname)
        assertEquals(mac, result.info.mac)
        assertEquals(listOf("Mute"), result.info.customActions)
        assertEquals(3, result.info.apiVersion)
        val request = server.requests.single()
        assertEquals("POST", request.method)
        assertEquals("/pair", request.path)
        assertNull(request.token)
        assertEquals("123456", JSONObject(request.body).getString("code"))
    }

    @Test
    fun pairWrongCodeShowsServerMessage() {
        server.pairResponse = 401 to """{"ok":false,"error":"Wrong pairing code. Check the code shown on the PC."}"""
        val result = PcClient.pair("127.0.0.1", server.port, "000000")
        assertEquals(PcResult.Error("Wrong pairing code. Check the code shown on the PC."), result)
    }

    @Test
    fun pairTooManyAttemptsShowsLockoutMessage() {
        server.pairResponse = 429 to """{"ok":false,"error":"Too many wrong codes. Try again in 599 seconds."}"""
        val result = PcClient.pair("127.0.0.1", server.port, "000000")
        assertTrue((result as PcResult.Error).message.contains("Too many wrong codes"))
    }

    @Test
    fun pairRejectsBlankInputWithoutNetworkCall() {
        assertTrue(PcClient.pair("", server.port, "123456") is PcResult.Error)
        assertTrue(PcClient.pair("127.0.0.1", server.port, "  ") is PcResult.Error)
        assertTrue(PcClient.pair("127.0.0.1", 0, "123456") is PcResult.Error)
        assertTrue(server.requests.isEmpty())
    }

    // -- Wake-on-LAN helpers ------------------------------------------------

    @Test
    fun normalizeMacAcceptsCommonFormats() {
        assertEquals("AA:BB:CC:DD:EE:FF", normalizeMac("aa-bb-cc-dd-ee-ff"))
        assertEquals("AA:BB:CC:DD:EE:FF", normalizeMac("aabbccddeeff"))
        assertEquals("AA:BB:CC:DD:EE:FF", normalizeMac(" AA:BB:CC:DD:EE:FF "))
        assertNull(normalizeMac("aa:bb:cc"))
        assertNull(normalizeMac("zz:bb:cc:dd:ee:ff"))
        assertNull(normalizeMac(""))
        assertNull(normalizeMac(null))
    }

    @Test
    fun magicPacketHasCorrectShape() {
        val packet = buildMagicPacket("01:02:03:04:05:06")
        assertEquals(102, packet!!.size)
        assertArrayEquals(ByteArray(6) { 0xFF.toByte() }, packet.copyOfRange(0, 6))
        val macBytes = byteArrayOf(1, 2, 3, 4, 5, 6)
        for (repeat in 0 until 16) {
            assertArrayEquals(macBytes, packet.copyOfRange(6 + repeat * 6, 12 + repeat * 6))
        }
        assertNull(buildMagicPacket("not-a-mac"))
    }

    @Test
    fun wakeWithoutValidMacIsAnError() {
        val result = PcClient.wake("nope")
        assertTrue(result is PcResult.Error)
        assertTrue((result as PcResult.Error).message.contains("MAC", ignoreCase = true))
    }

    // -- network failures -------------------------------------------------

    @Test
    fun refusedConnectionIsReported() {
        val closedPort = ServerSocket(0).use { it.localPort }
        val result = PcClient.ping(PcTarget("127.0.0.1", closedPort, "secret-token"))
        assertTrue("Expected Error but was $result", result is PcResult.Error)
        val message = (result as PcResult.Error).message
        assertTrue(message, message.contains("Could not reach"))
    }

    @Test
    fun invalidTargetIsRejectedWithoutNetworkCall() {
        val result = PcClient.send(target.copy(host = ""), PcAction.SLEEP)
        assertTrue(result is PcResult.Error)
        assertTrue(server.requests.isEmpty())
    }

    // -- URLs / parseTarget -----------------------------------------------

    @Test
    fun targetBuildsHttpAndHttpsUrls() {
        assertEquals("http://pc:8765/ping", PcTarget("pc", 8765, "t").url("/ping"))
        val tunnel = PcTarget("pc.tail.ts.net", 443, "t", https = true)
        assertEquals("https://pc.tail.ts.net:443", tunnel.baseUrl)
        assertEquals("https://pc.tail.ts.net:443/ping", tunnel.url("/ping"))
        assertEquals("https://pc.tail.ts.net:443", tunnel.displayAddress)

        val proxied = PcTarget("home.example.com", 443, "t", https = true, basePath = "powermote")
        assertEquals("https://home.example.com:443/powermote/ping", proxied.url("/ping"))
        assertEquals("https://home.example.com:443/powermote", proxied.displayAddress)
    }

    @Test
    fun parseTargetAcceptsCommonInputs() {
        assertEquals(PcTarget("192.168.1.50", 8765, "abc"), parseTarget(" 192.168.1.50 ", "8765", " abc "))
        assertEquals(PcTarget("my-pc", 9000, "tok"), parseTarget("http://my-pc/", "9000", "tok"))
        assertEquals(PcTarget("my-pc", 9000, "tok"), parseTarget("https://my-pc", "9000", "tok"))
        assertNull(parseTarget("my-pc", "9000", "tok")?.mac)
    }

    @Test
    fun parseTargetSupportsHttpsAndPathPrefix() {
        assertEquals(
            PcTarget("pc.tail.ts.net", 443, "tok", https = true, basePath = ""),
            parseTarget(" pc.tail.ts.net ", "443", "tok", useHttps = true),
        )
        assertEquals(
            PcTarget("home.example.com", 8443, "tok", https = true, basePath = "powermote"),
            parseTarget("home.example.com", "8443", "tok", useHttps = true, basePathRaw = " /powermote/ "),
        )
        assertEquals("powermote", parseTarget("pc", "8765", "tok", basePathRaw = "powermote/")?.basePath)
        // Bad paths are rejected
        assertNull(parseTarget("pc", "8765", "tok", basePathRaw = "my path"))
        assertNull(parseTarget("pc", "8765", "tok", basePathRaw = "a?b"))
        assertNull(parseTarget("pc", "8765", "tok", basePathRaw = "a#b"))
        assertNull(parseTarget("pc", "8765", "tok", basePathRaw = "x".repeat(101)))
    }

    @Test
    fun parseTargetRejectsBadInputs() {
        assertNull(parseTarget("", "8765", "tok"))
        assertNull(parseTarget("192.168.1.50", "", "tok"))
        assertNull(parseTarget("192.168.1.50", "0", "tok"))
        assertNull(parseTarget("192.168.1.50", "70000", "tok"))
        assertNull(parseTarget("192.168.1.50", "abc", "tok"))
        assertNull(parseTarget("192.168.1.50:8765", "8765", "tok"))
        assertNull(parseTarget("192.168.1.50", "8765", ""))
        assertNull(parseTarget("192.168.1.50", "8765", "two words"))
        assertNull(parseTarget("bad host", "8765", "tok"))
    }

    @Test
    fun targetValidityAndDisplay() {
        assertTrue(PcTarget("pc", 8765, "t").isValid)
        assertEquals("pc:8765", PcTarget("pc", 8765, "t").displayAddress)
        assertTrue(PcTarget("pc", 8765, "t", mac).isValid)
        assertFalse(PcTarget("pc", 8765, "  ").isValid)
    }
}

/** One request as seen by the fake server. */
data class FakeRequest(val method: String, val path: String, val rawPath: String, val body: String, val token: String?)

/** A tiny HTTP/1.1 server on localhost that answers like pc_server.py. */
private class FakePcServer {
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

    val port: Int = socket.localPort
    val requests = CopyOnWriteArrayList<FakeRequest>()

    @Volatile
    var pingResponse: Pair<Int, String> =
        200 to """{"ok":true,"message":"PowerMote server is running","hostname":"TEST-PC","os":"Windows 11","mac":"AA:BB:CC:DD:EE:FF","apiVersion":3,"serverVersion":"1.4","actions":["sleep","hibernate","shutdown","restart","signout","lock","monitoroff","media_play_pause","media_next","media_previous","volume_up","volume_down","volume_mute"],"customActions":["Mute","Open Notes"],"pending":null,"schedules":[],"scenes":[{"id":"movie","label":"Movie night","steps":["lock","monitoroff"]}],"uptimeSeconds":93784,"batteryPercent":87,"batteryPlugged":true}"""

    @Volatile
    var actionResponse: Pair<Int, String> = 200 to """{"ok":true,"action":"sleep"}"""

    @Volatile
    var sceneResponse: Pair<Int, String> =
        200 to """{"ok":true,"action":"scene","id":"movie","label":"Movie night","steps":["lock","monitoroff"],"message":"Running scene: Movie night"}"""

    @Volatile
    var pairResponse: Pair<Int, String> = 200 to """{"ok":true,"message":"Paired","token":"paired-token","hostname":"TEST-PC","os":"Windows 11","mac":"AA:BB:CC:DD:EE:FF","apiVersion":3,"serverVersion":"1.4","actions":["sleep"],"customActions":[],"pending":null,"schedules":[],"scenes":[]}"""

    @Volatile
    var uploadResponse: Pair<Int, String> = 200 to """{"ok":true,"action":"upload","name":"my note.txt","path":"C:\\Users\\me\\Downloads\\PowerMote\\my note.txt","size":12,"message":"Saved to C:\\Users\\me\\Downloads\\PowerMote\\my note.txt"}"""

    @Volatile
    var openResponse: Pair<Int, String> = 200 to """{"ok":true,"action":"open","url":"https://example.com","message":"Opening the link on your PC."}"""

    @Volatile
    var clipboardResponse: Pair<Int, String> = 200 to """{"ok":true,"action":"clipboard","message":"Copied to your PC's clipboard."}"""

    @Volatile
    var skipResponse: Pair<Int, String> = 200 to """{"ok":true,"action":"skip_schedule","id":"night","nextRunAt":1766100000000}"""

    @Volatile
    var statsResponse: Pair<Int, String> = 200 to """{"ok":true,"hostname":"TEST-PC"}"""

    init {
        Thread(::acceptLoop, "fake-pc-server").apply {
            isDaemon = true
            start()
        }
    }

    fun close() {
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }

    private fun acceptLoop() {
        while (!socket.isClosed) {
            try {
                socket.accept().use { client ->
                    client.soTimeout = 3000
                    handle(client.getInputStream().buffered(), client.getOutputStream().buffered())
                }
            } catch (_: SocketException) {
                // Socket closed during teardown.
            } catch (_: IOException) {
                // Broken connection from a test; keep serving the next one.
            }
        }
    }

    private fun handle(input: InputStream, output: java.io.OutputStream) {
        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(" ")

        var contentLength = 0
        var token: String? = null
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon <= 0) continue
            val name = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            when (name) {
                "content-length" -> contentLength = value.toIntOrNull() ?: 0
                "x-auth-token" -> token = value
            }
        }

        val bodyBytes = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val count = input.read(bodyBytes, read, contentLength - read)
            if (count < 0) break
            read += count
        }
        val body = String(bodyBytes, 0, read, Charsets.UTF_8)

        val method = parts.getOrElse(0) { "" }
        val rawPath = parts.getOrElse(1) { "" }
        val path = rawPath.substringBefore('?')
        requests += FakeRequest(method, path, rawPath, body, token)

        val (status, response) = when {
            method == "POST" && path == "/pair" -> pairResponse
            token != "secret-token" -> 401 to """{"ok":false,"error":"Invalid or missing token"}"""
            method == "GET" && path == "/ping" -> pingResponse
            method == "GET" && path == "/stats" -> statsResponse
            method == "POST" && path == "/action" -> actionResponse
            method == "POST" && path == "/scene" -> sceneResponse
            method == "POST" && path == "/upload" -> uploadResponse
            method == "POST" && path == "/open" -> openResponse
            method == "POST" && path == "/clipboard" -> clipboardResponse
            method == "POST" && path == "/schedules/skip" -> skipResponse
            else -> 404 to """{"ok":false,"error":"Not found"}"""
        }

        writeResponse(output, status, response)
    }

    private fun writeResponse(output: java.io.OutputStream, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ").append(status).append(if (status == 200) " OK" else " Error").append("\r\n")
            append("Content-Type: application/json; charset=utf-8\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(head.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun readLine(input: InputStream): String? {
        val line = StringBuilder()
        while (true) {
            val c = input.read()
            if (c == -1) return if (line.isEmpty()) null else line.toString()
            if (c == '\n'.code) return line.toString().trimEnd('\r')
            line.append(c.toChar())
        }
    }
}
