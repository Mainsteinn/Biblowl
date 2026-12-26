package dev.mainstein.biblowl

import android.app.Application
import android.content.Context
import dev.mainstein.biblowl.data.Importer
import dev.mainstein.biblowl.data.Store
import dev.mainstein.biblowl.reader.Publications
import dev.mainstein.biblowl.sandbox.Sandbox
import dev.mainstein.biblowl.sync.Sync

class App : Application() {
    val store by lazy { Store(filesDir) }
    val publications by lazy { Publications(this) }
    val importer by lazy { Importer(this, store, publications) }
    val sync by lazy { Sync(this, store) }
    /** Work that must outlive a screen, such as a backup or a restore. */
    val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // Before the library start-up providers run, so a failure there is reported too.
        if (!Sandbox.isIsolated() && !CrashLog.isCrashProcess()) CrashLog.install(this)
    }

    override fun onCreate() {
        super.onCreate()
        // The isolated renderer process has no access to app data; it only hosts the decoders.
        if (Sandbox.isIsolated() || CrashLog.isCrashProcess()) return
        Lang.apply(store.settings.value.language)
        store.onChange = { if (sync.enabled) Sync.schedule(this) }
        if (sync.enabled) Sync.schedulePeriodic(this)
        dev.mainstein.biblowl.widget.HomeScreen.watch(this)
    }

    companion object {
        fun get(context: Context) = context.applicationContext as App
    }
}
