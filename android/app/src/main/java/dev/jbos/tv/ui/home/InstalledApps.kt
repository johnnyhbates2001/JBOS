package dev.jbos.tv.ui.home

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import dev.jbos.data.log.JbosLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledApp(val packageName: String, val label: String, val banner: Drawable?)

/**
 * The other TV apps on the device (anything with a LEANBACK_LAUNCHER activity), for Home's apps
 * row. Needs the <queries> entry in the manifest on Android 11+.
 */
class InstalledApps(private val context: Context) {
    suspend fun list(): List<InstalledApp> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        runCatching {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.packageName != context.packageName }
                .distinctBy { it.activityInfo.packageName }
                .map { info ->
                    val ai = info.activityInfo
                    InstalledApp(
                        packageName = ai.packageName,
                        label = info.loadLabel(pm).toString(),
                        // TV banner (320x180) when the app has one, else its icon.
                        banner = ai.loadBanner(pm) ?: ai.applicationInfo.loadBanner(pm) ?: info.loadIcon(pm),
                    )
                }
                .sortedBy { it.label.lowercase() }
        }.getOrElse {
            JbosLog.w("Apps", "Can't list apps", it)
            emptyList()
        }
    }

    /** Opens [packageName]'s TV launcher activity. Returns false if it can't be launched. */
    fun launch(packageName: String): Boolean {
        val pm: PackageManager = context.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(packageName) ?: pm.getLaunchIntentForPackage(packageName) ?: return false
        return runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
    }
}
