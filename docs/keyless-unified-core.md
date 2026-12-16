# Keyless standalone CORE

The opt-in `WORK_UNSIGNED_CORE=true` mode compiles a single ordinary functional CORE without signing variables, aligns it and produces only `core-unsigned.apk` and `SHA256SUMS`. It deliberately does not trust separately installed legacy companions and rejects attempts to configure companion pins. The exact module SPKI remains optional and independently pinned; the public structural check supplies no trusted module or CGM identity. A resulting file is not installable, not a release, and never sent to the owner as one. Private owner signing, selection of applicable source/module identities, separately preserved companion data, and acceptance of the signed APK are separate gates.

### Opt-in first journal restore

`WORK_STANDALONE_RESTORE_CORE_CERT_SHA256` is an optional, nonzero lowercase SHA-256 of the independently approved current CORE signing certificate. It is not a key. It is only accepted by the keyless single-CORE build. Leave it unset to omit the Activity and writer. The opt-in build embeds the pin and exact version; the internal Android 16 route checks the actual current single installed signer, package, UID, version, ordinary flags, and local profile state before native confirmation and during the existing write fence. It does not activate a companion route or merge journals.

Before private signing, compare the unsigned digest with its independently approved value. Sign outside public CI. Verify the signed APK against the independently approved signer and unchanged unsigned payload with `tools/verify-signed-core-payload.py`; pass the same approved signer pin as the build input. CI exercises this option only with disposable certificates, and must not stage, publish, or sign a personal release. Enrollment, clinical readiness, and owner acceptance remain separate.

### Before considering an in-place update

Use `tools/verify-signed-core-upgrade.py` on private, independently identified APK files after the offline signing step. Supply the approved historic digest and version, the accepted unsigned digest, expected candidate version, and current certificate digest from the independent approval record. The preflight refuses an unapproved baseline, changed payload or signer, another package, trial flags or a non-increasing version. Use `--require-restore` when this release is supposed to carry the internal pinned restore route. This file proof does not install anything or test SQLite data preservation; a separate device acceptance remains necessary. Public jobs only use newly generated disposable fixtures, never the owner's historical APK or key.

### Existing standalone CORE store

The private wrapper `tools/sign-single-owner-core.py` can read just the existing owner CORE PKCS#12 on Linux, without loading M01–M03. The file must be owner-only, regular and not a symlink; the entry alias is `glucopapa` and the existing bundle password format is required. The two credential modes are mutually exclusive. This is not the Windows four-package helper and does not create a new key.

The wrapper still verifies the exact historical CORE, the unsigned candidate digest/version, the catalogue and independently approved module key before loading credentials, and refuses to retain output until the original signer and signed payload checks pass. Inert-input tests and a negative check with missing module trust do not prove compatibility with a particular owner store; no actual signing was done.
