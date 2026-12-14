package cn.suiwen.mobile;

import android.content.Context;
import androidx.room.Room;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** Serialize disk access, including across Activity recreation. Only ciphertext enters SQLite. */
final class Archive {
    static final ExecutorService DISK=Executors.newSingleThreadExecutor();
    private static final int PAGE=256*1024;
    private final ChatStore db;
    private final Vault vault;
    private final Runnable failed;
    private final Map<String,String> cache=new HashMap<>();
    private final Map<String,String> pending=new HashMap<>();

    Archive(Context context,Vault vault,Runnable failed) {
        this.vault=vault;
        this.failed=failed;
        db=Room.databaseBuilder(context.getApplicationContext(),ChatStore.class,"suiwen.db").build();
    }

    void open() throws Exception {
        List<ChatStore.Page> rows=db.records().read();
        Map<String,String> migrated=null;
        if(rows.isEmpty()) {
            String mixed=vault.read("history","");
            migrated=ChatRecords.migrate(mixed,mixed.isEmpty()?vault.read("history.normal","[]"):"[]",
                    mixed.isEmpty()?vault.read("history.roles","[]"):"[]",vault.read("characters",""));
            write(migrated,true);
            rows=db.records().read();
        }
        readPages(rows);
        if(migrated!=null && !migrated.equals(cache)) throw new IOException("Migration verification failed");
        ChatRecords.validate(cache);
        vault.retireLegacy();
    }

    private void readPages(List<ChatStore.Page> rows) throws Exception {
        String key=null;
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        int part=0;
        for(ChatStore.Page row:rows) {
            if(!row.recordId.equals(key)) {
                if(key!=null) unpack(key,bytes);
                bytes.reset();
                part=0;
                key=row.recordId;
            }
            if(row.part!=part++) throw new IOException();
            bytes.write(row.payload);
        }
        unpack(key,bytes);
    }

    private void unpack(String key,ByteArrayOutputStream bytes) throws Exception {
        cache.put(key,new String(vault.openImage("room/"+key,bytes.toByteArray()),StandardCharsets.UTF_8));
    }

    String get(String key,String fallback) { return cache.getOrDefault(key,fallback); }
    Map<String,String> snapshot() { return new HashMap<>(cache); }

    void put(String key,String value) { change(Collections.singletonMap(key,value)); }

    void change(Map<String,String> updates) {
        for(Map.Entry<String,String> e:updates.entrySet()) {
            if(e.getValue()==null) cache.remove(e.getKey());
            else cache.put(e.getKey(),e.getValue());
        }
        Map<String,String> captured=new HashMap<>(updates);
        DISK.execute(()->{
            pending.putAll(captured);
            try { write(pending,false); pending.clear(); }
            catch(Exception error) { failed.run(); }
        });
    }

    void replace(Map<String,String> records) throws Exception {
        ChatRecords.validate(records);
        write(records,true);
        pending.clear();
    }

    private void write(Map<String,String> changes,boolean replace) throws Exception {
        List<ChatStore.Page> pages=new ArrayList<>();
        for(Map.Entry<String,String> e:changes.entrySet()) {
            if(e.getValue()==null) continue;
            String key=e.getKey();
            byte[] encrypted=vault.sealImage("room/"+key,e.getValue().getBytes(StandardCharsets.UTF_8));
            for(int offset=0;offset<encrypted.length;offset+=PAGE) {
                ChatStore.Page page=new ChatStore.Page();
                page.recordId=key;
                page.part=offset/PAGE;
                page.payload=Arrays.copyOfRange(encrypted,offset,Math.min(encrypted.length,offset+PAGE));
                pages.add(page);
            }
        }
        db.runInTransaction(()->{
            ChatStore.Records dao=db.records();
            if(replace) dao.clear();
            else for(String key:changes.keySet()) dao.delete(key);
            for(ChatStore.Page page:pages) dao.insert(page);
        });
    }
    void close() { DISK.execute(db::close); }
}
