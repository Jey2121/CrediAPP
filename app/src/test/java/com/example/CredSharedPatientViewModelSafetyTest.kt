package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.model.AppTab
import com.example.model.ClinicalAgeCalculator
import com.example.model.CredEdiUiState
import com.example.model.CurvaIndicador
import com.example.model.DemographicChangeConfirmationDecision
import com.example.model.DemographicChangeField
import com.example.model.DemographicChangeProposal
import com.example.model.EdiBirthMaturityCondition
import com.example.model.EdiItemResponse
import com.example.model.EdiOfficialCatalog
import com.example.model.EdiPhase1SessionManager
import com.example.model.EvaluationPersistenceStatus
import com.example.model.HuancaBinaryAnswer
import com.example.model.HuancaInformationSource
import com.example.model.HuancaMilestoneEvaluationRecord
import com.example.model.HuancaMilestoneRating
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPersistenceStatus
import com.example.model.NewEvaluationCreationResult
import com.example.model.PatientIdentificationData
import com.example.model.PatientSwitchResolutionDecision
import com.example.model.SexoBiologico
import com.example.model.SharedActivePatientStatus
import com.example.model.SharedPatientUiOperationResult
import com.example.model.SharedPatientValidationContext
import com.example.persistence.ActivePatientLookupResult
import com.example.persistence.CreatePatientMasterRequest
import com.example.persistence.CredEdiCipherProvider
import com.example.persistence.CredEdiCryptoManager
import com.example.persistence.CredEdiDatabase
import com.example.persistence.CredEdiPersistenceRepository
import com.example.persistence.JvmAesGcmCipherProvider
import com.example.persistence.PatientDniMatchResult
import com.example.persistence.PatientIdentityLinkStatus
import com.example.persistence.PatientIdentityLinkType
import com.example.persistence.PatientMasterLoadResult
import com.example.persistence.PatientNameStructureMode
import com.example.persistence.SaveEvaluationResult
import com.example.persistence.SaveHuancaEvaluationResult
import com.example.viewmodel.CredEdiViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.GeneralSecurityException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * ROOM v4 — LOTE 3:
 * Suite obligatoria de verificación de orquestación segura de identidad compartida en
 * `CredEdiViewModel` (17 escenarios críticos):
 *  1. Registro compartido único disponible en Calculadora, EDI y Huanca Test.
 *  2. Preservación de ceros a la izquierda en DNI y validación exacta de 8 dígitos.
 *  3. Registro sin DNI + registro posterior de DNI conservando `patientSubjectUuid`.
 *  4. Corrección atómica de DNI del mismo paciente con nota obligatoria y trazabilidad.
 *  5. Rechazo de DNI duplicado perteneciente a otro paciente sin exponer DNI en claro.
 *  6. Cambio seguro A -> B con EDI abierto: guardar borrador y cambiar.
 *  7. Cambio seguro A -> B con Huanca en borrador y antropometría sin guardar: descartar y cambiar.
 *  8. Cancelación de cambio A -> B manteniendo íntegro al paciente A.
 *  9. Protección contra condición de carrera de autoguardado tardío de A durante cambio A -> B.
 * 10. Compuerta demográfica centralizada (formulario compartido): retención sin aplicación silenciosa.
 * 11. Compuerta demográfica centralizada también protege controles de Calculadora (sexo, F.N., EG).
 * 12. Protección inmutable de evaluaciones finalizadas históricas ante cambios demográficos confirmados.
 * 13. Independencia clínica entre módulos y preservación de `fechaEvaluacion` por control.
 * 14. Historiales EDI y Huanca estrictamente filtrados por paciente sin auto-vincular legados.
 * 15. Recuperación al reiniciar ViewModel: restaura paciente activo o entra a `NO_ACTIVE_PATIENT`.
 * 16. Fallo de cifrado en escritura y corrupción de ficha activa al arranque sin elegir otro paciente.
 * 17. Rechazo estricto sin repositorio Room v4 configurado + validación de `provideFactory` en producción.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CredSharedPatientViewModelSafetyTest {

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

    private fun createMonotonicClock(startEpochMillis: Long = 1_771_000_000_000L): () -> Long {
        val counter = AtomicLong(startEpochMillis)
        return { counter.addAndGet(100L) }
    }

    private fun createInMemoryV4Env(
        cipherProvider: CredEdiCipherProvider = createSeparatedCipherProvider(),
        clock: () -> Long = createMonotonicClock(),
        autosaveDebounceMs: Long = 50L,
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

    private fun firstMandatoryEdiItemId(state: CredEdiUiState): String {
        val groupSpec = EdiOfficialCatalog.getGroup(state.ediEngineState.activeGroupNumber)
        return groupSpec.areaItems.values.flatten().first().uniqueId
    }

    private fun firstApplicableHuancaHitoId(state: CredEdiUiState): String {
        val pauta = HuancaOfficialCatalog.selectPautaForState(state).pautaOficial
            ?: HuancaOfficialCatalog.allMilestones.first().edadColumna
        return HuancaOfficialCatalog.allMilestones.first { it.edadColumna == pauta }.idInterno
    }

    // -------------------------------------------------------------------------
    // CASO 1: Registro nuevo compartido disponible en Calculadora, EDI y Huanca
    // -------------------------------------------------------------------------
    @Test
    fun `caso01 registro compartido sincroniza ficha maestra en Calculadora EDI y Huanca`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            assertEquals(SharedActivePatientStatus.NO_ACTIVE_PATIENT, vm.uiState.value.sharedActivePatientStatus)
            assertNull(vm.uiState.value.activePatientMaster)
            assertNull(vm.uiState.value.patientIdentification.patientSubjectUuid)

            val res = vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Mateo Alonso",
                    lastNames = "Quispe Rojas",
                    dni = "74125896",
                    fechaNacimiento = "15/06/2025",
                    sexo = SexoBiologico.NINO,
                    esPrematuro = true,
                    egSemanas = 34,
                    egDias = 3,
                    ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_PRETERM,
                    ediEgRegistrada = true,
                    activateImmediately = true
                )
            )
            assertTrue("Registro compartido debe confirmarse en Room v4", res is SharedPatientUiOperationResult.Success)
            val created = (res as SharedPatientUiOperationResult.Success).patient

            val ui = vm.uiState.value
            assertEquals(SharedActivePatientStatus.ACTIVE, ui.sharedActivePatientStatus)
            assertEquals(created.patientSubjectUuid, ui.activePatientMaster?.patientSubjectUuid)
            assertEquals(created.patientSubjectUuid, ui.patientIdentification.patientSubjectUuid)
            assertEquals("Mateo Alonso", ui.patientIdentification.firstNames)
            assertEquals("Quispe Rojas", ui.patientIdentification.lastNames)
            assertEquals("74125896", ui.patientIdentification.dniTrimmed)
            assertEquals("15/06/2025", ui.fechaNacimiento)
            assertEquals(SexoBiologico.NINO, ui.sexo)
            assertTrue(ui.esPrematuro)
            assertEquals(34, ui.egSemanas)
            assertEquals(3, ui.egDias)
            assertTrue(ui.ediEgRegistrada)
            assertEquals(EdiBirthMaturityCondition.CONFIRMED_PRETERM, ui.ediBirthMaturityCondition)

            // Navegar a los 3 módulos conserva exactamente la misma identidad compartida
            vm.selectTab(AppTab.CALCULADORA)
            assertEquals(created.patientSubjectUuid, vm.uiState.value.patientIdentification.patientSubjectUuid)
            vm.selectTab(AppTab.EDI)
            assertEquals("Mateo Alonso Quispe Rojas", vm.uiState.value.patientIdentification.fullNameTrimmed)
            vm.selectTab(AppTab.HUANCA_TEST)
            assertEquals("74125896", vm.uiState.value.patientIdentification.dniTrimmed)

            val loaded = vm.getSharedPatientMasterByUuidSuspend(created.patientSubjectUuid)
            assertTrue(loaded is PatientMasterLoadResult.Found)
            assertEquals("Mateo Alonso", (loaded as PatientMasterLoadResult.Found).patient.firstNames)
            assertTrue(repo.getActivePatientMaster() is ActivePatientLookupResult.Active)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 2: DNI con ceros a la izquierda + validación exacta de 8 dígitos
    // -------------------------------------------------------------------------
    @Test
    fun `caso02 dni con ceros a la izquierda preservado y validacion estricta de 8 digitos`() = runBlocking {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            val invalidShort = vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Camila",
                    lastNames = "Paredes",
                    dni = "0045128",
                    fechaNacimiento = "10/04/2025",
                    sexo = SexoBiologico.NINA
                )
            )
            assertTrue(invalidShort is SharedPatientUiOperationResult.ValidationError)
            assertNull(vm.uiState.value.activePatientMaster)

            val invalidAlpha = vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Camila",
                    lastNames = "Paredes",
                    dni = "0045ABCD",
                    fechaNacimiento = "10/04/2025",
                    sexo = SexoBiologico.NINA
                )
            )
            assertTrue(invalidAlpha is SharedPatientUiOperationResult.ValidationError)

            val validZeroLead = vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Camila",
                    lastNames = "Paredes",
                    dni = "00451289",
                    fechaNacimiento = "10/04/2025",
                    sexo = SexoBiologico.NINA
                )
            )
            assertTrue(validZeroLead is SharedPatientUiOperationResult.Success)
            val created = (validZeroLead as SharedPatientUiOperationResult.Success).patient
            assertEquals("00451289", created.dni)
            assertEquals("00451289", vm.uiState.value.patientIdentification.dniTrimmed)

            val lookup = vm.findSharedPatientByExactDniSuspend("00451289")
            assertTrue(lookup is PatientDniMatchResult.Matched)
            assertEquals(created.patientSubjectUuid, (lookup as PatientDniMatchResult.Matched).patient.patientSubjectUuid)
            assertEquals("00451289", lookup.patient.dni)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 3: Registro sin DNI + registro posterior de DNI conservando UUID
    // -------------------------------------------------------------------------
    @Test
    fun `caso03 registro sin dni y asignacion posterior conserva patientSubjectUuid e historial`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val createRes = vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Valeria",
                    lastNames = "Mendoza",
                    dni = "",
                    fechaNacimiento = "01/05/2025",
                    sexo = SexoBiologico.NINA
                )
            )
            val created = (createRes as SharedPatientUiOperationResult.Success).patient
            assertEquals("", created.dni)

            vm.updateFechaEvaluacion("01/11/2025")
            vm.recordEdiCurrentItemResponse(firstMandatoryEdiItemId(vm.uiState.value), EdiItemResponse.YES)
            val savedEdi = vm.saveCurrentEvaluationManuallySuspend()
            assertTrue(savedEdi is SaveEvaluationResult.Success)

            val posteriorRes = vm.registerPosteriorDniForActivePatientSuspend(
                newDniRaw = "00991122"
            )
            assertTrue(posteriorRes is SharedPatientUiOperationResult.Success)
            val updated = (posteriorRes as SharedPatientUiOperationResult.Success).patient
            assertEquals(created.patientSubjectUuid, updated.patientSubjectUuid)
            assertEquals("00991122", updated.dni)
            assertEquals("00991122", vm.uiState.value.patientIdentification.dniTrimmed)
            assertEquals(created.patientSubjectUuid, vm.uiState.value.patientIdentification.patientSubjectUuid)
            assertEquals(1, vm.uiState.value.filteredPatientEdiHistory.size)

            val byDni = repo.findPatientMasterByExactDni("00991122")
            assertTrue(byDni is PatientDniMatchResult.Matched)
            assertEquals(created.patientSubjectUuid, (byDni as PatientDniMatchResult.Matched).patient.patientSubjectUuid)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 4: Corrección atómica de DNI del mismo paciente con nota obligatoria
    // -------------------------------------------------------------------------
    @Test
    fun `caso04 correccion atomica de dni requiere nota conserva subjectUuid y mantiene auditoria`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val created = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Lucas",
                    lastNames = "Vargas",
                    dni = "70112233",
                    fechaNacimiento = "12/03/2025",
                    sexo = SexoBiologico.NINO
                )
            ) as SharedPatientUiOperationResult.Success).patient

            val emptyNoteRes = vm.correctDniForActivePatientSuspend(
                correctedDniRaw = "70112234",
                correctionNote = "   "
            )
            assertTrue(emptyNoteRes is SharedPatientUiOperationResult.ValidationError)
            assertEquals("70112233", vm.uiState.value.patientIdentification.dniTrimmed)

            val okRes = vm.correctDniForActivePatientSuspend(
                correctedDniRaw = "70112234",
                correctionNote = "Error tipográfico verificado contra DNI físico"
            )
            assertTrue(okRes is SharedPatientUiOperationResult.Success)
            val updated = (okRes as SharedPatientUiOperationResult.Success).patient
            assertEquals(created.patientSubjectUuid, updated.patientSubjectUuid)
            assertEquals("70112234", updated.dni)
            assertEquals("70112234", vm.uiState.value.patientIdentification.dniTrimmed)

            val links = repo.listIdentityLinksForSubject(created.patientSubjectUuid, includeRevoked = true)
            val dniLinks = links.filter { it.linkedIdentityType == PatientIdentityLinkType.DOCUMENT_DNI }
            assertEquals(1, dniLinks.count { it.linkStatus == PatientIdentityLinkStatus.ACTIVE })
            assertEquals(1, dniLinks.count { it.linkStatus == PatientIdentityLinkStatus.REVOKED_BY_CORRECTION })
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 5: DNI duplicado perteneciente a otro paciente sin exponer DNI en claro
    // -------------------------------------------------------------------------
    @Test
    fun `caso05 rechazo de dni duplicado conserva identidad previa y no expone dni en claro`() = runBlocking {
        val (db, _, vm) = createInMemoryV4Env()
        try {
            val rawDniA = "76543210"
            val patientA = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Sofía",
                    lastNames = "Díaz",
                    dni = rawDniA,
                    fechaNacimiento = "05/02/2025",
                    sexo = SexoBiologico.NINA
                )
            ) as SharedPatientUiOperationResult.Success).patient

            // Intento 1: crear nuevo paciente con el mismo DNI
            val dupCreate = vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Otro",
                    lastNames = "Paciente",
                    dni = rawDniA,
                    fechaNacimiento = "08/08/2025",
                    sexo = SexoBiologico.NINO
                )
            )
            assertTrue(dupCreate is SharedPatientUiOperationResult.ConflictDniAssignedToAnotherPatient)
            val conflict1 = dupCreate as SharedPatientUiOperationResult.ConflictDniAssignedToAnotherPatient
            assertFalse("No debe exponer DNI en claro", conflict1.message.contains(rawDniA))
            assertFalse(
                "Estado UI no debe exponer DNI en claro",
                vm.uiState.value.sharedPatientLastErrorOrConflictMessage.orEmpty().contains(rawDniA)
            )
            assertEquals(patientA.patientSubjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)

            // Intento 2: crear paciente B sin DNI y tratar de asignarle el DNI de A
            val patientB = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Diego",
                    lastNames = "Salazar",
                    dni = "",
                    fechaNacimiento = "20/07/2025",
                    sexo = SexoBiologico.NINO,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            val dupPosterior = vm.registerPosteriorDniForActivePatientSuspend(rawDniA)
            assertTrue(dupPosterior is SharedPatientUiOperationResult.ConflictDniAssignedToAnotherPatient)
            val conflict2 = dupPosterior as SharedPatientUiOperationResult.ConflictDniAssignedToAnotherPatient
            assertFalse(conflict2.message.contains(rawDniA))
            assertEquals(patientB.patientSubjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertEquals("", vm.uiState.value.patientIdentification.dniTrimmed)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 6: Cambio seguro A -> B con EDI abierto: Guardar borrador y cambiar
    // -------------------------------------------------------------------------
    @Test
    fun `caso06 cambio seguro A a B con EDI abierto guarda borrador antes de activar a B`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val patientA = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Ana",
                    lastNames = "Ramos",
                    dni = "71000001",
                    fechaNacimiento = "10/01/2025",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            val patientB = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Bruno",
                    lastNames = "Flores",
                    dni = "71000002",
                    fechaNacimiento = "15/05/2024",
                    sexo = SexoBiologico.NINO,
                    activateImmediately = false
                )
            ) as SharedPatientUiOperationResult.Success).patient

            vm.updateFechaEvaluacion("10/11/2025")
            vm.recordEdiCurrentItemResponse(firstMandatoryEdiItemId(vm.uiState.value), EdiItemResponse.YES)

            val switchReq = vm.requestSwitchActivePatientSuspend(patientB.patientSubjectUuid)
            assertTrue(switchReq is SharedPatientUiOperationResult.RequiresSwitchConfirmation)
            val pending = (switchReq as SharedPatientUiOperationResult.RequiresSwitchConfirmation).confirmation
            assertTrue(pending.unsavedWork.hasOpenEdiDraft)
            assertEquals(patientA.patientSubjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertEquals(
                patientA.patientSubjectUuid,
                (repo.getActivePatientMaster() as ActivePatientLookupResult.Active).patient.patientSubjectUuid
            )

            val resolved = vm.resolvePendingPatientSwitchSuspend(PatientSwitchResolutionDecision.SAVE_DRAFT_AND_SWITCH)
            assertTrue(resolved is SharedPatientUiOperationResult.Success)
            assertEquals(patientB.patientSubjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertEquals("Bruno", vm.uiState.value.patientIdentification.firstNames)
            assertEquals(0, vm.uiState.value.ediEngineState.activeSession.answeredCurrentCount)
            assertNull(vm.uiState.value.pendingPatientSwitchConfirmation)

            // Verificar que el borrador EDI de A quedó persistido en Room y asociado SOLO a A
            val historyA = repo.listFilteredEdiHistoryForPatient(patientA.patientSubjectUuid)
            val historyB = repo.listFilteredEdiHistoryForPatient(patientB.patientSubjectUuid)
            assertEquals(1, historyA.patientEvaluations.size)
            assertEquals(0, historyB.patientEvaluations.size)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 7: Cambio A -> B con Huanca borrador + antropometría sin guardar: Descartar y cambiar
    // -------------------------------------------------------------------------
    @Test
    fun `caso07 cambio A a B con Huanca borrador y antropometria sin guardar permite descartar sin contaminar B`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env(autosaveDebounceMs = 5_000L)
        try {
            val patientA = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Carla",
                    lastNames = "Suárez",
                    dni = "72000001",
                    fechaNacimiento = "15/04/2025",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            val patientB = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Daniel",
                    lastNames = "Torres",
                    dni = "72000002",
                    fechaNacimiento = "20/09/2024",
                    sexo = SexoBiologico.NINO,
                    activateImmediately = false
                )
            ) as SharedPatientUiOperationResult.Success).patient

            vm.updateFechaEvaluacion("15/10/2025")
            vm.updatePesoInput("7.85")
            vm.updateHuancaInitialQuestionPreocupacion(HuancaBinaryAnswer.SI)

            val switchReq = vm.requestSwitchActivePatientSuspend(patientB.patientSubjectUuid)
            assertTrue(switchReq is SharedPatientUiOperationResult.RequiresSwitchConfirmation)
            val unsaved = (switchReq as SharedPatientUiOperationResult.RequiresSwitchConfirmation).confirmation.unsavedWork
            assertTrue(unsaved.hasOpenHuancaDraft)
            assertTrue(unsaved.hasUnsavedAnthropometry)
            assertEquals(patientA.patientSubjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)

            val discardRes = vm.resolvePendingPatientSwitchSuspend(PatientSwitchResolutionDecision.DISCARD_UNSAVED_AND_SWITCH)
            assertTrue(discardRes is SharedPatientUiOperationResult.Success)
            assertEquals(patientB.patientSubjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertFalse(vm.uiState.value.hasPesoIngresado)
            assertFalse(vm.uiState.value.huancaSessionState.hasAnyRecordedData)
            assertTrue(repo.listSavedHuancaSummariesForPatientMaster(patientA.patientSubjectUuid).isEmpty())
            assertTrue(repo.listSavedHuancaSummariesForPatientMaster(patientB.patientSubjectUuid).isEmpty())
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 8: Cancelación de cambio A -> B mantiene íntegro a A
    // -------------------------------------------------------------------------
    @Test
    fun `caso08 cancelar cambio A a B mantiene activo a A con sus respuestas intactas`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val patientA = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Elena",
                    lastNames = "Cruz",
                    dni = "73000001",
                    fechaNacimiento = "01/03/2025",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            val patientB = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Fabio",
                    lastNames = "León",
                    dni = "73000002",
                    fechaNacimiento = "01/01/2024",
                    sexo = SexoBiologico.NINO,
                    activateImmediately = false
                )
            ) as SharedPatientUiOperationResult.Success).patient

            vm.updateFechaEvaluacion("01/11/2025")
            val itemId = firstMandatoryEdiItemId(vm.uiState.value)
            vm.recordEdiCurrentItemResponse(itemId, EdiItemResponse.NO)
            vm.updateHuancaInitialQuestionPerdidaHabilidades(HuancaBinaryAnswer.SI)

            val switchReq = vm.requestSwitchActivePatientSuspend(patientB.patientSubjectUuid)
            assertTrue(switchReq is SharedPatientUiOperationResult.RequiresSwitchConfirmation)

            val cancelRes = vm.resolvePendingPatientSwitchSuspend(PatientSwitchResolutionDecision.CANCEL)
            assertTrue(cancelRes is SharedPatientUiOperationResult.Success)
            assertNull(vm.uiState.value.pendingPatientSwitchConfirmation)
            assertEquals(patientA.patientSubjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertEquals(
                EdiItemResponse.NO,
                vm.uiState.value.ediEngineState.activeSession.currentGroupResponses[itemId]
            )
            assertEquals(
                HuancaBinaryAnswer.SI,
                vm.uiState.value.huancaSessionState.initialCaregiverQuestions.perdidaHabilidadesPrevias
            )
            assertEquals(
                patientA.patientSubjectUuid,
                (repo.getActivePatientMaster() as ActivePatientLookupResult.Active).patient.patientSubjectUuid
            )
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 9: Condición de carrera de autoguardado tardío de A durante cambio A -> B
    // -------------------------------------------------------------------------
    @Test
    fun `caso09 autoguardado tardio de paciente A no sobrescribe ni contamina a paciente B tras cambio`() = runBlocking {
        val db = CredEdiDatabase.createInMemoryForTesting(context)
        val repo = CredEdiPersistenceRepository.fromDatabase(
            database = db,
            cipherProvider = createSeparatedCipherProvider(),
            clockEpochMillis = createMonotonicClock()
        )
        val vm = CredEdiViewModel(
            persistenceRepository = repo,
            autoRestoreOnInit = true,
            autosaveDebounceMs = 200L,
            ioDispatcher = Dispatchers.IO
        )
        try {
            val patientA = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Gael",
                    lastNames = "Pinto",
                    dni = "74000001",
                    fechaNacimiento = "10/02/2025",
                    sexo = SexoBiologico.NINO,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            val patientB = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Hana",
                    lastNames = "Vega",
                    dni = "74000002",
                    fechaNacimiento = "10/02/2024",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = false
                )
            ) as SharedPatientUiOperationResult.Success).patient

            // Dispara debounce timers EDI + Huanca para Paciente A
            vm.updateFechaEvaluacion("10/10/2025")
            vm.recordEdiCurrentItemResponse(firstMandatoryEdiItemId(vm.uiState.value), EdiItemResponse.YES)
            vm.updateHuancaInitialQuestionPreocupacion(HuancaBinaryAnswer.SI)

            // Solicitar cambio inmediato antes de que venza el debounce de 200ms y descartar
            val req = vm.requestSwitchActivePatientSuspend(patientB.patientSubjectUuid)
            assertTrue(req is SharedPatientUiOperationResult.RequiresSwitchConfirmation)
            val resolved = vm.resolvePendingPatientSwitchSuspend(PatientSwitchResolutionDecision.DISCARD_UNSAVED_AND_SWITCH)
            assertTrue(resolved is SharedPatientUiOperationResult.Success)

            // Esperar más allá del debounce de A para comprobar que ningún job tardío corrompió a B
            delay(400L)

            val uiAfter = vm.uiState.value
            assertEquals(patientB.patientSubjectUuid, uiAfter.activePatientMaster?.patientSubjectUuid)
            assertEquals("Hana", uiAfter.patientIdentification.firstNames)
            assertEquals(0, uiAfter.ediEngineState.activeSession.answeredCurrentCount)
            assertFalse(uiAfter.huancaSessionState.hasAnyRecordedData)
            assertTrue(
                "Ninguna evaluación EDI tardía de A debe asociarse a B",
                repo.listFilteredEdiHistoryForPatient(patientB.patientSubjectUuid).patientEvaluations.isEmpty()
            )
            assertTrue(
                "Ninguna evaluación Huanca tardía de A debe asociarse a B",
                repo.listSavedHuancaSummariesForPatientMaster(patientB.patientSubjectUuid).isEmpty()
            )
            assertEquals(
                patientB.patientSubjectUuid,
                (repo.getActivePatientMaster() as ActivePatientLookupResult.Active).patient.patientSubjectUuid
            )
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 10: Compuerta demográfica centralizada (formulario compartido) sin aplicación silenciosa
    // -------------------------------------------------------------------------
    @Test
    fun `caso10 cambio demografico con respuestas clinicas se retiene y nunca se aplica silenciosamente`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val patient = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Inés",
                    lastNames = "Núñez",
                    dni = "75000001",
                    fechaNacimiento = "15/06/2025", // 4 meses al 15/10/2025
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            vm.updateFechaEvaluacion("15/10/2025")
            val ediItem = firstMandatoryEdiItemId(vm.uiState.value)
            vm.recordEdiCurrentItemResponse(ediItem, EdiItemResponse.YES)
            val huancaHito = firstApplicableHuancaHitoId(vm.uiState.value)
            vm.selectHuancaMilestoneSource(huancaHito, HuancaInformationSource.OBSERVACION_DIRECTA)
            vm.selectHuancaMilestoneRating(huancaHito, HuancaMilestoneRating.SI)

            val proposal = DemographicChangeProposal(
                firstNames = "Inés",
                lastNames = "Núñez",
                fechaNacimiento = "15/10/2023", // Cambia a 24 meses -> cambia grupo EDI y pauta Huanca
                sexo = SexoBiologico.NINA,
                esPrematuro = false,
                egSemanas = 40,
                egDias = 0,
                ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
                ediEgRegistrada = true
            )

            val updateRes = vm.updateSharedPatientGeneralDataSuspend(proposal)
            assertTrue(updateRes is SharedPatientUiOperationResult.RequiresDemographicConfirmation)
            val pending = (updateRes as SharedPatientUiOperationResult.RequiresDemographicConfirmation).confirmation
            assertTrue(DemographicChangeField.FECHA_NACIMIENTO in pending.impact.changedFields)
            assertTrue(pending.impact.ediGroupChanged)
            assertTrue(pending.impact.huancaPautaChanged)
            assertTrue(pending.impact.requiresExplicitConfirmation)

            // Verificar que NI el estado UI NI Room v4 fueron modificados silenciosamente
            assertEquals("15/06/2025", vm.uiState.value.fechaNacimiento)
            assertEquals(EdiItemResponse.YES, vm.uiState.value.ediEngineState.activeSession.currentGroupResponses[ediItem])
            assertTrue(vm.uiState.value.huancaSessionState.hasAnyRecordedData)
            assertNotNull(vm.uiState.value.pendingSharedDemographicChangeConfirmation)
            val masterInRoom = (repo.getPatientMasterBySubjectUuid(patient.patientSubjectUuid) as PatientMasterLoadResult.Found).patient
            assertEquals("15/06/2025", masterInRoom.fechaNacimiento)

            // Cancelar mantiene todo intacto
            val cancelRes = vm.confirmPendingDemographicChangeSuspend(DemographicChangeConfirmationDecision.CANCEL)
            assertTrue(cancelRes is SharedPatientUiOperationResult.Success)
            assertNull(vm.uiState.value.pendingSharedDemographicChangeConfirmation)
            assertEquals("15/06/2025", vm.uiState.value.fechaNacimiento)
            assertEquals(EdiItemResponse.YES, vm.uiState.value.ediEngineState.activeSession.currentGroupResponses[ediItem])
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 11: Compuerta centralizada protege también controles existentes de Calculadora
    // -------------------------------------------------------------------------
    @Test
    fun `caso11 controles de Calculadora pasan por compuerta demografica centralizada y confirman seguro`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val patient = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Jorge",
                    lastNames = "Salas",
                    dni = "76000001",
                    fechaNacimiento = "15/05/2025",
                    sexo = SexoBiologico.NINO,
                    esPrematuro = false,
                    egSemanas = 40,
                    egDias = 0,
                    ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
                    ediEgRegistrada = true,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            vm.updateFechaEvaluacion("15/11/2025") // 6 meses
            vm.updatePesoInput("7.9")
            vm.updateLongitudInput("67.5")
            vm.recordEdiCurrentItemResponse(firstMandatoryEdiItemId(vm.uiState.value), EdiItemResponse.YES)

            // 1. Cambiar sexo desde Calculadora con antropometría registrada -> interceptado por compuerta OMS
            vm.selectSexo(SexoBiologico.NINA)
            assertNotNull(vm.uiState.value.pendingSharedDemographicChangeConfirmation)
            assertEquals("CALCULADORA_SEXO", vm.uiState.value.pendingSharedDemographicChangeConfirmation?.sourceOrigin)
            assertEquals(SexoBiologico.NINO, vm.uiState.value.sexo)
            vm.confirmPendingDemographicChangeSuspend(DemographicChangeConfirmationDecision.CANCEL)

            // 2. Cambiar fecha de nacimiento desde Calculadora con respuestas EDI -> interceptado
            vm.updateFechaNacimiento("15/11/2023")
            assertNotNull(vm.uiState.value.pendingSharedDemographicChangeConfirmation)
            assertEquals("CALCULADORA_FECHA_NACIMIENTO", vm.uiState.value.pendingSharedDemographicChangeConfirmation?.sourceOrigin)
            assertEquals("15/05/2025", vm.uiState.value.fechaNacimiento)
            vm.confirmPendingDemographicChangeSuspend(DemographicChangeConfirmationDecision.CANCEL)

            // 3. Cambiar EG a prematuro extremo (30 sem) desde Calculadora -> altera edad corregida y grupo EDI -> interceptado
            vm.updateEgSemanas(30)
            assertNotNull(vm.uiState.value.pendingSharedDemographicChangeConfirmation)
            assertEquals("CALCULADORA_EG", vm.uiState.value.pendingSharedDemographicChangeConfirmation?.sourceOrigin)
            assertEquals(40, vm.uiState.value.egSemanas)

            // Confirmar cambio explícitamente: actualiza Room v4 y no traslada respuestas incompatibles del grupo previo
            val confirmRes = vm.confirmPendingDemographicChangeSuspend(DemographicChangeConfirmationDecision.CONFIRM_APPLY_CHANGE)
            assertTrue(confirmRes is SharedPatientUiOperationResult.Success)
            assertNull(vm.uiState.value.pendingSharedDemographicChangeConfirmation)
            assertEquals(30, vm.uiState.value.egSemanas)
            assertTrue(vm.uiState.value.esPrematuro)
            val persisted = (repo.getPatientMasterBySubjectUuid(patient.patientSubjectUuid) as PatientMasterLoadResult.Found).patient
            assertEquals(30, persisted.egSemanas)
            assertTrue(persisted.esPrematuro)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 12: Evaluaciones finalizadas históricas permanecen inmutables tras cambio demográfico confirmado
    // -------------------------------------------------------------------------
    @Test
    fun `caso12 evaluaciones finalizadas historicas no se recalculan ni sobrescriben al confirmar cambio demografico`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val patient = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Lucía",
                    lastNames = "Chávez",
                    dni = "77000001",
                    fechaNacimiento = "15/05/2025",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            // Crear y persistir una evaluación EDI COMPLETED y una Huanca COMPLETED_READ_ONLY
            val completedEdiUuid = repo.generateNewEvaluationUuid()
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
                evaluationUuid = completedEdiUuid,
                patientIdentification = patient.toPatientIdentificationData(),
                sexo = SexoBiologico.NINA,
                fechaNacimiento = "15/04/2025",
                fechaEvaluacion = "15/06/2026",
                esPrematuro = false,
                egSemanas = 40,
                egDias = 0,
                ediEgRegistrada = true,
                ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
                ediEngineState = completedEngine
            )
            assertTrue(
                "La evaluación EDI construida debe ser definitiva",
                completedEdiState.ediGlobalEvaluation.isDefinitive
            )
            val savedEdi = repo.saveEvaluation(
                state = completedEdiState,
                requestedStatus = EvaluationPersistenceStatus.COMPLETED,
                markAsActiveDraft = false
            )
            assertTrue(savedEdi is SaveEvaluationResult.Success)
            val ediHashBefore = db.evaluationDao().getByUuid(completedEdiUuid)!!.plaintextSha256

            val completedHuancaUuid = repo.generateNewHuancaEvaluationUuid()
            val huancaState = completedEdiState.copy(
                huancaSessionState = completedEdiState.huancaSessionState.copy(
                    huancaEvaluationUuid = completedHuancaUuid,
                    persistenceStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
                    isReadOnlyConsultationMode = true
                )
            )
            val savedHuanca = repo.saveHuancaEvaluation(
                state = huancaState,
                requestedStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
                markAsActiveDraft = false
            )
            assertTrue(savedHuanca is SaveHuancaEvaluationResult.Success)
            val huancaHashBefore = db.huancaEvaluationDao().getByUuid(completedHuancaUuid)!!.plaintextSha256

            // Confirmar cambio demográfico en la ficha maestra del mismo paciente
            val updateRes = vm.updateSharedPatientGeneralDataSuspend(
                DemographicChangeProposal(
                    firstNames = "Lucía",
                    lastNames = "Chávez",
                    fechaNacimiento = "15/05/2024",
                    sexo = SexoBiologico.NINA,
                    esPrematuro = false,
                    egSemanas = 40,
                    egDias = 0,
                    ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
                    ediEgRegistrada = true
                )
            )
            assertTrue(updateRes is SharedPatientUiOperationResult.Success)

            // Verificar inmutabilidad criptográfica absoluta de ambos registros históricos finalizados
            val ediEntityAfter = db.evaluationDao().getByUuid(completedEdiUuid)!!
            val huancaEntityAfter = db.huancaEvaluationDao().getByUuid(completedHuancaUuid)!!
            assertEquals(ediHashBefore, ediEntityAfter.plaintextSha256)
            assertEquals(EvaluationPersistenceStatus.COMPLETED.name, ediEntityAfter.status)
            assertEquals(huancaHashBefore, huancaEntityAfter.plaintextSha256)
            assertEquals(HuancaPersistenceStatus.COMPLETED_READ_ONLY.name, huancaEntityAfter.status)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 13: Independencia clínica entre módulos y preservación de fechaEvaluacion
    // -------------------------------------------------------------------------
    @Test
    fun `caso13 independencia clinica entre modulos y preservacion de fechaEvaluacion por control`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val patient = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Nicolás",
                    lastNames = "Gómez",
                    dni = "78000001",
                    fechaNacimiento = "10/01/2025",
                    sexo = SexoBiologico.NINO,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            // Entrar a Huanca, EDI y Calculadora sin registrar respuestas -> no crea evaluaciones ficticias
            vm.selectTab(AppTab.HUANCA_TEST)
            vm.selectTab(AppTab.EDI)
            vm.selectTab(AppTab.CALCULADORA)
            assertTrue(repo.listFilteredEdiHistoryForPatient(patient.patientSubjectUuid).patientEvaluations.isEmpty())
            assertTrue(repo.listSavedHuancaSummariesForPatientMaster(patient.patientSubjectUuid).isEmpty())

            // Responder SOLO Huanca Test -> no debe generar evaluación EDI en Room
            vm.selectTab(AppTab.HUANCA_TEST)
            vm.updateHuancaInitialQuestionPreocupacion(HuancaBinaryAnswer.NO)
            assertTrue(vm.saveCurrentHuancaEvaluationManuallySuspend() is SaveHuancaEvaluationResult.Success)
            assertEquals(1, repo.listSavedHuancaSummariesForPatientMaster(patient.patientSubjectUuid).size)
            assertEquals(0, repo.listFilteredEdiHistoryForPatient(patient.patientSubjectUuid).patientEvaluations.size)
            assertEquals(0, vm.uiState.value.ediEngineState.activeSession.answeredCurrentCount)

            // Establecer fecha de evaluación histórica específica en un control EDI y cambiar entre pestañas
            val historicalDate = "15/09/2025"
            vm.selectTab(AppTab.EDI)
            vm.updateFechaEvaluacion(historicalDate)
            vm.recordEdiCurrentItemResponse(firstMandatoryEdiItemId(vm.uiState.value), EdiItemResponse.YES)
            assertTrue(vm.saveCurrentEvaluationManuallySuspend() is SaveEvaluationResult.Success)

            vm.selectTab(AppTab.CALCULADORA)
            vm.selectTab(AppTab.HUANCA_TEST)
            vm.selectTab(AppTab.EDI)
            assertEquals(historicalDate, vm.uiState.value.fechaEvaluacion)

            // Reiniciar ViewModel -> la evaluación recuperada conserva su propia fechaEvaluacion histórica
            val restartedVm = CredEdiViewModel(
                persistenceRepository = repo,
                autoRestoreOnInit = true,
                autosaveDebounceMs = 50L,
                ioDispatcher = Dispatchers.Unconfined
            )
            assertEquals(historicalDate, restartedVm.uiState.value.fechaEvaluacion)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 14: Historiales filtrados estrictamente por paciente y sin auto-vincular legados
    // -------------------------------------------------------------------------
    @Test
    fun `caso14 historiales EDI y Huanca aislados por paciente sin autovincular legados`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            // Insertar un control legado sin patientSubjectUuid ni DNI (Room v2/v3 legacy)
            val legacyEvalUuid = repo.generateNewEvaluationUuid()
            val legacyState = CredEdiUiState(
                evaluationUuid = legacyEvalUuid,
                patientIdentification = PatientIdentificationData(
                    patientIdentifierOrAlias = "Antiguo Paciente Legado",
                    clinicalRecordCode = "",
                    patientSubjectUuid = null
                ),
                fechaNacimiento = "01/01/2024",
                fechaEvaluacion = "01/01/2025"
            )
            assertTrue(repo.saveEvaluation(legacyState, markAsActiveDraft = false) is SaveEvaluationResult.Success)

            // Paciente A con 1 EDI y 1 Huanca
            val patientA = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Óscar",
                    lastNames = "Pérez",
                    dni = "79000001",
                    fechaNacimiento = "10/03/2025",
                    sexo = SexoBiologico.NINO,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient
            vm.updateFechaEvaluacion("10/10/2025")
            vm.recordEdiCurrentItemResponse(firstMandatoryEdiItemId(vm.uiState.value), EdiItemResponse.YES)
            assertTrue(vm.saveCurrentEvaluationManuallySuspend() is SaveEvaluationResult.Success)
            val evalUuidA = vm.uiState.value.evaluationUuid
            vm.updateHuancaInitialQuestionPreocupacion(HuancaBinaryAnswer.NO)
            assertTrue(vm.saveCurrentHuancaEvaluationManuallySuspend() is SaveHuancaEvaluationResult.Success)
            val huancaUuidA = vm.uiState.value.huancaSessionState.huancaEvaluationUuid

            // Paciente B con 1 EDI y 1 Huanca propios
            val patientB = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Paula",
                    lastNames = "Quispe",
                    dni = "79000002",
                    fechaNacimiento = "15/02/2025",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient
            vm.updateFechaEvaluacion("15/10/2025")
            vm.recordEdiCurrentItemResponse(firstMandatoryEdiItemId(vm.uiState.value), EdiItemResponse.NO)
            assertTrue(vm.saveCurrentEvaluationManuallySuspend() is SaveEvaluationResult.Success)
            val evalUuidB = vm.uiState.value.evaluationUuid
            vm.updateHuancaInitialQuestionProblemas(HuancaBinaryAnswer.SI)
            assertTrue(vm.saveCurrentHuancaEvaluationManuallySuspend() is SaveHuancaEvaluationResult.Success)
            val huancaUuidB = vm.uiState.value.huancaSessionState.huancaEvaluationUuid

            // Con B activo: solo ve B y reporta 1 legado sin auto-vincular
            assertEquals(listOf(evalUuidB), vm.uiState.value.filteredPatientEdiHistory.map { it.evaluationUuid })
            assertEquals(listOf(huancaUuidB), vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.map { it.huancaEvaluationUuid })
            assertEquals(1, vm.uiState.value.unlinkedLegacyEdiEvaluationsCount)

            // Cambiar a A (guardando B) -> solo ve A, cero registros de B, y legado sigue separado
            val req = vm.requestSwitchActivePatientSuspend(patientA.patientSubjectUuid)
            if (req is SharedPatientUiOperationResult.RequiresSwitchConfirmation) {
                assertTrue(
                    vm.resolvePendingPatientSwitchSuspend(PatientSwitchResolutionDecision.SAVE_DRAFT_AND_SWITCH)
                        is SharedPatientUiOperationResult.Success
                )
            }
            assertEquals(listOf(evalUuidA), vm.uiState.value.filteredPatientEdiHistory.map { it.evaluationUuid })
            assertEquals(listOf(huancaUuidA), vm.uiState.value.huancaSessionState.savedPatientHuancaHistory.map { it.huancaEvaluationUuid })
            assertEquals(1, vm.uiState.value.unlinkedLegacyEdiEvaluationsCount)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 15: Recuperación al reiniciar ViewModel (ACTIVE y NO_ACTIVE_PATIENT)
    // -------------------------------------------------------------------------
    @Test
    fun `caso15 reinicio restaura paciente activo o permanece en NO_ACTIVE_PATIENT sin inventar uuid`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env()
        try {
            val patient = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Renata",
                    lastNames = "Silva",
                    dni = "80000001",
                    fechaNacimiento = "20/04/2025",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            // Reinicio 1: debe restaurar exactamente a Renata como ACTIVE
            val vmRestartedActive = CredEdiViewModel(
                persistenceRepository = repo,
                autoRestoreOnInit = true,
                autosaveDebounceMs = 50L,
                ioDispatcher = Dispatchers.Unconfined
            )
            assertEquals(SharedActivePatientStatus.ACTIVE, vmRestartedActive.uiState.value.sharedActivePatientStatus)
            assertEquals(patient.patientSubjectUuid, vmRestartedActive.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertEquals("Renata", vmRestartedActive.uiState.value.patientIdentification.firstNames)
            assertEquals("80000001", vmRestartedActive.uiState.value.patientIdentification.dniTrimmed)

            // Limpiar selección activa -> estado explícito NO_ACTIVE_PATIENT
            val cleared = vmRestartedActive.clearActivePatientMasterSelectionSuspend()
            assertTrue(cleared is SharedPatientUiOperationResult.ClearedToNoActivePatient)
            assertEquals(SharedActivePatientStatus.NO_ACTIVE_PATIENT, vmRestartedActive.uiState.value.sharedActivePatientStatus)
            assertNull(vmRestartedActive.uiState.value.activePatientMaster)
            assertNull(vmRestartedActive.uiState.value.patientIdentification.patientSubjectUuid)

            // Reinicio 2: sin paciente activo en SQLite, arranca en NO_ACTIVE_PATIENT sin fabricar UUID
            val vmRestartedNone = CredEdiViewModel(
                persistenceRepository = repo,
                autoRestoreOnInit = true,
                autosaveDebounceMs = 50L,
                ioDispatcher = Dispatchers.Unconfined
            )
            assertEquals(SharedActivePatientStatus.NO_ACTIVE_PATIENT, vmRestartedNone.uiState.value.sharedActivePatientStatus)
            assertNull(vmRestartedNone.uiState.value.activePatientMaster)
            assertNull(vmRestartedNone.uiState.value.patientIdentification.patientSubjectUuid)
            assertEquals(1, vmRestartedNone.uiState.value.registeredPatientMasters.size)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 16: Fallo de cifrado en escritura y corrupción de ficha activa al arranque
    // -------------------------------------------------------------------------
    @Test
    fun `caso16 fallo de cifrado y corrupcion de ficha activa rechazan sin corromper ni elegir otro paciente`() = runBlocking {
        val baseCipher = createSeparatedCipherProvider()
        val failEncrypt = AtomicBoolean(false)
        val toggleableCipher = object : CredEdiCipherProvider {
            override fun encrypt(plaintext: ByteArray, associatedData: ByteArray?): String {
                if (failEncrypt.get()) {
                    throw GeneralSecurityException("Fallo simulado KeyStore AES-GCM para 81112222")
                }
                return baseCipher.encrypt(plaintext, associatedData)
            }

            override fun decrypt(ciphertextPayload: String, associatedData: ByteArray?): ByteArray =
                baseCipher.decrypt(ciphertextPayload, associatedData)

            override fun computePatientIdentityHmac(canonicalPatientIdentity: String): String =
                baseCipher.computePatientIdentityHmac(canonicalPatientIdentity)
        }

        val (db, repo, vm) = createInMemoryV4Env(cipherProvider = toggleableCipher)
        try {
            val patientA = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Thiago",
                    lastNames = "Morales",
                    dni = "81000001",
                    fechaNacimiento = "12/06/2025",
                    sexo = SexoBiologico.NINO,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            val patientB = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Valentina",
                    lastNames = "Ríos",
                    dni = "81000002",
                    fechaNacimiento = "12/06/2024",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = false
                )
            ) as SharedPatientUiOperationResult.Success).patient

            // Subcaso A: fallo criptográfico durante creación rechaza sin mutar paciente activo ni filtrar DNI
            failEncrypt.set(true)
            val failedCreate = vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Fallido",
                    lastNames = "Cripto",
                    dni = "81112222",
                    fechaNacimiento = "01/07/2025",
                    sexo = SexoBiologico.NINO
                )
            )
            assertTrue(failedCreate is SharedPatientUiOperationResult.Failure)
            val errMsg = (failedCreate as SharedPatientUiOperationResult.Failure).reason
            assertFalse("Error cifrado no debe filtrar DNI en claro", errMsg.contains("81112222"))
            assertEquals(patientA.patientSubjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertEquals("Thiago", vm.uiState.value.patientIdentification.firstNames)
            failEncrypt.set(false)

            // Subcaso B: corromper SHA-256 del paciente activo A estando B sano -> arranque entra a CORRUPTED_OR_UNAVAILABLE y NO elige a B
            val entityA = db.patientDao().getBySubjectUuid(patientA.patientSubjectUuid)!!
            db.patientDao().updateStrict(entityA.copy(plaintextSha256 = "0".repeat(64)))

            val vmCorrupted = CredEdiViewModel(
                persistenceRepository = repo,
                autoRestoreOnInit = true,
                autosaveDebounceMs = 50L,
                ioDispatcher = Dispatchers.Unconfined
            )
            assertEquals(SharedActivePatientStatus.CORRUPTED_OR_UNAVAILABLE, vmCorrupted.uiState.value.sharedActivePatientStatus)
            assertNull(vmCorrupted.uiState.value.activePatientMaster)
            assertNotEquals(patientB.patientSubjectUuid, vmCorrupted.uiState.value.patientIdentification.patientSubjectUuid)
            assertNotNull(vmCorrupted.uiState.value.sharedPatientLastErrorOrConflictMessage)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // CASO 17: Rechazo sin repositorio Room v4 configurado + validación de provideFactory
    // -------------------------------------------------------------------------
    @Test
    fun `caso17 rechaza operaciones sin repositorio Room v4 y provideFactory conecta soporte maestro real`() = runBlocking {
        // 1. ViewModel sin repositorio (null)
        val vmNoRepo = CredEdiViewModel(
            persistenceRepository = null,
            autoRestoreOnInit = false,
            ioDispatcher = Dispatchers.Unconfined
        )
        val noRepoCreate = vmNoRepo.registerNewSharedPatientMasterSuspend(
            CreatePatientMasterRequest(
                firstNames = "Sin",
                lastNames = "Repo",
                fechaNacimiento = "01/01/2025",
                sexo = SexoBiologico.NINO
            )
        )
        assertTrue(noRepoCreate is SharedPatientUiOperationResult.RepositoryNotConfigured)
        assertNull(vmNoRepo.uiState.value.activePatientMaster)

        // 2. ViewModel con repositorio Room v2/v3 SIN patientDao ni roomDatabase (hasPatientMasterSupport == false)
        val dbPartial = CredEdiDatabase.createInMemoryForTesting(context)
        try {
            val partialRepo = CredEdiPersistenceRepository(
                evaluationDao = dbPartial.evaluationDao(),
                cipherProvider = createSeparatedCipherProvider(),
                huancaEvaluationDao = dbPartial.huancaEvaluationDao(),
                patientIdentityLinkDao = dbPartial.patientIdentityLinkDao()
            )
            assertFalse(partialRepo.hasPatientMasterSupport)
            val vmPartial = CredEdiViewModel(
                persistenceRepository = partialRepo,
                autoRestoreOnInit = false,
                ioDispatcher = Dispatchers.Unconfined
            )
            val partialRes = vmPartial.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Parcial",
                    lastNames = "Repo",
                    fechaNacimiento = "01/01/2025",
                    sexo = SexoBiologico.NINA
                )
            )
            assertTrue(partialRes is SharedPatientUiOperationResult.RepositoryNotConfigured)
            assertTrue(
                vmPartial.requestSwitchActivePatientSuspend("SUBJ_00000000-0000-4000-8000-000000000001")
                    is SharedPatientUiOperationResult.RepositoryNotConfigured
            )
        } finally {
            dbPartial.close()
        }

        // 3. Validar CredEdiViewModel.provideFactory(context) — cableado de producción con Room v4
        val factory = CredEdiViewModel.provideFactory(
            context = context,
            autoRestoreOnInit = false,
            autosaveDebounceMs = 50L
        )
        val prodVm = factory.create(CredEdiViewModel::class.java)
        val prodResult = prodVm.registerNewSharedPatientMasterSuspend(
            CreatePatientMasterRequest(
                firstNames = "Verificación",
                lastNames = "Fábrica",
                dni = "",
                fechaNacimiento = "01/06/2025",
                sexo = SexoBiologico.NINA
            ),
            validationContext = SharedPatientValidationContext.GENERAL_SHARED_IDENTIFICATION
        )
        // En Robolectric sin AndroidKeyStore real podría fallar el KeyStore al cifrar,
        // pero JAMÁS debe retornar RepositoryNotConfigured: prueba que fromDatabase() quedó cableado.
        assertFalse(
            "provideFactory debe construir CredEdiPersistenceRepository.fromDatabase con hasPatientMasterSupport == true",
            prodResult is SharedPatientUiOperationResult.RepositoryNotConfigured
        )
    }

    @Test
    fun `caso22 cambio de paciente carga automaticamente ultima evaluacion antropometrica por fecha y limpia si no tiene registros`() = runBlocking {
        val (db, repo, vm) = createInMemoryV4Env(autosaveDebounceMs = 5_000L)
        try {
            // Paciente A: lactante (<= 36m) con evaluación previa (Peso, Talla, PC)
            val patientA = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Lucía",
                    lastNames = "Paredes",
                    dni = "74000001",
                    fechaNacimiento = "15/06/2024",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = true
                )
            ) as SharedPatientUiOperationResult.Success).patient

            // Guardar evaluación MÁS RECIENTE primero (15/06/2026) con peso 12.40
            vm.updateFechaEvaluacion("15/06/2026")
            vm.updatePesoInput("12.40")
            vm.updateLongitudInput("86.5")
            vm.updatePerimetroCefalicoInput("47.8")
            assertTrue(vm.saveCurrentEvaluationManuallySuspend() is SaveEvaluationResult.Success)

            // Crear evaluación con fecha ANTERIOR (10/01/2026) guardada DESPUÉS (mayor updatedAt)
            val olderRes = vm.startNewCredControlForSamePatientSuspend()
            assertTrue(olderRes is NewEvaluationCreationResult.Success)
            vm.updateFechaEvaluacion("10/01/2026")
            vm.updatePesoInput("10.90")
            vm.updateLongitudInput("81.0")
            vm.updatePerimetroCefalicoInput("46.0")
            assertTrue(vm.saveCurrentEvaluationManuallySuspend() is SaveEvaluationResult.Success)

            // Paciente B: escolar (8 años, >= 60m) con Peso, Talla y PAb guardados vía saveAndContinueToCurvas
            val patientB = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Mateo",
                    lastNames = "Rojas",
                    dni = "74000002",
                    fechaNacimiento = "15/06/2018",
                    sexo = SexoBiologico.NINO,
                    activateImmediately = false
                )
            ) as SharedPatientUiOperationResult.Success).patient

            // Paciente C: sin ninguna evaluación guardada
            val patientC = (vm.registerNewSharedPatientMasterSuspend(
                CreatePatientMasterRequest(
                    firstNames = "Camila",
                    lastNames = "Vega",
                    dni = "74000003",
                    fechaNacimiento = "10/03/2022",
                    sexo = SexoBiologico.NINA,
                    activateImmediately = false
                )
            ) as SharedPatientUiOperationResult.Success).patient

            // Cambiar A -> B (sin datos aún): limpia campos y fecha de evaluación al día actual
            val switchToBEmpty = vm.requestSwitchActivePatientSuspend(patientB.patientSubjectUuid)
            assertTrue(switchToBEmpty is SharedPatientUiOperationResult.Success)
            assertEquals(patientB.patientSubjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertEquals("", vm.uiState.value.pesoInput)
            assertEquals("", vm.uiState.value.longitudInput)
            assertEquals("", vm.uiState.value.perimetroCefalicoInput)
            assertEquals("", vm.uiState.value.perimetroAbdominalInput)
            assertEquals(ClinicalAgeCalculator.todayFormatted(), vm.uiState.value.fechaEvaluacion)

            // Registrar mediciones de B y guardar usando saveAndContinueToCurvas()
            vm.updateFechaEvaluacion("15/06/2026")
            vm.updatePesoInput("27.5")
            vm.updateLongitudInput("128.0")
            vm.updatePerimetroAbdominalInput("65.5")
            vm.saveAndContinueToCurvas()
            vm.awaitPendingAutosave()
            assertEquals(AppTab.CURVAS_OMS, vm.uiState.value.currentTab)
            assertEquals(CurvaIndicador.IMCE, vm.uiState.value.selectedIndicador)

            // Cambiar B -> C (C no tiene mediciones guardadas): debe quedar en blanco
            vm.selectTab(AppTab.CALCULADORA)
            val switchToC = vm.requestSwitchActivePatientSuspend(patientC.patientSubjectUuid)
            assertTrue(switchToC is SharedPatientUiOperationResult.Success)
            assertEquals(patientC.patientSubjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertEquals("", vm.uiState.value.pesoInput)
            assertEquals("", vm.uiState.value.longitudInput)
            assertEquals("", vm.uiState.value.perimetroCefalicoInput)
            assertEquals("", vm.uiState.value.perimetroAbdominalInput)
            assertEquals(ClinicalAgeCalculator.todayFormatted(), vm.uiState.value.fechaEvaluacion)
            assertEquals(AppTab.CALCULADORA, vm.uiState.value.currentTab)

            // Cambiar C -> A: debe recuperar la evaluación de fecha MÁS RECIENTE (15/06/2026, NO 10/01/2026)
            val switchToA = vm.requestSwitchActivePatientSuspend(patientA.patientSubjectUuid)
            assertTrue(switchToA is SharedPatientUiOperationResult.Success)
            assertEquals(patientA.patientSubjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertEquals("15/06/2026", vm.uiState.value.fechaEvaluacion)
            assertEquals("12.40", vm.uiState.value.pesoInput)
            assertEquals("86.5", vm.uiState.value.longitudInput)
            assertEquals("47.8", vm.uiState.value.perimetroCefalicoInput)
            assertEquals(24, vm.uiState.value.edadCronologicaMeses)
            assertTrue(vm.uiState.value.evalPE.isReferenceAvailable)
            assertEquals(AppTab.CALCULADORA, vm.uiState.value.currentTab)

            // Cambiar A -> B: debe recuperar las mediciones de B (27.5, 128.0, 65.5) y recalcular IMC/E OMS 2007
            val switchToBReload = vm.requestSwitchActivePatientSuspend(patientB.patientSubjectUuid)
            assertTrue(switchToBReload is SharedPatientUiOperationResult.Success)
            assertEquals(patientB.patientSubjectUuid, vm.uiState.value.activePatientMaster?.patientSubjectUuid)
            assertEquals("15/06/2026", vm.uiState.value.fechaEvaluacion)
            assertEquals("27.5", vm.uiState.value.pesoInput)
            assertEquals("128.0", vm.uiState.value.longitudInput)
            assertEquals("65.5", vm.uiState.value.perimetroAbdominalInput)
            assertEquals(96, vm.uiState.value.edadCronologicaMeses)
            assertTrue(vm.uiState.value.evalIMCE.isReferenceAvailable)
            assertEquals(CurvaIndicador.IMCE, vm.uiState.value.selectedIndicador)
            assertEquals(AppTab.CALCULADORA, vm.uiState.value.currentTab)
            assertTrue(repo.listSavedEvaluationSummariesForPatient(patientB.patientSubjectUuid).isNotEmpty())
        } finally {
            db.close()
        }
    }
}
