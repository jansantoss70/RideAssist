package br.com.rideassist.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import br.com.rideassist.data.AppDatabase
import br.com.rideassist.data.RideHistoryRepository
import br.com.rideassist.diagnostics.DiagnosticsLogger
import br.com.rideassist.engine.RideProfitabilityEngine
import br.com.rideassist.model.VehicleSettings
import br.com.rideassist.overlay.FloatingOverlayManager
import br.com.rideassist.parser.OcrLine
import br.com.rideassist.parser.ParseResult
import br.com.rideassist.parser.RideOfferParser
import br.com.rideassist.state.MonitoringState
import br.com.rideassist.state.MonitoringStatus
import br.com.rideassist.ui.MainActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * Pipeline: quadro -> (mascara o próprio painel) -> detector de mudança -> OCR (ML Kit, local)
 * -> RideOfferParser -> RideProfitabilityEngine -> FloatingOverlayManager.
 * Nunca clica, aceita ou recusa nada no Uber Driver.
 */
class ScreenCaptureService : Service() {

    private class Frame(val bitmap: Bitmap, val capturedAt: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val detector = FrameChangeDetector()
    private val parser = RideOfferParser()
    private val engine = RideProfitabilityEngine()
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val frames = Channel<Frame>(Channel.CONFLATED, onUndeliveredElement = { it.bitmap.recycle() })
    private val maskPaint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }

    private lateinit var repository: RideHistoryRepository
    private var overlay: FloatingOverlayManager? = null
    private var capture: ScreenCaptureManager? = null

    @Volatile private var settings = VehicleSettings()
    @Volatile private var running = false
    @Volatile private var lastSignature: String? = null
    @Volatile private var misses = 0
    @Volatile private var lastOcrAt = 0L
    private var pendingSettle = false
    private var blackStreak = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                MonitoringState.set(MonitoringStatus.Idle)
                teardown()
            }
            ACTION_START -> {
                if (running) return START_NOT_STICKY
                val code = intent.getIntExtra(EXTRA_CODE, 0)
                val data = IntentCompat.getParcelableExtra(intent, EXTRA_DATA, Intent::class.java)
                if (data == null) { stopSelf(); return START_NOT_STICKY }
                beginForeground()          // tem que vir ANTES de getMediaProjection (Android 14+)
                startMonitoring(code, data)
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startMonitoring(code: Int, data: Intent) {
        running = true
        MonitoringState.set(MonitoringStatus.Starting)
        DiagnosticsLogger.init(this)
        repository = RideHistoryRepository(AppDatabase.get(this))

        val projection = try {
            getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
        } catch (e: Exception) {
            interrupted("Não foi possível iniciar a captura: ${e.message}")
            return
        }
        val ov = FloatingOverlayManager(this) {
            MonitoringState.set(MonitoringStatus.Idle)
            teardown()
        }
        overlay = ov

        scope.launch {
            settings = repository.getSettings()
            DiagnosticsLogger.enabled = settings.diagnosticsEnabled
            launch {
                repository.settings.collect { settings = it; DiagnosticsLogger.enabled = it.diagnosticsEnabled }
            }
            launch {
                for (f in frames) {
                    try { process(f) } catch (e: Exception) { DiagnosticsLogger.log("erro: ${e.message}") }
                    finally { f.bitmap.recycle() }
                }
            }
            try {
                val mgr = ScreenCaptureManager(this@ScreenCaptureService, projection)
                capture = mgr
                mgr.start(settings.captureScalePercent, { settings.captureIntervalMs }, this@ScreenCaptureService::onFrame, this@ScreenCaptureService::onProjectionStopped)
                MonitoringState.set(MonitoringStatus.Active)
                ov.showIdle()
            } catch (e: Exception) {
                interrupted("Falha ao iniciar a captura: ${e.message}")
            }
        }
    }

    /** Thread de captura. Mascara o painel, detecta mudança e decide se vale rodar OCR. */
    private fun onFrame(bmp: Bitmap, ts: Long) {
        overlay?.bounds()?.let { r ->
            val s = bmp.width / resources.displayMetrics.widthPixels.toFloat()
            Canvas(bmp).drawRect(RectF(r.left * s, r.top * s, r.right * s, r.bottom * s), maskPaint)
        }
        val res = detector.analyze(bmp, settings.changeThresholdPercent / 100.0)
        if (res.isBlack) {
            blackStreak++
            if (blackStreak == BLACK_LIMIT) {
                val msg = "Tela capturada em preto: o app em primeiro plano pode bloquear a captura, ou a captura está limitada a outro app."
                MonitoringState.set(MonitoringStatus.FramesBlocked(msg))
                overlay?.showMessage(msg)
            }
            bmp.recycle(); return
        }
        if (blackStreak >= BLACK_LIMIT) { MonitoringState.set(MonitoringStatus.Active); overlay?.showIdle() }
        blackStreak = 0

        val now = SystemClock.elapsedRealtime()
        val offerVisible = lastSignature != null && misses == 0
        val calm = offerVisible && now - lastOcrAt < OFFER_COOLDOWN_MS && res.diff < BIG_CHANGE
        val settleDue = pendingSettle && now - lastOcrAt >= SETTLE_MS
        if (calm || !(res.changed || settleDue)) { bmp.recycle(); return }

        pendingSettle = res.changed   // reavalia uma vez quando a animação assentar
        lastOcrAt = now
        frames.trySend(Frame(bmp, ts))
    }

    private suspend fun process(f: Frame) {
        val t0 = SystemClock.elapsedRealtime()
        val text = recognizer.process(InputImage.fromBitmap(f.bitmap, 0)).await()
        val ocrMs = SystemClock.elapsedRealtime() - t0
        val lines = text.textBlocks.flatMap { it.lines }.map { OcrLine(it.text, it.confidence) }

        when (val r = parser.parse(lines)) {
            is ParseResult.NotOffer -> {
                misses++
                if (misses >= 3 && lastSignature != null) { lastSignature = null; overlay?.showIdle() }
                DiagnosticsLogger.log("sem oferta | linhas=${lines.size} ocr=${ocrMs}ms")
            }
            is ParseResult.Unreadable -> {
                misses = 0
                DiagnosticsLogger.log("ilegível ${r.reasons} | ocr=${ocrMs}ms")
                if (lastSignature != UNREADABLE) { lastSignature = UNREADABLE; overlay?.showUnreadable() }
            }
            is ParseResult.Offer -> {
                misses = 0
                val sig = r.offer.signature()
                if (sig == lastSignature) return
                lastSignature = sig
                val analysis = engine.analyze(r.offer, settings)
                overlay?.showAnalysis(analysis)
                // Latência = do quadro capturado até o painel ser solicitado (não é o instante real em que a oferta surgiu).
                val latency = SystemClock.elapsedRealtime() - f.capturedAt
                DiagnosticsLogger.log(
                    "oferta ${r.offer} | ${analysis.recommendation} conf=${analysis.confidence} " +
                        "ocr=${ocrMs}ms latência=${latency}ms",
                )
                if (settings.saveHistory) repository.addHistory(analysis, latency)
            }
        }
    }

    private fun onProjectionStopped() {
        if (!running) return
        interrupted("A captura foi encerrada pelo Android ou pelo usuário. Abra o app e toque em Retomar.")
    }

    private fun interrupted(reason: String) {
        MonitoringState.set(MonitoringStatus.Interrupted(reason))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, CH_ALERT)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("Monitoramento interrompido")
            .setContentText("Toque para retomar.")
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIF_ALERT, n) }
        teardown()
    }

    private fun teardown() {
        running = false
        capture?.stop(); capture = null
        overlay?.remove(); overlay = null
        scope.coroutineContext[kotlinx.coroutines.Job]?.children?.forEach { it.cancel() }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun beginForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_MONITOR, "Monitoramento ativo", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Avisos", NotificationManager.IMPORTANCE_HIGH))
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, CH_MONITOR)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Monitoramento ATIVO")
            .setContentText("Lendo a tela localmente para analisar ofertas.")
            .setOngoing(true).setContentIntent(open)
            .addAction(0, "Parar", stop).build()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        runCatching { recognizer.close() }
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START = "br.com.rideassist.START"
        private const val ACTION_STOP = "br.com.rideassist.STOP"
        private const val EXTRA_CODE = "code"
        private const val EXTRA_DATA = "data"
        private const val CH_MONITOR = "monitor"
        private const val CH_ALERT = "alert"
        private const val NOTIF_ID = 1001
        private const val NOTIF_ALERT = 1002
        private const val UNREADABLE = "UNREADABLE"
        private const val BLACK_LIMIT = 15
        private const val SETTLE_MS = 350L
        private const val OFFER_COOLDOWN_MS = 1200L
        private const val BIG_CHANGE = 0.15

        fun start(ctx: Context, resultCode: Int, data: Intent) {
            val i = Intent(ctx, ScreenCaptureService::class.java)
                .setAction(ACTION_START).putExtra(EXTRA_CODE, resultCode).putExtra(EXTRA_DATA, data)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, ScreenCaptureService::class.java).setAction(ACTION_STOP))
        }
    }
}
