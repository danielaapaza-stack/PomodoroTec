package com.bpareja.pomodorotec.pomodoro

import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.RingtoneManager
import android.os.CountDownTimer
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.bpareja.pomodorotec.MainActivity
import com.bpareja.pomodorotec.PomodoroReceiver
import com.bpareja.pomodorotec.R
import com.bpareja.pomodorotec.utils.DataSyncManager

enum class Phase {
    FOCUS, BREAK
}

// Duraciones de las fases. PRUEBAS: 20 s y 10 s. REAL: 25 * 60 * 1000L y 5 * 60 * 1000L
const val FOCUS_TIME = 25 * 60 * 1000L
const val BREAK_TIME = 5 * 60 * 1000L

class PomodoroViewModel(application: Application) : AndroidViewModel(application) {
    init {
        instance = this
    }

    // Singleton para acceder al ViewModel desde el BroadcastReceiver
    companion object {
        internal var instance: PomodoroViewModel? = null
        fun skipBreak() {
            instance?.startFocusSession() // Saltar el descanso y comenzar sesión de concentración
        }

        // IDs separados: una notificación fija de progreso y otra para los avisos de fin de fase
        const val PROGRESS_NOTIFICATION_ID = 1
        const val ALERT_NOTIFICATION_ID = 2
    }

    private val context = getApplication<Application>().applicationContext

    // Estados observables (LiveData)
    private val _timeLeft = MutableLiveData("25:00") // Tiempo mostrado en UI
    val timeLeft: LiveData<String> = _timeLeft

    private val _isRunning = MutableLiveData(false) // Estado del timer
    val isRunning: LiveData<Boolean> = _isRunning

    private val _currentPhase = MutableLiveData(Phase.FOCUS) // Fase actual
    val currentPhase: LiveData<Phase> = _currentPhase

    private val _isSkipBreakButtonVisible = MutableLiveData(false) // Visibilidad botón saltar
    val isSkipBreakButtonVisible: LiveData<Boolean> = _isSkipBreakButtonVisible

    private val _progress = MutableLiveData(0f) // Progreso (0-1)
    val progress: LiveData<Float> = _progress

    // Variables de control del timer
    private var countDownTimer: CountDownTimer? = null

    private var totalTimeInMillis: Long = FOCUS_TIME
    private var timeRemainingInMillis: Long = FOCUS_TIME

    // Contador de pomodoros completados en esta sesión de la app
    private var pomodorosCompletados = 0

    // ----------- FUNCIONES PRINCIPALES ------------

    fun startFocusSession() {
        countDownTimer?.cancel()
        _currentPhase.value = Phase.FOCUS
        timeRemainingInMillis = FOCUS_TIME
        totalTimeInMillis = timeRemainingInMillis
        _timeLeft.value = formatTime(FOCUS_TIME)
        _progress.value = 0f
        _isSkipBreakButtonVisible.value = false
        startTimer()
    }

    private fun startBreakSession() {
        _currentPhase.value = Phase.BREAK
        timeRemainingInMillis = BREAK_TIME
        totalTimeInMillis = timeRemainingInMillis
        _timeLeft.value = formatTime(BREAK_TIME)
        _progress.value = 0f
        _isSkipBreakButtonVisible.value = true
        startTimer()
    }

    fun startTimer() {
        countDownTimer?.cancel()
        _isRunning.value = true
        // Notificación fija con cuenta regresiva (también se usa al reanudar)
        showProgressNotification(paused = false)

        countDownTimer = object : CountDownTimer(timeRemainingInMillis, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                timeRemainingInMillis = millisUntilFinished
                _timeLeft.value = formatTime(millisUntilFinished)
                val progress = 1f - (millisUntilFinished.toFloat() / totalTimeInMillis.toFloat())
                _progress.value = progress

                // ----------- GUARDAR DATOS PARA EL WIDGET -------------
                updateWidgetData()
            }

            override fun onFinish() {
                _isRunning.value = false
                _progress.value = 1f
                when (_currentPhase.value) {
                    Phase.FOCUS -> {
                        pomodorosCompletados++
                        showPhaseEndAlert(Phase.FOCUS)
                        startBreakSession()
                    }
                    Phase.BREAK -> {
                        showPhaseEndAlert(Phase.BREAK)
                        startFocusSession()
                    }
                    null -> {}
                }
            }
        }.start()
    }

    fun updateDurations(sessionDuration: Int, breakDuration: Int) {
        DataSyncManager.sendPomodoroData(
            context = getApplication(),
            sessionDuration = sessionDuration,
            breakDuration = breakDuration
        )
    }

    fun updateTimerData() {
        DataSyncManager.sendPomodoroData(
            context = getApplication(),
            sessionDuration = 25,
            breakDuration = 5
        )
    }

    fun pauseTimer() {
        countDownTimer?.cancel()
        _isRunning.value = false
        // La notificación fija pasa a "En pausa" y ofrece Reanudar
        showProgressNotification(paused = true)
    }

    fun resetTimer() {
        countDownTimer?.cancel()
        _isRunning.value = false
        _currentPhase.value = Phase.FOCUS
        timeRemainingInMillis = FOCUS_TIME
        totalTimeInMillis = timeRemainingInMillis
        _timeLeft.value = formatTime(FOCUS_TIME)
        _progress.value = 0f
        _isSkipBreakButtonVisible.value = false
        updateWidgetData()
        // Al terminar, se quitan las notificaciones: ya no hay nada que mostrar
        NotificationManagerCompat.from(context).cancel(PROGRESS_NOTIFICATION_ID)
        NotificationManagerCompat.from(context).cancel(ALERT_NOTIFICATION_ID)
    }

    private fun formatTime(millis: Long): String {
        val minutes = (millis / 1000) / 60
        val seconds = (millis / 1000) % 60
        return String.format("%02d:%02d", minutes, seconds)
    }

    // -------------- ACTUALIZACIÓN DE WIDGET -----------------

    private fun updateWidgetData() {
        val prefs = context.getSharedPreferences("pomodoro_prefs", Context.MODE_PRIVATE)
        prefs.edit().apply {
            putString("phase", _currentPhase.value?.let { if (it == Phase.FOCUS) "Concentración" else "Descanso" } ?: "Concentración")
            putString("timeLeft", _timeLeft.value ?: "25:00")
            putInt("progress", ((1f - (timeRemainingInMillis.toFloat() / totalTimeInMillis.toFloat())) * 100).toInt())
            apply()
        }
        val intent = Intent(context, com.bpareja.pomodorotec.PomodoroWidgetProvider::class.java)
        intent.action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
        val ids = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, com.bpareja.pomodorotec.PomodoroWidgetProvider::class.java))
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
        context.sendBroadcast(intent)
    }

    // ----------------- NOTIFICACIONES ------------------------

    private fun hasNotificationPermission(): Boolean =
        ActivityCompat.checkSelfPermission(
            context, android.Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        }
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun receiverIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, PomodoroReceiver::class.java).apply { this.action = action }
        return PendingIntent.getBroadcast(context, requestCode, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun phaseColor(phase: Phase?): Int =
        if (phase == Phase.BREAK) Color.rgb(46, 139, 87) else Color.rgb(178, 34, 34)

    /**
     * Notificación FIJA (silenciosa) mientras corre el temporizador.
     * Muestra una cuenta regresiva que Android actualiza solo (cronómetro),
     * así no hay que enviar una notificación nueva cada segundo.
     */
    private fun showProgressNotification(paused: Boolean) {
        if (!hasNotificationPermission()) return
        val phase = _currentPhase.value
        val esConcentracion = phase != Phase.BREAK

        val titulo = when {
            paused -> "⏸️ Pomodoro en pausa"
            esConcentracion -> "🎯 Concentración en curso"
            else -> "☕ Descanso en curso"
        }
        val texto = when {
            paused -> "Quedan ${formatTime(timeRemainingInMillis)}. Toca Reanudar cuando estés listo."
            esConcentracion -> "Pomodoro #${pomodorosCompletados + 1} · Silencia distracciones"
            else -> "Aléjate de la pantalla y estira un poco"
        }

        val builder = NotificationCompat.Builder(context, MainActivity.CHANNEL_PROGRESS_ID)
            .setSmallIcon(
                if (esConcentracion) R.drawable.baseline_center_focus_strong_24
                else R.drawable.baseline_free_breakfast_24
            )
            .setContentTitle(titulo)
            .setContentText(texto)
            .setColor(phaseColor(phase))
            .setContentIntent(openAppIntent())
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)      // no vuelve a sonar al actualizarse
            .setOngoing(!paused)         // fija mientras corre; se puede descartar en pausa
            .setSilent(true)
            .setProgress(
                100,
                (100 - (timeRemainingInMillis * 100 / totalTimeInMillis)).toInt(),
                false
            )

        if (paused) {
            builder.addAction(R.drawable.ic_resume, "Reanudar", receiverIntent("RESUME_TIMER", 2))
        } else {
            // Cuenta regresiva en vivo hasta la hora de fin de la fase
            builder.setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis() + timeRemainingInMillis)
                .addAction(R.drawable.baseline_pause_circle_24, "Pausar", receiverIntent("PAUSE_TIMER", 1))
        }
        if (phase == Phase.BREAK) {
            builder.addAction(R.drawable.ic_skip, "Saltar descanso", receiverIntent("SKIP_BREAK", 3))
        }
        builder.addAction(R.drawable.ic_stop, "Terminar", receiverIntent("END_TIMER", 4))

        NotificationManagerCompat.from(context).notify(PROGRESS_NOTIFICATION_ID, builder.build())
    }

    /**
     * Aviso de FIN DE FASE: este sí suena y vibra, porque el usuario
     * necesita enterarse aunque no esté mirando el celular.
     */
    private fun showPhaseEndAlert(faseTerminada: Phase) {
        if (!hasNotificationPermission()) return
        val terminoConcentracion = faseTerminada == Phase.FOCUS

        val titulo = if (terminoConcentracion) "✅ ¡Pomodoro #$pomodorosCompletados completado!"
        else "⏰ Se acabó el descanso"
        val texto = if (terminoConcentracion) "Buen trabajo. Tómate 5 minutos de descanso."
        else "Vuelve a concentrarte: empieza el Pomodoro #${pomodorosCompletados + 1}."

        val imagen = BitmapFactory.decodeResource(
            context.resources,
            if (terminoConcentracion) R.drawable.break_image else R.drawable.focus_image
        )

        val builder = NotificationCompat.Builder(context, MainActivity.CHANNEL_ID)
            .setSmallIcon(
                if (terminoConcentracion) R.drawable.baseline_free_breakfast_24
                else R.drawable.baseline_center_focus_strong_24
            )
            .setContentTitle(titulo)
            .setContentText(texto)
            .setLargeIcon(imagen)
            .setStyle(
                NotificationCompat.BigPictureStyle()
                    .bigPicture(imagen)
                    .bigLargeIcon(null as android.graphics.Bitmap?) // oculta el ícono al expandir
            )
            .setColor(phaseColor(if (terminoConcentracion) Phase.BREAK else Phase.FOCUS))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .setVibrate(if (terminoConcentracion) longArrayOf(0, 300, 200, 300) else longArrayOf(0, 600))
            .setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            .setTimeoutAfter(60_000) // desaparece sola después de 1 minuto

        if (terminoConcentracion) {
            builder.addAction(R.drawable.ic_skip, "Saltar descanso", receiverIntent("SKIP_BREAK", 3))
        }

        NotificationManagerCompat.from(context).notify(ALERT_NOTIFICATION_ID, builder.build())
    }
}