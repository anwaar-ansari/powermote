#!/usr/bin/env python3
"""Tests for the PowerMote PC server (all actions run in dry-run mode)."""
from __future__ import annotations

import json
import socket
import tempfile
import threading
import time
import unittest
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime
from pathlib import Path
from unittest import mock

import pc_server

TOKEN = "test-token-123"
MAC = "AA:BB:CC:DD:EE:FF"


class ServerTestCase(unittest.TestCase):
    """Starts a dry-run server on a free port with an isolated config file."""

    dry_run = True

    def setUp(self) -> None:
        self.tempdir = tempfile.TemporaryDirectory()
        self.config_path = Path(self.tempdir.name) / "pc_server_config.json"
        self.logs: list[str] = []

        patches = [
            mock.patch.object(pc_server, "CONFIG_PATH", self.config_path),
            mock.patch.object(pc_server, "STATE_DIR", Path(self.tempdir.name)),
            mock.patch.object(pc_server, "log", side_effect=self.logs.append),
            mock.patch.object(pc_server, "ACTION_DELAY_SECONDS", 0.05),
            mock.patch.object(pc_server, "SCENE_STEP_DELAY", 0.02),
            mock.patch.object(pc_server, "LOOPBACK_CLIENTS", ("127.0.0.1", "::1", "::ffff:127.0.0.1")),
        ]
        for patch in patches:
            patch.start()
            self.addCleanup(patch.stop)

        self.server = pc_server.PowerServer(
            ("127.0.0.1", 0), TOKEN, dry_run=self.dry_run, mac=MAC, pair_code="123456"
        )
        self.port = self.server.server_address[1]
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.addCleanup(self._stop_server)

    def _stop_server(self) -> None:
        self.server.shutdown()
        self.server.shutdown_all()
        self.server.server_close()
        self.thread.join(timeout=2)
        self.tempdir.cleanup()

    # -- helpers ----------------------------------------------------------

    def request(self, method: str, path: str, *, token: str | None = TOKEN, body: object | None = None):
        """Returns (status, payload_or_text)."""
        data = None if body is None else (body if isinstance(body, bytes) else json.dumps(body).encode("utf-8"))
        req = urllib.request.Request(f"http://127.0.0.1:{self.port}{path}", data=data, method=method)
        if token is not None:
            req.add_header("X-Auth-Token", token)
        if data is not None:
            req.add_header("Content-Type", "application/json")
        try:
            with urllib.request.urlopen(req, timeout=4) as resp:
                text = resp.read().decode("utf-8")
                return resp.status, self._decode(resp.headers.get("Content-Type", ""), text)
        except urllib.error.HTTPError as err:
            text = err.read().decode("utf-8")
            return err.code, self._decode(err.headers.get("Content-Type", ""), text)

    @staticmethod
    def _decode(content_type: str, text: str):
        if content_type.startswith("application/json"):
            return json.loads(text)
        return text

    def write_config(self, config: dict) -> None:
        self.config_path.write_text(json.dumps(config), encoding="utf-8")

    def wait_for_log(self, needle: str, timeout: float = 2.0) -> list[str]:
        deadline = time.time() + timeout
        while time.time() < deadline:
            matches = [line for line in self.logs if needle in line]
            if matches:
                return matches
            time.sleep(0.02)
        return []


class PingTests(ServerTestCase):
    def test_ping_with_token_returns_pc_info(self) -> None:
        status, payload = self.request("GET", "/ping")
        self.assertEqual(status, 200)
        self.assertTrue(payload["ok"])
        self.assertEqual(payload["hostname"], socket.gethostname())
        self.assertEqual(payload["mac"], MAC)
        self.assertEqual(payload["apiVersion"], pc_server.API_VERSION)
        self.assertEqual(payload["serverVersion"], pc_server.SERVER_VERSION)
        self.assertEqual(payload["actions"], list(pc_server.IMMEDIATE_ACTIONS))
        self.assertEqual(payload["customActions"], [])
        self.assertEqual(payload["schedules"], [])
        self.assertEqual(payload["scenes"], [])
        self.assertIsNone(payload["pending"])
        self.assertNotIn("token", payload)
        if pc_server.platform.system() in ("Windows", "Linux"):
            self.assertGreater(payload.get("uptimeSeconds", 0), 0)

    def test_ping_without_token_is_rejected(self) -> None:
        status, payload = self.request("GET", "/ping", token=None)
        self.assertEqual(status, 401)
        self.assertFalse(payload["ok"])

    def test_ping_with_wrong_token_is_rejected(self) -> None:
        status, payload = self.request("GET", "/ping", token="nope")
        self.assertEqual(status, 401)
        self.assertFalse(payload["ok"])


class ActionTests(ServerTestCase):
    def test_each_immediate_action_is_accepted_and_scheduled_in_dry_run(self) -> None:
        for action in pc_server.IMMEDIATE_ACTIONS:
            with self.subTest(action=action):
                self.logs.clear()
                status, payload = self.request("POST", "/action", body={"action": action})
                self.assertEqual(status, 200)
                self.assertEqual(payload, {"ok": True, "action": action})

                self.assertTrue(self.wait_for_log(f"Request from 127.0.0.1: {action}"))
                self.assertTrue(self.wait_for_log("[dry-run] Would run:"))

    def test_action_requires_token(self) -> None:
        status, _ = self.request("POST", "/action", token=None, body={"action": "sleep"})
        self.assertEqual(status, 401)
        time.sleep(0.15)
        self.assertFalse(any("Request from" in line for line in self.logs))

    def test_action_rejects_wrong_token(self) -> None:
        status, _ = self.request("POST", "/action", token="wrong", body={"action": "shutdown"})
        self.assertEqual(status, 401)
        time.sleep(0.15)
        self.assertFalse(any("Request from" in line for line in self.logs))

    def test_unknown_action_is_rejected(self) -> None:
        status, payload = self.request("POST", "/action", body={"action": "format-disk"})
        self.assertEqual(status, 400)
        self.assertFalse(payload["ok"])
        self.assertIn("Unknown action", payload["error"])
        time.sleep(0.15)
        self.assertFalse(any("Request from" in line for line in self.logs))

    def test_malformed_body_is_rejected(self) -> None:
        status, payload = self.request("POST", "/action", body=b"not json")
        self.assertEqual(status, 400)
        self.assertFalse(payload["ok"])

    def test_empty_body_is_rejected(self) -> None:
        status, payload = self.request("POST", "/action", body=b"")
        self.assertEqual(status, 400)
        self.assertFalse(payload["ok"])

    def test_non_object_body_is_rejected(self) -> None:
        status, payload = self.request("POST", "/action", body=b"[1, 2]")
        self.assertEqual(status, 400)
        self.assertFalse(payload["ok"])

    def test_action_name_is_case_insensitive(self) -> None:
        status, payload = self.request("POST", "/action", body={"action": "  RESTART "})
        self.assertEqual(status, 200)
        self.assertEqual(payload["action"], "restart")

    def test_unknown_paths_return_404(self) -> None:
        for method, path in (("GET", "/nope"), ("GET", "/action"), ("POST", "/ping"), ("POST", "/nope")):
            with self.subTest(method=method, path=path):
                status, payload = self.request(method, path, body={"action": "sleep"} if method == "POST" else None)
                self.assertEqual(status, 404)
                self.assertFalse(payload["ok"])


class SleepTimerTests(ServerTestCase):
    def test_delayed_sleep_returns_scheduled_time_and_shows_as_pending(self) -> None:
        before_ms = time.time() * 1000
        status, payload = self.request("POST", "/action", body={"action": "sleep", "delaySeconds": 1800})
        self.assertEqual(status, 200)
        self.assertTrue(payload["ok"])
        self.assertEqual(payload["action"], "sleep")
        scheduled_for = payload["scheduledFor"]
        self.assertGreaterEqual(scheduled_for, before_ms + 1800 * 1000 - 1000)
        self.assertLessEqual(scheduled_for, time.time() * 1000 + 1800 * 1000 + 1000)

        _, ping = self.request("GET", "/ping")
        self.assertIsNotNone(ping["pending"])
        self.assertEqual(ping["pending"]["action"], "sleep")
        self.assertAlmostEqual(ping["pending"]["runAt"], scheduled_for, delta=1500)

    def test_cancel_clears_pending_and_logs_cancel(self) -> None:
        self.request("POST", "/action", body={"action": "sleep", "delaySeconds": 1800})
        status, payload = self.request("POST", "/action", body={"action": "cancel"})
        self.assertEqual(status, 200)
        self.assertEqual(payload, {"ok": True, "action": "cancel"})

        _, ping = self.request("GET", "/ping")
        self.assertIsNone(ping["pending"])
        self.assertTrue(self.wait_for_log("Request from 127.0.0.1: cancel"))
        self.assertTrue(self.wait_for_log("Would run: shutdown /a", timeout=1.0) or pc_server.platform.system() != "Windows")

    def test_cancel_without_pending_is_still_ok(self) -> None:
        status, payload = self.request("POST", "/action", body={"action": "cancel"})
        self.assertEqual(status, 200)
        self.assertTrue(payload["ok"])

    def test_invalid_delay_values_are_rejected(self) -> None:
        for delay in (0, -5, 90000, "soon", True):
            with self.subTest(delay=delay):
                status, payload = self.request("POST", "/action", body={"action": "sleep", "delaySeconds": delay})
                self.assertEqual(status, 400)
                self.assertFalse(payload["ok"])
        _, ping = self.request("GET", "/ping")
        self.assertIsNone(ping["pending"])

    def test_only_power_actions_can_be_delayed(self) -> None:
        for action in ("lock", "monitoroff", "signout", "volume_mute", "media_next"):
            with self.subTest(action=action):
                status, payload = self.request("POST", "/action", body={"action": action, "delaySeconds": 60})
                self.assertEqual(status, 400)
                self.assertIn("can be delayed", payload["error"])

        status, payload = self.request("POST", "/action", body={"action": "shutdown", "delaySeconds": 60})
        self.assertEqual(status, 200)
        self.assertEqual(payload["action"], "shutdown")
        self.assertIn("scheduledFor", payload)
        _, ping = self.request("GET", "/ping")
        self.assertEqual(ping["pending"]["action"], "shutdown")
        status, _ = self.request("POST", "/action", body={"action": "cancel"})
        self.assertEqual(status, 200)
        _, ping = self.request("GET", "/ping")
        self.assertIsNone(ping["pending"])

    def test_pending_action_fires_and_clears_itself(self) -> None:
        self.server.schedule_pending("sleep", 0.08, "127.0.0.1")
        self.assertIsNotNone(self.server.pending_info())
        self.assertTrue(self.wait_for_log("[dry-run] Would run:", timeout=2.0))
        time.sleep(0.1)
        self.assertIsNone(self.server.pending_info())

    def test_scheduling_twice_replaces_the_first_timer(self) -> None:
        self.server.schedule_pending("sleep", 0.08, "127.0.0.1")
        self.server.schedule_pending("sleep", 0.15, "127.0.0.1")
        time.sleep(0.35)
        runs = [line for line in self.logs if "Would run:" in line]
        self.assertEqual(len(runs), 1)
        self.assertIsNone(self.server.pending_info())

    def test_pending_timer_survives_a_handoff(self) -> None:
        self.server.schedule_pending("sleep", 0.35, "127.0.0.1")
        before = self.server.pending_info()
        self.assertIsNotNone(before)

        # The boot server stops (as the supervisor makes it during a hand-off);
        # the successor on the same state directory resumes the same timer.
        self.server.shutdown_all()
        self.assertIsNone(self.server.pending_info())
        self.logs.clear()
        successor = pc_server.PowerServer(("127.0.0.1", 0), TOKEN, dry_run=True, mac=MAC, pair_code="123456")
        self.addCleanup(successor.server_close)
        self.addCleanup(successor.shutdown_all)
        restored = successor.pending_info()
        self.assertIsNotNone(restored)
        self.assertEqual("sleep", restored["action"])
        self.assertEqual(before["runAt"], restored["runAt"])
        self.assertTrue(self.wait_for_log("[dry-run] Would run:", timeout=2.0))
        time.sleep(0.1)
        self.assertIsNone(successor.pending_info())
        self.assertFalse((Path(self.tempdir.name) / pc_server.PENDING_STATE_FILE).exists())

    def test_cancel_removes_persisted_pending_action(self) -> None:
        self.request("POST", "/action", body={"action": "shutdown", "delaySeconds": 600})
        state = Path(self.tempdir.name) / pc_server.PENDING_STATE_FILE
        deadline = time.time() + 1.0
        while not state.exists() and time.time() < deadline:
            time.sleep(0.01)
        self.assertTrue(state.exists())
        self.request("POST", "/action", body={"action": "cancel"})
        deadline = time.time() + 1.0
        while state.exists() and time.time() < deadline:
            time.sleep(0.01)
        self.assertFalse(state.exists())
        successor = pc_server.PowerServer(("127.0.0.1", 0), TOKEN, dry_run=True, mac=MAC, pair_code="123456")
        self.addCleanup(successor.server_close)
        self.assertIsNone(successor.pending_info())

    def test_far_expired_pending_state_is_discarded(self) -> None:
        state = Path(self.tempdir.name) / pc_server.PENDING_STATE_FILE
        state.write_text(
            json.dumps(
                {"action": "sleep", "runAt": time.time() - pc_server.PENDING_RESTORE_GRACE_SECONDS - 60}
            ),
            encoding="utf-8",
        )
        successor = pc_server.PowerServer(("127.0.0.1", 0), TOKEN, dry_run=True, mac=MAC, pair_code="123456")
        self.addCleanup(successor.server_close)
        self.addCleanup(successor.shutdown_all)
        self.assertIsNone(successor.pending_info())
        self.assertFalse(state.exists())

    def test_invalid_pending_state_is_ignored(self) -> None:
        state = Path(self.tempdir.name) / pc_server.PENDING_STATE_FILE
        state.write_text(json.dumps({"action": "format-disk", "runAt": time.time() + 30}), encoding="utf-8")
        successor = pc_server.PowerServer(("127.0.0.1", 0), TOKEN, dry_run=True, mac=MAC, pair_code="123456")
        self.addCleanup(successor.server_close)
        self.assertIsNone(successor.pending_info())
        self.assertFalse(state.exists())


class CustomButtonTests(ServerTestCase):
    def test_custom_buttons_come_from_config_and_can_be_run(self) -> None:
        self.write_config(
            {
                "token": TOKEN,
                "commands": {
                    "Mute": "echo muted",
                    "  Open Notes ": "notepad.exe",
                    "Empty": "   ",
                    "": "ignored",
                    "Bad": 5,
                },
            }
        )
        _, ping = self.request("GET", "/ping")
        self.assertEqual(ping["customActions"], ["Mute", "Open Notes"])

        self.logs.clear()
        status, payload = self.request("POST", "/action", body={"action": "custom", "name": "Mute"})
        self.assertEqual(status, 200)
        self.assertEqual(payload, {"ok": True, "action": "custom", "name": "Mute"})
        self.assertTrue(self.wait_for_log("Request from 127.0.0.1: custom:Mute"))
        self.assertTrue(self.wait_for_log("[dry-run] Would run: echo muted"))

    def test_unknown_custom_button_is_rejected(self) -> None:
        self.write_config({"token": TOKEN, "commands": {"Mute": "echo muted"}})
        status, payload = self.request("POST", "/action", body={"action": "custom", "name": "Format"})
        self.assertEqual(status, 400)
        self.assertIn("Unknown custom button", payload["error"])
        time.sleep(0.15)
        self.assertFalse(any("Would run:" in line for line in self.logs))

    def test_custom_button_requires_token(self) -> None:
        self.write_config({"token": TOKEN, "commands": {"Mute": "echo muted"}})
        status, _ = self.request("POST", "/action", token="bad", body={"action": "custom", "name": "Mute"})
        self.assertEqual(status, 401)

    def test_config_is_reloaded_without_restart(self) -> None:
        _, ping = self.request("GET", "/ping")
        self.assertEqual(ping["customActions"], [])
        self.write_config({"token": TOKEN, "commands": {"Mute": "echo muted"}})
        _, ping = self.request("GET", "/ping")
        self.assertEqual(ping["customActions"], ["Mute"])

    def test_non_dict_commands_are_ignored(self) -> None:
        self.write_config({"token": TOKEN, "commands": ["Mute"]})
        _, ping = self.request("GET", "/ping")
        self.assertEqual(ping["customActions"], [])


class PairingTests(ServerTestCase):
    def test_correct_code_returns_token_and_pc_info(self) -> None:
        self.write_config({"token": TOKEN, "commands": {"Mute": "echo muted"}})
        status, payload = self.request("POST", "/pair", token=None, body={"code": "123456"})
        self.assertEqual(status, 200)
        self.assertTrue(payload["ok"])
        self.assertEqual(payload["token"], TOKEN)
        self.assertEqual(payload["hostname"], socket.gethostname())
        self.assertEqual(payload["mac"], MAC)
        self.assertEqual(payload["customActions"], ["Mute"])
        self.assertEqual(payload["message"], "Paired")
        self.assertTrue(any("Paired with 127.0.0.1" in line for line in self.logs))

    def test_wrong_code_is_rejected(self) -> None:
        status, payload = self.request("POST", "/pair", token=None, body={"code": "000000"})
        self.assertEqual(status, 401)
        self.assertFalse(payload["ok"])
        self.assertIn("Wrong pairing code", payload["error"])
        self.assertNotIn("token", payload)

    def test_empty_code_is_rejected(self) -> None:
        status, payload = self.request("POST", "/pair", token=None, body={"code": ""})
        self.assertEqual(status, 401)
        self.assertFalse(payload["ok"])

    def test_success_resets_the_failure_counter(self) -> None:
        for _ in range(pc_server.PAIR_MAX_FAILURES - 1):
            self.request("POST", "/pair", token=None, body={"code": "000000"})
        status, _ = self.request("POST", "/pair", token=None, body={"code": "123456"})
        self.assertEqual(status, 200)
        # Counter was reset, so another wrong attempt is still a plain 401 (not 429).
        status, _ = self.request("POST", "/pair", token=None, body={"code": "000000"})
        self.assertEqual(status, 401)

    def test_too_many_wrong_codes_locks_pairing(self) -> None:
        with mock.patch.object(pc_server, "PAIR_LOCKOUT_SECONDS", 600):
            for _ in range(pc_server.PAIR_MAX_FAILURES):
                status, _ = self.request("POST", "/pair", token=None, body={"code": "000000"})
                self.assertEqual(status, 401)
            status, payload = self.request("POST", "/pair", token=None, body={"code": "123456"})
            self.assertEqual(status, 429)
            self.assertIn("Too many wrong codes", payload["error"])
            self.assertNotIn("token", payload)

            # Once the lockout passes, the right code works again.
            self.server.pair_locked_until = time.time() - 1
            status, payload = self.request("POST", "/pair", token=None, body={"code": "123456"})
            self.assertEqual(status, 200)
            self.assertEqual(payload["token"], TOKEN)

    def test_pair_rejects_malformed_body(self) -> None:
        status, payload = self.request("POST", "/pair", token=None, body=b"nope")
        self.assertEqual(status, 400)
        self.assertFalse(payload["ok"])


class StatusPageTests(ServerTestCase):
    def test_localhost_status_page_shows_token_and_pair_code(self) -> None:
        status, body = self.request("GET", "/", token=None)
        self.assertEqual(status, 200)
        self.assertIn("<html", body)
        self.assertIn("PowerMote is running", body)
        self.assertIn(TOKEN, body)
        self.assertIn("123456", body)
        self.assertIn(MAC, body)

    def test_status_page_is_hidden_from_non_loopback_clients(self) -> None:
        with mock.patch.object(pc_server, "LOOPBACK_CLIENTS", ("10.9.9.9",)):
            status, payload = self.request("GET", "/", token=None)
        self.assertEqual(status, 404)
        self.assertFalse(payload["ok"])
        self.assertNotIn(TOKEN, json.dumps(payload))


class DiscoveryTests(unittest.TestCase):
    def test_responder_answers_discovery_probe(self) -> None:
        probe = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        probe.bind(("127.0.0.1", 0))
        free_port = probe.getsockname()[1]
        probe.close()

        stop_event = threading.Event()
        with mock.patch.object(pc_server, "DISCOVERY_PORT", free_port), mock.patch.object(pc_server, "log"):
            responder = pc_server.DiscoveryResponder(8791, stop_event)
            self.assertTrue(responder.bind())
            responder.start()
            try:
                with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as client:
                    client.settimeout(2.0)
                    client.sendto(pc_server.DISCOVERY_MESSAGE, ("127.0.0.1", free_port))
                    data, _ = client.recvfrom(2048)
                payload = json.loads(data.decode("utf-8"))
                self.assertEqual(payload["service"], "powermote")
                self.assertEqual(payload["port"], 8791)
                self.assertEqual(payload["hostname"], socket.gethostname())
                self.assertIsInstance(payload["addresses"], list)
            finally:
                responder.stop()
                responder.join(timeout=2)

    def test_responder_ignores_other_datagrams(self) -> None:
        probe = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        probe.bind(("127.0.0.1", 0))
        free_port = probe.getsockname()[1]
        probe.close()

        stop_event = threading.Event()
        with mock.patch.object(pc_server, "DISCOVERY_PORT", free_port), mock.patch.object(pc_server, "log"):
            responder = pc_server.DiscoveryResponder(8791, stop_event)
            self.assertTrue(responder.bind())
            responder.start()
            try:
                with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as client:
                    client.settimeout(0.8)
                    client.sendto(b"hello?", ("127.0.0.1", free_port))
                    with self.assertRaises(socket.timeout):
                        client.recvfrom(2048)
            finally:
                responder.stop()
                responder.join(timeout=2)


class SceneTests(ServerTestCase):
    def test_load_scenes_validates_and_builds_ids(self) -> None:
        self.write_config(
            {
                "token": TOKEN,
                "scenes": [
                    {"label": "Movie night", "steps": [{"action": "lock"}, "monitoroff", "media_play_pause"]},
                    {"id": "movie", "steps": ["sleep", "bogus", {"action": "lock"}]},
                    {"id": "movie", "steps": ["sleep"]},
                    {"id": "empty", "steps": []},
                    {"id": "bad", "steps": ["format-disk", 5]},
                    "nope",
                ],
            }
        )
        scenes = pc_server.load_scenes()
        self.assertEqual(["scene-1", "movie", "movie-2"], [scene["id"] for scene in scenes])
        self.assertEqual("Movie night", scenes[0]["label"])
        self.assertEqual(["lock", "monitoroff", "media_play_pause"], scenes[0]["steps"])
        self.assertEqual(["sleep", "lock"], scenes[1]["steps"])
        self.assertEqual("Movie", scenes[1]["label"])

    def test_ping_lists_scenes(self) -> None:
        self.write_config(
            {"token": TOKEN, "scenes": [{"id": "movie", "label": "Movie night", "steps": ["lock", "monitoroff"]}]}
        )
        _, ping = self.request("GET", "/ping")
        self.assertEqual(
            [{"id": "movie", "label": "Movie night", "steps": ["lock", "monitoroff"]}],
            ping["scenes"],
        )

    def test_run_scene_replies_then_runs_steps_in_order(self) -> None:
        self.write_config(
            {
                "token": TOKEN,
                "scenes": [{"id": "movie", "label": "Movie night", "steps": ["lock", "monitoroff"]}],
            }
        )
        status, payload = self.request("POST", "/scene", body={"id": "movie"})
        self.assertEqual(status, 200)
        self.assertTrue(payload["ok"])
        self.assertEqual("scene", payload["action"])
        self.assertEqual("Movie night", payload["label"])
        self.assertEqual(["lock", "monitoroff"], payload["steps"])
        self.assertEqual("Running scene: Movie night", payload["message"])
        self.assertTrue(self.wait_for_log("Request from 127.0.0.1: scene movie (lock -> monitoroff)"))
        deadline = time.time() + 3
        while time.time() < deadline and len([line for line in self.logs if "Would run:" in line]) < 2:
            time.sleep(0.02)
        runs = [line for line in self.logs if "Would run:" in line]
        self.assertEqual(2, len(runs))
        expected_lock = " ".join(pc_server.build_command("lock") or [])
        expected_monitor = " ".join(pc_server.build_command("monitoroff") or [])
        self.assertTrue(runs[0].endswith(expected_lock), runs[0])
        self.assertTrue(runs[1].endswith(expected_monitor), runs[1])

    def test_unknown_scene_is_rejected(self) -> None:
        self.write_config({"token": TOKEN, "scenes": [{"id": "movie", "steps": ["lock"]}]})
        status, payload = self.request("POST", "/scene", body={"id": "nope"})
        self.assertEqual(status, 404)
        self.assertIn("No such scene", payload["error"])
        status, _ = self.request("POST", "/scene", token="bad", body={"id": "movie"})
        self.assertEqual(status, 401)

    def test_scene_steps_are_capped(self) -> None:
        self.write_config(
            {"token": TOKEN, "scenes": [{"id": "many", "steps": ["lock"] * (pc_server.MAX_SCENE_STEPS + 5)}]}
        )
        self.assertEqual(pc_server.MAX_SCENE_STEPS, len(pc_server.load_scenes()[0]["steps"]))


class WebhookTests(ServerTestCase):
    KEY = "hook-key-1234567890"

    def setUp(self) -> None:
        super().setUp()
        self.write_config({"token": TOKEN, "webhookKey": self.KEY})

    def webhook(self, query: str, method: str = "GET"):
        return self.request(method, f"/webhook?{query}", token=None)

    def test_get_webhook_runs_action(self) -> None:
        status, payload = self.webhook(f"key={self.KEY}&action=lock")
        self.assertEqual(status, 200)
        self.assertEqual({"ok": True, "action": "lock"}, payload)
        self.assertTrue(self.wait_for_log("Request from 127.0.0.1: webhook lock"))
        self.assertTrue(self.wait_for_log("[dry-run] Would run:"))

    def test_post_webhook_works_too(self) -> None:
        status, payload = self.webhook(f"key={self.KEY}&action=volume_mute", method="POST")
        self.assertEqual(status, 200)
        self.assertEqual("volume_mute", payload["action"])
        self.assertTrue(self.wait_for_log("Request from 127.0.0.1: webhook volume_mute"))

    def test_wrong_or_missing_key_is_rejected(self) -> None:
        for query in (f"key=wrong&action=lock", "action=lock", f"key={self.KEY}x&action=lock"):
            with self.subTest(query=query):
                status, payload = self.webhook(query)
                self.assertEqual(status, 403)
                self.assertFalse(payload["ok"])
        time.sleep(0.15)
        self.assertFalse(any("Would run:" in line for line in self.logs))

    def test_disabled_webhook_is_rejected(self) -> None:
        self.write_config({"token": TOKEN})
        status, payload = self.webhook(f"key={self.KEY}&action=lock")
        self.assertEqual(status, 403)
        self.assertIn("Webhook is disabled", payload["error"])

    def test_unknown_action_is_rejected(self) -> None:
        status, payload = self.webhook(f"key={self.KEY}&action=format-disk")
        self.assertEqual(status, 400)
        self.assertFalse(payload["ok"])

    def test_webhook_can_schedule_and_cancel(self) -> None:
        status, payload = self.webhook(f"key={self.KEY}&action=sleep&delaySeconds=1800")
        self.assertEqual(status, 200)
        self.assertEqual("sleep", payload["action"])
        self.assertIn("scheduledFor", payload)
        _, ping = self.request("GET", "/ping")
        self.assertEqual("sleep", ping["pending"]["action"])

        status, payload = self.webhook(f"key={self.KEY}&action=cancel")
        self.assertEqual(status, 200)
        _, ping = self.request("GET", "/ping")
        self.assertIsNone(ping["pending"])

        status, payload = self.webhook(f"key={self.KEY}&action=lock&delaySeconds=60")
        self.assertEqual(status, 400)
        self.assertIn("can be delayed", payload["error"])

    def test_webhook_rejects_bad_delay(self) -> None:
        for delay in ("0", "-5", "soon", "999999"):
            with self.subTest(delay=delay):
                status, payload = self.webhook(f"key={self.KEY}&action=sleep&delaySeconds={delay}")
                self.assertEqual(status, 400)


class HelperTests(unittest.TestCase):
    def test_every_action_builds_a_command_on_this_os(self) -> None:
        if pc_server.platform.system() not in ("Windows", "Linux", "Darwin"):
            self.skipTest("OS not covered by build_command tests")
        for action in pc_server.IMMEDIATE_ACTIONS:
            with self.subTest(action=action):
                command = pc_server.build_command(action)
                self.assertIsInstance(command, list)
                self.assertTrue(command)

    def test_unknown_action_has_no_command(self) -> None:
        self.assertIsNone(pc_server.build_command("self-destruct"))

    def test_cancel_command_on_windows(self) -> None:
        if pc_server.platform.system() == "Windows":
            self.assertEqual(pc_server.build_cancel_command(), ["shutdown.exe", "/a"])

    def test_monitor_off_command_is_valid_powershell_source(self) -> None:
        if pc_server.platform.system() != "Windows":
            self.skipTest("Windows only")
        command = pc_server.build_command("monitoroff")
        assert command is not None
        script = command[-1]
        self.assertIn("Add-Type", script)
        self.assertIn("SendMessage", script)
        self.assertIn("0xF170", script)
        # Compile the Add-Type declaration only (never calls SendMessage).
        declaration = script.rsplit(";", 1)[0]
        check = pc_server.subprocess.run(
            ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", declaration],
            capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(check.returncode, 0, check.stderr)

    def test_normalize_mac(self) -> None:
        self.assertEqual(pc_server.normalize_mac("aa-bb-cc-dd-ee-ff"), MAC)
        self.assertEqual(pc_server.normalize_mac("AA:BB:CC:DD:EE:FF"), MAC)
        self.assertEqual(pc_server.normalize_mac("aabbccddeeff"), MAC)
        self.assertIsNone(pc_server.normalize_mac("aa:bb:cc"))
        self.assertIsNone(pc_server.normalize_mac(None))
        self.assertIsNone(pc_server.normalize_mac("zz:bb:cc:dd:ee:ff"))

    def test_load_custom_commands_limits(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "config.json"
            commands = {f"cmd{i}": f"echo {i}" for i in range(pc_server.MAX_CUSTOM_ACTIONS + 10)}
            commands["x" * (pc_server.MAX_CUSTOM_NAME_LENGTH + 1)] = "echo too-long-name"
            path.write_text(json.dumps({"token": "t", "commands": commands}), encoding="utf-8")
            with mock.patch.object(pc_server, "CONFIG_PATH", path):
                loaded = pc_server.load_custom_commands()
            self.assertLessEqual(len(loaded), pc_server.MAX_CUSTOM_ACTIONS)
            self.assertNotIn("x" * (pc_server.MAX_CUSTOM_NAME_LENGTH + 1), loaded)


class SendToPcTests(ServerTestCase):
    dry_run = False

    def test_open_valid_url_replies_and_launches_browser(self) -> None:
        with mock.patch.object(pc_server, "open_url", return_value=(True, "")) as opened:
            status, payload = self.request("POST", "/open", body={"url": "https://example.com/watch?v=1"})
            self.assertEqual(status, 200)
            self.assertTrue(payload["ok"])
            self.assertEqual(payload["url"], "https://example.com/watch?v=1")
            self.assertTrue(self.wait_for_log("Request from 127.0.0.1: open https://example.com/watch?v=1"))
            deadline = time.time() + 2
            while time.time() < deadline and not opened.called:
                time.sleep(0.02)
            opened.assert_called_once_with("https://example.com/watch?v=1")

    def test_open_rejects_other_schemes_and_junk(self) -> None:
        bad_urls = (
            "file:///C:/Windows/System32/cmd.exe",
            "javascript:alert(1)",
            "ftp://example.com/file",
            "not a url",
            "",
            "https://exa mple.com",
            "https://example.com/\"quote",
            "https://example.com/" + "a" * 3000,
        )
        for url in bad_urls:
            with self.subTest(url=url[:40]):
                status, payload = self.request("POST", "/open", body={"url": url})
                self.assertEqual(status, 400)
                self.assertFalse(payload["ok"])

    def test_open_requires_token(self) -> None:
        status, _ = self.request("POST", "/open", token="bad", body={"url": "https://example.com"})
        self.assertEqual(status, 401)

    def test_open_failure_is_logged(self) -> None:
        with mock.patch.object(pc_server, "open_url", return_value=(False, "boom")):
            status, _ = self.request("POST", "/open", body={"url": "https://example.com"})
            self.assertEqual(status, 200)
            self.assertTrue(self.wait_for_log("Could not open link: boom"))

    def test_clipboard_sets_text(self) -> None:
        with mock.patch.object(pc_server, "set_clipboard", return_value=(True, "")) as clipboard:
            status, payload = self.request("POST", "/clipboard", body={"text": "hello from the phone\nsecond line"})
            self.assertEqual(status, 200)
            self.assertEqual(payload["message"], "Copied to your PC's clipboard.")
            clipboard.assert_called_once_with("hello from the phone\nsecond line")
            self.assertTrue(self.wait_for_log("Request from 127.0.0.1: clipboard (32 chars)"))

    def test_clipboard_validation(self) -> None:
        with mock.patch.object(pc_server, "set_clipboard", return_value=(True, "")) as clipboard:
            for text in ("", "   ", 12, None):
                with self.subTest(text=text):
                    status, payload = self.request("POST", "/clipboard", body={"text": text})
                    self.assertEqual(status, 400)
                    self.assertFalse(payload["ok"])
            status, _ = self.request(
                "POST", "/clipboard", body={"text": "x" * (pc_server.MAX_CLIPBOARD_CHARS + 1)}
            )
            self.assertEqual(status, 400)
            clipboard.assert_not_called()

    def test_clipboard_failure_is_reported(self) -> None:
        with mock.patch.object(pc_server, "set_clipboard", return_value=(False, "no clipboard here")):
            status, payload = self.request("POST", "/clipboard", body={"text": "hi"})
            self.assertEqual(status, 500)
            self.assertIn("no clipboard here", payload["error"])

    def test_clipboard_requires_token(self) -> None:
        status, _ = self.request("POST", "/clipboard", token=None, body={"text": "hi"})
        self.assertEqual(status, 401)

    def test_sanitize_filename(self) -> None:
        self.assertEqual("evil.txt", pc_server.sanitize_filename("../../evil.txt"))
        self.assertEqual("evil.txt", pc_server.sanitize_filename("..\\..\\evil.txt"))
        self.assertEqual("photo.jpg", pc_server.sanitize_filename("  pho<>to.jpg  "))
        self.assertEqual("file", pc_server.sanitize_filename("..."))
        self.assertEqual("_CON", pc_server.sanitize_filename("CON"))
        long_name = pc_server.sanitize_filename("x" * 300 + ".txt")
        self.assertLessEqual(len(long_name), 120)
        self.assertTrue(long_name.endswith(".txt"))


class DryRunSendTests(ServerTestCase):
    def test_dry_run_does_not_touch_clipboard_or_browser(self) -> None:
        with mock.patch.object(pc_server, "set_clipboard", return_value=(True, "")) as clipboard, \
                mock.patch.object(pc_server, "open_url", return_value=(True, "")) as opened:
            status, payload = self.request("POST", "/clipboard", body={"text": "dry run text"})
            self.assertEqual(status, 200)
            self.assertEqual("Copied to your PC's clipboard.", payload["message"])
            status, payload = self.request("POST", "/open", body={"url": "https://example.com/dry"})
            self.assertEqual(status, 200)
            self.assertTrue(self.wait_for_log("Request from 127.0.0.1: open https://example.com/dry"))
            self.assertTrue(self.wait_for_log("[dry-run] Would open: https://example.com/dry"))
            self.assertTrue(self.wait_for_log("[dry-run] Would copy to clipboard: 'dry run text'"))
            time.sleep(0.2)
            clipboard.assert_not_called()
            opened.assert_not_called()


class UploadTests(ServerTestCase):
    def setUp(self) -> None:
        super().setUp()
        self.upload_dir = Path(self.tempdir.name) / "uploads"
        patcher = mock.patch.object(pc_server, "upload_directory", return_value=self.upload_dir)
        patcher.start()
        self.addCleanup(patcher.stop)

    def upload(self, name: str, data: bytes, token: str | None = TOKEN):
        path = "/upload?name=" + urllib.parse.quote(name)
        return self.request("POST", path, token=token, body=data)

    def test_upload_saves_file_with_exact_bytes(self) -> None:
        data = b"hello power mote\n" + bytes(range(256)) * 10
        status, payload = self.upload("note.bin", data)
        self.assertEqual(status, 200)
        self.assertTrue(payload["ok"])
        self.assertEqual("note.bin", payload["name"])
        self.assertEqual(len(data), payload["size"])
        saved = self.upload_dir / "note.bin"
        self.assertEqual(saved.resolve(), Path(payload["path"]).resolve())
        self.assertEqual(data, saved.read_bytes())
        self.assertTrue(self.wait_for_log("Uploaded note.bin"))

    def test_upload_sanitizes_name_and_stays_in_folder(self) -> None:
        status, payload = self.upload("..\\..\\evil?.txt", b"data")
        self.assertEqual(status, 200)
        self.assertEqual("evil.txt", payload["name"])
        self.assertEqual(self.upload_dir.resolve(), Path(payload["path"]).parent.resolve())
        self.assertTrue((self.upload_dir / "evil.txt").is_file())
        self.assertFalse((Path(self.tempdir.name).parent / "evil.txt").exists())

    def test_duplicate_names_get_a_counter(self) -> None:
        for _ in range(3):
            status, _ = self.upload("photo.jpg", b"jpg")
            self.assertEqual(status, 200)
        self.assertEqual(["photo (1).jpg", "photo (2).jpg", "photo.jpg"], sorted(p.name for p in self.upload_dir.iterdir()))

    def test_upload_too_large_is_rejected(self) -> None:
        with mock.patch.object(pc_server, "MAX_UPLOAD_BYTES", 10):
            status, payload = self.upload("big.bin", b"x" * 20)
        self.assertEqual(status, 413)
        self.assertIn("too large", payload["error"])
        self.assertFalse(self.upload_dir.exists() and any(self.upload_dir.iterdir()))

    def test_upload_requires_token(self) -> None:
        status, _ = self.upload("x.txt", b"data", token=None)
        self.assertEqual(status, 401)
        self.assertFalse(self.upload_dir.exists() and any(self.upload_dir.iterdir()))

    def test_upload_requires_a_body(self) -> None:
        status, payload = self.upload("empty.txt", b"")
        self.assertEqual(status, 400)
        self.assertFalse(payload["ok"])

    def test_upload_name_defaults_to_file(self) -> None:
        status, payload = self.request("POST", "/upload", token=TOKEN, body=b"abc")
        self.assertEqual(status, 200)
        self.assertEqual("file", payload["name"])


class StatsTests(ServerTestCase):
    def test_stats_returns_basic_fields(self) -> None:
        status, stats = self.request("GET", "/stats")
        self.assertEqual(status, 200)
        self.assertTrue(stats["ok"])
        self.assertEqual(stats["hostname"], socket.gethostname())
        self.assertIn("os", stats)
        self.assertIsInstance(stats["user"], str)
        self.assertIn("lastAction", stats)
        if pc_server.platform.system() == "Windows":
            self.assertGreater(stats.get("uptimeSeconds", 0), 0)
            self.assertGreater(stats.get("memTotalMb", 0), 0)
            self.assertGreaterEqual(stats.get("cpuPercent", -1), 0)
        self.assertGreater(stats.get("diskTotalGb", 0), 0)
        self.assertGreaterEqual(stats.get("diskFreeGb", 0), 0)

    def test_stats_requires_token(self) -> None:
        status, _ = self.request("GET", "/stats", token=None)
        self.assertEqual(status, 401)

    def test_stats_records_last_action(self) -> None:
        status, payload = self.request("POST", "/action", body={"action": "lock"})
        self.assertEqual(status, 200)
        deadline = time.time() + 2
        last = None
        while time.time() < deadline:
            _, stats = self.request("GET", "/stats")
            last = stats["lastAction"]
            if last:
                break
            time.sleep(0.02)
        self.assertEqual("lock", last["action"])
        self.assertEqual("127.0.0.1", last["client"])

    def test_media_actions_are_accepted(self) -> None:
        self.assertEqual(6, len(pc_server.MEDIA_ACTIONS))
        for key in pc_server.MEDIA_ACTIONS:
            with self.subTest(action=key):
                self.logs.clear()
                status, payload = self.request("POST", "/action", body={"action": key})
                self.assertEqual(status, 200)
                self.assertEqual(payload["action"], key)
                self.assertTrue(self.wait_for_log(f"Request from 127.0.0.1: {key}"))
                self.assertTrue(self.wait_for_log("[dry-run] Would run:"))


class ScheduleHelperTests(unittest.TestCase):
    def test_parse_schedule_days(self) -> None:
        self.assertEqual(set(range(7)), pc_server.parse_schedule_days(None))
        self.assertEqual(set(range(7)), pc_server.parse_schedule_days("daily"))
        self.assertEqual({0, 1, 2, 3, 4}, pc_server.parse_schedule_days("weekdays"))
        self.assertEqual({5, 6}, pc_server.parse_schedule_days("weekends"))
        self.assertEqual({0, 2, 4}, pc_server.parse_schedule_days(["mon", "wed", "fri"]))
        self.assertEqual({1}, pc_server.parse_schedule_days("Tue"))
        for bad in ("funday", [], 5, ["mon", "nope"]):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                pc_server.parse_schedule_days(bad)

    def test_parse_schedule_time(self) -> None:
        self.assertEqual((23, 30), pc_server.parse_schedule_time("23:30"))
        self.assertEqual((0, 5), pc_server.parse_schedule_time("00:05"))
        for bad in ("24:00", "12:60", "noon", None, "12"):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                pc_server.parse_schedule_time(bad)

    def test_summarize_days(self) -> None:
        self.assertEqual("daily", pc_server.summarize_days(set(range(7))))
        self.assertEqual("weekdays", pc_server.summarize_days({0, 1, 2, 3, 4}))
        self.assertEqual("weekends", pc_server.summarize_days({5, 6}))
        self.assertEqual("mon,wed", pc_server.summarize_days({0, 2}))

    def test_next_occurrence(self) -> None:
        wednesday = datetime(2026, 12, 23, 10, 0).timestamp()
        daily_late = {"days": set(range(7)), "hour": 23, "minute": 30}
        self.assertEqual(
            datetime(2026, 12, 23, 23, 30).timestamp(),
            pc_server.next_occurrence(daily_late, wednesday),
        )

        weekdays_morning = {"days": {0, 1, 2, 3, 4}, "hour": 9, "minute": 0}
        self.assertEqual(
            datetime(2026, 12, 24, 9, 0).timestamp(),
            pc_server.next_occurrence(weekdays_morning, wednesday),
        )

        friday_evening = {"days": {4}, "hour": 19, "minute": 0}
        self.assertEqual(
            datetime(2026, 12, 25, 19, 0).timestamp(),
            pc_server.next_occurrence(friday_evening, wednesday),
        )

        weekends = {"days": {5, 6}, "hour": 8, "minute": 0}
        self.assertEqual(
            datetime(2026, 12, 26, 8, 0).timestamp(),
            pc_server.next_occurrence(weekends, wednesday),
        )

        # Exactly at the scheduled time the next occurrence is the following day.
        at_time = datetime(2026, 12, 23, 23, 30).timestamp()
        self.assertEqual(
            datetime(2026, 12, 24, 23, 30).timestamp(),
            pc_server.next_occurrence(daily_late, at_time),
        )


class ScheduleServerTests(ServerTestCase):
    NIGHT = {"id": "night", "label": "Nightly sleep", "at": "23:30", "days": "daily", "action": "sleep"}
    WED_2330 = datetime(2026, 12, 23, 23, 30).timestamp()

    def test_load_schedules_validates_and_ids_are_unique(self) -> None:
        self.write_config(
            {
                "token": TOKEN,
                "schedules": [
                    {"at": "23:30", "days": "daily", "action": "sleep"},
                    {"id": "night", "label": "Night", "at": "07:05", "days": "weekdays", "action": "shutdown"},
                    {"id": "night", "at": "08:00", "action": "restart"},
                    {"at": "25:00", "action": "sleep"},
                    {"at": "10:00", "action": "format-disk"},
                    {"at": "10:00", "action": "sleep", "days": "funday"},
                    "nope",
                ],
            }
        )
        schedules = pc_server.load_schedules()
        self.assertEqual(["schedule-1", "night", "night-2"], [item["id"] for item in schedules])
        self.assertEqual("weekdays", schedules[1]["daysSummary"])
        self.assertEqual("07:05", schedules[1]["at"])
        self.assertEqual("sleep", schedules[0]["action"])

    def test_ping_lists_schedules_with_next_run(self) -> None:
        self.write_config({"token": TOKEN, "schedules": [self.NIGHT]})
        before = time.time()
        status, ping = self.request("GET", "/ping")
        self.assertEqual(status, 200)
        self.assertEqual(1, len(ping["schedules"]))
        item = ping["schedules"][0]
        self.assertEqual("night", item["id"])
        self.assertEqual("Nightly sleep", item["label"])
        self.assertEqual("sleep", item["action"])
        self.assertEqual("23:30", item["at"])
        self.assertEqual("daily", item["days"])
        self.assertGreater(item["nextRunAt"], int(before * 1000))
        self.assertLessEqual(item["nextRunAt"], int((before + 86400) * 1000))

    def test_due_schedule_fires_once_per_occurrence(self) -> None:
        self.write_config({"token": TOKEN, "schedules": [self.NIGHT]})
        fired = self.server.check_schedules(self.WED_2330 + 5)
        self.assertEqual(["night"], fired)
        self.assertTrue(self.wait_for_log("Schedule 'night' fired: sleep"))
        self.assertTrue(self.wait_for_log("[dry-run] Would run:"))

        self.logs.clear()
        self.assertEqual([], self.server.check_schedules(self.WED_2330 + 30))
        time.sleep(0.15)
        self.assertFalse(any("fired" in line for line in self.logs))

        fired_next_day = self.server.check_schedules(self.WED_2330 + 86400 + 2)
        self.assertEqual(["night"], fired_next_day)

    def test_schedule_outside_grace_window_is_not_fired(self) -> None:
        self.write_config({"token": TOKEN, "schedules": [self.NIGHT]})
        fired = self.server.check_schedules(self.WED_2330 + pc_server.SCHEDULE_GRACE_SECONDS + 60)
        self.assertEqual([], fired)
        time.sleep(0.15)
        self.assertFalse(any("fired" in line for line in self.logs))

    def test_schedule_before_its_time_is_not_fired(self) -> None:
        self.write_config({"token": TOKEN, "schedules": [self.NIGHT]})
        self.assertEqual([], self.server.check_schedules(self.WED_2330 - 3600))

    def test_skip_postpones_and_displayed_next_run_moves(self) -> None:
        self.write_config({"token": TOKEN, "schedules": [self.NIGHT]})
        before = self.server.schedules_info(self.WED_2330 - 3600)[0]["nextRunAt"]
        self.assertEqual(int(self.WED_2330 * 1000), before)

        following = self.server.skip_schedule("night", now=self.WED_2330 - 3600)
        self.assertEqual(int((self.WED_2330 + 86400) * 1000), following)
        displayed = self.server.schedules_info(self.WED_2330 - 3600)[0]["nextRunAt"]
        self.assertEqual(int((self.WED_2330 + 86400) * 1000), displayed)

        self.assertEqual([], self.server.check_schedules(self.WED_2330 + 5))
        time.sleep(0.15)
        self.assertFalse(any("fired" in line for line in self.logs))
        self.assertEqual(["night"], self.server.check_schedules(self.WED_2330 + 86400 + 5))

    def test_skip_endpoint(self) -> None:
        self.write_config({"token": TOKEN, "schedules": [self.NIGHT]})
        status, payload = self.request("POST", "/schedules/skip", body={"id": "nope"})
        self.assertEqual(status, 404)
        status, _ = self.request("POST", "/schedules/skip", token="bad", body={"id": "night"})
        self.assertEqual(status, 401)
        status, payload = self.request("POST", "/schedules/skip", body={"id": "night"})
        self.assertEqual(status, 200)
        self.assertEqual("skip_schedule", payload["action"])
        self.assertEqual("night", payload["id"])
        self.assertGreater(payload["nextRunAt"], int(time.time() * 1000))
        self.assertTrue(self.wait_for_log("Skipping next 'night'"))

    def test_schedule_fires_delayed_action_too(self) -> None:
        self.write_config(
            {"token": TOKEN, "schedules": [{"id": "reboot", "at": "04:00", "days": "weekdays", "action": "restart"}]}
        )
        thursday_0400 = datetime(2026, 12, 24, 4, 0).timestamp()
        self.assertEqual(["reboot"], self.server.check_schedules(thursday_0400 + 1))
        self.assertTrue(self.wait_for_log("Schedule 'reboot' fired: restart"))
        self.assertTrue(self.wait_for_log("[dry-run] Would run:"))

    def test_fired_schedule_does_not_repeat_on_a_restarted_server(self) -> None:
        self.write_config({"token": TOKEN, "schedules": [self.NIGHT]})
        self.assertEqual(["night"], self.server.check_schedules(self.WED_2330 + 5))
        time.sleep(0.1)
        self.logs.clear()
        successor = pc_server.PowerServer(("127.0.0.1", 0), TOKEN, dry_run=True, mac=MAC, pair_code="123456")
        self.addCleanup(successor.server_close)
        self.addCleanup(successor.shutdown_all)
        self.assertEqual([], successor.check_schedules(self.WED_2330 + 30))
        time.sleep(0.1)
        self.assertFalse(any("fired" in line for line in self.logs))

    def test_skip_survives_a_restarted_server(self) -> None:
        self.write_config({"token": TOKEN, "schedules": [self.NIGHT]})
        self.assertIsNotNone(self.server.skip_schedule("night", now=self.WED_2330 - 3600))
        successor = pc_server.PowerServer(("127.0.0.1", 0), TOKEN, dry_run=True, mac=MAC, pair_code="123456")
        self.addCleanup(successor.server_close)
        self.addCleanup(successor.shutdown_all)
        displayed = successor.schedules_info(self.WED_2330 - 3600)[0]["nextRunAt"]
        self.assertEqual(int((self.WED_2330 + 86400) * 1000), displayed)
        self.assertEqual([], successor.check_schedules(self.WED_2330 + 5))
        self.assertEqual(["night"], successor.check_schedules(self.WED_2330 + 86400 + 5))


class TokenTests(unittest.TestCase):
    def test_generated_token_is_saved_and_reused(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            config_path = Path(tmp) / "config.json"
            with mock.patch.object(pc_server, "CONFIG_PATH", config_path), \
                    mock.patch.object(pc_server.os, "environ", {"POWERMOTE_TOKEN": ""}):
                first, created_first = pc_server.resolve_token(None)
                second, created_second = pc_server.resolve_token(None)
                self.assertTrue(created_first)
                self.assertFalse(created_second)
                self.assertEqual(first, second)
                self.assertGreaterEqual(len(first), 12)
                saved = json.loads(config_path.read_text(encoding="utf-8"))
                self.assertEqual(saved["token"], first)
                self.assertEqual(saved["commands"], {})

    def test_explicit_token_wins(self) -> None:
        with mock.patch.dict(pc_server.os.environ, {"POWERMOTE_TOKEN": "env-token"}):
            self.assertEqual(pc_server.resolve_token(None), ("env-token", False))
            self.assertEqual(pc_server.resolve_token("cli-token"), ("cli-token", False))


if __name__ == "__main__":
    unittest.main()
