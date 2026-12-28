package com.bigbahar.kiosklauncher

import android.view.View
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeTest {
    @Test fun opensWithoutCrashing() {
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val root = a.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(2560, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 2560, 1600)
        assertTrue(Store(a).codeSet.not())
    }
    @Test fun addedAppsFillEmptyPlacesThenNewPages() {
        val s = Store(RuntimeEnvironment.getApplication())
        repeat(12) { s.addCustom("App$it", "a.b/.C$it|0") }
        val l = Catalog.layout(s)
        assertEquals(3, l.size)
        assertNull(l[0][15])
        assertEquals(12, l.flatten().filterNotNull().count { it.id.startsWith("my") })
        s.removeCustom(s.customs()[0].id); s.removeCustom(s.customs()[0].id)
        assertEquals(2, Catalog.layout(s).size)
    }
    @Test fun codeLockout() {
        val s = Store(RuntimeEnvironment.getApplication())
        s.setCode("4821")
        assertTrue(s.tryCode("4821") is Store.Attempt.Ok)
        repeat(4) { assertTrue(s.tryCode("0000") is Store.Attempt.Bad) }
        assertTrue(s.tryCode("0000") is Store.Attempt.Locked)
        assertTrue(s.tryCode("4821") is Store.Attempt.Locked)
    }

    private fun texts(v: View, out: MutableList<String> = mutableListOf()): List<String> {
        if (v is android.widget.TextView) out.add(v.text.toString())
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }
    private fun tap(a: android.app.Activity, x: Float, y: Float, t: Long) {
        for (act in listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP)) {
            val e = android.view.MotionEvent.obtain(t, t, act, x, y, 0)
            a.dispatchTouchEvent(e); e.recycle()
        }
    }
    @org.junit.Before fun guardOn() {
        val c = RuntimeEnvironment.getApplication()
        android.provider.Settings.Secure.putString(c.contentResolver, "enabled_accessibility_services", Guard.component(c).flattenToString())
        Guard.unlocked = false
    }
    @Test fun fiveQuickTapsShowCodePad() {
        Store(RuntimeEnvironment.getApplication()).setCode("4821")
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val root = a.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(2560, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 2560, 1600)
        repeat(4) { tap(a, 2500f, 40f, 100L * it) }
        assertFalse(texts(root).contains("Exit Kiosk"))
        tap(a, 2500f, 40f, 500)
        assertTrue(texts(root).contains("Exit Kiosk"))
    }
    @Test fun tapsAwayFromTheCornerDoNothing() {
        Store(RuntimeEnvironment.getApplication()).setCode("4821")
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val root = a.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(2560, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 2560, 1600)
        repeat(6) { tap(a, 960f, 1200f, 100L * it) }
        assertFalse(texts(root).contains("Exit Kiosk"))
    }
    @Test fun slowTapsDoNotShowCodePad() {
        Store(RuntimeEnvironment.getApplication()).setCode("4821")
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val root = a.window.decorView
        root.measure(View.MeasureSpec.makeMeasureSpec(2560, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 2560, 1600)
        repeat(5) { tap(a, 2500f, 40f, 1000L * it); Thread.sleep(1000) }
        assertFalse(texts(root).contains("Exit Kiosk"))
    }
    private fun find(v: View, d: String): View? {
        if (v.contentDescription?.split(", ")?.first() == d) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) find(v.getChildAt(i), d)?.let { return it }
        return null
    }
    @Test fun settingsAndSetupAppearOnlyAfterTheCornerCode() {
        Store(RuntimeEnvironment.getApplication()).setCode("4821")
        val a = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val root = a.window.decorView
        find(root, "Not now")?.performClick()      // the one-time "turn on blocking" card
        root.measure(View.MeasureSpec.makeMeasureSpec(2560, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1600, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 2560, 1600)
        find(root, "Info")!!.performClick()
        assertNull(find(root, "Settings")); assertFalse(find(root, "Version")!!.isLongClickable)
        find(root, "Done")!!.performClick()
        repeat(5) { tap(a, 2500f, 40f, 100L * it) }
        for (k in listOf("4", "8", "2", "1")) find(root, k)!!.performClick()
        assertFalse(Guard.unlocked)
        find(root, "OK")!!.performClick()
        assertTrue(Guard.unlocked)
        assertNotNull(find(root, "Exit Kiosk")); assertNotNull(find(root, "Kiosk setup"))
        find(root, "Settings")!!.performClick()
        assertTrue(Guard.unlocked)
        find(root, "Back")!!.performClick(); find(root, "Lock again")!!.performClick()
        assertFalse(Guard.unlocked)
    }
    @Test fun guardBlocksSettingsAndTheSystemLauncherOnly() {
        val l = setOf("com.sec.android.app.launcher")
        for (p in listOf("com.android.settings", "com.android.settings.intelligence", "com.sec.android.app.launcher")) assertTrue(p, Guard.blocked(p, l))
        for (p in listOf("com.bigbahar.kiosklauncher", "com.canva.editor", "com.google.android.permissioncontroller")) assertFalse(p, Guard.blocked(p, l))
    }
    private fun addHome(pkg: String, system: Boolean) {
        val c = RuntimeEnvironment.getApplication()
        val i = android.content.pm.ResolveInfo().apply { activityInfo = android.content.pm.ActivityInfo().apply {
            packageName = pkg; name = "$pkg.Home"
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = pkg; if (system) flags = android.content.pm.ApplicationInfo.FLAG_SYSTEM }
        } }
        @Suppress("DEPRECATION") org.robolectric.Shadows.shadowOf(c.packageManager)
            .addResolveInfoForIntent(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), i)
    }
    @Test fun exitGoesToSlateThenToTheSystemLauncher() {
        val c = RuntimeEnvironment.getApplication()
        addHome("other.launcher", false); addHome("com.sec.android.app.launcher", true)
        assertEquals("com.sec.android.app.launcher", c.systemHome()!!.packageName)
        addHome("com.bigbahar.slate", false)
        assertEquals("com.bigbahar.slate", c.systemHome()!!.packageName)
        assertTrue(Guard.blocked("com.bigbahar.slate", Guard.systemLaunchers(c)))
    }
    @Test fun rootLocksReleasesAndRestsAfterAFailure() {
        val c = RuntimeEnvironment.getApplication(); val ran = mutableListOf<String>(); var root = false
        Root.su = { ran.add(it); root }
        assertFalse(Root.lock(c)); assertFalse(Root.lock(c)); assertEquals(1, ran.size)
        root = true
        assertTrue(Root.lock(c, force = true)); assertTrue(Root.active)
        assertTrue(ran.last().contains("send-disable-flag statusbar-expansion recents"))
        assertTrue(Root.release(null)); assertFalse(Root.active)
        assertTrue(ran.last().contains("send-disable-flag none"))
    }
}
