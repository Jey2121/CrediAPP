package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.model.AppTab
import com.example.model.EdiInternalView
import com.example.model.SharedPatientValidationContext
import com.example.ui.components.CredRightNavigationDrawer
import com.example.ui.components.SharedDemographicChangeConfirmationDialog
import com.example.ui.components.SharedDniChangeResolutionDialog
import com.example.ui.components.SharedPatientFormMode
import com.example.ui.components.SharedPatientIdentificationSheet
import com.example.ui.components.SharedPatientSwitcherDialog
import com.example.ui.components.SharedUnsavedSwitchGuardDialog
import com.example.ui.screens.CalculadoraScreen
import com.example.ui.screens.CurvasOmsScreen
import com.example.ui.screens.DiagnosticoScreen
import com.example.ui.screens.EdiScreen
import com.example.ui.screens.HuancaTestScreen
import com.example.ui.screens.HuancaUnsavedDiscardConfirmationDialog
import com.example.ui.theme.MyApplicationTheme
import com.example.viewmodel.CredEdiViewModel

class MainActivity : ComponentActivity() {

    private val credEdiViewModel: CredEdiViewModel by viewModels {
        CredEdiViewModel.provideFactory(applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                Color.White.toArgb(),
                Color.White.toArgb()
            ),
            navigationBarStyle = SystemBarStyle.light(
                Color.White.toArgb(),
                Color.White.toArgb()
            )
        )
        setContent {
            CredEdiApp(viewModel = credEdiViewModel)
        }
    }

    override fun onPause() {
        credEdiViewModel.flushPendingAutosaveAsync()
        super.onPause()
    }

    override fun onStop() {
        credEdiViewModel.flushPendingAutosaveAsync()
        super.onStop()
    }
}

@Composable
fun CredEdiApp(
    viewModel: CredEdiViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var isNavDrawerOpen by rememberSaveable { mutableStateOf(false) }
    var rightEdgeDragAccumulated by remember { mutableFloatStateOf(0f) }

    // ROOM v4 — LOTE 4: Instancia única y compartida del formulario y selector de pacientes
    var activeSharedFormModeName by rememberSaveable { mutableStateOf<String?>(null) }
    var isSharedPatientSwitcherOpen by rememberSaveable { mutableStateOf(false) }
    var isManualDniResolutionOpen by rememberSaveable { mutableStateOf(false) }
    var inlineNewPatientTrigger by rememberSaveable { mutableIntStateOf(0) }

    val activeSharedFormMode = activeSharedFormModeName?.let { name ->
        SharedPatientFormMode.entries.firstOrNull { it.name == name }
    }

    val openRegisterPatientForm: () -> Unit = {
        if (state.currentTab == AppTab.CALCULADORA) {
            inlineNewPatientTrigger += 1
        } else {
            activeSharedFormModeName = SharedPatientFormMode.CREATE.name
        }
    }
    val openEditPatientForm: () -> Unit = {
        activeSharedFormModeName = if (state.activePatientMaster != null) {
            SharedPatientFormMode.EDIT.name
        } else {
            SharedPatientFormMode.CREATE.name
        }
    }
    val openSwitchPatientDialog: () -> Unit = {
        isSharedPatientSwitcherOpen = true
    }

    val activeValidationContext = when (state.currentTab) {
        AppTab.CALCULADORA, AppTab.CURVAS_OMS, AppTab.DIAGNOSTICO ->
            SharedPatientValidationContext.ANTHROPOMETRY_CALCULADORA
        AppTab.EDI -> SharedPatientValidationContext.EDI_EVALUATION
        AppTab.HUANCA_TEST -> SharedPatientValidationContext.HUANCA_EVALUATION
    }

    MyApplicationTheme(sexo = state.sexo) {
        if (!isNavDrawerOpen && state.currentTab != AppTab.CALCULADORA && !state.showDatosEdiModal) {
            BackHandler {
                if (state.currentTab == AppTab.EDI && state.ediInternalView != EdiInternalView.SUMMARY_5_AXES) {
                    viewModel.navigateEdiBack()
                } else {
                    val previousTab = when (state.currentTab) {
                        AppTab.HUANCA_TEST -> AppTab.EDI
                        AppTab.EDI -> AppTab.DIAGNOSTICO
                        AppTab.DIAGNOSTICO -> AppTab.CURVAS_OMS
                        AppTab.CURVAS_OMS -> AppTab.CALCULADORA
                        AppTab.CALCULADORA -> AppTab.CALCULADORA
                    }
                    viewModel.selectTab(previousTab)
                }
            }
        }

        if (isNavDrawerOpen) {
            BackHandler {
                isNavDrawerOpen = false
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.White)
                .windowInsetsPadding(WindowInsets.statusBars)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.weight(1f)) {
                    when (state.currentTab) {
                        AppTab.CALCULADORA -> CalculadoraScreen(
                            state = state,
                            onPatientFullNameChange = viewModel::updatePatientFullName,
                            onPatientDniChange = viewModel::updatePatientDni,
                            onSelectSexo = viewModel::selectSexo,
                            onFechaNacimientoChange = viewModel::updateFechaNacimiento,
                            onFechaEvaluacionChange = viewModel::updateFechaEvaluacion,
                            onTogglePrematurez = viewModel::togglePrematurez,
                            onUpdateEgSemanas = viewModel::updateEgSemanas,
                            onAdjustPeso = viewModel::adjustPeso,
                            onAdjustLongitud = viewModel::adjustLongitud,
                            onAdjustPerimetroCefalico = viewModel::adjustPerimetroCefalico,
                            onAdjustPerimetroAbdominal = viewModel::adjustPerimetroAbdominal,
                            onSetPeso = viewModel::setPesoKg,
                            onSetLongitud = viewModel::setLongitudCm,
                            onSetPerimetroCefalico = viewModel::setPerimetroCefalicoCm,
                            onPesoInputChange = viewModel::updatePesoInput,
                            onLongitudInputChange = viewModel::updateLongitudInput,
                            onPerimetroCefalicoInputChange = viewModel::updatePerimetroCefalicoInput,
                            onPerimetroAbdominalInputChange = viewModel::updatePerimetroAbdominalInput,
                            onConfirmTermWithoutWeeks = viewModel::confirmEdiTermWithoutWeeks,
                            onOpenRegisterPatient = openRegisterPatientForm,
                            onOpenEditPatient = openEditPatientForm,
                            onOpenSwitchPatient = openSwitchPatientDialog,
                            onDismissSharedPatientError = viewModel::clearSharedPatientErrorMessage,
                            onRetryPatientMasterSave = { viewModel.retryPendingPatientMasterSave() },
                            inlineNewPatientTrigger = inlineNewPatientTrigger,
                            onCreatePatientInline = { request ->
                                viewModel.registerNewSharedPatientMasterSuspend(
                                    request = request,
                                    validationContext = SharedPatientValidationContext.ANTHROPOMETRY_CALCULADORA
                                )
                            },
                            onUpdatePatientInline = { proposal ->
                                viewModel.updateSharedPatientGeneralDataSuspend(
                                    proposal = proposal,
                                    sourceOrigin = "CALCULADORA_INLINE_EDIT"
                                )
                            },
                            onRegisterPosteriorDniInline = { newDni ->
                                viewModel.registerPosteriorDniForActivePatientSuspend(newDniRaw = newDni)
                            },
                            onCorrectDniInline = { correctedDni, note ->
                                viewModel.correctDniForActivePatientSuspend(
                                    correctedDniRaw = correctedDni,
                                    correctionNote = note
                                )
                            },
                            onBeginInlineNewPatient = {
                                viewModel.beginInlineNewPatientFromCalculadoraSuspend()
                            },
                            onRequestSwitchToConflictingPatient = { targetUuid ->
                                viewModel.requestSwitchActivePatientSuspend(targetUuid)
                            },
                            onContinueToCurvas = viewModel::saveAndContinueToCurvas,
                            onOpenMenu = { isNavDrawerOpen = true }
                        )

                        AppTab.CURVAS_OMS -> CurvasOmsScreen(
                            state = state,
                            onSelectIndicador = viewModel::selectCurvaIndicador,
                            onContinueToDiagnostico = { viewModel.selectTab(AppTab.DIAGNOSTICO) },
                            onOpenMenu = { isNavDrawerOpen = true }
                        )

                        AppTab.DIAGNOSTICO -> DiagnosticoScreen(
                            state = state,
                            onContinueToEdi = { viewModel.selectTab(AppTab.EDI) },
                            onBack = { viewModel.selectTab(AppTab.CURVAS_OMS) },
                            onOpenMenu = { isNavDrawerOpen = true }
                        )

                        AppTab.EDI -> EdiScreen(
                            state = state,
                            onNavigateView = viewModel::navigateEdiView,
                            onNavigateBack = { viewModel.navigateEdiBack() },
                            onOpenAxisQuestionnaire = viewModel::openEdiAxisQuestionnaire,
                            onSelectAxis = viewModel::selectEdiAxis,
                            onSelectDevAreaFilter = viewModel::selectEdiDevAreaFilter,
                            onSearchQueryChange = viewModel::updateEdiGroupSearchQuery,
                            onSelectGroupFilter = viewModel::selectEdiGroupFilter,
                            onSelectGroupFromBank = viewModel::selectEdiGroupFromBank,
                            onUseAgeSuggestedGroup = viewModel::useAgeSuggestedEdiGroup,
                            onResolvePendingGroupChange = viewModel::resolveEdiPendingGroupChange,
                            onConfirmAgeDiscrepancyResolution = viewModel::confirmEdiAgeDiscrepancyResolution,
                            onTogglePrematurez = viewModel::togglePrematurez,
                            onAdjustEgSemanas = viewModel::adjustEdiEgSemanas,
                            onAdjustEgDias = viewModel::adjustEgDias,
                            onUpdateEdiFechaEval = viewModel::updateEdiFechaEval,
                            onAdjustEdiFechaEvalYear = viewModel::adjustEdiFechaEvalYear,
                            onRecordCurrentItemResponse = viewModel::recordEdiCurrentItemResponse,
                            onRecordDualEvidence = viewModel::recordEdiDualEvidence,
                            onRecordFallbackResponse = viewModel::recordEdiFallbackResponse,
                            onRecordFallbackDualEvidence = viewModel::recordEdiFallbackDualEvidence,
                            onUpdateItemClinicalNote = viewModel::updateEdiItemClinicalNote,
                            onConfirmTermWithoutWeeks = viewModel::confirmEdiTermWithoutWeeks,
                            onClearRegisteredEg = viewModel::clearEdiRegisteredEg,
                            onConfirmContradictionKeepRegisteredEg = viewModel::confirmEdiContradictionKeepRegisteredEg,
                            onConfirmContradictionAsPretermWithoutWeeks = viewModel::confirmEdiContradictionAsPretermWithoutWeeks,
                            onUpdateEgSemanas = viewModel::updateEgSemanas,
                            onOpenArchivedPreview = viewModel::openEdiArchivedSessionPreview,
                            onCloseArchivedPreview = viewModel::closeEdiArchivedSessionPreview,
                            onRequestRestoreArchived = viewModel::requestRestoreEdiArchivedSession,
                            onSetRestoreSamePatientContinuityConfirmed = viewModel::setRestoreSamePatientContinuityConfirmed,
                            onCancelRestoreArchived = viewModel::cancelRestoreEdiArchivedSession,
                            onConfirmRestoreArchived = { viewModel.confirmRestoreEdiArchivedSession() },
                            onStartNewEvaluationEpisode = { viewModel.startNewEdiEvaluationEpisode() },
                            onCorrectSamePatientFechaNacimiento = viewModel::correctSamePatientFechaNacimiento,
                            onSaveEvaluationManually = viewModel::saveCurrentEvaluationManually,
                            onToggleEvaluationHistory = viewModel::toggleEvaluationHistory,
                            onStartNewPatientEvaluation = viewModel::startNewPatientEvaluation,
                            onCreateNewPatientEvaluation = viewModel::createNewPatientEvaluationWithIdentification,
                            onContinueEvaluationFromHistory = viewModel::continueEvaluationFromHistory,
                            onViewCompletedEvaluationFromHistory = viewModel::viewCompletedEvaluationFromHistory,
                            onEnableEditingForViewedCompletedEvaluation = {
                                viewModel.enableEditingForViewedCompletedEvaluation()
                            },
                            onRequestDeleteEvaluationFromHistory = viewModel::requestDeleteEvaluationFromHistory,
                            onCancelDeleteEvaluationFromHistory = viewModel::cancelDeleteEvaluationFromHistory,
                            onConfirmDeleteEvaluationFromHistory = viewModel::confirmDeleteEvaluationFromHistory,
                            onUpdatePatientIdentification = viewModel::updatePatientIdentification,
                            onPatientFullNameChange = viewModel::updatePatientFullName,
                            onPatientDniChange = viewModel::updatePatientDni,
                            onOpenRegisterPatient = openRegisterPatientForm,
                            onOpenEditPatient = openEditPatientForm,
                            onOpenSwitchPatient = openSwitchPatientDialog,
                            onDismissSharedPatientError = viewModel::clearSharedPatientErrorMessage,
                            onRetryPatientMasterSave = { viewModel.retryPendingPatientMasterSave() },
                            onOpenMenu = { isNavDrawerOpen = true }
                        )

                        AppTab.HUANCA_TEST -> HuancaTestScreen(
                            state = state,
                            onSelectMilestoneSource = viewModel::selectHuancaMilestoneSource,
                            onSelectCaregiverReliability = viewModel::selectHuancaCaregiverReliability,
                            onSelectMilestoneRating = viewModel::selectHuancaMilestoneRating,
                            onUpdateMilestoneObservation = viewModel::updateHuancaMilestoneObservation,
                            onUpdateGeneralObservation = viewModel::updateHuancaGeneralObservation,
                            onUpdateInitialQuestionPreocupacion = viewModel::updateHuancaInitialQuestionPreocupacion,
                            onUpdateInitialQuestionProblemas = viewModel::updateHuancaInitialQuestionProblemas,
                            onUpdateInitialQuestionPerdidaHabilidades = viewModel::updateHuancaInitialQuestionPerdidaHabilidades,
                            onUpdateInitialQuestionsObservation = viewModel::updateHuancaInitialQuestionsObservation,
                            onCancelDiscardConfirmation = viewModel::cancelHuancaTemporaryDiscard,
                            onConfirmDiscardAndContinue = { viewModel.confirmHuancaTemporaryDiscardAndContinue() },
                            onSaveEvaluationManually = viewModel::saveCurrentHuancaEvaluationManually,
                            onToggleHuancaHistory = viewModel::toggleHuancaEvaluationHistory,
                            onStartNewHuancaEvaluation = viewModel::startNewHuancaEvaluationForCurrentPatient,
                            onRestoreHuancaEvaluationFromHistory = viewModel::restoreHuancaEvaluationFromHistory,
                            onViewFinalizedHuancaEvaluationReadOnly = viewModel::viewFinalizedHuancaEvaluationReadOnly,
                            onUpdateProfessionalDecision = viewModel::updateHuancaProfessionalClinicalDecision,
                            onFinalizeHuancaEvaluation = viewModel::finalizeCurrentHuancaEvaluation,
                            onNavigateToEdi = viewModel::navigateFromHuancaToEdi,
                            onOpenRegisterPatient = openRegisterPatientForm,
                            onOpenEditPatient = openEditPatientForm,
                            onOpenSwitchPatient = openSwitchPatientDialog,
                            onDismissSharedPatientError = viewModel::clearSharedPatientErrorMessage,
                            onRetryPatientMasterSave = { viewModel.retryPendingPatientMasterSave() },
                            onOpenMenu = { isNavDrawerOpen = true }
                        )
                    }

                    val pendingHuancaDiscard = state.huancaSessionState.pendingDiscardConfirmation
                    if (state.currentTab != AppTab.HUANCA_TEST && pendingHuancaDiscard != null) {
                        HuancaUnsavedDiscardConfirmationDialog(
                            confirmation = pendingHuancaDiscard,
                            onCancel = viewModel::cancelHuancaTemporaryDiscard,
                            onConfirmDiscard = { viewModel.confirmHuancaTemporaryDiscardAndContinue() }
                        )
                    }

                    // =========================================================================
                    // OVERLAYS COMPARTIDOS DE IDENTIFICACIÓN ROOM v4 (INSTANCIA ÚNICA EN APP)
                    // =========================================================================
                    if (activeSharedFormMode != null) {
                        SharedPatientIdentificationSheet(
                            mode = activeSharedFormMode,
                            state = state,
                            onDismiss = { activeSharedFormModeName = null },
                            onCreatePatient = { request ->
                                viewModel.registerNewSharedPatientMasterSuspend(
                                    request = request,
                                    validationContext = activeValidationContext
                                )
                            },
                            onUpdatePatientGeneralData = { proposal ->
                                viewModel.updateSharedPatientGeneralDataSuspend(
                                    proposal = proposal,
                                    sourceOrigin = "SHARED_FORM_${state.currentTab.name}"
                                )
                            },
                            onRegisterPosteriorDni = { newDni ->
                                viewModel.registerPosteriorDniForActivePatientSuspend(newDniRaw = newDni)
                            },
                            onRequestOpenDniResolution = {
                                activeSharedFormModeName = null
                                isManualDniResolutionOpen = true
                            },
                            onRequestSwitchToConflictingPatient = { targetUuid ->
                                viewModel.requestSwitchActivePatientSuspend(targetUuid)
                            },
                            onScheduleOrdinaryEditAutosave = { proposal ->
                                viewModel.schedulePatientMasterAutosaveFromForm(
                                    proposal = proposal,
                                    sourceOrigin = "SHARED_FORM_AUTOSAVE_${state.currentTab.name}"
                                )
                            },
                            onFlushPendingSaveBeforeClose = {
                                viewModel.flushAndAwaitPendingPatientMasterSaveSuspend()
                            },
                            onDiscardPendingSave = {
                                viewModel.discardPendingPatientMasterProposal()
                            }
                        )
                    }

                    if (isSharedPatientSwitcherOpen) {
                        SharedPatientSwitcherDialog(
                            state = state,
                            onDismiss = { isSharedPatientSwitcherOpen = false },
                            onOpenRegisterNewPatient = {
                                isSharedPatientSwitcherOpen = false
                                if (state.currentTab == AppTab.CALCULADORA) {
                                    inlineNewPatientTrigger += 1
                                } else {
                                    activeSharedFormModeName = SharedPatientFormMode.CREATE.name
                                }
                            },
                            onRequestSwitchPatient = { targetUuid ->
                                viewModel.requestSwitchActivePatientSuspend(targetUuid)
                            },
                            onFindPatientByExactDni = { exactDni ->
                                viewModel.findSharedPatientByExactDniSuspend(exactDni)
                            },
                            onClearActivePatientSelection = {
                                viewModel.clearActivePatientMasterSelectionSuspend()
                            }
                        )
                    }

                    val pendingSwitchConfirmation = state.pendingPatientSwitchConfirmation
                    if (pendingSwitchConfirmation != null) {
                        SharedUnsavedSwitchGuardDialog(
                            confirmation = pendingSwitchConfirmation,
                            onResolveDecision = { decision ->
                                viewModel.resolvePendingPatientSwitchSuspend(decision)
                            }
                        )
                    }

                    val pendingDniPrompt = state.pendingDniChangePrompt
                    if (pendingDniPrompt != null || isManualDniResolutionOpen) {
                        SharedDniChangeResolutionDialog(
                            activeMaster = state.activePatientMaster,
                            pendingPrompt = pendingDniPrompt,
                            registeredPatientMasters = state.registeredPatientMasters,
                            onDismiss = {
                                isManualDniResolutionOpen = false
                                viewModel.dismissPendingDniChangePrompt()
                            },
                            onRegisterPosteriorDni = { newDni ->
                                viewModel.registerPosteriorDniForActivePatientSuspend(newDniRaw = newDni)
                            },
                            onCorrectDniAudited = { correctedDni, auditNote ->
                                viewModel.correctDniForActivePatientSuspend(
                                    correctedDniRaw = correctedDni,
                                    correctionNote = auditNote
                                )
                            },
                            onFindPatientByExactDni = { exactDni ->
                                viewModel.findSharedPatientByExactDniSuspend(exactDni)
                            },
                            onRequestSwitchToExistingPatient = { targetUuid ->
                                viewModel.requestSwitchActivePatientSuspend(targetUuid)
                            }
                        )
                    }

                    val pendingDemographicConfirmation = state.pendingSharedDemographicChangeConfirmation
                    if (pendingDemographicConfirmation != null) {
                        SharedDemographicChangeConfirmationDialog(
                            state = state,
                            confirmation = pendingDemographicConfirmation,
                            onResolveDecision = { decision ->
                                viewModel.confirmPendingDemographicChangeSuspend(decision)
                            }
                        )
                    }
                }
            }

            // Narrow right-edge swipe zone (24.dp wide, starting below the 64.dp top header bar)
            // to open the right navigation drawer by swiping from the right edge toward the left,
            // without overlapping CredTopMenuButton or interfering with WHO curves or sliders.
            if (!isNavDrawerOpen) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(top = 64.dp)
                        .width(24.dp)
                        .fillMaxHeight()
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onDragStart = { rightEdgeDragAccumulated = 0f },
                                onHorizontalDrag = { change, dragAmount ->
                                    if (dragAmount < 0f) {
                                        rightEdgeDragAccumulated += dragAmount
                                    }
                                    if (rightEdgeDragAccumulated <= -12f) {
                                        change.consume()
                                        rightEdgeDragAccumulated = 0f
                                        isNavDrawerOpen = true
                                    }
                                }
                            )
                        }
                        .testTag("nav_drawer_right_edge_swipe_zone")
                )
            }

            CredRightNavigationDrawer(
                isOpen = isNavDrawerOpen,
                currentTab = state.currentTab,
                onSelectTab = { selectedTab ->
                    viewModel.selectTab(selectedTab)
                },
                onClose = { isNavDrawerOpen = false }
            )
        }
    }
}
