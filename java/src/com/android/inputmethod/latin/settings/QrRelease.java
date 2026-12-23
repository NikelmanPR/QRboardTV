package com.android.inputmethod.latin.settings;

import org.json.*;
import java.net.*;
import java.io.*;
import java.util.Locale;

final class QrRelease {
    static final String REPO = "NikelmanPR/QRboardTV";
    static final String API = "https://api.github.com/repos/"+REPO+"/releases/latest";
    final String version, url, hash;
    final long size;
    QrRelease(JSONObject release) throws Exception {
        if (release.getBoolean("draft") || release.getBoolean("prerelease"))
            throw new IOException("Не стабильный выпуск");
        String tag=release.getString("tag_name");
        version=normalize(tag);
        JSONArray list=release.getJSONArray("assets");
        JSONObject apk=null;
        for(int i=0;i<list.length();i++){
            JSONObject a=list.getJSONObject(i);
            if("QRboardTV.apk".equals(a.getString("name")) && "uploaded".equals(a.getString("state"))) apk=a;
        }
        if(apk==null)throw new IOException("Нет QRboardTV.apk");
        url=apk.getString("browser_download_url");
        size=apk.getLong("size");
        String digest=apk.optString("digest","");
        if(!url.equals("https://github.com/"+REPO+"/releases/download/"+tag+"/QRboardTV.apk")
                || size<1 || size>536870912L || !digest.matches("sha256:[a-fA-F0-9]{64}"))
            throw new IOException("Нет проверенных данных APK");
        hash=digest.substring(7);
    }
    static String normalize(String s) throws IOException {
        if(s==null || !s.matches("[vV]?[0-9]{1,9}([.][0-9]{1,9}){1,3}"))
            throw new IOException("Неверная версия");
        return s.replaceFirst("^[vV]","");
    }
    static int compare(String a,String b) throws IOException {
        String[] x=normalize(a).split("[.]"),y=normalize(b).split("[.]");
        for(int i=0;i<Math.max(x.length,y.length);i++){
            int p=i<x.length?Integer.parseInt(x[i]):0,q=i<y.length?Integer.parseInt(y[i]):0;
            if(p!=q)return Integer.compare(p,q);
        }
        return 0;
    }
    static boolean allowed(URL u){
        String h=u.getHost().toLowerCase(Locale.ROOT);
        return "https".equals(u.getProtocol()) && u.getUserInfo()==null && u.getPort()==-1 &&
            (h.equals("github.com")||h.equals("api.github.com")||h.equals("release-assets.githubusercontent.com")
             ||h.equals("objects.githubusercontent.com")||h.equals("github-releases.githubusercontent.com"));
    }
}
