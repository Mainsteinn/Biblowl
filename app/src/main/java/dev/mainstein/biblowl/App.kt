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
