package com.openhealth

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import androidx.core.content.edit

data class DailyStepsRecord(
    val date: String,
    val dayLabel: String,
    val steps: Int,
    val isToday: Boolean
)

data class HourlyStepsRecord(
    val hour: Int,
    val label: String,
    val steps: Int
)

object StepTracker {
    private const val PREFS_NAME = "openhealth_steps_prefs"
    private const val KEY_DATE = "current_date"
    private const val KEY_BASELINE = "baseline_steps"
    private const val KEY_TODAY_STEPS = "today_steps"
    private const val KEY_LAST_SENSOR_VAL = "last_sensor_val"
    private const val KEY_LAST_HOUR = "last_hour"
    private const val KEY_LAST_HOUR_STEPS_SNAPSHOT = "last_hour_steps_snapshot"

    private const val HISTORY_FILE = "steps_history.json"
    private const val HOURLY_FILE = "steps_hourly.json"

    private fun getTodayDateStr(): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }

    private fun getCurrentHour(): Int {
        return Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    }

    fun onSensorStepsUpdated(context: Context, rawSensorSteps: Int): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = getTodayDateStr()
        val currentHour = getCurrentHour()
        val savedDate = prefs.getString(KEY_DATE, "") ?: ""
        var baseline = prefs.getInt(KEY_BASELINE, -1)
        val lastSensorVal = prefs.getInt(KEY_LAST_SENSOR_VAL, -1)

        if (savedDate != today || baseline < 0) {
            baseline = rawSensorSteps
            prefs.edit {
                putString(KEY_DATE, today)
                    .putInt(KEY_BASELINE, baseline)
                    .putInt(KEY_LAST_SENSOR_VAL, rawSensorSteps)
                    .putInt(KEY_TODAY_STEPS, 0)
                    .putInt(KEY_LAST_HOUR, currentHour)
                    .putInt(KEY_LAST_HOUR_STEPS_SNAPSHOT, 0)
            }
            saveDailyHistory(context, today, 0)
            resetHourlyHistory(context, today)
            broadcastStepsToOverlay(context, 0)
            return 0
        }

        val prevTodaySteps = prefs.getInt(KEY_TODAY_STEPS, 0)

        if (rawSensorSteps < lastSensorVal) {
            baseline = rawSensorSteps - prevTodaySteps
        }

        val todaySteps = (rawSensorSteps - baseline).coerceAtLeast(0)
        val deltaSteps = (todaySteps - prevTodaySteps).coerceAtLeast(0)

        prefs.edit {
            putInt(KEY_BASELINE, baseline)
                .putInt(KEY_LAST_SENSOR_VAL, rawSensorSteps)
                .putInt(KEY_TODAY_STEPS, todaySteps)
                .putInt(KEY_LAST_HOUR, currentHour)
        }

        saveDailyHistory(context, today, todaySteps)
        if (deltaSteps > 0) {
            addHourlySteps(context, today, currentHour, deltaSteps)
        }
        broadcastStepsToOverlay(context, todaySteps)
        return todaySteps
    }

    fun getTodaySteps(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val today = getTodayDateStr()
        if (prefs.getString(KEY_DATE, "") != today) return 0
        return prefs.getInt(KEY_TODAY_STEPS, 0)
    }

    private fun saveDailyHistory(context: Context, dateStr: String, steps: Int) {
        val file = File(context.filesDir, HISTORY_FILE)
        val map = linkedMapOf<String, Int>()
        if (file.exists()) {
            try {
                val arr = JSONArray(file.readText())
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    map[obj.getString("date")] = obj.getInt("steps")
                }
            } catch (_: Exception) {
            }
        }
        map[dateStr] = steps

        val recentKeys = map.keys.toList().takeLast(30)
        val outArr = JSONArray()
        for (k in recentKeys) {
            outArr.put(JSONObject().apply {
                put("date", k)
                put("steps", map[k] ?: 0)
            })
        }
        file.writeText(outArr.toString())
    }

    fun getLast7DaysHistory(context: Context): List<DailyStepsRecord> {
        val file = File(context.filesDir, HISTORY_FILE)
        val map = mutableMapOf<String, Int>()
        if (file.exists()) {
            try {
                val arr = JSONArray(file.readText())
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    map[obj.getString("date")] = obj.getInt("steps")
                }
            } catch (_: Exception) {
            }
        }

        val todayStr = getTodayDateStr()
        map[todayStr] = getTodaySteps(context)

        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dayFmt = SimpleDateFormat("EE", Locale.getDefault())
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -6)

        val result = mutableListOf<DailyStepsRecord>()
        for (i in 0 until 7) {
            val dStr = dateFmt.format(cal.time)
            val label = dayFmt.format(cal.time).replaceFirstChar { it.uppercase() }
            result.add(
                DailyStepsRecord(
                    date = dStr,
                    dayLabel = label,
                    steps = map[dStr] ?: 0,
                    isToday = (dStr == todayStr)
                )
            )
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return result
    }

    private fun resetHourlyHistory(context: Context, todayStr: String) {
        val obj = JSONObject().apply {
            put("date", todayStr)
            put("hours", JSONObject())
        }
        File(context.filesDir, HOURLY_FILE).writeText(obj.toString())
    }

    private fun addHourlySteps(context: Context, todayStr: String, hour: Int, delta: Int) {
        val file = File(context.filesDir, HOURLY_FILE)
        var rootObj = JSONObject()
        if (file.exists()) {
            try {
                rootObj = JSONObject(file.readText())
            } catch (_: Exception) {
            }
        }
        if (rootObj.optString("date") != todayStr) {
            rootObj = JSONObject().apply {
                put("date", todayStr)
                put("hours", JSONObject())
            }
        }
        val hoursObj = rootObj.optJSONObject("hours") ?: JSONObject().also {
            rootObj.put("hours", it)
        }
        val key = hour.toString()
        val prev = hoursObj.optInt(key, 0)
        hoursObj.put(key, prev + delta)
        file.writeText(rootObj.toString())
    }

    fun getTodayHourlyHistory(context: Context): List<HourlyStepsRecord> {
        val todayStr = getTodayDateStr()
        val file = File(context.filesDir, HOURLY_FILE)
        val result = mutableListOf<HourlyStepsRecord>()
        if (!file.exists()) return result

        try {
            val rootObj = JSONObject(file.readText())
            if (rootObj.optString("date") != todayStr) return result
            val hoursObj = rootObj.optJSONObject("hours") ?: return result

            for (h in 23 downTo 0) {
                val st = hoursObj.optInt(h.toString(), 0)
                if (st > 0) {
                    val label = String.format(Locale.getDefault(), "%02d:00 – %02d:59", h, h)
                    result.add(HourlyStepsRecord(h, label, st))
                }
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun broadcastStepsToOverlay(context: Context, steps: Int) {
        val intent = Intent("com.sviewoverlay.s5.ACTION_STEPS_UPDATE").apply {
            setPackage("com.sviewoverlay.s5")
            putExtra("steps", steps)
        }
        context.sendBroadcast(intent)

        val localIntent = Intent("com.openhealth.LOCAL_STEPS_UPDATE").apply {
            setPackage(context.packageName)
            putExtra("steps", steps)
        }
        context.sendBroadcast(localIntent)
    }
}
