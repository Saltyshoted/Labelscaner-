package com.labelscanner.app

object LabelParser {

    // Повний рядок основного коду з номером деталі та копіями: "81-2990528 - 35 1/1"
    private val fullMainRegex = Regex(
        """\b([A-Za-z0-9]{2,4}-\d{5,9})\s*[-–—]\s*(\d{1,4})(?:\s+(\d{1,3}\s*/\s*\d{1,3}))?"""
    )

    // Другий код (для порізки, зазвичай 00-xxxxxxx)
    private val cuttingCodeRegex = Regex("""\b(00-\d{5,9})\b""")

    // Будь-який запасний код виду XX-XXXXXX
    private val genericCodeRegex = Regex("""\b([A-Za-z]{1,4}\d?-\d{5,9}|\d{2}-\d{5,9})\b""")

    // Номер копій виду 1/1 або 3/7
    private val copyFractionRegex = Regex("""\b(\d{1,3}\s*/\s*\d{1,3})\b""")

    fun parse(rawText: String): ParsedLabel {
        val cleanText = rawText.replace(Regex("""\s*[‐‑‒–—−-]\s*"""), "-").replace("\n", " ")

        var mainCode = ""
        var secondCode = ""
        var partNumber = ""

        val fullMatch = fullMainRegex.find(cleanText)
        if (fullMatch != null) {
            mainCode = fullMatch.groupValues[1]
            val num = fullMatch.groupValues[2]
            val copy = fullMatch.groupValues[3].replace(" ", "")
            partNumber = if (copy.isNotEmpty()) "$num ($copy)" else num
        }

        val cutMatch = cuttingCodeRegex.find(cleanText)
        if (cutMatch != null) {
            secondCode = cutMatch.groupValues[1]
        }

        if (mainCode.isEmpty()) {
            val candidates = genericCodeRegex.findAll(cleanText).map { it.value }.toList()
            mainCode = candidates.firstOrNull { !it.startsWith("00-") } ?: candidates.firstOrNull().orEmpty()
        }

        if (secondCode.isEmpty()) {
            val other = genericCodeRegex.findAll(cleanText)
                .map { it.value }
                .firstOrNull { it != mainCode }
            if (other != null) secondCode = other
        }

        if (!partNumber.contains("/")) {
            val copyMatch = copyFractionRegex.find(cleanText)?.value?.replace(" ", "")
            if (copyMatch != null) {
                partNumber = if (partNumber.isNotEmpty()) "$partNumber ($copyMatch)" else copyMatch
            }
        }

        return ParsedLabel(
            mainCode = mainCode.trim(),
            secondCode = secondCode.trim(),
            partNumber = partNumber.trim()
        )
    }
}
