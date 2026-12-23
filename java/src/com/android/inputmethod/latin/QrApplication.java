package com.android.inputmethod.latin;

import android.app.Application;
import android.content.SharedPreferences;
import android.preference.PreferenceManager;

public final class QrApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        SharedPreferences p=PreferenceManager.getDefaultSharedPreferences(this);
        if (p.getBoolean("qr20.defaults",false)) return;
        SharedPreferences.Editor e=p.edit();
        for(String key : new String[]{"pref_show_emoji_key","pref_enable_emoji_alt_physical_key",
                "sound_on","pref_show_setup_wizard_icon","pref_space_trackpad",
                "pref_key_auto_correction","pref_key_use_contacts_dict"})
            if(!p.contains(key)) e.putBoolean(key,false);
        for(String key : new String[]{"pref_show_number_row","pref_show_longpress_hints",
                "qr20.zoom","pref_voice_input_key","pref_input_assistance_enabled","show_suggestions"})
            if(!p.contains(key)) e.putBoolean(key,true);
        if(!p.contains("pref_key_use_double_space_period")) e.putBoolean("pref_key_use_double_space_period",false);
        if(!p.contains("qrboard_keyboard_transparency")) e.putString("qrboard_keyboard_transparency","10");
        if(!p.contains("qrboard_panel_transparency")) e.putString("qrboard_panel_transparency","20");
        if(!p.contains("pref_keyboard_height_scale")) e.putFloat("pref_keyboard_height_scale",0.6f);
        if(!p.contains("pref_keyboard_theme_20140509")) e.putString("pref_keyboard_theme_20140509","6");
        e.putBoolean("qr20.defaults",true).apply();
    }
}
