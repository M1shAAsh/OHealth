package com.openhealth

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class PulseRecord(
    val bpm: Int,
    val timestamp: Long,
    val zoneLabel: String
)

data class PulseStats(
    val count: Int,
    val minBpm: Int,
    val avgBpm: Int,
    val maxBpm: Int
)

object PulseStorage {
    private const val FILE_NAME = "pulse_history.json"

    fun getZoneLabel(bpm: Int): String = when {
        bpm < 60 -> "Покой / Сниженный"
        bpm in 60..100 -> "Норма (Покой)"
        bpm in 101..130 -> "Лёгкая нагрузка"
        bpm in 131..160 -> "Кардио-зона"
        else -> "Высокий пульс"
    }

    fun saveRecord(context: Context, bpm: Int) {
        if (bpm <= 0) return
        val list = loadHistory(context).toMutableList()
        list.add(0, PulseRecord(bpm, System.currentTimeMillis(), getZoneLabel(bpm)))
        val trimmed = list.take(100)

        val arr = JSONArray()
        for (item in trimmed) {
            arr.put(JSONObject().apply {
                put("bpm", item.bpm)
                put("timestamp", item.timestamp)
                put("zone", item.zoneLabel)
            })
        }
        File(context.filesDir, FILE_NAME).writeText(arr.toString())
    }

    fun loadHistory(context: Context): List<PulseRecord> {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            val result = mutableListOf<PulseRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                result.add(
                    PulseRecord(
                        bpm = obj.getInt("bpm"),
                        timestamp = obj.getLong("timestamp"),
                        zoneLabel = obj.optString("zone", "")
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getStats(context: Context): PulseStats {
        val list = loadHistory(context)
        if (list.isEmpty()) return PulseStats(0, 0, 0, 0)
        val bpms = list.map { it.bpm }
        return PulseStats(
            count = bpms.size,
            minBpm = bpms.minOrNull() ?: 0,
            avgBpm = bpms.average().toInt(),
            maxBpm = bpms.maxOrNull() ?: 0
        )
    }

    fun formatTime(timestamp: Long): String {
        val sdf = SimpleDateFormat("dd.MM • HH:mm", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }
}
