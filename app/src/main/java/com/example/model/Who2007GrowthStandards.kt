package com.example.model

import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow

/**
 * Patrones de referencia OMS 2007 (WHO 2007 Reference) y Norma Técnica de Salud peruana (MINSA):
 * - **IMC para la Edad (IMC/E):** ESTRICTAMENTE de **61 a 228 meses cumplidos** (5 años 1 mes a 19 años 0 meses).
 *   Consulta tabla oficial mensual por sexo sin interpolación decimal entre meses ni aproximación fuera del rango.
 * - **Talla para la Edad (T/E):** de 60 a 228 meses cumplidos (5 años 0 meses a 19 años 0 meses).
 * - **Peso para la Edad (P/E):** de 60 a 120 meses cumplidos (5 años 0 meses a 10 años 0 meses; referencial).
 */
object Who2007GrowthStandards {

    internal data class LmsPoint(
        val month: Int,
        val l: Double,
        val m: Double,
        val s: Double
    )

    internal val imcBoys2007: List<LmsPoint>
        get() = Who2007BmiTables.imcBoys2007

    internal val imcGirls2007: List<LmsPoint>
        get() = Who2007BmiTables.imcGirls2007

    internal val teBoys2007: List<LmsPoint>
        get() = Who2007GrowthTables.teBoys2007

    internal val teGirls2007: List<LmsPoint>
        get() = Who2007GrowthTables.teGirls2007

    internal val peBoys2007: List<LmsPoint>
        get() = Who2007GrowthTables.peBoys2007

    internal val peGirls2007: List<LmsPoint>
        get() = Who2007GrowthTables.peGirls2007

    internal const val BMI_MIN_MONTH: Int = 61
    internal const val BMI_MAX_MONTH: Int = 228
    internal const val HEIGHT_MIN_MONTH: Int = 60
    internal const val HEIGHT_MAX_MONTH: Int = 228
    internal const val WEIGHT_MIN_MONTH: Int = 60
    internal const val WEIGHT_MAX_MONTH: Int = 120

    /**
     * Búsqueda exacta por mes cumplido sin interpolar ni aproximar fuera de la tabla mensual.
     */
    internal fun exactMonthLms(table: List<LmsPoint>, completedMonths: Int): LmsPoint? =
        table.firstOrNull { it.month == completedMonths }

    /**
     * Calcula el valor en la distribución LMS para un puntaje Z dado (`-3 .. +3`).
     */
    internal fun valueAtZ(lms: LmsPoint, z: Double): Double {
        return if (abs(lms.l) < 1e-6) {
            lms.m * exp(lms.s * z)
        } else {
            val base = (1.0 + lms.l * lms.s * z).coerceAtLeast(1e-6)
            lms.m * base.pow(1.0 / lms.l)
        }
    }

    /**
     * Interpola linealmente los parámetros (L, M, S) para edad decimal en meses (solo para T/E y P/E si se requiere).
     * **NO usar para IMC/E (5–19 años)**, el cual utiliza estrictamente `exactMonthLms(table, completedMonths)`.
     */
    internal fun interpolateLms(table: List<LmsPoint>, ageMonthsDecimal: Double): LmsPoint {
        val minX = table.first().month.toDouble()
        val maxX = table.last().month.toDouble()
        val clamped = ageMonthsDecimal.coerceIn(minX, maxX)
        for (i in 0 until table.size - 1) {
            val a = table[i]
            val b = table[i + 1]
            if (clamped >= a.month && clamped <= b.month) {
                val span = (b.month - a.month).toDouble().coerceAtLeast(1e-6)
                val t = (clamped - a.month) / span
                return LmsPoint(
                    month = a.month,
                    l = a.l + (b.l - a.l) * t,
                    m = a.m + (b.m - a.m) * t,
                    s = a.s + (b.s - a.s) * t
                )
            }
        }
        return table.last()
    }

    /**
     * Fórmula oficial OMS 2007 LMS con restricción lineal en colas extremas (|Z| > 3 DE).
     */
    internal fun computeLmsZScore(value: Double, lms: LmsPoint): Double {
        if (!value.isFinite() || value <= 0.0 || !lms.m.isFinite() || !lms.s.isFinite() || lms.s <= 0.0) {
            return Double.NaN
        }
        val rawZ = if (abs(lms.l) < 1e-6) {
            ln(value / lms.m) / lms.s
        } else {
            ((value / lms.m).pow(lms.l) - 1.0) / (lms.l * lms.s)
        }
        if (!rawZ.isFinite()) return Double.NaN
        if (abs(lms.l - 1.0) < 1e-6) return rawZ
        return when {
            rawZ > 3.0 -> {
                val sd3Pos = valueAtZ(lms, 3.0)
                val sd2Pos = valueAtZ(lms, 2.0)
                val sd23Pos = (sd3Pos - sd2Pos).coerceAtLeast(1e-4)
                3.0 + (value - sd3Pos) / sd23Pos
            }
            rawZ < -3.0 -> {
                val sd3Neg = valueAtZ(lms, -3.0)
                val sd2Neg = valueAtZ(lms, -2.0)
                val sd23Neg = (sd2Neg - sd3Neg).coerceAtLeast(1e-4)
                -3.0 + (value - sd3Neg) / sd23Neg
            }
            else -> rawZ
        }
    }

    private fun buildZCurvesFromLms(
        table: List<LmsPoint>,
        minX: Int,
        maxX: Int
    ): List<ZCurveData> {
        val pts = table.filter { it.month in minX..maxX }
        val zLevels = listOf(3, 2, 1, 0, -1, -2, -3)
        return zLevels.map { z ->
            val label = if (z > 0) "+$z" else z.toString()
            ZCurveData(
                label = label,
                zLevel = z,
                points = pts.map { lms -> lms.month.toFloat() to valueAtZ(lms, z.toDouble()).toFloat() }
            )
        }
    }

    private fun fmt(v: Double, decimals: Int): String =
        String.format(Locale.US, "%.${decimals}f", v)

    internal fun evaluate5To11Years(
        indicador: CurvaIndicador,
        sexo: SexoBiologico,
        edadMeses: Int,
        edadDias: Int,
        realEdadAMD: String,
        pesoKg: Double,
        longitudCm: Double,
        imcCalculado: Double,
        perimetroCefalicoCm: Double = Double.NaN
    ): IndicatorEvaluation = evaluate5To19Years(
        indicador = indicador,
        sexo = sexo,
        edadMeses = edadMeses,
        edadDias = edadDias,
        realEdadAMD = realEdadAMD,
        pesoKg = pesoKg,
        longitudCm = longitudCm,
        imcCalculado = imcCalculado,
        perimetroCefalicoCm = perimetroCefalicoCm
    )

    /**
     * Evalúa indicadores antropométricos para el grupo de **5 a 19 años**
     * (`edadMeses in 60..228`) usando tablas LMS oficiales OMS 2007 y criterios MINSA Perú.
     *
     * Para **IMC/E** aplica ESTRICTAMENTE de **61 a 228 meses cumplidos** con búsqueda mensual exacta
     * (`exactMonthLms`), sin interpolación decimal entre días/meses ni aproximaciones fuera de rango.
     */
    internal fun evaluate5To19Years(
        indicador: CurvaIndicador,
        sexo: SexoBiologico,
        edadMeses: Int,
        edadDias: Int,
        realEdadAMD: String,
        pesoKg: Double,
        longitudCm: Double,
        imcCalculado: Double,
        perimetroCefalicoCm: Double = Double.NaN
    ): IndicatorEvaluation {
        val isBoy = sexo == SexoBiologico.NINO
        val isWeightFinite = pesoKg.isFinite() && pesoKg.toFloat().isFinite() && pesoKg > 0.0
        val isLengthFinite = longitudCm.isFinite() && longitudCm.toFloat().isFinite() && longitudCm > 0.0
        val isImcFinite = imcCalculado.isFinite() && imcCalculado.toFloat().isFinite() && imcCalculado > 0.0
        val effectiveImc = when {
            isImcFinite -> imcCalculado
            isWeightFinite && isLengthFinite -> {
                val tallaM = longitudCm / 100.0
                if (tallaM > 0.0) pesoKg / (tallaM * tallaM) else Double.NaN
            }
            else -> Double.NaN
        }
        val hasEffectiveImc = effectiveImc.isFinite() && effectiveImc.toFloat().isFinite() && effectiveImc > 0.0
        val ageF = (edadMeses.toDouble() + (edadDias.coerceIn(0, 29) / 30.0))
            .coerceIn(HEIGHT_MIN_MONTH.toDouble(), HEIGHT_MAX_MONTH.toDouble())

        // Indicadores que NO aplican en 5 a 19 años (P/T y PC/E)
        if (indicador == CurvaIndicador.PT) {
            return IndicatorEvaluation(
                indicador = CurvaIndicador.PT,
                patientValue = pesoKg,
                patientValueFormatted = if (isWeightFinite) fmt(pesoKg, 2) else "--",
                unit = "kg",
                medianValue = Double.NaN,
                medianFormatted = "No aplica",
                normalRangeMin = Double.NaN,
                normalRangeMax = Double.NaN,
                zScore = Double.NaN,
                shortClassification = "No aplica (5–19a)",
                fullClassification = "Peso para la Talla no aplica en 5 a 19 años",
                clinicalDetail = "Conforme a NTS N° 238-MINSA/DGIESP-2025 y OMS 2007, la evaluación nutricional de 5 a 19 años emplea IMC/E (61–228m) y T/E (no P/T).",
                severity = ClassificationSeverity.NORMAL,
                activeBand = CutoffBand.NORMAL_RANGE,
                cutoffHeaderTitle = "P/T ($realEdadAMD) · No aplica en 5–19 años",
                cutoffRows = emptyList(),
                xMin = 45f,
                xMax = 110f,
                yMin = 2f,
                yMax = 28f,
                yStepValues = emptyList(),
                xTickLabels = emptyList(),
                xAxisLabel = "Estatura / Longitud corporal (cm)",
                yAxisLabel = "Peso (kg)",
                patientX = Float.NaN,
                patientY = if (isWeightFinite) pesoKg.toFloat() else Float.NaN,
                previousX = Float.NaN,
                previousY = Float.NaN,
                curves = emptyList(),
                edadAMD = realEdadAMD,
                grupoEtarioTitle = "Patrón OMS 2007 (${sexo.label}s): 5 a 19 años (60–228m)",
                isReferenceAvailable = false,
                unavailabilityTitle = "NO APLICA EN 5 A 19 AÑOS",
                unavailabilityReason = "Para niñas, niños y adolescentes de 5 a 19 años, el MINSA y la OMS 2007 sustituyen P/T por IMC para la Edad (IMC/E).",
                implementedRangeLabel = "P/T exclusivo para < 5 años (45.0 a 110.0 cm)"
            )
        }

        if (indicador == CurvaIndicador.PCE) {
            val isPcFinite = perimetroCefalicoCm.isFinite() && perimetroCefalicoCm.toFloat().isFinite() && perimetroCefalicoCm > 0.0
            return IndicatorEvaluation(
                indicador = CurvaIndicador.PCE,
                patientValue = perimetroCefalicoCm,
                patientValueFormatted = if (isPcFinite) fmt(perimetroCefalicoCm, 1) else "--",
                unit = "cm",
                medianValue = Double.NaN,
                medianFormatted = "No aplica",
                normalRangeMin = Double.NaN,
                normalRangeMax = Double.NaN,
                zScore = Double.NaN,
                shortClassification = "No disponible",
                fullClassification = "PC/E no disponible por rango de referencia",
                clinicalDetail = "El Perímetro Cefálico para la Edad (PC/E) aplica de 0 a 5 años; en 5 a 19 años se reemplaza por tamizaje opcional de Perímetro Abdominal.",
                severity = ClassificationSeverity.NORMAL,
                activeBand = CutoffBand.NORMAL_RANGE,
                cutoffHeaderTitle = "PC/E ($realEdadAMD) · Sin referencia > 5 años",
                cutoffRows = emptyList(),
                xMin = 0f,
                xMax = 60f,
                yMin = 30f,
                yMax = 58f,
                yStepValues = emptyList(),
                xTickLabels = emptyList(),
                xAxisLabel = "Edad en años y meses",
                yAxisLabel = "Perímetro Cefálico (cm)",
                patientX = Float.NaN,
                patientY = Float.NaN,
                previousX = Float.NaN,
                previousY = Float.NaN,
                curves = emptyList(),
                edadAMD = realEdadAMD,
                grupoEtarioTitle = "Patrón OMS 2007 (${sexo.label}s): 5 a 19 años (60–228m)",
                isReferenceAvailable = false,
                unavailabilityTitle = "NO DISPONIBLE POR RANGO DE REFERENCIA",
                unavailabilityReason = "El Perímetro Cefálico (PC/E) solo tiene referencia OMS de 0 a 60 meses. En 5 a 19 años utilice Perímetro Abdominal.",
                implementedRangeLabel = "0m 0d a 60m 0d (5a 0m 0d)"
            )
        }

        // IMC/E OMS 2007: aplica ESTRICTAMENTE de 61 a 228 meses cumplidos (5a 1m a 19a 0m)
        if (indicador == CurvaIndicador.IMCE && (edadMeses !in BMI_MIN_MONTH..BMI_MAX_MONTH || edadDias !in 0..29)) {
            return IndicatorEvaluation(
                indicador = CurvaIndicador.IMCE,
                patientValue = effectiveImc,
                patientValueFormatted = if (hasEffectiveImc) fmt(effectiveImc, 1) else "--",
                unit = "kg/m²",
                medianValue = Double.NaN,
                medianFormatted = "No disponible",
                normalRangeMin = Double.NaN,
                normalRangeMax = Double.NaN,
                zScore = Double.NaN,
                shortClassification = "No disponible",
                fullClassification = "IMC/E OMS 2007 no disponible fuera de 61 a 228 meses",
                clinicalDetail = "El módulo OMS 2007 de IMC para la Edad aplica estrictamente desde los 5 años 1 mes (61 meses) hasta los 19 años 0 meses (228 meses). Sin interpolación ni aproximación fuera de la tabla mensual.",
                severity = ClassificationSeverity.NORMAL,
                activeBand = CutoffBand.NORMAL_RANGE,
                cutoffHeaderTitle = "IMC/E ($realEdadAMD) · Fuera de rango OMS 2007 (61–228m)",
                cutoffRows = emptyList(),
                xMin = BMI_MIN_MONTH.toFloat(),
                xMax = BMI_MAX_MONTH.toFloat(),
                yMin = 10f,
                yMax = 38f,
                yStepValues = emptyList(),
                xTickLabels = emptyList(),
                xAxisLabel = "Edad en meses cumplidos (61 a 228 meses)",
                yAxisLabel = "IMC (kg/m²)",
                patientX = Float.NaN,
                patientY = if (hasEffectiveImc) effectiveImc.toFloat() else Float.NaN,
                previousX = Float.NaN,
                previousY = Float.NaN,
                curves = emptyList(),
                edadAMD = realEdadAMD,
                grupoEtarioTitle = "Patrón OMS 2007 (${sexo.label}s): IMC/E 61–228m",
                isReferenceAvailable = false,
                unavailabilityTitle = "NO DISPONIBLE POR RANGO DE REFERENCIA",
                unavailabilityReason = "El módulo OMS 2007 de IMC para la Edad aplica estrictamente desde los 5 años 1 mes (61 meses) hasta los 19 años 0 meses (228 meses).",
                implementedRangeLabel = "61m a 228m (5a 1m a 19a 0m)"
            )
        }

        // P/E en 5 a 19 años: válido únicamente de 60 a 120 meses (5a 0m a 10a 0m)
        if (indicador == CurvaIndicador.PE && (edadMeses > WEIGHT_MAX_MONTH || (edadMeses == WEIGHT_MAX_MONTH && edadDias > 0))) {
            return IndicatorEvaluation(
                indicador = CurvaIndicador.PE,
                patientValue = pesoKg,
                patientValueFormatted = if (isWeightFinite) fmt(pesoKg, 2) else "--",
                unit = "kg",
                medianValue = Double.NaN,
                medianFormatted = "No aplica por edad > 10 años",
                normalRangeMin = Double.NaN,
                normalRangeMax = Double.NaN,
                zScore = Double.NaN,
                shortClassification = "No aplica por edad > 10 años",
                fullClassification = "No aplica por edad > 10 años",
                clinicalDetail = "La referencia OMS 2007 de Peso para la Edad (P/E) cubre hasta los 10 años 0 meses (120 meses). En mayores de 10 años evalúe con IMC/E y T/E.",
                severity = ClassificationSeverity.NORMAL,
                activeBand = CutoffBand.NORMAL_RANGE,
                cutoffHeaderTitle = "P/E ($realEdadAMD) · No aplica por edad > 10 años",
                cutoffRows = emptyList(),
                xMin = WEIGHT_MIN_MONTH.toFloat(),
                xMax = WEIGHT_MAX_MONTH.toFloat(),
                yMin = 12f,
                yMax = 55f,
                yStepValues = emptyList(),
                xTickLabels = emptyList(),
                xAxisLabel = "Edad en años",
                yAxisLabel = "Peso (kg)",
                patientX = Float.NaN,
                patientY = if (isWeightFinite) pesoKg.toFloat() else Float.NaN,
                previousX = Float.NaN,
                previousY = Float.NaN,
                curves = emptyList(),
                edadAMD = realEdadAMD,
                grupoEtarioTitle = "Patrón OMS 2007 (${sexo.label}s): 5 a 10 años (60–120m)",
                isReferenceAvailable = false,
                unavailabilityTitle = "No aplica por edad > 10 años",
                unavailabilityReason = "No aplica por edad > 10 años: el indicador P/E OMS 2007 llega hasta los 120 meses (10a 0m). Utilice IMC/E y T/E.",
                implementedRangeLabel = "60m 0d a 120m 0d (5a 0m a 10a 0m)"
            )
        }

        // Validación de mediciones ausentes dentro de rango OMS 2007
        val hasRequiredMeasurement = when (indicador) {
            CurvaIndicador.PE -> isWeightFinite
            CurvaIndicador.TE -> isLengthFinite
            CurvaIndicador.IMCE -> isWeightFinite && isLengthFinite && hasEffectiveImc
            else -> false
        }

        if (!hasRequiredMeasurement) {
            data class MissingMeta(
                val unit: String,
                val title: String,
                val reason: String,
                val xMin: Float,
                val xMax: Float,
                val yAxis: String
            )
            val meta = when (indicador) {
                CurvaIndicador.PE -> MissingMeta(
                    unit = "kg",
                    title = "Peso no registrado",
                    reason = "Peso corporal no registrado. Ingrese una medición válida en kilogramos (kg) para graficar P/E (5–10 años).",
                    xMin = WEIGHT_MIN_MONTH.toFloat(),
                    xMax = WEIGHT_MAX_MONTH.toFloat(),
                    yAxis = "Peso (kg)"
                )
                CurvaIndicador.TE -> MissingMeta(
                    unit = "cm",
                    title = "Talla no registrada",
                    reason = "Talla corporal no registrada. Ingrese una medición válida en centímetros (cm) para graficar y clasificar T/E (5–19 años).",
                    xMin = HEIGHT_MIN_MONTH.toFloat(),
                    xMax = HEIGHT_MAX_MONTH.toFloat(),
                    yAxis = "Talla (cm)"
                )
                else -> {
                    val missingTitle = when {
                        !isWeightFinite && !isLengthFinite -> "Peso y talla no registrados"
                        !isWeightFinite -> "Peso no registrado para calcular IMC/E"
                        else -> "Talla no registrada para calcular IMC/E"
                    }
                    MissingMeta(
                        unit = "kg/m²",
                        title = missingTitle,
                        reason = "$missingTitle. Ingrese peso (kg) y talla (cm) válidos para calcular y clasificar IMC/E (61–228 meses).",
                        xMin = BMI_MIN_MONTH.toFloat(),
                        xMax = BMI_MAX_MONTH.toFloat(),
                        yAxis = "IMC (kg/m²)"
                    )
                }
            }
            return IndicatorEvaluation(
                indicador = indicador,
                patientValue = Double.NaN,
                patientValueFormatted = "--",
                unit = meta.unit,
                medianValue = Double.NaN,
                medianFormatted = "--",
                normalRangeMin = Double.NaN,
                normalRangeMax = Double.NaN,
                zScore = Double.NaN,
                shortClassification = "Sin medición",
                fullClassification = meta.title,
                clinicalDetail = meta.reason,
                severity = ClassificationSeverity.NORMAL,
                activeBand = CutoffBand.NORMAL_RANGE,
                cutoffHeaderTitle = "Puntos de Corte OMS 2007 ($realEdadAMD) · Sin medición",
                cutoffRows = emptyList(),
                xMin = meta.xMin,
                xMax = meta.xMax,
                yMin = 0f,
                yMax = 100f,
                yStepValues = emptyList(),
                xTickLabels = emptyList(),
                xAxisLabel = if (indicador == CurvaIndicador.IMCE) "Edad en meses cumplidos (61 a 228m)" else "Edad en años",
                yAxisLabel = meta.yAxis,
                patientX = Float.NaN,
                patientY = Float.NaN,
                previousX = Float.NaN,
                previousY = Float.NaN,
                curves = emptyList(),
                edadAMD = realEdadAMD,
                grupoEtarioTitle = if (indicador == CurvaIndicador.IMCE) {
                    "Patrón OMS 2007 (${sexo.label}s): IMC/E 61–228m"
                } else {
                    "Patrón OMS 2007 (${sexo.label}s): 5 a 19 años"
                },
                isReferenceAvailable = false,
                unavailabilityTitle = meta.title,
                unavailabilityReason = meta.reason,
                implementedRangeLabel = when (indicador) {
                    CurvaIndicador.PE -> "60m 0d a 120m 0d (5a 0m a 10a 0m)"
                    CurvaIndicador.IMCE -> "61m a 228m (5a 1m a 19a 0m)"
                    else -> "60m 0d a 228m 29d (5a 0m a 19a 0m)"
                }
            )
        }

        val tickLabelsBmi = listOf(
            61f to "5a1m",
            84f to "7a",
            108f to "9a",
            132f to "11a",
            156f to "13a",
            180f to "15a",
            204f to "17a",
            228f to "19a"
        )
        val tickLabels5To19 = listOf(
            60f to "5a",
            84f to "7a",
            108f to "9a",
            132f to "11a",
            156f to "13a",
            180f to "15a",
            204f to "17a",
            228f to "19a"
        )
        val tickLabels5To10 = listOf(
            60f to "5a",
            72f to "6a",
            84f to "7a",
            96f to "8a",
            108f to "9a",
            120f to "10a"
        )

        return when (indicador) {
            CurvaIndicador.IMCE -> {
                // Búsqueda mensual exacta en las tablas oficiales de campo OMS 2007 (PDFs adjuntos: 61..228m)
                val fieldRow = Who2007BmiFieldTableRepository.findExactRow(sexo, edadMeses)
                    ?: return IndicatorEvaluation(
                        indicador = CurvaIndicador.IMCE,
                        patientValue = effectiveImc,
                        patientValueFormatted = fmt(effectiveImc, 1),
                        unit = "kg/m²",
                        medianValue = Double.NaN,
                        medianFormatted = "No disponible",
                        normalRangeMin = Double.NaN,
                        normalRangeMax = Double.NaN,
                        zScore = Double.NaN,
                        shortClassification = "No disponible",
                        fullClassification = "IMC/E OMS 2007 no disponible para $edadMeses meses",
                        clinicalDetail = "No existe fila mensual oficial OMS 2007 para $edadMeses meses cumplidos.",
                        severity = ClassificationSeverity.NORMAL,
                        activeBand = CutoffBand.NORMAL_RANGE,
                        cutoffHeaderTitle = "IMC/E ($realEdadAMD) · Sin fila mensual",
                        cutoffRows = emptyList(),
                        xMin = 60f,
                        xMax = BMI_MAX_MONTH.toFloat(),
                        yMin = 12f,
                        yMax = 36f,
                        yStepValues = emptyList(),
                        xTickLabels = emptyList(),
                        xAxisLabel = "Edad (años y meses cumplidos)",
                        yAxisLabel = "IMC (kg/m²)",
                        patientX = Float.NaN,
                        patientY = effectiveImc.toFloat(),
                        previousX = Float.NaN,
                        previousY = Float.NaN,
                        curves = emptyList(),
                        edadAMD = realEdadAMD,
                        grupoEtarioTitle = "Referencia OMS 2007 (${sexo.label}s): IMC/E 5 a 19 años",
                        isReferenceAvailable = false,
                        unavailabilityTitle = "NO DISPONIBLE POR RANGO DE REFERENCIA",
                        unavailabilityReason = "Sin fila mensual exacta en la tabla oficial OMS 2007 (61 a 228 meses).",
                        implementedRangeLabel = "61m a 228m (5a 1m a 19a 0m)"
                    )

                val m3Neg = fieldRow.sdMinus3
                val m2Neg = fieldRow.sdMinus2
                val m1Neg = fieldRow.sdMinus1
                val median = fieldRow.median
                val p1Pos = fieldRow.sdPlus1
                val p2Pos = fieldRow.sdPlus2
                val p3Pos = fieldRow.sdPlus3
                val z = Who2007BmiFieldTableRepository.computeZScoreFromFieldRow(effectiveImc, fieldRow)

                // Reglas oficiales OMS 2007 (bmifa-*-z-5-19-labels.pdf) / MINSA sobre cortes exactos del PDF:
                // > +2 DE: Obesidad
                // > +1 DE a <= +2 DE: Sobrepeso
                // -2 DE a +1 DE: Normal
                // >= -3 DE a < -2 DE: Delgadez
                // < -3 DE: Delgadez severa
                val eps = 1e-9
                val band = when {
                    effectiveImc > p2Pos + eps -> CutoffBand.ABOVE_PLUS_2
                    effectiveImc > p1Pos + eps -> CutoffBand.PLUS_1_TO_2
                    effectiveImc >= m2Neg - eps -> CutoffBand.NORMAL_MINUS_2_TO_PLUS_1
                    effectiveImc >= m3Neg - eps -> CutoffBand.MINUS_2_TO_3
                    else -> CutoffBand.BELOW_MINUS_3
                }
                val severity = when (band) {
                    CutoffBand.ABOVE_PLUS_2, CutoffBand.BELOW_MINUS_3 -> ClassificationSeverity.SEVERE
                    CutoffBand.PLUS_1_TO_2, CutoffBand.MINUS_2_TO_3 -> ClassificationSeverity.WARNING
                    CutoffBand.NORMAL_MINUS_2_TO_PLUS_1 -> ClassificationSeverity.NORMAL
                    else -> ClassificationSeverity.NORMAL
                }
                val (shortClass, fullClass, detail) = when (band) {
                    CutoffBand.ABOVE_PLUS_2 -> Triple(
                        "Obesidad",
                        "Obesidad (IMC/E)",
                        "IMC superior a +2 DE (Referencia OMS 2007 · mes exacto ${edadMeses}m [${fieldRow.yearMonthLabel}])."
                    )
                    CutoffBand.PLUS_1_TO_2 -> Triple(
                        "Sobrepeso",
                        "Sobrepeso (IMC/E)",
                        "IMC entre > +1 DE y +2 DE (Referencia OMS 2007 · mes exacto ${edadMeses}m [${fieldRow.yearMonthLabel}])."
                    )
                    CutoffBand.NORMAL_MINUS_2_TO_PLUS_1 -> Triple(
                        "Normal",
                        "Normal (IMC/E)",
                        "IMC adecuado para la edad (-2 DE a +1 DE; Referencia OMS 2007 · mes exacto ${edadMeses}m [${fieldRow.yearMonthLabel}])."
                    )
                    CutoffBand.MINUS_2_TO_3 -> Triple(
                        "Delgadez",
                        "Delgadez (IMC/E)",
                        "IMC entre -3 DE y < -2 DE (Referencia OMS 2007 · mes exacto ${edadMeses}m [${fieldRow.yearMonthLabel}])."
                    )
                    else -> Triple(
                        "Delgadez severa",
                        "Delgadez severa (IMC/E)",
                        "IMC inferior a -3 DE (Referencia OMS 2007 · mes exacto ${edadMeses}m [${fieldRow.yearMonthLabel}])."
                    )
                }

                val rows = listOf(
                    CutoffRowSpec(
                        band = CutoffBand.ABOVE_PLUS_2,
                        title = "Obesidad",
                        subtitle = "> +2 DE (+3 DE: ${fmt(p3Pos, 1)} kg/m²)",
                        rangeText = "> ${fmt(p2Pos, 1)} kg/m²",
                        severity = ClassificationSeverity.SEVERE,
                        isSelected = band == CutoffBand.ABOVE_PLUS_2
                    ),
                    CutoffRowSpec(
                        band = CutoffBand.PLUS_1_TO_2,
                        title = "Sobrepeso",
                        subtitle = "> +1 DE a +2 DE",
                        rangeText = "${fmt(p1Pos, 1)} - ${fmt(p2Pos, 1)} kg/m²",
                        severity = ClassificationSeverity.WARNING,
                        isSelected = band == CutoffBand.PLUS_1_TO_2
                    ),
                    CutoffRowSpec(
                        band = CutoffBand.NORMAL_MINUS_2_TO_PLUS_1,
                        title = "Normal",
                        subtitle = "-2 DE a +1 DE (-1 DE: ${fmt(m1Neg, 1)} · Med: ${fmt(median, 1)})",
                        rangeText = "${fmt(m2Neg, 1)} - ${fmt(p1Pos, 1)} kg/m²",
                        severity = ClassificationSeverity.NORMAL,
                        isSelected = band == CutoffBand.NORMAL_MINUS_2_TO_PLUS_1
                    ),
                    CutoffRowSpec(
                        band = CutoffBand.MINUS_2_TO_3,
                        title = "Delgadez",
                        subtitle = "-3 DE a < -2 DE",
                        rangeText = "${fmt(m3Neg, 1)} - ${fmt(m2Neg, 1)} kg/m²",
                        severity = ClassificationSeverity.WARNING,
                        isSelected = band == CutoffBand.MINUS_2_TO_3
                    ),
                    CutoffRowSpec(
                        band = CutoffBand.BELOW_MINUS_3,
                        title = "Delgadez severa",
                        subtitle = "< -3 Desviaciones Estándar",
                        rangeText = "< ${fmt(m3Neg, 1)} kg/m²",
                        severity = ClassificationSeverity.SEVERE,
                        isSelected = band == CutoffBand.BELOW_MINUS_3
                    )
                )

                IndicatorEvaluation(
                    indicador = CurvaIndicador.IMCE,
                    patientValue = effectiveImc,
                    patientValueFormatted = fmt(effectiveImc, 1),
                    unit = "kg/m²",
                    medianValue = median,
                    medianFormatted = "${fmt(median, 1)} kg/m²",
                    normalRangeMin = m2Neg,
                    normalRangeMax = p1Pos,
                    zScore = z,
                    shortClassification = shortClass,
                    fullClassification = fullClass,
                    clinicalDetail = detail,
                    severity = severity,
                    activeBand = band,
                    cutoffHeaderTitle = "Referencia OMS 2007 · Mes exacto ${edadMeses}m (${fieldRow.yearMonthLabel})",
                    cutoffRows = rows,
                    xMin = 60f,
                    xMax = BMI_MAX_MONTH.toFloat(),
                    yMin = 12f,
                    yMax = 36f,
                    yStepValues = (12..36 step 2).toList(),
                    xTickLabels = tickLabels5To19,
                    xAxisLabel = "Edad (años y meses cumplidos)",
                    yAxisLabel = "IMC (kg/m²)",
                    // Sincronización exacta: mes cumplido entero vs IMC exacto calculado
                    patientX = edadMeses.toFloat(),
                    patientY = effectiveImc.toFloat(),
                    previousX = Float.NaN,
                    previousY = Float.NaN,
                    curves = Who2007BmiFieldTableRepository.buildZCurves(
                        sexo = sexo,
                        zLevels = listOf(3, 2, 1, 0, -1, -2, -3)
                    ),
                    edadAMD = realEdadAMD,
                    grupoEtarioTitle = "Referencia OMS 2007 (${sexo.label}s): IMC/E 5 a 19 años (61–228m)",
                    isReferenceAvailable = true,
                    implementedRangeLabel = "61m a 228m (5a 1m a 19a 0m)"
                )
            }

            CurvaIndicador.TE -> {
                val table = if (isBoy) teBoys2007 else teGirls2007
                val lms = interpolateLms(table, ageF)
                val z = computeLmsZScore(longitudCm, lms)
                val m3Neg = valueAtZ(lms, -3.0)
                val m2Neg = valueAtZ(lms, -2.0)
                val median = lms.m
                val p2Pos = valueAtZ(lms, 2.0)
                val p3Pos = valueAtZ(lms, 3.0)

                val band = when {
                    z > 3.0 -> CutoffBand.ABOVE_PLUS_3
                    z > 2.0 -> CutoffBand.PLUS_2_TO_3
                    z >= -2.0 -> CutoffBand.NORMAL_RANGE
                    z >= -3.0 -> CutoffBand.MINUS_2_TO_3
                    else -> CutoffBand.BELOW_MINUS_3
                }
                val severity = when (band) {
                    CutoffBand.BELOW_MINUS_3 -> ClassificationSeverity.SEVERE
                    CutoffBand.MINUS_2_TO_3, CutoffBand.PLUS_2_TO_3, CutoffBand.ABOVE_PLUS_3 -> ClassificationSeverity.WARNING
                    else -> ClassificationSeverity.NORMAL
                }
                val (shortClass, fullClass, detail) = when (band) {
                    CutoffBand.ABOVE_PLUS_3, CutoffBand.PLUS_2_TO_3 -> Triple(
                        "Talla alta",
                        "Talla alta (T/E)",
                        "Estatura por encima de +2.0 DE para la edad (criterio MINSA / OMS 2007, 5–19 años)"
                    )
                    CutoffBand.NORMAL_RANGE -> Triple(
                        "Normal",
                        "Normal (T/E)",
                        "Crecimiento lineal adecuado para la edad (-2.0 a +2.0 DE)"
                    )
                    CutoffBand.MINUS_2_TO_3 -> Triple(
                        "Talla baja",
                        "Talla baja (T/E)",
                        "Retardo del crecimiento lineal entre -3.0 y -2.0 DE (criterio MINSA / OMS 2007, 5–19 años)"
                    )
                    else -> Triple(
                        "Talla baja severa",
                        "Talla baja severa (T/E)",
                        "Talla muy baja severa por debajo de -3.0 DE (criterio MINSA / OMS 2007, 5–19 años)"
                    )
                }

                val rows = listOf(
                    CutoffRowSpec(
                        band = CutoffBand.ABOVE_PLUS_3,
                        title = "Talla alta (> +3 DE)",
                        subtitle = "> +3.0 Desviaciones Estándar",
                        rangeText = "> ${fmt(p3Pos, 1)} cm",
                        severity = ClassificationSeverity.WARNING,
                        isSelected = band == CutoffBand.ABOVE_PLUS_3
                    ),
                    CutoffRowSpec(
                        band = CutoffBand.PLUS_2_TO_3,
                        title = "Talla alta",
                        subtitle = "> +2.0 a +3.0 DE",
                        rangeText = "${fmt(p2Pos, 1)} - ${fmt(p3Pos, 1)} cm",
                        severity = ClassificationSeverity.WARNING,
                        isSelected = band == CutoffBand.PLUS_2_TO_3
                    ),
                    CutoffRowSpec(
                        band = CutoffBand.NORMAL_RANGE,
                        title = "Normal",
                        subtitle = "-2.0 DE a +2.0 DE (Mediana: ${fmt(median, 1)} cm)",
                        rangeText = "${fmt(m2Neg, 1)} - ${fmt(p2Pos, 1)} cm",
                        severity = ClassificationSeverity.NORMAL,
                        isSelected = band == CutoffBand.NORMAL_RANGE
                    ),
                    CutoffRowSpec(
                        band = CutoffBand.MINUS_2_TO_3,
                        title = "Talla baja",
                        subtitle = "-3.0 a < -2.0 DE",
                        rangeText = "${fmt(m3Neg, 1)} - ${fmt(m2Neg, 1)} cm",
                        severity = ClassificationSeverity.WARNING,
                        isSelected = band == CutoffBand.MINUS_2_TO_3
                    ),
                    CutoffRowSpec(
                        band = CutoffBand.BELOW_MINUS_3,
                        title = "Talla baja severa",
                        subtitle = "< -3.0 Desviaciones Estándar",
                        rangeText = "< ${fmt(m3Neg, 1)} cm",
                        severity = ClassificationSeverity.SEVERE,
                        isSelected = band == CutoffBand.BELOW_MINUS_3
                    )
                )

                val dynYMin = minOf(90f, (longitudCm.toFloat() - 5f).coerceAtLeast(70f))
                val dynYMax = maxOf(200f, longitudCm.toFloat() + 6f)
                val ySteps = (dynYMin.toInt()..dynYMax.toInt() step 15).toList()

                IndicatorEvaluation(
                    indicador = CurvaIndicador.TE,
                    patientValue = longitudCm,
                    patientValueFormatted = fmt(longitudCm, 1),
                    unit = "cm",
                    medianValue = median,
                    medianFormatted = "${fmt(median, 1)} cm",
                    normalRangeMin = m2Neg,
                    normalRangeMax = p2Pos,
                    zScore = z,
                    shortClassification = shortClass,
                    fullClassification = fullClass,
                    clinicalDetail = detail,
                    severity = severity,
                    activeBand = band,
                    cutoffHeaderTitle = "Puntos de Corte MINSA / OMS 2007 ($realEdadAMD)",
                    cutoffRows = rows,
                    xMin = HEIGHT_MIN_MONTH.toFloat(),
                    xMax = HEIGHT_MAX_MONTH.toFloat(),
                    yMin = dynYMin,
                    yMax = dynYMax,
                    yStepValues = ySteps,
                    xTickLabels = tickLabels5To19,
                    xAxisLabel = "Edad en años (5 a 19 años)",
                    yAxisLabel = "Talla (cm)",
                    patientX = ageF.toFloat(),
                    patientY = longitudCm.toFloat(),
                    previousX = Float.NaN,
                    previousY = Float.NaN,
                    curves = buildZCurvesFromLms(table, HEIGHT_MIN_MONTH, HEIGHT_MAX_MONTH),
                    edadAMD = realEdadAMD,
                    grupoEtarioTitle = "Patrón OMS 2007 (${sexo.label}s): 5 a 19 años (60–228m)",
                    isReferenceAvailable = true,
                    implementedRangeLabel = "60m 0d a 228m 29d (5a 0m a 19a 0m)"
                )
            }

            CurvaIndicador.PE -> {
                val table = if (isBoy) peBoys2007 else peGirls2007
                val lms = interpolateLms(table, ageF.coerceAtMost(WEIGHT_MAX_MONTH.toDouble()))
                val z = computeLmsZScore(pesoKg, lms)
                val m3Neg = valueAtZ(lms, -3.0)
                val m2Neg = valueAtZ(lms, -2.0)
                val median = lms.m
                val p2Pos = valueAtZ(lms, 2.0)
                val p3Pos = valueAtZ(lms, 3.0)

                val band = when {
                    z > 3.0 -> CutoffBand.ABOVE_PLUS_3
                    z > 2.0 -> CutoffBand.PLUS_2_TO_3
                    z >= -2.0 -> CutoffBand.NORMAL_RANGE
                    z >= -3.0 -> CutoffBand.MINUS_2_TO_3
                    else -> CutoffBand.BELOW_MINUS_3
                }
                val severity = when (band) {
                    CutoffBand.BELOW_MINUS_3, CutoffBand.ABOVE_PLUS_3 -> ClassificationSeverity.SEVERE
                    CutoffBand.MINUS_2_TO_3, CutoffBand.PLUS_2_TO_3 -> ClassificationSeverity.WARNING
                    else -> ClassificationSeverity.NORMAL
                }
                val (shortClass, fullClass, detail) = when (band) {
                    CutoffBand.ABOVE_PLUS_3 -> Triple(
                        "Peso muy elevado",
                        "Peso muy elevado para la edad (P/E referencial)",
                        "Indicador referencial P/E > +3.0 DE; confirmar estado nutricional con IMC/E"
                    )
                    CutoffBand.PLUS_2_TO_3 -> Triple(
                        "Peso elevado",
                        "Peso elevado para la edad (P/E referencial)",
                        "Indicador referencial P/E entre +2.0 y +3.0 DE; confirmar con IMC/E"
                    )
                    CutoffBand.NORMAL_RANGE -> Triple(
                        "Normal",
                        "Peso adecuado para la edad (P/E referencial)",
                        "Indicador referencial dentro de rango esperado (-2.0 a +2.0 DE)"
                    )
                    CutoffBand.MINUS_2_TO_3 -> Triple(
                        "Bajo peso",
                        "Bajo peso para la edad (P/E referencial)",
                        "Indicador referencial entre -3.0 y -2.0 DE; correlacionar con IMC/E y T/E"
                    )
                    else -> Triple(
                        "Bajo peso severo",
                        "Bajo peso severo para la edad (P/E referencial)",
                        "Indicador referencial por debajo de -3.0 DE"
                    )
                }

                val rows = listOf(
                    CutoffRowSpec(
                        band = CutoffBand.ABOVE_PLUS_3,
                        title = "Peso muy elevado",
                        subtitle = "> +3.0 DE (Referencial P/E)",
                        rangeText = "> ${fmt(p3Pos, 2)} kg",
                        severity = ClassificationSeverity.SEVERE,
                        isSelected = band == CutoffBand.ABOVE_PLUS_3
                    ),
                    CutoffRowSpec(
                        band = CutoffBand.PLUS_2_TO_3,
                        title = "Peso elevado",
                        subtitle = "> +2.0 a +3.0 DE (Referencial P/E)",
                        rangeText = "${fmt(p2Pos, 2)} - ${fmt(p3Pos, 2)} kg",
                        severity = ClassificationSeverity.WARNING,
                        isSelected = band == CutoffBand.PLUS_2_TO_3
                    ),
                    CutoffRowSpec(
                        band = CutoffBand.NORMAL_RANGE,
                        title = "Normal",
                        subtitle = "-2.0 DE a +2.0 DE (Mediana: ${fmt(median, 2)} kg)",
                        rangeText = "${fmt(m2Neg, 2)} - ${fmt(p2Pos, 2)} kg",
                        severity = ClassificationSeverity.NORMAL,
                        isSelected = band == CutoffBand.NORMAL_RANGE
                    ),
                    CutoffRowSpec(
                        band = CutoffBand.MINUS_2_TO_3,
                        title = "Bajo peso",
                        subtitle = "-3.0 a < -2.0 DE (Referencial P/E)",
                        rangeText = "${fmt(m3Neg, 2)} - ${fmt(m2Neg, 2)} kg",
                        severity = ClassificationSeverity.WARNING,
                        isSelected = band == CutoffBand.MINUS_2_TO_3
                    ),
                    CutoffRowSpec(
                        band = CutoffBand.BELOW_MINUS_3,
                        title = "Bajo peso severo",
                        subtitle = "< -3.0 DE (Referencial P/E)",
                        rangeText = "< ${fmt(m3Neg, 2)} kg",
                        severity = ClassificationSeverity.SEVERE,
                        isSelected = band == CutoffBand.BELOW_MINUS_3
                    )
                )

                val dynYMin = minOf(12f, (pesoKg.toFloat() - 2f).coerceAtLeast(8f))
                val dynYMax = maxOf(55f, pesoKg.toFloat() + 3f)
                val ySteps = (15..dynYMax.toInt() step 5).toList()

                IndicatorEvaluation(
                    indicador = CurvaIndicador.PE,
                    patientValue = pesoKg,
                    patientValueFormatted = fmt(pesoKg, 2),
                    unit = "kg",
                    medianValue = median,
                    medianFormatted = "${fmt(median, 2)} kg",
                    normalRangeMin = m2Neg,
                    normalRangeMax = p2Pos,
                    zScore = z,
                    shortClassification = shortClass,
                    fullClassification = fullClass,
                    clinicalDetail = detail,
                    severity = severity,
                    activeBand = band,
                    cutoffHeaderTitle = "Puntos de Corte OMS 2007 · P/E Referencial ($realEdadAMD)",
                    cutoffRows = rows,
                    xMin = WEIGHT_MIN_MONTH.toFloat(),
                    xMax = WEIGHT_MAX_MONTH.toFloat(),
                    yMin = dynYMin,
                    yMax = dynYMax,
                    yStepValues = ySteps,
                    xTickLabels = tickLabels5To10,
                    xAxisLabel = "Edad en años (5 a 10 años · ref. P/E)",
                    yAxisLabel = "Peso (kg)",
                    patientX = ageF.toFloat().coerceAtMost(WEIGHT_MAX_MONTH.toFloat()),
                    patientY = pesoKg.toFloat(),
                    previousX = Float.NaN,
                    previousY = Float.NaN,
                    curves = buildZCurvesFromLms(table, WEIGHT_MIN_MONTH, WEIGHT_MAX_MONTH),
                    edadAMD = realEdadAMD,
                    grupoEtarioTitle = "Patrón OMS 2007 (${sexo.label}s): 5 a 10 años (60–120m · ref.)",
                    isReferenceAvailable = true,
                    implementedRangeLabel = "60m 0d a 120m 0d (5a 0m a 10a 0m)"
                )
            }

            else -> error("Unreachable indicator for 5-19y")
        }
    }

    internal fun evaluateGlobal5To11Years(
        realEdadAMD: String,
        edadMeses: Int,
        edadDias: Int,
        peEval: IndicatorEvaluation,
        teEval: IndicatorEvaluation,
        imcEval: IndicatorEvaluation
    ): GlobalDiagnosticSummary = evaluateGlobal5To19Years(
        realEdadAMD = realEdadAMD,
        edadMeses = edadMeses,
        edadDias = edadDias,
        peEval = peEval,
        teEval = teEval,
        imcEval = imcEval
    )

    /**
     * Dictamen nutricional global MINSA / OMS 2007 (5 a 19 años) basado en **IMC/E** (61–228m, principal) y **T/E** (60–228m).
     * No evalúa P/T ni PC/E en este grupo etario.
     */
    internal fun evaluateGlobal5To19Years(
        realEdadAMD: String,
        edadMeses: Int,
        edadDias: Int,
        peEval: IndicatorEvaluation,
        teEval: IndicatorEvaluation,
        imcEval: IndicatorEvaluation
    ): GlobalDiagnosticSummary {
        val imcApplicableByAge = edadMeses in BMI_MIN_MONTH..BMI_MAX_MONTH && edadDias in 0..29
        val imcReady = imcApplicableByAge && imcEval.isReferenceAvailable && imcEval.zScore.isFinite()
        val teReady = teEval.isReferenceAvailable && teEval.zScore.isFinite()

        if (!imcReady && !teReady) {
            return GlobalDiagnosticSummary(
                title = "Sin mediciones antropométricas (5–19 años)",
                zGlobal = Double.NaN,
                description = "Registre peso (kg) y talla (cm) para emitir el diagnóstico nutricional MINSA (IMC/E y T/E) para $realEdadAMD.",
                severity = ClassificationSeverity.NORMAL,
                pcZScore = Double.NaN,
                pcMedian = Double.NaN,
                pcClassification = "No aplica (5–19 años)",
                pcSeverity = ClassificationSeverity.NORMAL,
                pcPercentileText = "No aplica",
                pesoPrevioEstimadoKg = 0.0,
                gananciaGramosMes = 0,
                gananciaGramosDia = 0,
                minimoGramosMesEsperado = 0,
                minimoGramosDiaEsperado = 0,
                catchUpBadgeText = "5–19 años",
                gananciaStatusTitle = "Evaluación OMS 2007 (IMC/E + T/E)",
                gananciaSeverity = ClassificationSeverity.NORMAL,
                isAvailable = false,
                pcAvailable = false,
                unavailabilityReason = "Registre peso (kg) y talla (cm) para calcular IMC/E y T/E.",
                availableIndicatorsCount = 0,
                outOfRangeIndicators = buildList {
                    if (!imcApplicableByAge) add("IMC/E (aplica 61–228m)")
                },
                completeness = GlobalDiagnosisCompleteness.UNAVAILABLE
            )
        }

        val zGlobal = if (imcReady) imcEval.zScore else teEval.zScore
        val imcLabel = if (imcReady) imcEval.shortClassification else "Pendiente IMC/E"
        val teLabel = if (teReady) teEval.shortClassification else "Pendiente T/E"

        val title = when {
            imcReady && teReady -> {
                if (imcEval.activeBand == CutoffBand.NORMAL_MINUS_2_TO_PLUS_1 &&
                    teEval.activeBand == CutoffBand.NORMAL_RANGE
                ) {
                    "Estado Nutricional Normal (IMC/E y T/E)"
                } else {
                    "${imcEval.shortClassification} (IMC/E) · ${teEval.shortClassification} (T/E)"
                }
            }
            imcReady -> "${imcEval.shortClassification} (IMC/E)"
            else -> "${teEval.shortClassification} (T/E)"
        }

        val severity = listOfNotNull(
            imcEval.severity.takeIf { imcReady },
            teEval.severity.takeIf { teReady }
        ).maxByOrNull {
            when (it) {
                ClassificationSeverity.NORMAL -> 0
                ClassificationSeverity.WARNING -> 1
                ClassificationSeverity.SEVERE -> 2
            }
        } ?: ClassificationSeverity.NORMAL

        val imcText = when {
            !imcApplicableByAge -> "IMC/E OMS 2007: aplica estrictamente de 61 a 228 meses (5a 1m a 19a 0m)."
            imcReady -> "IMC/E: $imcLabel (${imcEval.patientValueFormatted} kg/m², Z ${String.format(Locale.US, "%+.2f", imcEval.zScore)} DE)."
            else -> "IMC/E: requiere peso y talla."
        }
        val teText = if (teReady) {
            "T/E: $teLabel (${teEval.patientValueFormatted} cm, Z ${String.format(Locale.US, "%+.2f", teEval.zScore)} DE)."
        } else {
            "T/E: requiere talla."
        }

        val missingCount = (!imcReady).let { if (it) 1 else 0 } + (!teReady).let { if (it) 1 else 0 }
        val completeness = if (missingCount == 0) {
            GlobalDiagnosisCompleteness.COMPLETE
        } else {
            GlobalDiagnosisCompleteness.PARTIAL
        }
        val availableCount = listOf(imcReady, teReady).count { it }
        val outOfRange = buildList {
            if (!imcApplicableByAge) add("IMC/E (aplica 61–228m)")
        }

        return GlobalDiagnosticSummary(
            title = title,
            zGlobal = zGlobal,
            description = "$imcText $teText Evaluación MINSA 5–19 años (sin P/T ni edad corregida).",
            severity = severity,
            pcZScore = Double.NaN,
            pcMedian = Double.NaN,
            pcClassification = "No aplica (5–19 años)",
            pcSeverity = ClassificationSeverity.NORMAL,
            pcPercentileText = "No aplica",
            pesoPrevioEstimadoKg = 0.0,
            gananciaGramosMes = 0,
            gananciaGramosDia = 0,
            minimoGramosMesEsperado = 0,
            minimoGramosDiaEsperado = 0,
            catchUpBadgeText = if (imcReady) imcEval.shortClassification else teEval.shortClassification,
            gananciaStatusTitle = "Criterio MINSA 5–19 años (IMC/E + T/E)",
            gananciaSeverity = severity,
            isAvailable = true,
            pcAvailable = false,
            unavailabilityReason = "",
            availableIndicatorsCount = availableCount,
            outOfRangeIndicators = outOfRange,
            completeness = completeness
        )
    }
}
