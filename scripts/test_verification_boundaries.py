"""Isolated in-memory archive/log and synthetic receipt fixtures; never launches a game."""
import copy
import io
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

from verify_jar import CONFIG, EXPECTED_MAPPINGS, PREFIX, REFMAP, REQUIRED, verify_archive
from verify_native import verify_log
from verify_persistence import claim_read, verify_completed


class LocalVerificationTests(unittest.TestCase):
    def make_archive(self, manifest, refmap):
        raw = io.BytesIO()
        with zipfile.ZipFile(raw, 'w') as jar:
            for file in REQUIRED:
                value = {'META-INF/MANIFEST.MF': manifest, 'META-INF/better-content-source.properties': 'unit-fixture',
                         REFMAP: refmap}.get(file, 'unit-only')
                jar.writestr(file, value)
        return zipfile.ZipFile(raw)

    @staticmethod
    def refmap():
        groups = {PREFIX + kind: {source: target} for kind, (source, target) in EXPECTED_MAPPINGS.items()}
        return {'mappings': groups, 'data': {'searge': copy.deepcopy(groups)}}

    def test_empty_archive_and_zero_completed_tests_cannot_pass(self):
        empty = io.BytesIO()
        with zipfile.ZipFile(empty, 'w'):
            pass
        with zipfile.ZipFile(empty) as jar:
            with self.assertRaisesRegex(ValueError, 'Missing runtime files'):
                verify_archive(jar, 'unit-fixture')
        with self.assertRaisesRegex(ValueError, 'nonempty'):
            verify_log('0 GAME TESTS COMPLETE\nAll 0 required tests passed\n')
        with self.assertRaisesRegex(ValueError, 'required fixture inventory'):
            verify_log('2 GAME TESTS COMPLETE\nAll 2 required tests passed\n', 3)

    def test_folded_main_manifest_registration_and_required_refmap_mappings(self):
        valid = 'Manifest-Version: 1.0\r\nmixinconfigs: other.mixins.json,seasonal_\r\n foliage.mixins.json\r\n\r\n'
        with self.make_archive(valid, json.dumps(self.refmap())) as jar:
            verify_archive(jar, 'unit-fixture')
        for manifest in ('Manifest-Version: 1.0\n\n', f'Manifest-Version: 1.0\n\nName: named-section\nMixinConfigs: {CONFIG}\n'):
            with self.make_archive(manifest, json.dumps(self.refmap())) as jar:
                with self.assertRaisesRegex(ValueError, 'MixinConfigs'):
                    verify_archive(jar, 'unit-fixture')
        malformed = self.refmap()
        malformed['data']['searge'][PREFIX + 'RootRemovalMixin']['onRemove'] = 'unusable'
        for refmap in ('{truncated', '[]', '{"mappings":{},"data":{"searge":{}}}', json.dumps(malformed)):
            with self.make_archive(valid, refmap) as jar:
                with self.assertRaises(ValueError):
                    verify_archive(jar, 'unit-fixture')

    def test_ineligible_read_does_not_consume_attempt_and_failed_proof_is_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            parent = Path(directory).resolve()
            attempt = parent / 'fixture'
            (attempt / 'world').mkdir(parents=True)
            (attempt / 'world' / 'level.dat').write_bytes(b'unit-only')
            baseline = {'schema': 'bst.persistence.v2', 'attempt': attempt.name, 'mode': 'winter',
                        'worldMarker': 'fixture-world', 'rootState': 'fixture-root', 'writePid': 1, 'writeVmStart': 2,
                        'leaves': list(range(20)), 'branches': list(range(5)), 'savedLeaves': []}
            write = {'schema': 'bst.persistence.receipt.v2', 'status': 'PASS', 'stage': 'write', 'attempt': attempt.name,
                     'worldMarker': baseline['worldMarker'], 'rootState': baseline['rootState'], 'pid': 1, 'vmStart': 2,
                     'serverTick': 30, 'leaves': 0, 'wood': baseline['branches']}
            path = attempt / 'success-write.json'
            marker = attempt / 'read-started.marker'
            (attempt / 'baseline.json').write_text(json.dumps(baseline))
            path.write_text(json.dumps(write))
            with self.assertRaisesRegex(ValueError, 'mode differs'):
                claim_read(attempt, 'partialAutumn', parent)
            self.assertFalse(marker.exists())
            for bad in (dict(write, status='FAIL'), dict(write, worldMarker='foreign-world')):
                path.write_text(json.dumps(bad))
                with self.assertRaises(ValueError):
                    claim_read(attempt, 'winter', parent)
                self.assertFalse(marker.exists())
            path.write_text(json.dumps(write))
            claim_read(attempt, 'winter', parent)
            self.assertEqual(marker.read_text(), 'Two-process read stage started\n')
            with self.assertRaises(FileExistsError):
                claim_read(attempt, 'winter', parent)
            read = dict(write, stage='read', pid=4, vmStart=5, serverTick=31, leaves=10)
            (attempt / 'success-read.json').write_text(json.dumps(read))
            self.assertEqual(verify_completed(attempt, parent), ('winter', 10))
            (attempt / 'success-read.json').write_text(json.dumps(dict(read, status='FAIL')))
            with self.assertRaisesRegex(ValueError, 'PASS receipt required'):
                verify_completed(attempt, parent)


if __name__ == '__main__':
    unittest.main()
