import unittest
from predecessor import validate, packaged


class PreviousBeta(unittest.TestCase):
    def test_pin(self):
        plan = dict(fromCommit="1"*40, fromCode=951, **{"from":"v0.10.49"})
        actual = ("v0.10.49", "1"*40, 951)
        self.assertEqual(validate(plan, 952, actual), actual)
        for stale in ({"from":"v0.10.41"}, {"fromCommit":"2"*40}, {"fromCode":943}, {"fromCommit":None}):
            with self.assertRaises(ValueError):
                validate({**plan, **stale}, 952, actual)
        with self.assertRaises(ValueError):
            validate(plan, 951, actual)

    def test_apk(self):
        badging = "package: name='de.eaglemobile.viewer' versionCode='951' versionName='0.10.49' platformBuildVersionName='15'"
        packaged(badging, "v0.10.49", 951)
        for part in ("viewer", "951", "0.10.49"):
            with self.assertRaises(ValueError):
                packaged(badging.replace(part, "wrong"), "v0.10.49", 951)
