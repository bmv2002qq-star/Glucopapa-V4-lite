package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.*;
import java.security.KeyStore;
import java.time.Instant;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import static org.glukopapa.v4.lite.working.WorkingFactProposalClient.*;

final class PrivateFactDraftFile {
    private final AtomicFile file;
    private final String alias;
    PrivateFactDraftFile(Context context) {
        file=new AtomicFile(new File(context.getNoBackupFilesDir(),"pending-fact-v1"));
        alias=context.getPackageName()+".pending-fact.v1";
    }
    private SecretKey key(boolean create) throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        var existing=ks.getKey(alias,null);
        if(existing instanceof SecretKey secret) return secret;
        if(!create) throw new IOException("Draft key unavailable");
        var kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).setRandomizedEncryptionRequired(true).build());
        return kg.generateKey();
    }
    Draft read() throws Exception {
        if(!file.getBaseFile().exists()) return null;
        try(var input=new DataInputStream(file.openRead())) {
            int version=input.readUnsignedByte();
            if(version!=1 && version!=2) throw new IOException("Draft version");
            byte[] iv=input.readNBytes(12),ciphertext=input.readNBytes(132_001);
            if(iv.length!=12 || ciphertext.length>132_000 || ciphertext.length<16) throw new IOException("Draft envelope");
            var cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,iv));
            try(var plain=new DataInputStream(new ByteArrayInputStream(cipher.doFinal(ciphertext)))) {
                int kind=plain.readUnsignedByte();
                if(kind>=Kind.values().length) throw new IOException("Draft kind");
                var id=plain.readUTF();var owner=plain.readUTF();var at=Instant.parse(plain.readUTF());
                String digest=version==2?plain.readUTF():null, tag=version==2?plain.readUTF():null;
                byte[] data=plain.readNBytes(131_073);
                var restored=restore(Kind.values()[kind],id,owner,at,data);
                return version==2?restored.checkedProof(id,digest,tag):restored;
            }
        }
    }
    void save(Draft draft) throws Exception {
        var tmp=new ByteArrayOutputStream();
        try(var plain=new DataOutputStream(tmp)) {
            plain.writeByte(draft.kind().ordinal());plain.writeUTF(draft.requestId());
            plain.writeUTF(draft.profile());plain.writeUTF(draft.occurred().toString());
            if(draft.proof()!=null){plain.writeUTF(draft.proof().digest());plain.writeUTF(draft.proof().tag());}
            plain.write(draft.canonicalCopy());
        }
        var cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key(true));
        var iv=cipher.getIV();
        if(iv.length!=12) throw new IOException("Draft IV");
        var encrypted=cipher.doFinal(tmp.toByteArray());
        FileOutputStream f=file.startWrite();
        try {
            f.write(draft.proof()==null?1:2);f.write(iv);f.write(encrypted);
            file.finishWrite(f);
        } catch(IOException | RuntimeException error) { file.failWrite(f);throw error; }
    }
    void clear() { file.delete(); }
}
