package com.labelscanner.app

enum class ScanMode(val label: String) {
    EDGING("Поклейка (1 код)"),
    CUTTING("Порізка (2 коди)")
}

enum class OrderStatus(val title: String, val shortTitle: String, val colorHex: Long) {
    NORMAL("Нормальний", "Норма", 0xFF2E7D32),
    DEFECT("Брак", "Брак", 0xFFC62828),
    READY("Готовий до відправлення", "Готовий", 0xFF1565C0)
}

data class LabelRow(
    val id: Long = System.nanoTime(),
    val mainCode: String = "",
    val secondCode: String = "",
    val partNumber: String = "",
    val status: OrderStatus = OrderStatus.NORMAL,
    val defectNote: String = "",
    val defectPhotos: List<String> = emptyList(),
    val defectTime: String = "",
    val dateKey: String = ""
) : java.io.Serializable

data class LabelTab(
    val id: Long = System.nanoTime(),
    val title: String,
    val mode: ScanMode,
    val rows: List<LabelRow> = emptyList()
)

data class ParsedLabel(
    val mainCode: String,
    val secondCode: String,
    val partNumber: String
)


private fun String.orderKey() = filterNot { it.isWhitespace() || it in "-‐‑‒–—−" }.uppercase()

fun LabelTab.previousOrder(candidate: LabelRow): LabelRow? {
    val code = candidate.mainCode.orderKey()
    if (code.isEmpty()) return null
    // Only an unchanged, already persisted row is exempt.
    if (rows.any { it.id == candidate.id && it.mainCode.orderKey() == code }) return null
    return rows.lastOrNull { it.id != candidate.id && it.mainCode.orderKey() == code }
}
