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
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int BG = 0xff0d0d16, SURFACE = 0xff191827, BORDER = 0xff38314f,
            TEXT = 0xfff6f3ff, MUTED = 0xffb8b1cd, ACCENT = 0xffd1baff, INK = 0xff1d1032;
    private static final int[] COVER_A = {0xff35316b, 0xff342354, 0xff19465c, 0xff442842};
    private static final int[] COVER_B = {0xff211d39, 0xff21172e, 0xff152437, 0xff26182b};
    private static final int ALL = 0, FAVORITES = 1, RECENT = 2;
    private final ExecutorService scanner = Executors.newSingleThreadExecutor();
    private final ArrayList<LibraryModel.Entry> catalog = new ArrayList<>();
    private final HashMap<String, ResolveInfo> components = new HashMap<>();
    private SharedPreferences preferences;
    private final TextView[] tabs = new TextView[3];
    private TextView subtitle, empty, featuredTag, featuredTitle, featuredPlay;
    private LinearLayout featured;
    private ImageView featuredIcon;
    private GridView list;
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
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44b68cff),
                shape(fill, radius, outlined), shape(Color.WHITE, radius, false)));
        view.setFocusable(true);
        view.setClickable(true);
        view.setOnClickListener(v -> onClick.run());
    }

    private GradientDrawable cover(int start, int end, int radius) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{start, end});
        g.setCornerRadius(dp(radius));
        g.setStroke(dp(1), BORDER);
        return g;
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
        TextView eyebrow = label("GAME LIBRARY", 10, ACCENT, true);
        eyebrow.setLetterSpacing(.17f);
        title.addView(eyebrow);
        TextView name = label("Jogoteca", 31, TEXT, true);
        name.setAccessibilityHeading(true);
        title.addView(name);
        subtitle = label("Sua biblioteca local", 14, MUTED, false);
        title.addView(subtitle);
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView add = label("+", 25, INK, true);
        add.setGravity(Gravity.CENTER);
        add.setContentDescription("Adicionar jogo");
        action(add, ACCENT, 15, false, this::openPicker);
        heading.addView(add, new LinearLayout.LayoutParams(dp(50), dp(50)));
        root.addView(heading);

        featured = new LinearLayout(this);
        featured.setGravity(Gravity.CENTER_VERTICAL);
        featured.setPadding(dp(16), dp(12), dp(14), dp(12));
        featured.setBackground(cover(0xff43327b, 0xff201736, 22));
        LinearLayout featureText = new LinearLayout(this);
        featureText.setOrientation(LinearLayout.VERTICAL);
        featuredTag = label("EM DESTAQUE", 10, ACCENT, true);
        featuredTag.setLetterSpacing(.12f);
        featureText.addView(featuredTag);
        featuredTitle = label("", 23, TEXT, true);
        featuredTitle.setMaxLines(2);
        featuredTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        featureText.addView(featuredTitle);
        featuredPlay = label("▶  Jogar", 14, INK, true);
        featuredPlay.setGravity(Gravity.CENTER);
        featuredPlay.setMinHeight(dp(44));
        featuredPlay.setPadding(dp(14), 0, dp(14), 0);
        LinearLayout.LayoutParams playParams = new LinearLayout.LayoutParams(-2, -2);
        playParams.topMargin = dp(7);
        featureText.addView(featuredPlay, playParams);
        featured.addView(featureText, new LinearLayout.LayoutParams(0, -2, 1));
        featuredIcon = new ImageView(this);
        featuredIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        featuredIcon.setPadding(dp(10), dp(10), dp(10), dp(10));
        featuredIcon.setBackground(cover(0xff594894, 0xff2c214e, 20));
        featuredIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        featured.addView(featuredIcon, new LinearLayout.LayoutParams(dp(100), dp(100)));
        LinearLayout.LayoutParams heroParams = new LinearLayout.LayoutParams(-1, -2);
        heroParams.topMargin = dp(18);
        root.addView(featured, heroParams);
        featured.setVisibility(View.GONE);

        search = searchField("Buscar na biblioteca");
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, -2);
        searchParams.setMargins(0, dp(15), 0, dp(10));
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
        list = new GridView(this);
        list.setNumColumns(2);
        list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        list.setHorizontalSpacing(dp(10));
        list.setVerticalSpacing(dp(10));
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
        List<LibraryModel.Entry> library = model.list(LibraryModel.Filter.ALL, "");
        int count = library.size();
        showFeatured(library, model);
        subtitle.setText(scanned ? (count == 1 ? "1 jogo na biblioteca" : count + " jogos na biblioteca") : "Sua biblioteca local");
        visible.clear();
        visible.addAll(model.list(filter, search.getText().toString()));
        for (int i = 0; i < tabs.length; i++) {
            final int ix = i;
            TextView chip = tabs[i];
            chip.setSelected(i == selected);
            chip.setTextColor(i == selected ? INK : TEXT);
            action(chip, i == selected ? ACCENT : SURFACE, 14, i != selected, () -> {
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

    private void showFeatured(List<LibraryModel.Entry> library, LibraryModel model) {
        if (selected != ALL || search.length() > 0 || library.isEmpty()) {
            featured.setVisibility(View.GONE);
            return;
        }
        List<LibraryModel.Entry> played = model.list(LibraryModel.Filter.RECENT, "");
        List<LibraryModel.Entry> pinned = model.list(LibraryModel.Filter.FAVORITES, "");
        LibraryModel.Entry chosen = !played.isEmpty() ? played.get(0) : !pinned.isEmpty() ? pinned.get(0) : library.get(0);
        featuredTag.setText(played.isEmpty() ? "EM DESTAQUE" : "CONTINUAR JOGANDO");
        featuredTitle.setText(chosen.label());
        ResolveInfo target = components.get(chosen.id());
        featuredIcon.setImageDrawable(target == null ? null : target.loadIcon(getPackageManager()));
        featuredPlay.setContentDescription("Jogar em destaque: " + chosen.label());
        action(featuredPlay, ACCENT, 12, false, () -> launch(chosen));
        featured.setVisibility(View.VISIBLE);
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

    private final class GameRow extends FrameLayout {
        private final LinearLayout open;
        private final TextView star, title;
        private final ImageView icon;

        GameRow() {
            super(MainActivity.this);
            open = new LinearLayout(MainActivity.this);
            open.setOrientation(LinearLayout.VERTICAL);
            open.setGravity(Gravity.CENTER_HORIZONTAL);
            open.setPadding(dp(9), dp(13), dp(9), dp(10));
            open.setMinimumHeight(dp(115));
            addView(open, new FrameLayout.LayoutParams(-1, -2));

            icon = new ImageView(MainActivity.this);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            open.addView(icon, new LinearLayout.LayoutParams(dp(61), dp(61)));
            title = label("", 13, TEXT, true);
            title.setGravity(Gravity.CENTER);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
            titleParams.topMargin = dp(5);
            open.addView(title, titleParams);

            star = label("", 23, ACCENT, true);
            star.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams starParams = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END);
            starParams.topMargin = dp(1);
            starParams.setMarginEnd(dp(1));
            addView(star, starParams);
        }

        void bind(LibraryModel.Entry row) {
            ResolveInfo target = components.get(row.id());
            icon.setImageDrawable(target == null ? null : target.loadIcon(getPackageManager()));
            title.setText(row.label());
            int hue = Math.floorMod(row.id().hashCode(), COVER_A.length);
            open.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44b68cff),
                    cover(COVER_A[hue], COVER_B[hue], 18), shape(Color.WHITE, 18, false)));
            open.setContentDescription("Abrir " + row.label() + ". Toque prolongado para remover da biblioteca.");
            open.setFocusable(true);
            open.setOnClickListener(v -> launch(row));
            open.setOnLongClickListener(view -> { hide(row); return true; });
            boolean isFavorite = set("favorites").contains(row.id());
            star.setText(isFavorite ? "★" : "☆");
            star.setContentDescription((isFavorite ? "Remover dos favoritos: " : "Favoritar: ") + row.label());
            action(star, Color.TRANSPARENT, 12, false, () -> favorite(row.id()));
        }
    }
}
