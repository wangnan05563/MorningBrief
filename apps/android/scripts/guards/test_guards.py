#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Self-tests for the G9-G12 guards: clean passes, injected violations fail."""
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import guard_common
import verify_compliance
import verify_design_tokens
import verify_docs
import verify_log_hygiene
import verify_supply_chain


def write(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8")


class GuardSelfTest(unittest.TestCase):
    def test_repo_root_uses_settings_gradle_marker(self):
        self.assertTrue(
            (guard_common.REPO_ROOT / "apps/android" / guard_common.ROOT_MARKER).is_file()
            or (guard_common.REPO_ROOT / guard_common.ROOT_MARKER).is_file(),
            "仓库根必须通过 settings.gradle.kts 定位",
        )

    def test_repo_root_does_not_depend_on_docs_readme(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            marker = repo / "apps/android/settings.gradle.kts"
            write(marker, 'rootProject.name = "MarkerTest"\n')
            start = repo / "apps/android/scripts/guards/guard_common.py"
            self.assertEqual(guard_common.find_repo_root(start), Path(tmp).resolve())

    def test_g9_injected_ad_dependency_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            android = Path(tmp) / "apps/android"
            write(android / "app/build.gradle.kts", 'dependencies {\n    implementation("com.google.android.gms:play-services-ads:23.0.0")\n}\n')
            hits = verify_compliance.scan(android)
            self.assertTrue(hits, "注入广告 SDK 依赖后 G9 必须失败")
            self.assertIn("play-services-ads", str(hits[0]))

    def test_g9_clean_project_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            android = Path(tmp) / "apps/android"
            write(android / "app/build.gradle.kts", "dependencies {\n    implementation(\"androidx.core:core-ktx:1.13.1\")\n}\n")
            write(android / "app/src/main/AndroidManifest.xml", '<manifest xmlns:android="http://schemas.android.com/apk/res/android" />\n')
            write(android / "app/src/main/res/values/strings.xml", '<resources><string name="app_name">MorningBrief</string></resources>\n')
            self.assertEqual(verify_compliance.scan(android), [])

    def test_g10_injected_hardcoded_color_and_dp_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            android = Path(tmp) / "apps/android"
            write(
                android / "feature/home/src/main/kotlin/HomePlaceholder.kt",
                'val color = Color(0xFF112233)\nval padding = 16.dp\n',
            )
            hits = verify_design_tokens.scan(android)
            self.assertGreaterEqual(len(hits), 2, "硬编码色值与 dp 都必须被 G10 捕获")

    def test_g10_clean_placeholder_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            android = Path(tmp) / "apps/android"
            write(
                android / "feature/home/src/main/kotlin/HomePlaceholder.kt",
                "internal object FeatureHomePlaceholder\n",
            )
            self.assertEqual(verify_design_tokens.scan(android), [])

    def test_g11_injected_secrets_and_println_fail(self):
        with tempfile.TemporaryDirectory() as tmp:
            android = Path(tmp) / "apps/android"
            write(
                android / "app/src/main/kotlin/Leaky.kt",
                'val accessToken = "abcdefgh12345678"\n'
                'val injectedToken = "abcdefgh12345678"\n'
                'fun log() { println(token) }\n'
                'fun log2() { Log.d("sync", url) }\n'
                'fun dir() { getExternalStorageDirectory() }\n',
            )
            hits = verify_log_hygiene.scan(android)
            self.assertGreaterEqual(len(hits), 5, "明文 token、println、URL 日志、外部存储都必须失败")

    def test_g11_clean_source_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            android = Path(tmp) / "apps/android"
            write(android / "app/src/main/kotlin/Clean.kt", "internal object Clean\n")
            self.assertEqual(verify_log_hygiene.scan(android), [])

    def test_g11_test_source_evidence_is_exempt(self):
        with tempfile.TemporaryDirectory() as tmp:
            android = Path(tmp) / "apps/android"
            write(
                android / "app/src/androidTest/kotlin/EvidenceCapture.kt",
                'fun capture() {\n'
                '    val dir = getExternalFilesDir("screenshots")\n'
                '    println(dir)\n'
                '}\n',
            )
            self.assertEqual(
                verify_log_hygiene.scan(android),
                [],
                "androidTest 的截图/evidence 通道不应计入生产日志卫生门禁",
            )

    def test_g12_injected_doc_violations_fail(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            write(repo / "docs/product/android/MorningBrief-Android-App-PRD-v1.2-20261124.md", "TODO\nlocalhost\n與\n永久免费\n[缺失](missing.md)\n")
            write(repo / "docs/README.md", "文档索引\n")
            write(repo / "README.md", "正常\n")
            write(repo / "apps/android/README.md", "正常\n")
            hits = verify_docs.scan(repo)
            rules = {h.rule for h in hits}
            self.assertIn("G12-doc", rules)
            self.assertIn("G12-traditional", rules)
            self.assertIn("G12-link", rules)

    def test_g12_clean_docs_pass(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            write(repo / "docs/product/android/MorningBrief-Android-App-PRD-v1.2-20261124.md", "PRD 正文\n")
            write(repo / "docs/README.md", "文档索引\n")
            write(repo / "README.md", "MorningBrief\n")
            write(repo / "apps/android/README.md", "Android\n")
            self.assertEqual(verify_docs.scan(repo), [])


    def test_g13_dynamic_version_and_weak_wrapper_fail(self):
        with tempfile.TemporaryDirectory() as tmp:
            android = Path(tmp) / "apps/android"
            write(
                android / "gradle/wrapper/gradle-wrapper.properties",
                "distributionUrl=http\\://example.com/gradle.zip\nvalidateDistributionUrl=false\n",
            )
            write(android / "gradle/libs.versions.toml", '[versions]\nfoo = "1.0.+"\n')
            write(android / "settings.gradle.kts", 'maven { url = uri("http://example.com/repo") }\n')
            hits = verify_supply_chain.scan(android)
            rules = {hit.rule for hit in hits}
            self.assertIn("G13-wrapper", rules)
            self.assertIn("G13-version", rules)
            self.assertIn("G13-repo", rules)

    def test_g13_dangerous_permission_and_copyleft_fail(self):
        with tempfile.TemporaryDirectory() as tmp:
            android = Path(tmp) / "apps/android"
            write(
                android / "app/src/main/AndroidManifest.xml",
                '<manifest xmlns:android="http://schemas.android.com/apk/res/android">\n'
                '    <uses-permission android:name="android.permission.READ_CONTACTS" />\n'
                "</manifest>\n",
            )
            write(android / "app/build.gradle.kts", 'implementation("com.mysql:mysql-connector-j:8.0.33")\n')
            hits = verify_supply_chain.scan(android)
            rules = {hit.rule for hit in hits}
            self.assertIn("G13-permission", rules)
            self.assertIn("G13-copyleft", rules)

    def test_g13_clean_project_passes(self):
        with tempfile.TemporaryDirectory() as tmp:
            android = Path(tmp) / "apps/android"
            write(
                android / "gradle/wrapper/gradle-wrapper.properties",
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-8.9-bin.zip\n"
                "distributionSha256Sum=d725d707bfabd4dfdc958c624003b3c80accc03f7037b5122c4b1d0ef15cecab\n"
                "validateDistributionUrl=true\n",
            )
            write(android / "gradle/libs.versions.toml", '[versions]\ncore = "1.15.0"\n')
            write(android / "settings.gradle.kts", 'maven { url = uri("https://maven.aliyun.com/repository/google") }\n')
            write(
                android / "app/src/main/AndroidManifest.xml",
                '<manifest xmlns:android="http://schemas.android.com/apk/res/android">\n'
                '    <uses-permission android:name="android.permission.INTERNET" />\n'
                "</manifest>\n",
            )
            write(android / "app/build.gradle.kts", 'implementation(libs.androidx.core.ktx)\n')
            self.assertEqual(verify_supply_chain.scan(android), [])


if __name__ == "__main__":
    unittest.main(verbosity=2)
