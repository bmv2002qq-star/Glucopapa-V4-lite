"""Generate only nonmedical plan-summary fixtures on a disposable runner."""
from pathlib import Path
import struct
import subprocess
import sys

keys, out = map(Path, sys.argv[1:])

def expression(*ops):
    return sum(op << (4*i) for i, op in enumerate(ops))

for name, version, signer, code in (
    ("v1", 1, "module", expression(1,2,4,3,5)),
    ("v2", 2, "module", expression(1,1,5,2,4)),
    ("foreign", 3, "foreign", expression(1,2,4,3,5)),
):
    body = struct.pack(">8i", 0x47503132,1,0x504C414E,version,1,1,1,code)
    signature = subprocess.run(["openssl","dgst","-sha256","-sign",str(keys/(signer+".pem"))],
                               input=body, capture_output=True, check=True, timeout=5).stdout
    if len(signature) != 256:
        raise ValueError("Expected a 2048-bit module signature")
    with (out/(name+".gpmodule")).open("xb") as stream:
        stream.write(body + signature)
