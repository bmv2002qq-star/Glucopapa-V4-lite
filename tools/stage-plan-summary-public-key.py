"""Stage only a canonical, independently pinned RSA-2048 SPKI public key."""
from pathlib import Path
import hashlib, hmac, re, subprocess, sys

source, pin, dest = sys.argv[1:]
try:
    if not re.fullmatch(r"[0-9a-f]{64}", pin):
        raise ValueError("Expected a lower-case SHA-256 pin")
    with Path(source).open("rb") as src:
        der = src.read(4097)
    if not 0 < len(der) <= 4096:
        raise ValueError("Public key length outside limit")
    if not hmac.compare_digest(hashlib.sha256(der).hexdigest(), pin):
        raise ValueError("Module key fingerprint mismatch")
    def openssl(args):
        return subprocess.run(["openssl", *args], input=der, stdout=subprocess.PIPE,
                              stderr=subprocess.DEVNULL, check=True, timeout=5).stdout
    if openssl(["pkey","-pubin","-inform","DER","-pubout","-outform","DER"]) != der:
        raise ValueError("Not a canonical SPKI DER public key")
    declared = openssl(["rsa","-pubin","-inform","DER","-text","-noout"])
    if b"Public-Key: (2048 bit)" not in declared:
        raise ValueError("Expected an RSA-2048 public key")
    openssl(["pkey","-pubin","-inform","DER","-pubcheck","-noout"])
    with Path(dest).open("xb") as out:
        out.write(der)
except (ValueError,OSError,subprocess.SubprocessError):
    raise SystemExit("Module public key rejected; no fallback key is permitted")
