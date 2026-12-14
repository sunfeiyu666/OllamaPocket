package cn.suiwen.mobile;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.LruCache;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Only an encrypted, resized local copy survives the picker grant. No URI enters the prompt. */
final class RoleImages {
    static final int PICK = 73;
    private final MainActivity host;
    private final File folder;
    private final Vault vault;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final LruCache<String, Bitmap> cache = new LruCache<String, Bitmap>(10 * 1024 * 1024) {
        @Override protected int sizeOf(String id, Bitmap bitmap) { return bitmap.getByteCount(); }
    };
    private Consumer<String> pending;
    private boolean cover;

    RoleImages(MainActivity host, Vault vault) {
        this.host = host;
        this.vault = vault;
        folder = new File(host.getFilesDir(),"portraits");
    }

    void removeUnused(List<Persona> library, List<Conversation> chats) {
        Set<String> keep = new HashSet<>();
        List<Persona> all = new ArrayList<>(library);
        for (Conversation chat : chats) if (chat.role != null) all.add(chat.role);
        for (Persona p : all) Collections.addAll(keep,p.cover,p.portrait,p.userPhoto);
        worker.execute(() -> {
            File[] files = folder.listFiles();
            if (files != null) for (File file : files) {
                if (file.getName().matches("[0-9a-f]{32}") && !keep.contains(file.getName())) file.delete();
            }
        });
    }

    void show(ImageView view, String id) {
        view.setTag(id);
        view.setImageDrawable(null);
        if (!id.matches("[0-9a-f]{32}")) return;
        Bitmap ready = cache.get(id);
        if (ready != null) { view.setImageBitmap(ready); return; }
        worker.execute(() -> {
            try {
                Bitmap loaded = cache.get(id);
                if (loaded == null) {
                    byte[] bytes = vault.openImage(id,Files.readAllBytes(new File(folder,id).toPath()));
                    loaded = BitmapFactory.decodeByteArray(bytes,0,bytes.length);
                    if (loaded == null) return;
                    cache.put(id,loaded);
                }
                Bitmap result = loaded;
                host.runOnUiThread(() -> {
                    if (!host.isDestroyed() && id.equals(view.getTag())) view.setImageBitmap(result);
                });
            } catch (Exception ignored) { /* Keep the default color if the file is unavailable. */ }
        });
    }

    void pick(boolean background, Consumer<String> receive) {
        if (pending != null) { message("图片处理中，请稍候"); return; }
        pending = receive;
        cover = background;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                host.startActivityForResult(new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"), PICK);
                return;
            }
        } catch (ActivityNotFoundException ignored) { }
        try {
            host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), PICK);
        } catch (ActivityNotFoundException unavailable) {
            pending = null;
            message("未找到可用的图片选择器");
        }
    }

    boolean busy() { return pending != null; }

    void result(int status, Intent data) {
        Uri uri = data == null ? null : data.getData();
        if (pending == null || status != Activity.RESULT_OK || uri == null) {
            pending = null;
            return;
        }
        if (!"content".equals(uri.getScheme())) {
            pending = null;
            message("请从相册选择图片");
            return;
        }
        boolean wide = cover;
        worker.execute(() -> {
            String saved = null;
            try {
                Bitmap bitmap = decode(uri, wide ? 1440 : 640);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG,91,bytes)) throw new IOException();
                String id = Relay.id();
                Files.createDirectories(folder.toPath());
                Files.write(new File(folder,id).toPath(),vault.sealImage(id,bytes.toByteArray()));
                cache.put(id,bitmap);
                saved = id;
            } catch (Exception | OutOfMemoryError invalid) { /* Report on the UI thread. */ }
            String id = saved;
            host.runOnUiThread(() -> {
                Consumer<String> target = pending;
                pending = null;
                if (target == null || host.isDestroyed()) return;
                if (id == null) message("无法读取这张图片，请换一张重试");
                else target.accept(id);
            });
        });
    }

    private Bitmap decode(Uri uri, int edge) throws IOException {
        ContentResolver resolver = host.getContentResolver();
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver,uri), (decoder,info,source) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                float scale = Math.min(1f,edge / (float)Math.max(w,h));
                decoder.setTargetSize(Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)));
            });
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = resolver.openInputStream(uri)) { BitmapFactory.decodeStream(in,null,options); }
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (Math.max(options.outWidth,options.outHeight) / options.inSampleSize > edge) options.inSampleSize *= 2;
        Bitmap bitmap;
        try (InputStream in = resolver.openInputStream(uri)) { bitmap = BitmapFactory.decodeStream(in,null,options); }
        if (bitmap == null) throw new IOException();
        try (InputStream in = resolver.openInputStream(uri)) {
            int rotation = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
            Matrix matrix = new Matrix();
            matrix.setRotate(rotation == 6 ? 90 : rotation == 3 ? 180 : rotation == 8 ? 270 : 0);
            return Bitmap.createBitmap(bitmap,0,0,bitmap.getWidth(),bitmap.getHeight(),matrix,true);
        } catch (IOException ignored) { return bitmap; }
    }

    private void message(String text) { Toast.makeText(host,text,Toast.LENGTH_SHORT).show(); }
    void close() { pending = null; worker.shutdownNow(); }
}
