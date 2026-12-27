package com.example

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.model.AppTab
import com.example.model.AutosaveUiIndicatorState
import com.example.model.CredEdiUiState
import com.example.model.EdiItemResponse
import com.example.model.HuancaEvaluationSessionState
import com.example.model.HuancaPersistenceStatus
import com.example.model.SexoBiologico
import com.example.ui.screens.HuancaTestScreen
import com.example.viewmodel.CredEdiViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CredHuanca01VisualIntegrationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `A_B_C_D_E_F_G_H acceso desde menu lateral muestra Huanca Test principal con estado compartido sin datos ficticios y reutiliza edad cronologica y corregida`() {
        val vm = CredEdiViewModel()
        composeRule.setContent {
            CredEdiApp(viewModel = vm)
        }

        // A. Acceso a Huanca Test desde el menú lateral derecho
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        composeRule.onNodeWithTag("tab_huanca_test").performClick()
        composeRule.waitForIdle()
        assertEquals(AppTab.HUANCA_TEST, vm.uiState.value.currentTab)

        // B. Encabezado Huanca Test y subtítulo VIGILANCIA DEL NEURODESARROLLO
        composeRule.onNodeWithTag("huanca_test_screen_title")
            .assertIsDisplayed()
            .assertTextEquals("Huanca Test")
        composeRule.onNodeWithTag("huanca_test_screen_subtitle")
            .assertIsDisplayed()
            .assertTextEquals("VIGILANCIA DEL NEURODESARROLLO")

        // D & G. Sin paciente ni fecha de nacimiento registrados: muestra «No registrado» y «No disponible»,
        // jamás valores ficticios de plantilla como «Mateo S. Paredes», «74921045», «4m 0d» o «2m 0d».
        composeRule.onNodeWithTag("huanca_patient_name_value", useUnmergedTree = true)
            .assertTextEquals("No registrado")
        composeRule.onNodeWithTag("huanca_patient_dni_value", useUnmergedTree = true)
            .assertTextEquals("No registrado")
        composeRule.onNodeWithTag("huanca_patient_crono_age_value", useUnmergedTree = true)
            .assertTextEquals("No disponible")
        composeRule.onNodeWithTag("huanca_patient_corrected_age_value", useUnmergedTree = true)
            .assertTextEquals("No disponible")
        assertEquals(
            0,
            composeRule.onAllNodesWithText("Mateo S. Paredes", substring = true).fetchSemanticsNodes().size
        )
        assertEquals(
            0,
            composeRule.onAllNodesWithText("74921045", substring = true).fetchSemanticsNodes().size
        )

        // I & J. Tarjeta de vigilancia y tarjeta de avance en estado inicial no clínico
        composeRule.onNodeWithTag("huanca_vigilancia_age_badge", useUnmergedTree = true)
            .assertTextEquals("Por determinar")
        composeRule.onNodeWithTag("huanca_progress_evaluated_count", useUnmergedTree = true)
            .assertTextEquals("0 hitos evaluados")
        composeRule.onNodeWithTag("huanca_progress_status_badge", useUnmergedTree = true)
            .assertTextEquals("SIN INICIAR")

        // C, E, F & H. Registrar paciente a término en estado compartido y verificar que Huanca Test refleja los datos reales
        vm.updatePatientFullName("Valeria Sofía Huamán")
        vm.updatePatientDni("76543210")
        vm.updateFechaNacimiento("10/10/2024")
        vm.updateFechaEvaluacion("10/02/2025") // 0a 4m 0d
        vm.confirmEdiTermWithoutWeeks()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("huanca_patient_name_value", useUnmergedTree = true)
            .assertTextEquals("Valeria Sofía Huamán")
        composeRule.onNodeWithTag("huanca_patient_dni_value", useUnmergedTree = true)
            .assertTextEquals("76543210")
        composeRule.onNodeWithTag("huanca_patient_crono_age_value", useUnmergedTree = true)
            .assertTextEquals("0a 4m 0d")
        composeRule.onNodeWithTag("huanca_patient_corrected_age_value", useUnmergedTree = true)
            .assertTextEquals("No aplica")

        // H. Activar prematuridad confirmada (32 semanas) en Calculadora y verificar reutilización de edad corregida
        vm.togglePrematurez(true)
        vm.updateEgSemanas(32)
        composeRule.waitForIdle()

        assertTrue(vm.uiState.value.aplicaEdadCorregida)
        composeRule.onNodeWithTag("huanca_patient_corrected_age_value", useUnmergedTree = true)
            .assertTextEquals(vm.uiState.value.edadCorregidaNumericaAMD)
    }

    @Test
    fun `K_L_M_N_O las cinco areas navegan a Registro de Hito sin preseleccion por defecto y botones muestran estados pendientes`() {
        val vm = CredEdiViewModel()
        vm.updatePatientFullName("Santiago Quispe")
        vm.updatePatientDni("80112233")
        vm.updateFechaNacimiento("01/11/2024")
        vm.updateFechaEvaluacion("01/03/2025")
        vm.confirmEdiTermWithoutWeeks()
        vm.selectTab(AppTab.HUANCA_TEST)

        composeRule.setContent {
            CredEdiApp(viewModel = vm)
        }

        val expectedAreas = listOf(
            listOf("motor_grueso", "Motor grueso", "Control postural y locomoción", "Sostén cefálico"),
            listOf("motor_fino", "Motor fino", "Manipulación y coordinación óculo-manual", "Manos abiertas"),
            listOf("social", "Social", "Interacción afectiva y socialización", "Sonríe-ríe"),
            listOf("cognitiva", "Cognitiva", "Procesamiento y resolución de problemas", "Se interesa"),
            listOf("habla_lenguaje", "Habla / lenguaje", "Expresión verbal y comprensión auditiva", "Guturea")
        )

        // K & L. Verificar las 5 áreas del neurodesarrollo con estado «Pendiente» y navegación a Registro de Hito
        for (areaSpec in expectedAreas) {
            val suffix = areaSpec[0]
            val title = areaSpec[1]
            val description = areaSpec[2]
            val expectedDefaultMilestoneShortName = areaSpec[3]

            composeRule.onNodeWithTag("huanca_area_card_$suffix")
                .performScrollTo()
                .assertIsDisplayed()
            composeRule.onNodeWithText(title).assertIsDisplayed()
            composeRule.onNodeWithText(description).assertIsDisplayed()
            composeRule.onNodeWithTag("huanca_area_status_$suffix", useUnmergedTree = true)
                .assertTextEquals("Pendiente")

            composeRule.onNodeWithTag("huanca_area_card_$suffix").performClick()
            composeRule.waitForIdle()

            // En Pantalla 2: Registro de Hito
            composeRule.onNodeWithTag("huanca_view_registro_hito").assertIsDisplayed()
            composeRule.onNodeWithTag("huanca_registro_title").assertTextEquals("Registro de Hito")
            composeRule.onNodeWithTag("huanca_registro_patient_name", useUnmergedTree = true)
                .assertTextEquals("Santiago Quispe")
            composeRule.onNodeWithTag("huanca_registro_selected_area_badge", useUnmergedTree = true)
                .assertTextEquals("Área: $title")

            // M. Hito oficial cargado para la pauta activa (3 meses) y NINGUNA calificación seleccionada por defecto
            composeRule.onNodeWithTag("huanca_hito_code_badge", useUnmergedTree = true)
                .assertTextEquals(expectedDefaultMilestoneShortName)
            composeRule.onNodeWithTag("huanca_hito_reference_age_text", useUnmergedTree = true)
                .assertTextEquals("3 meses")
            composeRule.onNodeWithTag("huanca_hito_validation_text", useUnmergedTree = true)
                .assertTextContains("NTS N.º 238-MINSA/DGIESP-2025", substring = true)
            composeRule.onNodeWithTag("huanca_rating_demo_caption", useUnmergedTree = true)
                .assertTextContains("Sin calificación seleccionada", substring = true)

            // Al tocar una opción («Cumple») sin seleccionar fuente primero, exige seleccionar la fuente obligatoria (HUANCA-03A)
            composeRule.onNodeWithTag("huanca_rating_cumple").performScrollTo().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("huanca_rating_demo_caption", useUnmergedTree = true)
                .assertTextContains("Seleccione obligatoriamente la fuente de información", substring = true)

            // Campo de observaciones clínicas y botón «Registrar Calificación del Hito»
            composeRule.onNodeWithTag("huanca_registro_observaciones_input")
                .performScrollTo()
                .performTextInput("Observación de prueba visual")
            composeRule.onNodeWithTag("huanca_btn_registrar_calificacion")
                .performScrollTo()
                .performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("huanca_registro_provisional_notice").assertIsDisplayed()

            // N. Regreso a Huanca Test Principal mediante botón «Volver a Áreas del Neurodesarrollo»
            composeRule.onNodeWithTag("huanca_btn_volver_areas")
                .performScrollTo()
                .performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("huanca_view_principal").assertIsDisplayed()
        }
    }

    @Test
    fun `P_Q_R_S navegacion a Resultados de Vigilancia retorno con boton Atras de Android y preservacion total de motores clinicos`() {
        val vm = CredEdiViewModel()
        vm.selectSexo(SexoBiologico.NINO)
        vm.updatePatientFullName("Gabriel Mendoza")
        vm.updatePatientDni("71223344")
        vm.updateFechaNacimiento("20/10/2024")
        vm.updateFechaEvaluacion("20/02/2025")
        vm.confirmEdiTermWithoutWeeks()
        vm.updatePesoInput("6.80")
        vm.updateLongitudInput("63.5")
        vm.updatePerimetroCefalicoInput("41.2")
        vm.recordEdiCurrentItemResponse("G4_MG_4_1", EdiItemResponse.YES)
        vm.selectTab(AppTab.HUANCA_TEST)

        val savedHistoryBefore = vm.uiState.value.savedEvaluationHistory.size

        composeRule.setContent {
            CredEdiApp(viewModel = vm)
        }

        // Botones «Guardar evaluación» y «Ver historial» en Huanca Test Principal no crean registros falsos en Room
        composeRule.onNodeWithTag("huanca_btn_save_evaluation").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_provisional_action_notice").assertIsDisplayed()
        assertEquals(savedHistoryBefore, vm.uiState.value.savedEvaluationHistory.size)

        // O & P. Navegación a Resultados de Vigilancia y verificación de estados «Resultado pendiente de evaluación» y contadores dinámicos iniciales
        composeRule.onNodeWithTag("huanca_btn_open_resultados").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("huanca_view_resultados_vigilancia").assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_resultados_title").assertTextEquals("Resultados de Vigilancia")
        composeRule.onNodeWithTag("huanca_resultados_subtitle").assertTextEquals("HUANCA TEST · DICTAMEN")
        composeRule.onNodeWithTag("huanca_resultados_patient_name", useUnmergedTree = true)
            .assertTextEquals("Gabriel Mendoza")
        composeRule.onNodeWithTag("huanca_resultados_patient_dni", useUnmergedTree = true)
            .assertTextEquals("71223344")
        composeRule.onNodeWithTag("huanca_resultados_dictamen_title", useUnmergedTree = true)
            .assertTextEquals("Resultado pendiente de evaluación")
        composeRule.onNodeWithTag("huanca_balance_evaluados", useUnmergedTree = true)
            .assertTextEquals("0 de 10 hitos")
        composeRule.onNodeWithTag("huanca_balance_alcanzados", useUnmergedTree = true)
            .assertTextEquals("0 logrados")
        composeRule.onNodeWithTag("huanca_balance_no_alcanzados", useUnmergedTree = true)
            .assertTextEquals("0 no logrados")
        composeRule.onNodeWithTag("huanca_balance_pendientes", useUnmergedTree = true)
            .assertTextEquals("10 pendientes")
        composeRule.onNodeWithTag("huanca_resultados_observaciones_empty", useUnmergedTree = true)
            .assertTextEquals("Sin observaciones clínicas adicionales registradas en este control.")

        // Tras cancelar HUANCA-03D, el botón provisional «Imprimir Resumen» no debe existir
        // y debe mostrarse la nota informativa normativa sobre Historia Clínica y Libreta CRED (pág. 105).
        composeRule.onNodeWithTag("huanca_btn_imprimir_resumen").assertDoesNotExist()
        composeRule.onNodeWithTag("huanca_resultados_normative_registry_note")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_btn_finalizar_modulo")
            .performScrollTo()
            .assertIsDisplayed()

        // R. Manejo del botón Atrás de Android desde Resultados de Vigilancia -> regresa a Huanca Test Principal
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_view_principal").assertIsDisplayed()

        // R. Manejo del botón Atrás de Android desde Registro de Hito -> regresa a Huanca Test Principal
        composeRule.onNodeWithTag("huanca_area_card_motor_grueso").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_view_registro_hito").assertIsDisplayed()
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_view_principal").assertIsDisplayed()

        // Q & S. Preservación íntegra de Calculadora, Curvas OMS, Diagnóstico Nutricional, Prueba EDI y Room
        val st = vm.uiState.value
        assertEquals("Gabriel Mendoza", st.patientIdentification.patientIdentifierOrAlias)
        assertEquals("71223344", st.patientIdentification.clinicalRecordCode)
        assertEquals(6.80, st.pesoKg, 0.001)
        assertEquals(63.5, st.longitudCm, 0.01)
        assertEquals(41.2, st.perimetroCefalicoCm, 0.01)
        assertTrue(st.evalPE.zScore.isFinite())
        assertTrue(st.globalDiagnosis.isAvailable)
        assertEquals(
            EdiItemResponse.YES,
            st.ediEngineState.activeSession.currentGroupResponses["G4_MG_4_1"]
        )
        assertEquals(savedHistoryBefore, st.savedEvaluationHistory.size)
    }

    @Test
    fun `huancaStatusBanner muestra estados reales sin textos obsoletos ni identificador tecnico expuesto`() {
        var sessionState by mutableStateOf(
            HuancaEvaluationSessionState(
                isRoomPersistenceEnabled = true,
                persistenceStatus = HuancaPersistenceStatus.DRAFT,
                persistenceIndicatorState = AutosaveUiIndicatorState.IDLE,
                lastSavedAtEpochMillis = null,
                lastPersistedRevision = 0L
            )
        )

        composeRule.setContent {
            HuancaTestScreen(
                state = CredEdiUiState(huancaSessionState = sessionState),
                onSaveEvaluationManually = {},
                onOpenMenu = {}
            )
        }

        // 1. Pantalla Principal: encabezado e Identificación del Paciente visibles directamente,
        // sin bloque «Estado de la evaluación» / «Borrador en curso», sin textos obsoletos ni UUID expuesto
        composeRule.onNodeWithTag("huanca_test_screen_title").assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_patient_identification_card").assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_evaluation_status_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("huanca_evaluation_status_badge").assertDoesNotExist()
        composeRule.onNodeWithTag("huanca_temporary_memory_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("huanca_session_uuid_badge").assertDoesNotExist()
        assertEquals(0, composeRule.onAllNodesWithText("Estado de la evaluación", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Borrador en curso", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("PERSISTENCIA CIFRADA ROOM", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("HUANCA-03", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Registro temporal en memoria", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("ID: HUANCA_", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)

        // Navegar a Resultados de Vigilancia (sin modificar) para verificar los 4 estados reales
        composeRule.onNodeWithTag("huanca_btn_open_resultados").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_view_resultados_vigilancia").assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_evaluation_status_badge", useUnmergedTree = true)
            .assertTextEquals("Borrador en curso")

        // 2. Cambios pendientes -> «Guardado pendiente»
        composeRule.runOnUiThread {
            sessionState = sessionState.copy(
                persistenceIndicatorState = AutosaveUiIndicatorState.PENDING_CHANGES
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_evaluation_status_badge", useUnmergedTree = true)
            .assertTextEquals("Guardado pendiente")

        // 3. Indicador SAVED sin confirmación real (lastSavedAtEpochMillis == null / revision == 0) NO debe afirmar «Guardado confirmado»
        composeRule.runOnUiThread {
            sessionState = sessionState.copy(
                persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                lastSavedAtEpochMillis = null,
                lastPersistedRevision = 0L
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_evaluation_status_badge", useUnmergedTree = true)
            .assertTextEquals("Borrador en curso")

        // 4. Confirmación real de persistencia en Room -> «Guardado confirmado»
        composeRule.runOnUiThread {
            sessionState = sessionState.copy(
                persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                lastSavedAtEpochMillis = 1_700_000_000_000L,
                lastPersistedRevision = 1L
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_evaluation_status_badge", useUnmergedTree = true)
            .assertTextEquals("Guardado confirmado")

        // 5. Evaluación finalizada -> «Evaluación finalizada»
        composeRule.runOnUiThread {
            sessionState = sessionState.copy(
                persistenceStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
                isReadOnlyConsultationMode = true
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_evaluation_status_badge", useUnmergedTree = true)
            .assertTextEquals("Evaluación finalizada")
        assertEquals(0, composeRule.onAllNodesWithText("HUANCA-03", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
    }
}
