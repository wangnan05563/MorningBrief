# -*- coding: utf-8 -*-
"""Validation for the MorningBrief one-click publish script.

Covers T02347 "ensure the script passes verification". Mirrors the byte-level
contract enforced by scripts/tests/bat-encoding.Tests.ps1 and
scripts/_verify_bat.py, then exercises the publish logic without building or
touching GitHub:

  1) 一键发布.bat byte contract: no UTF-8 BOM, CRLF only, ASCII-only,
     starts with '@echo off CRLF chcp 936', contains 'pause >nul CRLF exit /b 0';
     and byte-matches the _gen_publish_bat.py template so generator drift is caught.
  2) publish-release.py compiles (py_compile).
  3) publish-release.py DRY_RUN prints the intended plan without network.
  3c) publish-release.py mock-API upload verifies the asset and repairs a
     same-name asset whose size is stale/mismatched (no real GitHub traffic).
  4) cmd.exe smoke of 一键发布.bat with GH_DRY_RUN=1 + MB_SKIP_BUILD=1
     (uses the real existing installer, never uploads). Also asserts the
     preflight output: git / PowerShell / Python detection, token status
     (value never echoed), gh CLI fallback, GitHub remote and worktree check.
"""
import glob
import http.server
import json
import os
import py_compile
import re
import subprocess
import sys
import tempfile
import threading
import urllib.parse

SCRIPTS = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(SCRIPTS)
BAT = os.path.join(SCRIPTS, "一键发布.bat")
PY = os.path.join(SCRIPTS, "publish-release.py")
ANDROID_PS1 = os.path.join(SCRIPTS, "build-android-release.ps1")


def check(cond, msg):
    if not cond:
        print("FAIL:", msg)
        sys.exit(1)
    print("[PASS]", msg)


def newest_setup():
    """Mirror the bat's `dir /b /o:-d` pick: newest installer wins."""
    files = glob.glob(os.path.join(REPO, "release", "MorningBrief-Setup-v*.exe"))
    return max(files, key=os.path.getmtime) if files else None


def version_of(path):
    m = re.match(r"^MorningBrief-Setup-v(.+)\.exe$", os.path.basename(path))
    return m.group(1) if m else None


def main():
    # ---- 1) .bat byte contract ----
    data = open(BAT, "rb").read()
    print("checking:", os.path.basename(BAT), len(data), "bytes")
    check(not data.startswith(b"\xef\xbb\xbf"), "no UTF-8 BOM")
    isolated = sum(1 for i, b in enumerate(data)
                   if b == 0x0A and (i == 0 or data[i - 1] != 0x0D))
    check(isolated == 0, "CRLF only (no isolated LF)")
    check(data.startswith(b"@echo off\r\nchcp 936"),
          "starts with '@echo off CRLF chcp 936'")
    check(sum(1 for b in data if b > 0x7F) == 0, "ASCII-only (no byte > 0x7F)")
    text = data.decode("ascii")
    check("pause >nul\r\nexit /b 0" in text,
          "contains 'pause >nul CRLF exit /b 0' tail")

    # Generator and checked-in bat must stay byte-identical (ASCII/CRLF/no-BOM).
    sys.path.insert(0, SCRIPTS)
    import _gen_publish_bat
    expected = ("\r\n".join(_gen_publish_bat.PUBLISH) + "\r\n").encode("ascii")
    check(data == expected, "一键发布.bat matches _gen_publish_bat.py template")

    # ---- 1a) one-click publishes the exact freshly built installer ----
    check("BUILD_VER" in text and 'set /p "BUILD_VER="<"backend\\VERSION"' in text,
          "bat locks build version from backend\\VERSION after version bump")
    check('MorningBrief-Setup-v!VER!.exe' in text,
          "bat derives installer path from locked build version")
    check("installer not produced for" in text,
          "bat fails closed when the freshly built installer is missing")
    check("[WARN] MB_SKIP_BUILD=1" in text,
          "bat warns that MB_SKIP_BUILD=1 reuses an existing installer")

    build_ps1 = open(os.path.join(SCRIPTS, "build-exe.ps1"), encoding="utf-8-sig").read()
    check('throw "安装包编译失败' in build_ps1,
          "build-exe.ps1 fails hard when ISCC compile fails")
    check('throw "安装包编译成功但未找到产物' in build_ps1,
          "build-exe.ps1 fails hard when installer output is missing")
    check('throw "Inno Setup 不可用，无法生成安装包' in build_ps1,
          "build-exe.ps1 fails closed when Inno Setup is unavailable")

    # ---- 1b) Android segment is wired into the same one-click flow ----
    check("build-android-release.ps1" in text,
          "bat invokes build-android-release.ps1")
    check("MB_SKIP_ANDROID" in text,
          "bat exposes MB_SKIP_ANDROID escape hatch")
    check("MorningBrief-Android-v%VER%.apk" in text
          and "MorningBrief-Android-v%VER%.aab" in text,
          "bat publishes Android APK + AAB assets")
    check(os.path.isfile(ANDROID_PS1), "build-android-release.ps1 exists")

    # ---- 2) publish-release.py compiles ----
    py_compile.compile(PY, doraise=True)
    print("[PASS] publish-release.py compiles")

    # ---- 3) functional DRY_RUN of the publisher (no network) ----
    with tempfile.TemporaryDirectory() as td:
        asset = os.path.join(td, "MorningBrief-Setup-v1.0.0.exe")
        open(asset, "wb").write(b"stub-asset-bytes")
        notes = os.path.join(td, "release-notes-1.0.0.md")
        open(notes, "w", encoding="utf-8").write("# MorningBrief 1.0.0\n\nstub notes\n")
        env = dict(os.environ, GH_DRY_RUN="1", GH_REPO="test/repo",
                   GH_TAG="1.0.0", GH_API_BASE="http://127.0.0.1:9")
        r = subprocess.run(
            [sys.executable, PY, asset, notes, "MorningBrief-Setup-v1.0.0.exe"],
            capture_output=True, text=True, env=env, timeout=60)
        out = r.stdout + r.stderr
        check(r.returncode == 0, "publish-release.py DRY_RUN exits 0 (rc=%d)" % r.returncode)
        check("DRY-RUN" in out, "publish-release.py prints DRY-RUN plan")
        check("test/repo" in out and "1.0.0" in out, "DRY-RUN plan shows repo+tag")

    # ---- 3b) Android helper DRY_RUN (plan only: no Gradle, no file written) ----
    r = subprocess.run(
        ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", ANDROID_PS1,
         "-Version", "1.0.20260101.001", "-DryRun"],
        capture_output=True, encoding="gbk", errors="replace", timeout=180)
    aout = (r.stdout or "") + (r.stderr or "")
    if r.returncode == 0:
        check("versionName=1.0.0-20260101-001" in aout,
              "Android DRY_RUN maps desktop version to Android versionName")
        check("(no build, no file written)" in aout,
              "Android DRY_RUN promises no build and no write")
    elif "JDK 17" in aout:
        print("[SKIP] Android DRY_RUN needs JDK 17 on this host")
    else:
        check(False, "build-android-release.ps1 DRY_RUN exits 0 (rc=%d)" % r.returncode)

    # ---- 3c) mock GitHub API: real upload path verifies asset, repairs size mismatch ----
    def run_mock_publish_test():
        state = {"releases": {}, "deleted": []}

        class Handler(http.server.BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def log_message(self, *args):
                pass

            def _send(self, code, payload=None):
                body = json.dumps(payload).encode("utf-8") if payload is not None else b""
                self.send_response(code)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                if body:
                    self.wfile.write(body)

            def do_POST(self):
                parsed = urllib.parse.urlparse(self.path)
                if parsed.path == "/repos/test/repo/releases":
                    raw = self.rfile.read(int(self.headers.get("Content-Length") or 0))
                    req = json.loads(raw.decode("utf-8"))
                    tag = req["tag_name"]
                    if tag in state["releases"]:
                        self._send(422, {"message": "Validation Failed"})
                        return
                    release = {"id": 42, "tag_name": tag, "name": req.get("name"),
                               "upload_url": "http://127.0.0.1:%d/upload{?name,label}" % PORT,
                               "assets": []}
                    state["releases"][tag] = release
                    self._send(201, release)
                    return
                if parsed.path == "/upload":
                    name = urllib.parse.parse_qs(parsed.query).get("name", [""])[0]
                    data = self.rfile.read(int(self.headers.get("Content-Length") or 0))
                    asset = {"id": len(state["deleted"]) + 1 + len(state["releases"]),
                             "name": name, "size": len(data), "state": "uploaded",
                             "browser_download_url": "http://127.0.0.1:%d/dl/%s" % (PORT, name)}
                    tag = next(iter(state["releases"]))
                    state["releases"][tag]["assets"] = [
                        a for a in state["releases"][tag]["assets"] if a["name"] != name
                    ] + [asset]
                    self._send(201, asset)
                    return
                self._send(404, {"message": "not found"})

            def do_GET(self):
                m = re.match(r"^/repos/test/repo/releases/tags/(.+)$", self.path)
                if m:
                    release = state["releases"].get(urllib.parse.unquote(m.group(1)))
                    if release:
                        self._send(200, release)
                    else:
                        self._send(404, {"message": "Not Found"})
                    return
                self._send(404, {"message": "not found"})

            def do_DELETE(self):
                m = re.match(r"^/repos/test/repo/releases/assets/(\d+)$", self.path)
                if m:
                    asset_id = int(m.group(1))
                    state["deleted"].append(asset_id)
                    for release in state["releases"].values():
                        release["assets"] = [a for a in release["assets"] if a["id"] != asset_id]
                    self._send(204)
                    return
                self._send(404, {"message": "not found"})

        nonlocal PORT
        server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        PORT = server.server_address[1]
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            with tempfile.TemporaryDirectory() as td:
                asset = os.path.join(td, "MorningBrief-Setup-v1.0.0.exe")
                notes = os.path.join(td, "release-notes-1.0.0.md")
                open(asset, "wb").write(b"v1-bytes" * 10)
                open(notes, "w", encoding="utf-8").write("# notes\n")
                env = dict(os.environ, GH_REPO="test/repo", GH_TAG="1.0.0",
                           GH_TARGET="main", GH_TOKEN="x" * 30, GH_DRY_RUN="0",
                           GH_API_BASE="http://127.0.0.1:%d" % PORT)
                r = subprocess.run(
                    [sys.executable, PY, asset, notes, "MorningBrief-Setup-v1.0.0.exe"],
                    capture_output=True, text=True, env=env, timeout=120)
                out = r.stdout + r.stderr
                check(r.returncode == 0, "mock upload run #1 exits 0 (rc=%d)" % r.returncode)
                check("asset verified: MorningBrief-Setup-v1.0.0.exe 80" in out,
                      "mock upload #1 verifies uploaded asset size via release API")
                check(state["releases"]["1.0.0"]["assets"][0]["size"] == 80,
                      "mock release holds uploaded installer asset")

                open(asset, "wb").write(b"v2-bytes-longer" * 10)
                r = subprocess.run(
                    [sys.executable, PY, asset, notes, "MorningBrief-Setup-v1.0.0.exe"],
                    capture_output=True, text=True, env=env, timeout=120)
                out = r.stdout + r.stderr
                check(r.returncode == 0, "mock upload run #2 exits 0 (rc=%d)" % r.returncode)
                check(len(state["deleted"]) == 1,
                      "mismatched existing asset is deleted before re-upload")
                check("asset verified: MorningBrief-Setup-v1.0.0.exe 150" in out,
                      "mock upload #2 verifies repaired asset size")
                check("deleting:" in out, "mismatched asset repair is logged")
        finally:
            server.shutdown()
            server.server_close()

    PORT = 0
    run_mock_publish_test()

    # ---- 4) cmd.exe smoke of the full bat (build skipped, upload skipped) ----
    # The notes-generation branch only runs when no curated notes file exists for
    # the installer's version. Park any curated file so the "generate, then hand
    # the generated path to the publisher" path is actually exercised: with the
    # redirect pointing at the pre-block value the old bat wrote the curated
    # .md and handed the publisher a .auto.md that never existed.
    setup = newest_setup()
    check(setup is not None, "found an installer under release\\ to smoke against")
    ver = version_of(setup)
    check(ver is not None, "parsed version from %s" % os.path.basename(setup))
    plain = os.path.join(REPO, "release-notes-%s.md" % ver)
    auto = os.path.join(REPO, "release-notes-%s.auto.md" % ver)
    parked = None
    if os.path.isfile(plain):
        parked = plain + ".parked"
        os.replace(plain, parked)
    if os.path.isfile(auto):
        os.remove(auto)

    try:
        before = set(os.listdir(REPO))
        env = dict(os.environ, GH_DRY_RUN="1", MB_SKIP_BUILD="1",
                   MB_SKIP_ANDROID="1",
                   GH_REPO="wangnan05563/MorningBrief", GH_TAG=ver)
        # cmd.exe runs under chcp 936 (GBK); decode console output as GBK.
        # A loaded machine can take several seconds per child process; the bat
        # now invokes ~10 external tools for preflight, so allow enough headroom.
        r = subprocess.run(
            ["cmd.exe", "/d", "/c", "(echo.)", "|", "call", BAT],
            capture_output=True, encoding="gbk", errors="replace", env=env, timeout=600)
        out = (r.stdout or "") + (r.stderr or "")
        check(r.returncode == 0, "cmd.exe smoke of 一键发布.bat exits 0 (rc=%d)" % r.returncode)
        check("[0/5] Preflight checks" in out,
              "smoke reaches preflight checks")
        check("[OK]   git version" in out and "[OK]   PowerShell available" in out
              and "[OK]   Python:" in out,
              "preflight detects git / PowerShell / Python")
        check("GitHub token loaded" in out or "no GH_TOKEN found" in out,
              "preflight reports token status without echoing the value")
        check("gh CLI" in out and "GitHub remote:" in out and "worktree" in out,
              "preflight checks gh CLI fallback, remote and worktree")
        check("[FAIL]" not in out,
              "preflight raises no failure in DRY-RUN smoke")
        check("DRY-RUN" in out, "smoke reaches DRY-RUN publish step")
        check("Locating installer" in out and "Version :" in out,
              "smoke locates installer + parses version")
        check("[3/5] Building Android release" in out and "MB_SKIP_ANDROID set" in out,
              "smoke reaches Android step and honours MB_SKIP_ANDROID")
        check("[5/5] Publishing" in out,
              "smoke reaches the multi-asset publish step")
        check("Publish Complete" in out, "smoke reaches Publish Complete")
        check(os.path.isfile(auto), "smoke wrote generated notes to %s" % os.path.basename(auto))
        check(not os.path.isfile(plain), "generated notes did not land in the curated .md")
        body = open(auto, encoding="utf-8").read() if os.path.isfile(auto) else ""
        check(re.search(r"^[0-9a-f]{7} ", body, re.M) is not None,
              "generated notes carry git log commits (stderr redirect not passed to git)")

        # cleanup any release-notes-*.auto.md generated during the smoke
        after = set(os.listdir(REPO))
        for f in (after - before):
            if f.startswith("release-notes-") and f.endswith(".auto.md"):
                try:
                    os.remove(os.path.join(REPO, f))
                    print("cleaned up generated notes:", f)
                except OSError:
                    pass
    finally:
        if parked:
            os.replace(parked, plain)
        if os.path.isfile(auto):
            os.remove(auto)

    print("\nALL CHECKS PASSED")
    return 0


if __name__ == "__main__":
    sys.exit(main())
