package br.com.rideassist.diagnostics

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Registra campos extraídos, erros e tempos. Nunca grava imagens nem o texto bruto do OCR. */
object DiagnosticsLogger {
    @Volatile var enabled = false
    private var file: File? = null
    private val _recent = MutableStateFlow<List<String>>(emptyList())
    val recent: StateFlow<List<String>> = _recent.asStateFlow()

    fun init(context: Context) {
        if (file == null) file = File(context.applicationContext.filesDir, "diagnostics.log")
    }

    @Synchronized
    fun log(line: String) {
        if (!enabled) return
        val stamped = "${SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())} $line"
        _recent.value = (listOf(stamped) + _recent.value).take(40)
        runCatching {
            file?.let {
                if (it.length() > 200_000) it.writeText("")
                it.appendText(stamped + "\n")
            }
        }
    }

    @Synchronized
    fun clear() {
        _recent.value = emptyList()
        runCatching { file?.writeText("") }
    }
}
