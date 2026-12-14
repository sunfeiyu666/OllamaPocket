package cn.suiwen.mobile;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.text.InputType;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;

final class Backups {
    private static final int EXPORT=80,IMPORT=81;
    private final MainActivity host;
    private final Vault vault;
    private final Archive archive;
    private final File folder;
    Backups(MainActivity host,Vault vault,Archive archive) {
        this.host=host;
        this.vault=vault;
        this.archive=archive;
        folder=new File(host.getFilesDir(),"portraits");
    }

    void show() {
        new AlertDialog.Builder(host).setTitle("备份与恢复")
            .setMessage("包含聊天、角色库、图片、长期记忆和模型参数。不含配对密钥。备份内容上限 32 MB，请妥善保管密码。")
            .setPositiveButton("导出备份",(d,i)->pick(true))
            .setNeutralButton("恢复备份",(d,i)->pick(false)).setNegativeButton("取消",null).show();
    }

    private void pick(boolean export) {
        Intent intent=new Intent(export?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType(export?"application/octet-stream":"*/*");
        if(export) intent.putExtra(Intent.EXTRA_TITLE,"Suiwen-"+System.currentTimeMillis()+".swb");
        try { host.startActivityForResult(intent,export?EXPORT:IMPORT); }
        catch(ActivityNotFoundException e) { message("请先启用系统文件选择器"); }
    }

    private void message(String text) { Toast.makeText(host,text,Toast.LENGTH_LONG).show(); }

    boolean result(int request,int result,Intent intent) {
        if(request!=IMPORT && request!=EXPORT) return false;
        if(result!=Activity.RESULT_OK || intent==null || intent.getData()==null) return true;
        Uri uri=intent.getData();
        if(!"content".equals(uri.getScheme())) return true;
        boolean export=request==EXPORT;
        LinearLayout fields=host.layout(LinearLayout.VERTICAL);
        fields.setPadding(host.dp(24),0,host.dp(24),0);
        EditText password=secret(fields,export?"设置密码，至少 8 位":"备份密码");
        EditText again=export?secret(fields,"再次输入密码"):null;
        AlertDialog dialog=new AlertDialog.Builder(host).setTitle(export?"加密备份":"验证备份")
                .setView(fields).setPositiveButton("继续",null).setNegativeButton("取消",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            if(password.length()<8) { password.setError("至少 8 位"); return; }
            if(export && !android.text.TextUtils.equals(password.getText(),again.getText())) {
                again.setError("两次密码不一致"); return;
            }
            char[] key=new char[password.length()];
            password.getText().getChars(0,key.length,key,0);
            password.setText("");
            if(export) again.setText("");
            dialog.dismiss();
            Map<String,String> snapshot=archive.snapshot();
            run(export?"正在加密…":"正在校验…",()->{
                try {
                    if(export) {
                        byte[] raw=BackupFile.serialize(snapshot,ChatRecords.validate(snapshot),
                                id->vault.openImage(id,Files.readAllBytes(new File(folder,id).toPath())));
                        byte[] sealed=BackupFile.crypt(raw,key,true);
                        try(OutputStream out=host.getContentResolver().openOutputStream(uri,"wt")) { out.write(sealed); }
                        return ()->message("加密备份已保存");
                    }
                    byte[] sealed;
                    try(InputStream in=host.getContentResolver().openInputStream(uri)) { sealed=BackupFile.read(in); }
                    BackupFile backup=new BackupFile(BackupFile.crypt(sealed,key,false));
                    if(!ChatRecords.validate(backup.data).equals(backup.images.keySet())) throw new IOException();
                    int count=ChatRecords.conversations(backup.data).size();
                    return ()->confirm(backup,count);
                } finally { Arrays.fill(key,'\0'); }
            });
        });
        return true;
    }

    private EditText secret(LinearLayout fields,String hint) {
        EditText input=new EditText(host);
        input.setHint(hint);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        host.add(fields,input,6);
        return input;
    }

    private void confirm(BackupFile backup,int count) {
        new AlertDialog.Builder(host).setTitle("恢复 "+count+" 个对话？")
            .setMessage("将替换本机全部聊天、角色、记忆和模型参数。当前电脑配对不变。建议先导出现有数据。")
            .setNegativeButton("取消",null).setPositiveButton("确认替换",(d,i)->run("正在恢复…",()->{
                for(Map.Entry<String,byte[]> entry:backup.images.entrySet()) {
                    String id=entry.getKey();
                    File target=new File(folder,id);
                    if(target.exists()) {
                        byte[] existing=vault.openImage(id,Files.readAllBytes(target.toPath()));
                        if(!Arrays.equals(existing,entry.getValue())) throw new IOException();
                    } else {
                        Files.createDirectories(folder.toPath());
                        File tmp=File.createTempFile("restore",".tmp",folder);
                        try {
                            Files.write(tmp.toPath(),vault.sealImage(id,entry.getValue()));
                            Files.move(tmp.toPath(),target.toPath());
                        } finally { Files.deleteIfExists(tmp.toPath()); }
                    }
                }
                archive.replace(backup.data);
                return ()->{ message("备份已恢复"); host.recreate(); };
            })).show();
    }

    private void run(String title,java.util.concurrent.Callable<Runnable> task) {
        AlertDialog wait=new AlertDialog.Builder(host).setMessage(title).setCancelable(false).show();
        Archive.DISK.execute(()->{
            Runnable done;
            try { done=task.call(); }
            catch(Exception e) {
                String reason="size".equals(e.getMessage())?"备份超过 32 MB":"操作失败，请检查密码、文件和存储空间";
                done=()->message(reason);
            }
            Runnable callback=done;
            host.runOnUiThread(()->{
                if(!host.isDestroyed() && !host.isFinishing()) { wait.dismiss(); callback.run(); }
            });
        });
    }
}
