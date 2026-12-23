package com.android.inputmethod.latin.settings;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.preference.*;
import android.provider.Settings;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import com.android.inputmethod.latin.*;
import com.android.inputmethod.latin.utils.SubtypeLocaleUtils;
import com.android.inputmethod.dictionarypack.DictionarySettingsActivity;
import java.util.*;

@SuppressWarnings("deprecation")
public final class TvSettings extends Activity {
    private static final String MIC="android.permission.RECORD_AUDIO",CONTACT="android.permission.READ_CONTACTS",
        HELP="pref_input_assistance_enabled",ICON="pref_show_setup_wizard_icon",DONE="qr20.done",
        CONTACTS="pref_key_use_contacts_dict";
    private static final int MINT=0xffa4efda,DARK=0xff103133,WHITE=0xfff5f8fc,MUTED=0xffb7c8da;
    private SharedPreferences p;
    private InputMethodManager imm;
    private LinearLayout side,content;
    private ScrollView scroll;
    private TextView back,updateButton;
    private QrUpdater updater;
    private int tab,focus;
    private boolean ready,rail;
    private final List<View> rows=new ArrayList<>(),tabs=new ArrayList<>();
    private final String[] titles={"Настройки","Языки","Вид и раскладки","Помощь при вводе","Подключение"};
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout box(int orient){LinearLayout b=new LinearLayout(this);b.setOrientation(orient);return b;}
    private TextView label(String t,int size,int color){
        TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);return v;
    }
    private void bg(View v,int color){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(10));v.setBackground(g);
    }
    private void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    private LinearLayout.LayoutParams width(int w){return new LinearLayout.LayoutParams(0,-1,w);}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        p=PreferenceManager.getDefaultSharedPreferences(this);
        imm=getSystemService(InputMethodManager.class);
        tab=p.getBoolean(DONE,false)&&selected()?0:4;
        if(state!=null){tab=state.getInt("tab");focus=state.getInt("focus");rail=state.getBoolean("rail");}
        LinearLayout root=box(1);root.setBackgroundColor(0xff101923);
        root.setPadding(dp(26),dp(10),dp(24),dp(12));
        LinearLayout head=box(0);head.setGravity(Gravity.CENTER_VERTICAL);
        back=label("←",27,WHITE);back.setContentDescription("Назад");back.setGravity(Gravity.CENTER);
        back.setFocusable(true);back.setOnClickListener(v->finish());
        back.setOnFocusChangeListener((v,f)->{bg(v,f?MINT:0xff253546);back.setTextColor(f?DARK:WHITE);});
        head.addView(back,dp(54),dp(44));
        head.addView(label("   QRboard TV",23,WHITE),new LinearLayout.LayoutParams(0,-2,1));
        head.addView(label("2.0",15,MUTED));root.addView(head,-1,dp(56));
        LinearLayout main=box(0);root.addView(main,new LinearLayout.LayoutParams(-1,0,1));
        side=box(1);side.setPadding(0,dp(10),dp(18),0);
        ScrollView nav=new ScrollView(this);nav.addView(side);main.addView(nav,width(30));
        scroll=new ScrollView(this);content=box(1);scroll.addView(content);main.addView(scroll,width(70));
        for(int j=0;j<titles.length;j++){
            final int i=j;TextView v=label(titles[i],17,WHITE);v.setGravity(Gravity.CENTER_VERTICAL);
            v.setPadding(dp(14),dp(8),dp(6),dp(8));v.setMinHeight(dp(52));v.setFocusable(true);
            v.setOnFocusChangeListener((a,f)->{
                if(f&&ready){rail=true;if(tab!=i){tab=i;focus=0;fill();}} paintTabs();
            });
            v.setOnClickListener(a->{if(tab!=i){tab=i;focus=0;fill();}enter();});
            tabs.add(v);side.addView(v,-1,-2);
        }
        updater=new QrUpdater(this);
        updateButton=label("Проверить обновления",16,MINT);
        updateButton.setGravity(Gravity.CENTER_VERTICAL);
        updateButton.setPadding(dp(14),dp(8),dp(6),dp(8));
        updateButton.setMinHeight(dp(52));
        updateButton.setFocusable(true);
        updateButton.setOnClickListener(v->updater.check());
        updateButton.setOnFocusChangeListener((v,f)->{
            if(f)rail=true;
            bg(v,f?MINT:0xff20394a);
            updateButton.setTextColor(f?DARK:MINT);
        });
        bg(updateButton,0xff20394a);
        LinearLayout.LayoutParams buttonParams=new LinearLayout.LayoutParams(-1,-2);
        buttonParams.topMargin=dp(10);
        side.addView(updateButton,buttonParams);
        root.addView(label("↑ ↓  Выбор       ← →  Разделы и параметры       OK  Изменить       Назад  Выход",13,MUTED));
        setContentView(root);
    }
    private void paintTabs(){
        for(int i=0;i<tabs.size();i++){
            TextView t=(TextView)tabs.get(i);boolean f=t.hasFocus();
            bg(t,f?MINT:i==tab?0xff285052:0);t.setTextColor(f?DARK:i==tab?MINT:WHITE);
        }
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putInt("tab",tab);b.putInt("focus",focus);b.putBoolean("rail",rail);
    }
    @Override protected void onDestroy(){
        if(updater!=null)updater.close();
        super.onDestroy();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(updater!=null)updater.result(request);
    }
    @Override protected void onResume(){super.onResume();refresh();}
    @Override public void onWindowFocusChanged(boolean has){
        super.onWindowFocusChanged(has);if(has&&tab==4&&ready&&!isFinishing())refresh();
    }
    private void refresh(){
        boolean keepUpdate=updateButton!=null&&updateButton.hasFocus();boolean left=rail;int saved=focus;ready=false;fill();focus=saved;rail=left;ready=true;
        if(keepUpdate)updateButton.requestFocus();else if(left)tabs.get(tab).requestFocus();else enter();
    }
    private void enter(){
        if(rows.isEmpty())return;
        int n=Math.min(focus,rows.size()-1);
        while(n>0&&!rows.get(n).isEnabled())n--;
        final View r=rows.get(n);rail=false;r.requestFocus();
        scroll.post(()->{if(r.hasFocus()&&r.getParent()==content){
            if(r==rows.get(0))scroll.scrollTo(0,0);
            else r.requestRectangleOnScreen(new Rect(0,0,r.getWidth(),r.getHeight()),true);
        }});
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        int code=e.getKeyCode();View v=getCurrentFocus();
        if(e.getAction()==KeyEvent.ACTION_DOWN){
            if(v==back&&code==KeyEvent.KEYCODE_DPAD_DOWN){tabs.get(tab).requestFocus();return true;}
            if(v==updateButton){
                if(code==KeyEvent.KEYCODE_DPAD_UP){tabs.get(tabs.size()-1).requestFocus();return true;}
                if(code==KeyEvent.KEYCODE_DPAD_RIGHT){enter();return true;}
                if(code==KeyEvent.KEYCODE_DPAD_DOWN)return true;
            }
            if(tabs.contains(v)){
                if(code==KeyEvent.KEYCODE_DPAD_DOWN && v==tabs.get(tabs.size()-1)){
                    updateButton.requestFocus();return true;
                }
                if(code==KeyEvent.KEYCODE_DPAD_RIGHT){enter();return true;}
                if(code==KeyEvent.KEYCODE_DPAD_LEFT||(code==KeyEvent.KEYCODE_DPAD_UP&&tab==0)){back.requestFocus();return true;}
            }
            if(rows.contains(v)){
                if(code==KeyEvent.KEYCODE_DPAD_LEFT){tabs.get(tab).requestFocus();return true;}
                if(code==KeyEvent.KEYCODE_DPAD_DOWN||code==KeyEvent.KEYCODE_DPAD_UP){
                    int step=code==KeyEvent.KEYCODE_DPAD_DOWN?1:-1;
                    for(int i=rows.indexOf(v)+step;i>=0&&i<rows.size();i+=step)if(rows.get(i).isEnabled()){
                        focus=i;enter();return true;
                    }
                    if(step<0)back.requestFocus();return true;
                }
            }
        }
        return super.dispatchKeyEvent(e);
    }
    private void group(String title){
        TextView t=label(title,15,MINT);t.setPadding(dp(12),dp(14),0,dp(6));content.addView(t);
    }
    private void row(String title,String desc,String value,Boolean checked,boolean enabled,Runnable click){
        LinearLayout b=box(0);b.setGravity(Gravity.CENTER_VERTICAL);b.setPadding(dp(15),dp(9),dp(14),dp(9));
        b.setMinimumHeight(dp(52));b.setFocusable(enabled);b.setEnabled(enabled);b.setAlpha(enabled?1:.48f);
        LinearLayout words=box(1);TextView t=label(title,17,WHITE),sub=label(desc,13,MUTED);
        words.addView(t);if(!desc.isEmpty())words.addView(sub);
        b.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        TextView tail=label("  "+value,16,MINT);
        if(checked==null)b.addView(tail);else{
            Switch sw=new Switch(this);sw.setClickable(false);sw.setFocusable(false);sw.setChecked(checked);
            sw.setThumbTintList(ColorStateList.valueOf(checked?0xff106557:WHITE));
            sw.setTrackTintList(ColorStateList.valueOf(checked?0xff58d5b7:0xff53667a));
            sw.setTrackTintMode(PorterDuff.Mode.SRC_IN);sw.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            b.addView(sw);
        }
        b.setContentDescription(title+", "+desc+", "+(checked==null?value:checked?"включено":"выключено"));
        int i=rows.size();rows.add(b);bg(b,0xff1a2839);
        b.setOnFocusChangeListener((v,f)->{
            if(f&&ready){focus=i;rail=false;}
            bg(b,f?MINT:0xff1a2839);t.setTextColor(f?DARK:WHITE);sub.setTextColor(f?0xff285356:MUTED);
            tail.setTextColor(f?DARK:MINT);
        });
        b.setOnClickListener(v->{focus=i;rail=false;click.run();});
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(4);content.addView(b,lp);
    }
    private void action(String t,String d,Runnable r){row(t,d,"›",null,true,r);}
    private boolean get(String key,boolean def){return p.getBoolean(key,def);}
    private void toggle(String key,String t,String d,boolean def){toggle(key,t,d,def,true);}
    private void toggle(String key,String t,String d,boolean def,boolean active){
        boolean on=get(key,def)&&(!key.equals(CONTACTS)||granted(CONTACT));
        row(t,d,"",active&&on,active,()->{
            if(key.equals(CONTACTS)&&!on&&!granted(CONTACT)){ask(CONTACT,32);return;}
            p.edit().putBoolean(key,!on).apply();
            if(key.equals(ICON))SystemBroadcastReceiver.toggleAppIcon(this);
            refresh();
        });
    }
    private void choices(String title,String[] names,int current,boolean enabled,java.util.function.IntConsumer onPick){
        row(title,"",names[current]+"  ›",null,enabled,()->new AlertDialog.Builder(this).setTitle(title)
            .setSingleChoiceItems(names,current,(d,i)->{d.dismiss();onPick.accept(i);refresh();})
            .setNegativeButton("Отмена",null).show());
    }
    private void range(String key,String title,int first,int max,int step,int def,String unit,boolean active){
        boolean scale=key.equals("pref_keyboard_height_scale"),volume=key.equals("pref_keypress_sound_volume");
        boolean string=key.startsWith("qrboard_");
        int cur=string?Integer.parseInt(p.getString(key,""+def)):scale||volume?Math.round(p.getFloat(key,def/100f)*100):p.getInt(key,def);
        String[] names=new String[(max-first)/step+1];
        for(int i=0;i<names.length;i++){int n=i*step+first;names[i]=n<0?"Системная":n+unit;}
        choices(title,names,Math.max(0,Math.min(names.length-1,Math.round((cur-first)/(float)step))),active,i->{
            int n=first+i*step;SharedPreferences.Editor ed=p.edit();
            if(n<0)ed.remove(key);else if(string)ed.putString(key,""+n);
            else if(scale||volume)ed.putFloat(key,n/100f);else ed.putInt(key,n);
            ed.apply();
        });
    }
    private void fill(){
        rows.clear();content.removeAllViews();paintTabs();
        switch(tab){
        case 0:
            group("Клавиши");
            toggle("pref_show_number_row","Цифровой ряд","Цифры над буквами",true);
            toggle("pref_voice_input_key","Клавиша микрофона","Голосовой ввод с пульта доступен независимо от кнопки",true);
            toggle("pref_show_emoji_key","Клавиша смайликов","Когда место не занято клавишей смены языка",false);
            toggle("pref_enable_emoji_alt_physical_key","Смайлики по Alt","На внешней клавиатуре",false);
            group("QR-ввод");
            toggle("qrboard_enabled","Ввод с телефона","Показывать QR-панель рядом с клавиатурой",true);
            range("qrboard_width","Ширина QR-панели",18,30,2,22,"%",get("qrboard_enabled",true));
            range("qrboard_panel_transparency","Прозрачность QR-панели",0,90,5,20,"%",get("qrboard_enabled",true));
            group("Набор текста");
            toggle("auto_cap","Заглавная буква в начале предложения","",true);
            toggle("pref_key_use_double_space_period","Точка двойным пробелом","",false);
            group("Нажатие и удержание");
            toggle("pref_show_longpress_hints","Показывать на клавиатуре дополнительные символы","Второй символ в углу клавиши доступен при удержании OK",true);
            toggle("qr20.zoom","Увеличивать при удержании","Увеличивать клавишу с дополнительным символом",true);
            group("Звук и отклик");
            toggle("sound_on","Звук клавиш","",false);
            range("pref_keypress_sound_volume","Громкость клавиш",-5,100,5,-5,"%",get("sound_on",false));
            android.os.Vibrator vibrator=getSystemService(android.os.Vibrator.class);
            if(vibrator!=null&&vibrator.hasVibrator()){
                toggle("vibrate_on","Вибрация клавиш","",false);
                range("pref_vibration_duration_settings","Длительность вибрации",-5,100,5,-5," мс",get("vibrate_on",false));
            }
            group("Дополнительные настройки");
            range("pref_key_longpress_timeout","Длительное касание экрана",100,700,10,300," мс",true);
            toggle("pref_space_trackpad","Пробел как трекпад","Свайп по пробелу на сенсорном экране",false);
            toggle(ICON,"Показывать значок приложения","После настройки можно открыть меню из параметров клавиатуры Android",false);
            if(com.android.inputmethod.latin.utils.JniUtils.sHaveGestureLib){
                group("Непрерывный ввод");
                toggle("gesture_input","Ввод жестом","",true);
                toggle("pref_gesture_floating_preview_text","Слово над клавиатурой","",true,get("gesture_input",true));
                toggle("pref_gesture_preview_trail","След пальца","",true,get("gesture_input",true));
            }
            break;
        case 1: languages();break;
        case 2:
            group("Внешний вид");
            int theme=Arrays.asList("3","4","5","6").indexOf(p.getString("pref_keyboard_theme_20140509","6"));
            choices("Тема",new String[]{"Светлая","Тёмная","Системная","Material You"},Math.max(0,theme),true,
                i->com.android.inputmethod.keyboard.KeyboardTheme.saveKeyboardThemeId(i+3,p));
            range("pref_keyboard_height_scale","Высота клавиатуры",50,120,1,60,"%",true);
            range("qrboard_keyboard_transparency","Прозрачность клавиатуры",0,90,5,10,"%",true);
            group("Раскладки");
            action("Пользовательские раскладки","Выберите язык и схему букв. После создания включите её в разделе «Языки».",()->{
                Intent intent=new Intent(this,SettingsActivity.class);
                intent.putExtra(PreferenceActivity.EXTRA_SHOW_FRAGMENT,CustomInputStyleSettingsFragment.class.getName());
                intent.putExtra(PreferenceActivity.EXTRA_SHOW_FRAGMENT_TITLE,R.string.custom_input_styles_title);
                open(intent);
            });
            if(getResources().getConfiguration().smallestScreenWidthDp>=600)
                toggle("pref_split_keyboard","Разделённая клавиатура","Разнести клавиши по краям экрана",false);
            break;
        case 3:
            boolean help=get(HELP,true);
            group("Подсказки и исправления");
            toggle(HELP,"Помощь при вводе","При отключении сохраняется ваш выбор",true);
            toggle("show_suggestions","Панель подсказок","Варианты слов над клавиатурой",true,help);
            boolean panel=help && get("show_suggestions",true);
            boolean lookup=panel || (help && get("pref_key_auto_correction",false));
            toggle("next_word_prediction","Следующее слово",panel?"Варианты после пробела":"Нужна панель подсказок",true,panel);
            toggle("pref_key_auto_correction","Автоисправление","При вводе пробела, если поле разрешает",false,help);
            group("Словари");
            toggle("pref_key_use_personalized_dicts","Персональные подсказки",lookup?"":"Включите панель или автоисправление",true,lookup);
            toggle("pref_key_block_potentially_offensive","Фильтр нежелательных слов",lookup?"":"Включите панель или автоисправление",true,lookup);
            toggle(CONTACTS,"Имена из контактов",lookup?"Требуется доступ к контактам":"Включите панель или автоисправление",false,lookup);
            row("Личный словарь","Системный словарь Android","›",null,help,()->open(new Intent(Settings.ACTION_USER_DICTIONARY_SETTINGS)));
            row("Управление словарями","","›",null,help,()->open(new Intent(this,DictionarySettingsActivity.class)));
            break;
        case 4: setup();break;
        }
    }
    private void languages(){
        List<InputMethodSubtype> all;
        try {
            RichInputMethodManager.init(getApplicationContext());
            all=QrLanguages.catalog(this);
        } catch (RuntimeException ex) {
            action("Проверить подключение","Включите QRboard TV в настройках Android",this::systemKeyboard);
            return;
        }
        Set<String> enabled=new HashSet<>();
        for(InputMethodSubtype sub:QrLanguages.enabled(this))enabled.add(QrLanguages.id(sub));
        Map<String,String> titles=new HashMap<>();
        Locale ru=new Locale("ru");
        for(InputMethodSubtype sub:all){
            String name=Locale.forLanguageTag(sub.getLocale().replace('_','-')).getDisplayName(ru);
            if(name.isEmpty())name=sub.getLocale();
            titles.put(QrLanguages.id(sub),name.substring(0,1).toUpperCase(ru)+name.substring(1));
        }
        all.sort((a,b)->{
            String x=QrLanguages.id(a),y=QrLanguages.id(b);
            int cmp=Boolean.compare(enabled.contains(y),enabled.contains(x));
            if(cmp!=0)return cmp;
            if(enabled.contains(x)){
                int ruFirst=Boolean.compare("ru".equals(b.getLocale()),"ru".equals(a.getLocale()));
                if(ruFirst!=0)return ruFirst;
            }
            return titles.get(x).compareToIgnoreCase(titles.get(y));
        });
        group("Языки клавиатуры  ·  Выбрано "+enabled.size());
        for(InputMethodSubtype sub:all){
            String id=QrLanguages.id(sub);
            String layout=SubtypeLocaleUtils.getKeyboardLayoutSetName(sub);
            row(titles.get(id),"ru".equals(sub.getLocale())&&"east_slavic".equals(layout)?"ЙЦУКЕН":layout.replace('_',' ').toUpperCase(Locale.ROOT),"",enabled.contains(id),true,()->{
                if(!QrLanguages.toggle(this,sub)){toast("Оставьте хотя бы один язык");return;}
                refresh();
                for(int j=0;j<rows.size();j++)if(id.equals(rows.get(j).getTag())){focus=j;enter();break;}
            });
            rows.get(rows.size()-1).setTag(id);
        }
    }
    private boolean granted(String key){return checkSelfPermission(key)==PackageManager.PERMISSION_GRANTED;}
    private boolean selected(){
        String name=Settings.Secure.getString(getContentResolver(),Settings.Secure.DEFAULT_INPUT_METHOD);
        return name!=null&&new ComponentName(this,LatinIME.class).equals(ComponentName.unflattenFromString(name));
    }
    private boolean enabled(){
        for(InputMethodInfo i:imm.getEnabledInputMethodList())if(getPackageName().equals(i.getPackageName()))return true;
        return false;
    }
    private boolean open(Intent i){
        try{startActivity(i);return true;}
        catch(ActivityNotFoundException|SecurityException ex){toast("Этот экран недоступен на устройстве");return false;}
    }
    private void systemKeyboard(){
        if(!open(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)))open(new Intent(Settings.ACTION_SETTINGS));
    }
    private void appDetails(){open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
    private void ask(String permission,int request){
        if(get("qr20.asked"+request,false)&&!shouldShowRequestPermissionRationale(permission)){
            new AlertDialog.Builder(this).setMessage("Откройте разрешения QRboard TV в настройках приложения.")
                .setPositiveButton("Открыть",(d,w)->appDetails()).setNegativeButton("Отмена",null).show();return;
        }
        p.edit().putBoolean("qr20.asked"+request,true).apply();
        requestPermissions(new String[]{permission},request);
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==32)p.edit().putBoolean(CONTACTS,granted(CONTACT)).apply();
        if(results.length==0||results[0]!=PackageManager.PERMISSION_GRANTED)toast("Можно продолжить без разрешения");
        refresh();
    }
    private void setup(){
        boolean enabled=enabled(),selected=selected(),mic=granted(MIC);
        group("Настройка QRboard TV");
        row("1. Включить QRboard TV","В списке клавиатур включите QRboard и подтвердите выбор.",enabled?"✓ Включена":"Открыть",null,true,this::systemKeyboard);
        row("2. Выбрать по умолчанию","Если окно не появилось, вернитесь к шагу 1 и выберите текущую клавиатуру.",selected?"✓ Выбрана":"Выбрать",null,enabled,()->{
            try{imm.showInputMethodPicker();}catch(RuntimeException ex){systemKeyboard();}
        });
        row("3. Доступ к микрофону","Для диктовки и голосового поиска. Можно пропустить.",mic?"✓ Разрешён":"Разрешить",null,true,()->{
            if(mic)appDetails();else ask(MIC,31);
        });
        row("Завершить настройку",get(ICON,false)?"Открыть настройки клавиатуры":"Значок скроется. Меню доступно через параметры клавиатуры Android.","›",null,true,()->{
            if(!enabled()||!selected()){toast("Сначала включите и выберите QRboard TV");refresh();return;}
            p.edit().putBoolean(DONE,true).apply();SystemBroadcastReceiver.toggleAppIcon(this);
            tab=0;focus=0;refresh();
        });
        group("Дополнительно");
        action("Разрешения приложения","Микрофон и контакты",this::appDetails);
        action("Голосовой ввод Android","Выберите QRboard, если прошивка позволяет выбрать службу распознавания.",()->open(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS)));
        action("Обновить статус","Повторно проверить клавиатуру и разрешения",this::refresh);
    }
}
