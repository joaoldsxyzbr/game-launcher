package br.com.limalabs.jogoteca;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int BG = 0xff111512, SURFACE = 0xff1b211c, BORDER = 0xff333d34,
            TEXT = 0xfff1f5ee, MUTED = 0xffb2c0b1, LIME = 0xffd3ff86, INK = 0xff152017;
    private static final int ALL = 0, FAVORITES = 1, RECENT = 2;
    private final ExecutorService scanner = Executors.newSingleThreadExecutor();
    private final ArrayList<LibraryModel.Entry> catalog = new ArrayList<>();
    private final HashMap<String, ResolveInfo> components = new HashMap<>();
    private SharedPreferences preferences;
    private final TextView[] tabs = new TextView[3];
    private TextView subtitle, empty;
    private ListView list;
    private EditText search;
    private final ArrayList<LibraryModel.Entry> visible = new ArrayList<>();
    private GameAdapter adapter;
    private int selected, scanVersion;
    private boolean scanned;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        preferences = getSharedPreferences("library", MODE_PRIVATE);
        setContentView(build());
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
        scan();
    }

    @Override protected void onDestroy() {
        scanner.shutdownNow();
        super.onDestroy();
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView label(String value, int size, int color, boolean strong) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (strong) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable shape(int fill, int radius, boolean border) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radius));
        if (border) drawable.setStroke(dp(1), BORDER);
        return drawable;
    }

    private void action(View view, int fill, int radius, boolean outlined, Runnable onClick) {
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44738775),
                shape(fill, radius, outlined), shape(Color.WHITE, radius, false)));
        view.setFocusable(true);
        view.setClickable(true);
        view.setOnClickListener(v -> onClick.run());
    }

    private EditText searchField(String hint) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setHint(hint);
        e.setTextSize(15);
        e.setMinHeight(dp(52));
        e.setPadding(dp(16), 0, dp(16), 0);
        e.setBackground(shape(SURFACE, 15, true));
        return e;
    }

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(20), dp(18), dp(20), dp(12));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(dp(20) + bars.left, dp(18) + bars.top, dp(20) + bars.right, dp(12) + bars.bottom);
            }
            return insets;
        });
        if (Build.VERSION.SDK_INT >= 30) getWindow().setDecorFitsSystemWindows(false);

        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout title = new LinearLayout(this);
        title.setOrientation(LinearLayout.VERTICAL);
        TextView name = label("Jogoteca", 32, TEXT, true);
        name.setAccessibilityHeading(true);
        title.addView(name);
        subtitle = label("Sua biblioteca local", 14, MUTED, false);
        title.addView(subtitle);
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView add = label("+", 25, INK, true);
        add.setGravity(Gravity.CENTER);
        add.setContentDescription("Adicionar jogo");
        action(add, LIME, 15, false, this::openPicker);
        heading.addView(add, new LinearLayout.LayoutParams(dp(50), dp(50)));
        root.addView(heading);

        search = searchField("Buscar na biblioteca");
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, -2);
        searchParams.setMargins(0, dp(22), 0, dp(12));
        root.addView(search, searchParams);
        watch(search, this::refresh);

        LinearLayout filters = new LinearLayout(this);
        String[] labels = {"Todos", "Favoritos", "Recentes"};
        for (int i = 0; i < tabs.length; i++) {
            final int filter = i;
            TextView chip = label(labels[i], 14, TEXT, true);
            chip.setGravity(Gravity.CENTER);
            chip.setMinHeight(dp(46));
            action(chip, SURFACE, 14, true, () -> { selected = filter; refresh(); });
            tabs[i] = chip;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i != 0) lp.setMarginStart(dp(7));
            filters.addView(chip, lp);
        }
        root.addView(filters);
        FrameLayout content = new FrameLayout(this);
        LinearLayout.LayoutParams contentParams = new LinearLayout.LayoutParams(-1, 0, 1);
        contentParams.topMargin = dp(12);
        root.addView(content, contentParams);
        list = new ListView(this);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(false);
        adapter = new GameAdapter();
        list.setAdapter(adapter);
        empty = label("Procurando jogos…", 16, MUTED, false);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(24), 0, dp(24), 0);
        content.addView(list, new FrameLayout.LayoutParams(-1, -1));
        content.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        root.setFocusableInTouchMode(true);
        root.requestFocus();
        return root;
    }

    private void watch(EditText field, Runnable update) {
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { update.run(); }
            public void afterTextChanged(Editable edit) {}
        });
    }

    private Set<String> set(String key) {
        return new HashSet<>(preferences.getStringSet(key, Collections.emptySet()));
    }

    private LibraryModel model() {
        Map<String, Long> recent = new HashMap<>();
        for (LibraryModel.Entry entry : catalog) {
            long time = preferences.getLong("played:" + entry.id(), 0);
            if (time != 0) recent.put(entry.id(), time);
        }
        return new LibraryModel(catalog, set("manual"), set("hidden"), set("favorites"), recent);
    }

    private void scan() {
        int generation = ++scanVersion;
        scanner.execute(() -> {
            PackageManager pm = getPackageManager();
            Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<LibraryModel.Entry> found = new ArrayList<>();
            Map<String, ResolveInfo> targets = new HashMap<>();
            for (ResolveInfo ri : pm.queryIntentActivities(launcher, 0)) {
                if (ri.activityInfo == null || !ri.activityInfo.exported) continue;
                String id = ri.activityInfo.packageName;
                if (id.equals(getPackageName()) || targets.containsKey(id)) continue;
                ApplicationInfo info = ri.activityInfo.applicationInfo;
                boolean game = info != null && (info.category == ApplicationInfo.CATEGORY_GAME
                        || (info.flags & ApplicationInfo.FLAG_IS_GAME) != 0);
                CharSequence appName = ri.loadLabel(pm);
                found.add(new LibraryModel.Entry(id, appName == null ? id : appName.toString(), game));
                targets.put(id, ri);
            }
            runOnUiThread(() -> {
                if (isDestroyed() || generation != scanVersion) return;
                catalog.clear();
                catalog.addAll(found);
                components.clear();
                components.putAll(targets);
                scanned = true;
                refresh();
            });
        });
    }

    private void refresh() {
        if (adapter == null || search == null) return;
        LibraryModel.Filter filter = selected == FAVORITES ? LibraryModel.Filter.FAVORITES
                : selected == RECENT ? LibraryModel.Filter.RECENT : LibraryModel.Filter.ALL;
        LibraryModel model = model();
        int count = model.list(LibraryModel.Filter.ALL, "").size();
        subtitle.setText(scanned ? (count == 1 ? "1 jogo na biblioteca" : count + " jogos na biblioteca") : "Sua biblioteca local");
        visible.clear();
        visible.addAll(model.list(filter, search.getText().toString()));
        for (int i = 0; i < tabs.length; i++) {
            final int ix = i;
            TextView chip = tabs[i];
            chip.setSelected(i == selected);
            chip.setTextColor(i == selected ? INK : TEXT);
            action(chip, i == selected ? LIME : SURFACE, 14, i != selected, () -> {
                selected = ix;
                refresh();
            });
        }
        adapter.notifyDataSetChanged();
        list.setVisibility(visible.isEmpty() ? View.GONE : View.VISIBLE);
        empty.setVisibility(visible.isEmpty() ? View.VISIBLE : View.GONE);
        empty.setText(!scanned ? "Procurando jogos…" : search.length() > 0
                ? "Nenhum jogo corresponde à busca." : selected == FAVORITES
                ? "Toque na estrela de um jogo para favoritar." : selected == RECENT
                ? "Os jogos abertos pela Jogoteca aparecem aqui."
                : "Nenhum jogo encontrado. Toque em + para adicionar um jogo instalado.");
    }

    private void openPicker() {
        List<LibraryModel.Entry> options = model().addable();
        if (options.isEmpty()) {
            Toast.makeText(this, scanned ? "Nenhum app disponível para adicionar." : "Ainda procurando apps.", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(10), dp(20), 0);
        EditText query = searchField("Buscar app instalado");
        content.addView(query);
        ListView candidates = new ListView(this);
        ArrayAdapter<String> choices = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1);
        List<LibraryModel.Entry> shown = new ArrayList<>();
        Runnable populate = () -> {
            String value = LibraryModel.normalize(query.getText().toString());
            choices.setNotifyOnChange(false);
            choices.clear();
            shown.clear();
            for (LibraryModel.Entry row : options) {
                if (!LibraryModel.normalize(row.label()).contains(value)) continue;
                shown.add(row);
                choices.add(row.label());
            }
            choices.notifyDataSetChanged();
        };
        watch(query, populate);
        populate.run();
        candidates.setAdapter(choices);
        content.addView(candidates, new LinearLayout.LayoutParams(-1, dp(270)));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Adicionar jogo")
                .setView(content).setNegativeButton("Cancelar", null).create();
        candidates.setOnItemClickListener((parent, view, position, id) -> {
            String key = shown.get(position).id();
            Set<String> included = set("manual"), hidden = set("hidden");
            included.add(key);
            hidden.remove(key);
            preferences.edit().putStringSet("manual", included).putStringSet("hidden", hidden).apply();
            search.setText("");
            selected = ALL;
            refresh();
            dialog.dismiss();
        });
        dialog.show();
    }

    private void launch(LibraryModel.Entry row) {
        ResolveInfo target = components.get(row.id());
        if (target == null) return;
        Intent open = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(new ComponentName(row.id(), target.activityInfo.name));
        try {
            startActivity(open);
            preferences.edit().putLong("played:" + row.id(), System.currentTimeMillis()).apply();
        } catch (ActivityNotFoundException | SecurityException ex) {
            Toast.makeText(this, "Não consegui abrir " + row.label() + ".", Toast.LENGTH_SHORT).show();
            scan();
        }
    }

    private void favorite(String id) {
        Set<String> favorites = set("favorites");
        if (!favorites.add(id)) favorites.remove(id);
        preferences.edit().putStringSet("favorites", favorites).apply();
        refresh();
    }

    private void hide(LibraryModel.Entry row) {
        new AlertDialog.Builder(this).setTitle("Remover da Jogoteca?")
                .setMessage(row.label() + " continua instalado. Você pode adicionar de novo pelo botão +.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Remover", (dialog, which) -> {
                    Set<String> hidden = set("hidden");
                    hidden.add(row.id());
                    preferences.edit().putStringSet("hidden", hidden).apply();
                    refresh();
                }).show();
    }

    private final class GameAdapter extends BaseAdapter {
        @Override public int getCount() { return visible.size(); }
        @Override public LibraryModel.Entry getItem(int i) { return visible.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int i, View old, ViewGroup group) {
            GameRow item = old == null ? new GameRow() : (GameRow) old;
            item.bind(getItem(i));
            return item;
        }
    }

    private final class GameRow extends LinearLayout {
        private final LinearLayout open;
        private final TextView star, title, category;
        private final ImageView icon;

        GameRow() {
            super(MainActivity.this);
            setOrientation(VERTICAL);
            setPadding(0, 0, 0, dp(8));
            LinearLayout body = new LinearLayout(MainActivity.this);
            body.setGravity(Gravity.CENTER_VERTICAL);
            body.setBackground(shape(SURFACE, 16, true));
            body.setPadding(dp(5), dp(4), dp(7), dp(4));
            addView(body, new LayoutParams(-1, -2));

            open = new LinearLayout(MainActivity.this);
            open.setGravity(Gravity.CENTER_VERTICAL);
            open.setPadding(dp(8), dp(5), dp(8), dp(5));
            body.addView(open, new LayoutParams(0, -2, 1));
            icon = new ImageView(MainActivity.this);
            open.addView(icon, new LayoutParams(dp(48), dp(48)));
            LinearLayout text = new LinearLayout(MainActivity.this);
            text.setOrientation(VERTICAL);
            text.setPadding(dp(12), 0, 0, 0);
            open.addView(text, new LayoutParams(0, -2, 1));
            title = label("", 16, TEXT, true);
            category = label("", 12, MUTED, false);
            text.addView(title);
            text.addView(category);
            star = label("", 25, LIME, true);
            star.setGravity(Gravity.CENTER);
            body.addView(star, new LayoutParams(dp(48), dp(48)));
        }

        void bind(LibraryModel.Entry row) {
            ResolveInfo target = components.get(row.id());
            icon.setImageDrawable(target == null ? null : target.loadIcon(getPackageManager()));
            title.setText(row.label());
            category.setText(row.game() ? "Jogo instalado" : "Adicionado manualmente");
            open.setContentDescription("Abrir " + row.label() + ". Toque prolongado para remover da biblioteca.");
            action(open, SURFACE, 12, false, () -> launch(row));
            open.setOnLongClickListener(view -> { hide(row); return true; });
            boolean isFavorite = set("favorites").contains(row.id());
            star.setText(isFavorite ? "★" : "☆");
            star.setContentDescription((isFavorite ? "Remover dos favoritos: " : "Favoritar: ") + row.label());
            action(star, SURFACE, 12, false, () -> favorite(row.id()));
        }
    }
}
