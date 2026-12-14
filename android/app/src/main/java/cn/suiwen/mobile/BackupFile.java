package cn.suiwen.mobile;

import javax.crypto.*;
import javax.crypto.spec.*;
import java.io.*;
import java.security.SecureRandom;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Versioned, authenticated portable archive. No device keys or pairing credentials. */
final class BackupFile {
    static final int MAX=32*1024*1024;
    private static final byte[] MAGIC="SUIWEN02".getBytes(StandardCharsets.US_ASCII);

    static byte[] crypt(byte[] bytes,char[] password,boolean encrypt) throws Exception {
        if(bytes.length>MAX+52) throw new IOException();
        byte[] salt=new byte[16],iv=new byte[12];
        if(encrypt) {
            SecureRandom random=new SecureRandom();
            random.nextBytes(salt);
            random.nextBytes(iv);
        } else {
            if(bytes.length<52 || !Arrays.equals(MAGIC,Arrays.copyOf(bytes,8))) throw new IOException();
            System.arraycopy(bytes,8,salt,0,16);
            System.arraycopy(bytes,24,iv,0,12);
        }
        PBEKeySpec spec=new PBEKeySpec(password,salt,600000,256);
        byte[] key;
        try { key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); }
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        try {
            cipher.init(encrypt?Cipher.ENCRYPT_MODE:Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),
                    new GCMParameterSpec(128,iv));
        } finally { Arrays.fill(key,(byte)0); }
        cipher.updateAAD(MAGIC);
        if(!encrypt) return cipher.doFinal(bytes,36,bytes.length-36);
        if(bytes.length>MAX) throw new IOException();
        byte[] out=new byte[36+cipher.getOutputSize(bytes.length)];
        System.arraycopy(MAGIC,0,out,0,8);
        System.arraycopy(salt,0,out,8,16);
        System.arraycopy(iv,0,out,24,12);
        cipher.doFinal(bytes,0,bytes.length,out,36);
        return out;
    }

    static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        byte[] block=new byte[32768];
        int n;
        while((n=in.read(block))!=-1) {
            if(buf.size()+n>MAX+52) throw new IOException();
            buf.write(block,0,n);
        }
        return buf.toByteArray();
    }

    interface Images { byte[] load(String id) throws Exception; }

    static byte[] serialize(Map<String,String> data,Set<String> images,Images load) throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        for(Map.Entry<String,String> item:data.entrySet())
            append(out,item.getKey(),item.getValue().getBytes(StandardCharsets.UTF_8));
        for(String id:images) append(out,"image/"+id,load.load(id));
        return bytes.toByteArray();
    }

    private static void append(DataOutputStream out,String key,byte[] value) throws IOException {
        out.writeUTF(key);
        if(value.length>MAX-out.size()-4) throw new IOException("size");
        out.writeInt(value.length);
        out.write(value);
    }

    final Map<String,String> data=new HashMap<>();
    final Map<String,byte[]> images=new HashMap<>();
    BackupFile(byte[] plain) throws IOException {
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(plain));
        while(in.available()>0) {
            String key=in.readUTF();
            int size=in.readInt();
            if(size<0 || size>in.available()) throw new IOException();
            byte[] value=new byte[size];
            in.readFully(value);
            if(key.matches("image/[a-f0-9]{32}")) {
                if(images.put(key.substring(6),value)!=null) throw new IOException();
            } else {
                if(!key.matches("characters|schema|chat/[a-f0-9-]{36}|memory/[a-zA-Z0-9_-]{1,80}|tuning|monitor")) throw new IOException();
                if(data.put(key,new String(value,StandardCharsets.UTF_8))!=null) throw new IOException();
            }
        }
    }
}
