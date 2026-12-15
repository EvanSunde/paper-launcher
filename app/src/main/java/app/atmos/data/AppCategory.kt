package app.atmos.data

import android.content.pm.ApplicationInfo

/** Drawer groups. Android's own category when the app declares one, otherwise a guess from its name. */
enum class AppCategory(val label: String) {
    Social("Social"), Media("Watch & listen"), Photos("Photos"), Work("Work"), Money("Money"),
    Games("Games"), Travel("Maps & travel"), Shopping("Shopping"), News("News & reading"), Tools("Tools"), Other("Other");

    companion object {
        private val rules: List<Pair<AppCategory, Regex>> = listOf(
            Money to Regex("bank|pay|upi|wallet|paytm|phonepe|gpay|finance|money|invest|zerodha|groww|cred|trading|crypto|card"),
            Social to Regex("whatsapp|telegram|instagram|facebook|snap|twitter|threads|discord|messenger|signal|reddit|linkedin|tiktok|chat|social|wechat|line|viber|x\\.android"),
            Media to Regex("music|spotify|youtube|netflix|prime|hotstar|video|player|podcast|audio|radio|jio|saavn|gaana|tv|stream|vlc|mx"),
            Photos to Regex("camera|gallery|photo|lightroom|snapseed|picsart|canva|lens|editor"),
            Work to Regex("mail|gmail|outlook|calendar|drive|docs|sheets|slides|office|word|excel|notes|keep|notion|slack|zoom|teams|meet|todo|tasks|trello|asana|pdf|scanner"),
            Travel to Regex("maps|uber|ola|rapido|transit|metro|rail|irctc|airline|flight|booking|airbnb|travel|navigation|waze"),
            Shopping to Regex("amazon|flipkart|myntra|shop|store|meesho|swiggy|zomato|blinkit|zepto|bigbasket|food|delivery"),
            News to Regex("news|kindle|books|read|medium|inshorts|pocket|wiki"),
            Games to Regex("game|play games|chess|puzzle|clash|pubg|bgmi|minecraft|ludo"),
            Tools to Regex("settings|files|file manager|clock|calculator|contacts|phone|dialer|messages|weather|compass|recorder|flashlight|browser|chrome|firefox|vpn|security|cleaner|backup|authenticator"),
        )

        fun of(info: ApplicationInfo?, label: String, pkg: String): AppCategory {
            when (info?.category) {
                ApplicationInfo.CATEGORY_GAME -> return Games
                ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO -> return Media
                ApplicationInfo.CATEGORY_IMAGE -> return Photos
                ApplicationInfo.CATEGORY_SOCIAL -> return Social
                ApplicationInfo.CATEGORY_NEWS -> return News
                ApplicationInfo.CATEGORY_MAPS -> return Travel
                ApplicationInfo.CATEGORY_PRODUCTIVITY -> return Work
                else -> {}
            }
            val hay = "${label.lowercase()} ${pkg.lowercase()}"
            return rules.firstOrNull { it.second.containsMatchIn(hay) }?.first ?: Other
        }
    }
}
