package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ClinicalAgeCalculator
import com.example.model.CredEdiUiState
import com.example.model.DemographicChangeProposal
import com.example.model.EdiBirthMaturityCondition
import com.example.model.SexoBiologico
import com.example.model.SharedPatientUiOperationResult
import com.example.persistence.CreatePatientMasterRequest
import com.example.persistence.PatientNameStructureMode
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

private val InlineCardNavy = Color(0xFF0F172A)
private val InlinePrimaryBlue = Color(0xFF1A6BFF)
private val InlineCardBorder = Color(0xFFE5ECF5)
private val InlineFieldBg = Color(0xFFF7F9FC)
private val InlineFieldBorder = Color(0xFFEBF0F7)
private val InlineEditableBorder = Color(0xFFCBD5E1)
private val InlineBlueSoftBg = Color(0xFFEFF5FF)
private val InlineBlueSoftBorder = Color(0xFFCFE0FF)
private val InlineLabelText = Color(0xFF64748B)
private val InlineMutedText = Color(0xFF475569)
private val InlineErrorBg = Color(0xFFFEF2F2)
private val InlineErrorBorder = Color(0xFFFECACA)
private val InlineErrorText = Color(0xFFB91C1C)

const val GESTATIONAL_AGE_MIN_WEEKS = 24
const val GESTATIONAL_AGE_MAX_WEEKS = 36
const val GESTATIONAL_AGE_DEFAULT_PRETERM_WEEKS = 32

/**
 * Barra deslizadora discreta unificada para edad gestacional al nacer (solo semanas: 24 a 36).
 * Sin entrada manual de semanas ni días.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GestationalAgeWeeksSlider(
    weeks: Int,
    onWeeksChange: (Int) -> Unit,
    enabled: Boolean = true,
    tagPrefix: String = "calc_inline",
    modifier: Modifier = Modifier
) {
    val clampedWeeks = weeks.coerceIn(GESTATIONAL_AGE_MIN_WEEKS, GESTATIONAL_AGE_MAX_WEEKS)
    val accentColor = if (enabled) InlinePrimaryBlue else Color(0xFF94A3B8)
    val inactiveTrackColor = Color(0xFFE2E8F0)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("${tagPrefix}_eg_slider_section"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "Edad gestacional al nacer: $clampedWeeks semanas (Prematuro)",
            color = if (enabled) InlineCardNavy else InlineMutedText,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.testTag("${tagPrefix}_eg_slider_label")
        )

        Spacer(modifier = Modifier.height(2.dp))

        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth()
        ) {
            val bubbleWidth = 78.dp
            val thumbSize = 22.dp
            val totalRange = (GESTATIONAL_AGE_MAX_WEEKS - GESTATIONAL_AGE_MIN_WEEKS).toFloat()
            val fraction = ((clampedWeeks - GESTATIONAL_AGE_MIN_WEEKS) / totalRange).coerceIn(0f, 1f)
            val usableWidth = (maxWidth - thumbSize).coerceAtLeast(0.dp)
            val thumbCenterX = (thumbSize / 2) + usableWidth * fraction
            val bubbleOffsetX = (thumbCenterX - bubbleWidth / 2)
                .coerceIn(0.dp, (maxWidth - bubbleWidth).coerceAtLeast(0.dp))

            Column(modifier = Modifier.fillMaxWidth()) {
                // Burbuja flotante sobre el indicador circular
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .offset(x = bubbleOffsetX)
                            .width(bubbleWidth),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = accentColor,
                            shadowElevation = if (enabled) 2.dp else 0.dp
                        ) {
                            Text(
                                text = "$clampedWeeks sem",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .testTag("${tagPrefix}_eg_slider_bubble")
                            )
                        }
                        Canvas(
                            modifier = Modifier
                                .width(10.dp)
                                .height(6.dp)
                        ) {
                            val path = Path().apply {
                                moveTo(0f, 0f)
                                lineTo(size.width, 0f)
                                lineTo(size.width / 2f, size.height)
                                close()
                            }
                            drawPath(path = path, color = accentColor)
                        }
                    }
                }

                Slider(
                    value = clampedWeeks.toFloat(),
                    onValueChange = { rawValue ->
                        val stepped = rawValue
                            .roundToInt()
                            .coerceIn(GESTATIONAL_AGE_MIN_WEEKS, GESTATIONAL_AGE_MAX_WEEKS)
                        if (stepped != clampedWeeks) {
                            onWeeksChange(stepped)
                        }
                    },
                    valueRange = GESTATIONAL_AGE_MIN_WEEKS.toFloat()..GESTATIONAL_AGE_MAX_WEEKS.toFloat(),
                    steps = (GESTATIONAL_AGE_MAX_WEEKS - GESTATIONAL_AGE_MIN_WEEKS) - 1,
                    enabled = enabled,
                    colors = SliderDefaults.colors(
                        thumbColor = accentColor,
                        activeTrackColor = accentColor,
                        inactiveTrackColor = inactiveTrackColor,
                        activeTickColor = Color.White.copy(alpha = 0.65f),
                        inactiveTickColor = Color(0xFFCBD5E1),
                        disabledThumbColor = accentColor,
                        disabledActiveTrackColor = accentColor,
                        disabledInactiveTrackColor = inactiveTrackColor,
                        disabledActiveTickColor = Color.White.copy(alpha = 0.45f),
                        disabledInactiveTickColor = Color(0xFFCBD5E1)
                    ),
                    thumb = {
                        Box(
                            modifier = Modifier
                                .size(thumbSize)
                                .clip(CircleShape)
                                .background(Color.White)
                                .padding(2.5.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics {
                            contentDescription = "Edad gestacional al nacer en semanas: $clampedWeeks semanas"
                        }
                        .testTag("${tagPrefix}_eg_slider")
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "$GESTATIONAL_AGE_MIN_WEEKS sem",
                color = InlineLabelText,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "$GESTATIONAL_AGE_MAX_WEEKS sem",
                color = InlineLabelText,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Text(
            text = "Deslizar para seleccionar semanas (24-36)",
            color = InlineMutedText,
            fontSize = 10.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 1.dp)
        )
    }
}

/**
 * Tarjeta inline de «IDENTIFICACIÓN DEL PACIENTE» exclusiva para Calculadora Antropométrica.
 *
 * - Cabecera limpia: únicamente ícono + «IDENTIFICACIÓN DEL PACIENTE» (sin badges de modo ni estado).
 * - Por defecto (paciente existente cargado): todos los campos en solo lectura (bloqueados).
 * - [Editar] -> desbloquea todos los campos en sitio y cambia el botón principal a [Guardar cambios].
 * - [Guardar cambios] -> valida y guarda en Room v4 (creación o actualización), vuelve a bloquear.
 * - [Nuevo paciente] -> sin modal ni ventana emergente: limpia identificación y mediciones,
 *   desbloquea campos y muestra [Guardar cambios].
 * - [Cambiar paciente] -> abre el selector de pacientes registrados.
 * - Edad gestacional unificada en Slider discreto (24–36 semanas, sin días).
 * - Dos recuadros inferiores de cálculo automático en tiempo real:
 *   EDAD CRONOLÓGICA (AUTO) y EDAD CORREGIDA (AUTO).
 */
@Composable
fun CalculadoraInlinePatientIdentificationCard(
    state: CredEdiUiState,
    inlineNewPatientTrigger: Int,
    onOpenSwitchPatient: () -> Unit,
    onOpenBirthDatePicker: (currentValue: String, onSelected: (String) -> Unit) -> Unit,
    onCreatePatient: suspend (CreatePatientMasterRequest) -> SharedPatientUiOperationResult,
    onUpdatePatientGeneralData: suspend (DemographicChangeProposal) -> SharedPatientUiOperationResult,
    onRegisterPosteriorDni: suspend (String) -> SharedPatientUiOperationResult,
    onCorrectDniAudited: suspend (String, String) -> SharedPatientUiOperationResult,
    onBeginInlineNewPatient: suspend () -> SharedPatientUiOperationResult,
    onRequestSwitchToConflictingPatient: suspend (String) -> SharedPatientUiOperationResult,
    onDismissSharedPatientError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeMaster = state.activePatientMaster
    val scope = rememberCoroutineScope()

    var isEditing by rememberSaveable { mutableStateOf(false) }
    var isInlineNewPatientMode by rememberSaveable { mutableStateOf(false) }
    var lastHandledNewTrigger by rememberSaveable { mutableIntStateOf(0) }
    var lastSyncedMasterUuid by rememberSaveable { mutableStateOf<String?>(null) }

    val initialIsLegacy = !isInlineNewPatientMode &&
        activeMaster?.nameStructureMode == PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED &&
        activeMaster.legacyCombinedFullName.isNotBlank()

    var firstNames by rememberSaveable { mutableStateOf(activeMaster?.firstNames.orEmpty()) }
    var lastNames by rememberSaveable { mutableStateOf(activeMaster?.lastNames.orEmpty()) }
    var legacyCombinedName by rememberSaveable { mutableStateOf(activeMaster?.legacyCombinedFullName.orEmpty()) }
    var confirmSeparateLegacyNames by rememberSaveable { mutableStateOf(false) }
    var dni by rememberSaveable { mutableStateOf(activeMaster?.dni.orEmpty()) }
    var fechaNacimiento by rememberSaveable { mutableStateOf(activeMaster?.fechaNacimiento.orEmpty()) }
    var sexo by remember { mutableStateOf(activeMaster?.sexo ?: state.sexo) }
    var esPrematuro by rememberSaveable { mutableStateOf(activeMaster?.esPrematuro ?: false) }
    var egWeeks by rememberSaveable {
        mutableIntStateOf(
            (activeMaster?.egSemanas ?: GESTATIONAL_AGE_DEFAULT_PRETERM_WEEKS)
                .coerceIn(GESTATIONAL_AGE_MIN_WEEKS, GESTATIONAL_AGE_MAX_WEEKS)
        )
    }

    var isSubmitting by remember { mutableStateOf(false) }
    var inlineError by remember { mutableStateOf<String?>(null) }
    var conflictingSubjectUuid by remember { mutableStateOf<String?>(null) }

    fun syncFieldsFromActiveMaster() {
        val master = activeMaster
        if (master != null) {
            firstNames = master.firstNames
            lastNames = master.lastNames
            legacyCombinedName = master.legacyCombinedFullName
            confirmSeparateLegacyNames = false
            dni = master.dni
            fechaNacimiento = master.fechaNacimiento
            sexo = master.sexo ?: state.sexo
            esPrematuro = master.esPrematuro
            egWeeks = (master.egSemanas ?: GESTATIONAL_AGE_DEFAULT_PRETERM_WEEKS)
                .coerceIn(GESTATIONAL_AGE_MIN_WEEKS, GESTATIONAL_AGE_MAX_WEEKS)
        }
    }

    fun startInlineNewPatientLocally() {
        isInlineNewPatientMode = true
        isEditing = true
        firstNames = ""
        lastNames = ""
        legacyCombinedName = ""
        confirmSeparateLegacyNames = false
        dni = ""
        fechaNacimiento = ""
        sexo = SexoBiologico.NINO
        esPrematuro = false
        egWeeks = GESTATIONAL_AGE_DEFAULT_PRETERM_WEEKS
        inlineError = null
        conflictingSubjectUuid = null
        onDismissSharedPatientError()
    }

    // Sincronización al cambiar de paciente maestro desde «Cambiar paciente» o tras guardar
    LaunchedEffect(activeMaster?.patientSubjectUuid, activeMaster?.updatedAtEpochMillis) {
        val currentUuid = activeMaster?.patientSubjectUuid
        if (currentUuid != null && currentUuid != lastSyncedMasterUuid) {
            lastSyncedMasterUuid = currentUuid
            isInlineNewPatientMode = false
            isEditing = false
            inlineError = null
            conflictingSubjectUuid = null
            syncFieldsFromActiveMaster()
        } else if (currentUuid != null && !isEditing && !isInlineNewPatientMode) {
            syncFieldsFromActiveMaster()
        } else if (currentUuid == null && lastSyncedMasterUuid != null) {
            lastSyncedMasterUuid = null
        }
    }

    // Activación externa de modo «Nuevo paciente» inline (ej. desde diálogo Cambiar paciente)
    LaunchedEffect(inlineNewPatientTrigger) {
        if (inlineNewPatientTrigger > lastHandledNewTrigger) {
            lastHandledNewTrigger = inlineNewPatientTrigger
            startInlineNewPatientLocally()
            onBeginInlineNewPatient()
        }
    }

    // Cálculo automático en tiempo real de Edad Cronológica y Edad Corregida (solo semanas)
    val previewAgeComputation: Pair<String, String> = remember(
        fechaNacimiento,
        state.fechaEvaluacion,
        esPrematuro,
        egWeeks
    ) {
        val parsedBirth = ClinicalAgeCalculator.parseDate(fechaNacimiento)
        val parsedEval = ClinicalAgeCalculator.parseDate(state.fechaEvaluacion)
        val birthLocal = parsedBirth?.let {
            try {
                LocalDate.of(it.year, it.month, it.day)
            } catch (_: Throwable) {
                null
            }
        }
        val evalLocal = parsedEval?.let {
            try {
                LocalDate.of(it.year, it.month, it.day)
            } catch (_: Throwable) {
                null
            }
        }
        if (birthLocal == null || evalLocal == null || birthLocal.isAfter(evalLocal)) {
            val cronoFallback = if (fechaNacimiento.isBlank()) "Sin fecha" else "Sin fecha válida"
            cronoFallback to "No aplica"
        } else {
            val age = ClinicalAgeCalculator.calculateAges(
                fechaNacimiento = fechaNacimiento,
                fechaEvaluacion = state.fechaEvaluacion,
                esPrematuro = esPrematuro,
                egSemanas = egWeeks.coerceIn(GESTATIONAL_AGE_MIN_WEEKS, GESTATIONAL_AGE_MAX_WEEKS),
                egDias = 0
            )
            val corrected = if (age.aplicaEdadCorregida) {
                age.edadCorregidaAMD
            } else {
                "No aplica"
            }
            age.edadCronologicaAMD to corrected
        }
    }

    fun triggerSaveInlinePatient() {
        if (isSubmitting) return
        inlineError = null
        conflictingSubjectUuid = null

        val cleanDni = dni.trim()
        if (cleanDni.isNotEmpty() && (cleanDni.length != 8 || !cleanDni.all { it.isDigit() })) {
            inlineError = "El DNI debe contener exactamente 8 dígitos numéricos o permanecer vacío."
            return
        }
        if (fechaNacimiento.trim().isEmpty()) {
            inlineError = "Seleccione una fecha de nacimiento válida."
            return
        }

        val maturityCondition = if (esPrematuro) {
            EdiBirthMaturityCondition.CONFIRMED_PRETERM
        } else {
            EdiBirthMaturityCondition.CONFIRMED_TERM
        }

        val useLegacyMode = initialIsLegacy && !confirmSeparateLegacyNames
        val isCreating = isInlineNewPatientMode || activeMaster == null

        scope.launch {
            isSubmitting = true
            val finalResult: SharedPatientUiOperationResult = if (isCreating) {
                onCreatePatient(
                    CreatePatientMasterRequest(
                        firstNames = firstNames.trim(),
                        lastNames = lastNames.trim(),
                        nameStructureMode = PatientNameStructureMode.STRUCTURED_SEPARATE,
                        dni = cleanDni,
                        fechaNacimiento = fechaNacimiento.trim(),
                        sexo = sexo,
                        esPrematuro = esPrematuro,
                        egSemanas = if (esPrematuro) egWeeks else null,
                        egDias = 0,
                        ediBirthMaturityCondition = maturityCondition,
                        ediEgRegistrada = esPrematuro,
                        activateImmediately = true
                    )
                )
            } else {
                val proposal = DemographicChangeProposal(
                    firstNames = if (useLegacyMode) "" else firstNames.trim(),
                    lastNames = if (useLegacyMode) "" else lastNames.trim(),
                    nameStructureMode = if (useLegacyMode) {
                        PatientNameStructureMode.LEGACY_COMBINED_UNCONFIRMED
                    } else {
                        PatientNameStructureMode.STRUCTURED_SEPARATE
                    },
                    legacyCombinedFullName = if (useLegacyMode) legacyCombinedName.trim() else "",
                    fechaNacimiento = fechaNacimiento.trim(),
                    sexo = sexo,
                    esPrematuro = esPrematuro,
                    egSemanas = if (esPrematuro) egWeeks else 39,
                    egDias = 0,
                    ediBirthMaturityCondition = maturityCondition,
                    ediEgRegistrada = esPrematuro
                )
                val updateRes = onUpdatePatientGeneralData(proposal)
                val existingDni = activeMaster?.dni.orEmpty().trim()
                if (updateRes is SharedPatientUiOperationResult.Success) {
                    when {
                        existingDni.isEmpty() && cleanDni.length == 8 -> {
                            onRegisterPosteriorDni(cleanDni)
                        }
                        existingDni.isNotEmpty() && cleanDni.length == 8 && cleanDni != existingDni -> {
                            onCorrectDniAudited(
                                cleanDni,
                                "Actualización desde tarjeta Identificación del paciente"
                            )
                        }
                        else -> updateRes
                    }
                } else {
                    updateRes
                }
            }
            isSubmitting = false

            when (finalResult) {
                is SharedPatientUiOperationResult.Success -> {
                    lastSyncedMasterUuid = finalResult.patient.patientSubjectUuid
                    isInlineNewPatientMode = false
                    isEditing = false
                    inlineError = null
                    conflictingSubjectUuid = null
                }
                is SharedPatientUiOperationResult.RequiresDemographicConfirmation -> {
                    isInlineNewPatientMode = false
                    isEditing = false
                    inlineError = null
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
                    isInlineNewPatientMode = false
                    isEditing = false
                }
            }
        }
    }

    // Estado inicial sin paciente activo y sin haber pulsado «Nuevo paciente»
    if (activeMaster == null && !isInlineNewPatientMode) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .testTag("shared_patient_card_calculadora"),
            shape = RoundedCornerShape(18.dp),
            color = Color.White,
            border = BorderStroke(1.dp, InlineCardBorder),
            shadowElevation = 0.5.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Description,
                        contentDescription = "Identificación del paciente",
                        tint = InlinePrimaryBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "IDENTIFICACIÓN DEL PACIENTE",
                        color = InlineCardNavy,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.4.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("shared_patient_header_calculadora")
                    )
                }

                val errMsg = state.sharedPatientLastErrorOrConflictMessage
                if (!errMsg.isNullOrBlank()) {
                    InlineErrorBanner(
                        message = errMsg,
                        onDismiss = onDismissSharedPatientError
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            startInlineNewPatientLocally()
                            scope.launch { onBeginInlineNewPatient() }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = InlinePrimaryBlue,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("shared_btn_register_patient_calculadora")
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
                        border = BorderStroke(1.dp, InlineCardBorder),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("shared_btn_switch_patient_calculadora")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.SwapHoriz,
                            contentDescription = null,
                            tint = InlineCardNavy,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Cambiar paciente",
                            color = InlineCardNavy,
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

    // Tarjeta principal completa con edición y creación inline
    val fieldShape = RoundedCornerShape(14.dp)
    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = Color.White,
        unfocusedContainerColor = Color.White,
        disabledContainerColor = InlineFieldBg,
        focusedBorderColor = InlinePrimaryBlue,
        unfocusedBorderColor = InlineEditableBorder,
        disabledBorderColor = InlineFieldBorder,
        focusedTextColor = InlineCardNavy,
        unfocusedTextColor = InlineCardNavy,
        disabledTextColor = InlineCardNavy,
        focusedLabelColor = InlinePrimaryBlue,
        unfocusedLabelColor = InlineLabelText,
        disabledLabelColor = InlineLabelText,
        focusedLeadingIconColor = InlinePrimaryBlue,
        unfocusedLeadingIconColor = Color(0xFF94A3B8),
        disabledLeadingIconColor = Color(0xFF94A3B8)
    )

    val displayFullName = when {
        initialIsLegacy && !confirmSeparateLegacyNames -> legacyCombinedName.trim().ifEmpty { "No registrado" }
        else -> listOf(firstNames.trim(), lastNames.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .ifEmpty { "No registrado" }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("shared_patient_card_calculadora"),
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        border = BorderStroke(1.dp, InlineCardBorder),
        shadowElevation = 0.5.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Cabecera limpia: únicamente ícono + título (sin badges)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Description,
                    contentDescription = "Identificación del paciente",
                    tint = InlinePrimaryBlue,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "IDENTIFICACIÓN DEL PACIENTE",
                    color = InlineCardNavy,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("shared_patient_header_calculadora")
                )
            }

            // Bloque 1: Nombres y Apellidos
            if (!isEditing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReadOnlyCompactBox(
                        modifier = Modifier
                            .weight(0.63f)
                            .fillMaxHeight()
                            .testTag("shared_patient_name_box_calculadora"),
                        label = "NOMBRES Y APELLIDOS",
                        value = displayFullName,
                        isMissing = displayFullName == "No registrado",
                        icon = Icons.Outlined.Person,
                        iconDesc = "Nombres y apellidos del paciente",
                        valueTestTag = "shared_patient_name_value_calculadora",
                        maxLines = 2
                    )
                    ReadOnlyCompactBox(
                        modifier = Modifier
                            .weight(0.37f)
                            .fillMaxHeight()
                            .testTag("shared_patient_dni_box_calculadora"),
                        label = "DNI",
                        value = dni.trim().ifEmpty { "Sin DNI" },
                        isMissing = dni.trim().isEmpty(),
                        icon = Icons.Outlined.Badge,
                        iconDesc = "DNI del paciente",
                        valueTestTag = "shared_patient_dni_value_calculadora",
                        maxLines = 1
                    )
                }
            } else {
                if (initialIsLegacy && !confirmSeparateLegacyNames) {
                    OutlinedTextField(
                        value = legacyCombinedName,
                        onValueChange = { raw ->
                            legacyCombinedName = raw.replace("\r", " ").replace("\n", " ")
                            inlineError = null
                        },
                        enabled = true,
                        singleLine = true,
                        label = { Text("Nombres y Apellidos", fontSize = 11.5.sp) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Person,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        shape = fieldShape,
                        colors = textFieldColors,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("shared_inline_legacy_name_input")
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = firstNames,
                            onValueChange = { raw ->
                                firstNames = raw.replace("\r", " ").replace("\n", " ")
                                inlineError = null
                            },
                            enabled = true,
                            singleLine = true,
                            label = { Text("Nombres", fontSize = 11.sp) },
                            placeholder = { Text("Ej. Mateo", fontSize = 12.sp) },
                            shape = fieldShape,
                            colors = textFieldColors,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("shared_inline_first_names_input")
                        )
                        OutlinedTextField(
                            value = lastNames,
                            onValueChange = { raw ->
                                lastNames = raw.replace("\r", " ").replace("\n", " ")
                                inlineError = null
                            },
                            enabled = true,
                            singleLine = true,
                            label = { Text("Apellidos", fontSize = 11.sp) },
                            placeholder = { Text("Ej. Paredes", fontSize = 12.sp) },
                            shape = fieldShape,
                            colors = textFieldColors,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Words,
                                imeAction = ImeAction.Next
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("shared_inline_last_names_input")
                        )
                    }
                }

                // Fila DNI + Fecha de nacimiento (con DatePicker al presionar)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    OutlinedTextField(
                        value = dni,
                        onValueChange = { raw ->
                            dni = raw.filter { it.isDigit() }.take(8)
                            inlineError = null
                            conflictingSubjectUuid = null
                        },
                        enabled = true,
                        singleLine = true,
                        label = { Text("DNI (8 dígitos)", fontSize = 11.sp) },
                        placeholder = { Text("00451234", fontSize = 12.sp) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Badge,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        shape = fieldShape,
                        colors = textFieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        ),
                        modifier = Modifier
                            .weight(0.45f)
                            .testTag("shared_inline_dni_input")
                    )

                    BirthDatePickerField(
                        value = fechaNacimiento,
                        enabled = true,
                        onClick = {
                            onOpenBirthDatePicker(fechaNacimiento) { picked ->
                                fechaNacimiento = picked
                                inlineError = null
                            }
                        },
                        modifier = Modifier
                            .weight(0.55f)
                            .padding(top = 8.dp)
                            .testTag("shared_inline_birth_date_field")
                    )
                }
            }

            // En modo solo lectura, mostrar Fecha de Nacimiento junto a Sexo Biológico en una fila compacta
            if (!isEditing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReadOnlyCompactBox(
                        modifier = Modifier
                            .weight(0.48f)
                            .fillMaxHeight()
                            .testTag("shared_inline_birth_date_readonly"),
                        label = "FECHA DE NACIMIENTO",
                        value = fechaNacimiento.trim().ifEmpty { "No registrada" },
                        isMissing = fechaNacimiento.trim().isEmpty(),
                        icon = Icons.Outlined.CalendarToday,
                        iconDesc = "Fecha de nacimiento",
                        valueTestTag = "shared_inline_birth_date_value",
                        maxLines = 1
                    )
                    SexoToggleCompact(
                        sexo = sexo,
                        enabled = false,
                        onSelect = {},
                        modifier = Modifier
                            .weight(0.52f)
                            .fillMaxHeight()
                    )
                }
            } else {
                // Selector Sexo Biológico desbloqueado
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "SEXO BIOLÓGICO",
                        color = InlineLabelText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.2.sp
                    )
                    SexoToggleCompact(
                        sexo = sexo,
                        enabled = true,
                        onSelect = { selected ->
                            sexo = selected
                            inlineError = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Sección Edad Gestacional / Antecedente de prematuridad:
            // - Modo edición: interruptor + barra deslizadora discreta (24–36 sem).
            // - Modo lectura: resumen compacto sin interruptor ni barra deslizadora.
            if (!isEditing) {
                val clampedEgWeeks = egWeeks.coerceIn(GESTATIONAL_AGE_MIN_WEEKS, GESTATIONAL_AGE_MAX_WEEKS)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shared_inline_eg_readonly_summary"),
                    shape = fieldShape,
                    color = InlineFieldBg,
                    border = BorderStroke(
                        1.dp,
                        if (esPrematuro) InlineBlueSoftBorder else InlineFieldBorder
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Schedule,
                                contentDescription = "Edad gestacional",
                                tint = if (esPrematuro) InlinePrimaryBlue else Color(0xFF94A3B8),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (esPrematuro) {
                                    "Edad Gestacional: $clampedEgWeeks semanas (Prematuro)"
                                } else {
                                    "Edad Gestacional: A término (≥ 37 sem)"
                                },
                                color = InlineCardNavy,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("shared_inline_eg_readonly_text")
                            )
                        }
                        if (esPrematuro) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = InlineBlueSoftBg,
                                border = BorderStroke(1.dp, InlineBlueSoftBorder),
                                modifier = Modifier.testTag("shared_inline_eg_preterm_badge")
                            ) {
                                Text(
                                    text = "< 37 sem",
                                    color = InlinePrimaryBlue,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = fieldShape,
                    color = InlineFieldBg,
                    border = BorderStroke(
                        1.dp,
                        if (esPrematuro) InlineBlueSoftBorder else InlineFieldBorder
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Antecedente de prematuridad (< 37 sem)",
                                    color = InlineCardNavy,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!esPrematuro) {
                                    Text(
                                        text = "Nacido a término",
                                        color = InlineLabelText,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Switch(
                                checked = esPrematuro,
                                onCheckedChange = { checked ->
                                    esPrematuro = checked
                                    if (checked && egWeeks !in GESTATIONAL_AGE_MIN_WEEKS..GESTATIONAL_AGE_MAX_WEEKS) {
                                        egWeeks = GESTATIONAL_AGE_DEFAULT_PRETERM_WEEKS
                                    }
                                    inlineError = null
                                },
                                enabled = true,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = InlinePrimaryBlue,
                                    uncheckedThumbColor = Color.White,
                                    uncheckedTrackColor = Color(0xFFCBD5E1)
                                ),
                                modifier = Modifier.testTag("shared_inline_prematuro_switch")
                            )
                        }

                        AnimatedVisibility(
                            visible = esPrematuro,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            GestationalAgeWeeksSlider(
                                weeks = egWeeks,
                                onWeeksChange = { newWeeks ->
                                    egWeeks = newWeeks
                                    inlineError = null
                                },
                                enabled = true,
                                tagPrefix = "calc_inline"
                            )
                        }
                    }
                }
            }

            // Recuadros compactos de cálculo automático en tiempo real (encima de los 3 botones)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .testTag("shared_inline_auto_ages_row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AutoAgeBox(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("shared_patient_crono_age_card_calculadora"),
                    label = "EDAD CRONOLÓGICA (AUTO)",
                    value = previewAgeComputation.first,
                    icon = Icons.Outlined.CalendarToday,
                    valueTag = "shared_patient_crono_age_value_calculadora"
                )
                AutoAgeBox(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .testTag("shared_patient_corrected_age_card_calculadora"),
                    label = "EDAD CORREGIDA (AUTO)",
                    value = previewAgeComputation.second,
                    icon = Icons.Outlined.Schedule,
                    valueTag = "shared_patient_corrected_age_value_calculadora"
                )
            }

            // Error inline si falla validación o conflicto de DNI
            val bannerError = inlineError ?: state.sharedPatientLastErrorOrConflictMessage
            if (!bannerError.isNullOrBlank()) {
                InlineErrorBanner(
                    message = bannerError,
                    conflictingSubjectUuid = conflictingSubjectUuid,
                    isSubmitting = isSubmitting,
                    onSelectConflicting = { targetUuid ->
                        scope.launch {
                            isSubmitting = true
                            val switchRes = onRequestSwitchToConflictingPatient(targetUuid)
                            isSubmitting = false
                            if (switchRes is SharedPatientUiOperationResult.Success) {
                                inlineError = null
                                conflictingSubjectUuid = null
                                isEditing = false
                                isInlineNewPatientMode = false
                            } else if (switchRes is SharedPatientUiOperationResult.ValidationError) {
                                inlineError = switchRes.reason
                            } else if (switchRes is SharedPatientUiOperationResult.Failure) {
                                inlineError = switchRes.reason
                            }
                        }
                    },
                    onDismiss = {
                        inlineError = null
                        conflictingSubjectUuid = null
                        onDismissSharedPatientError()
                    }
                )
            }

            // Fila inferior de 3 botones: [Editar / Guardar cambios] | [Cambiar paciente] | [Nuevo paciente]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = {
                        if (isEditing) {
                            triggerSaveInlinePatient()
                        } else {
                            inlineError = null
                            conflictingSubjectUuid = null
                            isEditing = true
                        }
                    },
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isEditing) InlinePrimaryBlue else InlineCardNavy,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(if (isEditing) 1.25f else 0.9f)
                        .heightIn(min = 48.dp)
                        .testTag("shared_btn_edit_patient_calculadora")
                ) {
                    if (isSubmitting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Icon(
                            imageVector = if (isEditing) Icons.Outlined.Check else Icons.Outlined.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isEditing) "Guardar cambios" else "Editar",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                OutlinedButton(
                    onClick = onOpenSwitchPatient,
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, InlineCardBorder),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1.1f)
                        .heightIn(min = 48.dp)
                        .testTag("shared_btn_switch_patient_calculadora")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SwapHoriz,
                        contentDescription = null,
                        tint = InlineCardNavy,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "Cambiar paciente",
                        color = InlineCardNavy,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (!isSubmitting) {
                            startInlineNewPatientLocally()
                            scope.launch { onBeginInlineNewPatient() }
                        }
                    },
                    enabled = !isSubmitting,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, InlineBlueSoftBorder),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1.05f)
                        .heightIn(min = 48.dp)
                        .testTag("shared_btn_new_patient_calculadora")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PersonAdd,
                        contentDescription = null,
                        tint = InlinePrimaryBlue,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = "Nuevo paciente",
                        color = InlinePrimaryBlue,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadOnlyCompactBox(
    label: String,
    value: String,
    isMissing: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconDesc: String,
    valueTestTag: String,
    maxLines: Int = 1,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = InlineFieldBg,
        border = BorderStroke(1.dp, InlineFieldBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                color = InlineLabelText,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.2.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = iconDesc,
                    tint = Color(0xFF94A3B8),
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = value,
                    color = if (isMissing) InlineMutedText else InlineCardNavy,
                    fontSize = 12.5.sp,
                    fontWeight = if (isMissing) FontWeight.SemiBold else FontWeight.ExtraBold,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(valueTestTag)
                )
            }
        }
    }
}

@Composable
private fun BirthDatePickerField(
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = androidx.compose.material3.ripple(),
                onClick = onClick
            ),
        shape = RoundedCornerShape(14.dp),
        color = if (enabled) Color.White else InlineFieldBg,
        border = BorderStroke(1.dp, if (enabled) InlineEditableBorder else InlineFieldBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "FECHA NAC.",
                    color = if (enabled) InlinePrimaryBlue else InlineLabelText,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1
                )
                Text(
                    text = value.trim().ifEmpty { "dd/MM/yyyy" },
                    color = if (value.isBlank()) InlineMutedText else InlineCardNavy,
                    fontSize = 12.5.sp,
                    fontWeight = if (value.isBlank()) FontWeight.Medium else FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("shared_inline_birth_date_value")
                )
            }
            Icon(
                imageVector = Icons.Outlined.CalendarToday,
                contentDescription = "Seleccionar fecha de nacimiento",
                tint = if (enabled) InlinePrimaryBlue else Color(0xFF94A3B8),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun SexoToggleCompact(
    sexo: SexoBiologico,
    enabled: Boolean,
    onSelect: (SexoBiologico) -> Unit,
    modifier: Modifier = Modifier
) {
    val isNino = sexo == SexoBiologico.NINO
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = enabled) { onSelect(SexoBiologico.NINO) }
                .testTag("shared_inline_sexo_nino"),
            shape = RoundedCornerShape(12.dp),
            color = when {
                isNino && enabled -> InlineCardNavy
                isNino && !enabled -> Color(0xFF334155)
                else -> InlineFieldBg
            },
            border = BorderStroke(
                1.dp,
                when {
                    isNino && enabled -> InlineCardNavy
                    isNino && !enabled -> Color(0xFF334155)
                    else -> InlineFieldBorder
                }
            )
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                Text(
                    text = "♂ Niño",
                    color = if (isNino) Color.White else InlineCardNavy,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
        Surface(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(enabled = enabled) { onSelect(SexoBiologico.NINA) }
                .testTag("shared_inline_sexo_nina"),
            shape = RoundedCornerShape(12.dp),
            color = when {
                !isNino && enabled -> InlineCardNavy
                !isNino && !enabled -> Color(0xFF334155)
                else -> InlineFieldBg
            },
            border = BorderStroke(
                1.dp,
                when {
                    !isNino && enabled -> InlineCardNavy
                    !isNino && !enabled -> Color(0xFF334155)
                    else -> InlineFieldBorder
                }
            )
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                Text(
                    text = "♀ Niña",
                    color = if (!isNino) Color.White else InlineCardNavy,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun AutoAgeBox(
    label: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    valueTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = InlineBlueSoftBg,
        border = BorderStroke(1.dp, InlineBlueSoftBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                color = InlineLabelText,
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = InlinePrimaryBlue,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = value,
                    color = InlineCardNavy,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(valueTag)
                )
            }
        }
    }
}

@Composable
private fun InlineErrorBanner(
    message: String,
    conflictingSubjectUuid: String? = null,
    isSubmitting: Boolean = false,
    onSelectConflicting: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("shared_inline_error_banner"),
        shape = RoundedCornerShape(12.dp),
        color = InlineErrorBg,
        border = BorderStroke(1.dp, InlineErrorBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = "Aviso de identificación",
                    tint = InlineErrorText,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = message,
                    color = InlineErrorText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("shared_patient_dismiss_error_btn_calculadora")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Cerrar aviso",
                        tint = InlineErrorText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            if (conflictingSubjectUuid != null && onSelectConflicting != null) {
                OutlinedButton(
                    onClick = { if (!isSubmitting) onSelectConflicting(conflictingSubjectUuid) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .padding(end = 6.dp, bottom = 4.dp)
                        .testTag("shared_inline_switch_to_conflicting_patient_btn")
                ) {
                    Text(
                        text = "Seleccionar paciente existente con ese DNI",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
