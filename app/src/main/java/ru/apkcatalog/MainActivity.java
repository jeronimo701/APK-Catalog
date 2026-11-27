package ru.apkcatalog;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.graphics.Color;
import android.os.*;
import android.provider.DocumentsContract;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<JSONObject> apps = new ArrayList<>();
    private final Set<String> selected = new HashSet<>();
    private LinearLayout categoryChips;
    private ListView list;
    private final List<JSONObject> visibleApps = new ArrayList<>();
    private final AppAdapter adapter = new AppAdapter();
    private TextView sortLabel, selectionSummary, catalogStatus, empty;
    private ImageButton refresh, cancel;
    private Button download;
    private String fullFolderLabel = "";
    private final String[] sortLabels = {"По названию: А → Я", "По названию: Я → А", "Сначала большие", "Сначала маленькие"};
    private TextView status, folder, count;
    private EditText search;
    private final List<String> categoryKeys = new ArrayList<>();
    private String activeCategory = "";
    private int sortOrder;
    private boolean loading;
    private int generation;
    private final BroadcastReceiver updates = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { updateProgress(); }
    };
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
    private TextView text(String s, int size) { return Ui.text(this, s, size, Ui.TEXT, false); }
    private LinearLayout vertical() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    private void pad(View v, int x, int y) { v.setPadding(dp(x), dp(y), dp(x), dp(y)); }
    private LinearLayout.LayoutParams params(int w, int h) { return new LinearLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h)); }
    private TextView action(String label, View.OnClickListener click) {
        TextView t = Ui.text(this, label, 13, Ui.ACCENT, true); t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48)); pad(t, 12, 4); t.setBackground(Ui.touch(this, Color.TRANSPARENT, 12, 0)); t.setOnClickListener(click); return t;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if (state != null) { ArrayList<String> saved = state.getStringArrayList("selected"); if (saved != null) selected.addAll(saved); }
        sortOrder = Math.max(0, Math.min(3, Catalog.prefs(this).getInt("sort_order", 0)));
        LinearLayout root = vertical(); root.setBackgroundColor(Ui.BG);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom()); return insets;
        });
        setContentView(root);

        LinearLayout header = new LinearLayout(this); header.setGravity(Gravity.CENTER_VERTICAL); pad(header,16,6); root.addView(header);
        ImageView mark = new ImageView(this); mark.setImageDrawable(new Ui.Symbol("apps",Ui.ACCENT)); pad(mark,10,10);
        mark.setBackground(Ui.shape(this, 0xFF1C3538, 16, 0)); header.addView(mark,params(44,44));
        LinearLayout heading = vertical(); LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0,-2,1); hp.setMargins(dp(12),0,0,0); header.addView(heading,hp);
        heading.addView(Ui.text(this,"APK Каталог",23,Ui.TEXT,true));
        heading.addView(Ui.text(this,"Приложения под рукой",12,Ui.MUTED,false));
        refresh = Ui.icon(this,"refresh","Обновить каталог",v -> load()); header.addView(refresh);
        header.addView(Ui.icon(this,"settings","Настройки каталога",v -> settings()));

        LinearLayout searchBox = new LinearLayout(this); searchBox.setGravity(Gravity.CENTER_VERTICAL);
        searchBox.setBackground(Ui.shape(this,Ui.SURFACE,16,Ui.LINE));
        LinearLayout.LayoutParams sbp=params(-1,52); sbp.setMargins(dp(16),dp(10),dp(16),dp(4)); root.addView(searchBox,sbp);
        ImageView glass=new ImageView(this); glass.setImageDrawable(new Ui.Symbol("search",Ui.MUTED)); pad(glass,14,14); searchBox.addView(glass,params(48,48));
        search = new EditText(this); search.setId(R.id.catalog_search); search.setSingleLine(); search.setTextSize(15); search.setTextColor(Ui.TEXT); search.setHintTextColor(Ui.MUTED);
        search.setHint("Найти приложение"); search.setBackgroundColor(Color.TRANSPARENT); search.setPadding(0,0,0,0);
        search.setInputType(android.text.InputType.TYPE_CLASS_TEXT); search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        search.setSelectAllOnFocus(false); searchBox.addView(search,new LinearLayout.LayoutParams(0,-1,1));
        ImageButton clear=Ui.icon(this,"close","Очистить поиск",v -> search.setText("")); clear.setVisibility(View.INVISIBLE); searchBox.addView(clear);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int a,int c,int f) {}
            public void onTextChanged(CharSequence s,int a,int b,int c) { clear.setVisibility(s.length()==0?View.INVISIBLE:View.VISIBLE); render(); if(list!=null) list.setSelection(0); }
            public void afterTextChanged(Editable e) {}
        });
        search.setOnEditorActionListener((v,id,event) -> { ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(),0); search.clearFocus(); return true; });

        HorizontalScrollView categories=new HorizontalScrollView(this); categories.setHorizontalScrollBarEnabled(false); categories.setClipToPadding(false); pad(categories,16,8);
        categoryChips=new LinearLayout(this); categories.addView(categoryChips); root.addView(categories,params(-1,64));
        LinearLayout listHeader=new LinearLayout(this); listHeader.setGravity(Gravity.CENTER_VERTICAL); pad(listHeader,16,0); root.addView(listHeader);
        count=Ui.text(this,"Каталог",13,Ui.MUTED,true); listHeader.addView(count,new LinearLayout.LayoutParams(0,-2,1));
        sortLabel=action("А → Я",v -> showSorting());
        Ui.Symbol sortIcon=new Ui.Symbol("sort",Ui.ACCENT); sortIcon.setBounds(0,0,dp(18),dp(18));
        sortLabel.setCompoundDrawablesRelative(sortIcon,null,null,null); sortLabel.setCompoundDrawablePadding(dp(6));
        listHeader.addView(sortLabel);
        ImageButton select=Ui.icon(this,"more","Выбор приложений",this::showSelectionMenu); listHeader.addView(select);
        catalogStatus=Ui.text(this,"",12,Ui.MUTED,false); catalogStatus.setMaxLines(1); catalogStatus.setEllipsize(TextUtils.TruncateAt.END); pad(catalogStatus,18,0);
        root.addView(catalogStatus); catalogStatus.setOnClickListener(v -> details("Каталог",catalogStatus.getText().toString()));

        list=new ListView(this); list.setId(R.id.catalog_list); list.setDivider(null); list.setCacheColorHint(Color.TRANSPARENT);
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)); list.setClipToPadding(false); list.setPadding(dp(16),dp(12),dp(16),dp(12));
        list.setAdapter(adapter); list.setItemsCanFocus(true); root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        empty=Ui.text(this,"Ничего не найдено",17,Ui.MUTED,false); empty.setGravity(Gravity.CENTER);
        // ListView's empty view needs the same weighted slot without reserving extra space.
        android.widget.FrameLayout listFrame=new android.widget.FrameLayout(this);
        root.removeView(list); listFrame.addView(list,new android.widget.FrameLayout.LayoutParams(-1,-1)); listFrame.addView(empty,new android.widget.FrameLayout.LayoutParams(-1,-1));
        root.addView(listFrame,new LinearLayout.LayoutParams(-1,0,1)); list.setEmptyView(empty);

        LinearLayout bottom=vertical(); bottom.setBackground(Ui.shape(this,Ui.SURFACE,24,0)); pad(bottom,16,10); root.addView(bottom);
        LinearLayout destination=new LinearLayout(this); destination.setGravity(Gravity.CENTER_VERTICAL); bottom.addView(destination);
        destination.addView(Ui.icon(this,"folder","Открыть папку сохранения",v -> openFolder()));
        LinearLayout location=vertical(); location.setGravity(Gravity.CENTER_VERTICAL); destination.addView(location,new LinearLayout.LayoutParams(0,dp(48),1));
        location.addView(Ui.text(this,"СОХРАНЯТЬ В",10,Ui.MUTED,true));
        folder=Ui.text(this,"Выберите папку",14,Ui.TEXT,true); folder.setSingleLine(); folder.setEllipsize(TextUtils.TruncateAt.MIDDLE); location.addView(folder);
        location.setBackground(Ui.touch(this,Color.TRANSPARENT,10,0)); location.setOnClickListener(v -> folderActions());
        destination.addView(action("Изменить",v -> pickFolder()));
        LinearLayout summary=new LinearLayout(this); summary.setGravity(Gravity.CENTER_VERTICAL); bottom.addView(summary);
        selectionSummary=Ui.text(this,"Выберите приложения из списка",12,Ui.MUTED,false); selectionSummary.setSingleLine(); selectionSummary.setEllipsize(TextUtils.TruncateAt.END); selectionSummary.setGravity(Gravity.CENTER_VERTICAL); summary.addView(selectionSummary,new LinearLayout.LayoutParams(0,dp(48),1));
        selectionSummary.setBackground(Ui.touch(this,Color.TRANSPARENT,10,0)); selectionSummary.setOnClickListener(v -> reviewSelection());
        TextView reset=action("Сбросить",v -> { selected.clear(); render(); }); summary.addView(reset,params(-2,36));
        LinearLayout downloadBar=new LinearLayout(this); downloadBar.setGravity(Gravity.CENTER_VERTICAL); bottom.addView(downloadBar);
        download=new Button(this); download.setAllCaps(false); download.setTextSize(16); download.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        download.setTextColor(new android.content.res.ColorStateList(new int[][]{new int[]{android.R.attr.state_enabled},new int[]{}},new int[]{Ui.INK,Ui.MUTED}));
        android.graphics.drawable.StateListDrawable backgrounds=new android.graphics.drawable.StateListDrawable();
        backgrounds.addState(new int[]{android.R.attr.state_enabled},Ui.touch(this,Ui.ACCENT,16,0)); backgrounds.addState(new int[]{},Ui.shape(this,Ui.RAISED,16,0));
        download.setBackground(backgrounds); download.setElevation(0); download.setOnClickListener(v -> startDownloads()); downloadBar.addView(download,new LinearLayout.LayoutParams(0,dp(54),1));
        cancel=Ui.icon(this,"stop","Остановить скачивание",v -> stopService(new Intent(this,DownloadService.class)));
        LinearLayout.LayoutParams cp=params(48,48); cp.setMarginStart(dp(8)); downloadBar.addView(cancel,cp); cancel.setVisibility(View.GONE);
        status=Ui.text(this,"",12,Ui.MUTED,false); status.setMaxLines(2); status.setEllipsize(TextUtils.TruncateAt.END); status.setPadding(0,dp(8),0,0);
        status.setVisibility(View.GONE); bottom.addView(status); status.setOnClickListener(v -> details("Состояние загрузки",status.getText().toString()));
        // Give search results the screen when the keyboard is open.
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            android.graphics.Rect visible=new android.graphics.Rect(); root.getWindowVisibleDisplayFrame(visible);
            boolean keyboard=root.getRootView().getHeight()-visible.bottom>dp(160);
            int visibility=keyboard?View.GONE:View.VISIBLE;
            if(bottom.getVisibility()!=visibility) bottom.setVisibility(visibility);
        });
        root.setFocusableInTouchMode(true); root.requestFocus();
        showFolder(); updateSections(); render(); load();
    }
    private void details(String title,String message) { new AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("Понятно",null).show(); }
    private void showSorting() {
        new AlertDialog.Builder(this).setTitle("Сортировка").setSingleChoiceItems(sortLabels,sortOrder,(dialog,which) -> {
            sortOrder=which; Catalog.prefs(this).edit().putInt("sort_order",which).apply(); render(); list.setSelection(0); dialog.dismiss();
        }).setNegativeButton("Закрыть",null).show();
    }
    private void showSelectionMenu(View anchor) {
        PopupMenu menu=new PopupMenu(this,anchor);
        menu.getMenu().add("Посмотреть выбранные").setOnMenuItemClickListener(item -> { reviewSelection(); return true; });
        menu.getMenu().add("Выбрать все в этом списке").setOnMenuItemClickListener(item -> { for(JSONObject a:visibleApps) selected.add(a.optString("url")); render(); return true; });
        menu.getMenu().add("Снять выбор в этом списке").setOnMenuItemClickListener(item -> { for(JSONObject a:visibleApps) selected.remove(a.optString("url")); render(); return true; });
        menu.getMenu().add("Снять весь выбор").setOnMenuItemClickListener(item -> { selected.clear(); render(); return true; }); menu.show();
    }
    private void reviewSelection() {
        List<JSONObject> chosen=new ArrayList<>(); for(JSONObject a:sortedApps()) if(selected.contains(a.optString("url"))) chosen.add(a);
        if(chosen.isEmpty()) { Toast.makeText(this,"Сначала отметьте приложения в списке",Toast.LENGTH_SHORT).show(); return; }
        String[] names=new String[chosen.size()]; boolean[] checked=new boolean[chosen.size()];
        for(int i=0;i<chosen.size();i++) {
            JSONObject a=chosen.get(i); names[i]=a.optString("name")+"  ·  "+sizeLabel(a.optLong("fileSize",0)); checked[i]=true;
        }
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Выбранные приложения")
            .setMultiChoiceItems(names,checked,(d,which,value) -> { String url=chosen.get(which).optString("url"); if(value) selected.add(url); else selected.remove(url); updateCount(); })
            .setPositiveButton("Готово",null).setNeutralButton("Очистить всё",(d,w) -> selected.clear()).create();
        dialog.setOnDismissListener(d -> render()); dialog.show();
    }
    private void folderActions() {
        if(Catalog.prefs(this).getString("folder","").isEmpty()) { pickFolder(); return; }
        new AlertDialog.Builder(this).setTitle("Папка сохранения").setMessage(fullFolderLabel)
            .setPositiveButton("Открыть",(d,w) -> openFolder()).setNeutralButton("Изменить",(d,w) -> pickFolder()).setNegativeButton("Закрыть",null).show();
    }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putStringArrayList("selected", new ArrayList<>(selected)); }
    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag") // Legacy overload is used only below API 33, where export flags are unavailable.
    @Override protected void onStart() {
        super.onStart(); IntentFilter f = new IntentFilter(DownloadService.ACTION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(updates, f, Context.RECEIVER_NOT_EXPORTED); else registerReceiver(updates, f);
        updateProgress();
    }
    @Override protected void onStop() { unregisterReceiver(updates); super.onStop(); }
    @Override protected void onDestroy() { worker.shutdownNow(); super.onDestroy(); }
    private void showStatus(CharSequence message) { status.setText(message); status.setVisibility(View.VISIBLE); }
    private void updateProgress() {
        String msg=Catalog.prefs(this).getString("progress","");
        if(status!=null && !msg.isEmpty()) showStatus(msg);
        if(status!=null) status.setVisibility(msg.isEmpty()?View.GONE:View.VISIBLE);
        if(download!=null) updateCount();
    }
    private static String category(JSONObject app) {
        String value = app.optString("category", "").trim(); return value.isEmpty() ? "other" : value;
    }
    private static String categoryLabel(String key) {
        switch (key) {
            case "": return "Все разделы";
            case "tv": return "Телевидение";
            case "cinema": return "Кино и сериалы";
            case "video": return "Видео и плееры";
            case "torrents": return "Торренты";
            case "tools": return "Инструменты";
            case "internet": return "Интернет";
            case "kvn": return "VPN и сеть";
            case "other": return "Другое";
            default: return key;
        }
    }
    private void updateSections() {
        String saved=Catalog.prefs(this).getString("category","");
        Set<String> available=new HashSet<>(); for(JSONObject a:apps) available.add(category(a));
        categoryKeys.clear(); categoryKeys.addAll(available);
        java.text.Collator collator=java.text.Collator.getInstance(new Locale("ru"));
        categoryKeys.sort((a,b) -> collator.compare(categoryLabel(a),categoryLabel(b))); categoryKeys.add(0,"");
        if(apps.isEmpty()&&!saved.isEmpty()) categoryKeys.add(saved);
        activeCategory=categoryKeys.contains(saved)?saved:""; renderChips();
    }
    private void renderChips() {
        categoryChips.removeAllViews();
        for(String key:categoryKeys) {
            boolean chosen=key.equals(activeCategory);
            TextView chip=Ui.text(this,categoryLabel(key),13,chosen?Ui.INK:Ui.MUTED,chosen);
            chip.setGravity(Gravity.CENTER); pad(chip,16,0); chip.setMinWidth(dp(64));
            chip.setBackground(Ui.touch(this,chosen?Ui.ACCENT:Ui.SURFACE,20,chosen?0:Ui.LINE));
            LinearLayout.LayoutParams lp=params(-2,40); lp.setMarginEnd(dp(8)); categoryChips.addView(chip,lp);
            chip.setSelected(chosen); chip.setContentDescription(categoryLabel(key)+(chosen?", выбран":""));
            chip.setOnClickListener(v -> { activeCategory=key; Catalog.prefs(this).edit().putString("category",key).apply(); renderChips(); render(); list.setSelection(0); });
            if(chosen) chip.post(() -> { if(categoryChips.getParent() instanceof HorizontalScrollView) ((HorizontalScrollView)categoryChips.getParent()).smoothScrollTo(Math.max(0,chip.getLeft()-dp(16)),0); });
        }
    }
    private List<JSONObject> sortedApps() {
        List<JSONObject> ordered = new ArrayList<>(apps);
        java.text.Collator collator = java.text.Collator.getInstance(new Locale("ru"));
        collator.setStrength(java.text.Collator.PRIMARY);
        ordered.sort((a, b) -> {
            int names = collator.compare(a.optString("name"), b.optString("name"));
            if (sortOrder < 2) return sortOrder == 1 ? -names : names;
            long left = a.optLong("fileSize", 0), right = b.optLong("fileSize", 0);
            if (left <= 0 || right <= 0) {
                if (left <= 0 && right > 0) return 1;
                if (right <= 0 && left > 0) return -1;
                return names;
            }
            int sizes = Long.compare(left, right); if (sortOrder == 2) sizes = -sizes;
            return sizes == 0 ? names : sizes;
        }); return ordered;
    }
    private boolean matches(JSONObject a) {
        return (activeCategory.isEmpty() || activeCategory.equals(category(a)))
            && a.optString("name").toLowerCase(Locale.ROOT).contains(search.getText().toString().trim().toLowerCase(Locale.ROOT));
    }
    private void render() {
        if(list==null) return;
        visibleApps.clear(); for(JSONObject a:sortedApps()) if(matches(a)) visibleApps.add(a);
        empty.setText(loading?"Загружаем каталог…":"Ничего не найдено\nПопробуйте другой раздел или запрос");
        adapter.notifyDataSetChanged(); updateCount();
    }
    private void updateCount() {
        if(count==null||download==null) return;
        count.setText(visibleApps.size()+" из "+apps.size());
        sortLabel.setText(sortOrder==0?"А → Я":sortOrder==1?"Я → А":sortOrder==2?"Большие":"Маленькие");
        long bytes=0; for(JSONObject a:apps) if(selected.contains(a.optString("url"))) bytes+=a.optLong("fileSize",0);
        selectionSummary.setText(selected.isEmpty()?"Выберите приложения из списка":"Выбрано: "+selected.size()+"  ·  "+sizeLabel(bytes)+"  ›");
        selectionSummary.setContentDescription(selected.isEmpty()?"Выберите приложения из списка":"Посмотреть выбранные приложения: "+selected.size()+", "+sizeLabel(bytes));
        download.setText(DownloadService.running?"Идёт скачивание…":selected.isEmpty()?"Выберите приложения":"Скачать APK · "+selected.size());
        download.setEnabled(!selected.isEmpty()&&!DownloadService.running);
        cancel.setVisibility(DownloadService.running?View.VISIBLE:View.GONE);
    }
    private String sizeLabel(long bytes) { return bytes>=1073741824L?String.format(new Locale("ru"),"%.2f ГБ",bytes/1073741824.0):String.format(new Locale("ru"),"%.1f МБ",bytes/1048576.0); }
    private int categoryColor(String key) {
        switch(key) { case "tv": return 0xFF80B9FF; case "cinema": return 0xFFBBA3F8; case "video": return 0xFF87D9C4;
            case "tools": return 0xFFE7BF80; case "kvn": return 0xFF92D4EF; case "torrents": return 0xFFF0A3B7; default: return Ui.ACCENT; }
    }
    private final class AppAdapter extends BaseAdapter {
        public int getCount() { return visibleApps.size(); }
        public JSONObject getItem(int i) { return visibleApps.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int position,View recycled,ViewGroup parent) {
            Card h;
            if(recycled==null) { h=new Card(); recycled=h.outer; recycled.setTag(h); } else h=(Card)recycled.getTag();
            JSONObject app=getItem(position); String url=app.optString("url"); boolean chosen=selected.contains(url);
            String name=app.optString("name","Приложение"); String key=category(app);
            h.name.setText(name); h.description.setText(app.optString("description"));
            h.check.setContentDescription("Выбрать "+name);
            h.description.setVisibility(app.optString("description").isEmpty()?View.GONE:View.VISIBLE);
            String version=app.optString("versionName");
            h.meta.setText((version.isEmpty()?"APK":"v"+version)+(app.optLong("fileSize",0)>0?"  ·  "+sizeLabel(app.optLong("fileSize")):""));
            h.section.setText(categoryLabel(key)); h.section.setTextColor(categoryColor(key));
            h.monogram.setText(name.isEmpty()?"A":name.substring(0,name.offsetByCodePoints(0,1)).toUpperCase(Locale.ROOT));
            h.monogram.setTextColor(categoryColor(key)); h.monogram.setBackground(Ui.shape(MainActivity.this,(categoryColor(key)&0x00ffffff)|0x22000000,14,0));
            h.check.setOnCheckedChangeListener(null); h.check.setChecked(chosen);
            h.body.setBackground(Ui.touch(MainActivity.this,chosen?0xFF1B3439:Ui.SURFACE,18,chosen?0xFF548D85:Ui.LINE));
            h.check.setOnCheckedChangeListener((button,value) -> { if(value) selected.add(url); else selected.remove(url);
                h.body.setBackground(Ui.touch(MainActivity.this,value?0xFF1B3439:Ui.SURFACE,18,value?0xFF548D85:Ui.LINE)); updateCount(); });
            h.body.setOnClickListener(v -> h.check.setChecked(!h.check.isChecked()));
            h.body.setContentDescription(name+", "+h.meta.getText()+", "+categoryLabel(key));
            return recycled;
        }
    }
    private final class Card {
        final LinearLayout outer=vertical(),body=new LinearLayout(MainActivity.this),copy=vertical();
        final TextView name=Ui.text(MainActivity.this,"",16,Ui.TEXT,true),description=Ui.text(MainActivity.this,"",12,Ui.MUTED,false),
            meta=Ui.text(MainActivity.this,"",11,Ui.MUTED,false),section=Ui.text(MainActivity.this,"",11,Ui.ACCENT,false),
            monogram=Ui.text(MainActivity.this,"",23,Ui.ACCENT,true);
        final CheckBox check=new CheckBox(MainActivity.this);
        Card() {
            outer.setPadding(0,0,0,dp(10)); outer.addView(body,params(-1,-2));
            body.setGravity(Gravity.CENTER_VERTICAL); pad(body,12,14); body.setMinimumHeight(dp(114));
            monogram.setGravity(Gravity.CENTER); body.addView(monogram,params(48,48));
            LinearLayout.LayoutParams textParams=new LinearLayout.LayoutParams(0,-2,1); textParams.setMarginStart(dp(12)); body.addView(copy,textParams);
            name.setMaxLines(2); name.setEllipsize(TextUtils.TruncateAt.END); copy.addView(name);
            description.setMaxLines(2); description.setEllipsize(TextUtils.TruncateAt.END); description.setPadding(0,dp(3),0,dp(5)); copy.addView(description);
            section.setSingleLine(); section.setEllipsize(TextUtils.TruncateAt.END); copy.addView(section);
            meta.setPadding(0,dp(3),0,0); meta.setSingleLine(); meta.setEllipsize(TextUtils.TruncateAt.END); copy.addView(meta);
            check.setButtonTintList(new android.content.res.ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{Ui.ACCENT,Ui.MUTED}));
            check.setContentDescription("Выбрать приложение"); check.setPadding(dp(8),0,0,0); body.addView(check,params(48,48));
        }
    }
    private void load() {
        final int request = ++generation; loading = true; refresh.setEnabled(false); catalogStatus.setText("Обновляем каталог…"); refresh.setAlpha(0.4f); render();
        String address = Catalog.prefs(this).getString("url", Catalog.DEFAULT_URL);
        worker.execute(() -> {
            String body = null, message;
            try { body = Catalog.fetch(address); Catalog.prefs(this).edit().putString("cache_url", address).putString("cache", body).apply(); message = "Каталог обновлён"; }
            catch (Exception e) {
                if (address.equals(Catalog.prefs(this).getString("cache_url", ""))) body = Catalog.prefs(this).getString("cache", null);
                if (body != null) message = "Сервер недоступен. Показан сохранённый каталог";
                else if (address.equals(Catalog.DEFAULT_URL)) {
                    try (InputStream in = getAssets().open("catalog.json")) { body = Catalog.read(in); } catch (Exception ignored) {}
                    message = "Сервер недоступен. Резервный список от 26.11.2026";
                } else message = "Не удалось загрузить каталог: " + e.getClass().getSimpleName();
            }
            List<JSONObject> parsed = new ArrayList<>();
            if (body != null) try { parsed = Catalog.parse(body); } catch (Exception e) { message = "Неверный формат JSON каталога"; }
            final List<JSONObject> result = parsed; final String label = message;
            runOnUiThread(() -> { if (isDestroyed() || request != generation) return; loading = false; refresh.setEnabled(true); apps.clear(); apps.addAll(result); Set<String> urls = new HashSet<>(); for (JSONObject a : apps) urls.add(a.optString("url")); selected.retainAll(urls); catalogStatus.setText(label); refresh.setAlpha(1f); updateSections(); render(); });
        });
    }
    private void settings() {
        EditText input = new EditText(this); input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setTextSize(14); input.setTextColor(Ui.TEXT); input.setHint("https://…"); input.setMaxLines(4);
        input.setText(Catalog.prefs(this).getString("url", Catalog.DEFAULT_URL)); input.setSelectAllOnFocus(true);
        LinearLayout panel=vertical(); pad(panel,24,8);
        TextView explanation=Ui.text(this,"Ссылка на список приложений. Папка и выбранные приложения сохраняются отдельно.",13,Ui.MUTED,false);
        explanation.setPadding(0,0,0,dp(12)); panel.addView(explanation); panel.addView(input);
        TextView version=Ui.text(this,"APK Каталог · версия 1.2",12,Ui.MUTED,false); version.setPadding(0,dp(16),0,0); panel.addView(version);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Источник приложений").setView(panel)
            .setPositiveButton("Сохранить", null).setNeutralButton("По умолчанию", (d,w) -> { Catalog.prefs(this).edit().putString("url", Catalog.DEFAULT_URL).apply(); load(); }).setNegativeButton("Отмена", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(-1).setOnClickListener(v -> {
            String url = input.getText().toString().trim(); if (!Catalog.webUrl(url)) { input.setError("Укажите HTTP или HTTPS адрес"); return; }
            Catalog.prefs(this).edit().putString("url", url).apply(); dialog.dismiss(); load();
        })); dialog.show();
    }
    private void pickFolder() { try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), 10); } catch (Exception e) { showStatus("На устройстве нет средства выбора папки"); } }
    private void openFolder() {
        String saved = Catalog.prefs(this).getString("folder", "");
        if (saved.isEmpty()) { pickFolder(); return; }
        try {
            Uri tree = Uri.parse(saved);
            Uri directory = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
            Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(directory, DocumentsContract.Document.MIME_TYPE_DIR)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(view);
        } catch (ActivityNotFoundException e) {
            // Some phones have no file manager accepting directory VIEW intents.
            // The system document browser can still show the chosen folder.
            try {
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/vnd.android.package-archive")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                        DocumentsContract.buildDocumentUriUsingTree(Uri.parse(saved), DocumentsContract.getTreeDocumentId(Uri.parse(saved)))), 12);
            } catch (Exception unavailable) { showStatus("Не удалось открыть папку. Откройте её через файловый менеджер: " + folder.getText()); }
        } catch (Exception e) { showStatus("Доступ к папке потерян. Выберите папку повторно."); }
    }
    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req, result, data);
        if (req == 10 && result == RESULT_OK && data != null && data.getData() != null) {
            try {
                Uri uri = data.getData();
                if ((data.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == 0) throw new SecurityException("Нет права записи");
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                String old = Catalog.prefs(this).getString("folder", "");
                Catalog.prefs(this).edit().putString("folder", uri.toString()).apply();
                if (!old.isEmpty() && !old.equals(uri.toString())) try { getContentResolver().releasePersistableUriPermission(Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); } catch (Exception ignored) {}
                showFolder();
            } catch (Exception e) { showStatus("Не удалось сохранить доступ к папке. Выберите другую папку."); }
        }
    }
    private void showFolder() {
        String saved = Catalog.prefs(this).getString("folder", "");
        String label = "Папка не выбрана";
        if (!saved.isEmpty()) try { label = "Папка: " + DocumentsContract.getTreeDocumentId(Uri.parse(saved)); } catch (Exception ignored) {}
        fullFolderLabel=label;
        String display="Выберите папку";
        if(!saved.isEmpty()) try { String id=DocumentsContract.getTreeDocumentId(Uri.parse(saved)); int slash=id.lastIndexOf('/'); display=slash>=0?id.substring(slash+1):id.replace("primary:","Память телефона"); } catch(Exception ignored) {}
        folder.setText(display); folder.setContentDescription(fullFolderLabel);

    }
    private void startDownloads() {
        if (DownloadService.running) return;
        String tree = Catalog.prefs(this).getString("folder", ""); if (tree.isEmpty()) { pickFolder(); return; }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 11);
        JSONArray queue = new JSONArray(); for (JSONObject a : sortedApps()) if (selected.contains(a.optString("url"))) queue.put(a);
        if (queue.length() == 0) return;
        try {
            File task = new File(getFilesDir(), "queue.json"); try (Writer out = new OutputStreamWriter(new FileOutputStream(task), java.nio.charset.StandardCharsets.UTF_8)) { out.write(queue.toString()); }
            startForegroundService(new Intent(this, DownloadService.class).putExtra("folder", tree)); download.setEnabled(false); showStatus("Начинаем скачивание…");
        } catch (Exception e) { showStatus("Не удалось начать скачивание: " + e.getMessage()); }
    }
}
