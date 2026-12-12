#!/usr/bin/env python3
"""Run the Nebula demo in an isolated copy or a fresh disposable Minecraft world."""
import argparse
import json
import os
from pathlib import Path
import platform
import re
import shutil
import struct
import subprocess
import sys
import time
from fractions import Fraction

ROOT = Path(__file__).resolve().parents[1]
HOME_COMING_AUDIO = (ROOT / "modules/modelling/src/contentTesting/resources/assets/"
                     "kasuga_demo/sounds/nebula/homecoming.ogg")


class RenderProgress:
    """Count frames submitted by the game. Only the finished file can complete the job."""
    phases = {"starting": "Preparing Gradle and Minecraft", "loading": "Loading Minecraft world",
              "preflight": "Checking the GPU and shaders", "lighting": "Checking lighting and optics",
              "rendering": "Rendering frames", "encoding": "Finishing video encoding",
              "reload": "Reloading game assets", "checking": "Checking the game session",
              "muxing": "Adding sound and subtitles", "verifying": "Checking the movie",
              "complete": "Complete", "failed": "Failed - see render.log"}

    def __init__(self, output, args):
        self.output = output
        self.total = args.record_seconds * args.fps
        self.frames = 0
        self.gpu = ""
        self.phase = None
        self.start = time.monotonic()
        self.render_start = None
        self.rate = 0
        self.window = None
        if args.progress_window:
            name = "java.exe" if os.name == "nt" else "java"
            java = Path(os.environ["JAVA_HOME"]) / "bin" / name if "JAVA_HOME" in os.environ else name
            try:
                self.window = subprocess.Popen([str(java), str(ROOT / "scripts/NebulaProgress.java"),
                                                f"{args.width} x {args.height}   /   {args.fps} fps"],
                                               stdin=subprocess.PIPE, text=True, encoding="utf-8")
            except OSError as error:
                print(f"Progress window unavailable ({error}). See console progress below.")
        self.update("starting")

    def update(self, phase):
        now = time.monotonic()
        if phase == "rendering" and self.render_start is None:
            self.render_start = now
        if phase == "rendering" and self.frames > 1:
            self.rate = self.frames / max(.001, now - self.render_start)
        eta = round((self.total - self.frames) / self.rate) if phase == "rendering" and self.rate else None
        percent = 100 * self.frames // self.total if self.total else 0
        state = dict(phase=phase, frames=self.frames, total=self.total, framePercent=percent,
                     renderer=self.gpu, elapsedSeconds=round(now - self.start),
                     renderFps=round(self.rate, 3), frameEtaSeconds=eta)
        temp = self.output / "progress.json.tmp"
        temp.write_text(json.dumps(state, indent=2) + "\n", encoding="utf-8")
        try:
            temp.replace(self.output / "progress.json")
        except PermissionError:
            # Some Windows viewers temporarily lock the previous snapshot.
            pass
        label = self.phases[phase]
        line = label
        if phase == "rendering":
            line += f"  {percent:3d}%  {self.frames}/{self.total}"
            if eta is not None:
                line += f"  {self.rate:.2f} fps  ETA {eta // 3600:02d}:{eta // 60 % 60:02d}:{eta % 60:02d}"
        if sys.stdout.isatty() and self.phase == "rendering":
            print("\r" if phase == "rendering" else "\n", end="")
        print(line.ljust(75), end="" if sys.stdout.isatty() and phase == "rendering" else "\n", flush=True)
        self.phase = phase
        if self.window:
            try:
                print(label, self.frames, self.total, f"{self.rate:.2f}", eta if eta is not None else -1,
                      self.gpu, sep="\t", file=self.window.stdin, flush=True)
            except OSError:
                self.window = None

    def consume(self, line):
        if "NEBULA_RENDERER " in line:
            self.gpu = line.split("NEBULA_RENDERER ", 1)[1].strip()
            print(f"OpenGL GPU  {self.gpu}", flush=True)
        elif "NEBULA_STAGE " in line:
            stage = line.split("NEBULA_STAGE ", 1)[1].strip()
            if stage in ("preflight", "lighting", "rendering", "encoding", "reload", "checking"):
                self.update(stage)
        elif "NEBULA_RENDER_PROGRESS " in line:
            match = re.search(r"NEBULA_RENDER_PROGRESS \d+% \((\d+)/(\d+)\)", line)
            if match and int(match[2]) == self.total and self.frames <= int(match[1]) <= self.total:
                self.frames = int(match[1])
                self.update("rendering")
        elif self.phase == "starting" and "> Task :modules:modelling:runClientHeadless" in line:
            self.update("loading")

    def run(self, command, log):
        with subprocess.Popen(command, cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                              text=True, encoding="utf-8", errors="replace") as client:
            try:
                for line in client.stdout:
                    log.write(line)
                    self.consume(line)
                    if line.startswith("> Task ") and self.phase == "starting":
                        print(line.strip(), flush=True)
                if client.wait():
                    raise RuntimeError(f"Gradle exited with code {client.returncode}. See {log.name}")
            except BaseException:
                if client.poll() is None:
                    client.terminate()
                raise

    def close(self):
        if self.window:
            try:
                self.window.stdin.close()
            except OSError:
                pass


def verify_movie(movie, args, captions):
    probe = subprocess.check_output(["ffprobe", "-v", "error", "-show_streams", "-of", "json", str(movie)])
    streams = json.loads(probe)["streams"]
    video, = [s for s in streams if s["codec_type"] == "video"]
    if (video["width"], video["height"]) != (args.width, args.height):
        raise ValueError("Output resolution does not match the requested capture")
    if int(video["nb_frames"]) != args.fps * args.record_seconds or Fraction(video["avg_frame_rate"]) != args.fps:
        raise ValueError("Unexpected video frame count or frame rate")
    if abs(float(video["duration"]) - args.record_seconds) > .001:
        raise ValueError("Unexpected video duration")
    if args.cinematic and not args.picture_only:
        audio, = [s for s in streams if s["codec_type"] == "audio"]
        if int(audio["sample_rate"]) != 48000 or abs(float(audio["duration"]) - args.record_seconds) > .05:
            raise ValueError("Audio rate or duration mismatch")
        tracks = [(s["tags"]["language"], s["disposition"]["default"]) for s in streams if s["codec_type"] == "subtitle"]
        if tracks != [(lang, 0) for lang, _ in captions]:
            raise ValueError("Incorrect subtitle languages or default flags")


def boxes(stream, start, end, name):
    """Yield the bounded payloads of direct children of one MP4 box."""
    while start < end:
        stream.seek(start)
        size, kind = struct.unpack(">I4s", stream.read(8))
        if size == 1:
            size, = struct.unpack(">Q", stream.read(8))
        elif size == 0:
            size = end - start
        body = stream.tell()
        start += size
        if start < body or start > end:
            raise ValueError(f"Invalid MP4 box {kind!r}")
        if kind == name:
            yield body, start


def optional_subtitles(movie, count):
    # The MOV muxer can mark its first subtitle track enabled even with
    # -disposition:s 0. Only clear track_enabled on verified text tracks.
    flags = []
    with movie.open("r+b") as stream:
        for moov in boxes(stream, 0, movie.stat().st_size, b"moov"):
            for trak in boxes(stream, *moov, b"trak"):
                media, = boxes(stream, *trak, b"mdia")
                (handler, end), = boxes(stream, *media, b"hdlr")
                if handler + 12 > end:
                    raise ValueError("Truncated media handler")
                stream.seek(handler + 8)
                if stream.read(4) not in (b"sbtl", b"subt", b"text"):
                    continue
                (header, end), = boxes(stream, *trak, b"tkhd")
                if header + 4 > end:
                    raise ValueError("Truncated subtitle track")
                flags.append(header + 3)
        if len(flags) != count:
            raise ValueError(f"Expected {count} text tracks in {movie}, found {len(flags)}")
        for offset in flags:
            stream.seek(offset)
            value = stream.read(1)[0]
            stream.seek(offset)
            stream.write(bytes([value & ~1]))


def mux_movie(output, duration, master, captions):
    movie = output / "Nebula-Homecoming.mp4"
    command = ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y",
               "-i", str(output / "nebula-sim.mp4"), "-i", str(master)]
    for _, file in captions:
        command += ["-i", str(file)]
    command += ["-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy", "-c:a", "aac", "-b:a", "320k",
                "-ar", "48000", "-metadata:s:a:0", "language=eng"]
    for index, (locale, _) in enumerate(captions):
        command += ["-map", f"{index + 2}:s:0", f"-metadata:s:s:{index}", f"language={locale}",
                    f"-disposition:s:{index}", "0"]
    if captions:
        command += ["-c:s", "mov_text"]
    command += ["-t", str(duration), "-movflags", "+faststart", str(movie)]
    subprocess.run(command, check=True)
    if captions:
        optional_subtitles(movie, len(captions))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    world_option = parser.add_mutually_exclusive_group()
    world_option.add_argument("--world", type=Path, help="Copy an existing test world")
    world_option.add_argument("--fresh-world", action="store_true", help="Create a new world in the isolated client")
    parser.add_argument("--output", type=Path, default=ROOT / "build/nebula-sim")
    parser.add_argument("--test", action="store_true", help="Run the hidden real-client smoke and exit")
    parser.add_argument("--progress-window", action="store_true", help="Display a separate desktop progress window")
    parser.add_argument("--cinematic", action="store_true", help="Play the Enterprise docking and warp cinematic")
    parser.add_argument("--picture-only", action="store_true", help="Capture silent cinematic picture while editing sound")
    parser.add_argument("--offline", action="store_true", help="Use cached Gradle dependencies")
    parser.add_argument("--captions-zh", type=Path, help="Mux optional Simplified Chinese SRT into the cinematic")
    parser.add_argument("--captions-en", type=Path, help="Mux optional English SRT into the cinematic")
    parser.add_argument("--audio-master", type=Path, help="Mux a lossless mix instead of re-encoding the in-game Ogg")
    parser.add_argument("--record-seconds", type=int, default=0, help="Also capture up to 100 seconds in test mode")
    parser.add_argument("--first-frame", type=int, default=0, help="First frame of a silent cinematic excerpt")
    default_window_scale = 2 if platform.system() == "Darwin" else 1
    parser.add_argument("--width", type=int, default=1280, help="Physical capture width (default: 1280)")
    parser.add_argument("--height", type=int, default=720, help="Physical capture height (default: 720)")
    parser.add_argument("--fps", type=int, default=30, help="Capture frame rate (default: 30)")
    parser.add_argument("--film-samples", type=int, choices=(1, 4), default=1,
                        help="Cinematic coverage samples per pixel (4 uses double-width and height MRTs)")
    parser.add_argument("--window-scale", type=int, default=default_window_scale,
                        help=f"Headless framebuffer scale (default: {default_window_scale})")
    parser.add_argument("--timeout-seconds", type=int, default=600,
                        help="Real-client smoke timeout (default: 600)")
    parser.add_argument("--allow-slow-render", action="store_true",
                        help="Do not fail the smoke run when a high-resolution render exceeds the GPU budget")
    args = parser.parse_args()
    if not 0 <= args.record_seconds <= (100 if args.cinematic else 48):
        parser.error("--record-seconds must be in 0..100 for the cinematic or 0..48 for free flight")
    if args.film_samples > 1 and not (args.test and args.cinematic):
        parser.error("--film-samples 4 requires --test --cinematic")
    if not 1 <= args.fps <= 120:
        parser.error("--fps must be in 1..120")
    if args.first_frame and (not args.picture_only or args.first_frame < 0):
        parser.error("--first-frame requires a nonnegative frame and --picture-only")
    if args.first_frame + args.record_seconds * args.fps > 100 * args.fps:
        parser.error("The excerpt extends past the 100-second cinematic")
    if args.picture_only and not (args.cinematic and args.test and args.record_seconds):
        parser.error("--picture-only requires a cinematic test recording")
    if args.width <= 0 or args.height <= 0:
        parser.error("--width and --height must be positive")
    if args.window_scale <= 0:
        parser.error("--window-scale must be positive")
    if args.timeout_seconds < 60:
        parser.error("--timeout-seconds must be at least 60")
    if args.record_seconds and not args.test:
        parser.error("--record-seconds requires --test")
    if args.progress_window and not args.test:
        parser.error("--progress-window requires --test")
    if args.record_seconds and (not shutil.which("ffmpeg") or not shutil.which("ffprobe")):
        parser.error("ffmpeg and ffprobe must be on PATH to record")
    if args.record_seconds and (args.width % 2 or args.height % 2):
        parser.error("H.264 capture requires even dimensions")
    if args.cinematic and args.record_seconds and not args.picture_only and not HOME_COMING_AUDIO.is_file():
        parser.error("The local Nebula Homecoming audio asset is missing")
    if args.audio_master and (args.picture_only or not args.cinematic or not args.record_seconds or not args.audio_master.is_file()):
        parser.error("--audio-master requires an existing sound file and a cinematic recording with audio")
    for captions in (args.captions_zh, args.captions_en):
        if captions and (args.picture_only or not args.cinematic or not args.record_seconds or not captions.is_file()):
            parser.error("Captions require an existing SRT file and a cinematic recording")
    source_world = args.world or ROOT / "modules/modelling/run/client/saves/New World"
    if not args.fresh_world and not (source_world / "level.dat").is_file():
        parser.error("--world must point to an existing test world's folder")

    output = args.output.resolve()
    client = output / "client"
    destination = client / "saves/nebula-sim"
    original_state = None
    if not args.fresh_world:
        try:
            import nbtlib
        except ImportError:
            parser.error("Install nbtlib==2.0.4 in your Python environment, or use --fresh-world")
        source = source_world.resolve()
        if destination.resolve() != destination or (destination / "level.dat").is_symlink():
            parser.error("The isolated save and its level.dat cannot be symbolic links")
        if source == destination or source in destination.parents or destination in source.parents:
            parser.error("Source world and isolated output must be separate directories")
        if not destination.exists():
            shutil.copytree(source, destination, ignore=shutil.ignore_patterns("session.lock"))
        level = nbtlib.load(destination / "level.dat")
        original_player = level["Data"].get("Player")
        if original_player is not None:
            original_state = {key: original_player[key].unpack()
                              for key in ("Dimension", "Pos", "Rotation", "playerGameType", "abilities")}
        level["Data"]["LevelName"] = nbtlib.String("Nebula Sim (isolated copy)")
        level.save()
    logical_width = max(1, (args.width + args.window_scale - 1) // args.window_scale)
    logical_height = max(1, (args.height + args.window_scale - 1) // args.window_scale)
    # Wall-clock pacing is independent of the film timeline. Sparse previews
    # should not have to run all client preflight checks at e.g. 3 Hz.
    client_fps = max(30, args.fps) if args.cinematic else args.fps
    options = {"version": "3955", "onboardAccessibility": "false", "fullscreen": "false",
               "enableVsync": "false", "overrideWidth": str(logical_width), "overrideHeight": str(logical_height),
               "renderDistance": "4", "simulationDistance": "5", "guiScale": "2",
               "maxFps": str(client_fps) if args.test else "260",
               "graphicsMode": "1", "soundCategory_master": "0.0" if args.test else "0.8", "pauseOnLostFocus": "false",
               "tutorialStep": "none", "showSubtitles": "false", "bobView": "false"}
    client.mkdir(parents=True, exist_ok=True)
    (client / "options.txt").write_text("".join(f"{k}:{v}\n" for k, v in options.items()))
    task = "runClientHeadless" if args.test else "runClient"
    # Invoke the wrapper without cmd.exe re-parsing the project path on Windows.
    launcher = [str(ROOT / "gradlew")]
    if os.name == "nt":
        java = Path(os.environ["JAVA_HOME"]) / "bin/java.exe" if "JAVA_HOME" in os.environ else "java.exe"
        launcher = [str(java), "-classpath", str(ROOT / "gradle/wrapper/gradle-wrapper.jar"),
                    "org.gradle.wrapper.GradleWrapperMain"]
    command = [*launcher, f":modules:modelling:{task}", "--console=plain",
               f"-PkasugaClientDirectory={client}",
               "-PkasugaNebulaAuto=true", "-PkasugaRendererMods=false"]
    command.append("-PkasugaNebulaFreshWorld=true" if args.fresh_world else "-PkasugaQuickPlayWorld=nebula-sim")
    if args.cinematic:
        command.append("-PkasugaNebulaCinematic=true")
    if args.picture_only:
        command.append("-PkasugaNebulaPictureOnly=true")
    if args.offline:
        command.append("--offline")
    if args.test:
        command += ["-PkasugaTestNebula=true", f"-PkasugaNebulaOutput={output}",
                    f"-PkasugaNebulaRecordFrames={args.record_seconds * args.fps}",
                    f"-PkasugaNebulaFirstFrame={args.first_frame}",
                    f"-PkasugaNebulaFilmSamples={args.film_samples}",
                    f"-PkasugaNebulaCaptureFps={args.fps}", f"-PkasugaHeadlessFps={client_fps}",
                    f"-PkasugaNebulaEnforceGpuBudget={str(not args.allow_slow_render).lower()}",
                    f"-PkasugaNebulaTimeoutSeconds={args.timeout_seconds}"]
    if not args.test:
        subprocess.run(command, cwd=ROOT, check=True)
        return
    if args.record_seconds:
        command += [f"-PkasugaNebulaCaptureWidth={args.width}", f"-PkasugaNebulaCaptureHeight={args.height}"]
    if args.fresh_world and args.cinematic:
        # The isolated cinematic has no physics bodies and needs no native toolchain.
        command += ["-x", ":modules:modelling:buildBox3D"]
    progress = RenderProgress(output, args)
    try:
        (output / "report.json").unlink(missing_ok=True)
        with (output / "render.log").open("w", encoding="utf-8", buffering=1) as log:
            progress.run(command, log)
        report = json.loads((output / "report.json").read_text(encoding="utf-8"))
        if not report.get("passed"):
            raise SystemExit(f"Nebula smoke failed: {report.get('failure')}")
        frames = int(report.get("videoFrames", 0))
        if frames != args.record_seconds * args.fps:
            raise SystemExit(f"Expected {args.record_seconds * args.fps} frames, recorded {frames}")
        if frames:
            # The report spans the first recorded frame through the following close-frame boundary.
            elapsed = float(report["recordSimulatedSeconds"])
            expected = frames / args.fps
            if abs(elapsed - expected) > max(0.02, 1 / args.fps):
                raise SystemExit(f"Capture clock advanced incorrectly: {elapsed} seconds for {frames} frames at {args.fps} FPS")
            report["fixedStepCapture"] = True
            report["captureFps"] = args.fps
            if (report["captureWidth"], report["captureHeight"]) != (args.width, args.height):
                raise ValueError("Game framebuffer size differs from the capture request")
            report["requestedWidth"] = args.width
            report["requestedHeight"] = args.height
            report["windowScale"] = args.window_scale
        if original_state is not None:
            saved_player = nbtlib.load(destination / "level.dat")["Data"].get("Player")
            saved_state = {key: saved_player[key].unpack() for key in original_state}
            if saved_state != original_state:
                raise SystemExit(f"Player state did not restore: {original_state} -> {saved_state}")
            report["savedPlayerRestored"] = True
        movie = output / "nebula-sim.mp4"
        captions = []
        if args.cinematic and frames and not args.picture_only:
            progress.update("muxing")
            captions = [(lang, file) for lang, file in (("eng", args.captions_en), ("zho", args.captions_zh)) if file]
            mux_movie(output, frames / args.fps, args.audio_master or HOME_COMING_AUDIO, captions)
            movie = output / "Nebula-Homecoming.mp4"
        if frames:
            progress.update("verifying")
            verify_movie(movie, args, captions)
            report["verifiedMovie"] = movie.name
            progress.frames = frames
        (output / "report.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
        progress.update("complete")
        print(f"Nebula smoke passed. Output  {movie if frames else output}")
    except BaseException as error:
        progress.update("failed")
        with (output / "render.log").open("a", encoding="utf-8") as log:
            print(str(error) or type(error).__name__, file=log)
        raise
    finally:
        progress.close()


if __name__ == "__main__":
    main()
