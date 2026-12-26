package dev.mainstein.biblowl.reader

import androidx.core.graphics.withTranslation
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import dev.mainstein.biblowl.R
import dev.mainstein.biblowl.S
import java.io.File

/** Text selection helpers: copy, dictionary, translation and quote cards. */
object Share {

    fun copy(context: Context, text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java)
        cm.setPrimaryClip(ClipData.newPlainText("quote", text))
    }

    /** Opens an installed dictionary (ColorDict protocol, then any app handling PROCESS_TEXT), else a web search. */
    fun define(context: Context, word: String) {
        val w = word.trim().take(80)
        val attempts = listOf(
            Intent("colordict.intent.action.SEARCH").putExtra("EXTRA_QUERY", w),
            Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
                .putExtra(Intent.EXTRA_PROCESS_TEXT, w).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true),
            Intent(Intent.ACTION_VIEW, ("https://duckduckgo.com/?q=" + Uri.encode("define $w")).toUri()),
        )
        launchFirst(context, attempts)
    }

    fun translate(context: Context, text: String) {
        val t = text.trim().take(2000)
        val attempts = listOf(
            Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").setPackage("com.google.android.apps.translate")
                .putExtra(Intent.EXTRA_PROCESS_TEXT, t).putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true),
            Intent(Intent.ACTION_SEND).setType("text/plain").setPackage("com.google.android.apps.translate")
                .putExtra(Intent.EXTRA_TEXT, t),
            Intent(Intent.ACTION_VIEW, ("https://translate.google.com/?sl=auto&op=translate&text=" + Uri.encode(t)).toUri()),
        )
        launchFirst(context, attempts)
    }

    private fun launchFirst(context: Context, intents: List<Intent>) {
        for (i in intents) {
            try {
                context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
    }

    fun shareText(context: Context, text: String, title: String, author: String) {
        val body = buildString {
            append('“').append(text.trim()).append('”')
            append("\n\n— ").append(title)
            if (author.isNotBlank()) append(", ").append(author)
        }
        context.startActivity(
            Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), null)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** Renders a quote card in the app's paper style and opens the share sheet. */
    fun shareCard(context: Context, text: String, title: String, author: String, dark: Boolean = false) {
        val bmp = card(context, text, title, author, dark)
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "quote.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, S.shareQuote).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun card(context: Context, text: String, title: String, author: String, dark: Boolean): Bitmap {
        val w = 1080
        val pad = 96f
        val bg = if (dark) 0xFF14202E.toInt() else 0xFFF4F6FA.toInt()
        val ink = if (dark) 0xFFF1EADC.toInt() else 0xFF14202E.toInt()
        val muted = if (dark) 0xFFB9AE9C.toInt() else 0xFF6B6152.toInt()
        val accent = if (dark) 0xFF8FB6EC.toInt() else 0xFF1F3A5F.toInt()
        val serif = runCatching { Typeface.createFromAsset(context.assets, "fonts/Literata.ttf") }.getOrDefault(Typeface.SERIF)
        val display = runCatching { ResourcesCompat.getFont(context, R.font.fraunces) }.getOrNull() ?: Typeface.SERIF

        val quote = text.trim().let { if (it.length > 700) it.take(700).trimEnd() + "…" else it }
        val size = when {
            quote.length < 120 -> 64f
            quote.length < 280 -> 52f
            quote.length < 480 -> 42f
            else -> 36f
        }
        val qp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = size; typeface = serif }
        val inner = (w - 2 * pad).toInt()
        val ql = StaticLayout.Builder.obtain(quote, 0, quote.length, qp, inner)
            .setLineSpacing(0f, 1.35f).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 40f; typeface = Typeface.create(display, Typeface.BOLD) }
        val ap = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 34f }
        val tl = StaticLayout.Builder.obtain(title, 0, title.length, tp, inner).setMaxLines(2).setEllipsize(android.text.TextUtils.TruncateAt.END).build()

        val markH = 150f
        val h = (pad + markH + ql.height + 72f + tl.height + (if (author.isBlank()) 0f else 56f) + 60f + pad).toInt()
        val bmp = createBitmap(w, h)
        val c = Canvas(bmp)
        c.drawColor(bg)
        val mp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = accent; textSize = 220f; typeface = Typeface.create(display, Typeface.BOLD) }
        c.drawText("“", pad - 10f, pad + 170f, mp)
        var y = pad + markH
        c.withTranslation(pad, y) { ql.draw(this) }
        y += ql.height + 48f
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        c.drawRoundRect(RectF(pad, y, pad + 72f, y + 6f), 3f, 3f, line)
        y += 24f
        c.withTranslation(pad, y) { tl.draw(this) }
        y += tl.height
        if (author.isNotBlank()) {
            y += 48f
            c.drawText(author, pad, y, ap)
        }
        val brand = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 28f; typeface = Typeface.create(display, Typeface.BOLD) }
        val label = "Biblowl"
        c.drawText(label, w - pad - brand.measureText(label), h - pad / 2, brand)
        return bmp
    }
}
