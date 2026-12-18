package dev.mainstein.openshelf

import android.app.Application
import android.content.Context
import dev.mainstein.openshelf.data.Importer
import dev.mainstein.openshelf.data.Store
import dev.mainstein.openshelf.reader.Publications
import dev.mainstein.openshelf.sandbox.Sandbox
import dev.mainstein.openshelf.sync.Sync

class App : Application() {
    val store by lazy { Store(filesDir) }
    val publications by lazy { Publications(this) }
    val importer by lazy { Importer(this, store, publications) }
    val sync by lazy { Sync(this, store) }

    override fun onCreate() {
        super.onCreate()
        // The isolated renderer process has no access to app data; it only hosts the decoders.
        if (Sandbox.isIsolated()) return
        Lang.apply(store.settings.value.language)
        store.onChange = { if (sync.enabled) Sync.schedule(this) }
        if (sync.enabled) Sync.schedulePeriodic(this)
    }

    companion object {
        fun get(context: Context) = context.applicationContext as App
    }
}
