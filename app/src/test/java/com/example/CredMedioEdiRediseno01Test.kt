package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.model.AppTab
import com.example.model.EdiAxis
import com.example.model.EdiInternalView
import com.example.viewmodel.CredEdiViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * CRED — MEDIO-EDI-REDISEÑO-01:
 * Pruebas obligatorias de validación visual, funcional y de navegación de la nueva pantalla
 * principal EDI basada en el diseño final aprobado (estilo unificado con Huanca Test).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CredMedioEdiRediseno01Test {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `01 nueva estructura visual de pantalla principal EDI y lectura dinamica de identificacion y edades`() {
        val vm = CredEdiViewModel()
        vm.updatePatientFullName("Mateo S. Paredes")
        vm.updatePatientDni("74921045")
        vm.updateFechaNacimiento("19/07/2026")
        vm.updateFechaEvaluacion("19/11/2026")
        vm.selectTab(AppTab.EDI)

        composeRule.setContent {
            CredEdiApp(viewModel = vm)
        }

        // 1. Encabezado nuevo: ícono izquierda, título "Evaluación del Desarrollo", subtítulo "PRUEBA EDI", menú ☰ derecha
        composeRule.onNodeWithTag("edi_header_icon_badge").assertIsDisplayed()
        composeRule.onNodeWithTag("edi_header_title").assertIsDisplayed()
        composeRule.onNodeWithText("Evaluación del Desarrollo").assertIsDisplayed()
        composeRule.onNodeWithTag("edi_header_subtitle").assertIsDisplayed()
        composeRule.onNodeWithText("PRUEBA EDI").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_open_nav_drawer").assertIsDisplayed()

        // 2. Tarjeta IDENTIFICACIÓN DEL PACIENTE con sus 4 bloques dinámicos
        composeRule.onNodeWithTag("patient_identification_section").assertIsDisplayed()
        composeRule.onNodeWithText("IDENTIFICACIÓN DEL PACIENTE").assertIsDisplayed()
        composeRule.onNodeWithTag("patient_full_name_container").assertIsDisplayed()
        composeRule.onNodeWithTag("patient_dni_container").assertIsDisplayed()
        composeRule.onNodeWithTag("edi_summary_crono_age_card").assertIsDisplayed()
        composeRule.onNodeWithTag("edi_summary_corrected_age_card").assertIsDisplayed()
        composeRule.onNodeWithTag("edi_summary_crono_age_value").assertTextContains("4m 0d", substring = true)

        // 3. Tarjeta oscura GRUPO ETARIO ACTIVO
        composeRule.onNodeWithTag("edi_active_group_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("GRUPO ETARIO ACTIVO").assertIsDisplayed()
        composeRule.onNodeWithTag("edi_active_group_title").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Grupo determinado según la edad de evaluación corregida y las reglas vigentes del módulo EDI."
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("edi_age_availability_status").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edi_btn_change_group").performScrollTo().assertIsDisplayed()

        // 4. Tarjeta AVANCE DE LA EVALUACIÓN
        composeRule.onNodeWithTag("edi_progress_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Avance de la evaluación").assertIsDisplayed()
        composeRule.onNodeWithTag("edi_progress_count_text").assertIsDisplayed()
        composeRule.onNodeWithTag("edi_progress_status_badge").assertIsDisplayed()

        // 5. Sección LOS 5 EJES DE EVALUACIÓN EDI y referencia a MG · MF · LE · SO · CO
        composeRule.onNodeWithTag("edi_axes_section_header").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("LOS 5 EJES DE EVALUACIÓN EDI").assertIsDisplayed()
        composeRule.onNodeWithTag("edi_axis_summary_FRB").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edi_axis_summary_ALE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edi_axis_summary_AREAS").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("MG · MF · LE · SO · CO", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("edi_axis_summary_EN").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edi_axis_summary_ALA").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `02 eliminacion del boton continuar evaluacion de items y navegacion directa al tocar cada uno de los 5 ejes`() {
        val vm = CredEdiViewModel()
        vm.selectTab(AppTab.EDI)

        composeRule.setContent {
            CredEdiApp(viewModel = vm)
        }

        // Validación 2: NO debe existir el botón "Continuar evaluación de ítems"
        composeRule.onNodeWithTag("edi_btn_continue_evaluation").assertDoesNotExist()
        composeRule.onNodeWithText("Continuar evaluación de ítems", ignoreCase = true).assertDoesNotExist()
        composeRule.onNodeWithText("Continuar Evaluación de Ítems", ignoreCase = true).assertDoesNotExist()

        // Validación 3: Al tocar cada uno de los 5 ejes se abre su flujo de evaluación directamente
        val axesToVerify = listOf(
            EdiAxis.FRB to "edi_axis_summary_FRB",
            EdiAxis.ALE to "edi_axis_summary_ALE",
            EdiAxis.AREAS to "edi_axis_summary_AREAS",
            EdiAxis.EN to "edi_axis_summary_EN",
            EdiAxis.ALA to "edi_axis_summary_ALA"
        )

        axesToVerify.forEach { (expectedAxis, tag) ->
            assertEquals(EdiInternalView.SUMMARY_5_AXES, vm.uiState.value.ediInternalView)
            composeRule.onNodeWithTag(tag).performScrollTo().performClick()
            composeRule.waitForIdle()

            assertEquals(EdiInternalView.QUESTIONNAIRE_AND_FALLBACK, vm.uiState.value.ediInternalView)
            assertEquals(expectedAxis, vm.uiState.value.ediSelectedAxis)
            composeRule.onNodeWithTag("edi_view_questionnaire").assertIsDisplayed()

            // Volver a la pantalla principal EDI para probar el siguiente eje
            composeRule.onNodeWithTag("edi_q_back").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("edi_view_summary").assertIsDisplayed()
        }
    }

    @Test
    fun `03 botones inferiores 15 Grupos EDI Ver Resultados EDI Guardar evaluacion Ver historial y Nueva evaluacion funcionan`() {
        val vm = CredEdiViewModel()
        vm.selectTab(AppTab.EDI)

        composeRule.setContent {
            CredEdiApp(viewModel = vm)
        }

        // Validación Ajuste Visual Menor 1: La etiqueta "Sin cambios pendientes" ya no aparece en la interfaz
        composeRule.onNodeWithText("Sin cambios pendientes").assertDoesNotExist()
        composeRule.onNodeWithTag("edi_summary_persistence_indicator_badge").assertDoesNotExist()

        // Validación Ajuste Visual Menor 2: Los 5 íconos de los botones inferiores están presentes y visibles
        composeRule.onNodeWithTag("edi_btn_open_bank").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edi_btn_open_bank_icon", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("edi_btn_view_results").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edi_btn_view_results_icon", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("edi_summary_save_evaluation_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edi_summary_save_evaluation_icon", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("edi_summary_toggle_history_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edi_summary_toggle_history_icon", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("edi_summary_new_evaluation_btn").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edi_summary_new_evaluation_icon", useUnmergedTree = true).assertIsDisplayed()

        // Validación 4: "15 Grupos EDI" sigue funcionando
        composeRule.onNodeWithTag("edi_btn_open_bank").performScrollTo().performClick()
        assertEquals(EdiInternalView.GROUP_BANK_15, vm.uiState.value.ediInternalView)
        composeRule.onNodeWithTag("edi_view_group_bank").assertIsDisplayed()
        composeRule.onNodeWithTag("edi_bank_back").performClick()
        composeRule.onNodeWithTag("edi_view_summary").assertIsDisplayed()

        // Validación 5: "Ver Resultados EDI" sigue funcionando
        composeRule.onNodeWithTag("edi_btn_view_results").performScrollTo().performClick()
        assertEquals(EdiInternalView.RESULTS_TRACEABILITY, vm.uiState.value.ediInternalView)
        composeRule.onNodeWithTag("edi_view_results").assertIsDisplayed()
        composeRule.onNodeWithTag("edi_res_back").performClick()
        composeRule.onNodeWithTag("edi_view_summary").assertIsDisplayed()

        // Validación 6: "Guardar evaluación" sigue funcionando
        composeRule.onNodeWithTag("edi_summary_save_evaluation_btn").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Validación 7: "Ver historial" sigue funcionando
        composeRule.onNodeWithTag("edi_summary_toggle_history_btn").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("edi_summary_saved_history_list").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("edi_summary_toggle_history_btn").performScrollTo().performClick()
        composeRule.waitForIdle()

        // Validación 8: "Nueva evaluación" sigue funcionando (abre diálogo de identificación del nuevo paciente)
        composeRule.onNodeWithTag("edi_summary_new_evaluation_btn").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("new_evaluation_patient_id_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("new_eval_full_name_input").performTextInput("Lucía Rojas")
        composeRule.onNodeWithTag("new_eval_dni_input").performTextInput("01234567")
        composeRule.onNodeWithTag("new_eval_confirm_btn").performClick()
        composeRule.waitForIdle()

        assertEquals("Lucía Rojas", vm.uiState.value.patientIdentification.patientIdentifierOrAlias)
        assertEquals("01234567", vm.uiState.value.patientIdentification.clinicalRecordCode)
    }
}
