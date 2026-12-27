package com.example.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ClassificationSeverity
import com.example.model.IndicatorEvaluation
import com.example.model.SexoBiologico
import com.example.ui.theme.DarkGreenPill
import com.example.ui.theme.DarkRedText
import com.example.ui.theme.DarkText
import com.example.ui.theme.MutedText
import com.example.ui.theme.WarningText

// Paleta oficial fiel a los documentos PDF OMS 2007 adjuntos
private val WhoBoysFrameBlue = Color(0xFF0088CE)
private val WhoGirlsFramePink = Color(0xFFD84BA8)
private val WhoCurveBlack = Color(0xFF111827)    // +3 y -3 DE
private val WhoCurveDarkRed = Color(0xFF991B1B)  // +2 y -2 DE
private val WhoCurveOrange = Color(0xFFEA580C)   // +1 y -1 DE
private val WhoCurveGreen = Color(0xFF15803D)    // 0 DE (Mediana)
private val WhoGridMajor = Color(0xFF94A3B8)
private val WhoGridMinor = Color(0xFFE2E8F0)

private val OfficialWho2007ZLevels = listOf(3, 2, 1, 0, -1, -2, -3)

private fun whoCurveColorForZ(z: Int): Color = when (z) {
    3, -3 -> WhoCurveBlack
    2, -2 -> WhoCurveDarkRed
    1, -1 -> WhoCurveOrange
    0 -> WhoCurveGreen
    else -> WhoCurveBlack
}

/**
 * Gráfica oficial OMS 2007 en español para IMC para la edad (5 a 19 años / 61 a 228 meses),
 * fiel al documento `cht-bmifa-*-z-5-19years.pdf` utilizado por el MINSA:
 * curvas completas de puntuación Z (-3 a +3 DE), eje Y de 12 a 36 kg/m² en ambos lados,
 * marcas trimestrales (3, 6, 9) y pie «Referencia OMS 2007».
 */
@Composable
fun Who2007BmiOfficialChart(
    evaluation: IndicatorEvaluation,
    sexo: SexoBiologico,
    modifier: Modifier = Modifier
) {
    val frameColor = if (sexo == SexoBiologico.NINO) WhoBoysFrameBlue else WhoGirlsFramePink

    val badgeText = when (evaluation.severity) {
        ClassificationSeverity.SEVERE -> DarkRedText
        ClassificationSeverity.WARNING -> WarningText
        ClassificationSeverity.NORMAL -> DarkGreenPill
    }

    val yMin = 12f
    val yMax = 36f
    val visibleCurves = remember(evaluation.curves) {
        evaluation.curves.filter { it.zLevel in OfficialWho2007ZLevels }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(10.dp)
    ) {
        // Lienzo fiel a los PDFs oficiales OMS 2007 (marco azul/rosa, ejes Y ambos lados, 3 6 9)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(310.dp),
            shape = RoundedCornerShape(12.dp),
            color = frameColor
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val leftPad = 36.dp.toPx()
                val rightPad = 42.dp.toPx()
                val topPad = 12.dp.toPx()
                val bottomPad = 48.dp.toPx()

                val plotLeft = leftPad
                val plotTop = topPad
                val plotWidth = (size.width - leftPad - rightPad).coerceAtLeast(10f)
                val plotHeight = (size.height - topPad - bottomPad).coerceAtLeast(10f)
                val plotRight = plotLeft + plotWidth
                val plotBottom = plotTop + plotHeight

                val xMin = 60f   // 5 años exactos
                val xMax = 228f  // 19 años exactos

                fun mapX(months: Float): Float =
                    plotLeft + ((months - xMin) / (xMax - xMin)) * plotWidth

                fun mapY(bmi: Float): Float =
                    plotBottom - ((bmi - yMin) / (yMax - yMin)) * plotHeight

                // Fondo blanco del área de trazado
                drawRect(
                    color = Color.White,
                    topLeft = Offset(plotLeft, plotTop),
                    size = Size(plotWidth, plotHeight)
                )

                // Rejilla horizontal (subdivisiones cada 0.5 kg/m²; líneas mayores cada 2 kg/m²)
                val yStepHalf = (yMin.toInt() * 2..yMax.toInt() * 2)
                for (halfVal in yStepHalf) {
                    val yVal = halfVal / 2f
                    val yPx = mapY(yVal)
                    val isMajor = (halfVal % 4 == 0)
                    val isOneUnit = (halfVal % 2 == 0)
                    drawLine(
                        color = when {
                            isMajor -> WhoGridMajor.copy(alpha = 0.85f)
                            isOneUnit -> WhoGridMajor.copy(alpha = 0.42f)
                            else -> WhoGridMinor.copy(alpha = 0.65f)
                        },
                        start = Offset(plotLeft, yPx),
                        end = Offset(plotRight, yPx),
                        strokeWidth = if (isMajor) 1.dp.toPx() else 0.5.dp.toPx()
                    )
                }

                // Rejilla vertical (subdivisiones trimestrales cada 3 meses; líneas mayores anuales)
                for (m in 60..228 step 3) {
                    val xPx = mapX(m.toFloat())
                    val isYear = (m % 12 == 0)
                    drawLine(
                        color = if (isYear) {
                            WhoGridMajor.copy(alpha = 0.9f)
                        } else {
                            WhoGridMinor.copy(alpha = 0.85f)
                        },
                        start = Offset(xPx, plotTop),
                        end = Offset(xPx, plotBottom),
                        strokeWidth = if (isYear) 1.dp.toPx() else 0.5.dp.toPx()
                    )
                }

                // Borde interno de la gráfica
                drawRect(
                    color = Color(0xFF475569),
                    topLeft = Offset(plotLeft, plotTop),
                    size = Size(plotWidth, plotHeight),
                    style = Stroke(width = 1.dp.toPx())
                )

                val nativeCanvas = drawContext.canvas.nativeCanvas

                // Curvas oficiales OMS 2007 (-3 a +3 DE) recortadas al área blanca
                clipRect(plotLeft, plotTop, plotRight, plotBottom) {
                    for (curve in visibleCurves) {
                        if (curve.points.isEmpty()) continue
                        val path = Path()
                        curve.points.forEachIndexed { idx, (m, yVal) ->
                            val px = mapX(m)
                            val py = mapY(yVal)
                            if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        drawPath(
                            path = path,
                            color = whoCurveColorForZ(curve.zLevel),
                            style = Stroke(
                                width = if (curve.zLevel == 0) 2.2.dp.toPx() else 1.7.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }

                    // Punto exacto del paciente con guías punteadas hacia ejes X e Y
                    if (evaluation.patientX.isFinite() && evaluation.patientY.isFinite()) {
                        val px = mapX(evaluation.patientX.coerceIn(xMin, xMax))
                        val clampedYVal = evaluation.patientY.coerceIn(yMin, yMax)
                        val py = mapY(clampedYVal)

                        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                        drawLine(
                            color = badgeText.copy(alpha = 0.6f),
                            start = Offset(px, py),
                            end = Offset(px, plotBottom),
                            strokeWidth = 1.1.dp.toPx(),
                            pathEffect = dashEffect
                        )
                        drawLine(
                            color = badgeText.copy(alpha = 0.6f),
                            start = Offset(plotLeft, py),
                            end = Offset(px, py),
                            strokeWidth = 1.1.dp.toPx(),
                            pathEffect = dashEffect
                        )

                        // Halo y punto central
                        drawCircle(
                            color = badgeText.copy(alpha = 0.25f),
                            radius = 8.5.dp.toPx(),
                            center = Offset(px, py)
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 5.2.dp.toPx(),
                            center = Offset(px, py)
                        )
                        drawCircle(
                            color = badgeText,
                            radius = 3.6.dp.toPx(),
                            center = Offset(px, py)
                        )

                        // Indicador visual de borde si el IMC real supera la escala de la gráfica
                        if (evaluation.patientY > yMax) {
                            val tri = Path().apply {
                                moveTo(px, plotTop + 2.dp.toPx())
                                lineTo(px - 5.dp.toPx(), plotTop + 9.dp.toPx())
                                lineTo(px + 5.dp.toPx(), plotTop + 9.dp.toPx())
                                close()
                            }
                            drawPath(tri, color = badgeText)
                        } else if (evaluation.patientY < yMin) {
                            val tri = Path().apply {
                                moveTo(px, plotBottom - 2.dp.toPx())
                                lineTo(px - 5.dp.toPx(), plotBottom - 9.dp.toPx())
                                lineTo(px + 5.dp.toPx(), plotBottom - 9.dp.toPx())
                                close()
                            }
                            drawPath(tri, color = badgeText)
                        }
                    }
                }

                // Etiquetas de extremo derecho de cada curva (3, 2, 1, 0, -1, -2, -3)
                val curveLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 8.5.sp.toPx()
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.LEFT
                }
                for (curve in visibleCurves) {
                    val last = curve.points.lastOrNull() ?: continue
                    val ly = mapY(last.second).coerceIn(plotTop + 7f, plotBottom - 3f)
                    val zText = curve.zLevel.toString()
                    // Pequeña pastilla blanca para legibilidad perfecta sobre el marco de color
                    curveLabelPaint.color = Color.White.toArgb()
                    val tw = curveLabelPaint.measureText(zText)
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.92f),
                        topLeft = Offset(plotRight + 2.dp.toPx(), ly - 7.dp.toPx()),
                        size = Size(tw + 4.dp.toPx(), 10.dp.toPx()),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f)
                    )
                    curveLabelPaint.color = whoCurveColorForZ(curve.zLevel).toArgb()
                    nativeCanvas.drawText(zText, plotRight + 4.dp.toPx(), ly + 1.dp.toPx(), curveLabelPaint)
                }

                // Ejes Y en ambos lados (izquierdo y derecho), fiel al PDF oficial OMS 2007
                val yTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.White.toArgb()
                    textSize = 8.sp.toPx()
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                for (yTick in yMin.toInt()..yMax.toInt() step 2) {
                    val yPx = mapY(yTick.toFloat())
                    val text = yTick.toString()
                    yTickPaint.textAlign = Paint.Align.RIGHT
                    nativeCanvas.drawText(text, plotLeft - 4.dp.toPx(), yPx + 3.dp.toPx(), yTickPaint)
                    yTickPaint.textAlign = Paint.Align.LEFT
                    nativeCanvas.drawText(text, plotRight + 21.dp.toPx(), yPx + 3.dp.toPx(), yTickPaint)
                }

                // Título vertical del eje Y izquierdo: "IMC (kg/m²)"
                val yTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.White.toArgb()
                    textSize = 8.5.sp.toPx()
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                nativeCanvas.save()
                nativeCanvas.rotate(-90f, 11.dp.toPx(), plotTop + plotHeight / 2f)
                nativeCanvas.drawText("IMC (kg/m²)", 11.dp.toPx(), plotTop + plotHeight / 2f, yTitlePaint)
                nativeCanvas.restore()

                // Etiquetas del eje X: Meses (3 6 9) y Años (5..19)
                val yearPx = plotWidth / 14f
                val monthLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.White.copy(alpha = 0.92f).toArgb()
                    textSize = 5.5.sp.toPx()
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                    textAlign = Paint.Align.CENTER
                }
                val yearLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.White.toArgb()
                    textSize = 7.sp.toPx()
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val axisTagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.White.copy(alpha = 0.95f).toArgb()
                    textSize = 6.5.sp.toPx()
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.RIGHT
                }

                val monthsY = plotBottom + 11.dp.toPx()
                val yearsY = plotBottom + 23.dp.toPx()
                val titleY = plotBottom + 38.dp.toPx()

                nativeCanvas.drawText("Meses", plotLeft - 4.dp.toPx(), monthsY, axisTagPaint)
                nativeCanvas.drawText("Años", plotLeft - 4.dp.toPx(), yearsY, axisTagPaint)

                // Mostrar etiquetas 3 6 9 solo si el espacio por año lo permite con nitidez
                val showQuarterly = yearPx >= 17.dp.toPx()
                for (year in 5..19) {
                    val mStart = year * 12
                    val xYear = mapX(mStart.toFloat())
                    nativeCanvas.drawText(year.toString(), xYear, yearsY, yearLabelPaint)
                    if (year < 19 && showQuarterly) {
                        for (q in listOf(3, 6, 9)) {
                            nativeCanvas.drawText(
                                q.toString(),
                                mapX((mStart + q).toFloat()),
                                monthsY,
                                monthLabelPaint
                            )
                        }
                    } else if (year < 19) {
                        nativeCanvas.drawText(
                            "6",
                            mapX((mStart + 6).toFloat()),
                            monthsY,
                            monthLabelPaint
                        )
                    }
                }

                // Título del eje X
                val xTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.White.toArgb()
                    textSize = 9.sp.toPx()
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                nativeCanvas.drawText(
                    "Edad (años y meses cumplidos)",
                    plotLeft + plotWidth / 2f,
                    titleY,
                    xTitlePaint
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Leyenda fiel a los colores oficiales OMS 2007
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            WhoColorChip(WhoCurveGreen, "0: Med.")
            WhoColorChip(WhoCurveOrange, "±1 DE")
            WhoColorChip(WhoCurveDarkRed, "±2 DE")
            WhoColorChip(WhoCurveBlack, "±3 DE")
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Pie de gráfica oficial obligatorio
        Text(
            text = "Referencia OMS 2007",
            color = MutedText,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("who2007_chart_footer")
        )
    }
}

@Composable
private fun WhoColorChip(
    color: Color,
    text: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .width(12.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(50))
                .background(color)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = text,
            color = DarkText,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
