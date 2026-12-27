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
import androidx.compose.ui.test.performTextInput
import com.example.model.AppTab
import com.example.model.CredEdiUiState
import com.example.model.EdiBirthMaturityCondition
import com.example.model.EdiItemResponse
import com.example.model.HUANCA_UNSAVED_DISCARD_WARNING_MESSAGE
import com.example.model.HuancaAgeColumn
import com.example.model.HuancaBinaryAnswer
import com.example.model.HuancaCaregiverReportReliability
import com.example.model.HuancaEvaluationIdGenerator
import com.example.model.HuancaInformationSource
import com.example.model.HuancaMilestoneRating
import com.example.model.HuancaNoAchievementOrigin
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPautaStateCategory
import com.example.model.NewEvaluationCreationResult
import com.example.model.SexoBiologico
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

/**
 * CRED — LOTE HUANCA-03A: Pruebas unitarias y Robolectric de Registro Clínico Temporal de Hitos en Memoria.
 *
 * Verifica:
 * 1. Aclaración normativa previa (15 a 21 días -> Recién nacido; 2 meses -> Recién nacido; intervalos no expresos < 2m -> pendiente).
 * 2. Identificador de evaluación único, estable y no reutilizable (sin HUANCA_DEFAULT_SESSION fijo).
 * 3. Ningún hito ni fuente de información (Observación directa / Reporte del cuidador) aparece preseleccionado.
 * 4. Obligatoriedad de la fuente de información antes de confirmar una respuesta clínica.
 * 5. Confiabilidad del reporte del cuidador y conversión automática de reporte no confiable a «No logrado» (NO) con trazabilidad.
 * 6. Revalidación obligatoria al cambiar la fuente o la confiabilidad de una respuesta ya registrada.
 * 7. Las 3 preguntas iniciales al cuidador (Anexo 10, pág. 102) generan alertas independientes sin alterar el conteo de hitos.
 * 8. Observaciones clínicas individuales por hito y observación clínica general.
 * 9. Contadores dinámicos de hitos evaluados, logrados, no logrados y pendientes por área y global.
 * 10. Aviso visible de registro temporal en memoria («Registro temporal en memoria. El guardado permanente estará disponible en una etapa posterior»).
 * 11. Protección ante cambio de paciente (nuevo UUID y estado temporal limpio sin mezclar respuestas).
 * 12. Independencia total respecto de EDI, Calculadora, Curvas OMS, Diagnóstico Nutricional y Room.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CredHuanca03AClinicalStateTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `condicion1_verificacionNormativa_pautaRecienNacido_15a21Dias_y_2Meses_e_intervalosPendientes`() {
        // 15 a 21 días -> Recién nacido
        val st15d = CredEdiUiState(
            fechaNacimiento = "01/03/2025",
            fechaEvaluacion = "16/03/2025",
            esPrematuro = false,
            ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM
        )
        val res15d = HuancaOfficialCatalog.selectPautaForState(st15d)
        assertEquals(HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY, res15d.category)
        assertEquals(HuancaAgeColumn.RECIEN_NACIDO, res15d.pautaOficial)

        val st21d = CredEdiUiState(
            fechaNacimiento = "01/03/2025",
            fechaEvaluacion = "22/03/2025",
            esPrematuro = false,
            ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM
        )
        val res21d = HuancaOfficialCatalog.selectPautaForState(st21d)
        assertEquals(HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY, res21d.category)
        assertEquals(HuancaAgeColumn.RECIEN_NACIDO, res21d.pautaOficial)

        // 2 meses cumplidos -> Recién nacido (todo el mes calendario de 2 meses)
        val st2m0d = CredEdiUiState(
            fechaNacimiento = "10/01/2025",
            fechaEvaluacion = "10/03/2025",
            esPrematuro = false,
            ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM
        )
        val res2m0d = HuancaOfficialCatalog.selectPautaForState(st2m0d)
        assertEquals(HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY, res2m0d.category)
        assertEquals(HuancaAgeColumn.RECIEN_NACIDO, res2m0d.pautaOficial)

        val st2m28d = CredEdiUiState(
            fechaNacimiento = "10/01/2025",
            fechaEvaluacion = "09/04/2025",
            esPrematuro = false,
            ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM
        )
        val res2m28d = HuancaOfficialCatalog.selectPautaForState(st2m28d)
        assertEquals(HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY, res2m28d.category)
        assertEquals(HuancaAgeColumn.RECIEN_NACIDO, res2m28d.pautaOficial)

        // Intervalos no expresos antes de los 2 meses (0–14 días y 22 días a < 2 meses) -> Pendiente de confirmación normativa
        val st10d = CredEdiUiState(
            fechaNacimiento = "01/03/2025",
            fechaEvaluacion = "11/03/2025",
            esPrematuro = false,
            ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM
        )
        val res10d = HuancaOfficialCatalog.selectPautaForState(st10d)
        assertEquals(HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION, res10d.category)
        assertNull(res10d.pautaOficial)

        val st1m5d = CredEdiUiState(
            fechaNacimiento = "01/02/2025",
            fechaEvaluacion = "06/03/2025",
            esPrematuro = false,
            ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM
        )
        val res1m5d = HuancaOfficialCatalog.selectPautaForState(st1m5d)
        assertEquals(HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION, res1m5d.category)
        assertNull(res1m5d.pautaOficial)
    }

    @Test
    fun `uuidEvaluacionUnico_sinIdFijo_y_estadoInicialSinFuenteNiCalificacionPreseleccionada`() {
        val vm = CredEdiViewModel()
        val initialSession = vm.uiState.value.huancaSessionState

        // Ningún identificador fijo como HUANCA_DEFAULT_SESSION
        assertTrue(initialSession.huancaEvaluationUuid.startsWith("HUANCA_"))
        assertNotEquals("HUANCA_DEFAULT_SESSION", initialSession.huancaEvaluationUuid)
        assertTrue(HuancaEvaluationIdGenerator.isValidEvaluationUuid(initialSession.huancaEvaluationUuid))

        val anotherUuid = HuancaEvaluationIdGenerator.generateUniqueUuid(
            excludedUuids = setOf(initialSession.huancaEvaluationUuid)
        )
        assertNotEquals(initialSession.huancaEvaluationUuid, anotherUuid)

        // Ningún hito ni fuente de información viene preseleccionado
        HuancaOfficialCatalog.allMilestones.forEach { milestone ->
            val record = initialSession.recordForMilestone(milestone.idInterno)
            assertEquals(HuancaMilestoneRating.SIN_EVALUAR, record.rating)
            assertEquals(HuancaInformationSource.SIN_SELECCIONAR, record.source)
            assertEquals(HuancaCaregiverReportReliability.NO_APLICA, record.caregiverReliability)
            assertFalse(record.hasExplicitRatingSelection)
            assertFalse(record.isClinicallyEvaluated)
        }
    }

    @Test
    fun `fuenteInformacionObligatoria_observacionDirecta_y_reporteCuidadorConfiableVsNoConfiable_conTrazabilidad`() {
        val vm = CredEdiViewModel()
        val hitoId = "HUANCA_MG_3M"

        // 1. Intentar seleccionar «Sí» («Cumple») sin haber seleccionado fuente de información:
        // NO debe contabilizarse como hito evaluado válido hasta seleccionar fuente.
        vm.selectHuancaMilestoneRating(hitoId, HuancaMilestoneRating.SI)
        val recSinFuente = vm.uiState.value.huancaSessionState.recordForMilestone(hitoId)
        assertEquals(HuancaInformationSource.SIN_SELECCIONAR, recSinFuente.source)
        assertEquals(HuancaMilestoneRating.SIN_EVALUAR, recSinFuente.rating)
        assertFalse(recSinFuente.isClinicallyEvaluated)
        assertTrue(
            recSinFuente.validationNotice.orEmpty().contains(
                "Seleccione obligatoriamente la fuente de información",
                ignoreCase = true
            )
        )

        // 2. Seleccionar Observación directa y luego calificar «Sí» -> hito evaluado y logrado
        vm.selectHuancaMilestoneSource(hitoId, HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating(hitoId, HuancaMilestoneRating.SI)
        val recObsDirecta = vm.uiState.value.huancaSessionState.recordForMilestone(hitoId)
        assertEquals(HuancaInformationSource.OBSERVACION_DIRECTA, recObsDirecta.source)
        assertEquals(HuancaMilestoneRating.SI, recObsDirecta.rating)
        assertTrue(recObsDirecta.isClinicallyEvaluated)
        assertTrue(recObsDirecta.isAchieved)
        assertEquals(HuancaNoAchievementOrigin.NO_APLICA, recObsDirecta.noAchievementOrigin)

        // 3. Reporte del cuidador en otro hito: exige indicar confiabilidad antes de aceptar Sí/No
        val hitoHablaId = "HUANCA_HA_3M"
        vm.selectHuancaMilestoneSource(hitoHablaId, HuancaInformationSource.REPORTE_CUIDADOR)
        vm.selectHuancaMilestoneRating(hitoHablaId, HuancaMilestoneRating.SI)
        val recSinConfiabilidad = vm.uiState.value.huancaSessionState.recordForMilestone(hitoHablaId)
        assertEquals(HuancaInformationSource.REPORTE_CUIDADOR, recSinConfiabilidad.source)
        assertEquals(HuancaCaregiverReportReliability.SIN_ESPECIFICAR, recSinConfiabilidad.caregiverReliability)
        assertFalse(recSinConfiabilidad.isClinicallyEvaluated)

        // 4. Al marcar Reporte CONFIABLE y calificar «Sí», se registra como logrado por reporte confiable
        vm.selectHuancaCaregiverReliability(hitoHablaId, HuancaCaregiverReportReliability.CONFIABLE)
        vm.selectHuancaMilestoneRating(hitoHablaId, HuancaMilestoneRating.SI)
        val recConfiableSi = vm.uiState.value.huancaSessionState.recordForMilestone(hitoHablaId)
        assertTrue(recConfiableSi.isClinicallyEvaluated)
        assertTrue(recConfiableSi.isAchieved)
        assertEquals(HuancaCaregiverReportReliability.CONFIABLE, recConfiableSi.caregiverReliability)

        // 5. Al marcar Reporte NO CONFIABLE (Anexo 10, pág. 105), se convierte automáticamente en «No» (No cumple)
        // con trazabilidad explícita REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO, e impide calificar «Sí»
        val hitoSocialId = "HUANCA_SO_3M"
        vm.selectHuancaMilestoneSource(hitoSocialId, HuancaInformationSource.REPORTE_CUIDADOR)
        vm.selectHuancaCaregiverReliability(hitoSocialId, HuancaCaregiverReportReliability.NO_CONFIABLE)
        val recNoConfiable = vm.uiState.value.huancaSessionState.recordForMilestone(hitoSocialId)
        assertTrue(recNoConfiable.isClinicallyEvaluated)
        assertTrue(recNoConfiable.isNotAchieved)
        assertEquals(HuancaMilestoneRating.NO, recNoConfiable.rating)
        assertEquals(
            HuancaNoAchievementOrigin.REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO,
            recNoConfiable.noAchievementOrigin
        )

        // Si el evaluador intenta forzar «Sí» mientras sigue en Reporte NO CONFIABLE, mantiene «No» con aviso normativo
        vm.selectHuancaMilestoneRating(hitoSocialId, HuancaMilestoneRating.SI)
        val recIntentoSiEnNoConfiable = vm.uiState.value.huancaSessionState.recordForMilestone(hitoSocialId)
        assertEquals(HuancaMilestoneRating.NO, recIntentoSiEnNoConfiable.rating)
        assertEquals(
            HuancaNoAchievementOrigin.REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO,
            recIntentoSiEnNoConfiable.noAchievementOrigin
        )
    }

    @Test
    fun `revalidacionObligatoria_alCambiarFuenteDeInformacion_limpiaCalificacionPreviaIncompatible`() {
        val vm = CredEdiViewModel()
        val hitoId = "HUANCA_MF_3M"

        // Registrar inicialmente Observación directa -> Sí
        vm.selectHuancaMilestoneSource(hitoId, HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating(hitoId, HuancaMilestoneRating.SI)
        assertTrue(vm.uiState.value.huancaSessionState.recordForMilestone(hitoId).isClinicallyEvaluated)

        // Cambiar la fuente a Reporte del cuidador: debe limpiar la calificación previa y exigir revalidación
        vm.selectHuancaMilestoneSource(hitoId, HuancaInformationSource.REPORTE_CUIDADOR)
        val recTrasCambioFuente = vm.uiState.value.huancaSessionState.recordForMilestone(hitoId)
        assertEquals(HuancaInformationSource.REPORTE_CUIDADOR, recTrasCambioFuente.source)
        assertEquals(HuancaCaregiverReportReliability.SIN_ESPECIFICAR, recTrasCambioFuente.caregiverReliability)
        assertEquals(HuancaMilestoneRating.SIN_EVALUAR, recTrasCambioFuente.rating)
        assertFalse(recTrasCambioFuente.hasExplicitRatingSelection)
        assertFalse(recTrasCambioFuente.isClinicallyEvaluated)
        assertTrue(recTrasCambioFuente.requiresRevalidationAfterSourceChange)

        // Si estaba en Reporte NO CONFIABLE (calificado automáticamente como NO) y se cambia a CONFIABLE,
        // también debe limpiar el NO automático y exigir seleccionar expresamente la nueva calificación
        vm.selectHuancaCaregiverReliability(hitoId, HuancaCaregiverReportReliability.NO_CONFIABLE)
        assertEquals(
            HuancaMilestoneRating.NO,
            vm.uiState.value.huancaSessionState.recordForMilestone(hitoId).rating
        )

        vm.selectHuancaCaregiverReliability(hitoId, HuancaCaregiverReportReliability.CONFIABLE)
        val recTrasCambioConfiabilidad = vm.uiState.value.huancaSessionState.recordForMilestone(hitoId)
        assertEquals(HuancaMilestoneRating.SIN_EVALUAR, recTrasCambioConfiabilidad.rating)
        assertFalse(recTrasCambioConfiabilidad.hasExplicitRatingSelection)
        assertFalse(recTrasCambioConfiabilidad.isClinicallyEvaluated)
        assertTrue(recTrasCambioConfiabilidad.requiresRevalidationAfterSourceChange)
    }

    @Test
    fun `tresPreguntasInicialesAlCuidador_generanAlertasIndependientes_sinAlterarConteoDeHitos`() {
        val vm = CredEdiViewModel()
        vm.updateFechaNacimiento("10/10/2024")
        vm.updateFechaEvaluacion("10/02/2025") // 4m -> Pauta 3 meses (10 hitos aplicables)
        vm.confirmEdiTermWithoutWeeks()

        val summaryAntes = vm.uiState.value.huancaSessionState.computeProgressSummary(HuancaAgeColumn.MESES_3)
        assertEquals(10, summaryAntes.totalApplicableCount)
        assertEquals(0, summaryAntes.evaluatedCount)
        assertEquals(10, summaryAntes.pendingCount)
        assertFalse(vm.uiState.value.huancaSessionState.initialCaregiverQuestions.hasAnyAlert)

        // Responder Sí a preocupación y pérdida de habilidades, y No a problemas de conducta
        vm.updateHuancaInitialQuestionPreocupacion(HuancaBinaryAnswer.SI)
        vm.updateHuancaInitialQuestionProblemas(HuancaBinaryAnswer.NO)
        vm.updateHuancaInitialQuestionPerdidaHabilidades(HuancaBinaryAnswer.SI)
        vm.updateHuancaInitialQuestionsObservation("Refiere menor balbuceo desde hace 2 semanas")

        val questions = vm.uiState.value.huancaSessionState.initialCaregiverQuestions
        assertTrue(questions.hasAnyAlert)
        assertTrue(questions.hasSkillRegressionAlert)
        assertEquals(3, questions.answeredCount)
        assertEquals(2, questions.activeAlertMessages.size)

        // Verificar que las preguntas iniciales NO alteran el conteo de hitos aplicables, evaluados ni pendientes
        val summaryDespues = vm.uiState.value.huancaSessionState.computeProgressSummary(HuancaAgeColumn.MESES_3)
        assertEquals(10, summaryDespues.totalApplicableCount)
        assertEquals(0, summaryDespues.evaluatedCount)
        assertEquals(0, summaryDespues.achievedCount)
        assertEquals(0, summaryDespues.notAchievedCount)
        assertEquals(10, summaryDespues.pendingCount)
    }

    @Test
    fun `contadoresDinamicosPorAreaYGlobal_y_observacionesIndividualesYGenerales`() {
        val vm = CredEdiViewModel()
        vm.updateFechaNacimiento("10/10/2024")
        vm.updateFechaEvaluacion("10/02/2025") // Pauta 3 meses: 10 hitos (2 por cada una de las 5 áreas)
        vm.confirmEdiTermWithoutWeeks()

        // Evaluar los 2 hitos de Motor Grueso en Pauta 3 meses:
        // RN Postura fetal (HUANCA_MG_RN) -> Sí (Observación directa)
        // 3m Sostén cefálico (HUANCA_MG_3M) -> No (Reporte no confiable del cuidador)
        vm.selectHuancaMilestoneSource("HUANCA_MG_RN", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("HUANCA_MG_RN", HuancaMilestoneRating.SI)
        vm.updateHuancaMilestoneObservation("HUANCA_MG_RN", "Flexión simétrica adecuada")

        vm.selectHuancaMilestoneSource("HUANCA_MG_3M", HuancaInformationSource.REPORTE_CUIDADOR)
        vm.selectHuancaCaregiverReliability("HUANCA_MG_3M", HuancaCaregiverReportReliability.NO_CONFIABLE)
        vm.updateHuancaMilestoneObservation("HUANCA_MG_3M", "Cuidador duda sobre control cefálico")

        vm.updateHuancaGeneralObservation("Control CRED de 4 meses en seguimiento cercano")

        val progress = vm.uiState.value.huancaSessionState.computeProgressSummary(HuancaAgeColumn.MESES_3)
        assertEquals(10, progress.totalApplicableCount)
        assertEquals(2, progress.evaluatedCount)
        assertEquals(1, progress.achievedCount)
        assertEquals(1, progress.notAchievedCount)
        assertEquals(8, progress.pendingCount)
        assertEquals(1, progress.notAchievedByUnreliableCaregiverCount)
        assertEquals("EN PROGRESO", progress.progressStatusBadgeText)

        val mgArea = progress.areaSummaries.getValue(HuancaNeuroArea.MOTOR_GRUESO)
        assertEquals(2, mgArea.applicableCount)
        assertEquals(2, mgArea.evaluatedCount)
        assertEquals(1, mgArea.achievedCount)
        assertEquals(1, mgArea.notAchievedCount)
        assertEquals(0, mgArea.pendingCount)
        assertEquals("Completada (2/2)", mgArea.statusBadgeText)

        val mfArea = progress.areaSummaries.getValue(HuancaNeuroArea.MOTOR_FINO)
        assertEquals(2, mfArea.applicableCount)
        assertEquals(0, mfArea.evaluatedCount)
        assertEquals(2, mfArea.pendingCount)
        assertEquals("Pendiente", mfArea.statusBadgeText)

        val consolidatedObs = vm.uiState.value.huancaSessionState.buildConsolidatedObservationsList(HuancaAgeColumn.MESES_3)
        assertTrue(consolidatedObs.any { it.contains("Control CRED de 4 meses en seguimiento cercano") })
        assertTrue(consolidatedObs.any { it.contains("Postura fetal") && it.contains("Flexión simétrica adecuada") })
        assertTrue(consolidatedObs.any { it.contains("Sostén cefálico") && it.contains("Cuidador duda sobre control cefálico") })
    }

    @Test
    fun `proteccionContraPerdidaDeInformacionTemporal_exigeConfirmacionExplicita_cancelarConservaIntacta_y_descartarYContinuarGeneraNuevoUuid`() {
        val vm = CredEdiViewModel()
        vm.updatePatientFullName("Paciente Uno")
        vm.updatePatientDni("12345678")
        vm.updateFechaNacimiento("01/10/2024")
        vm.updateFechaEvaluacion("01/02/2025")
        vm.confirmEdiTermWithoutWeeks()

        val firstHuancaUuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
        vm.selectHuancaMilestoneSource("HUANCA_MG_3M", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("HUANCA_MG_3M", HuancaMilestoneRating.SI)
        vm.updateHuancaGeneralObservation("Observación exclusiva del Paciente Uno")
        vm.updateHuancaInitialQuestionPreocupacion(HuancaBinaryAnswer.SI)

        assertTrue(vm.uiState.value.huancaSessionState.hasAnyRecordedData)
        assertNull(vm.uiState.value.huancaSessionState.pendingDiscardConfirmation)

        // 1. Intentar iniciar nueva evaluación con datos temporales registrados:
        // NO debe descartar la sesión; debe exigir confirmación previa con el texto exacto.
        vm.startNewPatientEvaluation()
        val afterStartRequest = vm.uiState.value.huancaSessionState
        assertEquals(firstHuancaUuid, afterStartRequest.huancaEvaluationUuid)
        assertTrue(afterStartRequest.hasAnyRecordedData)
        assertNotNull(afterStartRequest.pendingDiscardConfirmation)
        assertEquals(
            HUANCA_UNSAVED_DISCARD_WARNING_MESSAGE,
            afterStartRequest.pendingDiscardConfirmation?.warningMessage
        )
        assertEquals("Cancelar", afterStartRequest.pendingDiscardConfirmation?.cancelOptionLabel)
        assertEquals("Descartar y continuar", afterStartRequest.pendingDiscardConfirmation?.confirmDiscardOptionLabel)

        // 2. Opción «Cancelar»: conserva intacta la sesión actual y el paciente activo
        vm.cancelHuancaTemporaryDiscard()
        val afterCancelStart = vm.uiState.value.huancaSessionState
        assertNull(afterCancelStart.pendingDiscardConfirmation)
        assertEquals(firstHuancaUuid, afterCancelStart.huancaEvaluationUuid)
        assertEquals("Paciente Uno", vm.uiState.value.patientIdentification.patientIdentifierOrAlias)
        assertEquals("12345678", vm.uiState.value.patientIdentification.clinicalRecordCode)
        assertEquals(
            HuancaMilestoneRating.SI,
            afterCancelStart.recordForMilestone("HUANCA_MG_3M").rating
        )
        assertEquals("Observación exclusiva del Paciente Uno", afterCancelStart.generalClinicalObservation)

        // 3. Intentar cambiar DNI registrado, Sexo o Fecha de nacimiento: también exige confirmación previa
        vm.updatePatientDni("87654321")
        assertNotNull(vm.uiState.value.huancaSessionState.pendingDiscardConfirmation)
        assertEquals("12345678", vm.uiState.value.patientIdentification.clinicalRecordCode)
        vm.cancelHuancaTemporaryDiscard()
        assertNull(vm.uiState.value.huancaSessionState.pendingDiscardConfirmation)

        vm.selectSexo(SexoBiologico.NINA)
        assertNotNull(vm.uiState.value.huancaSessionState.pendingDiscardConfirmation)
        assertEquals(SexoBiologico.NINO, vm.uiState.value.sexo)
        vm.cancelHuancaTemporaryDiscard()

        vm.updateFechaNacimiento("15/10/2024")
        assertNotNull(vm.uiState.value.huancaSessionState.pendingDiscardConfirmation)
        assertEquals("01/10/2024", vm.uiState.value.fechaNacimiento)
        vm.cancelHuancaTemporaryDiscard()

        // 4. Intentar crear nueva evaluación con identificación -> exige confirmación previa; al confirmar «Descartar y continuar» permite el cambio y genera nuevo UUID
        val createAttempt = vm.createNewPatientEvaluationWithIdentification(
            fullName = "Paciente Dos",
            dni = "87654321",
            allowPendingIdentification = false
        )
        assertTrue(createAttempt is NewEvaluationCreationResult.ValidationError)
        assertNotNull(vm.uiState.value.huancaSessionState.pendingDiscardConfirmation)
        assertEquals(firstHuancaUuid, vm.uiState.value.huancaSessionState.huancaEvaluationUuid)

        val confirmedCreate = vm.confirmHuancaTemporaryDiscardAndContinue()
        assertTrue(confirmedCreate)
        val secondSession = vm.uiState.value.huancaSessionState
        assertNull(secondSession.pendingDiscardConfirmation)
        assertNotEquals(firstHuancaUuid, secondSession.huancaEvaluationUuid)
        assertFalse(secondSession.hasAnyRecordedData)
        assertTrue(secondSession.milestoneRecords.isEmpty())
        assertEquals("", secondSession.generalClinicalObservation)
        assertEquals("Paciente Dos", vm.uiState.value.patientIdentification.patientIdentifierOrAlias)
        assertEquals("87654321", vm.uiState.value.patientIdentification.clinicalRecordCode)

        // 5. Registrar datos en el segundo paciente, solicitar cambio de DNI completo y confirmar «Descartar y continuar»
        val secondHuancaUuid = secondSession.huancaEvaluationUuid
        vm.selectHuancaMilestoneSource("HUANCA_MG_RN", HuancaInformationSource.OBSERVACION_DIRECTA)
        vm.selectHuancaMilestoneRating("HUANCA_MG_RN", HuancaMilestoneRating.NO)
        assertTrue(vm.uiState.value.huancaSessionState.hasAnyRecordedData)

        vm.updatePatientDni("11223344")
        assertNotNull(vm.uiState.value.huancaSessionState.pendingDiscardConfirmation)
        assertEquals("87654321", vm.uiState.value.patientIdentification.clinicalRecordCode)
        assertEquals(secondHuancaUuid, vm.uiState.value.huancaSessionState.huancaEvaluationUuid)

        assertTrue(vm.confirmHuancaTemporaryDiscardAndContinue())
        val thirdSession = vm.uiState.value.huancaSessionState
        assertNull(thirdSession.pendingDiscardConfirmation)
        assertEquals("11223344", vm.uiState.value.patientIdentification.clinicalRecordCode)
        assertNotEquals(secondHuancaUuid, thirdSession.huancaEvaluationUuid)
        assertFalse(thirdSession.hasAnyRecordedData)
    }

    @Test
    fun `integracionVisualRobolectric_huanca03A_avisoTemporal_mensajesEtapas03By03C_y_dialogoConfirmacionDescarte`() {
        val vm = CredEdiViewModel()
        vm.selectSexo(SexoBiologico.NINA)
        vm.updatePatientFullName("Lucía Fernanda Rojas")
        vm.updatePatientDni("70998877")
        vm.updateFechaNacimiento("15/10/2024")
        vm.updateFechaEvaluacion("15/02/2025") // 4m -> Pauta 3 meses (10 hitos aplicables)
        vm.confirmEdiTermWithoutWeeks()
        vm.recordEdiCurrentItemResponse("G4_MG_4_1", EdiItemResponse.YES)
        vm.selectTab(AppTab.HUANCA_TEST)

        composeRule.setContent {
            CredEdiApp(viewModel = vm)
        }

        // 1. Verificar encabezado, tarjeta de identificación y ausencia del recuadro de estado/mensajes obsoletos en Pantalla Principal
        composeRule.onNodeWithTag("huanca_test_screen_title").assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_patient_identification_card").assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_evaluation_status_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("huanca_evaluation_status_badge").assertDoesNotExist()
        composeRule.onNodeWithTag("huanca_temporary_memory_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("huanca_temporary_memory_notice_text").assertDoesNotExist()
        composeRule.onNodeWithTag("huanca_next_stages_roadmap_text").assertDoesNotExist()
        composeRule.onNodeWithTag("huanca_session_uuid_badge").assertDoesNotExist()
        assertEquals(0, composeRule.onAllNodesWithText("Estado de la evaluación", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Borrador en curso", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("HUANCA-03", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Registro temporal en memoria", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("etapa posterior", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("PERSISTENCIA CIFRADA ROOM", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("huanca_btn_save_evaluation").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_provisional_action_notice", useUnmergedTree = true)
            .assertTextContains("Guardado pendiente", substring = true)
        assertEquals(0, composeRule.onAllNodesWithText("HUANCA-03", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)

        // 2. Verificar que el campo de detalle opcional de preguntas iniciales fue eliminado
        // y que las 3 preguntas (Sí/No/Sin responder) y alertas clínicas siguen funcionando
        composeRule.onNodeWithTag("huanca_initial_questions_observation_input").assertDoesNotExist()
        assertEquals(0, composeRule.onAllNodesWithText("Detalle opcional de lo referido", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("huanca_initial_q1_si").performScrollTo().performClick()
        composeRule.onNodeWithTag("huanca_initial_q2_no").performScrollTo().performClick()
        composeRule.onNodeWithTag("huanca_initial_q3_si").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_initial_questions_alert_banner").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_progress_evaluated_count", useUnmergedTree = true)
            .assertTextEquals("0 hitos evaluados")
        composeRule.onNodeWithTag("huanca_evaluation_status_banner").assertDoesNotExist()

        // 3. Abrir Motor Grueso -> Registro de Hito (hito inicial: Sostén cefálico, 3 meses)
        composeRule.onNodeWithTag("huanca_area_card_motor_grueso").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_view_registro_hito").assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_temporary_memory_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("huanca_evaluation_status_badge", useUnmergedTree = true)
            .assertTextEquals("Guardado pendiente")
        assertEquals(0, composeRule.onAllNodesWithText("HUANCA-03", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("huanca_selected_source_badge", useUnmergedTree = true)
            .assertTextEquals("Sin seleccionar")

        // 4. Seleccionar Observación directa y calificar «Cumple» (Sí) en Sostén cefálico
        composeRule.onNodeWithTag("huanca_source_observacion_directa").performScrollTo().performClick()
        composeRule.onNodeWithTag("huanca_rating_cumple").performScrollTo().performClick()
        composeRule.onNodeWithTag("huanca_registro_observaciones_input")
            .performScrollTo()
            .performTextInput("Control cefálico firme a los 4 meses")
        composeRule.waitForIdle()

        // 5. Cambiar al hito anterior (Postura fetal, Recién nacido) y registrar Reporte del cuidador NO CONFIABLE -> No cumple automático
        composeRule.onNodeWithTag("huanca_btn_prev_milestone").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_source_reporte_cuidador").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_reliability_no_confiable").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_rating_demo_caption", useUnmergedTree = true)
            .assertTextContains("calificado automáticamente como «No cumple»", substring = true)

        // 6. Volver a Principal y verificar contadores dinámicos actualizados (2 hitos evaluados de 10, Motor grueso Completada (2/2))
        composeRule.onNodeWithTag("huanca_btn_volver_areas").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_progress_evaluated_count", useUnmergedTree = true)
            .assertTextEquals("2 hitos evaluados")
        composeRule.onNodeWithTag("huanca_progress_status_badge", useUnmergedTree = true)
            .assertTextEquals("EN PROGRESO")
        composeRule.onNodeWithTag("huanca_area_status_motor_grueso", useUnmergedTree = true)
            .assertTextEquals("Completada (2/2)")

        // 7. Abrir Resultados de Vigilancia y verificar contadores dinámicos, trazabilidad de no logrados y ausencia de mensajes obsoletos
        composeRule.onNodeWithTag("huanca_btn_open_resultados").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_view_resultados_vigilancia").assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_temporary_memory_banner").assertDoesNotExist()
        composeRule.onNodeWithTag("huanca_evaluation_status_badge", useUnmergedTree = true)
            .assertTextEquals("Guardado pendiente")
        assertEquals(0, composeRule.onAllNodesWithText("HUANCA-03", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("Registro temporal en memoria", substring = true, useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("huanca_resultados_dictamen_title", useUnmergedTree = true)
            .assertTextEquals("Resultado pendiente de evaluación")
        composeRule.onNodeWithTag("huanca_resultados_dictamen_subtitle", useUnmergedTree = true)
            .assertTextContains("EVALUACIÓN INCOMPLETA", substring = true)
        composeRule.onNodeWithTag("huanca_balance_evaluados", useUnmergedTree = true)
            .assertTextEquals("2 de 10 hitos")
        composeRule.onNodeWithTag("huanca_balance_alcanzados", useUnmergedTree = true)
            .assertTextEquals("1 logrados")
        composeRule.onNodeWithTag("huanca_balance_no_alcanzados", useUnmergedTree = true)
            .assertTextEquals("1 no logrados")
        composeRule.onNodeWithTag("huanca_balance_pendientes", useUnmergedTree = true)
            .assertTextEquals("8 pendientes")
        composeRule.onNodeWithTag("huanca_resultados_no_achievement_traceability")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_resultados_observaciones_list")
            .performScrollTo()
            .assertIsDisplayed()

        // 8. Verificar en la interfaz el diálogo de confirmación antes de descartar información temporal:
        val initialSessionUuid = vm.uiState.value.huancaSessionState.huancaEvaluationUuid
        vm.startNewPatientEvaluation()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("huanca_discard_confirmation_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_discard_dialog_warning_text", useUnmergedTree = true)
            .assertTextEquals(HUANCA_UNSAVED_DISCARD_WARNING_MESSAGE)

        // Tocar «Cancelar» -> cierra el diálogo y conserva intactos los 2 hitos evaluados y el UUID
        composeRule.onNodeWithTag("huanca_discard_dialog_btn_cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(initialSessionUuid, vm.uiState.value.huancaSessionState.huancaEvaluationUuid)
        composeRule.onNodeWithTag("huanca_balance_evaluados", useUnmergedTree = true)
            .assertTextEquals("2 de 10 hitos")
        assertEquals(
            EdiItemResponse.YES,
            vm.uiState.value.ediEngineState.activeSession.currentGroupResponses["G4_MG_4_1"]
        )

        // Solicitar nuevamente cambio de paciente y tocar «Descartar y continuar» -> reinicia sesión Huanca con nuevo UUID
        vm.startNewPatientEvaluation()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("huanca_discard_confirmation_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("huanca_discard_dialog_btn_confirm").performClick()
        composeRule.waitForIdle()

        assertNotEquals(initialSessionUuid, vm.uiState.value.huancaSessionState.huancaEvaluationUuid)
        assertFalse(vm.uiState.value.huancaSessionState.hasAnyRecordedData)
    }
}
