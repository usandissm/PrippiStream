package com.prippi.stream

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable

import android.view.Gravity
import android.view.View

import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/** Passive overlay. The bar marks connection stages, not an estimated download percentage. */
internal class PlaybackLoadingPanel(context: Context, tv: Boolean) : LinearLayout(context) {
    private val accent = Color.rgb(101, 225, 203)
    private val muted = Color.rgb(178, 196, 215)
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun surface(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    private fun label(size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val quality = label(13f, Color.rgb(5, 28, 33), true)
    private val attempt = label(13f, muted)
    private val title = label(if (tv) 21f else 19f, Color.WHITE, true)
    private val stages = List(3) { View(context) }
    private val speed = label(17f, Color.WHITE, true)
    private val peers = label(17f, Color.WHITE, true)
    private val countdown = label(17f, Color.WHITE, true)
    private val countdownCaption = label(12f, muted)
    private val stats = LinearLayout(context)
    private var stage = -1
    init {
        visibility = GONE
        orientation = VERTICAL
        background = surface(Color.argb(246, 13, 23, 36), 18).apply {
            setStroke(dp(1), Color.rgb(50, 72, 92))
        }
        setPadding(dp(20),dp(17),dp(20),dp(17))
        quality.background = surface(accent, 6)
        quality.setPadding(dp(9),dp(4),dp(9),dp(4))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(quality)
            attempt.gravity = Gravity.END
            addView(attempt, LayoutParams(0,-2,1f))
        }, LayoutParams(-1,-2))
        title.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        addView(title, LayoutParams(-1,-2).apply { topMargin=dp(14) })
        addView(LinearLayout(context).apply {
            stages.forEachIndexed { index, bar ->
                addView(bar, LayoutParams(0,dp(4),1f).apply { if(index>0) marginStart=dp(5) })
            }
        }, LayoutParams(-1,-2).apply { topMargin=dp(13) })
        listOf("Velocità" to speed, "Peer connessi" to peers, "Rimangono" to countdown).forEachIndexed { i,(caption,value) ->
            stats.addView(LinearLayout(context).apply {
                orientation=VERTICAL
                gravity=when(i){0->Gravity.START;1->Gravity.CENTER_HORIZONTAL;else->Gravity.END}
                val captionView = if (value === countdown) countdownCaption else label(12f,muted)
                addView(captionView.apply { text=caption }, LayoutParams(-2,-2))
                addView(value,LayoutParams(-2,-2).apply { topMargin=dp(4) })
            },LayoutParams(0,-2,if(i==2) .75f else 1.15f))
        }
        addView(stats,LayoutParams(-1,-2).apply { topMargin=dp(16) })
    }

    fun begin(name: String, source: String, p2p: Boolean) {
        quality.text=name
        attempt.text=source
        stats.visibility=if(p2p) VISIBLE else GONE
        speed.text="—"
        peers.text="—"
        showRemaining(null)
        visibility=VISIBLE
    }

    fun showRemaining(seconds: Long?) {
        val cell = countdown.parent as View
        cell.visibility = if (seconds == null) GONE else VISIBLE
        if (seconds == null) return
        show("Rimangono", String.format(Locale.ITALY, "%d:%02d", seconds / 60, seconds % 60), seconds <= 5)
    }

    /** Estimate while data flows ("Avvio tra ~8 s"), otherwise the time left for this source. */
    fun showWait(state: TorrentStartupPolicy.State) {
        (countdown.parent as View).visibility = VISIBLE
        val eta = state.etaSeconds
        if (eta != null) show("Avvio tra", if (eta >= 60) "~${(eta + 30) / 60} min" else "~$eta s", false)
        else showRemaining(state.remainingSeconds)
    }

    private fun show(caption: String, value: String, warning: Boolean) {
        if (countdownCaption.text != caption) countdownCaption.text = caption
        if (countdown.text != value) countdown.text = value
        countdown.setTextColor(if (warning) Color.rgb(255,196,104) else Color.WHITE)
    }

    fun update(message: String, step: Int, sample: TorrentPlaybackRuntime.Status? = null) {
        if (title.text != message) {
            title.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            title.text=message
        }
        if (step != stage) {
            stage=step
            stages.forEachIndexed { i,v ->
                v.background=surface(if(i<=step) accent else Color.rgb(49, 66, 86), 2)
            }
        }
        if(sample != null) {
            speed.text=sample.bytesPerSecond?.let {
                when {
                    it >= 1_000_000 -> String.format(Locale.ITALY,"%.1f MB/s",it/1_000_000.0)
                    it in 1..999 -> "<1 kB/s"
                    else -> "${it/1000} kB/s"
                }
            } ?: "—"
            peers.text=sample.peers?.toString() ?: "—"
        }
    }

    fun hide() {
        visibility=GONE
    }
}
