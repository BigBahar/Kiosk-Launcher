package com.bigbahar.kiosklauncher

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.LauncherActivityInfo
import android.graphics.drawable.Drawable
import android.os.Process
import android.os.UserHandle
import android.os.UserManager

/** One fixed place on the home screen. [pkgs] and [keys] only decide which installed app fills it. */
data class Slot(val id: String, val label: String, val pkgs: List<String> = emptyList(), val keys: List<String> = emptyList())

class Resolved(val slot: Slot, val info: LauncherActivityInfo?) {
    val icon: Drawable? get() = info?.getBadgedIcon(0)
}

object Catalog {
    private const val G = "com.google.android.apps."
    // 4 x 4 grid per page, row by row; null = empty place. Order matches the two screens.
    val pages: List<List<Slot?>> = listOf(
        listOf(
            Slot("jotit", "jotit", keys = listOf("jotit")),
            Slot("kahoot", "Kahoot!", listOf("no.mobitroll.kahoot.android"), listOf("kahoot")),
            Slot("blooket", "Blooket's Edugames Explanation", keys = listOf("blooket")),
            Slot("classroom", "Classroom", listOf(G + "classroom")),
            Slot("google", "Google", listOf("com.google.android.googlequicksearchbox")),
            Slot("mentimeter", "Mentimeter : App Directions", keys = listOf("mentimeter")),
            Slot("calendar", "יומן", listOf("com.samsung.android.calendar", "com.google.android.calendar"), listOf("יומן")),
            Slot("canva", "Canva", listOf("com.canva.editor")),
            Slot("sheets", "Sheets", listOf(G + "docs.editors.sheets")),
            Slot("word", "Word", listOf("com.microsoft.office.word")),
            Slot("docs", "Docs", listOf(G + "docs.editors.docs")),
            Slot("gemini", "Gemini", listOf(G + "bard")),
            Slot("smartschool", "Smart School", keys = listOf("smart school", "smartschool")),
            null, null, null
        ),
        listOf(
            Slot("webtop", "Webtop", keys = listOf("webtop")),
            Slot("magicschool", "MagicSchool Community", keys = listOf("magicschool", "magic school")),
            Slot("notebook", "Notebook", keys = listOf("notebook")),
            Slot("powerpoint", "PowerPoint", listOf("com.microsoft.office.powerpoint")),
            Slot("drive", "Drive", listOf(G + "docs")),
            Slot("libriapp", "LibriApp", keys = listOf("libri")),
            Slot("defaultlauncher", "Default App Launcher", keys = listOf("default app launcher")),
            Slot("slides", "Slides", listOf(G + "docs.editors.slides")),
            null, null, null, null, null, null, null, null
        )
    )
    val allSlots: List<Slot> get() = pages.flatMap { it.filterNotNull() }

    /** The fixed pages plus the owner's own apps, which take the first empty places (never the device-name cell) or a new page. */
    fun layout(store: Store): List<List<Slot?>> {
        val pg = pages.map { it.toMutableList() }.toMutableList()
        for (c in store.customs()) {
            var done = false
            loop@ for (i in pg.indices) for (j in pg[i].indices) if (pg[i][j] == null && !(i == 0 && j == 15)) {
                pg[i][j] = Slot(c.id, c.label); done = true; break@loop
            }
            if (!done) pg.add(MutableList<Slot?>(16) { null }.also { it[0] = Slot(c.id, c.label) })
        }
        return pg
    }
    fun slots(store: Store): List<Slot> = layout(store).flatMap { it.filterNotNull() }

    fun installed(ctx: Context): List<LauncherActivityInfo> {
        val la = ctx.getSystemService(LauncherApps::class.java)
        val um = ctx.getSystemService(UserManager::class.java)
        return um.userProfiles.flatMap { runCatching { la.getActivityList(null, it) }.getOrDefault(emptyList()) }
            .filter { it.componentName.packageName != ctx.packageName }
    }

    fun serial(ctx: Context, u: UserHandle) = ctx.getSystemService(UserManager::class.java).getSerialNumberForUser(u)
    fun encode(ctx: Context, i: LauncherActivityInfo) = i.componentName.flattenToString() + "|" + serial(ctx, i.user)

    fun resolve(ctx: Context, store: Store, all: List<LauncherActivityInfo> = installed(ctx)): List<Resolved> {
        val ov = store.overrides() + store.customs().associate { it.id to it.app }
        val me = Process.myUserHandle()
        return slots(store).map { s ->
            val chosen = ov[s.id]?.let { v ->
                val (c, u) = v.split("|").let { it[0] to it.getOrNull(1)?.toLongOrNull() }
                val cn = ComponentName.unflattenFromString(c)
                all.firstOrNull { it.componentName == cn && (u == null || serial(ctx, it.user) == u) }
            }
            val found = chosen
                ?: s.pkgs.firstNotNullOfOrNull { p -> all.sortedBy { if (it.user == me) 0 else 1 }.firstOrNull { it.componentName.packageName == p } }
                ?: all.firstOrNull { it.label.toString().trim().equals(s.label, true) }
                ?: s.keys.firstNotNullOfOrNull { k -> all.firstOrNull { it.label.toString().lowercase().contains(k) } }
            Resolved(s, found)
        }
    }
}
