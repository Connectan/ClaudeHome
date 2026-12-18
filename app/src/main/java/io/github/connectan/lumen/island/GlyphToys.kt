package io.github.connectan.lumen.island

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.IBinder

/** A Glyph Toy that is running: what it is called and its picture in Nothing's toy list. */
class GlyphToy(val component: ComponentName, val name: String, val icon: Drawable?)

/**
 * Which Glyph Toy is running (Nothing edition only). The system starts a toy by binding its service
 * and tells nobody, so the only way to know is to read the list of running services, which needs
 * android.permission.DUMP and usage access (both granted once with adb). Nothing is written or changed.
 */
object GlyphToys {
    private const val ACTION = "com.nothing.glyph.TOY"
    private const val MANAGER = "com.nothing.glyph.TOYS_MANAGER"
    /** Nothing's toy list: it also says when the list or the chosen toy was changed (from its manager screen). */
    val PROVIDER by lazy { Uri.parse("content://com.nothing.glyphtoyprovider/glyph_toy") }
    private val LINE = Regex("""intent=\{act=com\.nothing\.glyph\.TOY [^}]*cmp=([\w.]+)/([\w.$]+)""")
    private var seen: GlyphToy? = null

    /** Both are needed to read the service list: DUMP, and usage access (the system asks for the pair). */
    fun allowed(context: Context): Boolean {
        // The appop alone (the switch in Settings) is not enough: both have to be granted as permissions.
        return context.checkSelfPermission(Manifest.permission.DUMP) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS) == PackageManager.PERMISSION_GRANTED
    }

    /** The apps whose toys are in the Glyph button's list (all toy apps when that cannot be read). */
    fun packages(context: Context): List<String> {
        val listed = LinkedHashSet<String>()
        runCatching {
            context.contentResolver.query(PROVIDER, null, null, null, null)?.use { c ->
                val pkg = c.getColumnIndexOrThrow("package_name")
                val on = c.getColumnIndexOrThrow("is_active")
                val aod = c.getColumnIndexOrThrow("is_aod_active")
                while (c.moveToNext()) if (c.getInt(on) == 1 || c.getInt(aod) == 1) listed += c.getString(pkg)
            }
        }
        if (listed.isNotEmpty()) return listed.toList()
        return context.packageManager.queryIntentServices(Intent(ACTION), 0).map { it.serviceInfo.packageName }.distinct()
    }

    /** The component a line of the service dump says is bound as a toy. */
    fun parse(line: String): Pair<String, String>? {
        if (ACTION !in line) return null
        val (pkg, cls) = LINE.find(line)?.destructured ?: return null
        return pkg to if (cls.startsWith(".")) pkg + cls else cls
    }

    /**
     * Blocking: call off the main thread. The toy bound among [packages], or null. The system is asked
     * for one app's services at a time, straight over binder: no process is started, and the answer is
     * a few lines rather than the whole service list.
     */
    fun running(context: Context, packages: List<String>): GlyphToy? {
        // The one found last time is the likeliest to still be running.
        val order = seen?.component?.packageName?.let { last -> listOf(last) + (packages - last) } ?: packages
        val found = order.firstNotNullOfOrNull(::bound) ?: return null
        val component = ComponentName(found.first, found.second)
        seen?.let { if (it.component == component) return it }
        return describe(context, component).also { seen = it }
    }

    private val activity: IBinder? by lazy {
        runCatching {
            Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "activity") as IBinder
        }.getOrNull()
    }

    private fun bound(pkg: String): Pair<String, String>? = runCatching {
        val binder = activity ?: return null
        val (read, write) = ParcelFileDescriptor.createPipe()
        ParcelFileDescriptor.AutoCloseInputStream(read).bufferedReader().use { reader ->
            write.use { binder.dumpAsync(it.fileDescriptor, arrayOf("services", pkg)) }
            var toy: Pair<String, String>? = null
            // Read to the end even after a match, so the writer is never cut off.
            reader.forEachLine { line -> if (toy == null) toy = parse(line) }
            toy
        }
    }.getOrNull()

    /** The name and picture Nothing's own toy list uses, or else the service's label. */
    private fun describe(context: Context, component: ComponentName): GlyphToy {
        val pm = context.packageManager
        var name: String? = null
        var icon: Drawable? = null
        runCatching {
            context.contentResolver.query(PROVIDER, null, null, null, null)?.use { c ->
                val service = c.getColumnIndexOrThrow("service_name")
                while (c.moveToNext()) {
                    if (c.getString(service) != component.className) continue
                    val info = pm.getApplicationInfo(component.packageName, 0)
                    fun res(column: String) = c.getInt(c.getColumnIndexOrThrow(column))
                    name = pm.getText(component.packageName, res("toy_name_res_id"), info)?.toString()
                    icon = pm.getDrawable(component.packageName, res("preview_res_id"), info)
                    break
                }
            }
        }
        if (name == null) name = runCatching { pm.getServiceInfo(component, 0).loadLabel(pm).toString() }.getOrNull()
        return GlyphToy(component, name ?: "Glyph Toy", icon)
    }

    /** Nothing's screen for choosing toys: an app cannot switch or stop one itself. */
    fun openManager(context: Context) {
        runCatching { context.startActivity(Intent(MANAGER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}
