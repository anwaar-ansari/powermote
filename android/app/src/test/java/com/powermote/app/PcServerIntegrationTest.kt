package com.powermote.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Talks to the real pc/pc_server.py using the app's own [PcClient].
 * Skipped automatically when Python or the server script is not available.
 * The server runs with --dry-run, so no real power action, clipboard write or
 * browser launch is ever executed; uploads go to a temp folder.
 */
class PcServerIntegrationTest {

    @Test
    fun appClientWorksAgainstRealPythonServer() {
        val script = listOf(File("../../pc/pc_server.py"), File("../pc/pc_server.py"))
            .firstOrNull { it.isFile }
        assumeTrue("pc_server.py not found next to the Android project", script != null)
        val python = findPython()
        assumeTrue("Python 3 is not installed on this machine", python != null)

        val port = ServerSocket(0).use { it.localPort }
        val config = File.createTempFile("powermote-config", ".json").apply { deleteOnExit() }
        val uploadDir = File(config.parentFile, "powermote-test-uploads-${System.nanoTime()}")
        val uploadConfig = JSONObject()
            .put("token", "integration-token")
            .put("uploadDir", uploadDir.absolutePath.replace('\\', '/'))
            .put("webhookKey", "integration-hook-key-123")
            .put("commands", JSONObject().put("Mute", "echo muted").put("Open Notes", "notepad.exe"))
            .put(
                "scenes",
                JSONArray().put(
                    JSONObject()
                        .put("id", "movie")
                        .put("label", "Movie night")
                        .put("steps", JSONArray().put("lock").put("monitoroff")),
                ),
            )
            .put(
                "schedules",
                JSONArray().put(
                    JSONObject()
                        .put("id", "night")
                        .put("label", "Nightly")
                        .put("at", "23:30")
                        .put("days", "daily")
                        .put("action", "sleep"),
                ),
            )
        config.writeText(uploadConfig.toString())

        val log = File.createTempFile("powermote-server", ".log").apply { deleteOnExit() }
        val process = ProcessBuilder(
            python!!.absolutePath,
            script!!.absolutePath,
            "--config", config.absolutePath,
            "--port", port.toString(),
            "--token", "integration-token",
            "--dry-run",
        )
            .redirectErrorStream(true)
            .redirectOutput(log)
            .start()

        try {
            val target = PcTarget("127.0.0.1", port, "integration-token")
            waitUntilServerIsReady(process, target, log)

            // -- ping: versions, custom buttons, schedules, actions ---------------------------
            val ping = PcClient.ping(target)
            assertTrue("ping failed: $ping", ping is PcResult.Ok)
            ping as PcResult.Ok
            assertFalse("hostname missing: $ping", ping.info.hostname.isNullOrBlank())
            assertFalse("os missing: $ping", ping.info.os.isNullOrBlank())
            assertEquals(3, ping.info.apiVersion)
            assertFalse(ping.info.isOutdated)
            assertFalse("serverVersion missing", ping.info.serverVersion.isNullOrBlank())
            // Config JSON is unordered, so compare the custom buttons as a set.
            assertEquals(setOf("Mute", "Open Notes"), ping.info.customActions.toSet())
            assertEquals(listOf(PcScene("movie", "Movie night", listOf("lock", "monitoroff"))), ping.info.scenes)
            // Uptime is reported on Windows and Linux (not on macOS).
            if (ping.info.os?.startsWith("Darwin") != true) {
                assertTrue("uptime missing from ping", (ping.info.uptimeSeconds ?: 0L) > 0L)
            }
            assertTrue("sleep missing from actions: ${ping.info.actions}", "sleep" in ping.info.actions)
            assertTrue("media_play_pause missing from actions: ${ping.info.actions}", "media_play_pause" in ping.info.actions)
            assertNull(ping.scheduledForMs)
            assertEquals(1, ping.info.schedules.size)
            val night = ping.info.schedules.single()
            assertEquals("night", night.id)
            assertEquals("Nightly", night.label)
            assertEquals("sleep", night.action)
            assertEquals("23:30", night.at)
            assertEquals("daily", night.days)
            assertTrue("nextRunAt should be in the future", night.nextRunAtMs > System.currentTimeMillis())

            // -- skipping a schedule moves its next run ---------------------------------------
            val skipped = PcClient.skipSchedule(target, "night")
            assertTrue("skip schedule failed: $skipped", skipped is PcResult.Ok)
            val afterSkip = PcClient.ping(target) as PcResult.Ok
            val nightAfter = afterSkip.info.schedules.single()
            assertTrue(
                "nextRunAt should move by about a day: ${night.nextRunAtMs} -> ${nightAfter.nextRunAtMs}",
                nightAfter.nextRunAtMs - night.nextRunAtMs in 82_000_000L..90_000_000L,
            )
            val badSkip = PcClient.skipSchedule(target, "nope")
            assertTrue("unknown schedule should fail: $badSkip", badSkip is PcResult.Error)

            val wrongToken = PcClient.ping(target.copy(token = "nope"))
            assertTrue("wrong token should fail: $wrongToken", wrongToken is PcResult.Error)

            // -- pairing code from the localhost status page exchanges for the token ---------
            val statusPage = httpGet("http://127.0.0.1:$port/")
            assertTrue("status page should show the token", statusPage.contains("integration-token"))
            assertTrue("status page should list the schedule", statusPage.contains("Nightly"))
            assertTrue("status page should list the scene", statusPage.contains("Movie night"))
            assertTrue("status page should show the server version", statusPage.contains("1.4"))
            val pairCode = Regex("<strong class=\"quick-code\">(\\d{6})</strong>").find(statusPage)?.groupValues?.get(1)
            assertNotNull("pairing code not found on the status page", pairCode)

            val badPair = PcClient.pair("127.0.0.1", port, if (pairCode == "000000") "000001" else "000000")
            assertTrue("wrong pairing code should fail: $badPair", badPair is PcResult.Error)

            val paired = PcClient.pair("127.0.0.1", port, pairCode!!)
            assertTrue("pairing failed: $paired", paired is PcResult.Ok)
            paired as PcResult.Ok
            assertEquals("integration-token", paired.info.token)
            assertEquals(ping.info.hostname, paired.info.hostname)
            assertEquals(3, paired.info.apiVersion)
            assertFalse("no MAC reported by the server", paired.info.mac.isNullOrBlank())

            // -- every confirmed action and every media key is accepted (dry-run) -------------
            for (action in PcAction.entries) {
                val result = PcClient.send(target, action)
                assertTrue("$action failed: $result", result is PcResult.Ok)
            }
            for (key in MediaKey.entries) {
                val result = PcClient.sendMedia(target, key)
                assertTrue("media $key failed: $result", result is PcResult.Ok)
            }

            // -- custom buttons from the config file ------------------------------------------
            val custom = PcClient.sendCustom(target, "Mute")
            assertTrue("custom button failed: $custom", custom is PcResult.Ok)
            val unknownCustom = PcClient.sendCustom(target, "Format disk")
            assertTrue("unknown custom button should fail: $unknownCustom", unknownCustom is PcResult.Error)

            // -- scene run: steps are scheduled in order (dry-run) ---------------------------
            val scene = PcClient.runScene(target, "movie")
            assertEquals(PcResult.Ok("Running scene: Movie night"), scene)
            waitForLog(log, "Request from 127.0.0.1: scene movie (lock -> monitoroff)")
            val unknownScene = PcClient.runScene(target, "nope")
            assertTrue("unknown scene should fail: $unknownScene", unknownScene is PcResult.Error)

            // -- webhook (key in query, for IFTTT / Home Assistant) --------------------------
            val webhookUrl = "http://127.0.0.1:$port/webhook?key=integration-hook-key-123&action=volume_mute"
            val (hookStatus, hookBody) = httpGetStatus(webhookUrl)
            assertEquals(200, hookStatus)
            assertTrue(hookBody.contains("\"ok\": true") || hookBody.contains("\"ok\":true"))
            waitForLog(log, "Request from 127.0.0.1: webhook volume_mute")
            val (badHookStatus, _) = httpGetStatus("http://127.0.0.1:$port/webhook?key=wrong&action=volume_mute")
            assertEquals(403, badHookStatus)

            // -- Send to PC: clipboard + open link (dry-run, nothing really happens) ----------
            val clip = PcClient.setClipboard(target, "hello from the integration test")
            assertTrue("clipboard failed: $clip", clip is PcResult.Ok)
            waitForLog(log, "[dry-run] Would copy to clipboard:")

            val opened = PcClient.openUrl(target, "https://example.com/powermote")
            assertTrue("open link failed: $opened", opened is PcResult.Ok)
            waitForLog(log, "[dry-run] Would open: https://example.com/powermote")
            val badUrl = PcClient.openUrl(target, "file:///C:/Windows/win.ini")
            assertTrue("file:// URLs should be rejected: $badUrl", badUrl is PcResult.Error)

            // -- file drop into the temp upload folder ----------------------------------------
            val localFile = File.createTempFile("powermote-upload", ".txt").apply { deleteOnExit() }
            localFile.writeText("integration upload bytes")
            val uploaded = PcClient.uploadFile(target, "integration test.txt", localFile)
            assertTrue("upload failed: $uploaded", uploaded is PcResult.Ok)
            uploaded as PcResult.Ok
            assertTrue(uploaded.message, uploaded.message.contains("integration test.txt"))
            val savedOnPc = File(uploadDir, "integration test.txt")
            assertTrue("uploaded file missing at $savedOnPc", savedOnPc.isFile)
            assertEquals("integration upload bytes", savedOnPc.readText())

            // -- PC stats ---------------------------------------------------------------------
            val statsResult = PcClient.stats(target)
            assertTrue("stats failed: $statsResult", statsResult is PcResult.Ok)
            val stats = (statsResult as PcResult.Ok).stats
            assertNotNull("stats missing", stats)
            assertEquals(ping.info.hostname, stats?.hostname)
            assertNotNull("lastAction missing", stats?.lastAction)
            if (ping.info.os?.startsWith("Darwin") != true) {
                assertNotNull("uptime missing", stats?.uptimeSeconds)
            }
            assertNotNull("disk stats missing", stats?.diskTotalGb)

            // -- delayed actions for any power action, pending state and cancel ---------------
            val scheduled = PcClient.send(target, PcAction.SHUTDOWN, delaySeconds = 1800)
            assertTrue("delayed shutdown failed: $scheduled", scheduled is PcResult.Ok)
            scheduled as PcResult.Ok
            val runAt = scheduled.scheduledForMs
            assertNotNull("scheduledFor missing", runAt)
            assertTrue("scheduledFor should be in the future", runAt!! > System.currentTimeMillis() + 1700_000L)

            val pingWhilePending = PcClient.ping(target) as PcResult.Ok
            assertEquals("shutdown", pingWhilePending.info.pending?.action)
            assertTrue(
                "pending time differs too much: ${pingWhilePending.info.pending?.runAtMs} vs $runAt",
                kotlin.math.abs((pingWhilePending.info.pending?.runAtMs ?: 0L) - runAt) < 2000L,
            )

            val cancelled = PcClient.cancelPending(target)
            assertTrue("cancel failed: $cancelled", cancelled is PcResult.Ok)
            assertNull("pending should be cleared", (PcClient.ping(target) as PcResult.Ok).info.pending)

            // -- server log: dry-run recorded the commands, nothing was executed ---------------
            waitForLog(log, "[dry-run] Would run: echo muted")
            assertTrue(logText(log).contains("Schedule") || nightAfter.nextRunAtMs != night.nextRunAtMs)
            assertNotEquals("", logText(log))
        } finally {
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly()
            config.delete()
            log.delete()
            uploadDir.deleteRecursively()
        }
    }

    private fun httpGet(url: String): String = httpGetStatus(url).second

    private fun httpGetStatus(url: String): Pair<Int, String> {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 3000
        connection.readTimeout = 3000
        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            status to body
        } finally {
            connection.disconnect()
        }
    }

    private fun logText(log: File): String = runCatching { log.readText() }.getOrDefault("")

    private fun waitForLog(log: File, needle: String, timeoutMs: Long = 3000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (logText(log).contains(needle)) return
            Thread.sleep(50)
        }
        throw AssertionError("Timed out waiting for server log: $needle\n--- log ---\n${logText(log)}")
    }

    private fun waitUntilServerIsReady(process: Process, target: PcTarget, outputLog: File) {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive) {
                val output = logText(outputLog)
                throw AssertionError("pc_server.py exited early (exit code ${process.exitValue()}):\n$output")
            }
            if (PcClient.ping(target) is PcResult.Ok) return
            Thread.sleep(200)
        }
        throw AssertionError(
            "pc_server.py did not start listening on port ${target.port} in 30s:\n${logText(outputLog)}",
        )
    }

    private fun findPython(): File? {
        val candidates = listOf("python", "python3", "py")
        for (name in candidates) {
            try {
                val probe = ProcessBuilder(name, "--version").redirectErrorStream(true).start()
                val output = probe.inputStream.bufferedReader().readText()
                val finished = probe.waitFor(5, TimeUnit.SECONDS)
                if (finished && probe.exitValue() == 0 && output.contains("Python 3")) {
                    if (name == "py") return File("py")
                    val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)
                    val finder = ProcessBuilder(if (isWindows) "where" else "which", name).start()
                    val path = finder.inputStream.bufferedReader().readLine()?.trim()
                    finder.waitFor(5, TimeUnit.SECONDS)
                    if (!path.isNullOrBlank() && File(path).isFile) return File(path)
                }
            } catch (_: Exception) {
                // Try the next candidate.
            }
        }
        return null
    }
}
