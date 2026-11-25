#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""COS upload/delete/verify helper for MorningBrief Android releases.

Requires qcloud_cos (Tencent COS Python SDK). Run with a Python that can import
it, e.g. the repo venv: .venv\\Scripts\\python.exe.

Config (environment or nearest .env):
    COS_SECRET_ID, COS_SECRET_KEY, COS_BUCKET, COS_REGION (default ap-guangzhou)

Commands:
    upload --put "local=key" ... [--state-file path]
    delete --key key ...
    verify --key key ...
"""
import argparse
import json
import mimetypes
import os
import sys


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


def _client():
    from qcloud_cos import CosConfig, CosS3Client
    secret_id = os.environ.get("COS_SECRET_ID", "").strip()
    secret_key = os.environ.get("COS_SECRET_KEY", "").strip()
    bucket = os.environ.get("COS_BUCKET", "").strip()
    region = os.environ.get("COS_REGION", "ap-guangzhou").strip() or "ap-guangzhou"
    missing = [n for n, v in (
        ("COS_SECRET_ID", secret_id),
        ("COS_SECRET_KEY", secret_key),
        ("COS_BUCKET", bucket),
    ) if not v]
    if missing:
        raise RuntimeError("缺少 COS 配置：%s" % ", ".join(missing))
    cfg = CosConfig(Region=region, SecretId=secret_id, SecretKey=secret_key, Scheme="https")
    return CosS3Client(cfg), bucket


def _write_state(path, keys):
    if not path:
        return
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump({"keys": keys}, f, ensure_ascii=False, indent=2)
    os.replace(tmp, path)


def cmd_upload(args):
    client, bucket = _client()
    keys = []
    _write_state(args.state_file, keys)
    for spec in args.put:
        if "=" not in spec:
            raise RuntimeError("--put 需要 local=key 格式：%s" % spec)
        local, key = spec.split("=", 1)
        local, key = os.path.abspath(local), key.lstrip("/")
        if not os.path.isfile(local):
            raise RuntimeError("文件不存在：%s" % local)
        ctype = mimetypes.guess_type(local)[0] or "application/octet-stream"
        with open(local, "rb") as f:
            body = f.read()
        kwargs = {
            "Bucket": bucket,
            "Key": key,
            "Body": body,
            "ContentType": ctype,
        }
        try:
            client.put_object(CacheControl="public,max-age=300", **kwargs)
        except Exception as exc:
            # Some SDK/bucket combinations reject CacheControl; retry once without it.
            if "CacheControl" in str(exc):
                client.put_object(**kwargs)
            else:
                raise
        keys.append(key)
        _write_state(args.state_file, keys)
        print("uploaded %s -> %s" % (local, key))
    print(json.dumps({"bucket": bucket, "keys": keys}, ensure_ascii=False))
    return 0


def cmd_delete(args):
    client, bucket = _client()
    for key in args.key:
        client.delete_object(Bucket=bucket, Key=key.lstrip("/"))
        print("deleted %s" % key)
    return 0


def cmd_verify(args):
    client, bucket = _client()
    missing = []
    for key in args.key:
        try:
            client.head_object(Bucket=bucket, Key=key.lstrip("/"))
            print("ok %s" % key)
        except Exception:
            missing.append(key)
    if missing:
        print("ERROR: COS 对象缺失：%s" % ", ".join(missing), file=sys.stderr)
        return 1
    return 0


def cmd_get(args):
    client, bucket = _client()
    try:
        resp = client.get_object(Bucket=bucket, Key=args.key.lstrip("/"))
        body = resp["Body"].read()
        with open(args.output, "wb") as f:
            f.write(body)
        print("downloaded %s -> %s" % (args.key, args.output))
        return 0
    except Exception as exc:
        if args.optional and ("404" in str(exc) or "NoSuchKey" in str(exc)):
            print("missing %s" % args.key)
            return 0
        print("ERROR: 读取 COS 对象失败：%s" % exc, file=sys.stderr)
        return 1


def main():
    _load_dotenv()
    parser = argparse.ArgumentParser(description="MorningBrief COS release helper")
    sub = parser.add_subparsers(dest="command", required=True)

    p_up = sub.add_parser("upload")
    p_up.add_argument("--put", action="append", default=[], required=True,
                      help="local=key; repeatable")
    p_up.add_argument("--state-file", default="")
    p_up.set_defaults(func=cmd_upload)

    p_del = sub.add_parser("delete")
    p_del.add_argument("--key", action="append", default=[], required=True)
    p_del.set_defaults(func=cmd_delete)

    p_ver = sub.add_parser("verify")
    p_ver.add_argument("--key", action="append", default=[], required=True)
    p_ver.set_defaults(func=cmd_verify)

    p_get = sub.add_parser("get")
    p_get.add_argument("--key", required=True)
    p_get.add_argument("--output", required=True)
    p_get.add_argument("--optional", action="store_true")
    p_get.set_defaults(func=cmd_get)

    args = parser.parse_args()
    try:
        return args.func(args)
    except Exception as exc:
        print("ERROR: %s" % exc, file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
