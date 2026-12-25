package dev.mainstein.biblowl.data

import android.content.Context
import androidx.core.content.edit
import dev.mainstein.biblowl.Lang
import dev.mainstein.biblowl.Turkish

/** What each release changed, newest first, in the words a reader would use. Every version needs an entry. */
object WhatsNew {
    class Release(val code: Int, val name: String, val en: List<String>, val tr: List<String>) {
        fun items(): List<String> = if (Lang.current === Turkish) tr else en
    }

    val releases = listOf(
        Release(
            10100, "1.1.0",
            en = listOf(
                "Damaged or unusual MOBI, AZW3 and FB2 files no longer freeze or close the app; Biblowl says why a book couldn't be added.",
                "Sign-in, sync and download problems are explained in plain words.",
                "If Biblowl ever closes unexpectedly, it shows a report you can copy. It never leaves your phone by itself.",
                "Colours from your wallpaper (Android 12 and later), in Settings › Appearance.",
                "Settings › About: what's new, licences, check for updates and report a problem.",
            ),
            tr = listOf(
                "Bozuk ya da alışılmadık MOBI, AZW3 ve FB2 dosyaları artık uygulamayı dondurmuyor veya kapatmıyor; Biblowl bir kitabın neden eklenemediğini söylüyor.",
                "Giriş, eşitleme ve indirme sorunları sade bir dille anlatılıyor.",
                "Biblowl beklenmedik şekilde kapanırsa kopyalayabileceğin bir rapor gösteriyor. Rapor kendiliğinden telefonundan çıkmaz.",
                "Duvar kâğıdından renkler (Android 12 ve sonrası): Ayarlar › Görünüm.",
                "Ayarlar › Hakkında: yenilikler, lisanslar, güncelleme denetimi ve sorun bildirme.",
            ),
        ),
    )

    private fun prefs(context: Context) = context.getSharedPreferences("device", Context.MODE_PRIVATE)

    /** The release whose notes this device has not shown yet, or null. A new install starts with nothing to show. */
    fun pending(context: Context, current: Int, hasBooks: Boolean): Release? {
        val p = prefs(context)
        val seen = p.getInt("seenVersion", 0)
        if (seen == 0 && !hasBooks) { markSeen(context, current); return null }
        if (seen >= current) return null
        return releases.firstOrNull { it.code in (seen + 1)..current }
    }

    fun markSeen(context: Context, current: Int) = prefs(context).edit { putInt("seenVersion", current) }

    /** True once, on the very first start of a new install. */
    fun firstStart(context: Context): Boolean {
        val p = prefs(context)
        if (p.getBoolean("welcomed", false)) return false
        p.edit { putBoolean("welcomed", true) }
        return true
    }
}
