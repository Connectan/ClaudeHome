package io.github.connectan.lumen.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import io.github.connectan.lumen.search.SearchIndexer
import io.github.connectan.lumen.search.SearchKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/** One launchable activity. [key] = "package/class#userSerial", stable across launches. */
class AppInfo(
    val key: String,
    val label: String,
    val pkg: String,
    val component: ComponentName,
    val user: UserHandle,
    val userSerial: Long,
    val isWork: Boolean,
    val versionCode: Long,
    val info: LauncherActivityInfo,
    val isSystem: Boolean,
    val search: SearchKeys,
) {
    val letter: Char get() = search.letter
}

class AppsSnapshot(val list: List<AppInfo>, val loaded: Boolean) {
    val byKey: Map<String, AppInfo> = list.associateBy { it.key }

    /** First list index of each A–Z rail letter. */
    val letterIndex: Map<Char, Int> = buildMap { list.forEachIndexed { i, a -> if (!containsKey(a.letter)) put(a.letter, i) } }

    companion object {
        val EMPTY = AppsSnapshot(emptyList(), false)
    }
}

/**
 * Installed apps across all profiles (work profile included).
 * Changes arrive through [LauncherApps.Callback] — no manifest receiver, no polling.
 */
class AppRepository(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val search: SearchIndexer,
) {
    private val la = ctx.getSystemService(LauncherApps::class.java)
    private val um = ctx.getSystemService(UserManager::class.java)
    private val _state = MutableStateFlow(AppsSnapshot.EMPTY)
    val state: StateFlow<AppsSnapshot> = _state

    /** (package, userSerial) of uninstalled packages. */
    val removed = MutableSharedFlow<Pair<String, Long>>(extraBufferCapacity = 16)

    /** Keys of launchable activities of newly installed packages (after the list is reloaded). */
    val added = MutableSharedFlow<List<String>>(extraBufferCapacity = 16)

    private var job: Job? = null
    private val pendingAdded = HashSet<String>()

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            removed.tryEmit(packageName to um.getSerialNumberForUser(user))
            reload()
        }
        override fun onPackageAdded(packageName: String, user: UserHandle) {
            synchronized(pendingAdded) { pendingAdded += "$packageName#${um.getSerialNumberForUser(user)}" }
            reload()
        }
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
    }

    init {
        la.registerCallback(callback, Handler(Looper.getMainLooper()))
        reload()
    }

    fun reload() {
        job?.cancel()
        job = scope.launch(Dispatchers.Default) {
            val list = query()
            _state.value = AppsSnapshot(list, true)
            val wanted = synchronized(pendingAdded) { pendingAdded.toSet().also { pendingAdded.clear() } }
            if (wanted.isNotEmpty()) {
                val keys = list.filter { "${it.pkg}#${it.userSerial}" in wanted }.map { it.key }
                if (keys.isNotEmpty()) added.tryEmit(keys)
            }
        }
    }

    private fun query(): List<AppInfo> {
        val self = ctx.packageName
        val pm = ctx.packageManager
        val me = Process.myUserHandle()
        val japaneseUi = Locale.getDefault().language == "ja"
        val out = ArrayList<AppInfo>()
        for (user in la.profiles) {
            val serial = um.getSerialNumberForUser(user)
            val activities = try { la.getActivityList(null, user) } catch (e: SecurityException) { continue }
            for (info in activities) {
                val cn = info.componentName
                // Our own "Claude Home settings" entry stays visible; the Home activity itself never is.
                if (cn.packageName == self && !cn.className.endsWith("SettingsEntry")) continue
                val label = info.label?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: cn.packageName
                val ai = info.applicationInfo
                val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                    (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                val version = try {
                    pm.getPackageInfo(cn.packageName, 0).longVersionCode
                } catch (e: Exception) {
                    File(ai.sourceDir ?: "").lastModified()
                }
                out += AppInfo(
                    key = "${cn.flattenToString()}#$serial",
                    label = label,
                    pkg = cn.packageName,
                    component = cn,
                    user = user,
                    userSerial = serial,
                    isWork = user != me,
                    versionCode = version,
                    info = info,
                    isSystem = system,
                    search = search.index(label, japaneseUi),
                )
            }
        }
        out.sortWith(compareBy<AppInfo>({ it.letter == '#' }, { it.search.sortKey }, { it.label.lowercase(Locale.ROOT) }))
        return out
    }
}
