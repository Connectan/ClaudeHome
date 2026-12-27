package io.github.connectan.lumen

import android.app.Application
import android.content.Context
import io.github.connectan.lumen.data.AppItem
import io.github.connectan.lumen.data.AppRepository
import io.github.connectan.lumen.data.LayoutStore
import io.github.connectan.lumen.data.LumenSettings
import io.github.connectan.lumen.data.SettingsStore
import io.github.connectan.lumen.data.UsageStore
import io.github.connectan.lumen.data.appendToHome
import io.github.connectan.lumen.data.containsApp
import io.github.connectan.lumen.data.normalized
import io.github.connectan.lumen.data.removePackage
import io.github.connectan.lumen.icons.IconCache
import io.github.connectan.lumen.ui.DockCompanion
import io.github.connectan.lumen.ui.HomeExtras
import io.github.connectan.lumen.search.SearchIndexer
import io.github.connectan.lumen.system.WidgetHostManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

class LumenApp : Application() {
    lateinit var graph: Graph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = Graph(this)
        // A build may carry its own look for the companion (kept out of the public source).
        HomeExtras.dock = runCatching { Class.forName("io.github.connectan.lumen.local.CrossPetCompanion").getDeclaredConstructor().newInstance() as DockCompanion }.getOrNull()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (::graph.isInitialized) graph.icons.trim(level)
    }
}

/**
 * Hand-written dependency graph (no DI library).
 * Everything here reacts to events (LauncherApps callbacks, user actions); nothing runs on a schedule.
 */
class Graph(val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** A single ordered thread for file writes. An idle thread costs no CPU. */
    val io = Executors.newSingleThreadExecutor { r -> Thread(r, "lumen-io") }.asCoroutineDispatcher()

    val settings = SettingsStore(app)
    val layout = LayoutStore(app, scope, io)
    val usage = UsageStore(app, scope, io)
    val search = SearchIndexer()
    val apps = AppRepository(app, scope, search)
    val icons = IconCache(app)
    val widgets = WidgetHostManager(app)

    /** Latest settings, for code outside the UI. */
    val currentSettings = MutableStateFlow(settings.currentBlocking())

    init {
        scope.launch { settings.flow.collect { currentSettings.value = it } }
        // An uninstalled app disappears from Home and from folders.
        scope.launch {
            apps.removed.collect { (pkg, serial) ->
                val s = currentSettings.value
                layout.update { it.removePackage(pkg, serial).normalized(s.rows, s.cols, s.dockCount) }
            }
        }
        // Optional: newly installed apps land on Home.
        scope.launch {
            apps.added.collect { keys ->
                val s: LumenSettings = currentSettings.value
                if (s.autoAddNew) layout.update { l ->
                    keys.fold(l) { acc, k -> if (acc.containsApp(k)) acc else acc.appendToHome(AppItem(k), s.rows, s.cols) }
                        .normalized(s.rows, s.cols, s.dockCount)
                }
            }
        }
    }
}

val Context.graph: Graph get() = (applicationContext as LumenApp).graph
