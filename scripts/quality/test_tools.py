import hashlib
import tempfile
import unittest
import zipfile
from pathlib import Path

from evidence import check_run, check_refs, unpack
from lint_summary import counts


class Quality(unittest.TestCase):
    sha = 'a' * 40

    def test_identity(self):
        run = dict(id=12, run_attempt=1, head_sha=self.sha, event='push',
                   path='.github/workflows/test-lab.yml', conclusion='success',
                   status='completed', head_repository={'full_name': 'Tintos-ui/WingShelf'})
        check_run(run, 12, self.sha)
        for key, bad in dict(id=13, run_attempt=2, head_sha='b'*40, event='pull_request',
                             path='other', conclusion='cancelled', head_repository=None).items():
            with self.subTest(key=key), self.assertRaises(ValueError):
                check_run({**run, key: bad}, 12, self.sha)

    def test_refs(self):
        check_refs(self.sha, self.sha, None, False)
        check_refs(self.sha, 'b'*40, self.sha, True)
        for branch, tag, published in [('b'*40, None, False), (self.sha, self.sha, False),
                                       (self.sha, None, True), (self.sha, 'b'*40, True)]:
            with self.assertRaises(ValueError):
                check_refs(self.sha, branch, tag, published)

    def test_archive(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / 'sample.zip'
            root = Path(temp) / 'out'
            for name in ['../bad', '/bad', 'good']:
                with zipfile.ZipFile(path, 'w') as z:
                    z.writestr(name, b'example')
                digest = 'sha256:' + hashlib.sha256(path.read_bytes()).hexdigest()
                with self.assertRaises(ValueError):
                    unpack(path, digest+'0', root)
                if name != 'good':
                    with self.assertRaises(ValueError):
                        unpack(path, digest, root)
                else:
                    unpack(path, digest, root)
                    self.assertEqual((root / name).read_bytes(), b'example')

    def test_lint(self):
        self.assertEqual(counts('<issues><issue severity="Error" id="X"/></issues>'), {'Error/X': 1})
        with self.assertRaises(ValueError):
            counts('<html/>')
