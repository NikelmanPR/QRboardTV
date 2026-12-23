package com.android.inputmethod.latin.settings;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.provider.Settings;
import androidx.core.content.FileProvider;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.*;
import org.json.*;

@SuppressWarnings("deprecation")
final class QrUpdater {
    private final Activity host;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile int generation;
    private volatile HttpURLConnection connection;
    private ProgressDialog progress;
    private AlertDialog dialog;
    private QrRelease pending;
    private final File dir;
    private final PackageManager pm;
    private final String pkg;
    private static final int PERMISSION=4471;

    QrUpdater(Activity a) {
        host=a; pm=a.getPackageManager(); pkg=a.getPackageName();
        dir=new File(a.getCacheDir(),"qr-updates");
    }
    private void stop() {
        generation++;
        HttpURLConnection c=connection;
        if(c!=null) new Thread(c::disconnect,"qr-disconnect").start();
        if(progress!=null)progress.dismiss();
        progress=null;
    }
    void close(){
        stop();worker.shutdownNow();
        if(dialog!=null)dialog.dismiss();
    }
    private boolean active(int id){return id==generation && !host.isFinishing() && !host.isDestroyed();}
    private void ui(int id,Runnable task){
        host.runOnUiThread(()->{if(active(id))task.run();});
    }
    private void show(String title,String text,String action,Runnable click){
        if(progress!=null)progress.dismiss();
        progress=null;
        AlertDialog.Builder b=new AlertDialog.Builder(host).setTitle(title).setMessage(text);
        if(click==null)b.setPositiveButton("ОК",null);
        else b.setNegativeButton("Отмена",null).setPositiveButton(action,(d,w)->click.run());
        dialog=b.show();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).requestFocus();
    }
    private void error(String msg){show("Обновление QRboard TV",msg,null,null);}
    private int begin(String title,boolean download){
        stop();
        progress=new ProgressDialog(host);
        progress.setTitle(title);
        if(download){progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);progress.setMax(100);}
        else progress.setMessage("Пожалуйста, подождите…");
        progress.setCancelable(true);
        progress.setOnCancelListener(d->stop());
        progress.setButton(DialogInterface.BUTTON_NEGATIVE,"Отмена",(d,w)->stop());
        progress.show();
        return generation;
    }
    private static final class Problem extends IOException {Problem(String message){super(message);}}
    private HttpURLConnection open(int id,String address) throws IOException {
        URL u=new URL(address);
        for(int i=0;i<6 && id==generation;i++){
            if(!QrRelease.allowed(u))throw new Problem("Недопустимый адрес загрузки.");
            HttpURLConnection c=(HttpURLConnection)u.openConnection();
            connection=c;
            c.setConnectTimeout(15000); c.setReadTimeout(30000); c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);c.setRequestProperty("User-Agent","QRboardTV-Updater");
            c.setRequestProperty("Accept-Encoding","identity");
            int status=c.getResponseCode();
            if(status==200)return c;
            String next=c.getHeaderField("Location");c.disconnect();
            if(status>=300&&status<400&&next!=null){u=new URL(u,next);continue;}
            if(status==403||status==429)throw new Problem("GitHub ограничил доступ. Повторите позже.");
            throw new Problem("GitHub вернул HTTP "+status+". Попробуйте позже.");
        }
        throw new IOException();
    }
    private void disconnect(){
        HttpURLConnection c=connection;connection=null;
        if(c!=null)c.disconnect();
    }
    void check(){
        int id=begin("Проверка обновлений на GitHub",false);
        worker.execute(()->{
            try{
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                try(InputStream in=open(id,QrRelease.API).getInputStream()){
                    byte[] buf=new byte[8192];int n;
                    while((n=in.read(buf))!=-1){
                        if(id!=generation)return;
                        if(out.size()+n>2097152)throw new IOException();
                        out.write(buf,0,n);
                    }
                }
                QrRelease r;
                try{r=new QrRelease(new JSONObject(out.toString("UTF-8")));}
                catch(Exception e){throw new Problem("В релизе нет подходящего QRboardTV.apk с SHA-256 или не распознана версия.");}
                String current=pm.getPackageInfo(pkg,0).versionName;
                int diff=QrRelease.compare(r.version,current);
                String versions="Установлено  "+current+"\nGitHub  "+r.version;
                ui(id,()->{
                    if(diff<=0)show("Обновлений нет",versions+(diff<0?"\n\nУстановленная версия новее.":""),null,null);
                    else show("Доступна версия "+r.version,versions+"\n\nЗагрузить с GitHub?  "+((r.size+1048575)/1048576)+" МБ",
                        "Скачать",()->download(r));
                });
            }catch(Exception e){ui(id,()->error(e instanceof Problem?e.getMessage():"Не удалось проверить обновления. Проверьте подключение к GitHub."));}
            finally{disconnect();}
        });
    }
    private File target(QrRelease r){return new File(dir,r.hash+".apk");}
    private void download(QrRelease r){
        int id=begin("Загрузка QRboard TV "+r.version,true);
        worker.execute(()->{
            File temp=null;
            try{
                if(!dir.isDirectory()&&!dir.mkdirs())throw new Problem("Не удалось создать папку обновлений.");
                File[] files=dir.listFiles();
                if(files!=null)for(File file:files)if(!file.equals(target(r)))file.delete();
                if(!target(r).isFile() || !validHash(target(r),r,id)){
                    target(r).delete();
                    if(dir.getUsableSpace()<r.size+16777216L)throw new Problem("Недостаточно свободного места на ТВ.");
                    temp=File.createTempFile("download",".part",dir);
                    long total=0;int last=-1;
                    try(InputStream in=open(id,r.url).getInputStream();OutputStream out=new FileOutputStream(temp)){
                        int n;byte[] buf=new byte[65536];
                        while((n=in.read(buf))!=-1){
                            if(generation!=id)return;
                            total+=n;
                            if(total>r.size)throw new Problem("Размер APK отличается от опубликованного.");
                            out.write(buf,0,n);
                            final int percent=(int)(total*100/r.size);
                            if(last!=percent){last=percent;ui(id,()->{if(progress!=null)progress.setProgress(percent);});}
                        }
                    }
                    if(!validHash(temp,r,id))throw new Problem("Размер или SHA-256 APK не совпадает. Установка отменена.");
                    if(!temp.renameTo(target(r)))throw new IOException();
                }
                if(!verify(r)){target(r).delete();throw new Problem("Не совпадает подпись, пакет или версия APK. Установка отменена.");}
                ui(id,()->show("QRboard TV "+r.version,"Файл и подпись проверены. Открыть установщик Android?",
                        "Установить",()->install(r)));
            }catch(Exception e){ui(id,()->error(e instanceof Problem?e.getMessage():"Загрузка или проверка APK не удалась. Повторите попытку."));}
            finally{disconnect();if(temp!=null)temp.delete();}
        });
    }
    private boolean validHash(File file,QrRelease r,int id)throws Exception{
        if(file.length()!=r.size)return false;
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){
            byte[] buf=new byte[65536];int n;
            while((n=in.read(buf))!=-1){if(id!=generation)throw new InterruptedIOException();md.update(buf,0,n);}
        }
        StringBuilder digest=new StringBuilder();
        for(byte b:md.digest())digest.append(Integer.toHexString((b&255)+256).substring(1));
        return r.hash.equalsIgnoreCase(digest.toString());
    }
    private boolean verify(QrRelease r)throws Exception{
        PackageInfo old=pm.getPackageInfo(pkg,PackageManager.GET_SIGNING_CERTIFICATES);
        PackageInfo next=pm.getPackageArchiveInfo(target(r).getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
        if(next==null || !pkg.equals(next.packageName) || !r.version.equals(next.versionName)
                || next.getLongVersionCode()<=old.getLongVersionCode() || next.applicationInfo==null
                || next.applicationInfo.minSdkVersion>android.os.Build.VERSION.SDK_INT
                || old.signingInfo==null || next.signingInfo==null)return false;
        Signature[] a=old.signingInfo.getApkContentsSigners(), b=next.signingInfo.getApkContentsSigners();
        return a!=null && a.length>0 && Arrays.equals(a,b);
    }
    private void install(QrRelease r){
        if(!pm.canRequestPackageInstalls()){
            show("Разрешение Android","Разрешите установку из этого источника для QRboard TV, затем вернитесь назад.",
                    "Настройки",()->{
                try{pending=r;host.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"+pkg)),PERMISSION);}
                catch(RuntimeException e){pending=null;error("Откройте настройки ТВ и разрешите QRboard TV установку из неизвестных источников.");}
            });
            return;
        }
        try{
            if(!target(r).isFile()){error("Файл удалён. Повторите загрузку.");return;}
            Uri uri=FileProvider.getUriForFile(host,pkg+".updates",target(r));
            host.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(RuntimeException e){error("Не удалось открыть системный установщик. Проверьте ограничения прошивки ТВ.");}
    }
    void result(int code){
        if(code!=PERMISSION||pending==null)return;
        QrRelease r=pending;pending=null;
        if(pm.canRequestPackageInstalls())install(r);
        else error("Разрешение на установку не выдано. Текущая версия сохранена.");
    }
}
