# Separate private signing of the single V4 Lite CORE

This is a release procedure, not permission to use a key, approval of an APK, or a medical certification. The public CI rehearsal uses disposable credentials only. The real flow stays private after accepting the public source revision. Never put the owner's APK, private signing key, credential, archive, or medical record in GitHub, Actions, logs or issue attachments.

## Receipt A: candidate input

- Freeze one reviewed commit and product tree; list toolchain and exact build options. Identify package `org.glukopapa.v4.lite.core`, approved prior version and strictly higher candidate version. Public structural candidates with missing trust pins are not candidates for signing.
- In the protected build boundary, compile **one ordinary aligned unsigned CORE**, not a split, four-APK set, or disposable-signed fixture. Supply independently approved public module trust and any applicable source/restore pins. No private signing material is required by the builder.
- Record only in the approved private receipt: exact unsigned digest, version, signer certificate fingerprint expected from the historic installation, approved baseline digest, and module key fingerprint. Do not infer those fields from the files being validated. List applicable legacy companion storage preservation checks and whether first restore is part of this candidate.

## Receipt B: private signer

- Verify receipt A and the exact unsigned digest before accessing the original CORE key through its protected boundary. If the original signing lineage or the exact baseline cannot be verified, stop. Do not generate a replacement key or use Android debug credentials.
- Sign the approved file to a separate path. Require the original approved certificate and Android 16 signature verification. The APK signing key and the module update key are distinct. Do not copy signer credentials into a command line, workspace, receipt, or transcript.

## Receipt C: independent verification before installing

- Verify only the exact approved baseline APK, original unsigned APK, and signed candidate. Run the public file-only `tools/verify-signed-core-upgrade.py` with the independently approved baseline/candidate versions and SHA-256 values and expected signer. Require the internal restore gate if applicable. For the unified CORE owner candidate, use the byte-identical [tested combined verifier](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/blob/aeb38f90916f04ae39aa1175f28a9dd0b3051db3/tools/verify-signed-core-upgrade.py) and pass both `--approved-module-spki-sha256` and `--dexdump`. Supply the approved module public-key digest independently of the APK being checked. Require `V4 EMBEDDED MODULE SPKI AND COMPILED PIN PASS` as well as the signature and unchanged-payload checks. A run without the module flags does not satisfy owner preflight.
- Confirm alignment, one ordinary package, unchanged archive payload, no unexpected trust configuration, matching signed SHA-256 and expected current certificate; compare with the approval record, not a value copied from the generated candidate. Stop on a single mismatch. Temporary APKs from public labs cannot substitute for the owner baseline.
- Only after clinical/calculation gates and the release requirements allow it, use the exact signed APK for controlled Android 16 acceptance. Preserve the existing install: no uninstall, wipe, or replacement of the only copy. Privately confirm required journal/legacy data continuity and separately signed module install/rejection/rollback. A successful offline preflight is not a database or owner-acceptance test.

## Existing rehearsals (do not repeat unchanged)

- [GP166](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49512257036) one aligned unsigned CORE, structural checks only.
- [GP167](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49513813914) separate disposable signing and unchanged contents; wrong signer/digest/payload rejected.
- [GP179](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49536638516) temporary signed file-to-file transition accepted; bad baseline digest, wrong signer and unchanged version refused.
- [GP165](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49510068926) and [GP172](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49523561389) separately prove synthetic data behavior only.

- [GP184](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49543016720/job/152536906523) actual D8/dexdump on ordinary keyless CORE accepted the independently approved disposable module SPKI and refused both a wrong approved digest and a replaced DER inconsistent with the compiled runtime pin. The verified optional preflight on the module-pin work branch takes `--approved-module-spki-sha256` and `--dexdump`; the existing signed/unsigned payload comparison remains required. No owner signing or installation occurred.

- [Combined offline CLI rehearsal](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/49548460353/job/152555939683) verified a disposable same-certificate 1016 → 1017 transition and the pinned module key in one run. APK v3 verification, package/version, independently approved digests, and unchanged signed payload all passed. The requested module check refused an incomplete invocation without both the approved pin and dexdump. No Android install, owner certificate, key, or real data involved.
