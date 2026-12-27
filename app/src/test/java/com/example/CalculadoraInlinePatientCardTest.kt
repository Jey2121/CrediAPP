package com.example

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.model.ClinicalAgeCalculator
import com.example.model.EdiBirthMaturityCondition
import com.example.model.SexoBiologico
import com.example.model.SharedPatientUiOperationResult
import com.example.persistence.CreatePatientMasterRequest
import com.example.persistence.CredEdiCipherProvider
import com.example.persistence.CredEdiCryptoManager
import com.example.persistence.CredEdiDatabase
import com.example.persistence.CredEdiPersistenceRepository
import com.example.persistence.JvmAesGcmCipherProvider
import com.example.persistence.PatientMasterLoadResult
import com.example.persistence.PatientNameStructureMode
import com.example.persistence.SaveEvaluationResult
import com.example.ui.components.CalculadoraInlinePatientIdentificationCard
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h915dp-xhdpi")
class CalculadoraInlinePatientCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun createInMemoryV4Env(): Triple<CredEdiDatabase, CredEdiPersistenceRepository, CredEdiViewModel> {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        val cipher: CredEdiCipherProvider = JvmAesGcmCipherProvider(
            aesSecretKey = CredEdiCryptoManager.generateRandom256BitAesKey(),
            hmacSecretKey = CredEdiCryptoManager.generateRandom256BitHmacKey()
        )
        val counter = AtomicLong(1_772_000_000_000L)
        val repo = CredEdiPersistenceRepository.fromDatabase(
            database = db,
            cipherProvider = cipher,
            clockEpochMillis = { counter.addAndGet(100L) }
        )
        val vm = CredEdiViewModel(
            persistenceRepository = repo,
            autoRestoreOnInit = false,
            ioDispatcher = Dispatchers.Unconfined,
            autosaveDebounceMs = 5_000L
        )
        return Triple(db, repo, vm)
    }

    @Test
    fun `01 estado bloqueado por defecto cabecera limpia sin badges y edicion inline con slider 24 a 36`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val createRes = vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Mateo",
                    lastNames = "Quispe",
                    nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                    dni = "70112233",
                    fechaNacimiento = "15/06/2025",
                    sexo = SexoBiologico.NINO,
                    esPrematuro = false,
                    egSemanas = null,
                    egDias = 0,
                    ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
                    ediEgRegistrada = false,
                    activateImmediately = true
                )
            )
            assertTrue(createRes is SharedPatientUiOperationResult.Success)
            val uuid = (createRes as SharedPatientUiOperationResult.Success).patient.patientSubjectUuid

            vm.updateFechaEvaluacion("15/12/2025") // 0a 6m 0d

            composeRule.setContent {
                CredEdiApp(viewModel = vm)
            }
            composeRule.waitForIdle()

            // Cabecera limpia: sin badges "Paciente activo" ni "Modo Edición"
            composeRule.onNodeWithTag("shared_patient_header_calculadora")
                .assertTextContains("IDENTIFICACIÓN DEL PACIENTE")
            composeRule.onAllNodesWithText("Paciente activo", substring = true).assertCountEquals(0)
            composeRule.onAllNodesWithText("Modo Edición", substring = true).assertCountEquals(0)

            // Estado por defecto: bloqueado (solo lectura), botones Editar / Cambiar paciente / Nuevo paciente
            composeRule.onNodeWithTag("shared_patient_name_value_calculadora")
                .assertTextContains("Mateo Quispe", substring = true)
            composeRule.onNodeWithTag("shared_patient_dni_value_calculadora")
                .assertTextContains("70112233", substring = true)
            composeRule.onAllNodesWithTag("shared_inline_prematuro_switch").assertCountEquals(0)
            composeRule.onAllNodesWithTag("calc_inline_eg_slider").assertCountEquals(0)
            composeRule.onNodeWithTag("shared_inline_eg_readonly_text")
                .assertTextContains("Edad Gestacional: A término (≥ 37 sem)")
            composeRule.onAllNodesWithTag("shared_inline_eg_preterm_badge").assertCountEquals(0)
            composeRule.onAllNodesWithText("EG días (0-6)", substring = true).assertCountEquals(0)
            composeRule.onAllNodesWithText("EG semanas", substring = true).assertCountEquals(0)

            composeRule.onNodeWithTag("shared_patient_crono_age_value_calculadora")
                .assertTextContains("0a 6m 0d", substring = true)
            composeRule.onNodeWithTag("shared_patient_corrected_age_value_calculadora")
                .assertTextContains("No aplica", substring = true)

            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").assertTextContains("Editar")
            composeRule.onNodeWithTag("shared_btn_switch_patient_calculadora").assertTextContains("Cambiar paciente")
            composeRule.onNodeWithTag("shared_btn_new_patient_calculadora").assertTextContains("Nuevo paciente")

            // Activar edición en sitio
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").assertTextContains("Guardar cambios")
            composeRule.onNodeWithTag("shared_inline_first_names_input").assertIsEnabled()
            composeRule.onNodeWithTag("shared_inline_dni_input").assertIsEnabled()
            composeRule.onNodeWithTag("shared_inline_prematuro_switch").assertIsEnabled()

            // Editar nombre y activar prematuridad -> Slider por defecto en 32 sem
            composeRule.onNodeWithTag("shared_inline_first_names_input")
                .performScrollTo()
                .performTextReplacement("Lucas")
            composeRule.onNodeWithTag("shared_inline_prematuro_switch")
                .performScrollTo()
                .performClick()
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("calc_inline_eg_slider_label")
                .assertTextContains("Edad gestacional al nacer: 32 semanas (Prematuro)")
            composeRule.onNodeWithTag("calc_inline_eg_slider_bubble")
                .assertTextContains("32 sem")
            composeRule.onNodeWithTag("shared_patient_corrected_age_value_calculadora")
                .assertTextContains("0a 4m", substring = true)

            // Deslizar barra a 34 semanas -> actualiza etiqueta, burbuja y edad corregida en vivo
            composeRule.onNodeWithTag("calc_inline_eg_slider")
                .performScrollTo()
                .performSemanticsAction(SemanticsActions.SetProgress) { action ->
                    action(34f)
                }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("calc_inline_eg_slider_label")
                .assertTextContains("Edad gestacional al nacer: 34 semanas (Prematuro)")
            composeRule.onNodeWithTag("calc_inline_eg_slider_bubble")
                .assertTextContains("34 sem")
            composeRule.onNodeWithTag("shared_patient_corrected_age_value_calculadora")
                .assertTextContains("0a 4m 1", substring = true)

            // Guardar cambios -> persiste en Room v4 y vuelve a modo bloqueado [Editar]
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                vm.uiState.value.activePatientMaster?.firstNames == "Lucas" &&
                    vm.uiState.value.activePatientMaster?.esPrematuro == true &&
                    vm.uiState.value.activePatientMaster?.egSemanas == 34
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").assertTextContains("Editar")
            composeRule.onAllNodesWithTag("shared_inline_prematuro_switch").assertCountEquals(0)
            composeRule.onAllNodesWithTag("calc_inline_eg_slider").assertCountEquals(0)
            composeRule.onNodeWithTag("shared_inline_eg_readonly_text")
                .assertTextContains("Edad Gestacional: 34 semanas (Prematuro)")
            composeRule.onNodeWithTag("shared_inline_eg_preterm_badge").assertIsDisplayed()
            composeRule.onNodeWithTag("shared_patient_name_value_calculadora")
                .assertTextContains("Lucas Quispe", substring = true)

            // Volver a presionar Editar: despliega nuevamente el interruptor y el Slider en 34 sem (Room v4)
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("shared_inline_prematuro_switch").assertIsEnabled()
            composeRule.onNodeWithTag("calc_inline_eg_slider_label")
                .assertTextContains("Edad gestacional al nacer: 34 semanas (Prematuro)")
            composeRule.onNodeWithTag("calc_inline_eg_slider_bubble")
                .assertTextContains("34 sem")

            val loaded = repo.getPatientMasterBySubjectUuid(uuid)
            assertTrue(loaded is PatientMasterLoadResult.Found)
            val savedMaster = (loaded as PatientMasterLoadResult.Found).patient
            assertEquals("Lucas", savedMaster.firstNames)
            assertTrue(savedMaster.esPrematuro)
            assertEquals(34, savedMaster.egSemanas)
            assertEquals(0, savedMaster.egDias)
        } finally {
            db.close()
        }
    }

    @Test
    fun `02 nuevo paciente inline sin modal limpia identificacion y mediciones y protege al paciente previo`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val patientA = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Sofía",
                    lastNames = "Mendoza",
                    dni = "71223344",
                    fechaNacimiento = "10/04/2020",
                    sexo = SexoBiologico.NINA,
                    esPrematuro = true,
                    egSemanas = 33,
                    egDias = 0,
                    ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_PRETERM,
                    ediEgRegistrada = true,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            // Guardar mediciones de A
            vm.updateFechaEvaluacion("15/06/2026")
            vm.updatePesoInput("21.4")
            vm.updateLongitudInput("117.5")
            vm.updatePerimetroAbdominalInput("56.0")
            assertTrue(vm.saveCurrentEvaluationManuallySuspend() is SaveEvaluationResult.Success)

            composeRule.setContent {
                CredEdiApp(viewModel = vm)
            }
            composeRule.waitForIdle()

            // Paciente >= 2 años: EDAD CORREGIDA muestra "No aplica" aunque tenga antecedente prematuro
            composeRule.onNodeWithTag("shared_patient_corrected_age_value_calculadora")
                .assertTextContains("No aplica")

            // Pulsar "Nuevo paciente": SIN modal, limpia campos y mediciones, desbloquea inline
            composeRule.onNodeWithTag("shared_btn_new_patient_calculadora").performScrollTo().performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                vm.uiState.value.activePatientMaster == null &&
                    vm.uiState.value.pesoInput.isEmpty() &&
                    vm.uiState.value.longitudInput.isEmpty()
            }
            composeRule.waitForIdle()

            composeRule.onAllNodesWithTag("shared_patient_identification_sheet").assertCountEquals(0)
            composeRule.onNodeWithTag("shared_btn_edit_patient_calculadora").assertTextContains("Guardar cambios")
            composeRule.onNodeWithTag("shared_inline_first_names_input").assertIsEnabled()
            assertEquals("", vm.uiState.value.pesoInput)
            assertEquals("", vm.uiState.value.longitudInput)
            assertEquals("", vm.uiState.value.perimetroAbdominalInput)
            assertEquals(ClinicalAgeCalculator.todayFormatted(), vm.uiState.value.fechaEvaluacion)

            // Confirmar que las mediciones de Paciente A siguen intactas en Room v4
            val evalsA = repo.listSavedEvaluationSummariesForPatient(patientA.patientSubjectUuid)
            assertEquals(1, evalsA.size)
            assertTrue(evalsA.first().anthropometrySummaryLabel.contains("21.4"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `03 date picker callback actualiza fecha de nacimiento y edades en vivo en modo inline`() {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            vm.updateFechaEvaluacion("15/06/2026")
            var datePickerInvoked = false
            composeRule.setContent {
                CalculadoraInlinePatientIdentificationCard(
                    state = vm.uiState.value,
                    inlineNewPatientTrigger = 1,
                    onOpenSwitchPatient = {},
                    onOpenBirthDatePicker = { _, onSelected ->
                        datePickerInvoked = true
                        onSelected("07/06/2021") // 5a 0m 8d al 15/06/2026
                    },
                    onCreatePatient = { SharedPatientUiOperationResult.RepositoryNotConfigured("N/A") },
                    onUpdatePatientGeneralData = { SharedPatientUiOperationResult.RepositoryNotConfigured("N/A") },
                    onRegisterPosteriorDni = { SharedPatientUiOperationResult.RepositoryNotConfigured("N/A") },
                    onCorrectDniAudited = { _, _ -> SharedPatientUiOperationResult.RepositoryNotConfigured("N/A") },
                    onBeginInlineNewPatient = { SharedPatientUiOperationResult.ClearedToNoActivePatient("OK") },
                    onRequestSwitchToConflictingPatient = { SharedPatientUiOperationResult.RepositoryNotConfigured("N/A") },
                    onDismissSharedPatientError = {}
                )
            }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag("shared_inline_birth_date_field").performClick()
            composeRule.waitForIdle()
            assertTrue(datePickerInvoked)
            composeRule.onNodeWithTag("shared_inline_birth_date_value", useUnmergedTree = true)
                .assertTextContains("07/06/2021")
            composeRule.onNodeWithTag("shared_patient_crono_age_value_calculadora")
                .assertTextContains("5a 0m 8d")
            composeRule.onNodeWithTag("shared_patient_corrected_age_value_calculadora")
                .assertTextContains("No aplica")

            // Ningún campo manual de días existe
            composeRule.onAllNodesWithText("EG días", substring = true).assertCountEquals(0)
            assertFalse(false)
            assertNull(vm.uiState.value.activePatientMaster)
        } finally {
            db.close()
        }
    }
}
