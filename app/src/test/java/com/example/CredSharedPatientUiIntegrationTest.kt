package com.example

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.model.AppTab
import com.example.model.CredEdiUiState
import com.example.model.EdiBirthMaturityCondition
import com.example.model.EdiItemResponse
import com.example.model.EdiOfficialCatalog
import com.example.model.EdiPhase1SessionManager
import com.example.model.EvaluationPersistenceStatus
import com.example.model.HuancaInformationSource
import com.example.model.HuancaMilestoneRating
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPersistenceStatus
import com.example.model.SexoBiologico
import com.example.model.SharedActivePatientStatus
import com.example.model.SharedPatientUiOperationResult
import com.example.persistence.CreatePatientMasterRequest
import com.example.persistence.CredEdiCipherProvider
import com.example.persistence.CredEdiCryptoManager
import com.example.persistence.CredEdiDatabase
import com.example.persistence.CredEdiPersistenceRepository
import com.example.persistence.JvmAesGcmCipherProvider
import com.example.persistence.PatientIdentityLinkStatus
import com.example.persistence.PatientIdentityLinkType
import com.example.persistence.PatientNameStructureMode
import com.example.persistence.SaveEvaluationResult
import com.example.persistence.SaveHuancaEvaluationResult
import com.example.util.EdiPdfExporter
import com.example.viewmodel.CredEdiViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * ROOM v4 — LOTE 4:
 * Suite obligatoria de integración UI + ViewModel + Room v4 (18 casos críticos) para el
 * formulario único compartido de identificación del paciente en Calculadora Antropométrica,
 * Prueba EDI y Huanca Test.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xxhdpi")
class CredSharedPatientUiIntegrationTest {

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

    private fun openTabViaViewModel(vm: CredEdiViewModel, tab: AppTab) {
        composeRule.runOnIdle { vm.selectTab(tab) }
        waitUntilIdle()
    }

    private fun fillBasicPatientSheetAndSave(
        firstNames: String,
        lastNames: String,
        dni: String? = null,
        birthDate: String = "15/06/2025",
        selectGirl: Boolean = false
    ) {
        composeRule.onNodeWithTag("shared_patient_identification_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("shared_sheet_first_names_input").performScrollTo().performTextReplacement(firstNames)
        composeRule.onNodeWithTag("shared_sheet_last_names_input").performScrollTo().performTextReplacement(lastNames)
        if (dni != null) {
            composeRule.onNodeWithTag("shared_sheet_dni_input").performScrollTo().performTextReplacement(dni)
        }
        composeRule.onNodeWithTag("shared_sheet_birth_date_input").performScrollTo().performTextReplacement(birthDate)
        if (selectGirl) {
            composeRule.onNodeWithTag("shared_sheet_sexo_nina").performScrollTo().performClick()
        } else {
            composeRule.onNodeWithTag("shared_sheet_sexo_nino").performScrollTo().performClick()
        }
        composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()
        waitUntilIdle()
    }

    private fun completeMinimalEdiCurrentGroup(vm: CredEdiViewModel) {
        val state = vm.uiState.value
        val groupNumber = state.ediEngineState.activeGroupNumber
        val spec = EdiOfficialCatalog.getGroup(groupNumber)
        spec.areaItems.values.flatten().forEach { item ->
            if (item.uniqueId == "G13_LE_13_3" || item.uniqueId == "G14_LE_14_3") {
                vm.recordEdiDualEvidence(item.uniqueId, true, true, null, "Evaluación consistente")
            } else {
                vm.recordEdiCurrentItemResponse(item.uniqueId, EdiItemResponse.YES)
            }
        }
        EdiOfficialCatalog.getApplicableEnItems(groupNumber).forEach {
            vm.recordEdiCurrentItemResponse(it.uniqueId, EdiItemResponse.NO)
        }
        spec.alaItems.forEach {
            vm.recordEdiCurrentItemResponse(it.uniqueId, EdiItemResponse.NO)
        }
        EdiOfficialCatalog.frbItems.forEach {
            vm.recordEdiCurrentItemResponse(it.uniqueId, EdiItemResponse.NO)
        }
        spec.aleItems.forEach { item ->
            if (item.uniqueId == "G12_ALE_12_3") {
                vm.recordEdiDualEvidence(item.uniqueId, false, false, null, "Sin alerta")
            } else {
                vm.recordEdiCurrentItemResponse(item.uniqueId, EdiItemResponse.NO)
            }
        }
    }

    private fun firstMandatoryEdiItemId(state: CredEdiUiState): String {
        val spec = EdiOfficialCatalog.getGroup(state.ediEngineState.activeGroupNumber)
        return spec.areaItems.values.flatten().first().uniqueId
    }

    private fun firstApplicableHuancaHitoId(state: CredEdiUiState): String {
        val pauta = HuancaOfficialCatalog.selectPautaForState(state).pautaOficial
            ?: HuancaOfficialCatalog.allMilestones.first().edadColumna
        return HuancaOfficialCatalog.allMilestones.first { it.edadColumna == pauta }.idInterno
    }

    private fun recordHuancaRating(
        vm: CredEdiViewModel,
        hitoId: String,
        rating: HuancaMilestoneRating
    ) {
        vm.selectHuancaMilestoneSource(hitoId, HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating(hitoId, rating)
    }

    private fun createPatientViaRepoAndActivate(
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
    // CASO 1: Registrar paciente desde Calculadora
    // -------------------------------------------------------------------------
    @Test
    fun caso01_registrarPacienteDesdeCalculadora() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Calculadora visible con tarjeta compartida y botón de registro
            composeRule.onNodeWithTag("shared_patient_identification_card_calculadora").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_btn_register_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()

            fillBasicPatientSheetAndSave(
                firstNames = "Mateo Alonso",
                lastNames = "Paredes Quispe",
                dni = "00451234",
                birthDate = "10/06/2025",
                selectGirl = false
            )
            waitUntilState(vm) { it.activePatientMaster?.displayFullName == "Mateo Alonso Paredes Quispe" }

            // Confirmación en Calculadora y en estado persistente
            val active = vm.uiState.value.activePatientMaster
            assertNotNull(active)
            assertEquals("Mateo Alonso Paredes Quispe", active!!.displayFullName)
            assertEquals("00451234", active.dni)
            composeRule.onNodeWithTag("shared_patient_name_value_calculadora")
                .assertTextContains("Mateo Alonso Paredes Quispe")
            composeRule.onNodeWithTag("shared_patient_dni_value_calculadora")
                .assertTextContains("00451234")

            // Propagación inmediata a EDI y Huanca Test
            openTabViaViewModel(vm, AppTab.EDI)
            composeRule.onNodeWithTag("shared_patient_name_value_edi")
                .assertTextContains("Mateo Alonso Paredes Quispe")
            composeRule.onNodeWithTag("shared_patient_dni_value_edi")
                .assertTextContains("00451234")

            openTabViaViewModel(vm, AppTab.HUANCA_TEST)
            composeRule.onNodeWithTag("huanca_patient_name_value")
                .assertTextContains("Mateo Alonso Paredes Quispe")
            composeRule.onNodeWithTag("huanca_patient_dni_value")
                .assertTextContains("00451234")
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 2: Registrar paciente desde EDI
    // -------------------------------------------------------------------------
    @Test
    fun caso02_registrarPacienteDesdeEdi() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            openTabViaViewModel(vm, AppTab.EDI)

            composeRule.onNodeWithTag("patient_identification_section").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_btn_register_patient_edi").performScrollTo().performClick()
            waitUntilIdle()

            fillBasicPatientSheetAndSave(
                firstNames = "Lucía Fernanda",
                lastNames = "Rojas Huamán",
                dni = "71234567",
                birthDate = "05/05/2025",
                selectGirl = true
            )
            waitUntilState(vm) { it.activePatientMaster?.displayFullName == "Lucía Fernanda Rojas Huamán" }

            assertEquals("Lucía Fernanda Rojas Huamán", vm.uiState.value.activePatientMaster?.displayFullName)
            assertEquals(SexoBiologico.NINA, vm.uiState.value.sexo)
            composeRule.onNodeWithTag("shared_patient_name_value_edi")
                .assertTextContains("Lucía Fernanda Rojas Huamán")

            openTabViaViewModel(vm, AppTab.CALCULADORA)
            composeRule.onNodeWithTag("shared_patient_name_value_calculadora")
                .assertTextContains("Lucía Fernanda Rojas Huamán")

            openTabViaViewModel(vm, AppTab.HUANCA_TEST)
            composeRule.onNodeWithTag("huanca_patient_name_value")
                .assertTextContains("Lucía Fernanda Rojas Huamán")
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 3: Registrar paciente desde Huanca Test (resuelve "No registrado" no editable)
    // -------------------------------------------------------------------------
    @Test
    fun caso03_registrarPacienteDesdeHuancaTest_resuelveNoRegistradoEditable() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            openTabViaViewModel(vm, AppTab.HUANCA_TEST)

            // Inicialmente muestra "No registrado" pero con acción directa para registrar
            composeRule.onNodeWithTag("huanca_patient_identification_card").assertIsDisplayed()
            composeRule.onNodeWithTag("huanca_patient_name_value").assertTextContains("No registrado")
            composeRule.onNodeWithTag("huanca_patient_dni_value").assertTextContains("No registrado")
            composeRule.onNodeWithTag("shared_btn_register_patient_huanca").performScrollTo().performClick()
            waitUntilIdle()

            fillBasicPatientSheetAndSave(
                firstNames = "Camila Sofía",
                lastNames = "Mendoza Chávez",
                dni = "00991122",
                birthDate = "12/04/2025",
                selectGirl = true
            )
            waitUntilState(vm) { it.activePatientMaster?.displayFullName == "Camila Sofía Mendoza Chávez" }

            composeRule.onNodeWithTag("huanca_patient_name_value")
                .assertTextContains("Camila Sofía Mendoza Chávez")
            composeRule.onNodeWithTag("huanca_patient_dni_value")
                .assertTextContains("00991122")

            // Huanca Test NO agrega botones de impresión ni exportación PDF
            composeRule.onAllNodesWithText("Exportar PDF", substring = true, ignoreCase = true)
                .assertCountEquals(0)
            composeRule.onAllNodesWithText("Imprimir", substring = true, ignoreCase = true)
                .assertCountEquals(0)

            // Propagación a Calculadora y EDI
            openTabViaViewModel(vm, AppTab.CALCULADORA)
            composeRule.onNodeWithTag("shared_patient_name_value_calculadora")
                .assertTextContains("Camila Sofía Mendoza Chávez")
            openTabViaViewModel(vm, AppTab.EDI)
            composeRule.onNodeWithTag("shared_patient_name_value_edi")
                .assertTextContains("Camila Sofía Mendoza Chávez")
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 4: Editar identificación desde cualquiera de los tres módulos
    // -------------------------------------------------------------------------
    @Test
    fun caso04_editarIdentificacionDesdeCalculadoraEdiYHuanca() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            val subjectUuid = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Diego",
                lastNames = "Salazar",
                dni = "45678901"
            )
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // 1. Editar desde Calculadora
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_first_names_input").performScrollTo().performTextReplacement("Diego André")
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster?.displayFullName == "Diego André Salazar" }
            assertEquals("Diego André Salazar", vm.uiState.value.activePatientMaster?.displayFullName)
            assertEquals(subjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)

            // 2. Editar desde EDI
            openTabViaViewModel(vm, AppTab.EDI)
            composeRule.onNodeWithTag("shared_btn_edit_patient_edi").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_last_names_input").performScrollTo().performTextReplacement("Salazar Torres")
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster?.displayFullName == "Diego André Salazar Torres" }
            assertEquals("Diego André Salazar Torres", vm.uiState.value.activePatientMaster?.displayFullName)
            assertEquals(subjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)

            // 3. Editar desde Huanca Test
            openTabViaViewModel(vm, AppTab.HUANCA_TEST)
            composeRule.onNodeWithTag("shared_btn_edit_patient_huanca").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_first_names_input").performScrollTo().performTextReplacement("Diego A.")
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster?.displayFullName == "Diego A. Salazar Torres" }
            assertEquals("Diego A. Salazar Torres", vm.uiState.value.activePatientMaster?.displayFullName)
            assertEquals(subjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 5: Propagación inmediata de datos al cambiar de pestaña sin reiniciar evaluaciones
    // -------------------------------------------------------------------------
    @Test
    fun caso05_propagacionInmediataAlCambiarDePestanaSinReiniciarEvaluaciones() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Valentina",
                lastNames = "Quispe",
                dni = "00334455"
            )
            // Registrar avance clínico parcial en EDI y en Huanca Test
            val ediItemId = firstMandatoryEdiItemId(vm.uiState.value)
            vm.recordEdiCurrentItemResponse(ediItemId, EdiItemResponse.YES)
            val huancaHitoId = firstApplicableHuancaHitoId(vm.uiState.value)
            recordHuancaRating(vm, huancaHitoId, HuancaMilestoneRating.SI)
            val evalDateBefore = vm.uiState.value.fechaEvaluacion

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Editar nombre desde Calculadora
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_first_names_input").performScrollTo().performTextReplacement("Valentina Luz")
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster?.displayFullName == "Valentina Luz Quispe" }

            // Verificar propagación inmediata y preservación íntegra de respuestas EDI/Huanca y fecha de evaluación
            openTabViaViewModel(vm, AppTab.EDI)
            composeRule.onNodeWithTag("shared_patient_name_value_edi")
                .assertTextContains("Valentina Luz Quispe")
            assertEquals(
                EdiItemResponse.YES,
                vm.uiState.value.ediEngineState.activeSession.currentGroupResponses[ediItemId]
            )

            openTabViaViewModel(vm, AppTab.HUANCA_TEST)
            composeRule.onNodeWithTag("huanca_patient_name_value")
                .assertTextContains("Valentina Luz Quispe")
            assertEquals(
                HuancaMilestoneRating.SI,
                vm.uiState.value.huancaSessionState.milestoneRecords[huancaHitoId]?.rating
            )
            assertEquals(evalDateBefore, vm.uiState.value.fechaEvaluacion)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 6: DNI vacío y registro posterior preservando ceros iniciales
    // -------------------------------------------------------------------------
    @Test
    fun caso06_dniVacioYRegistroPosteriorPreservandoCerosIniciales() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Crear paciente SIN DNI
            composeRule.onNodeWithTag("shared_btn_register_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            fillBasicPatientSheetAndSave(
                firstNames = "Thiago",
                lastNames = "Vargas León",
                dni = "",
                birthDate = "20/07/2025"
            )
            waitUntilState(vm) { it.activePatientMaster?.displayFullName == "Thiago Vargas León" }

            val createdUuid = vm.uiState.value.activePatientMaster?.patientSubjectUuid
            assertNotNull(createdUuid)
            assertEquals("", vm.uiState.value.activePatientMaster?.dni)
            composeRule.onNodeWithTag("shared_patient_dni_value_calculadora").assertTextContains("Sin DNI")

            // Abrir edición y registrar DNI con ceros a la izquierda por primera vez
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            // Verificar aviso de ingreso parcial en el árbol semántico no fusionado del OutlinedTextField
            composeRule.onNodeWithTag("shared_sheet_dni_input").performScrollTo().performTextInput("0045")
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_dni_partial_hint", useUnmergedTree = true)
                .performScrollTo()
                .assertIsDisplayed()

            // Completar 8 dígitos con ceros iniciales
            composeRule.onNodeWithTag("shared_sheet_dni_input").performScrollTo().performTextReplacement("00451234")
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster?.dni == "00451234" }

            val updated = vm.uiState.value.activePatientMaster
            assertNotNull(updated)
            assertEquals(createdUuid, updated!!.patientSubjectUuid)
            assertEquals("00451234", updated.dni)
            composeRule.onNodeWithTag("shared_patient_dni_value_calculadora").assertTextContains("00451234")
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 7: Bloqueo de DNI duplicado sin fusión automática ni DNI en claro en error
    // -------------------------------------------------------------------------
    @Test
    fun caso07_bloqueoDeDniDuplicadoSinFusionAutomaticaYMensajesSinDniEnClaro() {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val uuidA = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Ana Paula",
                lastNames = "Gómez Díaz",
                dni = "00112233"
            )
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Intentar registrar otro paciente con el mismo DNI
            composeRule.onNodeWithTag("shared_btn_new_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            fillBasicPatientSheetAndSave(
                firstNames = "Carlos",
                lastNames = "Soto Ruiz",
                dni = "00112233",
                birthDate = "01/05/2025"
            )

            // Esperar a que la validación asíncrona contra Room v4 exponga el conflicto y renderice el banner
            waitUntilState(vm) { it.sharedPatientLastErrorOrConflictMessage != null }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("shared_sheet_error_banner").fetchSemanticsNodes().isNotEmpty()
            }

            // Debe bloquearse mostrando banner de conflicto y botón para seleccionar al titular existente
            composeRule.onNodeWithTag("shared_sheet_error_banner").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("shared_sheet_switch_to_conflicting_patient_btn").performScrollTo().assertIsDisplayed()
            // El mensaje de error jamás debe exponer el DNI completo en texto claro
            val stateErrorMsg = vm.uiState.value.sharedPatientLastErrorOrConflictMessage.orEmpty()
            assertTrue("Mensaje en estado no debe contener DNI en claro", !stateErrorMsg.contains("00112233"))
            composeRule.onNodeWithTag("shared_sheet_error_banner")
                .assert(SemanticsMatcher("No debe exponer DNI en claro") { node ->
                    val texts = node.config.getOrElseNullable(SemanticsProperties.Text) { null }
                        ?.joinToString(" ") { it.text }.orEmpty()
                    !texts.contains("00112233")
                })

            // Verificar que solo existe 1 paciente maestro (cero duplicados, cero fusiones)
            val allPatients = runBlocking { repo.listRegisteredPatientMasters() }
            assertEquals(1, allPatients.size)
            assertEquals(uuidA, allPatients.first().patientSubjectUuid)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 8: Corrección auditada de DNI conserva patientSubjectUuid
    // -------------------------------------------------------------------------
    @Test
    fun caso08_correccionAuditadaDeDniConservaPatientSubjectUuid() {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val subjectUuid = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Sebastián",
                lastNames = "Campos Silva",
                dni = "00778899"
            )
            // Persistir una evaluación EDI y una Huanca previas para verificar que conservan su vínculo
            val ediItemId = firstMandatoryEdiItemId(vm.uiState.value)
            vm.recordEdiCurrentItemResponse(ediItemId, EdiItemResponse.YES)
            runBlocking { vm.saveCurrentEvaluationManuallySuspend() }
            val huancaHitoId = firstApplicableHuancaHitoId(vm.uiState.value)
            recordHuancaRating(vm, huancaHitoId, HuancaMilestoneRating.SI)
            runBlocking { vm.saveCurrentHuancaEvaluationManuallySuspend() }

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Abrir edición -> pulsar "Corregir / cambiar DNI"
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_existing_dni_readonly").performScrollTo().assertTextContains("00778899")
            composeRule.onNodeWithTag("shared_sheet_manage_dni_btn").performScrollTo().performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("shared_dni_change_resolution_dialog").fetchSemanticsNodes().isNotEmpty()
            }

            // Diálogo de resolución explícita de DNI abierto
            composeRule.onNodeWithTag("shared_dni_change_resolution_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_dni_dialog_input").performTextReplacement("00778890")
            waitUntilIdle()

            // Intentar corregir sin nota de auditoría -> bloqueado
            composeRule.onNodeWithTag("shared_dni_dialog_confirm_correction_btn").performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_dni_dialog_error_banner").performScrollTo().assertIsDisplayed()

            // Ingresar nota de auditoría y confirmar corrección del mismo paciente
            composeRule.onNodeWithTag("shared_dni_dialog_audit_note_input")
                .performScrollTo()
                .performTextInput("Error tipográfico en dígito final")
            composeRule.onNodeWithTag("shared_dni_dialog_confirm_correction_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster?.dni == "00778890" }

            val updated = vm.uiState.value.activePatientMaster
            assertNotNull(updated)
            assertEquals(subjectUuid, updated!!.patientSubjectUuid)
            assertEquals("00778890", updated.dni)
            val links = runBlocking {
                repo.listIdentityLinksForSubject(subjectUuid, includeRevoked = true)
            }
            val dniLinks = links.filter { it.linkedIdentityType == PatientIdentityLinkType.DOCUMENT_DNI }
            assertEquals(1, dniLinks.count { it.linkStatus == PatientIdentityLinkStatus.ACTIVE })
            assertEquals(1, dniLinks.count { it.linkStatus == PatientIdentityLinkStatus.REVOKED_BY_CORRECTION })
            assertTrue(vm.uiState.value.filteredPatientEdiHistory.isNotEmpty())
            assertTrue(vm.uiState.value.filteredPatientEdiHistory.all { it.patientIdentification.patientSubjectUuid == subjectUuid })
            assertTrue(vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.isNotEmpty())
            assertTrue(vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.all { it.patientIdentification.patientSubjectUuid == subjectUuid })
            composeRule.onNodeWithTag("shared_patient_dni_value_calculadora").assertTextContains("00778890")
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 9: Cambio de paciente con borradores pendientes (guardar y cambiar)
    // -------------------------------------------------------------------------
    @Test
    fun caso09_cambioDePacienteConBorradoresPendientesGuardarYCambiar() {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val uuidA = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Sofía",
                lastNames = "Alvarez",
                dni = "00221100"
            )
            val uuidB = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Nicolás",
                lastNames = "Benítez",
                dni = "00332211"
            )
            // Volver a activar A y registrar borradores pendientes en EDI y Huanca
            runBlocking { vm.requestSwitchActivePatientSuspend(uuidA) }
            val ediItemId = firstMandatoryEdiItemId(vm.uiState.value)
            vm.recordEdiCurrentItemResponse(ediItemId, EdiItemResponse.YES)
            val huancaHitoId = firstApplicableHuancaHitoId(vm.uiState.value)
            recordHuancaRating(vm, huancaHitoId, HuancaMilestoneRating.SI)

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            openTabViaViewModel(vm, AppTab.EDI)

            // Abrir selector y elegir paciente B -> aparece guardián de borradores
            composeRule.onNodeWithTag("shared_btn_switch_patient_edi").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_patient_switcher_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_switcher_item_$uuidB").performClick()
            waitUntilState(vm) { it.pendingPatientSwitchConfirmation != null }

            composeRule.onNodeWithTag("shared_unsaved_switch_guard_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_switch_guard_save_and_switch_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster?.patientSubjectUuid == uuidB }

            // Paciente B queda activo y los borradores de A quedaron guardados en Room v4
            assertEquals(uuidB, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            val ediForA = runBlocking { repo.listSavedEvaluationSummariesForPatient(uuidA) }
            val huancaForA = runBlocking { repo.listSavedHuancaSummariesForPatientMaster(uuidA) }
            assertTrue("Borrador EDI de A debe quedar persistido", ediForA.isNotEmpty())
            assertTrue("Borrador Huanca de A debe quedar persistido", huancaForA.isNotEmpty())
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 10: Cancelación de cambio de paciente conserva estado intacto
    // -------------------------------------------------------------------------
    @Test
    fun caso10_cancelacionDeCambioDePacienteConservaEstadoIntacto() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            val uuidA = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Elena",
                lastNames = "Morales",
                dni = "00554433"
            )
            val uuidB = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Bruno",
                lastNames = "Cárdenas",
                dni = "00665544"
            )
            runBlocking { vm.requestSwitchActivePatientSuspend(uuidA) }
            val ediItemId = firstMandatoryEdiItemId(vm.uiState.value)
            vm.recordEdiCurrentItemResponse(ediItemId, EdiItemResponse.NO)

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            openTabViaViewModel(vm, AppTab.EDI)

            composeRule.onNodeWithTag("shared_btn_switch_patient_edi").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_switcher_item_$uuidB").performClick()
            waitUntilState(vm) { it.pendingPatientSwitchConfirmation != null }

            composeRule.onNodeWithTag("shared_unsaved_switch_guard_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_switch_guard_cancel_btn").performClick()
            waitUntilState(vm) { it.pendingPatientSwitchConfirmation == null }

            // Paciente A sigue activo y su respuesta EDI permanece intacta
            assertEquals(uuidA, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertEquals(
                EdiItemResponse.NO,
                vm.uiState.value.ediEngineState.activeSession.currentGroupResponses[ediItemId]
            )
            assertNull(vm.uiState.value.pendingPatientSwitchConfirmation)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 11: Conservación de nombres históricos compuestos (LEGACY_COMBINED_UNCONFIRMED)
    // -------------------------------------------------------------------------
    @Test
    fun caso11_conservacionDeNombresHistoricosCompuestosLegacyCombinedYConfirmacionSeparada() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            val literalLegacyName = "María Del Carmen De La Cruz Quispe"
            runBlocking {
                val res = vm.registerNewSharedPatientMasterSuspend(
                    CreatePatientMasterRequest(
                        firstNames = "",
                        lastNames = "",
                        nameStructureMode = PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED,
                        legacyCombinedFullName = literalLegacyName,
                        dni = "00817263",
                        fechaNacimiento = "14/05/2025",
                        sexo = SexoBiologico.NINA,
                        activateImmediately = true
                    )
                )
                assertTrue(res is SharedPatientUiOperationResult.Success)
            }

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Tarjeta muestra badge de legado compuesto sin dividir
            composeRule.onNodeWithTag("shared_legacy_combined_name_badge").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_patient_name_value_calculadora")
                .assertTextContains(literalLegacyName)

            // Abrir formulario en edición: conserva literal sin dividir automáticamente
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_legacy_name_section").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_sheet_legacy_literal_name").assertTextContains(literalLegacyName)
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()
            waitUntilIdle()
            assertEquals(
                PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED,
                vm.uiState.value.activePatientMaster?.nameStructureMode
            )
            assertEquals(literalLegacyName, vm.uiState.value.activePatientMaster?.legacyCombinedFullName)

            // Confirmación explícita para separar en nombres y apellidos
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_confirm_split_legacy_name_toggle").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_first_names_input").performScrollTo().performTextReplacement("María Del Carmen")
            composeRule.onNodeWithTag("shared_sheet_last_names_input").performScrollTo().performTextReplacement("De La Cruz Quispe")
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()
            waitUntilState(vm) {
                it.activePatientMaster?.nameStructureMode == PatientNameStructureMode.STRUCTURED_SEPARATE
            }

            val migrated = vm.uiState.value.activePatientMaster
            assertNotNull(migrated)
            assertEquals(PatientNameStructureMode.STRUCTURED_SEPARATE, migrated!!.nameStructureMode)
            assertEquals("María Del Carmen", migrated.firstNames)
            assertEquals("De La Cruz Quispe", migrated.lastNames)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 12: Cambios demográficos con confirmación explícita y cancelación segura
    // -------------------------------------------------------------------------
    @Test
    fun caso12_cambiosDemograficosConConfirmacionExplicitaYCancelacionSegura() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Gabriel",
                lastNames = "Espinoza",
                dni = "00445566",
                fechaNacimiento = "15/06/2025",
                sexo = SexoBiologico.NINO
            )
            val originalBirthDate = vm.uiState.value.activePatientMaster!!.fechaNacimiento
            val ediItemId = firstMandatoryEdiItemId(vm.uiState.value)
            vm.recordEdiCurrentItemResponse(ediItemId, EdiItemResponse.YES)

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // 1. Proponer cambio de fecha de nacimiento y CANCELAR
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_birth_date_input")
                .performScrollTo()
                .performTextReplacement("15/01/2023")
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()
            waitUntilState(vm) { it.pendingSharedDemographicChangeConfirmation != null }

            composeRule.onNodeWithTag("shared_demographic_change_confirmation_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_demo_before_after_card").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("shared_demo_impact_lines_card").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithTag("shared_demo_confirm_cancel_btn").performClick()
            waitUntilState(vm) { it.pendingSharedDemographicChangeConfirmation == null }

            // Al cancelar no cambia nada ni se pierden respuestas
            assertEquals(originalBirthDate, vm.uiState.value.activePatientMaster?.fechaNacimiento)
            assertEquals(
                EdiItemResponse.YES,
                vm.uiState.value.ediEngineState.activeSession.currentGroupResponses[ediItemId]
            )

            // 2. Proponer nuevamente y CONFIRMAR
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_birth_date_input")
                .performScrollTo()
                .performTextReplacement("15/01/2023")
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()
            waitUntilState(vm) { it.pendingSharedDemographicChangeConfirmation != null }

            composeRule.onNodeWithTag("shared_demographic_change_confirmation_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_demo_confirm_apply_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster?.fechaNacimiento == "15/01/2023" }

            assertEquals("15/01/2023", vm.uiState.value.activePatientMaster?.fechaNacimiento)
            assertEquals("15/01/2023", vm.uiState.value.fechaNacimiento)
            // No se trasladan respuestas incompatibles de un grupo EDI distinto
            assertNull(vm.uiState.value.ediEngineState.activeSession.currentGroupResponses[ediItemId])
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 13: Edades calculadas en estricta solo lectura (no editables)
    // -------------------------------------------------------------------------
    @Test
    fun caso13_edadesCalculadasEnSoloLecturaNoEditables() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Liam",
                lastNames = "Fernández",
                dni = "00918273",
                fechaNacimiento = "15/06/2025",
                esPrematuro = true,
                egSemanas = 32
            )
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            val notEditableMatcher = SemanticsMatcher("No editable (sin SetText)") { node ->
                SemanticsActions.SetText !in node.config
            }

            // En Calculadora
            composeRule.onNodeWithTag("shared_patient_crono_age_value_calculadora").assert(notEditableMatcher)
            composeRule.onNodeWithTag("shared_patient_corrected_age_value_calculadora").assert(notEditableMatcher)

            // En Formulario Compartido
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_readonly_crono_age")
                .performScrollTo()
                .assert(notEditableMatcher)
            composeRule.onNodeWithTag("shared_sheet_readonly_corrected_age")
                .performScrollTo()
                .assert(notEditableMatcher)
            composeRule.onNodeWithTag("shared_sheet_cancel_btn").performClick()
            waitUntilIdle()

            // En EDI
            openTabViaViewModel(vm, AppTab.EDI)
            composeRule.onNodeWithTag("edi_summary_crono_age_value").assert(notEditableMatcher)
            composeRule.onNodeWithTag("edi_summary_corrected_age_value").assert(notEditableMatcher)

            // En Huanca Test
            openTabViaViewModel(vm, AppTab.HUANCA_TEST)
            composeRule.onNodeWithTag("huanca_patient_crono_age_value").assert(notEditableMatcher)
            composeRule.onNodeWithTag("huanca_patient_corrected_age_value").assert(notEditableMatcher)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 14: Ausencia de duplicación de formularios y bloqueo sin paciente activo
    // -------------------------------------------------------------------------
    @Test
    fun caso14_ausenciaDeDuplicacionDeFormulariosYModoCalculoRapidoIndependiente() {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Sin paciente activo: Calculadora muestra únicamente «Nuevo paciente» y «Cambiar paciente»,
            // sin sección demográfica duplicada, sin crear paciente ficticio y sin emitir clasificación OMS
            assertEquals(SharedActivePatientStatus.NO_ACTIVE_PATIENT, vm.uiState.value.sharedActivePatientStatus)
            composeRule.onNodeWithTag("shared_btn_register_patient_calculadora").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").assertIsDisplayed()
            composeRule.onAllNodesWithTag("shared_calculadora_quick_mode_hint").assertCountEquals(0)
            composeRule.onAllNodesWithTag("sexo_biologico_section").assertCountEquals(0)

            composeRule.runOnIdle {
                vm.updatePesoInput("8.4")
                vm.updateLongitudInput("70.5")
            }
            waitUntilIdle()
            assertEquals(8.4, vm.uiState.value.pesoKg, 0.01)
            assertEquals(70.5, vm.uiState.value.longitudCm, 0.01)
            composeRule.onNodeWithTag("calculadora_pt_badge")
                .performScrollTo()
                .assertTextContains("Requiere paciente", substring = true)
            assertTrue(
                "Sin paciente activo NO debe crear pacientes ficticios en Room v4",
                runBlocking { repo.listRegisteredPatientMasters() }.isEmpty()
            )

            // Verificar que NO existen campos inline duplicados (patient_full_name_input / patient_dni_input) en ningún módulo
            composeRule.onAllNodesWithTag("patient_full_name_input").assertCountEquals(0)
            composeRule.onAllNodesWithTag("patient_dni_input").assertCountEquals(0)

            openTabViaViewModel(vm, AppTab.EDI)
            composeRule.onAllNodesWithTag("patient_full_name_input").assertCountEquals(0)
            composeRule.onAllNodesWithTag("patient_dni_input").assertCountEquals(0)

            openTabViaViewModel(vm, AppTab.HUANCA_TEST)
            composeRule.onAllNodesWithTag("patient_full_name_input").assertCountEquals(0)
            composeRule.onAllNodesWithTag("patient_dni_input").assertCountEquals(0)

            // Crear paciente y luego limpiar paciente activo desde el selector
            createPatientViaRepoAndActivate(vm, "Lucas", "Ramos", "00516273")
            openTabViaViewModel(vm, AppTab.CALCULADORA)
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_switcher_clear_active_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster == null }
            assertEquals(SharedActivePatientStatus.NO_ACTIVE_PATIENT, vm.uiState.value.sharedActivePatientStatus)
            assertNull(vm.uiState.value.activePatientMaster)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 15: Preservación inmutable de evaluaciones EDI y Huanca finalizadas + aviso divergencia
    // -------------------------------------------------------------------------
    @Test
    fun caso15_preservacionInmutableDeEvaluacionesEdiYHuancaFinalizadasYAvisoDivergencia() {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Adriana",
                lastNames = "Quispe Soto",
                dni = "00617283",
                fechaNacimiento = "15/06/2025",
                sexo = SexoBiologico.NINA
            )
            val patient = vm.uiState.value.activePatientMaster!!

            // Persistir una evaluación EDI COMPLETED y una Huanca COMPLETED_READ_ONLY con los datos originales
            val ediEvalUuid = repo.generateNewEvaluationUuid()
            val groupNumber = 8
            val spec = EdiOfficialCatalog.getGroup(groupNumber)
            var completedEngine = EdiPhase1SessionManager.createInitialState(groupNumber)
            EdiOfficialCatalog.frbItems.forEach { item ->
                completedEngine = EdiPhase1SessionManager.recordCurrentGroupItemResponse(completedEngine, item.uniqueId, EdiItemResponse.NO)
            }
            spec.aleItems.forEach { item ->
                completedEngine = EdiPhase1SessionManager.recordCurrentGroupItemResponse(completedEngine, item.uniqueId, EdiItemResponse.NO)
            }
            spec.areaItems.values.flatten().forEach { item ->
                completedEngine = EdiPhase1SessionManager.recordCurrentGroupItemResponse(completedEngine, item.uniqueId, EdiItemResponse.YES)
            }
            EdiOfficialCatalog.getApplicableEnItems(groupNumber).forEach { item ->
                completedEngine = EdiPhase1SessionManager.recordCurrentGroupItemResponse(completedEngine, item.uniqueId, EdiItemResponse.NO)
            }
            spec.alaItems.forEach { item ->
                completedEngine = EdiPhase1SessionManager.recordCurrentGroupItemResponse(completedEngine, item.uniqueId, EdiItemResponse.NO)
            }
            val completedEdiState = CredEdiUiState(
                evaluationUuid = ediEvalUuid,
                patientIdentification = patient.toPatientIdentificationData(),
                sexo = SexoBiologico.NINA,
                fechaNacimiento = "15/06/2025",
                fechaEvaluacion = "15/06/2026",
                esPrematuro = false,
                egSemanas = 40,
                egDias = 0,
                ediEgRegistrada = true,
                ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
                ediEngineState = completedEngine
            )
            val savedEdi = runBlocking {
                repo.saveEvaluation(
                    state = completedEdiState,
                    requestedStatus = EvaluationPersistenceStatus.COMPLETED,
                    markAsActiveDraft = false
                )
            }
            assertTrue(savedEdi is SaveEvaluationResult.Success)
            val ediHashBefore = runBlocking { db.evaluationDao().getByUuid(ediEvalUuid)!!.plaintextSha256 }

            val huancaEvalUuid = repo.generateNewHuancaEvaluationUuid()
            val completedHuancaState = completedEdiState.copy(
                huancaSessionState = completedEdiState.huancaSessionState.copy(
                    huancaEvaluationUuid = huancaEvalUuid,
                    persistenceStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
                    isReadOnlyConsultationMode = true
                )
            )
            val savedHuanca = runBlocking {
                repo.saveHuancaEvaluation(
                    state = completedHuancaState,
                    requestedStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
                    markAsActiveDraft = false
                )
            }
            assertTrue(savedHuanca is SaveHuancaEvaluationResult.Success)
            val huancaHashBefore = runBlocking { db.huancaEvaluationDao().getByUuid(huancaEvalUuid)!!.plaintextSha256 }

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Modificar nombre de la ficha maestra activa
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_first_names_input").performScrollTo().performTextReplacement("Adriana María")
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster?.displayFullName == "Adriana María Quispe Soto" }

            // Confirmar inmutabilidad criptográfica en Room v4
            assertEquals(ediHashBefore, runBlocking { db.evaluationDao().getByUuid(ediEvalUuid)!!.plaintextSha256 })
            assertEquals(huancaHashBefore, runBlocking { db.huancaEvaluationDao().getByUuid(huancaEvalUuid)!!.plaintextSha256 })

            // Abrir evaluación EDI finalizada -> snapshot inmutable + aviso de divergencia + sin botón editar
            openTabViaViewModel(vm, AppTab.EDI)
            composeRule.runOnIdle {
                runBlocking { vm.viewCompletedEvaluationFromHistorySuspend(ediEvalUuid) }
            }
            waitUntilState(vm) { it.isReadOnlyConsultationMode }
            composeRule.onNodeWithTag("shared_patient_name_value_edi")
                .assertTextContains("Adriana Quispe Soto")
            composeRule.onNodeWithTag("shared_historical_snapshot_divergence_notice")
                .performScrollTo()
                .assertIsDisplayed()
            composeRule.onAllNodesWithTag("shared_btn_edit_patient_edi").assertCountEquals(0)

            // Abrir evaluación Huanca finalizada -> snapshot inmutable + aviso de divergencia en Principal y Resultados
            openTabViaViewModel(vm, AppTab.HUANCA_TEST)
            composeRule.runOnIdle {
                runBlocking { vm.viewFinalizedHuancaEvaluationReadOnlySuspend(huancaEvalUuid) }
            }
            waitUntilState(vm) { it.huancaSessionState.isReadOnlyConsultationMode }
            composeRule.onNodeWithTag("huanca_patient_name_value")
                .assertTextContains("Adriana Quispe Soto")
            composeRule.onNodeWithTag("shared_historical_snapshot_divergence_notice")
                .performScrollTo()
                .assertIsDisplayed()
            composeRule.onAllNodesWithTag("shared_btn_edit_patient_huanca").assertCountEquals(0)

            composeRule.onNodeWithTag("huanca_btn_open_resultados").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("huanca_resultados_historical_divergence_notice")
                .performScrollTo()
                .assertIsDisplayed()
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 16: Persistencia después de reiniciar (incluso sin DNI) + Base64 canónica
    // -------------------------------------------------------------------------
    @Test
    fun caso16_persistenciaDespuesDeReiniciarIncluyendoPacienteSinDniYBase64Canonica() {
        val cipher = createSeparatedCipherProvider()
        val clock = createMonotonicClock()
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val repo1 = CredEdiPersistenceRepository.fromDatabase(db, cipher, clock)
            val vm1 = CredEdiViewModel(
                persistenceRepository = repo1,
                autoRestoreOnInit = true,
                autosaveDebounceMs = 30L,
                ioDispatcher = Dispatchers.Unconfined
            )
            // Crear paciente SIN DNI y dejarlo activo
            val subjectUuid = createPatientViaRepoAndActivate(
                vm = vm1,
                firstNames = "Renata",
                lastNames = "Flores Medina",
                dni = "",
                fechaNacimiento = "08/08/2025",
                sexo = SexoBiologico.NINA
            )

            // Simular reinicio completo creando un nuevo ViewModel sobre la misma BD Room v4
            val repo2 = CredEdiPersistenceRepository.fromDatabase(db, cipher, clock)
            val vm2 = CredEdiViewModel(
                persistenceRepository = repo2,
                autoRestoreOnInit = true,
                autosaveDebounceMs = 30L,
                ioDispatcher = Dispatchers.Unconfined
            )

            composeRule.setContent { CredEdiApp(viewModel = vm2) }
            waitUntilIdle()

            assertEquals(SharedActivePatientStatus.ACTIVE, vm2.uiState.value.sharedActivePatientStatus)
            assertEquals(subjectUuid, vm2.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertEquals("Renata Flores Medina", vm2.uiState.value.activePatientMaster?.displayFullName)
            assertEquals("", vm2.uiState.value.activePatientMaster?.dni)

            composeRule.onNodeWithTag("shared_patient_name_value_calculadora")
                .assertTextContains("Renata Flores Medina")
            openTabViaViewModel(vm2, AppTab.HUANCA_TEST)
            composeRule.onNodeWithTag("huanca_patient_name_value")
                .assertTextContains("Renata Flores Medina")

            // Verificar contrato criptográfico Base64 estricto RFC 4648 en CredEdiCryptoManager ("v1:<Base64>"):
            // Con 22 bytes de texto plano, el sobre binario (12B IV + 22B texto + 16B GCM tag = 50 bytes, 50 % 3 == 2)
            // tiene 2 bits sobrantes de padding en el último carácter Base64 que DEBEN ser 0 en Base64 canónica.
            val plaintext = "paciente-valido-roomv4".toByteArray(Charsets.UTF_8)
            val encrypted = cipher.encrypt(plaintext)
            assertTrue("Formato de sobre cifrado v1 válido", encrypted.startsWith("v1:"))
            assertEquals(
                "paciente-valido-roomv4",
                cipher.decrypt(encrypted).toString(Charsets.UTF_8)
            )

            val base64Part = encrypted.removePrefix("v1:")
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            val lastChar = base64Part.last()
            val lastIndexInAlphabet = alphabet.indexOf(lastChar)
            assertTrue("Último carácter Base64 válido", lastIndexInAlphabet >= 0)
            // Mutar el bit menos significativo (bit de padding sobrante) produce los mismos 50 bytes al decodificar
            // con Base64 estándar, pero viola la forma canónica RFC 4648 exigida por CredEdiCryptoManager.
            val nonCanonicalLastChar = alphabet[lastIndexInAlphabet xor 1]
            val nonCanonicalBase64Part = base64Part.dropLast(1) + nonCanonicalLastChar
            val tamperedEnvelope = "v1:$nonCanonicalBase64Part"
            var rejected = false
            try {
                cipher.decrypt(tamperedEnvelope)
            } catch (_: Exception) {
                rejected = true
            }
            assertTrue("Payload Base64 no canónico debe ser rechazado", rejected)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 17: Historiales independientes por paciente + selector sin DNI completo
    // -------------------------------------------------------------------------
    @Test
    fun caso17_historialesIndependientesPorPacienteYSelectorSinDniCompleto() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            val uuidA = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Martín",
                lastNames = "Aguilar",
                dni = "00451234"
            )
            // Guardar EDI + Huanca para A
            val ediItemA = firstMandatoryEdiItemId(vm.uiState.value)
            vm.recordEdiCurrentItemResponse(ediItemA, EdiItemResponse.YES)
            runBlocking { vm.saveCurrentEvaluationManuallySuspend() }
            val huancaHitoA = firstApplicableHuancaHitoId(vm.uiState.value)
            recordHuancaRating(vm, huancaHitoA, HuancaMilestoneRating.SI)
            runBlocking { vm.saveCurrentHuancaEvaluationManuallySuspend() }

            // Crear paciente B y guardar su propio EDI + Huanca
            val uuidB = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Isabella",
                lastNames = "Peralta",
                dni = "00889911"
            )
            val ediItemB = firstMandatoryEdiItemId(vm.uiState.value)
            vm.recordEdiCurrentItemResponse(ediItemB, EdiItemResponse.NO)
            runBlocking { vm.saveCurrentEvaluationManuallySuspend() }
            val huancaHitoB = firstApplicableHuancaHitoId(vm.uiState.value)
            recordHuancaRating(vm, huancaHitoB, HuancaMilestoneRating.NO)
            runBlocking { vm.saveCurrentHuancaEvaluationManuallySuspend() }

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Abrir selector compartido y verificar DNI enmascarado (NUNCA DNI completo)
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_patient_switcher_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_switcher_item_subtitle_$uuidA", useUnmergedTree = true)
                .assertTextContains("••••1234", substring = true)
                .assert(SemanticsMatcher("Subtitle A no expone DNI completo") { node ->
                    val texts = node.config.getOrElseNullable(SemanticsProperties.Text) { null }
                        ?.joinToString(" ") { it.text }.orEmpty()
                    !texts.contains("00451234")
                })
            composeRule.onNodeWithTag("shared_switcher_item_subtitle_$uuidB", useUnmergedTree = true)
                .assertTextContains("••••9911", substring = true)
                .assert(SemanticsMatcher("Subtitle B no expone DNI completo") { node ->
                    val texts = node.config.getOrElseNullable(SemanticsProperties.Text) { null }
                        ?.joinToString(" ") { it.text }.orEmpty()
                    !texts.contains("00889911")
                })

            // Búsqueda por DNI exacto (8 dígitos) encuentra únicamente a A
            composeRule.onNodeWithTag("shared_switcher_search_input").performTextReplacement("00451234")
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithTag("shared_switcher_item_$uuidB").fetchSemanticsNodes().isEmpty()
            }
            composeRule.onNodeWithTag("shared_switcher_item_$uuidA").assertIsDisplayed()
            composeRule.onAllNodesWithTag("shared_switcher_item_$uuidB").assertCountEquals(0)

            // Seleccionar A (como B tiene borradores EDI/Huanca abiertos en sesión, confirmar "Guardar borrador y cambiar")
            composeRule.onNodeWithTag("shared_switcher_item_$uuidA").performClick()
            waitUntilState(vm) {
                it.activePatientMaster?.patientSubjectUuid == uuidA || it.pendingPatientSwitchConfirmation != null
            }
            if (vm.uiState.value.pendingPatientSwitchConfirmation != null) {
                composeRule.onNodeWithTag("shared_switch_guard_save_and_switch_btn").performClick()
            }
            waitUntilState(vm) { it.activePatientMaster?.patientSubjectUuid == uuidA }
            assertEquals(uuidA, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            val historyEdiA = vm.uiState.value.filteredPatientEdiHistory
            val historyHuancaA = vm.uiState.value.huancaSessionState.savedPatientHuancaHistory
            assertTrue(historyEdiA.isNotEmpty())
            assertTrue(historyEdiA.all { it.patientIdentification.patientSubjectUuid == uuidA })
            assertTrue(historyHuancaA.isNotEmpty())
            assertTrue(historyHuancaA.all { it.patientIdentification.patientSubjectUuid == uuidA })

            // Cambiar de vuelta a B y verificar aislamiento de B
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_switcher_search_input").performTextClearance()
            composeRule.onNodeWithTag("shared_switcher_item_$uuidB").performClick()
            waitUntilState(vm) {
                it.activePatientMaster?.patientSubjectUuid == uuidB || it.pendingPatientSwitchConfirmation != null
            }
            if (vm.uiState.value.pendingPatientSwitchConfirmation != null) {
                composeRule.onNodeWithTag("shared_switch_guard_save_and_switch_btn").performClick()
            }
            waitUntilState(vm) { it.activePatientMaster?.patientSubjectUuid == uuidB }
            assertEquals(uuidB, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            val historyEdiB = vm.uiState.value.filteredPatientEdiHistory
            val historyHuancaB = vm.uiState.value.huancaSessionState.savedPatientHuancaHistory
            assertTrue(historyEdiB.isNotEmpty())
            assertTrue(historyEdiB.all { it.patientIdentification.patientSubjectUuid == uuidB })
            assertTrue(historyHuancaB.isNotEmpty())
            assertTrue(historyHuancaB.all { it.patientIdentification.patientSubjectUuid == uuidB })
            assertNotEquals(
                historyEdiA.map { it.evaluationUuid }.toSet(),
                historyEdiB.map { it.evaluationUuid }.toSet()
            )
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 18: Conservación de la exportación PDF EDI
    // -------------------------------------------------------------------------
    @Test
    fun caso18_conservacionDeExportacionPdfEdi() {
        val (db, _, vm) = createInMemoryV4Env()
        var exportedPdf: File? = null
        try {
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            openTabViaViewModel(vm, AppTab.EDI)

            // Registrar paciente mediante el formulario compartido desde EDI
            composeRule.onNodeWithTag("shared_btn_register_patient_edi").performScrollTo().performClick()
            waitUntilIdle()
            fillBasicPatientSheetAndSave(
                firstNames = "Joaquín Mateo",
                lastNames = "Castillo Vera",
                dni = "00718293",
                birthDate = "10/06/2025"
            )
            waitUntilState(vm) { it.activePatientMaster?.displayFullName == "Joaquín Mateo Castillo Vera" }
            assertEquals("Joaquín Mateo Castillo Vera", vm.uiState.value.activePatientMaster?.displayFullName)

            // Completar EDI y exportar PDF oficial
            composeRule.runOnIdle { completeMinimalEdiCurrentGroup(vm) }
            waitUntilIdle()

            val exportResult = EdiPdfExporter.exportarFichaOficialEdiPdf(
                context = context,
                state = vm.uiState.value
            )
            assertTrue(
                "La exportación PDF EDI debe seguir funcionando sin regresión: ${exportResult.message}",
                exportResult.success
            )
            assertNotNull(exportResult.filePath)
            exportedPdf = File(exportResult.filePath!!)
            assertTrue(exportedPdf.exists())
            assertTrue(exportedPdf.length() > 1_000L)
            val header = exportedPdf.readBytes().take(5).toByteArray().toString(Charsets.US_ASCII)
            assertEquals("%PDF-", header)
        } finally {
            exportedPdf?.delete()
            db.close()
        }
    }

    // =========================================================================
    // ROOM v4 — LOTE 5 POSTAUDITORÍA: VERIFICACIONES DE SINCRONIZACIÓN Y UX
    // =========================================================================

    // -------------------------------------------------------------------------
    // POSTAUDITORÍA 1, 2 y 3:
    // - Creación inicial con «Nuevo paciente» y «Crear y activar paciente»
    // - No creación de pacientes parciales en Room mientras se escribe sin confirmar
    // - Bloqueo de doble envío y eliminación de etiquetas redundantes
    // -------------------------------------------------------------------------
    @Test
    fun caso19_postAuditoria_nuevoPacienteSinEscriturasParcialesPorTeclaYBloqueoDobleEnvio() {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Verificar simplificación de botones: existe «Nuevo paciente» y «Cambiar paciente», sin «Registrar paciente»
            composeRule.onNodeWithTag("shared_btn_register_patient_calculadora")
                .assertTextContains("Nuevo paciente")
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora")
                .assertTextContains("Cambiar paciente")
            composeRule.onAllNodesWithText("Registrar paciente", ignoreCase = false)
                .assertCountEquals(0)

            // Abrir formulario en modo CREATE
            composeRule.onNodeWithTag("shared_btn_register_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_title").assertTextContains("Nuevo paciente")
            composeRule.onNodeWithTag("shared_sheet_save_btn").assertTextContains("Crear y activar paciente")

            // Escribir tecla por tecla en nombres, apellidos, DNI y fecha sin pulsar «Crear y activar paciente»
            composeRule.onNodeWithTag("shared_sheet_first_names_input").performScrollTo().performTextInput("Valeria")
            composeRule.onNodeWithTag("shared_sheet_last_names_input").performScrollTo().performTextInput("Huamán")
            composeRule.onNodeWithTag("shared_sheet_dni_input").performScrollTo().performTextInput("00449911")
            composeRule.onNodeWithTag("shared_sheet_birth_date_input").performScrollTo().performTextReplacement("12/06/2025")
            waitUntilIdle()

            // Room v4 NO debe haber creado ningún registro parcial mientras el usuario escribe
            assertEquals(0, runBlocking { repo.listRegisteredPatientMasters().size })
            assertNull(vm.uiState.value.activePatientMaster)

            // Confirmar con «Crear y activar paciente»
            composeRule.onNodeWithTag("shared_sheet_save_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster?.displayFullName == "Valeria Huamán" }

            val allMasters = runBlocking { repo.listRegisteredPatientMasters() }
            assertEquals("Solo debe crearse exactamente 1 ficha maestra tras confirmar", 1, allMasters.size)
            assertEquals("Valeria Huamán", allMasters.first().displayFullName)
            assertEquals("00449911", allMasters.first().dni)

            // Con paciente activo, verificar botones unificados: «Editar», «Cambiar paciente», «Nuevo paciente»
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").assertTextContains("Editar")
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").assertTextContains("Cambiar paciente")
            composeRule.onNodeWithTag("shared_btn_new_patient_calculadora").assertTextContains("Nuevo paciente")

            // En el selector de pacientes también debe mostrarse «Nuevo paciente» (sin «Registrar nuevo paciente»)
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_switcher_new_patient_btn").assertTextContains("Nuevo paciente")
            composeRule.onAllNodesWithText("Registrar nuevo paciente", ignoreCase = false).assertCountEquals(0)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // POSTAUDITORÍA 4, 5, 6 y 7:
    // - Autoguardado controlado de edición ordinaria de paciente existente
    // - Serialización y control de revisión ante ediciones rápidas consecutivas
    // - Cierre del formulario con autoguardado pendiente
    // - Cambio de paciente con autoguardado pendiente
    // -------------------------------------------------------------------------
    @Test
    fun caso20_postAuditoria_autoguardadoControladoEdicionOrdinariaConRevisionYCierreSeguro() {
        val (db, repo, vm) = createInMemoryV4Env(autosaveDebounceMs = 40L)
        try {
            val uuidA = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Mateo",
                lastNames = "Quispe",
                dni = "00123456",
                fechaNacimiento = "15/06/2025"
            )
            val uuidB = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Sofía",
                lastNames = "Rojas",
                dni = "00654321",
                fechaNacimiento = "20/05/2025"
            )
            runBlocking { vm.requestSwitchActivePatientSuspend(uuidA) }

            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // Abrir formulario en modo EDIT y realizar ediciones rápidas consecutivas sin pulsar Guardar cambios
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            waitUntilIdle()
            composeRule.onNodeWithTag("shared_sheet_first_names_input").performScrollTo().performTextReplacement("Mateo")
            composeRule.onNodeWithTag("shared_sheet_first_names_input").performScrollTo().performTextReplacement("Mateo Luis")
            composeRule.onNodeWithTag("shared_sheet_first_names_input").performScrollTo().performTextReplacement("Mateo Luis Alberto")

            // Cerrar inmediatamente con el botón X (debe drenar y confirmar el último autoguardado pendiente)
            composeRule.onNodeWithTag("shared_sheet_close_btn").performClick()
            waitUntilState(vm) {
                it.activePatientMaster?.displayFullName == "Mateo Luis Alberto Quispe" &&
                    it.patientMasterSaveIndicatorState == com.example.model.AutosaveUiIndicatorState.SAVED
            }

            // Verificar que SQLite persistió la última edición con revisión monotónica incrementada
            val reloadedA = (runBlocking { repo.getPatientMasterBySubjectUuid(uuidA) } as com.example.persistence.PatientMasterLoadResult.Found).patient
            assertEquals("Mateo Luis Alberto", reloadedA.firstNames)
            assertEquals("Mateo Luis Alberto Quispe", reloadedA.displayFullName)
            assertTrue("Revisión monotónica debe incrementarse", reloadedA.monotonicRevision >= 2L)
            composeRule.onNodeWithTag("shared_patient_master_save_status_calculadora")
                .assertTextContains("Guardado")

            // Encolar otra modificación ordinaria y cambiar inmediatamente al paciente B:
            // requestSwitchActivePatientSuspend debe drenar el guardado pendiente de A antes de activar a B
            composeRule.runOnIdle {
                vm.schedulePatientMasterAutosaveFromForm(
                    com.example.model.DemographicChangeProposal(
                        firstNames = "Mateo Definitivo",
                        lastNames = "Quispe",
                        nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                        fechaNacimiento = "15/06/2025",
                        sexo = SexoBiologico.NINO,
                        esPrematuro = false,
                        egSemanas = 39,
                        egDias = 0,
                        ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
                        ediEgRegistrada = false
                    )
                )
            }
            val switchRes = runBlocking { vm.requestSwitchActivePatientSuspend(uuidB) }
            assertTrue(switchRes is SharedPatientUiOperationResult.Success)
            assertEquals(uuidB, vm.uiState.value.activePatientMaster?.patientSubjectUuid)

            val afterSwitchA = (runBlocking { repo.getPatientMasterBySubjectUuid(uuidA) } as com.example.persistence.PatientMasterLoadResult.Found).patient
            assertEquals("Mateo Definitivo", afterSwitchA.firstNames)
            val afterSwitchB = (runBlocking { repo.getPatientMasterBySubjectUuid(uuidB) } as com.example.persistence.PatientMasterLoadResult.Found).patient
            assertEquals("Sofía", afterSwitchB.firstNames)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // POSTAUDITORÍA 8 y 9:
    // - Sincronización de cambios demográficos desde CalculadoraScreen con paciente activo
    //   (Sexo biológico, Fecha de nacimiento, Prematuridad, Edad gestacional)
    // - Confirmación explícita cuando un cambio demográfico desde Calculadora afecta una evaluación abierta
    // -------------------------------------------------------------------------
    @Test
    fun caso21_postAuditoria_sincronizacionDemograficaCalculadoraConFichaMaestraYConfirmacionClinica() {
        val (db, repo, vm) = createInMemoryV4Env(autosaveDebounceMs = 0L)
        try {
            val subjectUuid = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Santiago",
                lastNames = "Mendoza",
                dni = "00771122",
                fechaNacimiento = "15/06/2025",
                sexo = SexoBiologico.NINO,
                esPrematuro = false
            )
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // 1. Sin respuestas clínicas abiertas, cambiar en Calculadora:
            //    Sexo -> Niña, Fecha de nacimiento -> 10/05/2025, Prematuridad -> true, EG -> 34 sem
            composeRule.runOnIdle {
                vm.selectSexo(SexoBiologico.NINA)
                vm.updateFechaNacimiento("10/05/2025")
                vm.togglePrematurez(true)
                vm.updateEgSemanas(34)
            }
            waitUntilState(vm) {
                val m = it.activePatientMaster
                m != null &&
                    m.sexo == SexoBiologico.NINA &&
                    m.fechaNacimiento == "10/05/2025" &&
                    m.esPrematuro &&
                    m.egSemanas == 34 &&
                    it.patientMasterSaveIndicatorState == com.example.model.AutosaveUiIndicatorState.SAVED
            }

            // Verificar persistencia real en persisted_patients (SQLite) y propagación a EDI y Huanca
            val persisted = (runBlocking { repo.getPatientMasterBySubjectUuid(subjectUuid) } as com.example.persistence.PatientMasterLoadResult.Found).patient
            assertEquals(SexoBiologico.NINA, persisted.sexo)
            assertEquals("10/05/2025", persisted.fechaNacimiento)
            assertTrue(persisted.esPrematuro)
            assertEquals(34, persisted.egSemanas)

            // 2. Registrar una respuesta clínica en EDI y modificar Fecha de nacimiento o Sexo desde Calculadora:
            //    NO debe persistirse silenciosamente ni mostrarse como guardado; debe abrir SharedDemographicChangeConfirmationDialog
            val ediItemId = firstMandatoryEdiItemId(vm.uiState.value)
            composeRule.runOnIdle {
                vm.recordEdiCurrentItemResponse(ediItemId, EdiItemResponse.YES)
            }
            waitUntilIdle()

            composeRule.runOnIdle {
                vm.updateFechaNacimiento("10/01/2023")
            }
            waitUntilState(vm) { it.pendingSharedDemographicChangeConfirmation != null }

            // Mientras el diálogo está abierto, ni la memoria ni SQLite muestran el cambio como guardado
            composeRule.onNodeWithTag("shared_demographic_change_confirmation_dialog").assertIsDisplayed()
            assertEquals("10/05/2025", vm.uiState.value.fechaNacimiento)
            assertEquals(
                "10/05/2025",
                (runBlocking { repo.getPatientMasterBySubjectUuid(subjectUuid) } as com.example.persistence.PatientMasterLoadResult.Found).patient.fechaNacimiento
            )

            // Cancelar en el diálogo -> conserva fecha original y respuestas EDI
            composeRule.onNodeWithTag("shared_demo_confirm_cancel_btn").performClick()
            waitUntilState(vm) { it.pendingSharedDemographicChangeConfirmation == null }
            assertEquals("10/05/2025", vm.uiState.value.activePatientMaster?.fechaNacimiento)
            assertEquals(
                EdiItemResponse.YES,
                vm.uiState.value.ediEngineState.activeSession.currentGroupResponses[ediItemId]
            )

            // Proponer cambio de sexo desde Calculadora con evaluación EDI activa y CONFIRMAR en el diálogo
            composeRule.runOnIdle {
                vm.selectSexo(SexoBiologico.NINO)
            }
            waitUntilState(vm) { it.pendingSharedDemographicChangeConfirmation != null }
            composeRule.onNodeWithTag("shared_demographic_change_confirmation_dialog").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_demo_confirm_apply_btn").performClick()
            waitUntilState(vm) { it.activePatientMaster?.sexo == SexoBiologico.NINO }

            val persistedAfterConfirm = (runBlocking { repo.getPatientMasterBySubjectUuid(subjectUuid) } as com.example.persistence.PatientMasterLoadResult.Found).patient
            assertEquals(SexoBiologico.NINO, persistedAfterConfirm.sexo)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // POSTAUDITORÍA 12 y 13:
    // - Uniformidad visual de «Sin DNI», «No registrado», «EDAD CRONOLÓGICA» y «EDAD CORREGIDA» en los tres módulos
    // - Error de guardado: nunca muestra Guardado falso y conserva datos pendientes para reintentar
    // -------------------------------------------------------------------------
    @Test
    fun caso22_postAuditoria_uniformidadVisualTresModulosYEstadoErrorConReintentoSinGuardadoFalso() {
        val (db, repo, vm) = createInMemoryV4Env(autosaveDebounceMs = 0L)
        try {
            composeRule.setContent { CredEdiApp(viewModel = vm) }
            waitUntilIdle()

            // 1. Sin paciente activo: Calculadora muestra barra compacta de cálculo rápido sin tarjeta vacía
            //    («No registrado» / «Sin fecha» / «No disponible»), mientras EDI y Huanca conservan su tarjeta completa
            composeRule.onNodeWithTag("shared_patient_identification_card_calculadora").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_btn_register_patient_calculadora").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").assertIsDisplayed()
            composeRule.onAllNodesWithTag("shared_patient_name_value_calculadora").assertCountEquals(0)
            composeRule.onAllNodesWithTag("shared_patient_dni_value_calculadora").assertCountEquals(0)
            composeRule.onAllNodesWithText("No registrado").assertCountEquals(0)
            composeRule.onAllNodesWithText("Sin fecha").assertCountEquals(0)
            composeRule.onAllNodesWithText("No disponible").assertCountEquals(0)

            openTabViaViewModel(vm, AppTab.EDI)
            composeRule.onNodeWithTag("shared_patient_name_value_edi").assertTextContains("No registrado")
            composeRule.onNodeWithTag("shared_patient_dni_value_edi").assertTextContains("No registrado")
            composeRule.onAllNodesWithText("EDAD CRONOLÓGICA")[0].assertIsDisplayed()
            composeRule.onAllNodesWithText("EDAD CORREGIDA")[0].assertIsDisplayed()

            openTabViaViewModel(vm, AppTab.HUANCA_TEST)
            composeRule.onNodeWithTag("huanca_patient_name_value").assertTextContains("No registrado")
            composeRule.onNodeWithTag("huanca_patient_dni_value").assertTextContains("No registrado")
            composeRule.onAllNodesWithText("EDAD CRONOLÓGICA")[0].assertIsDisplayed()
            composeRule.onAllNodesWithText("EDAD CORREGIDA")[0].assertIsDisplayed()

            // 2. Con paciente activo SIN documento registrado: los tres módulos muestran «Sin DNI»
            val subjectUuid = createPatientViaRepoAndActivate(
                vm = vm,
                firstNames = "Gael",
                lastNames = "Castañeda",
                dni = "",
                fechaNacimiento = "15/06/2025"
            )
            openTabViaViewModel(vm, AppTab.CALCULADORA)
            composeRule.onNodeWithTag("shared_patient_dni_value_calculadora").assertTextContains("Sin DNI")

            openTabViaViewModel(vm, AppTab.EDI)
            composeRule.onNodeWithTag("shared_patient_dni_value_edi").assertTextContains("Sin DNI")

            openTabViaViewModel(vm, AppTab.HUANCA_TEST)
            composeRule.onNodeWithTag("huanca_patient_dni_value").assertTextContains("Sin DNI")

            // 3. Simular desfase de revisión en SQLite (actualización externa que incrementa monotonicRevision en BD)
            //    para provocar un error real de concurrencia/guardado al autoguardar desde ViewModel:
            //    NUNCA debe mostrar Guardado falso y debe conservar pendingPatientMasterProposal para reintentar
            openTabViaViewModel(vm, AppTab.CALCULADORA)
            runBlocking {
                repo.updatePatientMasterGeneralData(
                    com.example.persistence.UpdatePatientGeneralDataRequest(
                        patientSubjectUuid = subjectUuid,
                        firstNames = "Gael",
                        lastNames = "Castañeda",
                        nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                        fechaNacimiento = "15/06/2025",
                        sexo = SexoBiologico.NINO,
                        esPrematuro = false,
                        egSemanas = null,
                        egDias = 0,
                        ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
                        ediEgRegistrada = false,
                        expectedRevision = 1L
                    )
                )
            }
            // Ahora vm.uiState.value.activePatientMaster tiene monotonicRevision = 1L, mientras que SQLite tiene 2L
            composeRule.runOnIdle {
                vm.schedulePatientMasterAutosaveFromForm(
                    com.example.model.DemographicChangeProposal(
                        firstNames = "Gael Alonso",
                        lastNames = "Castañeda",
                        nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                        fechaNacimiento = "15/06/2025",
                        sexo = SexoBiologico.NINO,
                        esPrematuro = false,
                        egSemanas = 39,
                        egDias = 0,
                        ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
                        ediEgRegistrada = false
                    )
                )
            }
            waitUntilState(vm) {
                it.patientMasterSaveIndicatorState == com.example.model.AutosaveUiIndicatorState.ERROR
            }

            // Verifica que NO muestra Guardado falso, conserva los datos pendientes y muestra botón Reintentar
            assertEquals(
                com.example.model.AutosaveUiIndicatorState.ERROR,
                vm.uiState.value.patientMasterSaveIndicatorState
            )
            assertNotNull(vm.uiState.value.pendingPatientMasterProposal)
            assertEquals("Gael Alonso", vm.uiState.value.pendingPatientMasterProposal?.firstNames)
            composeRule.onNodeWithTag("shared_patient_master_save_status_calculadora")
                .assertTextContains("Error", substring = true)
            composeRule.onNodeWithTag("shared_patient_master_retry_btn_calculadora")
                .assertIsDisplayed()

            // Pulsar el botón Reintentar -> sincroniza la revisión actual y pasa a Guardado real tras el COMMIT
            composeRule.onNodeWithTag("shared_patient_master_retry_btn_calculadora")
                .performScrollTo()
                .performClick()
            waitUntilState(vm) {
                it.patientMasterSaveIndicatorState == com.example.model.AutosaveUiIndicatorState.SAVED &&
                    it.activePatientMaster?.displayFullName == "Gael Alonso Castañeda"
            }
            assertNull(vm.uiState.value.pendingPatientMasterProposal)
            composeRule.onNodeWithTag("shared_patient_master_save_status_calculadora")
                .assertTextContains("Guardado")
        } finally {
            db.close()
        }
    }
}

