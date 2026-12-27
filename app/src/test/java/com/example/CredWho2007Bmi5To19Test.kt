package com.example

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.model.ClassificationSeverity
import com.example.model.CurvaIndicador
import com.example.model.CutoffBand
import com.example.model.EdiBirthMaturityCondition
import com.example.model.SexoBiologico
import com.example.model.Who2007BmiFieldTableRepository
import com.example.model.Who2007GrowthStandards
import com.example.model.WhoGrowthStandards
import com.example.persistence.CreatePatientMasterRequest
import com.example.persistence.CredEdiCryptoManager
import com.example.persistence.CredEdiDatabase
import com.example.persistence.CredEdiPersistenceRepository
import com.example.persistence.JvmAesGcmCipherProvider
import com.example.persistence.PatientNameStructureMode
import com.example.viewmodel.CredEdiViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

/**
 * Suite de verificación estricta del módulo IMC para la edad (BMI-for-age)
 * OMS 2007 (WHO 2007 Reference / MINSA Perú): **61 a 228 meses cumplidos exactos**.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CredWho2007Bmi5To19Test {

    @get:Rule
    val composeRule = createComposeRule()

    private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)

    private fun newInMemoryRepoAndDb(): Pair<CredEdiDatabase, CredEdiPersistenceRepository> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        val repo = CredEdiPersistenceRepository.fromDatabase(
            database = db,
            cipherProvider = JvmAesGcmCipherProvider(
                aesSecretKey = CredEdiCryptoManager.generateRandom256BitAesKey(),
                hmacSecretKey = CredEdiCryptoManager.generateRandom256BitHmacKey()
            )
        )
        return db to repo
    }

    @Test
    fun `01 valores de control obligatorios OMS 2007 coinciden exactamente a 1 decimal`() {
        val expectedRows = listOf(
            Triple(SexoBiologico.NINO, 61, listOf("12.1", "13.0", "14.1", "15.3", "16.6", "18.3", "20.2")),
            Triple(SexoBiologico.NINO, 228, listOf("15.9", "17.6", "19.6", "22.2", "25.4", "29.7", "35.5")),
            Triple(SexoBiologico.NINA, 61, listOf("11.8", "12.7", "13.9", "15.2", "16.9", "18.9", "21.3")),
            Triple(SexoBiologico.NINA, 228, listOf("14.7", "16.5", "18.7", "21.4", "25.0", "29.7", "36.2"))
        )
        val zLevels = listOf(-3.0, -2.0, -1.0, 0.0, 1.0, 2.0, 3.0)

        for ((sexo, month, expectedCutoffs) in expectedRows) {
            val table = if (sexo == SexoBiologico.NINO) {
                Who2007GrowthStandards.imcBoys2007
            } else {
                Who2007GrowthStandards.imcGirls2007
            }
            assertEquals("Tabla debe contener exactamente 168 meses (61..228)", 168, table.size)
            assertEquals(61, table.first().month)
            assertEquals(228, table.last().month)

            val lms = Who2007GrowthStandards.exactMonthLms(table, month)
            assertNotNull("Debe existir fila exacta para $sexo mes $month", lms)
            val actualCutoffs = zLevels.map { z -> fmt1(Who2007GrowthStandards.valueAtZ(lms!!, z)) }
            assertEquals("Cortes OMS 2007 para $sexo mes $month", expectedCutoffs, actualCutoffs)
        }
    }

    @Test
    fun `02 rango estricto 61 a 228 meses sin interpolacion ni aproximacion fuera de tabla`() {
        for (sexo in listOf(SexoBiologico.NINO, SexoBiologico.NINA)) {
            val table = if (sexo == SexoBiologico.NINO) {
                Who2007GrowthStandards.imcBoys2007
            } else {
                Who2007GrowthStandards.imcGirls2007
            }
            assertNull(Who2007GrowthStandards.exactMonthLms(table, 60))
            assertNull(Who2007GrowthStandards.exactMonthLms(table, 229))

            // 60m -> pertenece a OMS 0–5 años (xMax=60f), NO a OMS 2007 (xMax=228f)
            for (dias in listOf(0, 8, 29)) {
                val eval60 = WhoGrowthStandards.evaluateIndicator(
                    indicador = CurvaIndicador.IMCE,
                    sexo = sexo,
                    edadMeses = 60,
                    edadDias = dias,
                    pesoKg = 18.0,
                    longitudCm = 110.0,
                    imcCalculado = 18.0 / (1.10 * 1.10)
                )
                assertTrue("60m ${dias}d evalúa en tabla OMS 0–5", eval60.isReferenceAvailable)
                assertEquals(60f, eval60.xMax, 0f)
            }

            // 229m y 240m -> fuera de rango (> 19 años)
            for ((meses, dias) in listOf(229 to 0, 240 to 0)) {
                val eval = WhoGrowthStandards.evaluateIndicator(
                    indicador = CurvaIndicador.IMCE,
                    sexo = sexo,
                    edadMeses = meses,
                    edadDias = dias,
                    pesoKg = 50.0,
                    longitudCm = 155.0,
                    imcCalculado = 50.0 / (1.55 * 1.55)
                )
                assertFalse("IMC/E debe rechazarse en ${meses}m ${dias}d", eval.isReferenceAvailable)
                assertTrue(eval.zScore.isNaN())
                assertTrue(eval.curves.isEmpty())
            }

            // 61m y 228m -> disponibles
            for ((meses, dias) in listOf(61 to 0, 61 to 29, 228 to 0, 228 to 29)) {
                val eval = WhoGrowthStandards.evaluateIndicator(
                    indicador = CurvaIndicador.IMCE,
                    sexo = sexo,
                    edadMeses = meses,
                    edadDias = dias,
                    pesoKg = 50.0,
                    longitudCm = 155.0,
                    imcCalculado = 0.0 // fuerza cálculo exacto peso_kg / (talla_m * talla_m)
                )
                assertTrue("IMC/E debe estar disponible en ${meses}m ${dias}d", eval.isReferenceAvailable)
                assertEquals(50.0 / (1.55 * 1.55), eval.patientValue, 1e-6)
                assertEquals(meses.toFloat(), eval.patientX, 0f)
                assertEquals(eval.patientValue.toFloat(), eval.patientY, 1e-4f)
            }
        }
    }

    @Test
    fun `03 busqueda mensual exacta sin interpolacion decimal entre dias`() {
        for (sexo in listOf(SexoBiologico.NINO, SexoBiologico.NINA)) {
            for (mes in listOf(61, 150, 228)) {
                val peso = if (mes == 61) 18.0 else 55.0
                val tallaCm = if (mes == 61) 110.0 else 160.0
                val imcExacto = peso / ((tallaCm / 100.0) * (tallaCm / 100.0))

                val d0 = WhoGrowthStandards.evaluateIndicator(
                    indicador = CurvaIndicador.IMCE,
                    sexo = sexo,
                    edadMeses = mes,
                    edadDias = 0,
                    pesoKg = peso,
                    longitudCm = tallaCm,
                    imcCalculado = imcExacto
                )
                val d29 = WhoGrowthStandards.evaluateIndicator(
                    indicador = CurvaIndicador.IMCE,
                    sexo = sexo,
                    edadMeses = mes,
                    edadDias = 29,
                    pesoKg = peso,
                    longitudCm = tallaCm,
                    imcCalculado = imcExacto
                )

                assertEquals(d0.zScore, d29.zScore, 0.0)
                assertEquals(d0.medianValue, d29.medianValue, 0.0)
                assertEquals(d0.shortClassification, d29.shortClassification)
                assertEquals(d0.cutoffRows.map { it.rangeText }, d29.cutoffRows.map { it.rangeText })
                assertEquals(mes.toFloat(), d0.patientX, 0f)
                assertEquals(mes.toFloat(), d29.patientX, 0f)
            }
        }
    }

    @Test
    fun `04 clasificacion oficial MINSA con fronteras exactas y sincronizacion de curva`() {
        val row192 = Who2007BmiFieldTableRepository.findExactRow(SexoBiologico.NINO, 192)!!

        // Cortes exactos del PDF (niño 192m / 16:0): -3=15.1, -2=16.5, -1=18.2, 0=20.5, +1=23.5, +2=27.9, +3=34.8
        data class Case(val bmi: Double, val expectedLabel: String, val expectedBand: CutoffBand, val expectedSeverity: ClassificationSeverity)
        val cases = listOf(
            Case(row192.sdPlus2 + 0.1, "Obesidad", CutoffBand.ABOVE_PLUS_2, ClassificationSeverity.SEVERE),
            Case(row192.sdPlus2, "Sobrepeso", CutoffBand.PLUS_1_TO_2, ClassificationSeverity.WARNING),
            Case(row192.sdPlus1 + 0.1, "Sobrepeso", CutoffBand.PLUS_1_TO_2, ClassificationSeverity.WARNING),
            Case(row192.sdPlus1, "Normal", CutoffBand.NORMAL_MINUS_2_TO_PLUS_1, ClassificationSeverity.NORMAL),
            Case(row192.median, "Normal", CutoffBand.NORMAL_MINUS_2_TO_PLUS_1, ClassificationSeverity.NORMAL),
            Case(row192.sdMinus2, "Normal", CutoffBand.NORMAL_MINUS_2_TO_PLUS_1, ClassificationSeverity.NORMAL),
            Case(row192.sdMinus2 - 0.1, "Delgadez", CutoffBand.MINUS_2_TO_3, ClassificationSeverity.WARNING),
            Case(row192.sdMinus3, "Delgadez", CutoffBand.MINUS_2_TO_3, ClassificationSeverity.WARNING),
            Case(row192.sdMinus3 - 0.1, "Delgadez severa", CutoffBand.BELOW_MINUS_3, ClassificationSeverity.SEVERE)
        )

        for (c in cases) {
            val eval = WhoGrowthStandards.evaluateIndicator(
                indicador = CurvaIndicador.IMCE,
                sexo = SexoBiologico.NINO,
                edadMeses = 192,
                edadDias = 15,
                pesoKg = c.bmi * 1.70 * 1.70,
                longitudCm = 170.0,
                imcCalculado = 0.0
            )
            assertTrue(eval.isReferenceAvailable)
            assertEquals("BMI=${c.bmi}", c.expectedLabel, eval.shortClassification)
            assertEquals("Band BMI=${c.bmi}", c.expectedBand, eval.activeBand)
            assertEquals("Severity BMI=${c.bmi}", c.expectedSeverity, eval.severity)
            assertEquals(192f, eval.patientX, 0f)
            assertEquals(c.bmi.toFloat(), eval.patientY, 1e-3f)
            assertTrue("No debe inventar punto previo", eval.previousX.isNaN())
            assertTrue("No debe inventar punto previo", eval.previousY.isNaN())
            assertEquals(7, eval.curves.size)
            assertEquals(168, eval.curves.first().points.size)
            assertEquals(61f, eval.curves.first().points.first().first, 0f)
            assertEquals(228f, eval.curves.first().points.last().first, 0f)
        }
    }

    @Test
    fun `05 UI Calculadora Curvas y Diagnostico sincronizan adolescente de 16 y 19 años`() {
        val (db, repo) = newInMemoryRepoAndDb()
        val vm = CredEdiViewModel(
            persistenceRepository = repo,
            autoRestoreOnInit = false,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            // Adolescente de 16 años (192m exactos)
            runBlocking {
                vm.registerNewSharedPatientMasterSuspend(
                    CreatePatientMasterRequest(
                        firstNames = "Lucía",
                        lastNames = "Torres Quispe",
                        nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                        dni = "70991122",
                        fechaNacimiento = "15/06/2010",
                        sexo = SexoBiologico.NINA,
                        esPrematuro = false,
                        egSemanas = null,
                        egDias = 0,
                        ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
                        ediEgRegistrada = false,
                        activateImmediately = true
                    )
                )
            }
            vm.updateFechaEvaluacion("15/06/2026") // 16a 0m 0d = 192m
            vm.updatePesoInput("60.0")
            vm.updateLongitudInput("160.0") // IMC = 60 / 2.56 = 23.4375

            val st16 = vm.uiState.value
            assertEquals(192, st16.edadEfectivaMeses)
            assertTrue(st16.is5To19YearsOms)
            assertTrue(st16.isWho2007ImcRange)
            assertFalse(st16.isOver19YearsOutOfRange)
            assertTrue(st16.evalIMCE.isReferenceAvailable)
            assertEquals(192f, st16.evalIMCE.patientX, 0f)

            composeRule.setContent { CredEdiApp(viewModel = vm) }

            composeRule.onNodeWithTag("calculadora_imc_value")
                .performScrollTo()
                .assertTextContains("23.4", substring = true)
            composeRule.onNodeWithTag("calculadora_pt_badge")
                .performScrollTo()
                .assertTextContains(st16.evalIMCE.shortClassification, substring = true)

            composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
            composeRule.onNodeWithTag("tab_curvas").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("who_growth_chart_surface").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("who2007_mode_labels").assertDoesNotExist()
            composeRule.onNodeWithTag("who2007_mode_full").assertDoesNotExist()
            composeRule.onNodeWithTag("who2007_patient_tooltip").assertDoesNotExist()
            composeRule.onAllNodesWithText("IMC para la edad ·", substring = true).assertCountEquals(0)
            composeRule.onAllNodesWithText("5 a 19 años (puntajes Z)", substring = true).assertCountEquals(0)
            composeRule.onNodeWithTag("who2007_chart_footer")
                .performScrollTo()
                .assertTextContains("Referencia OMS 2007", substring = true)
            composeRule.onNodeWithTag("curva_summary_headline")
                .performScrollTo()
                .assertTextContains("23.4", substring = true)
                .assertTextContains(st16.evalIMCE.shortClassification, substring = true)

            composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
            composeRule.onNodeWithTag("tab_diagnostico").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("diagnostico_grid_imce_card").performScrollTo().assertIsDisplayed()

            // Límite superior exacto: 19 años 0 meses (228m)
            runBlocking {
                vm.registerNewSharedPatientMasterSuspend(
                    CreatePatientMasterRequest(
                        firstNames = "Diego",
                        lastNames = "Paredes Rojas",
                        nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                        dni = "70993344",
                        fechaNacimiento = "15/06/2007",
                        sexo = SexoBiologico.NINO,
                        esPrematuro = false,
                        egSemanas = null,
                        egDias = 0,
                        ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
                        ediEgRegistrada = false,
                        activateImmediately = true
                    )
                )
            }
            vm.updateFechaEvaluacion("15/06/2026") // 19a 0m 0d = 228m
            vm.updatePesoInput("68.0")
            vm.updateLongitudInput("175.0") // IMC = 22.204... == mediana 228m niños
            composeRule.waitForIdle()

            val st19 = vm.uiState.value
            assertEquals(228, st19.edadEfectivaMeses)
            assertTrue(st19.isWho2007ImcRange)
            assertFalse(st19.isOver19YearsOutOfRange)
            assertEquals("Normal", st19.evalIMCE.shortClassification)
            assertEquals(0.0, st19.evalIMCE.zScore, 0.05)
        } finally {
            db.close()
        }
    }

    @Test
    fun `06 integridad total de las 336 filas PDF OMS 2007 y los 13 casos criticos de redondeo oficial`() {
        for (sexo in listOf(SexoBiologico.NINO, SexoBiologico.NINA)) {
            val rows = Who2007BmiFieldTableRepository.getAllRows(sexo)
            assertEquals("Deben existir exactamente 168 registros para $sexo", 168, rows.size)
            assertEquals(61, rows.first().months)
            assertEquals(228, rows.last().months)
            assertEquals("5: 1", rows.first().yearMonthLabel)
            assertEquals("19: 0", rows.last().yearMonthLabel)
            for ((idx, row) in rows.withIndex()) {
                assertEquals(61 + idx, row.months)
                val vals = row.cutoffsList().map { it.second }
                for (i in 0 until vals.size - 1) {
                    assertTrue(
                        "Monotonía violada en $sexo mes ${row.months}: ${vals[i]} >= ${vals[i + 1]}",
                        vals[i] < vals[i + 1]
                    )
                }
            }
            assertNull(Who2007BmiFieldTableRepository.findExactRow(sexo, 60))
            assertNull(Who2007BmiFieldTableRepository.findExactRow(sexo, 229))
        }

        // Los 13 registros donde los PDF oficiales publicados difieren del redondeo LMS a 4 decimales
        val exactPdfSpotChecks = listOf(
            // Niños
            Triple(SexoBiologico.NINO, 66, "18.4") to { r: com.example.model.Who2007BmiFieldTables.BmiFieldRow -> r.sdPlus2 },
            Triple(SexoBiologico.NINO, 84, "12.3") to { r -> r.sdMinus3 },
            Triple(SexoBiologico.NINO, 130, "16.9") to { r -> r.median },
            Triple(SexoBiologico.NINO, 167, "17.0") to { r -> r.sdMinus1 },
            Triple(SexoBiologico.NINO, 187, "15.0") to { r -> r.sdMinus3 },
            Triple(SexoBiologico.NINO, 208, "28.9") to { r -> r.sdPlus2 },
            Triple(SexoBiologico.NINO, 214, "29.2") to { r -> r.sdPlus2 },
            // Niñas
            Triple(SexoBiologico.NINA, 68, "17.0") to { r -> r.sdPlus1 },
            Triple(SexoBiologico.NINA, 86, "14.0") to { r -> r.sdMinus1 },
            Triple(SexoBiologico.NINA, 172, "27.7") to { r -> r.sdPlus2 },
            Triple(SexoBiologico.NINA, 183, "20.4") to { r -> r.median },
            Triple(SexoBiologico.NINA, 184, "14.5") to { r -> r.sdMinus3 },
            Triple(SexoBiologico.NINA, 218, "29.6") to { r -> r.sdPlus2 }
        )
        for ((spec, getter) in exactPdfSpotChecks) {
            val (sexo, month, expected) = spec
            val row = Who2007BmiFieldTableRepository.findExactRow(sexo, month)!!
            assertEquals("Valor PDF exacto $sexo ${month}m", expected, fmt1(getter(row)))
        }
    }

    @Test
    fun `07 regla MINSA Curvas OMS encabezado pestañas y autoseleccion entre 0-60m 61-228m y mayor a 19 años`() {
        val vm = CredEdiViewModel(autoRestoreOnInit = false)
        vm.updateFechaEvaluacion("15/06/2026")
        vm.updateFechaNacimiento("15/06/2024") // 24m 0d -> 0 a 5 años
        vm.updatePesoInput("12.2")
        vm.updateLongitudInput("87.0")
        vm.updatePerimetroCefalicoInput("48.0")
        vm.selectTab(com.example.model.AppTab.CURVAS_OMS)

        composeRule.setContent { CredEdiApp(viewModel = vm) }
        composeRule.waitForIdle()

        // Rango 0m - 60m: 5 pestañas visibles, P/E seleccionada por defecto
        composeRule.onNodeWithTag("curva_grupo_clasificado_subtitle")
            .assertTextContains("Grupo OMS: 0 a 5 años (0m – 60m)", substring = true)
        composeRule.onNodeWithTag("indicador_pe").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_te").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_pt").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_imce").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_pce").assertIsDisplayed()
        assertEquals(CurvaIndicador.PE, vm.uiState.value.selectedIndicador)

        // 60m 0d, 60m 8d (5a 0m 8d) y 60m 29d siguen en grupo 0 a 5 años (0m – 60m), con 4 pestañas (sin PC/E por > 36m)
        for (birthDate in listOf("15/06/2021", "07/06/2021", "17/05/2021")) {
            vm.updateFechaNacimiento(birthDate)
            composeRule.waitForIdle()
            assertEquals(60, vm.uiState.value.edadEfectivaMeses)
            assertTrue("birth=$birthDate debe estar en 0–5 años", vm.uiState.value.isUnder5YearsOms)
            assertTrue("birth=$birthDate debe estar en Curvas 0–60m", vm.uiState.value.isCurvasAge0To60m)
            assertFalse("birth=$birthDate NO debe entrar a OMS 2007", vm.uiState.value.is5To19YearsOms)
            assertFalse("birth=$birthDate NO debe ocultar P/E y P/T", vm.uiState.value.isCurvasAge61To228m)
            assertTrue("birth=$birthDate debe ocultar PC/E (>36m)", vm.uiState.value.isHeadCircumferenceHiddenByAge)
            composeRule.onNodeWithTag("curva_grupo_clasificado_subtitle")
                .assertTextContains("Grupo OMS: 0 a 5 años (0m – 60m)", substring = true)
            composeRule.onNodeWithTag("indicador_pe").assertIsDisplayed()
            composeRule.onNodeWithTag("indicador_te").assertIsDisplayed()
            composeRule.onNodeWithTag("indicador_pt").assertIsDisplayed()
            composeRule.onNodeWithTag("indicador_imce").assertIsDisplayed()
            composeRule.onNodeWithTag("indicador_pce").assertDoesNotExist()
            assertTrue(vm.uiState.value.evalPE.isReferenceAvailable)
            assertTrue(vm.uiState.value.evalTE.isReferenceAvailable)
            assertTrue(vm.uiState.value.evalIMCE.isReferenceAvailable)
            assertEquals(60f, vm.uiState.value.evalPE.xMax, 0f)
        }

        // Exactamente 61m 0d (5a 1m 0d) -> inicia grupo OMS 2007 (61m – 228m), 2 pestañas, IMC/E autoseleccionada
        vm.updatePesoInput("20.0")
        vm.updateLongitudInput("112.0")
        vm.updateFechaNacimiento("15/05/2021") // 61m 0d
        composeRule.waitForIdle()
        assertEquals(61, vm.uiState.value.edadEfectivaMeses)
        assertFalse(vm.uiState.value.isUnder5YearsOms)
        assertTrue(vm.uiState.value.is5To19YearsOms)
        assertEquals(CurvaIndicador.IMCE, vm.uiState.value.selectedIndicador)
        composeRule.onNodeWithTag("curva_grupo_clasificado_subtitle")
            .assertTextContains("Grupo OMS 2007: 5 a 19 años (61m – 228m)", substring = true)
        composeRule.onNodeWithTag("curvas_out_of_range_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("indicador_imce").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_te").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_pe").assertDoesNotExist()
        composeRule.onNodeWithTag("indicador_pt").assertDoesNotExist()
        composeRule.onNodeWithTag("indicador_pce").assertDoesNotExist()

        // Cambiar fecha de nacimiento a 8 años (96m) -> sigue en OMS 2007, sin alerta gris
        vm.updatePesoInput("26.0")
        vm.updateLongitudInput("128.0")
        vm.updateFechaNacimiento("15/06/2018") // 96m 0d
        composeRule.waitForIdle()

        assertEquals(CurvaIndicador.IMCE, vm.uiState.value.selectedIndicador)
        composeRule.onNodeWithTag("curva_grupo_clasificado_subtitle")
            .assertTextContains("Grupo OMS 2007: 5 a 19 años (61m – 228m)", substring = true)
        composeRule.onNodeWithTag("curvas_out_of_range_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("indicador_imce").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_te").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_pe").assertDoesNotExist()
        composeRule.onNodeWithTag("indicador_pt").assertDoesNotExist()
        composeRule.onNodeWithTag("indicador_pce").assertDoesNotExist()
        composeRule.onNodeWithTag("who_growth_chart_surface").performScrollTo().assertIsDisplayed()

        // Regresar fecha de nacimiento a 3 años (36m 0d) -> restablece P/E y vuelve a mostrar 5 pestañas incluyendo PC/E
        vm.updateFechaNacimiento("15/06/2023") // 36m 0d
        composeRule.waitForIdle()
        assertEquals(CurvaIndicador.PE, vm.uiState.value.selectedIndicador)
        composeRule.onNodeWithTag("curva_grupo_clasificado_subtitle")
            .performScrollTo()
            .assertTextContains("Grupo OMS: 0 a 5 años (0m – 60m)", substring = true)
        composeRule.onNodeWithTag("indicador_pe").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_pt").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_pce").assertIsDisplayed()

        // Superar 19 años (229m) -> muestra "Fuera de rango (> 19 años)"
        vm.updateFechaNacimiento("15/05/2007") // 229m 0d
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("curva_grupo_clasificado_subtitle")
            .performScrollTo()
            .assertTextContains("Fuera de rango (> 19 años)", substring = true)
        composeRule.onNodeWithTag("curvas_out_of_range_banner")
            .performScrollTo()
            .assertTextContains("Fuera de rango (> 19 años)", substring = true)
    }

    @Test
    fun `08 regla MINSA visibilidad PC y PC-E hasta 36m 0d y PAb desde 5a 0m 0d`() {
        val vm = CredEdiViewModel(autoRestoreOnInit = false)
        vm.updateFechaEvaluacion("15/06/2026")
        vm.updatePesoInput("15.0")
        vm.updateLongitudInput("98.0")
        vm.updatePerimetroCefalicoInput("49.5")
        vm.updateFechaNacimiento("15/06/2023") // 36m 0d exactos -> PC visible, PAb oculto, PC/E visible
        vm.selectTab(com.example.model.AppTab.CALCULADORA)

        composeRule.setContent { CredEdiApp(viewModel = vm) }
        composeRule.waitForIdle()

        // 36m 0d (3a 0m 0d): PC visible, PAb oculto
        assertTrue(vm.uiState.value.isHeadCircumferenceEligibleAge)
        assertFalse(vm.uiState.value.isHeadCircumferenceHiddenByAge)
        assertFalse(vm.uiState.value.isAbdominalCircumferenceEligibleAge)
        composeRule.onNodeWithTag("pc_input_field").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("pa_input_field").assertDoesNotExist()

        vm.selectTab(com.example.model.AppTab.CURVAS_OMS)
        vm.selectCurvaIndicador(CurvaIndicador.PCE)
        composeRule.waitForIdle()
        assertEquals(CurvaIndicador.PCE, vm.uiState.value.selectedIndicador)
        composeRule.onNodeWithTag("indicador_pce").assertIsDisplayed()

        // 36m 1d (3a 0m 1d): PC oculto, PAb oculto, PC/E oculto y redirige a P/E
        vm.updateFechaNacimiento("14/06/2023")
        composeRule.waitForIdle()
        assertFalse(vm.uiState.value.isHeadCircumferenceEligibleAge)
        assertTrue(vm.uiState.value.isHeadCircumferenceHiddenByAge)
        assertFalse(vm.uiState.value.isAbdominalCircumferenceEligibleAge)
        assertEquals(CurvaIndicador.PE, vm.uiState.value.selectedIndicador)
        composeRule.onNodeWithTag("indicador_pe").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_te").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_pt").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_imce").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_pce").assertDoesNotExist()

        vm.selectTab(com.example.model.AppTab.CALCULADORA)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pc_input_field").assertDoesNotExist()
        composeRule.onNodeWithTag("pa_input_field").assertDoesNotExist()

        // 37m 0d y 59m 29d: ambos campos PC y PAb permanecen ocultos
        for (birthDate in listOf("15/05/2023", "17/06/2021")) {
            vm.updateFechaNacimiento(birthDate)
            composeRule.waitForIdle()
            assertTrue(vm.uiState.value.isHeadCircumferenceHiddenByAge)
            assertFalse(vm.uiState.value.isAbdominalCircumferenceEligibleAge)
            composeRule.onNodeWithTag("pc_input_field").assertDoesNotExist()
            composeRule.onNodeWithTag("pa_input_field").assertDoesNotExist()
        }

        // 60m 0d y 60m 8d (5a 0m 8d): PC oculto (incluso con valor previo 49.5), PAb visible
        for (birthDate in listOf("15/06/2021", "07/06/2021")) {
            vm.updateFechaNacimiento(birthDate)
            composeRule.waitForIdle()
            assertTrue(vm.uiState.value.isHeadCircumferenceHiddenByAge)
            assertTrue(vm.uiState.value.isAbdominalCircumferenceEligibleAge)
            composeRule.onNodeWithTag("pc_input_field").assertDoesNotExist()
            composeRule.onNodeWithTag("pa_input_field").performScrollTo().assertIsDisplayed()
        }

        // En Curvas OMS a los 60m 8d (5a 0m 8d): 4 pestañas (sin PC/E) y no permite seleccionar PCE
        vm.selectTab(com.example.model.AppTab.CURVAS_OMS)
        vm.selectCurvaIndicador(CurvaIndicador.PCE)
        composeRule.waitForIdle()
        assertEquals(CurvaIndicador.PE, vm.uiState.value.selectedIndicador)
        composeRule.onNodeWithTag("indicador_pe").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_te").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_pt").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_imce").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_pce").assertDoesNotExist()

        // 61m 0d (5a 1m 0d): PAb sigue visible en Calculadora, solo 2 pestañas (IMC/E y T/E) en Curvas
        vm.updateFechaNacimiento("15/05/2021")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("indicador_imce").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_te").assertIsDisplayed()
        composeRule.onNodeWithTag("indicador_pe").assertDoesNotExist()
        composeRule.onNodeWithTag("indicador_pt").assertDoesNotExist()
        composeRule.onNodeWithTag("indicador_pce").assertDoesNotExist()
        vm.selectTab(com.example.model.AppTab.CALCULADORA)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("pc_input_field").assertDoesNotExist()
        composeRule.onNodeWithTag("pa_input_field").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `09 Diagnostico Nutricional regla MINSA PC-E hasta 36m 0d solo 3 indicadores 37-59m y PAb desde 5a 0m 0d`() {
        val vm = CredEdiViewModel(autoRestoreOnInit = false)
        vm.selectSexo(SexoBiologico.NINO)
        vm.updateFechaEvaluacion("15/06/2026")
        vm.updatePesoInput("15.0")
        vm.updateLongitudInput("98.0")
        vm.updatePerimetroCefalicoInput("49.5")
        vm.updatePerimetroAbdominalInput("")
        vm.updateFechaNacimiento("15/06/2023") // 36m 0d
        vm.selectTab(com.example.model.AppTab.DIAGNOSTICO)

        composeRule.setContent { CredEdiApp(viewModel = vm) }
        composeRule.waitForIdle()

        // 0m 0d a 36m 0d: Cráneo (PC/E) y tarjeta PC/E visibles (4 tarjetas), sin PAb
        composeRule.onNodeWithTag("diagnostico_mini_pce_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_mini_pab_card").assertDoesNotExist()
        composeRule.onNodeWithTag("diagnostico_grid_pe_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_grid_te_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_grid_pt_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_grid_pce_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_grid_pa_card").assertDoesNotExist()

        // 36m 1d y 48m 0d: sin Cráneo (PC/E), sin PC/E y sin PAb (únicamente P/E, T/E, P/T)
        for (birthDate in listOf("14/06/2023", "15/06/2022")) {
            vm.updateFechaNacimiento(birthDate)
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("diagnostico_mini_pce_card").assertDoesNotExist()
            composeRule.onNodeWithTag("diagnostico_mini_pab_card").assertDoesNotExist()
            composeRule.onNodeWithTag("diagnostico_grid_pe_card").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("diagnostico_grid_te_card").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("diagnostico_grid_pt_card").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("diagnostico_grid_pce_card").assertDoesNotExist()
            composeRule.onNodeWithTag("diagnostico_grid_pa_card").assertDoesNotExist()
            composeRule.onAllNodesWithText("PC/E", substring = true).assertCountEquals(0)
        }

        // 60m 8d (5a 0m 8d): elimina PC/E por completo y reemplaza por Abdominal (PAb) — vacío -> Sin medición
        vm.updatePesoInput("19.0")
        vm.updateLongitudInput("110.0")
        vm.updateFechaNacimiento("07/06/2021") // 5a 0m 8d
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("diagnostico_mini_pce_card").assertDoesNotExist()
        composeRule.onNodeWithTag("diagnostico_grid_pce_card").assertDoesNotExist()
        composeRule.onAllNodesWithText("PC/E", substring = true).assertCountEquals(0)
        composeRule.onNodeWithTag("diagnostico_mini_pab_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNode(
            hasAnyAncestor(hasTestTag("diagnostico_mini_pab_card")) and
                hasText("Sin medición", substring = true),
            useUnmergedTree = true
        ).assertExists()
        composeRule.onNodeWithTag("diagnostico_grid_pa_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNode(
            hasAnyAncestor(hasTestTag("diagnostico_grid_pa_card")) and
                hasText("PAb\n(Abdominal)", substring = true),
            useUnmergedTree = true
        ).assertExists()
        composeRule.onNode(
            hasAnyAncestor(hasTestTag("diagnostico_grid_pa_card")) and
                hasText("--", substring = true),
            useUnmergedTree = true
        ).assertExists()

        // Niños 5a: P75=56.4, P90=61.0 -> 54.0 Normal, 58.0 Riesgo alto, 62.0 Riesgo muy alto
        vm.updatePerimetroAbdominalInput("54.0")
        composeRule.waitForIdle()
        assertEquals("Normal", vm.uiState.value.perimetroAbdominalEval.riskLabel)
        assertEquals("< P75", vm.uiState.value.perimetroAbdominalEval.percentileBandLabel)
        assertEquals(ClassificationSeverity.NORMAL, vm.uiState.value.perimetroAbdominalEval.severity)

        vm.updatePerimetroAbdominalInput("58.0")
        composeRule.waitForIdle()
        assertEquals("Riesgo alto", vm.uiState.value.perimetroAbdominalEval.riskLabel)
        assertEquals("P75–<P90", vm.uiState.value.perimetroAbdominalEval.percentileBandLabel)
        assertEquals(ClassificationSeverity.WARNING, vm.uiState.value.perimetroAbdominalEval.severity)

        vm.updatePerimetroAbdominalInput("62.0")
        composeRule.waitForIdle()
        assertEquals("Riesgo muy alto", vm.uiState.value.perimetroAbdominalEval.riskLabel)
        assertEquals("≥ P90", vm.uiState.value.perimetroAbdominalEval.percentileBandLabel)
        assertEquals(ClassificationSeverity.SEVERE, vm.uiState.value.perimetroAbdominalEval.severity)
        composeRule.onNode(
            hasAnyAncestor(hasTestTag("diagnostico_mini_pab_card")) and
                hasText("Riesgo muy alto", substring = true),
            useUnmergedTree = true
        ).assertExists()
        composeRule.onNode(
            hasAnyAncestor(hasTestTag("diagnostico_grid_pa_card")) and
                hasText("62.0", substring = true),
            useUnmergedTree = true
        ).assertExists()

        // 96m 0d (8 años, OMS 2007): sigue mostrando Abdominal (PAb) en dictamen y cuadrícula, sin PC/E ni P/E en dictamen
        vm.updateFechaNacimiento("15/06/2018")
        vm.updatePerimetroAbdominalInput("65.0") // Niño 8a: P75=64.1, P90=71.2 -> Riesgo alto
        composeRule.waitForIdle()
        assertEquals("Riesgo alto", vm.uiState.value.perimetroAbdominalEval.riskLabel)
        composeRule.onNodeWithTag("diagnostico_mini_pce_card").assertDoesNotExist()
        composeRule.onNodeWithTag("diagnostico_mini_pe_5_11_card").assertDoesNotExist()
        composeRule.onNodeWithTag("diagnostico_grid_pce_card").assertDoesNotExist()
        composeRule.onNodeWithTag("diagnostico_mini_imce_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_mini_te_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_mini_pab_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_grid_pa_card").performScrollTo().assertIsDisplayed()
        assertFalse(vm.uiState.value.globalDiagnosis.description.contains("P/E"))

        // 126m 0d (10a 6m, > 10 años, OMS 2007): tampoco menciona P/E en el dictamen global ni muestra la mini-tarjeta P/E (>10a)
        vm.updateFechaNacimiento("15/12/2015")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("diagnostico_mini_pe_5_11_card").assertDoesNotExist()
        composeRule.onNodeWithTag("diagnostico_partial_out_of_range_notice").assertDoesNotExist()
        composeRule.onNodeWithTag("diagnostico_mini_imce_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_mini_te_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_mini_pab_card").performScrollTo().assertIsDisplayed()
        assertFalse(vm.uiState.value.globalDiagnosis.description.contains("P/E"))
        assertFalse(vm.uiState.value.globalDiagnosis.description.contains("No aplica por edad > 10"))
    }
}
