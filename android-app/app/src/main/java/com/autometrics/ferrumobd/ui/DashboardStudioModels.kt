package com.autometrics.ferrumobd.ui

import kotlin.math.min

enum class StudioWidgetType {
    KPI_CARD,
    RADIAL_GAUGE,
    LINEAR_BAR,
    SPARKLINE_CHART,
    STATUS_BADGE,
}

data class ViewportSpec(
    val preset: String = "1024x600@160",
    val widthPx: Int = 1024,
    val heightPx: Int = 600,
    val dpi: Int = 160,
    val safeAreaDp: Float = 0f,
) {
    val widthDp: Float get() = widthPx * 160f / dpi.coerceAtLeast(1)
    val heightDp: Float get() = heightPx * 160f / dpi.coerceAtLeast(1)

    fun computeScale(availWidthDp: Float, availHeightDp: Float): Float {
        if (widthDp <= 0f || heightDp <= 0f || availWidthDp <= 0f || availHeightDp <= 0f) return 1f
        return min(availWidthDp / widthDp, availHeightDp / heightDp).coerceIn(0.35f, 3.0f)
    }
}

data class CalculatedFieldSpec(
    val id: String,
    val label: String,
    val formula: String,
    val unit: String = "",
    val decimals: Int = 2,
)

data class ThresholdSpec(
    val warning: Float? = null,
    val critical: Float? = null,
    val okColor: Long = 0xFF29D3E8,
    val warningColor: Long = 0xFFF6B93B,
    val criticalColor: Long = 0xFFF25F5C,
)

data class TypographySpec(
    val family: String = "JetBrains Mono",
    val weight: Int = 700,
    val sizeSp: Float = 24f,
    val align: String = "center",
    val tabular: Boolean = true,
)

data class WidgetStyleSpec(
    val bgColor: Long = 0xFF191F2A,
    val borderColor: Long = 0xFF252D3D,
    val textColor: Long = 0xFFF1F5F9,
    val radiusDp: Float = 12f,
    val opacity: Float = 1f,
    val paddingDp: Float = 8f,
)

data class StudioWidgetSpec(
    val id: String,
    val type: StudioWidgetType,
    val xDp: Float,
    val yDp: Float,
    val wDp: Float,
    val hDp: Float,
    val sourceId: String,
    val label: String,
    val unit: String = "",
    val decimals: Int = 0,
    val min: Float = 0f,
    val max: Float = 100f,
    val thresholds: ThresholdSpec = ThresholdSpec(),
    val typography: TypographySpec = TypographySpec(),
    val style: WidgetStyleSpec = WidgetStyleSpec(),
)

data class DashboardLayoutSpec(
    val schemaVersion: Int = 1,
    val id: String = "",
    val name: String = "Studio",
    val version: Int = 1,
    val updatedAt: String = "",
    val backgroundColor: Long = 0xFF0F1319,
    val viewport: ViewportSpec = ViewportSpec(),
    val calculatedFields: List<CalculatedFieldSpec> = emptyList(),
    val widgets: List<StudioWidgetSpec> = emptyList(),
    val deletedAt: String? = null,
)

/**
 * Pure-Kotlin dependency-free JSON decoder for `DashboardLayoutSpec` (safe in JVM unit tests
 * without Android `org.json` stubs).
 */
object DashboardStudioCodec {
    fun parseHexColor(hex: String?, fallback: Long): Long {
        if (hex.isNullOrBlank()) return fallback
        val clean = hex.trim().removePrefix("#")
        return when (clean.length) {
            6 -> (0xFF000000L or (clean.toLongOrNull(16) ?: return fallback))
            8 -> clean.toLongOrNull(16) ?: fallback
            else -> fallback
        }
    }

    private fun extractString(json: String, key: String): String? {
        val m = Regex(""""$key"\s*:\s*"((?:\\.|[^"\\])*)"""").find(json) ?: return null
        return m.groupValues[1].replace("\\\"", "\"").replace("\\\\", "\\")
    }

    private fun extractNumber(json: String, key: String): Float? {
        val m = Regex(""""$key"\s*:\s*(-?\d+(?:\.\d+)?)""").find(json) ?: return null
        return m.groupValues[1].toFloatOrNull()
    }

    private fun extractObjectBlock(json: String, key: String): String? {
        val startKey = Regex(""""$key"\s*:\s*\{""").find(json) ?: return null
        var i = startKey.range.last
        var depth = 0
        while (i < json.length) {
            when (json[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return json.substring(startKey.range.last, i + 1)
                }
            }
            i++
        }
        return null
    }

    private fun extractArrayObjects(json: String, key: String): List<String> {
        val startKey = Regex(""""$key"\s*:\s*\[""").find(json) ?: return emptyList()
        var i = startKey.range.last + 1
        val out = mutableListOf<String>()
        var objStart = -1
        var depth = 0
        var inStr = false
        while (i < json.length) {
            val c = json[i]
            if (c == '"' && (i == 0 || json[i - 1] != '\\')) inStr = !inStr
            if (!inStr) {
                when (c) {
                    '{' -> {
                        if (depth == 0) objStart = i
                        depth++
                    }
                    '}' -> {
                        depth--
                        if (depth == 0 && objStart >= 0) {
                            out.add(json.substring(objStart, i + 1))
                            objStart = -1
                        }
                    }
                    ']' -> if (depth == 0) break
                }
            }
            i++
        }
        return out
    }

    fun decodeLayout(json: String, idFallback: String = "", versionFallback: Int = 1, nameFallback: String = "Studio"): DashboardLayoutSpec? {
        val sv = extractNumber(json, "schema_version")?.toInt() ?: return null
        if (sv != 1) return null

        val vpBlock = extractObjectBlock(json, "viewport") ?: "{}"
        val viewport = ViewportSpec(
            preset = extractString(vpBlock, "preset") ?: "1024x600@160",
            widthPx = extractNumber(vpBlock, "width_px")?.toInt() ?: 1024,
            heightPx = extractNumber(vpBlock, "height_px")?.toInt() ?: 600,
            dpi = extractNumber(vpBlock, "dpi")?.toInt() ?: 160,
            safeAreaDp = extractNumber(vpBlock, "safe_area_dp") ?: 0f,
        )

        val calcs = extractArrayObjects(json, "calculated_fields").mapNotNull { block ->
            val cid = extractString(block, "id") ?: return@mapNotNull null
            val formula = extractString(block, "formula") ?: return@mapNotNull null
            CalculatedFieldSpec(
                id = cid,
                label = extractString(block, "label") ?: cid,
                formula = formula,
                unit = extractString(block, "unit").orEmpty(),
                decimals = extractNumber(block, "decimals")?.toInt() ?: 2,
            )
        }

        val widgets = extractArrayObjects(json, "widgets").mapNotNull { block ->
            val wid = extractString(block, "id") ?: return@mapNotNull null
            val wtype = runCatching {
                StudioWidgetType.valueOf(extractString(block, "type") ?: "KPI_CARD")
            }.getOrDefault(StudioWidgetType.KPI_CARD)
            val thBlock = extractObjectBlock(block, "thresholds") ?: "{}"
            val tyBlock = extractObjectBlock(block, "typography") ?: "{}"
            val stBlock = extractObjectBlock(block, "style") ?: "{}"
            StudioWidgetSpec(
                id = wid,
                type = wtype,
                xDp = extractNumber(block, "x_dp") ?: 0f,
                yDp = extractNumber(block, "y_dp") ?: 0f,
                wDp = (extractNumber(block, "w_dp") ?: 180f).coerceAtLeast(40f),
                hDp = (extractNumber(block, "h_dp") ?: 100f).coerceAtLeast(40f),
                sourceId = extractString(block, "source_pid")
                    ?: extractString(block, "calculated_field_id")
                    ?: "PID_010C",
                label = extractString(block, "label") ?: wid,
                unit = extractString(block, "unit").orEmpty(),
                decimals = extractNumber(block, "decimals")?.toInt() ?: 0,
                min = extractNumber(block, "min") ?: 0f,
                max = extractNumber(block, "max") ?: 100f,
                thresholds = ThresholdSpec(
                    warning = extractNumber(thBlock, "warning"),
                    critical = extractNumber(thBlock, "critical"),
                    okColor = parseHexColor(extractString(thBlock, "ok_color"), 0xFF29D3E8),
                    warningColor = parseHexColor(extractString(thBlock, "warning_color"), 0xFFF6B93B),
                    criticalColor = parseHexColor(extractString(thBlock, "critical_color"), 0xFFF25F5C),
                ),
                typography = TypographySpec(
                    family = extractString(tyBlock, "family") ?: "JetBrains Mono",
                    weight = extractNumber(tyBlock, "weight")?.toInt() ?: 700,
                    sizeSp = extractNumber(tyBlock, "size_sp") ?: 24f,
                    align = extractString(tyBlock, "align") ?: "center",
                    tabular = !tyBlock.contains(""""tabular"\s*:\s*false""".toRegex()),
                ),
                style = WidgetStyleSpec(
                    bgColor = parseHexColor(extractString(stBlock, "bg"), 0xFF191F2A),
                    borderColor = parseHexColor(extractString(stBlock, "border"), 0xFF252D3D),
                    textColor = parseHexColor(extractString(stBlock, "text_color"), 0xFFF1F5F9),
                    radiusDp = extractNumber(stBlock, "radius_dp") ?: 12f,
                    opacity = (extractNumber(stBlock, "opacity") ?: 1f).coerceIn(0.2f, 1f),
                    paddingDp = extractNumber(stBlock, "padding_dp") ?: 8f,
                ),
            )
        }

        return DashboardLayoutSpec(
            schemaVersion = sv,
            id = idFallback.ifBlank { extractString(json, "id").orEmpty() },
            name = extractString(json, "name") ?: nameFallback,
            version = extractNumber(json, "version")?.toInt() ?: versionFallback,
            updatedAt = extractString(json, "updated_at").orEmpty(),
            backgroundColor = parseHexColor(extractString(json, "background_color"), 0xFF0F1319),
            viewport = viewport,
            calculatedFields = calcs,
            widgets = widgets,
        )
    }

    fun decodeSyncResponse(body: String): List<DashboardLayoutSpec> {
        return extractArrayObjects(body, "pages").mapNotNull { record ->
            val id = extractString(record, "id").orEmpty()
            val name = extractString(record, "name") ?: "Studio"
            val version = extractNumber(record, "version")?.toInt() ?: 1
            val updatedAt = extractString(record, "updated_at").orEmpty()
            val deletedAt = extractString(record, "deleted_at")
            val layoutBlock = extractObjectBlock(record, "layout_json") ?: return@mapNotNull null
            decodeLayout(layoutBlock, id, version, name)?.copy(
                id = id,
                name = name,
                version = version,
                updatedAt = updatedAt,
                deletedAt = deletedAt,
            )
        }
    }
}
