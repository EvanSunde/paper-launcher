package app.atmos.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Third-party icon packs: any pack that works with ADW, Nova, Lawnchair or most launchers
 * (Lawnicons, Arcticons, …). Packs list app icons in an `appfilter` file, mapping
 * `ComponentInfo{package/activity}` to a drawable. Line packs (Lawnicons, Arcticons) become Paper's
 * line symbols, so they keep the wallpaper tint and glow.
 */
class IconPacks(private val context: Context) {
    data class Pack(val pkg: String, val label: String, val line: Boolean)

    private val actions = listOf(
        "org.adw.launcher.THEMES", "com.novalauncher.THEME", "app.lawnchair.icons.THEMED_ICON",
        "com.gau.go.launcherex.theme", "com.teslacoilsw.launcher.THEME", "org.adw.launcher.icons.ACTION_PICK_ICON",
    )
    private val filters = HashMap<String, Map<String, String>>()

    fun installed(): List<Pack> {
        val pm = context.packageManager
        return actions.flatMap { a ->
            runCatching { pm.queryIntentActivities(Intent(a), PackageManager.GET_META_DATA) }.getOrDefault(emptyList())
        }.map { it.activityInfo.packageName }.distinct().mapNotNull { pkg ->
            runCatching {
                val label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                Pack(pkg, label, isLinePack(pkg))
            }.getOrNull()
        }.sortedBy { it.label.lowercase() }
    }

    fun isLinePack(pkg: String): Boolean = pkg.contains("lawnicons", true) || pkg.contains("arcticons", true)

    /** The pack's icon for [component], or null when the pack has none (the app's own icon is used then). */
    fun drawable(pkg: String, component: ComponentName, density: Int): Drawable? {
        if (pkg.isBlank()) return null
        val res = runCatching { context.packageManager.getResourcesForApplication(pkg) }.getOrNull() ?: return null
        val map = synchronized(filters) { filters.getOrPut(pkg) { parse(pkg, res) } }
        val name = map[component.flattenToString()] ?: map[component.packageName] ?: return null
        val id = res.getIdentifier(name, "drawable", pkg).takeIf { it != 0 } ?: return null
        return runCatching { res.getDrawableForDensity(id, density, null) }.getOrNull()
    }

    private fun parse(pkg: String, res: Resources): Map<String, String> {
        val out = HashMap<String, String>()
        fun read(p: XmlPullParser) {
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && p.name == "item") {
                    val comp = p.getAttributeValue(null, "component")
                    val draw = p.getAttributeValue(null, "drawable")
                    if (comp != null && draw != null && comp.startsWith("ComponentInfo{") && comp.endsWith("}")) {
                        val flat = comp.removePrefix("ComponentInfo{").removeSuffix("}")
                        out.putIfAbsent(flat, draw)
                        // Some packs name activities relative to the package (".Main"); match both.
                        ComponentName.unflattenFromString(flat)?.let { cn -> out.putIfAbsent(cn.flattenToString(), draw); out.putIfAbsent(cn.packageName, draw) }
                    }
                }
                ev = p.next()
            }
        }
        runCatching {
            val id = res.getIdentifier("appfilter", "xml", pkg)
            if (id != 0) res.getXml(id).use { read(it) }
            else res.assets.open("appfilter.xml").use { input ->
                val p = XmlPullParserFactory.newInstance().newPullParser()
                p.setInput(input, null)
                read(p)
            }
        }
        return out
    }
}
