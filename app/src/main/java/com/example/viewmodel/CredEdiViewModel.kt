package com.example.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.model.AppTab
import com.example.model.AutosaveUiIndicatorState
import com.example.model.ClinicalAgeCalculator
import com.example.model.CredEdiUiState
import com.example.model.CurvaIndicador
import com.example.model.DemographicChangeConfirmationDecision
import com.example.model.DemographicChangeImpactReport
import com.example.model.DemographicChangeProposal
import com.example.model.EdiAgeDiscrepancyResolution
import com.example.model.EdiAreaFallbackEngine
import com.example.model.EdiAxis
import com.example.model.EdiBirthMaturityCondition
import com.example.model.EdiDevArea
import com.example.model.EdiGroupAutoSelectionStatus
import com.example.model.EdiGroupChangeResolutionAction
import com.example.model.EdiGroupFilterCategory
import com.example.model.EdiInternalView
import com.example.model.EdiItemResponse
import com.example.model.EdiOfficialCatalog
import com.example.model.EdiPhase1SessionManager
import com.example.model.FinalizeHuancaEvaluationResult
import com.example.model.HUANCA_UNSAVED_DISCARD_WARNING_MESSAGE
import com.example.model.HuancaBinaryAnswer
import com.example.model.HuancaCaregiverReportReliability
import com.example.model.HuancaClinicalInterpretationEngine
import com.example.model.HuancaClinicalInterpretationResult
import com.example.model.HuancaEvaluationSessionState
import com.example.model.HuancaInformationSource
import com.example.model.HuancaMilestoneEvaluationRecord
import com.example.model.HuancaMilestoneRating
import com.example.model.HuancaOfficialCatalog
import com.example.model.HuancaPendingDiscardAction
import com.example.model.HuancaPendingDiscardConfirmation
import com.example.model.HuancaPersistenceStatus
import com.example.model.HuancaProfessionalClinicalDecision
import com.example.model.NewEvaluationCreationResult
import com.example.model.PatientIdentificationData
import com.example.model.PatientIdentityDniChangePrompt
import com.example.model.PatientSubjectIdGenerator
import com.example.model.PatientSwitchResolutionDecision
import com.example.model.PatientSwitchUnsavedWorkSummary
import com.example.model.PendingPatientSwitchConfirmation
import com.example.model.PendingSharedDemographicChangeConfirmation
import com.example.model.SemaforoColor
import com.example.model.SexoBiologico
import com.example.model.SharedActivePatientStatus
import com.example.model.SharedPatientUiOperationResult
import com.example.model.SharedPatientValidationContext
import com.example.persistence.ActivePatientLookupResult
import com.example.persistence.AndroidKeyStoreAesGcmCipherProvider
import com.example.persistence.CreatePatientMasterRequest
import com.example.persistence.CredEdiDatabase
import com.example.persistence.CredEdiPersistenceRepository
import com.example.persistence.HuancaClinicalSnapshotCodec
import com.example.persistence.LoadEvaluationResult
import com.example.persistence.LoadHuancaEvaluationResult
import com.example.persistence.PatientDniMatchResult
import com.example.persistence.PatientIdentityLinkAuditPayload
import com.example.persistence.PatientIdentityLinkOperationResult
import com.example.persistence.PatientIdentityLinkReason
import com.example.persistence.PatientMasterLoadResult
import com.example.persistence.PatientMasterOperationResult
import com.example.persistence.PatientMasterRecord
import com.example.persistence.PatientNameStructureMode
import com.example.persistence.SaveEvaluationResult
import com.example.persistence.SaveHuancaEvaluationResult
import com.example.persistence.SavedEvaluationSummary
import com.example.persistence.UpdatePatientGeneralDataRequest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

class CredEdiViewModel(
    private val persistenceRepository: CredEdiPersistenceRepository? = null,
    private val autoRestoreOnInit: Boolean = true,
    private val autosaveDebounceMs: Long = DEFAULT_AUTOSAVE_DEBOUNCE_MS,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val _uiState = MutableStateFlow(CredEdiUiState())
    val uiState: StateFlow<CredEdiUiState> = _uiState.asStateFlow()

    private val clinicalMutationCounter = AtomicLong(0L)
    private val saveExecutionMutex = Mutex()
    private var autosaveDebounceJob: Job? = null

    private val huancaMutationCounter = AtomicLong(0L)
    private val huancaSaveExecutionMutex = Mutex()
    private var huancaAutosaveDebounceJob: Job? = null

    /** Control de autoguardado debounced y serializado para modificaciones ordinarias de la ficha maestra activa. */
    private val patientMasterMutationCounter = AtomicLong(0L)
    private val patientMasterSaveMutex = Mutex()
    private var patientMasterAutosaveJob: Job? = null

    /** Token monotónico de generación de sesión de paciente para descartar autoguardados tardíos tras cambio A -> B. */
    private val activeSessionGeneration = AtomicLong(0L)
    private val patientSwitchMutex = Mutex()

    private val hasHuancaPersistence: Boolean
        get() = persistenceRepository?.hasHuancaPersistenceSupport == true

    private val hasPatientMasterPersistence: Boolean
        get() = persistenceRepository?.hasPatientMasterSupport == true

    init {
        if (persistenceRepository != null) {
            if (autoRestoreOnInit) {
                restoreActiveDraftOnStartup(persistenceRepository)
            } else {
                val initialHistory = try {
                    runBlocking(ioDispatcher) {
                        persistenceRepository.listSavedEvaluationSummaries()
                    }
                } catch (_: Throwable) {
                    emptyList()
                }
                val initialRegisteredMasters = if (persistenceRepository.hasPatientMasterSupport) {
                    try {
                        runBlocking(ioDispatcher) {
                            persistenceRepository.listRegisteredPatientMasters()
                        }
                    } catch (_: Throwable) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
                _uiState.update { state ->
                    val assignedUuid = if (state.evaluationUuid == "EVAL_DEFAULT_SESSION") {
                        persistenceRepository.generateNewEvaluationUuid()
                    } else {
                        state.evaluationUuid
                    }
                    val assignedSubjectUuid = if (
                        !persistenceRepository.hasPatientMasterSupport &&
                        state.evaluationUuid == "EVAL_DEFAULT_SESSION" &&
                        !state.patientIdentification.hasStableSubjectUuid
                    ) {
                        persistenceRepository.generateNewPatientSubjectUuid()
                    } else {
                        state.patientIdentification.patientSubjectUuid
                    }
                    val huancaHistory = if (persistenceRepository.hasHuancaPersistenceSupport) {
                        try {
                            runBlocking(ioDispatcher) {
                                persistenceRepository.listSavedHuancaSummariesForPatient(
                                    linkedCredEvaluationUuid = assignedUuid,
                                    dniTrimmed = state.patientIdentification.dniTrimmed,
                                    patientSubjectUuid = assignedSubjectUuid
                                )
                            }
                        } catch (_: Throwable) {
                            emptyList()
                        }
                    } else {
                        emptyList()
                    }
                    state.copy(
                        evaluationUuid = assignedUuid,
                        patientIdentification = state.patientIdentification.copy(
                            patientSubjectUuid = assignedSubjectUuid
                        ),
                        savedEvaluationHistory = initialHistory,
                        registeredPatientMasters = initialRegisteredMasters,
                        sharedActivePatientStatus = SharedActivePatientStatus.NO_ACTIVE_PATIENT,
                        huancaSessionState = state.huancaSessionState.copy(
                            isRoomPersistenceEnabled = persistenceRepository.hasHuancaPersistenceSupport,
                            savedPatientHuancaHistory = huancaHistory
                        )
                    )
                }
            }
        }
    }

    /**
     * MEDIO-06 — LOTE 2 & LOTE 3 + HUANCA-03B + Room v3 + Room v4 (Lote 3):
     * Recupera automáticamente la ficha maestra activa (Room v4) y el borrador clínico correspondiente
     * al iniciar el aplicativo/ViewModel. Cuando Room v4 está activo y no existe paciente activo,
     * mantiene el estado explícito `NO_ACTIVE_PATIENT` sin inventar un `patientSubjectUuid`.
     */
    private fun restoreActiveDraftOnStartup(repo: CredEdiPersistenceRepository) {
        if (repo.hasPatientMasterSupport) {
            restoreSharedPatientMasterOnStartup(repo)
            return
        }
        restoreLegacyV2V3ActiveDraftOnStartup(repo)
    }

    private fun restoreSharedPatientMasterOnStartup(repo: CredEdiPersistenceRepository) {
        try {
            runBlocking(ioDispatcher) {
                repo.backfillPatientsFromRoomV3()
            }
        } catch (_: Throwable) {
            // El backfill es idempotente y jamás debe impedir el arranque del aplicativo
        }

        val (activeLookup, registeredMasters, unlinkedLegacyCount) = try {
            runBlocking(ioDispatcher) {
                val active = repo.getActivePatientMaster()
                val masters = repo.listRegisteredPatientMasters()
                val unlinked = repo.listUnlinkedLegacyEvaluationSummaries().size
                Triple(active, masters, unlinked)
            }
        } catch (t: Throwable) {
            Triple(
                ActivePatientLookupResult.CorruptedOrUnavailable(
                    patientSubjectUuid = null,
                    reason = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(t.message),
                    cause = t
                ),
                emptyList(),
                0
            )
        }

        when (activeLookup) {
            is ActivePatientLookupResult.Active -> {
                val master = activeLookup.patient
                val restoredWorkspace = runBlocking(ioDispatcher) {
                    buildRestoredWorkspaceForActiveMasterInternal(
                        repo = repo,
                        master = master,
                        registeredMasters = registeredMasters
                    )
                }
                _uiState.value = restoredWorkspace
            }

            is ActivePatientLookupResult.CorruptedOrUnavailable -> {
                clinicalMutationCounter.set(0L)
                huancaMutationCounter.set(0L)
                val sanitizedReason = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(activeLookup.reason)
                _uiState.value = SharedPatientMasterOrchestrator.buildNoActivePatientWorkspace(
                    previousState = _uiState.value,
                    freshEvaluationUuid = repo.generateNewEvaluationUuid(),
                    freshHuancaUuid = repo.generateNewHuancaEvaluationUuid(),
                    registeredMasters = registeredMasters,
                    unlinkedLegacyCount = unlinkedLegacyCount,
                    hasHuancaPersistence = repo.hasHuancaPersistenceSupport,
                    status = SharedActivePatientStatus.CORRUPTED_OR_UNAVAILABLE,
                    statusErrorMessage = "No se pudo recuperar la ficha maestra activa: $sanitizedReason"
                )
            }

            is ActivePatientLookupResult.NoActivePatient -> {
                // Si existen maestros registrados (sin selección activa) o no hay borradores heredados v2/v3,
                // permanecer en estado explícito NO_ACTIVE_PATIENT sin fabricar un patientSubjectUuid.
                val hasLegacyActiveDraftWithoutMasters = if (registeredMasters.isEmpty()) {
                    try {
                        runBlocking(ioDispatcher) {
                            val ediDraft = repo.loadActiveDraft()
                            val huancaDraft = if (repo.hasHuancaPersistenceSupport) {
                                repo.loadActiveHuancaDraft()
                            } else {
                                LoadHuancaEvaluationResult.NotFound
                            }
                            ediDraft !is LoadEvaluationResult.NotFound ||
                                huancaDraft !is LoadHuancaEvaluationResult.NotFound
                        }
                    } catch (_: Throwable) {
                        false
                    }
                } else {
                    false
                }

                if (hasLegacyActiveDraftWithoutMasters) {
                    restoreLegacyV2V3ActiveDraftOnStartup(repo)
                    _uiState.update { state ->
                        state.copy(
                            sharedActivePatientStatus = SharedActivePatientStatus.NO_ACTIVE_PATIENT,
                            activePatientMaster = null,
                            registeredPatientMasters = registeredMasters,
                            unlinkedLegacyEdiEvaluationsCount = unlinkedLegacyCount
                        )
                    }
                } else {
                    clinicalMutationCounter.set(0L)
                    huancaMutationCounter.set(0L)
                    _uiState.value = SharedPatientMasterOrchestrator.buildNoActivePatientWorkspace(
                        previousState = _uiState.value,
                        freshEvaluationUuid = repo.generateNewEvaluationUuid(),
                        freshHuancaUuid = repo.generateNewHuancaEvaluationUuid(),
                        registeredMasters = registeredMasters,
                        unlinkedLegacyCount = unlinkedLegacyCount,
                        hasHuancaPersistence = repo.hasHuancaPersistenceSupport,
                        status = SharedActivePatientStatus.NO_ACTIVE_PATIENT,
                        statusErrorMessage = null
                    )
                }
            }
        }
    }

    private suspend fun buildRestoredWorkspaceForActiveMasterInternal(
        repo: CredEdiPersistenceRepository,
        master: PatientMasterRecord,
        registeredMasters: List<PatientMasterRecord>
    ): CredEdiUiState {
        val filteredEdi = repo.listFilteredEdiHistoryForPatient(master.patientSubjectUuid)
        val filteredHuanca = if (repo.hasHuancaPersistenceSupport) {
            repo.listSavedHuancaSummariesForPatientMaster(master.patientSubjectUuid)
        } else {
            emptyList()
        }
        val patientEvalUuids = filteredEdi.patientEvaluations.map { it.evaluationUuid }.toSet()

        val sortedPatientEvaluations = filteredEdi.patientEvaluations.sortedWith(
            compareByDescending<SavedEvaluationSummary> { summary ->
                val parsed = ClinicalAgeCalculator.parseDate(summary.fechaEvaluacion)
                if (parsed != null) parsed.year * 10000 + parsed.month * 100 + parsed.day else 0
            }
                .thenByDescending { it.updatedAtEpochMillis }
                .thenByDescending { it.monotonicRevision }
        )

        val activeDraftLoad = try {
            repo.loadActiveDraft()
        } catch (_: Throwable) {
            LoadEvaluationResult.NotFound
        }

        val matchingActiveDraft = when (activeDraftLoad) {
            is LoadEvaluationResult.Success -> {
                val rec = activeDraftLoad.record
                val draftSubject = rec.restoredUiState.patientIdentification.patientSubjectUuid
                val belongsToMaster = draftSubject == master.patientSubjectUuid ||
                    rec.summary.evaluationUuid in patientEvalUuids
                if (belongsToMaster) rec else null
            }
            else -> null
        }

        val latestSummaryForMaster = sortedPatientEvaluations.firstOrNull()
        val matchingEdiDraft = when {
            latestSummaryForMaster == null -> matchingActiveDraft
            matchingActiveDraft != null &&
                matchingActiveDraft.summary.evaluationUuid == latestSummaryForMaster.evaluationUuid -> matchingActiveDraft
            else -> when (
                val loadedLatest = try {
                    repo.loadEvaluationByUuid(latestSummaryForMaster.evaluationUuid)
                } catch (_: Throwable) {
                    LoadEvaluationResult.NotFound
                }
            ) {
                is LoadEvaluationResult.Success -> loadedLatest.record
                else -> matchingActiveDraft
            }
        }

        val baseState = if (matchingEdiDraft != null) {
            val effectiveEgWeeks = (master.egSemanas ?: 32).coerceIn(20, 44)
            val effectiveEgDays = master.egDias.coerceIn(0, 6)
            val effectiveSexo = master.sexo ?: matchingEdiDraft.restoredUiState.sexo
            val restoredFechaEval = matchingEdiDraft.restoredUiState.fechaEvaluacion
                .ifBlank { ClinicalAgeCalculator.todayFormatted() }
            clinicalMutationCounter.set(matchingEdiDraft.summary.monotonicRevision)
            val syncedDraft = syncCurvaIndicadorForAgeTransition(
                previous = _uiState.value,
                next = syncEdiTemplateQuestions(
                    matchingEdiDraft.restoredUiState.copy(
                        currentTab = _uiState.value.currentTab,
                        patientIdentification = master.toPatientIdentificationData(
                            generalClinicalNote = matchingEdiDraft.restoredUiState.patientIdentification.generalClinicalNote
                        ),
                        sexo = effectiveSexo,
                        fechaNacimiento = master.fechaNacimiento,
                        fechaEvaluacion = restoredFechaEval,
                        ediFechaEval = matchingEdiDraft.restoredUiState.ediFechaEval.ifBlank { restoredFechaEval },
                        esPrematuro = master.esPrematuro,
                        egSemanas = effectiveEgWeeks,
                        egDias = effectiveEgDays,
                        ediEgRegistrada = master.ediEgRegistrada,
                        ediBirthMaturityCondition = master.ediBirthMaturityCondition,
                        ediEgSemanasInput = effectiveEgWeeks.toString(),
                        frbItems = SharedPatientMasterOrchestrator.buildFrbItemsForMaster(
                            currentFrb = matchingEdiDraft.restoredUiState.frbItems,
                            esPrematuro = master.esPrematuro,
                            egSemanas = effectiveEgWeeks,
                            ediEgRegistrada = master.ediEgRegistrada
                        )
                    )
                )
            )
            syncedDraft.copy(
                persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                persistenceStatusMessage = "Evaluación recuperada",
                lastSavedAtEpochMillis = matchingEdiDraft.summary.updatedAtEpochMillis,
                lastPersistedRevision = matchingEdiDraft.summary.monotonicRevision,
                wasRestoredFromPersistence = true,
                persistenceRecoveryErrorMessage = null,
                savedEvaluationHistory = filteredEdi.patientEvaluations,
                isReadOnlyConsultationMode = false,
                readOnlyEditableUnlockTrail = null,
                pendingDeleteEvaluationSummary = null,
                sharedActivePatientStatus = SharedActivePatientStatus.ACTIVE,
                activePatientMaster = master,
                registeredPatientMasters = registeredMasters,
                filteredPatientEdiHistory = filteredEdi.patientEvaluations,
                unlinkedLegacyEdiEvaluationsCount = filteredEdi.unlinkedLegacyEvaluationsCount,
                pendingPatientSwitchConfirmation = null,
                pendingSharedDemographicChangeConfirmation = null,
                sharedPatientLastErrorOrConflictMessage = null,
                patientMasterSaveIndicatorState = AutosaveUiIndicatorState.IDLE,
                patientMasterSaveStatusMessage = null,
                pendingPatientMasterProposal = null,
                lastPatientMasterSavedAtEpochMillis = master.updatedAtEpochMillis
            )
        } else {
            clinicalMutationCounter.set(0L)
            syncCurvaIndicadorForAgeTransition(
                previous = _uiState.value,
                next = syncEdiTemplateQuestions(
                    SharedPatientMasterOrchestrator.buildCleanWorkspaceForMaster(
                        previousState = _uiState.value,
                        master = master,
                        freshEvaluationUuid = repo.generateNewEvaluationUuid(),
                        freshHuancaUuid = repo.generateNewHuancaEvaluationUuid(),
                        filteredEdiHistory = filteredEdi.patientEvaluations,
                        unlinkedLegacyCount = filteredEdi.unlinkedLegacyEvaluationsCount,
                        filteredHuancaHistory = filteredHuanca,
                        registeredMasters = registeredMasters,
                        hasHuancaPersistence = repo.hasHuancaPersistenceSupport
                    )
                )
            )
        }

        if (!repo.hasHuancaPersistenceSupport) {
            return baseState
        }

        val huancaDraftLoad = try {
            repo.loadLatestHuancaDraftForPatient(
                linkedCredEvaluationUuid = baseState.evaluationUuid,
                dniTrimmed = master.dni,
                patientSubjectUuid = master.patientSubjectUuid
            )
        } catch (t: Throwable) {
            LoadHuancaEvaluationResult.CorruptedOrUnreadable(
                huancaEvaluationUuid = null,
                reason = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(t.message),
                cause = t
            )
        }

        return when (huancaDraftLoad) {
            is LoadHuancaEvaluationResult.Success -> {
                val rec = huancaDraftLoad.record
                huancaMutationCounter.set(rec.summary.monotonicRevision)
                baseState.copy(
                    huancaSessionState = rec.restoredSessionState.copy(
                        isRoomPersistenceEnabled = true,
                        persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                        persistenceStatusMessage = "Evaluación Huanca recuperada",
                        lastSavedAtEpochMillis = rec.summary.updatedAtEpochMillis,
                        lastPersistedRevision = rec.summary.monotonicRevision,
                        wasRestoredFromPersistence = true,
                        persistenceRecoveryErrorMessage = null,
                        savedPatientHuancaHistory = filteredHuanca
                    )
                )
            }

            is LoadHuancaEvaluationResult.CorruptedOrUnreadable -> {
                huancaMutationCounter.set(0L)
                val freshSession = HuancaEvaluationSessionState.createNewSession(
                    excludedUuids = setOfNotNull(
                        baseState.huancaSessionState.huancaEvaluationUuid,
                        huancaDraftLoad.huancaEvaluationUuid
                    ),
                    isRoomPersistenceEnabled = true
                )
                baseState.copy(
                    huancaSessionState = freshSession.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = "No se pudo recuperar la evaluación Huanca guardada: ${huancaDraftLoad.reason}",
                        wasRestoredFromPersistence = false,
                        persistenceRecoveryErrorMessage = huancaDraftLoad.reason,
                        savedPatientHuancaHistory = filteredHuanca
                    )
                )
            }

            is LoadHuancaEvaluationResult.NotFound -> {
                huancaMutationCounter.set(0L)
                baseState.copy(
                    huancaSessionState = baseState.huancaSessionState.copy(
                        isRoomPersistenceEnabled = true,
                        savedPatientHuancaHistory = filteredHuanca
                    )
                )
            }
        }
    }

    private fun restoreLegacyV2V3ActiveDraftOnStartup(repo: CredEdiPersistenceRepository) {
        val (loadResult, initialHistory) = try {
            runBlocking(ioDispatcher) {
                val draft = repo.loadActiveDraft()
                val history = repo.listSavedEvaluationSummaries()
                draft to history
            }
        } catch (t: Throwable) {
            LoadEvaluationResult.CorruptedOrUnreadable(
                evaluationUuid = null,
                reason = "Fallo al leer el almacenamiento local: ${t.message ?: t::class.simpleName}",
                cause = t
            ) to emptyList()
        }

        val baseRestoredState = when (loadResult) {
            is LoadEvaluationResult.Success -> {
                val record = loadResult.record
                val restoredSynced = syncEdiTemplateQuestions(record.restoredUiState)
                val resolvedExistingSubjectUuid = restoredSynced.patientIdentification.patientSubjectUuid
                    ?: if (repo.hasPatientIdentityLinkSupport) {
                        try {
                            runBlocking(ioDispatcher) {
                                repo.findActiveLinkByCredEvaluationUuid(restoredSynced.evaluationUuid)
                                    ?.metadata
                                    ?.patientSubjectUuid
                            }
                        } catch (_: Throwable) {
                            null
                        }
                    } else {
                        null
                    }
                clinicalMutationCounter.set(record.summary.monotonicRevision)
                restoredSynced.copy(
                    patientIdentification = restoredSynced.patientIdentification.copy(
                        patientSubjectUuid = resolvedExistingSubjectUuid
                    ),
                    persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                    persistenceStatusMessage = "Evaluación recuperada",
                    lastSavedAtEpochMillis = record.summary.updatedAtEpochMillis,
                    lastPersistedRevision = record.summary.monotonicRevision,
                    wasRestoredFromPersistence = true,
                    persistenceRecoveryErrorMessage = null,
                    savedEvaluationHistory = initialHistory,
                    isReadOnlyConsultationMode = false,
                    readOnlyEditableUnlockTrail = null,
                    pendingDeleteEvaluationSummary = null
                )
            }

            is LoadEvaluationResult.CorruptedOrUnreadable -> {
                val freshUuid = repo.generateNewEvaluationUuid()
                val freshSubjectUuid = repo.generateNewPatientSubjectUuid()
                clinicalMutationCounter.set(0L)
                _uiState.value.copy(
                    evaluationUuid = freshUuid,
                    patientIdentification = PatientIdentificationData(
                        patientSubjectUuid = freshSubjectUuid
                    ),
                    persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                    persistenceStatusMessage = "No se pudo recuperar la evaluación guardada: el registro está corrupto o ilegible.",
                    wasRestoredFromPersistence = false,
                    persistenceRecoveryErrorMessage = "No se pudo recuperar la evaluación previa: ${loadResult.reason}",
                    savedEvaluationHistory = initialHistory,
                    isReadOnlyConsultationMode = false,
                    readOnlyEditableUnlockTrail = null,
                    pendingDeleteEvaluationSummary = null
                )
            }

            is LoadEvaluationResult.NotFound -> {
                val freshUuid = repo.generateNewEvaluationUuid()
                val freshSubjectUuid = repo.generateNewPatientSubjectUuid()
                clinicalMutationCounter.set(0L)
                _uiState.value.copy(
                    evaluationUuid = freshUuid,
                    patientIdentification = PatientIdentificationData(
                        patientSubjectUuid = freshSubjectUuid
                    ),
                    persistenceIndicatorState = AutosaveUiIndicatorState.IDLE,
                    persistenceStatusMessage = null,
                    wasRestoredFromPersistence = false,
                    persistenceRecoveryErrorMessage = null,
                    savedEvaluationHistory = initialHistory,
                    isReadOnlyConsultationMode = false,
                    readOnlyEditableUnlockTrail = null,
                    pendingDeleteEvaluationSummary = null
                )
            }
        }

        if (repo.hasHuancaPersistenceSupport) {
            _uiState.value = restoreHuancaForPatientOnStartup(repo, baseRestoredState)
        } else {
            _uiState.value = baseRestoredState
        }
    }

    private fun restoreHuancaForPatientOnStartup(
        repo: CredEdiPersistenceRepository,
        baseState: CredEdiUiState
    ): CredEdiUiState {
        return try {
            runBlocking(ioDispatcher) {
                restoreHuancaSessionForPatientInternal(
                    repo = repo,
                    targetState = baseState,
                    allowGlobalActiveDraftFallback = loadResultWasNotFound(baseState)
                )
            }
        } catch (t: Throwable) {
            huancaMutationCounter.set(0L)
            baseState.copy(
                huancaSessionState = baseState.huancaSessionState.copy(
                    isRoomPersistenceEnabled = true,
                    persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                    persistenceStatusMessage = "No se pudo recuperar la evaluación Huanca: ${t.message ?: t::class.simpleName}",
                    persistenceRecoveryErrorMessage = t.message ?: t::class.simpleName
                )
            )
        }
    }

    private fun loadResultWasNotFound(state: CredEdiUiState): Boolean {
        return !state.wasRestoredFromPersistence &&
            state.persistenceRecoveryErrorMessage == null &&
            !state.patientIdentification.hasExplicitIdentification &&
            state.fechaNacimiento.isBlank()
    }

    private suspend fun restoreHuancaSessionForPatientInternal(
        repo: CredEdiPersistenceRepository,
        targetState: CredEdiUiState,
        allowGlobalActiveDraftFallback: Boolean
    ): CredEdiUiState {
        if (!repo.hasHuancaPersistenceSupport) return targetState

        val credUuid = targetState.evaluationUuid
        val dni = targetState.patientIdentification.dniTrimmed
        val subjectUuid = targetState.patientIdentification.patientSubjectUuid
        var huancaLoadResult = repo.loadLatestHuancaDraftForPatient(
            linkedCredEvaluationUuid = credUuid,
            dniTrimmed = dni,
            patientSubjectUuid = subjectUuid
        )
        if (huancaLoadResult is LoadHuancaEvaluationResult.NotFound && allowGlobalActiveDraftFallback) {
            huancaLoadResult = repo.loadActiveHuancaDraft()
        }

        return when (huancaLoadResult) {
            is LoadHuancaEvaluationResult.Success -> {
                val record = huancaLoadResult.record
                val ctx = record.capturedContext
                val effectiveState = if (allowGlobalActiveDraftFallback && targetState.fechaNacimiento.isBlank() && ctx != null) {
                    val linkedCred = ctx.linkedCredEvaluationUuid.ifBlank { targetState.evaluationUuid }
                    syncEdiTemplateQuestions(
                        targetState.copy(
                            evaluationUuid = linkedCred,
                            patientIdentification = targetState.patientIdentification.copy(
                                patientIdentifierOrAlias = ctx.patientIdentifierOrAlias,
                                clinicalRecordCode = ctx.clinicalRecordCode,
                                // Preserva estrictamente el subjectUuid capturado (null si es registro legado v2)
                                patientSubjectUuid = ctx.patientSubjectUuid
                            ),
                            sexo = ctx.sexo,
                            fechaNacimiento = ctx.fechaNacimiento,
                            fechaEvaluacion = ctx.fechaEvaluacion,
                            esPrematuro = ctx.esPrematuro,
                            egSemanas = ctx.egSemanas,
                            egDias = ctx.egDias
                        )
                    )
                } else {
                    targetState
                }
                val history = repo.listSavedHuancaSummariesForPatient(
                    linkedCredEvaluationUuid = effectiveState.evaluationUuid,
                    dniTrimmed = effectiveState.patientIdentification.dniTrimmed,
                    patientSubjectUuid = effectiveState.patientIdentification.patientSubjectUuid
                )
                huancaMutationCounter.set(record.summary.monotonicRevision)
                effectiveState.copy(
                    huancaSessionState = record.restoredSessionState.copy(
                        isRoomPersistenceEnabled = true,
                        persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                        persistenceStatusMessage = "Evaluación Huanca recuperada",
                        lastSavedAtEpochMillis = record.summary.updatedAtEpochMillis,
                        lastPersistedRevision = record.summary.monotonicRevision,
                        wasRestoredFromPersistence = true,
                        persistenceRecoveryErrorMessage = null,
                        savedPatientHuancaHistory = history
                    )
                )
            }

            is LoadHuancaEvaluationResult.CorruptedOrUnreadable -> {
                val history = repo.listSavedHuancaSummariesForPatient(
                    linkedCredEvaluationUuid = credUuid,
                    dniTrimmed = dni,
                    patientSubjectUuid = subjectUuid
                )
                huancaMutationCounter.set(0L)
                val freshSession = HuancaEvaluationSessionState.createNewSession(
                    excludedUuids = setOfNotNull(
                        targetState.huancaSessionState.huancaEvaluationUuid,
                        huancaLoadResult.huancaEvaluationUuid
                    ),
                    isRoomPersistenceEnabled = true
                )
                targetState.copy(
                    huancaSessionState = freshSession.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = "No se pudo recuperar la evaluación Huanca guardada: ${huancaLoadResult.reason}",
                        wasRestoredFromPersistence = false,
                        persistenceRecoveryErrorMessage = huancaLoadResult.reason,
                        savedPatientHuancaHistory = history
                    )
                )
            }

            is LoadHuancaEvaluationResult.NotFound -> {
                val history = repo.listSavedHuancaSummariesForPatient(
                    linkedCredEvaluationUuid = credUuid,
                    dniTrimmed = dni,
                    patientSubjectUuid = subjectUuid
                )
                huancaMutationCounter.set(0L)
                val freshSession = HuancaEvaluationSessionState.createNewSession(
                    excludedUuids = setOf(targetState.huancaSessionState.huancaEvaluationUuid),
                    isRoomPersistenceEnabled = true
                )
                targetState.copy(
                    huancaSessionState = freshSession.copy(
                        savedPatientHuancaHistory = history
                    )
                )
            }
        }
    }

    private fun hasPersistableClinicalChange(
        before: CredEdiUiState,
        after: CredEdiUiState
    ): Boolean {
        return before.evaluationUuid != after.evaluationUuid ||
            before.patientIdentification != after.patientIdentification ||
            before.sexo != after.sexo ||
            before.fechaNacimiento != after.fechaNacimiento ||
            before.fechaEvaluacion != after.fechaEvaluacion ||
            before.esPrematuro != after.esPrematuro ||
            before.egSemanas != after.egSemanas ||
            before.egDias != after.egDias ||
            before.ediEgRegistrada != after.ediEgRegistrada ||
            before.ediBirthMaturityCondition != after.ediBirthMaturityCondition ||
            before.pesoInput != after.pesoInput ||
            java.lang.Double.compare(before.pesoKg, after.pesoKg) != 0 ||
            before.longitudInput != after.longitudInput ||
            java.lang.Double.compare(before.longitudCm, after.longitudCm) != 0 ||
            before.perimetroCefalicoInput != after.perimetroCefalicoInput ||
            java.lang.Double.compare(before.perimetroCefalicoCm, after.perimetroCefalicoCm) != 0 ||
            before.perimetroAbdominalInput != after.perimetroAbdominalInput ||
            java.lang.Double.compare(before.perimetroAbdominalCm, after.perimetroAbdominalCm) != 0 ||
            before.ediEngineState != after.ediEngineState ||
            before.ediAgeDiscrepancyResolution != after.ediAgeDiscrepancyResolution ||
            before.ediManualGroupOverride != after.ediManualGroupOverride ||
            before.ediFechaEval != after.ediFechaEval ||
            before.ediEgSemanasInput != after.ediEgSemanasInput
    }

    private fun hasClinicalContentOrPendingChanges(state: CredEdiUiState): Boolean {
        val hasPendingOrError = clinicalMutationCounter.get() > state.lastPersistedRevision ||
            state.persistenceIndicatorState == AutosaveUiIndicatorState.PENDING_CHANGES ||
            state.persistenceIndicatorState == AutosaveUiIndicatorState.ERROR
        val hasClinicalInputs = state.patientIdentification.hasExplicitIdentification ||
            state.patientIdentification.generalClinicalNote.isNotBlank() ||
            state.fechaNacimiento.isNotBlank() ||
            state.esPrematuro ||
            state.ediEgRegistrada ||
            state.ediBirthMaturityCondition != EdiBirthMaturityCondition.UNSPECIFIED ||
            state.pesoInput.isNotBlank() ||
            state.longitudInput.isNotBlank() ||
            state.perimetroCefalicoInput.isNotBlank() ||
            state.perimetroAbdominalInput.isNotBlank() ||
            state.ediEngineState.hasAnyDataInCurrentEpisode ||
            state.ediEngineState.archivedSessionHistory.isNotEmpty() ||
            state.lastSavedAtEpochMillis != null
        return hasPendingOrError || hasClinicalInputs
    }

    private fun hasHuancaRelevantDemographicOrAgeChange(
        before: CredEdiUiState,
        after: CredEdiUiState
    ): Boolean {
        return before.patientIdentification != after.patientIdentification ||
            before.sexo != after.sexo ||
            before.fechaNacimiento != after.fechaNacimiento ||
            before.fechaEvaluacion != after.fechaEvaluacion ||
            before.esPrematuro != after.esPrematuro ||
            before.egSemanas != after.egSemanas ||
            before.egDias != after.egDias
    }

    /**
     * Aplica una transformación clínica al estado.
     * - Si la evaluación está abierta en modo consulta de solo lectura (`isReadOnlyConsultationMode == true`),
     *   impide cualquier modificación accidental y conserva intacto el resultado definitivo previo.
     * - Si existe repositorio Room configurado y hubo cambio clínico real, incrementa la revisión
     *   monotónica, marca «Cambios pendientes» y programa el autoguardado fuera del hilo principal.
     * - Si el cambio modifica datos demográficos o de edad (EG, prematuridad, fecha de evaluación)
     *   y la sesión activa de Huanca Test tiene datos registrados (o ya fue persistida en Room) y no
     *   está en modo solo lectura, programa también el autoguardado cifrado de Huanca Test sin
     *   perder ninguna respuesta ni observación.
     */
    private fun updateClinicalState(transform: (CredEdiUiState) -> CredEdiUiState) {
        var shouldTriggerAutosave = false
        var shouldTriggerHuancaAutosave = false
        _uiState.update { current ->
            if (current.isReadOnlyConsultationMode) {
                return@update current.copy(
                    persistenceStatusMessage = "Modo consulta (solo lectura): evaluación completada protegida contra cambios accidentales. Pulse «Habilitar edición clínica» si requiere modificarla."
                )
            }
            val transformedRaw = transform(current)
            val transformed = syncCurvaIndicadorForAgeTransition(current, transformedRaw)
            val withHuancaMarked = if (
                hasHuancaPersistence &&
                !transformed.huancaSessionState.isReadOnlyConsultationMode &&
                transformed.huancaSessionState.huancaEvaluationUuid == current.huancaSessionState.huancaEvaluationUuid &&
                hasHuancaRelevantDemographicOrAgeChange(current, transformed) &&
                (transformed.huancaSessionState.hasAnyRecordedData || transformed.huancaSessionState.lastSavedAtEpochMillis != null)
            ) {
                val nextHuancaRev = maxOf(
                    huancaMutationCounter.incrementAndGet(),
                    transformed.huancaSessionState.lastPersistedRevision + 1L
                )
                huancaMutationCounter.set(nextHuancaRev)
                shouldTriggerHuancaAutosave = true
                transformed.copy(
                    huancaSessionState = transformed.huancaSessionState.copy(
                        isRoomPersistenceEnabled = true,
                        persistenceIndicatorState = AutosaveUiIndicatorState.PENDING_CHANGES,
                        persistenceStatusMessage = "Cambios pendientes de guardar…",
                        wasRestoredFromPersistence = false,
                        persistenceRecoveryErrorMessage = null
                    )
                )
            } else {
                transformed
            }

            if (persistenceRepository == null || !hasPersistableClinicalChange(current, withHuancaMarked)) {
                withHuancaMarked
            } else {
                val nextRev = maxOf(
                    clinicalMutationCounter.incrementAndGet(),
                    current.lastPersistedRevision + 1L
                )
                clinicalMutationCounter.set(nextRev)
                shouldTriggerAutosave = true
                withHuancaMarked.copy(
                    persistenceIndicatorState = AutosaveUiIndicatorState.PENDING_CHANGES,
                    persistenceStatusMessage = null,
                    wasRestoredFromPersistence = false,
                    persistenceRecoveryErrorMessage = null
                )
            }
        }
        if (shouldTriggerAutosave) {
            scheduleAutosave()
        }
        if (shouldTriggerHuancaAutosave) {
            scheduleHuancaAutosave()
        }
    }

    private fun scheduleAutosave() {
        val repo = persistenceRepository ?: return
        val scheduledGeneration = activeSessionGeneration.get()
        val scheduledSnapshot = _uiState.value
        val scheduledEvalUuid = scheduledSnapshot.evaluationUuid
        val scheduledSubjectUuid = scheduledSnapshot.patientIdentification.patientSubjectUuid
        autosaveDebounceJob?.cancel()
        autosaveDebounceJob = viewModelScope.launch(ioDispatcher) {
            if (autosaveDebounceMs > 0L) {
                delay(autosaveDebounceMs)
            }
            drainPendingSavesInternal(
                repo = repo,
                isManualTrigger = false,
                expectedSessionGeneration = scheduledGeneration,
                expectedEvaluationUuid = scheduledEvalUuid,
                expectedSubjectUuid = scheduledSubjectUuid
            )
        }
    }

    /**
     * Fuerza inmediatamente el guardado de cualquier cambio pendiente de autoguardado sin esperar
     * al temporizador de debounce (invocado también en `onPause`/`onStop` de `MainActivity`).
     */
    fun flushPendingAutosaveAsync() {
        val repo = persistenceRepository ?: return
        val state = _uiState.value
        val flushGeneration = activeSessionGeneration.get()
        val flushEvalUuid = state.evaluationUuid
        val flushSubjectUuid = state.patientIdentification.patientSubjectUuid
        val flushHuancaUuid = state.huancaSessionState.huancaEvaluationUuid
        if (!state.isReadOnlyConsultationMode) {
            val hasPending = clinicalMutationCounter.get() > state.lastPersistedRevision ||
                state.persistenceIndicatorState == AutosaveUiIndicatorState.PENDING_CHANGES
            if (hasPending) {
                autosaveDebounceJob?.cancel()
                autosaveDebounceJob = viewModelScope.launch(ioDispatcher) {
                    drainPendingSavesInternal(
                        repo = repo,
                        isManualTrigger = false,
                        expectedSessionGeneration = flushGeneration,
                        expectedEvaluationUuid = flushEvalUuid,
                        expectedSubjectUuid = flushSubjectUuid
                    )
                }
            }
        }
        if (repo.hasHuancaPersistenceSupport && !state.huancaSessionState.isReadOnlyConsultationMode) {
            val huancaState = state.huancaSessionState
            val hasHuancaPending = huancaMutationCounter.get() > huancaState.lastPersistedRevision ||
                huancaState.persistenceIndicatorState == AutosaveUiIndicatorState.PENDING_CHANGES
            if (hasHuancaPending) {
                huancaAutosaveDebounceJob?.cancel()
                huancaAutosaveDebounceJob = viewModelScope.launch(ioDispatcher) {
                    drainPendingHuancaSavesInternal(
                        repo = repo,
                        isManualTrigger = false,
                        expectedSessionGeneration = flushGeneration,
                        expectedHuancaUuid = flushHuancaUuid,
                        expectedSubjectUuid = flushSubjectUuid
                    )
                }
            }
        }
    }

    /**
     * Espera de forma determinista a que concluya cualquier autoguardado pendiente o en vuelo.
     */
    suspend fun awaitPendingAutosave(): SaveEvaluationResult? {
        val repo = persistenceRepository ?: return null
        if (repo.hasPatientMasterSupport && _uiState.value.pendingPatientMasterProposal != null) {
            flushAndAwaitPendingPatientMasterSaveSuspend()
        }
        autosaveDebounceJob?.cancel()
        return withContext(ioDispatcher) {
            drainPendingSavesInternal(repo = repo, isManualTrigger = false)
        }
    }

    /**
     * MEDIO-06 — LOTE 2 & LOTE 3:
     * Acción del botón «Guardar evaluación».
     */
    fun saveCurrentEvaluationManually() {
        val repo = persistenceRepository
        if (repo == null) {
            _uiState.update { state ->
                state.copy(
                    persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                    persistenceStatusMessage = "No se pudo guardar: almacenamiento Room no inicializado."
                )
            }
            return
        }
        if (_uiState.value.isReadOnlyConsultationMode) {
            _uiState.update { state ->
                state.copy(
                    persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                    persistenceStatusMessage = "Modo consulta (solo lectura): la evaluación completada ya se encuentra resguardada."
                )
            }
            return
        }
        val manualGeneration = activeSessionGeneration.get()
        val manualEvalUuid = _uiState.value.evaluationUuid
        val manualSubjectUuid = _uiState.value.patientIdentification.patientSubjectUuid
        autosaveDebounceJob?.cancel()
        _uiState.update { state ->
            state.copy(
                persistenceIndicatorState = AutosaveUiIndicatorState.SAVING,
                persistenceStatusMessage = "Guardando…"
            )
        }
        autosaveDebounceJob = viewModelScope.launch(ioDispatcher) {
            drainPendingSavesInternal(
                repo = repo,
                isManualTrigger = true,
                expectedSessionGeneration = manualGeneration,
                expectedEvaluationUuid = manualEvalUuid,
                expectedSubjectUuid = manualSubjectUuid
            )
        }
    }

    /**
     * Variante suspendida del guardado manual para verificación determinista en pruebas.
     */
    suspend fun saveCurrentEvaluationManuallySuspend(): SaveEvaluationResult {
        val repo = persistenceRepository
            ?: return SaveEvaluationResult.Failure(
                evaluationUuid = _uiState.value.evaluationUuid,
                reason = "Almacenamiento Room no inicializado."
            ).also {
                _uiState.update { state ->
                    state.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = "No se pudo guardar: almacenamiento Room no inicializado."
                    )
                }
            }
        autosaveDebounceJob?.cancel()
        _uiState.update { state ->
            state.copy(
                persistenceIndicatorState = AutosaveUiIndicatorState.SAVING,
                persistenceStatusMessage = "Guardando…"
            )
        }
        return withContext(ioDispatcher) {
            drainPendingSavesInternal(repo = repo, isManualTrigger = true)
                ?: SaveEvaluationResult.Failure(
                    evaluationUuid = _uiState.value.evaluationUuid,
                    reason = "No se ejecutó la transacción de guardado."
                )
        }
    }

    private suspend fun drainPendingSavesInternal(
        repo: CredEdiPersistenceRepository,
        isManualTrigger: Boolean,
        expectedSessionGeneration: Long? = null,
        expectedEvaluationUuid: String? = null,
        expectedSubjectUuid: String? = null
    ): SaveEvaluationResult? = saveExecutionMutex.withLock {
        var lastResult: SaveEvaluationResult? = null
        var firstIteration = true

        while (true) {
            if (expectedSessionGeneration != null && activeSessionGeneration.get() != expectedSessionGeneration) {
                break
            }
            val snapshot = _uiState.value
            if (expectedEvaluationUuid != null && snapshot.evaluationUuid != expectedEvaluationUuid) {
                break
            }
            if (expectedSubjectUuid != null &&
                snapshot.patientIdentification.patientSubjectUuid != expectedSubjectUuid
            ) {
                break
            }
            if (snapshot.isReadOnlyConsultationMode && !isManualTrigger) {
                break
            }
            val currentTargetRev = clinicalMutationCounter.get()
            val alreadyUpToDate = snapshot.lastPersistedRevision >= currentTargetRev &&
                snapshot.persistenceIndicatorState == AutosaveUiIndicatorState.SAVED &&
                snapshot.lastSavedAtEpochMillis != null

            if (!isManualTrigger && alreadyUpToDate) {
                break
            }
            if (isManualTrigger && !firstIteration && alreadyUpToDate) {
                break
            }

            val revisionToPersist = if (isManualTrigger && firstIteration && currentTargetRev <= snapshot.lastPersistedRevision) {
                val forcedRev = snapshot.lastPersistedRevision + 1L
                clinicalMutationCounter.set(forcedRev)
                forcedRev
            } else {
                maxOf(currentTargetRev, snapshot.lastPersistedRevision + 1L).also {
                    if (it > currentTargetRev) {
                        clinicalMutationCounter.set(it)
                    }
                }
            }

            firstIteration = false
            val generationBeforeWrite = activeSessionGeneration.get()

            _uiState.update { state ->
                if (activeSessionGeneration.get() != generationBeforeWrite ||
                    state.evaluationUuid != snapshot.evaluationUuid
                ) {
                    state
                } else {
                    state.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.SAVING,
                        persistenceStatusMessage = if (isManualTrigger) "Guardando…" else state.persistenceStatusMessage
                    )
                }
            }

            val stateToPersist = _uiState.value
            if (activeSessionGeneration.get() != generationBeforeWrite ||
                stateToPersist.evaluationUuid != snapshot.evaluationUuid
            ) {
                break
            }

            val (saveResult, updatedHistory, unlinkedLegacyCount) = withContext(ioDispatcher + NonCancellable) {
                val res = repo.saveEvaluation(
                    state = stateToPersist,
                    requestedStatus = null,
                    markAsActiveDraft = true,
                    explicitRevision = revisionToPersist
                )
                if (res is SaveEvaluationResult.Success &&
                    repo.hasPatientIdentityLinkSupport &&
                    stateToPersist.patientIdentification.hasStableSubjectUuid
                ) {
                    val subjUuid = stateToPersist.patientIdentification.patientSubjectUuid
                    if (subjUuid != null) {
                        repo.registerInitialOrSubsequentControlIdentityLinks(
                            patientSubjectUuid = subjUuid,
                            linkedCredEvaluationUuid = stateToPersist.evaluationUuid,
                            dniTrimmed = "",
                            patientAliasSnapshot = stateToPersist.patientIdentification.fullNameTrimmed,
                            birthDateSnapshot = stateToPersist.fechaNacimiento,
                            reason = PatientIdentityLinkReason.INITIAL_PATIENT_REGISTRATION,
                            confirmationDescription = "Registro automático de vínculo de control CRED del sujeto estable"
                        )
                    }
                }
                val activeMasterSubject = stateToPersist.activePatientMaster?.patientSubjectUuid
                if (res is SaveEvaluationResult.Success) {
                    if (repo.hasPatientMasterSupport && activeMasterSubject != null) {
                        val filtered = repo.listFilteredEdiHistoryForPatient(activeMasterSubject)
                        Triple(res, filtered.patientEvaluations, filtered.unlinkedLegacyEvaluationsCount)
                    } else {
                        Triple(res, repo.listSavedEvaluationSummaries(), stateToPersist.unlinkedLegacyEdiEvaluationsCount)
                    }
                } else {
                    Triple(res, stateToPersist.savedEvaluationHistory, stateToPersist.unlinkedLegacyEdiEvaluationsCount)
                }
            }
            lastResult = saveResult

            if (activeSessionGeneration.get() != generationBeforeWrite ||
                _uiState.value.evaluationUuid != stateToPersist.evaluationUuid
            ) {
                break
            }

            when (saveResult) {
                is SaveEvaluationResult.Success -> {
                    val latestRevAfterSave = clinicalMutationCounter.get()
                    val isMasterFiltered = repo.hasPatientMasterSupport && stateToPersist.activePatientMaster != null
                    if (latestRevAfterSave <= revisionToPersist) {
                        _uiState.update { state ->
                            if (state.evaluationUuid != stateToPersist.evaluationUuid) {
                                state
                            } else {
                                state.copy(
                                    persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                                    persistenceStatusMessage = if (isManualTrigger) {
                                        "Evaluación guardada correctamente"
                                    } else {
                                        state.persistenceStatusMessage
                                    },
                                    lastSavedAtEpochMillis = saveResult.savedAtEpochMillis,
                                    lastPersistedRevision = saveResult.monotonicRevision,
                                    persistenceRecoveryErrorMessage = null,
                                    savedEvaluationHistory = updatedHistory,
                                    filteredPatientEdiHistory = if (isMasterFiltered) updatedHistory else state.filteredPatientEdiHistory,
                                    unlinkedLegacyEdiEvaluationsCount = unlinkedLegacyCount
                                )
                            }
                        }
                        break
                    } else {
                        _uiState.update { state ->
                            if (state.evaluationUuid != stateToPersist.evaluationUuid) {
                                state
                            } else {
                                state.copy(
                                    lastSavedAtEpochMillis = saveResult.savedAtEpochMillis,
                                    lastPersistedRevision = saveResult.monotonicRevision,
                                    savedEvaluationHistory = updatedHistory,
                                    filteredPatientEdiHistory = if (isMasterFiltered) updatedHistory else state.filteredPatientEdiHistory,
                                    unlinkedLegacyEdiEvaluationsCount = unlinkedLegacyCount
                                )
                            }
                        }
                    }
                }

                is SaveEvaluationResult.Failure -> {
                    _uiState.update { state ->
                        if (state.evaluationUuid != stateToPersist.evaluationUuid) {
                            state
                        } else {
                            state.copy(
                                persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                                persistenceStatusMessage = "No se pudo guardar: ${saveResult.reason}"
                            )
                        }
                    }
                    break
                }
            }
        }
        lastResult
    }

    // =========================================================================
    // MEDIO-06 — LOTE 3: HISTORIAL DESPLEGABLE, CONTINUAR, VER, ELIMINAR Y NUEVA EVALUACIÓN
    // =========================================================================

    /**
     * Consulta y actualiza desde Room la lista de evaluaciones guardadas ordenadas por fecha
     * de modificación descendente.
     */
    fun refreshSavedEvaluationHistory() {
        val repo = persistenceRepository ?: return
        val latest = try {
            runBlocking(ioDispatcher) {
                repo.listSavedEvaluationSummaries()
            }
        } catch (_: Throwable) {
            _uiState.value.savedEvaluationHistory
        }
        _uiState.update { state ->
            state.copy(savedEvaluationHistory = latest)
        }
    }

    suspend fun refreshSavedEvaluationHistorySuspend() {
        val repo = persistenceRepository ?: return
        val latest = withContext(ioDispatcher) {
            repo.listSavedEvaluationSummaries()
        }
        _uiState.update { state ->
            state.copy(savedEvaluationHistory = latest)
        }
    }

    /**
     * Despliega u oculta el historial de evaluaciones dentro del apartado
     * «Guardado e Historial de Evaluaciones». Al desplegarlo, consulta siempre Room.
     */
    fun toggleEvaluationHistory() {
        val willExpand = !_uiState.value.isEvaluationHistoryExpanded
        val latestHistory = if (willExpand && persistenceRepository != null) {
            try {
                runBlocking(ioDispatcher) {
                    persistenceRepository.listSavedEvaluationSummaries()
                }
            } catch (_: Throwable) {
                _uiState.value.savedEvaluationHistory
            }
        } else {
            _uiState.value.savedEvaluationHistory
        }
        _uiState.update { state ->
            state.copy(
                isEvaluationHistoryExpanded = willExpand,
                savedEvaluationHistory = latestHistory
            )
        }
    }

    private fun hasHuancaContentOrPendingChanges(state: CredEdiUiState): Boolean {
        val huanca = state.huancaSessionState
        val hasPendingOrError = huancaMutationCounter.get() > huanca.lastPersistedRevision ||
            huanca.persistenceIndicatorState == AutosaveUiIndicatorState.PENDING_CHANGES ||
            huanca.persistenceIndicatorState == AutosaveUiIndicatorState.ERROR
        return hasPendingOrError || huanca.hasAnyRecordedData
    }

    /**
     * Persiste la evaluación activa (tanto CRED/EDI como Huanca Test si tiene soporte Room)
     * antes de cambiar de paciente/registro cuando tiene contenido clínico o cambios pendientes
     * y no está en modo consulta de solo lectura.
     * Retorna `false` si ocurre un error de almacenamiento para impedir perder datos del paciente activo.
     */
    private suspend fun persistCurrentBeforePatientSwitchIfNeeded(
        repo: CredEdiPersistenceRepository
    ): Boolean {
        if (repo.hasHuancaPersistenceSupport) {
            huancaAutosaveDebounceJob?.cancel()
            val huancaSavedOk = huancaSaveExecutionMutex.withLock {
                val current = _uiState.value
                val huanca = current.huancaSessionState
                if (huanca.isReadOnlyConsultationMode || !hasHuancaContentOrPendingChanges(current)) {
                    return@withLock true
                }
                val nextHuancaRev = maxOf(huancaMutationCounter.get(), huanca.lastPersistedRevision) + 1L
                huancaMutationCounter.set(nextHuancaRev)
                val huancaResult = withContext(ioDispatcher + NonCancellable) {
                    repo.saveHuancaEvaluation(
                        state = current,
                        requestedStatus = huanca.persistenceStatus,
                        markAsActiveDraft = false,
                        explicitRevision = nextHuancaRev
                    )
                }
                when (huancaResult) {
                    is SaveHuancaEvaluationResult.Success -> {
                        val updatedHuancaHistory = withContext(ioDispatcher) {
                            repo.listSavedHuancaSummariesForPatient(
                                linkedCredEvaluationUuid = current.evaluationUuid,
                                dniTrimmed = current.patientIdentification.dniTrimmed,
                                patientSubjectUuid = current.patientIdentification.patientSubjectUuid
                            )
                        }
                        _uiState.update { state ->
                            state.copy(
                                huancaSessionState = state.huancaSessionState.copy(
                                    isRoomPersistenceEnabled = true,
                                    persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                                    persistenceStatusMessage = "Evaluación Huanca resguardada antes del cambio de paciente",
                                    lastSavedAtEpochMillis = huancaResult.savedAtEpochMillis,
                                    lastPersistedRevision = huancaResult.monotonicRevision,
                                    persistenceRecoveryErrorMessage = null,
                                    savedPatientHuancaHistory = updatedHuancaHistory
                                )
                            )
                        }
                        true
                    }
                    is SaveHuancaEvaluationResult.Failure -> {
                        val errMsg = "Error de guardado Huanca: no se puede cambiar de paciente sin antes resguardar la evaluación Huanca actual (${huancaResult.reason})."
                        _uiState.update { state ->
                            state.copy(
                                persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                                persistenceStatusMessage = errMsg,
                                huancaSessionState = state.huancaSessionState.copy(
                                    isRoomPersistenceEnabled = true,
                                    persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                                    persistenceStatusMessage = "No se pudo guardar: ${huancaResult.reason}",
                                    lastSessionStatusMessage = errMsg
                                )
                            )
                        }
                        false
                    }
                }
            }
            if (!huancaSavedOk) {
                return false
            }
        }

        return saveExecutionMutex.withLock {
            val current = _uiState.value
            if (current.isReadOnlyConsultationMode) {
                return@withLock true
            }
            if (!hasClinicalContentOrPendingChanges(current)) {
                return@withLock true
            }
            val nextRev = maxOf(clinicalMutationCounter.get(), current.lastPersistedRevision) + 1L
            clinicalMutationCounter.set(nextRev)
            val saveResult = withContext(ioDispatcher + NonCancellable) {
                repo.saveEvaluation(
                    state = current,
                    requestedStatus = null,
                    markAsActiveDraft = false,
                    explicitRevision = nextRev
                )
            }
            return@withLock when (saveResult) {
                is SaveEvaluationResult.Success -> {
                    _uiState.update { state ->
                        state.copy(
                            persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                            lastSavedAtEpochMillis = saveResult.savedAtEpochMillis,
                            lastPersistedRevision = saveResult.monotonicRevision,
                            persistenceRecoveryErrorMessage = null
                        )
                    }
                    true
                }
                is SaveEvaluationResult.Failure -> {
                    _uiState.update { state ->
                        state.copy(
                            persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                            persistenceStatusMessage = "Error de guardado: no se puede cambiar de paciente sin antes resguardar la evaluación actual (${saveResult.reason})."
                        )
                    }
                    false
                }
            }
        }
    }

    /**
     * MEDIO-06 — LOTE 3 (Sección 6):
     * Inicia una «Nueva evaluación» correspondiente a un nuevo registro clínico / paciente:
     * 1. Comprueba que los cambios actuales hayan sido guardados en Room.
     * 2. Si ocurre un error de almacenamiento, impide el cambio silencioso de paciente.
     * 3. Conserva la evaluación anterior en Room.
     * 4. Crea un `evaluationUuid` nuevo y único.
     * 5. Crea un `CredEdiUiState` limpio sin copiar datos del paciente anterior.
     * 6. Reinicia respuestas EDI y notas clínicas.
     * 7. Deja peso, talla y perímetro cefálico estrictamente vacíos (`Double.NaN`).
     * 8. Muestra confirmación discreta de nueva evaluación iniciada.
     */
    fun startNewPatientEvaluation() {
        runBlocking(ioDispatcher) {
            startNewPatientEvaluationSuspend()
        }
    }

    suspend fun startNewPatientEvaluationSuspend(
        forceDiscardHuancaIfNeeded: Boolean = false
    ): Boolean {
        if (!forceDiscardHuancaIfNeeded && _uiState.value.huancaSessionState.hasAnyRecordedData) {
            requestHuancaDiscardConfirmation(HuancaPendingDiscardAction.StartNewPatientEvaluation)
            return false
        }
        autosaveDebounceJob?.cancel()
        huancaAutosaveDebounceJob?.cancel()
        val repo = persistenceRepository
        if (repo != null) {
            val savedOk = persistCurrentBeforePatientSwitchIfNeeded(repo)
            if (!savedOk) {
                return false
            }
            withContext(ioDispatcher) {
                repo.deactivateAllActiveDrafts()
                if (repo.hasHuancaPersistenceSupport) {
                    repo.deactivateAllActiveHuancaDrafts()
                }
            }
        }

        val current = _uiState.value
        var freshUuid = repo?.generateNewEvaluationUuid()
            ?: "EVAL_${java.util.UUID.randomUUID()}"
        if (freshUuid == current.evaluationUuid) {
            freshUuid = "EVAL_${java.util.UUID.randomUUID()}"
        }
        val freshSubjectUuid = repo?.generateNewPatientSubjectUuid(
            excludedUuids = setOfNotNull(current.patientIdentification.patientSubjectUuid)
        ) ?: PatientSubjectIdGenerator.generateUniqueSubjectUuid(
            excludedUuids = setOfNotNull(current.patientIdentification.patientSubjectUuid)
        )

        val updatedHistory = if (repo != null) {
            withContext(ioDispatcher) {
                repo.listSavedEvaluationSummaries()
            }
        } else {
            current.savedEvaluationHistory
        }

        clinicalMutationCounter.set(0L)
        huancaMutationCounter.set(0L)
        _uiState.value = CredEdiUiState(
            evaluationUuid = freshUuid,
            patientIdentification = PatientIdentificationData(
                patientSubjectUuid = freshSubjectUuid
            ),
            persistenceIndicatorState = AutosaveUiIndicatorState.IDLE,
            persistenceStatusMessage = "Nueva evaluación iniciada",
            lastSavedAtEpochMillis = null,
            lastPersistedRevision = 0L,
            wasRestoredFromPersistence = false,
            persistenceRecoveryErrorMessage = null,
            savedEvaluationHistory = updatedHistory,
            isEvaluationHistoryExpanded = current.isEvaluationHistoryExpanded,
            isReadOnlyConsultationMode = false,
            readOnlyEditableUnlockTrail = null,
            pendingDeleteEvaluationSummary = null,
            pendingDniChangePrompt = null,
            identityOperationStatusMessage = null,
            currentTab = current.currentTab,
            sexo = SexoBiologico.NINO,
            fechaNacimiento = "",
            fechaEvaluacion = ClinicalAgeCalculator.todayFormatted(),
            esPrematuro = false,
            egSemanas = 32,
            egDias = 0,
            pesoKg = Double.NaN,
            longitudCm = Double.NaN,
            perimetroCefalicoCm = Double.NaN,
            perimetroAbdominalCm = Double.NaN,
            pesoInput = "",
            longitudInput = "",
            perimetroCefalicoInput = "",
            perimetroAbdominalInput = "",
            ediEngineState = EdiPhase1SessionManager.createInitialState(1),
            ediAgeDiscrepancyResolution = null,
            ediManualGroupOverride = false,
            ediEgRegistrada = false,
            ediBirthMaturityCondition = EdiBirthMaturityCondition.UNSPECIFIED,
            huancaSessionState = HuancaEvaluationSessionState.createNewSession(
                excludedUuids = setOf(current.huancaSessionState.huancaEvaluationUuid),
                isRoomPersistenceEnabled = hasHuancaPersistence
            )
        )
        return true
    }

    /**
     * MEDIO-06 — LOTE 3D (Secciones 5 y 6):
     * Flujo seguro de creación de una nueva evaluación independiente con validación previa de
     * identificación del paciente:
     * 1. Valida nombre completo (campo único) y DNI numérico de 8 dígitos preservando ceros iniciales
     *    (o flujo explícito de identificación pendiente sin inventar ningún DNI).
     * 2. Verifica cambios pendientes de la evaluación actual y la persiste en Room antes del cambio.
     * 3. Si falla el guardado, aborta la creación y conserva intacta la evaluación actual.
     * 4. Genera un `evaluationUuid` nuevo e inicializa una evaluación completamente limpia
     *    (`Double.NaN` en peso/talla/PC, respuestas y notas EDI vacías), asociando nombre y DNI.
     * 5. Conserva intactas las evaluaciones previas y abre la pestaña Calculadora para continuar.
     */
    fun createNewPatientEvaluationWithIdentification(
        fullName: String,
        dni: String,
        allowPendingIdentification: Boolean = false
    ): NewEvaluationCreationResult {
        return runBlocking(ioDispatcher) {
            createNewPatientEvaluationWithIdentificationSuspend(
                fullName = fullName,
                dni = dni,
                allowPendingIdentification = allowPendingIdentification
            )
        }
    }

    suspend fun createNewPatientEvaluationWithIdentificationSuspend(
        fullName: String,
        dni: String,
        allowPendingIdentification: Boolean = false,
        forceDiscardHuancaIfNeeded: Boolean = false
    ): NewEvaluationCreationResult {
        val cleanName = fullName.replace("\r", " ").replace("\n", " ").trim()
        val rawDni = dni.trim()

        val finalDni = if (allowPendingIdentification) {
            if (rawDni.isNotEmpty() && (rawDni.length != 8 || !rawDni.all { it.isDigit() })) {
                return NewEvaluationCreationResult.ValidationError(
                    "Si ingresa un DNI debe contener exactamente 8 dígitos numéricos, o déjelo vacío para identificación pendiente."
                )
            }
            ""
        } else {
            if (cleanName.isEmpty()) {
                return NewEvaluationCreationResult.ValidationError(
                    "Ingrese el nombre completo y apellidos del paciente antes de crear la evaluación."
                )
            }
            if (rawDni.length != 8 || !rawDni.all { it.isDigit() }) {
                return NewEvaluationCreationResult.ValidationError(
                    "Ingrese un DNI peruano válido de 8 dígitos numéricos (se conservan los ceros iniciales) o marque «Identificación pendiente»."
                )
            }
            rawDni
        }

        if (!forceDiscardHuancaIfNeeded && _uiState.value.huancaSessionState.hasAnyRecordedData) {
            requestHuancaDiscardConfirmation(
                HuancaPendingDiscardAction.CreateNewPatientWithIdentification(
                    fullName = cleanName,
                    dni = finalDni,
                    allowPendingIdentification = allowPendingIdentification
                )
            )
            return NewEvaluationCreationResult.ValidationError(HUANCA_UNSAVED_DISCARD_WARNING_MESSAGE)
        }

        autosaveDebounceJob?.cancel()
        huancaAutosaveDebounceJob?.cancel()
        val repo = persistenceRepository
        val previousState = _uiState.value
        val previousMutationCount = clinicalMutationCounter.get()
        val previousHuancaMutationCount = huancaMutationCounter.get()

        if (repo != null) {
            val savedOk = persistCurrentBeforePatientSwitchIfNeeded(repo)
            if (!savedOk) {
                val errMsg = _uiState.value.persistenceStatusMessage
                    ?: "Error de guardado: no se pudo guardar la evaluación actual antes de crear una nueva."
                return NewEvaluationCreationResult.PersistenceError(errMsg)
            }
            try {
                withContext(ioDispatcher) {
                    repo.deactivateAllActiveDrafts()
                    if (repo.hasHuancaPersistenceSupport) {
                        repo.deactivateAllActiveHuancaDrafts()
                    }
                }
            } catch (t: Throwable) {
                val errMsg = "Error de guardado: no se pudo preparar el nuevo registro (${t.message ?: t::class.simpleName})."
                _uiState.update { state ->
                    state.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = errMsg
                    )
                }
                return NewEvaluationCreationResult.PersistenceError(errMsg)
            }
        }

        var freshUuid = repo?.generateNewEvaluationUuid()
            ?: "EVAL_${java.util.UUID.randomUUID()}"
        if (freshUuid == previousState.evaluationUuid) {
            freshUuid = "EVAL_${java.util.UUID.randomUUID()}"
        }
        val freshSubjectUuid = repo?.generateNewPatientSubjectUuid(
            excludedUuids = setOfNotNull(previousState.patientIdentification.patientSubjectUuid)
        ) ?: PatientSubjectIdGenerator.generateUniqueSubjectUuid(
            excludedUuids = setOfNotNull(previousState.patientIdentification.patientSubjectUuid)
        )

        // Room v3: registrar transaccionalmente la identidad estable ANTES de mutar _uiState
        if (repo != null && repo.hasPatientIdentityLinkSupport) {
            val linkResult = withContext(ioDispatcher + NonCancellable) {
                repo.registerInitialOrSubsequentControlIdentityLinks(
                    patientSubjectUuid = freshSubjectUuid,
                    linkedCredEvaluationUuid = freshUuid,
                    dniTrimmed = finalDni,
                    patientAliasSnapshot = cleanName,
                    birthDateSnapshot = "",
                    reason = PatientIdentityLinkReason.INITIAL_PATIENT_REGISTRATION,
                    confirmationDescription = if (allowPendingIdentification) {
                        "Alta confirmada de nuevo paciente con identificación pendiente"
                    } else {
                        "Alta confirmada de nuevo paciente con DNI verificado"
                    }
                )
            }
            when (linkResult) {
                is PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient -> {
                    _uiState.value = previousState.copy(
                        identityOperationStatusMessage = linkResult.message
                    )
                    return NewEvaluationCreationResult.ValidationError(linkResult.message)
                }
                is PatientIdentityLinkOperationResult.ValidationError -> {
                    _uiState.value = previousState.copy(
                        identityOperationStatusMessage = linkResult.reason
                    )
                    return NewEvaluationCreationResult.ValidationError(linkResult.reason)
                }
                is PatientIdentityLinkOperationResult.Failure -> {
                    _uiState.value = previousState.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = linkResult.reason,
                        identityOperationStatusMessage = linkResult.reason
                    )
                    return NewEvaluationCreationResult.PersistenceError(linkResult.reason)
                }
                is PatientIdentityLinkOperationResult.Success -> Unit
            }
        }

        val initialPatientHuancaHistory = if (repo != null && repo.hasHuancaPersistenceSupport && finalDni.length == 8) {
            withContext(ioDispatcher) {
                repo.listSavedHuancaSummariesForPatient(
                    linkedCredEvaluationUuid = freshUuid,
                    dniTrimmed = finalDni,
                    patientSubjectUuid = freshSubjectUuid
                )
            }
        } else {
            emptyList()
        }

        val cleanNewState = CredEdiUiState(
            evaluationUuid = freshUuid,
            patientIdentification = PatientIdentificationData(
                patientIdentifierOrAlias = cleanName,
                clinicalRecordCode = finalDni,
                generalClinicalNote = "",
                patientSubjectUuid = freshSubjectUuid
            ),
            persistenceIndicatorState = AutosaveUiIndicatorState.IDLE,
            persistenceStatusMessage = if (allowPendingIdentification) {
                "Nueva evaluación creada con identificación pendiente"
            } else {
                "Nueva evaluación creada"
            },
            lastSavedAtEpochMillis = null,
            lastPersistedRevision = 0L,
            wasRestoredFromPersistence = false,
            persistenceRecoveryErrorMessage = null,
            savedEvaluationHistory = previousState.savedEvaluationHistory,
            isEvaluationHistoryExpanded = false,
            isReadOnlyConsultationMode = false,
            readOnlyEditableUnlockTrail = null,
            pendingDeleteEvaluationSummary = null,
            pendingDniChangePrompt = null,
            identityOperationStatusMessage = null,
            currentTab = AppTab.CALCULADORA,
            sexo = SexoBiologico.NINO,
            fechaNacimiento = "",
            fechaEvaluacion = ClinicalAgeCalculator.todayFormatted(),
            esPrematuro = false,
            egSemanas = 32,
            egDias = 0,
            pesoKg = Double.NaN,
            longitudCm = Double.NaN,
            perimetroCefalicoCm = Double.NaN,
            perimetroAbdominalCm = Double.NaN,
            pesoInput = "",
            longitudInput = "",
            perimetroCefalicoInput = "",
            perimetroAbdominalInput = "",
            ediEngineState = EdiPhase1SessionManager.createInitialState(1),
            ediAgeDiscrepancyResolution = null,
            ediManualGroupOverride = false,
            ediEgRegistrada = false,
            ediBirthMaturityCondition = EdiBirthMaturityCondition.UNSPECIFIED,
            huancaSessionState = HuancaEvaluationSessionState.createNewSession(
                excludedUuids = setOf(previousState.huancaSessionState.huancaEvaluationUuid),
                isRoomPersistenceEnabled = hasHuancaPersistence
            ).copy(
                savedPatientHuancaHistory = initialPatientHuancaHistory
            )
        )

        if (repo != null) {
            val initialSaveResult = saveExecutionMutex.withLock {
                withContext(ioDispatcher + NonCancellable) {
                    repo.saveEvaluation(
                        state = cleanNewState,
                        requestedStatus = null,
                        markAsActiveDraft = true,
                        explicitRevision = 1L
                    )
                }
            }
            when (initialSaveResult) {
                is SaveEvaluationResult.Success -> {
                    val refreshedHistory = withContext(ioDispatcher) {
                        repo.listSavedEvaluationSummaries()
                    }
                    clinicalMutationCounter.set(initialSaveResult.monotonicRevision)
                    huancaMutationCounter.set(0L)
                    _uiState.value = cleanNewState.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                        lastSavedAtEpochMillis = initialSaveResult.savedAtEpochMillis,
                        lastPersistedRevision = initialSaveResult.monotonicRevision,
                        savedEvaluationHistory = refreshedHistory
                    )
                    return NewEvaluationCreationResult.Success(freshUuid)
                }
                is SaveEvaluationResult.Failure -> {
                    clinicalMutationCounter.set(previousMutationCount)
                    huancaMutationCounter.set(previousHuancaMutationCount)
                    val errMsg = "Error de guardado: no se pudo crear la nueva evaluación (${initialSaveResult.reason})."
                    _uiState.value = previousState.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = errMsg
                    )
                    return NewEvaluationCreationResult.PersistenceError(errMsg)
                }
            }
        } else {
            clinicalMutationCounter.set(0L)
            huancaMutationCounter.set(0L)
            _uiState.value = cleanNewState
            return NewEvaluationCreationResult.Success(freshUuid)
        }
    }

    /**
     * MEDIO-06 — LOTE 3 (Sección 5.A):
     * Acción «Continuar» del historial para evaluaciones pendientes o incompletas.
     * - Guarda primero la evaluación activa si tiene cambios o contenido clínico; si falla, aborta el cambio.
     * - Carga el registro seleccionado desde Room, verifica integridad criptográfica AES-256-GCM + SHA-256
     *   y versión de esquema, restaura todas sus respuestas, notas, retrocesos y antropometría (`Double.NaN`
     *   para mediciones vacías), recalcula semáforo y diagnósticos OMS y muestra «Evaluación recuperada».
     */
    fun continueEvaluationFromHistory(targetEvaluationUuid: String) {
        runBlocking(ioDispatcher) {
            continueEvaluationFromHistorySuspend(targetEvaluationUuid)
        }
    }

    suspend fun continueEvaluationFromHistorySuspend(
        targetEvaluationUuid: String,
        forceDiscardHuancaIfNeeded: Boolean = false
    ): Boolean {
        val repo = persistenceRepository ?: return false
        val cleanTargetUuid = targetEvaluationUuid.trim()
        if (cleanTargetUuid.isEmpty()) return false

        val current = _uiState.value
        if (
            cleanTargetUuid != current.evaluationUuid &&
            !forceDiscardHuancaIfNeeded &&
            current.huancaSessionState.hasAnyRecordedData
        ) {
            requestHuancaDiscardConfirmation(
                HuancaPendingDiscardAction.ContinueEvaluationFromHistory(cleanTargetUuid)
            )
            return false
        }

        autosaveDebounceJob?.cancel()
        huancaAutosaveDebounceJob?.cancel()
        if (cleanTargetUuid != current.evaluationUuid) {
            val savedOk = persistCurrentBeforePatientSwitchIfNeeded(repo)
            if (!savedOk) {
                return false
            }
        }

        val loadResult = withContext(ioDispatcher) {
            repo.loadEvaluationByUuid(cleanTargetUuid)
        }
        return when (loadResult) {
            is LoadEvaluationResult.Success -> {
                val record = loadResult.record
                if (record.restoredUiState.evaluationUuid != cleanTargetUuid) {
                    _uiState.update { state ->
                        state.copy(
                            persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                            persistenceStatusMessage = "Error de seguridad: el identificador de la evaluación restaurada no coincide con el solicitado."
                        )
                    }
                    return false
                }
                val updatedHistory = withContext(ioDispatcher) {
                    repo.selectActiveDraft(cleanTargetUuid)
                    repo.listSavedEvaluationSummaries()
                }
                val restoredSynced = syncEdiTemplateQuestions(record.restoredUiState)
                val resolvedSubjectUuid = restoredSynced.patientIdentification.patientSubjectUuid
                    ?: if (repo.hasPatientIdentityLinkSupport) {
                        withContext(ioDispatcher) {
                            repo.findActiveLinkByCredEvaluationUuid(cleanTargetUuid)
                                ?.metadata
                                ?.patientSubjectUuid
                        }
                    } else {
                        null
                    }
                clinicalMutationCounter.set(record.summary.monotonicRevision)
                val baseNewState = restoredSynced.copy(
                    patientIdentification = restoredSynced.patientIdentification.copy(
                        patientSubjectUuid = resolvedSubjectUuid
                    ),
                    currentTab = current.currentTab,
                    persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                    persistenceStatusMessage = "Evaluación recuperada",
                    lastSavedAtEpochMillis = record.summary.updatedAtEpochMillis,
                    lastPersistedRevision = record.summary.monotonicRevision,
                    wasRestoredFromPersistence = true,
                    persistenceRecoveryErrorMessage = null,
                    savedEvaluationHistory = updatedHistory,
                    isEvaluationHistoryExpanded = current.isEvaluationHistoryExpanded,
                    isReadOnlyConsultationMode = false,
                    readOnlyEditableUnlockTrail = null,
                    pendingDeleteEvaluationSummary = null,
                    pendingDniChangePrompt = null,
                    sharedActivePatientStatus = current.sharedActivePatientStatus,
                    activePatientMaster = current.activePatientMaster,
                    registeredPatientMasters = current.registeredPatientMasters,
                    filteredPatientEdiHistory = current.filteredPatientEdiHistory,
                    unlinkedLegacyEdiEvaluationsCount = current.unlinkedLegacyEdiEvaluationsCount,
                    huancaSessionState = if (cleanTargetUuid != current.evaluationUuid) {
                        HuancaEvaluationSessionState.createNewSession(
                            excludedUuids = setOf(current.huancaSessionState.huancaEvaluationUuid),
                            isRoomPersistenceEnabled = repo.hasHuancaPersistenceSupport
                        )
                    } else {
                        current.huancaSessionState
                    }
                )
                _uiState.value = if (cleanTargetUuid != current.evaluationUuid && repo.hasHuancaPersistenceSupport) {
                    withContext(ioDispatcher) {
                        restoreHuancaSessionForPatientInternal(
                            repo = repo,
                            targetState = baseNewState,
                            allowGlobalActiveDraftFallback = false
                        )
                    }
                } else {
                    baseNewState
                }
                true
            }

            is LoadEvaluationResult.CorruptedOrUnreadable -> {
                _uiState.update { state ->
                    state.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = "No se pudo recuperar la evaluación seleccionada: ${loadResult.reason}",
                        persistenceRecoveryErrorMessage = loadResult.reason
                    )
                }
                false
            }

            is LoadEvaluationResult.NotFound -> {
                _uiState.update { state ->
                    state.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = "La evaluación solicitada no existe en el almacenamiento local."
                    )
                }
                false
            }
        }
    }

    /**
     * MEDIO-06 — LOTE 3 (Sección 5.B):
     * Acción «Ver» del historial para evaluaciones completadas.
     * - Abre el registro para consulta en modo de solo lectura (`isReadOnlyConsultationMode = true`),
     *   impidiendo modificaciones accidentales a sus respuestas o a su resultado definitivo.
     * - Si se requiere editar posteriormente, el usuario debe pulsar explícitamente «Habilitar edición clínica».
     */
    fun viewCompletedEvaluationFromHistory(targetEvaluationUuid: String) {
        runBlocking(ioDispatcher) {
            viewCompletedEvaluationFromHistorySuspend(targetEvaluationUuid)
        }
    }

    suspend fun viewCompletedEvaluationFromHistorySuspend(
        targetEvaluationUuid: String,
        forceDiscardHuancaIfNeeded: Boolean = false
    ): Boolean {
        val repo = persistenceRepository ?: return false
        val cleanTargetUuid = targetEvaluationUuid.trim()
        if (cleanTargetUuid.isEmpty()) return false

        val current = _uiState.value
        if (
            cleanTargetUuid != current.evaluationUuid &&
            !forceDiscardHuancaIfNeeded &&
            current.huancaSessionState.hasAnyRecordedData
        ) {
            requestHuancaDiscardConfirmation(
                HuancaPendingDiscardAction.ViewCompletedEvaluationFromHistory(cleanTargetUuid)
            )
            return false
        }

        autosaveDebounceJob?.cancel()
        huancaAutosaveDebounceJob?.cancel()
        if (cleanTargetUuid != current.evaluationUuid) {
            val savedOk = persistCurrentBeforePatientSwitchIfNeeded(repo)
            if (!savedOk) {
                return false
            }
        }

        val loadResult = withContext(ioDispatcher) {
            repo.loadEvaluationByUuid(cleanTargetUuid)
        }
        return when (loadResult) {
            is LoadEvaluationResult.Success -> {
                val record = loadResult.record
                if (record.restoredUiState.evaluationUuid != cleanTargetUuid) {
                    _uiState.update { state ->
                        state.copy(
                            persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                            persistenceStatusMessage = "Error de seguridad: el identificador de la evaluación consultada no coincide con el solicitado."
                        )
                    }
                    return false
                }
                val updatedHistory = withContext(ioDispatcher) {
                    repo.selectActiveDraft(cleanTargetUuid)
                    repo.listSavedEvaluationSummaries()
                }
                val restoredSynced = syncEdiTemplateQuestions(record.restoredUiState)
                val resolvedSubjectUuid = restoredSynced.patientIdentification.patientSubjectUuid
                    ?: if (repo.hasPatientIdentityLinkSupport) {
                        withContext(ioDispatcher) {
                            repo.findActiveLinkByCredEvaluationUuid(cleanTargetUuid)
                                ?.metadata
                                ?.patientSubjectUuid
                        }
                    } else {
                        null
                    }
                clinicalMutationCounter.set(record.summary.monotonicRevision)
                val baseNewState = restoredSynced.copy(
                    patientIdentification = restoredSynced.patientIdentification.copy(
                        patientSubjectUuid = resolvedSubjectUuid
                    ),
                    currentTab = current.currentTab,
                    persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                    persistenceStatusMessage = "Evaluación recuperada en modo consulta (solo lectura)",
                    lastSavedAtEpochMillis = record.summary.updatedAtEpochMillis,
                    lastPersistedRevision = record.summary.monotonicRevision,
                    wasRestoredFromPersistence = true,
                    persistenceRecoveryErrorMessage = null,
                    savedEvaluationHistory = updatedHistory,
                    isEvaluationHistoryExpanded = current.isEvaluationHistoryExpanded,
                    isReadOnlyConsultationMode = true,
                    readOnlyEditableUnlockTrail = null,
                    pendingDeleteEvaluationSummary = null,
                    pendingDniChangePrompt = null,
                    sharedActivePatientStatus = current.sharedActivePatientStatus,
                    activePatientMaster = current.activePatientMaster,
                    registeredPatientMasters = current.registeredPatientMasters,
                    filteredPatientEdiHistory = current.filteredPatientEdiHistory,
                    unlinkedLegacyEdiEvaluationsCount = current.unlinkedLegacyEdiEvaluationsCount,
                    huancaSessionState = if (cleanTargetUuid != current.evaluationUuid) {
                        HuancaEvaluationSessionState.createNewSession(
                            excludedUuids = setOf(current.huancaSessionState.huancaEvaluationUuid),
                            isRoomPersistenceEnabled = repo.hasHuancaPersistenceSupport
                        )
                    } else {
                        current.huancaSessionState
                    }
                )
                _uiState.value = if (cleanTargetUuid != current.evaluationUuid && repo.hasHuancaPersistenceSupport) {
                    withContext(ioDispatcher) {
                        restoreHuancaSessionForPatientInternal(
                            repo = repo,
                            targetState = baseNewState,
                            allowGlobalActiveDraftFallback = false
                        )
                    }
                } else {
                    baseNewState
                }
                true
            }

            is LoadEvaluationResult.CorruptedOrUnreadable -> {
                _uiState.update { state ->
                    state.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = "No se pudo abrir la evaluación seleccionada: ${loadResult.reason}",
                        persistenceRecoveryErrorMessage = loadResult.reason
                    )
                }
                false
            }

            is LoadEvaluationResult.NotFound -> {
                _uiState.update { state ->
                    state.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = "La evaluación solicitada no existe en el almacenamiento local."
                    )
                }
                false
            }
        }
    }

    /**
     * Desbloquea explícitamente la edición de una evaluación completada abierta mediante «Ver»,
     * registrando la trazabilidad del cambio sin sobrescribir silenciosamente el resultado previo.
     */
    fun enableEditingForViewedCompletedEvaluation(
        reason: String = "Edición clínica autorizada explícitamente por el profesional"
    ) {
        val cleanReason = reason.trim().ifEmpty {
            "Edición clínica autorizada explícitamente por el profesional"
        }
        _uiState.update { state ->
            if (!state.isReadOnlyConsultationMode) {
                state
            } else {
                state.copy(
                    isReadOnlyConsultationMode = false,
                    readOnlyEditableUnlockTrail = "Edición habilitada explícitamente: $cleanReason",
                    persistenceStatusMessage = "Edición clínica habilitada ($cleanReason)."
                )
            }
        }
    }

    /**
     * MEDIO-06 — LOTE 3 (Sección 5.C):
     * Solicita eliminar una evaluación del historial abriendo el diálogo de confirmación explícita.
     */
    fun requestDeleteEvaluationFromHistory(targetEvaluationUuid: String) {
        val cleanUuid = targetEvaluationUuid.trim()
        if (cleanUuid.isEmpty()) return
        val repo = persistenceRepository
        val currentList = if (repo != null) {
            try {
                runBlocking(ioDispatcher) {
                    repo.listSavedEvaluationSummaries()
                }
            } catch (_: Throwable) {
                _uiState.value.savedEvaluationHistory
            }
        } else {
            _uiState.value.savedEvaluationHistory
        }
        val summary = currentList.firstOrNull { it.evaluationUuid == cleanUuid }
            ?: _uiState.value.savedEvaluationHistory.firstOrNull { it.evaluationUuid == cleanUuid }
            ?: return
        _uiState.update { state ->
            state.copy(
                savedEvaluationHistory = currentList,
                pendingDeleteEvaluationSummary = summary
            )
        }
    }

    fun cancelDeleteEvaluationFromHistory() {
        _uiState.update { state ->
            state.copy(pendingDeleteEvaluationSummary = null)
        }
    }

    /**
     * Confirma la eliminación exclusiva de la evaluación seleccionada en `pendingDeleteEvaluationSummary`,
     * actualizando inmediatamente el historial sin afectar a las demás evaluaciones.
     */
    fun confirmDeleteEvaluationFromHistory() {
        runBlocking(ioDispatcher) {
            confirmDeleteEvaluationFromHistorySuspend()
        }
    }

    suspend fun confirmDeleteEvaluationFromHistorySuspend(
        forceDiscardHuancaIfNeeded: Boolean = false
    ): Boolean {
        val repo = persistenceRepository ?: return false
        val pending = _uiState.value.pendingDeleteEvaluationSummary ?: return false
        val targetUuid = pending.evaluationUuid
        val deletingActiveEvaluation = targetUuid == _uiState.value.evaluationUuid
        if (
            deletingActiveEvaluation &&
            !forceDiscardHuancaIfNeeded &&
            _uiState.value.huancaSessionState.hasAnyRecordedData
        ) {
            requestHuancaDiscardConfirmation(
                HuancaPendingDiscardAction.ConfirmDeleteActiveEvaluationFromHistory
            )
            return false
        }
        if (deletingActiveEvaluation) {
            autosaveDebounceJob?.cancel()
        }

        val (deletedOk, updatedHistory) = withContext(ioDispatcher) {
            val ok = repo.deleteEvaluation(targetUuid)
            val list = repo.listSavedEvaluationSummaries()
            ok to list
        }
        if (!deletedOk) {
            _uiState.update { state ->
                state.copy(
                    pendingDeleteEvaluationSummary = null,
                    persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                    persistenceStatusMessage = "No se pudo eliminar la evaluación seleccionada."
                )
            }
            return false
        }

        val current = _uiState.value
        if (deletingActiveEvaluation) {
            val freshUuid = repo.generateNewEvaluationUuid()
            clinicalMutationCounter.set(0L)
            _uiState.value = CredEdiUiState(
                evaluationUuid = freshUuid,
                patientIdentification = PatientIdentificationData(),
                persistenceIndicatorState = AutosaveUiIndicatorState.IDLE,
                persistenceStatusMessage = "Evaluación eliminada del historial local",
                lastSavedAtEpochMillis = null,
                lastPersistedRevision = 0L,
                wasRestoredFromPersistence = false,
                persistenceRecoveryErrorMessage = null,
                savedEvaluationHistory = updatedHistory,
                isEvaluationHistoryExpanded = current.isEvaluationHistoryExpanded,
                isReadOnlyConsultationMode = false,
                readOnlyEditableUnlockTrail = null,
                pendingDeleteEvaluationSummary = null,
                currentTab = current.currentTab,
                sexo = SexoBiologico.NINO,
                fechaNacimiento = "",
                fechaEvaluacion = ClinicalAgeCalculator.todayFormatted(),
                esPrematuro = false,
                egSemanas = 32,
                egDias = 0,
                pesoKg = Double.NaN,
                longitudCm = Double.NaN,
                perimetroCefalicoCm = Double.NaN,
                perimetroAbdominalCm = Double.NaN,
                pesoInput = "",
                longitudInput = "",
                perimetroCefalicoInput = "",
                perimetroAbdominalInput = "",
                ediEngineState = EdiPhase1SessionManager.createInitialState(1),
                ediAgeDiscrepancyResolution = null,
                ediManualGroupOverride = false,
                ediEgRegistrada = false,
                ediBirthMaturityCondition = EdiBirthMaturityCondition.UNSPECIFIED,
                huancaSessionState = HuancaEvaluationSessionState.createNewSession(
                    excludedUuids = setOf(current.huancaSessionState.huancaEvaluationUuid)
                )
            )
        } else {
            _uiState.update { state ->
                state.copy(
                    savedEvaluationHistory = updatedHistory,
                    pendingDeleteEvaluationSummary = null,
                    persistenceStatusMessage = "Evaluación eliminada del historial local"
                )
            }
        }
        return true
    }

    /**
     * Actualiza los datos identificatorios opcionales del paciente / expediente vinculados al UUID actual,
     * preservando siempre el `patientSubjectUuid` existente.
     */
    fun updatePatientIdentification(
        patientIdentifierOrAlias: String = _uiState.value.patientIdentification.patientIdentifierOrAlias,
        clinicalRecordCode: String = _uiState.value.patientIdentification.clinicalRecordCode,
        generalClinicalNote: String = _uiState.value.patientIdentification.generalClinicalNote
    ) {
        updateClinicalState { state ->
            state.copy(
                patientIdentification = state.patientIdentification.copy(
                    patientIdentifierOrAlias = patientIdentifierOrAlias,
                    clinicalRecordCode = clinicalRecordCode,
                    generalClinicalNote = generalClinicalNote
                )
            )
        }
    }

    /**
     * MEDIO-06 — LOTE 3C:
     * Actualiza «Nombres y Apellidos» en un único campo de identificación del paciente en Calculadora,
     * conectado al estado global y al autoguardado cifrado de la evaluación activa.
     */
    fun updatePatientFullName(fullName: String) {
        val sanitizedName = fullName.replace("\r", " ").replace("\n", " ")
        updateClinicalState { state ->
            state.copy(
                patientIdentification = state.patientIdentification.copy(
                    patientIdentifierOrAlias = sanitizedName
                )
            )
        }
    }

    /**
     * MEDIO-06 — LOTE 3C:
     * Actualiza el DNI del paciente conservando estrictamente hasta 8 dígitos numéricos
     * y preservando ceros iniciales (p. ej. "00451234").
     */
    fun updatePatientDni(rawDni: String) {
        val sanitizedDni = rawDni.filter { it.isDigit() }.take(8)
        val currentState = _uiState.value
        val currentDni = currentState.patientIdentification.dniTrimmed
        val changedCompleteDniWithHuancaData =
            currentDni.length == 8 &&
                sanitizedDni.length == 8 &&
                sanitizedDni != currentDni &&
                currentState.huancaSessionState.hasAnyRecordedData
        if (changedCompleteDniWithHuancaData) {
            requestHuancaDiscardConfirmation(
                HuancaPendingDiscardAction.ChangePatientDni(sanitizedDni)
            )
            return
        }
        updateClinicalState { state ->
            state.copy(
                patientIdentification = state.patientIdentification.copy(
                    clinicalRecordCode = sanitizedDni
                )
            )
        }
    }

    private fun applyConfirmedPatientDniChange(sanitizedDni: String) {
        updateClinicalState { state ->
            state.copy(
                patientIdentification = state.patientIdentification.copy(
                    clinicalRecordCode = sanitizedDni
                ),
                huancaSessionState = HuancaEvaluationSessionState.createNewSession(
                    excludedUuids = setOf(state.huancaSessionState.huancaEvaluationUuid)
                )
            )
        }
    }

    // =========================================================================
    // ROOM v3 (HALLAZGOS 1A y 1B — IDENTIDAD ESTABLE DE PACIENTE):
    // FLUJOS CLÍNICOS TRANSACCIONALES DE CONTROLES SUCESIVOS, DNI POSTERIOR,
    // CORRECCIÓN DE ERROR TIPOGRÁFICO, VINCULACIÓN HISTÓRICA Y REVOCACIÓN
    // =========================================================================

    /**
     * Inicia un nuevo control CRED subsiguiente para el MISMO paciente:
     * - Conserva íntegramente `patientSubjectUuid`, identificación, sexo, fecha de nacimiento
     *   y condición de prematuridad/edad gestacional del paciente.
     * - Guarda previamente la evaluación activa (CRED/EDI y Huanca Test) si tiene datos pendientes.
     * - Genera un nuevo `evaluationUuid` (control CRED) y un nuevo `huancaEvaluationUuid`
     *   completamente independientes del `patientSubjectUuid`.
     * - Registra transaccionalmente el vínculo `CRED_CONTROL_UUID` en `persisted_patient_identity_links`
     *   ANTES de actualizar `_uiState`.
     */
    suspend fun startNewCredControlForSamePatientSuspend(
        fechaEvaluacion: String = ClinicalAgeCalculator.todayFormatted(),
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE
    ): NewEvaluationCreationResult {
        autosaveDebounceJob?.cancel()
        huancaAutosaveDebounceJob?.cancel()
        val repo = persistenceRepository
        val previousState = _uiState.value
        val existingSubjectUuid = previousState.patientIdentification.patientSubjectUuid

        if (repo != null) {
            val savedOk = persistCurrentBeforePatientSwitchIfNeeded(repo)
            if (!savedOk) {
                val errMsg = _uiState.value.persistenceStatusMessage
                    ?: "No se pudo resguardar el control actual antes de iniciar el siguiente control del mismo paciente."
                return NewEvaluationCreationResult.PersistenceError(errMsg)
            }
            withContext(ioDispatcher) {
                repo.deactivateAllActiveDrafts()
                if (repo.hasHuancaPersistenceSupport) {
                    repo.deactivateAllActiveHuancaDrafts()
                }
            }
        }

        var freshCredUuid = repo?.generateNewEvaluationUuid()
            ?: "EVAL_${java.util.UUID.randomUUID()}"
        if (freshCredUuid == previousState.evaluationUuid) {
            freshCredUuid = "EVAL_${java.util.UUID.randomUUID()}"
        }

        if (repo != null && repo.hasPatientIdentityLinkSupport && existingSubjectUuid != null) {
            // Garantizar que tanto el control previo como el nuevo pertenezcan al mismo sujeto estable
            val linkResult = withContext(ioDispatcher + NonCancellable) {
                repo.registerInitialOrSubsequentControlIdentityLinks(
                    patientSubjectUuid = existingSubjectUuid,
                    linkedCredEvaluationUuid = previousState.evaluationUuid,
                    dniTrimmed = previousState.patientIdentification.dniTrimmed,
                    patientAliasSnapshot = previousState.patientIdentification.fullNameTrimmed,
                    birthDateSnapshot = previousState.fechaNacimiento,
                    reason = PatientIdentityLinkReason.INITIAL_PATIENT_REGISTRATION,
                    professionalIdentifierOrRole = professionalIdentifierOrRole,
                    confirmationDescription = "Verificación de control CRED previo del mismo paciente"
                )
                repo.registerInitialOrSubsequentControlIdentityLinks(
                    patientSubjectUuid = existingSubjectUuid,
                    linkedCredEvaluationUuid = freshCredUuid,
                    dniTrimmed = previousState.patientIdentification.dniTrimmed,
                    patientAliasSnapshot = previousState.patientIdentification.fullNameTrimmed,
                    birthDateSnapshot = previousState.fechaNacimiento,
                    reason = PatientIdentityLinkReason.SUBSEQUENT_CRED_CONTROL_SAME_PATIENT,
                    professionalIdentifierOrRole = professionalIdentifierOrRole,
                    confirmationDescription = "Nuevo control CRED subsiguiente del mismo paciente"
                )
            }
            when (linkResult) {
                is PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient -> {
                    _uiState.value = previousState.copy(identityOperationStatusMessage = linkResult.message)
                    return NewEvaluationCreationResult.ValidationError(linkResult.message)
                }
                is PatientIdentityLinkOperationResult.ValidationError -> {
                    _uiState.value = previousState.copy(identityOperationStatusMessage = linkResult.reason)
                    return NewEvaluationCreationResult.ValidationError(linkResult.reason)
                }
                is PatientIdentityLinkOperationResult.Failure -> {
                    _uiState.value = previousState.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = linkResult.reason,
                        identityOperationStatusMessage = linkResult.reason
                    )
                    return NewEvaluationCreationResult.PersistenceError(linkResult.reason)
                }
                is PatientIdentityLinkOperationResult.Success -> Unit
            }
        }

        val patientHuancaHistory = if (repo != null && repo.hasHuancaPersistenceSupport) {
            withContext(ioDispatcher) {
                repo.listSavedHuancaSummariesForPatient(
                    linkedCredEvaluationUuid = freshCredUuid,
                    dniTrimmed = previousState.patientIdentification.dniTrimmed,
                    patientSubjectUuid = existingSubjectUuid
                )
            }
        } else {
            emptyList()
        }

        val nextControlBase = syncEdiTemplateQuestions(
            CredEdiUiState(
                evaluationUuid = freshCredUuid,
                patientIdentification = previousState.patientIdentification.copy(
                    generalClinicalNote = ""
                ),
                persistenceIndicatorState = AutosaveUiIndicatorState.IDLE,
                persistenceStatusMessage = "Nuevo control CRED iniciado para el mismo paciente",
                lastSavedAtEpochMillis = null,
                lastPersistedRevision = 0L,
                wasRestoredFromPersistence = false,
                persistenceRecoveryErrorMessage = null,
                savedEvaluationHistory = previousState.savedEvaluationHistory,
                isEvaluationHistoryExpanded = previousState.isEvaluationHistoryExpanded,
                isReadOnlyConsultationMode = false,
                readOnlyEditableUnlockTrail = null,
                pendingDeleteEvaluationSummary = null,
                pendingDniChangePrompt = null,
                identityOperationStatusMessage = "Control CRED vinculado al mismo paciente (ID sujeto ${previousState.patientIdentification.shortSubjectCode}).",
                currentTab = previousState.currentTab,
                sexo = previousState.sexo,
                fechaNacimiento = previousState.fechaNacimiento,
                fechaEvaluacion = fechaEvaluacion,
                esPrematuro = previousState.esPrematuro,
                egSemanas = previousState.egSemanas,
                egDias = previousState.egDias,
                pesoKg = Double.NaN,
                longitudCm = Double.NaN,
                perimetroCefalicoCm = Double.NaN,
                perimetroAbdominalCm = Double.NaN,
                pesoInput = "",
                longitudInput = "",
                perimetroCefalicoInput = "",
                perimetroAbdominalInput = "",
                ediEngineState = EdiPhase1SessionManager.createInitialState(1),
                ediAgeDiscrepancyResolution = null,
                ediManualGroupOverride = false,
                ediEgRegistrada = previousState.ediEgRegistrada,
                ediBirthMaturityCondition = previousState.ediBirthMaturityCondition,
                huancaSessionState = HuancaEvaluationSessionState.createNewSession(
                    excludedUuids = (patientHuancaHistory.map { it.huancaEvaluationUuid }.toSet() +
                        previousState.huancaSessionState.huancaEvaluationUuid),
                    isRoomPersistenceEnabled = hasHuancaPersistence
                ).copy(
                    savedPatientHuancaHistory = patientHuancaHistory
                )
            )
        )

        if (repo != null) {
            val saveRes = saveExecutionMutex.withLock {
                withContext(ioDispatcher + NonCancellable) {
                    repo.saveEvaluation(
                        state = nextControlBase,
                        requestedStatus = null,
                        markAsActiveDraft = true,
                        explicitRevision = 1L
                    )
                }
            }
            return when (saveRes) {
                is SaveEvaluationResult.Success -> {
                    val refreshedHistory = withContext(ioDispatcher) {
                        repo.listSavedEvaluationSummaries()
                    }
                    clinicalMutationCounter.set(saveRes.monotonicRevision)
                    huancaMutationCounter.set(0L)
                    _uiState.value = nextControlBase.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                        lastSavedAtEpochMillis = saveRes.savedAtEpochMillis,
                        lastPersistedRevision = saveRes.monotonicRevision,
                        savedEvaluationHistory = refreshedHistory
                    )
                    NewEvaluationCreationResult.Success(freshCredUuid)
                }
                is SaveEvaluationResult.Failure -> {
                    val errMsg = "No se pudo persistir el nuevo control CRED (${saveRes.reason})."
                    _uiState.value = previousState.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = errMsg
                    )
                    NewEvaluationCreationResult.PersistenceError(errMsg)
                }
            }
        } else {
            clinicalMutationCounter.set(0L)
            huancaMutationCounter.set(0L)
            _uiState.value = nextControlBase
            return NewEvaluationCreationResult.Success(freshCredUuid)
        }
    }

    /**
     * Abre la confirmación explícita ante un cambio de DNI para distinguir entre:
     * 1) Corrección de error tipográfico del mismo paciente.
     * 2) Cambio real a otro paciente distinto.
     * 3) Cancelar sin alterar la identidad activa.
     */
    suspend fun requestDniChangeConfirmationSuspend(proposedDniRaw: String) {
        val cleanProposed = proposedDniRaw.filter { it.isDigit() }.take(8)
        if (cleanProposed.length != 8) return
        val current = _uiState.value
        val currentDni = current.patientIdentification.dniTrimmed
        if (cleanProposed == currentDni) return

        val conflictingLabel = persistenceRepository?.let { repo ->
            if (repo.hasPatientIdentityLinkSupport) {
                withContext(ioDispatcher) {
                    val activeLink = repo.findActiveDniLinkRecord(cleanProposed)
                    val currentSubjectHmac = current.patientIdentification.patientSubjectUuid?.let {
                        repo.computePatientSubjectHmac(it)
                    }
                    if (activeLink != null && activeLink.patientSubjectHmac != currentSubjectHmac) {
                        activeLink.metadata.patientAliasSnapshot.ifBlank { "Paciente registrado existente" }
                    } else {
                        null
                    }
                }
            } else {
                null
            }
        }

        _uiState.update { state ->
            state.copy(
                pendingDniChangePrompt = PatientIdentityDniChangePrompt(
                    previousDni = currentDni,
                    proposedDni = cleanProposed,
                    isPosteriorRegistration = currentDni.isEmpty(),
                    conflictingPatientLabel = conflictingLabel
                )
            )
        }
    }

    fun dismissPendingDniChangePrompt() {
        _uiState.update { state ->
            state.copy(pendingDniChangePrompt = null)
        }
    }

    /**
     * Registra por primera vez el DNI de un paciente que inició sin documento, ejecutando
     * primero la transacción SQLite en `persisted_patient_identity_links` y solo luego
     * confirmando el estado en memoria. Conserva íntegras todas las evaluaciones finalizadas.
     */
    suspend fun confirmPosteriorDniRegistrationForSamePatientSuspend(
        newDniRaw: String,
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE
    ): PatientIdentityLinkOperationResult {
        val repo = persistenceRepository
            ?: return PatientIdentityLinkOperationResult.Failure("Repositorio Room no inicializado.")
        val cleanDni = newDniRaw.filter { it.isDigit() }.take(8)
        val current = _uiState.value
        val subjectUuid = current.patientIdentification.patientSubjectUuid
            ?: return PatientIdentityLinkOperationResult.ValidationError(
                "El registro activo es histórico legado sin identificador estable; confirme primero su expediente verificado."
            )

        val opResult = withContext(ioDispatcher + NonCancellable) {
            repo.registerInitialOrSubsequentControlIdentityLinks(
                patientSubjectUuid = subjectUuid,
                linkedCredEvaluationUuid = current.evaluationUuid,
                dniTrimmed = "",
                patientAliasSnapshot = current.patientIdentification.fullNameTrimmed,
                birthDateSnapshot = current.fechaNacimiento,
                reason = PatientIdentityLinkReason.INITIAL_PATIENT_REGISTRATION,
                professionalIdentifierOrRole = professionalIdentifierOrRole,
                confirmationDescription = "Verificación de control CRED previo a registro posterior de DNI"
            )
            repo.registerPosteriorDniForPatient(
                patientSubjectUuid = subjectUuid,
                newDniTrimmed = cleanDni,
                patientAliasSnapshot = current.patientIdentification.fullNameTrimmed,
                birthDateSnapshot = current.fechaNacimiento,
                professionalIdentifierOrRole = professionalIdentifierOrRole
            )
        }

        if (opResult !is PatientIdentityLinkOperationResult.Success) {
            val errMsg = when (opResult) {
                is PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient -> opResult.message
                is PatientIdentityLinkOperationResult.ValidationError -> opResult.reason
                is PatientIdentityLinkOperationResult.Failure -> opResult.reason
                is PatientIdentityLinkOperationResult.Success -> opResult.message
            }
            _uiState.update { state ->
                state.copy(
                    pendingDniChangePrompt = null,
                    identityOperationStatusMessage = errMsg
                )
            }
            return opResult
        }

        val updatedHuancaHistory = if (repo.hasHuancaPersistenceSupport) {
            withContext(ioDispatcher) {
                repo.listSavedHuancaSummariesForPatient(
                    linkedCredEvaluationUuid = current.evaluationUuid,
                    dniTrimmed = cleanDni,
                    patientSubjectUuid = subjectUuid
                )
            }
        } else {
            current.huancaSessionState.savedPatientHuancaHistory
        }

        _uiState.update { state ->
            state.copy(
                patientIdentification = state.patientIdentification.copy(
                    clinicalRecordCode = cleanDni
                ),
                pendingDniChangePrompt = null,
                identityOperationStatusMessage = opResult.message,
                huancaSessionState = state.huancaSessionState.copy(
                    savedPatientHuancaHistory = updatedHuancaHistory
                )
            )
        }
        if (!current.isReadOnlyConsultationMode) {
            saveCurrentEvaluationManuallySuspend()
        }
        return opResult
    }

    /**
     * Corrige atómicamente un error tipográfico en el DNI del MISMO paciente:
     * 1. Revoca el vínculo DNI previo (`REVOKED_BY_CORRECTION`) e inserta el nuevo `DOCUMENT_DNI`
     *    en una sola transacción SQLite.
     * 2. Ante colisión con otro paciente o error SQLite, mantiene intacto el DNI anterior y
     *    reporta explícitamente el motivo.
     * 3. Jamás modifica evaluaciones finalizadas (`COMPLETED` / `COMPLETED_READ_ONLY`).
     */
    suspend fun confirmDniTypoCorrectionForSamePatientSuspend(
        correctedDniRaw: String,
        correctionNote: String = "Corrección de error tipográfico en DNI confirmada para el mismo paciente",
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE
    ): PatientIdentityLinkOperationResult {
        val repo = persistenceRepository
            ?: return PatientIdentityLinkOperationResult.Failure("Repositorio Room no inicializado.")
        val cleanDni = correctedDniRaw.filter { it.isDigit() }.take(8)
        val current = _uiState.value
        val subjectUuid = current.patientIdentification.patientSubjectUuid
            ?: return PatientIdentityLinkOperationResult.ValidationError(
                "El registro activo no posee un identificador estable de paciente para corrección de DNI."
            )

        val opResult = withContext(ioDispatcher + NonCancellable) {
            repo.replaceActiveDniForSamePatientAtomically(
                patientSubjectUuid = subjectUuid,
                correctedDniTrimmed = cleanDni,
                patientAliasSnapshot = current.patientIdentification.fullNameTrimmed,
                birthDateSnapshot = current.fechaNacimiento,
                professionalIdentifierOrRole = professionalIdentifierOrRole,
                correctionNote = correctionNote
            )
        }

        if (opResult !is PatientIdentityLinkOperationResult.Success) {
            val errMsg = when (opResult) {
                is PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient -> opResult.message
                is PatientIdentityLinkOperationResult.ValidationError -> opResult.reason
                is PatientIdentityLinkOperationResult.Failure -> opResult.reason
                is PatientIdentityLinkOperationResult.Success -> opResult.message
            }
            _uiState.update { state ->
                state.copy(
                    pendingDniChangePrompt = null,
                    identityOperationStatusMessage = errMsg
                )
            }
            return opResult
        }

        val updatedHuancaHistory = if (repo.hasHuancaPersistenceSupport) {
            withContext(ioDispatcher) {
                repo.listSavedHuancaSummariesForPatient(
                    linkedCredEvaluationUuid = current.evaluationUuid,
                    dniTrimmed = cleanDni,
                    patientSubjectUuid = subjectUuid
                )
            }
        } else {
            current.huancaSessionState.savedPatientHuancaHistory
        }

        _uiState.update { state ->
            state.copy(
                patientIdentification = state.patientIdentification.copy(
                    clinicalRecordCode = cleanDni
                ),
                pendingDniChangePrompt = null,
                identityOperationStatusMessage = opResult.message,
                huancaSessionState = state.huancaSessionState.copy(
                    savedPatientHuancaHistory = updatedHuancaHistory
                )
            )
        }
        if (!current.isReadOnlyConsultationMode) {
            saveCurrentEvaluationManuallySuspend()
        }
        return opResult
    }

    /**
     * Inicia un expediente completamente independiente para OTRO paciente distinto (con nuevo
     * `patientSubjectUuid`, nuevo `evaluationUuid` y nueva sesión Huanca limpia).
     */
    suspend fun confirmChangeToDifferentPatientByDniSuspend(
        newDniRaw: String,
        newFullName: String = "",
        allowPendingIdentification: Boolean = false,
        forceDiscardHuancaIfNeeded: Boolean = false
    ): NewEvaluationCreationResult {
        _uiState.update { it.copy(pendingDniChangePrompt = null) }
        return createNewPatientEvaluationWithIdentificationSuspend(
            fullName = newFullName,
            dni = newDniRaw,
            allowPendingIdentification = allowPendingIdentification,
            forceDiscardHuancaIfNeeded = forceDiscardHuancaIfNeeded
        )
    }

    /**
     * Vincula explícitamente un control histórico legado sin DNI al paciente activo tras
     * confirmación verificada del profesional, guardando auditoría cifrada y sin tocar
     * evaluaciones finalizadas.
     */
    suspend fun linkHistoricalControlWithoutDniExplicitlySuspend(
        targetCredEvaluationUuid: String,
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE,
        confirmationDescription: String = "Vinculación explícita de control histórico legado confirmada por el profesional"
    ): PatientIdentityLinkOperationResult {
        val repo = persistenceRepository
            ?: return PatientIdentityLinkOperationResult.Failure("Repositorio Room no inicializado.")
        val current = _uiState.value
        val subjectUuid = current.patientIdentification.patientSubjectUuid
            ?: return PatientIdentityLinkOperationResult.ValidationError(
                "El paciente activo no posee un identificador estable para recibir vinculaciones históricas."
            )

        val opResult = withContext(ioDispatcher + NonCancellable) {
            repo.linkHistoricalCredControlExplicitlyToPatient(
                patientSubjectUuid = subjectUuid,
                targetCredEvaluationUuid = targetCredEvaluationUuid,
                patientAliasSnapshot = current.patientIdentification.fullNameTrimmed,
                birthDateSnapshot = current.fechaNacimiento,
                professionalIdentifierOrRole = professionalIdentifierOrRole,
                confirmationDescription = confirmationDescription
            )
        }

        if (opResult is PatientIdentityLinkOperationResult.Success) {
            val updatedHuancaHistory = if (repo.hasHuancaPersistenceSupport) {
                withContext(ioDispatcher) {
                    repo.listSavedHuancaSummariesForPatient(
                        linkedCredEvaluationUuid = current.evaluationUuid,
                        dniTrimmed = current.patientIdentification.dniTrimmed,
                        patientSubjectUuid = subjectUuid
                    )
                }
            } else {
                current.huancaSessionState.savedPatientHuancaHistory
            }
            _uiState.update { state ->
                state.copy(
                    identityOperationStatusMessage = opResult.message,
                    huancaSessionState = state.huancaSessionState.copy(
                        savedPatientHuancaHistory = updatedHuancaHistory
                    )
                )
            }
        } else {
            val errMsg = when (opResult) {
                is PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient -> opResult.message
                is PatientIdentityLinkOperationResult.ValidationError -> opResult.reason
                is PatientIdentityLinkOperationResult.Failure -> opResult.reason
                is PatientIdentityLinkOperationResult.Success -> opResult.message
            }
            _uiState.update { state ->
                state.copy(identityOperationStatusMessage = errMsg)
            }
        }
        return opResult
    }

    /**
     * Revoca explícitamente por corrección un vínculo de identidad erróneo (`REVOKED_BY_CORRECTION`),
     * liberando las claves de exclusividad y actualizando inmediatamente el historial visible sin
     * eliminar registros clínicos.
     */
    suspend fun revokeIdentityLinkByCorrectionSuspend(
        linkUuid: String,
        revocationNote: String,
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE
    ): PatientIdentityLinkOperationResult {
        val repo = persistenceRepository
            ?: return PatientIdentityLinkOperationResult.Failure("Repositorio Room no inicializado.")
        val current = _uiState.value

        val opResult = withContext(ioDispatcher + NonCancellable) {
            repo.revokeIdentityLinkByCorrection(
                linkUuid = linkUuid,
                revocationNote = revocationNote,
                professionalIdentifierOrRole = professionalIdentifierOrRole
            )
        }

        if (opResult is PatientIdentityLinkOperationResult.Success) {
            val updatedHuancaHistory = if (repo.hasHuancaPersistenceSupport) {
                withContext(ioDispatcher) {
                    repo.listSavedHuancaSummariesForPatient(
                        linkedCredEvaluationUuid = current.evaluationUuid,
                        dniTrimmed = current.patientIdentification.dniTrimmed,
                        patientSubjectUuid = current.patientIdentification.patientSubjectUuid
                    )
                }
            } else {
                current.huancaSessionState.savedPatientHuancaHistory
            }
            _uiState.update { state ->
                state.copy(
                    identityOperationStatusMessage = opResult.message,
                    huancaSessionState = state.huancaSessionState.copy(
                        savedPatientHuancaHistory = updatedHuancaHistory
                    )
                )
            }
        } else {
            val errMsg = when (opResult) {
                is PatientIdentityLinkOperationResult.ConflictAlreadyAssignedToAnotherPatient -> opResult.message
                is PatientIdentityLinkOperationResult.ValidationError -> opResult.reason
                is PatientIdentityLinkOperationResult.Failure -> opResult.reason
                is PatientIdentityLinkOperationResult.Success -> opResult.message
            }
            _uiState.update { state ->
                state.copy(identityOperationStatusMessage = errMsg)
            }
        }
        return opResult
    }

    private fun syncEdi2026StateForAgeChange(state: CredEdiUiState): CredEdiUiState {
        val validResolution = state.ediAgeDiscrepancyResolution?.takeIf {
            it.matchesInputs(
                fn = state.fechaNacimiento,
                fe = state.fechaEvaluacion,
                prematuro = state.esPrematuro,
                sem = state.egSemanas,
                dias = state.egDias
            )
        }
        if (
            !state.isChronologicalAgeVerifiable ||
            state.ediHasGestationalContradiction ||
            state.isCorrectedAgePending ||
            state.isBirthMaturityConfirmationPendingInUnder24m
        ) {
            return state.copy(
                ediAgeDiscrepancyResolution = null
            )
        }
        val comparison = state.ediCorrectedAgeComparison

        var updatedEngine = state.ediEngineState
        var updatedOverride = state.ediManualGroupOverride

        if (comparison.autoSelectionStatus == EdiGroupAutoSelectionStatus.AUTO_SELECTED_CONSISTENT) {
            val targetGroup = comparison.automaticallyAssignedGroup?.groupNumber
            if (targetGroup != null && !updatedOverride && targetGroup != updatedEngine.activeGroupNumber) {
                updatedEngine = EdiPhase1SessionManager.requestGroupChange(
                    state = updatedEngine,
                    targetGroupNumber = targetGroup,
                    reason = "Actualización automática por edad EDI: corresponde al Grupo $targetGroup"
                )
            }
        } else if (
            comparison.autoSelectionStatus == EdiGroupAutoSelectionStatus.BLOCKED_GROUP_DISCREPANCY_REQUIRES_PROFESSIONAL_REVIEW &&
            validResolution == null
        ) {
            updatedOverride = false
        }

        return state.copy(
            ediEngineState = updatedEngine,
            ediAgeDiscrepancyResolution = validResolution,
            ediManualGroupOverride = updatedOverride
        )
    }

    private fun syncEdiTemplateQuestions(state: CredEdiUiState): CredEdiUiState {
        val template = state.ediTemplate
        val updatedSa = state.saItems.mapIndexed { index, item ->
            val newQuestion = template.saQuestions.getOrElse(index) { item.title }
            item.copy(title = newQuestion)
        }
        val updatedAreas = state.areaItems.mapIndexed { index, item ->
            val pair = template.areaQuestions.getOrNull(index)
            if (pair != null) {
                item.copy(title = pair.first, question = pair.second)
            } else {
                item
            }
        }
        return syncEdi2026StateForAgeChange(
            state.copy(
                saItems = updatedSa,
                areaItems = updatedAreas
            )
        )
    }

    private fun syncCurvaIndicadorForAgeTransition(
        previous: CredEdiUiState,
        next: CredEdiUiState
    ): CredEdiUiState {
        return when {
            next.isCurvasAge61To228m -> {
                if (!previous.isCurvasAge61To228m ||
                    (next.selectedIndicador != CurvaIndicador.IMCE &&
                        next.selectedIndicador != CurvaIndicador.TE)
                ) {
                    next.copy(selectedIndicador = CurvaIndicador.IMCE)
                } else {
                    next
                }
            }
            next.isCurvasAge0To60m && previous.isCurvasAge61To228m -> {
                next.copy(selectedIndicador = CurvaIndicador.PE)
            }
            next.isHeadCircumferenceHiddenByAge && next.selectedIndicador == CurvaIndicador.PCE -> {
                next.copy(selectedIndicador = CurvaIndicador.PE)
            }
            else -> next
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { current ->
            val adjustedIndicador = if (tab == AppTab.CURVAS_OMS) {
                when {
                    current.isCurvasAge61To228m -> CurvaIndicador.IMCE
                    current.isHeadCircumferenceHiddenByAge &&
                        current.selectedIndicador == CurvaIndicador.PCE -> CurvaIndicador.PE
                    else -> current.selectedIndicador
                }
            } else {
                current.selectedIndicador
            }
            current.copy(
                currentTab = tab,
                selectedIndicador = adjustedIndicador,
                showDatosEdiModal = false
            )
        }
    }

    /**
     * Acción principal «Calcular y Ver Curvas OMS»: persiste las mediciones actuales vinculadas al
     * paciente activo en Room v4 (si existen datos registrados) y navega a Curvas de Crecimiento OMS.
     */
    fun saveAndContinueToCurvas() {
        val current = _uiState.value
        val hasAnyMeasurement = current.hasPesoIngresado ||
            current.hasLongitudIngresada ||
            current.hasPerimetroCefalicoIngresado ||
            current.hasPerimetroAbdominalIngresado ||
            current.pesoInput.isNotBlank() ||
            current.longitudInput.isNotBlank() ||
            current.perimetroCefalicoInput.isNotBlank() ||
            current.perimetroAbdominalInput.isNotBlank()
        if (persistenceRepository != null && !current.isReadOnlyConsultationMode && hasAnyMeasurement) {
            saveCurrentEvaluationManually()
        }
        selectTab(AppTab.CURVAS_OMS)
    }

    fun selectSexo(sexo: SexoBiologico) {
        val currentState = _uiState.value
        val activeMaster = currentState.activePatientMaster
        if (hasPatientMasterPersistence && activeMaster != null) {
            if (sexo == currentState.sexo && sexo == (activeMaster.sexo ?: currentState.sexo)) {
                return
            }
            val proposal = buildDemographicProposalFromMaster(currentState, activeMaster).copy(sexo = sexo)
            if (interceptSharedDemographicChangeIfImpactsClinicalData(
                    currentState = currentState,
                    activeMaster = activeMaster,
                    proposal = proposal,
                    sourceOrigin = "CALCULADORA_SEXO"
                )
            ) {
                return
            }
            applySexoChangeInternal(sexo = sexo, resetHuancaSession = false)
            schedulePatientMasterAutosave(
                proposal = proposal,
                sourceOrigin = "CALCULADORA_SEXO"
            )
            return
        }
        if (sexo != currentState.sexo && currentState.huancaSessionState.hasAnyRecordedData) {
            requestHuancaDiscardConfirmation(
                HuancaPendingDiscardAction.ChangePatientSexo(sexo)
            )
            return
        }
        applySexoChangeInternal(sexo = sexo, resetHuancaSession = false)
    }

    private fun applySexoChangeInternal(
        sexo: SexoBiologico,
        resetHuancaSession: Boolean
    ) {
        updateClinicalState { state ->
            val nextHuancaSession = if (resetHuancaSession) {
                HuancaEvaluationSessionState.createNewSession(
                    excludedUuids = setOf(state.huancaSessionState.huancaEvaluationUuid)
                )
            } else {
                state.huancaSessionState
            }
            if (sexo != state.sexo && state.ediEngineState.hasAnyDataInCurrentEpisode) {
                val origin = state.ediEngineState.activeSessionOriginContext
                    ?: state.buildCurrentEdiClinicalContext()
                val newEpisodeEngine = EdiPhase1SessionManager.startNewWorkEpisode(
                    state = state.ediEngineState,
                    targetGroupNumber = state.ediEngineState.activeGroupNumber,
                    reason = "Cambio de identificación clínica (Sexo: ${state.sexo.label} -> ${sexo.label})",
                    previousOriginContext = origin
                )
                state.copy(
                    sexo = sexo,
                    ediEngineState = newEpisodeEngine,
                    huancaSessionState = nextHuancaSession
                )
            } else {
                state.copy(
                    sexo = sexo,
                    huancaSessionState = nextHuancaSession
                )
            }
        }
    }

    private fun normalizeDateInput(raw: String): String {
        val trimmed = raw.take(10)
        return if (trimmed.length == 8 && trimmed.all { it.isDigit() }) {
            "${trimmed.substring(0, 2)}/${trimmed.substring(2, 4)}/${trimmed.substring(4, 8)}"
        } else {
            trimmed
        }
    }

    fun updateFechaNacimiento(fecha: String) {
        val normalized = normalizeDateInput(fecha)
        val currentState = _uiState.value
        val activeMaster = currentState.activePatientMaster
        if (hasPatientMasterPersistence && activeMaster != null) {
            val strictBirth = SharedPatientMasterOrchestrator.normalizeStrictCalendarDate(normalized)
            if (strictBirth.isNullOrEmpty()) {
                patientMasterAutosaveJob?.cancel()
                val incompleteProposal = buildDemographicProposalFromMaster(currentState, activeMaster)
                    .copy(fechaNacimiento = normalized)
                val isCompleteLengthInvalid = normalized.trim().length >= 10
                val statusMsg = if (isCompleteLengthInvalid) {
                    "La fecha de nacimiento ingresada no corresponde a una fecha calendario válida (DD/MM/AAAA)."
                } else {
                    "Fecha de nacimiento en edición (pendiente completar DD/MM/AAAA)…"
                }
                applyFechaNacimientoChangeInternal(normalized = normalized, resetHuancaSession = false)
                _uiState.update { state ->
                    state.copy(
                        pendingPatientMasterProposal = incompleteProposal,
                        patientMasterSaveIndicatorState = if (isCompleteLengthInvalid) {
                            AutosaveUiIndicatorState.ERROR
                        } else {
                            AutosaveUiIndicatorState.PENDING_CHANGES
                        },
                        patientMasterSaveStatusMessage = statusMsg,
                        sharedPatientLastErrorOrConflictMessage = if (isCompleteLengthInvalid) statusMsg else null
                    )
                }
                return
            }

            val proposal = buildDemographicProposalFromMaster(currentState, activeMaster)
                .copy(fechaNacimiento = strictBirth)
            val validationError = SharedPatientMasterOrchestrator.validateDemographicProposal(
                proposal = proposal,
                referenceEvaluationDate = currentState.fechaEvaluacion
            )
            if (validationError != null) {
                patientMasterAutosaveJob?.cancel()
                val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(validationError)
                applyFechaNacimientoChangeInternal(normalized = normalized, resetHuancaSession = false)
                _uiState.update { state ->
                    state.copy(
                        pendingPatientMasterProposal = proposal,
                        patientMasterSaveIndicatorState = AutosaveUiIndicatorState.ERROR,
                        patientMasterSaveStatusMessage = sanitized,
                        sharedPatientLastErrorOrConflictMessage = sanitized
                    )
                }
                return
            }

            if (interceptSharedDemographicChangeIfImpactsClinicalData(
                    currentState = currentState,
                    activeMaster = activeMaster,
                    proposal = proposal,
                    sourceOrigin = "CALCULADORA_FECHA_NACIMIENTO"
                )
            ) {
                return
            }
            applyFechaNacimientoChangeInternal(normalized = strictBirth, resetHuancaSession = false)
            schedulePatientMasterAutosave(
                proposal = proposal,
                sourceOrigin = "CALCULADORA_FECHA_NACIMIENTO"
            )
            return
        }

        val hadPreviousNonBlankBirthDate = currentState.fechaNacimiento.trim().isNotEmpty()
        val changedRegisteredBirthDateWithHuancaData =
            hadPreviousNonBlankBirthDate &&
                normalized != currentState.fechaNacimiento &&
                currentState.huancaSessionState.hasAnyRecordedData
        if (changedRegisteredBirthDateWithHuancaData) {
            requestHuancaDiscardConfirmation(
                HuancaPendingDiscardAction.ChangePatientFechaNacimiento(normalized)
            )
            return
        }
        applyFechaNacimientoChangeInternal(normalized = normalized, resetHuancaSession = false)
    }

    private fun applyFechaNacimientoChangeInternal(
        normalized: String,
        resetHuancaSession: Boolean
    ) {
        updateClinicalState { state ->
            val hadPreviousNonBlankBirthDate = state.fechaNacimiento.trim().isNotEmpty()
            val changedRegisteredBirthDateWithData =
                hadPreviousNonBlankBirthDate &&
                    normalized != state.fechaNacimiento &&
                    state.ediEngineState.hasAnyDataInCurrentEpisode
            val nextHuancaSession = if (resetHuancaSession) {
                HuancaEvaluationSessionState.createNewSession(
                    excludedUuids = setOf(state.huancaSessionState.huancaEvaluationUuid)
                )
            } else {
                state.huancaSessionState
            }
            val baseState = if (changedRegisteredBirthDateWithData) {
                val origin = state.ediEngineState.activeSessionOriginContext
                    ?: state.buildCurrentEdiClinicalContext()
                val newEpisodeEngine = EdiPhase1SessionManager.startNewWorkEpisode(
                    state = state.ediEngineState,
                    targetGroupNumber = state.ediEngineState.activeGroupNumber,
                    reason = "Cambio de fecha de nacimiento registrada (${state.fechaNacimiento} -> $normalized)",
                    previousOriginContext = origin
                )
                state.copy(
                    fechaNacimiento = normalized,
                    ediEngineState = newEpisodeEngine,
                    ediManualGroupOverride = false,
                    huancaSessionState = nextHuancaSession
                )
            } else {
                state.copy(
                    fechaNacimiento = normalized,
                    ediManualGroupOverride = false,
                    huancaSessionState = nextHuancaSession
                )
            }
            syncEdiTemplateQuestions(baseState)
        }
    }

    private fun parseStrictCalendarDate(raw: String): com.example.model.SimpleDate? {
        val cleaned = normalizeDateInput(raw.trim())
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split("/", "-", ".")
        if (parts.size != 3) return null
        val p0 = parts[0].trim().toIntOrNull() ?: return null
        val p1 = parts[1].trim().toIntOrNull() ?: return null
        val p2 = parts[2].trim().toIntOrNull() ?: return null

        if (parts[0].trim().length == 4 && p0 in 1900..2100 && p1 in 1..12 && p2 in 1..ClinicalAgeCalculator.daysInMonth(p0, p1)) {
            return com.example.model.SimpleDate(day = p2, month = p1, year = p0)
        }
        if (parts[2].trim().length == 4 && p2 in 1900..2100 && p1 in 1..12 && p0 in 1..ClinicalAgeCalculator.daysInMonth(p2, p1)) {
            return com.example.model.SimpleDate(day = p0, month = p1, year = p2)
        }
        return null
    }

    /**
     * Corrige la fecha de nacimiento del mismo paciente dentro del episodio actual sin abrir un nuevo
     * episodio ni sobrescribir retroactivamente los antecedentes de captura de las sesiones archivadas.
     * Valida motivo obligatorio, existencia real en calendario y que no sea posterior a la fecha de evaluación.
     * Si la corrección cambia el grupo etario oficial existiendo respuestas en la sesión activa,
     * solicita confirmación de cambio de grupo preservando íntegramente las respuestas sin pérdida silenciosa.
     */
    fun correctSamePatientFechaNacimiento(
        fecha: String,
        reason: String = "Corrección de fecha de nacimiento del mismo paciente"
    ) {
        val trimmedReason = reason.trim()
        val parsedBirth = parseStrictCalendarDate(fecha)
        updateClinicalState { state ->
            if (trimmedReason.isEmpty()) {
                return@updateClinicalState state.copy(
                    ediEngineState = state.ediEngineState.copy(
                        lastRestoreStatusMessage = "Corrección rechazada: es obligatorio registrar el motivo de la corrección de fecha de nacimiento."
                    )
                )
            }
            if (parsedBirth == null) {
                return@updateClinicalState state.copy(
                    ediEngineState = state.ediEngineState.copy(
                        lastRestoreStatusMessage = "Corrección rechazada: la fecha de nacimiento ingresada ('${fecha.trim()}') es inválida o inexistente."
                    )
                )
            }
            val parsedEval = ClinicalAgeCalculator.parseDate(state.fechaEvaluacion)
            if (parsedEval == null) {
                return@updateClinicalState state.copy(
                    ediEngineState = state.ediEngineState.copy(
                        lastRestoreStatusMessage = "Corrección rechazada: la fecha de evaluación actual ('${state.fechaEvaluacion}') no es válida para verificar compatibilidad."
                    )
                )
            }
            val birthLocal = java.time.LocalDate.of(parsedBirth.year, parsedBirth.month, parsedBirth.day)
            val evalLocal = java.time.LocalDate.of(parsedEval.year, parsedEval.month, parsedEval.day)
            val formattedBirth = String.format(Locale.US, "%02d/%02d/%04d", parsedBirth.day, parsedBirth.month, parsedBirth.year)
            if (birthLocal.isAfter(evalLocal)) {
                return@updateClinicalState state.copy(
                    ediEngineState = state.ediEngineState.copy(
                        lastRestoreStatusMessage = "Corrección rechazada: la nueva fecha de nacimiento ($formattedBirth) no puede ser posterior a la fecha de evaluación (${state.fechaEvaluacion})."
                    )
                )
            }
            if (formattedBirth == state.fechaNacimiento) return@updateClinicalState state
            val previousBirthDate = state.fechaNacimiento
            val preservedActiveOrigin = if (
                state.ediEngineState.activeSession.hasRecordedClinicalResponses &&
                state.ediEngineState.activeSessionOriginContext == null
            ) {
                state.buildCurrentEdiClinicalContext()
            } else {
                state.ediEngineState.activeSessionOriginContext
            }
            val updatedEngine = state.ediEngineState.copy(
                activeSessionOriginContext = preservedActiveOrigin,
                lastRestoreStatusMessage = "$trimmedReason (${state.ediEngineState.currentWorkEpisodeId}: ${previousBirthDate.ifBlank { "Sin F.N." }} -> $formattedBirth). Antecedentes de captura preservados."
            )
            val baseState = state.copy(
                fechaNacimiento = formattedBirth,
                ediEngineState = updatedEngine,
                ediManualGroupOverride = false
            )
            syncEdiTemplateQuestions(baseState)
        }
    }

    fun updateFechaEvaluacion(fecha: String) {
        val normalized = normalizeDateInput(fecha)
        updateClinicalState { state ->
            val parsed = ClinicalAgeCalculator.parseDate(normalized)
            val syncedEdiDate = if (parsed != null) {
                String.format(Locale.US, "%02d/%02d/%04d", parsed.day, parsed.month, parsed.year)
            } else {
                normalized
            }
            syncEdiTemplateQuestions(
                state.copy(
                    fechaEvaluacion = normalized,
                    ediFechaEval = syncedEdiDate,
                    ediManualGroupOverride = false
                )
            )
        }
    }

    fun togglePrematurez(enabled: Boolean) {
        val currentState = _uiState.value
        val activeMaster = currentState.activePatientMaster
        val maturityCondition = if (enabled) {
            EdiBirthMaturityCondition.CONFIRMED_PRETERM
        } else {
            EdiBirthMaturityCondition.CONFIRMED_TERM
        }
        val proposal = if (hasPatientMasterPersistence && activeMaster != null) {
            buildDemographicProposalFromMaster(currentState, activeMaster).copy(
                esPrematuro = enabled,
                ediBirthMaturityCondition = maturityCondition
            )
        } else {
            null
        }
        if (proposal != null && activeMaster != null) {
            if (interceptSharedDemographicChangeIfImpactsClinicalData(
                    currentState = currentState,
                    activeMaster = activeMaster,
                    proposal = proposal,
                    sourceOrigin = "CALCULADORA_PREMATUREZ"
                )
            ) {
                return
            }
        }
        updateClinicalState { state ->
            val updatedFrb = state.frbItems.map { item ->
                if (item.id == 1) {
                    if (enabled) {
                        when {
                            state.ediHasRegisteredEg && state.egSemanas < 37 ->
                                item.copy(
                                    title = "Prematurez < 37 semanas (${state.egSemanas} sem EG)",
                                    checked = true
                                )
                            state.ediHasRegisteredEg ->
                                item.copy(
                                    title = "Contradicción EG (${state.egSemanas} sem EG vs Prematuro)",
                                    checked = false
                                )
                            else ->
                                item.copy(
                                    title = "Prematurez < 37 semanas (EG exacta no registrada)",
                                    checked = false
                                )
                        }
                    } else {
                        item.copy(checked = false)
                    }
                } else {
                    item
                }
            }
            syncEdiTemplateQuestions(
                state.copy(
                    esPrematuro = enabled,
                    ediBirthMaturityCondition = maturityCondition,
                    frbItems = updatedFrb
                )
            )
        }
        if (proposal != null) {
            schedulePatientMasterAutosave(
                proposal = proposal,
                sourceOrigin = "CALCULADORA_PREMATUREZ"
            )
        }
    }

    fun confirmCurrentEgSemanas() {
        updateEgSemanas(_uiState.value.egSemanas)
    }

    fun updateEgSemanas(semanas: Int) {
        val clamped = semanas.coerceIn(20, 44)
        val isPrematuro = clamped < 37
        val maturityCondition = if (isPrematuro) {
            EdiBirthMaturityCondition.CONFIRMED_PRETERM
        } else {
            EdiBirthMaturityCondition.CONFIRMED_TERM
        }
        val currentState = _uiState.value
        val activeMaster = currentState.activePatientMaster
        val proposal = if (hasPatientMasterPersistence && activeMaster != null) {
            buildDemographicProposalFromMaster(currentState, activeMaster).copy(
                egSemanas = clamped,
                ediEgRegistrada = true,
                esPrematuro = isPrematuro,
                ediBirthMaturityCondition = maturityCondition
            )
        } else {
            null
        }
        if (proposal != null && activeMaster != null) {
            if (interceptSharedDemographicChangeIfImpactsClinicalData(
                    currentState = currentState,
                    activeMaster = activeMaster,
                    proposal = proposal,
                    sourceOrigin = "CALCULADORA_EG"
                )
            ) {
                return
            }
        }
        updateClinicalState { state ->
            val updatedFrb = state.frbItems.map { item ->
                if (item.id == 1) {
                    if (isPrematuro) {
                        item.copy(title = "Prematurez < 37 semanas ($clamped sem EG)", checked = true)
                    } else {
                        item.copy(title = "A término ($clamped sem EG)", checked = false)
                    }
                } else {
                    item
                }
            }
            syncEdiTemplateQuestions(
                state.copy(
                    egSemanas = clamped,
                    ediEgRegistrada = true,
                    ediEgSemanasInput = clamped.toString(),
                    esPrematuro = isPrematuro,
                    ediBirthMaturityCondition = maturityCondition,
                    frbItems = updatedFrb
                )
            )
        }
        if (proposal != null) {
            schedulePatientMasterAutosave(
                proposal = proposal,
                sourceOrigin = "CALCULADORA_EG"
            )
        }
    }

    private fun sanitizeDecimal(raw: String): String {
        val normalized = raw.replace(',', '.')
        val sb = StringBuilder()
        var hasDot = false
        for (ch in normalized) {
            if (ch.isDigit()) {
                sb.append(ch)
            } else if (ch == '.' && !hasDot) {
                hasDot = true
                sb.append(ch)
            }
        }
        return sb.toString().take(6)
    }

    fun updatePesoInput(raw: String) {
        val cleaned = sanitizeDecimal(raw)
        val isCompleteNumeric = cleaned.isNotEmpty() && !cleaned.endsWith(".")
        val parsed = if (isCompleteNumeric) cleaned.toDoubleOrNull() else null
        updateClinicalState { state ->
            if (parsed != null && parsed.isFinite() && parsed.toFloat().isFinite() && parsed >= CredEdiUiState.PESO_MIN_VALID_KG) {
                state.copy(
                    pesoInput = cleaned,
                    pesoKg = parsed
                )
            } else {
                state.copy(
                    pesoInput = cleaned,
                    pesoKg = Double.NaN
                )
            }
        }
    }

    fun adjustPeso(delta: Double) {
        updateClinicalState { state ->
            val basePeso = if (state.effectivePesoKg.isFinite() && state.effectivePesoKg >= CredEdiUiState.PESO_MIN_VALID_KG) {
                state.effectivePesoKg
            } else {
                val ageM = state.edadEfectivaMeses.coerceIn(0, 228)
                when {
                    ageM <= 2 -> 5.40
                    ageM <= 6 -> 7.50
                    ageM <= 12 -> 9.50
                    ageM <= 24 -> 12.00
                    ageM <= 59 -> 16.00
                    ageM <= 84 -> 21.00
                    ageM <= 108 -> 26.00
                    ageM <= 120 -> 31.00
                    ageM <= 144 -> 38.00
                    ageM <= 168 -> 48.00
                    ageM <= 192 -> 56.00
                    else -> 62.00
                }
            }
            val next = (((basePeso + delta) * 100.0).roundToInt() / 100.0).coerceAtLeast(CredEdiUiState.PESO_MIN_VALID_KG)
            state.copy(
                pesoKg = next,
                pesoInput = next.formatDecimal(2)
            )
        }
    }

    fun setPesoKg(peso: Double) {
        updateClinicalState { state ->
            if (peso.isFinite() && peso.toFloat().isFinite() && peso >= CredEdiUiState.PESO_MIN_VALID_KG) {
                state.copy(
                    pesoKg = peso,
                    pesoInput = peso.formatDecimal(2)
                )
            } else {
                state.copy(
                    pesoKg = Double.NaN,
                    pesoInput = ""
                )
            }
        }
    }

    fun updateLongitudInput(raw: String) {
        val cleaned = sanitizeDecimal(raw)
        val isCompleteNumeric = cleaned.isNotEmpty() && !cleaned.endsWith(".")
        val parsed = if (isCompleteNumeric) cleaned.toDoubleOrNull() else null
        updateClinicalState { state ->
            if (parsed != null && parsed.isFinite() && parsed.toFloat().isFinite() && parsed >= CredEdiUiState.LONGITUD_MIN_VALID_CM) {
                state.copy(
                    longitudInput = cleaned,
                    longitudCm = parsed
                )
            } else {
                state.copy(
                    longitudInput = cleaned,
                    longitudCm = Double.NaN
                )
            }
        }
    }

    fun adjustLongitud(delta: Double) {
        updateClinicalState { state ->
            val baseLongitud = if (state.effectiveLongitudCm.isFinite() && state.effectiveLongitudCm >= CredEdiUiState.LONGITUD_MIN_VALID_CM) {
                state.effectiveLongitudCm
            } else {
                val ageM = state.edadEfectivaMeses.coerceIn(0, 228)
                when {
                    ageM <= 2 -> 58.0
                    ageM <= 6 -> 66.0
                    ageM <= 12 -> 75.0
                    ageM <= 24 -> 86.0
                    ageM <= 59 -> 100.0
                    ageM <= 84 -> 116.0
                    ageM <= 108 -> 128.0
                    ageM <= 120 -> 138.0
                    ageM <= 144 -> 146.0
                    ageM <= 168 -> 158.0
                    ageM <= 192 -> 166.0
                    else -> 170.0
                }
            }
            val next = (((baseLongitud + delta) * 10.0).roundToInt() / 10.0).coerceAtLeast(CredEdiUiState.LONGITUD_MIN_VALID_CM)
            state.copy(
                longitudCm = next,
                longitudInput = next.formatDecimal(1)
            )
        }
    }

    fun setLongitudCm(longitud: Double) {
        updateClinicalState { state ->
            if (longitud.isFinite() && longitud.toFloat().isFinite() && longitud >= CredEdiUiState.LONGITUD_MIN_VALID_CM) {
                state.copy(
                    longitudCm = longitud,
                    longitudInput = longitud.formatDecimal(1)
                )
            } else {
                state.copy(
                    longitudCm = Double.NaN,
                    longitudInput = ""
                )
            }
        }
    }

    fun updatePerimetroCefalicoInput(raw: String) {
        val cleaned = sanitizeDecimal(raw)
        val isCompleteNumeric = cleaned.isNotEmpty() && !cleaned.endsWith(".")
        val parsed = if (isCompleteNumeric) cleaned.toDoubleOrNull() else null
        updateClinicalState { state ->
            if (parsed != null && parsed.isFinite() && parsed.toFloat().isFinite() && parsed >= 10.0) {
                state.copy(
                    perimetroCefalicoInput = cleaned,
                    perimetroCefalicoCm = parsed
                )
            } else {
                state.copy(
                    perimetroCefalicoInput = cleaned,
                    perimetroCefalicoCm = Double.NaN
                )
            }
        }
    }

    fun adjustPerimetroCefalico(delta: Double) {
        updateClinicalState { state ->
            val base = if (state.perimetroCefalicoCm.isFinite() && state.perimetroCefalicoCm >= 10.0) {
                state.perimetroCefalicoCm
            } else {
                39.5
            }
            val next = (((base + delta) * 10.0).roundToInt() / 10.0).coerceIn(25.0, 60.0)
            state.copy(
                perimetroCefalicoCm = next,
                perimetroCefalicoInput = next.formatDecimal(1)
            )
        }
    }

    fun setPerimetroCefalicoCm(pc: Double) {
        updateClinicalState { state ->
            if (pc.isFinite() && pc.toFloat().isFinite() && pc >= 10.0) {
                state.copy(
                    perimetroCefalicoCm = pc,
                    perimetroCefalicoInput = pc.formatDecimal(1)
                )
            } else {
                state.copy(
                    perimetroCefalicoCm = Double.NaN,
                    perimetroCefalicoInput = ""
                )
            }
        }
    }

    fun updatePerimetroAbdominalInput(raw: String) {
        val cleaned = sanitizeDecimal(raw)
        val isCompleteNumeric = cleaned.isNotEmpty() && !cleaned.endsWith(".")
        val parsed = if (isCompleteNumeric) cleaned.toDoubleOrNull() else null
        updateClinicalState { state ->
            if (parsed != null && parsed.isFinite() && parsed.toFloat().isFinite() && parsed >= 25.0) {
                state.copy(
                    perimetroAbdominalInput = cleaned,
                    perimetroAbdominalCm = parsed
                )
            } else {
                state.copy(
                    perimetroAbdominalInput = cleaned,
                    perimetroAbdominalCm = Double.NaN
                )
            }
        }
    }

    fun adjustPerimetroAbdominal(delta: Double) {
        updateClinicalState { state ->
            val base = if (state.perimetroAbdominalCm.isFinite() && state.perimetroAbdominalCm >= 25.0) {
                state.perimetroAbdominalCm
            } else {
                56.0
            }
            val next = (((base + delta) * 10.0).roundToInt() / 10.0).coerceIn(25.0, 140.0)
            state.copy(
                perimetroAbdominalCm = next,
                perimetroAbdominalInput = next.formatDecimal(1)
            )
        }
    }

    fun selectCurvaIndicador(indicador: CurvaIndicador) {
        _uiState.update { current ->
            val resolved = when {
                current.isCurvasAge61To228m &&
                    indicador != CurvaIndicador.IMCE &&
                    indicador != CurvaIndicador.TE -> CurvaIndicador.IMCE
                current.isHeadCircumferenceHiddenByAge &&
                    indicador == CurvaIndicador.PCE -> CurvaIndicador.PE
                else -> indicador
            }
            current.copy(selectedIndicador = resolved)
        }
    }

    fun openDatosEdiModal() {
        _uiState.update { it.copy(showDatosEdiModal = true) }
    }

    fun closeDatosEdiModal() {
        _uiState.update { it.copy(showDatosEdiModal = false) }
    }

    fun adjustEdiFechaEvalYear(deltaYears: Int) {
        updateClinicalState { state ->
            val base = if (state.ediFechaEval.isNotBlank()) state.ediFechaEval else state.fechaEvaluacion
            val newDateStr = ClinicalAgeCalculator.adjustYear(base, deltaYears)
            syncEdiTemplateQuestions(
                state.copy(
                    ediFechaEval = newDateStr,
                    fechaEvaluacion = newDateStr
                )
            )
        }
    }

    fun updateEdiFechaEval(value: String) {
        updateClinicalState { state ->
            val parsed = ClinicalAgeCalculator.parseDate(value)
            val updatedState = if (parsed != null) {
                val formatted = String.format(Locale.US, "%02d/%02d/%04d", parsed.day, parsed.month, parsed.year)
                state.copy(
                    ediFechaEval = value,
                    fechaEvaluacion = formatted
                )
            } else {
                state.copy(
                    ediFechaEval = value
                )
            }
            syncEdiTemplateQuestions(updatedState)
        }
    }

    fun updateEdiEgSemanasInput(value: String) {
        val digits = value.filter { it.isDigit() }.take(2)
        val parsed = digits.toIntOrNull()
        updateClinicalState { state ->
            if (parsed != null && parsed in 20..44) {
                val isPrematuro = parsed < 37
                val maturityCondition = if (isPrematuro) {
                    EdiBirthMaturityCondition.CONFIRMED_PRETERM
                } else {
                    EdiBirthMaturityCondition.CONFIRMED_TERM
                }
                val updatedFrb = state.frbItems.map { item ->
                    if (item.id == 1) {
                        if (isPrematuro) {
                            item.copy(title = "Prematurez < 37 semanas ($parsed sem EG)", checked = true)
                        } else {
                            item.copy(title = "A término ($parsed sem EG)", checked = false)
                        }
                    } else {
                        item
                    }
                }
                syncEdiTemplateQuestions(
                    state.copy(
                        ediEgSemanasInput = digits,
                        egSemanas = parsed,
                        ediEgRegistrada = true,
                        esPrematuro = isPrematuro,
                        ediBirthMaturityCondition = maturityCondition,
                        frbItems = updatedFrb
                    )
                )
            } else {
                state.copy(
                    ediEgSemanasInput = digits
                )
            }
        }
    }

    fun adjustEdiEgSemanas(delta: Int) {
        updateClinicalState { state ->
            val next = (state.egSemanas + delta).coerceIn(20, 44)
            val isPrematuro = next < 37
            val maturityCondition = if (isPrematuro) {
                EdiBirthMaturityCondition.CONFIRMED_PRETERM
            } else {
                EdiBirthMaturityCondition.CONFIRMED_TERM
            }
            val updatedFrb = state.frbItems.map { item ->
                if (item.id == 1) {
                    if (isPrematuro) {
                        item.copy(title = "Prematurez < 37 semanas ($next sem EG)", checked = true)
                    } else {
                        item.copy(title = "A término ($next sem EG)", checked = false)
                    }
                } else {
                    item
                }
            }
            syncEdiTemplateQuestions(
                state.copy(
                    egSemanas = next,
                    ediEgRegistrada = true,
                    ediEgSemanasInput = next.toString(),
                    esPrematuro = isPrematuro,
                    ediBirthMaturityCondition = maturityCondition,
                    frbItems = updatedFrb
                )
            )
        }
    }

    fun toggleFrbItem(id: Int) {
        _uiState.update { state ->
            val updated = state.frbItems.map { item ->
                if (item.id == id) item.copy(checked = !item.checked) else item
            }
            state.copy(
                frbItems = updated
            )
        }
    }

    fun setSaItemPresent(id: Int, isPresent: Boolean) {
        _uiState.update { state ->
            val updated = state.saItems.map { item ->
                if (item.id == id) item.copy(isPresent = isPresent) else item
            }
            state.copy(
                saItems = updated
            )
        }
    }

    fun setAreaItemAchieved(id: Int, isAchieved: Boolean) {
        _uiState.update { state ->
            val updated = state.areaItems.map { item ->
                if (item.id == id) item.copy(isAchieved = isAchieved) else item
            }
            state.copy(
                areaItems = updated
            )
        }
    }

    fun toggleEnTono() {
        _uiState.update { state ->
            state.copy(
                enTonoSimetrico = !state.enTonoSimetrico
            )
        }
    }

    fun toggleEnMoro() {
        _uiState.update { state ->
            state.copy(
                enMoroPresente = !state.enMoroPresente
            )
        }
    }

    fun toggleEnSuccion() {
        _uiState.update { state ->
            state.copy(
                enSuccionRitmica = !state.enSuccionRitmica
            )
        }
    }

    fun toggleEnPrension() {
        _uiState.update { state ->
            state.copy(
                enPrensionPresente = !state.enPrensionPresente
            )
        }
    }

    fun toggleEnMovilidadOcular() {
        _uiState.update { state ->
            state.copy(
                enMovilidadOcularNormal = !state.enMovilidadOcularNormal
            )
        }
    }

    fun guardarYCalcularSemaforoEdi() {
        _uiState.update { state ->
            state.copy(
                showDatosEdiModal = false
            )
        }
    }

    // --- Controladores Fase 4A: Motor Clínico EDI Peruano 2026 ---

    fun navigateEdiView(view: EdiInternalView) {
        _uiState.update { it.copy(ediInternalView = view) }
    }

    fun navigateEdiBack(): Boolean {
        val current = _uiState.value.ediInternalView
        if (current == EdiInternalView.SUMMARY_5_AXES) return false
        _uiState.update { it.copy(ediInternalView = EdiInternalView.SUMMARY_5_AXES) }
        return true
    }

    fun selectEdiAxis(axis: EdiAxis) {
        _uiState.update { it.copy(ediSelectedAxis = axis) }
    }

    fun openEdiAxisQuestionnaire(axis: EdiAxis) {
        _uiState.update {
            it.copy(
                ediSelectedAxis = axis,
                ediInternalView = EdiInternalView.QUESTIONNAIRE_AND_FALLBACK
            )
        }
    }

    fun selectEdiDevAreaFilter(area: EdiDevArea?) {
        _uiState.update { it.copy(ediSelectedDevAreaFilter = area) }
    }

    fun updateEdiGroupSearchQuery(query: String) {
        _uiState.update { it.copy(ediGroupSearchQuery = query) }
    }

    fun selectEdiGroupFilter(filter: EdiGroupFilterCategory) {
        _uiState.update { it.copy(ediGroupFilterCategory = filter) }
    }

    fun updateEgDias(dias: Int) {
        val clamped = dias.coerceIn(0, 6)
        val currentState = _uiState.value
        val activeMaster = currentState.activePatientMaster
        val isPreterm = currentState.egSemanas < 37
        val nextMaturity = if (!currentState.ediHasRegisteredEg &&
            currentState.ediEffectiveMaturityCondition != EdiBirthMaturityCondition.CONFIRMED_TERM
        ) {
            if (isPreterm) EdiBirthMaturityCondition.CONFIRMED_PRETERM else EdiBirthMaturityCondition.CONFIRMED_TERM
        } else {
            currentState.ediBirthMaturityCondition
        }
        val nextPrematuro = if (!currentState.ediHasRegisteredEg &&
            currentState.ediEffectiveMaturityCondition != EdiBirthMaturityCondition.CONFIRMED_TERM
        ) {
            isPreterm
        } else {
            currentState.esPrematuro
        }
        val proposal = if (hasPatientMasterPersistence && activeMaster != null) {
            buildDemographicProposalFromMaster(currentState, activeMaster).copy(
                egDias = clamped,
                ediEgRegistrada = true,
                esPrematuro = nextPrematuro,
                ediBirthMaturityCondition = nextMaturity
            )
        } else {
            null
        }
        if (proposal != null && activeMaster != null && clamped != currentState.egDias) {
            if (interceptSharedDemographicChangeIfImpactsClinicalData(
                    currentState = currentState,
                    activeMaster = activeMaster,
                    proposal = proposal,
                    sourceOrigin = "CALCULADORA_EG"
                )
            ) {
                return
            }
        }
        updateClinicalState { state ->
            val syncCondition = if (!state.ediHasRegisteredEg &&
                state.ediEffectiveMaturityCondition != EdiBirthMaturityCondition.CONFIRMED_TERM
            ) {
                val preterm = state.egSemanas < 37
                state.copy(
                    egDias = clamped,
                    ediEgRegistrada = true,
                    esPrematuro = preterm,
                    ediBirthMaturityCondition = if (preterm) {
                        EdiBirthMaturityCondition.CONFIRMED_PRETERM
                    } else {
                        EdiBirthMaturityCondition.CONFIRMED_TERM
                    }
                )
            } else {
                state.copy(
                    egDias = clamped,
                    ediEgRegistrada = true
                )
            }
            syncEdi2026StateForAgeChange(syncCondition)
        }
        if (proposal != null) {
            schedulePatientMasterAutosave(
                proposal = proposal,
                sourceOrigin = "CALCULADORA_EG"
            )
        }
    }

    fun adjustEgDias(delta: Int) {
        val next = (_uiState.value.egDias + delta).coerceIn(0, 6)
        updateEgDias(next)
    }

    fun confirmEdiTermWithoutWeeks() {
        val currentState = _uiState.value
        val activeMaster = currentState.activePatientMaster
        val proposal = if (hasPatientMasterPersistence && activeMaster != null) {
            buildDemographicProposalFromMaster(currentState, activeMaster).copy(
                esPrematuro = false,
                egSemanas = 32,
                egDias = 0,
                ediEgRegistrada = false,
                ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM
            )
        } else {
            null
        }
        if (proposal != null && activeMaster != null) {
            if (interceptSharedDemographicChangeIfImpactsClinicalData(
                    currentState = currentState,
                    activeMaster = activeMaster,
                    proposal = proposal,
                    sourceOrigin = "CALCULADORA_CONDICION_NACER"
                )
            ) {
                return
            }
        }
        updateClinicalState { state ->
            val updatedFrb = state.frbItems.map { item ->
                if (item.id == 1) {
                    item.copy(title = "A término — semanas exactas no registradas", checked = false)
                } else {
                    item
                }
            }
            syncEdiTemplateQuestions(
                state.copy(
                    esPrematuro = false,
                    egSemanas = 32,
                    egDias = 0,
                    ediEgRegistrada = false,
                    ediEgSemanasInput = "32",
                    ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_TERM,
                    frbItems = updatedFrb
                )
            )
        }
        if (proposal != null) {
            schedulePatientMasterAutosave(
                proposal = proposal,
                sourceOrigin = "CALCULADORA_CONDICION_NACER"
            )
        }
    }

    fun clearEdiRegisteredEg() {
        val currentState = _uiState.value
        val activeMaster = currentState.activePatientMaster
        val proposal = if (hasPatientMasterPersistence && activeMaster != null) {
            buildDemographicProposalFromMaster(currentState, activeMaster).copy(
                esPrematuro = false,
                egSemanas = 32,
                egDias = 0,
                ediEgRegistrada = false,
                ediBirthMaturityCondition = EdiBirthMaturityCondition.UNSPECIFIED
            )
        } else {
            null
        }
        if (proposal != null && activeMaster != null) {
            if (interceptSharedDemographicChangeIfImpactsClinicalData(
                    currentState = currentState,
                    activeMaster = activeMaster,
                    proposal = proposal,
                    sourceOrigin = "CALCULADORA_CONDICION_NACER"
                )
            ) {
                return
            }
        }
        updateClinicalState { state ->
            val updatedFrb = state.frbItems.map { item ->
                if (item.id == 1) {
                    item.copy(title = "Prematurez < 37 semanas (EG pendiente de registro)", checked = false)
                } else {
                    item
                }
            }
            syncEdiTemplateQuestions(
                state.copy(
                    esPrematuro = false,
                    egSemanas = 32,
                    egDias = 0,
                    ediEgRegistrada = false,
                    ediEgSemanasInput = "32",
                    ediBirthMaturityCondition = EdiBirthMaturityCondition.UNSPECIFIED,
                    frbItems = updatedFrb
                )
            )
        }
        if (proposal != null) {
            schedulePatientMasterAutosave(
                proposal = proposal,
                sourceOrigin = "CALCULADORA_CONDICION_NACER"
            )
        }
    }

    fun confirmEdiContradictionKeepRegisteredEg() {
        val currentState = _uiState.value
        if (!currentState.ediHasRegisteredEg) return
        val isPreterm = currentState.egSemanas < 37
        val maturityCondition = if (isPreterm) {
            EdiBirthMaturityCondition.CONFIRMED_PRETERM
        } else {
            EdiBirthMaturityCondition.CONFIRMED_TERM
        }
        val activeMaster = currentState.activePatientMaster
        val proposal = if (hasPatientMasterPersistence && activeMaster != null) {
            buildDemographicProposalFromMaster(currentState, activeMaster).copy(
                esPrematuro = isPreterm,
                ediBirthMaturityCondition = maturityCondition
            )
        } else {
            null
        }
        if (proposal != null && activeMaster != null) {
            if (interceptSharedDemographicChangeIfImpactsClinicalData(
                    currentState = currentState,
                    activeMaster = activeMaster,
                    proposal = proposal,
                    sourceOrigin = "CALCULADORA_CONDICION_NACER"
                )
            ) {
                return
            }
        }
        updateClinicalState { state ->
            if (!state.ediHasRegisteredEg) return@updateClinicalState state
            val preterm = state.egSemanas < 37
            val maturity = if (preterm) {
                EdiBirthMaturityCondition.CONFIRMED_PRETERM
            } else {
                EdiBirthMaturityCondition.CONFIRMED_TERM
            }
            val updatedFrb = state.frbItems.map { item ->
                if (item.id == 1) {
                    if (preterm) {
                        item.copy(title = "Prematurez < 37 semanas (${state.egSemanas} sem EG)", checked = true)
                    } else {
                        item.copy(title = "A término (${state.egSemanas} sem EG)", checked = false)
                    }
                } else {
                    item
                }
            }
            syncEdiTemplateQuestions(
                state.copy(
                    esPrematuro = preterm,
                    ediBirthMaturityCondition = maturity,
                    frbItems = updatedFrb
                )
            )
        }
        if (proposal != null) {
            schedulePatientMasterAutosave(
                proposal = proposal,
                sourceOrigin = "CALCULADORA_CONDICION_NACER"
            )
        }
    }

    fun confirmEdiContradictionAsPretermWithoutWeeks() {
        val currentState = _uiState.value
        val activeMaster = currentState.activePatientMaster
        val proposal = if (hasPatientMasterPersistence && activeMaster != null) {
            buildDemographicProposalFromMaster(currentState, activeMaster).copy(
                esPrematuro = true,
                egSemanas = 32,
                egDias = 0,
                ediEgRegistrada = false,
                ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_PRETERM
            )
        } else {
            null
        }
        if (proposal != null && activeMaster != null) {
            if (interceptSharedDemographicChangeIfImpactsClinicalData(
                    currentState = currentState,
                    activeMaster = activeMaster,
                    proposal = proposal,
                    sourceOrigin = "CALCULADORA_CONDICION_NACER"
                )
            ) {
                return
            }
        }
        updateClinicalState { state ->
            val updatedFrb = state.frbItems.map { item ->
                if (item.id == 1) {
                    item.copy(title = "Prematurez < 37 semanas (EG exacta no registrada)", checked = false)
                } else {
                    item
                }
            }
            syncEdiTemplateQuestions(
                state.copy(
                    esPrematuro = true,
                    egSemanas = 32,
                    egDias = 0,
                    ediEgRegistrada = false,
                    ediEgSemanasInput = "32",
                    ediBirthMaturityCondition = EdiBirthMaturityCondition.CONFIRMED_PRETERM,
                    frbItems = updatedFrb
                )
            )
        }
        if (proposal != null) {
            schedulePatientMasterAutosave(
                proposal = proposal,
                sourceOrigin = "CALCULADORA_CONDICION_NACER"
            )
        }
    }

    fun selectEdiGroupFromBank(groupNumber: Int) {
        val safeGroup = groupNumber.coerceIn(1, 15)
        updateClinicalState { state ->
            val autoGroup = state.ediCorrectedAgeComparison.automaticallyAssignedGroup?.groupNumber
            val updatedEngine = EdiPhase1SessionManager.requestGroupChange(
                state = state.ediEngineState,
                targetGroupNumber = safeGroup,
                reason = "Selección manual desde el Banco de los 15 Grupos EDI"
            )
            val switchedImmediately = updatedEngine.pendingGroupChangeConfirmation == null
            val isManualOverride = if (switchedImmediately && autoGroup != null) {
                safeGroup != autoGroup
            } else {
                state.ediManualGroupOverride
            }
            state.copy(
                ediEngineState = updatedEngine,
                ediManualGroupOverride = isManualOverride
            )
        }
    }

    fun useAgeSuggestedEdiGroup() {
        updateClinicalState { state ->
            val autoGroup = state.ediCorrectedAgeComparison.automaticallyAssignedGroup?.groupNumber
                ?: return@updateClinicalState state
            val updatedEngine = EdiPhase1SessionManager.requestGroupChange(
                state = state.ediEngineState,
                targetGroupNumber = autoGroup,
                reason = "Restaurar grupo asignado por edad ($autoGroup)"
            )
            val switchedImmediately = updatedEngine.pendingGroupChangeConfirmation == null
            state.copy(
                ediEngineState = updatedEngine,
                ediManualGroupOverride = if (switchedImmediately) false else state.ediManualGroupOverride
            )
        }
    }

    fun resolveEdiPendingGroupChange(action: EdiGroupChangeResolutionAction) {
        updateClinicalState { state ->
            val originContext = state.ediEngineState.activeSessionOriginContext
                ?: state.buildCurrentEdiClinicalContext()
            val resolvedEngine = EdiPhase1SessionManager.confirmPendingGroupChange(
                state = state.ediEngineState,
                action = action,
                originContext = originContext
            )
            val autoGroup = state.ediCorrectedAgeComparison.automaticallyAssignedGroup?.groupNumber
            val isOverride = if (autoGroup != null) {
                resolvedEngine.activeGroupNumber != autoGroup
            } else {
                false
            }
            state.copy(
                ediEngineState = resolvedEngine,
                ediManualGroupOverride = isOverride
            )
        }
    }

    fun openEdiArchivedSessionPreview(archiveId: String) {
        _uiState.update { state ->
            state.copy(
                ediEngineState = EdiPhase1SessionManager.openArchivedSessionPreview(
                    state = state.ediEngineState,
                    archiveId = archiveId
                )
            )
        }
    }

    fun closeEdiArchivedSessionPreview() {
        _uiState.update { state ->
            state.copy(
                ediEngineState = EdiPhase1SessionManager.closeArchivedSessionPreview(
                    state = state.ediEngineState
                )
            )
        }
    }

    fun requestRestoreEdiArchivedSession(archiveId: String) {
        _uiState.update { state ->
            val entry = state.ediEngineState.archivedSessionHistory.find { it.archiveId == archiveId }
                ?: return@update state.copy(
                    ediEngineState = state.ediEngineState.copy(
                        pendingRestoreRequest = null,
                        lastRestoreStatusMessage = "No se encontró la sesión archivada solicitada ($archiveId)."
                    )
                )
            val compatibility = state.evaluateArchivedEntryCompatibility(entry)
            state.copy(
                ediEngineState = EdiPhase1SessionManager.requestRestoreArchivedSession(
                    state = state.ediEngineState,
                    archiveId = archiveId,
                    compatibility = compatibility
                )
            )
        }
    }

    fun setRestoreSamePatientContinuityConfirmed(confirmed: Boolean) {
        _uiState.update { state ->
            state.copy(
                ediEngineState = EdiPhase1SessionManager.setPendingRestoreSamePatientConfirmed(
                    state = state.ediEngineState,
                    confirmed = confirmed
                )
            )
        }
    }

    fun cancelRestoreEdiArchivedSession() {
        _uiState.update { state ->
            state.copy(
                ediEngineState = EdiPhase1SessionManager.cancelRestoreArchivedSession(
                    state = state.ediEngineState
                )
            )
        }
    }

    fun confirmRestoreEdiArchivedSession(
        confirmSamePatientContinuity: Boolean = false
    ) {
        updateClinicalState { state ->
            val activeOriginForAutoArchive = state.ediEngineState.activeSessionOriginContext
                ?: state.buildCurrentEdiClinicalContext()
            val effectiveConfirmation = confirmSamePatientContinuity ||
                state.ediEngineState.pendingRestoreRequest?.samePatientAndEpisodeConfirmed == true
            val restoredEngine = EdiPhase1SessionManager.confirmRestoreArchivedSession(
                state = state.ediEngineState,
                activeOriginContextForAutoArchive = activeOriginForAutoArchive,
                samePatientContinuityConfirmed = effectiveConfirmation
            )
            val autoGroup = state.ediCorrectedAgeComparison.automaticallyAssignedGroup?.groupNumber
            val isOverride = if (autoGroup != null) {
                restoredEngine.activeGroupNumber != autoGroup
            } else {
                false
            }
            state.copy(
                ediEngineState = restoredEngine,
                ediManualGroupOverride = isOverride
            )
        }
    }

    fun startNewEdiEvaluationEpisode(
        reason: String = "Es otro paciente — iniciar nuevo episodio"
    ) {
        if (_uiState.value.huancaSessionState.hasAnyRecordedData) {
            requestHuancaDiscardConfirmation(
                HuancaPendingDiscardAction.StartNewEdiEvaluationEpisode(reason)
            )
            return
        }
        applyConfirmedStartNewEdiEvaluationEpisode(reason)
    }

    private fun applyConfirmedStartNewEdiEvaluationEpisode(reason: String) {
        updateClinicalState { state ->
            val origin = state.ediEngineState.activeSessionOriginContext
                ?: state.buildCurrentEdiClinicalContext()
            val autoGroup = state.ediCorrectedAgeComparison.automaticallyAssignedGroup?.groupNumber
                ?: state.ediEngineState.activeGroupNumber
            val updatedEngine = EdiPhase1SessionManager.startNewWorkEpisode(
                state = state.ediEngineState,
                targetGroupNumber = autoGroup,
                reason = reason,
                previousOriginContext = origin
            )
            state.copy(
                ediEngineState = updatedEngine,
                ediManualGroupOverride = false,
                huancaSessionState = HuancaEvaluationSessionState.createNewSession(
                    excludedUuids = setOf(state.huancaSessionState.huancaEvaluationUuid)
                )
            )
        }
    }

    private fun bindActiveOriginContextIfNeeded(
        state: CredEdiUiState,
        updatedEngine: com.example.model.EdiPhase1EngineState
    ): com.example.model.EdiPhase1EngineState {
        return if (
            updatedEngine.activeSession.hasRecordedClinicalResponses &&
            updatedEngine.activeSessionOriginContext == null
        ) {
            updatedEngine.copy(activeSessionOriginContext = state.buildCurrentEdiClinicalContext())
        } else {
            updatedEngine
        }
    }

    fun confirmEdiAgeDiscrepancyResolution(
        selectedGroupNumber: Int,
        justificationNote: String
    ) {
        val trimmedNote = justificationNote.trim()
        if (trimmedNote.isEmpty()) return
        updateClinicalState { state ->
            val comparison = state.ediCorrectedAgeComparison
            val validCandidate = comparison.candidateGroupsForProfessionalReview
                .any { it.groupNumber == selectedGroupNumber }
            if (!validCandidate) return@updateClinicalState state

            val resolution = EdiAgeDiscrepancyResolution(
                fechaNacimiento = state.fechaNacimiento,
                fechaEvaluacion = state.fechaEvaluacion,
                esPrematuro = state.esPrematuro,
                egSemanas = state.egSemanas,
                egDias = state.egDias,
                selectedGroupNumber = selectedGroupNumber,
                clinicalJustificationNote = trimmedNote
            )
            val updatedEngine = EdiPhase1SessionManager.requestGroupChange(
                state = state.ediEngineState,
                targetGroupNumber = selectedGroupNumber,
                reason = "Resolución profesional de discrepancia etaria: $trimmedNote"
            )
            state.copy(
                ediAgeDiscrepancyResolution = resolution,
                ediEngineState = updatedEngine,
                ediManualGroupOverride = false
            )
        }
    }

    fun recordEdiCurrentItemResponse(
        itemUniqueId: String,
        response: EdiItemResponse
    ) {
        updateClinicalState { state ->
            val cleanedDual = if (response != EdiItemResponse.DISCREPANCY_REQUIRES_HUMAN_RESOLUTION) {
                state.ediEngineState.copy(
                    activeSession = state.ediEngineState.activeSession.copy(
                        dualEvidenceRecords = state.ediEngineState.activeSession.dualEvidenceRecords - itemUniqueId
                    )
                )
            } else {
                state.ediEngineState
            }
            val updated = EdiPhase1SessionManager.recordCurrentGroupItemResponse(
                state = cleanedDual,
                itemUniqueId = itemUniqueId,
                response = response
            )
            state.copy(ediEngineState = bindActiveOriginContextIfNeeded(state, updated))
        }
    }

    fun recordEdiDualEvidence(
        itemUniqueId: String,
        observationEvidence: Boolean?,
        interviewEvidence: Boolean?,
        humanResolutionIfConflict: Boolean? = null,
        note: String = ""
    ) {
        updateClinicalState { state ->
            val updated = EdiPhase1SessionManager.recordDualModalityEvidence(
                state = state.ediEngineState,
                itemUniqueId = itemUniqueId,
                observationEvidence = observationEvidence,
                interviewEvidence = interviewEvidence,
                humanResolutionIfConflict = humanResolutionIfConflict,
                note = note
            )
            state.copy(ediEngineState = bindActiveOriginContextIfNeeded(state, updated))
        }
    }

    fun recordEdiFallbackResponse(
        fallbackUniqueId: String,
        response: EdiItemResponse
    ) {
        updateClinicalState { state ->
            val cleanedDual = if (response != EdiItemResponse.DISCREPANCY_REQUIRES_HUMAN_RESOLUTION) {
                state.ediEngineState.copy(
                    activeSession = state.ediEngineState.activeSession.copy(
                        dualEvidenceRecords = state.ediEngineState.activeSession.dualEvidenceRecords - fallbackUniqueId
                    )
                )
            } else {
                state.ediEngineState
            }
            val updated = EdiAreaFallbackEngine.recordValidatedFallbackResponse(
                state = cleanedDual,
                fallbackUniqueId = fallbackUniqueId,
                response = response
            )
            state.copy(ediEngineState = bindActiveOriginContextIfNeeded(state, updated))
        }
    }

    fun recordEdiFallbackDualEvidence(
        fallbackUniqueId: String,
        observationEvidence: Boolean?,
        interviewEvidence: Boolean?,
        humanResolutionIfConflict: Boolean? = null,
        note: String = ""
    ) {
        updateClinicalState { state ->
            val updated = EdiAreaFallbackEngine.recordDualModalityFallbackEvidence(
                state = state.ediEngineState,
                fallbackUniqueId = fallbackUniqueId,
                observationEvidence = observationEvidence,
                interviewEvidence = interviewEvidence,
                humanResolutionIfConflict = humanResolutionIfConflict,
                note = note
            )
            state.copy(ediEngineState = bindActiveOriginContextIfNeeded(state, updated))
        }
    }

    fun updateEdiItemClinicalNote(
        itemUniqueId: String,
        note: String
    ) {
        updateClinicalState { state ->
            val session = state.ediEngineState.activeSession
            val updatedNotes = if (note.isBlank()) {
                session.itemClinicalNotes - itemUniqueId
            } else {
                session.itemClinicalNotes + (itemUniqueId to note)
            }
            val updatedEngine = state.ediEngineState.copy(
                activeSession = session.copy(itemClinicalNotes = updatedNotes)
            )
            state.copy(
                ediEngineState = bindActiveOriginContextIfNeeded(state, updatedEngine)
            )
        }
    }

    // =========================================================================
    // LOTE HUANCA-03A & HUANCA-03B: REGISTRO CLÍNICO, PERSISTENCIA CIFRADA,
    // AUTOGUARDADO E HISTORIAL CLÍNICO DE HUANCA TEST
    // =========================================================================

    private fun hasPersistableHuancaClinicalChange(
        before: HuancaEvaluationSessionState,
        after: HuancaEvaluationSessionState
    ): Boolean {
        return before.huancaEvaluationUuid != after.huancaEvaluationUuid ||
            before.milestoneRecords != after.milestoneRecords ||
            before.generalClinicalObservation != after.generalClinicalObservation ||
            before.initialCaregiverQuestions != after.initialCaregiverQuestions ||
            before.professionalClinicalDecision != after.professionalClinicalDecision ||
            before.persistenceStatus != after.persistenceStatus
    }

    private fun updateHuancaClinicalState(
        transform: (HuancaEvaluationSessionState) -> HuancaEvaluationSessionState
    ) {
        var shouldTriggerHuancaAutosave = false
        _uiState.update { current ->
            val currentSession = current.huancaSessionState
            if (currentSession.isReadOnlyConsultationMode ||
                currentSession.persistenceStatus == HuancaPersistenceStatus.COMPLETED_READ_ONLY
            ) {
                val readOnlyMsg = "Modo consulta (solo lectura): evaluación Huanca finalizada protegida contra modificaciones."
                return@update current.copy(
                    huancaSessionState = currentSession.copy(
                        isReadOnlyConsultationMode = true,
                        persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                        persistenceStatusMessage = readOnlyMsg,
                        lastSessionStatusMessage = readOnlyMsg
                    )
                )
            }
            val transformedSession = transform(currentSession)
            if (!hasHuancaPersistence || !hasPersistableHuancaClinicalChange(currentSession, transformedSession)) {
                current.copy(huancaSessionState = transformedSession)
            } else {
                val nextRev = maxOf(
                    huancaMutationCounter.incrementAndGet(),
                    currentSession.lastPersistedRevision + 1L
                )
                huancaMutationCounter.set(nextRev)
                shouldTriggerHuancaAutosave = true
                current.copy(
                    huancaSessionState = transformedSession.copy(
                        isRoomPersistenceEnabled = true,
                        persistenceIndicatorState = AutosaveUiIndicatorState.PENDING_CHANGES,
                        persistenceStatusMessage = "Cambios pendientes de guardar…",
                        wasRestoredFromPersistence = false,
                        persistenceRecoveryErrorMessage = null
                    )
                )
            }
        }
        if (shouldTriggerHuancaAutosave) {
            scheduleHuancaAutosave()
        }
    }

    private fun scheduleHuancaAutosave() {
        val repo = persistenceRepository ?: return
        if (!repo.hasHuancaPersistenceSupport) return
        val scheduledGeneration = activeSessionGeneration.get()
        val scheduledSnapshot = _uiState.value
        val scheduledHuancaUuid = scheduledSnapshot.huancaSessionState.huancaEvaluationUuid
        val scheduledSubjectUuid = scheduledSnapshot.patientIdentification.patientSubjectUuid
        huancaAutosaveDebounceJob?.cancel()
        huancaAutosaveDebounceJob = viewModelScope.launch(ioDispatcher) {
            if (autosaveDebounceMs > 0L) {
                delay(autosaveDebounceMs)
            }
            drainPendingHuancaSavesInternal(
                repo = repo,
                isManualTrigger = false,
                expectedSessionGeneration = scheduledGeneration,
                expectedHuancaUuid = scheduledHuancaUuid,
                expectedSubjectUuid = scheduledSubjectUuid
            )
        }
    }

    /**
     * Espera de forma determinista a que concluya cualquier autoguardado Huanca pendiente o en vuelo.
     */
    suspend fun awaitPendingHuancaAutosave(): SaveHuancaEvaluationResult? {
        val repo = persistenceRepository ?: return null
        if (!repo.hasHuancaPersistenceSupport) return null
        huancaAutosaveDebounceJob?.cancel()
        return withContext(ioDispatcher) {
            drainPendingHuancaSavesInternal(repo = repo, isManualTrigger = false)
        }
    }

    /**
     * HUANCA-03B (Sección 4):
     * Guardado manual seguro e idempotente de la evaluación activa de Huanca Test.
     */
    fun saveCurrentHuancaEvaluationManually() {
        val repo = persistenceRepository
        if (repo == null || !repo.hasHuancaPersistenceSupport) {
            _uiState.update { state ->
                state.copy(
                    huancaSessionState = state.huancaSessionState.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = "No se pudo guardar: almacenamiento Room de Huanca Test no inicializado.",
                        lastSessionStatusMessage = "No se pudo guardar: almacenamiento Room de Huanca Test no inicializado."
                    )
                )
            }
            return
        }
        if (_uiState.value.huancaSessionState.isReadOnlyConsultationMode) {
            val readOnlyMsg = "Modo consulta (solo lectura): la evaluación Huanca finalizada ya se encuentra resguardada."
            _uiState.update { state ->
                state.copy(
                    huancaSessionState = state.huancaSessionState.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                        persistenceStatusMessage = readOnlyMsg,
                        lastSessionStatusMessage = readOnlyMsg
                    )
                )
            }
            return
        }
        val manualGeneration = activeSessionGeneration.get()
        val manualHuancaUuid = _uiState.value.huancaSessionState.huancaEvaluationUuid
        val manualSubjectUuid = _uiState.value.patientIdentification.patientSubjectUuid
        huancaAutosaveDebounceJob?.cancel()
        _uiState.update { state ->
            state.copy(
                huancaSessionState = state.huancaSessionState.copy(
                    isRoomPersistenceEnabled = true,
                    persistenceIndicatorState = AutosaveUiIndicatorState.SAVING,
                    persistenceStatusMessage = "Guardando…"
                )
            )
        }
        huancaAutosaveDebounceJob = viewModelScope.launch(ioDispatcher) {
            drainPendingHuancaSavesInternal(
                repo = repo,
                isManualTrigger = true,
                expectedSessionGeneration = manualGeneration,
                expectedHuancaUuid = manualHuancaUuid,
                expectedSubjectUuid = manualSubjectUuid
            )
        }
    }

    /**
     * Variante suspendida del guardado manual de Huanca Test para verificación determinista.
     */
    suspend fun saveCurrentHuancaEvaluationManuallySuspend(): SaveHuancaEvaluationResult {
        val repo = persistenceRepository
        if (repo == null || !repo.hasHuancaPersistenceSupport) {
            val errMsg = "Almacenamiento Room de Huanca Test no inicializado."
            _uiState.update { state ->
                state.copy(
                    huancaSessionState = state.huancaSessionState.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = "No se pudo guardar: $errMsg",
                        lastSessionStatusMessage = "No se pudo guardar: $errMsg"
                    )
                )
            }
            return SaveHuancaEvaluationResult.Failure(
                huancaEvaluationUuid = _uiState.value.huancaSessionState.huancaEvaluationUuid,
                reason = errMsg
            )
        }
        if (_uiState.value.huancaSessionState.isReadOnlyConsultationMode) {
            val readOnlyMsg = "Modo consulta (solo lectura): la evaluación Huanca finalizada no admite modificaciones."
            _uiState.update { state ->
                state.copy(
                    huancaSessionState = state.huancaSessionState.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                        persistenceStatusMessage = readOnlyMsg,
                        lastSessionStatusMessage = readOnlyMsg
                    )
                )
            }
            return SaveHuancaEvaluationResult.Failure(
                huancaEvaluationUuid = _uiState.value.huancaSessionState.huancaEvaluationUuid,
                reason = readOnlyMsg
            )
        }
        huancaAutosaveDebounceJob?.cancel()
        _uiState.update { state ->
            state.copy(
                huancaSessionState = state.huancaSessionState.copy(
                    isRoomPersistenceEnabled = true,
                    persistenceIndicatorState = AutosaveUiIndicatorState.SAVING,
                    persistenceStatusMessage = "Guardando…"
                )
            )
        }
        return withContext(ioDispatcher) {
            drainPendingHuancaSavesInternal(repo = repo, isManualTrigger = true)
                ?: SaveHuancaEvaluationResult.Failure(
                    huancaEvaluationUuid = _uiState.value.huancaSessionState.huancaEvaluationUuid,
                    reason = "No se ejecutó la transacción de guardado Huanca."
                )
        }
    }

    private suspend fun drainPendingHuancaSavesInternal(
        repo: CredEdiPersistenceRepository,
        isManualTrigger: Boolean,
        expectedSessionGeneration: Long? = null,
        expectedHuancaUuid: String? = null,
        expectedSubjectUuid: String? = null
    ): SaveHuancaEvaluationResult? = huancaSaveExecutionMutex.withLock {
        var lastResult: SaveHuancaEvaluationResult? = null
        var firstIteration = true

        while (true) {
            if (expectedSessionGeneration != null && activeSessionGeneration.get() != expectedSessionGeneration) {
                break
            }
            val snapshot = _uiState.value
            val huancaSnapshot = snapshot.huancaSessionState
            if (expectedHuancaUuid != null && huancaSnapshot.huancaEvaluationUuid != expectedHuancaUuid) {
                break
            }
            if (expectedSubjectUuid != null &&
                snapshot.patientIdentification.patientSubjectUuid != expectedSubjectUuid
            ) {
                break
            }
            if (huancaSnapshot.isReadOnlyConsultationMode) {
                break
            }
            val currentTargetRev = huancaMutationCounter.get()
            val alreadyUpToDate = huancaSnapshot.lastPersistedRevision >= currentTargetRev &&
                huancaSnapshot.persistenceIndicatorState == AutosaveUiIndicatorState.SAVED &&
                huancaSnapshot.lastSavedAtEpochMillis != null

            if (!isManualTrigger && alreadyUpToDate) {
                break
            }
            if (isManualTrigger && !firstIteration && alreadyUpToDate) {
                break
            }

            val revisionToPersist = if (
                isManualTrigger &&
                firstIteration &&
                currentTargetRev <= huancaSnapshot.lastPersistedRevision
            ) {
                val forcedRev = huancaSnapshot.lastPersistedRevision + 1L
                huancaMutationCounter.set(forcedRev)
                forcedRev
            } else {
                maxOf(currentTargetRev, huancaSnapshot.lastPersistedRevision + 1L).also {
                    if (it > currentTargetRev) {
                        huancaMutationCounter.set(it)
                    }
                }
            }

            firstIteration = false
            val generationBeforeWrite = activeSessionGeneration.get()

            _uiState.update { state ->
                if (activeSessionGeneration.get() != generationBeforeWrite ||
                    state.huancaSessionState.huancaEvaluationUuid != huancaSnapshot.huancaEvaluationUuid
                ) {
                    state
                } else {
                    state.copy(
                        huancaSessionState = state.huancaSessionState.copy(
                            isRoomPersistenceEnabled = true,
                            persistenceIndicatorState = AutosaveUiIndicatorState.SAVING,
                            persistenceStatusMessage = "Guardando…"
                        )
                    )
                }
            }

            val stateToPersist = _uiState.value
            val sessionToPersist = stateToPersist.huancaSessionState
            if (activeSessionGeneration.get() != generationBeforeWrite ||
                sessionToPersist.huancaEvaluationUuid != huancaSnapshot.huancaEvaluationUuid
            ) {
                break
            }

            val (saveResult, updatedHistory) = withContext(ioDispatcher + NonCancellable) {
                val res = repo.saveHuancaEvaluation(
                    state = stateToPersist,
                    requestedStatus = sessionToPersist.persistenceStatus,
                    markAsActiveDraft = true,
                    explicitRevision = revisionToPersist
                )
                if (res is SaveHuancaEvaluationResult.Success &&
                    repo.hasPatientIdentityLinkSupport &&
                    stateToPersist.patientIdentification.hasStableSubjectUuid
                ) {
                    val subjUuid = stateToPersist.patientIdentification.patientSubjectUuid
                    if (subjUuid != null) {
                        repo.registerInitialOrSubsequentControlIdentityLinks(
                            patientSubjectUuid = subjUuid,
                            linkedCredEvaluationUuid = stateToPersist.evaluationUuid,
                            dniTrimmed = "",
                            patientAliasSnapshot = stateToPersist.patientIdentification.fullNameTrimmed,
                            birthDateSnapshot = stateToPersist.fechaNacimiento,
                            reason = PatientIdentityLinkReason.INITIAL_PATIENT_REGISTRATION,
                            confirmationDescription = "Registro automático de vínculo de control CRED al guardar Huanca Test"
                        )
                    }
                }
                val activeMasterSubject = stateToPersist.activePatientMaster?.patientSubjectUuid
                val history = if (res is SaveHuancaEvaluationResult.Success) {
                    if (repo.hasPatientMasterSupport && activeMasterSubject != null) {
                        repo.listSavedHuancaSummariesForPatientMaster(activeMasterSubject)
                    } else {
                        repo.listSavedHuancaSummariesForPatient(
                            linkedCredEvaluationUuid = stateToPersist.evaluationUuid,
                            dniTrimmed = stateToPersist.patientIdentification.dniTrimmed,
                            patientSubjectUuid = stateToPersist.patientIdentification.patientSubjectUuid
                        )
                    }
                } else {
                    sessionToPersist.savedPatientHuancaHistory
                }
                res to history
            }
            lastResult = saveResult

            if (activeSessionGeneration.get() != generationBeforeWrite ||
                _uiState.value.huancaSessionState.huancaEvaluationUuid != sessionToPersist.huancaEvaluationUuid
            ) {
                break
            }

            when (saveResult) {
                is SaveHuancaEvaluationResult.Success -> {
                    val latestRevAfterSave = huancaMutationCounter.get()
                    if (latestRevAfterSave <= revisionToPersist) {
                        val confirmMsg = if (isManualTrigger) {
                            "Evaluación Huanca guardada correctamente"
                        } else {
                            "Autoguardado completado"
                        }
                        _uiState.update { state ->
                            if (state.huancaSessionState.huancaEvaluationUuid != sessionToPersist.huancaEvaluationUuid) {
                                state
                            } else {
                                state.copy(
                                    huancaSessionState = state.huancaSessionState.copy(
                                        isRoomPersistenceEnabled = true,
                                        persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                                        persistenceStatusMessage = confirmMsg,
                                        lastSavedAtEpochMillis = saveResult.savedAtEpochMillis,
                                        lastPersistedRevision = saveResult.monotonicRevision,
                                        persistenceRecoveryErrorMessage = null,
                                        savedPatientHuancaHistory = updatedHistory
                                    )
                                )
                            }
                        }
                        break
                    } else {
                        _uiState.update { state ->
                            if (state.huancaSessionState.huancaEvaluationUuid != sessionToPersist.huancaEvaluationUuid) {
                                state
                            } else {
                                state.copy(
                                    huancaSessionState = state.huancaSessionState.copy(
                                        isRoomPersistenceEnabled = true,
                                        lastSavedAtEpochMillis = saveResult.savedAtEpochMillis,
                                        lastPersistedRevision = saveResult.monotonicRevision,
                                        savedPatientHuancaHistory = updatedHistory
                                    )
                                )
                            }
                        }
                    }
                }

                is SaveHuancaEvaluationResult.Failure -> {
                    val errMsg = "No se pudo guardar: ${saveResult.reason}"
                    _uiState.update { state ->
                        if (state.huancaSessionState.huancaEvaluationUuid != sessionToPersist.huancaEvaluationUuid) {
                            state
                        } else {
                            state.copy(
                                huancaSessionState = state.huancaSessionState.copy(
                                    isRoomPersistenceEnabled = true,
                                    persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                                    persistenceStatusMessage = errMsg,
                                    lastSessionStatusMessage = errMsg
                                )
                            )
                        }
                    }
                    break
                }
            }
        }
        lastResult
    }

    /**
     * HUANCA-03B (Sección 5):
     * Actualiza desde Room el historial clínico de evaluaciones de Huanca Test del paciente activo.
     */
    fun refreshHuancaEvaluationHistory() {
        val repo = persistenceRepository ?: return
        if (!repo.hasHuancaPersistenceSupport) return
        val current = _uiState.value
        val latest = try {
            runBlocking(ioDispatcher) {
                repo.listSavedHuancaSummariesForPatient(
                    linkedCredEvaluationUuid = current.evaluationUuid,
                    dniTrimmed = current.patientIdentification.dniTrimmed,
                    patientSubjectUuid = current.patientIdentification.patientSubjectUuid
                )
            }
        } catch (_: Throwable) {
            current.huancaSessionState.savedPatientHuancaHistory
        }
        _uiState.update { state ->
            state.copy(
                huancaSessionState = state.huancaSessionState.copy(
                    isRoomPersistenceEnabled = true,
                    savedPatientHuancaHistory = latest
                )
            )
        }
    }

    suspend fun refreshHuancaEvaluationHistorySuspend() {
        val repo = persistenceRepository ?: return
        if (!repo.hasHuancaPersistenceSupport) return
        val current = _uiState.value
        val latest = withContext(ioDispatcher) {
            repo.listSavedHuancaSummariesForPatient(
                linkedCredEvaluationUuid = current.evaluationUuid,
                dniTrimmed = current.patientIdentification.dniTrimmed,
                patientSubjectUuid = current.patientIdentification.patientSubjectUuid
            )
        }
        _uiState.update { state ->
            state.copy(
                huancaSessionState = state.huancaSessionState.copy(
                    isRoomPersistenceEnabled = true,
                    savedPatientHuancaHistory = latest
                )
            )
        }
    }

    /**
     * Despliega u oculta el historial de evaluaciones de Huanca Test del paciente activo.
     */
    fun toggleHuancaEvaluationHistory() {
        val willExpand = !_uiState.value.huancaSessionState.isHuancaHistoryExpanded
        val repo = persistenceRepository
        val current = _uiState.value
        val latestHistory = if (willExpand && repo != null && repo.hasHuancaPersistenceSupport) {
            try {
                runBlocking(ioDispatcher) {
                    repo.listSavedHuancaSummariesForPatient(
                        linkedCredEvaluationUuid = current.evaluationUuid,
                        dniTrimmed = current.patientIdentification.dniTrimmed,
                        patientSubjectUuid = current.patientIdentification.patientSubjectUuid
                    )
                }
            } catch (_: Throwable) {
                current.huancaSessionState.savedPatientHuancaHistory
            }
        } else {
            current.huancaSessionState.savedPatientHuancaHistory
        }
        _uiState.update { state ->
            state.copy(
                huancaSessionState = state.huancaSessionState.copy(
                    isHuancaHistoryExpanded = willExpand,
                    savedPatientHuancaHistory = latestHistory
                )
            )
        }
    }

    /**
     * HUANCA-03B (Sección 5):
     * Crea una nueva evaluación de Huanca Test para el paciente activo sin sobrescribir las anteriores.
     * - Si el borrador actual tiene contenido clínico y no está en modo de solo lectura, lo persiste
     *   primero en Room; si ocurre un fallo de almacenamiento, aborta la creación para evitar pérdida de datos.
     * - Genera un nuevo UUID único (`HUANCA_<UUID>`) y actualiza el historial del paciente.
     */
    fun startNewHuancaEvaluationForCurrentPatient() {
        runBlocking(ioDispatcher) {
            startNewHuancaEvaluationForCurrentPatientSuspend()
        }
    }

    suspend fun startNewHuancaEvaluationForCurrentPatientSuspend(): Boolean {
        val repo = persistenceRepository
        if (repo == null || !repo.hasHuancaPersistenceSupport) {
            startNewHuancaTemporarySession()
            return !_uiState.value.huancaSessionState.hasAnyRecordedData
        }

        huancaAutosaveDebounceJob?.cancel()
        val current = _uiState.value
        val huanca = current.huancaSessionState
        if (!huanca.isReadOnlyConsultationMode && hasHuancaContentOrPendingChanges(current)) {
            val savedOk = huancaSaveExecutionMutex.withLock {
                val nextRev = maxOf(huancaMutationCounter.get(), huanca.lastPersistedRevision) + 1L
                huancaMutationCounter.set(nextRev)
                val saveRes = withContext(ioDispatcher + NonCancellable) {
                    repo.saveHuancaEvaluation(
                        state = current,
                        requestedStatus = huanca.persistenceStatus,
                        markAsActiveDraft = false,
                        explicitRevision = nextRev
                    )
                }
                when (saveRes) {
                    is SaveHuancaEvaluationResult.Success -> true
                    is SaveHuancaEvaluationResult.Failure -> {
                        val errMsg = "Error de guardado: no se puede iniciar una nueva evaluación Huanca sin antes resguardar el borrador actual (${saveRes.reason})."
                        _uiState.update { state ->
                            state.copy(
                                huancaSessionState = state.huancaSessionState.copy(
                                    isRoomPersistenceEnabled = true,
                                    persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                                    persistenceStatusMessage = errMsg,
                                    lastSessionStatusMessage = errMsg
                                )
                            )
                        }
                        false
                    }
                }
            }
            if (!savedOk) {
                return false
            }
        }

        val updatedHistory = withContext(ioDispatcher) {
            repo.deactivateAllActiveHuancaDrafts()
            repo.listSavedHuancaSummariesForPatient(
                linkedCredEvaluationUuid = current.evaluationUuid,
                dniTrimmed = current.patientIdentification.dniTrimmed,
                patientSubjectUuid = current.patientIdentification.patientSubjectUuid
            )
        }

        val excluded = updatedHistory.map { it.huancaEvaluationUuid }.toSet() +
            huanca.huancaEvaluationUuid
        huancaMutationCounter.set(0L)
        val freshSession = HuancaEvaluationSessionState.createNewSession(
            excludedUuids = excluded,
            statusMessage = "Nueva evaluación Huanca iniciada para el paciente activo (evaluaciones previas resguardadas).",
            isRoomPersistenceEnabled = true
        ).copy(
            persistenceStatusMessage = "Nueva evaluación Huanca iniciada",
            savedPatientHuancaHistory = updatedHistory,
            isHuancaHistoryExpanded = huanca.isHuancaHistoryExpanded
        )

        _uiState.update { state ->
            state.copy(huancaSessionState = freshSession)
        }
        return true
    }

    /**
     * HUANCA-03B (Sección 5):
     * Recupera un borrador (`DRAFT`) o abre una evaluación del historial de Huanca Test del paciente activo.
     * - Si el registro tiene estado `COMPLETED_READ_ONLY`, se abre automáticamente en modo de solo lectura.
     * - Verifica que la evaluación pertenezca al paciente activo (aislamiento multipaciente).
     */
    fun restoreHuancaEvaluationFromHistory(targetHuancaUuid: String) {
        runBlocking(ioDispatcher) {
            restoreHuancaEvaluationFromHistorySuspend(targetHuancaUuid)
        }
    }

    suspend fun restoreHuancaEvaluationFromHistorySuspend(
        targetHuancaUuid: String,
        forceReadOnly: Boolean = false
    ): Boolean {
        val repo = persistenceRepository ?: return false
        if (!repo.hasHuancaPersistenceSupport) return false
        val cleanTargetUuid = targetHuancaUuid.trim()
        if (cleanTargetUuid.isEmpty()) return false

        huancaAutosaveDebounceJob?.cancel()
        val current = _uiState.value
        val currentHuanca = current.huancaSessionState

        if (
            cleanTargetUuid != currentHuanca.huancaEvaluationUuid &&
            !currentHuanca.isReadOnlyConsultationMode &&
            hasHuancaContentOrPendingChanges(current)
        ) {
            val savedCurrentOk = huancaSaveExecutionMutex.withLock {
                val nextRev = maxOf(huancaMutationCounter.get(), currentHuanca.lastPersistedRevision) + 1L
                huancaMutationCounter.set(nextRev)
                val saveRes = withContext(ioDispatcher + NonCancellable) {
                    repo.saveHuancaEvaluation(
                        state = current,
                        requestedStatus = currentHuanca.persistenceStatus,
                        markAsActiveDraft = false,
                        explicitRevision = nextRev
                    )
                }
                when (saveRes) {
                    is SaveHuancaEvaluationResult.Success -> true
                    is SaveHuancaEvaluationResult.Failure -> {
                        val errMsg = "Error de guardado: no se pudo resguardar el borrador Huanca actual antes de abrir el registro del historial (${saveRes.reason})."
                        _uiState.update { state ->
                            state.copy(
                                huancaSessionState = state.huancaSessionState.copy(
                                    isRoomPersistenceEnabled = true,
                                    persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                                    persistenceStatusMessage = errMsg,
                                    lastSessionStatusMessage = errMsg
                                )
                            )
                        }
                        false
                    }
                }
            }
            if (!savedCurrentOk) {
                return false
            }
        }

        val loadResult = withContext(ioDispatcher) {
            repo.loadHuancaEvaluationByUuid(cleanTargetUuid)
        }
        return when (loadResult) {
            is LoadHuancaEvaluationResult.Success -> {
                val record = loadResult.record
                val identityGraph = withContext(ioDispatcher) {
                    repo.resolveActiveIdentityGraphForPatient(
                        patientSubjectUuid = current.patientIdentification.patientSubjectUuid,
                        linkedCredEvaluationUuid = current.evaluationUuid,
                        dniTrimmed = current.patientIdentification.dniTrimmed
                    )
                }
                val activeOwnerOfTargetCred = if (repo.hasPatientIdentityLinkSupport && record.summary.linkedCredEvaluationUuid.isNotBlank()) {
                    withContext(ioDispatcher) {
                        repo.findActiveLinkByCredEvaluationUuid(record.summary.linkedCredEvaluationUuid)
                    }
                } else {
                    null
                }
                val ownedByDifferentSubject = activeOwnerOfTargetCred != null &&
                    identityGraph.resolvedSubjectHmac != null &&
                    activeOwnerOfTargetCred.patientSubjectHmac != identityGraph.resolvedSubjectHmac

                val belongsToCurrentPatient = !ownedByDifferentSubject && (
                    record.summary.linkedCredEvaluationUuid in identityGraph.activeCredEvaluationUuids ||
                        record.summary.patientIdentityHmac in identityGraph.activeIdentityHmacs
                    )
                if (!belongsToCurrentPatient) {
                    val isolationMsg = "Aislamiento multipaciente: la evaluación Huanca solicitada pertenece a otro paciente y no puede cargarse en el expediente activo."
                    _uiState.update { state ->
                        state.copy(
                            huancaSessionState = state.huancaSessionState.copy(
                                persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                                persistenceStatusMessage = isolationMsg,
                                lastSessionStatusMessage = isolationMsg
                            )
                        )
                    }
                    return false
                }

                val isReadOnly = forceReadOnly ||
                    record.summary.status == HuancaPersistenceStatus.COMPLETED_READ_ONLY
                val updatedHistory = withContext(ioDispatcher) {
                    if (!isReadOnly) {
                        repo.selectActiveHuancaDraft(cleanTargetUuid)
                    }
                    repo.listSavedHuancaSummariesForPatient(
                        linkedCredEvaluationUuid = current.evaluationUuid,
                        dniTrimmed = current.patientIdentification.dniTrimmed,
                        patientSubjectUuid = current.patientIdentification.patientSubjectUuid
                    )
                }

                huancaMutationCounter.set(record.summary.monotonicRevision)
                val statusMsg = if (isReadOnly) {
                    "Evaluación Huanca abierta en modo consulta (solo lectura)"
                } else {
                    "Borrador Huanca recuperado correctamente"
                }
                _uiState.update { state ->
                    state.copy(
                        huancaSessionState = record.restoredSessionState.copy(
                            isReadOnlyConsultationMode = isReadOnly,
                            isRoomPersistenceEnabled = true,
                            persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                            persistenceStatusMessage = statusMsg,
                            lastSessionStatusMessage = statusMsg,
                            lastSavedAtEpochMillis = record.summary.updatedAtEpochMillis,
                            lastPersistedRevision = record.summary.monotonicRevision,
                            wasRestoredFromPersistence = true,
                            persistenceRecoveryErrorMessage = null,
                            savedPatientHuancaHistory = updatedHistory,
                            isHuancaHistoryExpanded = currentHuanca.isHuancaHistoryExpanded
                        )
                    )
                }
                true
            }

            is LoadHuancaEvaluationResult.CorruptedOrUnreadable -> {
                val errMsg = "No se pudo abrir la evaluación Huanca seleccionada: ${loadResult.reason}"
                _uiState.update { state ->
                    state.copy(
                        huancaSessionState = state.huancaSessionState.copy(
                            persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                            persistenceStatusMessage = errMsg,
                            persistenceRecoveryErrorMessage = loadResult.reason,
                            lastSessionStatusMessage = errMsg
                        )
                    )
                }
                false
            }

            is LoadHuancaEvaluationResult.NotFound -> {
                val errMsg = "La evaluación Huanca solicitada no existe en el almacenamiento local."
                _uiState.update { state ->
                    state.copy(
                        huancaSessionState = state.huancaSessionState.copy(
                            persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                            persistenceStatusMessage = errMsg,
                            lastSessionStatusMessage = errMsg
                        )
                    )
                }
                false
            }
        }
    }

    /**
     * HUANCA-03B (Sección 5):
     * Abre una evaluación finalizada (`COMPLETED_READ_ONLY`) en modo estricto de solo lectura.
     */
    fun viewFinalizedHuancaEvaluationReadOnly(targetHuancaUuid: String) {
        runBlocking(ioDispatcher) {
            viewFinalizedHuancaEvaluationReadOnlySuspend(targetHuancaUuid)
        }
    }

    suspend fun viewFinalizedHuancaEvaluationReadOnlySuspend(targetHuancaUuid: String): Boolean {
        return restoreHuancaEvaluationFromHistorySuspend(
            targetHuancaUuid = targetHuancaUuid,
            forceReadOnly = true
        )
    }

    fun selectHuancaMilestoneSource(
        hitoId: String,
        source: HuancaInformationSource
    ) {
        val cleanId = hitoId.trim()
        if (cleanId.isEmpty()) return
        updateHuancaClinicalState { session ->
            val currentRecord = session.recordForMilestone(cleanId)
            val updatedRecord = currentRecord.withSelectedSource(source)
            session.copy(
                milestoneRecords = session.milestoneRecords + (cleanId to updatedRecord),
                lastSessionStatusMessage = updatedRecord.validationNotice
            )
        }
    }

    fun selectHuancaCaregiverReliability(
        hitoId: String,
        reliability: HuancaCaregiverReportReliability
    ) {
        val cleanId = hitoId.trim()
        if (cleanId.isEmpty()) return
        updateHuancaClinicalState { session ->
            val currentRecord = session.recordForMilestone(cleanId)
            val updatedRecord = currentRecord.withCaregiverReliability(reliability)
            session.copy(
                milestoneRecords = session.milestoneRecords + (cleanId to updatedRecord),
                lastSessionStatusMessage = updatedRecord.validationNotice
            )
        }
    }

    fun selectHuancaMilestoneRating(
        hitoId: String,
        rating: HuancaMilestoneRating
    ) {
        val cleanId = hitoId.trim()
        if (cleanId.isEmpty()) return
        updateHuancaClinicalState { session ->
            val currentRecord = session.recordForMilestone(cleanId)
            val updatedRecord = currentRecord.withSelectedRating(rating)
            session.copy(
                milestoneRecords = session.milestoneRecords + (cleanId to updatedRecord),
                lastSessionStatusMessage = updatedRecord.validationNotice
            )
        }
    }

    fun updateHuancaMilestoneObservation(
        hitoId: String,
        observation: String
    ) {
        val cleanId = hitoId.trim()
        if (cleanId.isEmpty()) return
        updateHuancaClinicalState { session ->
            val currentRecord = session.recordForMilestone(cleanId)
            val updatedRecord = currentRecord.withClinicalObservation(observation)
            session.copy(
                milestoneRecords = session.milestoneRecords + (cleanId to updatedRecord)
            )
        }
    }

    fun updateHuancaGeneralObservation(observation: String) {
        updateHuancaClinicalState { session ->
            session.copy(
                generalClinicalObservation = observation
            )
        }
    }

    fun updateHuancaInitialQuestionPreocupacion(answer: HuancaBinaryAnswer) {
        updateHuancaClinicalState { session ->
            session.copy(
                initialCaregiverQuestions = session.initialCaregiverQuestions.copy(
                    preocupacionPorDesarrollo = answer
                )
            )
        }
    }

    fun updateHuancaInitialQuestionProblemas(answer: HuancaBinaryAnswer) {
        updateHuancaClinicalState { session ->
            session.copy(
                initialCaregiverQuestions = session.initialCaregiverQuestions.copy(
                    problemasConductaAprendizaje = answer
                )
            )
        }
    }

    fun updateHuancaInitialQuestionPerdidaHabilidades(answer: HuancaBinaryAnswer) {
        updateHuancaClinicalState { session ->
            session.copy(
                initialCaregiverQuestions = session.initialCaregiverQuestions.copy(
                    perdidaHabilidadesPrevias = answer
                )
            )
        }
    }

    fun updateHuancaInitialQuestionsObservation(observation: String) {
        updateHuancaClinicalState { session ->
            session.copy(
                initialCaregiverQuestions = session.initialCaregiverQuestions.copy(
                    observacionPreguntasIniciales = observation
                )
            )
        }
    }

    // =========================================================================
    // LOTE HUANCA-03C: INTERPRETACIÓN CLÍNICA, DECISIÓN PROFESIONAL,
    // FINALIZACIÓN INMUTABLE EN ROOM v3 Y NAVEGACIÓN SEGURA A PRUEBA EDI
    // =========================================================================

    fun updateHuancaProfessionalClinicalDecision(
        decisionSummary: String,
        clinicalRationale: String
    ) {
        updateHuancaClinicalState { session ->
            session.copy(
                professionalClinicalDecision = session.professionalClinicalDecision.copy(
                    decisionSummary = decisionSummary,
                    clinicalRationale = clinicalRationale,
                    recordedAtEpochMillis = if (decisionSummary.isNotBlank() || clinicalRationale.isNotBlank()) {
                        System.currentTimeMillis()
                    } else {
                        null
                    }
                )
            )
        }
    }

    fun evaluateCurrentHuancaClinicalInterpretation(
        isManualConsultativeModeActive: Boolean = false
    ): HuancaClinicalInterpretationResult {
        return HuancaClinicalInterpretationEngine.evaluateForState(
            state = _uiState.value,
            isManualConsultativeModeActive = isManualConsultativeModeActive
        )
    }

    /**
     * HUANCA-03C (Sección 11):
     * Navega hacia el módulo existente de Prueba EDI conservando intactos el `patientSubjectUuid`,
     * los datos del paciente activo, la evaluación EDI actual, sus respuestas, semáforo y Room.
     */
    fun navigateFromHuancaToEdi() {
        _uiState.update { state ->
            state.copy(
                currentTab = AppTab.EDI,
                showDatosEdiModal = false
            )
        }
    }

    /**
     * HUANCA-03C (Sección 10):
     * Finaliza la evaluación Huanca activa convirtiéndola en un registro histórico inmutable
     * (`COMPLETED_READ_ONLY`) solo tras validar todas las reglas clínicas y confirmar su
     * persistencia cifrada y verificación SHA-256 en Room v3.
     */
    fun finalizeCurrentHuancaEvaluation(isManualConsultativeModeActive: Boolean = false) {
        viewModelScope.launch(ioDispatcher) {
            finalizeCurrentHuancaEvaluationSuspend(
                isManualConsultativeModeActive = isManualConsultativeModeActive
            )
        }
    }

    suspend fun finalizeCurrentHuancaEvaluationSuspend(
        isManualConsultativeModeActive: Boolean = false
    ): FinalizeHuancaEvaluationResult {
        val current = _uiState.value
        val session = current.huancaSessionState
        val huancaUuid = session.huancaEvaluationUuid

        val repo = persistenceRepository
        if (repo == null || !repo.hasHuancaPersistenceSupport) {
            val errMsg = "No se puede finalizar: almacenamiento cifrado Room v3 de Huanca Test no inicializado."
            _uiState.update { state ->
                state.copy(
                    huancaSessionState = state.huancaSessionState.copy(
                        persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                        persistenceStatusMessage = errMsg,
                        lastSessionStatusMessage = errMsg
                    )
                )
            }
            return FinalizeHuancaEvaluationResult.Failure(
                huancaEvaluationUuid = huancaUuid,
                reason = errMsg
            )
        }

        if (session.isReadOnlyConsultationMode ||
            session.persistenceStatus == HuancaPersistenceStatus.COMPLETED_READ_ONLY
        ) {
            val readOnlyMsg = "Esta evaluación Huanca ya fue finalizada y se encuentra protegida en modo solo lectura."
            _uiState.update { state ->
                state.copy(
                    huancaSessionState = state.huancaSessionState.copy(
                        isReadOnlyConsultationMode = true,
                        persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                        persistenceStatusMessage = readOnlyMsg,
                        lastSessionStatusMessage = readOnlyMsg
                    )
                )
            }
            return FinalizeHuancaEvaluationResult.Blocked(
                huancaEvaluationUuid = huancaUuid,
                reason = readOnlyMsg,
                interpretationStatus = session.finalizedClinicalInterpretation?.parsedStatus
            )
        }

        val interpretation = HuancaClinicalInterpretationEngine.evaluateForState(
            state = current,
            isManualConsultativeModeActive = isManualConsultativeModeActive
        )

        if (!interpretation.canFinalizeEvaluation) {
            val blockedReason = interpretation.finalizationBlockedReason
                ?: "No se cumplen las condiciones clínicas y de integridad para finalizar esta evaluación Huanca."
            _uiState.update { state ->
                state.copy(
                    huancaSessionState = state.huancaSessionState.copy(
                        lastSessionStatusMessage = blockedReason
                    )
                )
            }
            return FinalizeHuancaEvaluationResult.Blocked(
                huancaEvaluationUuid = huancaUuid,
                reason = blockedReason,
                interpretationStatus = interpretation.status
            )
        }

        if (!current.ediHasFechaNacimientoValida || !current.isChronologicalAgeVerifiable) {
            val blockedReason = "No se puede finalizar: la fecha de nacimiento o la edad cronológica no son verificables."
            _uiState.update { state ->
                state.copy(
                    huancaSessionState = state.huancaSessionState.copy(
                        lastSessionStatusMessage = blockedReason
                    )
                )
            }
            return FinalizeHuancaEvaluationResult.Blocked(
                huancaEvaluationUuid = huancaUuid,
                reason = blockedReason,
                interpretationStatus = interpretation.status
            )
        }

        huancaAutosaveDebounceJob?.cancel()

        return huancaSaveExecutionMutex.withLock {
            // Re-verificar dentro del mutex el estado más reciente antes de persistir
            val latestState = _uiState.value
            val latestSession = latestState.huancaSessionState
            if (latestSession.isReadOnlyConsultationMode ||
                latestSession.persistenceStatus == HuancaPersistenceStatus.COMPLETED_READ_ONLY
            ) {
                return@withLock FinalizeHuancaEvaluationResult.Blocked(
                    huancaEvaluationUuid = latestSession.huancaEvaluationUuid,
                    reason = "La evaluación Huanca ya fue finalizada y está protegida en modo solo lectura.",
                    interpretationStatus = latestSession.finalizedClinicalInterpretation?.parsedStatus
                )
            }

            val latestInterpretation = HuancaClinicalInterpretationEngine.evaluateForState(
                state = latestState,
                isManualConsultativeModeActive = isManualConsultativeModeActive
            )
            if (!latestInterpretation.canFinalizeEvaluation) {
                val blockedReason = latestInterpretation.finalizationBlockedReason
                    ?: "No se cumplen las condiciones clínicas para finalizar la evaluación Huanca."
                return@withLock FinalizeHuancaEvaluationResult.Blocked(
                    huancaEvaluationUuid = latestSession.huancaEvaluationUuid,
                    reason = blockedReason,
                    interpretationStatus = latestInterpretation.status
                )
            }

            // Indicar guardado en curso; JAMÁS mostrar confirmación antes de que Room confirme persistencia
            _uiState.update { state ->
                state.copy(
                    huancaSessionState = state.huancaSessionState.copy(
                        isRoomPersistenceEnabled = true,
                        persistenceIndicatorState = AutosaveUiIndicatorState.SAVING,
                        persistenceStatusMessage = "Finalizando y resguardando evaluación Huanca en Room…"
                    )
                )
            }

            val finalizedAt = System.currentTimeMillis()
            val pautaResult = HuancaOfficialCatalog.selectPautaForState(latestState)
            val capturedContext = HuancaClinicalSnapshotCodec.buildCapturedContextFromState(
                state = latestState,
                pautaResult = pautaResult
            )
            val decisionTimestamped = latestSession.professionalClinicalDecision.let { decision ->
                if (decision.hasAnyContent && decision.recordedAtEpochMillis == null) {
                    decision.copy(recordedAtEpochMillis = finalizedAt)
                } else {
                    decision
                }
            }
            val finalizedSnapshot = latestInterpretation.toPersistedSnapshot(
                finalizedAtEpochMillis = finalizedAt
            )
            val stateForFinalization = latestState.copy(
                huancaSessionState = latestSession.copy(
                    persistenceStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
                    isReadOnlyConsultationMode = true,
                    capturedContext = capturedContext,
                    professionalClinicalDecision = decisionTimestamped,
                    finalizedAtEpochMillis = finalizedAt,
                    finalizedClinicalInterpretation = finalizedSnapshot
                )
            )

            val targetRev = maxOf(
                huancaMutationCounter.get(),
                latestSession.lastPersistedRevision
            ) + 1L
            huancaMutationCounter.set(targetRev)

            val (saveResult, updatedHistory) = withContext(ioDispatcher + NonCancellable) {
                val res = repo.saveHuancaEvaluation(
                    state = stateForFinalization,
                    requestedStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
                    markAsActiveDraft = false,
                    explicitRevision = targetRev
                )
                if (res is SaveHuancaEvaluationResult.Success &&
                    repo.hasPatientIdentityLinkSupport &&
                    stateForFinalization.patientIdentification.hasStableSubjectUuid
                ) {
                    val subjUuid = stateForFinalization.patientIdentification.patientSubjectUuid
                    if (subjUuid != null) {
                        repo.registerInitialOrSubsequentControlIdentityLinks(
                            patientSubjectUuid = subjUuid,
                            linkedCredEvaluationUuid = stateForFinalization.evaluationUuid,
                            dniTrimmed = "",
                            patientAliasSnapshot = stateForFinalization.patientIdentification.fullNameTrimmed,
                            birthDateSnapshot = stateForFinalization.fechaNacimiento,
                            reason = PatientIdentityLinkReason.INITIAL_PATIENT_REGISTRATION,
                            confirmationDescription = "Vínculo de identidad confirmado al finalizar evaluación Huanca Test"
                        )
                    }
                }
                val history = if (res is SaveHuancaEvaluationResult.Success) {
                    repo.listSavedHuancaSummariesForPatient(
                        linkedCredEvaluationUuid = stateForFinalization.evaluationUuid,
                        dniTrimmed = stateForFinalization.patientIdentification.dniTrimmed,
                        patientSubjectUuid = stateForFinalization.patientIdentification.patientSubjectUuid
                    )
                } else {
                    latestSession.savedPatientHuancaHistory
                }
                res to history
            }

            when (saveResult) {
                is SaveHuancaEvaluationResult.Success -> {
                    val confirmMsg = "Evaluación Huanca finalizada y resguardada en Room v3 (solo lectura)."
                    _uiState.update { state ->
                        state.copy(
                            huancaSessionState = state.huancaSessionState.copy(
                                persistenceStatus = HuancaPersistenceStatus.COMPLETED_READ_ONLY,
                                isReadOnlyConsultationMode = true,
                                isRoomPersistenceEnabled = true,
                                persistenceIndicatorState = AutosaveUiIndicatorState.SAVED,
                                persistenceStatusMessage = confirmMsg,
                                lastSessionStatusMessage = confirmMsg,
                                lastSavedAtEpochMillis = saveResult.savedAtEpochMillis,
                                lastPersistedRevision = saveResult.monotonicRevision,
                                persistenceRecoveryErrorMessage = null,
                                capturedContext = capturedContext,
                                professionalClinicalDecision = decisionTimestamped,
                                finalizedAtEpochMillis = finalizedAt,
                                finalizedClinicalInterpretation = finalizedSnapshot,
                                savedPatientHuancaHistory = updatedHistory
                            )
                        )
                    }
                    FinalizeHuancaEvaluationResult.Success(
                        huancaEvaluationUuid = saveResult.huancaEvaluationUuid,
                        linkedCredEvaluationUuid = saveResult.linkedCredEvaluationUuid,
                        patientSubjectUuid = stateForFinalization.patientIdentification.patientSubjectUuid,
                        interpretationStatus = latestInterpretation.status,
                        finalizedAtEpochMillis = finalizedAt,
                        monotonicRevision = saveResult.monotonicRevision,
                        plaintextSha256 = saveResult.plaintextSha256
                    )
                }

                is SaveHuancaEvaluationResult.Failure -> {
                    val errMsg = "No se pudo finalizar la evaluación Huanca: ${saveResult.reason}"
                    _uiState.update { state ->
                        state.copy(
                            huancaSessionState = state.huancaSessionState.copy(
                                persistenceStatus = HuancaPersistenceStatus.DRAFT,
                                isReadOnlyConsultationMode = false,
                                isRoomPersistenceEnabled = true,
                                persistenceIndicatorState = AutosaveUiIndicatorState.ERROR,
                                persistenceStatusMessage = errMsg,
                                lastSessionStatusMessage = errMsg
                            )
                        )
                    }
                    FinalizeHuancaEvaluationResult.Failure(
                        huancaEvaluationUuid = saveResult.huancaEvaluationUuid,
                        reason = saveResult.reason,
                        cause = saveResult.cause
                    )
                }
            }
        }
    }

    fun startNewHuancaTemporarySession(
        reason: String = "Nueva sesión temporal en memoria iniciada"
    ) {
        if (_uiState.value.huancaSessionState.hasAnyRecordedData) {
            requestHuancaDiscardConfirmation(
                HuancaPendingDiscardAction.ResetHuancaTemporarySession(reason)
            )
            return
        }
        applyConfirmedResetHuancaTemporarySession(reason)
    }

    private fun applyConfirmedResetHuancaTemporarySession(reason: String) {
        huancaAutosaveDebounceJob?.cancel()
        huancaMutationCounter.set(0L)
        _uiState.update { state ->
            val previousUuid = state.huancaSessionState.huancaEvaluationUuid
            val preservedHistory = state.huancaSessionState.savedPatientHuancaHistory
            val isExpanded = state.huancaSessionState.isHuancaHistoryExpanded
            state.copy(
                huancaSessionState = HuancaEvaluationSessionState.createNewSession(
                    excludedUuids = setOf(previousUuid),
                    statusMessage = reason,
                    isRoomPersistenceEnabled = hasHuancaPersistence
                ).copy(
                    savedPatientHuancaHistory = preservedHistory,
                    isHuancaHistoryExpanded = isExpanded
                )
            )
        }
    }

    private fun requestHuancaDiscardConfirmation(action: HuancaPendingDiscardAction) {
        _uiState.update { state ->
            state.copy(
                huancaSessionState = state.huancaSessionState.copy(
                    pendingDiscardConfirmation = HuancaPendingDiscardConfirmation(
                        pendingAction = action,
                        warningMessage = HUANCA_UNSAVED_DISCARD_WARNING_MESSAGE
                    ),
                    lastSessionStatusMessage = HUANCA_UNSAVED_DISCARD_WARNING_MESSAGE
                )
            )
        }
    }

    /**
     * Opción «Cancelar» del diálogo de protección contra pérdida de información temporal de Huanca Test:
     * Conserva intacta la sesión temporal actual y la identidad del paciente activo.
     */
    fun cancelHuancaTemporaryDiscard() {
        _uiState.update { state ->
            state.copy(
                huancaSessionState = state.huancaSessionState.copy(
                    pendingDiscardConfirmation = null,
                    lastSessionStatusMessage = "Operación cancelada: se conservó intacta la sesión temporal actual de Huanca Test."
                )
            )
        }
    }

    /**
     * Opción «Descartar y continuar» del diálogo de protección contra pérdida de información temporal de Huanca Test:
     * Permite el cambio solicitado y genera una nueva sesión temporal Huanca con UUID único.
     */
    fun confirmHuancaTemporaryDiscardAndContinue(): Boolean {
        return runBlocking(ioDispatcher) {
            confirmHuancaTemporaryDiscardAndContinueSuspend()
        }
    }

    suspend fun confirmHuancaTemporaryDiscardAndContinueSuspend(): Boolean {
        val pending = _uiState.value.huancaSessionState.pendingDiscardConfirmation
            ?: return false
        return when (val action = pending.pendingAction) {
            is HuancaPendingDiscardAction.StartNewPatientEvaluation ->
                startNewPatientEvaluationSuspend(forceDiscardHuancaIfNeeded = true)

            is HuancaPendingDiscardAction.CreateNewPatientWithIdentification -> {
                val res = createNewPatientEvaluationWithIdentificationSuspend(
                    fullName = action.fullName,
                    dni = action.dni,
                    allowPendingIdentification = action.allowPendingIdentification,
                    forceDiscardHuancaIfNeeded = true
                )
                res is NewEvaluationCreationResult.Success
            }

            is HuancaPendingDiscardAction.ContinueEvaluationFromHistory ->
                continueEvaluationFromHistorySuspend(
                    targetEvaluationUuid = action.targetEvaluationUuid,
                    forceDiscardHuancaIfNeeded = true
                )

            is HuancaPendingDiscardAction.ViewCompletedEvaluationFromHistory ->
                viewCompletedEvaluationFromHistorySuspend(
                    targetEvaluationUuid = action.targetEvaluationUuid,
                    forceDiscardHuancaIfNeeded = true
                )

            is HuancaPendingDiscardAction.ConfirmDeleteActiveEvaluationFromHistory ->
                confirmDeleteEvaluationFromHistorySuspend(forceDiscardHuancaIfNeeded = true)

            is HuancaPendingDiscardAction.StartNewEdiEvaluationEpisode -> {
                applyConfirmedStartNewEdiEvaluationEpisode(action.reason)
                true
            }

            is HuancaPendingDiscardAction.ChangePatientDni -> {
                applyConfirmedPatientDniChange(action.newDni)
                true
            }

            is HuancaPendingDiscardAction.ChangePatientSexo -> {
                applySexoChangeInternal(
                    sexo = action.newSexo,
                    resetHuancaSession = true
                )
                true
            }

            is HuancaPendingDiscardAction.ChangePatientFechaNacimiento -> {
                applyFechaNacimientoChangeInternal(
                    normalized = action.newFechaNacimiento,
                    resetHuancaSession = true
                )
                true
            }

            is HuancaPendingDiscardAction.ResetHuancaTemporarySession -> {
                applyConfirmedResetHuancaTemporarySession(action.reason)
                true
            }
        }
    }

    // =========================================================================
    // ROOM v4 — LOTE 3: ORQUESTACIÓN SEGURA DE IDENTIDAD COMPARTIDA DEL PACIENTE
    // =========================================================================

    private fun requireConfiguredPatientMasterRepository(): CredEdiPersistenceRepository? {
        val repo = persistenceRepository
        if (repo == null || !repo.hasPatientMasterSupport) {
            _uiState.update {
                it.copy(
                    sharedPatientLastErrorOrConflictMessage = "Operación rechazada: el repositorio Room v4 de pacientes maestros no está configurado."
                )
            }
            return null
        }
        return repo
    }

    private fun buildBaselineStateFromMaster(
        state: CredEdiUiState,
        master: PatientMasterRecord
    ): CredEdiUiState {
        val effectiveEgWeeks = (master.egSemanas ?: 32).coerceIn(20, 44)
        val effectiveEgDays = master.egDias.coerceIn(0, 6)
        return state.copy(
            sexo = master.sexo ?: state.sexo,
            fechaNacimiento = master.fechaNacimiento,
            esPrematuro = master.esPrematuro,
            egSemanas = effectiveEgWeeks,
            egDias = effectiveEgDays,
            ediEgRegistrada = master.ediEgRegistrada,
            ediBirthMaturityCondition = master.ediBirthMaturityCondition,
            ediEgSemanasInput = effectiveEgWeeks.toString()
        )
    }

    private fun buildDemographicProposalFromMaster(
        state: CredEdiUiState,
        master: PatientMasterRecord
    ): DemographicChangeProposal {
        val pendingNames = state.pendingPatientMasterProposal
        return DemographicChangeProposal(
            firstNames = pendingNames?.firstNames ?: master.firstNames,
            lastNames = pendingNames?.lastNames ?: master.lastNames,
            nameStructureMode = pendingNames?.nameStructureMode ?: master.nameStructureMode,
            legacyCombinedFullName = pendingNames?.legacyCombinedFullName ?: master.legacyCombinedFullName,
            fechaNacimiento = state.fechaNacimiento.ifBlank { master.fechaNacimiento },
            sexo = state.sexo,
            esPrematuro = state.esPrematuro,
            egSemanas = state.egSemanas,
            egDias = state.egDias,
            ediBirthMaturityCondition = state.ediBirthMaturityCondition,
            ediEgRegistrada = state.ediEgRegistrada
        )
    }

    private fun proposalDiffersFromMaster(
        proposal: DemographicChangeProposal,
        master: PatientMasterRecord
    ): Boolean {
        val normalizedBirth = SharedPatientMasterOrchestrator.normalizeStrictCalendarDate(proposal.fechaNacimiento)
            ?: proposal.fechaNacimiento.trim()
        val expectedWeeks = if (proposal.ediEgRegistrada) proposal.egSemanas else null
        val expectedDays = if (proposal.ediEgRegistrada) proposal.egDias else 0
        val masterWeeks = if (master.ediEgRegistrada) master.egSemanas else null
        val masterDays = if (master.ediEgRegistrada) master.egDias else 0
        val namesDiffer = when (proposal.nameStructureMode) {
            PatientNameStructureMode.STRUCTURED_SEPARATE ->
                proposal.nameStructureMode != master.nameStructureMode ||
                    proposal.firstNames.trim() != master.firstNames.trim() ||
                    proposal.lastNames.trim() != master.lastNames.trim()
            PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED ->
                proposal.nameStructureMode != master.nameStructureMode ||
                    proposal.legacyCombinedFullName.trim() != master.legacyCombinedFullName.trim()
        }
        return namesDiffer ||
            normalizedBirth != master.fechaNacimiento ||
            proposal.sexo != master.sexo ||
            proposal.esPrematuro != master.esPrematuro ||
            proposal.ediEgRegistrada != master.ediEgRegistrada ||
            proposal.ediBirthMaturityCondition != master.ediBirthMaturityCondition ||
            expectedWeeks != masterWeeks ||
            expectedDays != masterDays
    }

    private fun interceptSharedDemographicChangeIfImpactsClinicalData(
        currentState: CredEdiUiState,
        activeMaster: PatientMasterRecord,
        proposal: DemographicChangeProposal,
        sourceOrigin: String
    ): Boolean {
        val baselineState = buildBaselineStateFromMaster(currentState, activeMaster)
        val impact = SharedPatientMasterOrchestrator.assessDemographicChangeImpact(
            currentState = baselineState,
            proposal = proposal
        )
        if (!impact.requiresExplicitConfirmation) {
            return false
        }
        patientMasterAutosaveJob?.cancel()
        patientMasterMutationCounter.incrementAndGet()
        val msg = buildString {
            append("Confirmación requerida: el cambio demográfico altera la interpretación clínica con datos registrados.")
            if (impact.impactLines.isNotEmpty()) {
                append(" ")
                append(impact.impactLines.joinToString(" | "))
            }
        }
        val pending = PendingSharedDemographicChangeConfirmation(
            patientSubjectUuid = activeMaster.patientSubjectUuid,
            proposal = proposal,
            impact = impact,
            sourceOrigin = sourceOrigin,
            confirmationMessage = msg
        )
        val effectiveEgWeeks = (activeMaster.egSemanas ?: 32).coerceIn(20, 44)
        val effectiveEgDays = activeMaster.egDias.coerceIn(0, 6)
        _uiState.update { state ->
            val reverted = state.copy(
                sexo = activeMaster.sexo ?: state.sexo,
                fechaNacimiento = activeMaster.fechaNacimiento,
                esPrematuro = activeMaster.esPrematuro,
                egSemanas = effectiveEgWeeks,
                egDias = effectiveEgDays,
                ediEgRegistrada = activeMaster.ediEgRegistrada,
                ediBirthMaturityCondition = activeMaster.ediBirthMaturityCondition,
                ediEgSemanasInput = effectiveEgWeeks.toString(),
                frbItems = SharedPatientMasterOrchestrator.buildFrbItemsForMaster(
                    currentFrb = state.frbItems,
                    esPrematuro = activeMaster.esPrematuro,
                    egSemanas = effectiveEgWeeks,
                    ediEgRegistrada = activeMaster.ediEgRegistrada
                ),
                pendingSharedDemographicChangeConfirmation = pending,
                sharedPatientLastErrorOrConflictMessage = msg,
                patientMasterSaveIndicatorState = AutosaveUiIndicatorState.IDLE,
                patientMasterSaveStatusMessage = null,
                pendingPatientMasterProposal = null
            )
            syncEdiTemplateQuestions(reverted)
        }
        return true
    }

    /**
     * Evalúa de forma pura y centralizada el impacto clínico de una propuesta de cambio demográfico
     * sobre el paciente activo sin modificar aún Room ni `_uiState`.
     */
    fun assessSharedDemographicChangeImpact(
        proposal: DemographicChangeProposal
    ): DemographicChangeImpactReport {
        val currentState = _uiState.value
        val baseline = currentState.activePatientMaster?.let {
            buildBaselineStateFromMaster(currentState, it)
        } ?: currentState
        return SharedPatientMasterOrchestrator.assessDemographicChangeImpact(
            currentState = baseline,
            proposal = proposal
        )
    }

    /**
     * Autoguardado controlado para modificaciones ordinarias de un paciente maestro existente
     * desde el formulario compartido (MODO EDIT) o desde los controles demográficos de Calculadora.
     *
     * Reglas de seguridad:
     * - Jamás ejecuta autoguardado para creación inicial (`activePatientMaster == null`), DNI,
     *   separación de nombres legados combinados o cambios con impacto clínico que requieran confirmación.
     * - Marca inmediatamente `Guardando…` (`AutosaveUiIndicatorState.SAVING`) y nunca muestra `Guardado`
     *   antes del `COMMIT` real en SQLite.
     * - Serializa escrituras por paciente con `patientMasterSaveMutex` y descarta respuestas viejas
     *   mediante `patientMasterMutationCounter` y `expectedRevision`.
     */
    fun schedulePatientMasterAutosaveFromForm(
        proposal: DemographicChangeProposal,
        sourceOrigin: String = "SHARED_FORM_AUTOSAVE"
    ) {
        schedulePatientMasterAutosave(
            proposal = proposal,
            sourceOrigin = sourceOrigin
        )
    }

    private fun schedulePatientMasterAutosave(
        proposal: DemographicChangeProposal,
        sourceOrigin: String
    ) {
        if (!hasPatientMasterPersistence) return
        val currentState = _uiState.value
        if (currentState.isReadOnlyConsultationMode) return
        val activeMaster = currentState.activePatientMaster ?: return

        // La separación de un nombre legado combinado requiere confirmación explícita del profesional
        if (activeMaster.nameStructureMode == PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED &&
            proposal.nameStructureMode == PatientNameStructureMode.STRUCTURED_SEPARATE
        ) {
            return
        }

        val validationError = SharedPatientMasterOrchestrator.validateDemographicProposal(
            proposal = proposal,
            referenceEvaluationDate = currentState.fechaEvaluacion
        )
        if (validationError != null) {
            patientMasterAutosaveJob?.cancel()
            val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(validationError)
            _uiState.update { state ->
                state.copy(
                    patientMasterSaveIndicatorState = AutosaveUiIndicatorState.PENDING_CHANGES,
                    patientMasterSaveStatusMessage = sanitized,
                    pendingPatientMasterProposal = proposal
                )
            }
            return
        }

        val normalizedBirth = SharedPatientMasterOrchestrator.normalizeStrictCalendarDate(proposal.fechaNacimiento)
            .orEmpty()
        val normalizedProposal = proposal.copy(
            firstNames = proposal.firstNames.trim(),
            lastNames = proposal.lastNames.trim(),
            legacyCombinedFullName = proposal.legacyCombinedFullName.trim(),
            fechaNacimiento = normalizedBirth
        )

        if (!proposalDiffersFromMaster(normalizedProposal, activeMaster)) {
            patientMasterAutosaveJob?.cancel()
            _uiState.update { state ->
                state.copy(
                    patientMasterSaveIndicatorState = if (state.lastPatientMasterSavedAtEpochMillis != null) {
                        AutosaveUiIndicatorState.SAVED
                    } else {
                        AutosaveUiIndicatorState.IDLE
                    },
                    patientMasterSaveStatusMessage = if (state.lastPatientMasterSavedAtEpochMillis != null) {
                        "Guardado"
                    } else {
                        null
                    },
                    pendingPatientMasterProposal = null,
                    sharedPatientLastErrorOrConflictMessage = null
                )
            }
            return
        }

        if (interceptSharedDemographicChangeIfImpactsClinicalData(
                currentState = currentState,
                activeMaster = activeMaster,
                proposal = normalizedProposal,
                sourceOrigin = sourceOrigin
            )
        ) {
            return
        }

        val mutationRev = patientMasterMutationCounter.incrementAndGet()
        val expectedSessionGen = activeSessionGeneration.get()
        val targetSubjectUuid = activeMaster.patientSubjectUuid

        _uiState.update { state ->
            state.copy(
                patientMasterSaveIndicatorState = AutosaveUiIndicatorState.SAVING,
                patientMasterSaveStatusMessage = "Guardando…",
                pendingPatientMasterProposal = normalizedProposal,
                sharedPatientLastErrorOrConflictMessage = null
            )
        }

        patientMasterAutosaveJob?.cancel()
        patientMasterAutosaveJob = viewModelScope.launch(ioDispatcher) {
            if (autosaveDebounceMs > 0L) {
                delay(autosaveDebounceMs)
            }
            executePatientMasterAutosaveInternal(
                targetSubjectUuid = targetSubjectUuid,
                expectedSessionGen = expectedSessionGen,
                mutationRev = mutationRev,
                proposal = normalizedProposal,
                sourceOrigin = sourceOrigin
            )
        }
    }

    private suspend fun executePatientMasterAutosaveInternal(
        targetSubjectUuid: String,
        expectedSessionGen: Long,
        mutationRev: Long,
        proposal: DemographicChangeProposal,
        sourceOrigin: String
    ) {
        val repo = persistenceRepository ?: return
        if (!repo.hasPatientMasterSupport) return

        patientMasterSaveMutex.withLock {
            if (activeSessionGeneration.get() != expectedSessionGen) return@withLock
            if (patientMasterMutationCounter.get() != mutationRev) return@withLock
            val currentState = _uiState.value
            val latestMaster = currentState.activePatientMaster ?: return@withLock
            if (latestMaster.patientSubjectUuid != targetSubjectUuid) return@withLock

            val baseline = buildBaselineStateFromMaster(currentState, latestMaster)
            val impact = SharedPatientMasterOrchestrator.assessDemographicChangeImpact(
                currentState = baseline,
                proposal = proposal
            )
            if (impact.requiresExplicitConfirmation) {
                interceptSharedDemographicChangeIfImpactsClinicalData(
                    currentState = currentState,
                    activeMaster = latestMaster,
                    proposal = proposal,
                    sourceOrigin = sourceOrigin
                )
                return@withLock
            }

            applyPersistedDemographicProposalLockedInternal(
                repo = repo,
                activeMaster = latestMaster,
                proposal = proposal,
                impact = impact,
                isConfirmedAfterClinicalWarning = false,
                expectedMutationRev = mutationRev
            )
        }
    }

    /**
     * Fuerza y espera la finalización de cualquier autoguardado pendiente de la ficha maestra
     * antes de cerrar el formulario de edición o cambiar de paciente.
     */
    suspend fun flushAndAwaitPendingPatientMasterSaveSuspend(): SharedPatientUiOperationResult {
        val repo = requireConfiguredPatientMasterRepository()
            ?: return SharedPatientUiOperationResult.RepositoryNotConfigured(
                "El repositorio Room v4 de pacientes maestros no está configurado."
            )
        patientMasterAutosaveJob?.cancel()

        return patientMasterSaveMutex.withLock {
            val currentState = _uiState.value
            val activeMaster = currentState.activePatientMaster
                ?: return@withLock SharedPatientUiOperationResult.ValidationError(
                    "No existe un paciente maestro activo."
                )
            val pendingProposal = currentState.pendingPatientMasterProposal
                ?: return@withLock SharedPatientUiOperationResult.Success(
                    patient = activeMaster,
                    message = "Ficha maestra sincronizada."
                )

            val validationError = SharedPatientMasterOrchestrator.validateDemographicProposal(
                proposal = pendingProposal,
                referenceEvaluationDate = currentState.fechaEvaluacion
            )
            if (validationError != null) {
                val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(validationError)
                _uiState.update { state ->
                    state.copy(
                        patientMasterSaveIndicatorState = AutosaveUiIndicatorState.ERROR,
                        patientMasterSaveStatusMessage = sanitized,
                        sharedPatientLastErrorOrConflictMessage = sanitized
                    )
                }
                return@withLock SharedPatientUiOperationResult.ValidationError(sanitized)
            }

            val normalizedBirth = SharedPatientMasterOrchestrator.normalizeStrictCalendarDate(pendingProposal.fechaNacimiento)
                .orEmpty()
            val normalizedProposal = pendingProposal.copy(
                firstNames = pendingProposal.firstNames.trim(),
                lastNames = pendingProposal.lastNames.trim(),
                legacyCombinedFullName = pendingProposal.legacyCombinedFullName.trim(),
                fechaNacimiento = normalizedBirth
            )

            if (!proposalDiffersFromMaster(normalizedProposal, activeMaster)) {
                _uiState.update { state ->
                    state.copy(
                        patientMasterSaveIndicatorState = AutosaveUiIndicatorState.SAVED,
                        patientMasterSaveStatusMessage = "Guardado",
                        pendingPatientMasterProposal = null,
                        sharedPatientLastErrorOrConflictMessage = null
                    )
                }
                return@withLock SharedPatientUiOperationResult.Success(
                    patient = activeMaster,
                    message = "Guardado"
                )
            }

            val baseline = buildBaselineStateFromMaster(currentState, activeMaster)
            val impact = SharedPatientMasterOrchestrator.assessDemographicChangeImpact(
                currentState = baseline,
                proposal = normalizedProposal
            )
            if (impact.requiresExplicitConfirmation) {
                interceptSharedDemographicChangeIfImpactsClinicalData(
                    currentState = currentState,
                    activeMaster = activeMaster,
                    proposal = normalizedProposal,
                    sourceOrigin = "FLUSH_BEFORE_CLOSE"
                )
                val pending = _uiState.value.pendingSharedDemographicChangeConfirmation
                if (pending != null) {
                    return@withLock SharedPatientUiOperationResult.RequiresDemographicConfirmation(
                        confirmation = pending,
                        message = pending.confirmationMessage
                    )
                }
            }

            _uiState.update { state ->
                state.copy(
                    patientMasterSaveIndicatorState = AutosaveUiIndicatorState.SAVING,
                    patientMasterSaveStatusMessage = "Guardando…",
                    pendingPatientMasterProposal = normalizedProposal
                )
            }

            val rev = patientMasterMutationCounter.incrementAndGet()
            applyPersistedDemographicProposalLockedInternal(
                repo = repo,
                activeMaster = activeMaster,
                proposal = normalizedProposal,
                impact = impact,
                isConfirmedAfterClinicalWarning = false,
                expectedMutationRev = rev
            )
        }
    }

    /**
     * Reintenta explícitamente el guardado pendiente de la ficha maestra tras un error de validación o SQLite.
     */
    suspend fun retryPendingPatientMasterSaveSuspend(): SharedPatientUiOperationResult {
        val repo = persistenceRepository
        val currentMaster = _uiState.value.activePatientMaster
        if (repo != null && repo.hasPatientMasterSupport && currentMaster != null) {
            val reloaded = withContext(ioDispatcher) {
                repo.getPatientMasterBySubjectUuid(currentMaster.patientSubjectUuid)
            }
            if (reloaded is PatientMasterLoadResult.Found) {
                _uiState.update { state ->
                    if (state.activePatientMaster?.patientSubjectUuid == reloaded.patient.patientSubjectUuid) {
                        state.copy(activePatientMaster = reloaded.patient)
                    } else {
                        state
                    }
                }
            }
        }
        return flushAndAwaitPendingPatientMasterSaveSuspend()
    }

    fun retryPendingPatientMasterSave(): SharedPatientUiOperationResult {
        return runBlocking(ioDispatcher) {
            retryPendingPatientMasterSaveSuspend()
        }
    }

    /**
     * Descarta explícitamente los cambios ordinarios pendientes de la ficha maestra y restaura
     * en memoria los valores confirmados en SQLite del paciente activo.
     */
    fun discardPendingPatientMasterProposal() {
        patientMasterAutosaveJob?.cancel()
        patientMasterMutationCounter.incrementAndGet()
        _uiState.update { state ->
            val master = state.activePatientMaster ?: return@update state.copy(
                patientMasterSaveIndicatorState = AutosaveUiIndicatorState.IDLE,
                patientMasterSaveStatusMessage = null,
                pendingPatientMasterProposal = null,
                sharedPatientLastErrorOrConflictMessage = null
            )
            val effectiveEgWeeks = (master.egSemanas ?: 32).coerceIn(20, 44)
            val effectiveEgDays = master.egDias.coerceIn(0, 6)
            val reverted = state.copy(
                patientIdentification = master.toPatientIdentificationData(
                    generalClinicalNote = state.patientIdentification.generalClinicalNote
                ),
                sexo = master.sexo ?: state.sexo,
                fechaNacimiento = master.fechaNacimiento,
                esPrematuro = master.esPrematuro,
                egSemanas = effectiveEgWeeks,
                egDias = effectiveEgDays,
                ediEgRegistrada = master.ediEgRegistrada,
                ediBirthMaturityCondition = master.ediBirthMaturityCondition,
                ediEgSemanasInput = effectiveEgWeeks.toString(),
                frbItems = SharedPatientMasterOrchestrator.buildFrbItemsForMaster(
                    currentFrb = state.frbItems,
                    esPrematuro = master.esPrematuro,
                    egSemanas = effectiveEgWeeks,
                    ediEgRegistrada = master.ediEgRegistrada
                ),
                patientMasterSaveIndicatorState = AutosaveUiIndicatorState.IDLE,
                patientMasterSaveStatusMessage = null,
                pendingPatientMasterProposal = null,
                sharedPatientLastErrorOrConflictMessage = null
            )
            syncEdiTemplateQuestions(reverted)
        }
    }

    /**
     * Detecta trabajo clínico abierto o pendiente de persistencia (EDI, Huanca Test o Antropometría)
     * perteneciente al paciente activo actual.
     */
    fun detectCurrentPatientUnsavedClinicalWork(): PatientSwitchUnsavedWorkSummary =
        SharedPatientMasterOrchestrator.detectUnsavedClinicalWork(
            state = _uiState.value,
            clinicalMutationRevision = clinicalMutationCounter.get(),
            huancaMutationRevision = huancaMutationCounter.get()
        )

    /**
     * Registra un nuevo paciente maestro cifrado en Room v4 reutilizando el repositorio transaccional
     * del Lote 2. Actualiza `_uiState` únicamente tras la confirmación atómica del repositorio.
     */
    suspend fun registerNewSharedPatientMasterSuspend(
        request: CreatePatientMasterRequest,
        validationContext: SharedPatientValidationContext = SharedPatientValidationContext.GENERAL_SHARED_IDENTIFICATION
    ): SharedPatientUiOperationResult {
        val repo = requireConfiguredPatientMasterRepository()
            ?: return SharedPatientUiOperationResult.RepositoryNotConfigured(
                "El repositorio Room v4 de pacientes maestros no está configurado."
            )

        val validationError = SharedPatientMasterOrchestrator.validateCreatePatientRequest(
            request = request,
            context = validationContext,
            referenceEvaluationDate = _uiState.value.fechaEvaluacion
        )
        if (validationError != null) {
            val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(validationError, request.dni)
            _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = sanitized) }
            return SharedPatientUiOperationResult.ValidationError(sanitized)
        }

        val normalizedBirth = SharedPatientMasterOrchestrator.normalizeStrictCalendarDate(request.fechaNacimiento)
            .orEmpty()
        val sanitizedRequest = request.copy(
            dni = request.dni.trim(),
            fechaNacimiento = normalizedBirth
        )

        return patientSwitchMutex.withLock {
            if (sanitizedRequest.activateImmediately) {
                autosaveDebounceJob?.cancel()
                huancaAutosaveDebounceJob?.cancel()
                patientMasterAutosaveJob?.cancel()
            }

            val opResult = withContext(ioDispatcher) {
                repo.createPatientMaster(sanitizedRequest)
            }

            when (opResult) {
                is PatientMasterOperationResult.Success -> {
                    val master = opResult.patient
                    val registeredMasters = withContext(ioDispatcher) {
                        repo.listRegisteredPatientMasters()
                    }
                    if (sanitizedRequest.activateImmediately) {
                        activeSessionGeneration.incrementAndGet()
                        patientMasterMutationCounter.incrementAndGet()
                        saveExecutionMutex.withLock { /* drena cualquier escritura previa antes de cambiar estado */ }
                        huancaSaveExecutionMutex.withLock { /* drena cualquier escritura Huanca previa */ }
                        patientMasterSaveMutex.withLock { /* drena cualquier escritura de ficha maestra previa */ }
                        val filteredEdi = withContext(ioDispatcher) {
                            repo.listFilteredEdiHistoryForPatient(master.patientSubjectUuid)
                        }
                        val filteredHuanca = if (repo.hasHuancaPersistenceSupport) {
                            withContext(ioDispatcher) {
                                repo.listSavedHuancaSummariesForPatientMaster(master.patientSubjectUuid)
                            }
                        } else {
                            emptyList()
                        }
                        clinicalMutationCounter.set(0L)
                        huancaMutationCounter.set(0L)
                        val cleanWorkspace = syncEdiTemplateQuestions(
                            SharedPatientMasterOrchestrator.buildCleanWorkspaceForMaster(
                                previousState = _uiState.value,
                                master = master,
                                freshEvaluationUuid = repo.generateNewEvaluationUuid(),
                                freshHuancaUuid = repo.generateNewHuancaEvaluationUuid(),
                                filteredEdiHistory = filteredEdi.patientEvaluations,
                                unlinkedLegacyCount = filteredEdi.unlinkedLegacyEvaluationsCount,
                                filteredHuancaHistory = filteredHuanca,
                                registeredMasters = registeredMasters,
                                hasHuancaPersistence = repo.hasHuancaPersistenceSupport
                            )
                        )
                        _uiState.value = cleanWorkspace
                    } else {
                        _uiState.update { state ->
                            state.copy(
                                registeredPatientMasters = registeredMasters,
                                sharedPatientLastErrorOrConflictMessage = null
                            )
                        }
                    }
                    SharedPatientUiOperationResult.Success(
                        patient = master,
                        message = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.message, sanitizedRequest.dni)
                    )
                }

                is PatientMasterOperationResult.ConflictDniAssignedToAnotherPatient -> {
                    val sanitizedMsg = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.message, sanitizedRequest.dni)
                    _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = sanitizedMsg) }
                    SharedPatientUiOperationResult.ConflictDniAssignedToAnotherPatient(
                        conflictingOwnerSubjectUuid = opResult.conflictingOwnerSubjectUuid,
                        maskedDni = opResult.maskedDni,
                        message = sanitizedMsg
                    )
                }

                is PatientMasterOperationResult.ValidationError -> {
                    val sanitizedMsg = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.reason, sanitizedRequest.dni)
                    _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = sanitizedMsg) }
                    SharedPatientUiOperationResult.ValidationError(sanitizedMsg)
                }

                is PatientMasterOperationResult.NotFound -> {
                    val sanitizedMsg = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.reason, sanitizedRequest.dni)
                    _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = sanitizedMsg) }
                    SharedPatientUiOperationResult.Failure(sanitizedMsg)
                }

                is PatientMasterOperationResult.Failure -> {
                    val sanitizedMsg = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.reason, sanitizedRequest.dni)
                    _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = sanitizedMsg) }
                    SharedPatientUiOperationResult.Failure(sanitizedMsg, opResult.cause)
                }
            }
        }
    }

    suspend fun getSharedPatientMasterByUuidSuspend(
        patientSubjectUuid: String
    ): PatientMasterLoadResult {
        val repo = requireConfiguredPatientMasterRepository()
            ?: return PatientMasterLoadResult.CorruptedOrUnreadable(
                patientSubjectUuid = patientSubjectUuid,
                reason = "El repositorio Room v4 de pacientes maestros no está configurado."
            )
        return withContext(ioDispatcher) {
            repo.getPatientMasterBySubjectUuid(patientSubjectUuid)
        }
    }

    suspend fun findSharedPatientByExactDniSuspend(
        dniRaw: String
    ): PatientDniMatchResult {
        val repo = requireConfiguredPatientMasterRepository()
            ?: return PatientDniMatchResult.ValidationError(
                "El repositorio Room v4 de pacientes maestros no está configurado."
            )
        val cleanDni = dniRaw.trim()
        if (!SharedPatientMasterOrchestrator.isValidPeruvianDni(cleanDni)) {
            return PatientDniMatchResult.ValidationError(
                "El DNI debe tener exactamente 8 dígitos numéricos (conservando ceros a la izquierda)."
            )
        }
        return withContext(ioDispatcher) {
            repo.findPatientMasterByExactDni(cleanDni)
        }
    }

    /**
     * Edita datos generales (nombres, apellidos, fecha de nacimiento, sexo, prematurez, edad gestacional)
     * del paciente maestro activo pasando siempre por la compuerta centralizada de impacto demográfico.
     * Si existen respuestas clínicas y cambia grupo EDI, pauta Huanca o interpretación OMS,
     * retiene la propuesta en `pendingSharedDemographicChangeConfirmation` y NUNCA aplica silenciosamente.
     */
    suspend fun updateSharedPatientGeneralDataSuspend(
        proposal: DemographicChangeProposal,
        sourceOrigin: String = "SHARED_FORM"
    ): SharedPatientUiOperationResult {
        val repo = requireConfiguredPatientMasterRepository()
            ?: return SharedPatientUiOperationResult.RepositoryNotConfigured(
                "El repositorio Room v4 de pacientes maestros no está configurado."
            )
        patientMasterAutosaveJob?.cancel()

        return patientMasterSaveMutex.withLock {
            val currentState = _uiState.value
            val activeMaster = currentState.activePatientMaster
                ?: return@withLock SharedPatientUiOperationResult.ValidationError(
                    "No existe un paciente maestro activo para editar."
                )

            val validationError = SharedPatientMasterOrchestrator.validateDemographicProposal(
                proposal = proposal,
                referenceEvaluationDate = currentState.fechaEvaluacion
            )
            if (validationError != null) {
                val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(validationError)
                _uiState.update { state ->
                    state.copy(
                        sharedPatientLastErrorOrConflictMessage = sanitized,
                        patientMasterSaveIndicatorState = AutosaveUiIndicatorState.ERROR,
                        patientMasterSaveStatusMessage = sanitized,
                        pendingPatientMasterProposal = proposal
                    )
                }
                return@withLock SharedPatientUiOperationResult.ValidationError(sanitized)
            }

            val normalizedBirth = SharedPatientMasterOrchestrator.normalizeStrictCalendarDate(proposal.fechaNacimiento)
                .orEmpty()
            val normalizedProposal = proposal.copy(
                firstNames = proposal.firstNames.trim(),
                lastNames = proposal.lastNames.trim(),
                legacyCombinedFullName = proposal.legacyCombinedFullName.trim(),
                fechaNacimiento = normalizedBirth
            )

            if (!proposalDiffersFromMaster(normalizedProposal, activeMaster)) {
                _uiState.update { state ->
                    state.copy(
                        patientMasterSaveIndicatorState = AutosaveUiIndicatorState.SAVED,
                        patientMasterSaveStatusMessage = "Guardado",
                        pendingPatientMasterProposal = null,
                        sharedPatientLastErrorOrConflictMessage = null
                    )
                }
                return@withLock SharedPatientUiOperationResult.Success(
                    patient = activeMaster,
                    message = "Guardado"
                )
            }

            val baselineState = buildBaselineStateFromMaster(currentState, activeMaster)
            val impact = SharedPatientMasterOrchestrator.assessDemographicChangeImpact(
                currentState = baselineState,
                proposal = normalizedProposal
            )

            if (impact.requiresExplicitConfirmation) {
                val msg = buildString {
                    append("Se requiere confirmación explícita antes de aplicar cambios demográficos que alteran la interpretación clínica.")
                    if (impact.impactLines.isNotEmpty()) {
                        append(" ")
                        append(impact.impactLines.joinToString(" | "))
                    }
                }
                val pending = PendingSharedDemographicChangeConfirmation(
                    patientSubjectUuid = activeMaster.patientSubjectUuid,
                    proposal = normalizedProposal,
                    impact = impact,
                    sourceOrigin = sourceOrigin,
                    confirmationMessage = msg
                )
                val effectiveEgWeeks = (activeMaster.egSemanas ?: 32).coerceIn(20, 44)
                val effectiveEgDays = activeMaster.egDias.coerceIn(0, 6)
                _uiState.update { state ->
                    val reverted = state.copy(
                        sexo = activeMaster.sexo ?: state.sexo,
                        fechaNacimiento = activeMaster.fechaNacimiento,
                        esPrematuro = activeMaster.esPrematuro,
                        egSemanas = effectiveEgWeeks,
                        egDias = effectiveEgDays,
                        ediEgRegistrada = activeMaster.ediEgRegistrada,
                        ediBirthMaturityCondition = activeMaster.ediBirthMaturityCondition,
                        ediEgSemanasInput = effectiveEgWeeks.toString(),
                        frbItems = SharedPatientMasterOrchestrator.buildFrbItemsForMaster(
                            currentFrb = state.frbItems,
                            esPrematuro = activeMaster.esPrematuro,
                            egSemanas = effectiveEgWeeks,
                            ediEgRegistrada = activeMaster.ediEgRegistrada
                        ),
                        pendingSharedDemographicChangeConfirmation = pending,
                        sharedPatientLastErrorOrConflictMessage = msg,
                        patientMasterSaveIndicatorState = AutosaveUiIndicatorState.IDLE,
                        patientMasterSaveStatusMessage = null,
                        pendingPatientMasterProposal = null
                    )
                    syncEdiTemplateQuestions(reverted)
                }
                return@withLock SharedPatientUiOperationResult.RequiresDemographicConfirmation(
                    confirmation = pending,
                    message = msg
                )
            }

            _uiState.update { state ->
                state.copy(
                    patientMasterSaveIndicatorState = AutosaveUiIndicatorState.SAVING,
                    patientMasterSaveStatusMessage = "Guardando…",
                    pendingPatientMasterProposal = normalizedProposal,
                    sharedPatientLastErrorOrConflictMessage = null
                )
            }

            val rev = patientMasterMutationCounter.incrementAndGet()
            applyPersistedDemographicProposalLockedInternal(
                repo = repo,
                activeMaster = activeMaster,
                proposal = normalizedProposal,
                impact = impact,
                isConfirmedAfterClinicalWarning = false,
                expectedMutationRev = rev
            )
        }
    }

    /**
     * Resuelve explícitamente una propuesta de cambio demográfico retenida por impacto clínico.
     * - `CANCEL`: descarta la propuesta y conserva íntegro el paciente activo y sus respuestas.
     * - `CONFIRM_APPLY_CHANGE`: actualiza la ficha maestra en Room v4 de forma atómica, nunca modifica
     *   evaluaciones finalizadas históricas y no traslada silenciosamente respuestas incompatibles.
     */
    suspend fun confirmPendingDemographicChangeSuspend(
        decision: DemographicChangeConfirmationDecision
    ): SharedPatientUiOperationResult {
        val repo = requireConfiguredPatientMasterRepository()
            ?: return SharedPatientUiOperationResult.RepositoryNotConfigured(
                "El repositorio Room v4 de pacientes maestros no está configurado."
            )
        patientMasterAutosaveJob?.cancel()

        return patientMasterSaveMutex.withLock {
            val currentState = _uiState.value
            val activeMaster = currentState.activePatientMaster
                ?: return@withLock SharedPatientUiOperationResult.ValidationError(
                    "No existe un paciente maestro activo."
                )
            val pending = currentState.pendingSharedDemographicChangeConfirmation
                ?: return@withLock SharedPatientUiOperationResult.ValidationError(
                    "No existe ningún cambio demográfico pendiente de confirmación."
                )
            if (pending.patientSubjectUuid != activeMaster.patientSubjectUuid) {
                _uiState.update { it.copy(pendingSharedDemographicChangeConfirmation = null) }
                return@withLock SharedPatientUiOperationResult.ValidationError(
                    "El cambio demográfico pendiente ya no corresponde al paciente activo actual."
                )
            }

            if (decision == DemographicChangeConfirmationDecision.CANCEL) {
                val effectiveEgWeeks = (activeMaster.egSemanas ?: 32).coerceIn(20, 44)
                val effectiveEgDays = activeMaster.egDias.coerceIn(0, 6)
                _uiState.update { state ->
                    val reverted = state.copy(
                        sexo = activeMaster.sexo ?: state.sexo,
                        fechaNacimiento = activeMaster.fechaNacimiento,
                        esPrematuro = activeMaster.esPrematuro,
                        egSemanas = effectiveEgWeeks,
                        egDias = effectiveEgDays,
                        ediEgRegistrada = activeMaster.ediEgRegistrada,
                        ediBirthMaturityCondition = activeMaster.ediBirthMaturityCondition,
                        ediEgSemanasInput = effectiveEgWeeks.toString(),
                        frbItems = SharedPatientMasterOrchestrator.buildFrbItemsForMaster(
                            currentFrb = state.frbItems,
                            esPrematuro = activeMaster.esPrematuro,
                            egSemanas = effectiveEgWeeks,
                            ediEgRegistrada = activeMaster.ediEgRegistrada
                        ),
                        pendingSharedDemographicChangeConfirmation = null,
                        sharedPatientLastErrorOrConflictMessage = null,
                        patientMasterSaveIndicatorState = AutosaveUiIndicatorState.IDLE,
                        patientMasterSaveStatusMessage = null,
                        pendingPatientMasterProposal = null
                    )
                    syncEdiTemplateQuestions(reverted)
                }
                return@withLock SharedPatientUiOperationResult.Success(
                    patient = activeMaster,
                    message = "Cambio demográfico cancelado; los datos clínicos y la ficha maestra permanecen sin cambios."
                )
            }

            _uiState.update { state ->
                state.copy(
                    patientMasterSaveIndicatorState = AutosaveUiIndicatorState.SAVING,
                    patientMasterSaveStatusMessage = "Guardando…",
                    pendingPatientMasterProposal = pending.proposal
                )
            }

            val rev = patientMasterMutationCounter.incrementAndGet()
            applyPersistedDemographicProposalLockedInternal(
                repo = repo,
                activeMaster = activeMaster,
                proposal = pending.proposal,
                impact = pending.impact,
                isConfirmedAfterClinicalWarning = true,
                expectedMutationRev = rev
            )
        }
    }

    private suspend fun applyPersistedDemographicProposalLockedInternal(
        repo: CredEdiPersistenceRepository,
        activeMaster: PatientMasterRecord,
        proposal: DemographicChangeProposal,
        impact: DemographicChangeImpactReport,
        isConfirmedAfterClinicalWarning: Boolean,
        expectedMutationRev: Long
    ): SharedPatientUiOperationResult = withContext(ioDispatcher + NonCancellable) {
        val updateReq = UpdatePatientGeneralDataRequest(
            patientSubjectUuid = activeMaster.patientSubjectUuid,
            firstNames = proposal.firstNames,
            lastNames = proposal.lastNames,
            nameStructureMode = proposal.nameStructureMode,
            legacyCombinedFullName = proposal.legacyCombinedFullName,
            fechaNacimiento = proposal.fechaNacimiento,
            sexo = proposal.sexo,
            esPrematuro = proposal.esPrematuro,
            egSemanas = if (proposal.ediEgRegistrada) proposal.egSemanas else null,
            egDias = if (proposal.ediEgRegistrada) proposal.egDias else 0,
            ediBirthMaturityCondition = proposal.ediBirthMaturityCondition,
            ediEgRegistrada = proposal.ediEgRegistrada,
            expectedRevision = activeMaster.monotonicRevision
        )

        val opResult = repo.updatePatientMasterGeneralData(updateReq)

        when (opResult) {
            is PatientMasterOperationResult.Success -> {
                val updatedMaster = opResult.patient
                val registeredMasters = repo.listRegisteredPatientMasters()
                val sexChanged = com.example.model.DemographicChangeField.SEXO_BIOLOGICO in impact.changedFields
                val resetEdiWorkingSession = isConfirmedAfterClinicalWarning &&
                    impact.hasActiveEdiClinicalResponses &&
                    (impact.ediGroupChanged || sexChanged)
                val resetHuancaWorkingSession = isConfirmedAfterClinicalWarning &&
                    impact.hasActiveHuancaClinicalResponses &&
                    (impact.huancaPautaChanged || sexChanged)

                if (resetEdiWorkingSession) {
                    autosaveDebounceJob?.cancel()
                    clinicalMutationCounter.set(0L)
                }
                if (resetHuancaWorkingSession) {
                    huancaAutosaveDebounceJob?.cancel()
                    huancaMutationCounter.set(0L)
                }

                val isStillLatestMutation = patientMasterMutationCounter.get() == expectedMutationRev

                _uiState.update { state ->
                    if (state.activePatientMaster?.patientSubjectUuid != updatedMaster.patientSubjectUuid) {
                        return@update state
                    }
                    val effectiveEgWeeks = (updatedMaster.egSemanas ?: 32).coerceIn(20, 44)
                    val effectiveEgDays = updatedMaster.egDias.coerceIn(0, 6)
                    val nextEvalUuid = if (resetEdiWorkingSession) {
                        repo.generateNewEvaluationUuid()
                    } else {
                        state.evaluationUuid
                    }
                    val nextEdiEngine = if (resetEdiWorkingSession) {
                        EdiPhase1SessionManager.createInitialState(1)
                    } else {
                        state.ediEngineState
                    }
                    val nextHuancaSession = if (resetHuancaWorkingSession) {
                        HuancaEvaluationSessionState.createNewSession(
                            excludedUuids = setOf(state.huancaSessionState.huancaEvaluationUuid),
                            isRoomPersistenceEnabled = repo.hasHuancaPersistenceSupport
                        ).copy(
                            savedPatientHuancaHistory = state.huancaSessionState.savedPatientHuancaHistory
                        )
                    } else {
                        state.huancaSessionState
                    }
                    val updatedState = state.copy(
                        evaluationUuid = nextEvalUuid,
                        patientIdentification = updatedMaster.toPatientIdentificationData(
                            generalClinicalNote = state.patientIdentification.generalClinicalNote
                        ),
                        sexo = if (isStillLatestMutation) (updatedMaster.sexo ?: state.sexo) else state.sexo,
                        fechaNacimiento = if (isStillLatestMutation) updatedMaster.fechaNacimiento else state.fechaNacimiento,
                        esPrematuro = if (isStillLatestMutation) updatedMaster.esPrematuro else state.esPrematuro,
                        egSemanas = if (isStillLatestMutation) effectiveEgWeeks else state.egSemanas,
                        egDias = if (isStillLatestMutation) effectiveEgDays else state.egDias,
                        ediEgRegistrada = if (isStillLatestMutation) updatedMaster.ediEgRegistrada else state.ediEgRegistrada,
                        ediBirthMaturityCondition = if (isStillLatestMutation) updatedMaster.ediBirthMaturityCondition else state.ediBirthMaturityCondition,
                        ediEgSemanasInput = if (isStillLatestMutation) effectiveEgWeeks.toString() else state.ediEgSemanasInput,
                        ediManualGroupOverride = false,
                        ediEngineState = nextEdiEngine,
                        lastSavedAtEpochMillis = if (resetEdiWorkingSession) null else state.lastSavedAtEpochMillis,
                        lastPersistedRevision = if (resetEdiWorkingSession) 0L else state.lastPersistedRevision,
                        persistenceIndicatorState = if (resetEdiWorkingSession) AutosaveUiIndicatorState.IDLE else state.persistenceIndicatorState,
                        frbItems = if (isStillLatestMutation) {
                            SharedPatientMasterOrchestrator.buildFrbItemsForMaster(
                                currentFrb = state.frbItems,
                                esPrematuro = updatedMaster.esPrematuro,
                                egSemanas = effectiveEgWeeks,
                                ediEgRegistrada = updatedMaster.ediEgRegistrada
                            )
                        } else {
                            state.frbItems
                        },
                        huancaSessionState = nextHuancaSession,
                        activePatientMaster = updatedMaster,
                        registeredPatientMasters = registeredMasters,
                        pendingSharedDemographicChangeConfirmation = null,
                        sharedPatientLastErrorOrConflictMessage = null,
                        patientMasterSaveIndicatorState = if (isStillLatestMutation) {
                            AutosaveUiIndicatorState.SAVED
                        } else {
                            state.patientMasterSaveIndicatorState
                        },
                        patientMasterSaveStatusMessage = if (isStillLatestMutation) {
                            "Guardado"
                        } else {
                            state.patientMasterSaveStatusMessage
                        },
                        pendingPatientMasterProposal = if (isStillLatestMutation) {
                            null
                        } else {
                            state.pendingPatientMasterProposal
                        },
                        lastPatientMasterSavedAtEpochMillis = updatedMaster.updatedAtEpochMillis
                    )
                    syncCurvaIndicadorForAgeTransition(
                        previous = state,
                        next = syncEdiTemplateQuestions(updatedState)
                    )
                }

                SharedPatientUiOperationResult.Success(
                    patient = updatedMaster,
                    message = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.message)
                )
            }

            is PatientMasterOperationResult.ConflictDniAssignedToAnotherPatient -> {
                val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.message)
                _uiState.update { state ->
                    state.copy(
                        sharedPatientLastErrorOrConflictMessage = sanitized,
                        patientMasterSaveIndicatorState = AutosaveUiIndicatorState.ERROR,
                        patientMasterSaveStatusMessage = sanitized,
                        pendingPatientMasterProposal = proposal
                    )
                }
                SharedPatientUiOperationResult.ConflictDniAssignedToAnotherPatient(
                    conflictingOwnerSubjectUuid = opResult.conflictingOwnerSubjectUuid,
                    maskedDni = opResult.maskedDni,
                    message = sanitized
                )
            }

            is PatientMasterOperationResult.ValidationError -> {
                val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.reason)
                _uiState.update { state ->
                    state.copy(
                        sharedPatientLastErrorOrConflictMessage = sanitized,
                        patientMasterSaveIndicatorState = AutosaveUiIndicatorState.ERROR,
                        patientMasterSaveStatusMessage = sanitized,
                        pendingPatientMasterProposal = proposal
                    )
                }
                SharedPatientUiOperationResult.ValidationError(sanitized)
            }

            is PatientMasterOperationResult.NotFound -> {
                val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.reason)
                _uiState.update { state ->
                    state.copy(
                        sharedPatientLastErrorOrConflictMessage = sanitized,
                        patientMasterSaveIndicatorState = AutosaveUiIndicatorState.ERROR,
                        patientMasterSaveStatusMessage = sanitized,
                        pendingPatientMasterProposal = proposal
                    )
                }
                SharedPatientUiOperationResult.Failure(sanitized)
            }

            is PatientMasterOperationResult.Failure -> {
                val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.reason)
                _uiState.update { state ->
                    state.copy(
                        sharedPatientLastErrorOrConflictMessage = sanitized,
                        patientMasterSaveIndicatorState = AutosaveUiIndicatorState.ERROR,
                        patientMasterSaveStatusMessage = sanitized,
                        pendingPatientMasterProposal = proposal
                    )
                }
                SharedPatientUiOperationResult.Failure(sanitized, opResult.cause)
            }
        }
    }

    /**
     * Registra por primera vez el DNI (exactamente 8 dígitos, conservando ceros a la izquierda)
     * en el paciente maestro activo que se creó sin documento, conservando intacto su `patientSubjectUuid`.
     */
    suspend fun registerPosteriorDniForActivePatientSuspend(
        newDniRaw: String,
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE,
        confirmationDescription: String = "Registro posterior confirmado de DNI en ficha maestra compartida"
    ): SharedPatientUiOperationResult {
        val repo = requireConfiguredPatientMasterRepository()
            ?: return SharedPatientUiOperationResult.RepositoryNotConfigured(
                "El repositorio Room v4 de pacientes maestros no está configurado."
            )
        val activeMaster = _uiState.value.activePatientMaster
            ?: return SharedPatientUiOperationResult.ValidationError(
                "No existe un paciente maestro activo para registrar DNI posterior."
            )
        val cleanDni = newDniRaw.trim()
        if (!SharedPatientMasterOrchestrator.isValidPeruvianDni(cleanDni)) {
            val msg = "El DNI debe contener exactamente 8 dígitos numéricos (conservando ceros a la izquierda)."
            _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = msg) }
            return SharedPatientUiOperationResult.ValidationError(msg)
        }

        val opResult = withContext(ioDispatcher) {
            repo.registerPosteriorDniOnPatientMaster(
                patientSubjectUuid = activeMaster.patientSubjectUuid,
                newDniTrimmed = cleanDni,
                professionalIdentifierOrRole = professionalIdentifierOrRole,
                confirmationDescription = confirmationDescription
            )
        }
        return handleDniMasterOperationResultInternal(repo, opResult, cleanDni)
    }

    /**
     * Corrige atómicamente el DNI del paciente maestro activo (error tipográfico confirmado),
     * revocando el vínculo anterior para auditoría y conservando intacto el `patientSubjectUuid`.
     */
    suspend fun correctDniForActivePatientSuspend(
        correctedDniRaw: String,
        correctionNote: String,
        professionalIdentifierOrRole: String = PatientIdentityLinkAuditPayload.DEFAULT_LOCAL_PROFESSIONAL_ROLE
    ): SharedPatientUiOperationResult {
        val repo = requireConfiguredPatientMasterRepository()
            ?: return SharedPatientUiOperationResult.RepositoryNotConfigured(
                "El repositorio Room v4 de pacientes maestros no está configurado."
            )
        val activeMaster = _uiState.value.activePatientMaster
            ?: return SharedPatientUiOperationResult.ValidationError(
                "No existe un paciente maestro activo para corregir DNI."
            )
        val cleanDni = correctedDniRaw.trim()
        if (!SharedPatientMasterOrchestrator.isValidPeruvianDni(cleanDni)) {
            val msg = "El DNI corregido debe contener exactamente 8 dígitos numéricos (conservando ceros a la izquierda)."
            _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = msg) }
            return SharedPatientUiOperationResult.ValidationError(msg)
        }
        val cleanNote = correctionNote.trim()
        if (cleanNote.isEmpty()) {
            val msg = "Toda corrección confirmada de DNI requiere una nota de auditoría."
            _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = msg) }
            return SharedPatientUiOperationResult.ValidationError(msg)
        }

        val opResult = withContext(ioDispatcher) {
            repo.replaceDniOnPatientMasterAtomically(
                patientSubjectUuid = activeMaster.patientSubjectUuid,
                correctedDniTrimmed = cleanDni,
                correctionNote = cleanNote,
                professionalIdentifierOrRole = professionalIdentifierOrRole
            )
        }
        return handleDniMasterOperationResultInternal(repo, opResult, cleanDni)
    }

    private suspend fun handleDniMasterOperationResultInternal(
        repo: CredEdiPersistenceRepository,
        opResult: PatientMasterOperationResult,
        sensitiveDni: String
    ): SharedPatientUiOperationResult = when (opResult) {
        is PatientMasterOperationResult.Success -> {
            val updatedMaster = opResult.patient
            val registeredMasters = withContext(ioDispatcher) {
                repo.listRegisteredPatientMasters()
            }
            val filteredEdi = withContext(ioDispatcher) {
                repo.listFilteredEdiHistoryForPatient(updatedMaster.patientSubjectUuid)
            }
            val filteredHuanca = if (repo.hasHuancaPersistenceSupport) {
                withContext(ioDispatcher) {
                    repo.listSavedHuancaSummariesForPatientMaster(updatedMaster.patientSubjectUuid)
                }
            } else {
                emptyList()
            }
            _uiState.update { state ->
                state.copy(
                    patientIdentification = updatedMaster.toPatientIdentificationData(
                        generalClinicalNote = state.patientIdentification.generalClinicalNote
                    ),
                    activePatientMaster = updatedMaster,
                    registeredPatientMasters = registeredMasters,
                    savedEvaluationHistory = filteredEdi.patientEvaluations,
                    filteredPatientEdiHistory = filteredEdi.patientEvaluations,
                    unlinkedLegacyEdiEvaluationsCount = filteredEdi.unlinkedLegacyEvaluationsCount,
                    huancaSessionState = state.huancaSessionState.copy(
                        savedPatientHuancaHistory = filteredHuanca
                    ),
                    pendingDniChangePrompt = null,
                    sharedPatientLastErrorOrConflictMessage = null,
                    identityOperationStatusMessage = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(
                        opResult.message,
                        sensitiveDni
                    )
                )
            }
            SharedPatientUiOperationResult.Success(
                patient = updatedMaster,
                message = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.message, sensitiveDni)
            )
        }

        is PatientMasterOperationResult.ConflictDniAssignedToAnotherPatient -> {
            val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.message, sensitiveDni)
            _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = sanitized) }
            SharedPatientUiOperationResult.ConflictDniAssignedToAnotherPatient(
                conflictingOwnerSubjectUuid = opResult.conflictingOwnerSubjectUuid,
                maskedDni = opResult.maskedDni,
                message = sanitized
            )
        }

        is PatientMasterOperationResult.ValidationError -> {
            val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.reason, sensitiveDni)
            _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = sanitized) }
            SharedPatientUiOperationResult.ValidationError(sanitized)
        }

        is PatientMasterOperationResult.NotFound -> {
            val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.reason, sensitiveDni)
            _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = sanitized) }
            SharedPatientUiOperationResult.Failure(sanitized)
        }

        is PatientMasterOperationResult.Failure -> {
            val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(opResult.reason, sensitiveDni)
            _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = sanitized) }
            SharedPatientUiOperationResult.Failure(sanitized, opResult.cause)
        }
    }

    /**
     * Solicita cambiar el paciente activo de A -> B.
     * - Si el paciente A tiene un autoguardado ordinario pendiente de la ficha maestra, lo drena primero;
     *   si falla, aborta el cambio para nunca perder ni mezclar datos entre pacientes.
     * - Si el paciente A tiene EDI abierto/pendiente, Huanca en borrador/pendiente o antropometría sin guardar,
     *   prepara `pendingPatientSwitchConfirmation` y retorna `RequiresSwitchConfirmation` sin activar a B.
     * - Si no hay trabajo pendiente en A, ejecuta inmediatamente el cambio seguro y atómico hacia B.
     */
    suspend fun requestSwitchActivePatientSuspend(
        targetSubjectUuid: String
    ): SharedPatientUiOperationResult {
        val repo = requireConfiguredPatientMasterRepository()
            ?: return SharedPatientUiOperationResult.RepositoryNotConfigured(
                "El repositorio Room v4 de pacientes maestros no está configurado."
            )
        val cleanTarget = targetSubjectUuid.trim()
        if (!PatientSubjectIdGenerator.isValidPatientSubjectUuid(cleanTarget)) {
            val msg = "Identificador estable patientSubjectUuid de destino inválido."
            _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = msg) }
            return SharedPatientUiOperationResult.ValidationError(msg)
        }

        if (_uiState.value.pendingPatientMasterProposal != null) {
            val flushRes = flushAndAwaitPendingPatientMasterSaveSuspend()
            if (flushRes !is SharedPatientUiOperationResult.Success) {
                return flushRes
            }
        }

        return patientSwitchMutex.withLock {
            val targetLoad = withContext(ioDispatcher) {
                repo.getPatientMasterBySubjectUuid(cleanTarget)
            }
            val targetMaster = when (targetLoad) {
                is PatientMasterLoadResult.Found -> targetLoad.patient
                is PatientMasterLoadResult.NotFound -> {
                    val msg = "No existe la ficha maestra del paciente seleccionado."
                    _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = msg) }
                    return@withLock SharedPatientUiOperationResult.ValidationError(msg)
                }
                is PatientMasterLoadResult.CorruptedOrUnreadable -> {
                    val msg = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(targetLoad.reason)
                    _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = msg) }
                    return@withLock SharedPatientUiOperationResult.Failure(msg, targetLoad.cause)
                }
            }

            val currentState = _uiState.value
            val currentMaster = currentState.activePatientMaster
            if (currentMaster != null && currentMaster.patientSubjectUuid == cleanTarget) {
                refreshActivePatientFilteredHistoriesInternal(repo, currentMaster)
                return@withLock SharedPatientUiOperationResult.Success(
                    patient = currentMaster,
                    message = "El paciente seleccionado ya se encuentra activo."
                )
            }

            val unsavedWork = SharedPatientMasterOrchestrator.detectUnsavedClinicalWork(
                state = currentState,
                clinicalMutationRevision = clinicalMutationCounter.get(),
                huancaMutationRevision = huancaMutationCounter.get()
            )
            if (currentMaster != null && unsavedWork.hasAnyUnsavedWork) {
                val confirmation = PendingPatientSwitchConfirmation(
                    currentPatientSubjectUuid = currentMaster.patientSubjectUuid,
                    currentPatientDisplayLabel = currentMaster.displayFullName.ifBlank { "Paciente actual" },
                    targetPatientSubjectUuid = targetMaster.patientSubjectUuid,
                    targetPatientDisplayLabel = targetMaster.displayFullName.ifBlank { "Paciente seleccionado" },
                    unsavedWork = unsavedWork,
                    requestedAtEpochMillis = System.currentTimeMillis()
                )
                val msg = "El paciente activo tiene cambios clínicos pendientes. Confirme si desea guardar borrador y cambiar, descartar cambios o cancelar."
                _uiState.update { state ->
                    state.copy(
                        pendingPatientSwitchConfirmation = confirmation,
                        sharedPatientLastErrorOrConflictMessage = null
                    )
                }
                return@withLock SharedPatientUiOperationResult.RequiresSwitchConfirmation(
                    confirmation = confirmation,
                    message = msg
                )
            }

            executeConfirmedPatientSwitchLocked(
                repo = repo,
                targetSubjectUuid = targetMaster.patientSubjectUuid
            )
        }
    }

    /**
     * Resuelve explícitamente un cambio de paciente A -> B retenido en `pendingPatientSwitchConfirmation`:
     * 1. `SAVE_DRAFT_AND_SWITCH`: guarda primero los borradores de A y solo si confirma éxito activa a B.
     * 2. `DISCARD_UNSAVED_AND_SWITCH`: cancela autoguardados pendientes de A, incrementa generación de sesión y activa a B.
     * 3. `CANCEL`: mantiene activo a A con todos sus datos intactos.
     */
    suspend fun resolvePendingPatientSwitchSuspend(
        decision: PatientSwitchResolutionDecision
    ): SharedPatientUiOperationResult {
        val repo = requireConfiguredPatientMasterRepository()
            ?: return SharedPatientUiOperationResult.RepositoryNotConfigured(
                "El repositorio Room v4 de pacientes maestros no está configurado."
            )

        if (decision == PatientSwitchResolutionDecision.SAVE_DRAFT_AND_SWITCH &&
            _uiState.value.pendingPatientMasterProposal != null
        ) {
            val flushRes = flushAndAwaitPendingPatientMasterSaveSuspend()
            if (flushRes !is SharedPatientUiOperationResult.Success) {
                return flushRes
            }
        }

        return patientSwitchMutex.withLock {
            val pending = _uiState.value.pendingPatientSwitchConfirmation
                ?: return@withLock SharedPatientUiOperationResult.ValidationError(
                    "No existe ningún cambio de paciente pendiente de confirmación."
                )
            val currentMaster = _uiState.value.activePatientMaster

            when (decision) {
                PatientSwitchResolutionDecision.CANCEL -> {
                    _uiState.update { state ->
                        state.copy(
                            pendingPatientSwitchConfirmation = null,
                            sharedPatientLastErrorOrConflictMessage = null
                        )
                    }
                    if (currentMaster != null) {
                        SharedPatientUiOperationResult.Success(
                            patient = currentMaster,
                            message = "Cambio de paciente cancelado; se conserva activo el paciente actual."
                        )
                    } else {
                        SharedPatientUiOperationResult.ClearedToNoActivePatient(
                            "Cambio de paciente cancelado."
                        )
                    }
                }

                PatientSwitchResolutionDecision.SAVE_DRAFT_AND_SWITCH -> {
                    autosaveDebounceJob?.cancel()
                    huancaAutosaveDebounceJob?.cancel()

                    val shouldSaveEdi = pending.unsavedWork.hasOpenEdiDraft ||
                        pending.unsavedWork.hasUnsavedAnthropometry
                    if (shouldSaveEdi) {
                        val ediSave = withContext(ioDispatcher) {
                            drainPendingSavesInternal(repo = repo, isManualTrigger = true)
                        }
                        if (ediSave !is SaveEvaluationResult.Success) {
                            val errReason = (ediSave as? SaveEvaluationResult.Failure)?.reason
                                ?: "No fue posible confirmar el guardado del borrador EDI/antropometría."
                            val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(errReason)
                            _uiState.update { state ->
                                state.copy(
                                    pendingPatientSwitchConfirmation = null,
                                    sharedPatientLastErrorOrConflictMessage = "Cambio cancelado: $sanitized"
                                )
                            }
                            return@withLock SharedPatientUiOperationResult.Failure(
                                "No se pudo guardar el borrador del paciente actual; el cambio fue revertido: $sanitized"
                            )
                        }
                    }

                    if (pending.unsavedWork.hasOpenHuancaDraft && repo.hasHuancaPersistenceSupport) {
                        val huancaSave = withContext(ioDispatcher) {
                            drainPendingHuancaSavesInternal(repo = repo, isManualTrigger = true)
                        }
                        if (huancaSave !is SaveHuancaEvaluationResult.Success) {
                            val errReason = (huancaSave as? SaveHuancaEvaluationResult.Failure)?.reason
                                ?: "No fue posible confirmar el guardado del borrador Huanca Test."
                            val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(errReason)
                            _uiState.update { state ->
                                state.copy(
                                    pendingPatientSwitchConfirmation = null,
                                    sharedPatientLastErrorOrConflictMessage = "Cambio cancelado: $sanitized"
                                )
                            }
                            return@withLock SharedPatientUiOperationResult.Failure(
                                "No se pudo guardar el borrador Huanca del paciente actual; el cambio fue revertido: $sanitized"
                            )
                        }
                    }

                    executeConfirmedPatientSwitchLocked(
                        repo = repo,
                        targetSubjectUuid = pending.targetPatientSubjectUuid
                    )
                }

                PatientSwitchResolutionDecision.DISCARD_UNSAVED_AND_SWITCH -> {
                    executeConfirmedPatientSwitchLocked(
                        repo = repo,
                        targetSubjectUuid = pending.targetPatientSubjectUuid
                    )
                }
            }
        }
    }

    private suspend fun executeConfirmedPatientSwitchLocked(
        repo: CredEdiPersistenceRepository,
        targetSubjectUuid: String
    ): SharedPatientUiOperationResult {
        // 1. Cancelar debounce jobs en curso y esperar cualquier escritura en vuelo antes de conmutar en SQLite
        autosaveDebounceJob?.cancel()
        huancaAutosaveDebounceJob?.cancel()
        patientMasterAutosaveJob?.cancel()
        val generationBeforeSwitch = activeSessionGeneration.incrementAndGet()
        patientMasterMutationCounter.incrementAndGet()
        saveExecutionMutex.withLock { /* garantiza ausencia de escritura EDI tardía en vuelo */ }
        huancaSaveExecutionMutex.withLock { /* garantiza ausencia de escritura Huanca tardía en vuelo */ }
        patientMasterSaveMutex.withLock { /* garantiza ausencia de escritura de ficha maestra tardía en vuelo */ }

        val switchResult = withContext(ioDispatcher) {
            repo.switchActivePatientMaster(targetSubjectUuid)
        }

        return when (switchResult) {
            is PatientMasterOperationResult.Success -> {
                val targetMaster = switchResult.patient
                val registeredMasters = withContext(ioDispatcher) {
                    repo.listRegisteredPatientMasters()
                }
                val restoredWorkspace = withContext(ioDispatcher) {
                    buildRestoredWorkspaceForActiveMasterInternal(
                        repo = repo,
                        master = targetMaster,
                        registeredMasters = registeredMasters
                    )
                }
                if (activeSessionGeneration.get() == generationBeforeSwitch) {
                    _uiState.value = restoredWorkspace
                }
                SharedPatientUiOperationResult.Success(
                    patient = targetMaster,
                    message = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(switchResult.message)
                )
            }

            is PatientMasterOperationResult.ConflictDniAssignedToAnotherPatient -> {
                val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(switchResult.message)
                _uiState.update { state ->
                    state.copy(
                        pendingPatientSwitchConfirmation = null,
                        sharedPatientLastErrorOrConflictMessage = sanitized
                    )
                }
                SharedPatientUiOperationResult.ConflictDniAssignedToAnotherPatient(
                    conflictingOwnerSubjectUuid = switchResult.conflictingOwnerSubjectUuid,
                    maskedDni = switchResult.maskedDni,
                    message = sanitized
                )
            }

            is PatientMasterOperationResult.ValidationError -> {
                val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(switchResult.reason)
                _uiState.update { state ->
                    state.copy(
                        pendingPatientSwitchConfirmation = null,
                        sharedPatientLastErrorOrConflictMessage = sanitized
                    )
                }
                SharedPatientUiOperationResult.ValidationError(sanitized)
            }

            is PatientMasterOperationResult.NotFound -> {
                val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(switchResult.reason)
                _uiState.update { state ->
                    state.copy(
                        pendingPatientSwitchConfirmation = null,
                        sharedPatientLastErrorOrConflictMessage = sanitized
                    )
                }
                SharedPatientUiOperationResult.Failure(sanitized)
            }

            is PatientMasterOperationResult.Failure -> {
                val sanitized = SharedPatientMasterOrchestrator.sanitizeDiagnosticMessage(switchResult.reason)
                _uiState.update { state ->
                    state.copy(
                        pendingPatientSwitchConfirmation = null,
                        sharedPatientLastErrorOrConflictMessage = sanitized
                    )
                }
                SharedPatientUiOperationResult.Failure(sanitized, switchResult.cause)
            }
        }
    }

    /**
     * Limpia la selección de paciente activo en Room v4 y transiciona explícitamente a `NO_ACTIVE_PATIENT`
     * sin inventar `patientSubjectUuid`.
     */
    suspend fun clearActivePatientMasterSelectionSuspend(): SharedPatientUiOperationResult {
        val repo = requireConfiguredPatientMasterRepository()
            ?: return SharedPatientUiOperationResult.RepositoryNotConfigured(
                "El repositorio Room v4 de pacientes maestros no está configurado."
            )
        return patientSwitchMutex.withLock {
            autosaveDebounceJob?.cancel()
            huancaAutosaveDebounceJob?.cancel()
            patientMasterAutosaveJob?.cancel()
            activeSessionGeneration.incrementAndGet()
            patientMasterMutationCounter.incrementAndGet()
            saveExecutionMutex.withLock { }
            huancaSaveExecutionMutex.withLock { }
            patientMasterSaveMutex.withLock { }

            val cleared = withContext(ioDispatcher) {
                repo.clearActivePatientSelection()
            }
            if (!cleared) {
                val msg = "No se pudo limpiar la selección de paciente activo en Room v4."
                _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = msg) }
                return@withLock SharedPatientUiOperationResult.Failure(msg)
            }

            val (registeredMasters, unlinkedCount) = withContext(ioDispatcher) {
                repo.listRegisteredPatientMasters() to repo.listUnlinkedLegacyEvaluationSummaries().size
            }
            clinicalMutationCounter.set(0L)
            huancaMutationCounter.set(0L)
            _uiState.value = SharedPatientMasterOrchestrator.buildNoActivePatientWorkspace(
                previousState = _uiState.value,
                freshEvaluationUuid = repo.generateNewEvaluationUuid(),
                freshHuancaUuid = repo.generateNewHuancaEvaluationUuid(),
                registeredMasters = registeredMasters,
                unlinkedLegacyCount = unlinkedCount,
                hasHuancaPersistence = repo.hasHuancaPersistenceSupport,
                status = SharedActivePatientStatus.NO_ACTIVE_PATIENT,
                statusErrorMessage = null
            )
            SharedPatientUiOperationResult.ClearedToNoActivePatient(
                "Selección de paciente activo limpiada (NO_ACTIVE_PATIENT)."
            )
        }
    }

    /**
     * Prepara la tarjeta inline de Calculadora Antropométrica para registrar un nuevo paciente
     * sin abrir ventana emergente: resguarda primero cualquier cambio pendiente del paciente
     * anterior y limpia los campos de identificación y mediciones antropométricas.
     */
    suspend fun beginInlineNewPatientFromCalculadoraSuspend(): SharedPatientUiOperationResult {
        val repo = persistenceRepository
        if (repo != null && repo.hasPatientMasterSupport) {
            if (_uiState.value.activePatientMaster != null) {
                persistCurrentBeforePatientSwitchIfNeeded(repo)
            }
            return clearActivePatientMasterSelectionSuspend()
        }
        _uiState.update { state ->
            state.copy(
                pesoInput = "",
                pesoKg = Double.NaN,
                longitudInput = "",
                longitudCm = Double.NaN,
                perimetroCefalicoInput = "",
                perimetroCefalicoCm = Double.NaN,
                perimetroAbdominalInput = "",
                perimetroAbdominalCm = Double.NaN,
                fechaEvaluacion = ClinicalAgeCalculator.todayFormatted(),
                sharedPatientLastErrorOrConflictMessage = null
            )
        }
        return SharedPatientUiOperationResult.ClearedToNoActivePatient("Listo para nuevo paciente.")
    }

    /**
     * Refresca la lista de pacientes maestros y los historiales EDI y Huanca estrictamente filtrados
     * al paciente activo (sin auto-vincular registros legados no verificados).
     */
    fun clearSharedPatientErrorMessage() {
        _uiState.update { it.copy(sharedPatientLastErrorOrConflictMessage = null) }
    }

    suspend fun refreshActivePatientFilteredHistoriesSuspend() {
        val repo = persistenceRepository ?: return
        if (!repo.hasPatientMasterSupport) return
        val activeMaster = _uiState.value.activePatientMaster
        if (activeMaster != null) {
            refreshActivePatientFilteredHistoriesInternal(repo, activeMaster)
        } else {
            val (masters, unlinkedCount) = withContext(ioDispatcher) {
                repo.listRegisteredPatientMasters() to repo.listUnlinkedLegacyEvaluationSummaries().size
            }
            _uiState.update { state ->
                state.copy(
                    registeredPatientMasters = masters,
                    filteredPatientEdiHistory = emptyList(),
                    unlinkedLegacyEdiEvaluationsCount = unlinkedCount
                )
            }
        }
    }

    private suspend fun refreshActivePatientFilteredHistoriesInternal(
        repo: CredEdiPersistenceRepository,
        activeMaster: PatientMasterRecord
    ) {
        val (masters, filteredEdi, filteredHuanca) = withContext(ioDispatcher) {
            val allMasters = repo.listRegisteredPatientMasters()
            val edi = repo.listFilteredEdiHistoryForPatient(activeMaster.patientSubjectUuid)
            val huanca = if (repo.hasHuancaPersistenceSupport) {
                repo.listSavedHuancaSummariesForPatientMaster(activeMaster.patientSubjectUuid)
            } else {
                emptyList()
            }
            Triple(allMasters, edi, huanca)
        }
        _uiState.update { state ->
            if (state.activePatientMaster?.patientSubjectUuid != activeMaster.patientSubjectUuid) {
                state
            } else {
                state.copy(
                    registeredPatientMasters = masters,
                    savedEvaluationHistory = filteredEdi.patientEvaluations,
                    filteredPatientEdiHistory = filteredEdi.patientEvaluations,
                    unlinkedLegacyEdiEvaluationsCount = filteredEdi.unlinkedLegacyEvaluationsCount,
                    huancaSessionState = state.huancaSessionState.copy(
                        savedPatientHuancaHistory = filteredHuanca
                    )
                )
            }
        }
    }

    companion object {
        const val DEFAULT_AUTOSAVE_DEBOUNCE_MS = 120L

        fun provideFactory(
            context: Context,
            autoRestoreOnInit: Boolean = true,
            autosaveDebounceMs: Long = DEFAULT_AUTOSAVE_DEBOUNCE_MS
        ): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val database = CredEdiDatabase.getInstance(appContext)
                    val repository = CredEdiPersistenceRepository.fromDatabase(
                        database = database,
                        cipherProvider = AndroidKeyStoreAesGcmCipherProvider()
                    )
                    return CredEdiViewModel(
                        persistenceRepository = repository,
                        autoRestoreOnInit = autoRestoreOnInit,
                        autosaveDebounceMs = autosaveDebounceMs
                    ) as T
                }
            }
        }
    }
}

fun Double.formatDecimal(decimals: Int): String =
    if (!this.isFinite()) "N/D" else String.format(Locale.US, "%.${decimals}f", this)

fun Double.formatSignedDecimal(decimals: Int): String {
    if (!this.isFinite()) return "N/D"
    val formatted = String.format(Locale.US, "%.${decimals}f", this)
    return if (this > 0 && !formatted.startsWith("+")) "+$formatted" else formatted
}
