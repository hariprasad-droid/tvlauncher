package com.hari.tvlauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.TransitionDrawable
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Game-HUD style TV home screen.
 * It only lists installed apps and launches them. It never installs, removes or changes anything.
 */
class MainActivity : Activity() {

    private class AppEntry(
        val label: String,
        val pkg: String,
        val intent: Intent,
        val icon: Drawable,
        val banner: Drawable?,
        val color: Int,
        val category: Int
    )

    private class WpItem(
        val name: String,
        val scene: Wallpapers.Scene?,
        val file: File?,
        val asset: String? = null
    )

    private var unit = 1f
    private fun u(v: Int) = (v * unit).toInt()
    private fun uf(v: Float) = v * unit

    private lateinit var wallpaperView: ImageView
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var topBar: FrameLayout
    private lateinit var picker: LinearLayout
    private lateinit var thumbRow: LinearLayout

    private var wallpapers: List<WpItem> = emptyList()
    private val thumbLabels = ArrayList<TextView>()
    private var savedWp = 0
    private var pickerOpen = false
    private val glass by lazy { GlassMenu(this, unit) }
    private var pickerMode = 0 // 0 = home wallpaper, 1 = screensaver wallpaper
    private lateinit var pickerTitle: TextView
    private var bellDot: View? = null
    private val idleRunnable = Runnable {
        if (!isFinishing && hasWindowFocus() && !pickerOpen) startScreensaver()
    }
    @Volatile private var appSignature = ""
    private var firstTile: View? = null
    private var focusBeforePicker: View? = null
    private val bmpCache = ConcurrentHashMap<Int, Bitmap>()
    private val thumbCache = ConcurrentHashMap<Int, Bitmap>()

    // Background work, so the home screen never freezes while loading
    private val appsExec = Executors.newSingleThreadExecutor()
    private val imgExec = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var cachedApps: List<AppEntry> = emptyList()
    private var renderedKey = ""
    @Volatile private var wpToken = 0
    private var thumbsLoaded = false
    private val thumbImages = ArrayList<ImageView>()
    private var featuredList: List<AppEntry> = emptyList()
    private val colorCache = ConcurrentHashMap<String, Int>()
    private var screenW = 1280
    private val prefs by lazy { getSharedPreferences("launcher", Context.MODE_PRIVATE) }

    private val featuredPkgs = listOf(
        "com.google.android.youtube.tv", "com.google.android.youtube",
        "com.netflix.ninja", "com.netflix.mediaclient",
        "com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient",
        "in.startv.hotstar", "in.startv.hotstar.dplus", "com.jio.jiohotstar",
        "com.sonyliv", "com.google.android.apps.youtube.music",
        "com.google.android.youtube.tvmusic", "com.android.vending"
    )

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dm = resources.displayMetrics
        unit = Math.max(dm.widthPixels, dm.heightPixels) / 1280f
        screenW = Math.max(dm.widthPixels, dm.heightPixels)

        wallpapers = buildWallpaperList()
        val savedName = prefs.getString("wpName", null)
        savedWp = wallpapers.indexOfFirst { it.name == savedName }
        if (savedWp < 0) savedWp = 0

        buildUi()
        updateWallpaperLabel()
        showWallpaper(savedWp, false)
    }

    override fun onResume() {
        super.onResume()
        populateApps(false)
        if (!pickerOpen && currentFocus == null) firstTile?.requestFocus()
        NotiListener.onChange = { updateBellDot() }
        updateBellDot()
        resetIdle()
    }

    override fun onPause() {
        mainHandler.removeCallbacks(idleRunnable)
        NotiListener.onChange = null
        super.onPause()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        resetIdle()
    }

    /** Screensaver starts after N idle minutes on the home screen (0 = never). */
    private fun resetIdle() {
        mainHandler.removeCallbacks(idleRunnable)
        val mins = prefs.getInt("ssMin", 5)
        if (mins > 0) mainHandler.postDelayed(idleRunnable, mins * 60_000L)
    }

    private fun startScreensaver() {
        try {
            startActivity(Intent(this, ScreensaverActivity::class.java))
        } catch (e: Exception) {
            toast("Can't start screensaver")
        }
    }

    override fun onDestroy() {
        appsExec.shutdownNow()
        imgExec.shutdownNow()
        super.onDestroy()
    }

    /** Remote number keys 1-9 open the matching app in the FAVOURITES row. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!pickerOpen && keyCode >= KeyEvent.KEYCODE_1 && keyCode <= KeyEvent.KEYCODE_9) {
            val app = featuredList.getOrNull(keyCode - KeyEvent.KEYCODE_1)
            if (app != null) {
                launchApp(app)
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home button pressed while already on the launcher
        if (pickerOpen) cancelPicker() else goHomeTop()
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        if (pickerOpen) cancelPicker() else goHomeTop()
        // never call super: a launcher must not close itself
    }

    private fun goHomeTop() {
        scroll.smoothScrollTo(0, 0)
        firstTile?.requestFocus()
    }

    // ---------------------------------------------------------------- UI skeleton

    private fun buildUi() {
        val dm = resources.displayMetrics
        val root = FrameLayout(this)

        wallpaperView = ImageView(this)
        wallpaperView.scaleType = ImageView.ScaleType.CENTER_CROP
        root.addView(wallpaperView, match(), match())

        val scrim = View(this)
        scrim.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x88000000.toInt(), 0x00000000, 0x00000000, 0xB8000000.toInt())
        )
        root.addView(scrim, match(), match())

        // App area (lower half of the screen)
        scroll = ScrollView(this)
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.clipChildren = false
        scroll.clipToPadding = false
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.clipChildren = false
        content.setPadding(u(44), u(16), u(44), u(60))
        scroll.addView(content, match(), wrap())
        val scrollLp = FrameLayout.LayoutParams(match(), match())
        scrollLp.topMargin = (dm.heightPixels * 0.50f).toInt()
        root.addView(scroll, scrollLp)

        buildTopBar()
        root.addView(topBar, FrameLayout.LayoutParams(match(), wrap(), Gravity.TOP))

        buildPicker()
        root.addView(picker, FrameLayout.LayoutParams(match(), wrap(), Gravity.BOTTOM))

        setContentView(root)
    }

    private fun match() = ViewGroup.LayoutParams.MATCH_PARENT
    private fun wrap() = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun pill(color: Int, radius: Int = 18): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = u(radius).toFloat()
        return g
    }

    // ---------------------------------------------------------------- top bar

    private lateinit var wallpaperLabel: TextView

    private fun buildTopBar() {
        topBar = FrameLayout(this)
        topBar.setPadding(u(44), u(24), u(44), u(10))

        // ---- left: pills + "WALLPAPER · NAME" line underneath
        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL

        val bars = LinearLayout(this)
        bars.orientation = LinearLayout.HORIZONTAL
        bars.gravity = Gravity.CENTER_VERTICAL

        val main = barGroup()
        main.addView(barItem("SEARCH", R.drawable.ic_search) { search() })
        main.addView(barItem("ASSISTANT", R.drawable.ic_mic) { assistant() })
        main.addView(barItem("INPUTS", R.drawable.ic_tv) { inputsMenu() })
        main.addView(barItem("QUICK", R.drawable.ic_tune) { quickMenu() })
        main.addView(barItem("SETTINGS", R.drawable.ic_settings) { tryStart(Intent(Settings.ACTION_SETTINGS)) })
        bars.addView(main)

        left.addView(bars, LinearLayout.LayoutParams(wrap(), wrap()))

        wallpaperLabel = TextView(this)
        wallpaperLabel.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(11f))
        wallpaperLabel.typeface = Typeface.DEFAULT_BOLD
        wallpaperLabel.letterSpacing = 0.22f
        wallpaperLabel.setTextColor(0x99FFFFFF.toInt())
        wallpaperLabel.setShadowLayer(uf(4f), 0f, uf(1f), 0x99000000.toInt())
        wallpaperLabel.setPadding(u(10), u(14), 0, 0)
        left.addView(wallpaperLabel, LinearLayout.LayoutParams(wrap(), wrap()))

        topBar.addView(left, FrameLayout.LayoutParams(wrap(), wrap(), Gravity.START or Gravity.TOP))

        // ---- right: round buttons, Wi-Fi, clock
        val right = LinearLayout(this)
        right.orientation = LinearLayout.HORIZONTAL
        right.gravity = Gravity.CENTER_VERTICAL

        val bellBox = FrameLayout(this)
        bellBox.clipChildren = false
        bellBox.addView(roundButton(R.drawable.ic_bell, null) { showNotifications() }, FrameLayout.LayoutParams(u(30), u(30)))
        val dot = View(this)
        dot.background = GradientDrawable().also {
            it.shape = GradientDrawable.OVAL
            it.setColor(0xFFFF4D4D.toInt())
            it.setStroke(u(1), Color.WHITE)
        }
        dot.visibility = View.GONE
        bellBox.addView(dot, FrameLayout.LayoutParams(u(9), u(9), Gravity.END or Gravity.TOP))
        bellDot = dot
        right.addView(bellBox, roundLp(0))
        right.addView(roundButton(0, "H") { openAccount() }, roundLp(8))
        right.addView(roundButton(R.drawable.ic_power, null) { powerMenu() }, roundLp(8))

        val wifi = WifiIconView(this, uf(30f), badge = false)
        wifi.setOnClickListener {
            tryStart(Intent(Settings.ACTION_WIFI_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS))
        }
        right.addView(wifi, gapLp(10))

        val clock = TextClock(this)
        clock.format12Hour = "h:mm"
        clock.format24Hour = "H:mm"
        clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(28f))
        clock.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        clock.setTextColor(Color.WHITE)
        clock.setShadowLayer(uf(6f), 0f, uf(1f), 0xAA000000.toInt())
        right.addView(clock, gapLp(8))

        topBar.addView(right, FrameLayout.LayoutParams(wrap(), wrap(), Gravity.END or Gravity.TOP))
    }

    private fun roundLp(left: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(u(30), u(30))
        lp.leftMargin = u(left)
        return lp
    }

    private fun gapLp(left: Int): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(wrap(), wrap())
        lp.leftMargin = u(left)
        return lp
    }

    private fun barGroup(): LinearLayout {
        val g = GlassPanel(this, uf(20f))
        g.orientation = LinearLayout.HORIZONTAL
        g.gravity = Gravity.CENTER_VERTICAL
        g.setPadding(u(5), u(4), u(5), u(4))
        return g
    }

    private fun barItem(label: String, iconRes: Int, action: () -> Unit): TextView {
        val normal = 0xFFE8ECF8.toInt()
        val dark = 0xFF10141F.toInt()
        val t = TextView(this)
        t.text = label
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(12f))
        t.typeface = Typeface.DEFAULT_BOLD
        t.letterSpacing = 0.10f
        t.setTextColor(normal)
        t.gravity = Gravity.CENTER
        t.setPadding(u(13), u(8), u(15), u(8))
        val icon = getDrawable(iconRes)?.mutate()
        if (icon != null) {
            val sz = u(14)
            icon.setBounds(0, 0, sz, sz)
            icon.setTint(normal)
            t.setCompoundDrawables(icon, null, null, null)
            t.compoundDrawablePadding = u(7)
        }
        t.isFocusable = true
        t.isClickable = true
        t.background = pill(Color.TRANSPARENT)
        t.setOnFocusChangeListener { v, focused ->
            val tv = v as TextView
            val c = if (focused) dark else normal
            tv.setTextColor(c)
            icon?.setTint(c)
            tv.background = pill(if (focused) Color.WHITE else Color.TRANSPARENT)
        }
        t.setOnClickListener { action() }
        return t
    }

    /** Small round icon button (or a single letter) like the bell / S / power buttons. */
    private fun roundButton(iconRes: Int, letter: String?, action: () -> Unit): View {
        val size = u(30)
        val normal = 0xFFE8ECF8.toInt()
        val dark = 0xFF10141F.toInt()
        val bgNormal = GradientDrawable().also {
            it.shape = GradientDrawable.OVAL
            it.setColor(0x40FFFFFF)           // frosted
            it.setStroke(Math.max(1, u(1)), 0x66FFFFFF)
        }
        val bgFocus = GradientDrawable().also {
            it.shape = GradientDrawable.OVAL
            it.setColor(Color.WHITE)
        }
        val v: View
        if (letter != null) {
            val t = TextView(this)
            t.text = letter
            t.gravity = Gravity.CENTER
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(13f))
            t.typeface = Typeface.DEFAULT_BOLD
            t.setTextColor(normal)
            t.setOnFocusChangeListener { _, f -> t.setTextColor(if (f) dark else normal) }
            v = t
        } else {
            val img = ImageView(this)
            val d = getDrawable(iconRes)?.mutate()
            d?.setTint(normal)
            img.setImageDrawable(d)
            img.scaleType = ImageView.ScaleType.CENTER_INSIDE
            img.setPadding(u(8), u(8), u(8), u(8))
            img.setOnFocusChangeListener { _, f -> d?.setTint(if (f) dark else normal) }
            v = img
        }
        v.layoutParams = LinearLayout.LayoutParams(size, size)
        v.minimumWidth = size
        v.minimumHeight = size
        v.background = bgNormal
        v.isFocusable = true
        v.isClickable = true
        val prev = v.onFocusChangeListener
        v.setOnFocusChangeListener { view, f ->
            prev?.onFocusChange(view, f)
            view.background = if (f) bgFocus else bgNormal
        }
        v.setOnClickListener { action() }
        return v
    }

    /** Power button: start the screensaver (screen dims), or explain the remote's power key. */
    private fun powerMenu() {
        glass.show("Power", listOf(
            GlassMenu.Item("Screensaver") { startScreensaver() },
            GlassMenu.Item("Turn off TV") { toast("Press the power button on the remote to turn off") },
            GlassMenu.Item("Cancel") { }
        ))
    }

    /** H button: Google account / accounts settings. */
    private fun openAccount() {
        tryStart(
            Intent(Settings.ACTION_SYNC_SETTINGS),
            Intent("android.settings.ADD_ACCOUNT_SETTINGS"),
            Intent(Settings.ACTION_SETTINGS)
        )
    }

    private fun updateBellDot() {
        val n = if (NotiListener.isGranted(this)) NotiListener.current().size else 0
        bellDot?.visibility = if (n > 0) View.VISIBLE else View.GONE
    }

    /** Bell: list notifications; first time, asks you to allow notification access. */
    private fun showNotifications() {
        if (!NotiListener.isGranted(this)) {
            glass.show("Notifications", listOf(
                GlassMenu.Item("Open settings") {
                    tryStart(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
                },
                GlassMenu.Item("Cancel") { }
            ), message = "To show notifications here, turn on \"TV Launcher notifications\" on the next screen.")
            return
        }
        val list = NotiListener.current()
        if (list.isEmpty()) {
            toast("No new notifications")
            return
        }
        val pm = packageManager
        val rows = list.map { sbn ->
            val app = try {
                pm.getApplicationLabel(pm.getApplicationInfo(sbn.packageName, 0)).toString()
            } catch (e: Exception) {
                sbn.packageName
            }
            val ex = sbn.notification.extras
            val title = ex?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() ?: ""
            val text = ex?.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString() ?: ""
            listOf(app, title, text).filter { it.isNotBlank() }.joinToString("  ·  ")
        }
        val items = ArrayList<GlassMenu.Item>()
        rows.forEachIndexed { i, label ->
            items.add(GlassMenu.Item(label) {
                try {
                    list[i].notification.contentIntent?.send()
                } catch (e: Exception) {
                    toast("Can't open that notification")
                }
            })
        }
        items.add(GlassMenu.Item("Clear all") {
            try { NotiListener.instance?.cancelAllNotifications() } catch (e: Exception) { }
            mainHandler.postDelayed({ updateBellDot() }, 500)
        })
        items.add(GlassMenu.Item("Close") { })
        glass.show("Notifications (${list.size})", items)
    }

    /** QUICK: wallpapers + screensaver options. */
    private fun quickMenu() {
        val slide = prefs.getBoolean("ssSlide", true)
        val mins = prefs.getInt("ssMin", 5)
        val ssName = if (slide) "Slideshow" else (prefs.getString("ssWpName", null) ?: "Slideshow")
        glass.show("Quick", listOf(
            GlassMenu.Item("Home wallpaper  ·  " + (wallpapers.getOrNull(savedWp)?.name ?: "")) { openPicker(0) },
            GlassMenu.Item("Screensaver wallpaper  ·  $ssName") { openPicker(1) },
            GlassMenu.Item(if (slide) "Screensaver slideshow: ON" else "Screensaver slideshow: OFF") {
                prefs.edit().putBoolean("ssSlide", !slide).apply()
                toast(if (!slide) "Slideshow on" else "Slideshow off")
            },
            GlassMenu.Item("Start screensaver after: " + (if (mins == 0) "Never" else "$mins min")) { chooseIdleTime() },
            GlassMenu.Item("Start screensaver now") { startScreensaver() }
        ))
    }

    private fun chooseIdleTime() {
        val values = intArrayOf(1, 3, 5, 10, 15, 30, 0)
        val cur = values.indexOf(prefs.getInt("ssMin", 5)).coerceAtLeast(0)
        val items = values.mapIndexed { i, v ->
            GlassMenu.Item(if (v == 0) "Never" else "$v minutes", checked = i == cur) {
                prefs.edit().putInt("ssMin", v).apply()
                resetIdle()
            }
        }
        glass.show("Start screensaver after", items, focusIndex = cur)
    }

    private fun tryStartQuiet(i: Intent): Boolean = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(i)
        true
    } catch (e: Exception) {
        false
    }

    private fun updateWallpaperLabel() {
        if (::wallpaperLabel.isInitialized && savedWp in wallpapers.indices) {
            wallpaperLabel.text = "WALLPAPER  ·  " + wallpapers[savedWp].name.uppercase()
        }
    }

    // ---------------------------------------------------------------- top bar actions

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun tryStart(vararg intents: Intent): Boolean {
        for (i in intents) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
                return true
            } catch (e: Exception) {
                // try the next one
            }
        }
        toast("Not available on this TV")
        return false
    }

    private fun search() = tryStart(
        Intent("android.search.action.GLOBAL_SEARCH"),
        Intent(Intent.ACTION_SEARCH_LONG_PRESS)
    )

    private fun assistant() = tryStart(
        Intent(Intent.ACTION_VOICE_COMMAND),
        Intent(Intent.ACTION_ASSIST)
    )

    /**
     * Switch straight to a TV source, e.g. the 2nd HDMI port.
     * Finds the port by its label first ("HDMI 2", "HDMI2"), then by order among inputs of that type.
     */
    private fun openSource(type: Int, number: Int, name: String) {
        try {
            val tm = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
            if (tm == null) {
                toast("Inputs not available")
                return
            }
            val all = tm.tvInputList.filter { it.isPassthroughInput }
            val ofType = all.filter { it.type == type }
            val key = name.replace(" ", "").lowercase()
            val byLabel = all.firstOrNull {
                it.loadLabel(this).toString().replace(" ", "").lowercase() == key
            }
            val target = byLabel ?: ofType.getOrNull(number - 1)
            if (target == null) {
                toast("$name not found on this TV")
                showAllInputs()
                return
            }
            val uri = TvContract.buildChannelUriForPassthroughInput(target.id)
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast("Can't open $name")
        }
    }

    /** INPUTS: HDMI 1, HDMI 2, AV, VGA, plus the TV's full input list. */
    private fun inputsMenu() {
        glass.show("Inputs", listOf(
            GlassMenu.Item("HDMI 1") { openSource(TvInputInfo.TYPE_HDMI, 1, "HDMI 1") },
            GlassMenu.Item("HDMI 2") { openSource(TvInputInfo.TYPE_HDMI, 2, "HDMI 2") },
            GlassMenu.Item("AV") { openSource(TvInputInfo.TYPE_COMPOSITE, 1, "AV") },
            GlassMenu.Item("VGA") { openSource(TvInputInfo.TYPE_VGA, 1, "VGA") },
            GlassMenu.Item("All inputs…") { showAllInputs() }
        ))
    }

    private fun showAllInputs() {
        try {
            val tm = getSystemService(Context.TV_INPUT_SERVICE) as TvInputManager
            val list = tm.tvInputList.filter { it.isPassthroughInput }
            if (list.isEmpty()) {
                toast("No inputs found")
                return
            }
            val items = list.map { info ->
                GlassMenu.Item(info.loadLabel(this).toString()) {
                    try {
                        val uri = TvContract.buildChannelUriForPassthroughInput(info.id)
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                    } catch (e: Exception) {
                        toast("Can't open that input")
                    }
                }
            }
            glass.show("All inputs", items)
        } catch (e: Exception) {
            toast("Inputs not available")
        }
    }

    // ---------------------------------------------------------------- apps

    private fun loadApps(): List<AppEntry> {
        val pm = packageManager
        val seen = HashSet<String>()
        val out = ArrayList<AppEntry>()
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val query = Intent(Intent.ACTION_MAIN).addCategory(cat)
            val found = try {
                pm.queryIntentActivities(query, 0)
            } catch (e: Exception) {
                emptyList()
            }
            for (ri in found) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName
                if (pkg == packageName || !seen.add(pkg)) continue
                val launch = Intent(Intent.ACTION_MAIN)
                    .addCategory(cat)
                    .setClassName(pkg, ai.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                val label = ri.loadLabel(pm)?.toString() ?: pkg
                val icon = try { ri.loadIcon(pm) } catch (e: Exception) { ColorDrawable(0xFF2A3350.toInt()) }
                val banner = try { ai.loadBanner(pm) ?: ai.applicationInfo.loadBanner(pm) } catch (e: Exception) { null }
                val appCat = if (Build.VERSION.SDK_INT >= 26) ai.applicationInfo.category else -1
                val color = colorCache.getOrPut(pkg) { dominant(icon) }
                out.add(AppEntry(label, pkg, launch, icon, banner, color, appCat))
            }
        }
        return out
    }

    private fun featuredIndex(pkg: String) = featuredPkgs.indexOf(pkg)

    private fun isMusic(a: AppEntry): Boolean {
        val k = (a.pkg + " " + a.label).lowercase()
        val byCat = Build.VERSION.SDK_INT >= 26 && a.category == ApplicationInfo.CATEGORY_AUDIO
        return byCat || k.contains("music") || k.contains("audio") || k.contains("spotify") ||
            k.contains("vlc") || k.contains("gaana") || k.contains("wynk") || k.contains("saavn")
    }

    private fun isGame(a: AppEntry): Boolean {
        val k = (a.pkg + " " + a.label).lowercase()
        val byCat = Build.VERSION.SDK_INT >= 26 && a.category == ApplicationInfo.CATEGORY_GAME
        return byCat || k.contains("game")
    }

    /** Other home-screen apps (e.g. the TV's own TvOsLauncher) are never shown as tiles. */
    private fun homePkgs(): Set<String> = try {
        packageManager.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0
        ).mapNotNull { it.activityInfo?.packageName }.toSet()
    } catch (e: Exception) {
        emptySet()
    }

    /** Cheap check of which apps are installed (no icons), used to skip reloading. */
    private fun quickSignature(): String {
        val pm = packageManager
        val seen = LinkedHashSet<String>()
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
            val found = try {
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0)
            } catch (e: Exception) {
                emptyList()
            }
            for (ri in found) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg != packageName) seen.add(pkg)
            }
        }
        return seen.joinToString("|")
    }

    private fun recentPkgs(): List<String> =
        (prefs.getString("recent", "") ?: "").split(",").filter { it.isNotEmpty() }

    private fun recordLaunch(pkg: String) {
        if (pkg in homePkgs()) return
        val list = recentPkgs().toMutableList()
        list.remove(pkg)
        list.add(0, pkg)
        prefs.edit().putString("recent", list.take(8).joinToString(",")).apply()
    }

    private fun launchApp(app: AppEntry) {
        try {
            startActivity(app.intent)
            recordLaunch(app.pkg)
        } catch (e: Exception) {
            toast("Can't open ${app.label}")
        }
    }

    /** Loads apps off the main thread; only rebuilds tiles when something actually changed. */
    private fun populateApps(force: Boolean) {
        appsExec.execute {
            val sig = try { quickSignature() } catch (e: Exception) { "" }
            val fresh = if (force || sig != appSignature || cachedApps.isEmpty()) loadApps() else null
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (fresh != null) {
                    cachedApps = fresh
                    appSignature = sig
                }
                val key = appSignature
                if (fresh != null || force || key != renderedKey) {
                    renderedKey = key
                    renderApps(cachedApps)
                }
            }
        }
    }

    private fun renderApps(apps: List<AppEntry>) {
        content.removeAllViews()
        firstTile = null

        val featured = apps.filter { featuredIndex(it.pkg) >= 0 }.sortedBy { featuredIndex(it.pkg) }
        featuredList = featured
        val featuredSet = featured.map { it.pkg }.toSet()
        val rest = apps.filter { it.pkg !in featuredSet }.sortedBy { it.label.lowercase() }
        val music = rest.filter { isMusic(it) }
        val games = rest.filter { !isMusic(it) && isGame(it) }
        val tools = rest.filter { !isMusic(it) && !isGame(it) }

        addSection(null, featured)
        addSection("MUSIC & AUDIO", music)
        addSection("GAMES", games)
        addSection("TOOLS & MORE", tools)

        scroll.scrollTo(0, 0)
        if (!pickerOpen) firstTile?.requestFocus()
    }

    private fun addSection(title: String?, list: List<AppEntry>) {
        if (list.isEmpty()) return
        if (title != null) {
            val h = TextView(this)
            h.text = title
            h.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(13f))
            h.typeface = Typeface.DEFAULT_BOLD
            h.letterSpacing = 0.16f
            h.setTextColor(0xE6FFFFFF.toInt())
            h.setShadowLayer(uf(5f), 0f, uf(1f), 0xCC000000.toInt())
            h.setPadding(u(6), u(18), 0, u(2))
            content.addView(h)
        }
        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.overScrollMode = View.OVER_SCROLL_NEVER
        hs.clipChildren = false
        hs.clipToPadding = false
        hs.setPadding(u(4), u(14), u(4), u(14))
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.clipChildren = false
        for (a in list) {
            val tile = makeTile(a)
            if (firstTile == null) firstTile = tile
            row.addView(tile)
        }
        hs.addView(row, wrap(), wrap())
        content.addView(hs, match(), wrap())
    }

    private fun makeTile(app: AppEntry): View {
        val w = u(198)
        val h = u(111)
        val radius = u(12).toFloat()

        val tile = FrameLayout(this)
        val lp = LinearLayout.LayoutParams(w, h)
        lp.rightMargin = u(16)
        tile.layoutParams = lp
        tile.background = GradientDrawable().also {
            it.setColor(app.color)
            it.cornerRadius = radius
        }
        tile.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        tile.clipToOutline = true

        if (app.banner != null) {
            val img = ImageView(this)
            img.scaleType = ImageView.ScaleType.FIT_XY
            img.setImageDrawable(app.banner)
            tile.addView(img, w, h)
        } else {
            val img = ImageView(this)
            img.scaleType = ImageView.ScaleType.FIT_CENTER
            img.setImageDrawable(app.icon)
            val ilp = FrameLayout.LayoutParams(u(58), u(58), Gravity.CENTER_HORIZONTAL or Gravity.TOP)
            ilp.topMargin = u(14)
            tile.addView(img, ilp)

            val name = TextView(this)
            name.text = app.label
            name.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(13f))
            name.setTextColor(Color.WHITE)
            name.typeface = Typeface.DEFAULT_BOLD
            name.gravity = Gravity.CENTER
            name.maxLines = 1
            name.ellipsize = android.text.TextUtils.TruncateAt.END
            name.setPadding(u(8), 0, u(8), u(10))
            tile.addView(name, FrameLayout.LayoutParams(match(), wrap(), Gravity.BOTTOM))
        }

        // Focus ring
        val ring = View(this)
        ring.background = GradientDrawable().also {
            it.setColor(Color.TRANSPARENT)
            it.setStroke(u(3), Color.WHITE)
            it.cornerRadius = radius
        }
        ring.alpha = 0f
        tile.addView(ring, w, h)

        tile.isFocusable = true
        tile.isClickable = true
        tile.setOnFocusChangeListener { v, focused ->
            val s = if (focused) 1.12f else 1f
            v.animate().scaleX(s).scaleY(s).setDuration(120).start()
            ring.alpha = if (focused) 1f else 0f
        }
        tile.setOnClickListener { launchApp(app) }
        return tile
    }

    private fun dominant(d: Drawable): Int {
        return try {
            val size = 12
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            d.setBounds(0, 0, size, size)
            d.draw(c)
            var r = 0L
            var g = 0L
            var bl = 0L
            var n = 0
            for (y in 0 until size) for (x in 0 until size) {
                val px = b.getPixel(x, y)
                if (Color.alpha(px) > 128) {
                    r += Color.red(px)
                    g += Color.green(px)
                    bl += Color.blue(px)
                    n++
                }
            }
            if (n == 0) {
                0xFF2A3350.toInt()
            } else {
                val hsv = FloatArray(3)
                Color.RGBToHSV((r / n).toInt(), (g / n).toInt(), (bl / n).toInt(), hsv)
                hsv[2] = hsv[2].coerceIn(0.30f, 0.62f)
                Color.HSVToColor(hsv)
            }
        } catch (e: Exception) {
            0xFF2A3350.toInt()
        }
    }

    // ---------------------------------------------------------------- wallpapers

    private fun buildWallpaperList(): List<WpItem> {
        val list = ArrayList<WpItem>()
        // Wallpapers bundled in the app (assets/wallpapers), shown first.
        // File names look like "01_The Witcher 3.jpg": the number sets the order, the rest is the label.
        try {
            assets.list("wallpapers")?.sorted()?.forEach { fname ->
                val n = fname.lowercase()
                if (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")) {
                    val label = fname.substringBeforeLast('.').replace(Regex("^\\d+_"), "")
                    list.add(WpItem(label, null, null, "wallpapers/$fname"))
                }
            }
        } catch (e: Exception) {
            // no bundled wallpapers
        }
        for (s in Wallpapers.scenes) list.add(WpItem(s.name, s, null))
        try {
            val dir = getExternalFilesDir("wallpapers")
            dir?.mkdirs()
            val files = dir?.listFiles { f ->
                val n = f.name.lowercase()
                n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")
            }
            files?.sortedBy { it.name }?.forEach { list.add(WpItem(it.nameWithoutExtension, null, it)) }
        } catch (e: Exception) {
            // custom wallpapers are optional
        }
        return list
    }

    private fun decodeFile(f: File, targetW: Int): Bitmap? {
        return try {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeFile(f.absolutePath, o)
            var sample = 1
            while (o.outWidth / (sample * 2) >= targetW) sample *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = sample
            o2.inPreferredConfig = Bitmap.Config.RGB_565
            BitmapFactory.decodeFile(f.absolutePath, o2)
        } catch (e: Exception) {
            null
        }
    }

    private fun decodeAsset(path: String, targetW: Int): Bitmap? {
        return try {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            assets.open(path).use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (o.outWidth / (sample * 2) >= targetW) sample *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = sample
            o2.inPreferredConfig = Bitmap.Config.RGB_565
            assets.open(path).use { BitmapFactory.decodeStream(it, null, o2) }
        } catch (e: Exception) {
            null
        }
    }

    private fun wallpaperBitmap(i: Int): Bitmap {
        bmpCache[i]?.let { return it }
        if (bmpCache.size > 3) bmpCache.clear()
        val wp = wallpapers[i]
        val bmp = when {
            wp.asset != null -> decodeAsset(wp.asset, screenW)
            wp.scene != null -> Wallpapers.render(wp.scene, 1280, 720)
            wp.file != null -> decodeFile(wp.file, screenW)
            else -> null
        } ?: Wallpapers.render(Wallpapers.scenes[0], 1280, 720)
        bmpCache[i] = bmp
        return bmp
    }

    private fun thumbBitmap(i: Int): Bitmap {
        thumbCache[i]?.let { return it }
        val wp = wallpapers[i]
        val bmp = when {
            wp.asset != null -> decodeAsset(wp.asset, 400)
            wp.scene != null -> Wallpapers.render(wp.scene, 320, 180)
            wp.file != null -> decodeFile(wp.file, 400)
            else -> null
        } ?: Wallpapers.render(Wallpapers.scenes[0], 320, 180)
        thumbCache[i] = bmp
        return bmp
    }

    /** Decodes wallpapers in the background; drops stale results when scrolling quickly. */
    private fun showWallpaper(i: Int, animate: Boolean) {
        val token = ++wpToken
        val cached = bmpCache[i]
        if (cached != null) {
            applyWallpaper(cached, animate)
            return
        }
        imgExec.execute {
            if (token != wpToken) return@execute
            val bmp = wallpaperBitmap(i)
            mainHandler.post {
                if (token == wpToken && !isDestroyed) applyWallpaper(bmp, animate)
            }
        }
    }

    private fun applyWallpaper(bmp: Bitmap, animate: Boolean) {
        GlassBackdrop.update(bmp)
        val newD = BitmapDrawable(resources, bmp)
        val old = wallpaperView.drawable
        if (!animate || old == null) {
            wallpaperView.setImageDrawable(newD)
        } else {
            val td = TransitionDrawable(arrayOf(old, newD))
            td.isCrossFadeEnabled = true
            wallpaperView.setImageDrawable(td)
            td.startTransition(240)
        }
    }

    // ---------------------------------------------------------------- wallpaper picker

    private fun buildPicker() {
        picker = LinearLayout(this)
        picker.orientation = LinearLayout.VERTICAL
        picker.visibility = View.GONE
        picker.setPadding(u(44), u(60), u(44), u(30))
        picker.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x00000000, 0xD0000000.toInt())
        )

        val title = TextView(this)
        pickerTitle = title
        title.text = "WALLPAPER"
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(34f))
        title.setTypeface(Typeface.DEFAULT_BOLD, Typeface.ITALIC)
        title.letterSpacing = 0.04f
        title.setTextColor(Color.WHITE)
        title.setShadowLayer(uf(8f), 0f, uf(2f), 0xCC000000.toInt())
        picker.addView(title)

        val hint = TextView(this)
        hint.text = "Move to preview  ·  OK to set  ·  Back to cancel"
        hint.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(13f))
        hint.setTextColor(0xDDFFFFFF.toInt())
        hint.setShadowLayer(uf(5f), 0f, uf(1f), 0xCC000000.toInt())
        picker.addView(hint)

        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.clipChildren = false
        hs.clipToPadding = false
        hs.setPadding(u(4), u(18), u(4), u(10))
        thumbRow = LinearLayout(this)
        thumbRow.orientation = LinearLayout.HORIZONTAL
        thumbRow.clipChildren = false
        hs.addView(thumbRow, wrap(), wrap())
        picker.addView(hs, match(), wrap())

        buildThumbs()
    }

    private fun buildThumbs() {
        thumbRow.removeAllViews()
        thumbLabels.clear()
        thumbImages.clear()
        thumbsLoaded = false
        val tw = u(200)
        val th = u(112)
        val radius = u(10).toFloat()

        wallpapers.forEachIndexed { i, wp ->
            val cell = LinearLayout(this)
            cell.orientation = LinearLayout.VERTICAL
            val clp = LinearLayout.LayoutParams(tw, wrap())
            clp.rightMargin = u(16)
            cell.layoutParams = clp

            val frame = FrameLayout(this)
            frame.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
                }
            }
            frame.clipToOutline = true
            val img = ImageView(this)
            img.scaleType = ImageView.ScaleType.CENTER_CROP
            img.setBackgroundColor(0xFF1C2235.toInt()) // placeholder until the thumbnail loads
            thumbImages.add(img)
            frame.addView(img, tw, th)
            val ring = View(this)
            ring.background = GradientDrawable().also {
                it.setColor(Color.TRANSPARENT)
                it.setStroke(u(3), Color.WHITE)
                it.cornerRadius = radius
            }
            ring.alpha = 0f
            frame.addView(ring, tw, th)
            cell.addView(frame, tw, th)

            val label = TextView(this)
            label.text = wp.name
            label.setTextSize(TypedValue.COMPLEX_UNIT_PX, uf(12f))
            label.setTextColor(0xE6FFFFFF.toInt())
            label.gravity = Gravity.CENTER
            label.maxLines = 1
            label.setPadding(0, u(6), 0, 0)
            cell.addView(label)
            thumbLabels.add(label)

            cell.isFocusable = true
            cell.isClickable = true
            cell.setOnFocusChangeListener { v, focused ->
                val s = if (focused) 1.1f else 1f
                v.animate().scaleX(s).scaleY(s).setDuration(130).start()
                ring.animate().alpha(if (focused) 1f else 0f).setDuration(130).start()
                if (focused && pickerOpen) showWallpaper(i, true)
            }
            cell.setOnClickListener { saveWallpaper(i) }
            thumbRow.addView(cell)
        }
        updateThumbLabels()
    }

    private fun updateThumbLabels() {
        wallpapers.forEachIndexed { i, wp ->
            if (i < thumbLabels.size) {
                thumbLabels[i].text = if (i == selectedForMode()) wp.name + "  ✓" else wp.name
            }
        }
    }

    private fun selectedForMode(): Int =
        if (pickerMode == 0) savedWp
        else if (prefs.getBoolean("ssSlide", true)) -1
        else wallpapers.indexOfFirst { it.name == prefs.getString("ssWpName", null) }

    private fun openPicker(mode: Int = 0) {
        if (pickerOpen) return
        pickerMode = mode
        pickerTitle.text = if (mode == 0) "WALLPAPER" else "SCREENSAVER"
        updateThumbLabels()
        pickerOpen = true
        focusBeforePicker = currentFocus
        scroll.visibility = View.GONE
        topBar.visibility = View.INVISIBLE
        picker.visibility = View.VISIBLE
        loadThumbs()
        val target = thumbRow.getChildAt(selectedForMode().coerceAtLeast(0))
        target?.requestFocus()
    }

    /** Thumbnails load only the first time the picker opens, not at startup. */
    private fun loadThumbs() {
        if (thumbsLoaded) return
        thumbsLoaded = true
        for (i in wallpapers.indices) {
            imgExec.execute {
                val b = thumbBitmap(i)
                mainHandler.post { thumbImages.getOrNull(i)?.setImageBitmap(b) }
            }
        }
    }

    private fun closePicker() {
        pickerOpen = false
        picker.visibility = View.GONE
        scroll.visibility = View.VISIBLE
        topBar.visibility = View.VISIBLE
        val back = focusBeforePicker
        if (back != null && back.isAttachedToWindow) back.requestFocus() else firstTile?.requestFocus()
    }

    private fun cancelPicker() {
        showWallpaper(savedWp, true)
        closePicker()
    }

    private fun saveWallpaper(i: Int) {
        if (pickerMode == 1) {
            prefs.edit().putString("ssWpName", wallpapers[i].name).putBoolean("ssSlide", false).apply()
            updateThumbLabels()
            showWallpaper(savedWp, true) // home keeps its own wallpaper
            toast("Screensaver: ${wallpapers[i].name}")
            closePicker()
            return
        }
        savedWp = i
        prefs.edit().putString("wpName", wallpapers[i].name).apply()
        updateThumbLabels()
        updateWallpaperLabel()
        showWallpaper(i, false)
        toast("${wallpapers[i].name} set")
        closePicker()
    }
}
