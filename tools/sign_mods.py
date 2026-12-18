#!/usr/bin/env python3
"""
Dual-key Ed25519 minisign signer for Leather Client companion & bridge jars.

Hashes and signs every jar in assets/mods/versions.json (Alpha + Omega keys), updates all
SHA-1/SHA-256/SHA-512 digests, writes versions.json.alpha.sig & versions.json.omega.sig,
and optionally builds a signed .zip bundle for uploading to /admin -> Mod Assets.

Usage:
  python3 tools/sign_mods.py
  python3 tools/sign_mods.py --version 2.9 --bundle
"""

import argparse
import base64
import datetime
import hashlib
import json
import os
import sys
import zipfile
from pathlib import Path
from cryptography.hazmat.primitives.asymmetric.ed25519 import Ed25519PrivateKey

KEY_DIR = Path(os.environ.get("LEATHER_SIGNING_KEY_DIR", str(Path.home() / "Desktop" / "certs")))
REPO_ROOT = Path(__file__).resolve().parent.parent
MANIFEST_PATH = REPO_ROOT / "assets" / "mods" / "versions.json"


def minisign_sign_prehashed(
    priv: Ed25519PrivateKey,
    key_id: bytes,
    data: bytes,
    untrusted_comment: str,
    trusted_comment: str,
) -> str:
    prehash = hashlib.blake2b(data, digest_size=64).digest()
    sig = priv.sign(prehash)
    global_sig = priv.sign(sig + trusted_comment.encode("utf-8"))
    sig_line = base64.b64encode(b"ED" + key_id + sig).decode("ascii")
    global_line = base64.b64encode(global_sig).decode("ascii")
    sig_text = (
        f"untrusted comment: {untrusted_comment}\n"
        f"{sig_line}\n"
        f"trusted comment: {trusted_comment}\n"
        f"{global_line}\n"
    )
    return base64.b64encode(sig_text.encode("utf-8")).decode("ascii")


def load_key(name: str):
    key_path = KEY_DIR / f"mod-{name}.json"
    if not key_path.exists():
        sys.exit(f"Missing signing key: {key_path}")
    rec = json.loads(key_path.read_text())
    priv = Ed25519PrivateKey.from_private_bytes(base64.b64decode(rec["priv_b64"]))
    key_id = bytes.fromhex(rec["key_id"])
    return priv, key_id


def sign_jar_file(rel_path: str, alpha, omega):
    full = REPO_ROOT / rel_path
    if not full.is_file():
        sys.exit(f"Missing jar referenced in manifest: {full}")
    raw = full.read_bytes()
    if not raw.startswith(b"PK\x03\x04"):
        sys.exit(f"Refusing to sign non-ZIP/JAR file: {full}")
    sha1_hex = hashlib.sha1(raw).hexdigest()
    sha256_hex = hashlib.sha256(raw).hexdigest()
    sha512_hex = hashlib.sha512(raw).hexdigest()
    size = len(raw)
    tc = f"leather-mod-v1|path={rel_path}|sha256={sha256_hex}|sha512={sha512_hex}|bytes={size}"
    sig_alpha = minisign_sign_prehashed(alpha[0], alpha[1], raw, f"alpha:{rel_path}", tc)
    sig_omega = minisign_sign_prehashed(omega[0], omega[1], raw, f"omega:{rel_path}", tc)
    return {
        "sha1": sha1_hex,
        "sha256": sha256_hex,
        "sha512": sha512_hex,
        "size": size,
        "sig_alpha": sig_alpha,
        "sig_omega": sig_omega,
    }


def main():
    ap = argparse.ArgumentParser(description="Dual-sign Leather Client companion & bridge jars.")
    ap.add_argument("--version", help="Set manifest version before signing (e.g. 2.9)")
    ap.add_argument("--bundle", action="store_true", help="Also package a signed .zip bundle for /admin upload")
    args = ap.parse_args()

    alpha = load_key("alpha")
    omega = load_key("omega")
    manifest = json.loads(MANIFEST_PATH.read_text())

    if args.version:
        manifest["version"] = args.version.strip()
    manifest["generated_at"] = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

    cache = {}

    def get_sig(rel_path: str):
        if rel_path not in cache:
            cache[rel_path] = sign_jar_file(rel_path, alpha, omega)
            print(f"  signed {rel_path} ({cache[rel_path]['size']:,} bytes)")
        return cache[rel_path]

    for mc_ver, entry in manifest.get("minecraft", {}).items():
        if "companion" in entry:
            info = get_sig(entry["companion"])
            entry["companion_sha1"] = info["sha1"]
            entry["companion_sha256"] = info["sha256"]
            entry["companion_sha512"] = info["sha512"]
            entry["companion_size"] = info["size"]
            entry["companion_sig_alpha"] = info["sig_alpha"]
            entry["companion_sig_omega"] = info["sig_omega"]
            mods_comp = manifest.get("mods", {}).get("LeatherCompanion", {}).get("versions", {})
            if mc_ver in mods_comp:
                mods_comp[mc_ver]["sha1"] = info["sha1"]
                mods_comp[mc_ver]["sha256"] = info["sha256"]
        if "bridge" in entry:
            info = get_sig(entry["bridge"])
            entry["bridge_sha1"] = info["sha1"]
            entry["bridge_sha256"] = info["sha256"]
            entry["bridge_sha512"] = info["sha512"]
            entry["bridge_size"] = info["size"]
            entry["bridge_sig_alpha"] = info["sig_alpha"]
            entry["bridge_sig_omega"] = info["sig_omega"]
            mods_br = manifest.get("mods", {}).get("LeatherBridge", {}).get("versions", {})
            if mc_ver in mods_br:
                mods_br[mc_ver]["sha1"] = info["sha1"]
                mods_br[mc_ver]["sha256"] = info["sha256"]

    manifest_bytes = (json.dumps(manifest, indent=2) + "\n").encode("utf-8")
    MANIFEST_PATH.write_bytes(manifest_bytes)

    m_sha256 = hashlib.sha256(manifest_bytes).hexdigest()
    m_sha512 = hashlib.sha512(manifest_bytes).hexdigest()
    m_tc = f"leather-manifest-v1|sha256={m_sha256}|sha512={m_sha512}|bytes={len(manifest_bytes)}"

    alpha_sig = minisign_sign_prehashed(alpha[0], alpha[1], manifest_bytes, "alpha:versions.json", m_tc)
    omega_sig = minisign_sign_prehashed(omega[0], omega[1], manifest_bytes, "omega:versions.json", m_tc)

    alpha_path = MANIFEST_PATH.parent / "versions.json.alpha.sig"
    omega_path = MANIFEST_PATH.parent / "versions.json.omega.sig"
    alpha_path.write_text(alpha_sig + "\n")
    omega_path.write_text(omega_sig + "\n")
    print(f"\nSigned {len(cache)} unique jars + versions.json v{manifest.get('version')} (dual-key Alpha + Omega).")

    if args.bundle:
        out_zip = MANIFEST_PATH.parent / f"leather-mods-v{manifest.get('version')}.zip"
        with zipfile.ZipFile(out_zip, "w", compression=zipfile.ZIP_DEFLATED) as zf:
            zf.write(MANIFEST_PATH, "assets/mods/versions.json")
            zf.write(alpha_path, "assets/mods/versions.json.alpha.sig")
            zf.write(omega_path, "assets/mods/versions.json.omega.sig")
            for rel_path in sorted(cache.keys()):
                zf.write(REPO_ROOT / rel_path, rel_path)
        print(f"Bundled ready-to-upload archive: {out_zip}")


if __name__ == "__main__":
    main()
