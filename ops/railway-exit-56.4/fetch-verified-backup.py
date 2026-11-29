#!/usr/bin/env python3
"""Fetch and authenticate the existing BLOFY DR archive on an independent host.
Interactive secrets only. Does not connect to or modify production PostgreSQL.
Run in a trusted terminal, with a root-only destination directory.
"""
import getpass
import hashlib
import json
import os
import pathlib
import re
import sys
import tempfile
from urllib.parse import urlsplit

import boto3
from botocore.config import Config
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

MAGIC = b"BLOFYDR1"
CHUNK = 1024 * 1024
MAX_BYTES = 6 * 1024**3

def prompt(name):
    value = getpass.getpass(name + ": ").strip()
    if not value:
        raise ValueError("missing_setting")
    return value

def main():
    os.umask(0o077)
    dest = pathlib.Path(sys.argv[1] if len(sys.argv) == 2 else "/stage")
    if not dest.is_dir() or dest.stat().st_mode & 0o077:
        raise ValueError("destination_not_private")
    output = dest / "verified-backup.dump"
    if output.exists():
        raise ValueError("verified_backup_already_exists")
    endpoint = prompt("BLOFY_BACKUP_ENDPOINT")
    parsed = urlsplit(endpoint)
    if parsed.scheme != "https" or not parsed.hostname or parsed.username or parsed.password or parsed.query or parsed.fragment:
        raise ValueError("invalid_https_endpoint")
    region = prompt("BLOFY_BACKUP_REGION")
    bucket = prompt("BLOFY_BACKUP_BUCKET")
    access = prompt("BLOFY_BACKUP_ACCESS_KEY_ID")
    secret = prompt("BLOFY_BACKUP_SECRET_ACCESS_KEY")
    key = bytes.fromhex(prompt("BLOFY_BACKUP_AES256_KEY_HEX"))
    if len(key) != 32:
        raise ValueError("invalid_aes_key")
    client = boto3.client("s3", endpoint_url=endpoint, region_name=region,
                          aws_access_key_id=access, aws_secret_access_key=secret,
                          config=Config(signature_version="s3v4", s3={"addressing_style":"virtual"},
                                        connect_timeout=10, read_timeout=60,
                                        retries={"max_attempts":3,"mode":"standard"}))
    receipt = client.get_object(Bucket=bucket, Key="blofy-dr/status/latest-verified.json")
    with receipt["Body"] as body:
        raw = body.read(4097)
    if len(raw) > 4096:
        raise ValueError("receipt_too_large")
    info = json.loads(raw)
    if info.get("schema") != "blofy-dr-receipt-v1" or not all(info.get(k) is True for k in (
        "upload_head_verified","downloaded_checksum_verified","decrypt_and_archive_verified")):
        raise ValueError("unverified_receipt")
    obj = info["archive_key"]
    sha = info["encrypted_sha256"]
    size = info["object_bytes"]
    if not re.fullmatch(r"blofy-dr/postgres/\d{4}/\d{2}/\d{2}/\d{6}Z-[a-f0-9]{12}\.dump\.gcm", obj):
        raise ValueError("invalid_archive_key")
    if not re.fullmatch(r"[a-f0-9]{64}",sha) or type(size) is not int or not 1000 <= size <= MAX_BYTES:
        raise ValueError("invalid_archive_metadata")
    head = client.head_object(Bucket=bucket, Key=obj)
    if head["ContentLength"] != size or head.get("Metadata",{}).get("sha256") != sha:
        raise ValueError("archive_metadata_mismatch")
    with tempfile.TemporaryDirectory(dir=dest, prefix=".restore-") as tmp:
        enc = pathlib.Path(tmp)/"archive.gcm"
        plain = pathlib.Path(tmp)/"archive.dump"
        response = client.get_object(Bucket=bucket, Key=obj)
        digest = hashlib.sha256()
        total = 0
        with response["Body"] as body, enc.open("wb") as f:
            for part in iter(lambda:body.read(CHUNK),b""):
                total += len(part)
                if total > size:
                    raise ValueError("archive_too_large")
                digest.update(part)
                f.write(part)
        if total != size or digest.hexdigest() != sha:
            raise ValueError("archive_integrity_mismatch")
        with enc.open("rb") as src, plain.open("wb") as dst:
            if src.read(8) != MAGIC:
                raise ValueError("archive_format_mismatch")
            nonce = src.read(12)
            src.seek(-16,2)
            tag = src.read(16)
            src.seek(20)
            remaining = size - 36
            decryptor = Cipher(algorithms.AES(key),modes.GCM(nonce,tag)).decryptor()
            while remaining:
                part = src.read(min(remaining,CHUNK))
                if not part:
                    raise ValueError("unexpected_eof")
                remaining -= len(part)
                dst.write(decryptor.update(part))
            dst.write(decryptor.finalize())
            dst.flush()
            os.fsync(dst.fileno())
        with plain.open("rb") as f:
            if f.read(5) != b"PGDMP":
                raise ValueError("not_postgres_custom_archive")
        os.link(plain,output)
    print(json.dumps({"ok":True,"archive_verified":True,"verified_at":info["verified_at"],
                      "encrypted_bytes":size,"database_restore_verified":False}))
if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print("BACKUP_FETCH_FAILED:"+type(exc).__name__, file=sys.stderr)
        sys.exit(1)
