package com.example.ui.screens

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ClassificationSeverity
import com.example.model.ClinicalAgeCalculator
import com.example.model.CredEdiUiState
import com.example.model.DemographicChangeProposal
import com.example.model.SexoBiologico
import com.example.model.SharedPatientUiOperationResult
import com.example.persistence.CreatePatientMasterRequest
import com.example.ui.components.CalculadoraInlinePatientIdentificationCard
import com.example.ui.components.CredTopMenuButton
import com.example.ui.components.MathGridIcon
import com.example.ui.theme.BorderAmber
import com.example.ui.theme.BorderSoftGreen
import com.example.ui.theme.BorderSoftRed
import com.example.ui.theme.DarkGreenPill
import com.example.ui.theme.DarkRedText
import com.example.ui.theme.DarkText
import com.example.ui.theme.MutedText
import com.example.ui.theme.SlateText
import com.example.ui.theme.SoftAmberPill
import com.example.ui.theme.SoftGreenBg
import com.example.ui.theme.SoftRedBg
import com.example.ui.theme.WarningText
import com.example.viewmodel.formatDecimal
import com.example.viewmodel.formatSignedDecimal
import java.util.Calendar
import java.util.Locale

private val CalcScreenBg = Color(0xFFEEF2F7)
private val CalcNavy = Color(0xFF1E2638)
private val CalcSoftContainer = Color(0xFFF3F6FA)
private val CalcPillContainer = Color(0xFFEEF2F7)
private val CalcRowCardBg = Color(0xFFF8FAFC)
private val CalcRowCardBorder = Color(0xFFE8EEF5)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalculadoraScreen(
    state: CredEdiUiState,
    onPatientFullNameChange: (String) -> Unit = {},
    onPatientDniChange: (String) -> Unit = {},
    onSelectSexo: (SexoBiologico) -> Unit,
    onFechaNacimientoChange: (String) -> Unit,
    onFechaEvaluacionChange: (String) -> Unit,
    onTogglePrematurez: (Boolean) -> Unit,
    onUpdateEgSemanas: (Int) -> Unit,
    onAdjustPeso: (Double) -> Unit,
    onAdjustLongitud: (Double) -> Unit,
    onAdjustPerimetroCefalico: (Double) -> Unit,
    onAdjustPerimetroAbdominal: (Double) -> Unit = {},
    onSetPeso: (Double) -> Unit = {},
    onSetLongitud: (Double) -> Unit = {},
    onSetPerimetroCefalico: (Double) -> Unit = {},
    onPesoInputChange: (String) -> Unit = {},
    onLongitudInputChange: (String) -> Unit = {},
    onPerimetroCefalicoInputChange: (String) -> Unit = {},
    onPerimetroAbdominalInputChange: (String) -> Unit = {},
    onConfirmTermWithoutWeeks: () -> Unit = {},
    onOpenRegisterPatient: () -> Unit = {},
    onOpenEditPatient: () -> Unit = {},
    onOpenSwitchPatient: () -> Unit = {},
    onDismissSharedPatientError: () -> Unit = {},
    onRetryPatientMasterSave: () -> Unit = {},
    inlineNewPatientTrigger: Int = 0,
    onCreatePatientInline: suspend (CreatePatientMasterRequest) -> SharedPatientUiOperationResult = {
        SharedPatientUiOperationResult.RepositoryNotConfigured("Repositorio Room v4 no configurado.")
    },
    onUpdatePatientInline: suspend (DemographicChangeProposal) -> SharedPatientUiOperationResult = {
        SharedPatientUiOperationResult.RepositoryNotConfigured("Repositorio Room v4 no configurado.")
    },
    onRegisterPosteriorDniInline: suspend (String) -> SharedPatientUiOperationResult = {
        SharedPatientUiOperationResult.RepositoryNotConfigured("Repositorio Room v4 no configurado.")
    },
    onCorrectDniInline: suspend (String, String) -> SharedPatientUiOperationResult = { _, _ ->
        SharedPatientUiOperationResult.RepositoryNotConfigured("Repositorio Room v4 no configurado.")
    },
    onBeginInlineNewPatient: suspend () -> SharedPatientUiOperationResult = {
        SharedPatientUiOperationResult.ClearedToNoActivePatient("Listo para nuevo paciente.")
    },
    onRequestSwitchToConflictingPatient: suspend (String) -> SharedPatientUiOperationResult = {
        SharedPatientUiOperationResult.RepositoryNotConfigured("Repositorio Room v4 no configurado.")
    },
    onContinueToCurvas: () -> Unit,
    onOpenMenu: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activeMaster = state.activePatientMaster
    val hasValidPatientForOms = activeMaster != null && state.isChronologicalAgeVerifiable
    var showMissingPatientWarning by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(hasValidPatientForOms) {
        if (hasValidPatientForOms) {
            showMissingPatientWarning = false
        }
    }

    fun openCalendarPicker(currentValue: String, onSelected: (String) -> Unit) {
        val parsed = ClinicalAgeCalculator.parseDate(currentValue)
        val cal = Calendar.getInstance()
        val initYear = parsed?.year ?: cal.get(Calendar.YEAR)
        val initMonth = (parsed?.month ?: (cal.get(Calendar.MONTH) + 1)) - 1
        val initDay = parsed?.day ?: cal.get(Calendar.DAY_OF_MONTH)
        DatePickerDialog(
            context,
            { _, y, m, d ->
                onSelected(String.format(Locale.US, "%02d/%02d/%04d", d, m + 1, y))
            },
            initYear,
            initMonth,
            initDay
        ).show()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CalcScreenBg)
    ) {
        // Encabezado compacto
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = CircleShape,
                color = Color.White,
                shadowElevation = 1.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    MathGridIcon(tint = CalcNavy, modifier = Modifier.size(18.dp))
                }
            }

            Text(
                text = "Calculadora Antropométrica",
                color = CalcNavy,
                fontSize = 16.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            CredTopMenuButton(onClick = onOpenMenu)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // =========================================================================
            // BLOQUE 1: IDENTIFICACIÓN DEL PACIENTE (Edición y creación en sitio · Room v4)
            // =========================================================================
            CalculadoraInlinePatientIdentificationCard(
                state = state,
                inlineNewPatientTrigger = inlineNewPatientTrigger,
                onOpenSwitchPatient = onOpenSwitchPatient,
                onOpenBirthDatePicker = { currentValue, onSelected ->
                    openCalendarPicker(currentValue, onSelected)
                },
                onCreatePatient = onCreatePatientInline,
                onUpdatePatientGeneralData = onUpdatePatientInline,
                onRegisterPosteriorDni = onRegisterPosteriorDniInline,
                onCorrectDniAudited = onCorrectDniInline,
                onBeginInlineNewPatient = onBeginInlineNewPatient,
                onRequestSwitchToConflictingPatient = onRequestSwitchToConflictingPatient,
                onDismissSharedPatientError = onDismissSharedPatientError
            )

            // Resguardo clínico excepcional si una ficha maestra legada < 24m requiere confirmar condición al nacer
            if (activeMaster != null && state.isBirthMaturityConfirmationPendingInUnder24m) {
                PendingBirthMaturityCompactBanner(
                    chronologicalAgeLabel = state.edadCronologicaAMD,
                    onConfirmTermWithoutWeeks = onConfirmTermWithoutWeeks,
                    onActivatePreterm = onOpenEditPatient
                )
            }

            // =========================================================================
            // BLOQUE 2: MEDICIONES ANTROPOMÉTRICAS Y RESULTADOS OMS
            // =========================================================================
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = Color.White,
                shadowElevation = 1.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Encabezado compacto: MEDICIONES ANTROPOMÉTRICAS + contador de datos
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(CalcPillContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Straighten,
                                    contentDescription = "Mediciones Antropométricas",
                                    tint = CalcNavy,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "MEDICIONES ANTROPOMÉTRICAS",
                                color = CalcNavy,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.4.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        Surface(
                            shape = RoundedCornerShape(50),
                            color = CalcPillContainer
                        ) {
                            Text(
                                text = "${state.datosAntropometricosCount} datos",
                                color = SlateText,
                                fontSize = 10.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                                    .testTag("calculadora_datos_count_badge")
                            )
                        }
                    }

                    // Fecha de evaluación siempre visible como dato propio del control antropométrico
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = CalcSoftContainer,
                        border = BorderStroke(1.dp, CalcRowCardBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "F. EVALUACIÓN",
                                color = MutedText,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 0.4.sp
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                BasicTextField(
                                    value = state.fechaEvaluacion,
                                    onValueChange = onFechaEvaluacionChange,
                                    singleLine = true,
                                    cursorBrush = SolidColor(CalcNavy),
                                    textStyle = TextStyle(
                                        color = DarkText,
                                        fontSize = 14.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.ExtraBold,
                                        textAlign = TextAlign.End
                                    ),
                                    decorationBox = { innerTextField ->
                                        Box(contentAlignment = Alignment.CenterEnd) {
                                            if (state.fechaEvaluacion.isEmpty()) {
                                                Text(
                                                    text = "DD/MM/AAAA",
                                                    color = MutedText.copy(alpha = 0.55f),
                                                    fontSize = 14.5.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.ExtraBold
                                                )
                                            }
                                            innerTextField()
                                        }
                                    },
                                    modifier = Modifier
                                        .width(106.dp)
                                        .testTag("fecha_evaluacion_input")
                                )
                                IconButton(
                                    onClick = { openCalendarPicker(state.fechaEvaluacion, onFechaEvaluacionChange) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CalendarToday,
                                        contentDescription = "Seleccionar fecha de evaluación",
                                        tint = CalcNavy,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 1. Peso Corporal
                    AnthropometricMeasurementRow(
                        title = "Peso Corporal",
                        badgeText = null,
                        subtitle = "Balanza pediátrica",
                        inputValue = state.pesoInput,
                        placeholderText = "0.00",
                        unitText = "KG",
                        minusTag = "peso_minus_button",
                        plusTag = "peso_plus_button",
                        inputTag = "peso_input_field",
                        onMinus = { onAdjustPeso(-0.05) },
                        onPlus = { onAdjustPeso(0.05) },
                        onInputChange = onPesoInputChange
                    )

                    // 2. Longitud / Estatura (NTS N° 238: <2a Longitud/Infantómetro, ≥2a Estatura/Tallímetro)
                    val isUnder2Years = state.edadEfectivaMeses < 24
                    AnthropometricMeasurementRow(
                        title = if (isUnder2Years) "Longitud" else "Estatura",
                        badgeText = if (isUnder2Years) "<2a" else "≥2a",
                        subtitle = if (isUnder2Years) "Infantómetro" else "Tallímetro",
                        inputValue = state.longitudInput,
                        placeholderText = "0.0",
                        unitText = "CM",
                        minusTag = "longitud_minus_button",
                        plusTag = "longitud_plus_button",
                        inputTag = "longitud_input_field",
                        onMinus = { onAdjustLongitud(-0.2) },
                        onPlus = { onAdjustLongitud(0.2) },
                        onInputChange = onLongitudInputChange
                    )

                    // 3. Perímetro Cefálico (≤ 36m 0d) vs Perímetro Abdominal opcional (≥ 5 años / 60m)
                    val shouldShowHeadCircumference = !state.isHeadCircumferenceHiddenByAge
                    if (shouldShowHeadCircumference) {
                        AnthropometricMeasurementRow(
                            title = "Perím. Cefálico",
                            badgeText = null,
                            subtitle = "Cinta métrica",
                            inputValue = state.perimetroCefalicoInput,
                            placeholderText = "0.0",
                            unitText = "CM",
                            minusTag = "pc_minus_button",
                            plusTag = "pc_plus_button",
                            inputTag = "pc_input_field",
                            onMinus = { onAdjustPerimetroCefalico(-0.1) },
                            onPlus = { onAdjustPerimetroCefalico(0.1) },
                            onInputChange = onPerimetroCefalicoInputChange
                        )
                    }
                    if (state.isAbdominalCircumferenceEligibleAge) {
                        AnthropometricMeasurementRow(
                            title = "Perím. Abdominal",
                            badgeText = "Opcional",
                            subtitle = state.perimetroAbdominalScreeningText,
                            inputValue = state.perimetroAbdominalInput,
                            placeholderText = "0.0",
                            unitText = "CM",
                            minusTag = "pa_minus_button",
                            plusTag = "pa_plus_button",
                            inputTag = "pa_input_field",
                            onMinus = { onAdjustPerimetroAbdominal(-0.5) },
                            onPlus = { onAdjustPerimetroAbdominal(0.5) },
                            onInputChange = onPerimetroAbdominalInputChange
                        )
                    }

                    // Aviso explícito cuando la edad es > 19 años 0 meses (>= 229 meses)
                    if (state.isOver19YearsOutOfRange) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {}
                                .testTag("calculadora_over_12_notice_banner"),
                            shape = RoundedCornerShape(14.dp),
                            color = SoftAmberPill,
                            border = BorderStroke(1.dp, BorderAmber)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.WarningAmber,
                                    contentDescription = "Edad fuera del rango clínico 0 a 19 años",
                                    tint = WarningText,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Rango clínico cubierto: de 0 a 19 años 0 meses (IMC/E OMS 2007: 61 a 228 meses). La edad registrada (${state.edadEfectivaAMD}) supera el límite permitido.",
                                    color = WarningText,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 15.sp
                                )
                            }
                        }
                    }

                    // Resumen compacto de IMC, diagnóstico (P/T en <5a o IMC/E MINSA en 5-19a) y Z-Score OMS
                    val hasImcData = state.hasPesoIngresado && state.hasLongitudIngresada
                    val ptEval = state.evalPT
                    val imcEval = state.evalIMCE
                    val is5To11 = state.is5To19YearsOms
                    val isOver12 = state.isOver19YearsOutOfRange

                    val primaryBadgeLabel = when {
                        isOver12 -> "Fuera de rango (>19a)"
                        is5To11 -> when {
                            !hasImcData -> "Pendiente (IMC/E)"
                            activeMaster == null -> "Requiere paciente"
                            !imcEval.isReferenceAvailable -> if (state.edadEfectivaMeses == 60) "IMC/E desde 61m" else "IMC/E no disp."
                            else -> "${imcEval.shortClassification} (IMC/E)"
                        }
                        else -> when {
                            !hasImcData -> "Pendiente (P/T)"
                            activeMaster == null -> "Requiere paciente"
                            !state.isChronologicalAgeVerifiable -> "Datos incompletos"
                            !ptEval.isReferenceAvailable -> "Fuera de rango P/T"
                            ptEval.shortClassification == "Normal" -> "Eutrófico (P/T)"
                            else -> "${ptEval.shortClassification} (P/T)"
                        }
                    }
                    val (badgeBg, badgeTextCol, badgeBorderCol) = when {
                        isOver12 -> Triple(SoftAmberPill, WarningText, BorderAmber)
                        !hasImcData -> Triple(Color.White, SlateText, CalcRowCardBorder)
                        !hasValidPatientForOms -> Triple(SoftAmberPill, WarningText, BorderAmber)
                        is5To11 -> if (!imcEval.isReferenceAvailable) {
                            Triple(CalcPillContainer, SlateText, CalcRowCardBorder)
                        } else {
                            when (imcEval.severity) {
                                ClassificationSeverity.NORMAL -> Triple(SoftGreenBg, DarkGreenPill, BorderSoftGreen)
                                ClassificationSeverity.WARNING -> Triple(SoftAmberPill, WarningText, BorderAmber)
                                ClassificationSeverity.SEVERE -> Triple(SoftRedBg, DarkRedText, BorderSoftRed)
                            }
                        }
                        !ptEval.isReferenceAvailable -> Triple(CalcPillContainer, SlateText, CalcRowCardBorder)
                        else -> when (ptEval.severity) {
                            ClassificationSeverity.NORMAL -> Triple(SoftGreenBg, DarkGreenPill, BorderSoftGreen)
                            ClassificationSeverity.WARNING -> Triple(SoftAmberPill, WarningText, BorderAmber)
                            ClassificationSeverity.SEVERE -> Triple(SoftRedBg, DarkRedText, BorderSoftRed)
                        }
                    }

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = CalcSoftContainer
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    modifier = Modifier.size(36.dp),
                                    shape = CircleShape,
                                    color = Color.White,
                                    shadowElevation = 0.5.dp
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        ScaleDialIcon(
                                            tint = CalcNavy,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = "IMC CALCULADO",
                                        color = MutedText,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 0.4.sp
                                    )
                                    Text(
                                        text = buildAnnotatedString {
                                            withStyle(
                                                SpanStyle(
                                                    color = DarkText,
                                                    fontSize = 19.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Black
                                                )
                                            ) {
                                                append(if (hasImcData) state.imcCalculado.formatDecimal(1) else "--")
                                            }
                                            append(" ")
                                            withStyle(
                                                SpanStyle(
                                                    color = MutedText,
                                                    fontSize = 11.5.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            ) {
                                                append("kg/m²")
                                            }
                                        },
                                        maxLines = 1,
                                        modifier = Modifier.testTag("calculadora_imc_value")
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Column(horizontalAlignment = Alignment.End) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = badgeBg,
                                    border = BorderStroke(1.dp, badgeBorderCol)
                                ) {
                                    Text(
                                        text = primaryBadgeLabel,
                                        color = badgeTextCol,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                            .testTag("calculadora_pt_badge")
                                    )
                                }
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = when {
                                        !hasImcData -> "Z-Score: -- DE"
                                        activeMaster == null -> "OMS: Seleccione paciente"
                                        !state.isChronologicalAgeVerifiable -> "IMC/E: Edad no verificable"
                                        isOver12 -> "Ref. OMS: 0 a 19a 0m (IMC/E 61–228m)"
                                        !imcEval.isReferenceAvailable -> if (state.edadEfectivaMeses == 60) {
                                            "IMC/E OMS 2007: aplica 61–228m"
                                        } else {
                                            "IMC/E: No disp. (0–19a)"
                                        }
                                        is5To11 -> "Z-Score IMC/E: ${state.zScoreImc.formatSignedDecimal(2)} DE"
                                        else -> "Z-Score: ${state.zScoreImc.formatSignedDecimal(1)} DE"
                                    },
                                    color = MutedText,
                                    fontSize = 10.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("calculadora_imc_zscore_text")
                                )
                            }
                        }
                    }
                }
            }

            // Indicación breve cuando el profesional intenta calcular sin paciente o datos válidos
            if (showMissingPatientWarning && !hasValidPatientForOms) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calc_missing_patient_warning_banner"),
                    shape = RoundedCornerShape(14.dp),
                    color = SoftAmberPill,
                    border = BorderStroke(1.dp, BorderAmber)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = "Se requiere identificación válida del paciente",
                            tint = WarningText,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (activeMaster == null) {
                                "Registre o seleccione un paciente para calcular indicadores y curvas OMS."
                            } else {
                                "Complete la fecha de nacimiento en la ficha del paciente para calcular curvas OMS."
                            },
                            color = WarningText,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                if (activeMaster == null) {
                                    onOpenRegisterPatient()
                                } else {
                                    onOpenEditPatient()
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("calc_missing_patient_action_button")
                        ) {
                            Text(
                                text = if (activeMaster == null) "Nuevo paciente" else "Editar",
                                color = CalcNavy,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }

            // =========================================================================
            // ACCIÓN PRINCIPAL: Calcular y Ver Curvas OMS
            // =========================================================================
            Button(
                onClick = {
                    if (!hasValidPatientForOms) {
                        showMissingPatientWarning = true
                    } else {
                        onContinueToCurvas()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("continuar_curvas_button"),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = CalcNavy),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            DoubleWaveIcon(tint = Color.White, modifier = Modifier.size(17.dp))
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Calcular y Ver Curvas OMS",
                            color = Color.White,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Continuar",
                            tint = CalcNavy,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
private fun PendingBirthMaturityCompactBanner(
    chronologicalAgeLabel: String,
    onConfirmTermWithoutWeeks: () -> Unit,
    onActivatePreterm: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("calc_pending_birth_maturity_banner"),
        shape = RoundedCornerShape(14.dp),
        color = SoftAmberPill,
        border = BorderStroke(1.dp, BorderAmber)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(
                text = "Condición al nacer pendiente de confirmación",
                color = WarningText,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "Menor de 24m ($chronologicalAgeLabel): confirme si nació a término (≥ 37 sem) o pretérmino (< 37 sem con EG) antes de emitir resultados definitivos.",
                color = DarkText,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onConfirmTermWithoutWeeks)
                    .testTag("calc_confirm_term_no_weeks_button"),
                shape = RoundedCornerShape(10.dp),
                color = CalcNavy
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Verified,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Confirmar A término (sin semanas exactas)",
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onActivatePreterm)
                    .testTag("calc_activate_preterm_button"),
                shape = RoundedCornerShape(10.dp),
                color = Color.White,
                border = BorderStroke(1.dp, BorderAmber)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Registrar prematuridad y EG (< 37 sem)",
                        color = WarningText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}

@Composable
private fun AnthropometricMeasurementRow(
    title: String,
    badgeText: String?,
    subtitle: String,
    inputValue: String,
    placeholderText: String,
    unitText: String,
    minusTag: String,
    plusTag: String,
    inputTag: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onInputChange: (String) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = CalcRowCardBg,
        border = BorderStroke(1.dp, CalcRowCardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(CalcNavy)
                    )
                    Spacer(modifier = Modifier.width(7.dp))
                    Text(
                        text = title,
                        color = DarkText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (badgeText != null) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = CalcPillContainer
                        ) {
                            Text(
                                text = badgeText,
                                color = SlateText,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(1.dp)
                            .clickable(onClick = onMinus)
                            .testTag(minusTag)
                    )
                    Box(
                        modifier = Modifier
                            .size(1.dp)
                            .clickable(onClick = onPlus)
                            .testTag(plusTag)
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = MutedText,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            Surface(
                modifier = Modifier
                    .width(126.dp)
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
                color = CalcPillContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    BasicTextField(
                        value = inputValue,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == '.' || it == ',' }
                                .replace(',', '.')
                            onInputChange(filtered)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = TextStyle(
                            color = DarkText,
                            fontSize = 18.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center
                        ),
                        decorationBox = { innerTextField ->
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                if (inputValue.isEmpty()) {
                                    Text(
                                        text = placeholderText,
                                        color = Color(0xFFBCC6D4),
                                        fontSize = 17.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        textAlign = TextAlign.Center
                                    )
                                }
                                innerTextField()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag(inputTag)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = unitText,
                        color = MutedText,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun ScaleDialIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawLine(tint, Offset(w * 0.25f, h * 0.22f), Offset(w * 0.75f, h * 0.22f), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
        val body = Path().apply {
            moveTo(w * 0.30f, h * 0.36f)
            lineTo(w * 0.70f, h * 0.36f)
            lineTo(w * 0.80f, h * 0.84f)
            lineTo(w * 0.20f, h * 0.84f)
            close()
        }
        drawPath(body, color = tint, style = stroke)
        drawCircle(tint, radius = w * 0.13f, center = Offset(w * 0.50f, h * 0.60f), style = stroke)
    }
}

@Composable
private fun DoubleWaveIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val topWave = Path().apply {
            moveTo(w * 0.15f, h * 0.42f)
            lineTo(w * 0.38f, h * 0.24f)
            lineTo(w * 0.62f, h * 0.46f)
            lineTo(w * 0.85f, h * 0.26f)
        }
        val bottomWave = Path().apply {
            moveTo(w * 0.15f, h * 0.72f)
            lineTo(w * 0.38f, h * 0.54f)
            lineTo(w * 0.62f, h * 0.76f)
            lineTo(w * 0.85f, h * 0.56f)
        }
        drawPath(topWave, color = tint, style = stroke)
        drawPath(bottomWave, color = tint, style = stroke)
    }
}
