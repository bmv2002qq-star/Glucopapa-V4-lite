#!/usr/bin/env bash
# One recordkeeping APK; does not need the signing key of CORE or any other module.
set -euo pipefail
cd "$(dirname "$0")/.."
role="${1:?m02 or m03}"
case "$role" in m02|m03) ;; *) exit 2 ;; esac
: "${2:?Output directory}" "${ANDROID_SDK_ROOT:?}" "${JAVA_HOME:?}" "${WORK_ENTRY_KEYSTORE:?}" \
  "${WORK_ENTRY_PASS:?}" "${WORK_ENTRY_ALIAS:?}" "${WORK_ENTRY_VERSION_CODE:?}" "${WORK_CORE_SIGNER_SHA256:?}"
[[ "$WORK_ENTRY_VERSION_CODE" =~ ^[1-9][0-9]{0,8}$ && "$WORK_CORE_SIGNER_SHA256" =~ ^[0-9a-f]{64}$ ]]
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
platform="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
mkdir -p "$2"; out="$(realpath "$2")"
[[ ! -e "$out/$role.apk" ]]
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir "$tmp/classes" "$tmp/dex"
printf 'package org.glukopapa.v4.lite.working; final class EntryCorePin { static final String SHA="%s"; }\n' \
  "$WORK_CORE_SIGNER_SHA256" > "$tmp/EntryCorePin.java"
bound_trial="${WORK_ENTRY_BOUND_TRIAL:-false}"
personal_recovery="${WORK_PERSONAL_RECOVERY_ENTRY:-false}"
[[ "$bound_trial" == true || "$bound_trial" == false ]]
[[ "$personal_recovery" == true || "$personal_recovery" == false ]]
if [[ "$personal_recovery" == true ]]; then
  [[ "$bound_trial" == false && "$WORK_ENTRY_VERSION_CODE" -ge 2 ]] || { echo "Personal recording cannot use QA entry mode." >&2; exit 2; }
fi
entry_sources=()
for source in contracts/working/android/org/glukopapa/v4/lite/working/*.java; do
  case "${source##*/}" in
    BoundFactClient.java|BoundCapabilities.java) [[ "$bound_trial" == true ]] || continue ;;
    WorkBoundRecordingClient.java) [[ "$bound_trial" == true || "$personal_recovery" == true ]] || continue ;;
    PersonalRecovery*.java) [[ "$personal_recovery" == true ]] || continue ;;
  esac
  entry_sources+=("$source")
done
if [[ "$personal_recovery" == true ]]; then
  cat > "$tmp/EntryAttemptPort.java" <<'JAVA'
package org.glukopapa.v4.lite.working;
import android.content.Context;
import static org.glukopapa.v4.lite.working.WorkingFactProposalClient.*;
final class EntryAttemptPort {
    // Never select the v1 recording path in a personal recovery-capable companion.
    static boolean boundEnabled(Context context){return true;}
    private static CoreEndpoint bound(CoreEndpoint ordinary){
        return new CoreEndpoint("org.glukopapa.v4.lite.core.attempts",ordinary.packageName(),ordinary.signerSha256());
    }
    private static java.util.function.BooleanSupplier ready(Context context){
        return PersonalRecoveryPeerContract.recordingReady(context,EntryCorePin.SHA);
    }
    static Draft prepare(Context context,CoreEndpoint ordinary,Draft draft){
        return WorkBoundRecordingClient.issue(context,bound(ordinary),draft,ready(context));
    }
    static State offer(Context context,CoreEndpoint ordinary,Draft draft,boolean bound){
        return WorkBoundRecordingClient.offer(context,bound(ordinary),draft,ready(context));
    }
    static Receipt lookup(Context context,CoreEndpoint ordinary,Draft draft,boolean bound){
        return WorkBoundRecordingClient.lookup(context,bound(ordinary),draft,ready(context));
    }
}
JAVA
elif [[ "$bound_trial" == true ]]; then
  cat > "$tmp/EntryAttemptPort.java" <<'JAVA'
package org.glukopapa.v4.lite.working;
import android.content.Context;
import static org.glukopapa.v4.lite.working.WorkingFactProposalClient.*;
final class EntryAttemptPort {
    static boolean boundEnabled(Context context){return BoundFactClient.enabled(context);}
    private static CoreEndpoint bound(CoreEndpoint v1){
        return new CoreEndpoint("org.glukopapa.v4.lite.core.attempts",v1.packageName(),v1.signerSha256());
    }
    static Draft prepare(Context context,CoreEndpoint ordinary,Draft draft){
        return BoundFactClient.issue(context,bound(ordinary),draft);
    }
    static State offer(Context context,CoreEndpoint ordinary,Draft draft,boolean boundTrial){
        return boundTrial?BoundFactClient.offer(context,bound(ordinary),draft):WorkingFactProposalClient.offer(context,ordinary,draft);
    }
    static Receipt lookup(Context context,CoreEndpoint ordinary,Draft draft,boolean boundTrial){
        return boundTrial && draft.proof()!=null?BoundFactClient.lookup(context,bound(ordinary),draft)
            :WorkingFactProposalClient.lookup(context,ordinary,draft);
    }
}
JAVA
else
  cat > "$tmp/EntryAttemptPort.java" <<'JAVA'
package org.glukopapa.v4.lite.working;
import android.content.Context;
import static org.glukopapa.v4.lite.working.WorkingFactProposalClient.*;
final class EntryAttemptPort {
    static boolean boundEnabled(Context context){return false;}
    static Draft prepare(Context context,CoreEndpoint ordinary,Draft draft){return null;}
    static State offer(Context context,CoreEndpoint ordinary,Draft draft,boolean boundTrial){
        return boundTrial?State.UNAVAILABLE:WorkingFactProposalClient.offer(context,ordinary,draft);
    }
    static Receipt lookup(Context context,CoreEndpoint ordinary,Draft draft,boolean boundTrial){
        return boundTrial?Receipt.absent(ReceiptState.UNAVAILABLE):WorkingFactProposalClient.lookup(context,ordinary,draft);
    }
}
JAVA
fi
m02_sources=()
if [[ "$role" == m02 ]]; then
  m02_sources=(modules/m02/catalog/src/main/java/org/glukopapa/v4/lite/plate/ManualCatalog.java
    modules/m02/domain/src/main/java/org/glukopapa/v4/lite/plate/PortionLedger.java
    modules/m02/working/catalog/org/glukopapa/v4/lite/plate/PrivateManualCatalog.java)
fi
"$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$platform" -d "$tmp/classes" \
  contracts/src/main/java/org/glukopapa/v4/lite/contract/{FactCodec,FactIntent}.java \
  core/working/java/org/glukopapa/v4/lite/working/WorkingFactPayload.java \
  "${entry_sources[@]}" "${m02_sources[@]}" "$tmp/EntryAttemptPort.java" \
  modules/"$role"/working/app/org/glukopapa/v4/lite/working/*.java "$tmp/EntryCorePin.java"
"$JAVA_HOME/bin/jar" cf "$tmp/client.jar" -C "$tmp/classes" .
"$tools/d8" --release --min-api 34 --lib "$platform" --output "$tmp/dex" "$tmp/client.jar"
manifest="modules/$role/working/AndroidManifest.xml"
if [[ "$bound_trial" == true ]]; then
  sed -e '/<application /a\        <meta-data android:name="org.glukopapa.v4.lite.internalAttemptV2" android:value="true"/>' \
    -e '/<\/queries>/i\        <provider android:authorities="org.glukopapa.v4.lite.core.attempts"/>' "$manifest" > "$tmp/TrialManifest.xml"
  grep -q org.glukopapa.v4.lite.internalAttemptV2 "$tmp/TrialManifest.xml"
  manifest="$tmp/TrialManifest.xml"
elif [[ "$personal_recovery" == true ]]; then
  sed -e '/<application /a\        <meta-data android:name="org.glukopapa.v4.lite.personalRecoveryEntryV1" android:value="true"/>' \
    -e '/<\/queries>/i\        <provider android:authorities="org.glukopapa.v4.lite.core.attempts"/>' \
    -e "/<\/application>/i\\        <provider android:name=\"org.glukopapa.v4.lite.working.PersonalRecoveryEntryProvider\" android:authorities=\"org.glukopapa.v4.lite.$role.recovery\" android:exported=\"true\" android:grantUriPermissions=\"false\"/>" \
    "$manifest" > "$tmp/PersonalRecoveryEntry.xml"
  manifest="$tmp/PersonalRecoveryEntry.xml"
fi
"$tools/aapt2" link -I "$platform" --manifest "$manifest" \
  --version-code "$WORK_ENTRY_VERSION_CODE" --version-name "0.1.$WORK_ENTRY_VERSION_CODE" -o "$tmp/unsigned.apk"
(cd "$tmp/dex"; zip -q "$tmp/unsigned.apk" classes*.dex)
"$tools/zipalign" -f 4 "$tmp/unsigned.apk" "$tmp/aligned.apk"
"$tools/apksigner" sign --ks "$WORK_ENTRY_KEYSTORE" --ks-key-alias "$WORK_ENTRY_ALIAS" --ks-pass env:WORK_ENTRY_PASS \
  --out "$tmp/$role.apk" "$tmp/aligned.apk"
pin="$("$JAVA_HOME/bin/keytool" -exportcert -keystore "$WORK_ENTRY_KEYSTORE" -storepass:env WORK_ENTRY_PASS \
  -alias "$WORK_ENTRY_ALIAS" | sha256sum | cut -d ' ' -f 1)"
gate=()
if [[ "$personal_recovery" == true ]]; then gate+=(--personal-recovery); fi
python3 tests/work-apk/check.py "$role" "$tmp/$role.apk" --signer "$pin" --build-tools "$tools" "${gate[@]}"
cp "$tmp/$role.apk" "$out/$role.apk"
