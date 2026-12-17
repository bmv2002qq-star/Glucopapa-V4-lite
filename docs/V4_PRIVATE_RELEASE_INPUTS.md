# V4 Lite private release input card

This card contains public evidence and unset inputs only. No key, password, patient data, private catalogue, owner APK or device identifier belongs in Git. Re-check the approved source before freezing a candidate. No output has been privately signed.

| Input | Verified or pending |
|---|---|
| Single-CORE source anchor reviewed 17 Dec | `795f8a546a7573a862e8dd3fd6f0abf35879fbde` (source tree `a710c92282174c1b6d7c6bea8442915b6a893feb`). Includes native Q17 review, stale attempt fence and durable canonical session request. |
| Repeatable unsigned packer | `tools/build-work-pair.sh`, blob `867e01d375ec566603feb9f4d8a824684b65dbbf`. Existing keyless proof applied to earlier runtime source, not to this prospective personal payload. |
| Local signing wrapper | `tools/sign-single-owner-core.py`, blob `4edc8285617da12b15b841197d56ab104217082f` (see actual blob pin in the source anchor). It verifies module trust and candidate bytes before accessing credentials. |
| Approved historic CORE baseline accepted by current wrapper | Package `org.glukopapa.v4.lite.core`, version code 1002, SHA-256 `622e4cd5cede605f5443ecacafcd5b0d17148e3e788fb81d5b878215e8d95d51`. Historical baseline is not proof of what is installed today. |
| Original CORE certificate | SHA-256 `929f5562a88131b30a01cd10dd783442a293cfaa1ab0b82ec92026d76c30649b`. Do not replace this signer. This is not the module signing identity. |
| Inputs still needed privately | Actual applicable installed CORE package/version and certificate before an upgrade; approved module-verifier public DER **and** independently confirmed SHA-256 pin; approved catalogue revision/digest only if included; approved exact xDrip package/version/cert/APK digest only if configuring it. |
| Candidate version and digest | Not set. Select version above the actual applicable installed baseline and compute the exact unsigned SHA-256 only after freezing source and approved build inputs. Never reuse the former 1029 digest as the new candidate. |
| Signing and verification | Sign locally outside public CI with existing CORE signer. Verify signer, package/version, exact unsigned payload and approved module identity. Separately test an in-place Android 16 upgrade and a signed module update/rollback with no reinstall on the correct acceptance setup. |

The unbound keyless build is intentionally not a release and cannot pass the private wrapper's module gate. A synthetic module update result or the existence of the historical signing secret does not satisfy owner APK acceptance.
