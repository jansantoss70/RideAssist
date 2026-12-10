package br.com.rideassist.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import br.com.rideassist.auth.AccessGateScreen
import br.com.rideassist.auth.AuthRepository
import br.com.rideassist.auth.QrCheckout
import br.com.rideassist.auth.AuthScreen
import br.com.rideassist.capture.ScreenCaptureService
import br.com.rideassist.diagnostics.DiagnosticsLogger
import br.com.rideassist.state.MonitoringState
import br.com.rideassist.state.MonitoringStatus
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {
    private val vm: SettingsViewModel by viewModels()
    private lateinit var authRepository: AuthRepository

    private val captureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val data = res.data
            if (res.resultCode == RESULT_OK && data != null) {
                ScreenCaptureService.start(this, res.resultCode, data)
            } else {
                MonitoringState.set(MonitoringStatus.Interrupted("Permissão de captura de tela negada."))
            }
        }

    private val notificationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { launchCapture() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DiagnosticsLogger.init(this)
        authRepository = AuthRepository(applicationContext)
        setContent {
            var stage by remember {
                mutableStateOf(if (authRepository.isSignedIn()) "access" else "login")
            }
            val scope = rememberCoroutineScope()
            var qrCheckout by remember { mutableStateOf<QrCheckout?>(null) }
            var creatingCheckout by remember { mutableStateOf(false) }
            var checkoutError by remember { mutableStateOf<String?>(null) }
            when (stage) {
                "login" -> AuthScreen(authRepository) { stage = "access" }
                "access" -> AccessGateScreen(
                    repository = authRepository,
                    checkout = qrCheckout,
                    creatingCheckout = creatingCheckout,
                    checkoutError = checkoutError,
                    onAllowed = { stage = "main" },
                    onSignOut = {
                        scope.launch {
                            authRepository.signOut()
                            qrCheckout = null
                            stage = "login"
                        }
                    },
                    onSubscribe = {
                        scope.launch {
                            creatingCheckout = true
                            checkoutError = null
                            try {
                                qrCheckout = authRepository.createQrCheckout(UUID.randomUUID().toString())
                            } catch (e: Exception) {
                                checkoutError = e.message ?: "Não foi possível gerar o QR."
                            } finally {
                                creatingCheckout = false
                            }
                        }
                    }
                )
                else -> {
                    val settings by vm.settings.collectAsState()
                    val status by MonitoringState.status.collectAsState()
                    val diag by DiagnosticsLogger.recent.collectAsState()
                    settings?.let { s ->
                        SettingsScreen(
                            settings = s, status = status, diagnostics = diag,
                            onSave = vm::save,
                            onStart = ::startFlow,
                            onStop = { ScreenCaptureService.stop(this); MonitoringState.set(MonitoringStatus.Idle) },
                            onClearDiagnostics = DiagnosticsLogger::clear,
                        )
                    }
                }
            }
        }
    }

    /** 1) sobreposição  2) notificação (Android 13+)  3) consentimento oficial de captura. */
    private fun startFlow() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Permita \"Sobrepor a outros apps\" e toque em Iniciar novamente.", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        launchCapture()
    }

    private fun launchCapture() {
        MonitoringState.set(MonitoringStatus.Starting)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        captureLauncher.launch(mpm.createScreenCaptureIntent())
    }
}
