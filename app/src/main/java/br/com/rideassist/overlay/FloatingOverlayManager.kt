package br.com.rideassist.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import br.com.rideassist.diagnostics.DiagnosticsLogger
import br.com.rideassist.engine.Recommendation
import br.com.rideassist.engine.RideAnalysis
import br.com.rideassist.engine.RideProfitabilityEngine.Companion.brl
import java.util.Locale

/**
 * Painel flutuante (Views puras, sem Compose, para evitar problemas de lifecycle em Service).
 * Não é focável e só trata toques dentro do próprio painel: nunca interage com o Uber Driver.
 * Requer a permissão "Sobrepor a outros apps" (SYSTEM_ALERT_WINDOW).
 */
class FloatingOverlayManager(
    private val context: Context,
    private val onStopRequested: () -> Unit,
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val main = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    private val br: Locale = Locale.forLanguageTag("pt-BR")
    private fun dp(v: Int) = (v * density).toInt()

    private var root: LinearLayout? = null
    private lateinit var bodyView: TextView
    private lateinit var recoView: TextView
    private var attached = false
    private var minimized = false
    private var hiddenByUser = false
    private var offX = 0
    private var offY = 0
    @Volatile private var lastBounds: Rect? = null

    private val lp = WindowManager.LayoutParams(
        dp(250), WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.START; x = dp(8); y = dp(72) }

    /** Área do painel em pixels de tela (usada para mascarar o painel antes do OCR). */
    fun bounds(): Rect? = lastBounds

    fun showAnalysis(a: RideAnalysis) {
        val sb = StringBuilder()
        sb.appendLine("Oferta: ${brl(a.offerValue)}")
        sb.appendLine("Distância total: ${a.totalKm?.let { String.format(br, "%.1f km", it) } ?: "—"}" +
            if (a.partialDistance) " (parcial)" else "")
        sb.appendLine("Combustível est.: ${brl(a.fuelCost)}")
        sb.appendLine("Saldo após combustível: ${brl(a.balanceAfterFuel)}")
        sb.appendLine("Saldo/hora: ${brl(a.balancePerHour)}" + if (a.partialTime) " (parcial)" else "")
        sb.appendLine("R$/km total: ${brl(a.valuePerKm)}")
        sb.append("Confiança da leitura: ${a.confidence.label}")
        a.reasons.forEach { sb.append("\n• $it") }
        render(sb.toString(), "RECOMENDAÇÃO: ${a.recommendation.label}", colorFor(a.recommendation), force = true)
    }

    fun showUnreadable() = render(
        "Valor ou distâncias ilegíveis/ambíguos.", Recommendation.UNREADABLE.label,
        colorFor(Recommendation.UNREADABLE), force = true,
    )

    fun showIdle() = render("Aguardando ofertas…", "MONITORANDO", 0xFF37474F.toInt(), force = false)

    fun showMessage(text: String) = render(text, "ATENÇÃO", 0xFFB26A00.toInt(), force = true)

    fun remove() {
        main.post {
            if (attached) runCatching { wm.removeView(root) }
            attached = false; lastBounds = null
        }
    }

    // ---- interno (sempre na thread principal) ----

    private fun colorFor(r: Recommendation) = when (r) {
        Recommendation.ACCEPT -> 0xFF1B8A3A.toInt()
        Recommendation.NOT_WORTH -> 0xFFC62828.toInt()
        Recommendation.INCOMPLETE -> 0xFFB26A00.toInt()
        Recommendation.UNREADABLE -> 0xFF555B66.toInt()
    }

    private fun render(body: String, reco: String, color: Int, force: Boolean) {
        main.post {
            ensureBuilt()
            bodyView.text = body
            bodyView.visibility = if (minimized) View.GONE else View.VISIBLE
            recoView.text = reco
            recoView.setBackgroundColor(color)
            if (force) hiddenByUser = false
            if (!hiddenByUser) attach()
        }
    }

    private fun attach() {
        val r = root ?: return
        if (attached) return
        try {
            wm.addView(r, lp)
            attached = true
            r.post {
                val loc = IntArray(2)
                r.getLocationOnScreen(loc)
                offX = loc[0] - lp.x; offY = loc[1] - lp.y
                updateBounds()
            }
        } catch (e: Exception) {
            DiagnosticsLogger.log("overlay: falha ao exibir (permissão?) ${e.message}")
        }
    }

    private fun updateBounds() {
        val r = root ?: return
        if (!attached || r.width == 0) return
        val pad = dp(6)
        lastBounds = Rect(
            lp.x + offX - pad, lp.y + offY - pad,
            lp.x + offX + r.width + pad, lp.y + offY + r.height + pad,
        )
    }

    private fun btn(label: String, onClick: () -> Unit) = TextView(context).apply {
        text = label; setTextColor(Color.WHITE); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
        setPadding(dp(10), dp(6), dp(10), dp(6))
        setOnClickListener { onClick() }
    }

    private fun ensureBuilt(): LinearLayout {
        root?.let { return it }
        val title = TextView(context).apply {
            text = "ANÁLISE DA CORRIDA"; setTextColor(Color.WHITE); textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            addView(title)
            addView(btn("—") { toggleMinimize() })
            addView(btn("✕") { hide() })
            addView(btn("PARAR") { onStopRequested() })
        }
        header.setOnTouchListener(object : View.OnTouchListener {
            var sx = 0; var sy = 0; var ox = 0f; var oy = 0f
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; ox = e.rawX; oy = e.rawY }
                    MotionEvent.ACTION_MOVE -> {
                        lp.x = sx + (e.rawX - ox).toInt(); lp.y = sy + (e.rawY - oy).toInt()
                        root?.let { runCatching { wm.updateViewLayout(it, lp) } }
                        updateBounds()
                    }
                }
                return true
            }
        })
        bodyView = TextView(context).apply {
            setTextColor(Color.WHITE); textSize = 13f
            setPadding(dp(4), dp(2), dp(4), dp(6))
        }
        recoView = TextView(context).apply {
            setTextColor(Color.WHITE); textSize = 15f; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER; setPadding(dp(6), dp(8), dp(6), dp(8))
        }
        val bg = GradientDrawable().apply { setColor(0xF2121820.toInt()); cornerRadius = dp(12).toFloat() }
        val r = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; background = bg
            setPadding(dp(8), dp(4), dp(8), dp(8))
            addView(header); addView(bodyView); addView(recoView)
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updateBounds() }
        }
        root = r
        return r
    }

    private fun toggleMinimize() {
        minimized = !minimized
        bodyView.visibility = if (minimized) View.GONE else View.VISIBLE
    }

    private fun hide() {
        hiddenByUser = true   // reaparece na próxima oferta nova
        if (attached) runCatching { wm.removeView(root) }
        attached = false; lastBounds = null
    }
}
