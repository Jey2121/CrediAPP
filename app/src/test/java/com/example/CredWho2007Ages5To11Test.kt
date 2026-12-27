package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.model.ClassificationSeverity
import com.example.model.CurvaIndicador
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Suite integral OMS 2007 (5 a 11 años / 60 a 143 meses) según R.M. N° 034-2024-MINSA y NTS 238.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CredWho2007Ages5To11Test {

    @get:Rule
    val composeRule = createComposeRule()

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
    fun `01 OMS 2007 IMC-E y T-E cubren exactamente 61 a 228 meses (T-E 60 a 228) en Niño y Niña con reglas MINSA`() {
        for (sexo in listOf(SexoBiologico.NINO, SexoBiologico.NINA)) {
            val imc60 = WhoGrowthStandards.evaluateIndicator(
                indicador = CurvaIndicador.IMCE,
                sexo = sexo,
                edadMeses = 60,
                edadDias = 0,
                pesoKg = 18.0,
                longitudCm = 110.0,
                imcCalculado = 18.0 / (1.10 * 1.10)
            )
            assertTrue("IMC/E 60m evalúa con tabla OMS 0–5 años", imc60.isReferenceAvailable)
            assertEquals(60f, imc60.xMax, 0f)
            assertTrue(imc60.zScore.isFinite())

            for (meses in listOf(61, 72, 96, 120, 121, 143, 180, 228)) {
                val dias = if (meses == 143 || meses == 228) 29 else 0
                val ageDec = meses.toDouble() + (dias / 30.0)
                val fieldRow = Who2007BmiFieldTableRepository.findExactRow(sexo, meses)!!
                val teTable = if (sexo == SexoBiologico.NINO) Who2007GrowthStandards.teBoys2007 else Who2007GrowthStandards.teGirls2007
                val refTe = Who2007GrowthStandards.interpolateLms(teTable, ageDec)

                // Normal (-2 <= Z <= +1)
                val imcNormal = WhoGrowthStandards.evaluateIndicator(
                    indicador = CurvaIndicador.IMCE,
                    sexo = sexo,
                    edadMeses = meses,
                    edadDias = dias,
                    pesoKg = 25.0,
                    longitudCm = refTe.m,
                    imcCalculado = fieldRow.median
                )
                assertTrue(imcNormal.isReferenceAvailable)
                assertEquals(0.0, imcNormal.zScore, 0.01)
                assertEquals("Normal", imcNormal.shortClassification)
                assertEquals(ClassificationSeverity.NORMAL, imcNormal.severity)

                // Sobrepeso (+1 < Z <= +2)
                val zPlus15 = (fieldRow.sdPlus1 + fieldRow.sdPlus2) / 2.0
                val imcSobrepeso = WhoGrowthStandards.evaluateIndicator(
                    indicador = CurvaIndicador.IMCE,
                    sexo = sexo,
                    edadMeses = meses,
                    edadDias = dias,
                    pesoKg = 30.0,
                    longitudCm = refTe.m,
                    imcCalculado = zPlus15
                )
                assertEquals(1.5, imcSobrepeso.zScore, 0.01)
                assertEquals("Sobrepeso", imcSobrepeso.shortClassification)
                assertEquals(ClassificationSeverity.WARNING, imcSobrepeso.severity)

                // Obesidad (Z > +2)
                val zPlus25 = (fieldRow.sdPlus2 + fieldRow.sdPlus3) / 2.0
                val imcObesidad = WhoGrowthStandards.evaluateIndicator(
                    indicador = CurvaIndicador.IMCE,
                    sexo = sexo,
                    edadMeses = meses,
                    edadDias = dias,
                    pesoKg = 36.0,
                    longitudCm = refTe.m,
                    imcCalculado = zPlus25
                )
                assertEquals(2.5, imcObesidad.zScore, 0.01)
                assertEquals("Obesidad", imcObesidad.shortClassification)
                assertEquals(ClassificationSeverity.SEVERE, imcObesidad.severity)

                // Delgadez (-3 <= Z < -2)
                val zMinus24 = fieldRow.sdMinus2 - 0.4 * (fieldRow.sdMinus2 - fieldRow.sdMinus3)
                val imcDelgadez = WhoGrowthStandards.evaluateIndicator(
                    indicador = CurvaIndicador.IMCE,
                    sexo = sexo,
                    edadMeses = meses,
                    edadDias = dias,
                    pesoKg = 18.0,
                    longitudCm = refTe.m,
                    imcCalculado = zMinus24
                )
                assertEquals(-2.4, imcDelgadez.zScore, 0.01)
                assertEquals("Delgadez", imcDelgadez.shortClassification)
                assertEquals(ClassificationSeverity.WARNING, imcDelgadez.severity)

                // Delgadez severa (Z < -3 con restricción OMS SD23neg)
                val zMinus35 = fieldRow.sdMinus3 - 0.5 * (fieldRow.sdMinus2 - fieldRow.sdMinus3)
                val imcDelgSev = WhoGrowthStandards.evaluateIndicator(
                    indicador = CurvaIndicador.IMCE,
                    sexo = sexo,
                    edadMeses = meses,
                    edadDias = dias,
                    pesoKg = 15.0,
                    longitudCm = refTe.m,
                    imcCalculado = zMinus35
                )
                assertTrue(imcDelgSev.zScore < -3.0)
                assertEquals("Delgadez severa", imcDelgSev.shortClassification)
                assertEquals(ClassificationSeverity.SEVERE, imcDelgSev.severity)

                // Talla baja (-3 <= Z < -2)
                val tallaBajaCm = Who2007GrowthStandards.valueAtZ(refTe, -2.3)
                val teBaja = WhoGrowthStandards.evaluateIndicator(
                    indicador = CurvaIndicador.TE,
                    sexo = sexo,
                    edadMeses = meses,
                    edadDias = dias,
                    pesoKg = 25.0,
                    longitudCm = tallaBajaCm,
                    imcCalculado = fieldRow.median
                )
                assertEquals(-2.3, teBaja.zScore, 0.08)
                assertEquals("Talla baja", teBaja.shortClassification)
                assertEquals(ClassificationSeverity.WARNING, teBaja.severity)

                // Talla alta (Z > +2)
                val tallaAltaCm = Who2007GrowthStandards.valueAtZ(refTe, 2.3)
                val teAlta = WhoGrowthStandards.evaluateIndicator(
                    indicador = CurvaIndicador.TE,
                    sexo = sexo,
                    edadMeses = meses,
                    edadDias = dias,
                    pesoKg = 25.0,
                    longitudCm = tallaAltaCm,
                    imcCalculado = fieldRow.median
                )
                assertEquals(2.3, teAlta.zScore, 0.08)
                assertEquals("Talla alta", teAlta.shortClassification)
            }
        }
    }

    @Test
    fun `02 P-E aplica hasta 120m 0d y reporta No aplica por edad mayor a 10 años en 120m 1d a 143m 29d`() {
        for (sexo in listOf(SexoBiologico.NINO, SexoBiologico.NINA)) {
            val eval120 = WhoGrowthStandards.evaluateIndicator(
                indicador = CurvaIndicador.PE,
                sexo = sexo,
                edadMeses = 120,
                edadDias = 0,
                pesoKg = 31.5,
                longitudCm = 138.0,
                imcCalculado = 16.5
            )
            assertTrue("P/E debe aplicar a los 10a 0m 0d", eval120.isReferenceAvailable)
            assertTrue(eval120.zScore.isFinite())

            val eval120d1 = WhoGrowthStandards.evaluateIndicator(
                indicador = CurvaIndicador.PE,
                sexo = sexo,
                edadMeses = 120,
                edadDias = 1,
                pesoKg = 32.0,
                longitudCm = 138.5,
                imcCalculado = 16.7
            )
            assertFalse("P/E NO debe aplicar > 10 años", eval120d1.isReferenceAvailable)
            assertEquals("No aplica por edad > 10 años", eval120d1.shortClassification)
            assertTrue(eval120d1.unavailabilityReason.contains("No aplica por edad > 10 años"))

            val eval135 = WhoGrowthStandards.evaluateIndicator(
                indicador = CurvaIndicador.PE,
                sexo = sexo,
                edadMeses = 135,
                edadDias = 10,
                pesoKg = 36.0,
                longitudCm = 144.0,
                imcCalculado = 17.4
            )
            assertFalse(eval135.isReferenceAvailable)
            assertTrue(eval135.unavailabilityReason.contains("No aplica por edad > 10 años"))
        }
    }

    @Test
    fun `03 Calculadora oculta PC y muestra Perimetro Abdominal e IMC-E MINSA en 5 a 11 años manteniendo menor de 5 años intacto`() {
        val (db, repo) = newInMemoryRepoAndDb()
        val vm = CredEdiViewModel(
            persistenceRepository = repo,
            autoRestoreOnInit = false,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            // 1) Paciente < 5 años (36m): PC visible, PA no visible, P/T activo
            runBlocking {
                vm.registerNewSharedPatientMasterSuspend(
                    CreatePatientMasterRequest(
                        firstNames = "Mateo",
                        lastNames = "Rojas Díaz",
                        nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                        dni = "70001122",
                        fechaNacimiento = "15/06/2023",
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
            vm.updateFechaEvaluacion("15/06/2026") // 3a 0m 0d = 36m
            vm.updatePesoInput("14.3")
            vm.updateLongitudInput("96.1")
            vm.updatePerimetroCefalicoInput("49.5")

            assertTrue(vm.uiState.value.isUnder5YearsOms)
            assertFalse(vm.uiState.value.is5To11YearsOms)

            composeRule.setContent { CredEdiApp(viewModel = vm) }

            composeRule.onNodeWithTag("pc_input_field").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("pa_input_field").assertDoesNotExist()
            composeRule.onNodeWithTag("calculadora_minsa_5_11_summary_card").assertDoesNotExist()

            // 2) Cambiar a paciente de 8 años 6 meses (102m): PC se oculta, PA aparece, IMC/E MINSA visible y sin Edad Corregida
            runBlocking {
                vm.registerNewSharedPatientMasterSuspend(
                    CreatePatientMasterRequest(
                        firstNames = "Sofía",
                        lastNames = "Mendoza Paredes",
                        nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                        dni = "70003344",
                        fechaNacimiento = "15/12/2017",
                        sexo = SexoBiologico.NINA,
                        esPrematuro = true,
                        egSemanas = 34,
                        egDias = 0,
                        ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_PRETERM,
                        ediEgRegistrada = true,
                        activateImmediately = true
                    )
                )
            }
            vm.updateFechaEvaluacion("15/06/2026") // 8a 6m 0d = 102m
            vm.updatePesoInput("35.0") // Sobrepeso/Obesidad para probar diagnóstico MINSA
            vm.updateLongitudInput("130.0")
            vm.updatePerimetroAbdominalInput("67.0") // ICA = 67/130 = 0.515 >= 0.50
            composeRule.waitForIdle()

            val state8y = vm.uiState.value
            assertEquals(102, state8y.edadCronologicaMeses)
            assertFalse("No debe aplicar edad corregida en 5-11a", state8y.usaEdadCorregida)
            assertTrue(state8y.is5To11YearsOms)
            assertTrue(state8y.indiceCinturaTalla >= 0.50)

            composeRule.onNodeWithTag("pc_input_field").assertDoesNotExist()
            composeRule.onNodeWithTag("pa_input_field").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("calculadora_pt_badge")
                .performScrollTo()
                .assertTextContains("Sobrepeso", substring = true)
            vm.updatePesoInput("40.0") // Z > +2.0 DE -> Obesidad MINSA
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("calculadora_pt_badge")
                .performScrollTo()
                .assertTextContains("Obesidad", substring = true)
            composeRule.onNodeWithTag("calculadora_imc_zscore_text")
                .performScrollTo()
                .assertTextContains("Z-Score IMC/E:", substring = true)
            composeRule.onNodeWithTag("calculadora_minsa_5_11_summary_card")
                .assertDoesNotExist()
            assertTrue(state8y.perimetroAbdominalScreeningText.contains("Riesgo cardiometabólico"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `04 Curvas OMS Diagnostico EDI y Huanca Test muestran vistas correctas y avisos no bloqueantes para 5 a 11 años`() {
        val (db, repo) = newInMemoryRepoAndDb()
        val vm = CredEdiViewModel(
            persistenceRepository = repo,
            autoRestoreOnInit = false,
            ioDispatcher = Dispatchers.Unconfined
        )
        try {
            // Paciente de 10 años 6 meses (126m > 120m): IMC/E y T/E disponibles, P/E muestra "No aplica por edad > 10 años"
            runBlocking {
                vm.registerNewSharedPatientMasterSuspend(
                    CreatePatientMasterRequest(
                        firstNames = "Diego",
                        lastNames = "Quispe Huamán",
                        nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                        dni = "70005566",
                        fechaNacimiento = "15/12/2015",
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
            vm.updateFechaEvaluacion("15/06/2026") // 10a 6m 0d = 126m
            vm.updatePesoInput("34.0")
            vm.updateLongitudInput("141.0")
            vm.updatePerimetroAbdominalInput("64.0")

            composeRule.setContent { CredEdiApp(viewModel = vm) }

            // Ir a Curvas OMS: regla MINSA > 5 años (61–228m) muestra únicamente 2 pestañas (IMC/E y T/E)
            composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
            composeRule.onNodeWithTag("tab_curvas").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("curva_grupo_clasificado_subtitle")
                .assertTextContains("Grupo OMS 2007: 5 a 19 años (61m – 228m)", substring = true)
            composeRule.onNodeWithTag("curvas_out_of_range_banner").assertDoesNotExist()
            composeRule.onNodeWithTag("indicador_imce").assertIsDisplayed()
            composeRule.onNodeWithTag("indicador_te").assertIsDisplayed()
            composeRule.onNodeWithTag("indicador_pe").assertDoesNotExist()
            composeRule.onNodeWithTag("indicador_pt").assertDoesNotExist()
            composeRule.onNodeWithTag("indicador_pce").assertDoesNotExist()
            assertEquals(CurvaIndicador.IMCE, vm.uiState.value.selectedIndicador)
            composeRule.onNodeWithTag("who_growth_chart_surface").performScrollTo().assertIsDisplayed()

            // Cambiar a T/E -> gráfico disponible sin alerta fuera de rango
            composeRule.onNodeWithTag("indicador_te").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("curvas_out_of_range_banner").assertDoesNotExist()
            composeRule.onNodeWithTag("who_growth_chart_surface").performScrollTo().assertIsDisplayed()

            // Ir a Diagnóstico Nutricional -> tarjetas IMC/E, T/E, P/E (>10a N/A) y Perím. Abdominal
            composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
            composeRule.onNodeWithTag("tab_diagnostico").performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("diagnostico_grid_imce_card").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("diagnostico_grid_te_card").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("diagnostico_grid_pe_card").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("diagnostico_grid_pa_card").performScrollTo().assertIsDisplayed()

            // Ir a Prueba EDI -> aviso informativo no bloqueante (>= 72m)
            composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
            composeRule.onNodeWithTag("tab_edi").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("edi_summary_age_warning").performScrollTo().assertIsDisplayed()

            // Ir a Huanca Test -> aviso informativo no bloqueante (> 36m) y ficha maestra Room v4 conservada
            composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
            composeRule.onNodeWithTag("tab_huanca_test").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("huanca_out_of_range_banner")
                .performScrollTo()
                .assertTextContains("36 meses", substring = true)

            assertEquals("70005566", vm.uiState.value.activePatientMaster?.dni)
        } finally {
            db.close()
        }
    }
}
