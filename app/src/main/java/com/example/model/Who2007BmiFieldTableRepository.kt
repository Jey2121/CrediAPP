package com.example.model

import com.example.model.Who2007BmiFieldTables.BmiFieldRow

/**
 * Repositorio local de solo lectura para las tablas simplificadas de campo oficiales OMS 2007
 * (IMC para la edad, 5 a 19 años / 61 a 228 meses cumplidos exactos).
 *
 * Mantiene los 168 registros mensuales por sexo (336 filas totales, 2 352 valores exactos a 1 decimal)
 * extraídos íntegramente de:
 * - `sft-bmifa-boys-z-5-19years.pdf`
 * - `sft-bmifa-girls-z-5-19years.pdf`
 *
 * Se mantiene separado de las 4 tablas cifradas de Room v4 (`CredEdiDatabase`) para preservar
 * intacta la compatibilidad de migraciones e integridad de `user_version = 4`.
 */
object Who2007BmiFieldTableRepository {

    const val MIN_MONTH: Int = 61
    const val MAX_MONTH: Int = 228
    const val EXPECTED_ROWS_PER_SEX: Int = 168

    fun getAllRows(sexo: SexoBiologico): List<BmiFieldRow> =
        Who2007BmiFieldTables.rowsForSexo(sexo)

    fun findExactRow(sexo: SexoBiologico, completedMonths: Int): BmiFieldRow? {
        if (completedMonths !in MIN_MONTH..MAX_MONTH) return null
        return Who2007BmiFieldTables.findExactRow(sexo, completedMonths)
    }

    /**
     * Calcula el puntaje Z exacto interpolando linealmente entre las desviaciones estándar
     * adyacentes del registro mensual oficial del PDF (`-3, -2, -1, 0, +1, +2, +3 DE`).
     * En colas extremas (`< -3 DE` o `> +3 DE`) aplica la extensión lineal SD23 oficial OMS.
     */
    fun computeZScoreFromFieldRow(bmi: Double, row: BmiFieldRow): Double {
        if (!bmi.isFinite() || bmi <= 0.0) return Double.NaN
        val cutoffs = row.cutoffsList()
        if (bmi > row.sdPlus3) {
            val span = (row.sdPlus3 - row.sdPlus2).coerceAtLeast(1e-4)
            return 3.0 + (bmi - row.sdPlus3) / span
        }
        if (bmi < row.sdMinus3) {
            val span = (row.sdMinus2 - row.sdMinus3).coerceAtLeast(1e-4)
            return -3.0 + (bmi - row.sdMinus3) / span
        }
        for (i in 0 until cutoffs.size - 1) {
            val (z0, v0) = cutoffs[i]
            val (z1, v1) = cutoffs[i + 1]
            if (bmi >= v0 && bmi <= v1) {
                val span = (v1 - v0).coerceAtLeast(1e-4)
                return z0 + ((bmi - v0) / span) * (z1 - z0)
            }
        }
        return Double.NaN
    }

    /**
     * Construye las curvas Z-score a partir de los 168 registros exactos del PDF oficial.
     */
    fun buildZCurves(
        sexo: SexoBiologico,
        zLevels: List<Int> = listOf(3, 2, 1, 0, -1, -2, -3)
    ): List<ZCurveData> {
        val rows = getAllRows(sexo)
        return zLevels.map { z ->
            val label = if (z > 0) "+$z" else z.toString()
            ZCurveData(
                label = label,
                zLevel = z,
                points = rows.map { row ->
                    val y = when (z) {
                        -3 -> row.sdMinus3
                        -2 -> row.sdMinus2
                        -1 -> row.sdMinus1
                        0 -> row.median
                        1 -> row.sdPlus1
                        2 -> row.sdPlus2
                        3 -> row.sdPlus3
                        else -> row.median
                    }
                    row.months.toFloat() to y.toFloat()
                }
            )
        }
    }
}
