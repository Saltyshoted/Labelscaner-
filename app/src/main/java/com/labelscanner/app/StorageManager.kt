package com.labelscanner.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object StorageManager {
    private const val FILE_NAME = "label_scanner_data.json"

    fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())

    fun saveTabs(context: Context, tabs: List<LabelTab>) {
        try {
            val root = JSONArray()
            tabs.forEach { tab ->
                val tabObj = JSONObject().apply {
                    put("id", tab.id)
                    put("title", tab.title)
                    put("mode", tab.mode.name)
                }
                val rowsArr = JSONArray()
                tab.rows.forEach { row ->
                    val rowObj = JSONObject().apply {
                        put("id", row.id)
                        put("mainCode", row.mainCode)
                        put("secondCode", row.secondCode)
                        put("partNumber", row.partNumber)
                        put("status", row.status.name)
                        put("defectNote", row.defectNote)
                        put("defectPhotos", JSONArray(row.defectPhotos))
                        put("defectTime", row.defectTime)
                        put("dateKey", row.dateKey.ifBlank { todayKey() })
                    }
                    rowsArr.put(rowObj)
                }
                tabObj.put("rows", rowsArr)
                root.put(tabObj)
            }
            val file = File(context.filesDir, FILE_NAME)
            file.writeText(root.toString())
        } catch (_: Exception) {
            // Ігноруємо помилку запису, щоб не вбити інтерфейс
        }
    }

    fun loadTabs(context: Context): List<LabelTab> {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) {
            return defaultTabs()
        }
        return try {
            val text = file.readText()
            if (text.isBlank()) return defaultTabs()
            val root = JSONArray(text)
            val result = mutableListOf<LabelTab>()
            for (i in 0 until root.length()) {
                val tabObj = root.getJSONObject(i)
                val mode = try {
                    ScanMode.valueOf(tabObj.optString("mode", ScanMode.EDGING.name))
                } catch (_: Exception) {
                    ScanMode.EDGING
                }
                val rowsArr = tabObj.optJSONArray("rows") ?: JSONArray()
                val rows = mutableListOf<LabelRow>()
                for (j in 0 until rowsArr.length()) {
                    val r = rowsArr.getJSONObject(j)
                    val status = try {
                        OrderStatus.valueOf(r.optString("status", OrderStatus.NORMAL.name))
                    } catch (_: Exception) {
                        OrderStatus.NORMAL
                    }
                    val photos = r.optJSONArray("defectPhotos")?.let { a ->
                        List(a.length()) { a.optString(it) }.filter { it.isNotBlank() }
                    } ?: listOfNotNull(r.optString("defectPhotoPath", "").ifBlank { null })
                    rows.add(
                        LabelRow(
                            id = r.optLong("id", System.nanoTime() + j),
                            mainCode = r.optString("mainCode", ""),
                            secondCode = r.optString("secondCode", ""),
                            partNumber = r.optString("partNumber", ""),
                            status = status,
                            defectNote = r.optString("defectNote", ""),
                            defectPhotos = photos,
                            defectTime = r.optString("defectTime", ""),
                            dateKey = r.optString("dateKey", todayKey()).ifBlank { todayKey() }
                        )
                    )
                }
                result.add(
                    LabelTab(
                        id = tabObj.optLong("id", System.nanoTime() + i),
                        title = tabObj.optString("title", "Вкладка ${i + 1}"),
                        mode = mode,
                        rows = rows
                    )
                )
            }
            if (result.isEmpty()) defaultTabs() else result
        } catch (_: Exception) {
            defaultTabs()
        }
    }

    private fun defaultTabs(): List<LabelTab> = listOf(
        LabelTab(title = "Поклейка", mode = ScanMode.EDGING),
        LabelTab(title = "Порізка", mode = ScanMode.CUTTING)
    )
}
