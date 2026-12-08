package com.flix.launcher

import android.app.Activity
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast

/**
 * Opens a film or show in whichever app the viewer likes. Each app gets the best route it
 * publishes to Android: a direct link to the title, else a search for its name, else the app
 * is simply opened with the name copied, ready to paste into its own search.
 */
object Watch {
    class Target(val pkg: String, val label: String, val intent: Intent, val direct: Boolean, val video: Boolean) {
        var copies = false
    }

    /** The only apps offered for films and shows, matched on app name or package. */
    private val ALLOWED = listOf("castle", "eleph", "anifam", "hotstar")

    private fun allowed(context: Context, app: ApplicationInfo): Boolean {
        val key = (app.packageName + " " + context.packageManager.getApplicationLabel(app)).lowercase().replace(Regex("[^a-z]"), "")
        return ALLOWED.any { it in key }
    }

    private fun installed(context: Context): List<ApplicationInfo> =
        listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
            .flatMap { context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(it), 0) }
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { allowed(context, it) }

    /** Settings: which app opens films without asking. */
    fun chooseDefault(activity: Activity) {
        val current = prefs(activity).getString("app", null)
        fun save(pkg: String?, message: String) {
            prefs(activity).edit().putString("app", pkg).apply()
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        }
        val ask = ((if (current == null) "✓  " else "") + "Ask every time") to { save(null, "Flix will ask every time") }
        val apps = installed(activity).map { app ->
            val label = activity.packageManager.getApplicationLabel(app).toString()
            ((if (app.packageName == current) "✓  " else "") + label) to { save(app.packageName, "Movies now open in $label") }
        }
        OptionsMenu.show(activity, "Open movies with", listOf(ask) + apps)
    }

    private fun prefs(context: Context) = context.getSharedPreferences("flix_watch", Context.MODE_PRIVATE)

    private fun Intent.works(context: Context) =
        resolveActivity(context.packageManager) != null &&
            context.packageManager.resolveActivity(this, 0)?.activityInfo?.exported == true

    private fun target(context: Context, app: ApplicationInfo, title: Catalog.Title, details: Boolean): Target? {
        val pm = context.packageManager
        val pkg = app.packageName
        val label = pm.getApplicationLabel(app).toString()
        val video = app.category == ApplicationInfo.CATEGORY_VIDEO
        val searches = listOf(
            Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH),
            Intent(Intent.ACTION_SEARCH),
            Intent("com.google.android.gms.actions.SEARCH_ACTION"),
        )
        // Some apps accept a search intent yet ignore the query: the viewer can have Flix type it instead.
        if (!prefs(context).getBoolean("type_it", false)) {
            searches.map { it.setPackage(pkg).putExtra(SearchManager.QUERY, title.name) }
                .firstOrNull { it.works(context) }?.let { return Target(pkg, label, it, true, video) }
        }
        val open = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg) ?: return null
        return Target(pkg, label, open, false, video).apply { copies = true }
    }

    /** The allowed apps that are installed: direct routes first. */
    fun targets(context: Context, title: Catalog.Title, details: Boolean = false): List<Target> =
        installed(context).mapNotNull { target(context, it, title, details) }
            .sortedWith(compareBy({ !it.direct }, { it.label.lowercase() }))

    /** The viewer's saved default app, else ask. */
    fun play(activity: Activity, title: Catalog.Title, details: Boolean = false, options: Bundle? = null) {
        val all = targets(activity, title, details)
        val wanted = prefs(activity).getString("app", null)
        val pick = all.firstOrNull { it.pkg == wanted }
        if (pick != null) start(activity, title, pick, options) else choose(activity, title, details, options = options)
    }

    /** "Watch with…": a list of apps. With [remember], the choice becomes the default instead. */
    fun choose(activity: Activity, title: Catalog.Title, details: Boolean = false, remember: Boolean = false, options: Bundle? = null) {
        val all = targets(activity, title, details)
        if (all.isEmpty()) {
            Toast.makeText(activity, "Install Castle TV, ElephTV, AniFam or JioHotstar to watch this", Toast.LENGTH_SHORT).show()
            return
        }
        val actions = all.map { t ->
            (if (t.copies) "${t.label}  ·  opens app" else t.label) to {
                if (remember) {
                    prefs(activity).edit().putString("app", t.pkg).apply()
                    Toast.makeText(activity, "${t.label} is now your default", Toast.LENGTH_SHORT).show()
                } else OptionsMenu.show(activity, "Open with ${t.label}", listOf(
                    "Just once" to { start(activity, title, t, options) },
                    "Always" to {
                        prefs(activity).edit().putString("app", t.pkg).apply()
                        start(activity, title, t, options)
                    },
                ))
            }
        }
        val typeIt = prefs(activity).getBoolean("type_it", false)
        val toggle = (if (typeIt) "Auto-type search in apps: ON" else "Auto-type search in apps: OFF") to {
            prefs(activity).edit().putBoolean("type_it", !typeIt).apply()
            Toast.makeText(activity, if (typeIt) "Apps use their own search link" else "Flix will type the title into each app's search", Toast.LENGTH_SHORT).show()
        }
        OptionsMenu.show(activity, if (remember) "Default app" else "Watch with", actions + toggle)
    }

    private fun start(activity: Activity, title: Catalog.Title, target: Target, options: Bundle?) {
        var typing = false
        if (target.copies) {
            activity.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("title", title.name))
            // Apps with no link to a title (Castle, Anifam…): Flix types the search for the viewer.
            typing = HomeKeyService.autoSearch(target.pkg, title.name)
            Toast.makeText(
                activity,
                if (typing) "Searching “${title.name}” in ${target.label}…"
                else "Search for “${title.name}” in ${target.label} (name copied). Turn on Flix's accessibility service to search automatically.",
                Toast.LENGTH_LONG,
            ).show()
        }
        // A cleared task makes apps that stay open read the new title, not show the last one.
        val flags = if (target.copies && !typing) Intent.FLAG_ACTIVITY_NEW_TASK
        else Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        runCatching { activity.startActivity(target.intent.addFlags(flags), options) }
            .onFailure { Toast.makeText(activity, "Couldn't open ${target.label}", Toast.LENGTH_SHORT).show() }
    }
}
