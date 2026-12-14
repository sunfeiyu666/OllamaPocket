package cn.suiwen.mobile;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.security.KeyStore;
import java.util.Base64;
import java.nio.charset.StandardCharsets;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class Vault {
    private final SharedPreferences data;
    private final SecretKey key;

    Vault(Context context) throws Exception {
        data = context.getSharedPreferences("private",Context.MODE_PRIVATE);
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        String name = "suiwen-device";
        if (!store.containsAlias(name)) {
            KeyGenerator generator = KeyGenerator.getInstance("AES","AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(name,KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            generator.generateKey();
        }
        key = (SecretKey)store.getKey(name,null);
    }

    private String encode(String name, String value) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key);
        c.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        byte[] payload = c.doFinal(value.getBytes(StandardCharsets.UTF_8));
        String entry = Base64.getEncoder().encodeToString(c.getIV()) + "." + Base64.getEncoder().encodeToString(payload);
        return entry;
    }

    void save(String name, String value) throws Exception {
        data.edit().putString(name,encode(name,value)).apply();
    }

    void splitHistory(String normal, String roles) throws Exception {
        // Write both encrypted lists and retire the mixed record in one transaction.
        data.edit().putString("history.normal",encode("history.normal",normal))
                .putString("history.roles",encode("history.roles",roles))
                .remove("history").apply();
    }

    String read(String name, String fallback) throws Exception {
        String entry = data.getString(name,null);
        if (entry == null) return fallback;
        String[] parts = entry.split("\\.");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128,Base64.getDecoder().decode(parts[0])));
        c.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        return new String(c.doFinal(Base64.getDecoder().decode(parts[1])),StandardCharsets.UTF_8);
    }

    void forget() { data.edit().remove("connection").apply(); }

    byte[] sealImage(String id, byte[] image) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key);
        cipher.updateAAD(id.getBytes(StandardCharsets.UTF_8));
        byte[] iv = cipher.getIV();
        return java.nio.ByteBuffer.allocate(iv.length + cipher.getOutputSize(image.length))
                .put(iv).put(cipher.doFinal(image)).array();
    }

    byte[] openImage(String id, byte[] file) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,file,0,12));
        cipher.updateAAD(id.getBytes(StandardCharsets.UTF_8));
        return cipher.doFinal(file,12,file.length-12);
    }
}
