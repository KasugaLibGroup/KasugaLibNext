"""Artifact-based CI nodes. Credentials are read only by the HTTP publication node."""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import sys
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


def digest(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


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


def run(args, cwd=ROOT, timeout=None):
    subprocess.run([str(a) for a in args], cwd=cwd, check=True, timeout=timeout)


def gradle(args, cwd=ROOT, timeout=None, workers=2):
    launcher = ROOT / ('gradlew.bat' if os.name == 'nt' else 'gradlew')
    if os.name != 'nt':
        launcher.chmod(launcher.stat().st_mode | 0o100)
    command = [launcher, *args, '--console=plain', f'--max-workers={workers}']
    if os.name == 'nt':
        command = ['cmd.exe', '/d', '/c', *command]
    run(command, cwd, timeout)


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
    write_json(Path(args.destination) / 'native-manifest.json',
               {'source_sha': plan['source_sha'], 'version': plan['version'],
                'platform': args.platform, 'sha256': digest(target)})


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
                    'lattice_iris.mixins.json']
        required += [f'native/{p}/{name}' for p, name in PLATFORMS.items()]
        if any(name not in names for name in required):
            raise ValueError('Incomplete aggregate JAR')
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
        if (manifest['source_sha'] != plan['source_sha'] or manifest['version'] != plan['version'] or
                digest(file) != manifest['sha256']):
            raise ValueError('Native artifact does not match plan or checksum')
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
                                        'source_sha': plan['source_sha'], 'library': 'maven/' + library_path(plan)})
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
    plan, manifest = verify_bundle(args.bundle)
    gradle(['-p', ROOT / '.github/ci/fixtures/native', 'run',
            f'-PlibraryJar={Path(args.bundle).resolve() / manifest["library"]}'])
    evidence(args, f'native:{args.platform}', 'JNI loaded from final JAR; world stepped and destroyed')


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
    plan, _ = verify_bundle(args.bundle)
    bundle_digest = digest(Path(args.bundle) / 'manifest.json')
    client_combinations = [value.strip() for value in args.client_combinations.split(',') if value.strip()]
    if (len(client_combinations) != len(CLIENT_COMBINATIONS) or
            len(set(client_combinations)) != len(client_combinations) or
            set(client_combinations) != set(CLIENT_COMBINATIONS)):
        raise ValueError('Client verification matrix is incomplete or invalid')
    required = {'consumer'} | {f'native:{p}' for p in PLATFORMS}
    reports = {}
    for file in Path(args.evidence).rglob('*.json'):
        report = json.loads(file.read_text())
        if (not report.get('success') or report['source_sha'] != plan['source_sha'] or
                report['version'] != plan['version'] or report['bundle_sha256'] != bundle_digest):
            raise ValueError('Verification evidence does not match frozen distribution')
        if report['check'] in reports:
            raise ValueError('Duplicate verification evidence')
        reports[report['check']] = report
    if set(reports) != required:
        raise ValueError(f'Incomplete verification: {required ^ set(reports)}')
    checks = required | {f'client:{value}' for value in client_combinations}
    write_json(args.destination, {'success': True, 'bundle_sha256': bundle_digest,
                                 'source_sha': plan['source_sha'], 'checks': sorted(checks)})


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
                                        'client-check', 'gate', 'publish', 'repository-check'])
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
    args = parser.parse_args()
    if args.node != 'client-check' and not args.destination:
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
