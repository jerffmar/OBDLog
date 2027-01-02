package com.autometrics.ferrumobd.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autometrics.ferrumobd.jni.TelemetrySnapshot
import java.util.Locale

private fun resolveFontFamily(name: String): FontFamily = when (name.lowercase(Locale.US)) {
    "jetbrains mono", "orbitron", "monospace" -> FontFamily.Monospace
    "barlow condensed" -> FontFamily.SansSerif
    else -> FontFamily.SansSerif
}

private fun resolveFontWeight(weight: Int): FontWeight = when {
    weight >= 800 -> FontWeight.ExtraBold
    weight >= 700 -> FontWeight.Bold
    weight >= 600 -> FontWeight.SemiBold
    weight >= 500 -> FontWeight.Medium
    else -> FontWeight.Normal
}

private fun resolveThresholdColor(t: ThresholdSpec, value: Float): Color {
    if (!value.isFinite()) return AccentRed
    t.critical?.let { if (value >= it) return Color(t.criticalColor) }
    t.warning?.let { if (value >= it) return Color(t.warningColor) }
    return Color(t.okColor)
}

/**
 * Dynamic Jetpack Compose renderer for `DashboardLayoutSpec` created in Ferrum Studio.
 * Performs uniform dp/sp scaling to preserve exact WYSIWYG layout across headunit DPIs.
 */
@Composable
internal fun CustomDashboardRenderer(
    spec: DashboardLayoutSpec,
    snapshot: TelemetrySnapshot,
    @Suppress("UNUSED_PARAMETER") tick: Int = 0,
    modifier: Modifier = Modifier,
) {
    val compiledCalcs = remember(spec.id, spec.version) {
        spec.calculatedFields.mapNotNull { cf ->
            StudioFormulaEngine.compile(cf.formula)?.let { cf.id to it }
        }
    }
    val stack = remember { FloatArray(32) }
    val calcValues = remember(spec.id, spec.version) { HashMap<String, Float>() }
    val sparkBuffers = remember(spec.id, spec.version) { HashMap<String, FloatArray>() }

    calcValues.clear()
    for ((cid, compiled) in compiledCalcs) {
        calcValues[cid] = compiled.evaluate(snapshot, calcValues, stack)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color(spec.backgroundColor)),
        contentAlignment = Alignment.Center,
    ) {
        val scale = spec.viewport.computeScale(maxWidth.value, maxHeight.value)
        val canvasW = (spec.viewport.widthDp * scale).dp
        val canvasH = (spec.viewport.heightDp * scale).dp

        Box(modifier = Modifier.size(canvasW, canvasH)) {
            spec.widgets.forEach { w ->
                val value = StudioFormulaEngine.readValue(w.sourceId, snapshot, calcValues)
                val accent = resolveThresholdColor(w.thresholds, value)
                val textColor = Color(w.style.textColor)
                val fontFam = resolveFontFamily(w.typography.family)
                val fontWt = resolveFontWeight(w.typography.weight)
                val valText = if (value.isFinite()) {
                    "%.${w.decimals.coerceIn(0, 4)}f".format(Locale.US, value)
                } else {
                    "N/A"
                }
                val norm = if (value.isFinite()) {
                    ((value - w.min) / (w.max - w.min).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
                } else {
                    0f
                }

                val shape = RoundedCornerShape((w.style.radiusDp * scale).dp)
                Box(
                    modifier = Modifier
                        .offset(x = (w.xDp * scale).dp, y = (w.yDp * scale).dp)
                        .size(width = (w.wDp * scale).dp, height = (w.hDp * scale).dp)
                        .alpha(w.style.opacity)
                        .clip(shape)
                        .background(Color(w.style.bgColor))
                        .border(1.dp, Color(w.style.borderColor), shape)
                        .padding((w.style.paddingDp * scale).dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when (w.type) {
                        StudioWidgetType.RADIAL_GAUGE -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(w.label, color = TextMuted, fontSize = (11f * scale).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Canvas(modifier = Modifier.fillMaxSize(0.92f)) {
                                        val d = minOf(size.width, size.height)
                                        val tl = Offset((size.width - d) / 2f, (size.height - d) / 2f)
                                        val sw = (d * 0.09f).coerceAtLeast(4f)
                                        drawArc(TrackDark, 135f, 270f, false, tl, Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
                                        drawArc(accent, 135f, 270f * norm, false, tl, Size(d, d), style = Stroke(sw, cap = StrokeCap.Round))
                                    }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(valText, fontFamily = fontFam, fontWeight = fontWt, color = textColor, fontSize = (w.typography.sizeSp * scale).sp, maxLines = 1)
                                        if (w.unit.isNotEmpty()) Text(w.unit, color = accent, fontSize = (10f * scale).sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        StudioWidgetType.LINEAR_BAR -> {
                            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                                    Text(w.label, color = TextMuted, fontSize = (11f * scale).sp, maxLines = 1)
                                    Text("$valText ${w.unit}", fontFamily = fontFam, fontWeight = fontWt, color = accent, fontSize = (minOf(w.typography.sizeSp, 22f) * scale).sp, maxLines = 1)
                                }
                                Box(modifier = Modifier.fillMaxWidth().height((12f * scale).dp).clip(FullPillShape).background(TrackDark)) {
                                    Box(modifier = Modifier.fillMaxWidth(norm).fillMaxHeight().clip(FullPillShape).background(accent))
                                }
                            }
                        }
                        StudioWidgetType.SPARKLINE_CHART -> {
                            val buf = sparkBuffers.getOrPut(w.id) { FloatArray(24) { if (value.isFinite()) value else w.min } }
                            if (value.isFinite()) {
                                System.arraycopy(buf, 1, buf, 0, buf.size - 1)
                                buf[buf.size - 1] = value
                            }
                            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(w.label, color = TextMuted, fontSize = (11f * scale).sp, maxLines = 1)
                                    Text("$valText ${w.unit}", color = accent, fontFamily = fontFam, fontWeight = fontWt, fontSize = (13f * scale).sp)
                                }
                                Canvas(modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp)) {
                                    val path = Path()
                                    val span = (w.max - w.min).coerceAtLeast(0.001f)
                                    for (i in buf.indices) {
                                        val px = (i.toFloat() / (buf.size - 1)) * size.width
                                        val py = size.height - ((buf[i] - w.min) / span).coerceIn(0f, 1f) * size.height
                                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                                    }
                                    drawPath(path, accent, style = Stroke(width = 3f, cap = StrokeCap.Round))
                                }
                            }
                        }
                        StudioWidgetType.STATUS_BADGE -> {
                            Box(
                                modifier = Modifier
                                    .clip(FullPillShape)
                                    .background(accent.copy(alpha = 0.2f))
                                    .border(1.dp, accent, FullPillShape)
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text("${w.label}: $valText ${w.unit}", color = accent, fontWeight = fontWt, fontSize = (w.typography.sizeSp * scale).sp, maxLines = 1)
                            }
                        }
                        StudioWidgetType.KPI_CARD -> {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                Text(w.label, color = TextMuted, fontSize = (11f * scale).sp, maxLines = 1)
                                Text(valText, fontFamily = fontFam, fontWeight = fontWt, color = accent, fontSize = (w.typography.sizeSp * scale).sp, maxLines = 1)
                                if (w.unit.isNotEmpty()) Text(w.unit, color = textColor, fontSize = (11f * scale).sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
