package com.bigbahar.kiosklauncher

import android.app.Activity
import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.view.MotionEvent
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
import com.rosan.dhizuku.api.Dhizuku
import com.rosan.dhizuku.api.DhizukuRequestPermissionListener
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
        Guard.unlocked = false
        val fromHomeButton = intent.hasCategory(Intent.CATEGORY_HOME)
        if (!fromHomeButton) store.released = false          // opened from its own icon: take over again
        if (fromHomeButton && store.released) { forwardHome(); finish(); return }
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
        if (isFinishing) return
        build()
        lock()
        val crash = java.io.File(filesDir, "crash.txt")
        if (crash.exists()) showCrash(crash) else if (!store.codeSet) askNewCode(forced = true) else { requestHome(); askGuard() }
        // Look for an update when the home screen opens, at most once an hour.
        if (store.autoUpdate && System.currentTimeMillis() - store.lastCheck > 3_600_000L)
            Thread { Updater.check(this, store, install = true) }.start()
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i)
        if (i.hasCategory(Intent.CATEGORY_HOME)) {
            if (store.released) { forwardHome(); finish(); return }
            closeOverlay(); scroll.snap(0)
        } else { store.released = false; askedRole = false; rootTried = false; requestHome() }
    }

    @Deprecated("Back is disabled: this is the home screen")
    override fun onBackPressed() { if (overlay != null && store.codeSet) closeOverlay() }

    private fun lock() {
        if (store.released) return
        Lockdown.start(this)
        if (store.useRoot && store.codeSet && !Lockdown.active(this)) Root.io.execute {
            if (!store.released && store.useRoot) Root.lock(applicationContext)
            ui.post { rootTried = true; if (!isFinishing) requestHome() }
        }
    }

    /** Root makes this the home app without a dialog, so ask only after it had its chance. */
    private var rootTried = false

    /** Android refuses to lock before the window has focus, so onResume alone can miss. */
    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has) lock() }

    // ------------------------------------------------------------------ home screen
    private fun build() {
        val res = Catalog.resolve(this, store).associateBy { it.slot.id }
        pages.removeAllViews()
        val layout = Catalog.layout(store)
        layout.forEachIndexed { pi, slots ->
            val g = GridPage(this).apply { padTop = cornerH(); padBottom = insetBottom + dpi(64f) }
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
        dots.count = layout.size; dots.current = scroll.page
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
        removeOverlay()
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

    private fun removeOverlay() { overlay?.let { root.removeView(it) }; overlay = null }

    /** Back to the home screen, locked again. */
    private fun closeOverlay() { removeOverlay(); if (Guard.unlocked) { Guard.unlocked = false; Lockdown.apply(this) } }

    private fun title(t: String) = TextView(this).apply { text = t; setTextColor(ink); textSize = 19f; typeface = Typeface.DEFAULT_BOLD; setPadding(0, 0, 0, dpi(8f)) }
    private fun divider() = View(this).apply { setBackgroundColor(rule) }.also { it.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 2) }
    private fun note(t: String) = TextView(this).apply { text = t; setTextColor(sub); textSize = 14f; setPadding(0, dpi(8f), 0, dpi(8f)) }

    private fun row(name: String, action: String?, subtitle: String? = null, onClick: () -> Unit): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dpi(13f), 0, dpi(13f)); isClickable = true; setOnClickListener { onClick() }
        contentDescription = listOfNotNull(name, subtitle, action).joinToString(", ")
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
            row("Support", "View") { showText("Support", "Need help or a change? Ask whoever set up this tablet.") },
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
    private fun keypad(titleText: String, hint: String, cancellable: Boolean, back: () -> Unit, extra: List<View> = emptyList(), submit: (String) -> String?) {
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
        parts.addAll(extra)
        if (cancellable) parts.add(button("Cancel") { back() })
        openOverlay(column(*parts.toTypedArray()))
    }

    private fun askNewCode(forced: Boolean) {
        keypad("Choose an exit code", "4 to 8 digits. Only you should know it.", cancellable = !forced, back = { showAdmin() }) { first ->
            keypad("Repeat the code", "Enter it once more", cancellable = false, back = {}) { second ->
                if (first != second) "Codes differ. Start again" .also { ui.post { askNewCode(forced) } }
                else { store.setCode(first); toast("Exit code saved. To unlock later, tap 5 times within 2 seconds in the top-right corner"); closeOverlay(); requestHome(); askGuard(); null }
            }
            null
        }
    }

    // ------------------------------------------------------------------ after the code
    private fun showUnlocked() {
        Guard.unlocked = true
        Lockdown.apply(this)
        openOverlay(column(
            title("Unlocked"), divider(),
            row("Exit Kiosk", "Exit", "Go back to the tablet's normal home screen") { exitKiosk() },
            row("Settings", "View", "Wi-Fi, Bluetooth, display and sound") { showSettings() },
            row("Kiosk setup", "View", "Apps, updates, blocking and the exit code") { showAdmin() },
            divider(),
            button("Lock again") { closeOverlay() }
        ))
    }

    private var askedGuard = false

    /** Blocking needs one switch in Accessibility that only a person (or adb) can turn on. Ask once per start. */
    private fun askGuard() {
        if (askedGuard || Guard.enabled(this) || store.useRoot || Lockdown.active(this)) return
        askedGuard = true
        showGuardHelp("Not now") { closeOverlay() }
    }

    private fun showGuardHelp(cancel: String = "Back", back: () -> Unit) {
        val ways = mutableListOf<View>(title(if (store.useRoot || Guard.enabled(this)) "Blocking" else "Turn on blocking"), note("Keeps notifications, the quick panel, recent apps and Settings closed until you enter the code. One of these is enough."), divider())
        if (Lockdown.dhizukuReady(this)) ways += row("Dhizuku", "Allow", "Best when it is on the tablet") { askDhizuku(back) }
        ways += if (store.useRoot) row("Root", "Turn off", if (Root.active) "On" else "Off: no root right now. The Kiosk tries again by itself") { stopRoot(back) }
            else row("Root", "Turn on", "For a rooted tablet (KernelSU, Magisk, APatch). Temporary root works too") { askRoot(back) }
        ways += row("Accessibility", "Show steps", "No root needed. Things can flash before closing") { showAccessibilityHelp { showGuardHelp(cancel, back) } }
        ways += button(cancel) { back() }
        openOverlay(column(*ways.toTypedArray()))
    }

    private var askingRoot = false

    private fun askRoot(back: () -> Unit) {
        if (askingRoot) return toast("Still waiting for the root app")
        askingRoot = true; toast("Asking for root…")
        Root.io.execute {
            val ok = Root.lock(applicationContext, force = true)
            if (ok) store.useRoot = true
            ui.post {
                askingRoot = false
                if (ok) { toast("Blocking is on"); back() }
                else Toast.makeText(this, "No root. Allow Kiosk in the KernelSU, Magisk or APatch app, then try again", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun stopRoot(back: () -> Unit) {
        store.useRoot = false
        Root.io.execute {
            val ok = Root.release(null)
            ui.post { toast(if (ok) "Root is off" + (if (Guard.enabled(this)) ". Accessibility still blocks" else "") else "Root is gone. Restart the tablet to finish"); back() }
        }
    }

    private fun askDhizuku(back: () -> Unit) {
        try {
            Dhizuku.requestPermission(object : DhizukuRequestPermissionListener() {
                override fun onRequestPermission(grantResult: Int) {
                    ui.post {
                        if (grantResult != PackageManager.PERMISSION_GRANTED) toast("Dhizuku did not allow it")
                        else { lock(); if (Lockdown.active(this@HomeActivity)) { toast("Blocking is on"); back() } else showGuardHelp(back = back) }
                    }
                }
            })
        } catch (_: Exception) { toast("Dhizuku did not answer") }
    }

    private fun showAccessibilityHelp(back: () -> Unit) = openOverlay(column(
        title("Accessibility"),
        note("1. Tap Open Accessibility\n2. Tap Installed apps, then Kiosk\n3. Turn it on and allow it\n\nIf the switch is grey: open App info below, tap ⋮, then Allow restricted settings, and try again."),
        divider(),
        row("Open Accessibility", "Open") { openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
        row("App info", "Open") { openSettings(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName"))) },
        button("Back") { back() }
    ))

    private fun openSettings(i: Intent) { try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { toast("Could not open Settings") } }

    // ------------------------------------------------------------------ device settings (after the code)
    private fun showSettings() {
        fun g(name: String, def: Int = 0) = try { Settings.Global.getInt(contentResolver, name, def) } catch (_: Exception) { def }
        fun onOff(b: Boolean) = if (b) "On" else "Off"
        val rot = try { Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) } catch (_: Exception) { 1 }
        val items = listOf(
            Triple("wifi" to "Wi-Fi", onOff(g("wifi_on") != 0), Settings.ACTION_WIFI_SETTINGS),
            Triple("bluetooth" to "Bluetooth", onOff(g("bluetooth_on") != 0), Settings.ACTION_BLUETOOTH_SETTINGS),
            Triple("flight" to "Flight mode", onOff(g("airplane_mode_on") != 0), Settings.ACTION_AIRPLANE_MODE_SETTINGS),
            Triple("rotate" to "Auto-rotate", onOff(rot != 0), Settings.ACTION_DISPLAY_SETTINGS),
            Triple("display" to "Display", "", Settings.ACTION_DISPLAY_SETTINGS),
            Triple("eye" to "Eye comfort shield", "", Settings.ACTION_DISPLAY_SETTINGS),
            Triple("lock" to "Screen lock", "", Settings.ACTION_SECURITY_SETTINGS),
            Triple("sound" to "Sound", "", Settings.ACTION_SOUND_SETTINGS)
        )
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        items.forEach { (id, state, action) ->
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dpi(9f), 0, dpi(9f)); isClickable = true
                contentDescription = listOf(id.second, state).filter { it.isNotEmpty() }.joinToString(", ")
                addView(GlyphIcon(context, id.first), LinearLayout.LayoutParams(dpi(38f), dpi(38f)))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(TextView(context).apply { text = id.second; setTextColor(ink); textSize = 16f })
                    if (state.isNotEmpty()) addView(TextView(context).apply { text = state; setTextColor(blue); textSize = 13f })
                }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { leftMargin = dpi(14f) })
                addView(TextView(context).apply { text = "›"; setTextColor(sub); textSize = 24f })
                setOnClickListener {
                    try { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { toast("Could not open ${id.second}") }
                }
            })
        }
        openOverlay(column(title("Settings"), divider(), scrolled(list), divider(), button("Back") { showUnlocked() }))
    }

    // ------------------------------------------------------------------ kiosk setup (after the code)
    private fun showAdmin() {
        val update = TextView(this).apply { text = store.updateNote.ifEmpty { "Not checked yet" }; setTextColor(sub); textSize = 13f }
        openOverlay(column(
            title("Kiosk setup"), divider(),
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dpi(10f), 0, dpi(10f))
                addView(TextView(context).apply { text = "Update automatically"; setTextColor(ink); textSize = 16f }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                addView(Toggle(context, store.autoUpdate) { store.autoUpdate = it })
            },
            row("Check for updates now", "Check", store.updateNote.ifEmpty { "Version ${Updater.installedName(this)}" }) {
                toast("Checking…")
                Thread { val r = Updater.check(this, store, install = store.autoUpdate); ui.post { toast(r.note); showAdmin() } }.start()
            },
            row("Apps on the home screen", "Edit") { showSlots() },
            if (Lockdown.active(this)) row("Block notifications, recents and Settings", null, "On: they open only after the code") {}
            else if (Root.active) row("Block notifications, recents and Settings", "On", "Through root") { showGuardHelp { showAdmin() } }
            else if (Guard.enabled(this)) row("Block notifications, recents and Settings", "On", "Through Accessibility: they can flash before closing") { showGuardHelp { showAdmin() } }
            else row("Block notifications, recents and Settings", "Turn on", "Off: anyone can open them") { showGuardHelp { showAdmin() } },
            row("Change exit code", "Change") { askNewCode(forced = false) },
            button("Back") { showUnlocked() }
        ))
    }

    private fun showSlots() {
        val res = Catalog.resolve(this, store)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        list.addView(row("Add your own app", "Add", "Put any installed app on the home screen") { addApp() })
        res.forEach { r ->
            if (store.customs().any { it.id == r.slot.id })
                list.addView(row(r.slot.label, "Remove", r.info?.label?.toString() ?: "Not installed") { store.removeCustom(r.slot.id); build(); showSlots() })
            else list.addView(row(r.slot.label, "Pick", r.info?.label?.toString() ?: "Not found") { pickApp(r.slot) })
        }
        openOverlay(column(title("Apps"), note("Add your own apps, or tap Pick to choose which installed app fills a place."), scrolled(list), button("Back") { showAdmin() }))
    }

    private fun addApp() {
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        Catalog.installed(this).sortedBy { it.label.toString().lowercase() }.forEach { a ->
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dpi(8f), 0, dpi(8f)); isClickable = true
                contentDescription = a.label.toString()
                addView(ImageView(context).apply { setImageDrawable(a.getBadgedIcon(0)) }, LinearLayout.LayoutParams(dpi(36f), dpi(36f)))
                addView(TextView(context).apply { text = a.label; setTextColor(ink); textSize = 16f; setPadding(dpi(14f), 0, 0, 0) })
                setOnClickListener { store.addCustom(a.label.toString(), Catalog.encode(this@HomeActivity, a)); build(); showSlots() }
            })
        }
        openOverlay(column(title("Add your own app"), scrolled(list), button("Back") { showSlots() }))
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
    private var askedRole = false
    private val taps = ArrayDeque<Long>()
    private var downEmpty = false; private var downX = 0f; private var downY = 0f

    /** The empty strip above the grid; its right end is the secret tap corner. */
    private fun cornerH() = insetTop + dpi(48f)

    /** Five taps in the top-right corner within two seconds bring up the code pad. Nothing on screen hints at it. */
    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (overlay == null && store.codeSet) when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downEmpty = e.rawX >= resources.displayMetrics.widthPixels - dp(120f) && e.rawY <= cornerH() && !clickableAt(root, e.rawX.toInt(), e.rawY.toInt()); downX = e.rawX; downY = e.rawY }
            MotionEvent.ACTION_UP -> if (downEmpty && Math.hypot((e.rawX - downX).toDouble(), (e.rawY - downY).toDouble()) < dp(24f)) {
                val now = System.currentTimeMillis()
                taps.addLast(now)
                while (taps.isNotEmpty() && now - taps.first() > 2000) taps.removeFirst()
                if (taps.size >= 5) { taps.clear(); showExitPad() }
            }
        }
        return super.dispatchTouchEvent(e)
    }

    private fun clickableAt(v: View, x: Int, y: Int): Boolean {
        if (v.visibility != View.VISIBLE) return false
        val loc = IntArray(2); v.getLocationOnScreen(loc)
        if (x < loc[0] || x >= loc[0] + v.width || y < loc[1] || y >= loc[1] + v.height) return false
        if (v is ViewGroup) for (i in v.childCount - 1 downTo 0) if (clickableAt(v.getChildAt(i), x, y)) return true
        return v.isClickable
    }

    private fun showExitPad() {
        val name = Settings.Global.getString(contentResolver, "device_name")?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL
        fun info(k: String, v: String) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(0, dpi(6f), 0, dpi(2f))
            addView(TextView(context).apply { text = k; setTextColor(ink); textSize = 14f })
            addView(TextView(context).apply { text = v; setTextColor(sub); textSize = 12f })
        }
        val extra = listOf(divider(), info("User ID", store.userId.ifEmpty { name.substringBefore('_') }), info("Device name", name), info("IMEI", "-"), info("Tenant ID", store.tenantId))
        keypad("Exit Kiosk", "Enter the code provided by your IT admin", cancellable = true, back = { closeOverlay() }, extra = extra) { code ->
            when (val a = store.tryCode(code)) {
                is Store.Attempt.Ok -> { showUnlocked(); null }
                is Store.Attempt.Bad -> "Wrong code"
                is Store.Attempt.Locked -> "Too many tries. Wait ${a.ms / 1000 + 1} s"
            }
        }
    }

    /** Ask Android to make this the home app (one system dialog, only when it is not already). */
    private fun requestHome() {
        if (askedRole || store.released || !store.codeSet || (store.useRoot && !rootTried && !Lockdown.active(this))) return
        askedRole = true
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val rm = getSystemService(RoleManager::class.java)
                if (rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME))
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), 7)
            }
        } catch (_: Exception) {}
    }

    /** Hand the screen to the tablet's normal launcher and, where Android allows, give back the default-home setting. */
    private fun forwardHome(givenBack: Boolean = false) {
        val t = systemHome()
        try {
            if (t != null) startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setComponent(t).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            // Without Device Owner an app cannot change the default home itself: open Android's picker so it is one tap on the other home app.
            if (t == null || (!Lockdown.active(this) && !givenBack && heldHome()))
                startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }

    private fun heldHome(): Boolean = try {
        Build.VERSION.SDK_INT >= 29 && getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    } catch (_: Exception) { false }

    /** Correct code: stop interrupting until the app is opened again. */
    private fun exitKiosk() {
        store.released = true
        Guard.unlocked = false // first, or closing the menu would lock the tablet again
        Lockdown.release(this, systemHome())
        val byRoot = Root.active
        if (store.useRoot) { val app = applicationContext; val home = systemHome(); Root.io.execute {
            if (!Root.release(home) && byRoot) ui.post { Toast.makeText(app, "Root is gone. Restart the tablet to get notifications and recent apps back", Toast.LENGTH_LONG).show() }
        } }
        closeOverlay()
        forwardHome(givenBack = byRoot)
        finish()
    }
}

/** The home screen to go back to: Slate when it is installed, otherwise the tablet's own launcher (One UI Home). Never this app. */
internal fun Context.systemHome(): ComponentName? =
    packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_ALL).map { it.activityInfo }
        .filter { it.packageName != packageName }
        .minByOrNull { if (it.packageName == Guard.SLATE) 0 else if (it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0) 1 else 2 }
        ?.let { ComponentName(it.packageName, it.name) }
