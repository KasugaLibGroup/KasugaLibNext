"""Release regressions: preserve metadata, resume uploads, reject conflicting content."""
from datetime import timedelta
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import struct
import tempfile
from threading import Thread
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET
from types import SimpleNamespace
from zipfile import ZipFile

import pipeline


RENDERING_ENTRIES = (
    'cn/kycraft/lattice/rendering/effect/builtin/light/WorldLightRenderer.class',
    'cn/kycraft/lattice/rendering/lighting/LightTiles.class',
    'cn/kycraft/lattice/rendering/models/uml/backend/gpu/buf/tbo/TBOBuffer.class',
    'assets/lattice/shaders/core/lighting/world_lights.fsh',
)


def synthetic_native(platform):
    symbol = (pipeline.JNI_SYMBOL_PREFIX + 'createWorld').encode('ascii')
    if platform == 'linux-x86_64':
        header = bytearray(64)
        header[0:4] = b'\x7fELF'
        header[4] = 2
        header[5] = 1
        struct.pack_into('<H', header, 18, 62)
        return bytes(header) + symbol
    if platform == 'macos-aarch64':
        header = bytearray(32)
        struct.pack_into('<I', header, 0, 0xfeedfacf)
        struct.pack_into('<I', header, 4, 0x0100000c)
        return bytes(header) + symbol
    header = bytearray(0x46)
    header[0:2] = b'MZ'
    struct.pack_into('<I', header, 0x3c, 0x40)
    header[0x40:0x44] = b'PE\0\0'
    struct.pack_into('<H', header, 0x44, 0x8664)
    return bytes(header) + symbol


def write_bundle_jar(path, natives=None, bindings=None):
    natives = natives if natives is not None else {p: synthetic_native(p) for p in pipeline.PLATFORMS}
    bindings = bindings if bindings is not None else {
        name: b'class:' + name.encode() for name in pipeline.EVIDENCE_BINDING_CLASSES}
    path.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(path, 'w') as archive:
        for platform, data in natives.items():
            archive.writestr(f'native/{platform}/{pipeline.PLATFORMS[platform]}', data)
        for name, data in bindings.items():
            archive.writestr(name, data)
    return path


def create_probe_tree(root):
    probe = root / '.github/ci/fixtures/native'
    (probe / 'src/main/java/probe').mkdir(parents=True)
    (probe / 'build.gradle').write_text("plugins { id 'application' }\n")
    (probe / 'settings.gradle').write_text("rootProject.name = 'probe'\n")
    (probe / 'src/main/java/probe/NativeProbe.java').write_text('class NativeProbe {}\n')
    return probe


def create_native_source_tree(root):
    base = root / 'modules/modelling/src/main/native'
    (base / 'box3d/src').mkdir(parents=True)
    (base / 'box3d/include/box3d').mkdir(parents=True)
    (base / 'lattice_box3d_jni.c').write_text('/* jni */\n')
    (base / 'CMakeLists.txt').write_text('project(jni)\n')
    (base / 'box3d/CMakeLists.txt').write_text('project(box3d)\n')
    (base / 'box3d/src/CMakeLists.txt').write_text('add_library(box3d STATIC core.c)\n')
    (base / 'box3d/src/core.c').write_text('int core(void) { return 0; }\n')
    (base / 'box3d/src/core.h').write_text('#define CORE 1\n')
    (base / 'box3d/src/wide.inl').write_text('static inline int wide(void) { return 1; }\n')
    (base / 'box3d/include/box3d/box3d.h').write_text('#include <stdint.h>\n')
    (base / 'README.md').write_text('readme\n')
    (base / 'BOX3D_SOURCES.json').write_text('{}\n')
    (base / 'box3d/LICENSE').write_text('MIT\n')
    (root / 'modules/modelling/build.gradle').write_text(
        '// BEGIN LATTICE NATIVE CLASSIFIER\ndef classifier = "linux-x86_64"\n'
        '// END LATTICE NATIVE CLASSIFIER\n'
        '// BEGIN LATTICE NATIVE BUILD\nargs "-DCMAKE_BUILD_TYPE=Release"\n'
        '// END LATTICE NATIVE BUILD\n')
    return base


def metadata(version):
    return f'''<metadata><groupId>cn.kycraft.lattice</groupId><artifactId>lattice</artifactId>
    <versioning><latest>{version}</latest><release>{version}</release>
    <versions><version>{version}</version></versions><lastUpdated>20261130000000</lastUpdated>
    </versioning></metadata>'''.encode()


class PublicationTest(unittest.TestCase):
    def test_native_selection_keeps_old_attempts_and_chooses_latest_valid(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)

            def candidate(platform, attempt, valid=True, suffix=''):
                folder = root / f'native-42-{attempt}-{platform}{suffix}'
                file = folder / 'native' / platform / pipeline.PLATFORMS[platform]
                file.parent.mkdir(parents=True)
                file.write_bytes(synthetic_native(platform) + str(attempt).encode())
                pipeline.write_json(folder / 'native-manifest.json', {
                    'schema': pipeline.NATIVE_MANIFEST_SCHEMA, 'platform': platform,
                    'native_input_hash': pipeline.native_input_hash(platform),
                    'sha256': pipeline.digest(file) if valid else 'wrong',
                    'artifact_run_id': '42', 'artifact_run_attempt': attempt,
                })
            for platform in pipeline.PLATFORMS:
                candidate(platform, 1)
            candidate('linux-x86_64', 2)
            candidate('linux-x86_64', 3, valid=False)
            with patch.dict(os.environ, {'GITHUB_RUN_ID': '42', 'GITHUB_RUN_ATTEMPT': '3'}):
                selected = pipeline.select_native_artifacts([root])
                self.assertEqual({'linux-x86_64': 2, 'windows-x86_64': 1, 'macos-aarch64': 1},
                                 {p: value[0] for p, value in selected.items()})
                candidate('linux-x86_64', 2, suffix='-duplicate')
                with self.assertRaisesRegex(ValueError, 'Duplicate native'):
                    pipeline.select_native_artifacts([root])

    def test_gate_selects_latest_valid_jni_and_validates_old_bundle_inputs(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle, jar, plan, manifest, natives = self._gate_bundle(root)
            evidence = root / 'evidence'
            common = {'success': True, 'source_sha': plan['source_sha'], 'version': plan['version'],
                      'bundle_sha256': pipeline.digest(bundle / 'manifest.json')}
            pipeline.write_json(evidence / 'consumer.json', dict(common, check='consumer'))
            for platform in pipeline.PLATFORMS:
                report = dict(common, check=f'native:{platform}', artifact_run_id='42', artifact_run_attempt=1,
                              schema=pipeline.VERIFICATION_SCHEMA, verification_version=pipeline.VERIFICATION_VERSION,
                              fingerprint=pipeline.evidence_fingerprint(platform, jar),
                              library_sha256=pipeline.bytes_digest(natives[platform]))
                # A newer assembly has different manifest provenance, same JNI inputs.
                report['bundle_sha256'] = 'old-assembly'
                pipeline.write_json(evidence / f'jni-evidence-42-1-{platform}' / 'evidence.json', report)
            latest = dict(common, check='native:linux-x86_64', artifact_run_id='42', artifact_run_attempt=2,
                          fingerprint=pipeline.evidence_fingerprint('linux-x86_64', jar))
            pipeline.write_json(evidence / 'jni-evidence-42-2-linux-x86_64' / 'evidence.json', latest)
            pipeline.write_json(evidence / 'jni-evidence-42-3-macos-aarch64' / 'evidence.json',
                                dict(common, check='native:macos-aarch64', success=False,
                                     artifact_run_id='42', artifact_run_attempt=3))
            corrupt = evidence / 'jni-evidence-42-3-windows-x86_64' / 'corrupt.json'
            corrupt.parent.mkdir(parents=True)
            corrupt.write_text('not json')
            args = SimpleNamespace(bundle=bundle, evidence=evidence, destination=root / 'gate.json',
                                   client_combinations='none,create,iris,create-iris')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.dict(os.environ, {'GITHUB_RUN_ID': '42', 'GITHUB_RUN_ATTEMPT': '3'}):
                pipeline.gate(args)
                receipt = json.loads(args.destination.read_text())
                self.assertEqual({'linux-x86_64': 2, 'windows-x86_64': 1, 'macos-aarch64': 1},
                                 {p: r['artifact_run_attempt'] for p, r in receipt['native'].items()})
                old = evidence / 'jni-evidence-42-1-windows-x86_64' / 'evidence.json'
                report = json.loads(old.read_text())
                report['fingerprint'] = 'wrong'
                pipeline.write_json(old, report)
                with self.assertRaisesRegex(ValueError, 'Incomplete verification'):
                    pipeline.gate(args)

    def test_http_get_retries_transient_errors_and_keeps_permanent_semantics(self):
        remote = pipeline.Reposilite('nightly')
        for status in (0, 429, 500, 503, 524):
            with patch.object(remote, 'request', side_effect=[(status, b''), (200, b'body')]) as request, \
                    patch.object(pipeline.time, 'sleep') as sleep:
                self.assertEqual(b'body', remote.get('probe.jar'))
                self.assertEqual(2, request.call_count)
                sleep.assert_called_once()
        for status in (401, 403):
            with patch.object(remote, 'request', return_value=(status, b'')) as request:
                with self.assertRaises(ValueError): remote.get('probe.jar')
                request.assert_called_once()
        with patch.object(remote, 'request', return_value=(404, b'')):
            self.assertIsNone(remote.get('probe.jar'))
        with patch.object(remote, 'request', return_value=(503, b'')) as request, patch.object(pipeline.time, 'sleep'):
            with self.assertRaises(ValueError): remote.get('probe.jar')
            self.assertEqual(4, request.call_count)

    def test_publish_preflight_and_put_readback_recover_and_reuse_identical_files(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            file = root / 'maven/probe.jar'
            file.parent.mkdir(parents=True)
            file.write_bytes(b'fixed-body')
            pipeline.write_json(root / 'manifest.json', {})
            pipeline.write_json(root / 'verification.json', {'success': True,
                                'bundle_sha256': pipeline.digest(root / 'manifest.json')})
            plan = {'version': '1.0.0-nightly-aaaaaaaaaaaa', 'repository': 'nightly', 'source_sha': 'a' * 40}
            manifest = {'library': 'maven/probe.jar', 'files': {'maven/probe.jar': {'sha256': pipeline.digest(file)}}}
            remote = pipeline.Reposilite('nightly')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.object(pipeline, 'Reposilite', return_value=remote), \
                    patch.object(remote, 'request', side_effect=[(503, b''), (200, b'fixed-body'), (200, b'fixed-body')]) as request, \
                    patch.object(pipeline.time, 'sleep'), \
                    patch.dict(os.environ, {'REPOSILITE_NAME': 'fixture', 'REPOSILITE_TOKEN': 'fixture'}):
                pipeline.publish(SimpleNamespace(bundle=root, verification=root / 'verification.json', repository='nightly',
                                                destination=root / 'receipt.json'))
                self.assertTrue(all(call.args[0] == 'GET' for call in request.call_args_list))
                self.assertEqual('reused', json.loads((root / 'receipt.json').read_text())['files']['maven/probe.jar'])
            with patch.object(remote, 'request', side_effect=[(404, b''), (524, b''), (503, b''), (200, b'body')]), \
                    patch.object(pipeline.time, 'sleep'):
                self.assertEqual('uploaded', remote.put('other.jar', b'body'))

    def test_republish_same_version_reuses_fixed_files_and_metadata(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            version = '1.0.0-nightly-aaaaaaaaaaaa'
            base = 'maven/cn/kycraft/lattice/lattice/1.0.0-nightly-aaaaaaaaaaaa'
            jar = f'{base}/lattice-{version}.jar'
            pom = f'{base}/lattice-{version}.pom'
            metadata_path = 'maven/cn/kycraft/lattice/lattice/maven-metadata.xml'
            contents = {jar: b'fixed-jar', pom: b'fixed-pom', metadata_path: metadata(version)}
            files = {}
            stored = {}
            puts = []

            class Handler(BaseHTTPRequestHandler):
                def log_message(self, *args):
                    pass

                def do_GET(self):
                    key = self.path.lstrip('/')
                    if key not in files:
                        self.send_response(404)
                        self.end_headers()
                        return
                    self.send_response(200)
                    self.end_headers()
                    self.wfile.write(files[key])

                def do_PUT(self):
                    key = self.path.lstrip('/')
                    puts.append(key)
                    files[key] = self.rfile.read(int(self.headers['Content-Length']))
                    self.send_response(200)
                    self.end_headers()

            for path, data in contents.items():
                target = root / path
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(data)
            manifest = {'library': jar, 'files': {
                path: {'sha256': pipeline.bytes_digest(data)} for path, data in contents.items()}}
            pipeline.write_json(root / 'manifest.json', manifest)
            pipeline.write_json(root / 'verification.json', {
                'success': True, 'bundle_sha256': pipeline.digest(root / 'manifest.json')})
            plan = {'version': version, 'repository': 'nightly', 'source_sha': 'a' * 40}
            server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
            worker = Thread(target=server.serve_forever, daemon=True)
            worker.start()
            try:
                remote = pipeline.Reposilite('nightly', 'name', 'token')
                remote.base = f'http://127.0.0.1:{server.server_port}/'
                args = SimpleNamespace(bundle=root, verification=root / 'verification.json',
                                       repository='nightly', destination=root / 'receipt.json')
                with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                        patch.object(pipeline, 'Reposilite', return_value=remote), \
                        patch.dict(os.environ, {'REPOSILITE_NAME': 'name', 'REPOSILITE_TOKEN': 'token'}):
                    pipeline.publish(args)
                    receipt = json.loads(args.destination.read_text())
                    self.assertEqual('complete', receipt['status'])
                    self.assertEqual('uploaded', receipt['files'][jar])
                    self.assertEqual('uploaded', receipt['files'][pom])
                    self.assertEqual({path.removeprefix('maven/') for path in contents}, set(files))
                    first_puts = list(puts)
                    stored[metadata_path] = files[metadata_path.removeprefix('maven/')]
                    # A second nightly build regenerates metadata with a new timestamp.
                    rebuilt = metadata(version).replace(b'20261130000000', b'20261201010101')
                    (root / metadata_path).write_bytes(rebuilt)
                    manifest['files'][metadata_path] = {'sha256': pipeline.bytes_digest(rebuilt)}
                    pipeline.write_json(root / 'manifest.json', manifest)
                    pipeline.write_json(root / 'verification.json', {
                        'success': True, 'bundle_sha256': pipeline.digest(root / 'manifest.json')})
                    pipeline.publish(args)
                    receipt = json.loads(args.destination.read_text())
                    self.assertEqual('complete', receipt['status'])
                    self.assertEqual('reused', receipt['files'][jar])
                    self.assertEqual('reused', receipt['files'][pom])
                    self.assertEqual(first_puts, puts)
                    self.assertEqual(stored[metadata_path], files[metadata_path.removeprefix('maven/')])
                    self.assertEqual(metadata(version), files[metadata_path.removeprefix('maven/')])
            finally:
                server.shutdown()
                server.server_close()
                worker.join()

    def test_assembly_updates_checksums_and_rejects_tampering(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            plan = {'source_sha': 'a' * 40, 'version': '1.0.0-beta.3'}
            repository = root / 'repository'
            for group, artifact in pipeline.COORDINATES:
                folder = repository / pipeline.coordinate_path(group, artifact, plan['version'])
                folder.mkdir(parents=True)
                (folder / f'{artifact}-{plan["version"]}.pom').write_text(
                    '<project xmlns="http://maven.apache.org/POM/4.0.0">'
                    f'<version>{plan["version"]}</version></project>')
            jar = repository / pipeline.library_path(plan)
            with ZipFile(jar, 'w') as archive:
                archive.writestr('cn/kycraft/lattice/Lattice.class', b'test-fixture')
                archive.writestr('META-INF/neoforge.mods.toml',
                                 '[[mods]]\nmodId="lattice"\nversion="1.0.0-beta.3"\n')
                for name in ['lattice.mixins.json', 'lattice_create.mixins.json', 'lattice_iris.mixins.json']:
                    archive.writestr(name, '{}')
                for name in RENDERING_ENTRIES:
                    archive.writestr(name, b'fixture')
            Path(str(jar) + '.sha1').write_text('stale-checksum')
            native_artifacts = root / 'native-artifacts'
            for platform, filename in pipeline.PLATFORMS.items():
                native = native_artifacts / f'native-{platform}'
                file = native / 'native' / platform / filename
                file.parent.mkdir(parents=True)
                file.write_bytes(synthetic_native(platform))
                native_hash = pipeline.native_input_hash(platform)
                reused = platform == 'windows-x86_64'
                manifest_extra = {
                    'schema': pipeline.NATIVE_MANIFEST_SCHEMA, 'native_input_hash': native_hash,
                    'fingerprint': native_hash, 'reused': reused,
                }
                if reused:
                    manifest_extra.update(
                        source_run_url=f'https://github.com/{pipeline.source_repository()}/actions/runs/99',
                        source_commit='b' * 40, source_repository=pipeline.source_repository(),
                        source_event='schedule', source_trusted=True,
                        verified_at=pipeline.utc_timestamp(),
                    )
                pipeline.write_json(native / 'native-manifest.json',
                                    dict(plan, platform=platform, sha256=pipeline.digest(file),
                                         **manifest_extra))
            args = SimpleNamespace(plan='unused', destination=root / 'bundle',
                                   repository=repository, natives=[native_artifacts])
            with patch.object(pipeline, 'read_plan', return_value=plan):
                pipeline.assemble(args)
                pipeline.verify_bundle(args.destination)
                final = args.destination / 'maven' / pipeline.library_path(plan)
                self.assertEqual(hashlib.sha1(final.read_bytes()).hexdigest(),
                                 Path(str(final) + '.sha1').read_text())
                self.assertEqual(final.read_bytes(),
                                 (args.destination / 'downloads/lattice-1.0.0-beta.3-all.jar').read_bytes())
                bundle_manifest = json.loads((args.destination / 'manifest.json').read_text())
                self.assertTrue(bundle_manifest['natives']['windows-x86_64']['reused'])
                self.assertFalse(bundle_manifest['natives']['linux-x86_64']['reused'])
                self.assertEqual(f'https://github.com/{pipeline.source_repository()}/actions/runs/99',
                                 bundle_manifest['natives']['windows-x86_64']['source_run_url'])
                second = root / 'second-bundle'
                with patch.dict(os.environ, {'GITHUB_RUN_ID': '100', 'GITHUB_RUN_ATTEMPT': '2'}):
                    pipeline.assemble(SimpleNamespace(**dict(vars(args), destination=second)))
                fixed = [p for p in (args.destination / 'maven').rglob('*') if p.is_file()]
                for file in fixed:
                    self.assertEqual(file.read_bytes(), (second / 'maven' / file.relative_to(args.destination / 'maven')).read_bytes())
                pipeline.assemble(args)
                pipeline.verify_bundle(args.destination)
                with ZipFile(final) as archive:
                    self.assertEqual(sorted(archive.namelist()), archive.namelist())
                    self.assertTrue(all(info.date_time == (1980, 1, 1, 0, 0, 0) for info in archive.infolist()))
                final.write_bytes(b'corrupted-after-verification')
                with self.assertRaises(ValueError):
                    pipeline.verify_bundle(args.destination)

    def test_metadata_preserves_history_and_does_not_downgrade_latest(self):
        old = metadata('1.0.1-release')
        merged = pipeline.merge_metadata(old, metadata('1.0.0-release'))
        root = ET.fromstring(merged)
        self.assertEqual('1.0.1-release', root.findtext('versioning/latest'))
        self.assertEqual(['1.0.1-release', '1.0.0-release'],
                         [n.text for n in root.findall('versioning/versions/version')])
        self.assertEqual(merged, pipeline.merge_metadata(merged, metadata('1.0.0-release')))
        rebuilt = metadata('1.0.1-release').replace(b'20261130000000', b'20261231000000')
        self.assertEqual(merged, pipeline.merge_metadata(merged, rebuilt))
        self.assertGreater(pipeline.version_key('1.0.0-beta.10'), pipeline.version_key('1.0.0-beta.9'))

    def test_metadata_rejects_another_coordinate(self):
        with self.assertRaises(ValueError):
            pipeline.merge_metadata(metadata('1.0.0-beta.1'),
                                    metadata('1.0.0-beta.2').replace(b'<artifactId>lattice<', b'<artifactId>other<'))

    def test_only_main_library_uses_a_branded_coordinate(self):
        self.assertEqual({
            'library': 'lattice',
            'inject': 'inject',
            'utils': 'utils',
            'resource-compiler': 'resource-compiler',
            'shader': 'shader',
        }, pipeline.LIB_LATTICE_ARTIFACTS)
        plan = {'source_sha': 'a' * 40, 'version': '1.0.0-nightly-abcdef123456'}
        self.assertEqual(
            'cn/kycraft/lattice/lattice/1.0.0-nightly-abcdef123456/'
            'lattice-1.0.0-nightly-abcdef123456.jar',
            pipeline.library_path(plan))
        self.assertIn('-PlatticeSourceSha=' + plan['source_sha'], pipeline.properties(
            dict(plan, channel='nightly', serial='1', build_id='105.1-abcdef123456')))

    def test_channels_use_current_repository_slugs(self):
        self.assertEqual({
            'nightly': 'nightly',
            'alpha': 'snapshots',
            'beta': 'snapshots',
            'rc': 'snapshots',
            'internal': 'internal',
            'release': 'releases',
        }, pipeline.REPOSITORIES)

    def test_repository_client_uses_maven_route(self):
        self.assertEqual(
            'https://maven.kycraft.cn/maven/nightly/',
            pipeline.Reposilite('nightly').base,
        )

    def test_server_owned_checksum_sidecars_are_identified(self):
        for suffix in ('.md5', '.sha1', '.sha256', '.sha512'):
            self.assertTrue(pipeline.checksum_sidecar(f'artifact.jar{suffix}'))
        self.assertFalse(pipeline.checksum_sidecar('artifact.jar'))
        self.assertFalse(pipeline.checksum_sidecar('artifact.pom'))

    def test_http_upload_resume_conflict_and_timeout(self):
        files, puts = {}, []

        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *args):
                pass

            def do_GET(self):
                if self.path not in files:
                    self.send_response(404)
                    self.end_headers()
                    return
                self.send_response(200)
                self.end_headers()
                self.wfile.write(files[self.path])

            def do_PUT(self):
                self.assert_header = self.headers.get('Authorization') is not None
                puts.append(self.path)
                if self.path in files:
                    self.send_response(409)
                else:
                    files[self.path] = self.rfile.read(int(self.headers['Content-Length']))
                    self.send_response(200)
                self.end_headers()

        server = ThreadingHTTPServer(('127.0.0.1', 0), Handler)
        worker = Thread(target=server.serve_forever, daemon=True)
        worker.start()
        try:
            remote = pipeline.Reposilite('nightly', 'test-name', 'synthetic-test-value')
            remote.base = f'http://127.0.0.1:{server.server_port}/'
            self.assertEqual('uploaded', remote.put('lib/test.jar', b'fixed-binary'))
            self.assertEqual('reused', remote.put('lib/test.jar', b'fixed-binary'))
            self.assertEqual(['lib/test.jar'], [p.lstrip('/') for p in puts])
            with self.assertRaises(ValueError):
                remote.put('lib/test.jar', b'conflicting-binary')
            # A timeout after the server stored a file must not cause a second upload.
            request = remote.request

            def timeout(method, path, data=None, checksums=False):
                status, result = request(method, path, data, checksums)
                return (0, b'') if method == 'PUT' else (status, result)

            with patch.object(remote, 'request', side_effect=timeout):
                self.assertEqual('uploaded', remote.put('lib/timeout.jar', b'complete-after-timeout'))
            self.assertEqual(2, len(puts))
            # Cloudflare can report an origin timeout after the PUT was stored.
            def gateway_timeout(method, path, data=None, checksums=False):
                status, result = request(method, path, data, checksums)
                return (524, b'') if method == 'PUT' else (status, result)

            with patch.object(remote, 'request', side_effect=gateway_timeout):
                self.assertEqual('uploaded', remote.put('lib/gateway.jar', b'stored-before-524'))
            self.assertEqual(3, len(puts))
        finally:
            server.shutdown()
            server.server_close()
            worker.join()

    def test_gate_rejects_evidence_for_different_binary(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / 'manifest.json').write_text('{}')
            evidence = root / 'evidence'
            evidence.mkdir()
            pipeline.write_json(evidence / 'consumer.json', {
                'check': 'consumer', 'success': True, 'source_sha': 'a' * 40,
                'version': '1.0.0-beta.3', 'bundle_sha256': 'wrong-binary'})
            args = type('Args', (), {'bundle': root, 'evidence': evidence,
                                    'destination': root / 'verified.json',
                                    'client_combinations': 'none,create,iris,create-iris'})()
            with patch.object(pipeline, 'verify_bundle', return_value=({'source_sha': 'a' * 40,
                                                                       'version': '1.0.0-beta.3'}, {})):
                with self.assertRaises(ValueError):
                    pipeline.gate(args)
            self.assertFalse((root / 'verified.json').exists())

    def test_client_check_uses_process_result_without_evidence_artifact(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            fixture = root / '.github/ci/fixtures/client'
            result = fixture / 'run/result.json'
            result.parent.mkdir(parents=True)
            plan = {'source_sha': 'a' * 40, 'version': '1.0.0-beta.3'}

            def run_client(*args, **kwargs):
                pipeline.write_json(result, {
                    'success': True, 'compat': 'create',
                    'renderer': 'test-renderer', 'gl': '4.5'})

            with patch.object(pipeline, 'ROOT', root), \
                    patch.object(pipeline, 'verify_bundle', return_value=(plan, {'library': 'test.jar'})), \
                    patch.object(pipeline, 'gradle', side_effect=run_client):
                pipeline.client_check(SimpleNamespace(compat='create', bundle=root))

            self.assertFalse((root / 'evidence-client-create.json').exists())

    def test_gate_records_client_matrix_success_without_client_artifacts(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            manifest = root / 'manifest.json'
            manifest.write_text('{}')
            evidence = root / 'evidence'
            evidence.mkdir()
            plan = {'source_sha': 'a' * 40, 'version': '1.0.0-beta.3'}
            common = {
                'success': True,
                'source_sha': plan['source_sha'],
                'version': plan['version'],
                'bundle_sha256': pipeline.digest(manifest),
            }
            for check in ['consumer', *[f'native:{platform}' for platform in pipeline.PLATFORMS]]:
                pipeline.write_json(evidence / f'{check.replace(":", "-")}.json',
                                    dict(common, check=check))
            args = SimpleNamespace(
                bundle=root,
                evidence=evidence,
                destination=root / 'verification.json',
                client_combinations='none,create,iris,create-iris',
            )
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, {})):
                with self.assertRaises(ValueError):
                    pipeline.gate(SimpleNamespace(**dict(vars(args), client_combinations='none,create,iris')))
                pipeline.gate(args)
            result = json.loads((root / 'verification.json').read_text())
            self.assertEqual({
                'client:create', 'client:create-iris', 'client:iris', 'client:none',
                'consumer', 'native:linux-x86_64', 'native:macos-aarch64',
                'native:windows-x86_64',
            }, set(result['checks']))

    def test_native_input_hash_stability_sensitivity_and_exclusions(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            base = create_native_source_tree(root)
            probe_dir = create_probe_tree(root)
            linux = pipeline.native_input_hash('linux-x86_64', root)
            self.assertEqual(linux, pipeline.native_input_hash('linux-x86_64', root))
            self.assertNotEqual(linux, pipeline.native_input_hash('macos-aarch64', root))
            self.assertNotEqual(linux, pipeline.native_input_hash('windows-x86_64', root))
            for relative in ['lattice_box3d_jni.c', 'CMakeLists.txt', 'box3d/CMakeLists.txt',
                             'box3d/src/CMakeLists.txt', 'box3d/src/core.c', 'box3d/src/core.h',
                             'box3d/src/wide.inl', 'box3d/include/box3d/box3d.h']:
                path = base / relative
                original = path.read_bytes()
                path.write_bytes(original + b'changed')
                self.assertNotEqual(linux, pipeline.native_input_hash('linux-x86_64', root), relative)
                path.write_bytes(original)
            for relative in ['README.md', 'BOX3D_SOURCES.json', 'box3d/LICENSE']:
                path = base / relative
                path.write_text('changed')
                self.assertEqual(linux, pipeline.native_input_hash('linux-x86_64', root), relative)
            build_script = root / 'modules/modelling/build.gradle'
            original_script = build_script.read_text()
            for change in [original_script.replace('Release', 'Debug'),
                           original_script.replace('args ', 'args "-DCMAKE_C_FLAGS=-DNEW_DEFINE", '),
                           original_script.replace('linux-x86_64', 'custom-classifier')]:
                build_script.write_text(change)
                self.assertNotEqual(linux, pipeline.native_input_hash('linux-x86_64', root))
            build_script.write_text(original_script + '// unrelated publishing comment\n')
            self.assertEqual(linux, pipeline.native_input_hash('linux-x86_64', root))
            build_script.write_bytes(original_script.encode().replace(b'\n', b'\r\n'))
            self.assertEqual(linux, pipeline.native_input_hash('linux-x86_64', root))
            build_script.write_text(original_script)
            # CRLF/LF checkout differences must not change the fingerprint.
            core = base / 'box3d/src/core.c'
            original = core.read_bytes()
            core.write_bytes(original.replace(b'\n', b'\r\n'))
            self.assertEqual(linux, pipeline.native_input_hash('linux-x86_64', root))
            core.write_bytes(original)
            probe_hash = pipeline.probe_fingerprint(root)
            self.assertEqual(probe_hash, pipeline.probe_fingerprint(root))
            (probe_dir / 'build').mkdir()
            (probe_dir / 'build/ignored.txt').write_text('ignored')
            self.assertEqual(probe_hash, pipeline.probe_fingerprint(root))
            (probe_dir / 'build.gradle').write_text("plugins { id 'java' }\n")
            self.assertNotEqual(probe_hash, pipeline.probe_fingerprint(root))
            self.assertTrue(pipeline.native_cache_key('linux-x86_64').startswith(
                'lattice-native-linux-x86_64-v1-'))
            self.assertTrue(pipeline.native_cache_key('windows-x86_64').startswith(
                'lattice-native-windows-x86_64-v2-'))
            self.assertEqual(64, len(pipeline.native_cache_key('linux-x86_64').rsplit('-', 1)[1]))
            self.assertEqual(64, len(pipeline.native_cache_key('windows-x86_64').rsplit('-', 1)[1]))

    def test_evidence_fingerprint_stability_and_sensitivity(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            probe = create_probe_tree(root)
            jar = write_bundle_jar(root / 'library.jar')
            base = pipeline.evidence_fingerprint('linux-x86_64', jar, root)
            self.assertEqual(base, pipeline.evidence_fingerprint('linux-x86_64', jar, root))
            self.assertNotEqual(base, pipeline.evidence_fingerprint('macos-aarch64', jar, root))
            self.assertNotEqual(base, pipeline.evidence_fingerprint('windows-x86_64', jar, root))
            natives = {p: synthetic_native(p) for p in pipeline.PLATFORMS}
            natives['linux-x86_64'] = synthetic_native('linux-x86_64') + b'extra'
            write_bundle_jar(jar, natives=natives)
            changed_native = pipeline.evidence_fingerprint('linux-x86_64', jar, root)
            self.assertNotEqual(base, changed_native)
            write_bundle_jar(jar)
            bindings = {name: b'class:' + name.encode() for name in pipeline.EVIDENCE_BINDING_CLASSES}
            bindings[pipeline.EVIDENCE_BINDING_CLASSES[0]] += b'changed'
            write_bundle_jar(jar, bindings=bindings)
            self.assertNotEqual(base, pipeline.evidence_fingerprint('linux-x86_64', jar, root))
            write_bundle_jar(jar)
            (probe / 'src/main/java/probe/NativeProbe.java').write_text('class Other {}\n')
            self.assertNotEqual(base, pipeline.evidence_fingerprint('linux-x86_64', jar, root))
            with patch.object(pipeline, 'VERIFICATION_VERSION', pipeline.VERIFICATION_VERSION + 1):
                self.assertNotEqual(base, pipeline.evidence_fingerprint('linux-x86_64', jar, root))
            self.assertTrue(pipeline.evidence_cache_key('macos-aarch64', base).startswith(
                'lattice-evidence-macos-aarch64-v1-'))
            self.assertTrue(pipeline.evidence_cache_key('linux-x86_64', base).startswith(
                'lattice-evidence-linux-x86_64-v1-'))
            self.assertTrue(pipeline.evidence_cache_key('windows-x86_64', base).startswith(
                'lattice-evidence-windows-x86_64-v2-'))

    def test_native_restore_validates_manifest_and_reuses_provenance(self):
        platform = 'linux-x86_64'
        fingerprint = pipeline.native_input_hash(platform)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            cache = root / 'cache' / platform
            data = synthetic_native(platform)
            file = cache / 'native' / platform / pipeline.PLATFORMS[platform]
            file.parent.mkdir(parents=True)
            file.write_bytes(data)
            manifest = {
                'schema': pipeline.NATIVE_MANIFEST_SCHEMA, 'platform': platform,
                'source_sha': 'a' * 40, 'version': '1.0.0-nightly-aaaaaaaaaaaa',
                'sha256': pipeline.bytes_digest(data), 'native_input_hash': fingerprint,
                'fingerprint': fingerprint, 'reused': False, 'source_commit': 'a' * 40,
                'source_run_url': f'https://github.com/{pipeline.source_repository()}/actions/runs/7',
                'source_repository': pipeline.source_repository(),
                'source_event': 'workflow_dispatch', 'source_trusted': True,
                'verified_at': pipeline.utc_timestamp(),
            }
            manifest_path = cache / 'native-manifest.json'
            pipeline.write_json(manifest_path, manifest)
            restored = pipeline.restore_native_platform(platform, cache, root / 'out')
            self.assertTrue(restored['reused'])
            self.assertEqual(fingerprint, restored['native_input_hash'])
            self.assertEqual(fingerprint, restored['fingerprint'])
            self.assertEqual(manifest['source_run_url'], restored['source_run_url'])
            self.assertEqual(manifest['source_commit'], restored['source_commit'])
            self.assertEqual(manifest['verified_at'], restored['verified_at'])
            target = root / 'out' / platform / 'native' / platform / pipeline.PLATFORMS[platform]
            self.assertEqual(data, target.read_bytes())
            for mutate in [
                lambda m: m.update(native_input_hash='0' * 64),
                lambda m: m.update(source_trusted=False),
                lambda m: m.update(source_event='pull_request'),
                lambda m: m.pop('source_run_url'),
                lambda m: m.update(source_run_url='https://example.com/run'),
            ]:
                candidate = json.loads(json.dumps(manifest))
                mutate(candidate)
                pipeline.write_json(manifest_path, candidate)
                with self.assertRaises(ValueError):
                    pipeline.restore_native_platform(platform, cache, root / 'out2')
            pipeline.write_json(manifest_path, manifest)
            file.write_bytes(data + b'tamper')
            with self.assertRaises(ValueError):
                pipeline.restore_native_platform(platform, cache, root / 'out3')

    def test_native_restore_outputs_missed_platforms_json(self):
        platform = 'linux-x86_64'
        fingerprint = pipeline.native_input_hash(platform)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            cache = root / 'cache' / platform
            data = synthetic_native(platform)
            file = cache / 'native' / platform / pipeline.PLATFORMS[platform]
            file.parent.mkdir(parents=True)
            file.write_bytes(data)
            pipeline.write_json(cache / 'native-manifest.json', {
                'schema': pipeline.NATIVE_MANIFEST_SCHEMA, 'platform': platform,
                'sha256': pipeline.bytes_digest(data), 'native_input_hash': fingerprint,
                'fingerprint': fingerprint, 'reused': False, 'source_commit': 'a' * 40,
                'source_run_url': f'https://github.com/{pipeline.source_repository()}/actions/runs/7',
                'source_repository': pipeline.source_repository(),
                'source_event': 'schedule', 'source_trusted': True,
                'verified_at': pipeline.utc_timestamp(), 'source_sha': 'a' * 40,
                'version': '1.0.0-nightly-aaaaaaaaaaaa',
            })
            output_file = root / 'github-output.txt'
            args = SimpleNamespace(destination=str(root / 'restored'), cache_root=str(root / 'cache'),
                                   hits='linux-x86_64=true,windows-x86_64=false,macos-aarch64=false',
                                   trusted='true')
            with patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                         'GITHUB_EVENT_NAME': 'workflow_dispatch'}):
                pipeline.native_restore(args)
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual('true', values['hit_linux_x86_64'])
            self.assertEqual('false', values['hit_windows_x86_64'])
            self.assertEqual(['windows-x86_64', 'macos-aarch64'], json.loads(values['missed_platforms']))
            self.assertEqual(['windows-x86_64', 'macos-aarch64'],
                             json.loads((root / 'restored/missed-platforms.json').read_text()))
            # Untrusted runs ignore cache hits entirely.
            output_file.unlink()
            args.trusted = 'false'
            with patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                         'GITHUB_EVENT_NAME': 'workflow_dispatch'}):
                pipeline.native_restore(args)
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual(['linux-x86_64', 'windows-x86_64', 'macos-aarch64'],
                             json.loads(values['missed_platforms']))

    def test_native_keys_json_schema(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            output_file = root / 'github-output.txt'
            destination = root / 'native-keys.json'
            args = SimpleNamespace(destination=str(destination))
            with patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file)}):
                pipeline.native_keys(args)
            result = json.loads(destination.read_text())
            self.assertEqual(pipeline.NATIVE_MANIFEST_SCHEMA, result['schema'])
            self.assertEqual(set(pipeline.PLATFORMS), set(result['natives']))
            for platform, entry in result['natives'].items():
                self.assertEqual(64, len(entry['native_input_hash']))
                version = 'v2' if platform == 'windows-x86_64' else 'v1'
                self.assertEqual(f'lattice-native-{platform}-{version}-{entry["native_input_hash"]}', entry['key'])
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual(result['natives']['linux-x86_64']['key'], values['key_linux_x86_64'])

    def test_evidence_restore_emits_reused_evidence_and_misses(self):
        bundle = None
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle = root / 'bundle'
            bundle.mkdir()
            (bundle / 'manifest.json').write_text('{}')
            jar = write_bundle_jar(bundle / 'library.jar')
            plan = {'source_sha': 'a' * 40, 'version': '1.0.0-nightly-aaaaaaaaaaaa'}
            manifest = {'library': 'library.jar'}
            platform = 'linux-x86_64'
            fingerprint = pipeline.evidence_fingerprint(platform, jar)
            cached = {
                'check': f'native:{platform}', 'success': True,
                'schema': pipeline.VERIFICATION_SCHEMA,
                'verification_version': pipeline.VERIFICATION_VERSION,
                'fingerprint': fingerprint,
                'library_sha256': pipeline.jar_native_sha256(jar, platform),
                'bundle_sha256': 'c' * 64,
                'source_run_url': f'https://github.com/{pipeline.source_repository()}/actions/runs/42',
                'source_commit': 'b' * 40,
                'source_repository': pipeline.source_repository(),
                'source_event': 'schedule', 'source_trusted': True,
                'verified_at': pipeline.utc_timestamp(),
            }
            cache = root / 'cache'
            pipeline.write_json(cache / platform / 'evidence.json', cached)
            output_file = root / 'github-output.txt'
            args = SimpleNamespace(bundle=str(bundle), cache_root=str(cache),
                                   hits='linux-x86_64=true,windows-x86_64=true,macos-aarch64=false',
                                   trusted='true', destination=str(root / 'reused'))
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                            'GITHUB_EVENT_NAME': 'workflow_dispatch'}):
                pipeline.evidence_restore(args)
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual('true', values['hit_linux_x86_64'])
            self.assertEqual('false', values['hit_windows_x86_64'])
            self.assertEqual(['windows-x86_64', 'macos-aarch64'], json.loads(values['missed_platforms']))
            reused = json.loads((root / 'reused' / platform /
                                 f'jni-evidence-{platform}.json').read_text())
            self.assertEqual('reused', reused['mode'])
            self.assertTrue(reused['success'])
            self.assertEqual(fingerprint, reused['fingerprint'])
            self.assertEqual(cached['library_sha256'], reused['library_sha256'])
            self.assertEqual(cached['source_run_url'], reused['source_run_url'])
            self.assertEqual(cached['source_commit'], reused['source_commit'])
            self.assertEqual(cached['verified_at'], reused['verified_at'])
            # Expired cached evidence is treated as a miss.
            expired = dict(cached)
            expired['verified_at'] = pipeline.utc_timestamp(
                pipeline.utc_now() - timedelta(days=31))
            pipeline.write_json(cache / platform / 'evidence.json', expired)
            output_file.unlink()
            args.destination = str(root / 'reused-expired')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)), \
                    patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file),
                                            'GITHUB_EVENT_NAME': 'workflow_dispatch'}):
                pipeline.evidence_restore(args)
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual(['linux-x86_64', 'windows-x86_64', 'macos-aarch64'],
                             json.loads(values['missed_platforms']))

    def _gate_bundle(self, root):
        bundle = root / 'bundle'
        bundle.mkdir()
        (bundle / 'manifest.json').write_text('{}')
        natives = {p: synthetic_native(p) for p in pipeline.PLATFORMS}
        jar = write_bundle_jar(bundle / 'library.jar', natives=natives)
        plan = {'source_sha': 'a' * 40, 'version': '1.0.0-nightly-aaaaaaaaaaaa'}
        manifest = {'library': 'library.jar'}
        return bundle, jar, plan, manifest, natives

    def _reused_evidence(self, platform, jar, natives, **overrides):
        record = {
            'check': f'native:{platform}', 'mode': 'reused', 'success': True,
            'schema': pipeline.VERIFICATION_SCHEMA,
            'verification_version': pipeline.VERIFICATION_VERSION,
            'fingerprint': pipeline.evidence_fingerprint(platform, jar),
            'library_sha256': pipeline.bytes_digest(natives[platform]),
            'source_run_url': f'https://github.com/{pipeline.source_repository()}/actions/runs/321',
            'source_commit': 'b' * 40, 'source_repository': pipeline.source_repository(),
            'source_event': 'schedule', 'source_trusted': True,
            'verified_at': pipeline.utc_timestamp(),
        }
        record.update(overrides)
        return record

    def _write_gate_evidence(self, root, bundle, jar, plan, natives, mode):
        evidence = root / 'evidence'
        evidence.mkdir(exist_ok=True)
        for file in evidence.glob('*.json'):
            file.unlink()
        bundle_digest = pipeline.digest(bundle / 'manifest.json')
        common = {
            'success': True, 'source_sha': plan['source_sha'],
            'version': plan['version'], 'bundle_sha256': bundle_digest,
        }
        pipeline.write_json(evidence / 'consumer.json', dict(common, check='consumer'))
        if mode == 'fresh':
            for platform in pipeline.PLATFORMS:
                pipeline.write_json(evidence / f'native-{platform}.json',
                                    dict(common, check=f'native:{platform}',
                                         fingerprint=pipeline.evidence_fingerprint(platform, jar),
                                         library_sha256=pipeline.bytes_digest(natives[platform]),
                                         source_run_url='https://github.com/example/run/1'))
        else:
            for platform in pipeline.PLATFORMS:
                pipeline.write_json(evidence / f'native-{platform}.json',
                                    self._reused_evidence(platform, jar, natives))
        return evidence, common

    def test_gate_accepts_fresh_and_reused_with_receipt(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle, jar, plan, manifest, natives = self._gate_bundle(root)
            fresh_evidence, _ = self._write_gate_evidence(root, bundle, jar, plan, natives, 'fresh')
            fresh_args = SimpleNamespace(bundle=bundle, evidence=fresh_evidence,
                                         destination=root / 'fresh.json',
                                         client_combinations='none,create,iris,create-iris')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)):
                pipeline.gate(fresh_args)
            fresh = json.loads(fresh_args.destination.read_text())
            self.assertTrue(fresh['success'])
            self.assertEqual({p: 'fresh' for p in pipeline.PLATFORMS},
                             {p: v['mode'] for p, v in fresh['native'].items()})
            for value in fresh['native'].values():
                self.assertEqual(64, len(value['fingerprint']))

            reused_evidence, _ = self._write_gate_evidence(root, bundle, jar, plan, natives, 'reused')
            reused_args = SimpleNamespace(bundle=bundle, evidence=reused_evidence,
                                          destination=root / 'reused.json',
                                          client_combinations='none,create,iris,create-iris')
            with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)):
                pipeline.gate(reused_args)
            reused = json.loads(reused_args.destination.read_text())
            self.assertTrue(reused['success'])
            self.assertEqual({p: 'reused' for p in pipeline.PLATFORMS},
                             {p: v['mode'] for p, v in reused['native'].items()})
            for value in reused['native'].values():
                self.assertEqual(64, len(value['fingerprint']))
                self.assertIn('/actions/runs/321', value['source_run_url'])
                self.assertGreaterEqual(value['age_seconds'], 0)

    def test_gate_rejects_invalid_reused_evidence(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            bundle, jar, plan, manifest, natives = self._gate_bundle(root)
            for platform in pipeline.PLATFORMS:
                record = self._reused_evidence(platform, jar, natives)
                cases = {
                    'fingerprint': dict(fingerprint='0' * 64),
                    'library': dict(library_sha256='0' * 64),
                    'missing': {key: value for key, value in record.items() if key != 'source_run_url'},
                    'untrusted': dict(source_trusted=False),
                    'untrusted_event': dict(source_event='pull_request'),
                    'wrong_repo': dict(source_repository='attacker/fork'),
                    'expired': dict(verified_at=pipeline.utc_timestamp(
                        pipeline.utc_now() - timedelta(days=31))),
                    'schema': dict(schema=pipeline.VERIFICATION_SCHEMA + 1),
                    'version': dict(verification_version=pipeline.VERIFICATION_VERSION + 1),
                    'success': dict(success=False),
                }
                for name, override in cases.items():
                    evidence = root / f'evidence-{platform}-{name}'
                    evidence.mkdir()
                    common = {
                        'success': True, 'source_sha': plan['source_sha'],
                        'version': plan['version'],
                        'bundle_sha256': pipeline.digest(bundle / 'manifest.json'),
                    }
                    for other in pipeline.PLATFORMS:
                        if other != platform:
                            candidate = self._reused_evidence(other, jar, natives)
                        elif name == 'missing':
                            candidate = {key: value for key, value in record.items()
                                         if key != 'source_run_url'}
                        else:
                            candidate = dict(record, **override)
                        pipeline.write_json(evidence / f'native-{other}.json', candidate)
                    pipeline.write_json(evidence / 'consumer.json', dict(common, check='consumer'))
                    args = SimpleNamespace(bundle=bundle, evidence=evidence,
                                           destination=root / f'rejected-{platform}-{name}.json',
                                           client_combinations='none,create,iris,create-iris')
                    with patch.object(pipeline, 'verify_bundle', return_value=(plan, manifest)):
                        with self.assertRaises(ValueError, msg=f'{platform}:{name}'):
                            pipeline.gate(args)
                    self.assertFalse(args.destination.exists())

    def test_evidence_keys_json_schema(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            jar = write_bundle_jar(root / 'library.jar')
            output_file = root / 'github-output.txt'
            destination = root / 'evidence-keys.json'
            args = SimpleNamespace(bundle=str(root), destination=str(destination))
            with patch.object(pipeline, 'verify_bundle',
                              return_value=({'source_sha': 'a' * 40, 'version': '1.0.0-nightly-aaaaaaaaaaaa'},
                                            {'library': 'library.jar'})), \
                    patch.dict(os.environ, {'GITHUB_OUTPUT': str(output_file)}):
                pipeline.evidence_keys(args)
            result = json.loads(destination.read_text())
            self.assertEqual(pipeline.VERIFICATION_SCHEMA, result['schema'])
            self.assertEqual(pipeline.VERIFICATION_VERSION, result['verification_version'])
            self.assertEqual(set(pipeline.PLATFORMS), set(result['evidence']))
            for platform, entry in result['evidence'].items():
                self.assertEqual(pipeline.evidence_fingerprint(platform, jar), entry['fingerprint'])
                version = 'v2' if platform == 'windows-x86_64' else 'v1'
                self.assertEqual(f'lattice-evidence-{platform}-{version}-{entry["fingerprint"]}', entry['key'])
            values = dict(line.split('=', 1) for line in output_file.read_text().splitlines())
            self.assertEqual(result['evidence']['macos-aarch64']['key'], values['key_macos_aarch64'])

    def test_static_native_binary_validation(self):
        for platform in pipeline.PLATFORMS:
            pipeline.validate_native_binary(platform, synthetic_native(platform))
            with self.assertRaises(ValueError):
                pipeline.validate_native_binary(platform, b'')
            with self.assertRaises(ValueError):
                pipeline.validate_native_binary(platform, b'not-a-library-with-symbol')
        with self.assertRaises(ValueError):
            pipeline.validate_native_binary('linux-x86_64', synthetic_native('macos-aarch64'))
        with self.assertRaises(ValueError):
            pipeline.validate_native_binary('macos-aarch64', synthetic_native('linux-x86_64'))
        with self.assertRaises(ValueError):
            pipeline.validate_native_binary('windows-x86_64', synthetic_native('linux-x86_64'))
        # Architecture mismatch is rejected even when the outer container matches.
        linux = bytearray(synthetic_native('linux-x86_64'))
        struct.pack_into('<H', linux, 18, 183)
        with self.assertRaises(ValueError):
            pipeline.validate_native_binary('linux-x86_64', bytes(linux))


    def test_windows_cache_cross_os_wiring(self):
        root = Path(__file__).resolve().parents[2]
        prepare = (root / '.github/workflows/reuse-prepare.yml').read_text()
        jni_cache = (root / '.github/workflows/reuse-jni-cache.yml').read_text()
        native_build = (root / '.github/workflows/reuse-native-build.yml').read_text()
        native_check = (root / '.github/workflows/reuse-native-check.yml').read_text()
        # Only the Windows restore steps opt into cross-OS archives.
        self.assertEqual(1, prepare.count('enableCrossOsArchive: true'))
        self.assertIn('key_windows_x86_64', prepare.split('enableCrossOsArchive: true')[0])
        self.assertEqual(1, jni_cache.count('enableCrossOsArchive: true'))
        self.assertIn('key_windows_x86_64', jni_cache.split('enableCrossOsArchive: true')[0])
        # Save steps enable it conditionally for Windows.
        self.assertIn("enableCrossOsArchive: ${{ inputs.platform == 'windows-x86_64' }}", native_build)
        self.assertIn("enableCrossOsArchive: ${{ inputs.platform == 'windows-x86_64' }}", native_check)
        # Windows keys are bumped to v2; Linux/macOS stay on v1.
        self.assertTrue(pipeline.native_cache_key('linux-x86_64').startswith('lattice-native-linux-x86_64-v1-'))
        self.assertTrue(pipeline.native_cache_key('macos-aarch64').startswith('lattice-native-macos-aarch64-v1-'))
        self.assertTrue(pipeline.native_cache_key('windows-x86_64').startswith('lattice-native-windows-x86_64-v2-'))
        self.assertTrue(pipeline.evidence_cache_key('windows-x86_64', 'a' * 64).startswith('lattice-evidence-windows-x86_64-v2-'))

    def test_run_retries_transient_download_failure_then_succeeds(self):
        outputs = [
            (1, "Could not GET 'https://repo.maven.apache.org/x.jar'. Received status code 429 from server: Too Many Requests\n"),
            (0, 'BUILD SUCCESSFUL\n'),
        ]
        with patch.object(pipeline, '_execute', side_effect=outputs) as execute, \
                patch.object(pipeline, 'time') as clock:
            pipeline.run(['gradlew', 'build'])
        self.assertEqual(2, execute.call_count)
        self.assertEqual(1, clock.sleep.call_count)

    def test_run_does_not_retry_ordinary_failure(self):
        with patch.object(pipeline, '_execute', return_value=(1, 'Compilation failed: error: cannot find symbol\n')) as execute, \
                patch.object(pipeline, 'time') as clock:
            with self.assertRaises(Exception):
                pipeline.gradle(['build'])
        self.assertEqual(1, execute.call_count)
        self.assertEqual(0, clock.sleep.call_count)

    def test_run_raises_when_transient_retries_are_exhausted(self):
        failure = (1, "Could not download Maven artifact: Connection reset\n")
        with patch.object(pipeline, '_execute', return_value=failure) as execute, \
                patch.object(pipeline, 'time') as clock:
            with self.assertRaises(Exception):
                pipeline.gradle(['build'])
        self.assertEqual(pipeline.GRADLE_ATTEMPTS, execute.call_count)
        self.assertEqual(pipeline.GRADLE_ATTEMPTS - 1, clock.sleep.call_count)

    def test_run_never_retries_test_or_compile_failures_with_network_words(self):
        cases = [
            'AssertionError: timed out waiting for test server',
            'AssertionError: Could not download fixture: connection reset',
            'Could not resolve org.example:tls-library:429.0: artifact not found',
            'Compilation failed: Could not resolve test fixture: connection reset',
            "Could not GET 'https://repo.maven.apache.org/recovered.jar': status code 429\n"
            "FAILURE: Build failed with an exception.\n* What went wrong:\nExecution failed for task ':test'.\n"
            '> There were failing tests: Could not download test fixture: status code 503\n* Try:\n',
        ]
        for output in cases:
            with patch.object(pipeline, '_execute', return_value=(1, output)) as execute, patch.object(pipeline, 'time') as clock:
                with self.assertRaises(Exception):
                    pipeline.run(['gradlew', 'test'])
                self.assertEqual(1, execute.call_count)
                clock.sleep.assert_not_called()

    def test_dependency_resolution_on_a_test_task_still_retries(self):
        output = "FAILURE: Build failed with an exception.\n* What went wrong:\nExecution failed for task ':test'.\n" \
                 "> Could not resolve all files for configuration ':testRuntimeClasspath'.\n" \
                 "> Could not GET 'https://repo.maven.apache.org/library.jar': status code 429\n* Try:\n"
        with patch.object(pipeline, '_execute', side_effect=[(1, output), (0, 'BUILD SUCCESSFUL')]) as execute, \
                patch.object(pipeline.time, 'sleep'):
            pipeline.run(['gradlew', 'test'])
            self.assertEqual(2, execute.call_count)


    def test_setup_lattice_mirror_covers_plugin_portal_and_testkit(self):
        root = Path(__file__).resolve().parents[2]
        action = (root / '.github/actions/setup-lattice/action.yml').read_text()
        mirror = (root / '.github/ci/maven-mirror.gradle').read_text()
        self.assertIn("uri.host == 'plugins.gradle.org'", mirror)
        self.assertIn('gradle.beforeSettings', mirror)
        self.assertIn('gradle.beforeProject', mirror)
        self.assertIn('repos.toList().indexOf(repo)', mirror)
        self.assertNotIn('repos.add(0, mirror)', mirror)
        self.assertIn('repositoryDescriptorCopy', mirror)
        self.assertIn('maven-mirror.gradle', action)
        self.assertIn('LATTICE_CI_GRADLE_INIT_SCRIPT=$INIT_SCRIPT', action)
        tests = root / 'modules/gradle-plugin/src/test/groovy/builder/lattice'
        self.assertIn('LATTICE_CI_GRADLE_INIT_SCRIPT',
                      (tests / 'CiMirror.groovy').read_text())
        for name in ('LatticeTestkitCompositeTest.groovy',
                     'LibraryArtifactValidationTest.groovy',
                     'LatticeGeneratorPluginTest.groovy',
                     'PublicationChannelTest.groovy',
                     'GradleTestTaskIntegrationTest.groovy'):
            source = (tests / name).read_text()
            self.assertIn('CiMirror.argumentsWithInitScript', source, name)
            self.assertNotIn('.withArguments(', source.replace(
                '.withArguments(CiMirror.argumentsWithInitScript(', ''), name)

    def test_setup_display_retries_apt_without_swallowing_failure(self):
        root = Path(__file__).resolve().parents[2]
        action = (root / '.github/actions/setup-display/action.yml').read_text()
        self.assertIn('for attempt in 1 2 3', action)
        self.assertIn('exit 1', action)
        self.assertIn('apt-get update', action)
        self.assertIn('apt-get install', action)

    def test_distribution_jobs_keep_running_when_native_matrix_is_skipped(self):
        root = Path(__file__).resolve().parents[2]
        workflow = root / '.github/workflows/reuse-distribution.yml'
        jobs = {}
        current = None
        for line in workflow.read_text().splitlines():
            if line and not line.startswith(' ') and line.endswith(':'):
                current = None
            elif line.startswith('  ') and not line.startswith('    ') and line.endswith(':'):
                current = line.strip()[:-1]
                jobs[current] = {}
            elif current is not None and line.startswith("    if: "):
                jobs[current]['if'] = line.split('if: ', 1)[1].strip()
        conditions = {name: job.get('if', '') for name, job in jobs.items()}
        # Every downstream job must state its own result-based condition rather than
        # relying on GitHub's implicit success(), which turns false when the empty
        # native matrix is skipped even though all cached natives were restored.
        for name in ('consumer', 'jni-cache', 'jni', 'client', 'verification', 'publish', 'repository-check'):
            condition = conditions.get(name, '')
            self.assertTrue(condition, name)
            self.assertIn('!cancelled()', condition, name)
            self.assertNotIn('always()', condition, name)
        self.assertIn("needs.prepare.result == 'success'", conditions['consumer'])
        self.assertIn("needs.assemble.result == 'success'", conditions['consumer'])
        self.assertIn("needs.assemble.result == 'success'", conditions['jni-cache'])
        self.assertIn("needs.jni-cache.result == 'success'", conditions['jni'])
        self.assertIn("needs.jni-cache.outputs.missed-platforms != '[]'", conditions['jni'])
        self.assertIn("needs.prepare.result == 'success'", conditions['client'])
        self.assertIn("needs.assemble.result == 'success'", conditions['client'])
        for dep in ('assemble', 'consumer', 'jni-cache', 'client'):
            self.assertIn(f"needs.{dep}.result == 'success'", conditions['verification'])
        self.assertIn("needs.jni.result != 'failure'", conditions['verification'])
        self.assertIn("needs.jni.result != 'cancelled'", conditions['verification'])
        self.assertIn('inputs.publish', conditions['publish'])
        for dep in ('prepare', 'assemble', 'verification'):
            self.assertIn(f"needs.{dep}.result == 'success'", conditions['publish'])
        # repository-check stays tied to a successful publish; skipped publish stays skipped.
        self.assertIn("needs.publish.result == 'success'", conditions['repository-check'])
        self.assertNotIn('always()', conditions['repository-check'])
        # assemble itself must accept a skipped native matrix.
        self.assertIn("needs.native.result != 'failure'", conditions['assemble'])
        self.assertIn("needs.native.result != 'cancelled'", conditions['assemble'])
        # Guard the failure/cancel semantics: a failed or cancelled dependency never matches.
        self.assertNotIn("result != 'skipped'", conditions['consumer'] + conditions['publish'])
        self.assertNotIn("result != 'skipped'", conditions['verification'] + conditions['repository-check'])


if __name__ == '__main__':
    unittest.main()
