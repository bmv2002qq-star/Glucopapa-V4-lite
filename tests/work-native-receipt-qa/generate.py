"""Derive throwaway QA variants from exactly pinned WORK Java sources."""
from hashlib import sha256
from pathlib import Path
import sys

root = Path("core/working/java/org/glukopapa/v4/lite/working")
target = Path(sys.argv[1])
target.mkdir()
def source(name, pin):
    raw = (root / (name + ".java")).read_bytes()
    if sha256(raw).hexdigest() != pin:
        raise RuntimeError("QA source pin changed: " + name)
    return raw.decode("utf-8")
def edit(s, a, b):
    if s.count(a) != 1:
        raise RuntimeError("QA patch anchor changed")
    return s.replace(a, b, 1)

backup = source("WorkingLedgerBackup", "7394f229b712ca38b96169a449172354fe2bb3af417df869d427f03e844e144a")
backup = backup.replace("WorkingLedgerBackup", "QaLedgerBackup")
backup = edit(backup, "    private static List<String> schema(", "    static List<String> schema(")
backup = edit(backup, "    private final CoreFactLedger ledger;", """    private final CoreFactLedger ledger;
    private final List<String> canonical;
    static final String DDL = "CREATE TABLE qa_restore_receipt(profile TEXT NOT NULL, epoch INTEGER NOT NULL, operation TEXT NOT NULL, previous_epoch INTEGER NOT NULL, previous_revision INTEGER NOT NULL, restored_revision INTEGER NOT NULL, original TEXT NOT NULL, digest TEXT NOT NULL, PRIMARY KEY(profile,epoch), UNIQUE(profile,operation))";
    private static final List<String> RECEIPT_DDL = List.of("table","qa_restore_receipt","qa_restore_receipt",DDL);
    private void insistLiveSchema(SQLiteDatabase db) throws IOException {
        var rows=new ArrayList<>(schema(db));
        boolean found=false;
        for(int i=0;i<rows.size();i+=4) {
            if(rows.subList(i,i+4).equals(RECEIPT_DDL)) {
                rows.subList(i,i+4).clear();
                found=true;break;
            }
        }
        if(!found || !rows.equals(canonical)) throw new IOException("Unexpected QA receipt-bearing schema");
    }
    private void portableSnapshot(SQLiteDatabase live,Path output) throws IOException {
        insistLiveSchema(live);
        var scratch=Files.createTempFile(privateDir,"copy-qa-receipt-",".sqlite");
        try {
            Files.delete(scratch);
            live.execSQL("VACUUM INTO ?",new Object[]{scratch.toString()});
            try(var copy=SQLiteDatabase.openDatabase(scratch.toString(),null,SQLiteDatabase.OPEN_READWRITE|SQLiteDatabase.NO_LOCALIZED_COLLATORS)) {
                insistLiveSchema(copy);
                copy.execSQL("DROP TABLE qa_restore_receipt");
                if(!schema(copy).equals(canonical))throw new IOException("QA portable schema mismatch");
                copy.execSQL("VACUUM INTO ?",new Object[]{output.toString()});
            }
        }finally{cleanup(scratch);}
    }""")
backup = edit(backup, "QaLedgerBackup(Context c,CoreFactLedger ledger) throws IOException {",
              "QaLedgerBackup(Context c,CoreFactLedger ledger,List<String> canonical) throws IOException {\n        this.canonical=List.copyOf(canonical);")
backup = edit(backup, """            var expected=schema(live);
            live.execSQL("VACUUM INTO ?",new Object[]{raw.toString()});""",
              "            var expected=canonical;\n            portableSnapshot(live,raw);")
backup = edit(backup, "            return inspect(raw,owner,schema(ledger.getReadableDatabase()),collected,maxCollected);",
              "            insistLiveSchema(ledger.getReadableDatabase());\n            return inspect(raw,owner,canonical,collected,maxCollected);")
(target/"QaLedgerBackup.java").write_text(backup)

restore = source("WorkingLedgerRestore", "4fc4656c16c465df4186147864c5aa8bfa4d094fdacb363aac0447fdc632eaae")
restore = restore.replace("WorkingLedgerRestore","QaLedgerRestore").replace("WorkingLedgerBackup","QaLedgerBackup")
restore = edit(restore, "QaLedgerRestore(Context c,CoreFactLedger stage) throws IOException {", """QaLedgerRestore(Context c,CoreFactLedger stage,List<String> canonical) throws IOException {
        if(!"org.glukopapa.v4.lite.core.ledgerprobe".equals(c.getPackageName())
            || !"ranchu".equals(android.os.Build.HARDWARE) || android.os.Build.VERSION.SDK_INT!=36)
            throw new IOException("Receipt QA on isolated Android emulator only");""")
restore = edit(restore, "backup=new QaLedgerBackup(c,ledger);","backup=new QaLedgerBackup(c,ledger,canonical);")
restore = edit(restore, "                        live.setTransactionSuccessful();", """                        live.execSQL("INSERT INTO qa_restore_receipt VALUES(?,?,?,?,?,?,?,?)",
                            new Object[]{review.profile,epoch,review.operationId,review.live.epoch(),review.live.revision(),review.archived.revision(),path.name(),path.digest()});
                        live.setTransactionSuccessful();""")
restore = edit(restore, "path.getFileName().toString()", "path.name()")
start=restore.index("    /** Read the latest protected original,")
end=restore.index("        byte[] original=backup.create",start)
restore=restore[:start]+"""    private record Protected(String name,String digest) {}
    private static String sha(byte[] bytes) {
        try {return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch(java.security.NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    byte[] receiptOriginal(String profile,String operationId,char[] password) throws IOException {
        synchronized(LOCK){
            String name,digest;long previousEpoch,previousRevision;
            try(var cursor=ledger.getReadableDatabase().rawQuery(
                "SELECT r.original,r.digest,r.previous_epoch,r.previous_revision,r.restored_revision,p.revision FROM qa_restore_receipt r JOIN core_profile p "
                 +"ON r.profile=p.profile_id AND r.epoch=p.epoch WHERE p.profile_id=? AND r.operation=?",new String[]{profile,operationId})) {
                if(!cursor.moveToFirst())throw new IOException("No committed restore receipt");
                name=cursor.getString(0);digest=cursor.getString(1);previousEpoch=cursor.getLong(2);previousRevision=cursor.getLong(3);
                if(cursor.getLong(4)>cursor.getLong(5))throw new IOException("Receipt head mismatch");
                if(cursor.moveToNext())throw new IOException("Ambiguous restore receipt");
            }
            if(name==null || !name.matches("original-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}[.]gp4w"))throw new IOException("Invalid receipt filename");
            var file=recoveryDir.resolve(name);
            if(!Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))throw new IOException("Receipt file absent");
            byte[] bytes;
            try(var in=Files.newInputStream(file,java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                bytes=in.readNBytes(WorkingBackupEnvelope.MAX_PACKED+1);
            }
            boolean verified=false;
            try {
                if(!sha(bytes).equals(digest))throw new IOException("Receipt digest mismatch");
                var original=backup.preview(bytes,profile,password);
                if(original.epoch()!=previousEpoch || original.revision()!=previousRevision)throw new IOException("Receipt epoch proof mismatch");
                verified=true;return bytes;
            } finally {if(!verified)Arrays.fill(bytes,(byte)0);}
        }
    }
    private Protected protectOriginal(Review review,char[] password) throws IOException {
"""+restore[end:]
restore=edit(restore,"return ProtectedOriginalFile.publish(recoveryDir,original);",
             "return new Protected(ProtectedOriginalFile.publish(recoveryDir,original).getFileName().toString(),sha(original));")
restore=edit(restore,"        private final long deadline;","        private final long deadline;\n        private final String operationId;")
restore=edit(restore,"long deadline,byte[] packed) {","long deadline,byte[] packed,String operationId) {")
restore=edit(restore,"this.deadline=deadline;this.packed=packed;","this.deadline=deadline;this.packed=packed;this.operationId=operationId;")
restore=edit(restore,"        QaLedgerBackup.Preview source()", "        String operationId() { return operationId; }\n        QaLedgerBackup.Preview source()")
restore=edit(restore,"    Review prepare(byte[] packed,String profile,char[] password) throws IOException {", """    Review prepare(byte[] packed,String profile,char[] password) throws IOException {
        return prepare(packed,profile,password,java.util.UUID.randomUUID().toString());
    }
    Review prepare(byte[] packed,String profile,char[] password,String operationId) throws IOException {
        if(!java.util.UUID.fromString(operationId).toString().equals(operationId))
            throw new IOException("Invalid QA operation ID");""")
restore=edit(restore,"SystemClock.elapsedRealtime()+LIFETIME,stable);","SystemClock.elapsedRealtime()+LIFETIME,stable,operationId);")
restore=edit(restore,"    Result confirm(Review review,char[] password) throws IOException {","""    Result confirm(Review review,char[] password) throws IOException {
        return confirm(review,password,false);
    }
    Result confirm(Review review,char[] password,boolean loseReply) throws IOException {""")
restore=edit(restore,"                    return new Result(review.archived.revision(),epoch,path.name());","""                    if(loseReply){
                        android.util.Log.i("V4NativeReceipt","AFTER_NATIVE_COMMIT_BEFORE_REPLY");
                        android.os.Process.killProcess(android.os.Process.myPid());
                        throw new AssertionError("QA process should be gone");
                    }
                    return new Result(review.archived.revision(),epoch,path.name());""")
(target/"QaLedgerRestore.java").write_text(restore)
