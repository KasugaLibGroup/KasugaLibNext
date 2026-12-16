"""Release regressions: preserve metadata, resume uploads, reject conflicting content."""
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import tempfile
from threading import Thread
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET
from types import SimpleNamespace
from zipfile import ZipFile

import pipeline


def metadata(version):
    return f'''<metadata><groupId>cn.kycraft.lattice</groupId><artifactId>lattice</artifactId>
    <versioning><latest>{version}</latest><release>{version}</release>
    <versions><version>{version}</version></versions><lastUpdated>20261130000000</lastUpdated>
    </versioning></metadata>'''.encode()


class PublicationTest(unittest.TestCase):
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
            Path(str(jar) + '.sha1').write_text('stale-checksum')
            native_artifacts = root / 'native-artifacts'
            for platform, filename in pipeline.PLATFORMS.items():
                native = native_artifacts / f'native-{platform}'
                file = native / 'native' / platform / filename
                file.parent.mkdir(parents=True)
                file.write_bytes(platform.encode())
                pipeline.write_json(native / 'native-manifest.json', dict(plan, platform=platform,
                                                                         sha256=pipeline.digest(file)))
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


if __name__ == '__main__':
    unittest.main()
