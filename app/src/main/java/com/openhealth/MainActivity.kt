package com.openhealth

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import java.util.Locale

class MainActivity : Activity(), SensorEventListener {

    private lateinit var sensorManager: SensorManager
    private var stepCounterSensor: Sensor? = null

    private lateinit var tabStepsBtn: Button
    private lateinit var tabPulseBtn: Button
    private lateinit var stepsTabContainer: LinearLayout
    private lateinit var pulseTabContainer: LinearLayout

    // Элементы вкладки "Шаги"
    private lateinit var stepsCountView: TextView
    private lateinit var stepsDetailsView: TextView
    private lateinit var stepsGoalView: TextView
    private lateinit var stepsChartView: StepsChartView
    private lateinit var hourlyStepsContainer: LinearLayout

    // Элементы вкладки "Пульс"
    private lateinit var heartIconView: ImageView
    private lateinit var bpmTextView: TextView
    private lateinit var statusTextView: TextView
    private lateinit var actionButton: Button
    private lateinit var statMinView: TextView
    private lateinit var statAvgView: TextView
    private lateinit var statMaxView: TextView
    private lateinit var historyContainer: LinearLayout

    private var pulseAnimator: ObjectAnimator? = null
    private var isMeasuring = false
    private val reqBodySensors = 2001

    private val pulseReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: Intent?) {
            when (intent?.action) {
                "com.openhealth.LOCAL_PULSE_UPDATE" -> {
                    val bpm = intent.getIntExtra("bpm", 0)
                    val status = intent.getStringExtra("status") ?: ""
                    val measuring = intent.getBooleanExtra("isMeasuring", false)
                    val done = intent.getBooleanExtra("isDone", false)

                    isMeasuring = measuring
                    updateButtonState()
                    statusTextView.text = status

                    if (bpm > 0) {
                        bpmTextView.text = bpm.toString()
                    } else if (measuring) {
                        bpmTextView.text = "--"
                    }

                    if (measuring) startHeartAnimation() else stopHeartAnimation()
                    if (done) renderPulseSection()
                }
                "com.openhealth.LOCAL_STEPS_UPDATE" -> {
                    val steps = intent.getIntExtra("steps", -1)
                    if (steps >= 0) updateStepsUI(steps)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?){
        super.onCreate(savedInstanceState)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        stepCounterSensor = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)

        val density = resources.displayMetrics.density
        val pad = (18 * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor("#121411".toColorInt())
            setPadding(pad, pad, pad, pad)
        }

        val headerView = TextView(this).apply {
            text = getString(R.string.header_title)
            textSize = 20f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        }

        // --- Панель переключения вкладок ---
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor("#1A1D19".toColorInt())
            val barPad = (4 * density).toInt()
            setPadding(barPad, barPad, barPad, barPad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (12 * density).toInt()
                bottomMargin = (12 * density).toInt()
            }
        }

        tabStepsBtn = Button(this).apply {
            text = getString(R.string.tab_steps)
            textSize = 14f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (40 * density).toInt(), 1f)
            setOnClickListener { switchTab(showSteps = true) }
        }

        tabPulseBtn = Button(this).apply {
            text = getString(R.string.tab_pulse)
            textSize = 14f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (40 * density).toInt(), 1f)
            setOnClickListener { switchTab(showSteps = false) }
        }

        tabBar.addView(tabStepsBtn)
        tabBar.addView(tabPulseBtn)

        // ==========================================
        // 1. ВКЛАДКА "ШАГИ"
        // ==========================================
        stepsTabContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val stepsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor("#1E221D".toColorInt())
            setPadding(pad, (16 * density).toInt(), pad, (16 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (14 * density).toInt()
            }
        }

        val stepsHeader = TextView(this).apply {
            text = getString(R.string.steps_header)
            textSize = 14f
            setTextColor("#99FFFFFF".toColorInt())
        }

        val stepsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(0, (4 * density).toInt(), 0, (4 * density).toInt())
        }

        stepsCountView = TextView(this).apply {
            text = "0"
            textSize = 36f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }

        stepsDetailsView = TextView(this).apply {
            text = getString(R.string.steps_details_format, 0.0, 0)
            textSize = 14f
            setTextColor("#FF81C784".toColorInt())
            setPadding((8 * density).toInt(), 0, 0, (6 * density).toInt())
        }

        stepsGoalView = TextView(this).apply {
            text = getString(R.string.steps_goal_progress, 0, 6000)
            textSize = 13f
            setTextColor("#B3FFFFFF".toColorInt())
            setPadding(0, 0, 0, (10 * density).toInt())
        }

        stepsChartView = StepsChartView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (130 * density).toInt()
            )
        }

        stepsRow.addView(stepsCountView)
        stepsRow.addView(stepsDetailsView)
        stepsCard.addView(stepsHeader)
        stepsCard.addView(stepsRow)
        stepsCard.addView(stepsGoalView)
        stepsCard.addView(stepsChartView)

        val hourlyTitle = TextView(this).apply {
            text = getString(R.string.steps_hourly_history_title)
            textSize = 16f
            setTextColor("#CCFFFFFF".toColorInt())
            setTypeface(null, Typeface.BOLD)
            setPadding(0, (2 * density).toInt(), 0, (8 * density).toInt())
        }

        val hourlyScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        hourlyStepsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        hourlyScroll.addView(hourlyStepsContainer)

        stepsTabContainer.addView(stepsCard)
        stepsTabContainer.addView(hourlyTitle)
        stepsTabContainer.addView(hourlyScroll)

        // ==========================================
        // 2. ВКЛАДКА "ПУЛЬС"
        // ==========================================
        pulseTabContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        val measureCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor("#1E221D".toColorInt())
            setPadding(pad, (18 * density).toInt(), pad, (18 * density).toInt())
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (12 * density).toInt()
            }
        }

        val heartSize = (42 * density).toInt()
        heartIconView = ImageView(this).apply {
            setImageResource(R.drawable.ecg_heart)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(heartSize, heartSize).apply {
                bottomMargin = (6 * density).toInt()
            }
        }

        val bpmRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        bpmTextView = TextView(this).apply {
            text = "--"
            textSize = 50f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }

        val unitView = TextView(this).apply {
            text = getString(R.string.bpm_unit)
            textSize = 18f
            setTextColor("#B3FFFFFF".toColorInt())
            setPadding((4 * density).toInt(), (14 * density).toInt(), 0, 0)
        }

        bpmRow.addView(bpmTextView)
        bpmRow.addView(unitView)

        statusTextView = TextView(this).apply {
            text = getString(R.string.pulse_status_idle)
            textSize = 14f
            setTextColor("#99FFFFFF".toColorInt())
            gravity = Gravity.CENTER
            setPadding(0, (6 * density).toInt(), 0, (14 * density).toInt())
        }

        actionButton = Button(this).apply {
            text = getString(R.string.btn_measure_start)
            textSize = 16f
            setTextColor(Color.WHITE)
            setBackgroundColor("#FF2E7D32".toColorInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (48 * density).toInt()
            )
            setOnClickListener {
                if (isMeasuring) sendMeasureCmd("STOP") else checkPermissionAndStart()
            }
        }

        measureCard.addView(heartIconView)
        measureCard.addView(bpmRow)
        measureCard.addView(statusTextView)
        measureCard.addView(actionButton)

        // Карточка статистики (Мин / Сред / Макс)
        val statsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor("#1E221D".toColorInt())
            setPadding((10 * density).toInt(), (12 * density).toInt(), (10 * density).toInt(), (12 * density).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (12 * density).toInt()
            }
        }

        fun createStatColumn(labelResId: Int): Pair<LinearLayout, TextView> {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val valView = TextView(this).apply {
                text = "--"
                textSize = 20f
                setTextColor(Color.WHITE)
                setTypeface(null, Typeface.BOLD)
            }
            val lblView = TextView(this).apply {
                text = getString(labelResId)
                textSize = 12f
                setTextColor("#99FFFFFF".toColorInt())
            }
            col.addView(valView)
            col.addView(lblView)
            return col to valView
        }

        val (minCol, minVal) = createStatColumn(R.string.pulse_stat_min)
        val (avgCol, avgVal) = createStatColumn(R.string.pulse_stat_avg)
        val (maxCol, maxVal) = createStatColumn(R.string.pulse_stat_max)
        statMinView = minVal
        statAvgView = avgVal
        statMaxView = maxVal

        statsRow.addView(minCol)
        statsRow.addView(avgCol)
        statsRow.addView(maxCol)

        val historyTitle = TextView(this).apply {
            text = getString(R.string.history_title)
            textSize = 16f
            setTextColor("#CCFFFFFF".toColorInt())
            setTypeface(null, Typeface.BOLD)
            setPadding(0, (2 * density).toInt(), 0, (8 * density).toInt())
        }

        val pulseScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        historyContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        pulseScroll.addView(historyContainer)

        pulseTabContainer.addView(measureCard)
        pulseTabContainer.addView(statsRow)
        pulseTabContainer.addView(historyTitle)
        pulseTabContainer.addView(pulseScroll)

        root.addView(headerView)
        root.addView(tabBar)
        root.addView(stepsTabContainer)
        root.addView(pulseTabContainer)
        setContentView(root)

        switchTab(showSteps = true)
        val initialSteps = StepTracker.getTodaySteps(this)
        updateStepsUI(initialSteps)
        StepTracker.broadcastStepsToOverlay(this, initialSteps)
        renderPulseSection()
    }

    private fun switchTab(showSteps: Boolean) {
        if (showSteps) {
            stepsTabContainer.visibility = View.VISIBLE
            pulseTabContainer.visibility = View.GONE
            tabStepsBtn.setBackgroundColor("#FF2E7D32".toColorInt())
            tabStepsBtn.setTextColor(Color.WHITE)
            tabPulseBtn.setBackgroundColor(Color.TRANSPARENT)
            tabPulseBtn.setTextColor("#99FFFFFF".toColorInt())
        } else {
            stepsTabContainer.visibility = View.GONE
            pulseTabContainer.visibility = View.VISIBLE
            tabPulseBtn.setBackgroundColor("#FFC62828".toColorInt())
            tabPulseBtn.setTextColor(Color.WHITE)
            tabStepsBtn.setBackgroundColor(Color.TRANSPARENT)
            tabStepsBtn.setTextColor("#99FFFFFF".toColorInt())
            renderPulseSection()
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter().apply {
            addAction("com.openhealth.LOCAL_PULSE_UPDATE")
            addAction("com.openhealth.LOCAL_STEPS_UPDATE")
        }
        ContextCompat.registerReceiver(
            this,
            pulseReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        stepCounterSensor?.let { sensor ->
            sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        } ?: run {
            stepsDetailsView.text = getString(R.string.steps_sensor_not_found)
        }
    }

    override fun onStop() {
        super.onStop()
        sensorManager.unregisterListener(this)
        try {
            unregisterReceiver(pulseReceiver)
        } catch (_: Exception) {
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type == Sensor.TYPE_STEP_COUNTER) {
            val rawSteps = event.values.firstOrNull()?.toInt() ?: return
            val todaySteps = StepTracker.onSensorStepsUpdated(this, rawSteps)
            updateStepsUI(todaySteps)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun updateStepsUI(steps: Int) {
        stepsCountView.text = String.format(Locale.getDefault(), "%,d", steps)
        val km = (steps * 0.75) / 1000.0
        val kcal = (steps * 0.04).toInt()
        stepsDetailsView.text = getString(R.string.steps_details_format, km, kcal)

        val goal = 6000
        val pct = ((steps * 100) / goal).coerceAtMost(999)
        stepsGoalView.text = getString(R.string.steps_goal_progress, pct, goal)

        stepsChartView.setData(StepTracker.getLast7DaysHistory(this))
        renderHourlySteps()
    }

    private fun renderHourlySteps() {
        hourlyStepsContainer.removeAllViews()
        val density = resources.displayMetrics.density
        val hourlyList = StepTracker.getTodayHourlyHistory(this)

        if (hourlyList.isEmpty()) {
            val emptyView = TextView(this).apply {
                text = getString(R.string.steps_hourly_empty)
                setTextColor("#66FFFFFF".toColorInt())
                textSize = 14f
                setPadding(0, (10 * density).toInt(), 0, 0)
            }
            hourlyStepsContainer.addView(emptyView)
            return
        }

        for ((hourLabel, stepDelta) in hourlyList) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor("#1A1D19".toColorInt())
                val p = (12 * density).toInt()
                setPadding(p, p, p, p)
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (6 * density).toInt()
                }
            }

            val timeView = TextView(this).apply {
                text = hourLabel.toString()
                textSize = 15f
                setTextColor(Color.WHITE)
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val safeSteps = (stepDelta as? Number)?.toInt() ?: stepDelta.toString().toIntOrNull() ?: 0
            val countView = TextView(this).apply {
                text = getString(R.string.steps_item_format, safeSteps)
                textSize = 15f
                setTextColor("#FF81C784".toColorInt())
                setTypeface(null, Typeface.BOLD)
            }

            row.addView(timeView)
            row.addView(countView)
            hourlyStepsContainer.addView(row)
        }
    }

    private fun checkPermissionAndStart() {
        val permsToRequest = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.BODY_SENSORS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permsToRequest.add(Manifest.permission.BODY_SENSORS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permsToRequest.add(Manifest.permission.ACTIVITY_RECOGNITION)
        }

        if (permsToRequest.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, permsToRequest.toTypedArray(), reqBodySensors)
        } else {
            sendMeasureCmd("START")
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == reqBodySensors && grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            sendMeasureCmd("START")
        } else {
            Toast.makeText(this, getString(R.string.toast_grant_sensor_permission), Toast.LENGTH_SHORT).show()
        }
    }

    private fun sendMeasureCmd(cmd: String) {
        if (cmd == "START") {
            statusTextView.text = getString(R.string.pulse_status_starting)
        }
        val intent = Intent(this, PulseMeasure::class.java).apply {
            putExtra("cmd", cmd)
        }
        val started = startService(intent)
        if (started == null) {
            statusTextView.text = getString(R.string.pulse_status_service_error)
        }
    }

    private fun updateButtonState() {
        if (isMeasuring) {
            actionButton.text = getString(R.string.btn_measure_stop)
            actionButton.setBackgroundColor("#FFC62828".toColorInt())
        } else {
            actionButton.text = getString(R.string.btn_measure_start)
            actionButton.setBackgroundColor("#FF2E7D32".toColorInt())
        }
    }

    private fun startHeartAnimation() {
        if (pulseAnimator?.isRunning == true) return
        val scaleX = PropertyValuesHolder.ofFloat("scaleX", 1f, 1.25f, 1f)
        val scaleY = PropertyValuesHolder.ofFloat("scaleY", 1f, 1.25f, 1f)
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(heartIconView, scaleX, scaleY).apply {
            duration = 700
            repeatCount = ObjectAnimator.INFINITE
            start()
        }
    }

    private fun stopHeartAnimation() {
        pulseAnimator?.cancel()
        heartIconView.scaleX = 1f
        heartIconView.scaleY = 1f
    }

    private fun renderPulseSection() {
        val records = PulseStorage.loadHistory(this)
        val stats = PulseStorage.getStats(this)

        if (stats.count > 0) {
            statMinView.text = stats.minBpm.toString()
            statAvgView.text = stats.avgBpm.toString()
            statMaxView.text = stats.maxBpm.toString()
        } else {
            statMinView.text = "--"
            statAvgView.text = "--"
            statMaxView.text = "--"
        }

        historyContainer.removeAllViews()
        val density = resources.displayMetrics.density

        if (records.isEmpty()) {
            val emptyView = TextView(this).apply {
                text = getString(R.string.history_empty)
                setTextColor("#66FFFFFF".toColorInt())
                textSize = 14f
                setPadding(0, (12 * density).toInt(), 0, 0)
            }
            historyContainer.addView(emptyView)
            return
        }

        for ((bpm, timestamp, zoneLabel) in records) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setBackgroundColor("#1A1D19".toColorInt())
                val p = (12 * density).toInt()
                setPadding(p, p, p, p)
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (6 * density).toInt()
                }
            }

            val bpmCol = TextView(this).apply {
                text = getString(R.string.history_bpm_format, bpm)
                textSize = 18f
                setTextColor(Color.WHITE)
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams((105 * density).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            }

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val zoneView = TextView(this).apply {
                text = zoneLabel
                textSize = 14f
                setTextColor("#FF81C784".toColorInt())
            }

            val dateView = TextView(this).apply {
                text = PulseStorage.formatTime(timestamp)
                textSize = 12f
                setTextColor("#80FFFFFF".toColorInt())
            }

            infoCol.addView(zoneView)
            infoCol.addView(dateView)
            row.addView(bpmCol)
            row.addView(infoCol)
            historyContainer.addView(row)
        }
    }
}
