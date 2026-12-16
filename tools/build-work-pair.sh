#!/usr/bin/env bash
# Assemble isolated, release-shaped candidates. Signing material must be provided out of tree.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${1:?Output directory}" "${JAVA_HOME:?}" "${ANDROID_SDK_ROOT:?}"
component="${2:-pair}"
unsigned_core="${WORK_UNSIGNED_CORE:-false}"
[[ "$unsigned_core" == true || "$unsigned_core" == false ]]
restore_probe="${WORK_RESTORE_UI_PROBE:-false}"
[[ "$restore_probe" == false || "$restore_probe" == true ]]
update_probe="${WORK_UPDATE_UI_PROBE:-false}"
[[ "$update_probe" == false || "$update_probe" == true ]]
install_probe="${WORK_INSTALL_UI_PROBE:-false}"
[[ "$install_probe" == false || "$install_probe" == true ]]
if [[ "$install_probe" == true ]]; then update_probe=true; fi
ledger_trial="${WORK_LEDGER_V2_TRIAL:-false}"
[[ "$ledger_trial" == false || "$ledger_trial" == true ]]
ledger_functional="${WORK_LEDGER_V2_FUNCTIONAL:-false}"
[[ "$ledger_functional" == false || "$ledger_functional" == true ]]
functional_bound_qa="${WORK_FUNCTIONAL_BOUND_QA:-false}"
[[ "$functional_bound_qa" == false || "$functional_bound_qa" == true ]]
functional_restore_qa="${WORK_FUNCTIONAL_BOUND_RESTORE_QA:-false}"
[[ "$functional_restore_qa" == false || "$functional_restore_qa" == true ]]
personal_recovery="${WORK_PERSONAL_RECOVERY_CORE:-false}"
[[ "$personal_recovery" == false || "$personal_recovery" == true ]]
first_restore_qa="${WORK_FUNCTIONAL_FIRST_RESTORE_QA:-false}"
[[ "$first_restore_qa" == false || "$first_restore_qa" == true ]]
if [[ "$first_restore_qa" == true ]]; then [[ "$functional_restore_qa" == true ]]; fi
if [[ "$functional_restore_qa" == true ]]; then
  [[ "$functional_bound_qa" == true ]]
fi
if [[ "$functional_bound_qa" == true ]]; then
  [[ "$ledger_functional" == true && "$component" == core ]]
fi
# The ordinary owner builder already rejects any non-false value of this probe flag.
bound_v1_mode="${WORK_V1_BOUND_PROBE:-false}"
case "$bound_v1_mode" in
  false) bound_v1_probe=false ;;
  true|saf) bound_v1_probe=true ;;
  *) echo "Unknown isolated V1 probe mode" >&2; exit 2 ;;
esac
if [[ "$bound_v1_probe" == true ]]; then
  [[ "$component" == core && "$ledger_trial" == false && "$restore_probe" == false && "$update_probe" == false && "$install_probe" == false ]]
fi
restore_ui_expression="$restore_probe"
if [[ "$bound_v1_mode" == saf ]]; then
  restore_ui_expression='("ranchu".equals(android.os.Build.HARDWARE) && android.os.Build.VERSION.SDK_INT == 36)'
fi
if [[ "$personal_recovery" == true ]]; then
  if [[ "$component" != core || "$ledger_functional" != true || "$ledger_trial" != false ||
        "$bound_v1_probe" != false || "$functional_bound_qa" != false || "$functional_restore_qa" != false ||
        "$first_restore_qa" != false || "$restore_probe" != false || "$update_probe" != false || "$install_probe" != false ]]; then
    echo "Personal recovery requires ordinary V2 CORE with all QA and installer modes off." >&2; exit 2
  fi
  [[ "${WORK_CORE_VERSION_CODE:-}" =~ ^[1-9][0-9]{0,8}$ && "$WORK_CORE_VERSION_CODE" -ge 2 ]]
  [[ "${WORK_M02_SIGNER_SHA256:-}" =~ ^[0-9a-f]{64}$ && "${WORK_M03_SIGNER_SHA256:-}" =~ ^[0-9a-f]{64}$ ]]
fi
bound_attempts=false
if [[ "$ledger_trial" == true || "$bound_v1_probe" == true || "$functional_bound_qa" == true || "$personal_recovery" == true ]]; then bound_attempts=true; fi
if [[ "$ledger_trial" == true ]]; then
  [[ "$component" == core && "$restore_probe" == false && "$update_probe" == false && "$install_probe" == false ]]
fi
if [[ "$ledger_functional" == true ]]; then
  if [[ "$component" != core || "$ledger_trial" != false || "$bound_v1_probe" != false ||
        "$restore_probe" != false || "$update_probe" != false || "$install_probe" != false ]]; then
    echo "Functional V2 is CORE-only and cannot be combined with trial, restore, or installer modes." >&2
    exit 2
  fi
fi
standalone_restore_pin="${WORK_STANDALONE_RESTORE_CORE_CERT_SHA256:-}"
standalone_restore=false
if [[ -v WORK_STANDALONE_RESTORE_CORE_CERT_SHA256 ]]; then
  if ! [[ "$unsigned_core" == true && "$standalone_restore_pin" =~ ^[0-9a-f]{64}$ && "$standalone_restore_pin" =~ [1-9a-f] ]]; then
    echo "Standalone first restore requires a nonzero certificate SHA-256 and the keyless CORE lane." >&2; exit 2
  fi
  standalone_restore=true
fi
case "$component" in
  core|m01|pair) ;;
  *) echo "Component must be core, m01 or pair" >&2; exit 2 ;;
esac
if [[ "$unsigned_core" == true ]]; then
  if [[ "$component" != core || "$ledger_functional" != true || "$ledger_trial" != false ||
        "$bound_v1_probe" != false || "$functional_bound_qa" != false || "$functional_restore_qa" != false ||
        "$first_restore_qa" != false || "$personal_recovery" != false ||
        "$restore_probe" != false || "$update_probe" != false || "$install_probe" != false ]]; then
    echo "Unsigned mode only accepts ordinary unified CORE." >&2; exit 2
  fi
  for variable in WORK_CORE_KEYSTORE WORK_CORE_ALIAS WORK_CORE_PASS WORK_M01_KEYSTORE WORK_M01_ALIAS WORK_M01_PASS WORK_M02_KEYSTORE WORK_M02_PASS WORK_M03_KEYSTORE WORK_M03_PASS V4_ANDROID_SIGNING_BUNDLE; do
    if [[ -v "$variable" ]]; then
      echo "Signing material must not be present in unsigned mode." >&2; exit 2
    fi
  done
  if ! [[ "${WORK_CORE_VERSION_CODE:-}" =~ ^[1-9][0-9]{3,8}$ && "$WORK_CORE_VERSION_CODE" -gt 1002 ]]; then
    echo "Unsigned CORE version must be greater than 1002." >&2; exit 2
  fi
  # A unified CORE does not extend trust to separately installed companion APKs.
  if [[ -n "${WORK_PEER_SIGNER_SHA256:-}${WORK_M02_SIGNER_SHA256:-}${WORK_M03_SIGNER_SHA256:-}" ]]; then
    echo "Companion pins are not allowed in unsigned unified mode." >&2; exit 2
  fi
  WORK_PEER_SIGNER_SHA256="$(printf '0%.0s' {1..64})"
elif [[ "$component" != m01 ]]; then
  : "${WORK_CORE_KEYSTORE:?}" "${WORK_CORE_ALIAS:?}" "${WORK_CORE_PASS:?}" "${WORK_CORE_VERSION_CODE:?}"
fi
if [[ "$component" != core ]]; then
  : "${WORK_M01_KEYSTORE:?}" "${WORK_M01_ALIAS:?}" "${WORK_M01_PASS:?}" "${WORK_M01_VERSION_CODE:?}"
fi
if [[ "$component" != pair ]]; then
  : "${WORK_PEER_SIGNER_SHA256:?Expected certificate of the installed companion}"
fi
tools="$ANDROID_SDK_ROOT/build-tools/34.0.0"
platform="$ANDROID_SDK_ROOT/platforms/android-35/android.jar"
mkdir -p "$1"; out="$(realpath "$1")"
[[ ! -e "$out/core.apk" && ! -e "$out/m01.apk" ]]
if [[ "$unsigned_core" == true && -n "$(find "$out" -mindepth 1 -maxdepth 1 -print -quit)" ]]; then
  echo "Unsigned output directory must be empty." >&2; exit 2
fi
# Optional reference-only data is staged out of tree for a private, unsigned CORE.
# Public Actions always run without this asset.
if [[ -e core/working/assets/reference-catalog.json || -L core/working/assets/reference-catalog.json ]]; then
  echo "Reference catalogue must not be stored in the source tree assets." >&2
  exit 2
fi
reference_catalog_requested=false
if [[ -v WORK_REFERENCE_CATALOG_JSON || -v WORK_REFERENCE_CATALOG_SHA256 ]]; then
  if [[ "$unsigned_core" != true || "$component" != core || "$ledger_functional" != true ||
        "${GITHUB_ACTIONS:-}" == true || "${WORK_REFERENCE_CATALOG_JSON:-}" != /* ||
        ! "${WORK_REFERENCE_CATALOG_SHA256:-}" =~ ^[a-f0-9]{64}$ ]]; then
    echo "Reference catalogue requires an offline unsigned CORE build, absolute file path and SHA-256." >&2
    exit 2
  fi
  reference_catalog_requested=true
fi
t="$(mktemp -d)"
trap 'rm -rf "$t"' EXIT
pin() {
  "$JAVA_HOME/bin/keytool" -exportcert -keystore "$1" -storepass:env "$2" -alias "$3" | sha256sum | cut -d ' ' -f 1
}
core_pin="${WORK_PEER_SIGNER_SHA256:-}"
m01_pin="${WORK_PEER_SIGNER_SHA256:-}"
if [[ "$component" != m01 && "$unsigned_core" == false ]]; then core_pin="$(pin "$WORK_CORE_KEYSTORE" WORK_CORE_PASS "$WORK_CORE_ALIAS")"; fi
if [[ "$component" != core ]]; then m01_pin="$(pin "$WORK_M01_KEYSTORE" WORK_M01_PASS "$WORK_M01_ALIAS")"; fi
[[ "$core_pin" =~ ^[0-9a-f]{64}$ && "$m01_pin" =~ ^[0-9a-f]{64}$ ]]
m02_pin="${WORK_M02_SIGNER_SHA256:-}"
m03_pin="${WORK_M03_SIGNER_SHA256:-}"
[[ -z "$m02_pin" || "$m02_pin" =~ ^[0-9a-f]{64}$ ]]
[[ -z "$m03_pin" || "$m03_pin" =~ ^[0-9a-f]{64}$ ]]
printf 'package org.glukopapa.v4.lite.working; final class WorkPairPins { static final String M01="%s", M02="%s", M03="%s"; }\n' \
  "$m01_pin" "$m02_pin" "$m03_pin" > "$t/WorkPairPins.java"
printf 'package org.glukopapa.v4.lite.working; final class WorkBuildFeatures { static final boolean RESTORE_UI = %s; static final boolean UPDATE_UI = %s; static final boolean INSTALL_UI = %s; static final boolean BOUND_ATTEMPTS = %s; static final boolean FIRST_RESTORE = %s; static final boolean PERSONAL_RECOVERY = %s; static final boolean STANDALONE_RESTORE = %s; }\n' \
  "$restore_ui_expression" "$update_probe" "$install_probe" "$bound_attempts" "$first_restore_qa" "$personal_recovery" "$standalone_restore" > "$t/WorkBuildFeatures.java"
mkdir "$t/client"
printf 'package org.glukopapa.v4.lite.m01; final class WorkPairPins { static final String CORE="%s"; }\n' "$core_pin" > "$t/client/WorkPairPins.java"

package_apk() {
  local comp="$1" manifest="$2" version="$3" assets="$4"; shift 4
  [[ "$version" =~ ^[1-9][0-9]{0,8}$ ]]
  mkdir -p "$t/$comp/classes" "$t/$comp/dex"
  "$JAVA_HOME/bin/javac" --release 17 -encoding UTF-8 -cp "$platform" -d "$t/$comp/classes" "$@"
  "$JAVA_HOME/bin/jar" cf "$t/$comp.jar" -C "$t/$comp/classes" .
  "$tools/d8" --release --min-api 34 --lib "$platform" --output "$t/$comp/dex" "$t/$comp.jar"
  local extra=()
  if [[ -n "$assets" ]]; then extra=(-A "$assets"); fi
  if [[ "$comp" == core ]]; then
    local local_res="$t/core-local-res.zip"
    "$tools/aapt2" compile --dir core/working/res -o "$local_res"
    extra+=(-R "$local_res" --auto-add-overlay)
  fi
  "$tools/aapt2" link -I "$platform" --manifest "$manifest" --version-code "$version" --version-name "0.1.$version" \
    "${extra[@]}" -o "$t/$comp-unsigned.apk"
  if [[ "$unsigned_core" == true && "$comp" == core ]]; then
    # Keep only deterministic ZIP metadata for freshly emitted DEX in keyless CORE.
    (cd "$t/$comp/dex" && TZ=UTC touch -t 200001010000 classes*.dex \
      && env -u ZIPOPT TZ=UTC zip -X -q "$t/$comp-unsigned.apk" classes*.dex)
  else
    (cd "$t/$comp/dex" && zip -q "$t/$comp-unsigned.apk" classes*.dex)
  fi
  "$tools/zipalign" -f 4 "$t/$comp-unsigned.apk" "$t/$comp-aligned.apk"
}
sign_and_verify() {
  "$tools/apksigner" sign --ks "$2" --ks-key-alias "$3" --ks-pass "env:$4" --out "$t/$1.apk" "$t/$1-aligned.apk"
  local qa_gate=()
  if [[ "$functional_bound_qa" == true && "$1" == core ]]; then
    qa_gate+=(--functional-bound-qa)
    if [[ "$functional_restore_qa" == true ]]; then qa_gate+=(--functional-bound-restore-qa); fi
  fi
  if [[ "$personal_recovery" == true && "$1" == core ]]; then qa_gate+=(--personal-recovery); fi
  python3 tests/work-apk/check.py "$1" "$t/$1.apk" --signer "$5" --build-tools "$tools" "${qa_gate[@]}"
}
files=()
if [[ "$component" != m01 ]]; then
  core_manifest=core/working/AndroidManifest.xml
  if [[ "$install_probe" == true ]]; then
    core_manifest="$t/InstallProbeManifest.xml"
    sed '/<uses-sdk/a\    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES"/>' \
      core/working/AndroidManifest.xml > "$core_manifest"
  fi
  core_assets=core/working/assets
  trial_sources=()
  if [[ "$ledger_trial" == true ]]; then
    core_manifest="$t/LedgerTrialManifest.xml"
    sed -e '/<application /a\        <meta-data android:name="org.glukopapa.v4.lite.internalLedgerV2" android:value="true"/>' \
      -e '/<\/application>/i\        <activity android:name="org.glukopapa.v4.lite.working.WorkCoreV2FilesActivity" android:exported="false"/>' \
      -e '/<\/application>/i\        <activity android:name="org.glukopapa.v4.lite.working.WorkCoreV2DetailsActivity" android:exported="false"/>' \
      -e '/<\/application>/i\        <provider android:name="org.glukopapa.v4.lite.working.WorkBoundAttemptProvider" android:authorities="org.glukopapa.v4.lite.core.attempts" android:exported="true" android:grantUriPermissions="false"/>' \
      core/working/AndroidManifest.xml > "$core_manifest"
    core_assets="$t/ledger-v2-assets"
    mkdir "$core_assets"
    cp core/working/assets/* core/working/correction/assets/v4-correction-migrate-v1-v2.sql "$core_assets/"
    trial_sources=(core/correction/src/main/java/org/glukopapa/v4/lite/correction/CorrectionCodec.java
      core/working/correction/org/glukopapa/v4/lite/working/*.java "$t/WorkCoreV2FilesActivity.java" "$t/WorkCoreV2DetailsActivity.java")
    cat > "$t/WorkCoreV2FilesActivity.java" <<'JAVA'
package org.glukopapa.v4.lite.working;
public final class WorkCoreV2FilesActivity extends WorkingV2FilesActivity {
    @Override protected boolean allowedPackage(){
        return WorkLedgerMode.V2 && "org.glukopapa.v4.lite.core".equals(getPackageName());
    }
    @Override protected boolean activeOwner(){return new WorkingOwnerState(this).ready();}
}
JAVA
    cat > "$t/WorkCoreV2DetailsActivity.java" <<'JAVA'
package org.glukopapa.v4.lite.working;
public final class WorkCoreV2DetailsActivity extends WorkingV2DetailActivity {
    @Override protected boolean allowedPackage(){
        return WorkLedgerMode.V2 && "org.glukopapa.v4.lite.core".equals(getPackageName());
    }
    @Override protected boolean activeOwner(){return new WorkingOwnerState(this).ready();}
}
JAVA
    cat > "$t/WorkLedgerMode.java" <<'JAVA'
package org.glukopapa.v4.lite.working;
final class WorkLedgerMode {
    static final boolean V2 = true;
    static final boolean FILES = true;
    static boolean functional(){return false;}
    static boolean canStart(android.content.Context c){return true;}
    static WorkingJournalReader reader(CoreFactLedger ledger,java.util.function.Supplier<String> owner) {
        return new WorkingJournalReader(ledger,new WorkingCorrectionJournalProjection(owner));
    }
    static void openExport(android.app.Activity activity){}
    static void openFiles(android.app.Activity activity) {
        activity.startActivity(new android.content.Intent(activity,WorkCoreV2FilesActivity.class));
    }
    static boolean canCorrect(android.content.Context c,CoreFactLedger db,String id,CoreFactLedger.Head head,long sequence){return false;} static boolean openExactCorrection(android.app.Activity a,String id,CoreFactLedger.Head head,long sequence){return false;} static boolean openLinkedCorrection(android.app.Activity a,String id,CoreFactLedger.Head head,long sequence,WorkingJournalLinkGrant.Exact request){return false;}
    static void openCorrections(android.app.Activity activity) {
        activity.startActivity(new android.content.Intent(activity,WorkCoreV2DetailsActivity.class));
    }
    static void attach(android.content.Context c) {
        if (!"ranchu".equals(android.os.Build.HARDWARE) || android.os.Build.VERSION.SDK_INT != 36)
            throw new IllegalStateException("Isolated Android 16 emulator only");
        CoreFactLedger.registerIsolatedV2((context,db)->{
            try(var sql=context.getAssets().open(WorkingCorrectionMigration.ASSET)){
                WorkingCorrectionMigration.apply(db,sql);
            }
        });
    }
}
JAVA
  elif [[ "$ledger_functional" == true ]]; then
    core_manifest="$t/FunctionalLedgerManifest.xml"
    sed -e '/android:name="org\.glukopapa\.v4\.lite\.working\.Work\(BackupActivity\|ModuleInspectionActivity\|ModuleInstallResult\)"/d' \
      -e '/<queries>/a\        <provider android:authorities="com.android.externalstorage.documents;com.android.providers.downloads.documents"/>' \
      -e '/<application /a\        <meta-data android:name="org.glukopapa.v4.lite.functionalLedgerV2" android:value="true"/>' \
      -e '/<\/application>/i\        <activity android:name="org.glukopapa.v4.lite.working.WorkCoreV2DetailsActivity" android:exported="false"/>' \
      -e '/<\/application>/i\        <activity android:name="org.glukopapa.v4.lite.working.WorkFunctionalExportActivity" android:exported="false"/>' \
      -e '/<\/application>/i\        <activity android:name="org.glukopapa.v4.lite.working.CoreLocalMealActivity" android:exported="false"/>' \
      -e '/<\/application>/i\        <activity android:name="org.glukopapa.v4.lite.working.CoreLocalInjectionActivity" android:exported="false"/>' \
      -e '/<\/application>/i\        <activity android:name="org.glukopapa.v4.lite.working.WorkReadOnlyModuleCheck" android:exported="false"/>' \
      -e '/<\/application>/i\        <activity android:name="org.glukopapa.v4.lite.working.WorkMealLinkPickerActivity" android:exported="true"/>' \
      -e '/<\/application>/i\        <activity android:name="org.glukopapa.v4.lite.working.WorkJournalLinkActivity" android:exported="true"/>' \
      core/working/AndroidManifest.xml > "$core_manifest"
    if [[ "$functional_bound_qa" == true ]]; then
      local_manifest="$t/FunctionalBoundQA.xml"
      sed -e 's/<application /<application android:testOnly="true" /' \
        -e '/<\/application>/i\        <provider android:name="org.glukopapa.v4.lite.working.WorkBoundAttemptProvider" android:authorities="org.glukopapa.v4.lite.core.attempts" android:exported="true" android:grantUriPermissions="false"/>' \
        "$core_manifest" > "$local_manifest"
      core_manifest="$local_manifest"
    fi
    if [[ "$personal_recovery" == true ]]; then
      local_manifest="$t/PersonalRecoveryCore.xml"
      sed -e '/<application /a\        <meta-data android:name="org.glukopapa.v4.lite.personalRecoveryCoreV1" android:value="true"/>' \
        -e '/<\/application>/i\        <provider android:name="org.glukopapa.v4.lite.working.PersonalRecoveryAttemptProvider" android:authorities="org.glukopapa.v4.lite.core.attempts" android:exported="true" android:grantUriPermissions="false"/>' \
        -e '/<\/application>/i\        <activity android:name="org.glukopapa.v4.lite.working.PersonalRecoveryRestoreActivity" android:exported="false"/>' \
        "$core_manifest" > "$local_manifest"
      core_manifest="$local_manifest"
    fi
    if [[ "$functional_restore_qa" == true ]]; then
      restore_manifest="$t/FunctionalRestoreQA.xml"
      sed -e '/<\/application>/i\        <activity android:name="org.glukopapa.v4.lite.working.WorkFunctionalBoundRestoreHost" android:exported="false"/>' \
        "$core_manifest" > "$restore_manifest"
      core_manifest="$restore_manifest"
    fi
    if [[ "$first_restore_qa" == true ]]; then
      first_manifest="$t/FirstRestoreTest.xml"
      sed -e '/<application /a\        <meta-data android:name="org.glukopapa.v4.lite.protectedFirstRestoreTest" android:value="true"/>' \
        "$core_manifest" > "$first_manifest"
      core_manifest="$first_manifest"
    fi
    if [[ "$standalone_restore" == true ]]; then
      standalone_manifest="$t/StandaloneOwnerRestore.xml"
      sed -e '/<application /a\        <meta-data android:name="org.glukopapa.v4.lite.standaloneOwnerRestore" android:value="true"/>' \
        -e "/<application /a\\        <meta-data android:name=\"org.glukopapa.v4.lite.standaloneOwnerRestoreCert\" android:value=\"sha256:$standalone_restore_pin\"/>" \
        -e '/<\/application>/i\        <activity android:name="org.glukopapa.v4.lite.working.WorkStandaloneOwnerRestoreActivity" android:exported="false"/>' \
        "$core_manifest" > "$standalone_manifest"
      core_manifest="$standalone_manifest"
      printf 'package org.glukopapa.v4.lite.working; final class WorkStandaloneOwnerRestorePin { static final String CERT_SHA256="%s"; static final long VERSION=%sL; }\n' \
        "$standalone_restore_pin" "$WORK_CORE_VERSION_CODE" > "$t/WorkStandaloneOwnerRestorePin.java"
    fi
    core_assets="$t/functional-v2-assets"
    mkdir "$core_assets"
    cp core/working/assets/* core/working/correction/assets/v4-correction-migrate-v1-v2.sql "$core_assets/"
    trial_sources=(core/correction/src/main/java/org/glukopapa/v4/lite/correction/CorrectionCodec.java
      core/working/correction/org/glukopapa/v4/lite/working/WorkingCorrection{Migration,Preview,Writer,Projection,JournalProjection}.java
      core/working/correction/org/glukopapa/v4/lite/working/WorkingV2DetailActivity.java
      core/working/correction/org/glukopapa/v4/lite/working/WorkingCorrectionExport.java
      core/working/functional/org/glukopapa/v4/lite/working/WorkFunctionalExportActivity.java
      core/working/functional/org/glukopapa/v4/lite/working/WorkReadOnlyModuleCheck.java
      core/working/functional/org/glukopapa/v4/lite/working/WorkMealLinkPickerActivity.java
      core/working/functional/org/glukopapa/v4/lite/working/WorkJournalLinkActivity.java
      "$t/WorkCoreV2DetailsActivity.java")
    if [[ "$standalone_restore" == true ]]; then
      trial_sources+=(
        core/working/correction/org/glukopapa/v4/lite/working/WorkingCorrection{Archive,Restore}.java
        core/working/correction/org/glukopapa/v4/lite/working/WorkingV2FilesActivity.java
        core/working/java/org/glukopapa/v4/lite/working/ProtectedOriginalFile.java
        core/working/functional/org/glukopapa/v4/lite/working/WorkStandaloneOwnerRestoreActivity.java
        "$t/WorkStandaloneOwnerRestorePin.java")
    fi
    if [[ "$functional_restore_qa" == true || "$personal_recovery" == true ]]; then
      trial_sources+=(
        core/working/correction/org/glukopapa/v4/lite/working/WorkingCorrection{Archive,Restore}.java
        core/working/correction/org/glukopapa/v4/lite/working/WorkingV2FilesActivity.java
        core/working/java/org/glukopapa/v4/lite/working/ProtectedOriginalFile.java)
      if [[ "$personal_recovery" == true ]]; then
        trial_sources+=(core/working/attempt/org/glukopapa/v4/lite/working/PersonalRecoveryRestoreActivity.java)
      else
        trial_sources+=(core/working/functional/org/glukopapa/v4/lite/working/WorkFunctionalBoundRestoreHost.java)
      fi
    fi
    cat > "$t/WorkCoreV2DetailsActivity.java" <<'JAVA'
package org.glukopapa.v4.lite.working;
public final class WorkCoreV2DetailsActivity extends WorkingV2DetailActivity {
    @Override protected boolean allowedPackage(){
        return WorkLedgerMode.canStart(this) && "org.glukopapa.v4.lite.core".equals(getPackageName());
    }
    @Override protected boolean runtimeAllowed(){
        return android.os.Build.VERSION.SDK_INT==36 && WorkLedgerMode.canStart(this);
    }
    @Override protected boolean activeOwner(){return WorkLedgerMode.canStart(this) && new WorkingOwnerState(this).ready();}
    @Override protected boolean mealVoidEnabled(){return WorkLedgerMode.functional();}
    private WorkingJournalLinkGrant.Exact linkedGrant;
    private WorkingOwnerState linkedOwner;
    @Override protected boolean initializeLinkedEdit(android.content.Intent intent,String id){
        linkedOwner=new WorkingOwnerState(this);
        linkedGrant=WorkingJournalLinkGrant.parseCorrection(intent,id);
        return linkedEditAllowed();
    }
    @Override protected boolean linkedEditAllowed(){
        return WorkingJournalLinkGrant.stillAllowed(this,linkedOwner,linkedGrant);
    }
}
JAVA
    cat > "$t/WorkLedgerMode.java" <<'JAVA'
package org.glukopapa.v4.lite.working;
final class WorkLedgerMode {
    static final boolean V2=true;
    static final boolean FILES=false;
    static boolean functional(){return true;}
    static boolean canStart(android.content.Context c){return WorkFunctionalLedgerGate.canStart(c);}
    static WorkingJournalReader reader(CoreFactLedger ledger,java.util.function.Supplier<String> owner){
        return new WorkingJournalReader(ledger,new WorkingCorrectionJournalProjection(owner));
    }
    static void attach(android.content.Context c){
        if(!WorkFunctionalLedgerGate.prepare(c))return;
        CoreFactLedger.registerFreshFunctionalV2((context,db)->{
            try(var sql=context.getAssets().open(WorkingCorrectionMigration.ASSET)){
                WorkingCorrectionMigration.apply(db,sql);
            }
        });
    }
    static void openFiles(android.app.Activity a){}
    static void openExport(android.app.Activity a){
        if(canStart(a) && new WorkingOwnerState(a).ready()){
            try{a.startActivity(new android.content.Intent(a,WorkFunctionalExportActivity.class));}
            catch(android.content.ActivityNotFoundException|SecurityException unavailable){/* stays on owner screen */}
        }
    }
    static boolean canCorrect(android.content.Context c,CoreFactLedger db,String id,CoreFactLedger.Head head,long sequence){
        try{
            if(!canStart(c))return false;
            var owner=new WorkingOwnerState(c);
            return WorkingV2DetailActivity.canOpenExact(db,()->owner.ready()?WorkingOwnerState.PROFILE:null,id,head,sequence);
        }
        catch(RuntimeException invalid){return false;}
    }
    static boolean openExactCorrection(android.app.Activity a,String id,CoreFactLedger.Head head,long sequence){
        if(!canStart(a) || !new WorkingOwnerState(a).ready())return false;
        try{
            a.startActivity(WorkingV2DetailActivity.exactIntent(a,WorkCoreV2DetailsActivity.class,id,head,sequence));
            return true;
        }catch(RuntimeException unavailable){return false;}
    }
    static boolean openLinkedCorrection(android.app.Activity a,String id,CoreFactLedger.Head head,long sequence,
                                        WorkingJournalLinkGrant.Exact request){
        if(head==null || sequence<0 || request==null || !request.id().equals(id)
            || !WorkingJournalLinkGrant.stillAllowed(a,new WorkingOwnerState(a),request))return false;
        try{
            a.startActivity(WorkingJournalLinkGrant.bindCorrection(WorkingV2DetailActivity.linkedIntent(
                a,WorkCoreV2DetailsActivity.class,id,head,sequence),request));
            return true;
        }catch(RuntimeException unavailable){return false;}
    }
    static void openCorrections(android.app.Activity a){
        if(canStart(a))a.startActivity(new android.content.Intent(a,WorkCoreV2DetailsActivity.class));
    }
}
JAVA
    if [[ "$standalone_restore" == true ]]; then
      sed -i -e 's/static final boolean FILES=false;/static final boolean FILES=true;/' \
        -e 's/static void openFiles(android.app.Activity a){}/static void openFiles(android.app.Activity a){if(WorkStandaloneOwnerRestoreActivity.mayOpen(a))a.startActivity(new android.content.Intent(a,WorkStandaloneOwnerRestoreActivity.class));}/' \
        "$t/WorkLedgerMode.java"
    elif [[ "$functional_restore_qa" == true ]]; then
      sed -i -e 's/static final boolean FILES=false;/static final boolean FILES=true;/' \
        -e 's/static void openFiles(android.app.Activity a){}/static void openFiles(android.app.Activity a){if(canStart(a))a.startActivity(new android.content.Intent(a,WorkFunctionalBoundRestoreHost.class));}/' \
        "$t/WorkLedgerMode.java"
    elif [[ "$personal_recovery" == true ]]; then
      sed -i -e 's/static final boolean FILES=false;/static final boolean FILES=true;/' \
        -e 's/static void openFiles(android.app.Activity a){}/static void openFiles(android.app.Activity a){if(canStart(a))a.startActivity(new android.content.Intent(a,PersonalRecoveryRestoreActivity.class));}/' \
        "$t/WorkLedgerMode.java"
    fi
  else
    printf '%s\n' 'package org.glukopapa.v4.lite.working; final class WorkLedgerMode { static final boolean V2=false; static final boolean FILES=false; static boolean functional(){return false;} static boolean canStart(android.content.Context c){return true;} static WorkingJournalReader reader(CoreFactLedger ledger, java.util.function.Supplier<String> owner){return new WorkingJournalReader(ledger);} static void attach(android.content.Context c){} static void openFiles(android.app.Activity a){} static void openExport(android.app.Activity a){} static void openCorrections(android.app.Activity a){} static boolean canCorrect(android.content.Context c,CoreFactLedger db,String id,CoreFactLedger.Head head,long sequence){return false;} static boolean openExactCorrection(android.app.Activity a,String id,CoreFactLedger.Head head,long sequence){return false;} static boolean openLinkedCorrection(android.app.Activity a,String id,CoreFactLedger.Head head,long sequence,WorkingJournalLinkGrant.Exact request){return false;} }' > "$t/WorkLedgerMode.java"
  fi
  if [[ "$bound_v1_probe" == true ]]; then
    core_manifest="$t/BoundV1ProbeManifest.xml"
    sed -e '/<application /a\        <meta-data android:name="org.glukopapa.v4.lite.internalBoundV1" android:value="true"/>' \
      -e '/<\/application>/i\        <provider android:name="org.glukopapa.v4.lite.working.WorkBoundAttemptProvider" android:authorities="org.glukopapa.v4.lite.core.attempts" android:exported="true" android:grantUriPermissions="false"/>' \
      core/working/AndroidManifest.xml > "$core_manifest"
  fi
  if [[ "$bound_attempts" == true ]]; then
    trial_sources+=(core/attempt/src/main/java/org/glukopapa/v4/lite/attempt/WorkAttemptBinding.java
      core/attempt/src/main/java/org/glukopapa/v4/lite/attempt/WorkAttemptDraftFraming.java
      core/working/attempt/org/glukopapa/v4/lite/working/WorkingProtectedAttempts.java
      core/working/attempt/org/glukopapa/v4/lite/working/WorkBoundRecordingPort.java)
    if [[ "$personal_recovery" == true ]]; then
      trial_sources+=(core/working/attempt/org/glukopapa/v4/lite/working/PersonalRecovery{AttemptProvider,Pair}.java
        contracts/working/android/org/glukopapa/v4/lite/working/PersonalRecoveryPeerContract.java)
    else
      trial_sources+=(core/working/attempt/org/glukopapa/v4/lite/working/WorkBoundAttemptProvider.java
        contracts/working/android/org/glukopapa/v4/lite/working/BoundCapabilities.java)
    fi
  fi
  if [[ "$reference_catalog_requested" == true ]]; then
    python3 tools/verify-reference-catalog.py "$WORK_REFERENCE_CATALOG_JSON" \
      --expected-sha256 "$WORK_REFERENCE_CATALOG_SHA256" \
      --stage-to "$core_assets/reference-catalog.json"
  fi
  summary_spki="${WORK_PLAN_SUMMARY_SPKI_DER:-}"
  summary_pin="${WORK_PLAN_SUMMARY_SPKI_SHA256:-}"
  if [[ -n "$summary_spki" || -n "$summary_pin" ]]; then
    [[ "$ledger_functional" == true && "$component" == core && -n "$summary_spki" &&
       "$summary_pin" =~ ^[0-9a-f]{64}$ ]]
    python3 tools/stage-plan-summary-public-key.py "$summary_spki" "$summary_pin" "$core_assets/plan-summary-owner.der"
  fi
  printf 'package org.glukopapa.v4.lite.working; final class WorkPlanSummaryPin { static final String SHA="%s"; }\n' \
    "$summary_pin" > "$t/WorkPlanSummaryPin.java"
  xdrip_sha="${WORK_XDRIP_SIGNER_SHA256:-}"
  xdrip_version="${WORK_XDRIP_VERSION_CODE:-0}"
  xdrip_name="${WORK_XDRIP_VERSION_NAME:-}"
  xdrip_apk_sha="${WORK_XDRIP_APK_SHA256:-}"
  if [[ "$unsigned_core" == true && ( -n "$xdrip_sha" || "$xdrip_version" != 0 || -n "$xdrip_name" || -n "$xdrip_apk_sha" ) ]]; then
    if ! [[ "$xdrip_sha" =~ ^[0-9a-f]{64}$ && "$xdrip_sha" =~ [1-9a-f] &&
            "$xdrip_apk_sha" =~ ^[0-9a-f]{64}$ && "$xdrip_apk_sha" =~ [1-9a-f] &&
            "$xdrip_version" =~ ^[1-9][0-9]{0,17}$ && "$xdrip_name" =~ ^[A-Za-z0-9][A-Za-z0-9._+-]{0,79}$ ]]; then
      echo "Keyless xDrip admission requires the exact signer, version code, version name and APK SHA-256." >&2; exit 2
    fi
  fi
  if [[ -n "$xdrip_apk_sha" ]]; then [[ "$xdrip_apk_sha" =~ ^[0-9a-f]{64}$ && -n "$xdrip_sha" ]]; fi
  if [[ -n "$xdrip_sha" || "$xdrip_version" != 0 || -n "$xdrip_name" ]]; then
    [[ "$xdrip_sha" =~ ^[0-9a-f]{64}$ && "$xdrip_version" =~ ^[1-9][0-9]{0,17}$ && "$xdrip_name" =~ ^[A-Za-z0-9][A-Za-z0-9._+-]{0,79}$ ]]
  fi
  printf 'package org.glukopapa.v4.lite.working; final class WorkXdripPin { static final String SHA="%s"; static final long VERSION=%sL; static final String VERSION_NAME="%s"; static final String APK_SHA="%s"; }\n' \
    "$xdrip_sha" "$xdrip_version" "$xdrip_name" "$xdrip_apk_sha" > "$t/WorkXdripPin.java"
  ledger_sources=()
  for source in core/working/java/org/glukopapa/v4/lite/working/*.java; do
    if [[ "$ledger_functional" == true ]]; then
      # Keep export primitives; these three helpers belong only to the legacy restore path.
      case "${source##*/}" in
        WorkingLedgerRestore.java|WorkingLedgerBackup.java|ProtectedOriginalFile.java) continue ;;
      esac
    fi
    ledger_sources+=("$source")
  done
  app_sources=()
  for source in core/working/app/org/glukopapa/v4/lite/working/*.java; do
    if [[ "$ledger_functional" == true ]]; then
      case "${source##*/}" in
        WorkBackupActivity.java|WorkModuleInspectionActivity.java|WorkModuleInstallResult.java|WorkModuleArchive.java) continue ;;
      esac
    fi
    app_sources+=("$source")
  done
  if [[ "$ledger_functional" == true ]]; then
    cat > "$t/WorkCorePeripheralMode.java" <<'JAVA'
package org.glukopapa.v4.lite.working;
final class WorkCorePeripheralMode {
    static final boolean LEGACY_SURFACES=false;
    // This mode forbids the installer feature; retain exactly the prior non-installer policy.
    static boolean installBlocked(android.content.Context context){return false;}
    static void openLegacyBackup(android.app.Activity activity){}
    static void openFileInspector(android.app.Activity activity,boolean readOnly){
        if(!readOnly || !WorkLedgerMode.canStart(activity) || !new WorkingOwnerState(activity).ready())return;
        activity.startActivity(new android.content.Intent(activity,WorkReadOnlyModuleCheck.class));
    }
}
JAVA
  else
    cat > "$t/WorkCorePeripheralMode.java" <<'JAVA'
package org.glukopapa.v4.lite.working;
final class WorkCorePeripheralMode {
    static final boolean LEGACY_SURFACES=true;
    static boolean installBlocked(android.content.Context context){return WorkModuleInstallResult.blocked(context);}
    static void openLegacyBackup(android.app.Activity activity){
        activity.startActivity(new android.content.Intent(activity,WorkBackupActivity.class));
    }
    static void openFileInspector(android.app.Activity activity,boolean readOnly){
        var intent=new android.content.Intent(activity,WorkModuleInspectionActivity.class);
        if(readOnly)intent.putExtra(WorkModuleInspectionActivity.READ_ONLY,true);
        activity.startActivity(intent);
    }
}
JAVA
  fi
  package_apk core "$core_manifest" "$WORK_CORE_VERSION_CODE" "$core_assets" \
    contracts/src/main/java/org/glukopapa/v4/lite/contract/{FactCodec,FactIntent}.java \
    core/logic/src/main/java/org/glukopapa/v4/lite/security/AccessPolicy.java \
    "${ledger_sources[@]}" \
    core/cgm/src/main/java/org/glukopapa/v4/lite/cgm/{CgmIntake,SgvJson,XdripSgvAdapter,XdripHttpReader}.java \
    core/source/src/main/java/org/glukopapa/v4/lite/source/{DisplaySourceStatus,ProviderReadGate,XdripDisplayContract}.java \
    core/source/android/org/glukopapa/v4/lite/source/{AndroidDisplayStatus,AndroidXdripPort}.java \
    "${app_sources[@]}" "$t/WorkCorePeripheralMode.java" "$t/WorkXdripPin.java" "$t/WorkPlanSummaryPin.java" "$t/WorkPairPins.java" "$t/WorkBuildFeatures.java" "$t/WorkLedgerMode.java" "${trial_sources[@]}"
  if [[ "$unsigned_core" == true ]]; then
    "$tools/zipalign" -c 4 "$t/core-aligned.apk"
    install -m 600 "$t/core-aligned.apk" "$out/core-unsigned.apk"
    (umask 077; cd "$out"; sha256sum core-unsigned.apk > SHA256SUMS)
    exit 0
  fi
  sign_and_verify core "$WORK_CORE_KEYSTORE" "$WORK_CORE_ALIAS" WORK_CORE_PASS "$core_pin"
  files+=(core.apk)
fi
if [[ "$component" != core ]]; then
  package_apk m01 modules/m01/working/AndroidManifest.xml "$WORK_M01_VERSION_CODE" "" \
    modules/m01/working/android/org/glukopapa/v4/lite/m01/*.java \
    modules/m01/working/app/org/glukopapa/v4/lite/m01/*.java "$t/client/WorkPairPins.java"
  sign_and_verify m01 "$WORK_M01_KEYSTORE" "$WORK_M01_ALIAS" WORK_M01_PASS "$m01_pin"
  files+=(m01.apk)
fi
for file in "${files[@]}"; do cp "$t/$file" "$out/"; done
(cd "$out"; sha256sum "${files[@]}" > SHA256SUMS)
