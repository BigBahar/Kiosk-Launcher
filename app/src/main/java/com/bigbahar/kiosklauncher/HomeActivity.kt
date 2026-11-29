package com.bigbahar.kiosklauncher

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HomeActivity : Activity() {
    private lateinit var store: Store
    private lateinit var root: FrameLayout
    private lateinit var scroll: SnapScroll
    private lateinit var pages: LinearLayout
    private lateinit var dots: DotsView
    private var overlay: FrameLayout? = null
    private var insetTop = 0; private var insetBottom = 0
    private val ui = Handler(Looper.getMainLooper())

    // ---- palette of the info card
    private val ink = 0xFF14233A.toInt(); private val sub = 0xFF5B6779.toInt()
    private val blue = 0xFF1A5FD8.toInt(); private val cardBg = 0xFFD3E4FF.toInt(); private val rule = 0x33142A4A

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        root = FrameLayout(this).apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
        root.addView(WallpaperView(this), MATCH_PARENT, MATCH_PARENT)
        pages = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scroll = SnapScroll(this).apply { addView(pages, MATCH_PARENT, MATCH_PARENT) }
        root.addView(scroll, MATCH_PARENT, MATCH_PARENT)
        dots = DotsView(this)
        scroll.onPage = { dots.current = it }
        root.addView(dots, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        val info = InfoButton(this).apply {
            contentDescription = "Info"; isClickable = true; setOnClickListener { showInfo() }
        }
        root.addView(info, FrameLayout.LayoutParams(dpi(40f), dpi(40f), Gravity.BOTTOM or Gravity.START).apply { leftMargin = dpi(24f) })
        setContentView(root)
        runCatching { WindowCompat.getInsetsController(window, root).isAppearanceLightStatusBars = false }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, w ->
            val i = w.getInsets(WindowInsetsCompat.Type.systemBars())
            insetTop = i.top; insetBottom = i.bottom
            (dots.layoutParams as FrameLayout.LayoutParams).bottomMargin = insetBottom + dpi(20f)
            (info.layoutParams as FrameLayout.LayoutParams).bottomMargin = insetBottom + dpi(14f)
            dots.requestLayout(); info.requestLayout(); build()
            WindowInsetsCompat.CONSUMED
        }
        runCatching { Updater.schedule(this) }
    }

    override fun onResume() {
        super.onResume()
        build()
        lock()
        val crash = java.io.File(filesDir, "crash.txt")
        if (crash.exists()) showCrash(crash) else if (!store.codeSet) askNewCode(forced = true)
        // Look for an update when the home screen opens, at most once an hour.
        if (store.autoUpdate && System.currentTimeMillis() - store.lastCheck > 3_600_000L)
            Thread { Updater.check(this, store, install = true) }.start()
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        if (i.action == Intent.ACTION_MAIN) { closeOverlay(); scroll.snap(0) }
    }

    @Deprecated("Back is disabled: this is the home screen")
    override fun onBackPressed() { if (overlay != null && store.codeSet) closeOverlay() }

    private fun lock() {
        val am = getSystemService(ActivityManager::class.java)
        try { if (am.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE && getSystemService(android.app.admin.DevicePolicyManager::class.java).isLockTaskPermitted(packageName)) startLockTask() } catch (_: Exception) {}
    }

    // ------------------------------------------------------------------ home screen
    private fun build() {
        val res = Catalog.resolve(this, store).associateBy { it.slot.id }
        pages.removeAllViews()
        Catalog.pages.forEachIndexed { pi, slots ->
            val g = GridPage(this).apply { padTop = insetTop + dpi(12f); padBottom = insetBottom + dpi(64f) }
            for (s in slots) {
                val r = s?.let { res[it.id] }
                g.addView(if (r == null) View(this) else AppCell(this, r.slot.label, r).apply {
                    isClickable = true; contentDescription = r.slot.label; setOnClickListener { launch(r) }
                })
            }
            if (pi == 0) (g.getChildAt(15) as? View)?.let { g.removeViewAt(15); g.addView(deviceLabel()) }
            pages.addView(g, LinearLayout.LayoutParams(resources.displayMetrics.widthPixels.coerceAtLeast(root.width), MATCH_PARENT))
        }
        scroll.post { for (i in 0 until pages.childCount) pages.getChildAt(i).layoutParams.width = scroll.width; pages.requestLayout() }
        dots.count = Catalog.pages.size; dots.current = scroll.page
    }

    private fun deviceLabel(): View = TextView(this).apply {
        val n = Settings.Global.getString(contentResolver, "device_name")?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
        text = n; setTextColor(0xFF3DF28F.toInt()); textSize = 19f; gravity = Gravity.CENTER; maxLines = 1
    }

    private fun launch(r: Resolved) {
        val i = r.info ?: return toast("${r.slot.label} is not installed")
        try { getSystemService(LauncherApps::class.java).startMainActivity(i.componentName, i.user, null, null) }
        catch (e: Exception) { toast("Could not open ${r.slot.label}") }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    private fun showCrash(f: java.io.File) {
        val t = TextView(this).apply { text = f.readText(); setTextColor(ink); textSize = 10f; typeface = Typeface.MONOSPACE }
        val sv = ScrollView(this).apply { addView(t); layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, minOf(resources.displayMetrics.heightPixels * 55 / 100, dpi(380f))) }
        openOverlay(column(title("Kiosk crashed last time"), sv, button("Done") { f.delete(); closeOverlay(); if (!store.codeSet) askNewCode(forced = true) }))
    }

    // ------------------------------------------------------------------ cards
    private fun openOverlay(content: View) {
        closeOverlay()
        val o = FrameLayout(this).apply {
            setBackgroundColor(0x99000000.toInt()); isClickable = true; alpha = 0f
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true
            background = GradientDrawable().apply { cornerRadius = dp(28f); setColor(cardBg) }
            setPadding(dpi(24f), dpi(22f), dpi(24f), dpi(14f)); elevation = dp(12f)
        }
        card.addView(content)
        val w = minOf(dpi(400f), resources.displayMetrics.widthPixels - dpi(48f))
        o.addView(card, FrameLayout.LayoutParams(w, WRAP_CONTENT, Gravity.CENTER))
        root.addView(o, MATCH_PARENT, MATCH_PARENT)
        o.animate().alpha(1f).setDuration(140).start()
        overlay = o
    }

    private fun closeOverlay() { overlay?.let { root.removeView(it) }; overlay = null }

    private fun title(t: String) = TextView(this).apply { text = t; setTextColor(ink); textSize = 19f; typeface = Typeface.DEFAULT_BOLD; setPadding(0, 0, 0, dpi(8f)) }
    private fun divider() = View(this).apply { setBackgroundColor(rule) }.also { it.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 2) }
    private fun note(t: String) = TextView(this).apply { text = t; setTextColor(sub); textSize = 14f; setPadding(0, dpi(8f), 0, dpi(8f)) }

    private fun row(name: String, action: String?, subtitle: String? = null, onClick: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dpi(13f), 0, dpi(13f)); isClickable = true; setOnClickListener { onClick() }
        contentDescription = name
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { text = name; setTextColor(ink); textSize = 16f })
            if (subtitle != null) addView(TextView(context).apply { text = subtitle; setTextColor(sub); textSize = 13f; setPadding(0, dpi(3f), 0, 0) })
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (action != null) addView(TextView(context).apply { text = action; setTextColor(blue); textSize = 16f; typeface = Typeface.DEFAULT_BOLD })
    }

    private fun button(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t; setTextColor(ink); textSize = 16f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setPadding(0, dpi(14f), 0, dpi(10f)); isClickable = true; setOnClickListener { onClick() }; contentDescription = t
    }

    private fun column(vararg v: View) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; v.forEach { addView(it) } }

    private fun scrolled(inner: LinearLayout) = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(inner)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, minOf(resources.displayMetrics.heightPixels * 55 / 100, dpi(380f)))
    }

    // ------------------------------------------------------------------ the info card
    private fun showInfo() {
        val inst = packageManager.getPackageInfo(packageName, 0)
        val date = SimpleDateFormat("yyMMdd", Locale.US).format(Date(inst.firstInstallTime))
        val canUpdate = Updater.installedCode(this) < store.latestCode
        val status = when {
            canUpdate -> "${Updater.installedName(this)} · update ${store.latestName} is waiting"
            store.updateNote.isNotEmpty() -> "${Updater.installedName(this)} · ${store.updateNote}"
            else -> Updater.installedName(this)
        }
        openOverlay(column(
            title("Kiosk"), divider(),
            row("Settings", "View") { gate("Settings") { showSettings() } }, 
            row("Exit Kiosk", "View") { gate("Exit Kiosk") { exitKiosk() } },
            row("Support", "View") { showText("Support", "Need help or a change? Ask whoever set up this tablet. Apps, the exit code and updates can be changed from Settings with the code.") },
            row("Open source", "View") { showText("Open source", "This launcher is built on the Android platform and AndroidX Core (Apache License 2.0). Nothing else is bundled.") },
            divider(),
            row("Version", if (canUpdate) "Install" else null, status) { if (canUpdate) installNow() },
            row("Installed date", null, date) {},
            button("Done") { closeOverlay() }
        ))
    }

    private fun showText(t: String, body: String) = openOverlay(column(title(t), note(body), button("Back") { showInfo() }))

    private fun installNow() {
        toast("Downloading update…")
        Thread { val r = Updater.check(this, store, install = true); ui.post { toast(r.note); showInfo() } }.start()
    }

    // ------------------------------------------------------------------ code entry
    /** Asks for the exit code; runs [then] if right. */
    private fun gate(name: String, then: () -> Unit) {
        keypad(name, "Enter your code", cancellable = true, back = { showInfo() }) { code ->
            when (val a = store.tryCode(code)) {
                is Store.Attempt.Ok -> { then(); null }
                is Store.Attempt.Bad -> "Wrong code"
                is Store.Attempt.Locked -> "Too many tries. Wait ${a.ms / 1000 + 1} s"
            }
        }
    }

    private fun keypad(titleText: String, hint: String, cancellable: Boolean, back: () -> Unit, submit: (String) -> String?) {
        val entry = StringBuilder()
        val shown = TextView(this).apply { textSize = 26f; setTextColor(ink); gravity = Gravity.CENTER; letterSpacing = 0.3f; minHeight = dpi(44f) }
        val msg = TextView(this).apply { textSize = 14f; setTextColor(0xFFB3261E.toInt()); gravity = Gravity.CENTER; minHeight = dpi(22f) }
        fun refresh() { shown.text = "●".repeat(entry.length) }
        fun key(label: String, on: () -> Unit) = TextView(this).apply {
            text = label; textSize = 22f; setTextColor(ink); gravity = Gravity.CENTER; isClickable = true; contentDescription = label
            background = GradientDrawable().apply { cornerRadius = dp(16f); setColor(0x80FFFFFF.toInt()) }
            setOnClickListener { on() }
        }
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val labels = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "OK")
        for (r in 0 until 4) {
            val line = LinearLayout(this)
            for (c in 0 until 3) {
                val l = labels[r * 3 + c]
                line.addView(key(l) {
                    msg.text = ""
                    when (l) {
                        "⌫" -> if (entry.isNotEmpty()) entry.deleteCharAt(entry.length - 1)
                        "OK" -> if (entry.length < 4) msg.text = "Use 4 to 8 digits" else {
                            val err = submit(entry.toString())
                            if (err != null) { msg.text = err; entry.clear() }
                        }
                        else -> if (entry.length < 8) entry.append(l)
                    }
                    refresh()
                }, LinearLayout.LayoutParams(0, dpi(52f), 1f).apply { setMargins(dpi(4f), dpi(4f), dpi(4f), dpi(4f)) })
            }
            grid.addView(line)
        }
        refresh()
        val parts = mutableListOf<View>(title(titleText), note(hint), shown, msg, grid)
        if (cancellable) parts.add(button("Cancel") { back() })
        openOverlay(column(*parts.toTypedArray()))
    }

    private fun askNewCode(forced: Boolean) {
        keypad("Choose an exit code", "4 to 8 digits. Only you should know it.", cancellable = !forced, back = { showSettings() }) { first ->
            keypad("Repeat the code", "Enter it once more", cancellable = false, back = {}) { second ->
                if (first != second) "Codes differ. Start again" .also { ui.post { askNewCode(forced) } }
                else { store.setCode(first); toast("Exit code saved"); closeOverlay(); null }
            }
            null
        }
    }

    // ------------------------------------------------------------------ settings
    private fun showSettings() {
        val update = TextView(this).apply { text = store.updateNote.ifEmpty { "Not checked yet" }; setTextColor(sub); textSize = 13f }
        openOverlay(column(
            title("Settings"), divider(),
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dpi(10f), 0, dpi(10f))
                addView(TextView(context).apply { text = "Update automatically"; setTextColor(ink); textSize = 16f }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(Toggle(context, store.autoUpdate) { store.autoUpdate = it })
            },
            row("Check for updates now", "Check", store.updateNote.ifEmpty { "Version ${Updater.installedName(this)}" }) {
                toast("Checking…")
                Thread { val r = Updater.check(this, store, install = store.autoUpdate); ui.post { toast(r.note); showSettings() } }.start()
            },
            row("Apps on the home screen", "Edit") { showSlots() },
            row("Change exit code", "Change") { askNewCode(forced = false) },
            button("Back") { showInfo() }
        ))
    }

    private fun showSlots() {
        val res = Catalog.resolve(this, store)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        res.forEach { r ->
            list.addView(row(r.slot.label, "Pick", r.info?.label?.toString() ?: "Not found") { pickApp(r.slot) })
        }
        openOverlay(column(title("Apps"), note("Tap Pick to choose which installed app fills a place."), scrolled(list), button("Back") { showSettings() }))
    }

    private fun pickApp(slot: Slot) {
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        list.addView(row("Automatic", null, "Let the launcher find it") { store.setOverride(slot.id, null); build(); showSlots() })
        Catalog.installed(this).sortedBy { it.label.toString().lowercase() }.forEach { a ->
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dpi(8f), 0, dpi(8f)); isClickable = true
                contentDescription = a.label.toString()
                addView(ImageView(context).apply { setImageDrawable(a.getBadgedIcon(0)) }, LinearLayout.LayoutParams(dpi(36f), dpi(36f)))
                addView(TextView(context).apply { text = a.label; setTextColor(ink); textSize = 16f; setPadding(dpi(14f), 0, 0, 0) })
                setOnClickListener { store.setOverride(slot.id, Catalog.encode(this@HomeActivity, a)); build(); showSlots() }
            })
        }
        openOverlay(column(title(slot.label), scrolled(list), button("Back") { showSlots() }))
    }

    // ------------------------------------------------------------------ leaving
    private fun exitKiosk() {
        try { stopLockTask() } catch (_: Exception) {}
        closeOverlay()
        toast("Kiosk off. Choose another home app")
        try { startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
