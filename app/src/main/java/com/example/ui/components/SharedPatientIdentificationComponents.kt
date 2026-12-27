package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.model.AutosaveUiIndicatorState
import com.example.model.ClinicalAgeCalculator
import com.example.model.CredEdiUiState
import com.example.model.DemographicChangeConfirmationDecision
import com.example.model.DemographicChangeField
import com.example.model.DemographicChangeProposal
import com.example.model.EdiBirthMaturityCondition
import com.example.model.PatientIdentityDniChangePrompt
import com.example.model.PatientSwitchResolutionDecision
import com.example.model.PendingPatientSwitchConfirmation
import com.example.model.PendingSharedDemographicChangeConfirmation
import com.example.model.SexoBiologico
import com.example.model.SharedActivePatientStatus
import com.example.model.SharedPatientUiOperationResult
import com.example.persistence.CreatePatientMasterRequest
import com.example.persistence.PatientDniMatchResult
import com.example.persistence.PatientMasterRecord
import com.example.persistence.PatientNameStructureMode
import com.example.viewmodel.SharedPatientMasterOrchestrator
import kotlinx.coroutines.launch

private val SharedCardNavy = Color(0xFF0F172A)
private val SharedPrimaryBlue = Color(0xFF1A6BFF)
private val SharedCardBorder = Color(0xFFE5ECF5)
private val SharedFieldBg = Color(0xFFF7F9FC)
private val SharedFieldBorder = Color(0xFFEBF0F7)
private val SharedLabelText = Color(0xFF75859B)
private val SharedMutedText = Color(0xFF64748B)
private val SharedSuccessBg = Color(0xFFEAFBF3)
private val SharedSuccessText = Color(0xFF047857)
private val SharedSuccessBorder = Color(0xFFA7F3D0)
private val SharedWarningBg = Color(0xFFFFFBEB)
private val SharedWarningText = Color(0xFFB45309)
private val SharedWarningBorder = Color(0xFFFDE68A)
private val SharedErrorBg = Color(0xFFFEF2F2)
private val SharedErrorText = Color(0xFFB91C1C)
private val SharedErrorBorder = Color(0xFFFECACA)
private val SharedBlueSoftBg = Color(0xFFEEF4FF)
private val SharedBlueSoftBorder = Color(0xFFBFDBFE)

enum class SharedPatientCardModule(val tagSuffix: String) {
    CALCULADORA("calculadora"),
    EDI("edi"),
    HUANCA("huanca")
}

enum class SharedPatientFormMode {
    CREATE,
    EDIT
}

/**
 * Snapshot de visualización resuelto para la tarjeta compartida [SharedPatientIdentificationCard],
 * diferenciando entre paciente activo editable y snapshot histórico inmutable en modo solo lectura.
 */
data class SharedPatientCardDisplaySnapshot(
    val displayName: String,
    val displayDni: String,
    val chronologicalAgeText: String,
    val correctedAgeText: String,
    val correctedAgeSubtext: String? = null,
    val isHistoricalSnapshotMode: Boolean = false,
    val historicalBirthDate: String? = null,
    val historicalEvaluationDate: String? = null,
    val differsFromCurrentActiveProfile: Boolean = false,
    val compactDemographicSummaryLine: String? = null
)

/**
 * ROOM v4 — LOTE 4:
 * Tarjeta única y reutilizable de identificación del paciente compartida entre
 * Calculadora Antropométrica, Prueba EDI y Huanca Test.
 *
 * - No duplica campos de entrada inline; delega el registro/edición al formulario único
 *   [SharedPatientIdentificationSheet] y la selección al selector [SharedPatientSwitcherDialog].
 * - Muestra edad cronológica y edad corregida en estricta solo lectura.
 * - Conserva inmutables los snapshots históricos finalizados y muestra aviso discreto si difieren
 *   del perfil actual del paciente activo.
 */
@Composable
fun SharedPatientIdentificationCard(
    module: SharedPatientCardModule,
    state: CredEdiUiState,
    displaySnapshot: SharedPatientCardDisplaySnapshot,
    onOpenRegisterPatient: () -> Unit,
    onOpenEditPatient: () -> Unit,
    onOpenSwitchPatient: () -> Unit,
    onDismissErrorMessage: () -> Unit = {},
    onRetryPatientMasterSave: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val activeMaster = state.activePatientMaster
    val isReadOnlyHistorical = displaySnapshot.isHistoricalSnapshotMode
    val canInteract = !isReadOnlyHistorical

    val rootTag = when (module) {
        SharedPatientCardModule.EDI -> "patient_identification_section"
        SharedPatientCardModule.HUANCA -> "huanca_patient_identification_card"
        SharedPatientCardModule.CALCULADORA -> "shared_patient_identification_card_calculadora"
    }

    val nameContainerTag = if (module == SharedPatientCardModule.EDI) {
        "patient_full_name_container"
    } else {
        "shared_patient_name_container_${module.tagSuffix}"
    }

    val dniContainerTag = if (module == SharedPatientCardModule.EDI) {
        "patient_dni_container"
    } else {
        "shared_patient_dni_container_${module.tagSuffix}"
    }

    val nameValueTag = when (module) {
        SharedPatientCardModule.HUANCA -> "huanca_patient_name_value"
        else -> "shared_patient_name_value_${module.tagSuffix}"
    }

    val dniValueTag = when (module) {
        SharedPatientCardModule.HUANCA -> "huanca_patient_dni_value"
        else -> "shared_patient_dni_value_${module.tagSuffix}"
    }

    val cronoCardTag = if (module == SharedPatientCardModule.EDI) {
        "edi_summary_crono_age_card"
    } else {
        "shared_patient_crono_age_card_${module.tagSuffix}"
    }

    val cronoValueTag = when (module) {
        SharedPatientCardModule.EDI -> "edi_summary_crono_age_value"
        SharedPatientCardModule.HUANCA -> "huanca_patient_crono_age_value"
        SharedPatientCardModule.CALCULADORA -> if (activeMaster != null) {
            "shared_patient_crono_age_value_calculadora"
        } else {
            "edad_cronologica_text"
        }
    }

    val correctedCardTag = if (module == SharedPatientCardModule.EDI) {
        "edi_summary_corrected_age_card"
    } else {
        "shared_patient_corrected_age_card_${module.tagSuffix}"
    }

    val correctedValueTag = when (module) {
        SharedPatientCardModule.EDI -> "edi_summary_corrected_age_value"
        SharedPatientCardModule.HUANCA -> "huanca_patient_corrected_age_value"
        SharedPatientCardModule.CALCULADORA -> if (activeMaster != null) {
            "shared_patient_corrected_age_value_calculadora"
        } else {
            "edad_corregida_text"
        }
    }

    val (badgeLabel, badgeBg, badgeText, badgeBorder) = when {
        isReadOnlyHistorical -> QuadStyle(
            "Snapshot Histórico",
            SharedBlueSoftBg,
            Color(0xFF1D4ED8),
            SharedBlueSoftBorder
        )
        state.sharedActivePatientStatus == SharedActivePatientStatus.CORRUPTED_OR_UNAVAILABLE -> QuadStyle(
            "Ficha no disponible",
            SharedErrorBg,
            SharedErrorText,
            SharedErrorBorder
        )
        activeMaster != null && activeMaster.nameStructureMode == PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED -> QuadStyle(
            "Nombre histórico",
            SharedWarningBg,
            SharedWarningText,
            SharedWarningBorder
        )
        activeMaster != null -> QuadStyle(
            "Paciente activo",
            SharedSuccessBg,
            SharedSuccessText,
            SharedSuccessBorder
        )
        else -> QuadStyle(
            "Sin paciente activo",
            Color(0xFFF1F5F9),
            Color(0xFF475569),
            Color(0xFFE2E8F0)
        )
    }

    val emptyNameFallback = "No registrado"
    val emptyDniFallback = when {
        isReadOnlyHistorical -> "No registrado"
        activeMaster != null -> "Sin DNI"
        else -> "No registrado"
    }
    val effectiveDisplayName = displaySnapshot.displayName.trim().ifEmpty { emptyNameFallback }
    val effectiveDisplayDni = displaySnapshot.displayDni.trim().ifEmpty { emptyDniFallback }
    val isNameMissing = displaySnapshot.displayName.trim().isEmpty()
    val isDniMissing = displaySnapshot.displayDni.trim().isEmpty()

    val isCompactCalc = module == SharedPatientCardModule.CALCULADORA

    // En Calculadora sin paciente activo (NO_ACTIVE_PATIENT): mostrar únicamente la barra
    // mínima con «Nuevo paciente» y «Cambiar paciente» (sin tarjeta vacía ni mensajes de cálculo rápido).
    if (!isReadOnlyHistorical &&
        module == SharedPatientCardModule.CALCULADORA &&
        activeMaster == null &&
        state.sharedActivePatientStatus == SharedActivePatientStatus.NO_ACTIVE_PATIENT
    ) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .testTag(rootTag),
            shape = RoundedCornerShape(16.dp),
            color = Color.White,
            border = BorderStroke(1.dp, SharedCardBorder),
            shadowElevation = 0.5.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val errMsg = state.sharedPatientLastErrorOrConflictMessage
                if (!errMsg.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shared_patient_card_error_banner_${module.tagSuffix}"),
                        shape = RoundedCornerShape(12.dp),
                        color = SharedErrorBg,
                        border = BorderStroke(1.dp, SharedErrorBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = "Aviso de identificación",
                                tint = SharedErrorText,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = errMsg,
                                color = SharedErrorText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 14.sp,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onDismissErrorMessage,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("shared_patient_dismiss_error_btn_${module.tagSuffix}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Cerrar aviso",
                                    tint = SharedErrorText,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = onOpenRegisterPatient,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SharedPrimaryBlue,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("shared_btn_register_patient_${module.tagSuffix}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PersonAdd,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Nuevo paciente",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenSwitchPatient,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, SharedCardBorder),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("shared_btn_switch_patient_${module.tagSuffix}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SwapHoriz,
                            contentDescription = null,
                            tint = SharedCardNavy,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Cambiar paciente",
                            color = SharedCardNavy,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        return
    }

    val cardHorizontalPadding = if (isCompactCalc) 12.dp else 16.dp
    val cardVerticalPadding = if (isCompactCalc) 9.dp else 14.dp
    val cardSectionSpacing = if (isCompactCalc) 7.dp else 10.dp
    val fieldHorizontalPadding = if (isCompactCalc) 10.dp else 12.dp
    val fieldVerticalPadding = if (isCompactCalc) 6.dp else 10.dp
    val ageFieldVerticalPadding = if (isCompactCalc) 6.dp else 8.dp

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag(rootTag),
        shape = RoundedCornerShape(if (isCompactCalc) 18.dp else 22.dp),
        color = Color.White,
        border = BorderStroke(1.dp, SharedCardBorder),
        shadowElevation = 0.5.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = cardHorizontalPadding, vertical = cardVerticalPadding),
            verticalArrangement = Arrangement.spacedBy(cardSectionSpacing)
        ) {
            // Encabezado unificado
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = "Identificación del paciente",
                        tint = SharedPrimaryBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "IDENTIFICACIÓN DEL PACIENTE",
                        color = SharedCardNavy,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.4.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(
                            if (module == SharedPatientCardModule.EDI) {
                                "patient_identification_header"
                            } else {
                                "shared_patient_header_${module.tagSuffix}"
                            }
                        )
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(50),
                    color = badgeBg,
                    border = BorderStroke(1.dp, badgeBorder),
                    modifier = Modifier.testTag("shared_patient_status_badge_${module.tagSuffix}")
                ) {
                    Text(
                        text = badgeLabel,
                        color = badgeText,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Fila 1: NOMBRES Y APELLIDOS (~65 %) | DNI (~35 %)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .testTag("shared_patient_identity_row_${module.tagSuffix}"),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier
                        .weight(0.65f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .testTag(nameContainerTag),
                    shape = RoundedCornerShape(14.dp),
                    color = SharedFieldBg,
                    border = BorderStroke(1.dp, SharedFieldBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = fieldHorizontalPadding, vertical = fieldVerticalPadding),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "NOMBRES Y APELLIDOS",
                            color = SharedLabelText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.2.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = "Nombres y apellidos del paciente",
                                tint = Color(0xFF94A3B8),
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = effectiveDisplayName,
                                color = if (isNameMissing) SharedMutedText else SharedCardNavy,
                                fontSize = 13.sp,
                                fontWeight = if (isNameMissing) FontWeight.SemiBold else FontWeight.ExtraBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag(nameValueTag)
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .weight(0.35f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .testTag(dniContainerTag),
                    shape = RoundedCornerShape(14.dp),
                    color = SharedFieldBg,
                    border = BorderStroke(1.dp, SharedFieldBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = fieldHorizontalPadding, vertical = fieldVerticalPadding),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "DNI",
                            color = SharedLabelText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.2.sp,
                            maxLines = 1
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Badge,
                                contentDescription = "DNI del paciente",
                                tint = Color(0xFF94A3B8),
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = effectiveDisplayDni,
                                color = if (isDniMissing) SharedMutedText else SharedCardNavy,
                                fontSize = 13.sp,
                                fontWeight = if (isDniMissing) FontWeight.SemiBold else FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag(dniValueTag)
                            )
                        }
                    }
                }
            }

            // Fila 2: Edad Cronológica | Edad Corregida (siempre calculadas, solo lectura)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag(cronoCardTag),
                    shape = RoundedCornerShape(16.dp),
                    color = SharedFieldBg,
                    border = BorderStroke(1.dp, SharedFieldBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = fieldHorizontalPadding, vertical = ageFieldVerticalPadding),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "EDAD CRONOLÓGICA",
                            color = SharedLabelText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CalendarToday,
                                contentDescription = "Edad cronológica",
                                tint = Color(0xFF94A3B8),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = displaySnapshot.chronologicalAgeText,
                                color = SharedCardNavy,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = if (isCompactCalc) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag(cronoValueTag)
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag(correctedCardTag),
                    shape = RoundedCornerShape(14.dp),
                    color = SharedFieldBg,
                    border = BorderStroke(1.dp, SharedFieldBorder)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = fieldHorizontalPadding, vertical = ageFieldVerticalPadding),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "EDAD CORREGIDA",
                            color = SharedLabelText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Schedule,
                                contentDescription = "Edad corregida",
                                tint = Color(0xFF94A3B8),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = displaySnapshot.correctedAgeText,
                                color = SharedCardNavy,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = if (isCompactCalc) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag(correctedValueTag)
                            )
                        }
                        val gaSubtext = displaySnapshot.correctedAgeSubtext
                        if (!gaSubtext.isNullOrBlank()) {
                            Text(
                                text = gaSubtext,
                                color = if (state.ediHasGestationalContradiction) SharedErrorText else SharedMutedText,
                                fontSize = 9.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag(
                                    if (module == SharedPatientCardModule.EDI) {
                                        "edi_summary_ga_status_text"
                                    } else {
                                        "shared_patient_ga_status_${module.tagSuffix}"
                                    }
                                )
                            )
                        }
                    }
                }
            }

            // Línea demográfica compacta de solo lectura (solo Calculadora con paciente maestro activo)
            val compactDemographics = displaySnapshot.compactDemographicSummaryLine
            if (!isReadOnlyHistorical &&
                module == SharedPatientCardModule.CALCULADORA &&
                activeMaster != null &&
                !compactDemographics.isNullOrBlank()
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = SharedFieldBg,
                    border = BorderStroke(1.dp, SharedFieldBorder)
                ) {
                    Text(
                        text = compactDemographics,
                        color = SharedMutedText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 14.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                            .testTag("calculadora_active_patient_demographics_summary")
                    )
                }
            }

            // Fila adicional de fechas del snapshot histórico en Huanca (modo consulta)
            if (isReadOnlyHistorical &&
                module == SharedPatientCardModule.HUANCA &&
                displaySnapshot.historicalBirthDate != null &&
                displaySnapshot.historicalEvaluationDate != null
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("huanca_historical_dates_row"),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = SharedFieldBg,
                        border = BorderStroke(1.dp, SharedFieldBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "FECHA DE NACIMIENTO",
                                color = SharedLabelText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = displaySnapshot.historicalBirthDate,
                                color = SharedCardNavy,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("huanca_historical_birth_date_value")
                            )
                        }
                    }
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                        color = SharedFieldBg,
                        border = BorderStroke(1.dp, SharedFieldBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "FECHA DE EVALUACIÓN",
                                color = SharedLabelText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = displaySnapshot.historicalEvaluationDate,
                                color = SharedCardNavy,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag("huanca_historical_eval_date_value")
                            )
                        }
                    }
                }
            }

            // Aviso discreto si el snapshot histórico difiere del perfil actual del paciente activo
            if (isReadOnlyHistorical && displaySnapshot.differsFromCurrentActiveProfile) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shared_historical_snapshot_divergence_notice"),
                    shape = RoundedCornerShape(12.dp),
                    color = SharedWarningBg,
                    border = BorderStroke(1.dp, SharedWarningBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = "Aviso de snapshot histórico",
                            tint = SharedWarningText,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Se muestran los datos guardados originalmente en esta evaluación finalizada (difieren del perfil actual del paciente).",
                            color = SharedWarningText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 15.sp
                        )
                    }
                }
            }

            // Aviso discreto para ficha histórica con nombre combinado sin confirmar separación
            if (!isReadOnlyHistorical &&
                activeMaster != null &&
                activeMaster.nameStructureMode == PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shared_legacy_combined_name_badge"),
                    shape = RoundedCornerShape(12.dp),
                    color = SharedWarningBg,
                    border = BorderStroke(1.dp, SharedWarningBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = "Nombre histórico combinado",
                            tint = SharedWarningText,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Nombre histórico conservado literalmente. Puede confirmar nombres y apellidos por separado al editar.",
                            color = SharedWarningText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 15.sp
                        )
                    }
                }
            }

            // Mensaje de error o conflicto sanitizado (jamás expone DNI en claro)
            val errMsg = state.sharedPatientLastErrorOrConflictMessage
            if (!errMsg.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shared_patient_card_error_banner_${module.tagSuffix}"),
                    shape = RoundedCornerShape(12.dp),
                    color = SharedErrorBg,
                    border = BorderStroke(1.dp, SharedErrorBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = "Aviso de identificación",
                            tint = SharedErrorText,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = errMsg,
                            color = SharedErrorText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissErrorMessage,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("shared_patient_dismiss_error_btn_${module.tagSuffix}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Cerrar aviso",
                                tint = SharedErrorText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Indicador real de sincronización/autoguardado de la ficha maestra (jamás muestra Guardado antes del COMMIT)
            if (!isReadOnlyHistorical &&
                activeMaster != null &&
                state.patientMasterSaveIndicatorState != AutosaveUiIndicatorState.IDLE
            ) {
                val (saveLabel, saveBg, saveTextCol, saveBorder) = when (state.patientMasterSaveIndicatorState) {
                    AutosaveUiIndicatorState.SAVING -> QuadStyle(
                        label = state.patientMasterSaveStatusMessage ?: "Guardando…",
                        bg = SharedBlueSoftBg,
                        text = SharedPrimaryBlue,
                        border = SharedBlueSoftBorder
                    )
                    AutosaveUiIndicatorState.SAVED -> QuadStyle(
                        label = state.patientMasterSaveStatusMessage ?: "Guardado",
                        bg = SharedSuccessBg,
                        text = SharedSuccessText,
                        border = SharedSuccessBorder
                    )
                    AutosaveUiIndicatorState.PENDING_CHANGES -> QuadStyle(
                        label = state.patientMasterSaveStatusMessage ?: "Cambios pendientes",
                        bg = SharedWarningBg,
                        text = SharedWarningText,
                        border = SharedWarningBorder
                    )
                    AutosaveUiIndicatorState.ERROR -> QuadStyle(
                        label = "Error: ${state.patientMasterSaveStatusMessage ?: "No se pudo guardar"}",
                        bg = SharedErrorBg,
                        text = SharedErrorText,
                        border = SharedErrorBorder
                    )
                    AutosaveUiIndicatorState.IDLE -> QuadStyle("", SharedFieldBg, SharedMutedText, SharedFieldBorder)
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = saveBg,
                    border = BorderStroke(1.dp, saveBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = saveLabel,
                            color = saveTextCol,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("shared_patient_master_save_status_${module.tagSuffix}")
                        )
                        if (state.patientMasterSaveIndicatorState == AutosaveUiIndicatorState.ERROR) {
                            Spacer(modifier = Modifier.width(8.dp))
                            TextButton(
                                onClick = onRetryPatientMasterSave,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("shared_patient_master_retry_btn_${module.tagSuffix}")
                            ) {
                                Text(
                                    text = "Reintentar",
                                    color = SharedErrorText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }

            // Barra de acciones compartidas (oculta en modo consulta histórica de solo lectura)
            if (!isReadOnlyHistorical) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (activeMaster == null) {
                        Button(
                            onClick = onOpenRegisterPatient,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SharedPrimaryBlue,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("shared_btn_register_patient_${module.tagSuffix}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PersonAdd,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Nuevo paciente",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenSwitchPatient,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, SharedCardBorder),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("shared_btn_switch_patient_${module.tagSuffix}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SwapHoriz,
                                contentDescription = null,
                                tint = SharedCardNavy,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Cambiar paciente",
                                color = SharedCardNavy,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Button(
                            onClick = onOpenEditPatient,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SharedCardNavy,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(0.9f)
                                .heightIn(min = 48.dp)
                                .testTag("shared_btn_edit_patient_${module.tagSuffix}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Editar",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenSwitchPatient,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, SharedCardBorder),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1.25f)
                                .heightIn(min = 48.dp)
                                .testTag("shared_btn_switch_patient_${module.tagSuffix}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SwapHoriz,
                                contentDescription = null,
                                tint = SharedCardNavy,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Cambiar paciente",
                                color = SharedCardNavy,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onOpenRegisterPatient,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, SharedBlueSoftBorder),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier
                                .weight(1.15f)
                                .heightIn(min = 48.dp)
                                .testTag("shared_btn_new_patient_${module.tagSuffix}")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.PersonAdd,
                                contentDescription = null,
                                tint = SharedPrimaryBlue,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Nuevo paciente",
                                color = SharedPrimaryBlue,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class QuadStyle(
    val label: String,
    val bg: Color,
    val text: Color,
    val border: Color
)

/**
 * ROOM v4 — LOTE 4:
 * Formulario único compartido para registrar un paciente nuevo o editar la ficha maestra activa.
 *
 * - Captura nombres, apellidos, DNI opcional de 8 dígitos (preservando ceros iniciales),
 *   fecha de nacimiento, sexo biológico, prematuridad y edad gestacional.
 * - Calcula y muestra edad cronológica y edad corregida en solo lectura.
 * - Conserva nombres históricos `LEGACY_COMBINED_UNCONFIRMED` sin dividirlos automáticamente,
 *   ofreciendo confirmación explícita para separarlos en nombres y apellidos.
 * - Confirma el cierre únicamente después de que la operación transaccional en Room v4 concluya.
 */
@Composable
fun SharedPatientIdentificationSheet(
    mode: SharedPatientFormMode,
    state: CredEdiUiState,
    onDismiss: () -> Unit,
    onCreatePatient: suspend (CreatePatientMasterRequest) -> SharedPatientUiOperationResult,
    onUpdatePatientGeneralData: suspend (DemographicChangeProposal) -> SharedPatientUiOperationResult,
    onRegisterPosteriorDni: suspend (String) -> SharedPatientUiOperationResult,
    onRequestOpenDniResolution: () -> Unit,
    onRequestSwitchToConflictingPatient: suspend (String) -> SharedPatientUiOperationResult,
    onScheduleOrdinaryEditAutosave: (DemographicChangeProposal) -> Unit = {},
    onFlushPendingSaveBeforeClose: suspend () -> SharedPatientUiOperationResult = {
        SharedPatientUiOperationResult.ClearedToNoActivePatient("Sin cambios pendientes")
    },
    onDiscardPendingSave: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val activeMaster = state.activePatientMaster
    val isEditMode = mode == SharedPatientFormMode.EDIT && activeMaster != null

    val initialIsLegacyCombined = isEditMode &&
        activeMaster?.nameStructureMode == PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED
    val existingDniRegistered = isEditMode && activeMaster?.dni?.isNotBlank() == true

    var confirmSeparateLegacyNames by remember(mode, activeMaster?.patientSubjectUuid) {
        mutableStateOf(!initialIsLegacyCombined)
    }
    var legacyCombinedName by remember(mode, activeMaster?.patientSubjectUuid) {
        mutableStateOf(if (isEditMode) activeMaster?.legacyCombinedFullName.orEmpty() else "")
    }
    var firstNames by remember(mode, activeMaster?.patientSubjectUuid) {
        mutableStateOf(if (isEditMode) activeMaster?.firstNames.orEmpty() else "")
    }
    var lastNames by remember(mode, activeMaster?.patientSubjectUuid) {
        mutableStateOf(if (isEditMode) activeMaster?.lastNames.orEmpty() else "")
    }
    var dni by remember(mode, activeMaster?.patientSubjectUuid) {
        mutableStateOf(if (isEditMode) activeMaster?.dni.orEmpty() else "")
    }
    var fechaNacimiento by remember(mode, activeMaster?.patientSubjectUuid) {
        mutableStateOf(
            when {
                isEditMode -> activeMaster?.fechaNacimiento.orEmpty()
                activeMaster != null -> ""
                else -> state.fechaNacimiento
            }
        )
    }
    var sexo by remember(mode, activeMaster?.patientSubjectUuid) {
        mutableStateOf(
            if (isEditMode) {
                activeMaster?.sexo ?: state.sexo
            } else {
                state.sexo
            }
        )
    }
    var esPrematuro by remember(mode, activeMaster?.patientSubjectUuid) {
        mutableStateOf(
            when {
                isEditMode -> activeMaster?.esPrematuro ?: false
                activeMaster != null -> false
                else -> state.esPrematuro
            }
        )
    }
    var egRegistered by remember(mode, activeMaster?.patientSubjectUuid) {
        mutableStateOf(
            when {
                isEditMode -> activeMaster?.ediEgRegistrada ?: (activeMaster?.egSemanas != null)
                activeMaster != null -> false
                else -> state.ediEgRegistrada || state.esPrematuro
            }
        )
    }
    var egSemanasInput by remember(mode, activeMaster?.patientSubjectUuid) {
        val initialWeeks = when {
            isEditMode -> activeMaster?.egSemanas ?: if (activeMaster?.esPrematuro == true) 32 else 39
            activeMaster != null -> 39
            else -> if (state.esPrematuro) state.egSemanas.coerceIn(20, 36) else 39
        }
        mutableStateOf(initialWeeks.toString())
    }
    var egDiasInput by remember(mode, activeMaster?.patientSubjectUuid) {
        val initialDays = when {
            isEditMode -> activeMaster?.egDias ?: 0
            activeMaster != null -> 0
            else -> state.egDias
        }
        mutableStateOf(initialDays.toString())
    }

    var isSubmitting by remember { mutableStateOf(false) }
    var inlineError by remember { mutableStateOf<String?>(null) }
    var conflictingSubjectUuid by remember { mutableStateOf<String?>(null) }
    var closeBlockedBySaveError by remember { mutableStateOf(false) }

    fun buildCurrentOrdinaryEditProposal(): DemographicChangeProposal? {
        if (!isEditMode) return null
        if (initialIsLegacyCombined && confirmSeparateLegacyNames) {
            return null
        }
        val parsedEgWeeks = egSemanasInput.toIntOrNull()
        val parsedEgDays = egDiasInput.toIntOrNull() ?: 0
        if (esPrematuro && (parsedEgWeeks == null || parsedEgWeeks !in 20..36 || parsedEgDays !in 0..6)) {
            return null
        }
        val maturityCondition = if (esPrematuro) {
            EdiBirthMaturityCondition.CONFIRMED_PRETERM
        } else {
            EdiBirthMaturityCondition.CONFIRMED_TERM
        }
        val useLegacyMode = initialIsLegacyCombined && !confirmSeparateLegacyNames
        return DemographicChangeProposal(
            firstNames = if (useLegacyMode) "" else firstNames.trim(),
            lastNames = if (useLegacyMode) "" else lastNames.trim(),
            nameStructureMode = if (useLegacyMode) {
                PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED
            } else {
                PatientNameStructureMode.STRUCTURED_SEPARATE
            },
            legacyCombinedFullName = if (useLegacyMode) {
                legacyCombinedName.trim()
            } else {
                ""
            },
            fechaNacimiento = fechaNacimiento.trim(),
            sexo = sexo,
            esPrematuro = esPrematuro,
            egSemanas = if (esPrematuro) (parsedEgWeeks ?: 32) else 39,
            egDias = if (esPrematuro) parsedEgDays else 0,
            ediBirthMaturityCondition = maturityCondition,
            ediEgRegistrada = esPrematuro && parsedEgWeeks != null
        )
    }

    fun triggerOrdinaryEditAutosaveIfEligible() {
        if (!isEditMode) return
        closeBlockedBySaveError = false
        val proposal = buildCurrentOrdinaryEditProposal() ?: return
        onScheduleOrdinaryEditAutosave(proposal)
    }

    fun handleRequestCloseSheet() {
        if (isSubmitting) return
        if (!isEditMode) {
            onDismiss()
            return
        }
        val hasPendingOrFailedSave = state.pendingPatientMasterProposal != null ||
            state.patientMasterSaveIndicatorState == AutosaveUiIndicatorState.SAVING ||
            state.patientMasterSaveIndicatorState == AutosaveUiIndicatorState.PENDING_CHANGES ||
            state.patientMasterSaveIndicatorState == AutosaveUiIndicatorState.ERROR
        if (!hasPendingOrFailedSave) {
            onDismiss()
            return
        }
        scope.launch {
            isSubmitting = true
            val res = onFlushPendingSaveBeforeClose()
            isSubmitting = false
            when (res) {
                is SharedPatientUiOperationResult.Success,
                is SharedPatientUiOperationResult.RequiresDemographicConfirmation,
                is SharedPatientUiOperationResult.ClearedToNoActivePatient -> {
                    closeBlockedBySaveError = false
                    onDismiss()
                }
                is SharedPatientUiOperationResult.ValidationError -> {
                    closeBlockedBySaveError = true
                    inlineError = res.reason
                }
                is SharedPatientUiOperationResult.Failure -> {
                    closeBlockedBySaveError = true
                    inlineError = res.reason
                }
                is SharedPatientUiOperationResult.ConflictDniAssignedToAnotherPatient -> {
                    closeBlockedBySaveError = true
                    inlineError = res.message
                }
                is SharedPatientUiOperationResult.RepositoryNotConfigured -> {
                    closeBlockedBySaveError = true
                    inlineError = res.reason
                }
                is SharedPatientUiOperationResult.RequiresSwitchConfirmation -> {
                    closeBlockedBySaveError = false
                    onDismiss()
                }
            }
        }
    }

    // Cálculo en vivo de edad cronológica y edad corregida en estricta solo lectura
    val previewAgeComputation: Pair<String, String> = remember(fechaNacimiento, state.fechaEvaluacion, esPrematuro, egRegistered, egSemanasInput, egDiasInput) {
        val parsedBirth = ClinicalAgeCalculator.parseDate(fechaNacimiento)
        val parsedEval = ClinicalAgeCalculator.parseDate(state.fechaEvaluacion)
        val birthLocal = parsedBirth?.let { java.time.LocalDate.of(it.year, it.month, it.day) }
        val evalLocal = parsedEval?.let { java.time.LocalDate.of(it.year, it.month, it.day) }
        if (birthLocal == null || evalLocal == null || birthLocal.isAfter(evalLocal)) {
            "Sin fecha válida" to "No aplica"
        } else {
            val weeks = egSemanasInput.toIntOrNull()?.coerceIn(20, 44) ?: 32
            val days = egDiasInput.toIntOrNull()?.coerceIn(0, 6) ?: 0
            val age = ClinicalAgeCalculator.calculateAges(
                fechaNacimiento = fechaNacimiento,
                fechaEvaluacion = state.fechaEvaluacion,
                esPrematuro = esPrematuro,
                egSemanas = weeks,
                egDias = days
            )
            val crono = age.edadCronologicaAMD
            val corr = when {
                esPrematuro && !egRegistered -> "Pendiente de EG"
                age.aplicaEdadCorregida -> age.edadCorregidaAMD
                else -> "No aplica"
            }
            crono to corr
        }
    }

    Dialog(
        onDismissRequest = { handleRequestCloseSheet() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .testTag("shared_patient_identification_sheet"),
            shape = RoundedCornerShape(24.dp),
            color = Color.White,
            shadowElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Encabezado del formulario
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isEditMode) "Editar ficha del paciente" else "Nuevo paciente",
                            color = SharedCardNavy,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.testTag("shared_sheet_title")
                        )
                        Text(
                            text = "Identificación compartida para Calculadora, EDI y Huanca Test",
                            color = SharedMutedText,
                            fontSize = 11.5.sp
                        )
                    }
                    if (isEditMode && state.patientMasterSaveIndicatorState != AutosaveUiIndicatorState.IDLE) {
                        val (badgeLabel, badgeBg, badgeTextCol, badgeBorder) = when (state.patientMasterSaveIndicatorState) {
                            AutosaveUiIndicatorState.SAVING -> QuadStyle("Guardando…", SharedBlueSoftBg, SharedPrimaryBlue, SharedBlueSoftBorder)
                            AutosaveUiIndicatorState.SAVED -> QuadStyle("Guardado", SharedSuccessBg, SharedSuccessText, SharedSuccessBorder)
                            AutosaveUiIndicatorState.PENDING_CHANGES -> QuadStyle("Pendiente", SharedWarningBg, SharedWarningText, SharedWarningBorder)
                            AutosaveUiIndicatorState.ERROR -> QuadStyle("Error", SharedErrorBg, SharedErrorText, SharedErrorBorder)
                            AutosaveUiIndicatorState.IDLE -> QuadStyle("", SharedFieldBg, SharedMutedText, SharedFieldBorder)
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = badgeBg,
                            border = BorderStroke(1.dp, badgeBorder),
                            modifier = Modifier
                                .padding(horizontal = 6.dp)
                                .testTag("shared_sheet_autosave_status_badge")
                        ) {
                            Text(
                                text = badgeLabel,
                                color = badgeTextCol,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = { handleRequestCloseSheet() },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("shared_sheet_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Cerrar formulario de paciente",
                            tint = SharedMutedText
                        )
                    }
                }

                HorizontalDivider(color = SharedCardBorder)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Sección especial para nombre histórico compuesto sin confirmar separación
                    if (initialIsLegacyCombined && activeMaster != null) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shared_sheet_legacy_name_section"),
                            shape = RoundedCornerShape(14.dp),
                            color = SharedWarningBg,
                            border = BorderStroke(1.dp, SharedWarningBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Nombre histórico registrado (sin división automática):",
                                    color = SharedWarningText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = activeMaster.legacyCombinedFullName,
                                    color = SharedCardNavy,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.testTag("shared_sheet_legacy_literal_name")
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Confirmar nombres y apellidos separados",
                                        color = SharedCardNavy,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = confirmSeparateLegacyNames,
                                        onCheckedChange = { checked ->
                                            confirmSeparateLegacyNames = checked
                                            inlineError = null
                                        },
                                        modifier = Modifier.testTag("shared_sheet_confirm_split_legacy_name_toggle")
                                    )
                                }
                            }
                        }
                    }

                    // Campos de nombres y apellidos (o campo literal si es histórico sin separar)
                    if (initialIsLegacyCombined && !confirmSeparateLegacyNames) {
                        OutlinedTextField(
                            value = legacyCombinedName,
                            onValueChange = { raw ->
                                legacyCombinedName = raw.replace("\r", " ").replace("\n", " ")
                                inlineError = null
                                triggerOrdinaryEditAutosaveIfEligible()
                            },
                            label = { Text("Nombre histórico completo") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shared_sheet_legacy_combined_input")
                        )
                    } else {
                        OutlinedTextField(
                            value = firstNames,
                            onValueChange = { raw ->
                                firstNames = raw.replace("\r", " ").replace("\n", " ")
                                inlineError = null
                                triggerOrdinaryEditAutosaveIfEligible()
                            },
                            label = { Text("Nombres") },
                            placeholder = { Text("Ej. Mateo Sebastián") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shared_sheet_first_names_input")
                        )

                        OutlinedTextField(
                            value = lastNames,
                            onValueChange = { raw ->
                                lastNames = raw.replace("\r", " ").replace("\n", " ")
                                inlineError = null
                                triggerOrdinaryEditAutosaveIfEligible()
                            },
                            label = { Text("Apellidos") },
                            placeholder = { Text("Ej. Paredes Quispe") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shared_sheet_last_names_input")
                        )
                    }

                    // DNI peruano de 8 dígitos (opcional al crear, ceros iniciales preservados)
                    if (existingDniRegistered && activeMaster != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = SharedFieldBg,
                            border = BorderStroke(1.dp, SharedFieldBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "DNI REGISTRADO (PROTEGIDO)",
                                        color = SharedLabelText,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = activeMaster.dni,
                                        color = SharedCardNavy,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.testTag("shared_sheet_existing_dni_readonly")
                                    )
                                }
                                OutlinedButton(
                                    onClick = onRequestOpenDniResolution,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("shared_sheet_manage_dni_btn")
                                ) {
                                    Text(
                                        text = "Corregir / cambiar DNI",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    } else {
                        OutlinedTextField(
                            value = dni,
                            onValueChange = { raw ->
                                dni = raw.filter { it.isDigit() }.take(8)
                                inlineError = null
                                conflictingSubjectUuid = null
                            },
                            label = {
                                Text(
                                    if (isEditMode) "Registrar DNI por primera vez (opcional, 8 dígitos)"
                                    else "DNI peruano (opcional, 8 dígitos)"
                                )
                            },
                            placeholder = { Text("Ej. 00451234") },
                            supportingText = {
                                when {
                                    dni.isNotEmpty() && dni.length < 8 -> Text(
                                        text = "DNI en ingreso: ${dni.length}/8 dígitos (se preservan ceros iniciales).",
                                        color = SharedWarningText,
                                        modifier = Modifier.testTag("shared_sheet_dni_partial_hint")
                                    )
                                    else -> Text(
                                        text = "Puede quedar vacío inicialmente; conserva ceros iniciales."
                                    )
                                }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shared_sheet_dni_input")
                        )
                    }

                    // Fecha de nacimiento
                    OutlinedTextField(
                        value = fechaNacimiento,
                        onValueChange = { raw ->
                            val trimmed = raw.take(10)
                            fechaNacimiento = if (trimmed.length == 8 && trimmed.all { it.isDigit() }) {
                                "${trimmed.substring(0, 2)}/${trimmed.substring(2, 4)}/${trimmed.substring(4, 8)}"
                            } else {
                                trimmed
                            }
                            inlineError = null
                            triggerOrdinaryEditAutosaveIfEligible()
                        },
                        label = { Text("Fecha de nacimiento (dd/MM/yyyy)") },
                        placeholder = { Text("Ej. 15/04/2025") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shared_sheet_birth_date_input")
                    )

                    // Sexo biológico
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "SEXO BIOLÓGICO",
                            color = SharedLabelText,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val isNino = sexo == SexoBiologico.NINO
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        sexo = SexoBiologico.NINO
                                        inlineError = null
                                        triggerOrdinaryEditAutosaveIfEligible()
                                    }
                                    .testTag("shared_sheet_sexo_nino"),
                                shape = RoundedCornerShape(14.dp),
                                color = if (isNino) SharedCardNavy else SharedFieldBg,
                                border = BorderStroke(1.dp, if (isNino) SharedCardNavy else SharedFieldBorder)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "♂ Niño",
                                        color = if (isNino) Color.White else SharedCardNavy,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        sexo = SexoBiologico.NINA
                                        inlineError = null
                                        triggerOrdinaryEditAutosaveIfEligible()
                                    }
                                    .testTag("shared_sheet_sexo_nina"),
                                shape = RoundedCornerShape(14.dp),
                                color = if (!isNino) SharedCardNavy else SharedFieldBg,
                                border = BorderStroke(1.dp, if (!isNino) SharedCardNavy else SharedFieldBorder)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "♀ Niña",
                                        color = if (!isNino) Color.White else SharedCardNavy,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    // Antecedente de prematuridad + Edad gestacional
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = SharedFieldBg,
                        border = BorderStroke(1.dp, SharedFieldBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Antecedente de prematuridad (< 37 sem)",
                                        color = SharedCardNavy,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (esPrematuro) "Prematuro: requiere edad gestacional" else "Nacido a término",
                                        color = SharedMutedText,
                                        fontSize = 11.sp
                                    )
                                }
                                Switch(
                                    checked = esPrematuro,
                                    onCheckedChange = { checked ->
                                        esPrematuro = checked
                                        if (checked) {
                                            egRegistered = true
                                            val curW = egSemanasInput.toIntOrNull()
                                            if (curW == null || curW >= 37) {
                                                egSemanasInput = "32"
                                            }
                                        } else {
                                            egRegistered = false
                                        }
                                        inlineError = null
                                        triggerOrdinaryEditAutosaveIfEligible()
                                    },
                                    modifier = Modifier.testTag("shared_sheet_prematuro_switch")
                                )
                            }

                            if (esPrematuro) {
                                val currentWeeks = (egSemanasInput.toIntOrNull() ?: GESTATIONAL_AGE_DEFAULT_PRETERM_WEEKS)
                                    .coerceIn(GESTATIONAL_AGE_MIN_WEEKS, GESTATIONAL_AGE_MAX_WEEKS)
                                GestationalAgeWeeksSlider(
                                    weeks = currentWeeks,
                                    onWeeksChange = { newWeeks ->
                                        egSemanasInput = newWeeks.toString()
                                        egDiasInput = "0"
                                        egRegistered = true
                                        inlineError = null
                                        triggerOrdinaryEditAutosaveIfEligible()
                                    },
                                    enabled = true,
                                    tagPrefix = "shared_sheet"
                                )
                            }
                        }
                    }

                    // Vista previa calculada automáticamente (solo lectura, no editable)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shared_sheet_readonly_ages_card"),
                        shape = RoundedCornerShape(14.dp),
                        color = SharedBlueSoftBg,
                        border = BorderStroke(1.dp, SharedBlueSoftBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "EDAD CRONOLÓGICA (AUTO)",
                                    color = SharedLabelText,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = previewAgeComputation.first,
                                    color = SharedCardNavy,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.testTag("shared_sheet_readonly_crono_age")
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "EDAD CORREGIDA (AUTO)",
                                    color = SharedLabelText,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    text = previewAgeComputation.second,
                                    color = SharedCardNavy,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.testTag("shared_sheet_readonly_corrected_age")
                                )
                            }
                        }
                    }

                    // Error inline sanitizado o decisión explícita si falla el guardado al cerrar
                    val effectiveBannerError = inlineError ?: if (isEditMode && state.patientMasterSaveIndicatorState == AutosaveUiIndicatorState.ERROR) {
                        state.patientMasterSaveStatusMessage
                    } else {
                        null
                    }
                    if (!effectiveBannerError.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shared_sheet_error_banner"),
                            shape = RoundedCornerShape(12.dp),
                            color = SharedErrorBg,
                            border = BorderStroke(1.dp, SharedErrorBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = effectiveBannerError,
                                    color = SharedErrorText,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 16.sp
                                )
                                val conflictUuid = conflictingSubjectUuid
                                if (conflictUuid != null) {
                                    OutlinedButton(
                                        onClick = {
                                            if (!isSubmitting) {
                                                scope.launch {
                                                    isSubmitting = true
                                                    val switchRes = onRequestSwitchToConflictingPatient(conflictUuid)
                                                    isSubmitting = false
                                                    when (switchRes) {
                                                        is SharedPatientUiOperationResult.Success,
                                                        is SharedPatientUiOperationResult.RequiresSwitchConfirmation -> onDismiss()
                                                        is SharedPatientUiOperationResult.ValidationError -> inlineError = switchRes.reason
                                                        is SharedPatientUiOperationResult.Failure -> inlineError = switchRes.reason
                                                        else -> {}
                                                    }
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("shared_sheet_switch_to_conflicting_patient_btn")
                                    ) {
                                        Text(
                                            text = "Seleccionar paciente existente con ese DNI",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                if (isEditMode && (closeBlockedBySaveError || state.patientMasterSaveIndicatorState == AutosaveUiIndicatorState.ERROR)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("shared_sheet_close_error_decision_box"),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = {
                                                if (!isSubmitting) {
                                                    scope.launch {
                                                        isSubmitting = true
                                                        val retryRes = onFlushPendingSaveBeforeClose()
                                                        isSubmitting = false
                                                        if (retryRes is SharedPatientUiOperationResult.Success) {
                                                            inlineError = null
                                                            if (closeBlockedBySaveError) {
                                                                closeBlockedBySaveError = false
                                                                onDismiss()
                                                            }
                                                        } else if (retryRes is SharedPatientUiOperationResult.ValidationError) {
                                                            inlineError = retryRes.reason
                                                        } else if (retryRes is SharedPatientUiOperationResult.Failure) {
                                                            inlineError = retryRes.reason
                                                        }
                                                    }
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("shared_sheet_retry_save_btn")
                                        ) {
                                            Text(
                                                text = "Reintentar guardado",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                if (!isSubmitting) {
                                                    onDiscardPendingSave()
                                                    closeBlockedBySaveError = false
                                                    inlineError = null
                                                    onDismiss()
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, SharedErrorBorder),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("shared_sheet_discard_and_close_btn")
                                        ) {
                                            Text(
                                                text = "Descartar cambios y cerrar",
                                                color = SharedErrorText,
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = SharedCardBorder)

                // Botones inferiores
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            if (!isSubmitting) {
                                if (isEditMode) {
                                    onDiscardPendingSave()
                                }
                                onDismiss()
                            }
                        },
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("shared_sheet_cancel_btn")
                    ) {
                        Text(
                            text = "Cancelar",
                            color = SharedCardNavy,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Button(
                        onClick = {
                            if (isSubmitting) return@Button
                            inlineError = null
                            conflictingSubjectUuid = null

                            val parsedEgWeeks = (egSemanasInput.toIntOrNull() ?: GESTATIONAL_AGE_DEFAULT_PRETERM_WEEKS)
                                .coerceIn(GESTATIONAL_AGE_MIN_WEEKS, GESTATIONAL_AGE_MAX_WEEKS)
                            val parsedEgDays = 0
                            if (!existingDniRegistered && dni.isNotEmpty() && dni.length != 8) {
                                inlineError = "El DNI debe contener exactamente 8 dígitos numéricos o permanecer vacío."
                                return@Button
                            }

                            val maturityCondition = if (esPrematuro) {
                                EdiBirthMaturityCondition.CONFIRMED_PRETERM
                            } else {
                                EdiBirthMaturityCondition.CONFIRMED_TERM
                            }

                            scope.launch {
                                isSubmitting = true
                                val finalResult: SharedPatientUiOperationResult = if (!isEditMode) {
                                    onCreatePatient(
                                        CreatePatientMasterRequest(
                                            firstNames = firstNames.trim(),
                                            lastNames = lastNames.trim(),
                                            nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                                            dni = dni.trim(),
                                            fechaNacimiento = fechaNacimiento.trim(),
                                            sexo = sexo,
                                            esPrematuro = esPrematuro,
                                            egSemanas = if (esPrematuro) parsedEgWeeks else null,
                                            egDias = 0,
                                            ediBirthMaturityCondition = maturityCondition,
                                            ediEgRegistrada = esPrematuro,
                                            activateImmediately = true
                                        )
                                    )
                                } else {
                                    val useLegacyMode = initialIsLegacyCombined && !confirmSeparateLegacyNames
                                    val proposal = DemographicChangeProposal(
                                        firstNames = if (useLegacyMode) "" else firstNames.trim(),
                                        lastNames = if (useLegacyMode) "" else lastNames.trim(),
                                        nameStructureMode = if (useLegacyMode) {
                                            PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED
                                        } else {
                                            PatientNameStructureMode.STRUCTURED_SEPARATE
                                        },
                                        legacyCombinedFullName = if (useLegacyMode) {
                                            legacyCombinedName.trim()
                                        } else {
                                            ""
                                        },
                                        fechaNacimiento = fechaNacimiento.trim(),
                                        sexo = sexo,
                                        esPrematuro = esPrematuro,
                                        egSemanas = if (esPrematuro) parsedEgWeeks else 39,
                                        egDias = 0,
                                        ediBirthMaturityCondition = maturityCondition,
                                        ediEgRegistrada = esPrematuro
                                    )
                                    val updateRes = onUpdatePatientGeneralData(proposal)
                                    if (updateRes is SharedPatientUiOperationResult.Success &&
                                        !existingDniRegistered &&
                                        dni.trim().length == 8
                                    ) {
                                        onRegisterPosteriorDni(dni.trim())
                                    } else {
                                        updateRes
                                    }
                                }
                                isSubmitting = false

                                when (finalResult) {
                                    is SharedPatientUiOperationResult.Success,
                                    is SharedPatientUiOperationResult.RequiresDemographicConfirmation -> {
                                        onDismiss()
                                    }
                                    is SharedPatientUiOperationResult.ConflictDniAssignedToAnotherPatient -> {
                                        inlineError = finalResult.message
                                        conflictingSubjectUuid = finalResult.conflictingOwnerSubjectUuid
                                    }
                                    is SharedPatientUiOperationResult.ValidationError -> {
                                        inlineError = finalResult.reason
                                    }
                                    is SharedPatientUiOperationResult.RepositoryNotConfigured -> {
                                        inlineError = finalResult.reason
                                    }
                                    is SharedPatientUiOperationResult.Failure -> {
                                        inlineError = finalResult.reason
                                    }
                                    is SharedPatientUiOperationResult.RequiresSwitchConfirmation,
                                    is SharedPatientUiOperationResult.ClearedToNoActivePatient -> {
                                        onDismiss()
                                    }
                                }
                            }
                        },
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SharedPrimaryBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1.3f)
                            .heightIn(min = 48.dp)
                            .testTag("shared_sheet_save_btn")
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                        } else {
                            Text(
                                text = if (isEditMode) "Guardar cambios" else "Crear y activar paciente",
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * ROOM v4 — LOTE 4:
 * Selector seguro de pacientes registrados.
 * - Muestra únicamente DNI enmascarado (`••••XXXX`) o `Sin DNI`, nunca DNI completo en el listado.
 * - No marca al paciente destino como activo hasta recibir confirmación transaccional del ViewModel.
 * - Permite activar el modo cálculo rápido sin paciente activo (útil para Calculadora independiente).
 */
@Composable
fun SharedPatientSwitcherDialog(
    state: CredEdiUiState,
    onDismiss: () -> Unit,
    onOpenRegisterNewPatient: () -> Unit,
    onRequestSwitchPatient: suspend (String) -> SharedPatientUiOperationResult,
    onFindPatientByExactDni: suspend (String) -> PatientDniMatchResult,
    onClearActivePatientSelection: suspend () -> SharedPatientUiOperationResult
) {
    val scope = rememberCoroutineScope()
    var searchQuery by remember { mutableStateOf("") }
    var exactDniMatchSubjectUuid by remember { mutableStateOf<String?>(null) }
    var isSwitching by remember { mutableStateOf(false) }
    var dialogError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(searchQuery) {
        val digitsOnly = searchQuery.trim()
        if (digitsOnly.length == 8 && digitsOnly.all { it.isDigit() }) {
            val match = onFindPatientByExactDni(digitsOnly)
            exactDniMatchSubjectUuid = (match as? PatientDniMatchResult.Matched)?.patient?.patientSubjectUuid
        } else {
            exactDniMatchSubjectUuid = null
        }
    }

    val filteredPatients = remember(state.registeredPatientMasters, searchQuery, exactDniMatchSubjectUuid) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            state.registeredPatientMasters
        } else {
            val lower = q.lowercase()
            state.registeredPatientMasters.filter { patient ->
                patient.displayFullName.lowercase().contains(lower) ||
                    patient.fechaNacimiento.contains(q) ||
                    (exactDniMatchSubjectUuid != null && patient.patientSubjectUuid == exactDniMatchSubjectUuid) ||
                    (q.length <= 4 && q.all { it.isDigit() } && patient.maskedDniForList.endsWith(q))
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSwitching) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp)
                .testTag("shared_patient_switcher_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = Color.White,
            shadowElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Seleccionar o cambiar paciente",
                            color = SharedCardNavy,
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "${state.registeredPatientMasters.size} paciente(s) registrado(s)",
                            color = SharedMutedText,
                            fontSize = 11.5.sp
                        )
                    }
                    IconButton(
                        onClick = { if (!isSwitching) onDismiss() },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("shared_switcher_close_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Cerrar selector de pacientes",
                            tint = SharedMutedText
                        )
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        dialogError = null
                    },
                    label = { Text("Buscar por nombre o DNI exacto") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = "Buscar paciente"
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shared_switcher_search_input")
                )

                if (!dialogError.isNullOrBlank()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shared_switcher_error_banner"),
                        shape = RoundedCornerShape(12.dp),
                        color = SharedErrorBg,
                        border = BorderStroke(1.dp, SharedErrorBorder)
                    ) {
                        Text(
                            text = dialogError.orEmpty(),
                            color = SharedErrorText,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (filteredPatients.isEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = SharedFieldBg,
                            border = BorderStroke(1.dp, SharedFieldBorder)
                        ) {
                            Text(
                                text = "No se encontraron pacientes registrados con ese criterio.",
                                color = SharedMutedText,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    } else {
                        filteredPatients.forEach { patient ->
                            val isActive = state.activePatientMaster?.patientSubjectUuid == patient.patientSubjectUuid
                            val maskedDniLabel = patient.maskedDniForList.ifBlank { "Sin DNI" }
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable(enabled = !isSwitching) {
                                        scope.launch {
                                            isSwitching = true
                                            dialogError = null
                                            val res = onRequestSwitchPatient(patient.patientSubjectUuid)
                                            isSwitching = false
                                            when (res) {
                                                is SharedPatientUiOperationResult.Success,
                                                is SharedPatientUiOperationResult.RequiresSwitchConfirmation -> {
                                                    onDismiss()
                                                }
                                                is SharedPatientUiOperationResult.ValidationError -> {
                                                    dialogError = res.reason
                                                }
                                                is SharedPatientUiOperationResult.Failure -> {
                                                    dialogError = res.reason
                                                }
                                                is SharedPatientUiOperationResult.RepositoryNotConfigured -> {
                                                    dialogError = res.reason
                                                }
                                                else -> onDismiss()
                                            }
                                        }
                                    }
                                    .testTag("shared_switcher_item_${patient.patientSubjectUuid}"),
                                shape = RoundedCornerShape(16.dp),
                                color = if (isActive) SharedBlueSoftBg else SharedFieldBg,
                                border = BorderStroke(
                                    width = if (isActive) 1.5.dp else 1.dp,
                                    color = if (isActive) SharedPrimaryBlue else SharedFieldBorder
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = patient.displayFullName.ifBlank { "Paciente sin nombre" },
                                            color = SharedCardNavy,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "DNI: $maskedDniLabel · F. nac.: ${patient.fechaNacimiento.ifBlank { "—" }} · ${patient.sexo?.label ?: "Sin sexo"}",
                                            color = SharedMutedText,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.testTag("shared_switcher_item_subtitle_${patient.patientSubjectUuid}")
                                        )
                                    }
                                    if (isActive) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = SharedSuccessBg,
                                            border = BorderStroke(1.dp, SharedSuccessBorder)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.CheckCircle,
                                                    contentDescription = "Paciente activo",
                                                    tint = SharedSuccessText,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                                Text(
                                                    text = "Activo",
                                                    color = SharedSuccessText,
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = SharedCardBorder)

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            if (!isSwitching) {
                                onDismiss()
                                onOpenRegisterNewPatient()
                            }
                        },
                        enabled = !isSwitching,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SharedPrimaryBlue,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("shared_switcher_new_patient_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PersonAdd,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Nuevo paciente",
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (state.activePatientMaster != null) {
                        OutlinedButton(
                            onClick = {
                                if (!isSwitching) {
                                    scope.launch {
                                        isSwitching = true
                                        val res = onClearActivePatientSelection()
                                        isSwitching = false
                                        when (res) {
                                            is SharedPatientUiOperationResult.ClearedToNoActivePatient -> onDismiss()
                                            is SharedPatientUiOperationResult.Failure -> dialogError = res.reason
                                            is SharedPatientUiOperationResult.RepositoryNotConfigured -> dialogError = res.reason
                                            else -> onDismiss()
                                        }
                                    }
                                }
                            },
                            enabled = !isSwitching,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("shared_switcher_clear_active_btn")
                        ) {
                            Text(
                                text = "Modo cálculo rápido (sin paciente activo)",
                                color = SharedCardNavy,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * ROOM v4 — LOTE 4:
 * Diálogo de resguardo ante cambio de paciente A -> B cuando existen borradores
 * o cambios clínicos pendientes en EDI, Huanca Test o Antropometría.
 */
@Composable
fun SharedUnsavedSwitchGuardDialog(
    confirmation: PendingPatientSwitchConfirmation,
    onResolveDecision: suspend (PatientSwitchResolutionDecision) -> SharedPatientUiOperationResult
) {
    val scope = rememberCoroutineScope()
    var isProcessing by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = {
            if (!isProcessing) {
                scope.launch {
                    isProcessing = true
                    onResolveDecision(PatientSwitchResolutionDecision.CANCEL)
                    isProcessing = false
                }
            }
        },
        modifier = Modifier.testTag("shared_unsaved_switch_guard_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = "Cambios pendientes antes de cambiar paciente",
                tint = SharedWarningText
            )
        },
        title = {
            Text(
                text = "Cambios clínicos pendientes",
                color = SharedCardNavy,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.5.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Antes de cambiar de «${confirmation.currentPatientDisplayLabel}» a «${confirmation.targetPatientDisplayLabel}», se detectó trabajo clínico sin guardar:",
                    color = SharedCardNavy,
                    fontSize = 12.5.sp
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SharedWarningBg,
                    border = BorderStroke(1.dp, SharedWarningBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        confirmation.unsavedWork.summaryLines.forEach { line ->
                            Text(
                                text = "• $line",
                                color = SharedWarningText,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Text(
                    text = "El cambio de paciente solo se confirmará al concluir la acción seleccionada.",
                    color = SharedMutedText,
                    fontSize = 11.sp
                )
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (!isProcessing) {
                            scope.launch {
                                isProcessing = true
                                onResolveDecision(PatientSwitchResolutionDecision.SAVE_DRAFT_AND_SWITCH)
                                isProcessing = false
                            }
                        }
                    },
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SharedPrimaryBlue,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("shared_switch_guard_save_and_switch_btn")
                ) {
                    Text(
                        text = "Guardar borrador y cambiar",
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (!isProcessing) {
                            scope.launch {
                                isProcessing = true
                                onResolveDecision(PatientSwitchResolutionDecision.DISCARD_UNSAVED_AND_SWITCH)
                                isProcessing = false
                            }
                        }
                    },
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, SharedErrorBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("shared_switch_guard_discard_and_switch_btn")
                ) {
                    Text(
                        text = "Descartar cambios no guardados y cambiar",
                        color = SharedErrorText,
                        fontWeight = FontWeight.Bold
                    )
                }

                TextButton(
                    onClick = {
                        if (!isProcessing) {
                            scope.launch {
                                isProcessing = true
                                onResolveDecision(PatientSwitchResolutionDecision.CANCEL)
                                isProcessing = false
                            }
                        }
                    },
                    enabled = !isProcessing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("shared_switch_guard_cancel_btn")
                ) {
                    Text(
                        text = "Cancelar",
                        color = SharedCardNavy,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    )
}

/**
 * ROOM v4 — LOTE 4:
 * Diálogo unificado de resolución de DNI que diferencia expresamente:
 * 1) Registrar DNI por primera vez para el mismo paciente.
 * 2) Corregir un DNI digitado incorrectamente (con nota de auditoría obligatoria y conservando `patientSubjectUuid`).
 * 3) Seleccionar otro paciente existente que ya posee ese DNI (sin fusiones automáticas ni exposición de DNI completo en errores).
 */
@Composable
fun SharedDniChangeResolutionDialog(
    activeMaster: PatientMasterRecord?,
    registeredPatientMasters: List<PatientMasterRecord> = emptyList(),
    pendingPrompt: PatientIdentityDniChangePrompt?,
    onDismiss: () -> Unit,
    onRegisterPosteriorDni: suspend (String) -> SharedPatientUiOperationResult,
    onCorrectDniAudited: suspend (String, String) -> SharedPatientUiOperationResult,
    onFindPatientByExactDni: suspend (String) -> PatientDniMatchResult,
    onRequestSwitchToExistingPatient: suspend (String) -> SharedPatientUiOperationResult
) {
    val scope = rememberCoroutineScope()
    val currentDni = activeMaster?.dni?.trim().orEmpty().ifEmpty { pendingPrompt?.previousDni.orEmpty() }
    val isPosteriorRegistration = currentDni.isEmpty()

    var proposedDni by remember(pendingPrompt?.proposedDni, currentDni) {
        mutableStateOf(pendingPrompt?.proposedDni.orEmpty())
    }
    var auditNote by remember { mutableStateOf("") }
    var isProcessing by remember { mutableStateOf(false) }
    var dialogError by remember { mutableStateOf<String?>(null) }

    val localMatchingOwner = remember(proposedDni, currentDni, activeMaster?.patientSubjectUuid, registeredPatientMasters) {
        if (proposedDni.length == 8 && proposedDni != currentDni) {
            registeredPatientMasters.firstOrNull {
                it.dni.trim() == proposedDni && it.patientSubjectUuid != activeMaster?.patientSubjectUuid
            }
        } else {
            null
        }
    }

    var conflictingOwnerSubjectUuid by remember(proposedDni, localMatchingOwner?.patientSubjectUuid) {
        mutableStateOf(localMatchingOwner?.patientSubjectUuid)
    }
    var conflictingOwnerDisplayLabel by remember(proposedDni, localMatchingOwner?.displayFullName, pendingPrompt?.conflictingPatientLabel) {
        mutableStateOf(
            localMatchingOwner?.displayFullName?.ifBlank { "Paciente existente" }
                ?: pendingPrompt?.conflictingPatientLabel
        )
    }

    LaunchedEffect(proposedDni, localMatchingOwner?.patientSubjectUuid) {
        if (proposedDni.length == 8 && proposedDni != currentDni && localMatchingOwner == null) {
            val match = onFindPatientByExactDni(proposedDni)
            if (match is PatientDniMatchResult.Matched &&
                match.patient.patientSubjectUuid != activeMaster?.patientSubjectUuid
            ) {
                conflictingOwnerSubjectUuid = match.patient.patientSubjectUuid
                conflictingOwnerDisplayLabel = match.patient.displayFullName.ifBlank { "Paciente existente" }
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isProcessing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .testTag("shared_dni_change_resolution_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = Color.White,
            shadowElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Badge,
                        contentDescription = "Gestión segura de DNI",
                        tint = SharedPrimaryBlue
                    )
                    Text(
                        text = if (isPosteriorRegistration) {
                            "Registrar DNI para el paciente activo"
                        } else {
                            "Gestión segura de cambio de DNI"
                        },
                        color = SharedCardNavy,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (isPosteriorRegistration) {
                            "Se vinculará este DNI por primera vez al mismo paciente sin alterar su identidad ni su historial clínico."
                        } else {
                            "DNI actual registrado: ${SharedPatientMasterOrchestrator.maskDni(currentDni)}. Indique el nuevo DNI de 8 dígitos para corregir un error de digitación del mismo paciente o seleccionar al paciente dueño del documento."
                        },
                        color = SharedMutedText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )

                    OutlinedTextField(
                        value = proposedDni,
                        onValueChange = { raw ->
                            proposedDni = raw.filter { it.isDigit() }.take(8)
                            dialogError = null
                        },
                        label = { Text("DNI peruano (8 dígitos)") },
                        placeholder = { Text("Ej. 00451234") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shared_dni_dialog_input")
                    )

                    if (!isPosteriorRegistration && conflictingOwnerSubjectUuid == null) {
                        OutlinedTextField(
                            value = auditNote,
                            onValueChange = {
                                auditNote = it
                                dialogError = null
                            },
                            label = { Text("Motivo de corrección (auditoría obligatoria)") },
                            placeholder = { Text("Ej. Corrección de error de digitación al contrastar DNI físico") },
                            minLines = 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shared_dni_dialog_audit_note_input")
                        )
                    }

                    if (conflictingOwnerSubjectUuid != null) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shared_dni_dialog_conflict_banner"),
                            shape = RoundedCornerShape(12.dp),
                            color = SharedWarningBg,
                            border = BorderStroke(1.dp, SharedWarningBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Este DNI (${SharedPatientMasterOrchestrator.maskDni(proposedDni)}) ya pertenece a otro paciente registrado (${conflictingOwnerDisplayLabel ?: "Paciente existente"}). No se permiten fusiones automáticas.",
                                    color = SharedWarningText,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 16.sp
                                )
                            }
                        }
                    }

                    if (!dialogError.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("shared_dni_dialog_error_banner"),
                            shape = RoundedCornerShape(12.dp),
                            color = SharedErrorBg,
                            border = BorderStroke(1.dp, SharedErrorBorder)
                        ) {
                            Text(
                                text = dialogError.orEmpty(),
                                color = SharedErrorText,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val conflictUuid = conflictingOwnerSubjectUuid
                    if (conflictUuid != null) {
                        Button(
                            onClick = {
                                if (!isProcessing) {
                                    scope.launch {
                                        isProcessing = true
                                        val res = onRequestSwitchToExistingPatient(conflictUuid)
                                        isProcessing = false
                                        when (res) {
                                            is SharedPatientUiOperationResult.Success,
                                            is SharedPatientUiOperationResult.RequiresSwitchConfirmation -> onDismiss()
                                            is SharedPatientUiOperationResult.ValidationError -> dialogError = res.reason
                                            is SharedPatientUiOperationResult.Failure -> dialogError = res.reason
                                            else -> {}
                                        }
                                    }
                                }
                            },
                            enabled = !isProcessing,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SharedPrimaryBlue,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("shared_dni_dialog_switch_to_owner_btn")
                        ) {
                            Text(
                                text = "Seleccionar paciente que ya tiene ese DNI",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Button(
                            onClick = {
                                if (isProcessing) return@Button
                                dialogError = null
                                if (!SharedPatientMasterOrchestrator.isValidPeruvianDni(proposedDni)) {
                                    dialogError = "Ingrese un DNI peruano válido de exactamente 8 dígitos."
                                    return@Button
                                }
                                if (!isPosteriorRegistration && auditNote.trim().isEmpty()) {
                                    dialogError = "Ingrese el motivo de auditoría para corregir el DNI del mismo paciente."
                                    return@Button
                                }
                                scope.launch {
                                    isProcessing = true
                                    val res = if (isPosteriorRegistration) {
                                        onRegisterPosteriorDni(proposedDni)
                                    } else {
                                        onCorrectDniAudited(proposedDni, auditNote.trim())
                                    }
                                    isProcessing = false
                                    when (res) {
                                        is SharedPatientUiOperationResult.Success -> onDismiss()
                                        is SharedPatientUiOperationResult.ConflictDniAssignedToAnotherPatient -> {
                                            dialogError = res.message
                                            conflictingOwnerSubjectUuid = res.conflictingOwnerSubjectUuid
                                        }
                                        is SharedPatientUiOperationResult.ValidationError -> dialogError = res.reason
                                        is SharedPatientUiOperationResult.Failure -> dialogError = res.reason
                                        is SharedPatientUiOperationResult.RepositoryNotConfigured -> dialogError = res.reason
                                        else -> {}
                                    }
                                }
                            },
                            enabled = !isProcessing,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SharedPrimaryBlue,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag(
                                    if (isPosteriorRegistration) {
                                        "shared_dni_dialog_confirm_posterior_btn"
                                    } else {
                                        "shared_dni_dialog_confirm_correction_btn"
                                    }
                                )
                        ) {
                            Text(
                                text = if (isPosteriorRegistration) {
                                    "Registrar DNI para este paciente"
                                } else {
                                    "Corregir DNI del mismo paciente"
                                },
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    TextButton(
                        onClick = { if (!isProcessing) onDismiss() },
                        enabled = !isProcessing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("shared_dni_dialog_cancel_btn")
                    ) {
                        Text(
                            text = "Cancelar",
                            color = SharedCardNavy,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/**
 * ROOM v4 — LOTE 4:
 * Diálogo de confirmación explícita para cambios demográficos clínicamente significativos
 * (fecha de nacimiento, sexo biológico, prematuridad o edad gestacional).
 *
 * - Expone dato anterior vs. dato nuevo y detalla qué evaluaciones (EDI, Huanca, OMS) cambian.
 * - Permite cancelar sin alterar el estado clínico ni la ficha maestra.
 * - Nunca modifica evaluaciones finalizadas ni traslada respuestas a otra pauta silenciosamente.
 */
@Composable
fun SharedDemographicChangeConfirmationDialog(
    state: CredEdiUiState,
    confirmation: PendingSharedDemographicChangeConfirmation,
    onResolveDecision: suspend (DemographicChangeConfirmationDecision) -> SharedPatientUiOperationResult
) {
    val scope = rememberCoroutineScope()
    var isProcessing by remember { mutableStateOf(false) }
    val impact = confirmation.impact
    val proposal = confirmation.proposal

    AlertDialog(
        onDismissRequest = {
            if (!isProcessing) {
                scope.launch {
                    isProcessing = true
                    onResolveDecision(DemographicChangeConfirmationDecision.CANCEL)
                    isProcessing = false
                }
            }
        },
        modifier = Modifier.testTag("shared_demographic_change_confirmation_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Outlined.WarningAmber,
                contentDescription = "Confirmación de cambio demográfico",
                tint = SharedWarningText
            )
        },
        title = {
            Text(
                text = "Confirmar cambio demográfico clínico",
                color = SharedCardNavy,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "El cambio solicitado modifica criterios clínicos del paciente activo:",
                    color = SharedCardNavy,
                    fontSize = 12.5.sp
                )

                // Comparación explícita Dato anterior -> Dato nuevo
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shared_demo_before_after_card"),
                    shape = RoundedCornerShape(12.dp),
                    color = SharedFieldBg,
                    border = BorderStroke(1.dp, SharedFieldBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (DemographicChangeField.FECHA_NACIMIENTO in impact.changedFields) {
                            Text(
                                text = "Fecha de nacimiento: ${state.fechaNacimiento} → ${proposal.fechaNacimiento}",
                                color = SharedCardNavy,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (DemographicChangeField.SEXO_BIOLOGICO in impact.changedFields) {
                            Text(
                                text = "Sexo biológico: ${state.sexo.label} → ${proposal.sexo.label}",
                                color = SharedCardNavy,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (DemographicChangeField.PREMATUREZ in impact.changedFields) {
                            val beforePrem = if (state.esPrematuro) "Prematuro" else "A término"
                            val afterPrem = if (proposal.esPrematuro) "Prematuro" else "A término"
                            Text(
                                text = "Prematuridad: $beforePrem → $afterPrem",
                                color = SharedCardNavy,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (DemographicChangeField.EDAD_GESTACIONAL in impact.changedFields) {
                            Text(
                                text = "Edad gestacional: ${state.egSemanas}s ${state.egDias}d → ${proposal.egSemanas}s ${proposal.egDias}d",
                                color = SharedCardNavy,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (impact.chronologicalAgeChanged) {
                            Text(
                                text = "Edad cronológica: ${impact.chronologicalAgeBeforeLabel} → ${impact.chronologicalAgeAfterLabel}",
                                color = SharedMutedText,
                                fontSize = 11.5.sp
                            )
                        }
                        if (impact.correctedAgeChanged) {
                            Text(
                                text = "Edad corregida: ${impact.correctedAgeBeforeLabel} → ${impact.correctedAgeAfterLabel}",
                                color = SharedMutedText,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }

                // Evaluaciones potencialmente afectadas
                if (impact.impactLines.isNotEmpty()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shared_demo_impact_lines_card"),
                        shape = RoundedCornerShape(12.dp),
                        color = SharedWarningBg,
                        border = BorderStroke(1.dp, SharedWarningBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Evaluaciones impactadas:",
                                color = SharedWarningText,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            impact.impactLines.forEach { line ->
                                Text(
                                    text = "• $line",
                                    color = SharedWarningText,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Las evaluaciones EDI y Huanca ya finalizadas en el historial permanecerán inmutables. Las respuestas incompatibles no se trasladarán automáticamente a otra pauta o grupo.",
                    color = SharedMutedText,
                    fontSize = 11.sp,
                    lineHeight = 15.sp
                )
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (!isProcessing) {
                            scope.launch {
                                isProcessing = true
                                onResolveDecision(DemographicChangeConfirmationDecision.CONFIRM_APPLY_CHANGE)
                                isProcessing = false
                            }
                        }
                    },
                    enabled = !isProcessing,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SharedPrimaryBlue,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("shared_demo_confirm_apply_btn")
                ) {
                    Text(
                        text = "Confirmar y aplicar cambio",
                        fontWeight = FontWeight.Bold
                    )
                }

                TextButton(
                    onClick = {
                        if (!isProcessing) {
                            scope.launch {
                                isProcessing = true
                                onResolveDecision(DemographicChangeConfirmationDecision.CANCEL)
                                isProcessing = false
                            }
                        }
                    },
                    enabled = !isProcessing,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("shared_demo_confirm_cancel_btn")
                ) {
                    Text(
                        text = "Cancelar sin modificar",
                        color = SharedCardNavy,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    )
}
