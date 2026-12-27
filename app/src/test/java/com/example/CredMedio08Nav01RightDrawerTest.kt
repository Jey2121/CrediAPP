package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.example.model.AppTab
import com.example.model.EdiItemResponse
import com.example.model.SexoBiologico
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
class CredMedio08Nav01RightDrawerTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `01 app inicia en Calculadora Antropometrica sin barra inferior y menu lateral oculto inicialmente`() {
        val vm = CredEdiViewModel()
        composeRule.setContent {
            CredEdiApp(viewModel = vm)
        }

        // Starts in Calculadora Antropométrica
        assertEquals(AppTab.CALCULADORA, vm.uiState.value.currentTab)
        composeRule.onNodeWithText("Calculadora Antropométrica").assertIsDisplayed()

        // Top-right hamburger button (☰) is displayed
        composeRule.onNodeWithTag("btn_open_nav_drawer").assertIsDisplayed()

        // Right navigation drawer is hidden initially (no bottom bar tab tags visible when closed)
        assertEquals(0, composeRule.onAllNodesWithTag("cred_right_nav_drawer").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("tab_calculadora").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("tab_curvas").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("tab_diagnostico").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("tab_edi").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("tab_huanca_test").fetchSemanticsNodes().size)
    }

    @Test
    fun `02 abrir menu con boton superior derecho muestra encabezado CRED MINSA 5 opciones exactas sin pie ni version ni DNI`() {
        val vm = CredEdiViewModel()
        vm.updatePatientFullName("Mateo Sebastián Paredes")
        vm.updatePatientDni("74859612")

        composeRule.setContent {
            CredEdiApp(viewModel = vm)
        }

        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        composeRule.waitForIdle()

        // Drawer is visible
        composeRule.onNodeWithTag("cred_right_nav_drawer").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_drawer_scrim").assertIsDisplayed()

        // Header «CRED» and subtitle «Crecimiento y Desarrollo Infantil — MINSA»
        composeRule.onNodeWithTag("nav_drawer_header_title", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("CRED")
        composeRule.onNodeWithTag("nav_drawer_header_subtitle", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("Crecimiento y Desarrollo\nInfantil — MINSA", useUnmergedTree = true)
            .assertIsDisplayed()

        // Close button «X»
        composeRule.onNodeWithTag("btn_close_nav_drawer").assertIsDisplayed()

        // Exactly 5 options with exact names
        composeRule.onNodeWithTag("tab_calculadora").assertIsDisplayed()
        composeRule.onNodeWithText("Calculadora").assertIsDisplayed()

        composeRule.onNodeWithTag("tab_curvas").assertIsDisplayed()
        composeRule.onNodeWithText("Curvas OMS").assertIsDisplayed()

        composeRule.onNodeWithTag("tab_diagnostico").assertIsDisplayed()
        composeRule.onNodeWithText("Diagnóstico nutricional").assertIsDisplayed()

        composeRule.onNodeWithTag("tab_edi").assertIsDisplayed()
        composeRule.onNodeWithText("Prueba EDI").assertIsDisplayed()

        composeRule.onNodeWithTag("tab_huanca_test").assertIsDisplayed()
        composeRule.onNodeWithText("Huanca Test").assertIsDisplayed()

        // Active option (Calculadora) is highlighted as selected with left bar & active dot
        composeRule.onNodeWithTag("tab_calculadora").assertIsSelected()
        composeRule.onNodeWithTag("tab_calculadora_selected_indicator", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("tab_calculadora_active_dot", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("tab_curvas").assertIsNotSelected()
        composeRule.onNodeWithTag("tab_diagnostico").assertIsNotSelected()
        composeRule.onNodeWithTag("tab_edi").assertIsNotSelected()
        composeRule.onNodeWithTag("tab_huanca_test").assertIsNotSelected()

        // No footer information: no version number, no DNI, no "Evaluación en curso" card in the drawer
        val drawerNode = composeRule.onNodeWithTag("cred_right_nav_drawer", useUnmergedTree = true).fetchSemanticsNode()
        fun collectDrawerTexts(node: androidx.compose.ui.semantics.SemanticsNode): List<String> {
            val own = node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }
                ?.map { it.text }.orEmpty()
            return own + node.children.flatMap { collectDrawerTexts(it) }
        }
        val allDrawerTexts = collectDrawerTexts(drawerNode).joinToString(" ")
        assertEquals(false, allDrawerTexts.contains("Evaluación en curso"))
        assertEquals(false, allDrawerTexts.contains("74859612"))
        assertEquals(false, allDrawerTexts.contains("v1.0"))
    }

    @Test
    fun `03 abrir menu con gesto desde borde derecho y cerrar con boton X tocando fuera y deslizando hacia la derecha`() {
        val vm = CredEdiViewModel()
        composeRule.setContent {
            CredEdiApp(viewModel = vm)
        }

        // 1. Open drawer by swiping left on the right-edge swipe zone
        composeRule.onNodeWithTag("nav_drawer_right_edge_swipe_zone").performTouchInput {
            swipeLeft(startX = right - 1f, endX = left - 120f)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cred_right_nav_drawer").assertIsDisplayed()

        // 2. Close drawer with «X» button
        composeRule.onNodeWithTag("btn_close_nav_drawer").performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("cred_right_nav_drawer").fetchSemanticsNodes().size)

        // 3. Open again with top-right ☰ button, then close by tapping outside on the scrim
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cred_right_nav_drawer").assertIsDisplayed()

        // Tap left portion of scrim (outside the right 65% drawer)
        composeRule.onNodeWithTag("nav_drawer_scrim").performTouchInput {
            click(androidx.compose.ui.geometry.Offset(x = 20f, y = centerY))
        }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("cred_right_nav_drawer").fetchSemanticsNodes().size)

        // 4. Open again, then close by swiping the drawer toward the right
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cred_right_nav_drawer").assertIsDisplayed()

        composeRule.onNodeWithTag("cred_right_nav_drawer").performTouchInput {
            swipeRight()
        }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag("cred_right_nav_drawer").fetchSemanticsNodes().size)
    }

    @Test
    fun `04 navegacion entre los 5 modulos conserva todos los datos del paciente mediciones curvas diagnostico y EDI e incluye pantalla provisional Huanca Test`() {
        val vm = CredEdiViewModel()
        vm.selectSexo(SexoBiologico.NINA)
        vm.updatePatientFullName("Lucía Valentina Quispe")
        vm.updatePatientDni("81234567")
        vm.updateFechaNacimiento("15/10/2024")
        vm.updateFechaEvaluacion("15/02/2025") // 4m 0d -> Grupo 4
        vm.confirmEdiTermWithoutWeeks()
        vm.updatePesoInput("6.40")
        vm.updateLongitudInput("62.0")
        vm.updatePerimetroCefalicoInput("40.5")
        vm.recordEdiCurrentItemResponse("G4_MG_4_1", EdiItemResponse.YES)

        composeRule.setContent {
            CredEdiApp(viewModel = vm)
        }

        // Navigate to 2. Curvas OMS
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        composeRule.onNodeWithTag("tab_curvas").performClick()
        composeRule.waitForIdle()
        assertEquals(AppTab.CURVAS_OMS, vm.uiState.value.currentTab)
        assertEquals(0, composeRule.onAllNodesWithTag("cred_right_nav_drawer").fetchSemanticsNodes().size)
        composeRule.onNodeWithText("Curvas de Crecimiento OMS").assertIsDisplayed()

        // Navigate to 3. Diagnóstico nutricional
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        composeRule.onNodeWithTag("tab_curvas").assertIsSelected()
        composeRule.onNodeWithTag("tab_diagnostico").performClick()
        composeRule.waitForIdle()
        assertEquals(AppTab.DIAGNOSTICO, vm.uiState.value.currentTab)
        composeRule.onNodeWithTag("diagnostico_top_header").assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_header_stethoscope_card", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_header_stethoscope_icon", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("diagnostico_header_title", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals("Diagnóstico Nutricional")
        composeRule.onNodeWithTag("btn_open_nav_drawer").assertIsDisplayed()

        // Navigate to 4. Prueba EDI
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        composeRule.onNodeWithTag("tab_diagnostico").assertIsSelected()
        composeRule.onNodeWithTag("tab_edi").performClick()
        composeRule.waitForIdle()
        assertEquals(AppTab.EDI, vm.uiState.value.currentTab)
        composeRule.onNodeWithTag("edi_view_summary").assertIsDisplayed()

        // Navigate to 5. Huanca Test (main screen)
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        composeRule.onNodeWithTag("tab_edi").assertIsSelected()
        composeRule.onNodeWithTag("tab_huanca_test").performClick()
        composeRule.waitForIdle()
        assertEquals(AppTab.HUANCA_TEST, vm.uiState.value.currentTab)
        composeRule.onNodeWithTag("huanca_test_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_test_screen_title").assertTextEquals("Huanca Test")
        composeRule.onNodeWithTag("huanca_test_screen_subtitle").assertTextEquals("VIGILANCIA DEL NEURODESARROLLO")
        composeRule.onNodeWithTag("huanca_patient_name_value").assertTextEquals("Lucía Valentina Quispe")
        composeRule.onNodeWithTag("huanca_patient_dni_value").assertTextEquals("81234567")

        // Open drawer from Huanca Test and verify Huanca Test is highlighted as selected, then return to 1. Calculadora
        composeRule.onNodeWithTag("btn_open_nav_drawer").performClick()
        composeRule.onNodeWithTag("tab_huanca_test").assertIsSelected()
        composeRule.onNodeWithTag("tab_huanca_test_selected_indicator", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("tab_calculadora").performClick()
        composeRule.waitForIdle()
        assertEquals(AppTab.CALCULADORA, vm.uiState.value.currentTab)

        // Verify 100% of clinical and patient data was preserved across all 5 module switches
        val st = vm.uiState.value
        assertEquals(SexoBiologico.NINA, st.sexo)
        assertEquals("Lucía Valentina Quispe", st.patientIdentification.patientIdentifierOrAlias)
        assertEquals("81234567", st.patientIdentification.clinicalRecordCode)
        assertEquals("15/10/2024", st.fechaNacimiento)
        assertEquals("15/02/2025", st.fechaEvaluacion)
        assertEquals(6.40, st.pesoKg, 0.001)
        assertEquals(62.0, st.longitudCm, 0.01)
        assertEquals(40.5, st.perimetroCefalicoCm, 0.01)
        assertTrue(st.evalPE.zScore.isFinite())
        assertTrue(st.globalDiagnosis.isAvailable)
        assertEquals(
            EdiItemResponse.YES,
            st.ediEngineState.activeSession.currentGroupResponses["G4_MG_4_1"]
        )
    }
}
