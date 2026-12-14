package cn.suiwen.mobile;

import androidx.annotation.NonNull;
import androidx.room.*;
import java.util.List;

@Database(entities=ChatStore.Page.class, version=1, exportSchema=false)
abstract class ChatStore extends RoomDatabase {
    // Bound each encrypted blob to stay below the Android cursor window size.
    @Entity(tableName="records",primaryKeys={"recordId","part"})
    public static class Page {
        @NonNull public String recordId="";
        public int part;
        @NonNull public byte[] payload=new byte[0];
    }

    @Dao
    public interface Records {
        @Query("SELECT * FROM records ORDER BY recordId,part") List<Page> read();
        @Query("DELETE FROM records WHERE recordId=:id") void delete(String id);
        @Query("DELETE FROM records") void clear();
        @Insert void insert(Page page);
    }
    abstract Records records();
}
