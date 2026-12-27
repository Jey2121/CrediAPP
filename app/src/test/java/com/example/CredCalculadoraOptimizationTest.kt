package com.example

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.model.AppTab
import com.example.model.CredEdiUiState
import com.example.model.EdiBirthMaturityCondition
import com.example.model.SexoBiologico
import com.example.model.SharedActivePatientStatus
import com.example.model.SharedPatientUiOperationResult
import com.example.persistence.CreatePatientMasterRequest
import com.example.persistence.CredEdiCipherProvider
import com.example.persistence.CredEdiCryptoManager
import com.example.persistence.CredEdiDatabase
import com.example.persistence.CredEdiPersistenceRepository
import com.example.persistence.JvmAesGcmCipherProvider
import com.example.persistence.PatientMasterLoadResult
import com.example.persistence.PatientNameStructureMode
import com.example.viewmodel.CredEdiViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicLong

/**
 * Suite de verificación para la eliminación definitiva de «Datos para cálculo rápido» y
 * datos demográficos duplicados en Calculadora Antropométrica (fuente única Room v4).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xxhdpi")
class CredCalculadoraOptimizationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun createSeparatedCipherProvider(): JvmAesGcmCipherProvider =
        JvmAesGcmCipherProvider(
            aesSecretKey = CredEdiCryptoManager.generateRandom256BitAesKey(),
            hmacSecretKey = CredEdiCryptoManager.generateRandom256BitHmacKey()
        )

    private fun createMonotonicClock(startEpochMillis: Long = 1_772_000_000_000L): () -> Long {
        val counter = AtomicLong(startEpochMillis)
        return { counter.addAndGet(100L) }
    }

    private fun createInMemoryV4Env(
        cipherProvider: CredEdiCipherProvider = createSeparatedCipherProvider(),
        clock: () -> Long = createMonotonicClock(),
        autosaveDebounceMs: Long = 30L,
        autoRestoreOnInit: Boolean = true
    ): Triple<CredEdiDatabase, CredEdiPersistenceRepository, CredEdiViewModel> {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        val repo = CredEdiPersistenceRepository.fromDatabase(
            database = db,
            cipherProvider = cipherProvider,
            clockEpochMillis = clock
        )
        val vm = CredEdiViewModel(
            persistenceRepository = repo,
            autoRestoreOnInit = autoRestoreOnInit,
            autosaveDebounceMs = autosaveDebounceMs,
            ioDispatcher = Dispatchers.Unconfined
        )
        return Triple(db, repo, vm)
    }

    private fun waitUntilIdle() {
        composeRule.waitForIdle()
    }

    private fun waitUntilState(
        vm: CredEdiViewModel,
        timeoutMs: Long = 5_000L,
        predicate: (CredEdiUiState) -> Boolean
    ) {
        composeRule.waitUntil(timeoutMillis = timeoutMs) {
            predicate(vm.uiState.value)
        }
        composeRule.waitForIdle()
    }

    private fun createPatientViaVmAndActivate(
        vm: CredEdiViewModel,
        firstNames: String,
        lastNames: String,
        dni: String = "",
        fechaNacimiento: String = "15/06/2025",
        sexo: SexoBiologico = SexoBiologico.NINO,
        esPrematuro: Boolean = false,
        egSemanas: Int? = null
    ): String = runBlocking {
        val res = vm.registerNewSharedPatientMasterSuspend(
            CreatePatientMasterRequest(
                firstNames = firstNames,
                lastNames = lastNames,
                nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                dni = dni,
                fechaNacimiento = fechaNacimiento,
                sexo = sexo,
                esPrematuro = esPrematuro,
                egSemanas = egSemanas,
                egDias = 0,
                ediBirthMaturityCondition = if (esPrematuro) {
                    EdiBirthMaturityCondition.CONFIRMED_PRETERM
                } else {
                    EdiBirthMaturityCondition.CONFIRMED_TERM
                },
                ediEgRegistrada = esPrematuro && egSemanas != null,
                activateImmediately = true
            )
        )
        assertTrue("Expected Success creating patient, got $res", res is SharedPatientUiOperationResult.Success)
        (res as SharedPatientUiOperationResult.Success).patient.patientSubjectUuid
    }

    // -------------------------------------------------------------------------
    // 1. Sin paciente activo: eliminación total de «Datos para cálculo rápido» y
    //    controles demográficos duplicados; solo «Nuevo paciente» y «Cambiar paciente»
    // -------------------------------------------------------------------------
    @Test
    fun caso01_sinPacienteActivoEliminaSeccionCalculoRapidoYControlesDuplicados() {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            assertEquals(SharedActivePatientStatus.NO_ACTIVE_PATIENT, vm.uiState.value.sharedActivePatientStatus)
            assertNull(vm.uiState.value.activePatientMaster)

            // Únicamente barra mínima con «Nuevo paciente» y «Cambiar paciente»
            composeRule.onNodeWithTag("shared_patient_identification_card_calculadora").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_btn_register_patient_calculadora").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").assertIsDisplayed()

            // Ausencia definitiva de «Datos para cálculo rápido», indicadores y controles demográficos duplicados
            composeRule.onAllNodesWithTag("sexo_biologico_section").assertCountEquals(0)
            composeRule.onAllNodesWithTag("quick_calc_data_header").assertCountEquals(0)
            composeRule.onAllNodesWithTag("quick_calc_data_content").assertCountEquals(0)
            composeRule.onAllNodesWithTag("quick_calc_data_chevron").assertCountEquals(0)
            composeRule.onAllNodesWithTag("shared_calculadora_quick_mode_hint").assertCountEquals(0)
            composeRule.onAllNodesWithTag("calculadora_quick_mode_ages_row").assertCountEquals(0)
            composeRule.onAllNodesWithTag("sexo_nino_button").assertCountEquals(0)
            composeRule.onAllNodesWithTag("sexo_nina_button").assertCountEquals(0)
            composeRule.onAllNodesWithTag("fecha_nacimiento_input").assertCountEquals(0)
            composeRule.onAllNodesWithTag("prematurez_switch").assertCountEquals(0)
            composeRule.onAllNodesWithTag("eg_slider").assertCountEquals(0)
            composeRule.onAllNodesWithText("Datos para cálculo rápido").assertCountEquals(0)
            composeRule.onAllNodesWithText("Cálculo rápido").assertCountEquals(0)
            composeRule.onAllNodesWithText("Incompleto").assertCountEquals(0)
            composeRule.onAllNodesWithText("SEXO BIOLÓGICO").assertCountEquals(0)

            // Ausencia de tarjeta vacía con textos placeholder
            composeRule.onAllNodesWithText("IDENTIFICACIÓN DEL PACIENTE").assertCountEquals(0)
            composeRule.onAllNodesWithText("Sin paciente activo").assertCountEquals(0)
            composeRule.onAllNodesWithText("No registrado").assertCountEquals(0)
            composeRule.onAllNodesWithText("Sin fecha").assertCountEquals(0)
            composeRule.onAllNodesWithText("No disponible").assertCountEquals(0)

            // Mediciones antropométricas y fecha de evaluación permanecen visibles
            composeRule.onNodeWithTag("fecha_evaluacion_input").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("peso_input_field").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("longitud_input_field").performScrollTo().assertIsDisplayed()

            // No crea pacientes ficticios
            assertEquals(0, runBlocking { repo.listRegisteredPatientMasters() }.size)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 2. Sin paciente activo: bloquea resultados OMS y avisa al intentar calcular
    // -------------------------------------------------------------------------
    @Test
    fun caso02_sinPacienteActivoBloqueaResultadosOmsYEmiteAvisoAlIntentarCalcular() {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Ingresar peso y talla sin paciente activo
            composeRule.onNodeWithTag("peso_input_field").performScrollTo().performTextReplacement("9.0")
            composeRule.onNodeWithTag("longitud_input_field").performScrollTo().performTextReplacement("74.0")
            waitUntilIdle()

            // IMC matemático visible, pero sin emitir clasificación OMS dependiente de sexo/edad
            composeRule.onNodeWithTag("calculadora_imc_value")
                .performScrollTo()
                .assertTextContains("16.4", substring = true)
            composeRule.onNodeWithTag("calculadora_pt_badge")
                .performScrollTo()
                .assertTextContains("Requiere paciente", substring = true)
            composeRule.onNodeWithTag("calculadora_imc_zscore_text")
                .performScrollTo()
                .assertTextContains("OMS: Seleccione paciente", substring = true)

            // Al intentar calcular / ir a Curvas OMS sin paciente activo: bloquea navegación y muestra aviso breve
            composeRule.onNodeWithTag("continuar_curvas_button").performScrollTo().performClick()
            waitUntilIdle()

            assertEquals(AppTab.CALCULADORA, vm.uiState.value.currentTab)
            composeRule.onNodeWithTag("calc_missing_patient_warning_banner")
                .performScrollTo()
                .assertIsDisplayed()

            // El botón del aviso abre el formulario único «Nuevo paciente»
            composeRule.onNodeWithTag("calc_missing_patient_action_button")
                .performScrollTo()
                .performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_patient_identification_sheet").assertIsDisplayed()

            // No debe haber creado automáticamente ningún paciente en Room v4
            assertEquals(0, runBlocking { repo.listRegisteredPatientMasters() }.size)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 3. Crear paciente desde «Nuevo paciente» y reflejo automático en Calculadora
    // -------------------------------------------------------------------------
    @Test
    fun caso03_crearPacienteDesdeNuevoPacienteSeReflejaAutomaticamenteEnCalculadora() {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            vm.updateFechaEvaluacion("15/12/2025")
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Pulsar «Nuevo paciente» en Calculadora
            composeRule.onNodeWithTag("shared_btn_register_patient_calculadora").performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_patient_identification_sheet").assertIsDisplayed()

            // Registrar datos generales completos en el formulario único compartido
            composeRule.onNodeWithTag("shared_sheet_first_names_input")
                .performScrollTo()
                .performTextReplacement("Renata Belén")
            composeRule.onNodeWithTag("shared_sheet_last_names_input")
                .performScrollTo()
                .performTextReplacement("Castro Medina")
            composeRule.onNodeWithTag("shared_sheet_dni_input")
                .performScrollTo()
                .performTextReplacement("75432109")
            composeRule.onNodeWithTag("shared_sheet_birth_date_input")
                .performScrollTo()
                .performTextReplacement("15/06/2025")
            composeRule.onNodeWithTag("shared_sheet_sexo_nina")
                .performScrollTo()
                .performClick()
            composeRule.onNodeWithTag("shared_sheet_prematuro_switch")
                .performScrollTo()
                .performClick()
            composeRule.onNodeWithTag("shared_sheet_eg_semanas_input")
                .performScrollTo()
                .performTextReplacement("34")
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()

            waitUntilState(vm) {
                it.activePatientMaster?.firstNames == "Renata Belén" &&
                    it.activePatientMaster?.esPrematuro == true
            }
            composeRule.runOnIdle { vm.updateFechaEvaluacion("15/12/2025") }
            waitUntilIdle()

            // Reflejo automático en Calculadora sin controles demográficos duplicados
            composeRule.onNodeWithTag("shared_patient_name_value_calculadora")
                .assertTextContains("Renata Belén Castro Medina", substring = true)
            composeRule.onNodeWithTag("shared_patient_dni_value_calculadora")
                .assertTextContains("75432109", substring = true)
            composeRule.onNodeWithTag("calculadora_active_patient_demographics_summary")
                .assertTextContains("♀ Niña", substring = true)
                .assertTextContains("Nac. 15/06/2025", substring = true)
                .assertTextContains("Pretérmino · 34s 0d", substring = true)
            composeRule.onNodeWithTag("shared_patient_crono_age_value_calculadora")
                .assertTextContains("0a 6m 0d", substring = true)
            composeRule.onAllNodesWithTag("sexo_biologico_section").assertCountEquals(0)
            composeRule.onAllNodesWithTag("prematurez_switch").assertCountEquals(0)

            assertEquals(1, runBlocking { repo.listRegisteredPatientMasters() }.size)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 4. Paciente activo: tarjeta compacta y SIN controles demográficos duplicados
    // -------------------------------------------------------------------------
    @Test
    fun caso04_pacienteActivoMuestraIdentificacionSinControlesDemograficosDuplicados() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            vm.updateFechaEvaluacion("15/12/2025")
            createPatientViaVmAndActivate(
                vm = vm,
                firstNames = "Camila Sofía",
                lastNames = "Torres Mendoza",
                dni = "74581239",
                fechaNacimiento = "15/06/2025",
                sexo = SexoBiologico.NINA,
                esPrematuro = false
            )

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            composeRule.onNodeWithTag("shared_patient_identification_card_calculadora").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_patient_name_value_calculadora")
                .assertTextContains("Camila Sofía Torres Mendoza", substring = true)
            composeRule.onNodeWithTag("shared_patient_dni_value_calculadora")
                .assertTextContains("74581239", substring = true)
            composeRule.onNodeWithTag("calculadora_active_patient_demographics_summary")
                .assertIsDisplayed()
                .assertTextContains("♀ Niña", substring = true)
                .assertTextContains("Nac. 15/06/2025", substring = true)

            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_btn_new_patient_calculadora").assertIsDisplayed()

            composeRule.onNodeWithTag("fecha_evaluacion_input").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("peso_input_field").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("longitud_input_field").performScrollTo().assertIsDisplayed()

            composeRule.onAllNodesWithTag("sexo_biologico_section").assertCountEquals(0)
            composeRule.onAllNodesWithTag("sexo_nino_button").assertCountEquals(0)
            composeRule.onAllNodesWithTag("sexo_nina_button").assertCountEquals(0)
            composeRule.onAllNodesWithTag("fecha_nacimiento_input").assertCountEquals(0)
            composeRule.onAllNodesWithTag("prematurez_switch").assertCountEquals(0)
            composeRule.onAllNodesWithTag("eg_slider").assertCountEquals(0)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 5. Paciente activo prematuro: edades calculadas visibles UNA SOLA VEZ
    // -------------------------------------------------------------------------
    @Test
    fun caso05_pacienteActivoPrematuroMuestraEdadesCalculadasUnaSolaVez() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            vm.updateFechaEvaluacion("01/05/2026")
            createPatientViaVmAndActivate(
                vm = vm,
                firstNames = "Diego Armando",
                lastNames = "Rojas Paredes",
                dni = "71239845",
                fechaNacimiento = "01/01/2026",
                sexo = SexoBiologico.NINO,
                esPrematuro = true,
                egSemanas = 34
            )
            vm.updateFechaEvaluacion("01/05/2026")

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            assertTrue(vm.uiState.value.usaEdadCorregida)
            assertEquals(34, vm.uiState.value.egSemanas)
            assertEquals(6, vm.uiState.value.deficitSemanas)

            composeRule.onAllNodesWithText("EDAD CRONOLÓGICA").assertCountEquals(1)
            composeRule.onAllNodesWithText("EDAD CORREGIDA").assertCountEquals(1)
            composeRule.onAllNodesWithTag("shared_patient_crono_age_value_calculadora").assertCountEquals(1)
            composeRule.onAllNodesWithTag("shared_patient_corrected_age_value_calculadora").assertCountEquals(1)
            composeRule.onNodeWithTag("shared_patient_corrected_age_value_calculadora")
                .assertTextContains(vm.uiState.value.edadCorregidaAMD, substring = true)
            composeRule.onNodeWithTag("calculadora_active_patient_demographics_summary")
                .assertTextContains("Pretérmino · 34s 0d", substring = true)

            composeRule.onAllNodesWithText("CRONOLÓGICA").assertCountEquals(0)
            composeRule.onAllNodesWithText("CORREGIDA (OMS)").assertCountEquals(0)
            composeRule.onAllNodesWithTag("edad_cronologica_text").assertCountEquals(0)
            composeRule.onAllNodesWithTag("edad_corregida_text").assertCountEquals(0)
            composeRule.onAllNodesWithTag("prematurez_switch").assertCountEquals(0)
            composeRule.onAllNodesWithTag("eg_slider").assertCountEquals(0)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 6. Cambio de paciente (A -> B) y retorno a sin paciente activo con aislamiento estricto
    // -------------------------------------------------------------------------
    @Test
    fun caso06_cambioDePacienteYRetornoSinPacienteActivoConAislamientoEstricto() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            vm.updateFechaEvaluacion("15/12/2025")
            val uuidA = createPatientViaVmAndActivate(
                vm = vm,
                firstNames = "Mateo Gael",
                lastNames = "Vargas Cruz",
                dni = "70112233",
                fechaNacimiento = "15/06/2025",
                sexo = SexoBiologico.NINO,
                esPrematuro = true,
                egSemanas = 33
            )
            val uuidB = createPatientViaVmAndActivate(
                vm = vm,
                firstNames = "Valeria Lucía",
                lastNames = "Salazar Peña",
                dni = "70998877",
                fechaNacimiento = "15/12/2023",
                sexo = SexoBiologico.NINA,
                esPrematuro = false
            )

            runBlocking { vm.requestSwitchActivePatientSuspend(uuidA) }
            vm.updateFechaEvaluacion("15/12/2025")
            vm.updatePesoInput("6.80")
            vm.updateLongitudInput("64.5")

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            composeRule.onNodeWithTag("shared_patient_name_value_calculadora")
                .assertTextContains("Mateo Gael Vargas Cruz", substring = true)

            // Cambiar a paciente B
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_patient_switcher_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_switcher_item_$uuidB").performClick()
            waitUntilState(vm) { it.activePatientMaster?.patientSubjectUuid == uuidB }

            composeRule.onNodeWithTag("shared_patient_name_value_calculadora")
                .assertTextContains("Valeria Lucía Salazar Peña", substring = true)
            composeRule.onNodeWithTag("shared_patient_dni_value_calculadora")
                .assertTextContains("70998877", substring = true)
            composeRule.onNodeWithTag("calculadora_active_patient_demographics_summary")
                .assertTextContains("♀ Niña", substring = true)
                .assertTextContains("Nac. 15/12/2023", substring = true)
            composeRule.onNodeWithTag("shared_patient_corrected_age_value_calculadora")
                .assertTextContains("No aplica", substring = true)
            assertFalse(vm.uiState.value.esPrematuro)
            assertEquals(SexoBiologico.NINA, vm.uiState.value.sexo)
            assertEquals("", vm.uiState.value.pesoInput)
            assertEquals("", vm.uiState.value.longitudInput)

            // Limpiar paciente activo -> vuelve a barra mínima sin tarjeta vacía ni sección rápida
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_switcher_clear_active_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster == null }

            assertEquals(SharedActivePatientStatus.NO_ACTIVE_PATIENT, vm.uiState.value.sharedActivePatientStatus)
            composeRule.onAllNodesWithText("IDENTIFICACIÓN DEL PACIENTE").assertCountEquals(0)
            composeRule.onAllNodesWithText("No registrado").assertCountEquals(0)
            composeRule.onAllNodesWithTag("sexo_biologico_section").assertCountEquals(0)
            composeRule.onNodeWithTag("shared_btn_register_patient_calculadora").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").assertIsDisplayed()
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 7. Edición desde formulario único compartido sincroniza Calculadora, EDI y Huanca
    // -------------------------------------------------------------------------
    @Test
    fun caso07_editarDesdeFormularioUnicoSincronizaCalculadoraEdiYHuanca() {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            vm.updateFechaEvaluacion("15/12/2025")
            val uuid = createPatientViaVmAndActivate(
                vm = vm,
                firstNames = "Lucas",
                lastNames = "Mendoza Ruiz",
                dni = "73456123",
                fechaNacimiento = "15/06/2025",
                sexo = SexoBiologico.NINO,
                esPrematuro = false
            )

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_patient_identification_sheet").assertIsDisplayed()

            composeRule.onNodeWithTag("shared_sheet_first_names_input")
                .performScrollTo()
                .performTextReplacement("Lucas Gabriel")
            composeRule.onNodeWithTag("shared_sheet_sexo_nina")
                .performScrollTo()
                .performClick()
            composeRule.onNodeWithTag("shared_sheet_prematuro_switch")
                .performScrollTo()
                .performClick()
            composeRule.onNodeWithTag("shared_sheet_eg_semanas_input")
                .performScrollTo()
                .performTextReplacement("35")
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()

            waitUntilState(vm) {
                it.activePatientMaster?.firstNames == "Lucas Gabriel" &&
                    it.activePatientMaster?.sexo == SexoBiologico.NINA &&
                    it.activePatientMaster?.esPrematuro == true
            }

            composeRule.onNodeWithTag("shared_patient_name_value_calculadora")
                .assertTextContains("Lucas Gabriel Mendoza Ruiz", substring = true)
            composeRule.onNodeWithTag("calculadora_active_patient_demographics_summary")
                .assertTextContains("♀ Niña", substring = true)
                .assertTextContains("Pretérmino · 35s 0d", substring = true)
            composeRule.onNodeWithTag("shared_patient_corrected_age_value_calculadora")
                .assertTextContains(vm.uiState.value.edadCorregidaAMD, substring = true)

            val loadRes = runBlocking { repo.getPatientMasterBySubjectUuid(uuid) }
            assertTrue("Expected Found, got $loadRes", loadRes is PatientMasterLoadResult.Found)
            val persisted = (loadRes as PatientMasterLoadResult.Found).patient
            assertEquals("Lucas Gabriel", persisted.firstNames)
            assertEquals(SexoBiologico.NINA, persisted.sexo)
            assertTrue(persisted.esPrematuro)
            assertEquals(35, persisted.egSemanas)

            composeRule.runOnIdle { vm.selectTab(AppTab.EDI) }
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_patient_name_value_edi")
                .assertTextContains("Lucas Gabriel Mendoza Ruiz", substring = true)

            composeRule.runOnIdle { vm.selectTab(AppTab.HUANCA_TEST) }
            waitUntilIdle()
            composeRule.onNodeWithTag("huanca_patient_name_value")
                .assertTextContains("Lucas Gabriel Mendoza Ruiz", substring = true)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 8. Resultados antropométricos OMS y perímetro cefálico condicional conservados
    // -------------------------------------------------------------------------
    @Test
    fun caso08_resultadosAntropometricosYPerimetroCefalicoCondicionalConservados() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            vm.updateFechaEvaluacion("15/12/2025")
            createPatientViaVmAndActivate(
                vm = vm,
                firstNames = "Sofía Elena",
                lastNames = "Gómez Díaz",
                dni = "76543210",
                fechaNacimiento = "15/12/2024", // 12 meses (<= 60m -> PC visible)
                sexo = SexoBiologico.NINA,
                esPrematuro = false
            )

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            composeRule.onNodeWithTag("pc_input_field").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("peso_input_field").performScrollTo().performTextReplacement("9.0")
            composeRule.onNodeWithTag("longitud_input_field").performScrollTo().performTextReplacement("74.0")
            composeRule.onNodeWithTag("pc_input_field").performScrollTo().performTextReplacement("45.0")
            waitUntilIdle()

            composeRule.onNodeWithTag("calculadora_datos_count_badge")
                .performScrollTo()
                .assertTextContains("3 datos", substring = true)
            composeRule.onNodeWithTag("calculadora_imc_value")
                .performScrollTo()
                .assertTextContains("16.4", substring = true)
            composeRule.onNodeWithTag("calculadora_pt_badge")
                .performScrollTo()
                .assertTextContains("Eutrófico (P/T)", substring = true)
            composeRule.onNodeWithTag("calculadora_imc_zscore_text")
                .performScrollTo()
                .assertTextContains("Z-Score:", substring = true)

            composeRule.onNodeWithTag("continuar_curvas_button").performScrollTo().performClick()
            waitUntilIdle()
            assertEquals(AppTab.CURVAS_OMS, vm.uiState.value.currentTab)

            // Paciente > 60 meses: PC se oculta automáticamente
            composeRule.runOnIdle { vm.selectTab(AppTab.CALCULADORA) }
            waitUntilIdle()
            createPatientViaVmAndActivate(
                vm = vm,
                firstNames = "Andrés",
                lastNames = "Paredes Flores",
                dni = "79876543",
                fechaNacimiento = "01/01/2020",
                sexo = SexoBiologico.NINO,
                esPrematuro = false
            )
            composeRule.runOnIdle { vm.updateFechaEvaluacion("15/12/2025") }
            waitUntilIdle()

            assertTrue(vm.uiState.value.edadEfectivaMeses > 60)
            composeRule.onAllNodesWithTag("pc_input_field").assertCountEquals(0)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 9. No regresión en tarjetas compartidas de Prueba EDI y Huanca Test
    // -------------------------------------------------------------------------
    @Test
    fun caso09_noRegresionEnTarjetasCompartidasDeEdiYHuanca() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            vm.updateFechaEvaluacion("15/12/2025")
            createPatientViaVmAndActivate(
                vm = vm,
                firstNames = "Nicolás",
                lastNames = "Herrera Quispe",
                dni = "72223344",
                fechaNacimiento = "15/06/2025",
                sexo = SexoBiologico.NINO,
                esPrematuro = false
            )

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            composeRule.runOnIdle { vm.selectTab(AppTab.EDI) }
            waitUntilIdle()
            composeRule.onNodeWithTag("patient_identification_section").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_patient_name_value_edi")
                .assertTextContains("Nicolás Herrera Quispe", substring = true)
            composeRule.onNodeWithTag("shared_patient_dni_value_edi")
                .assertTextContains("72223344", substring = true)
            composeRule.onNodeWithTag("edi_summary_crono_age_value").assertIsDisplayed()
            composeRule.onNodeWithTag("edi_summary_corrected_age_value").assertIsDisplayed()
            composeRule.onAllNodesWithTag("calculadora_active_patient_demographics_summary").assertCountEquals(0)

            composeRule.runOnIdle { vm.selectTab(AppTab.HUANCA_TEST) }
            waitUntilIdle()
            composeRule.onNodeWithTag("huanca_patient_identification_card").assertIsDisplayed()
            composeRule.onNodeWithTag("huanca_patient_name_value")
                .assertTextContains("Nicolás Herrera Quispe", substring = true)
            composeRule.onNodeWithTag("huanca_patient_dni_value")
                .assertTextContains("72223344", substring = true)
            composeRule.onNodeWithTag("huanca_patient_crono_age_value").assertIsDisplayed()
            composeRule.onNodeWithTag("huanca_patient_corrected_age_value").assertIsDisplayed()
            composeRule.onAllNodesWithTag("calculadora_active_patient_demographics_summary").assertCountEquals(0)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 10. Paciente activo sin fecha de nacimiento válida: bloquea OMS y ofrece «Editar»
    // -------------------------------------------------------------------------
    @Test
    fun caso10_pacienteActivoSinFechaNacimientoBloqueaOmsYOfreceEditar() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            createPatientViaVmAndActivate(
                vm = vm,
                firstNames = "Valentina",
                lastNames = "Ríos Salas",
                dni = "76112233",
                fechaNacimiento = "",
                sexo = SexoBiologico.NINA,
                esPrematuro = false
            )

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            composeRule.onNodeWithTag("peso_input_field").performScrollTo().performTextReplacement("9.0")
            composeRule.onNodeWithTag("longitud_input_field").performScrollTo().performTextReplacement("74.0")
            waitUntilIdle()

            assertFalse(vm.uiState.value.isChronologicalAgeVerifiable)
            composeRule.onNodeWithTag("calculadora_pt_badge")
                .performScrollTo()
                .assertTextContains("Datos incompletos", substring = true)
            composeRule.onNodeWithTag("calculadora_imc_zscore_text")
                .performScrollTo()
                .assertTextContains("IMC/E: Edad no verificable", substring = true)

            composeRule.onNodeWithTag("continuar_curvas_button").performScrollTo().performClick()
            waitUntilIdle()

            assertEquals(AppTab.CALCULADORA, vm.uiState.value.currentTab)
            composeRule.onNodeWithTag("calc_missing_patient_warning_banner")
                .performScrollTo()
                .assertIsDisplayed()
            composeRule.onNodeWithTag("calc_missing_patient_action_button")
                .performScrollTo()
                .assertTextContains("Editar", substring = true)
                .performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_patient_identification_sheet").assertIsDisplayed()
        } finally {
            db.close()
        }
    }
}
