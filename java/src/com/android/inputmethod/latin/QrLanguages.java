package com.android.inputmethod.latin;

import android.content.*;
import android.preference.PreferenceManager;
import android.view.inputmethod.*;
import java.util.*;
import com.android.inputmethod.latin.utils.SubtypeLocaleUtils;

public final class QrLanguages {
    private static final String LANGS="qr20.languages", CURRENT="qr20.current";
    private static SharedPreferences prefs(Context c){return PreferenceManager.getDefaultSharedPreferences(c);}
    public static String id(InputMethodSubtype sub){
        return sub.getLocale()+"/"+SubtypeLocaleUtils.getKeyboardLayoutSetName(sub);
    }
    public static List<InputMethodSubtype> catalog(Context c){
        RichInputMethodManager manager=RichInputMethodManager.getInstance();
        InputMethodInfo info=manager.getInputMethodInfoOfThisIme();
        Map<String,InputMethodSubtype> map=new LinkedHashMap<>();
        for(int i=0;i<info.getSubtypeCount();i++){
            InputMethodSubtype s=info.getSubtypeAt(i);
            if("keyboard".equals(s.getMode()) && !s.getLocale().equals("zz") && !s.getLocale().isEmpty()
                    && !com.android.inputmethod.latin.utils.AdditionalSubtypeUtils.isAdditionalSubtype(s))
                map.put(id(s),s);
        }
        for(InputMethodSubtype s:manager.getAdditionalSubtypes()) map.put(id(s),s);
        return new ArrayList<>(map.values());
    }
    public static List<InputMethodSubtype> enabled(Context c){
        List<InputMethodSubtype> all=catalog(c),out=new ArrayList<>();
        String ids=prefs(c).getString(LANGS,null);
        if(ids==null){
            for(String code:new String[]{"ru","en_US"})
                for(InputMethodSubtype s:all)if(code.equals(s.getLocale())){out.add(s);break;}
        }else for(String key:ids.split(";"))
            for(InputMethodSubtype s:all) if(id(s).equals(key)){out.add(s);break;}
        if(out.isEmpty()&&!all.isEmpty())out.add(all.get(0));
        return out;
    }
    public static boolean toggle(Context c,InputMethodSubtype sub){
        List<String> keys=new ArrayList<>();
        for(InputMethodSubtype s:enabled(c)) keys.add(id(s));
        if(!keys.remove(id(sub)))keys.add(id(sub));
        if(keys.isEmpty())return false;
        prefs(c).edit().putString(LANGS,android.text.TextUtils.join(";",keys)).apply();
        return true;
    }
    public static InputMethodSubtype current(Context c){
        List<InputMethodSubtype> list=enabled(c);
        String selected=prefs(c).getString(CURRENT,"");
        for(InputMethodSubtype s:list) if(id(s).equals(selected))return s;
        return list.isEmpty()?null:list.get(0);
    }
    public static InputMethodSubtype next(Context c){
        List<InputMethodSubtype> list=enabled(c);
        if(list.size()<2)return null;
        InputMethodSubtype next=list.get((list.indexOf(current(c))+1)%list.size());
        prefs(c).edit().putString(CURRENT,id(next)).apply();
        return next;
    }
}
