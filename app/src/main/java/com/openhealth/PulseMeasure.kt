package com.openhealth

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import kotlin.math.abs

class PulseMeasure : Service(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var heartRateSensor: Sensor? = null
    private var stepCounterSensor: Sensor? = null
    private val handler = Handler(Looper.getMainLooper())

    private val validSamples = mutableListOf<Int>()
    private var warmupSamplesCount = 0
    private var lastValidBpm = 0
    private var isPulseActive = false
    private var isStepSyncActive = false

    override fun onCreate() {
        super.onCreate()
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        heartRateSensor = findBestHeartRateSensor()
        stepCounterSensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    }

    private fun findBestHeartRateSensor(): Sensor? {
        sensorManager.getDefaultSensor(Sensor.TYPE_HEART_RATE)?.let { return it }
        return sensorManager.getSensorList(Sensor.TYPE_ALL).firstOrNull { sensor ->
            val typeStr = sensor.stringType.lowercase()
            val nameStr = sensor.name.lowercase()
            sensor.type == 65562 ||
                typeStr.contains("heart_rate") ||
                typeStr.contains("bio_hrm") ||
                nameStr.contains("heartrate") ||
                nameStr.contains("hrm") ||
                nameStr.contains("max869") ||
                nameStr.contains("adpd142")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()
        when (intent?.getStringExtra("cmd")) {
            "START" -> startMeasure()
            "STOP" -> stopMeasure(getString(R.string.pulse_status_timeout), save = false)
            "SYNC_STEPS" -> syncStepsInBackground()
        }
        return START_NOT_STICKY
    }

    private fun syncStepsInBackground() {
        StepTracker.broadcastStepsToOverlay(this, StepTracker.getTodaySteps(this))
        val sensor = stepCounterSensor
        if (sensor == null) {
            if (!isPulseActive) stopSelf()
            return
        }
        isStepSyncActive = true
        sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        handler.postDelayed({
            isStepSyncActive = false
            sensorManager.unregisterListener(this, sensor)
            if (!isPulseActive) stopSelf()
        }, 2500L)
    }

    private fun startMeasure() {
        val sensor = heartRateSensor
        if (sensor == null) {
            broadcastState(0, getString(R.string.pulse_status_sensor_not_found), isMeasuring = false, isDone = false)
            if (!isStepSyncActive) stopSelf()
            return
        }
        isPulseActive = true
        validSamples.clear()
        warmupSamplesCount = 0
        lastValidBpm = 0

        sensorManager.unregisterListener(this, sensor)
        sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        broadcastState(0, getString(R.string.pulse_status_idle), isMeasuring = true, isDone = false)

        handler.removeCallbacks(timeoutRunnable)
        handler.postDelayed(timeoutRunnable, 25_000L)
    }

    private val timeoutRunnable = Runnable {
        stopMeasure(getString(R.string.pulse_status_timeout), save = lastValidBpm > 0)
    }

    private fun stopMeasure(statusText: String, save: Boolean) {
        handler.removeCallbacks(timeoutRunnable)
        isPulseActive = false
        heartRateSensor?.let { sensorManager.unregisterListener(this, it) }

        if (save && lastValidBpm > 0) {
            PulseStorage.saveRecord(this, lastValidBpm)
        }
        broadcastState(lastValidBpm, statusText, isMeasuring = false, isDone = save && lastValidBpm > 0)
        if (!isStepSyncActive) stopSelf()
    }

    override fun onSensorChanged(event: SensorEvent?) {
        when (event?.sensor?.type) {
            Sensor.TYPE_STEP_COUNTER -> {
                val rawSteps = event.values.firstOrNull()?.toInt() ?: return
                StepTracker.onSensorStepsUpdated(this, rawSteps)
                if (isStepSyncActive) {
                    isStepSyncActive = false
                    stepCounterSensor?.let { sensorManager.unregisterListener(this, it) }
                    if (!isPulseActive) stopSelf()
                }
            }
            else -> {
                if (!isPulseActive) return
                val bpm = event?.values?.firstOrNull()?.toInt() ?: 0
                val noContact = event?.accuracy == SensorManager.SENSOR_STATUS_NO_CONTACT ||
                    event?.accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE

                if (noContact) {
                    validSamples.clear()
                    warmupSamplesCount = 0
                    broadcastState(0, getString(R.string.pulse_status_press_firmly), isMeasuring = true, isDone = false)
                    return
                }

                if (bpm > 0) {
                    if (bpm !in 40..195) return
                    if (warmupSamplesCount < 2) {
                        warmupSamplesCount++
                        broadcastState(0, getString(R.string.pulse_status_stabilizing), isMeasuring = true, isDone = false)
                        return
                    }
                    val prev = validSamples.lastOrNull()
                    if (prev != null && abs(bpm - prev) > 25) return

                    validSamples.add(bpm)
                    lastValidBpm = bpm
                    broadcastState(
                        bpm,
                        getString(R.string.pulse_status_measuring_progress, validSamples.size, 5),
                        isMeasuring = true,
                        isDone = false
                    )

                    if (validSamples.size >= 5) {
                        val sorted = validSamples.sorted()
                        val medianBpm = sorted[sorted.size / 2]
                        lastValidBpm = medianBpm
                        stopMeasure(PulseStorage.getZoneLabel(medianBpm), save = true)
                    }
                } else {
                    broadcastState(0, getString(R.string.pulse_status_starting), isMeasuring = true, isDone = false)
                }
            }
        }
    }

    private fun startForegroundNotification() {
        val channelId = "openhealth_pulse_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                getString(R.string.pulse_notif_channel),
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
            .setContentTitle(getString(R.string.pulse_notif_title))
            .setSmallIcon(R.drawable.ecg_heart)
            .build()

        startForeground(202, notification)
    }

    private fun broadcastState(bpm: Int, status: String, isMeasuring: Boolean, isDone: Boolean) {
        val overlayIntent = Intent("com.sviewoverlay.s5.ACTION_PULSE_RESULT").apply {
            setPackage("com.sviewoverlay.s5")
            putExtra("bpm", bpm)
            putExtra("status", status)
            putExtra("isMeasuring", isMeasuring)
            putExtra("isDone", isDone)
        }
        sendBroadcast(overlayIntent)

        val localIntent = Intent("com.openhealth.LOCAL_PULSE_UPDATE").apply {
            setPackage(packageName)
            putExtra("bpm", bpm)
            putExtra("status", status)
            putExtra("isMeasuring", isMeasuring)
            putExtra("isDone", isDone)
        }
        sendBroadcast(localIntent)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    override fun onBind(intent: Intent?): IBinder? = null
}
