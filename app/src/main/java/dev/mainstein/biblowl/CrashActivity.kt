package dev.mainstein.biblowl

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Shows the last crash report. Runs in its own process and uses plain framework views only, so it works even when
 * the rest of the app can't start.
 */
class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val t = Lang.pick(runCatching { App.get(this).store.settings.value.language }.getOrDefault("system"))
        val report = CrashLog.read(this) ?: t.noCrashReport
        val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 3, pad, pad * 2)
            setBackgroundColor(if (dark) 0xFF0F1620.toInt() else Color.WHITE)
            fitsSystemWindows = true
        }
        root.addView(TextView(this).apply {
            text = t.crashTitle
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (dark) 0xFF8FB6EC.toInt() else 0xFF1F3A5F.toInt())
        })
        root.addView(TextView(this).apply {
            text = t.crashBody
            textSize = 14f
            setTextColor(if (dark) 0xFFB7C0CC.toInt() else 0xFF5B6575.toInt())
            setPadding(0, pad / 2, 0, pad)
        })
        root.addView(ScrollView(this).apply {
            setBackgroundColor(if (dark) 0xFF18212D.toInt() else 0xFFF4F6FA.toInt())
            addView(TextView(this@CrashActivity).apply {
                text = report
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(if (dark) 0xFFE3E8EF.toInt() else 0xFF1E2430.toInt())
                setTextIsSelectable(true)
                setPadding(pad / 2, pad / 2, pad / 2, pad / 2)
            })
        }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END; setPadding(0, pad, 0, 0) }
        buttons.addView(Button(this).apply {
            text = t.copyReport
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(t.crashTitle, report))
                Toast.makeText(this@CrashActivity, t.copied, Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        buttons.addView(Button(this).apply {
            text = t.restart
            setOnClickListener {
                CrashLog.clear(this@CrashActivity)
                startActivity(Intent(this@CrashActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
                finish()
            }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        root.addView(buttons)
        setContentView(root)
    }
}
