#!/usr/bin/env python3
"""check-vulns.py 的单元测试：用例是 CI-C01 到 CI-C04，见 test-cases/README.md。

用 python3 -m unittest discover -s scripts/tests 运行。脚本的名字里带连字符，
用 importlib 按路径加载。
"""
import contextlib
import importlib.util
import io
import json
import os
import tempfile
import unittest

SCRIPT_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), os.pardir, "check-vulns.py")

_spec = importlib.util.spec_from_file_location("check_vulns", SCRIPT_PATH)
check_vulns = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(check_vulns)


def a_vulnerability(identifier, rating=None, vector=None):
    """一条漏洞：编号必填，公告评级和 CVSS 向量按需给。"""
    entry = {"id": identifier, "aliases": [], "modified": "2026-01-01T00:00:00Z"}
    if rating is not None:
        entry["database_specific"] = {"severity": rating}
    if vector is not None:
        entry["severity"] = [{"type": "CVSS_V3", "score": vector}]
    return entry


def report(*vulnerabilities):
    """一份 OSV-Scanner --format=json 输出的形状：一个结果、一个包、若干漏洞。"""
    return json.dumps(
        {
            "results": [
                {
                    "source": {"path": "services/api/gradle.lockfile", "type": "lockfile"},
                    "packages": [
                        {
                            "package": {
                                "name": "com.example:demo",
                                "version": "1.0.0",
                                "ecosystem": "Maven",
                            },
                            "vulnerabilities": list(vulnerabilities),
                        }
                    ],
                }
            ]
        }
    )


class CheckVulnsTest(unittest.TestCase):
    """判断的口径和前端的 pnpm audit 一致：只拦高危及以上的已知漏洞（设计 5.5 节）。"""

    def test_high_vulnerability_fails(self):
        """CI-C01：一条高危、两条中危时退出码是 1，输出里列出那条高危的编号。"""
        text = report(
            a_vulnerability("GHSA-high-aaaa-bbbb-cccc", rating="HIGH"),
            a_vulnerability("GHSA-medium-dddd-eeee-ffff", rating="MODERATE"),
            a_vulnerability("GHSA-medium-gggg-hhhh-iiii", rating="MODERATE"),
        )
        out = io.StringIO()

        code = check_vulns.check(text, out)

        self.assertEqual(1, code)
        self.assertIn("GHSA-high-aaaa-bbbb-cccc", out.getvalue())
        self.assertNotIn("GHSA-medium-dddd-eeee-ffff", out.getvalue())

    def test_only_medium_and_low_pass(self):
        """CI-C02：只有中危和低危时退出码是 0。"""
        text = report(
            a_vulnerability("GHSA-medium-jjjj-kkkk-llll", rating="MODERATE"),
            a_vulnerability("GHSA-low-mmmm-nnnn-oooo", rating="LOW"),
        )
        out = io.StringIO()

        self.assertEqual(0, check_vulns.check(text, out))

    def test_missing_severity_is_reported_but_passes(self):
        """CI-C03：没有评级也没有 CVSS 向量时输出里提醒这一条，退出码是 0。"""
        text = report(a_vulnerability("GHSA-unknown-pppp-qqqq-rrrr"))
        out = io.StringIO()

        code = check_vulns.check(text, out)

        self.assertEqual(0, code)
        self.assertIn("GHSA-unknown-pppp-qqqq-rrrr", out.getvalue())

    def test_cvss_vector_is_scored(self):
        """CI-C04：没有评级时按 CVSS 向量算基础分，9.8 算危急、退出码是 1。"""
        vector = "CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H"
        text = report(a_vulnerability("GHSA-vector-ssss-tttt-uuuu", vector=vector))
        out = io.StringIO()

        code = check_vulns.check(text, out)

        self.assertEqual("9.8", str(check_vulns.base_score(vector)))
        self.assertEqual(1, code)
        self.assertIn("GHSA-vector-ssss-tttt-uuuu", out.getvalue())

    def test_missing_report_file_is_an_error(self):
        """结果文件不存在时是运行错误，不是「没有漏洞」：退出码是 2。"""
        with tempfile.TemporaryDirectory() as directory:
            missing = os.path.join(directory, "no-such-results.json")
            stderr = io.StringIO()

            with contextlib.redirect_stderr(stderr):
                code = check_vulns.main([missing])

            self.assertEqual(2, code)
            self.assertIn(missing, stderr.getvalue())

    def test_malformed_report_json_is_an_error(self):
        """结果文件不是合法的 JSON 时是运行错误，不是「没有漏洞」：退出码是 2。"""
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "results.json")
            with open(path, "w", encoding="utf-8") as f:
                f.write("{不是 JSON")
            stderr = io.StringIO()

            with contextlib.redirect_stderr(stderr):
                code = check_vulns.main([path])

            self.assertEqual(2, code)
            self.assertIn(path, stderr.getvalue())


if __name__ == "__main__":
    unittest.main()
