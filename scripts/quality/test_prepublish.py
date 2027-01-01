import hashlib
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from prepublish import check_remote, check_receipt


class Prepublish(unittest.TestCase):
    sha = 'a' * 40
    main = 'b' * 40
    tag = 'refs/tags/v1.2.3'
    beta = 'refs/heads/release/beta'

    def check(self, *rows):
        with patch('prepublish.git', return_value='\n'.join(f'{s}\t{r}' for s, r in rows)) as read:
            check_remote(self.sha, '1.2.3')
            read.assert_called_once_with('ls-remote', 'https://github.com/Tintos-ui/WingShelf.git',
                                         self.beta, self.tag, self.tag + '^{}')

    def test_exact_lightweight_and_annotated(self):
        branch = self.sha, self.beta
        self.check(branch, (self.sha, self.tag))
        self.check(branch, ('c'*40, self.tag), (self.sha, self.tag + '^{}'))

    def test_missing_moved_or_ambiguous(self):
        branch, direct = (self.sha, self.beta), (self.sha, self.tag)
        for rows in [[], [branch], [direct], [(self.main, self.beta), direct],
                     [branch, (self.sha, self.tag+'^{}')], [branch, direct, direct],
                     [branch, direct, (self.main, self.tag+'^{}')], [branch, (self.sha[:7], self.tag)]]:
            with self.subTest(rows=rows), self.assertRaises(ValueError):
                self.check(*rows)

    def test_main_target_blocked_even_with_correct_files(self):
        with TemporaryDirectory() as tmp:
            assets = Path(tmp)
            report = f'[Commit {self.sha}](https://github.com/Tintos-ui/WingShelf/commit/{self.sha})\n'
            for n in range(5):
                content = bytes([n])
                (assets / str(n)).write_bytes(content)
                report += f'| {n} | 1 | {hashlib.sha256(content).hexdigest()} |\n'
            data = report.encode()
            digest = hashlib.sha256(data).hexdigest()
            check_receipt(data, digest, self.sha, assets)
            with self.assertRaisesRegex(ValueError, 'tag target'):
                self.check((self.sha, self.beta), (self.main, self.tag))
            for sha, checksum in [(self.main, digest), (self.sha[:7], digest), (self.sha, '0'*64)]:
                with self.assertRaises(ValueError):
                    check_receipt(data, checksum, sha, assets)
            (assets / '0').write_bytes(b'X')
            with self.assertRaises(ValueError):
                check_receipt(data, digest, self.sha, assets)
