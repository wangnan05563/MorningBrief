#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""GitHub Release tag/verification/rollback helpers (stdlib only).

Used by apps/android/scripts/android/release.ps1.
Token search order: GH_TOKEN / GITHUB_TOKEN environment -> nearest .env ->
git credential store. The token is never printed.

Commands:
    create-tag --repo owner/name --tag v1.0.0-20261126-001 --sha <commit>
    verify     --repo owner/name --tag v1.0.0-20261126-001 --expected APK ...
    rollback   --repo owner/name --tag v1.0.0-20261126-001
"""
import argparse
import json
import os
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request


def _load_dotenv():
    here = os.path.dirname(os.path.abspath(__file__))
    candidates = []
    cur = os.getcwd()
    for _ in range(4):
        p = os.path.join(cur, ".env")
        if p not in candidates:
            candidates.append(p)
        parent = os.path.dirname(cur)
        if parent == cur:
            break
        cur = parent
    p = os.path.join(here, ".env")
    if p not in candidates:
        candidates.append(p)
    for path in candidates:
        if not os.path.isfile(path):
            continue
        try:
            with open(path, encoding="utf-8") as f:
                for raw in f:
                    line = raw.strip()
                    if not line or line.startswith("#") or "=" not in line:
                        continue
                    k, v = line.split("=", 1)
                    k, v = k.strip(), v.strip()
                    if len(v) >= 2 and v[0] in ("'", '"') and v[-1] == v[0]:
                        v = v[1:-1]
                    if k and k not in os.environ:
                        os.environ[k] = v
        except Exception:
            pass


def _token():
    token = (os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN") or "").strip()
    if token:
        return token
    try:
        proc = subprocess.run(
            ["git", "credential", "fill"],
            input="protocol=https\nhost=github.com\n\n",
            capture_output=True,
            text=True,
            timeout=20,
        )
        for line in proc.stdout.splitlines():
            if line.startswith("password="):
                value = line[len("password="):].strip()
                if value:
                    return value
    except Exception:
        pass
    return ""


def _api(method, path, token, body=None):
    base = os.environ.get("GH_API_BASE", "https://api.github.com").rstrip("/")
    url = base + path
    data = None
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "MorningBrief-Release/1.0",
        "Authorization": "Bearer " + token,
    }
    if body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            raw = resp.read().decode("utf-8", "replace")
            return resp.status, (json.loads(raw) if raw else {})
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", "replace")
        try:
            parsed = json.loads(raw) if raw else {}
        except Exception:
            parsed = {"message": raw[:200]}
        return exc.code, parsed
    except Exception as exc:
        raise RuntimeError("GitHub API 请求失败：%s" % exc)


def _release_by_tag(repo, tag, token):
    status, payload = _api(
        "GET",
        "/repos/%s/releases/tags/%s" % (repo, urllib.parse.quote(tag, safe="")),
        token,
    )
    if status == 200:
        return payload
    if status == 404:
        return None
    raise RuntimeError("查询 Release 失败（HTTP %s）：%s" % (status, payload.get("message", "")))


def cmd_verify(args):
    token = _token()
    if not token:
        print("ERROR: 缺少 GitHub token（GH_TOKEN / GITHUB_TOKEN / git credential）", file=sys.stderr)
        return 2
    release = _release_by_tag(args.repo, args.tag, token)
    if not release:
        print("ERROR: Release 不存在：%s" % args.tag, file=sys.stderr)
        return 1
    names = sorted(a.get("name", "") for a in release.get("assets", []))
    expected = [x for x in args.expected if x]
    missing = [x for x in expected if x not in names]
    print(json.dumps({
        "tag": args.tag,
        "release_id": release.get("id"),
        "url": release.get("html_url"),
        "assets": names,
        "missing": missing,
    }, ensure_ascii=False, indent=2))
    if missing:
        print("ERROR: Release 资产缺失：%s" % ", ".join(missing), file=sys.stderr)
        return 1
    return 0


def cmd_create_tag(args):
    token = _token()
    if not token:
        print("ERROR: 缺少 GitHub token，无法创建远端 annotated tag", file=sys.stderr)
        return 2
    status, payload = _api(
        "POST",
        "/repos/%s/git/tags" % args.repo,
        token,
        {"tag": args.tag, "message": args.message, "object": args.sha, "type": "commit"},
    )
    if status not in (201, 200):
        print("ERROR: 创建 annotated tag 对象失败（HTTP %s）：%s" % (status, payload.get("message", "")), file=sys.stderr)
        return 1
    status, payload = _api(
        "POST",
        "/repos/%s/git/refs" % args.repo,
        token,
        {"ref": "refs/tags/%s" % args.tag, "sha": payload.get("sha")},
    )
    if status not in (201, 200):
        print("ERROR: 创建 tag ref 失败（HTTP %s）：%s" % (status, payload.get("message", "")), file=sys.stderr)
        return 1
    print(json.dumps({"tag": args.tag, "ref": "refs/tags/%s" % args.tag, "object": payload.get("object", {})}, ensure_ascii=False))
    return 0


def cmd_rollback(args):
    token = _token()
    if not token:
        print("ERROR: 缺少 GitHub token，无法回滚", file=sys.stderr)
        return 2
    ok = True
    release = _release_by_tag(args.repo, args.tag, token)
    if release:
        status, payload = _api(
            "DELETE", "/repos/%s/releases/%s" % (args.repo, release["id"]), token
        )
        if status not in (204, 200):
            print("ERROR: 删除 Release 失败（HTTP %s）：%s" % (status, payload.get("message", "")), file=sys.stderr)
            ok = False
        else:
            print("deleted release id=%s" % release["id"])
    else:
        print("release not found, skip")
    status, payload = _api(
        "DELETE",
        "/repos/%s/git/refs/tags/%s" % (args.repo, urllib.parse.quote(args.tag, safe="")),
        token,
    )
    if status in (204, 200, 404, 422):
        print("deleted ref tags/%s (HTTP %s)" % (args.tag, status))
    else:
        print("ERROR: 删除远端 tag 失败（HTTP %s）：%s" % (status, payload.get("message", "")), file=sys.stderr)
        ok = False
    return 0 if ok else 1


def main():
    _load_dotenv()
    parser = argparse.ArgumentParser(description="GitHub Release verify/rollback")
    sub = parser.add_subparsers(dest="command", required=True)

    p_verify = sub.add_parser("verify", help="verify release assets")
    p_verify.add_argument("--repo", required=True)
    p_verify.add_argument("--tag", required=True)
    p_verify.add_argument("--expected", action="append", default=[])
    p_verify.set_defaults(func=cmd_verify)

    p_tag = sub.add_parser("create-tag", help="create annotated tag through GitHub API")
    p_tag.add_argument("--repo", required=True)
    p_tag.add_argument("--tag", required=True)
    p_tag.add_argument("--sha", required=True)
    p_tag.add_argument("--message", default="")
    p_tag.set_defaults(func=cmd_create_tag)

    p_rollback = sub.add_parser("rollback", help="delete release and tag ref")
    p_rollback.add_argument("--repo", required=True)
    p_rollback.add_argument("--tag", required=True)
    p_rollback.set_defaults(func=cmd_rollback)

    args = parser.parse_args()
    return args.func(args)


if __name__ == "__main__":
    sys.exit(main())
