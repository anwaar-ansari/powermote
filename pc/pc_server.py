#!/usr/bin/env python3
"""PowerMote PC server.

Runs on the PC you want to control. The PowerMote Android app sends
authenticated HTTP requests over your local network to put this computer
to sleep, hibernate it, shut it down, restart it, sign out, lock it or
turn the monitor off. It can also run custom buttons defined in the
config file, and wake the PC again with Wake-on-LAN.

Usage:
    python pc_server.py                 # console window, listens on 0.0.0.0:8765
    python pc_server.py --port 8765
    python pc_server.py --dry-run       # log actions instead of running them
    python pc_server.py --quiet         # no console output, log to pc_server.log

Endpoints (all except /pair and the localhost-only status page need X-Auth-Token):
    GET  /ping     -> PC name, OS, MAC, supported actions, custom buttons, pending timer
    POST /action   -> {"action": "sleep" | "hibernate" | "shutdown" | "restart" |
                                 "signout" | "lock" | "monitoroff"}
                      {"action": "sleep", "delaySeconds": 1800}
                      {"action": "custom", "name": "Mute"}
                      {"action": "cancel"}
    POST /pair     -> {"code": "123456"} -> returns the token
    GET  /         -> status page (token + pairing code), only from 127.0.0.1
    UDP  :8766     -> answers POWERMOTE_DISCOVER_V1 broadcasts so the app can find this PC
"""
from __future__ import annotations

import argparse
import hmac
import html
import json
import os
import platform
import secrets
import shutil
import socket
import ssl
import subprocess
import sys
import threading
import time
import urllib.parse
import uuid
import webbrowser
from datetime import datetime, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

API_VERSION = 3
SERVER_VERSION = "1.4"

MAX_SCENES = 12
MAX_SCENE_STEPS = 10
SCENE_STEP_DELAY = 0.7

DEFAULT_PORT = 8765
DISCOVERY_PORT = 8766
DISCOVERY_MESSAGE = b"POWERMOTE_DISCOVER_V1"
ACTION_DELAY_SECONDS = 0.6
MAX_BODY_BYTES = 4096
MAX_CLIPBOARD_BYTES = 65536
MAX_CLIPBOARD_CHARS = 8000
MAX_URL_LENGTH = 2048
MAX_UPLOAD_BYTES = 200 * 1024 * 1024
MAX_SLEEP_DELAY_SECONDS = 24 * 3600
MAX_CUSTOM_ACTIONS = 24
MAX_CUSTOM_NAME_LENGTH = 40
MAX_CUSTOM_COMMAND_LENGTH = 2000
MAX_SCHEDULES = 20
SCHEDULE_POLL_SECONDS = 5.0
SCHEDULE_GRACE_SECONDS = 120.0
PAIR_MAX_FAILURES = 5
PAIR_LOCKOUT_SECONDS = 600
LOOPBACK_CLIENTS = ("127.0.0.1", "::1", "::ffff:127.0.0.1")

CORE_ACTIONS = (
    "sleep",
    "hibernate",
    "shutdown",
    "restart",
    "signout",
    "lock",
    "monitoroff",
)
MEDIA_ACTIONS = (
    "media_play_pause",
    "media_next",
    "media_previous",
    "volume_up",
    "volume_down",
    "volume_mute",
)
ALLOWED_DELAYED = ("sleep", "hibernate", "shutdown", "restart")
IMMEDIATE_ACTIONS = CORE_ACTIONS + MEDIA_ACTIONS
# Actions that need the signed-in user's desktop (routed into their session when running as SYSTEM)
INTERACTIVE_ACTIONS = {"lock", "signout", "monitoroff"} | set(MEDIA_ACTIONS)
CANCEL_ACTION = "cancel"
CUSTOM_ACTION = "custom"
ACTIONS = IMMEDIATE_ACTIONS + (CANCEL_ACTION,)


def app_dir() -> Path:
    """Folder next to the script, or next to the exe when frozen by PyInstaller."""
    if getattr(sys, "frozen", False):
        return Path(sys.executable).resolve().parent
    return Path(__file__).resolve().parent


CONFIG_PATH = app_dir() / "pc_server_config.json"
STATE_DIR = app_dir()
HEARTBEAT_FILE = "system_child.heartbeat"
HANDOFF_FILE = "handoff.request"
PENDING_STATE_FILE = "pending_action.json"
SCHEDULER_STATE_FILE = "scheduler_state.json"
PENDING_RESTORE_GRACE_SECONDS = 120.0
SUPERVISOR_POLL_SECONDS = 0.8
HANDOFF_RETRY_SECONDS = 20.0
HEARTBEAT_FRESH_SECONDS = 6.0
HEARTBEAT_WRITE_SECONDS = 1.0
NO_SERVER_GRACE_SECONDS = 5.0
_LOG_PATH: Path | None = None
_LOG_LOCK = threading.Lock()


# --------------------------------------------------------------------------
# Logging and config
# --------------------------------------------------------------------------

def set_log_file(path: Path | None) -> None:
    global _LOG_PATH
    _LOG_PATH = path


def log(message: str) -> None:
    line = f"[{datetime.now():%H:%M:%S}] {message}"
    with _LOG_LOCK:
        if _LOG_PATH is not None:
            try:
                with open(_LOG_PATH, "a", encoding="utf-8") as handle:
                    handle.write(line + "\n")
            except OSError:
                pass
        if sys.stdout is not None:
            try:
                print(line, flush=True)
            except (OSError, ValueError):
                pass


def emit(text: str = "") -> None:
    """Print a banner line when a console is attached (not under pythonw)."""
    if sys.stdout is None:
        return
    try:
        print(text, flush=True)
    except (OSError, ValueError):
        pass


def load_config() -> dict:
    try:
        data = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError):
        return {}


def save_config(config: dict) -> bool:
    try:
        CONFIG_PATH.write_text(json.dumps(config, indent=2), encoding="utf-8")
        return True
    except OSError as exc:
        log(f"Warning: could not save {CONFIG_PATH.name}: {exc}")
        return False


def resolve_token(cli_token: str | None) -> tuple[str, bool]:
    """Return (token, was_created)."""
    explicit = (cli_token or os.environ.get("POWERMOTE_TOKEN") or "").strip()
    if explicit:
        return explicit, False

    config = load_config()
    token = str(config.get("token", "")).strip()
    if token:
        return token, False

    token = secrets.token_urlsafe(12)
    config["token"] = token
    config.setdefault("commands", {})
    saved = save_config(config)
    return token, saved


def load_custom_commands() -> dict[str, str]:
    """Named shell commands from the config file. Read fresh on every use."""
    raw = load_config().get("commands", {})
    if not isinstance(raw, dict):
        return {}
    commands: dict[str, str] = {}
    for name, command in raw.items():
        if not isinstance(name, str) or not isinstance(command, str):
            continue
        clean_name = name.strip()
        if not clean_name or len(clean_name) > MAX_CUSTOM_NAME_LENGTH:
            continue
        if not command.strip():
            continue
        commands[clean_name] = command.strip()[:MAX_CUSTOM_COMMAND_LENGTH]
        if len(commands) >= MAX_CUSTOM_ACTIONS:
            break
    return commands


# --------------------------------------------------------------------------
# Recurring schedules (from the "schedules" list in the config file)
# --------------------------------------------------------------------------

DAY_NAMES = ("mon", "tue", "wed", "thu", "fri", "sat", "sun")


def parse_schedule_time(raw: object) -> tuple[int, int]:
    if not isinstance(raw, str):
        raise ValueError("at must be HH:MM")
    parts = raw.strip().split(":")
    if len(parts) != 2:
        raise ValueError("at must be HH:MM")
    hour, minute = int(parts[0]), int(parts[1])
    if not (0 <= hour <= 23 and 0 <= minute <= 59):
        raise ValueError("time out of range")
    return hour, minute


def parse_schedule_days(raw: object) -> set[int]:
    if raw is None or (isinstance(raw, str) and raw.strip().lower() in ("", "daily")):
        return set(range(7))
    if isinstance(raw, str):
        low = raw.strip().lower()
        if low == "weekdays":
            return {0, 1, 2, 3, 4}
        if low == "weekends":
            return {5, 6}
        raw = [part for part in low.replace(";", ",").split(",") if part.strip()]
    if not isinstance(raw, list) or not raw:
        raise ValueError("days must be daily, weekdays, weekends or a list like [mon, wed]")
    days: set[int] = set()
    for item in raw:
        key = str(item).strip().lower()[:3]
        if key not in DAY_NAMES:
            raise ValueError(f"unknown day: {item}")
        days.add(DAY_NAMES.index(key))
    return days


def summarize_days(days: set[int]) -> str:
    if days == set(range(7)):
        return "daily"
    if days == {0, 1, 2, 3, 4}:
        return "weekdays"
    if days == {5, 6}:
        return "weekends"
    return ",".join(DAY_NAMES[day] for day in sorted(days))


def load_scenes() -> list[dict]:
    """Named one-tap routines from the config's "scenes" list: {"id","label","steps":[...]}."""
    raw = load_config().get("scenes", [])
    if not isinstance(raw, list):
        return []
    scenes: list[dict] = []
    used: set[str] = set()
    for index, item in enumerate(raw):
        if not isinstance(item, dict):
            continue
        steps_raw = item.get("steps")
        if not isinstance(steps_raw, list):
            continue
        steps: list[str] = []
        for step in steps_raw:
            action = str(step.get("action", "") if isinstance(step, dict) else step).strip().lower()
            if action in IMMEDIATE_ACTIONS:
                steps.append(action)
            if len(steps) >= MAX_SCENE_STEPS:
                break
        if not steps:
            continue
        base_id = str(item.get("id") or f"scene-{index + 1}").strip()[:40] or f"scene-{index + 1}"
        scene_id = base_id
        suffix = 2
        while scene_id in used:
            scene_id = f"{base_id}-{suffix}"
            suffix += 1
        used.add(scene_id)
        label = str(item.get("label") or "").strip()[:60] or scene_id.replace("-", " ").title()
        scenes.append({"id": scene_id, "label": label, "steps": steps})
        if len(scenes) >= MAX_SCENES:
            break
    return scenes


def webhook_key() -> str | None:
    value = load_config().get("webhookKey")
    return value.strip() if isinstance(value, str) and value.strip() else None


def quick_status() -> dict:
    """Cheap status for /ping: uptime + battery, no CPU sampling sleep."""
    data: dict = {}
    if platform.system() == "Windows":
        try:
            import ctypes
            from ctypes import wintypes as wt

            kernel32 = ctypes.windll.kernel32
            kernel32.GetTickCount64.restype = ctypes.c_ulonglong
            data["uptimeSeconds"] = int(kernel32.GetTickCount64() / 1000.0)

            class SYSTEM_POWER_STATUS(ctypes.Structure):
                _fields_ = [
                    ("ACLineStatus", wt.BYTE), ("BatteryFlag", wt.BYTE),
                    ("BatteryLifePercent", wt.BYTE), ("SystemStatusFlag", wt.BYTE),
                    ("BatteryLifeTime", wt.DWORD), ("BatteryFullLifeTime", wt.DWORD),
                ]

            power = SYSTEM_POWER_STATUS()
            if kernel32.GetSystemPowerStatus(ctypes.byref(power)):
                if power.ACLineStatus != 255:
                    data["batteryPlugged"] = power.ACLineStatus == 1
                if power.BatteryLifePercent != 255 and not (power.BatteryFlag & 128):
                    data["batteryPercent"] = int(power.BatteryLifePercent)
        except Exception:
            pass
    elif platform.system() == "Linux":
        try:
            data["uptimeSeconds"] = int(float(Path("/proc/uptime").read_text().split()[0]))
        except (OSError, ValueError, IndexError):
            pass
    return data


def load_schedules() -> list[dict]:
    """Valid recurring schedules from the config file. Invalid entries are skipped."""
    raw = load_config().get("schedules", [])
    if not isinstance(raw, list):
        return []
    schedules: list[dict] = []
    used_ids: set[str] = set()
    for index, item in enumerate(raw):
        if not isinstance(item, dict):
            continue
        action = str(item.get("action", "")).strip().lower()
        if action not in IMMEDIATE_ACTIONS:
            continue
        try:
            hour, minute = parse_schedule_time(item.get("at"))
            days = parse_schedule_days(item.get("days"))
        except ValueError:
            continue
        base_id = str(item.get("id") or f"schedule-{index + 1}").strip()[:40] or f"schedule-{index + 1}"
        schedule_id = base_id
        suffix = 2
        while schedule_id in used_ids:
            schedule_id = f"{base_id}-{suffix}"
            suffix += 1
        used_ids.add(schedule_id)
        label = str(item.get("label") or "").strip()[:60] or None
        schedules.append(
            {
                "id": schedule_id,
                "label": label,
                "action": action,
                "at": f"{hour:02d}:{minute:02d}",
                "hour": hour,
                "minute": minute,
                "days": days,
                "daysSummary": summarize_days(days),
            }
        )
        if len(schedules) >= MAX_SCHEDULES:
            break
    return schedules


def next_occurrence(schedule: dict, now: float) -> float:
    """Epoch seconds of the first matching day/time strictly after [now] (local time)."""
    local = datetime.fromtimestamp(now)
    for offset in range(0, 8):
        candidate_date = (local + timedelta(days=offset)).date()
        if candidate_date.weekday() not in schedule["days"]:
            continue
        candidate = datetime(
            candidate_date.year, candidate_date.month, candidate_date.day,
            schedule["hour"], schedule["minute"],
        )
        timestamp = candidate.timestamp()
        if timestamp > now + 0.0001:
            return timestamp
    raise ValueError("no occurrence in the next week")


# --------------------------------------------------------------------------
# Lock-screen / boot support (Windows)
#
# PowerMote.exe --supervisor is started at boot by a Scheduled Task as SYSTEM.
# While nobody is signed in it runs a boot server ("--system-child") so the PC
# is reachable at the sign-in / lock screen. When a user signs in, the normal
# user-session PowerMote (HKCU Run, tray icon) takes the port over so desktop
# actions (lock, clipboard, open link, custom buttons) run in the user session.
# --------------------------------------------------------------------------

def _delete_file(path: Path) -> None:
    try:
        path.unlink(missing_ok=True)
    except OSError:
        pass


def _write_heartbeat(path: Path) -> None:
    try:
        path.write_text(f"{os.getpid()} {time.time():.3f}", encoding="utf-8")
    except OSError:
        pass


def _atomic_write_json(path: Path, payload: object) -> None:
    """Write small state files atomically so a handoff or crash never leaves half a file."""
    try:
        temp = path.with_name(path.name + ".tmp")
        temp.write_text(json.dumps(payload), encoding="utf-8")
        os.replace(temp, path)
    except OSError:
        pass


def _heartbeat_fresh(path: Path, max_age: float = HEARTBEAT_FRESH_SECONDS) -> bool:
    try:
        return time.time() - path.stat().st_mtime <= max_age
    except OSError:
        return False


def _port_responding(port: int, timeout: float = 0.4) -> bool:
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=timeout):
            return True
    except OSError:
        return False


def _session_zero() -> bool:
    """True when this process runs outside the interactive desktop (e.g. as SYSTEM)."""
    if platform.system() != "Windows":
        return False
    try:
        import ctypes
        from ctypes import wintypes

        session = wintypes.DWORD()
        if not ctypes.windll.kernel32.ProcessIdToSessionId(os.getpid(), ctypes.byref(session)):
            return False
        return session.value == 0
    except Exception:
        return False


def _wts_session_user() -> str | None:
    """Username signed in on the active console session, or None at the sign-in screen."""
    if platform.system() != "Windows":
        return None
    try:
        import ctypes
        from ctypes import wintypes

        kernel32 = ctypes.WinDLL("kernel32")
        wtsapi32 = ctypes.WinDLL("wtsapi32")
        kernel32.WTSGetActiveConsoleSessionId.restype = wintypes.DWORD
        session = kernel32.WTSGetActiveConsoleSessionId()
        if session == 0xFFFFFFFF:
            return None
        wtsapi32.WTSQuerySessionInformationW.argtypes = [
            wintypes.HANDLE, wintypes.DWORD, ctypes.c_int,
            ctypes.POINTER(ctypes.c_void_p), ctypes.POINTER(wintypes.DWORD),
        ]
        wtsapi32.WTSQuerySessionInformationW.restype = wintypes.BOOL
        wtsapi32.WTSFreeMemory.argtypes = [ctypes.c_void_p]
        buffer = ctypes.c_void_p()
        bytes_returned = wintypes.DWORD(0)
        if not wtsapi32.WTSQuerySessionInformationW(
            None, session, 5, ctypes.byref(buffer), ctypes.byref(bytes_returned)
        ):  # 5 = WTSUserName
            return None
        try:
            name = ctypes.wstring_at(buffer.value) if buffer.value else ""
        finally:
            if buffer.value:
                wtsapi32.WTSFreeMemory(buffer)
        name = name.strip()
        return name or None
    except Exception:
        return None


def console_user_logged_in() -> bool:
    if platform.system() != "Windows":
        return True
    try:
        return _wts_session_user() is not None
    except Exception:
        return True


def launch_in_interactive_session(command: list[str] | str) -> bool:
    """From a SYSTEM/session-0 process, start [command] on the signed-in user's desktop.

    Returns False when not running as SYSTEM in session 0 or when no interactive
    user token is available; callers then fall back to a normal subprocess.
    """
    if platform.system() != "Windows" or not _session_zero():
        return False
    try:
        import ctypes
        from ctypes import wintypes

        kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
        advapi32 = ctypes.WinDLL("advapi32", use_last_error=True)
        wtsapi32 = ctypes.WinDLL("wtsapi32", use_last_error=True)
        userenv = ctypes.WinDLL("userenv", use_last_error=True)
        kernel32.CloseHandle.argtypes = [wintypes.HANDLE]
        kernel32.CloseHandle.restype = wintypes.BOOL

        kernel32.WTSGetActiveConsoleSessionId.restype = wintypes.DWORD
        session = kernel32.WTSGetActiveConsoleSessionId()
        if session == 0xFFFFFFFF:
            return False

        wtsapi32.WTSQueryUserToken.argtypes = [wintypes.ULONG, ctypes.POINTER(wintypes.HANDLE)]
        wtsapi32.WTSQueryUserToken.restype = wintypes.BOOL
        user_token = wintypes.HANDLE()
        if not wtsapi32.WTSQueryUserToken(session, ctypes.byref(user_token)):
            return False

        MAXIMUM_ALLOWED = 0x02000000
        token_session_id = 12
        advapi32.DuplicateTokenEx.argtypes = [
            wintypes.HANDLE, wintypes.DWORD, ctypes.c_void_p, ctypes.c_int, ctypes.c_int,
            ctypes.POINTER(wintypes.HANDLE),
        ]
        advapi32.DuplicateTokenEx.restype = wintypes.BOOL
        primary = wintypes.HANDLE()
        if not advapi32.DuplicateTokenEx(user_token, MAXIMUM_ALLOWED, None, 2, 1, ctypes.byref(primary)):
            kernel32.CloseHandle(user_token)
            return False

        # Best effort: make sure the duplicated token belongs to the console session.
        try:
            advapi32.SetTokenInformation.argtypes = [
                wintypes.HANDLE, ctypes.c_int, ctypes.c_void_p, wintypes.DWORD,
            ]
            advapi32.SetTokenInformation.restype = wintypes.BOOL
            session_value = wintypes.DWORD(session)
            advapi32.SetTokenInformation(
                primary, token_session_id, ctypes.byref(session_value), ctypes.sizeof(session_value)
            )
        except Exception:
            pass

        class STARTUPINFOW(ctypes.Structure):
            _fields_ = [
                ("cb", wintypes.DWORD), ("lpReserved", wintypes.LPWSTR), ("lpDesktop", wintypes.LPWSTR),
                ("lpTitle", wintypes.LPWSTR), ("dwX", wintypes.DWORD), ("dwY", wintypes.DWORD),
                ("dwXSize", wintypes.DWORD), ("dwYSize", wintypes.DWORD),
                ("dwXCountChars", wintypes.DWORD), ("dwYCountChars", wintypes.DWORD),
                ("dwFillAttribute", wintypes.DWORD), ("dwFlags", wintypes.DWORD),
                ("wShowWindow", wintypes.WORD), ("cbReserved2", wintypes.WORD),
                ("lpReserved2", ctypes.c_void_p),
                ("hStdInput", wintypes.HANDLE), ("hStdOutput", wintypes.HANDLE), ("hStdError", wintypes.HANDLE),
            ]

        class PROCESS_INFORMATION(ctypes.Structure):
            _fields_ = [
                ("hProcess", wintypes.HANDLE), ("hThread", wintypes.HANDLE),
                ("dwProcessId", wintypes.DWORD), ("dwThreadId", wintypes.DWORD),
            ]

        userenv.CreateEnvironmentBlock.argtypes = [
            ctypes.POINTER(ctypes.c_void_p), wintypes.HANDLE, wintypes.BOOL,
        ]
        userenv.CreateEnvironmentBlock.restype = wintypes.BOOL
        userenv.DestroyEnvironmentBlock.argtypes = [ctypes.c_void_p]
        env = ctypes.c_void_p()
        have_env = bool(userenv.CreateEnvironmentBlock(ctypes.byref(env), primary, False))

        startup = STARTUPINFOW()
        startup.cb = ctypes.sizeof(STARTUPINFOW)
        startup.lpDesktop = "winsta0\\default"
        info = PROCESS_INFORMATION()
        cmdline = ctypes.create_unicode_buffer(subprocess.list2cmdline(command))
        flags = 0x08000000 | (0x00000400 if have_env else 0)  # CREATE_NO_WINDOW | CREATE_UNICODE_ENVIRONMENT

        advapi32.CreateProcessAsUserW.argtypes = [
            wintypes.HANDLE, wintypes.LPCWSTR, wintypes.LPWSTR, ctypes.c_void_p, ctypes.c_void_p,
            wintypes.BOOL, wintypes.DWORD, ctypes.c_void_p, wintypes.LPCWSTR,
            ctypes.POINTER(STARTUPINFOW), ctypes.POINTER(PROCESS_INFORMATION),
        ]
        advapi32.CreateProcessAsUserW.restype = wintypes.BOOL
        created = bool(
            advapi32.CreateProcessAsUserW(
                primary, None, cmdline, None, None, False, flags,
                env if have_env else None, None, ctypes.byref(startup), ctypes.byref(info),
            )
        )
        if created:
            kernel32.CloseHandle(info.hThread)
            kernel32.CloseHandle(info.hProcess)
        if have_env:
            userenv.DestroyEnvironmentBlock(env)
        kernel32.CloseHandle(primary)
        kernel32.CloseHandle(user_token)
        return created
    except Exception:
        return False


def _self_command(extra: list[str]) -> list[str]:
    if getattr(sys, "frozen", False):
        return [sys.executable, *extra]
    return [sys.executable, str(Path(__file__).resolve()), *extra]


def run_supervisor(args) -> int:
    """Boot-time manager, started as SYSTEM by the Scheduled Task "PowerMote"."""
    if platform.system() != "Windows":
        log("Supervisor mode is only needed on Windows.")
        return 1
    forced_no_user = os.environ.get("POWERMOTE_SUPERVISOR_TEST_NO_USER") == "1"
    heartbeat = STATE_DIR / HEARTBEAT_FILE
    handoff = STATE_DIR / HANDOFF_FILE
    child: subprocess.Popen | None = None
    no_server_since: float | None = None
    log(f"Supervisor started (pid {os.getpid()}).")

    def child_args() -> list[str]:
        extra = ["--quiet", "--no-tray", "--system-child", "--port", str(args.port)]
        if args.config:
            extra += ["--config", args.config]
        if args.token:
            extra += ["--token", args.token]
        if args.mac:
            extra += ["--mac", args.mac]
        if args.dry_run:
            extra += ["--dry-run"]
        if args.log_file:
            extra += ["--log-file", args.log_file]
        if args.tls_cert and args.tls_key:
            extra += ["--tls-cert", args.tls_cert, "--tls-key", args.tls_key]
        return extra

    def start_child() -> subprocess.Popen | None:
        _delete_file(heartbeat)
        try:
            proc = subprocess.Popen(
                _self_command(child_args()),
                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
            )
            log(f"Started the boot-time server (pid {proc.pid}).")
            return proc
        except OSError as exc:
            log(f"Could not start the boot-time server: {exc}")
            return None

    def stop_child(proc: subprocess.Popen | None) -> None:
        if proc is not None and proc.poll() is None:
            proc.terminate()
            try:
                proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                proc.kill()
        _delete_file(heartbeat)

    try:
        while True:
            child_alive = child is not None and child.poll() is None
            if child is not None and not child_alive:
                child = None
                _delete_file(heartbeat)

            if child_alive and handoff.exists():
                log("Handing the port over to the user-session app.")
                stop_child(child)
                child = None
                no_server_since = None
                time.sleep(0.6)
                continue

            user_present = (not forced_no_user) and console_user_logged_in()

            # A hand-off request left behind by a user app that crashed or was closed
            # before taking the port must not block the boot server forever. The user
            # app retries for HANDOFF_RETRY_SECONDS, so only much older files are stale.
            if handoff.exists() and not child_alive:
                try:
                    handoff_age = time.time() - handoff.stat().st_mtime
                except OSError:
                    handoff_age = HANDOFF_RETRY_SECONDS + 10.0
                if handoff_age > HANDOFF_RETRY_SECONDS + 10.0:
                    _delete_file(handoff)
                    log("Cleared a stale port hand-off request.")

            if child is None:
                if not user_present:
                    if not _port_responding(args.port):
                        child = start_child()
                    no_server_since = None
                elif _port_responding(args.port):
                    no_server_since = None
                else:
                    if no_server_since is None:
                        no_server_since = time.time()
                    elif time.time() - no_server_since >= NO_SERVER_GRACE_SECONDS and not handoff.exists():
                        log("No user-session server is answering; starting the boot-time server.")
                        child = start_child()
                        no_server_since = None
            time.sleep(SUPERVISOR_POLL_SECONDS)
    except KeyboardInterrupt:
        pass
    finally:
        stop_child(child)
        _delete_file(heartbeat)
        log("Supervisor stopped.")
    return 0


# --------------------------------------------------------------------------
# Clipboard, URL opening, uploads and PC stats
# --------------------------------------------------------------------------

def upload_directory() -> Path:
    configured = load_config().get("uploadDir")
    if isinstance(configured, str) and configured.strip():
        return Path(os.path.expandvars(os.path.expanduser(configured.strip())))
    return Path.home() / "Downloads" / "PowerMote"


def sanitize_filename(raw: str) -> str:
    name = raw.replace("\\", "/").split("/")[-1]
    name = "".join(ch for ch in name if ch >= " " and ch not in '<>:"|?*')
    name = name.strip(" .")
    if not name or name in (".", ".."):
        name = "file"
    if name.split(".")[0].upper() in {
        "CON", "PRN", "AUX", "NUL",
        *(f"COM{i}" for i in range(1, 10)), *(f"LPT{i}" for i in range(1, 10)),
    }:
        name = "_" + name
    if len(name) > 120:
        stem, dot, suffix = name.rpartition(".")
        if dot and len(suffix) <= 12:
            name = stem[:120 - len(suffix) - 1] + "." + suffix
        else:
            name = name[:120]
    return name


def unique_upload_path(directory: Path, name: str) -> Path:
    candidate = directory / name
    if not candidate.exists():
        return candidate
    stem, suffix = Path(name).stem, Path(name).suffix
    for counter in range(1, 1000):
        candidate = directory / f"{stem} ({counter}){suffix}"
        if not candidate.exists():
            return candidate
    return directory / f"{stem} ({secrets.token_hex(3)}){suffix}"


def open_url(url: str) -> tuple[bool, str]:
    system = platform.system()
    if system == "Windows" and _session_zero():
        if launch_in_interactive_session(["rundll32.exe", "url.dll,FileProtocolHandler", url]):
            return True, ""
    try:
        if system == "Windows":
            subprocess.Popen(["rundll32.exe", "url.dll,FileProtocolHandler", url])
        elif system == "Darwin":
            subprocess.Popen(["open", url])
        else:
            subprocess.Popen(["xdg-open", url])
        return True, ""
    except OSError as exc:
        return False, str(exc)


def set_clipboard(text: str) -> tuple[bool, str]:
    system = platform.system()
    creationflags = getattr(subprocess, "CREATE_NO_WINDOW", 0) if system == "Windows" else 0
    if system == "Windows" and _session_zero():
        # A SYSTEM process has its own clipboard: set it via PowerShell in the user's desktop.
        import base64

        encoded = base64.b64encode(text.encode("utf-8")).decode("ascii")
        script = (
            "Set-Clipboard -Value ([Text.Encoding]::UTF8.GetString("
            f"[Convert]::FromBase64String('{encoded}')))"
        )
        if launch_in_interactive_session(
            ["powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", script]
        ):
            return True, ""
    try:
        if system == "Windows":
            command = [
                "powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
                "Set-Clipboard -Value ([Console]::In.ReadToEnd())",
            ]
        elif system == "Darwin":
            command = ["pbcopy"]
        else:
            command = ["xclip", "-selection", "clipboard"]
        result = subprocess.run(
            command, input=text, text=True, capture_output=True,
            timeout=8, creationflags=creationflags,
        )
        if result.returncode == 0:
            return True, ""
        return False, (result.stderr or "clipboard command failed").strip()[:200]
    except (OSError, subprocess.SubprocessError) as exc:
        return False, str(exc)


def collect_stats(server: "PowerServer") -> dict:
    """A snapshot of the PC for the app's status card. All fields except ok are best-effort."""
    now = time.time()
    username = os.environ.get("USERNAME") or os.environ.get("USER") or ""
    if platform.system() == "Windows" and username.upper() in ("", "SYSTEM", "LOCAL SERVICE", "NETWORK SERVICE"):
        username = _wts_session_user() or username
    data: dict = {
        "ok": True,
        "hostname": socket.gethostname(),
        "os": f"{platform.system()} {platform.release()}",
        "user": username,
        "lastAction": server.last_action,
    }
    if platform.system() == "Linux":
        try:
            data["uptimeSeconds"] = int(float(Path("/proc/uptime").read_text().split()[0]))
        except (OSError, ValueError, IndexError):
            pass
    if platform.system() == "Windows":
        try:
            import ctypes
            from ctypes import wintypes as wt

            kernel32 = ctypes.windll.kernel32
            kernel32.GetTickCount64.restype = ctypes.c_ulonglong
            uptime = kernel32.GetTickCount64() / 1000.0
            data["uptimeSeconds"] = int(uptime)
            data["bootTimeMs"] = int((now - uptime) * 1000)

            class MEMORYSTATUSEX(ctypes.Structure):
                _fields_ = [
                    ("dwLength", wt.DWORD), ("dwMemoryLoad", wt.DWORD),
                    ("ullTotalPhys", ctypes.c_ulonglong), ("ullAvailPhys", ctypes.c_ulonglong),
                    ("ullTotalPageFile", ctypes.c_ulonglong), ("ullAvailPageFile", ctypes.c_ulonglong),
                    ("ullTotalVirtual", ctypes.c_ulonglong), ("ullAvailVirtual", ctypes.c_ulonglong),
                    ("ullAvailExtendedVirtual", ctypes.c_ulonglong),
                ]

            memory = MEMORYSTATUSEX()
            memory.dwLength = ctypes.sizeof(MEMORYSTATUSEX)
            if kernel32.GlobalMemoryStatusEx(ctypes.byref(memory)):
                data["memTotalMb"] = round(memory.ullTotalPhys / 1048576)
                data["memFreeMb"] = round(memory.ullAvailPhys / 1048576)

            class SYSTEM_POWER_STATUS(ctypes.Structure):
                _fields_ = [
                    ("ACLineStatus", wt.BYTE), ("BatteryFlag", wt.BYTE),
                    ("BatteryLifePercent", wt.BYTE), ("SystemStatusFlag", wt.BYTE),
                    ("BatteryLifeTime", wt.DWORD), ("BatteryFullLifeTime", wt.DWORD),
                ]

            power = SYSTEM_POWER_STATUS()
            if kernel32.GetSystemPowerStatus(ctypes.byref(power)):
                if power.ACLineStatus != 255:
                    data["batteryPlugged"] = power.ACLineStatus == 1
                if power.BatteryLifePercent != 255 and not (power.BatteryFlag & 128):
                    data["batteryPercent"] = int(power.BatteryLifePercent)

            class FILETIME(ctypes.Structure):
                _fields_ = [("low", wt.DWORD), ("high", wt.DWORD)]

            def read_times() -> tuple[int, int, int]:
                idle, kernel, user = FILETIME(), FILETIME(), FILETIME()
                kernel32.GetSystemTimes(ctypes.byref(idle), ctypes.byref(kernel), ctypes.byref(user))
                combine = lambda ft: (ft.high << 32) | ft.low
                return combine(idle), combine(kernel), combine(user)

            idle1, kernel1, user1 = read_times()
            time.sleep(0.15)
            idle2, kernel2, user2 = read_times()
            total = (kernel2 - kernel1) + (user2 - user1)
            if total > 0:
                busy = 1.0 - (idle2 - idle1) / total
                data["cpuPercent"] = round(max(0.0, min(100.0, busy * 100.0)), 1)
        except Exception:
            pass
    try:
        root = (os.environ.get("SystemDrive", "C:") + "\\") if platform.system() == "Windows" else "/"
        usage = shutil.disk_usage(root)
        data["diskTotalGb"] = round(usage.total / 1073741824, 1)
        data["diskFreeGb"] = round(usage.free / 1073741824, 1)
    except OSError:
        pass
    return data


# --------------------------------------------------------------------------
# Network helpers
# --------------------------------------------------------------------------

def primary_address() -> str | None:
    """The local IP Windows would use to reach the internet / default gateway."""
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
            sock.connect(("8.8.8.8", 80))
            address = sock.getsockname()[0]
            if not address.startswith(("127.", "169.254.")):
                return address
    except OSError:
        pass
    return None


def all_addresses() -> list[str]:
    addresses: set[str] = set()
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            addresses.add(info[4][0])
    except OSError:
        pass
    return sorted(
        address
        for address in addresses
        if not address.startswith(("127.", "169.254."))
    )


def normalize_mac(value: object) -> str | None:
    if not isinstance(value, str):
        return None
    digits = "".join(ch for ch in value if ch in "0123456789abcdefABCDEF")
    if len(digits) != 12:
        return None
    upper = digits.upper()
    return ":".join(upper[i:i + 2] for i in range(0, 12, 2))


def detect_mac(ip: str | None) -> str | None:
    """MAC address of the adapter that owns [ip] (Windows), else a fallback."""
    if platform.system() == "Windows" and ip and all(ch in "0123456789." for ch in ip):
        script = (
            "$i = (Get-NetIPAddress -AddressFamily IPv4 -IPAddress '" + ip +
            "' -ErrorAction SilentlyContinue | Select-Object -First 1).InterfaceIndex; "
            "if ($i) { (Get-NetAdapter -InterfaceIndex $i -ErrorAction SilentlyContinue | "
            "Select-Object -First 1).MacAddress }"
        )
        try:
            result = subprocess.run(
                ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script],
                capture_output=True,
                text=True,
                timeout=6,
                creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
            )
            mac = normalize_mac(result.stdout.strip())
            if mac:
                return mac
        except (OSError, subprocess.SubprocessError):
            pass
    node = uuid.getnode()
    if not (node >> 40) & 1:  # not a random/locally-administered fallback
        return normalize_mac(f"{node:012X}")
    return None


# --------------------------------------------------------------------------
# OS commands
# --------------------------------------------------------------------------

MEDIA_KEY_CODES = {
    "media_play_pause": 0xB3,
    "media_next": 0xB0,
    "media_previous": 0xB1,
    "volume_up": 0xAF,
    "volume_down": 0xAE,
    "volume_mute": 0xAD,
}


def build_command(action: str) -> list[str] | None:
    """The OS command that performs an action, or None if unsupported here."""
    system = platform.system()

    if system == "Windows":
        vk = MEDIA_KEY_CODES.get(action)
        if vk is not None:
            # Global media keys: they work no matter which window has focus.
            script = (
                "Add-Type -Name Keys -Namespace Win32 -MemberDefinition "
                "'[DllImport(\"user32.dll\")] public static extern void keybd_event(byte bVk, byte bScan, uint dwFlags, UIntPtr dwExtraInfo);'; "
                f"[Win32.Keys]::keybd_event(0x{vk:02X},0,0,[UIntPtr]::Zero); "
                f"[Win32.Keys]::keybd_event(0x{vk:02X},0,2,[UIntPtr]::Zero)"
            )
            return ["powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", script]
        if action == "sleep":
            script = (
                "Add-Type -AssemblyName System.Windows.Forms; "
                "[System.Windows.Forms.Application]::SetSuspendState('Suspend', $false, $false)"
            )
            return ["powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", script]
        if action == "hibernate":
            return ["shutdown.exe", "/h"]
        if action == "shutdown":
            return ["shutdown.exe", "/s", "/t", "0"]
        if action == "restart":
            return ["shutdown.exe", "/r", "/t", "0"]
        if action == "signout":
            return ["shutdown.exe", "/l"]
        if action == "lock":
            return ["rundll32.exe", "user32.dll,LockWorkStation"]
        if action == "monitoroff":
            script = (
                "Add-Type -Name Native -Namespace Win32 -MemberDefinition "
                "'[DllImport(\"user32.dll\")] public static extern int SendMessage(int hWnd, int hMsg, int wParam, int lParam);'; "
                "[Win32.Native]::SendMessage(0xFFFF, 0x0112, 0xF170, 2)"
            )
            return ["powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", script]

    elif system == "Linux":
        linux_media = {
            "media_play_pause": ["playerctl", "play-pause"],
            "media_next": ["playerctl", "next"],
            "media_previous": ["playerctl", "previous"],
            "volume_up": ["amixer", "-q", "sset", "Master", "5%+"],
            "volume_down": ["amixer", "-q", "sset", "Master", "5%-"],
            "volume_mute": ["amixer", "-q", "sset", "Master", "toggle"],
        }
        if action in linux_media:
            return linux_media[action]
        if action == "sleep":
            return ["systemctl", "suspend"]
        if action == "hibernate":
            return ["systemctl", "hibernate"]
        if action == "shutdown":
            return ["systemctl", "poweroff"]
        if action == "restart":
            return ["systemctl", "reboot"]
        if action == "signout":
            return ["gnome-session-quit", "--logout", "--no-prompt"]
        if action == "lock":
            return ["loginctl", "lock-session"]
        if action == "monitoroff":
            return ["xset", "dpms", "force", "off"]

    elif system == "Darwin":
        mac_media = {
            "media_play_pause": 16,
            "media_next": 17,
            "media_previous": 18,
            "volume_up": 72,
            "volume_down": 73,
            "volume_mute": 74,
        }
        if action in mac_media:
            return ["osascript", "-e", f'tell application "System Events" to key code {mac_media[action]}']
        if action == "sleep":
            return ["pmset", "sleepnow"]
        if action == "hibernate":
            return ["pmset", "hibernatemode", "25"]
        if action == "shutdown":
            return ["osascript", "-e", 'tell application "System Events" to shut down']
        if action == "restart":
            return ["osascript", "-e", 'tell application "System Events" to restart']
        if action == "signout":
            return ["osascript", "-e", 'tell application "System Events" to log out']
        if action == "lock":
            return ["pmset", "displaysleepnow"]
        if action == "monitoroff":
            return ["pmset", "displaysleepnow"]

    return None


def build_cancel_command() -> list[str] | None:
    system = platform.system()
    if system == "Windows":
        return ["shutdown.exe", "/a"]
    if system == "Linux":
        return ["shutdown", "-c"]
    return None


# --------------------------------------------------------------------------
# HTTP server
# --------------------------------------------------------------------------

class PowerServer(ThreadingHTTPServer):
    daemon_threads = True
    # On Windows SO_REUSEADDR would let a second server bind the same port next to the first.
    allow_reuse_address = platform.system() != "Windows"

    def __init__(
        self,
        address: tuple[str, int],
        token: str,
        dry_run: bool,
        mac: str | None = None,
        pair_code: str | None = None,
    ):
        super().__init__(address, PowerHandler)
        self.token = token
        self.dry_run = dry_run
        self.mac = normalize_mac(mac)
        self.pair_code = pair_code or f"{secrets.randbelow(1_000_000):06d}"

        # Pairing brute-force protection
        self.pair_failures = 0
        self.pair_locked_until = 0.0
        self.pair_lock = threading.Lock()

        # Delayed sleep timer
        self._lock = threading.Lock()
        self._pending_timer: threading.Timer | None = None
        self._pending_run_at: float | None = None
        self._pending_action: str | None = None
        self._pending_client: str | None = None
        self._timers: list[threading.Timer] = []

        # Schedules and last action (shown in /stats and /ping)
        self.last_action: dict | None = None
        self.schedule_lock = threading.Lock()
        self._fired: dict[str, float] = {}
        self._skips: dict[str, set[float]] = {}

        # State that survives a hand-off between the boot server and the tray app
        # (or a restart): pending timers, skipped occurrences and fired schedules.
        self._pending_state_file = STATE_DIR / PENDING_STATE_FILE
        self._scheduler_state_file = STATE_DIR / SCHEDULER_STATE_FILE
        self._load_scheduler_state()
        self._restore_pending()

    # -- recurring schedules ----------------------------------------------

    # -- persistent schedule bookkeeping ----------------------------------

    def _load_scheduler_state(self) -> None:
        try:
            data = json.loads(self._scheduler_state_file.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return
        if not isinstance(data, dict):
            return
        fired = data.get("fired")
        if isinstance(fired, dict):
            for key, value in fired.items():
                if isinstance(key, str) and isinstance(value, (int, float)) and not isinstance(value, bool):
                    self._fired[key] = float(value)
        skips = data.get("skips")
        if isinstance(skips, dict):
            for key, values in skips.items():
                if isinstance(key, str) and isinstance(values, list):
                    self._skips[key] = {
                        float(value)
                        for value in values
                        if isinstance(value, (int, float)) and not isinstance(value, bool)
                    }

    def _save_scheduler_state_locked(self) -> None:
        """Caller holds schedule_lock."""
        _atomic_write_json(
            self._scheduler_state_file,
            {
                "fired": self._fired,
                "skips": {key: sorted(values) for key, values in self._skips.items()},
            },
        )

    def _effective_next(self, schedule: dict, now: float, skips: dict[str, set[float]]) -> float | None:
        """Next occurrence for display, stepping over skipped occurrences."""
        skipped = skips.get(schedule["id"], set())
        try:
            candidate = next_occurrence(schedule, now)
            while candidate in skipped:
                candidate = next_occurrence(schedule, candidate + 0.5)
            return candidate
        except ValueError:
            return None

    def schedules_info(self, now: float | None = None) -> list[dict]:
        current = time.time() if now is None else now
        with self.schedule_lock:
            skips = {key: set(value) for key, value in self._skips.items()}
        result = []
        for schedule in load_schedules():
            upcoming = self._effective_next(schedule, current, skips)
            if upcoming is None:
                continue
            result.append(
                {
                    "id": schedule["id"],
                    "label": schedule["label"],
                    "action": schedule["action"],
                    "at": schedule["at"],
                    "days": schedule["daysSummary"],
                    "nextRunAt": int(upcoming * 1000),
                }
            )
        return result

    def skip_schedule(self, schedule_id: str, now: float | None = None) -> int | None:
        """Skip the next occurrence of one schedule. Returns its new next run (ms), or None."""
        current = time.time() if now is None else now
        for schedule in load_schedules():
            if schedule["id"] != schedule_id:
                continue
            with self.schedule_lock:
                skipped = self._skips.setdefault(schedule_id, set())
                try:
                    upcoming = next_occurrence(schedule, current)
                    while upcoming in skipped:
                        upcoming = next_occurrence(schedule, upcoming + 0.5)
                    skipped.add(upcoming)
                    following = self._effective_next(schedule, current, self._skips)
                    self._save_scheduler_state_locked()
                except ValueError:
                    return None
            log(f"Skipping next '{schedule_id}' ({datetime.fromtimestamp(upcoming):%a %H:%M})")
            return int(following * 1000) if following is not None else None
        return None

    def check_schedules(self, now: float | None = None) -> list[str]:
        """Run any schedule whose time fell within the grace window. Returns fired ids."""
        current = time.time() if now is None else now
        due: list[dict] = []
        changed = False
        for schedule in load_schedules():
            try:
                candidate = next_occurrence(schedule, current - SCHEDULE_GRACE_SECONDS)
            except ValueError:
                continue
            if candidate > current:
                continue  # next occurrence is still in the future
            schedule_id = schedule["id"]
            with self.schedule_lock:
                skipped = self._skips.get(schedule_id)
                if skipped and candidate in skipped:
                    skipped.discard(candidate)
                    changed = True
                    continue
                if self._fired.get(schedule_id) == candidate:
                    continue
                self._fired[schedule_id] = candidate
                changed = True
            due.append(schedule)
        if changed:
            with self.schedule_lock:
                self._save_scheduler_state_locked()
        for schedule in due:
            log(f"Schedule '{schedule['id']}' fired: {schedule['action']}")
            self._run(schedule["action"], "schedule", None, f"schedule:{schedule['id']}")
        return [schedule["id"] for schedule in due]

    # -- pending delayed action ------------------------------------------

    def pending_info(self) -> dict | None:
        with self._lock:
            if self._pending_timer is not None and self._pending_run_at is not None and self._pending_action is not None:
                return {"action": self._pending_action, "runAt": int(self._pending_run_at * 1000)}
            return None

    def clear_pending(self, keep_state: bool = False) -> None:
        with self._lock:
            if self._pending_timer is not None:
                self._pending_timer.cancel()
            self._pending_timer = None
            self._pending_run_at = None
            self._pending_action = None
            self._pending_client = None
            if not keep_state:
                _delete_file(self._pending_state_file)

    def _restore_pending(self) -> None:
        try:
            data = json.loads(self._pending_state_file.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return
        if not isinstance(data, dict):
            _delete_file(self._pending_state_file)
            return
        action = data.get("action")
        run_at = data.get("runAt")
        if (
            action not in ALLOWED_DELAYED
            or not isinstance(run_at, (int, float))
            or isinstance(run_at, bool)
        ):
            _delete_file(self._pending_state_file)
            return
        run_at = float(run_at)
        delay = run_at - time.time()
        if delay < -PENDING_RESTORE_GRACE_SECONDS:
            # Long overdue (the PC was off through it): don't surprise the user later.
            _delete_file(self._pending_state_file)
            return
        client = data.get("client") if isinstance(data.get("client"), str) else "previous session"
        delay = max(delay, ACTION_DELAY_SECONDS)
        self._arm_pending(action, delay, client, run_at=run_at)
        log(f"Restored pending {action} for {datetime.fromtimestamp(run_at):%H:%M:%S}.")

    def _arm_pending(self, action: str, delay: float, client_ip: str, run_at: float | None = None) -> None:
        target_run_at = time.time() + delay if run_at is None else run_at
        holder: dict[str, threading.Timer] = {}

        def fire() -> None:
            with self._lock:
                if holder.get("timer") is not self._pending_timer:
                    return  # replaced by a newer pending action
                self._pending_timer = None
                self._pending_run_at = None
                self._pending_action = None
                self._pending_client = None
                _delete_file(self._pending_state_file)
            self._run(action, client_ip, None, action)

        with self._lock:
            if self._pending_timer is not None:
                self._pending_timer.cancel()
            timer = threading.Timer(max(0.0, delay), fire)
            timer.daemon = True
            holder["timer"] = timer
            self._pending_timer = timer
            self._pending_run_at = target_run_at
            self._pending_action = action
            self._pending_client = client_ip
            _atomic_write_json(
                self._pending_state_file,
                {"action": action, "runAt": target_run_at, "client": client_ip},
            )
            timer.start()

    def schedule_pending(self, action: str, delay: float, client_ip: str) -> None:
        log(f"Request from {client_ip}: {action} in {int(round(delay))}s")
        self._arm_pending(action, delay, client_ip, run_at=time.time() + delay)

    # -- immediate actions ------------------------------------------------

    def schedule(
        self,
        action: str,
        client_ip: str,
        delay: float = ACTION_DELAY_SECONDS,
        command: list[str] | str | None = None,
        label: str | None = None,
    ) -> None:
        """Run an action shortly after the HTTP response has gone out."""
        name = label or action
        log(f"Request from {client_ip}: {name}")
        timer = threading.Timer(delay, self._run, args=(action, client_ip, command, name))
        timer.daemon = True
        timer.start()
        with self._lock:
            self._timers.append(timer)

    def run_scene(self, scene: dict, client_ip: str) -> None:
        """Run a scene's steps in order, slightly spaced out, after the HTTP reply."""
        steps = scene["steps"]
        log(f"Request from {client_ip}: scene {scene['id']} ({' -> '.join(steps)})")
        for index, action in enumerate(steps):
            delay = ACTION_DELAY_SECONDS + index * SCENE_STEP_DELAY
            timer = threading.Timer(
                delay, self._run, args=(action, client_ip, None, f"scene:{scene['id']}:{action}")
            )
            timer.daemon = True
            timer.start()
            with self._lock:
                self._timers.append(timer)

    def remember_timer(self, timer: threading.Timer) -> None:
        with self._lock:
            self._timers.append(timer)

    def cancel_pending(self, client_ip: str) -> None:
        log(f"Request from {client_ip}: cancel")
        self.clear_pending()
        if self.dry_run:
            log("[dry-run] Would run: shutdown /a (cancel any pending OS shutdown)")
            return
        command = build_cancel_command()
        if command is None:
            return
        timer = threading.Timer(0.2, self._run, args=("cancel", client_ip, command, "cancel"))
        timer.daemon = True
        timer.start()
        with self._lock:
            self._timers.append(timer)

    def _run(
        self,
        action: str,
        client_ip: str,
        command: list[str] | str | None = None,
        label: str | None = None,
    ) -> None:
        name = label or action
        if action != CANCEL_ACTION and label != "cancel":
            recorded = name.split(":", 1)[1] if name.startswith("custom:") else action
            self.last_action = {"action": recorded, "at": int(time.time() * 1000), "client": client_ip}
        if command is None:
            command = build_command(action)
        if command is None:
            log(f"Action '{action}' is not supported on {platform.system()}.")
            return

        if self.dry_run:
            text = " ".join(command) if isinstance(command, (list, tuple)) else str(command)
            log(f"[dry-run] Would run: {text}")
            return

        # Boot-time server runs as SYSTEM in session 0: run desktop commands in the user's session.
        if _session_zero():
            if isinstance(command, str):
                if launch_in_interactive_session(["cmd.exe", "/c", command]):
                    log(f"Ran '{name}' for {client_ip} (in the user session).")
                    return
            elif action in INTERACTIVE_ACTIONS:
                if launch_in_interactive_session(command):
                    log(f"Ran '{name}' for {client_ip} (in the user session).")
                    return

        kwargs: dict = {"stdout": subprocess.DEVNULL, "stderr": subprocess.DEVNULL}
        if platform.system() == "Windows":
            kwargs["creationflags"] = getattr(subprocess, "CREATE_NO_WINDOW", 0)
        try:
            if isinstance(command, str):
                subprocess.Popen(command, shell=True, **kwargs)
            else:
                subprocess.Popen(command, **kwargs)
            log(f"Ran '{name}' for {client_ip}.")
        except OSError as exc:
            log(f"Could not run '{name}': {exc}")

    def shutdown_all(self) -> None:
        """Cancel timers; called when the server stops.

        Keeps pending_action.json so the server that takes over the port (or the
        tray app after a restart) can re-arm the delayed action.
        """
        self.clear_pending(keep_state=True)
        with self._lock:
            timers = list(self._timers)
            self._timers.clear()
        for timer in timers:
            timer.cancel()


def build_info_payload(server: PowerServer) -> dict:
    return {
        "ok": True,
        "message": "PowerMote server is running",
        "apiVersion": API_VERSION,
        "serverVersion": SERVER_VERSION,
        "hostname": socket.gethostname(),
        "os": f"{platform.system()} {platform.release()}",
        "mac": server.mac,
        "actions": list(IMMEDIATE_ACTIONS),
        "customActions": list(load_custom_commands()),
        "pending": server.pending_info(),
        "schedules": server.schedules_info(),
        "scenes": load_scenes(),
        **quick_status(),
    }


class PowerHandler(BaseHTTPRequestHandler):
    server: PowerServer
    protocol_version = "HTTP/1.1"
    server_version = "PowerMote/1.1"

    def log_message(self, format: str, *args) -> None:  # noqa: A002
        # Request logging is done by PowerServer so the output stays readable.
        pass

    # -- plumbing ---------------------------------------------------------

    def _send_bytes(self, status: int, content_type: str, body: bytes) -> None:
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Connection", "close")
        self.end_headers()
        try:
            self.wfile.write(body)
            self.wfile.flush()
        except OSError:
            pass
        self.close_connection = True

    def _send_json(self, status: int, payload: dict) -> None:
        self._send_bytes(status, "application/json; charset=utf-8", json.dumps(payload).encode("utf-8"))

    def _authorized(self) -> bool:
        supplied = self.headers.get("X-Auth-Token", "")
        return hmac.compare_digest(supplied.encode("utf-8"), self.server.token.encode("utf-8"))

    def _reject_unauthorized(self) -> None:
        log(f"Rejected request from {self.client_address[0]}: wrong or missing token")
        # A small pause makes guessing tokens slow.
        time.sleep(0.5)
        self._send_json(401, {"ok": False, "error": "Invalid or missing token"})

    def _read_json(self, max_bytes: int = MAX_BODY_BYTES) -> dict | None:
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            length = 0
        if length <= 0 or length > max_bytes:
            self._send_json(400, {"ok": False, "error": "Invalid request body"})
            return None
        try:
            payload = json.loads(self.rfile.read(length).decode("utf-8"))
        except (UnicodeDecodeError, ValueError):
            self._send_json(400, {"ok": False, "error": "Body must be JSON"})
            return None
        if not isinstance(payload, dict):
            self._send_json(400, {"ok": False, "error": "Body must be a JSON object"})
            return None
        return payload

    # -- routes -----------------------------------------------------------

    def do_GET(self) -> None:  # noqa: N802
        path = self.path.split("?", 1)[0]
        if path == "/webhook":
            self._handle_webhook()
            return

        if path == "/":
            # The status page shows the token and pairing code, so only this PC may see it.
            if self.client_address[0] not in LOOPBACK_CLIENTS:
                self._send_json(404, {"ok": False, "error": "Not found"})
                return
            page = render_status_page(self.server).encode("utf-8")
            self._send_bytes(200, "text/html; charset=utf-8", page)
            return

        if path not in ("/ping", "/stats"):
            self._send_json(404, {"ok": False, "error": "Not found"})
            return
        if not self._authorized():
            self._reject_unauthorized()
            return
        if path == "/stats":
            self._send_json(200, collect_stats(self.server))
        else:
            self._send_json(200, build_info_payload(self.server))

    def do_POST(self) -> None:  # noqa: N802
        path = self.path.split("?", 1)[0]
        if path == "/webhook":
            self._handle_webhook()
            return
        if path == "/pair":
            self._handle_pair()
            return
        if path not in ("/action", "/clipboard", "/open", "/upload", "/schedules/skip", "/scene"):
            self._send_json(404, {"ok": False, "error": "Not found"})
            return
        if not self._authorized():
            self._reject_unauthorized()
            return
        if path == "/action":
            self._handle_action()
        elif path == "/clipboard":
            self._handle_clipboard()
        elif path == "/open":
            self._handle_open()
        elif path == "/upload":
            self._handle_upload()
        elif path == "/scene":
            self._handle_scene()
        else:
            self._handle_schedule_skip()

    # -- send-to-PC helpers --------------------------------------------------

    def _handle_clipboard(self) -> None:
        payload = self._read_json(max_bytes=MAX_CLIPBOARD_BYTES)
        if payload is None:
            return
        text = payload.get("text")
        if not isinstance(text, str) or not text.strip():
            self._send_json(400, {"ok": False, "error": "Text must not be empty."})
            return
        if len(text) > MAX_CLIPBOARD_CHARS:
            self._send_json(400, {"ok": False, "error": f"Text is too long (limit {MAX_CLIPBOARD_CHARS} characters)."})
            return
        if self.server.dry_run:
            log(f"Request from {self.client_address[0]}: clipboard ({len(text)} chars)")
            log(f"[dry-run] Would copy to clipboard: {text[:80]!r}")
            self._send_json(200, {"ok": True, "action": "clipboard", "message": "Copied to your PC's clipboard."})
            return
        ok, error = set_clipboard(text)
        client_ip = self.client_address[0]
        if not ok:
            log(f"Clipboard from {client_ip} failed: {error}")
            self._send_json(500, {"ok": False, "error": f"Could not write to the PC clipboard: {error}"})
            return
        log(f"Request from {client_ip}: clipboard ({len(text)} chars)")
        self._send_json(200, {"ok": True, "action": "clipboard", "message": "Copied to your PC's clipboard."})

    def _handle_open(self) -> None:
        payload = self._read_json()
        if payload is None:
            return
        url = payload.get("url")
        if not isinstance(url, str):
            self._send_json(400, {"ok": False, "error": "URL must be text."})
            return
        url = url.strip()
        if len(url) > MAX_URL_LENGTH or any(ch.isspace() or ch == '"' or ord(ch) < 32 for ch in url):
            self._send_json(400, {"ok": False, "error": "That does not look like a valid link."})
            return
        parsed_url = urllib.parse.urlparse(url)
        if parsed_url.scheme not in ("http", "https") or not parsed_url.netloc:
            self._send_json(400, {"ok": False, "error": "Only http:// and https:// links can be opened."})
            return
        client_ip = self.client_address[0]
        self._send_json(200, {"ok": True, "action": "open", "url": url, "message": "Opening the link on your PC."})
        timer = threading.Timer(0.2, self._run_open, args=(url, client_ip))
        timer.daemon = True
        timer.start()
        self.server.remember_timer(timer)

    def _run_open(self, url: str, client_ip: str) -> None:
        log(f"Request from {client_ip}: open {url[:120]}")
        if self.server.dry_run:
            log(f"[dry-run] Would open: {url[:200]}")
            return
        ok, error = open_url(url)
        if ok:
            self.server.last_action = {"action": "open_link", "at": int(time.time() * 1000), "client": client_ip}
            log(f"Opened link for {client_ip}.")
        else:
            log(f"Could not open link: {error}")

    def _handle_upload(self) -> None:
        parsed = urllib.parse.urlparse(self.path)
        query = urllib.parse.parse_qs(parsed.query)
        raw_name = (query.get("name") or ["file"])[0]
        name = sanitize_filename(raw_name)
        try:
            length = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            length = 0
        if length <= 0:
            self._send_json(400, {"ok": False, "error": "Empty file (Content-Length is required)."})
            return
        if length > MAX_UPLOAD_BYTES:
            self._send_json(413, {"ok": False, "error": f"File is too large (limit {MAX_UPLOAD_BYTES // (1024 * 1024)} MB)."})
            return

        try:
            directory = upload_directory()
            directory.mkdir(parents=True, exist_ok=True)
            target = unique_upload_path(directory, name)
            partial = target.with_name(target.name + ".part")
        except OSError as exc:
            self._send_json(500, {"ok": False, "error": f"Could not prepare the upload folder: {exc}"})
            return

        remaining = length
        written = 0
        client_ip = self.client_address[0]
        try:
            with open(partial, "wb") as handle:
                while remaining > 0:
                    chunk = self.rfile.read(min(65536, remaining))
                    if not chunk:
                        raise ConnectionError("upload ended early")
                    handle.write(chunk)
                    remaining -= len(chunk)
                    written += len(chunk)
            os.replace(partial, target)
        except (OSError, ConnectionError) as exc:
            try:
                partial.unlink(missing_ok=True)
            except OSError:
                pass
            log(f"Upload from {client_ip} failed: {exc}")
            self._send_json(500, {"ok": False, "error": f"Upload failed: {exc}"})
            return

        self.server.last_action = {"action": "upload", "at": int(time.time() * 1000), "client": client_ip}
        log(f"Uploaded {target.name} ({written} bytes) from {client_ip}.")
        self._send_json(
            200,
            {
                "ok": True,
                "action": "upload",
                "name": target.name,
                "path": str(target),
                "size": written,
                "message": f"Saved to {target}",
            },
        )

    def _handle_schedule_skip(self) -> None:
        payload = self._read_json()
        if payload is None:
            return
        schedule_id = str(payload.get("id", "")).strip()
        next_run = self.server.skip_schedule(schedule_id)
        if next_run is None:
            self._send_json(404, {"ok": False, "error": "No such schedule in pc_server_config.json."})
            return
        self._send_json(200, {"ok": True, "action": "skip_schedule", "id": schedule_id, "nextRunAt": next_run})

    def _handle_scene(self) -> None:
        payload = self._read_json()
        if payload is None:
            return
        scene_id = str(payload.get("id", "")).strip()
        scene = next((item for item in load_scenes() if item["id"] == scene_id), None)
        if scene is None:
            self._send_json(404, {"ok": False, "error": "No such scene in pc_server_config.json."})
            return
        self._send_json(
            200,
            {
                "ok": True,
                "action": "scene",
                "id": scene["id"],
                "label": scene["label"],
                "steps": scene["steps"],
                "message": f"Running scene: {scene['label']}",
            },
        )
        self.server.run_scene(scene, self.client_address[0])

    def _handle_webhook(self) -> None:
        """Unauthenticated-by-header trigger for IFTTT / Google Home / Home Assistant.

        Authorised by ?key=<webhookKey from pc_server_config.json> instead of the token header.
        """
        parsed = urllib.parse.urlparse(self.path)
        query = urllib.parse.parse_qs(parsed.query)
        key = (query.get("key") or [""])[0]
        client_ip = self.client_address[0]
        configured = webhook_key()
        if not configured:
            self._send_json(403, {"ok": False, "error": "Webhook is disabled. Add \"webhookKey\" to pc_server_config.json."})
            return
        if not hmac.compare_digest(key.encode("utf-8"), configured.encode("utf-8")):
            log(f"Rejected webhook from {client_ip}: wrong key")
            time.sleep(0.5)
            self._send_json(403, {"ok": False, "error": "Wrong webhook key."})
            return

        action = (query.get("action") or [""])[0].strip().lower()
        if action == CANCEL_ACTION:
            log(f"Request from {client_ip}: webhook cancel")
            self._send_json(200, {"ok": True, "action": CANCEL_ACTION})
            self.server.cancel_pending(client_ip)
            return
        if action not in IMMEDIATE_ACTIONS:
            self._send_json(
                400,
                {"ok": False, "error": f"Unknown action. Use one of: {', '.join(IMMEDIATE_ACTIONS)}, {CANCEL_ACTION}"},
            )
            return

        delay_raw = (query.get("delaySeconds") or [None])[0]
        if delay_raw is not None:
            if action not in ALLOWED_DELAYED:
                self._send_json(400, {"ok": False, "error": f"Only {', '.join(ALLOWED_DELAYED)} can be delayed."})
                return
            try:
                delay = float(delay_raw)
            except ValueError:
                delay = 0
            if not 1 <= delay <= MAX_SLEEP_DELAY_SECONDS:
                self._send_json(400, {"ok": False, "error": f"delaySeconds must be between 1 and {MAX_SLEEP_DELAY_SECONDS}."})
                return
            run_at_ms = int((time.time() + delay) * 1000)
            self._send_json(200, {"ok": True, "action": action, "scheduledFor": run_at_ms})
            log(f"Request from {client_ip}: webhook {action} in {int(round(delay))}s")
            self.server.schedule_pending(action, delay, client_ip)
            return

        self._send_json(200, {"ok": True, "action": action})
        self.server.schedule(action, client_ip, label=f"webhook {action}")

    # -- /pair --------------------------------------------------------------

    def _handle_pair(self) -> None:
        payload = self._read_json()
        if payload is None:
            return
        code = str(payload.get("code", "")).strip()
        server = self.server
        now = time.time()

        with server.pair_lock:
            if now < server.pair_locked_until:
                wait = int(server.pair_locked_until - now) + 1
                self._send_json(429, {"ok": False, "error": f"Too many wrong codes. Try again in {wait} seconds."})
                return
            if code and hmac.compare_digest(code.encode("utf-8"), server.pair_code.encode("utf-8")):
                server.pair_failures = 0
                allowed = True
            else:
                allowed = False
                server.pair_failures += 1
                if server.pair_failures >= PAIR_MAX_FAILURES:
                    server.pair_failures = 0
                    server.pair_locked_until = now + PAIR_LOCKOUT_SECONDS

        if not allowed:
            log(f"Rejected pairing from {self.client_address[0]}: wrong code")
            time.sleep(0.5)
            self._send_json(401, {"ok": False, "error": "Wrong pairing code. Check the code shown on the PC."})
            return

        log(f"Paired with {self.client_address[0]}")
        response = build_info_payload(server)
        response["message"] = "Paired"
        response["token"] = server.token
        self._send_json(200, response)

    # -- /action ------------------------------------------------------------

    def _handle_action(self) -> None:
        payload = self._read_json()
        if payload is None:
            return
        action = str(payload.get("action", "")).strip().lower()
        client_ip = self.client_address[0]

        if action == CANCEL_ACTION:
            self._send_json(200, {"ok": True, "action": CANCEL_ACTION})
            self.server.cancel_pending(client_ip)
            return

        if action == CUSTOM_ACTION:
            name = str(payload.get("name", "")).strip()
            commands = load_custom_commands()
            if name not in commands:
                self._send_json(
                    400,
                    {"ok": False, "error": "Unknown custom button. Check the \"commands\" list in pc_server_config.json."},
                )
                return
            self._send_json(200, {"ok": True, "action": CUSTOM_ACTION, "name": name})
            self.server.schedule(CUSTOM_ACTION, client_ip, command=commands[name], label=f"custom:{name}")
            return

        if action not in IMMEDIATE_ACTIONS:
            self._send_json(
                400,
                {"ok": False, "error": f"Unknown action. Use one of: {', '.join(IMMEDIATE_ACTIONS)}, {CANCEL_ACTION}, {CUSTOM_ACTION}"},
            )
            return

        delay_raw = payload.get("delaySeconds")
        if delay_raw is not None:
            if action not in ALLOWED_DELAYED:
                self._send_json(
                    400,
                    {"ok": False, "error": f"Only {', '.join(ALLOWED_DELAYED)} can be delayed."},
                )
                return
            if isinstance(delay_raw, bool) or not isinstance(delay_raw, (int, float)) or not 1 <= delay_raw <= MAX_SLEEP_DELAY_SECONDS:
                self._send_json(400, {"ok": False, "error": f"delaySeconds must be between 1 and {MAX_SLEEP_DELAY_SECONDS}."})
                return
            delay = float(delay_raw)
            run_at_ms = int((time.time() + delay) * 1000)
            self._send_json(200, {"ok": True, "action": action, "scheduledFor": run_at_ms})
            self.server.schedule_pending(action, delay, client_ip)
            return

        # Reply first, then run the command, so the phone gets its answer
        # before the PC goes to sleep or shuts down.
        self._send_json(200, {"ok": True, "action": action})
        self.server.schedule(action, client_ip)


# --------------------------------------------------------------------------
# Status page (localhost only)
# --------------------------------------------------------------------------

def render_status_page(server: PowerServer) -> str:
    port = server.server_address[1]
    primary = primary_address()
    pending = server.pending_info()
    if pending:
        run_at = datetime.fromtimestamp(pending["runAt"] / 1000.0)
        pending_text = f"{pending['action']} at {run_at:%H:%M:%S}"
    else:
        pending_text = "None"
    commands = load_custom_commands()
    custom_text = ", ".join(commands.keys()) if commands else "None"
    schedules = server.schedules_info()
    if schedules:
        schedules_text = "; ".join(
            "{} {} {} -> next {}".format(
                sched["label"] or sched["action"], sched["at"], sched["days"],
                datetime.fromtimestamp(sched["nextRunAt"] / 1000.0).strftime("%a %H:%M"),
            )
            for sched in schedules
        )
    else:
        schedules_text = "None"

    scenes_text = "; ".join(f"{scene['label']}: {' -> '.join(scene['steps'])}" for scene in load_scenes()) or "None"

    rows = [
        ("Token", server.token),
        ("Server version", f"{SERVER_VERSION} (API {API_VERSION})"),
        ("Pending action", pending_text),
        ("Scheduled actions", schedules_text),
        ("Scenes", scenes_text),
        ("Custom buttons", custom_text),
        ("Upload folder", str(upload_directory())),
        ("Wake-on-LAN MAC", server.mac or "Not detected"),
    ]
    table_rows = "\n".join(
        f"<tr><th>{html.escape(str(label))}</th><td><code>{html.escape(str(value))}</code></td></tr>"
        for label, value in rows
    )
    log_hint = f"Server log: <code>{html.escape(str(_LOG_PATH))}</code>" if _LOG_PATH else "The console window shows live requests."
    pair_code = html.escape(str(server.pair_code))
    pc_address = html.escape(str(primary or "Run ipconfig to see it"))
    css = """
:root {
  --bg: #0a0c10;
  --surface: #10141c;
  --surface-3: #1e232c;
  --stroke: #2b2f36;
  --stroke-strong: #3a4150;
  --text: #eeeff1;
  --muted: #adb1ba;
  --accent: #5b8cff;
  --accent-soft: #a1c1fe;
  --success: #2dd4bf;
  --mono: ui-monospace, "Cascadia Mono", "Cascadia Code", Consolas, monospace;
  --sans: "Inter", "Segoe UI Variable Text", "Segoe UI", system-ui, -apple-system, sans-serif;
  --display: "Space Grotesk", "Segoe UI Variable Display", "Segoe UI", system-ui, -apple-system, sans-serif;
}
* { box-sizing: border-box; }
html { color-scheme: dark; }
body {
  margin: 0;
  min-height: 100vh;
  background:
    radial-gradient(900px 480px at 10% -12%, rgba(91, 140, 255, 0.26), transparent 62%),
    radial-gradient(760px 420px at 96% 4%, rgba(45, 212, 191, 0.10), transparent 58%),
    var(--bg);
  color: var(--text);
  font: 15px/1.55 var(--sans);
  -webkit-font-smoothing: antialiased;
}
.grid {
  position: fixed;
  inset: 0;
  pointer-events: none;
  background-image:
    linear-gradient(rgba(238, 239, 241, 0.05) 1px, transparent 1px),
    linear-gradient(90deg, rgba(238, 239, 241, 0.05) 1px, transparent 1px);
  background-size: 56px 56px;
  -webkit-mask-image: radial-gradient(920px 620px at 18% 0%, #000 20%, transparent 78%);
  mask-image: radial-gradient(920px 620px at 18% 0%, #000 20%, transparent 78%);
}
main {
  position: relative;
  max-width: 980px;
  margin: 0 auto;
  padding: 28px 24px 44px;
}
.topbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 56px;
}
.brand { display: inline-flex; align-items: center; gap: 11px; }
.brand-mark {
  width: 34px;
  height: 34px;
  border-radius: 11px;
  display: grid;
  place-items: center;
  color: #111111;
  background: var(--accent);
  box-shadow: 0 8px 24px rgba(91, 140, 255, 0.35);
}
.brand-name { font: 600 18px/1 var(--display); letter-spacing: -0.01em; }
.status-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 7px 13px;
  border-radius: 999px;
  font: 500 12.5px/1 var(--sans);
  color: var(--text);
  background: rgba(45, 212, 191, 0.12);
  border: 1px solid rgba(45, 212, 191, 0.32);
}
.status-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--success);
  box-shadow: 0 0 0 3px rgba(45, 212, 191, 0.18);
}
@media (prefers-reduced-motion: no-preference) {
  .status-dot { animation: pulse 2.4s ease-in-out infinite; }
}
@keyframes pulse {
  0%, 100% { box-shadow: 0 0 0 3px rgba(45, 212, 191, 0.18); }
  50% { box-shadow: 0 0 0 6px rgba(45, 212, 191, 0.05); }
}
.eyebrow {
  margin: 0 0 14px;
  font: 600 11.5px/1 var(--sans);
  letter-spacing: 0.18em;
  text-transform: uppercase;
  color: var(--accent-soft);
}
.hero { max-width: 760px; margin-bottom: 34px; }
h1 {
  margin: 0 0 16px;
  font: 700 clamp(40px, 7vw, 68px)/1.02 var(--display);
  letter-spacing: -0.035em;
  color: var(--text);
}
.h1-dot { color: var(--accent); }
.lede { margin: 0; max-width: 56ch; color: var(--muted); font-size: 16.5px; line-height: 1.6; }
.panel {
  background: linear-gradient(180deg, rgba(22, 25, 32, 0.96), rgba(13, 16, 22, 0.96));
  border: 1px solid var(--stroke);
  border-radius: 26px;
  overflow: hidden;
  box-shadow: 0 30px 80px rgba(0, 0, 0, 0.45);
}
.panel-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px 20px;
  border-bottom: 1px solid var(--stroke);
  background: rgba(255, 255, 255, 0.015);
}
.traffic { display: inline-flex; gap: 6px; margin-right: 4px; }
.traffic i { width: 9px; height: 9px; border-radius: 50%; background: var(--stroke-strong); }
.traffic i:first-child { background: var(--accent); }
.panel-title { font: 500 13.5px/1 var(--display); color: var(--text); }
.panel-tag {
  margin-left: auto;
  padding: 5px 9px;
  border: 1px solid var(--stroke);
  border-radius: 999px;
  font: 500 11px/1 var(--mono);
  color: var(--muted);
}
.quick {
  display: grid;
  grid-template-columns: 1.05fr 0.95fr;
  gap: 14px;
  padding: 20px;
}
.quick-card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  min-width: 0;
  padding: 20px 22px;
  border-radius: 18px;
  background: var(--surface-3);
  border: 1px solid var(--stroke);
}
.quick-primary {
  background:
    radial-gradient(420px 200px at 100% 0%, rgba(91, 140, 255, 0.34), transparent 70%),
    linear-gradient(135deg, #182651, #273d7d);
  border-color: rgba(161, 193, 254, 0.30);
}
.quick-label {
  font: 600 11px/1 var(--sans);
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: var(--accent-soft);
}
.quick-primary .quick-label { color: #c5d9fd; }
.quick-code {
  font: 700 clamp(34px, 6vw, 46px)/1.05 var(--display);
  letter-spacing: 0.10em;
  color: #eeeff1;
}
.quick-address {
  font: 600 clamp(21px, 3.2vw, 27px)/1.2 var(--mono);
  letter-spacing: -0.01em;
  color: var(--text);
  word-break: break-all;
}
.quick-note { color: var(--muted); font-size: 12.5px; line-height: 1.45; }
.quick-primary .quick-note { color: #c5d9fd; }
.mono { font-family: var(--mono); }
table { width: 100%; border-collapse: collapse; }
th, td { padding: 11px 20px; text-align: left; border-top: 1px solid var(--stroke); vertical-align: top; }
th { width: 30%; min-width: 150px; color: var(--muted); font-weight: 500; font-size: 13px; white-space: nowrap; }
td code { font: 13.5px/1.5 var(--mono); color: var(--accent-soft); word-break: break-word; overflow-wrap: anywhere; }
footer {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 8px 24px;
  margin-top: 22px;
  color: var(--muted);
  font-size: 12.5px;
}
footer p { margin: 0; }
footer code { font-family: var(--mono); color: var(--muted); word-break: break-word; }
@media (max-width: 540px) {
  main { padding: 22px 16px 36px; }
  .topbar { margin-bottom: 38px; }
  .quick { grid-template-columns: 1fr; padding: 14px; }
  .quick-card { padding: 18px; }
  tr { display: block; padding: 13px 0; border-top: 1px solid var(--stroke); }
  th, td { display: block; padding: 0 18px; border-top: 0; }
  th { width: auto; padding-bottom: 4px; }
}
"""
    return f"""<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>PowerMote status</title>
<style>{css}</style>
</head>
<body>
<div class="grid" aria-hidden="true"></div>
<main>
  <header class="topbar">
    <span class="brand">
      <span class="brand-mark" aria-hidden="true"><svg viewBox="0 0 24 24" width="18" height="18"><path d="M13 2 4.5 13.5H11L10 22l9-12h-6.5L13 2Z" fill="currentColor"/></svg></span>
      <span class="brand-name">PowerMote</span>
    </span>
    <span class="status-pill"><span class="status-dot" aria-hidden="true"></span> Server running</span>
  </header>

  <section class="hero">
    <p class="eyebrow">PC remote · localhost</p>
    <h1>PowerMote is running<span class="h1-dot">.</span></h1>
    <p class="lede">Enter these in the PowerMote app on your phone, or use the pairing code to connect without typing the token.</p>
  </section>

  <section class="panel" aria-label="Connection details">
    <div class="panel-bar">
      <span class="traffic" aria-hidden="true"><i></i><i></i><i></i></span>
      <span class="panel-title">Connect a phone</span>
      <span class="panel-tag">API {API_VERSION}</span>
    </div>

    <div class="quick">
      <div class="quick-card quick-primary">
        <span class="quick-label">Pairing code</span>
        <strong class="quick-code">{pair_code}</strong>
        <span class="quick-note">Type this in the app to pair without typing the token.</span>
      </div>
      <div class="quick-card">
        <span class="quick-label">PC address</span>
        <strong class="quick-address">{pc_address}</strong>
        <span class="quick-note">Port <span class="mono">{port}</span> · phone on the same Wi-Fi</span>
      </div>
    </div>

    <table>
      <tbody>
{table_rows}
      </tbody>
    </table>
  </section>

  <footer>
    <p>This page is only shown on this PC (127.0.0.1).</p>
    <p>{log_hint}</p>
  </footer>
</main>
</body>
</html>
"""


# --------------------------------------------------------------------------
# LAN discovery responder (UDP)
# --------------------------------------------------------------------------

class DiscoveryResponder(threading.Thread):
    """Answers POWERMOTE_DISCOVER_V1 broadcasts with this PC's name and port."""

    def __init__(self, tcp_port: int, stop_event: threading.Event):
        super().__init__(daemon=True, name="powermote-discovery")
        self.tcp_port = tcp_port
        self.stop_event = stop_event
        self.sock: socket.socket | None = None

    def bind(self) -> bool:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        try:
            sock.bind(("0.0.0.0", DISCOVERY_PORT))
        except OSError as exc:
            sock.close()
            log(f"LAN discovery disabled (UDP {DISCOVERY_PORT}: {exc}). You can still type the address by hand.")
            return False
        sock.settimeout(0.5)
        self.sock = sock
        return True

    def run(self) -> None:
        if self.sock is None:
            return
        while not self.stop_event.is_set():
            try:
                data, address = self.sock.recvfrom(512)
            except socket.timeout:
                continue
            except OSError:
                break
            if data.strip() != DISCOVERY_MESSAGE:
                continue
            primary = primary_address()
            addresses = ([primary] if primary else []) + [a for a in all_addresses() if a != primary]
            payload = json.dumps(
                {
                    "service": "powermote",
                    "version": 1,
                    "hostname": socket.gethostname(),
                    "port": self.tcp_port,
                    "addresses": addresses,
                }
            ).encode("utf-8")
            try:
                self.sock.sendto(payload, address)
            except OSError:
                pass

    def stop(self) -> None:
        self.stop_event.set()
        if self.sock is not None:
            try:
                self.sock.close()
            except OSError:
                pass


# --------------------------------------------------------------------------
# Console banner and entry point
# --------------------------------------------------------------------------

def print_banner(
    port: int,
    token: str,
    token_created: bool,
    dry_run: bool,
    pair_code: str,
    scheme: str = "http",
) -> None:
    primary = primary_address()
    others = [address for address in all_addresses() if address != primary]
    displayed_address = primary or "<this PC's Wi-Fi IP address>"
    token_note = "   (new, saved to pc_server_config.json)" if token_created else ""

    emit()
    emit("  PowerMote PC server is running")
    emit("  " + "-" * 50)
    emit("  Enter these in the PowerMote app (phone on the same Wi-Fi):")
    emit()
    emit(f"    PC address : {displayed_address}")
    emit(f"    Port       : {port}")
    emit(f"    Token      : {token}{token_note}")
    emit(f"    Pair code  : {pair_code}   (or tap 'Find my PC on Wi-Fi' in the app)")
    if others:
        emit()
        emit(f"  Other addresses on this PC: {', '.join(others)}")
        emit("  (Use the PC address above unless your phone is on another network.)")
    emit()
    emit(f"  Status page on this PC : {scheme}://127.0.0.1:{port}/")
    emit("    (shows the address, token and pairing code while the server runs)")
    emit(f"  LAN discovery          : UDP {DISCOVERY_PORT}")
    emit(f"  Server version         : {SERVER_VERSION} (API {API_VERSION})")
    if dry_run:
        emit()
        emit("  DRY RUN: actions are logged here, not executed.")
    emit()
    emit("  Keep this server running while you want to control the PC.")
    emit("  Press Ctrl+C to stop.")
    emit()
    emit("  Remote access over Tailscale:")
    emit("    - enter this PC's 100.x.y.z Tailscale address here, and run 'setup_pc.bat tailscale' once; or")
    emit(f"    - run 'tailscale serve --bg {port}' and use https://<pc>.<tailnet>.ts.net in the app")
    emit("      with 'Use HTTPS' on and port 443. See README.md for the full guide.")
    emit()
    emit("  To run it hidden at every login (plus the firewall rule), run setup_pc.bat once.")
    emit("  If the app still cannot reach this PC, run this in an admin terminal:")
    emit(
        "    netsh advfirewall firewall add rule name=\"PowerMote\" "
        f"dir=in action=allow protocol=TCP localport={port} profile=private"
    )
    emit("  (and allow UDP 8766 the same way if you want 'Find my PC on Wi-Fi' to work)")
    emit()


def main(argv: list[str] | None = None) -> int:
    global CONFIG_PATH, STATE_DIR

    frozen = bool(getattr(sys, "frozen", False))
    raw_argv = list(sys.argv[1:] if argv is None else argv)
    if frozen and platform.system() == "Windows" and not raw_argv:
        # Double-clicked PowerMote.exe: run hidden with a tray icon.
        raw_argv = ["--quiet", "--tray"]

    parser = argparse.ArgumentParser(
        description="PowerMote PC server: lets the PowerMote Android app control this "
        "computer over your local network (or a Tailscale/HTTPS tunnel)."
    )
    parser.add_argument("--port", type=int, default=DEFAULT_PORT, help=f"TCP port to listen on (default: {DEFAULT_PORT})")
    parser.add_argument(
        "--token",
        help="Shared secret. Default: POWERMOTE_TOKEN environment variable, "
        "then pc_server_config.json, otherwise generated on first run.",
    )
    parser.add_argument("--config", help="Path to the config file (default: pc_server_config.json next to this script/exe)")
    parser.add_argument("--mac", help="MAC address to report for Wake-on-LAN (default: detected, or the config's mac)")
    parser.add_argument("--dry-run", action="store_true", help="Log actions instead of executing them")
    parser.add_argument("--quiet", action="store_true", help="No console output; log to pc_server.log instead")
    parser.add_argument(
        "--log-file",
        help="Append logs to this file (default in --quiet mode: pc_server.log next to this script/exe)",
    )
    parser.add_argument("--tls-cert", help="PEM certificate to serve HTTPS instead of HTTP (also pass --tls-key)")
    parser.add_argument("--tls-key", help="PEM private key for --tls-cert")
    parser.add_argument("--tray", action="store_true", help="Windows: show a notification-area icon (status page, log, Exit)")
    parser.add_argument("--no-tray", action="store_true", help="Windows: never show the tray icon")
    parser.add_argument("--supervisor", action="store_true", help=argparse.SUPPRESS)  # boot-time manager (SYSTEM task)
    parser.add_argument("--system-child", action="store_true", help=argparse.SUPPRESS)  # server started by --supervisor
    args = parser.parse_args(raw_argv)

    if not 1 <= args.port <= 65535:
        parser.error("--port must be between 1 and 65535")
    if bool(args.tls_cert) != bool(args.tls_key):
        parser.error("--tls-cert and --tls-key must be used together")

    if args.config:
        CONFIG_PATH = Path(args.config).expanduser().resolve()
        STATE_DIR = CONFIG_PATH.parent

    if args.supervisor:
        args.quiet = True
        args.no_tray = True
    quiet = args.quiet or sys.stdout is None
    log_file = args.log_file
    if log_file is None and quiet:
        log_file = str(app_dir() / "pc_server.log")
    if log_file:
        set_log_file(Path(log_file).expanduser().resolve())

    if args.supervisor:
        return run_supervisor(args)

    token, token_created = resolve_token(args.token)

    mac = (
        normalize_mac(args.mac)
        or normalize_mac(load_config().get("mac"))
        or detect_mac(primary_address())
    )

    heartbeat_file = STATE_DIR / HEARTBEAT_FILE
    handoff_file = STATE_DIR / HANDOFF_FILE

    def make_server() -> PowerServer:
        return PowerServer(("0.0.0.0", args.port), token, args.dry_run, mac=mac)

    server: PowerServer | None = None
    wrote_handoff = False
    try:
        server = make_server()
    except OSError as exc:
        if not args.system_child:
            # A heartbeat that appears within a few seconds means the boot-time (SYSTEM) server
            # is starting or owns the port. Ask the supervisor to hand the port over to this
            # user-session instance, then retry until it is released.
            for _ in range(12):
                if _heartbeat_fresh(heartbeat_file):
                    break
                time.sleep(0.25)
        if not args.system_child and _heartbeat_fresh(heartbeat_file):
            try:
                handoff_file.write_text(f"{os.getpid()} {time.time():.3f}", encoding="utf-8")
                wrote_handoff = True
            except OSError:
                pass
            if not quiet:
                print("Waiting for the lock-screen server to hand over the port...", flush=True)
            deadline = time.time() + HANDOFF_RETRY_SECONDS
            while time.time() < deadline and server is None:
                time.sleep(0.25)
                try:
                    server = make_server()
                except OSError:
                    continue
            if wrote_handoff:
                _delete_file(handoff_file)
        if server is None:
            message = (
                f"Could not listen on port {args.port}: {exc}\n"
                f"Is another copy already running? Try a different port: --port {args.port + 1}"
            )
            if quiet:
                log(message)
            else:
                print(message, file=sys.stderr)
            return 1
        if wrote_handoff:
            if quiet:
                log("Took over the port from the lock-screen server.")
            else:
                print("Took over from the lock-screen server.", flush=True)

    scheme = "http"
    if args.tls_cert and args.tls_key:
        try:
            tls_context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
            tls_context.load_cert_chain(certfile=args.tls_cert, keyfile=args.tls_key)
            server.socket = tls_context.wrap_socket(server.socket, server_side=True)
        except (OSError, ssl.SSLError) as exc:
            message = f"Could not enable HTTPS: {exc}"
            if quiet:
                log(message)
            else:
                print(message, file=sys.stderr)
            server.server_close()
            return 1
        scheme = "https"

    # Boot-time server: publish a heartbeat so a later user-session instance can ask for the port.
    child_heartbeat_stop = threading.Event()
    if args.system_child:
        _write_heartbeat(heartbeat_file)

        def _heartbeat_loop() -> None:
            while not child_heartbeat_stop.wait(HEARTBEAT_WRITE_SECONDS):
                _write_heartbeat(heartbeat_file)

        threading.Thread(target=_heartbeat_loop, daemon=True, name="powermote-heartbeat").start()

    def stop_heartbeat() -> None:
        child_heartbeat_stop.set()
        if args.system_child:
            _delete_file(heartbeat_file)

    stop_event = threading.Event()
    scheduler_stop = threading.Event()
    responder = DiscoveryResponder(args.port, stop_event)
    if responder.bind():
        responder.start()

    def schedule_loop() -> None:
        while not scheduler_stop.wait(SCHEDULE_POLL_SECONDS):
            try:
                server.check_schedules()
            except Exception as exc:  # keep the scheduler alive whatever happens
                log(f"Schedule check failed: {exc}")

    threading.Thread(target=schedule_loop, daemon=True, name="powermote-schedules").start()

    status_url = f"{scheme}://127.0.0.1:{args.port}/"

    if quiet:
        log(f"PowerMote server {SERVER_VERSION} (API {API_VERSION}) listening on port {args.port} (pid {os.getpid()}).")
        log(f"Status page: {status_url}")
        log(f"Pairing code: {server.pair_code}   token saved in {CONFIG_PATH.name}")
        if args.dry_run:
            log("DRY RUN: actions are logged, not executed.")
    else:
        print_banner(args.port, token, token_created, args.dry_run, server.pair_code, scheme)

    def stop_services(stop_server: bool) -> None:
        stop_event.set()
        scheduler_stop.set()
        responder.stop()
        server.shutdown_all()
        if stop_server:
            try:
                server.shutdown()
            except Exception:
                pass

    use_tray = platform.system() == "Windows" and not args.no_tray and (args.tray or (frozen and not args.quiet))
    if use_tray:
        try:
            from powertray import run_tray
        except Exception as exc:
            log(f"Tray icon unavailable ({exc}); continuing without it.")
            use_tray = False
        else:
            server_thread = threading.Thread(target=server.serve_forever, daemon=True, name="powermote-http")
            server_thread.start()

            def open_log() -> None:
                if _LOG_PATH is not None and _LOG_PATH.exists():
                    try:
                        os.startfile(str(_LOG_PATH))  # type: ignore[attr-defined]
                        return
                    except OSError:
                        pass
                webbrowser.open(status_url)

            try:
                run_tray(
                    "PowerMote",
                    f"PowerMote â€” {status_url}",
                    lambda: webbrowser.open(status_url),
                    open_log,
                    lambda: stop_services(stop_server=True),
                )
            except Exception as exc:
                log(f"Tray stopped with an error: {exc}")
            finally:
                stop_services(stop_server=True)
                stop_heartbeat()
                server_thread.join(timeout=4)
                try:
                    server.server_close()
                except OSError:
                    pass
            return 0

    try:
        server.serve_forever()
    except KeyboardInterrupt:
        if not quiet:
            emit()
            emit("Stopped.")
        else:
            log("Stopped.")
    finally:
        stop_services(stop_server=False)
        stop_heartbeat()
        try:
            server.server_close()
        except OSError:
            pass
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
