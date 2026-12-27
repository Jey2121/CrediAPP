package com.example

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.model.AppTab
import com.example.model.HuancaAgeColumn
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPautaStateCategory
import com.example.ui.screens.HuancaNeuroArea
import com.example.viewmodel.CredEdiViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CredHuanca02CatalogAndPautaTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `01_a_07_catalogo_oficial_34_hitos_distribucion_5_areas_celdas_vacias_e_independencia_de_Mira`() {
        // 1. Conteo total del catálogo = 34 hitos
        assertEquals(34, HuancaOfficialCatalog.allMilestones.size)

        // 2. Conteo por área: Motor grueso 6, Motor fino 5, Social 7, Cognitivo 8, Habla 8
        assertEquals(6, HuancaOfficialCatalog.getMilestonesByArea(HuancaNeuroArea.MOTOR_GRUESO).size)
        assertEquals(5, HuancaOfficialCatalog.getMilestonesByArea(HuancaNeuroArea.MOTOR_FINO).size)
        assertEquals(7, HuancaOfficialCatalog.getMilestonesByArea(HuancaNeuroArea.SOCIAL).size)
        assertEquals(8, HuancaOfficialCatalog.getMilestonesByArea(HuancaNeuroArea.COGNITIVA).size)
        assertEquals(8, HuancaOfficialCatalog.getMilestonesByArea(HuancaNeuroArea.HABLA_LENGUAJE).size)

        // Verificar nombres cortos exactos por área según Tabla N.º 2 (pág. 106)
        assertEquals(
            listOf("Postura fetal", "Sostén cefálico", "Se mantiene sentado", "Se sienta", "Camina", "Corre"),
            HuancaOfficialCatalog.getMilestonesByArea(HuancaNeuroArea.MOTOR_GRUESO).map { it.nombreCorto }
        )
        assertEquals(
            listOf("Manos cerradas", "Manos abiertas", "Transfiere", "Pinza inmadura", "Pinza madura"),
            HuancaOfficialCatalog.getMilestonesByArea(HuancaNeuroArea.MOTOR_FINO).map { it.nombreCorto }
        )
        assertEquals(
            listOf("Mira", "Sonríe-ríe", "Abraza", "Imita", "Señala", "Muestra", "Juega"),
            HuancaOfficialCatalog.getMilestonesByArea(HuancaNeuroArea.SOCIAL).map { it.nombreCorto }
        )
        assertEquals(
            listOf("Mira", "Se interesa", "Examina", "Busca", "Voltea", "Reconoce", "Recuerda", "Obedece"),
            HuancaOfficialCatalog.getMilestonesByArea(HuancaNeuroArea.COGNITIVA).map { it.nombreCorto }
        )
        assertEquals(
            listOf("Llora", "Guturea", "Silabea", "Balbucea", "Palabrea", "Parlotea", "Frasea", "Oraciones"),
            HuancaOfficialCatalog.getMilestonesByArea(HuancaNeuroArea.HABLA_LENGUAJE).map { it.nombreCorto }
        )

        // 3. Celdas vacías en Motor grueso a 24 y 30 meses
        assertNull(HuancaOfficialCatalog.getMilestoneAtCell(HuancaNeuroArea.MOTOR_GRUESO, HuancaAgeColumn.MESES_24))
        assertNull(HuancaOfficialCatalog.getMilestoneAtCell(HuancaNeuroArea.MOTOR_GRUESO, HuancaAgeColumn.MESES_30))

        // 4. Celdas vacías en Motor fino a 18, 24 y 30 meses
        assertNull(HuancaOfficialCatalog.getMilestoneAtCell(HuancaNeuroArea.MOTOR_FINO, HuancaAgeColumn.MESES_18))
        assertNull(HuancaOfficialCatalog.getMilestoneAtCell(HuancaNeuroArea.MOTOR_FINO, HuancaAgeColumn.MESES_24))
        assertNull(HuancaOfficialCatalog.getMilestoneAtCell(HuancaNeuroArea.MOTOR_FINO, HuancaAgeColumn.MESES_30))

        // 5. Celda vacía en Social a 30 meses
        assertNull(HuancaOfficialCatalog.getMilestoneAtCell(HuancaNeuroArea.SOCIAL, HuancaAgeColumn.MESES_30))

        // 6 & 7. Existencia independiente de «Mira» en Social (Recién nacido) y «Mira» en Cognitivo (Recién nacido)
        val miraSocial = HuancaOfficialCatalog.getMilestoneAtCell(
            HuancaNeuroArea.SOCIAL,
            HuancaAgeColumn.RECIEN_NACIDO
        )
        val miraCognitivo = HuancaOfficialCatalog.getMilestoneAtCell(
            HuancaNeuroArea.COGNITIVA,
            HuancaAgeColumn.RECIEN_NACIDO
        )
        assertNotNull(miraSocial)
        assertNotNull(miraCognitivo)
        assertEquals("Mira", miraSocial!!.nombreCorto)
        assertEquals("Mira", miraCognitivo!!.nombreCorto)
        assertEquals("Fija la mirada en los ojos de la persona que le mira.", miraSocial.descripcionOficial)
        assertEquals("Fija la mirada en los ojos de la persona que le mira.", miraCognitivo.descripcionOficial)
        assertNotEquals(miraSocial.idInterno, miraCognitivo.idInterno)
        assertEquals(HuancaNeuroArea.SOCIAL, miraSocial.area)
        assertEquals(HuancaNeuroArea.COGNITIVA, miraCognitivo.area)
    }

    @Test
    fun `08_a_18_motor_seleccion_pauta_por_edad_cronologica_corregida_intervalos_pendientes_fuera_de_rango_y_acumulados`() {
        val vm = CredEdiViewModel()

        // 8. Selección de pauta Recién nacido para edad entre 15 y 21 días (18 días)
        vm.updateFechaNacimiento("01/03/2025")
        vm.updateFechaEvaluacion("19/03/2025") // 0a 0m 18d
        vm.confirmEdiTermWithoutWeeks()
        val res18d = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY, res18d.category)
        assertEquals(HuancaAgeColumn.RECIEN_NACIDO, res18d.pautaOficial)
        assertFalse(res18d.usesCorrectedAgeAsOperationalCriterion)

        // 9. Selección de pauta Recién nacido para 2 meses
        vm.updateFechaNacimiento("10/01/2025")
        vm.updateFechaEvaluacion("10/03/2025") // 0a 2m 0d
        vm.confirmEdiTermWithoutWeeks()
        val res2m = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY, res2m.category)
        assertEquals(HuancaAgeColumn.RECIEN_NACIDO, res2m.pautaOficial)

        // 10. Selección de pauta 3 meses para 4 meses
        vm.updateFechaNacimiento("10/11/2024")
        vm.updateFechaEvaluacion("10/03/2025") // 0a 4m 0d
        vm.confirmEdiTermWithoutWeeks()
        val res4m = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY, res4m.category)
        assertEquals(HuancaAgeColumn.MESES_3, res4m.pautaOficial)

        // 11. Selección de pauta 12 meses para 15 meses (ejemplo explícito de la página 104 del Anexo 10)
        vm.updateFechaNacimiento("10/12/2023")
        vm.updateFechaEvaluacion("10/03/2025") // 1a 3m 0d (15 meses)
        vm.confirmEdiTermWithoutWeeks()
        val res15m = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY, res15m.category)
        assertEquals(HuancaAgeColumn.MESES_12, res15m.pautaOficial)

        // 12. Selección de pauta 30 meses para 30 meses
        vm.updateFechaNacimiento("10/09/2022")
        vm.updateFechaEvaluacion("10/03/2025") // 2a 6m 0d (30 meses)
        vm.confirmEdiTermWithoutWeeks()
        val res30m = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY, res30m.category)
        assertEquals(HuancaAgeColumn.MESES_30, res30m.pautaOficial)

        // 13. Uso de edad corregida en prematuro menor de 24 meses (identificado como criterio operativo sujeto a validación clínica)
        // Paciente con edad cronológica 4 meses (nacido a las 32 semanas -> 8 semanas de prematuridad -> edad corregida ~2 meses -> pauta Recién nacido)
        vm.updateFechaNacimiento("10/11/2024")
        vm.updateFechaEvaluacion("10/03/2025") // cronológica 4m 0d
        vm.togglePrematurez(true)
        vm.updateEgSemanas(32)
        val resPretermUnder24m = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY, resPretermUnder24m.category)
        assertEquals(HuancaAgeColumn.RECIEN_NACIDO, resPretermUnder24m.pautaOficial)
        assertTrue(resPretermUnder24m.usesCorrectedAgeAsOperationalCriterion)
        assertNotNull(resPretermUnder24m.operationalCriterionNotice)
        assertTrue(resPretermUnder24m.operationalCriterionNotice!!.contains("criterio operativo"))

        // 14. Uso de edad cronológica cuando el prematuro tiene 24 meses o más
        vm.updateFechaNacimiento("10/02/2023")
        vm.updateFechaEvaluacion("10/03/2025") // 25 meses (2a 1m 0d)
        vm.togglePrematurez(true)
        vm.updateEgSemanas(32)
        val resPretermOver24m = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY, resPretermOver24m.category)
        assertEquals(HuancaAgeColumn.MESES_24, resPretermOver24m.pautaOficial)
        assertFalse(resPretermOver24m.usesCorrectedAgeAsOperationalCriterion)
        assertNull(resPretermOver24m.operationalCriterionNotice)

        // 15. Estado «Pauta pendiente de confirmar» para edades no definidas expresamente en la tabla (ej. 10 días y 1 mes 5 días)
        vm.togglePrematurez(false)
        vm.updateFechaNacimiento("01/03/2025")
        vm.updateFechaEvaluacion("11/03/2025") // 10 días (< 15 días)
        vm.confirmEdiTermWithoutWeeks()
        val res10d = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION, res10d.category)
        assertNull(res10d.pautaOficial)
        assertEquals("Pauta pendiente de confirmar", res10d.badgeText)

        vm.updateFechaNacimiento("01/02/2025")
        vm.updateFechaEvaluacion("06/03/2025") // 1 mes 5 días
        vm.confirmEdiTermWithoutWeeks()
        val res1m5d = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION, res1m5d.category)
        assertNull(res1m5d.pautaOficial)
        assertEquals("Pauta pendiente de confirmar", res1m5d.badgeText)

        // 16. Estado «Edad fuera del alcance de Huanca Test» para mayores de 36 meses (37 meses cumplidos)
        vm.updateFechaNacimiento("10/02/2022")
        vm.updateFechaEvaluacion("10/03/2025") // 3a 1m 0d (37 meses cumplidos)
        vm.confirmEdiTermWithoutWeeks()
        val res37m = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.OUT_OF_RANGE_OVER_36M, res37m.category)
        assertNull(res37m.pautaOficial)

        // 17 & 18. Hitos acumulados por pauta (5, 10, 15, 20, 25, 29, 32, 34)
        // Especialmente pauta 12 meses = 25 hitos y pauta 30 meses = 34 hitos
        val expectedCumulativeCounts = mapOf(
            HuancaAgeColumn.RECIEN_NACIDO to 5,
            HuancaAgeColumn.MESES_3 to 10,
            HuancaAgeColumn.MESES_6 to 15,
            HuancaAgeColumn.MESES_9 to 20,
            HuancaAgeColumn.MESES_12 to 25,
            HuancaAgeColumn.MESES_18 to 29,
            HuancaAgeColumn.MESES_24 to 32,
            HuancaAgeColumn.MESES_30 to 34
        )
        for ((pauta, expectedCount) in expectedCumulativeCounts) {
            assertEquals(
                "Conteo acumulado incorrecto para pauta ${pauta.displayLabel}",
                expectedCount,
                HuancaOfficialCatalog.getApplicableMilestonesForPauta(pauta).size
            )
        }
    }

    @Test
    fun `casos_especiales_febrero_bisiesto_meses_31_dias_fronteras_edad_corregida_negativa_y_datos_gestacionales_incompletos`() {
        val vm = CredEdiViewModel()

        // A. Año bisiesto (2024) y febrero de 29 días vs. año no bisiesto (2025) de 28 días:
        // Nacido el 29/12/2023 evaluado en febrero 2024 (bisiesto):
        // El 28/02/2024 tiene 1 mes y 30 días -> aún no cumple 2 meses -> Pauta pendiente de confirmar
        vm.updateFechaNacimiento("29/12/2023")
        vm.updateFechaEvaluacion("28/02/2024")
        vm.confirmEdiTermWithoutWeeks()
        assertEquals(1, vm.uiState.value.edadCronologicaMeses)
        assertEquals(
            HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION,
            HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).category
        )

        // El 29/02/2024 cumple exactamente 2 meses (en año bisiesto) -> Pauta Recién nacido
        vm.updateFechaEvaluacion("29/02/2024")
        vm.confirmEdiTermWithoutWeeks()
        assertEquals(2, vm.uiState.value.edadCronologicaMeses)
        assertEquals(
            HuancaAgeColumn.RECIEN_NACIDO,
            HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).pautaOficial
        )

        // El 28/03/2024 sigue teniendo 2 meses cumplidos (día anterior a cumplir 3 meses el 29/03/2024) -> Pauta Recién nacido
        vm.updateFechaEvaluacion("28/03/2024")
        vm.confirmEdiTermWithoutWeeks()
        assertEquals(2, vm.uiState.value.edadCronologicaMeses)
        assertEquals(
            HuancaAgeColumn.RECIEN_NACIDO,
            HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).pautaOficial
        )

        // El 29/03/2024 cumple 3 meses -> pasa a Pauta 3 meses
        vm.updateFechaEvaluacion("29/03/2024")
        vm.confirmEdiTermWithoutWeeks()
        assertEquals(3, vm.uiState.value.edadCronologicaMeses)
        assertEquals(
            HuancaAgeColumn.MESES_3,
            HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).pautaOficial
        )

        // B. Meses de 31 días (sin tope fijo de 29 o 30 días):
        // Nacido el 01/05/2024, evaluado el 31/07/2024 -> 2 meses y 30 días (día anterior a cumplir 3 meses el 01/08/2024) -> Pauta Recién nacido
        vm.updateFechaNacimiento("01/05/2024")
        vm.updateFechaEvaluacion("31/07/2024")
        vm.confirmEdiTermWithoutWeeks()
        assertEquals(2, vm.uiState.value.edadCronologicaMeses)
        assertEquals(30, vm.uiState.value.edadCronologicaDias)
        assertEquals(
            HuancaAgeColumn.RECIEN_NACIDO,
            HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).pautaOficial
        )

        // Frontera superior de 30 a 36 meses en un mes de 31 días:
        // Nacido el 01/07/2022, evaluado el 31/07/2025 -> 3 años, 0 meses y 30 días (36 meses y 30 días, día anterior a cumplir 37 meses el 01/08/2025)
        vm.updateFechaNacimiento("01/07/2022")
        vm.updateFechaEvaluacion("31/07/2025")
        vm.confirmEdiTermWithoutWeeks()
        assertEquals(36, vm.uiState.value.edadCronologicaMeses)
        assertEquals(30, vm.uiState.value.edadCronologicaDias)
        assertEquals(
            HuancaAgeColumn.MESES_30,
            HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).pautaOficial
        )

        // Al día siguiente (01/08/2025) cumple 37 meses -> Fuera de alcance de Huanca Test
        vm.updateFechaEvaluacion("01/08/2025")
        vm.confirmEdiTermWithoutWeeks()
        assertEquals(37, vm.uiState.value.edadCronologicaMeses)
        assertEquals(
            HuancaPautaStateCategory.OUT_OF_RANGE_OVER_36M,
            HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).category
        )

        // C. Fronteras exactas del tramo 15 a 21 días:
        vm.updateFechaNacimiento("01/03/2025")
        // 14 días -> pendiente
        vm.updateFechaEvaluacion("15/03/2025")
        vm.confirmEdiTermWithoutWeeks()
        assertEquals(HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION, HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).category)
        // 15 días -> Recién nacido
        vm.updateFechaEvaluacion("16/03/2025")
        vm.confirmEdiTermWithoutWeeks()
        assertEquals(HuancaAgeColumn.RECIEN_NACIDO, HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).pautaOficial)
        // 21 días -> Recién nacido
        vm.updateFechaEvaluacion("22/03/2025")
        vm.confirmEdiTermWithoutWeeks()
        assertEquals(HuancaAgeColumn.RECIEN_NACIDO, HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).pautaOficial)
        // 22 días -> pendiente
        vm.updateFechaEvaluacion("23/03/2025")
        vm.confirmEdiTermWithoutWeeks()
        assertEquals(HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION, HuancaOfficialCatalog.selectPautaForState(vm.uiState.value).category)

        // D. Edad corregida negativa / pre-término (prematuro de 30 semanas evaluado a los 20 días de vida -> 20 días < 70 días de prematuridad):
        // Nunca debe asignar una pauta automática.
        vm.updateFechaNacimiento("01/03/2025")
        vm.updateFechaEvaluacion("21/03/2025") // 20 días cronológicos
        vm.togglePrematurez(true)
        vm.updateEgSemanas(30)
        assertTrue(vm.uiState.value.edadCronologicaTotalDias < vm.uiState.value.diasRestarPrematuridad)
        val resNegCorrected = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION, resNegCorrected.category)
        assertNull(resNegCorrected.pautaOficial)

        // También verificar directamente evaluateCalendarAgeToPauta con valores negativos explícitos:
        val resDirectNegative = HuancaOfficialCatalog.evaluateCalendarAgeToPauta(
            completedMonths = -1,
            remainingDaysInMonth = -10,
            totalDays = -40L
        )
        assertEquals(HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION, resDirectNegative.category)
        assertNull(resDirectNegative.pautaOficial)

        // E. Datos gestacionales incompletos (prematuro < 24m sin semanas de gestación):
        vm.updateFechaNacimiento("01/11/2024")
        vm.updateFechaEvaluacion("01/03/2025") // 4 meses
        vm.togglePrematurez(true)
        vm.updateEgSemanas(0) // sin semanas registradas -> isCorrectedAgePending = true
        val resIncompleteEg = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION, resIncompleteEg.category)
        assertNull(resIncompleteEg.pautaOficial)

        // F. Fecha de nacimiento inválida o vacía:
        vm.updateFechaNacimiento("")
        val resMissingDob = HuancaOfficialCatalog.selectPautaForState(vm.uiState.value)
        assertEquals(HuancaPautaStateCategory.NOT_DETERMINED_MISSING_DATA, resMissingDob.category)
        assertNull(resMissingDob.pautaOficial)
    }

    @Test
    fun `19_y_20_visualizacion_en_Registro_de_Hito_navegacion_entre_hitos_modo_consulta_y_ausencia_de_idInterno`() {
        val vm = CredEdiViewModel()
        // Configurar paciente de 15 meses a término -> Pauta oficial 12 meses (25 hitos acumulados)
        vm.updatePatientFullName("Lucía Fernanda Rojas")
        vm.updatePatientDni("78901234")
        vm.updateFechaNacimiento("10/12/2023")
        vm.updateFechaEvaluacion("10/03/2025") // 1a 3m 0d (15 meses)
        vm.confirmEdiTermWithoutWeeks()
        vm.selectTab(AppTab.HUANCA_TEST)

        composeRule.setContent {
            CredEdiApp(viewModel = vm)
        }

        // En Huanca Test Principal: verifica pauta calculada «Pauta: 12 meses» y 25 hitos aplicables
        composeRule.onNodeWithTag("huanca_vigilancia_age_badge", useUnmergedTree = true)
            .assertTextEquals("Pauta: 12 meses")
        composeRule.onNodeWithTag("huanca_progress_applicable_summary", useUnmergedTree = true)
            .assertTextContains("0 de 25 hitos aplicables evaluados", substring = true)

        // En pauta 12 meses, cada una de las 5 áreas tiene 5 hitos aplicables (RN, 3m, 6m, 9m, 12m)
        composeRule.onNodeWithTag("huanca_area_count_motor_grueso", useUnmergedTree = true)
            .assertTextEquals("5 hitos aplicables en pauta")

        // 19 & 20. Abrir área «Motor grueso» -> en pauta 12 meses selecciona por defecto el hito más reciente («Camina», 12 meses)
        composeRule.onNodeWithTag("huanca_area_card_motor_grueso").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("huanca_view_registro_hito").assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_hito_code_badge", useUnmergedTree = true)
            .assertTextEquals("Camina")
        composeRule.onNodeWithTag("huanca_hito_reference_age_text", useUnmergedTree = true)
            .assertTextEquals("12 meses")
        composeRule.onNodeWithTag("huanca_hito_description_text", useUnmergedTree = true)
            .assertTextEquals("Sin apoyo da unos pasos de un lado a otro.")

        // Verificar que jamás se muestra el idInterno («HUANCA_MG_12M») como código en la UI
        assertEquals(
            0,
            composeRule.onAllNodesWithText("HUANCA_MG_", substring = true).fetchSemanticsNodes().size
        )

        // Cambiar al hito de Recién nacido («Postura fetal») tocando su chip en el selector de hitos
        composeRule.onNodeWithTag("huanca_milestone_chip_rn").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("huanca_hito_code_badge", useUnmergedTree = true)
            .assertTextEquals("Postura fetal")
        composeRule.onNodeWithTag("huanca_hito_reference_age_text", useUnmergedTree = true)
            .assertTextEquals("Recién nacido")
        composeRule.onNodeWithTag("huanca_hito_description_text", useUnmergedTree = true)
            .assertTextEquals("Permanece con las extremidades flexionadas, por momentos las estira.")

        // Navegar al siguiente hito con el botón «Hito siguiente ›» -> pasa a 3 meses («Sostén cefálico»)
        composeRule.onNodeWithTag("huanca_btn_next_milestone").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("huanca_hito_code_badge", useUnmergedTree = true)
            .assertTextEquals("Sostén cefálico")
        composeRule.onNodeWithTag("huanca_hito_reference_age_text", useUnmergedTree = true)
            .assertTextEquals("3 meses")
        composeRule.onNodeWithTag("huanca_hito_description_text", useUnmergedTree = true)
            .assertTextEquals("Al sostenerlo por los hombros mantiene la cabeza erguida firmemente.")

        // Ninguna opción clínica («Cumple», «No cumple», «No evaluado») viene preseleccionada
        composeRule.onNodeWithTag("huanca_rating_demo_caption", useUnmergedTree = true)
            .assertTextContains("Sin calificación seleccionada", substring = true)

        // Volver a Huanca Test Principal y probar el selector manual en modo consulta (ej. 6 meses = 15 hitos)
        // verificando que el estado normativo oficial del paciente («Pauta: 12 meses») NO se altera.
        composeRule.onNodeWithTag("huanca_btn_volver_areas").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("huanca_vigilancia_card").performScrollTo()
        composeRule.onNodeWithTag("huanca_consultative_pauta_chip_6m").performClick()
        composeRule.waitForIdle()

        // El badge oficial sigue siendo «Pauta: 12 meses», mientras el modo consulta muestra los 15 hitos de 6 meses
        composeRule.onNodeWithTag("huanca_vigilancia_age_badge", useUnmergedTree = true)
            .assertTextEquals("Pauta: 12 meses")
        composeRule.onNodeWithTag("huanca_consultative_mode_label", useUnmergedTree = true)
            .assertTextContains("Modo consulta manual activo: Pauta 6 meses", substring = true)
        composeRule.onNodeWithTag("huanca_progress_applicable_summary", useUnmergedTree = true)
            .assertTextContains("0 de 15 hitos aplicables evaluados", substring = true)
    }
}
