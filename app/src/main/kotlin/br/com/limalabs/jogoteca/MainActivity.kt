package br.com.limalabs.jogoteca

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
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
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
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
    private lateinit var brand: LoadingCatView
    private var greetOnReady = false
    private lateinit var featuredTag: TextView
    private lateinit var featuredTitle: TextView
    private lateinit var featuredPlay: TextView
    private lateinit var featured: LinearLayout
    private lateinit var featuredIcon: ImageView
    private lateinit var grid: GridView
    private lateinit var search: EditText
    private lateinit var searchRow: LinearLayout
    private lateinit var actionsButton: TextView
    private var actionsPopup: PopupWindow? = null
    private val libraryFilters = listOf(LibraryModel.Filter.ALL, LibraryModel.Filter.FAVORITES)
    private var librarySearchOpen = false
    private lateinit var adapter: GameAdapter
    private val tabs = mutableListOf<TextView>()
    private var filter = LibraryModel.Filter.ALL
    private enum class Layout(val title: String) { COMPACT("Grade compacta"), LIST("Lista"), CONSOLE("Modo console") }
    private data class Shelf(val id: String, val name: String, val members: Set<String> = emptySet())
    private val covers by lazy { LocalCovers(this) }
    private var layout = Layout.COMPACT
    private var sort = LibraryModel.Sort.NAME
    private var showHero = false
    private var shelves = emptyList<Shelf>()
    private var currentShelf: String? = null
    private var pendingCover: String? = null
    private var returningTo: String? = null
    private var controllerPosition = 0
    private var axisX = 0
    private var axisY = 0
    private lateinit var shelfButton: TextView
    private val landscape get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private var scanVersion = 0
    private var scanned = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        greetOnReady = state == null
        prefs = getSharedPreferences("library", MODE_PRIVATE)
        layout = Layout.entries.firstOrNull { it.name == prefs.getString("layout", null) } ?: Layout.COMPACT
        sort = LibraryModel.Sort.entries.firstOrNull { it.name == prefs.getString("sort", null) } ?: LibraryModel.Sort.NAME
        showHero = prefs.getBoolean("featuredEnabled", false)
        shelves = readShelves()
        currentShelf = state?.getString("shelf")?.takeIf { id -> shelves.any { it.id == id } }
        filter = libraryFilters.firstOrNull { it.name == state?.getString("filter") } ?: LibraryModel.Filter.ALL
        pendingCover = state?.getString("pendingCover")
        returningTo = state?.getString("returnTo")
        librarySearchOpen = state?.getBoolean("searchOpen") == true
        val content = build()
        setContentView(content)
        if (state == null) waitForFirstLibraryFrame(content)
        if (librarySearchOpen) state?.getString("search")?.let { search.setText(it) }
    }

    private fun waitForFirstLibraryFrame(content: View) {
        // The system keeps its starting window until this Activity draws.
        // Cap the wait so a stalled app scan cannot hold navigation indefinitely.
        val limitMs = 1200L
        val deadline = android.os.SystemClock.uptimeMillis() + limitMs
        val requestFrame = Runnable { content.postInvalidateOnAnimation() }
        content.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (!scanned && android.os.SystemClock.uptimeMillis() < deadline) return false
                content.viewTreeObserver.removeOnPreDrawListener(this)
                content.removeCallbacks(requestFrame)
                return true
            }
        })
        content.postDelayed(requestFrame, limitMs)
    }

    override fun onResume() {
        super.onResume()
        refresh()
        scan()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("shelf", currentShelf)
        outState.putString("filter", filter.name)
        outState.putString("search", search.text.toString())
        outState.putBoolean("searchOpen", librarySearchOpen)
        outState.putString("pendingCover", pendingCover)
        outState.putString("returnTo", returningTo ?: visible.getOrNull(
            if (layout == Layout.CONSOLE && grid.hasFocus()) controllerPosition else grid.firstVisiblePosition)?.id)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        actionsPopup?.dismiss()
        covers.close()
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

    private fun renderSearchState() {
        searchRow.visibility = if (librarySearchOpen) View.VISIBLE else View.GONE
        actionsButton.visibility = if (librarySearchOpen) View.GONE else View.VISIBLE
    }

    private fun toggleLibrarySearch() {
        librarySearchOpen = !librarySearchOpen
        val keyboard = getSystemService(InputMethodManager::class.java)
        if (librarySearchOpen) {
            renderSearchState()
            search.requestFocus()
            search.post { if (librarySearchOpen && search.hasFocus()) {
                keyboard?.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT)
            } }
        } else {
            keyboard?.hideSoftInputFromWindow(search.windowToken, 0)
            if (search.length() != 0) search.text.clear()
            renderSearchState()
            actionsButton.requestFocus()
        }
    }

    @Deprecated("Uses the Activity back fallback after the keyboard is dismissed")
    override fun onBackPressed() {
        if (librarySearchOpen) toggleLibrarySearch() else super.onBackPressed()
    }

    private fun build(): View {
        val verticalTop = if (landscape) 8 else 15
        val verticalBottom = if (landscape) 6 else 12
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(18), dp(verticalTop), dp(18), dp(verticalBottom))
            isFocusableInTouchMode = true
        }
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(dp(18) + bars.left, dp(verticalTop) + bars.top, dp(18) + bars.right, dp(verticalBottom) + bars.bottom)
            }
            insets
        }
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        brand = LoadingCatView(this, showDots = false).apply {
            contentDescription = "Logo da Jogoteca"
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        val brandSize = if (landscape) 46 else 52
        header.addView(brand, LinearLayout.LayoutParams(dp(brandSize), dp(brandSize)).apply { marginEnd = dp(8) })
        val title = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        title.addView(label("Jogoteca", if (landscape) 24 else 26, text, true).apply {
            isAccessibilityHeading = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        subtitle = label("Sua biblioteca local", if (landscape) 12 else 13, muted).apply {
            maxLines = if (landscape) 1 else 2
            ellipsize = TextUtils.TruncateAt.END
        }
        title.addView(subtitle)
        header.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        search = searchField("Buscar na biblioteca")
        searchRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(search, LinearLayout.LayoutParams(0, dp(48), 1f))
            val close = label("\u00D7", 24, accent).apply {
                gravity = Gravity.CENTER
                contentDescription = "Fechar busca"
            }
            button(close, surface, 14, border, ::toggleLibrarySearch)
            addView(close, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
        }
        if (landscape) {
            header.addView(searchRow, LinearLayout.LayoutParams(0, dp(48), 2f).apply { marginStart = dp(12) })
        }
        root.addView(header)
        if (!landscape) root.addView(searchRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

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

        watch(search, ::refresh)
        val filters = LinearLayout(this)
        listOf("Todos", "Favoritos").forEachIndexed { i, name ->
            val chip = label(name, 13, text, true).apply { gravity = Gravity.CENTER; minHeight = dp(44) }
            tabs.add(chip)
            filters.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i != 0) marginStart = dp(7) })
        }
        shelfButton = label("Coleções ▾", 13, muted, true).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        button(shelfButton, if (landscape) surface else bg, 10, if (landscape) border else null, ::openCollections)
        if (landscape) {
            filters.addView(shelfButton, LinearLayout.LayoutParams(0, dp(44), 1.35f).apply { marginStart = dp(10) })
            root.addView(filters, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        } else {
            root.addView(shelfButton, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(3) })
        }

        val content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(10) })
        grid = GridView(this).apply {
            numColumns = 2
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            horizontalSpacing = dp(9)
            verticalSpacing = dp(9)
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, 0, dp(64))
        }
        adapter = GameAdapter()
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, position, _ ->
            if (layout == Layout.CONSOLE) visible.getOrNull(position)?.let(::launch)
        }
        grid.setOnItemLongClickListener { _, _, position, _ ->
            if (layout != Layout.CONSOLE) return@setOnItemLongClickListener false
            visible.getOrNull(position)?.let(::gameOptions) != null
        }
        empty = label("", 15, muted).apply {
            gravity = Gravity.CENTER
            setPadding(dp(22), 0, dp(22), 0)
        }
        content.addView(grid, FrameLayout.LayoutParams(-1, -1))
        content.addView(empty, FrameLayout.LayoutParams(-1, -1))
        actionsButton = label("\u22EE", 30, ink, true).apply {
            gravity = Gravity.CENTER
            contentDescription = "Abrir a\u00E7\u00F5es da biblioteca"
            elevation = dp(3).toFloat()
        }
        button(actionsButton, accent, 18, run = ::openLibraryActions)
        content.addView(actionsButton, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.END or Gravity.BOTTOM).apply {
            marginEnd = dp(2)
            bottomMargin = dp(4)
        })
        renderSearchState()
        if (!landscape) {
            filters.setPadding(dp(4), dp(4), dp(4), dp(4))
            filters.background = shape(bg, 14, border)
            root.addView(filters, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        root.requestFocus()
        return root
    }

    private fun menuRow(symbol: String, title: String, searchIcon: Boolean = false, run: () -> Unit): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            setPadding(dp(12), 0, dp(12), 0)
            contentDescription = title
        }
        val icon = if (searchIcon) ImageView(this).apply {
            setImageResource(R.drawable.ic_search)
            setColorFilter(accent)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        } else label(symbol, 21, accent).apply { gravity = Gravity.CENTER }
        icon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        row.addView(icon, LinearLayout.LayoutParams(dp(24), dp(32)).apply { marginEnd = dp(10) })
        row.addView(label(title, 14, text, true).apply { maxLines = 2 }, LinearLayout.LayoutParams(0, -2, 1f))
        button(row, surface, 12, run = run)
        return row
    }

    private fun menuPanel() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(8), dp(8), dp(8), dp(8))
        background = shape(surface, 20, border)
    }

    private fun openLibraryActions() {
        if (actionsPopup?.isShowing == true) {
            actionsPopup?.dismiss()
            return
        }
        val content = menuPanel()
        val width = dp(222)
        val popup = PopupWindow(content, width, WindowManager.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            elevation = dp(6).toFloat()
        }
        content.addView(menuRow("", "Buscar na biblioteca", searchIcon = true) {
            popup.dismiss()
            toggleLibrarySearch()
        })
        content.addView(menuRow("+", "Adicionar jogo") {
            popup.dismiss()
            openPicker()
        })
        content.addView(menuRow("\u22EF", "Mais op\u00E7\u00F5es") {
            popup.dismiss()
            openLibraryOptions()
        })
        content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        actionsPopup = popup
        popup.setOnDismissListener {
            actionsPopup = null
            actionsButton.isSelected = false
        }
        actionsButton.isSelected = true
        popup.showAsDropDown(actionsButton, 0, -actionsButton.height - content.measuredHeight - dp(8), Gravity.END)
    }

    private fun openLibraryOptions() {
        val dialog = Dialog(this)
        val body = menuPanel()
        body.addView(label("Mais op\u00E7\u00F5es", 18, text, true).apply {
            isAccessibilityHeading = true
            setPadding(dp(12), dp(8), dp(12), dp(8))
        })
        fun option(symbol: String, title: String, run: () -> Unit) {
            body.addView(menuRow(symbol, title) {
                dialog.dismiss()
                run()
            })
        }
        option("\u25A6", "Visualiza\u00E7\u00E3o", ::chooseLayout)
        option("\u2195", "Ordenar por", ::chooseSort)
        option("\u2606", if (showHero) "Ocultar destaque" else "Mostrar destaque") {
            showHero = !showHero
            prefs.edit().putBoolean("featuredEnabled", showHero).apply()
            refresh()
        }
        option("\u21BB", "Verificar atualiza\u00E7\u00E3o") { updater.check() }
        val scroll = android.widget.ScrollView(this).apply { addView(body) }
        dialog.setContentView(scroll)
        dialog.setCanceledOnTouchOutside(true)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        dialog.show()
        dialog.window?.setLayout(dp((resources.configuration.screenWidthDp - 24).coerceIn(180, 360)), -2)
        dialog.window?.attributes = dialog.window?.attributes?.apply { y = dp(12) } ?: return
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
                    if (view != null && view.tag == key && !covers.isShowing(view, key.id)) view.setImageBitmap(bitmap)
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
            !scanned -> "Procurando jogos\u2026"
            library.size == 1 -> "1 jogo na biblioteca"
            else -> "${library.size} jogos na biblioteca"
        }
        val selectedShelf = shelves.firstOrNull { it.id == currentShelf }
        shelfButton.text = if (selectedShelf == null) "Coleções ▾" else "Coleção: " + selectedShelf.name + " ▾"
        val anchor = returningTo ?: visible.getOrNull(
            if (layout == Layout.CONSOLE && grid.hasFocus()) controllerPosition else grid.firstVisiblePosition)?.id
        showFeatured(library, data)
        visible = data.list(filter, search.text.toString(), sort, selectedShelf?.members)
        val columns = when (layout) {
            Layout.COMPACT -> if (landscape) 5 else if (resources.configuration.screenWidthDp >= 350) 3 else 2
            Layout.LIST -> 1
            Layout.CONSOLE -> if (landscape) 4 else 2
        }
        if (grid.numColumns != columns) grid.numColumns = columns
        grid.descendantFocusability = if (layout == Layout.CONSOLE) ViewGroup.FOCUS_BLOCK_DESCENDANTS else ViewGroup.FOCUS_AFTER_DESCENDANTS
        tabs.forEachIndexed { i, view ->
            val item = libraryFilters[i]
            view.isSelected = item == filter
            view.setTextColor(if (view.isSelected) accent else muted)
            button(view, if (view.isSelected) selectedSurface else surface, 12,
                if (view.isSelected) 0xff7355a0.toInt() else border) {
                filter = item
                refresh()
            }
        }
        controllerPosition = (anchor?.let { id -> visible.indexOfFirst { it.id == id } } ?: -1).coerceAtLeast(0)
        adapter.notifyDataSetChanged()
        if (returningTo != null && visible.any { it.id == returningTo }) returningTo = null
        if (visible.isNotEmpty() && (controllerPosition > 0 || layout == Layout.CONSOLE)) grid.setSelection(controllerPosition)
        grid.visibility = if (visible.isEmpty()) View.GONE else View.VISIBLE
        empty.visibility = if (scanned && visible.isEmpty()) View.VISIBLE else View.GONE
        if (scanned && greetOnReady) {
            greetOnReady = false
            val observer = brand.viewTreeObserver
            observer.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    brand.viewTreeObserver.removeOnPreDrawListener(this)
                    // Queue only the mascot, not the library or the user's first tap.
                    brand.postOnAnimation { if (!isDestroyed) brand.playGreeting() }
                    return true
                }
            })
        }
        empty.text = when {
            search.length() > 0 -> "Nenhum jogo corresponde à busca."
            filter == LibraryModel.Filter.FAVORITES -> "Toque na estrela de um jogo para favoritar."
            selectedShelf != null -> "Coleção vazia. Toque em Coleção, depois em Editar jogos."
            else -> "Nenhum jogo encontrado. Toque em + para adicionar um jogo instalado."
        }
    }

    private fun showFeatured(library: List<LibraryModel.Entry>, model: LibraryModel) {
        if (!showHero || landscape || currentShelf != null ||
            filter != LibraryModel.Filter.ALL || search.length() > 0 || library.isEmpty()) {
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
                currentShelf = null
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
            returningTo = row.id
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

    private fun chooseLayout() {
        AlertDialog.Builder(this).setTitle("Visualização")
            .setSingleChoiceItems(Layout.entries.map { it.title }.toTypedArray(), layout.ordinal) { dialog, index ->
                layout = Layout.entries[index]
                prefs.edit().putString("layout", layout.name).apply()
                refresh()
                dialog.dismiss()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun chooseSort() {
        AlertDialog.Builder(this).setTitle("Ordenar por")
            .setSingleChoiceItems(LibraryModel.Sort.entries.map { it.title }.toTypedArray(), sort.ordinal) { dialog, index ->
                sort = LibraryModel.Sort.entries[index]
                prefs.edit().putString("sort", sort.name).apply()
                refresh()
                dialog.dismiss()
            }.setNegativeButton("Cancelar", null).show()
    }

    private fun readShelves(): List<Shelf> = runCatching {
        val raw = JSONArray(prefs.getString("collections", "[]") ?: "[]")
        (0 until raw.length()).mapNotNull { index ->
            val item = raw.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optString("id")
            val name = item.optString("name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            val members = item.optJSONArray("members") ?: JSONArray()
            Shelf(id, name, (0 until members.length()).mapNotNull { i -> members.optString(i).takeIf(String::isNotBlank) }.toSet())
        }
    }.getOrDefault(emptyList())

    private fun storeShelves(next: List<Shelf>) {
        shelves = next
        val payload = JSONArray()
        for (shelf in next) {
            val members = JSONArray()
            shelf.members.forEach { members.put(it) }
            payload.put(JSONObject().put("id", shelf.id).put("name", shelf.name).put("members", members))
        }
        prefs.edit().putString("collections", payload.toString()).apply()
        refresh()
    }

    private fun openCollections() {
        val selected = shelves.firstOrNull { it.id == currentShelf }
        val options = listOf("Toda a biblioteca") + shelves.map { it.name } + listOfNotNull(
            "Nova coleção", selected?.let { "Editar jogos da coleção" }, selected?.let { "Renomear coleção" },
            selected?.let { "Excluir coleção" })
        AlertDialog.Builder(this).setTitle("Coleções")
            .setItems(options.toTypedArray()) { _, index ->
                when {
                    index == 0 -> { currentShelf = null; refresh() }
                    index <= shelves.size -> { currentShelf = shelves[index - 1].id; refresh() }
                    index == shelves.size + 1 -> nameShelf(null)
                    index == shelves.size + 2 && selected != null -> editMembers(selected)
                    index == shelves.size + 3 && selected != null -> nameShelf(selected)
                    selected != null -> confirmRemoveShelf(selected)
                }
            }.setNegativeButton("Fechar", null).show()
    }

    private fun nameShelf(existing: Shelf?) {
        val field = searchField("Nome da coleção").apply { setText(existing?.name.orEmpty()) }
        val container = FrameLayout(this).apply {
            setPadding(dp(18), dp(8), dp(18), dp(4))
            addView(field, FrameLayout.LayoutParams(-1, -2))
        }
        val prompt = AlertDialog.Builder(this).setTitle(if (existing == null) "Nova coleção" else "Renomear coleção")
            .setView(container).setNegativeButton("Cancelar", null).setPositiveButton("Salvar", null).create()
        prompt.show()
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = field.text.toString().trim()
            if (name.isEmpty() || name.length > 35) {
                field.error = "Use de 1 a 35 caracteres."
            } else if (shelves.any { it.id != existing?.id && LibraryModel.normalize(it.name) == LibraryModel.normalize(name) }) {
                field.error = "Já existe uma coleção com esse nome."
            } else {
                val shelf = (existing ?: Shelf(UUID.randomUUID().toString(), name)).copy(name = name)
                storeShelves(if (existing == null) shelves + shelf else shelves.map { if (it.id == shelf.id) shelf else it })
                currentShelf = shelf.id
                filter = LibraryModel.Filter.ALL
                search.setText("")
                refresh()
                prompt.dismiss()
                if (existing == null) editMembers(shelf)
            }
        }
    }

    private fun editMembers(shelf: Shelf) {
        val games = model().list(LibraryModel.Filter.ALL)
        if (games.isEmpty()) {
            toast("Adicione um jogo à biblioteca primeiro.")
            return
        }
        val newMembers = shelf.members.toMutableSet()
        AlertDialog.Builder(this).setTitle("Editar jogos: " + shelf.name)
            .setMultiChoiceItems(games.map { it.label }.toTypedArray(),
                BooleanArray(games.size) { games[it].id in newMembers }) { _, index, checked ->
                val id = games[index].id
                if (checked) newMembers.add(id) else newMembers.remove(id)
            }.setNegativeButton("Cancelar", null).setPositiveButton("Salvar") { _, _ ->
                storeShelves(shelves.map { if (it.id == shelf.id) it.copy(members = newMembers) else it })
            }.show()
    }

    private fun confirmRemoveShelf(shelf: Shelf) {
        AlertDialog.Builder(this).setTitle("Excluir coleção?")
            .setMessage("Os jogos continuam instalados e na biblioteca.")
            .setNegativeButton("Cancelar", null).setPositiveButton("Excluir") { _, _ ->
                currentShelf = null
                storeShelves(shelves.filterNot { it.id == shelf.id })
            }.show()
    }

    private fun gameOptions(game: LibraryModel.Entry) {
        val items = listOf(if (game.id in favorites) "Remover dos favoritos" else "Favoritar",
            "Colocar em coleções", "Escolher capa", "Remover capa", "Remover da biblioteca")
        AlertDialog.Builder(this).setTitle(game.label).setItems(items.toTypedArray()) { _, index ->
            when (index) {
                0 -> favorite(game.id)
                1 -> {
                    if (shelves.isEmpty()) {
                        nameShelf(null)
                    } else {
                        val chosen = shelves.map { game.id in it.members }.toBooleanArray()
                        AlertDialog.Builder(this).setTitle("Colocar em coleções")
                            .setMultiChoiceItems(shelves.map { it.name }.toTypedArray(), chosen) { _, i, checked ->
                                chosen[i] = checked
                            }.setNegativeButton("Cancelar", null).setPositiveButton("Salvar") { _, _ ->
                                storeShelves(shelves.mapIndexed { i, shelf ->
                                    shelf.copy(members = if (chosen[i]) shelf.members + game.id else shelf.members - game.id)
                                })
                            }.show()
                    }
                }
                2 -> {
                    pendingCover = game.id
                    try {
                        @Suppress("DEPRECATION")
                        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("image/*"), 701)
                    } catch (_: ActivityNotFoundException) {
                        pendingCover = null
                        toast("Seletor de imagens indisponível.")
                    }
                }
                3 -> covers.remove(game.id) { refresh() }
                4 -> hide(game)
            }
        }.setNegativeButton("Cancelar", null).show()
    }

    @Deprecated("Framework result API, retained to avoid AndroidX dependencies.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 701) return
        val id = pendingCover
        pendingCover = null
        val uri = data?.data
        if (id == null || uri == null || resultCode != RESULT_OK) return
        covers.importImage(id, uri) { ok ->
            toast(if (ok) "Capa salva no aparelho." else "Não consegui ler essa imagem.")
            if (ok) refresh()
        }
    }

    private fun moveController(x: Int, y: Int): Boolean {
        if (visible.isEmpty()) return false
        if (!grid.hasFocus()) {
            if (y <= 0) return false
            grid.requestFocus()
            grid.setSelection(controllerPosition)
            return true
        }
        val selected = grid.selectedItemPosition.takeIf { it in visible.indices } ?: controllerPosition
        val columns = grid.numColumns.coerceAtLeast(1)
        controllerPosition = (selected + y * columns + x).coerceIn(0, visible.lastIndex)
        grid.setSelection(controllerPosition)
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (layout == Layout.CONSOLE && event.action == KeyEvent.ACTION_DOWN && ::grid.isInitialized &&
            !search.hasFocus()) {
            val handled = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> moveController(-1, 0)
                KeyEvent.KEYCODE_DPAD_RIGHT -> moveController(1, 0)
                KeyEvent.KEYCODE_DPAD_UP -> moveController(0, -1)
                KeyEvent.KEYCODE_DPAD_DOWN -> moveController(0, 1)
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (grid.hasFocus() && event.repeatCount == 0) {
                        val position = grid.selectedItemPosition.takeIf { it in visible.indices } ?: controllerPosition
                        visible.getOrNull(position)?.let(::launch) != null
                    } else false
                }
                KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1 -> {
                    val step = if (event.keyCode == KeyEvent.KEYCODE_BUTTON_L1) -1 else 1
                    val values = libraryFilters
                    filter = values[(values.indexOf(filter) + step + values.size) % values.size]
                    refresh()
                    grid.requestFocus()
                    true
                }
                else -> false
            }
            if (handled) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (layout == Layout.CONSOLE && event.action == MotionEvent.ACTION_MOVE &&
            event.isFromSource(InputDevice.SOURCE_JOYSTICK) && ::grid.isInitialized) {
            val x = event.getAxisValue(MotionEvent.AXIS_HAT_X).roundToInt().coerceIn(-1, 1)
            val y = event.getAxisValue(MotionEvent.AXIS_HAT_Y).roundToInt().coerceIn(-1, 1)
            val changed = x != axisX || y != axisY
            axisX = x
            axisY = y
            if (changed && (x != 0 || y != 0)) return moveController(x, y)
        }
        return super.onGenericMotionEvent(event)
    }

    private inner class GameAdapter : BaseAdapter() {
        override fun getCount() = visible.size
        override fun getItem(position: Int) = visible[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = Layout.entries.size
        override fun getItemViewType(position: Int) = layout.ordinal
        override fun getView(position: Int, old: View?, parent: ViewGroup): View =
            ((old as? GameTile)?.takeIf { it.kind == layout } ?: GameTile(layout)).apply { bind(getItem(position)) }
    }

    private inner class GameTile(val kind: Layout) : FrameLayout(this@MainActivity) {
        private val launchArea = LinearLayout(this@MainActivity).apply {
            orientation = if (kind == Layout.LIST) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = if (kind == Layout.LIST) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(8), dp(if (kind == Layout.LIST) 52 else 8), dp(8))
            minimumHeight = dp(if (kind == Layout.LIST) 66 else 90)
        }
        private val coverInset = dp(if (landscape) 17 else 22)
        private val icon = appIcon(11).apply {
            if (kind == Layout.CONSOLE) background = shape(selectedSurface, 11, border)
        }
        private val title = label("", 13, text, true).apply {
            gravity = if (kind == Layout.LIST) Gravity.CENTER_VERTICAL else Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        private var entry: LibraryModel.Entry? = null
        private val star = label("", 18, accent, true).apply { gravity = Gravity.CENTER }
        init {
            addView(launchArea, FrameLayout.LayoutParams(-1, -2))
            launchArea.addView(icon, when (kind) {
                Layout.LIST -> LinearLayout.LayoutParams(dp(42), dp(42))
                Layout.COMPACT -> LinearLayout.LayoutParams(dp(43), dp(43))
                Layout.CONSOLE -> LinearLayout.LayoutParams(-1, dp(if (landscape) 80 else 105))
            })
            launchArea.addView(title, LinearLayout.LayoutParams(if (kind == Layout.LIST) 0 else -1, -2,
                if (kind == Layout.LIST) 1f else 0f).apply {
                if (kind == Layout.LIST) marginStart = dp(12) else topMargin = dp(5)
            })
            if (kind == Layout.CONSOLE) {
                val states = android.graphics.drawable.StateListDrawable()
                states.addState(intArrayOf(android.R.attr.state_selected), shape(selectedSurface, 14, accent))
                states.addState(intArrayOf(), shape(surface, 14, border))
                launchArea.background = states
                launchArea.isDuplicateParentStateEnabled = true
            } else {
                addView(star, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END or
                    (if (kind == Layout.LIST) Gravity.CENTER_VERTICAL else Gravity.TOP)))
                button(star, Color.TRANSPARENT, 12) { entry?.let { favorite(it.id) } }
                button(launchArea, surface, 14, border) { entry?.let { launch(it) } }
                launchArea.setOnLongClickListener { entry?.let { gameOptions(it) } != null }
            }
        }

        fun bind(row: LibraryModel.Entry) {
            entry = row
            if (kind != Layout.CONSOLE || !covers.show(row.id, icon)) {
                if (kind == Layout.CONSOLE) {
                    if (icon.scaleType != ImageView.ScaleType.FIT_CENTER) {
                        icon.tag = null
                        icon.setImageDrawable(null)
                        icon.scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                    if (icon.paddingTop != coverInset) {
                        icon.setPadding(coverInset, coverInset, coverInset, coverInset)
                    }
                }
                loadGameIcon(row.id, icon)
            } else {
                // A completion for the recycled tile's old icon must not overwrite this cover.
                icon.tag = null
            }
            title.text = row.label
            val description = "Abrir " + row.label + ". Toque prolongado para opções."
            if (kind == Layout.CONSOLE) contentDescription = description else launchArea.contentDescription = description
            val pinned = row.id in favorites
            star.text = if (pinned) "★" else "☆"
            star.contentDescription = (if (pinned) "Remover dos favoritos: " else "Favoritar: ") + row.label
        }
    }
}
