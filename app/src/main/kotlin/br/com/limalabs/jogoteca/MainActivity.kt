package br.com.limalabs.jogoteca

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private val bg = 0xff101018.toInt()
    private val surface = 0xff1a1925.toInt()
    private val border = 0xff343143.toInt()
    private val ink = 0xff1d1032.toInt()
    private val text = 0xfff4f1fb.toInt()
    private val muted = 0xffbcb6ce.toInt()
    private val accent = 0xffd4beff.toInt()
    private val selectedSurface = 0xff302442.toInt()
    private val font = Typeface.create("sans-serif", Typeface.NORMAL)
    private val strong = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val updater by lazy { UpdateController(this) }
    private val scanner = Executors.newSingleThreadExecutor()
    private val iconLoader = Executors.newSingleThreadExecutor()
    private data class IconKey(val id: String, val source: String?, val resource: Int)
    private val iconCache = object : LruCache<IconKey, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: IconKey, value: Bitmap) = value.allocationByteCount
    }
    // Accessed only on the UI thread. Recycled tiles are checked before delivery.
    private val iconRequests = mutableMapOf<IconKey, MutableList<WeakReference<ImageView>>>()
    private var catalog = emptyList<LibraryModel.Entry>()
    private var components = emptyMap<String, ResolveInfo>()
    private var visible = emptyList<LibraryModel.Entry>()
    private var favorites = emptySet<String>()
    private lateinit var prefs: SharedPreferences
    private lateinit var subtitle: TextView
    private lateinit var empty: TextView
    private lateinit var featuredTag: TextView
    private lateinit var featuredTitle: TextView
    private lateinit var featuredPlay: TextView
    private lateinit var featured: LinearLayout
    private lateinit var featuredIcon: ImageView
    private lateinit var grid: GridView
    private lateinit var search: EditText
    private lateinit var adapter: GameAdapter
    private val tabs = mutableListOf<TextView>()
    private var filter = LibraryModel.Filter.ALL
    private var scanVersion = 0
    private var scanned = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        prefs = getSharedPreferences("library", MODE_PRIVATE)
        setContentView(build())
    }

    override fun onResume() {
        super.onResume()
        refresh()
        scan()
    }

    override fun onDestroy() {
        updater.close()
        scanner.shutdownNow()
        iconLoader.shutdownNow()
        iconRequests.clear()
        iconCache.evictAll()
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun label(value: String, size: Int, color: Int = text, bold: Boolean = false) =
        TextView(this).apply {
            this.text = value
            textSize = size.toFloat()
            setTextColor(color)
            typeface = if (bold) strong else font
        }

    private fun shape(fill: Int, radius: Int, outline: Int? = null) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        outline?.let { setStroke(dp(1), it) }
    }

    private fun button(view: View, fill: Int, radius: Int, outline: Int? = null, run: () -> Unit) {
        view.background = RippleDrawable(ColorStateList.valueOf(0x46b68cff),
            shape(fill, radius, outline), shape(Color.WHITE, radius))
        view.isFocusable = true
        view.setOnClickListener { run() }
    }

    private fun searchField(hint: String) = EditText(this).apply {
        setSingleLine(true)
        setTextColor(this@MainActivity.text)
        setHintTextColor(muted)
        setHint(hint)
        setTextSize(14f)
        typeface = font
        minHeight = dp(48)
        setPadding(dp(14), 0, dp(14), 0)
        background = shape(surface, 14, border)
        val glass = getDrawable(R.drawable.ic_search)?.mutate()
        glass?.setTint(muted)
        setCompoundDrawablesRelativeWithIntrinsicBounds(glass, null, null, null)
        compoundDrawablePadding = dp(10)
    }

    private fun build(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(18), dp(15), dp(18), dp(12))
            isFocusableInTouchMode = true
        }
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(dp(18) + bars.left, dp(15) + bars.top, dp(18) + bars.right, dp(12) + bars.bottom)
            }
            insets
        }
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        title.addView(label("Jogoteca", 31, text, true).apply { isAccessibilityHeading = true })
        subtitle = label("Sua biblioteca local", 13, muted)
        title.addView(subtitle)
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val add = label("+", 25, accent).apply {
            gravity = Gravity.CENTER
            contentDescription = "Adicionar jogo"
        }
        button(add, surface, 14, border, ::openPicker)
        header.addView(add, LinearLayout.LayoutParams(dp(48), dp(48)))
        val menu = label("⋮", 25, muted).apply {
            gravity = Gravity.CENTER
            contentDescription = "Mais opções"
        }
        button(menu, surface, 14, border) {
            PopupMenu(this, menu).apply {
                this.menu.add("Verificar atualização")
                setOnMenuItemClickListener {
                    updater.check()
                    true
                }
                show()
            }
        }
        header.addView(menu, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
        root.addView(header)

        featured = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), dp(11), dp(12), dp(11))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff493471.toInt(), 0xff261b3b.toInt())).apply {
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), 0xff665185.toInt())
            }
            visibility = View.GONE
        }
        val heroText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        featuredTag = label("EM DESTAQUE", 10, accent, true).apply { letterSpacing = .14f }
        heroText.addView(featuredTag)
        featuredTitle = label("", 22, text, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        heroText.addView(featuredTitle)
        featuredPlay = label("▶  Jogar", 14, ink, true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setPadding(dp(13), 0, dp(13), 0)
        }
        heroText.addView(featuredPlay, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(5) })
        featured.addView(heroText, LinearLayout.LayoutParams(0, -2, 1f))
        featuredIcon = appIcon(18)
        featured.addView(featuredIcon, LinearLayout.LayoutParams(dp(76), dp(76)).apply { marginStart = dp(8) })
        root.addView(featured, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        search = searchField("Buscar na biblioteca")
        root.addView(search, LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(14), 0, dp(8)) })
        watch(search, ::refresh)
        val filters = LinearLayout(this)
        listOf("Todos", "Favoritos", "Recentes").forEachIndexed { i, name ->
            val chip = label(name, 13, text, true).apply { gravity = Gravity.CENTER; minHeight = dp(44) }
            tabs.add(chip)
            filters.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i != 0) marginStart = dp(7) })
        }
        root.addView(filters)

        val content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(10) })
        grid = GridView(this).apply {
            numColumns = 2
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            horizontalSpacing = dp(9)
            verticalSpacing = dp(9)
            isVerticalScrollBarEnabled = false
        }
        adapter = GameAdapter()
        grid.adapter = adapter
        empty = label("Procurando jogos…", 15, muted).apply {
            gravity = Gravity.CENTER
            setPadding(dp(22), 0, dp(22), 0)
        }
        content.addView(grid, FrameLayout.LayoutParams(-1, -1))
        content.addView(empty, FrameLayout.LayoutParams(-1, -1))
        root.requestFocus()
        return root
    }

    private fun appIcon(radius: Int) = ImageView(this).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        background = shape(surface, radius)
        clipToOutline = true
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun loadGameIcon(id: String, target: ImageView) {
        val component = components[id]
        val key = component?.let { IconKey(id, it.activityInfo?.applicationInfo?.sourceDir, it.iconResource) }
        if (key != target.tag) {
            target.tag = key
            target.setImageDrawable(null)
        }
        if (key == null || component == null) return
        iconCache.get(key)?.let {
            target.setImageBitmap(it)
            return
        }
        val waiters = iconRequests[key]
        if (waiters != null) {
            if (waiters.none { it.get() === target }) waiters.add(WeakReference(target))
            return
        }
        iconRequests[key] = mutableListOf(WeakReference(target))
        val size = dp(76)
        iconLoader.execute {
            val bitmap = try {
                val drawable = component.loadIcon(packageManager).mutate()
                val w = drawable.intrinsicWidth.coerceAtLeast(1)
                val h = drawable.intrinsicHeight.coerceAtLeast(1)
                val scale = size.toFloat() / maxOf(w, h)
                val width = (w * scale).roundToInt().coerceAtLeast(1)
                val height = (h * scale).roundToInt().coerceAtLeast(1)
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                    drawable.setBounds(0, 0, width, height)
                    drawable.draw(Canvas(this))
                    prepareToDraw()
                }
            } catch (_: RuntimeException) {
                null // An app may disappear while we are loading its resources.
            }
            runOnUiThread {
                val targets = iconRequests.remove(key)
                if (isDestroyed || bitmap == null) return@runOnUiThread
                iconCache.put(key, bitmap)
                targets?.forEach { ref ->
                    val view = ref.get()
                    if (view != null && view.tag == key) view.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun watch(field: EditText, update: () -> Unit) {
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = update()
            override fun afterTextChanged(edit: Editable?) = Unit
        })
    }

    private fun set(key: String) = prefs.getStringSet(key, emptySet()).orEmpty().toMutableSet()

    private fun model(): LibraryModel {
        val recent = catalog.mapNotNull { row ->
            prefs.getLong("played:${row.id}", 0).takeIf { it > 0 }?.let { row.id to it }
        }.toMap()
        favorites = set("favorites")
        return LibraryModel(catalog, set("manual"), set("hidden"), favorites, recent)
    }

    @Suppress("DEPRECATION")
    private fun scan() {
        val current = ++scanVersion
        scanner.execute {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val targets = linkedMapOf<String, ResolveInfo>()
            val found = mutableListOf<LibraryModel.Entry>()
            for (row in packageManager.queryIntentActivities(intent, 0)) {
                val details = row.activityInfo ?: continue
                if (!details.exported || details.packageName == packageName || details.packageName in targets) continue
                val info = details.applicationInfo
                val game = info != null && (info.category == ApplicationInfo.CATEGORY_GAME ||
                    (info.flags and ApplicationInfo.FLAG_IS_GAME) != 0)
                found.add(LibraryModel.Entry(details.packageName, row.loadLabel(packageManager)?.toString() ?: details.packageName, game))
                targets[details.packageName] = row
            }
            runOnUiThread {
                if (isDestroyed || current != scanVersion) return@runOnUiThread
                catalog = found
                components = targets
                scanned = true
                refresh()
            }
        }
    }

    private fun refresh() {
        if (!::adapter.isInitialized) return
        val data = model()
        val library = data.list(LibraryModel.Filter.ALL)
        subtitle.text = when {
            !scanned -> "Sua biblioteca local"
            library.size == 1 -> "1 jogo na biblioteca"
            else -> "${library.size} jogos na biblioteca"
        }
        showFeatured(library, data)
        visible = data.list(filter, search.text.toString())
        tabs.forEachIndexed { i, view ->
            val item = LibraryModel.Filter.entries[i]
            view.isSelected = item == filter
            view.setTextColor(if (view.isSelected) accent else muted)
            button(view, if (view.isSelected) selectedSurface else surface, 12,
                if (view.isSelected) 0xff7355a0.toInt() else border) {
                filter = item
                refresh()
            }
        }
        adapter.notifyDataSetChanged()
        grid.visibility = if (visible.isEmpty()) View.GONE else View.VISIBLE
        empty.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
        empty.text = when {
            !scanned -> "Procurando jogos…"
            search.length() > 0 -> "Nenhum jogo corresponde à busca."
            filter == LibraryModel.Filter.FAVORITES -> "Toque na estrela de um jogo para favoritar."
            filter == LibraryModel.Filter.RECENT -> "Os jogos abertos pela Jogoteca aparecem aqui."
            else -> "Nenhum jogo encontrado. Toque em + para adicionar um jogo instalado."
        }
    }

    private fun showFeatured(library: List<LibraryModel.Entry>, model: LibraryModel) {
        if (filter != LibraryModel.Filter.ALL || search.length() > 0 || library.isEmpty()) {
            featured.visibility = View.GONE
            return
        }
        val recent = model.list(LibraryModel.Filter.RECENT).firstOrNull()
        val chosen = recent ?: model.list(LibraryModel.Filter.FAVORITES).firstOrNull() ?: library.first()
        featuredTag.text = if (recent == null) "EM DESTAQUE" else "CONTINUAR JOGANDO"
        featuredTitle.text = chosen.label
        loadGameIcon(chosen.id, featuredIcon)
        featuredPlay.contentDescription = "Jogar em destaque: ${chosen.label}"
        button(featuredPlay, accent, 12) { launch(chosen) }
        featured.visibility = View.VISIBLE
    }

    private fun openPicker() {
        val options = model().addable()
        if (options.isEmpty()) {
            toast(if (scanned) "Nenhum app disponível para adicionar." else "Ainda procurando apps.")
            return
        }
        val indexed = options.map { it to LibraryModel.normalize(it.label) }
        val selected = linkedSetOf<String>()
        var allApps = false
        var shown = emptyList<LibraryModel.Entry>()
        val dialog = Dialog(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(14))
            setBackgroundColor(bg)
            isFocusableInTouchMode = true
        }
        val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(label("Adicionar jogo", 24, text, true).apply { isAccessibilityHeading = true },
            LinearLayout.LayoutParams(0, -2, 1f))
        val close = label("×", 25, muted).apply {
            gravity = Gravity.CENTER
            contentDescription = "Fechar"
        }
        button(close, surface, 12, border) { dialog.dismiss() }
        heading.addView(close, LinearLayout.LayoutParams(dp(48), dp(48)))
        body.addView(heading)
        val intro = label("Escolha jogos que já estão instalados.", 14, muted)
        body.addView(intro, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        val query = searchField("Buscar jogo ou app instalado")
        body.addView(query, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        val toggle = label("Ver todos os apps", 14, accent, true).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
        }
        body.addView(toggle, LinearLayout.LayoutParams(-1, dp(48)))
        val viewport = FrameLayout(this)
        body.addView(viewport, LinearLayout.LayoutParams(-1, 0, 1f))
        val pickerAdapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int) = shown[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, old: View?, parent: ViewGroup): View =
                ((old as? PickerRow) ?: PickerRow()).apply {
                    val item = getItem(position)
                    bind(item, item.id in selected)
                }
        }
        val candidates = ListView(this).apply {
            adapter = pickerAdapter
            divider = shape(border, 0)
            dividerHeight = dp(1)
        }
        viewport.addView(candidates, FrameLayout.LayoutParams(-1, -1))
        val hint = label("", 15, muted).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(28), dp(16), dp(12))
        }
        viewport.addView(hint, FrameLayout.LayoutParams(-1, -2))
        val save = label("", 15, ink, true).apply { gravity = Gravity.CENTER }
        button(save, accent, 14) {
            if (selected.isNotEmpty()) {
                prefs.edit().putStringSet("manual", set("manual").apply { addAll(selected) })
                    .putStringSet("hidden", set("hidden").apply { removeAll(selected) }).apply()
                filter = LibraryModel.Filter.ALL
                search.setText("")
                refresh()
                dialog.dismiss()
            }
        }
        body.addView(save, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(10) })

        fun updateSelection() {
            save.text = when (selected.size) {
                0 -> "Selecione jogos"
                1 -> "Adicionar 1 jogo"
                else -> "Adicionar ${selected.size} jogos"
            }
            save.isEnabled = selected.isNotEmpty()
            save.alpha = if (save.isEnabled) 1f else 0.48f
        }
        fun updateList() {
            val normalized = LibraryModel.normalize(query.text.toString())
            shown = indexed.filter { (entry, name) ->
                if (normalized.isNotEmpty()) name.contains(normalized) else allApps || entry.game
            }.map { it.first }
            pickerAdapter.notifyDataSetChanged()
            toggle.text = if (allApps) "Mostrar só jogos detectados" else "Ver todos os apps"
            toggle.visibility = if (normalized.isEmpty()) View.VISIBLE else View.GONE
            hint.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
            hint.text = if (normalized.isEmpty() && !allApps) {
                "Não achou o jogo? Busque pelo nome ou veja todos os apps."
            } else {
                "Nenhum app encontrado."
            }
        }
        button(toggle, bg, 8) {
            allApps = !allApps
            updateList()
        }
        candidates.setOnItemClickListener { _, _, position, _ ->
            val item = shown.getOrNull(position) ?: return@setOnItemClickListener
            if (!selected.add(item.id)) selected.remove(item.id)
            pickerAdapter.notifyDataSetChanged()
            updateSelection()
        }
        watch(query, ::updateList)
        updateList()
        updateSelection()
        dialog.setContentView(body)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        dialog.show()
        dialog.window?.setLayout(-1, -1)
        body.requestFocus()
    }

    private inner class PickerRow : LinearLayout(this@MainActivity) {
        private val icon = appIcon(8)
        private val name = label("", 15)
        private val tick = label("", 20, accent).apply { gravity = Gravity.CENTER }
        init {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(8), dp(4), dp(8), dp(4))
            addView(icon, LayoutParams(dp(36), dp(36)))
            name.maxLines = 2
            name.ellipsize = TextUtils.TruncateAt.END
            addView(name, LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            addView(tick, LayoutParams(dp(32), -2))
        }
        fun bind(entry: LibraryModel.Entry, selected: Boolean) {
            name.text = entry.label
            tick.text = if (selected) "✓" else "○"
            contentDescription = if (selected) "${entry.label}, selecionado" else entry.label
            isSelected = selected
            setBackgroundColor(if (selected) selectedSurface else bg)
            loadGameIcon(entry.id, icon)
        }
    }

    private fun launch(row: LibraryModel.Entry) {
        val target = components[row.id] ?: return
        try {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(ComponentName(row.id, target.activityInfo.name)))
            prefs.edit().putLong("played:${row.id}", System.currentTimeMillis()).apply()
        } catch (failure: RuntimeException) {
            if (failure !is ActivityNotFoundException && failure !is SecurityException) throw failure
            toast("Não consegui abrir ${row.label}.")
            scan()
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun favorite(id: String) {
        val set = set("favorites")
        if (!set.add(id)) set.remove(id)
        prefs.edit().putStringSet("favorites", set).apply()
        refresh()
    }

    private fun hide(row: LibraryModel.Entry) {
        AlertDialog.Builder(this).setTitle("Remover da Jogoteca?")
            .setMessage("${row.label} continua instalado. Você pode adicionar de novo pelo botão +.")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Remover") { _, _ ->
                prefs.edit().putStringSet("hidden", set("hidden").apply { add(row.id) }).apply()
                refresh()
            }.show()
    }

    private inner class GameAdapter : BaseAdapter() {
        override fun getCount() = visible.size
        override fun getItem(position: Int) = visible[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, old: View?, parent: ViewGroup): View =
            ((old as? GameTile) ?: GameTile()).apply { bind(getItem(position)) }
    }

    private inner class GameTile : FrameLayout(this@MainActivity) {
        private val launchArea = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(10), dp(8), dp(10))
            minimumHeight = dp(107)
        }
        private val icon = appIcon(13)
        private val title = label("", 13, text, true).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        private var entry: LibraryModel.Entry? = null
        private val star = label("", 20, accent, true).apply { gravity = Gravity.CENTER }
        init {
            addView(launchArea, FrameLayout.LayoutParams(-1, -2))
            launchArea.addView(icon, LinearLayout.LayoutParams(dp(53), dp(53)))
            launchArea.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
            addView(star, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END))
            button(launchArea, surface, 16, border) { entry?.let { launch(it) } }
            launchArea.setOnLongClickListener { entry?.let { hide(it) } != null }
            button(star, Color.TRANSPARENT, 12) { entry?.let { favorite(it.id) } }
        }

        fun bind(row: LibraryModel.Entry) {
            entry = row
            loadGameIcon(row.id, icon)
            title.text = row.label
            launchArea.contentDescription = "Abrir ${row.label}. Toque prolongado para remover da biblioteca."
            val pinned = row.id in favorites
            star.text = if (pinned) "★" else "☆"
            star.contentDescription = if (pinned) "Remover dos favoritos: ${row.label}" else "Favoritar: ${row.label}"
        }
    }
}
