#!/usr/bin/env python3
"""Bounded dedicated + two real clients feasibility probe; no testkit report changes."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import queue
import signal
import subprocess
import threading
import time
import uuid
import zipfile

ROOT = Path(__file__).resolve().parents[3]
FIXTURE = ROOT / "modules/modelling/src/inGameTest/fixtures/vanilla-flat-v1"
ROLES = ("server:0", "client:0", "client:1")


def write_json(path, data):
    temp = path.with_suffix(".tmp")
    temp.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n")
    temp.replace(path)


def kill_group(process, sig=signal.SIGKILL):
    if process.poll() is None:
        try:
            os.killpg(process.pid, sig)
        except ProcessLookupError:
            pass
        except PermissionError:
            # macOS can reject killpg while a crashing group is disappearing; retain the actual Popen PID.
            if process.poll() is None:
                try:
                    process.send_signal(sig)
                except ProcessLookupError:
                    pass


def bounded_build(command, directory, deadline):
    start = time.monotonic()
    with (directory / "prepare.log").open("w") as log:
        process = subprocess.Popen(command, cwd=ROOT, stdout=log, stderr=subprocess.STDOUT, start_new_session=True)
        try:
            code = process.wait(timeout=max(1, min(360, deadline-time.monotonic())))
        except subprocess.TimeoutExpired:
            kill_group(process)
            process.wait(timeout=5)
            code = 124
    return {"command": command, "exitCode": code, "wallMs": round((time.monotonic() - start) * 1000), "log": str(directory / "prepare.log")}


def scenario(mode, directory, deadline):
    directory.mkdir(parents=True)
    start = time.monotonic()
    result = {"mode": mode, "directory": str(directory), "status": "FAIL", "failure": None,
              "processes": {}, "events": [], "fixture": {}, "barrierRoundTripMs": None}
    processes = {}
    events = queue.Queue()
    readers = []
    run_id = directory.parent.name + '-' + directory.name
    sync_variant = mode.removeprefix("sync-") if mode.startswith("sync-") else None
    try:
        metadata = json.loads((FIXTURE / "fixture.json").read_text())
        archive = FIXTURE / "world.zip"
        digest = hashlib.sha256(archive.read_bytes()).hexdigest()
        if digest != metadata["sha256"]:
            raise RuntimeError("fixture_sha256_mismatch")
        result["fixture"] = {"source": str(archive), "sha256": digest, "expectedDataVersion": metadata["dataVersion"]}
        world = directory / "server-0/game/worlds/fixture"
        world.mkdir(parents=True)
        with zipfile.ZipFile(archive) as zipped:
            for member in zipped.infolist():
                target = (world / member.filename).resolve()
                if not target.is_relative_to(world.resolve()):
                    raise RuntimeError("fixture_zip_escape")
            zipped.extractall(world)
        server_game = directory / "server-0/game"
        (server_game / "server.properties").write_text(
            "server-ip=127.0.0.1\nserver-port=0\nonline-mode=false\nenforce-secure-profile=false\n"
            "level-name=fixture\nenable-query=false\nenable-rcon=false\nview-distance=4\nsimulation-distance=4\nspawn-protection=0\n")
        # Explicitly requested disposable Minecraft server, never a user server directory.
        (server_game / "eula.txt").write_text("eula=true\n")
        for role in ROLES:
            config = directory / role.replace(":", "-") / "game/config"
            config.mkdir(parents=True, exist_ok=True)
            (config / "fml.toml").write_text("earlyWindowControl = false\n")
            if role.startswith("client"):
                (config.parent / "options.txt").write_text("onboardAccessibility:false\nrenderDistance:4\nsimulationDistance:4\nmaxFps:60\npauseOnLostFocus:false\n")
        command = [str(ROOT / "gradlew"), ":modules:modelling:exportMpProbeLaunch",
                   "-PkasugaMpProbeDir=" + str(directory), "-PkasugaRendererMods=false",
                   "--no-configuration-cache", "--no-daemon", "--console=plain"]
        if sync_variant:
            command.append("-PkasugaMpProbeSyncVariant=" + sync_variant)
        result["prepare"] = bounded_build(command, directory, deadline)
        if result["prepare"]["exitCode"]:
            raise RuntimeError("official_launch_prepare_failed")
        launches = json.loads((directory / "launches.json").read_text())

        def launch(role):
            spec = launches[role]
            began = time.monotonic()
            process = subprocess.Popen(spec["command"], cwd=spec["cwd"], env=os.environ | spec["environment"],
                                       stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                       text=True, bufsize=1, start_new_session=True)
            processes[role] = process
            result["processes"][role] = {"pid": process.pid, "command": spec["command"], "cwd": spec["cwd"],
                                          "startWallMs": round((began - start) * 1000), "readyMs": None,
                                          "peakRssKiB": 0, "rssSamples": [], "exitCode": None,
                                          "failure": None, "exitAfterKillMs": None}
            def read():
                with (directory / (role.replace(":", "-") + ".log")).open("w") as log:
                    for line in process.stdout:
                        log.write(line)
                        log.flush()
                        marker = line.find("MP_PROBE ")
                        if marker >= 0:
                            try:
                                item = json.loads(line[marker + 9:])
                                item["receivedMono"] = time.monotonic()
                                events.put(item)
                            except ValueError:
                                pass
            thread = threading.Thread(target=read, daemon=True)
            thread.start()
            readers.append(thread)

        last_rss = 0
        def control(role,line):
            process=processes[role]
            process.stdin.write(("mp_probe_control " if role=="server:0" else "")+line+"\n")
            process.stdin.flush()
        ready = set()
        done = set()
        sync_done = set()
        sync_results = []
        def pump():
            nonlocal last_rss
            while True:
                try:
                    item = events.get_nowait()
                except queue.Empty:
                    break
                role = item.get("role")
                if role not in processes or item.get("runId") != run_id:
                    continue
                info = result["processes"][role]
                if item["event"] != "PULSE":
                    result["events"].append(item)
                if item["event"] == "READY":
                    ready.add(role)
                    info["readyMs"] = round((item["receivedMono"] - start) * 1000 - info["startWallMs"])
                    info["ready"] = item
                elif item["event"] == "BARRIER_DONE":
                    done.add(role)
                    if role == "server:0":
                        result["barrierRoundTripMs"] = item["roundTripMs"]
                elif item["event"] == "FAIL":
                    info["failure"] = item
                elif item["event"] == "SYNC_FINISHED":
                    sync_done.add(role)
                elif item["event"] == "SYNC_RESULT":
                    sync_results.append(item)
            now = time.monotonic()
            if now - last_rss >= 0.25:
                last_rss = now
                for role, process in processes.items():
                    info = result["processes"][role]
                    if process.poll() is None:
                        value = subprocess.run(["ps", "-o", "rss=", "-p", str(process.pid)], capture_output=True, text=True, timeout=2).stdout.strip()
                        if value:
                            rss = int(value)
                            info["peakRssKiB"] = max(info["peakRssKiB"], rss)
                            info["rssSamples"].append({"wallMs": round((now-start)*1000), "rssKiB": rss})
                    else:
                        info["exitCode"] = process.returncode
            if now > deadline:
                raise RuntimeError("outer_wall_timeout")

        def wait_until(condition, seconds, phase):
            until = time.monotonic() + seconds
            while not condition():
                pump()
                for role, process in processes.items():
                    if process.poll() is not None:
                        raise RuntimeError(phase + ":process_exited:" + role)
                if time.monotonic() >= until:
                    raise RuntimeError(phase + ":timeout")
                time.sleep(0.02)  # External supervisor, not an in-game tick assertion.
            pump()

        launch("server:0")
        wait_until(lambda: "server:0" in ready, 120, "server_world_and_port_ready")
        port = result["processes"]["server:0"]["ready"]["port"]
        if result["processes"]["server:0"]["ready"]["dimensions"] != sorted(metadata["dimensions"]):
            raise RuntimeError("fixture_loaded_dimensions_mismatch")
        result["discoveredPort"] = port
        for role in ROLES[1:]:
            path = Path(launches[role]["programArgsFile"])
            path.write_text(path.read_text().replace("MP_PROBE_PORT", str(port)))
            launch(role)
        wait_until(lambda: len(ready) == 3, 120, "two_clients_world_ready")
        uuids = [result["processes"][r]["ready"]["uuid"] for r in ROLES[1:]]
        if len(set(uuids)) != 2:
            raise RuntimeError("duplicate_client_uuid")
        wait_until(lambda: len(done) == 3, 30, "one_barrier_round")
        result["baselinePassed"] = True
        if sync_variant:
            wait_until(lambda: len(sync_done) == 3, 180, "local_sync_chains")
            result["syncResults"] = sync_results
            actions = {e["trial"]: e for e in result["events"] if e["event"] == "SYNC_ACTION"}
            timeline = [e for e in result["events"] if e["event"] == "SERVER_TICK"]
            for record in sync_results:
                observation = record["observation"]
                action = actions[record["trial"]]
                record["action"] = action
                if observation["firstWallMillis"] >= 0:
                    first_ms = observation["firstWallMillis"]
                    mapped = max((e for e in timeline if e["wallMillis"] <= first_ms), key=lambda e:e["serverTick"])
                    record["replicationLatencyMs"] = first_ms - action["wallMillis"]
                    record["firstObservedServerTick"] = mapped["serverTick"]
                    record["replicationLatencyTicks"] = mapped["serverTick"] - action["serverTick"]
            if sync_variant == "positive":
                if len(sync_results) != 10 or any(r["status"] != "PASS" for r in sync_results):
                    raise RuntimeError("positive_sync_chain_incomplete")
                result["status"] = "PASS"
            else:
                result["expectedFailureVerified"] = len(sync_results) == 1 and sync_results[0]["status"] == "FAIL" and sync_results[0]["observation"]["droppedNativePackets"] > 0
                result["failure"] = {"reason":"native_update_rejected_observer_timeout", "missingParticipant":None, "participant":"client:1"}
                if not result["expectedFailureVerified"]:
                    raise RuntimeError("negative_sync_chain_not_red")
        if mode == "normal" or sync_variant:
            for role in processes:
                control(role,"PREPARE_STOP")
            for role in processes:
                control(role,"STOP_FAIL" if sync_variant and sync_variant != "positive" else "STOP")
            until = time.monotonic() + 8
            while any(p.poll() is None for p in processes.values()) and time.monotonic() < until:
                pump()
                time.sleep(0.02)
            pump()
            expected_exit = 2 if sync_variant and sync_variant != "positive" else 0
            if any(p.poll() is None or p.returncode != expected_exit for p in processes.values()):
                raise RuntimeError("normal_close_failed")
            if not sync_variant:
                result["status"] = "PASS"
        else:
            victim = "server:0" if mode == "kill-server" else "client:0"
            for role in processes:
                control(role,"ARM")
            time.sleep(0.3)
            killed = time.monotonic()
            result["injectedFailure"] = {"participant": victim, "signal": "SIGKILL", "wallMs": round((killed-start)*1000)}
            kill_group(processes[victim])
            survivors = [r for r in ROLES if r != victim]
            fallback = False
            while any(processes[r].poll() is None for r in survivors) and time.monotonic() - killed < 8:
                pump()
                for role in survivors:
                    process = processes[role]
                    if process.poll() is not None and result["processes"][role]["exitAfterKillMs"] is None:
                        result["processes"][role]["exitAfterKillMs"] = round((time.monotonic()-killed)*1000)
                if not fallback and time.monotonic()-killed > 3:
                    fallback = True
                    for role in survivors:
                        process = processes[role]
                        if process.poll() is None:
                            control(role,"ABORT "+victim)
                time.sleep(0.02)
            pump()
            for role in survivors:
                info = result["processes"][role]
                if processes[role].poll() is not None and info["exitAfterKillMs"] is None:
                    info["exitAfterKillMs"] = round((time.monotonic()-killed)*1000)
            result["closeAfterKillMs"] = round((time.monotonic()-killed)*1000)
            result["parentFallbackUsed"] = fallback
            result["failure"] = {"reason": "injected_process_kill", "missingParticipant": victim}
            result["processes"][victim]["failure"] = {"reason": "injected_sigkill", "participant": victim,
                                                        "originParticipant": victim, "reportOrigin": "supervisor"}
            for role in survivors:
                if result["processes"][role]["failure"]:
                    result["processes"][role]["failure"]["originParticipant"] = victim
            result["expectedFailureVerified"] = all(processes[r].poll() is not None and processes[r].returncode != 0
                                                    and result["processes"][r]["failure"] is not None for r in survivors)
            if result["closeAfterKillMs"] > 8000 or not result["expectedFailureVerified"]:
                result["expectedFailureVerified"] = False
                result["failure"] = {"reason": "fast_failure_not_verified", "missingParticipant": victim}
    except Exception as error:
        result["status"]="FAIL"
        result["expectedFailureVerified"]=False
        result["failure"] = {"reason": str(error), "missingParticipant": next((r for r in ROLES if str(error).endswith(r)), None)}
    finally:
        for process in processes.values():
            kill_group(process)
        for role, process in processes.items():
            try:
                result["processes"][role]["exitCode"] = process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                result["processes"][role]["exitCode"] = None
        for thread in readers:
            thread.join(timeout=1)
        result["fixture"]["sourceUnchanged"] = hashlib.sha256((FIXTURE / "world.zip").read_bytes()).hexdigest() == result["fixture"].get("sha256")
        result["wallMs"] = round((time.monotonic()-start)*1000)
        write_json(directory / "result.json", result)
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--mode", choices=("all", "normal", "kill-server", "kill-client0", "sync-all", "sync-positive", "sync-block-negative", "sync-entity-negative"), default="all")
    parser.add_argument("--timeout", type=int, default=1800)
    args = parser.parse_args()
    batch = ROOT / "build/mp-probe" / (time.strftime("%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:8])
    batch.mkdir(parents=True)
    started = time.monotonic()
    modes = (("normal", "kill-server", "kill-client0") if args.mode == "all" else
             ("sync-positive", "sync-block-negative", "sync-entity-negative") if args.mode == "sync-all" else (args.mode,))
    records = []
    for mode in modes:
        record = scenario(mode, batch / mode, started + args.timeout)
        records.append(record)
        print(json.dumps({"mode":mode,"status":record["status"],"expectedFailureVerified":record.get("expectedFailureVerified"),
                          "failure":record["failure"],"report":str(batch/mode/"result.json")}, ensure_ascii=False), flush=True)
        if not record.get("baselinePassed"):
            break  # Structural failure is evidence, never substitute integrated server.
    passed = len(records) == len(modes) and all(r["status"] == "PASS" or r.get("expectedFailureVerified") for r in records)
    output = {"probeFormat":"mp-feasibility-probe-1", "decision":"需要改设计", "feasibilityPassed":passed,
              "requiredDesignChanges":["Dedicated universe must differ from process working directory: game/worlds/fixture",
                                       "MDG 2.0.107 external launcher must use augmented source-set runtimeClasspath and compiled mod outputs"],
              "exitCode":0 if passed else 1, "wallMs":round((time.monotonic()-started)*1000), "scenarios":records}
    if args.mode.startswith("sync"):
        output = {"probeFormat":"mp-sync-chains-probe-1", "conclusion":"两条链都成立且负例都红" if passed else "某条不成立（说明原因与替代）",
                  "exitCode":0 if passed else 1,"wallMs":round((time.monotonic()-started)*1000),"scenarios":records}
    write_json(batch / "result.json", output)
    print("MP_PROBE_REPORT=" + str(batch / "result.json"), flush=True)
    return output["exitCode"]


if __name__ == "__main__":
    raise SystemExit(main())
