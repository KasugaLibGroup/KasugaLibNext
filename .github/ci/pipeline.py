"""Artifact-based CI nodes. Credentials are read only by the HTTP publication node."""
import argparse
import base64
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import struct
import subprocess
import sys
import threading
import time
import tomllib
from urllib.error import HTTPError, URLError
from urllib.request import Request, build_opener, HTTPRedirectHandler
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
PLATFORMS = {
    'linux-x86_64': 'liblattice_box3d.so',
    'windows-x86_64': 'lattice_box3d.dll',
    'macos-aarch64': 'liblattice_box3d.dylib',
}
CLIENT_COMBINATIONS = ('none', 'create', 'iris', 'create-iris')
LIB_LATTICE_ARTIFACTS = {
    'library': 'lattice',
    'inject': 'inject',
    'utils': 'utils',
    'resource-compiler': 'resource-compiler',
    'shader': 'shader',
}
COORDINATES = [('cn.kycraft.lattice', artifact) for artifact in LIB_LATTICE_ARTIFACTS.values()]
COORDINATES += [('lattice.build', 'gradle-plugin')]
COORDINATES += [(f'builder.lattice.{name}', f'builder.lattice.{name}.gradle.plugin')
                for name in ('generator', 'monorepo', 'resource-compiler', 'shader', 'testkit')]
REPOSITORIES = {'nightly': 'nightly', 'alpha': 'snapshots', 'beta': 'snapshots',
                'rc': 'snapshots', 'internal': 'internal', 'release': 'releases'}
CHECKSUM_SUFFIXES = ('.md5', '.sha1', '.sha256', '.sha512')

# Bump a schema/version constant whenever the corresponding hash or cache wiring changes.
NATIVE_INPUT_SCHEMA = 1
NATIVE_MANIFEST_SCHEMA = 1
VERIFICATION_SCHEMA = 1
VERIFICATION_VERSION = 1
EVIDENCE_TTL_SECONDS = 30 * 24 * 60 * 60
EVIDENCE_BINDING_CLASSES = (
    'cn/kycraft/lattice/rendering/models/uml/dynamic/physics/box3d/NativeBox3D.class',
    'cn/kycraft/lattice/rendering/models/uml/dynamic/physics/core/Box3DBackend.class',
)
JNI_SYMBOL_PREFIX = 'Java_cn_kycraft_lattice_rendering_models_uml_dynamic_physics_box3d_NativeBox3D_'
TRUSTED_EVIDENCE_EVENTS = ('schedule', 'workflow_dispatch')
REUSABLE_CHANNELS = ('nightly', 'internal')


def digest(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def bytes_digest(data):
    return hashlib.sha256(data).hexdigest()


def normalized_text_digest(path):
    # Git checkouts on Windows may use CRLF; normalize line endings so the
    # fingerprint is identical on every runner for the same commit.
    data = Path(path).read_bytes().replace(b'\r\n', b'\n')
    return bytes_digest(data)


def utc_now():
    return datetime.now(timezone.utc)


def utc_timestamp(value=None):
    return (value or utc_now()).astimezone(timezone.utc).replace(microsecond=0).isoformat().replace('+00:00', 'Z')


def parse_timestamp(value):
    if not isinstance(value, str) or not value:
        raise ValueError('Evidence timestamp is missing')
    parsed = datetime.fromisoformat(value.replace('Z', '+00:00'))
    if parsed.tzinfo is None:
        raise ValueError('Evidence timestamp lacks timezone')
    return parsed.astimezone(timezone.utc)


def env_flag(name, default=False):
    value = os.environ.get(name)
    if value is None:
        return default
    return value.strip().lower() in ('1', 'true', 'yes', 'on')


def source_repository():
    value = os.environ.get('GITHUB_REPOSITORY', 'KasugaLibGroup/KasugaLibNext')
    if not re.fullmatch(r'[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+', value):
        raise ValueError('Invalid source repository')
    return value


def source_run_url():
    server = os.environ.get('GITHUB_SERVER_URL', 'https://github.com').rstrip('/')
    run_id = os.environ.get('GITHUB_RUN_ID', '0')
    if not re.fullmatch(r'[0-9]+', run_id):
        raise ValueError('Invalid workflow run id')
    return f'{server}/{source_repository()}/actions/runs/{run_id}'


def trusted_workflow_enabled(trusted, channel=None):
    if isinstance(trusted, str):
        trusted = trusted.strip().lower() in ('1', 'true', 'yes', 'on')
    if not trusted:
        return False
    if channel is not None and channel not in REUSABLE_CHANNELS:
        return False
    if os.environ.get('GITHUB_EVENT_NAME') == 'pull_request':
        return False
    return True


def checksum_sidecar(path):
    return str(path).endswith(CHECKSUM_SUFFIXES)


def write_json(path, value):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, sort_keys=True, indent=2) + '\n', encoding='utf-8')


def output(name, value):
    if '\n' in str(value) or '\r' in str(value):
        raise ValueError('Invalid workflow output')
    if os.environ.get('GITHUB_OUTPUT'):
        with open(os.environ['GITHUB_OUTPUT'], 'a', encoding='utf-8') as stream:
            stream.write(f'{name}={value}\n')


GRADLE_ATTEMPTS = 3
GRADLE_RETRY_DELAY_SECONDS = 5
TRANSIENT_DOWNLOAD_MARKERS = (
    'status code 429',
    'too many requests',
    'status code 502',
    'status code 503',
    'status code 504',
    'connection reset',
    'connection timed out',
    'connect timed out',
    'read timed out',
    'tls handshake timeout',
    'timed out waiting for',
    'temporary failure in name resolution',
)
TRANSIENT_DOWNLOAD_PREFIXES = ('could not get', 'could not download', 'could not resolve')
NETWORK_MARKERS = ('timeout', 'timed out', 'connection reset', 'connection refused',
                   'connection timed out', 'network is unreachable', 'tls', '429',
                   'too many requests', 'status code 50')


def is_transient_download_error(output):
    text = output.lower()
    if any(marker in text for marker in TRANSIENT_DOWNLOAD_MARKERS):
        return True
    if any(prefix in text for prefix in TRANSIENT_DOWNLOAD_PREFIXES):
        return any(marker in text for marker in NETWORK_MARKERS)
    return False


def _execute(command, cwd=ROOT, timeout=None):
    process = subprocess.Popen([str(a) for a in command], cwd=cwd, stdout=subprocess.PIPE,
                               stderr=subprocess.STDOUT, text=True, bufsize=1,
                               encoding='utf-8', errors='replace')
    lines = []

    def pump():
        for line in process.stdout:
            lines.append(line)
            sys.stdout.write(line)
            sys.stdout.flush()

    reader = threading.Thread(target=pump, daemon=True)
    reader.start()
    try:
        code = process.wait(timeout=timeout)
    except subprocess.TimeoutExpired:
        process.kill()
        process.wait()
        reader.join()
        raise
    reader.join()
    return code, ''.join(lines)


def run(args, cwd=ROOT, timeout=None):
    command = [str(a) for a in args]
    for attempt in range(1, GRADLE_ATTEMPTS + 1):
        code, output = _execute(command, cwd, timeout)
        if code == 0:
            return
        failure = subprocess.CalledProcessError(code, command)
        if attempt >= GRADLE_ATTEMPTS or not is_transient_download_error(output):
            raise failure
        delay = GRADLE_RETRY_DELAY_SECONDS * attempt
        print(f'Transient dependency download failure (attempt {attempt}/{GRADLE_ATTEMPTS}); '
              f'retrying in {delay}s', flush=True)
        time.sleep(delay)


def gradle(args, cwd=ROOT, timeout=None, workers=2):
    launcher = ROOT / ('gradlew.bat' if os.name == 'nt' else 'gradlew')
    if os.name != 'nt':
        launcher.chmod(launcher.stat().st_mode | 0o100)
    command = [launcher, *args, '--console=plain', f'--max-workers={workers}']
    if os.name == 'nt':
        command = ['cmd.exe', '/d', '/c', *command]
    run(command, cwd, timeout)


def _tree_hashes(base, include):
    base = Path(base)
    result = {}
    if not base.is_dir():
        raise ValueError(f'Fingerprint input directory is missing: {base}')
    for path in sorted(base.rglob('*')):
        if not path.is_file():
            continue
        relative = path.relative_to(base).as_posix()
        if include(relative):
            result[relative] = normalized_text_digest(path)
    return result


def probe_fingerprint(root=None):
    root = ROOT if root is None else Path(root)
    base = root / '.github/ci/fixtures/native'
    entries = _tree_hashes(base, lambda relative: relative.split('/', 1)[0] not in
                           {'build', '.gradle', 'run', '.git'})
    if not entries:
        raise ValueError('Native probe fixture is empty or missing')
    payload = json.dumps(entries, sort_keys=True, separators=(',', ':'))
    return bytes_digest(payload.encode('utf-8'))


def native_input_hash(platform, root=None):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    root = ROOT if root is None else Path(root)
    base = root / 'modules/modelling/src/main/native'
    entries = {}
    for relative in ['lattice_box3d_jni.c']:
        path = base / relative
        if not path.is_file():
            raise ValueError(f'Native input file is missing: {relative}')
        entries[relative] = normalized_text_digest(path)
    for cmake in sorted(base.rglob('CMakeLists.txt')):
        relative = cmake.relative_to(base).as_posix()
        if relative == 'CMakeLists.txt' or relative.startswith('box3d/'):
            entries[relative] = normalized_text_digest(cmake)
    for subdirectory in ('box3d/src', 'box3d/include'):
        folder = base / subdirectory
        if folder.is_dir():
            for path in sorted(folder.rglob('*')):
                if path.is_file() and path.suffix.lower() in {'.c', '.h', '.inl', '.in'}:
                    relative = path.relative_to(base).as_posix()
                    entries[relative] = normalized_text_digest(path)
    config = {
        'schema': NATIVE_INPUT_SCHEMA,
        'platform': platform,
        'native_classifier': platform,
        'build_type': 'Release',
        'library_name': 'lattice_box3d',
        'cmake_osx_architectures': 'arm64' if platform == 'macos-aarch64' else None,
    }
    payload = json.dumps({'config': config, 'files': entries}, sort_keys=True, separators=(',', ':'))
    return bytes_digest(payload.encode('utf-8'))


# GitHub Actions caches are OS-scoped unless enableCrossOsArchive is set. The
# Windows native/evidence caches are saved on Windows and restored on ubuntu,
# so they use cross-OS archive mode and a bumped key version to avoid reading
# legacy OS-scoped entries. Linux and macOS keep their existing v1 keys.
CROSS_OS_CACHE_PLATFORMS = frozenset({'windows-x86_64'})


def cache_key_version(platform):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    return 'v2' if platform in CROSS_OS_CACHE_PLATFORMS else 'v1'


def native_cache_key(platform, fingerprint=None):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    fingerprint = native_input_hash(platform) if fingerprint is None else fingerprint
    return f'lattice-native-{platform}-{cache_key_version(platform)}-{fingerprint}'


def evidence_cache_key(platform, fingerprint):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    return f'lattice-evidence-{platform}-{cache_key_version(platform)}-{fingerprint}'


def jar_entry_bytes(path, name):
    with ZipFile(path) as jar:
        names = set(jar.namelist())
        if name not in names:
            raise ValueError(f'JAR entry is missing: {name}')
        return jar.read(name)


def jar_native_sha256(jar_path, platform):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    return bytes_digest(jar_entry_bytes(jar_path, f'native/{platform}/{PLATFORMS[platform]}'))


def evidence_fingerprint(platform, bundle_jar, root=None):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    root = ROOT if root is None else Path(root)
    library_entry = f'native/{platform}/{PLATFORMS[platform]}'
    with ZipFile(bundle_jar) as jar:
        names = set(jar.namelist())
        if library_entry not in names:
            raise ValueError(f'Native library is missing from the aggregate JAR: {library_entry}')
        library_hash = bytes_digest(jar.read(library_entry))
        binding = {}
        for class_name in EVIDENCE_BINDING_CLASSES:
            if class_name not in names:
                raise ValueError(f'JNI binding class is missing from the aggregate JAR: {class_name}')
            binding[class_name] = bytes_digest(jar.read(class_name))
    payload = {
        'schema': VERIFICATION_SCHEMA,
        'verification_version': VERIFICATION_VERSION,
        'platform': platform,
        'native_library': {'path': library_entry, 'sha256': library_hash},
        'binding_classes': binding,
        'probe': probe_fingerprint(root),
    }
    encoded = json.dumps(payload, sort_keys=True, separators=(',', ':')).encode('utf-8')
    return bytes_digest(encoded)


def parse_hits(value):
    hits = {}
    for item in (value or '').split(','):
        item = item.strip()
        if not item:
            continue
        if '=' not in item:
            raise ValueError(f'Invalid cache hit declaration: {item}')
        key, flag = item.split('=', 1)
        hits[key.strip()] = flag.strip().lower() == 'true'
    return hits


def validate_source_provenance(record, now=None):
    if record.get('source_trusted') is not True:
        raise ValueError('Evidence was not produced by a trusted run')
    if record.get('source_event') not in TRUSTED_EVIDENCE_EVENTS:
        raise ValueError('Evidence was produced by an untrusted event')
    repository = record.get('source_repository')
    if repository != source_repository():
        raise ValueError('Evidence source repository does not match the current repository')
    commit = record.get('source_commit')
    if not isinstance(commit, str) or not re.fullmatch(r'[0-9a-f]{40}', commit):
        raise ValueError('Evidence source commit is invalid')
    server = os.environ.get('GITHUB_SERVER_URL', 'https://github.com').rstrip('/')
    prefix = f'{server}/{repository}/actions/runs/'
    run_url = record.get('source_run_url')
    if not isinstance(run_url, str) or not re.fullmatch(re.escape(prefix) + r'[0-9]+', run_url):
        raise ValueError('Evidence source run link is invalid or untrusted')
    verified = parse_timestamp(record.get('verified_at'))
    now = utc_now() if now is None else now
    age = (now - verified).total_seconds()
    if age < -300:
        raise ValueError('Evidence timestamp is in the future')
    if age > EVIDENCE_TTL_SECONDS:
        raise ValueError('Evidence is older than the 30-day TTL')
    return age


def validate_native_source(record):
    if record.get('source_trusted') is not True:
        raise ValueError('Native artifact was not produced by a trusted run')
    if record.get('source_event') not in TRUSTED_EVIDENCE_EVENTS:
        raise ValueError('Native artifact was produced by an untrusted event')
    if record.get('source_repository') != source_repository():
        raise ValueError('Native artifact source repository does not match the current repository')
    commit = record.get('source_commit')
    if not isinstance(commit, str) or not re.fullmatch(r'[0-9a-f]{40}', commit):
        raise ValueError('Native artifact source commit is invalid')
    server = os.environ.get('GITHUB_SERVER_URL', 'https://github.com').rstrip('/')
    prefix = f'{server}/{record.get("source_repository")}/actions/runs/'
    if not isinstance(record.get('source_run_url'), str) or not re.fullmatch(
            re.escape(prefix) + r'[0-9]+', record['source_run_url']):
        raise ValueError('Native artifact source run link is invalid or untrusted')
    parse_timestamp(record.get('verified_at'))


def validate_native_binary(platform, data):
    """Static check on ubuntu: no decoding/execution, only header magic, arch and JNI symbol."""
    if not data:
        raise ValueError('Native library is empty')
    expected_symbol = (JNI_SYMBOL_PREFIX + 'createWorld').encode('ascii')
    if expected_symbol not in data:
        raise ValueError('Native library is missing the expected JNI export symbol')
    if platform == 'linux-x86_64':
        if len(data) < 64 or data[:4] != b'\x7fELF':
            raise ValueError('Linux library is not an ELF object')
        if data[4] != 2 or data[5] != 1:
            raise ValueError('Linux library is not a 64-bit little-endian ELF')
        if struct.unpack_from('<H', data, 18)[0] != 62:
            raise ValueError('Linux library architecture is not x86_64')
    elif platform == 'macos-aarch64':
        if len(data) < 32:
            raise ValueError('macOS library is truncated')
        if struct.unpack_from('<I', data, 0)[0] != 0xfeedfacf:
            raise ValueError('macOS library is not a 64-bit Mach-O object')
        if struct.unpack_from('<I', data, 4)[0] != 0x0100000c:
            raise ValueError('macOS library architecture is not arm64')
    elif platform == 'windows-x86_64':
        if len(data) < 64 or data[:2] != b'MZ':
            raise ValueError('Windows library is not a PE object')
        pe_offset = struct.unpack_from('<I', data, 0x3c)[0]
        if pe_offset + 6 > len(data) or data[pe_offset:pe_offset + 4] != b'PE\0\0':
            raise ValueError('Windows library lacks a valid PE header')
        if struct.unpack_from('<H', data, pe_offset + 4)[0] != 0x8664:
            raise ValueError('Windows library architecture is not x86_64')
    else:
        raise ValueError('Unsupported platform')


def validate_reused_evidence(report, platform, bundle_jar, now=None):
    if platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    if report.get('check') != f'native:{platform}' or report.get('mode') != 'reused':
        raise ValueError('Reused evidence has an invalid check or mode')
    if report.get('success') is not True:
        raise ValueError('Reused evidence is not marked successful')
    if report.get('schema') != VERIFICATION_SCHEMA:
        raise ValueError('Reused evidence schema mismatch')
    if report.get('verification_version') != VERIFICATION_VERSION:
        raise ValueError('Reused evidence verification version mismatch')
    fingerprint = evidence_fingerprint(platform, bundle_jar)
    if report.get('fingerprint') != fingerprint:
        raise ValueError('Reused evidence fingerprint does not match the current aggregate JAR')
    library_entry = f'native/{platform}/{PLATFORMS[platform]}'
    data = jar_entry_bytes(bundle_jar, library_entry)
    if report.get('library_sha256') != bytes_digest(data):
        raise ValueError('Reused evidence library hash does not match the current aggregate JAR')
    validate_native_binary(platform, data)
    age = validate_source_provenance(report, now)
    return fingerprint, age


def read_plan(path):
    plan = json.loads(Path(path).read_text())
    if (plan['channel'] not in REPOSITORIES or
            plan['repository'] != REPOSITORIES[plan['channel']] or
            not re.fullmatch(r'[0-9a-f]{40}', plan['source_sha']) or
            not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]*', plan['version']) or
            not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]*', plan['build_id']) or
            not re.fullmatch(r'0|[1-9][0-9]*', plan['serial'])):
        raise ValueError('Invalid publication plan')
    head = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    if head != plan['source_sha']:
        raise ValueError('Workflow implementation and plan must use the same commit')
    return plan


def properties(plan):
    return [f'-Pchannel={plan["channel"]}', f'-PlatticeSerial={plan["serial"]}',
            f'-PlatticeBuildId={plan["build_id"]}', f'-PlatticeSourceSha={plan["source_sha"]}']


def prepare(args):
    sha = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    build_id = f'{os.environ.get("GITHUB_RUN_ID", "local")}.{os.environ.get("GITHUB_RUN_ATTEMPT", "1")}-{sha[:12]}'
    draft = {'channel': args.channel, 'serial': args.serial, 'build_id': build_id,
             'source_sha': sha}
    if args.channel not in REPOSITORIES or not re.fullmatch(r'0|[1-9][0-9]*', args.serial):
        raise ValueError('Invalid channel or serial')
    target = Path(args.destination).resolve()
    target.mkdir(parents=True, exist_ok=True)
    gradle(['ciPublicationPlan', *properties(draft), f'-PlatticeCiPlanFile={target / "gradle-plan.json"}'])
    plan = json.loads((target / 'gradle-plan.json').read_text())
    if args.channel in ('nightly', 'internal') and not plan['version'].endswith(f'-{sha[:12]}'):
        raise ValueError('Nightly/internal version must use the short source SHA')
    plan.update(source_sha=sha, serial=args.serial, build_id=build_id,
                platforms=list(PLATFORMS), schema=1)
    write_json(target / 'plan.json', plan)
    (target / 'gradle-plan.json').unlink()
    output('version', plan['version'])
    output('repository', plan['repository'])
    print(f'Publication plan: {plan["version"]}, {plan["repository"]}, {sha}')


def build(args):
    plan = read_plan(args.plan)
    destination = Path(args.destination).resolve()
    destination.mkdir(parents=True, exist_ok=True)
    url_property = f'latticeMaven{plan["repository"].capitalize()}Url'
    gradle(['build', 'renderingReleaseCheck', 'publishLatticeChannel', *properties(plan),
            '-PlatticeCiTestHeap=2g', f'-P{url_property}={destination.as_uri()}'], workers=1)


def native(args):
    plan = read_plan(args.plan)
    if args.platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    run(['cmake', '--version'])  # A skipped native Gradle task is not success.
    gradle([':modules:modelling:buildBox3D', *properties(plan)])
    source = ROOT / 'modules/modelling/build/native/box3d/resources/native' / args.platform / PLATFORMS[args.platform]
    if not source.is_file() or source.stat().st_size == 0:
        raise ValueError('Expected platform library missing')
    target = Path(args.destination) / 'native' / args.platform / source.name
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, target)
    fingerprint = native_input_hash(args.platform)
    write_json(Path(args.destination) / 'native-manifest.json', {
        'schema': NATIVE_MANIFEST_SCHEMA, 'source_sha': plan['source_sha'],
        'version': plan['version'], 'platform': args.platform, 'sha256': digest(target),
        'native_input_hash': fingerprint, 'fingerprint': fingerprint, 'reused': False,
        'source_commit': plan['source_sha'], 'source_run_url': source_run_url(),
        'source_repository': source_repository(),
        'source_event': os.environ.get('GITHUB_EVENT_NAME', 'workflow_dispatch'),
        'source_trusted': env_flag('TRUSTED'), 'verified_at': utc_timestamp(),
    })
    print(f'Built native library: {args.platform}, {fingerprint}')


def native_keys(args):
    result = {}
    for platform in PLATFORMS:
        fingerprint = native_input_hash(platform)
        key = native_cache_key(platform, fingerprint)
        result[platform] = {'native_input_hash': fingerprint, 'key': key}
        output(f'key_{platform.replace("-", "_")}', key)
    write_json(args.destination, {'schema': NATIVE_MANIFEST_SCHEMA, 'natives': result})
    print('Native cache keys computed')


def native_key(args):
    if args.platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    fingerprint = native_input_hash(args.platform)
    key = native_cache_key(args.platform, fingerprint)
    output('hash', fingerprint)
    output('key', key)
    print(key)


def restore_native_platform(platform, folder, destination):
    folder = Path(folder)
    expected = native_input_hash(platform)
    manifest_path = folder / 'native-manifest.json'
    if not manifest_path.is_file():
        raise ValueError('Cached native manifest is missing')
    manifest = json.loads(manifest_path.read_text())
    if manifest.get('schema') != NATIVE_MANIFEST_SCHEMA:
        raise ValueError('Cached native manifest schema mismatch')
    if manifest.get('platform') != platform:
        raise ValueError('Cached native platform mismatch')
    if manifest.get('native_input_hash') != expected:
        raise ValueError('Cached native fingerprint does not match current inputs')
    if 'fingerprint' in manifest and manifest['fingerprint'] != expected:
        raise ValueError('Cached native fingerprint alias does not match current inputs')
    validate_native_source(manifest)
    source = folder / 'native' / platform / PLATFORMS[platform]
    if not source.is_file() or source.stat().st_size == 0:
        raise ValueError('Cached native library is missing or empty')
    if digest(source) != manifest.get('sha256'):
        raise ValueError('Cached native library checksum mismatch')
    target_root = Path(destination) / platform
    target = target_root / 'native' / platform / source.name
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, target)
    restored = dict(manifest)
    restored.update(reused=True, native_input_hash=expected, fingerprint=expected,
                    restored_at=utc_timestamp())
    write_json(target_root / 'native-manifest.json', restored)
    return restored


def native_restore(args):
    destination = Path(args.destination).resolve()
    destination.mkdir(parents=True, exist_ok=True)
    hits = parse_hits(args.hits)
    trusted = trusted_workflow_enabled(args.trusted)
    cache_root = Path(args.cache_root).resolve() if args.cache_root else None
    missed = []
    for platform in PLATFORMS:
        tag = platform.replace('-', '_')
        restored = None
        if trusted and hits.get(platform):
            try:
                if cache_root is None:
                    raise ValueError('Native cache root is not configured')
                restored = restore_native_platform(platform, cache_root / platform, destination)
            except Exception as error:
                print(f'Native cache miss for {platform}: {error}')
        if restored is not None:
            output(f'hit_{tag}', 'true')
        else:
            missed.append(platform)
            output(f'hit_{tag}', 'false')
    output('missed_platforms', json.dumps(missed))
    write_json(destination / 'missed-platforms.json', missed)
    print(f'Native cache misses: {missed}')


def coordinate_path(group, artifact, version):
    return f'{group.replace(".", "/")}/{artifact}/{version}'


def library_path(plan):
    artifact = LIB_LATTICE_ARTIFACTS['library']
    return f'{coordinate_path("cn.kycraft.lattice", artifact, plan["version"])}/{artifact}-{plan["version"]}.jar'


def check_jar(path, plan):
    with ZipFile(path) as jar:
        names = jar.namelist()
        if len(names) != len(set(names)):
            raise ValueError('Duplicate JAR entries')
        required = ['cn/kycraft/lattice/Lattice.class', 'META-INF/neoforge.mods.toml',
                    'lattice.mixins.json', 'lattice_create.mixins.json',
                    'lattice_iris.mixins.json',
                    'cn/kycraft/lattice/rendering/effect/builtin/light/WorldLightRenderer.class',
                    'cn/kycraft/lattice/rendering/lighting/LightTiles.class',
                    'cn/kycraft/lattice/rendering/models/uml/backend/gpu/buf/tbo/TBOBuffer.class',
                    'assets/lattice/shaders/core/lighting/world_lights.fsh']
        required += [f'native/{p}/{name}' for p, name in PLATFORMS.items()]
        if any(name not in names for name in required):
            raise ValueError('Incomplete aggregate JAR')
        native_patterns = [r'native/linux-[^/]+/liblattice_box3d\.so',
                           r'native/macos-[^/]+/liblattice_box3d\.dylib',
                           r'native/windows-[^/]+/lattice_box3d\.dll']
        for pattern in native_patterns:
            if not any(re.fullmatch(pattern, name) for name in names):
                raise ValueError('Aggregate JAR is missing a platform native library')
        mods = tomllib.loads(jar.read('META-INF/neoforge.mods.toml').decode())['mods']
        main = [mod for mod in mods if mod['modId'] == 'lattice']
        if len(main) != 1 or main[0]['version'] != plan['version']:
            raise ValueError('Aggregate version differs from plan')


def assemble(args):
    plan = read_plan(args.plan)
    target = Path(args.destination).resolve()
    target.mkdir(parents=True, exist_ok=True)
    shutil.copytree(args.repository, target / 'maven', dirs_exist_ok=True)
    write_json(target / 'plan.json', plan)
    replacements = {}
    manifests = []
    native_provenance = {}
    for root in args.natives:
        root = Path(root)
        direct = root / 'native-manifest.json'
        if direct.is_file():
            manifests.append(direct)
        elif root.is_dir():
            manifests.extend(root.rglob('native-manifest.json'))
        else:
            raise ValueError(f'Native artifact root does not exist: {root}')
    for manifest_path in sorted(manifests):
        folder = manifest_path.parent
        manifest = json.loads(manifest_path.read_text())
        platform = manifest['platform']
        if platform not in PLATFORMS or platform in replacements:
            raise ValueError('Unexpected or duplicate native platform')
        file = folder / 'native' / platform / PLATFORMS[platform]
        expected_hash = native_input_hash(platform)
        if (manifest.get('native_input_hash') != expected_hash or
                digest(file) != manifest.get('sha256')):
            raise ValueError('Native artifact does not match current native input or checksum')
        if manifest.get('reused'):
            for field in ('source_run_url', 'source_commit', 'verified_at'):
                if not manifest.get(field):
                    raise ValueError('Reused native artifact is missing provenance metadata')
            validate_native_source(manifest)
        native_provenance[platform] = {
            'sha256': manifest['sha256'],
            'native_input_hash': expected_hash,
            'reused': bool(manifest.get('reused', False)),
            'source_run_url': manifest.get('source_run_url'),
            'source_commit': manifest.get('source_commit'),
            'verified_at': manifest.get('verified_at'),
            'source_sha': manifest.get('source_sha'),
            'version': manifest.get('version'),
        }
        replacements[platform] = file.read_bytes()
    if set(replacements) != set(PLATFORMS):
        raise ValueError('Missing native platform')
    jar_path = target / 'maven' / library_path(plan)
    temporary = jar_path.with_suffix('.assembling')
    native_entries = {f'native/{p}/{PLATFORMS[p]}': data for p, data in replacements.items()}
    with ZipFile(jar_path) as original, ZipFile(temporary, 'w') as merged:
        names = original.namelist()
        if len(names) != len(set(names)):
            raise ValueError('Duplicate base JAR entries')
        for entry in original.infolist():
            if entry.filename not in native_entries:
                merged.writestr(entry, original.read(entry.filename))
        for name, data in native_entries.items():
            merged.writestr(name, data)
    temporary.replace(jar_path)
    for algorithm in ('md5', 'sha1', 'sha256', 'sha512'):
        sidecar = Path(str(jar_path) + '.' + algorithm)
        if sidecar.exists() or algorithm == 'sha256':
            sidecar.write_text(hashlib.new(algorithm, jar_path.read_bytes()).hexdigest(), encoding='ascii')
    check_jar(jar_path, plan)
    version = plan['version']
    expected_poms = {f'{coordinate_path(g, a, version)}/{a}-{version}.pom' for g, a in COORDINATES}
    actual_poms = {p.relative_to(target / 'maven').as_posix() for p in (target / 'maven').rglob('*.pom')}
    if actual_poms != expected_poms:
        raise ValueError(f'Unexpected publication coordinates: {actual_poms ^ expected_poms}')
    for pom in actual_poms:
        root = ET.parse(target / 'maven' / pom).getroot()
        ns = {'m': 'http://maven.apache.org/POM/4.0.0'}
        if root.findtext('m:version', namespaces=ns) != version:
            raise ValueError('POM version does not match plan')
    download = target / 'downloads' / f'lattice-{version}-all.jar'
    download.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(jar_path, download)
    Path(str(download) + '.sha256').write_text(f'{digest(download)}  {download.name}\n')
    files = {p.relative_to(target).as_posix(): {'size': p.stat().st_size, 'sha256': digest(p)}
             for p in target.rglob('*') if p.is_file()}
    write_json(target / 'manifest.json', {'schema': 1, 'files': files, 'version': version,
                                        'source_sha': plan['source_sha'], 'library': 'maven/' + library_path(plan),
                                        'natives': native_provenance})
    output('bundle-sha256', digest(target / 'manifest.json'))
    print(f'Frozen distribution: {version}, {len(files)} files')


def verify_bundle(folder):
    folder = Path(folder).resolve()
    plan = read_plan(folder / 'plan.json')
    manifest = json.loads((folder / 'manifest.json').read_text())
    if manifest['version'] != plan['version'] or manifest['source_sha'] != plan['source_sha']:
        raise ValueError('Manifest plan mismatch')
    actual = {p.relative_to(folder).as_posix() for p in folder.rglob('*') if p.is_file()}
    if actual != set(manifest['files']) | {'manifest.json'}:
        raise ValueError('Unlisted or missing distribution files')
    for name, expected in manifest['files'].items():
        relative = PurePosixPath(name)
        if relative.is_absolute() or '..' in relative.parts or '\\' in name:
            raise ValueError('Unsafe distribution path')
        path = folder / name
        if path.is_symlink() or path.stat().st_size != expected['size'] or digest(path) != expected['sha256']:
            raise ValueError(f'Distribution checksum mismatch: {name}')
    check_jar(folder / manifest['library'], plan)
    return plan, manifest


def evidence(args, name, detail):
    plan, _ = verify_bundle(args.bundle)
    write_json(args.destination, {'check': name, 'detail': detail, 'success': True,
                                 'bundle_sha256': digest(Path(args.bundle) / 'manifest.json'),
                                 'source_sha': plan['source_sha'], 'version': plan['version']})


def evidence_keys(args):
    bundle = Path(args.bundle).resolve()
    _, manifest = verify_bundle(bundle)
    bundle_jar = bundle / manifest['library']
    result = {}
    for platform in PLATFORMS:
        fingerprint = evidence_fingerprint(platform, bundle_jar)
        key = evidence_cache_key(platform, fingerprint)
        result[platform] = {'fingerprint': fingerprint, 'key': key}
        output(f'key_{platform.replace("-", "_")}', key)
    write_json(args.destination, {'schema': VERIFICATION_SCHEMA,
                                  'verification_version': VERIFICATION_VERSION, 'evidence': result})
    print('Evidence cache keys computed')


def evidence_key(args):
    if args.platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    bundle = Path(args.bundle).resolve()
    _, manifest = verify_bundle(bundle)
    fingerprint = evidence_fingerprint(args.platform, bundle / manifest['library'])
    key = evidence_cache_key(args.platform, fingerprint)
    output('fingerprint', fingerprint)
    output('key', key)
    print(key)


def build_reused_evidence(platform, cached, bundle_jar, now=None):
    if cached.get('schema') != VERIFICATION_SCHEMA:
        raise ValueError('Cached evidence schema mismatch')
    if cached.get('verification_version') != VERIFICATION_VERSION:
        raise ValueError('Cached evidence verification version mismatch')
    if cached.get('check') != f'native:{platform}':
        raise ValueError('Cached evidence check mismatch')
    if cached.get('success') is not True:
        raise ValueError('Cached evidence is not successful')
    fingerprint = evidence_fingerprint(platform, bundle_jar)
    if cached.get('fingerprint') != fingerprint:
        raise ValueError('Cached evidence fingerprint does not match current aggregate JAR')
    library_entry = f'native/{platform}/{PLATFORMS[platform]}'
    library_sha = jar_native_sha256(bundle_jar, platform)
    if cached.get('library_sha256') != library_sha:
        raise ValueError('Cached evidence library hash does not match current aggregate JAR')
    age = validate_source_provenance(cached, now)
    return {
        'check': f'native:{platform}', 'mode': 'reused', 'success': True,
        'detail': 'JNI verification evidence reused within the 30-day TTL',
        'schema': VERIFICATION_SCHEMA, 'verification_version': VERIFICATION_VERSION,
        'fingerprint': fingerprint, 'library_sha256': library_sha,
        'source_run_url': cached['source_run_url'], 'source_commit': cached['source_commit'],
        'source_repository': cached['source_repository'], 'source_event': cached['source_event'],
        'source_trusted': True, 'verified_at': cached['verified_at'],
        'source_bundle_sha256': cached.get('bundle_sha256'),
    }


def evidence_restore(args):
    bundle = Path(args.bundle).resolve()
    _, manifest = verify_bundle(bundle)
    bundle_jar = bundle / manifest['library']
    destination = Path(args.destination).resolve()
    destination.mkdir(parents=True, exist_ok=True)
    hits = parse_hits(args.hits)
    trusted = trusted_workflow_enabled(args.trusted)
    cache_root = Path(args.cache_root).resolve() if args.cache_root else None
    now = utc_now()
    missed = []
    for platform in PLATFORMS:
        tag = platform.replace('-', '_')
        generated = None
        if trusted and hits.get(platform):
            try:
                if cache_root is None:
                    raise ValueError('Evidence cache root is not configured')
                cached_path = cache_root / platform / 'evidence.json'
                if not cached_path.is_file():
                    raise ValueError('Cached evidence file is missing')
                cached = json.loads(cached_path.read_text())
                generated = build_reused_evidence(platform, cached, bundle_jar, now)
            except Exception as error:
                print(f'Evidence cache miss for {platform}: {error}')
        if generated is not None:
            folder = destination / platform
            folder.mkdir(parents=True, exist_ok=True)
            write_json(folder / f'jni-evidence-{platform}.json', generated)
            output(f'hit_{tag}', 'true')
        else:
            missed.append(platform)
            output(f'hit_{tag}', 'false')
    output('missed_platforms', json.dumps(missed))
    write_json(destination / 'missed-platforms.json', missed)
    print(f'Evidence cache misses: {missed}')


def consumer(args):
    plan, _ = verify_bundle(args.bundle)
    fixture = ROOT / '.github/ci/fixtures/consumer'
    gradle(['-p', fixture, 'clean', 'build', f'-PlatticeVersion={plan["version"]}',
            f'-PlatticeRepository={(Path(args.bundle).resolve() / "maven").as_uri()}'])
    jar = fixture / 'build/libs/ci-consumer.jar'
    with ZipFile(jar) as archive:
        required = ['assets/probe/lang/en_us.json', 'assets/probe/shaders/core/solid.vsh',
                    'assets/probe/shaders/core/solid.fsh', 'assets/probe/shaders/core/solid.json']
        if any(p not in archive.namelist() for p in required):
            raise ValueError('Consumer resource or shader generation missing')
    evidence(args, 'consumer', 'library, public inject, plugin markers, resources and shaders')


def native_check(args):
    if args.platform not in PLATFORMS:
        raise ValueError('Unsupported platform')
    plan, manifest = verify_bundle(args.bundle)
    bundle = Path(args.bundle).resolve()
    bundle_jar = bundle / manifest['library']
    gradle(['-p', ROOT / '.github/ci/fixtures/native', 'run',
            f'-PlibraryJar={bundle_jar}'])
    fingerprint = evidence_fingerprint(args.platform, bundle_jar)
    write_json(args.destination, {
        'check': f'native:{args.platform}', 'detail': 'JNI loaded from final JAR; world stepped and destroyed',
        'success': True, 'bundle_sha256': digest(bundle / 'manifest.json'),
        'source_sha': plan['source_sha'], 'version': plan['version'],
        'schema': VERIFICATION_SCHEMA, 'verification_version': VERIFICATION_VERSION,
        'fingerprint': fingerprint, 'library_sha256': jar_native_sha256(bundle_jar, args.platform),
        'verified_at': utc_timestamp(), 'source_commit': plan['source_sha'],
        'source_run_url': source_run_url(), 'source_repository': source_repository(),
        'source_event': os.environ.get('GITHUB_EVENT_NAME', 'workflow_dispatch'),
        'source_trusted': trusted_workflow_enabled(env_flag('TRUSTED')),
    })


def client_check(args):
    plan, manifest = verify_bundle(args.bundle)
    if args.compat not in CLIENT_COMBINATIONS:
        raise ValueError('Unknown client combination')
    fixture = ROOT / '.github/ci/fixtures/client'
    result = fixture / 'run/result.json'
    if result.exists():
        result.unlink()
    gradle(['-p', fixture, 'runClient', f'-Pcompat={args.compat}',
            f'-PlibraryJar={Path(args.bundle).resolve() / manifest["library"]}',
            f'-PsourceRoot={ROOT}'], timeout=1200)
    report = json.loads(result.read_text())
    if not report.get('success') or report['compat'] != args.compat:
        raise ValueError('Client did not produce a successful startup probe')
    print(f'Client startup verified: {args.compat}')


def gate(args):
    plan, manifest = verify_bundle(args.bundle)
    bundle = Path(args.bundle).resolve()
    bundle_digest = digest(bundle / 'manifest.json')
    client_combinations = [value.strip() for value in args.client_combinations.split(',') if value.strip()]
    if (len(client_combinations) != len(CLIENT_COMBINATIONS) or
            len(set(client_combinations)) != len(client_combinations) or
            set(client_combinations) != set(CLIENT_COMBINATIONS)):
        raise ValueError('Client verification matrix is incomplete or invalid')
    required = {'consumer'} | {f'native:{p}' for p in PLATFORMS}
    reports = {}
    native_receipts = {}
    now = utc_now()
    for file in Path(args.evidence).rglob('*.json'):
        report = json.loads(file.read_text())
        check = report.get('check')
        if check in reports:
            raise ValueError('Duplicate verification evidence')
        if report.get('success') is not True:
            raise ValueError('Verification evidence is not successful')
        if report.get('mode') == 'reused':
            if not isinstance(check, str) or not check.startswith('native:'):
                raise ValueError('Only native JNI evidence may be reused')
            platform = check.split(':', 1)[1]
            if platform not in PLATFORMS:
                raise ValueError('Reused evidence names an unsupported platform')
            bundle_jar = bundle / manifest['library']
            fingerprint, age = validate_reused_evidence(report, platform, bundle_jar, now)
            native_receipts[platform] = {
                'mode': 'reused', 'source_run_url': report.get('source_run_url'),
                'source_commit': report.get('source_commit'), 'fingerprint': fingerprint,
                'age_seconds': int(age), 'verified_at': report.get('verified_at'),
            }
        else:
            if (report.get('source_sha') != plan['source_sha'] or
                    report.get('version') != plan['version'] or
                    report.get('bundle_sha256') != bundle_digest):
                raise ValueError('Verification evidence does not match frozen distribution')
            if isinstance(check, str) and check.startswith('native:'):
                platform = check.split(':', 1)[1]
                if platform in PLATFORMS:
                    native_receipts[platform] = {
                        'mode': 'fresh', 'source_run_url': report.get('source_run_url'),
                        'source_commit': report.get('source_commit') or plan['source_sha'],
                        'fingerprint': report.get('fingerprint'),
                        'age_seconds': 0, 'verified_at': report.get('verified_at'),
                    }
        reports[check] = report
    if set(reports) != required:
        raise ValueError(f'Incomplete verification: {required ^ set(reports)}')
    missing_receipts = set(PLATFORMS) - set(native_receipts)
    if missing_receipts:
        raise ValueError(f'Incomplete native verification receipts: {sorted(missing_receipts)}')
    checks = required | {f'client:{value}' for value in client_combinations}
    write_json(args.destination, {'success': True, 'bundle_sha256': bundle_digest,
                                 'source_sha': plan['source_sha'], 'checks': sorted(checks),
                                 'native': {platform: native_receipts[platform]
                                            for platform in sorted(PLATFORMS)}})


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise ValueError('Publication endpoint redirected; credentials were not forwarded')


class Reposilite:
    def __init__(self, repository, name='', token=''):
        if repository not in set(REPOSITORIES.values()):
            raise ValueError('Invalid Maven destination')
        self.base = f'https://maven.kycraft.cn/maven/{repository}/'
        self.authorization = 'Basic ' + base64.b64encode(f'{name}:{token}'.encode()).decode() if name and token else None
        self.client = build_opener(NoRedirect())

    def request(self, method, path, data=None, checksums=False):
        if not re.fullmatch(r'[A-Za-z0-9._/+-]+', path) or '..' in PurePosixPath(path).parts:
            raise ValueError('Invalid Maven upload path')
        headers = {'User-Agent': 'Lattice-CI', 'Accept': 'application/octet-stream'}
        if self.authorization:
            headers['Authorization'] = self.authorization
        if method == 'PUT':
            headers['Content-Type'] = 'application/octet-stream'
            headers['X-Generate-Checksums'] = str(checksums).lower()
        try:
            with self.client.open(Request(self.base + path, data=data, headers=headers, method=method), timeout=90) as response:
                return response.status, response.read()
        except HTTPError as error:
            status = error.code
            error.close()
            return status, b''  # Never print response bodies or authorization headers.
        except (URLError, TimeoutError):
            return 0, b''

    def get(self, path):
        status, data = self.request('GET', path)
        if status not in (200, 404):
            raise ValueError(f'Maven GET failed ({status}): {path}')
        return data if status == 200 else None

    def put(self, path, data, mutable=False):
        for attempt in range(4):
            existing = self.get(path)
            if existing == data:
                return 'reused'
            if existing is not None and not mutable:
                raise ValueError(f'Existing Maven file differs: {path}')
            status, _ = self.request('PUT', path, data, checksums=mutable)
            # A gateway timeout may arrive after Reposilite stored the body.
            # Verify the actual file before retrying or reporting failure.
            if status not in (0, 200, 201, 204, 409, 429, 500, 502, 503, 504,
                              520, 521, 522, 523, 524):
                raise ValueError(f'Maven PUT failed ({status}): {path}')
            if self.get(path) == data:
                return 'uploaded'
            time.sleep(min(2 ** attempt, 8))
        raise ValueError(f'Maven upload was not verified: {path}')


def merge_metadata(existing, template):
    root = ET.fromstring(existing if existing is not None else template)
    incoming = ET.fromstring(template)
    if root.tag != 'metadata' or incoming.tag != 'metadata':
        raise ValueError('Unsupported Maven metadata')
    for name in ('groupId', 'artifactId'):
        if root.findtext(name) != incoming.findtext(name):
            raise ValueError('Maven metadata coordinate mismatch')
    versioning = root.find('versioning')
    target = incoming.findtext('versioning/versions/version')
    if versioning is None or not target:
        raise ValueError('Unsupported Maven version metadata')
    versions = versioning.find('versions')
    if versions is None:
        versions = ET.SubElement(versioning, 'versions')
    if target in [node.text for node in versions.findall('version')]:
        return existing if existing is not None else template
    ET.SubElement(versions, 'version').text = target
    # Preserve a newer version when an older release is retried or published later.
    for name in ('latest', 'release', 'lastUpdated'):
        value = incoming.findtext('versioning/' + name)
        if value:
            node = versioning.find(name)
            if node is None:
                node = ET.SubElement(versioning, name)
            if not node.text or (value > node.text if name == 'lastUpdated' else
                                 version_key(value) > version_key(node.text)):
                node.text = value
    return ET.tostring(root, encoding='utf-8', xml_declaration=True)


def version_key(value):
    """Ordering for the project's documented major.minor.patch + channel versions."""
    match = re.fullmatch(r'(\d+)\.(\d+)\.(\d+)(?:-([a-z]+)(?:[.-](.*))?)?', value)
    if not match:
        raise ValueError('Unsupported version in Maven metadata')
    base = tuple(int(match[i]) for i in (1, 2, 3))
    ranks = {'alpha': 1, 'beta': 2, 'rc': 3, 'release': 4, None: 4, 'nightly': 5, 'internal': 5}
    if match[4] not in ranks:
        raise ValueError('Unsupported channel in Maven metadata')
    serial = tuple((1, int(v)) if v.isdigit() else (0, v)
                   for v in re.split(r'[.-]', match[5] or ''))
    return base, ranks[match[4]], serial


def publish(args):
    plan, manifest = verify_bundle(args.bundle)
    if args.repository != plan['repository']:
        raise ValueError('Publication destination and repository concurrency group differ')
    verified = json.loads(Path(args.verification).read_text())
    if not verified['success'] or verified['bundle_sha256'] != digest(Path(args.bundle) / 'manifest.json'):
        raise ValueError('Publication has no matching verification gate')
    name, token = os.environ.get('REPOSILITE_NAME', ''), os.environ.get('REPOSILITE_TOKEN', '')
    if not name or not token:
        raise ValueError('Required organizational Maven credentials are unavailable')
    remote = Reposilite(plan['repository'], name, token)
    receipt = {'version': plan['version'], 'repository': plan['repository'], 'source_sha': plan['source_sha'],
               'bundle_sha256': digest(Path(args.bundle) / 'manifest.json'), 'status': 'uploading', 'files': {}}
    root = Path(args.bundle)
    paths = [name for name in manifest['files'] if name.startswith('maven/')]
    metadata = [p for p in paths if p.endswith('/maven-metadata.xml')]
    fixed = [p for p in paths if 'maven-metadata.xml' not in p and not checksum_sidecar(p)]
    fixed.sort(key=lambda p: (p == manifest['library'], p))
    try:
        # Preflight all conflicts before writing anything. All writers share the repository lock.
        for path in fixed:
            existing = remote.get(path.removeprefix('maven/'))
            if existing is not None and hashlib.sha256(existing).hexdigest() != manifest['files'][path]['sha256']:
                raise ValueError(f'Existing Maven file differs: {path}')
        for path in fixed:
            receipt['files'][path] = remote.put(path.removeprefix('maven/'), (root / path).read_bytes())
            write_json(args.destination, receipt)
        for path in metadata:
            key = path.removeprefix('maven/')
            merged = merge_metadata(remote.get(key), (root / path).read_bytes())
            remote.put(key, merged, mutable=True)
            receipt['files'][path] = {'sha256': hashlib.sha256(merged).hexdigest()}
        receipt['status'] = 'complete'
        write_json(args.destination, receipt)
        print(f'Published {plan["version"]} to {remote.base}')
    except Exception:
        receipt['status'] = 'failed-partial' if receipt['files'] else 'failed-preflight'
        write_json(args.destination, receipt)
        raise


def repository_check(args):
    plan, manifest = verify_bundle(args.bundle)
    receipt = json.loads(Path(args.receipt).read_text())
    if receipt['status'] != 'complete' or receipt['bundle_sha256'] != digest(Path(args.bundle) / 'manifest.json'):
        raise ValueError('Publication receipt is not complete or belongs to another bundle')
    remote = Reposilite(plan['repository'])  # Final check is explicitly public HTTPS.
    for path, expected in manifest['files'].items():
        if not path.startswith('maven/') or 'maven-metadata.xml' in path or checksum_sidecar(path):
            continue
        data = remote.get(path.removeprefix('maven/'))
        if data is None or hashlib.sha256(data).hexdigest() != expected['sha256']:
            raise ValueError(f'Public Maven file differs: {path}')
    for path in receipt['files']:
        if path.endswith('/maven-metadata.xml'):
            data = remote.get(path.removeprefix('maven/'))
            if data is None or plan['version'] not in [n.text for n in ET.fromstring(data).findall('versioning/versions/version')]:
                raise ValueError('Published version missing from public Maven metadata')
    # Parse and compile through the public repository, not the downloaded local bundle.
    gradle(['-p', ROOT / '.github/ci/fixtures/consumer', 'clean', 'build', '--refresh-dependencies',
            f'-PlatticeVersion={plan["version"]}', f'-PlatticeRepository={remote.base}'])
    evidence(args, 'repository', 'public HTTPS files, metadata, plugin and library consumer verified')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('node', choices=['prepare', 'build', 'native', 'assemble', 'consumer', 'native-check',
                                        'client-check', 'gate', 'publish', 'repository-check',
                                        'native-keys', 'native-key', 'native-restore',
                                        'evidence-keys', 'evidence-key', 'evidence-restore'])
    parser.add_argument('--plan', default='build/ci-plan/plan.json')
    parser.add_argument('--channel', default='nightly')
    parser.add_argument('--serial', default='1')
    parser.add_argument('--platform', choices=list(PLATFORMS))
    parser.add_argument('--compat', default='none')
    parser.add_argument('--destination')
    parser.add_argument('--repository')
    parser.add_argument('--natives', nargs='*')
    parser.add_argument('--bundle', default='build/ci-bundle')
    parser.add_argument('--evidence')
    parser.add_argument('--client-combinations', default='')
    parser.add_argument('--verification')
    parser.add_argument('--receipt')
    parser.add_argument('--trusted', default='false')
    parser.add_argument('--hits', default='')
    parser.add_argument('--cache-root', default='')
    args = parser.parse_args()
    if args.node not in ('client-check', 'native-key', 'evidence-key') and not args.destination:
        parser.error('--destination is required for this node')
    try:
        globals()[args.node.replace('-', '_')](args)
    except Exception as error:
        # HTTP credentials never appear in arguments or error response bodies.
        print(f'CI node failed: {type(error).__name__}: {error}', file=sys.stderr)
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main())
