package com.bpareja.pomodorotec

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.bpareja.pomodorotec.pomodoro.PomodoroViewModel
import androidx.activity.viewModels
import com.bpareja.pomodorotec.pomodoro.PomodoroScreen


class MainActivity : ComponentActivity() {

    private val viewModel: PomodoroViewModel by viewModels()


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        viewModel.updateTimerData()

        setContent {
            PomodoroScreen(viewModel)
        }
        // Crear el canal de notificaciones
        createNotificationChannel()
        // Solicitar permiso para notificaciones en Android 13+
        requestNotificationPermission()

        }


    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager: NotificationManager =
                getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            // Canal de AVISOS: fin de concentración / fin de descanso (suena y vibra)
            val avisos = NotificationChannel(
                CHANNEL_ID, "Avisos de fase", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Avisa cuando termina la concentración o el descanso"
                enableVibration(true)
            }

            // Canal de PROGRESO: notificación fija con la cuenta regresiva (silencioso)
            val progreso = NotificationChannel(
                CHANNEL_PROGRESS_ID, "Progreso del Pomodoro", NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Muestra el tiempo restante mientras el temporizador corre"
                setShowBadge(false)
            }

            notificationManager.createNotificationChannel(avisos)
            notificationManager.createNotificationChannel(progreso)
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this, android.Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                    REQUEST_CODE
                )
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "pomodoro_channel"
        const val CHANNEL_PROGRESS_ID = "pomodoro_progress"
        private const val REQUEST_CODE = 1
        const val NOTIFICATION_ID = 1
    }
}