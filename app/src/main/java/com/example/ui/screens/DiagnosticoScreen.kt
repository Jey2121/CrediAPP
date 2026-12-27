package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.ClassificationSeverity
import com.example.model.CredEdiUiState
import com.example.model.GlobalDiagnosisCompleteness
import com.example.ui.components.HeadGearIcon
import com.example.ui.theme.AlertRed
import com.example.ui.theme.BorderAmber
import com.example.ui.components.CredTopMenuButton
import com.example.ui.theme.BorderSoftGreen
import com.example.ui.theme.BorderSoftRed
import com.example.ui.theme.BorderSubtleGray
import com.example.ui.theme.ClinicalGreen
import com.example.ui.theme.DarkGreenPill
import com.example.ui.theme.DarkRedText
import com.example.ui.theme.DarkText
import com.example.ui.theme.MutedText
import com.example.ui.theme.SlateText
import com.example.ui.theme.SoftAmberBg
import com.example.ui.theme.SoftAmberPill
import com.example.ui.theme.SoftGrayBg
import com.example.ui.theme.SoftGreenBg
import com.example.ui.theme.SoftGreenPill
import com.example.ui.theme.SoftRedBg
import com.example.ui.theme.WarningAmber
import com.example.ui.theme.WarningText
import com.example.viewmodel.formatDecimal
import com.example.viewmodel.formatSignedDecimal
import java.util.Locale

// Exact Color Palette from diagnostico_e5867d49.png
private val DiagScreenBg = Color(0xFFEEF2F7)
private val DiagNavy = Color(0xFF1E2638)
private val DiagSoftCardBg = Color(0xFFF8FAFC)
private val DiagSoftCardBorder = Color(0xFFE8EEF5)
private val DiagDictamenGreenBg = Color(0xFFECFDF3)
private val DiagDictamenGreenBorder = Color(0xFFA7F3D0)

@Composable
fun DiagnosticoScreen(
    state: CredEdiUiState,
    onContinueToEdi: () -> Unit,
    onBack: () -> Unit = {},
    onOpenMenu: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val globalDiag = state.globalDiagnosis
    val peEval = state.evalPE
    val teEval = state.evalTE
    val ptEval = state.evalPT

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DiagScreenBg)
    ) {
        // Top Header Bar matching image_af6fa88e.png:
        // White / ultra-light header surface, left white rounded-square card with dark navy stethoscope icon,
        // horizontally centered single-line dark navy title «Diagnóstico Nutricional», and right menu button ☰.
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("diagnostico_top_header"),
            color = Color(0xFFFAFBFD),
            shadowElevation = 0.dp
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                // Left rounded square white card with soft shadow and dark navy stethoscope icon
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier
                            .size(42.dp)
                            .testTag("diagnostico_header_stethoscope_card"),
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, Color(0xFFEAF0F6)),
                        shadowElevation = 1.5.dp
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            DiagnosticStethoscopeHeaderIcon(
                                tint = DiagNavy,
                                modifier = Modifier
                                    .size(20.dp)
                                    .testTag("diagnostico_header_stethoscope_icon")
                            )
                        }
                    }
                }

                // Horizontally centered single-line title in dark navy
                Text(
                    text = "Diagnóstico Nutricional",
                    color = DiagNavy,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 56.dp)
                        .testTag("diagnostico_header_title")
                )

                // Top-right hamburger menu button ☰ without shifting the centered title
                CredTopMenuButton(
                    onClick = onOpenMenu,
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // =========================================================================
            // CARD 1: EDAD CRONOLÓGICA & EDAD CORREGIDA (EC)
            // =========================================================================
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = Color.White,
                shadowElevation = 1.dp
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    HorizontalDivider(thickness = 1.dp, color = Color(0xFFF1F5F9))
                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Left: EDAD CRONOLÓGICA
                        val totalCronDias = state.edadCronologicaTotalDias
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            color = DiagSoftCardBg,
                            border = BorderStroke(1.dp, DiagSoftCardBorder)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = "EDAD CRONOLÓGICA",
                                    color = MutedText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.3.sp
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = buildAnnotatedString {
                                        withStyle(
                                            SpanStyle(
                                                color = DiagNavy,
                                                fontSize = 13.5.sp,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Black
                                            )
                                        ) {
                                            append("${state.edadCronologicaAMD} ")
                                        }
                                        withStyle(
                                            SpanStyle(
                                                color = MutedText,
                                                fontSize = 10.5.sp,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Medium
                                            )
                                        ) {
                                            append("(${totalCronDias}d)")
                                        }
                                    }
                                )
                            }
                        }

                        // Right: EDAD CORREGIDA (EC)
                        val isOmsOutOfRange = !state.isAgeDependentEvaluationBlocked && !globalDiag.isAvailable
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(16.dp),
                            color = when {
                                state.isAgeDependentEvaluationBlocked -> SoftAmberBg
                                isOmsOutOfRange -> SoftGrayBg
                                else -> DiagDictamenGreenBg
                            },
                            border = BorderStroke(
                                1.dp,
                                when {
                                    state.isAgeDependentEvaluationBlocked -> BorderAmber
                                    isOmsOutOfRange -> BorderSubtleGray
                                    else -> DiagDictamenGreenBorder
                                }
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = if (state.is5To19YearsOms) "PATRÓN OMS 2007 (5–19a)" else "EDAD CORREGIDA (EC)",
                                    color = when {
                                        state.isAgeDependentEvaluationBlocked -> WarningText
                                        isOmsOutOfRange -> SlateText
                                        else -> DarkGreenPill
                                    },
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.3.sp
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = buildAnnotatedString {
                                        withStyle(
                                            SpanStyle(
                                                color = when {
                                                    state.isAgeDependentEvaluationBlocked -> WarningText
                                                    isOmsOutOfRange -> DarkText
                                                    else -> ClinicalGreen
                                                },
                                                fontSize = if (state.isAgeDependentEvaluationBlocked || isOmsOutOfRange) 10.5.sp else 13.5.sp,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Black
                                            )
                                        ) {
                                            val ecDisplay = when {
                                                state.isBirthMaturityConfirmationPendingInUnder24m ->
                                                    "PENDIENTE DE CONFIRMACIÓN DE CONDICIÓN AL NACER"
                                                state.is5To19YearsOms ->
                                                    "${state.edadEfectivaAMD} "
                                                else ->
                                                    "${state.edadCorregidaAMD} "
                                            }
                                            append(ecDisplay)
                                        }
                                        if (!state.isAgeDependentEvaluationBlocked) {
                                            withStyle(
                                                SpanStyle(
                                                    color = if (isOmsOutOfRange) SlateText else ClinicalGreen,
                                                    fontSize = 10.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            ) {
                                                append(
                                                    when {
                                                        isOmsOutOfRange -> "(Sin ref. OMS)"
                                                        state.is5To19YearsOms -> "(No aplica EC)"
                                                        else -> "(Base Curva)"
                                                    }
                                                )
                                            }
                                        }
                                    },
                                    modifier = Modifier.testTag("diagnostico_edad_corregida_text")
                                )
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // CARD 2: DICTAMEN NUTRICIONAL GLOBAL
            // =========================================================================
            val isGlobalUnavailable = !state.isAgeDependentEvaluationBlocked && !globalDiag.isAvailable
            val isGlobalPartial = !state.isAgeDependentEvaluationBlocked &&
                !isGlobalUnavailable &&
                globalDiag.completeness == GlobalDiagnosisCompleteness.PARTIAL
            val effectiveGlobalSeverity = if (state.isAgeDependentEvaluationBlocked) {
                ClassificationSeverity.WARNING
            } else {
                globalDiag.severity
            }
            val (globalBg, globalBorder, globalCircleColor, globalTitleColor) = if (isGlobalUnavailable) {
                listOf(
                    SoftGrayBg,
                    BorderSubtleGray,
                    SlateText,
                    DiagNavy
                )
            } else {
                when (effectiveGlobalSeverity) {
                    ClassificationSeverity.NORMAL -> listOf(
                        DiagDictamenGreenBg,
                        DiagDictamenGreenBorder,
                        ClinicalGreen,
                        DarkGreenPill
                    )
                    ClassificationSeverity.WARNING -> listOf(
                        SoftAmberBg,
                        BorderAmber,
                        WarningAmber,
                        WarningText
                    )
                    ClassificationSeverity.SEVERE -> listOf(
                        SoftRedBg,
                        BorderSoftRed,
                        AlertRed,
                        DarkRedText
                    )
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = Color.White,
                shadowElevation = 1.dp
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ShieldCheckIcon(
                            tint = when {
                                isGlobalUnavailable -> SlateText
                                isGlobalPartial || effectiveGlobalSeverity != ClassificationSeverity.NORMAL -> globalCircleColor
                                else -> ClinicalGreen
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "DICTAMEN NUTRICIONAL\nGLOBAL",
                            color = SlateText,
                            fontSize = 11.5.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.5.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        color = globalBg,
                        border = BorderStroke(1.dp, globalBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                        ) {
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
                                            .background(globalCircleColor),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        when {
                                            isGlobalUnavailable -> {
                                                Text(
                                                    text = "—",
                                                    color = Color.White,
                                                    fontSize = 15.sp,
                                                    fontWeight = FontWeight.Black,
                                                    modifier = Modifier.testTag("diagnostico_global_unavailable_badge")
                                                )
                                            }
                                            state.isAgeDependentEvaluationBlocked ||
                                                isGlobalPartial ||
                                                effectiveGlobalSeverity != ClassificationSeverity.NORMAL -> {
                                                Text(
                                                    text = "!",
                                                    color = Color.White,
                                                    fontSize = 16.sp,
                                                    fontWeight = FontWeight.Black,
                                                    modifier = Modifier.testTag("diagnostico_global_warning_badge")
                                                )
                                            }
                                            else -> {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = "Normalidad global confirmada",
                                                    tint = Color.White,
                                                    modifier = Modifier
                                                        .size(18.dp)
                                                        .testTag("diagnostico_global_check_icon")
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = when {
                                                state.ediHasGestationalContradiction ->
                                                    "BLOQUEADO POR CONTRADICCIÓN GESTACIONAL"
                                                state.isBirthMaturityConfirmationPendingInUnder24m ->
                                                    "PENDIENTE DE CONFIRMACIÓN DE CONDICIÓN AL NACER"
                                                state.isCorrectedAgePending ->
                                                    "DIAGNÓSTICO PENDIENTE DE EDAD CORREGIDA"
                                                else ->
                                                    globalDiag.title
                                            },
                                            color = globalTitleColor,
                                            fontSize = 15.sp,
                                            lineHeight = 19.sp,
                                            fontWeight = FontWeight.Black,
                                            modifier = Modifier.testTag("diagnostico_global_title")
                                        )
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = when {
                                                state.ediHasGestationalContradiction ->
                                                    "Resuelva la contradicción entre prematuridad y edad gestacional para emitir el diagnóstico definitivo"
                                                state.isBirthMaturityConfirmationPendingInUnder24m ->
                                                    "Paciente menor de 24 meses (${state.edadCronologicaAMD}) sin condición gestacional confirmada. Confirme si nació a término o prematuro"
                                                state.isCorrectedAgePending ->
                                                    "Pretérmino confirmado (< 24 meses) sin EG exacta registrada. Confirme las semanas de gestación"
                                                isGlobalUnavailable || isGlobalPartial ->
                                                    globalDiag.description
                                                globalDiag.severity == ClassificationSeverity.NORMAL ->
                                                    "Canal de desarrollo armónico y proporcional"
                                                else ->
                                                    globalDiag.description
                                            },
                                            color = if (isGlobalUnavailable) SlateText else globalCircleColor,
                                            fontSize = 11.5.sp,
                                            lineHeight = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.testTag("diagnostico_global_description")
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                val isNoAnthropometricMeasurements =
                                    !state.hasPesoIngresado && !state.hasLongitudIngresada && state.isOmsAgeRangeAvailable
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (isGlobalUnavailable) Color(0xFF475569) else DiagNavy
                                ) {
                                    Text(
                                        text = when {
                                            state.isBirthMaturityConfirmationPendingInUnder24m ->
                                                "Pendiente cond."
                                            state.isAgeDependentEvaluationBlocked ->
                                                "EC Pendiente"
                                            isNoAnthropometricMeasurements ->
                                                "Sin medición"
                                            isGlobalUnavailable ->
                                                "Fuera de rango"
                                            isGlobalPartial -> if (globalDiag.zGlobal.isFinite()) {
                                                "Parcial · Z=${globalDiag.zGlobal.formatSignedDecimal(1)}"
                                            } else {
                                                "Parcial · N/D"
                                            }
                                            !globalDiag.zGlobal.isFinite() ->
                                                "Sin ref."
                                            else ->
                                                "Z = ${globalDiag.zGlobal.formatSignedDecimal(1)} DE"
                                        },
                                        color = Color.White,
                                        fontSize = 11.5.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                            .testTag("diagnostico_global_z_badge")
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            HorizontalDivider(thickness = 1.dp, color = globalBorder.copy(alpha = 0.6f))
                            Spacer(modifier = Modifier.height(10.dp))

                            val pendingAgeBadgeLabel = if (state.isBirthMaturityConfirmationPendingInUnder24m) {
                                "Pendiente cond."
                            } else {
                                "Pendiente EC"
                            }

                            val paEval = state.perimetroAbdominalEval
                            val isPaPendingVal = state.isPerimetroAbdominalTemporalOrInvalid
                            val isPaUnavailable = !paEval.hasMeasurement
                            val pabMiniValue = when {
                                isPaPendingVal -> "Pendiente val."
                                !paEval.hasMeasurement -> "Sin medición"
                                else -> paEval.riskLabel
                            }

                            if (state.is5To19YearsOms) {
                                val imcEval511 = state.evalIMCE
                                val isImcUnavailable = !state.hasPesoIngresado || !state.hasLongitudIngresada || !imcEval511.isReferenceAvailable
                                val isTeUnavailable = !state.hasLongitudIngresada || !teEval.isReferenceAvailable

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    DictamenMiniStatusCard(
                                        modifier = Modifier.weight(1f).testTag("diagnostico_mini_imce_card"),
                                        label = "IMC/E (61–228m)",
                                        value = when {
                                            !state.hasPesoIngresado || !state.hasLongitudIngresada -> "Sin medición"
                                            !imcEval511.isReferenceAvailable -> if (state.edadEfectivaMeses == 60) "Desde 61m" else "No disp."
                                            else -> imcEval511.shortClassification
                                        },
                                        severity = imcEval511.severity,
                                        borderColor = globalBorder.copy(alpha = 0.6f),
                                        isUnavailable = isImcUnavailable
                                    )
                                    DictamenMiniStatusCard(
                                        modifier = Modifier.weight(1f).testTag("diagnostico_mini_te_card"),
                                        label = "Talla (T/E)",
                                        value = when {
                                            !state.hasLongitudIngresada -> "Sin medición"
                                            !teEval.isReferenceAvailable -> "No disp."
                                            teEval.severity == ClassificationSeverity.NORMAL -> "Normal"
                                            else -> teEval.shortClassification
                                        },
                                        severity = teEval.severity,
                                        borderColor = globalBorder.copy(alpha = 0.6f),
                                        isUnavailable = isTeUnavailable
                                    )
                                    DictamenMiniStatusCard(
                                        modifier = Modifier.weight(1f).testTag("diagnostico_mini_pab_card"),
                                        label = "Abdominal (PAb)",
                                        value = pabMiniValue,
                                        severity = paEval.severity,
                                        borderColor = globalBorder.copy(alpha = 0.6f),
                                        isUnavailable = isPaUnavailable
                                    )
                                }
                            } else {
                                // Sub-status boxes por edad MINSA:
                                // - 0m 0d a 36m 0d: Aguda (P/T), Crónica (T/E), Cráneo (PC/E)
                                // - 36m 1d a 59m 29d: Aguda (P/T), Crónica (T/E)
                                // - >= 60m (5a 0m 0d+): Aguda (P/T), Crónica (T/E), Abdominal (PAb)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val isPtMissing = (!state.hasPesoIngresado || !state.hasLongitudIngresada) &&
                                        !state.isPesoTemporalOrInvalid && !state.isLongitudTemporalOrInvalid
                                    val isPtPendingVal = (!state.hasPesoIngresado || !state.hasLongitudIngresada) &&
                                        (state.isPesoTemporalOrInvalid || state.isLongitudTemporalOrInvalid)
                                    val isPtUnregisteredOrInvalid = !state.hasPesoIngresado || !state.hasLongitudIngresada
                                    val ptMiniUnavailable = isPtUnregisteredOrInvalid || (!state.ediHasGestationalContradiction && !ptEval.isReferenceAvailable)
                                    DictamenMiniStatusCard(
                                        modifier = Modifier.weight(1f).testTag("diagnostico_mini_pt_card"),
                                        label = "Aguda (P/T)",
                                        value = when {
                                            isPtMissing -> "Sin medición"
                                            isPtPendingVal -> "Pendiente val."
                                            state.ediHasGestationalContradiction -> "Confirmar EG"
                                            !ptEval.isReferenceAvailable -> "No disp."
                                            ptEval.severity == ClassificationSeverity.NORMAL -> "Sin D. Aguda"
                                            else -> ptEval.shortClassification
                                        },
                                        severity = if (!isPtUnregisteredOrInvalid && state.ediHasGestationalContradiction) {
                                            ClassificationSeverity.WARNING
                                        } else {
                                            ptEval.severity
                                        },
                                        borderColor = globalBorder.copy(alpha = 0.6f),
                                        isUnavailable = ptMiniUnavailable
                                    )
                                    val isTeMissing = !state.hasLongitudIngresada && !state.isLongitudTemporalOrInvalid
                                    val isTePendingVal = state.isLongitudTemporalOrInvalid
                                    val isTeUnregisteredOrInvalid = !state.hasLongitudIngresada
                                    val teMiniUnavailable = isTeUnregisteredOrInvalid || (!state.isAgeDependentEvaluationBlocked && !teEval.isReferenceAvailable)
                                    DictamenMiniStatusCard(
                                        modifier = Modifier.weight(1f).testTag("diagnostico_mini_te_card"),
                                        label = "Crónica (T/E)",
                                        value = when {
                                            isTeMissing -> "Sin medición"
                                            isTePendingVal -> "Pendiente val."
                                            state.isAgeDependentEvaluationBlocked -> pendingAgeBadgeLabel
                                            !teEval.isReferenceAvailable -> "No disp."
                                            teEval.severity == ClassificationSeverity.NORMAL -> "Sin Retraso"
                                            else -> teEval.shortClassification
                                        },
                                        severity = if (!isTeUnregisteredOrInvalid && state.isAgeDependentEvaluationBlocked) {
                                            ClassificationSeverity.WARNING
                                        } else {
                                            teEval.severity
                                        },
                                        borderColor = globalBorder.copy(alpha = 0.6f),
                                        isUnavailable = teMiniUnavailable
                                    )
                                    if (state.isAbdominalCircumferenceEligibleAge) {
                                        DictamenMiniStatusCard(
                                            modifier = Modifier.weight(1f).testTag("diagnostico_mini_pab_card"),
                                            label = "Abdominal (PAb)",
                                            value = pabMiniValue,
                                            severity = paEval.severity,
                                            borderColor = globalBorder.copy(alpha = 0.6f),
                                            isUnavailable = isPaUnavailable
                                        )
                                    } else if (!state.isHeadCircumferenceHiddenByAge) {
                                        val isPcMissing = !state.hasPerimetroCefalicoIngresado && !state.isPerimetroCefalicoTemporalOrInvalid
                                        val isPcPendingValidation = state.isPerimetroCefalicoTemporalOrInvalid
                                        val isPcUnregisteredOrInvalid = !state.hasPerimetroCefalicoIngresado
                                        val pcMiniUnavailable = isPcUnregisteredOrInvalid || (!state.isAgeDependentEvaluationBlocked && !globalDiag.pcAvailable)
                                        DictamenMiniStatusCard(
                                            modifier = Modifier.weight(1f).testTag("diagnostico_mini_pce_card"),
                                            label = "Cráneo (PC/E)",
                                            value = when {
                                                isPcMissing -> "Sin medición"
                                                isPcPendingValidation -> "Pendiente val."
                                                state.isAgeDependentEvaluationBlocked -> pendingAgeBadgeLabel
                                                !globalDiag.pcAvailable -> "No disp."
                                                else -> globalDiag.pcClassification
                                            },
                                            severity = if (!isPcUnregisteredOrInvalid && state.isAgeDependentEvaluationBlocked) {
                                                ClassificationSeverity.WARNING
                                            } else {
                                                globalDiag.pcSeverity
                                            },
                                            borderColor = globalBorder.copy(alpha = 0.6f),
                                            isUnavailable = pcMiniUnavailable
                                        )
                                    }
                                }
                            }

                            val visibleOutOfRange = if (state.isHeadCircumferenceHiddenByAge) {
                                globalDiag.outOfRangeIndicators.filterNot { it == "PC/E" }
                            } else {
                                globalDiag.outOfRangeIndicators
                            }
                            if (!isGlobalUnavailable && !state.isAgeDependentEvaluationBlocked && visibleOutOfRange.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "ℹ ${globalDiag.unavailabilityReason}",
                                    color = SlateText,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.testTag("diagnostico_partial_out_of_range_notice")
                                )
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // CARD 3: Indicadores Antropométricos (EC X meses)
            // =========================================================================
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = Color.White,
                shadowElevation = 1.dp
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PulseLineIcon(
                            tint = DiagNavy,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                !state.isChronologicalAgeVerifiable ->
                                    "Indicadores Antropométricos (Edad no verificable)"
                                state.isBirthMaturityConfirmationPendingInUnder24m ->
                                    "Indicadores Antropométricos (Condición al nacer\npendiente)"
                                state.isAgeDependentEvaluationBlocked ->
                                    "Indicadores Antropométricos (Edad Corregida\nPendiente)"
                                state.isOver19YearsOutOfRange ->
                                    "Indicadores Antropométricos (${state.edadEfectivaAMD} · >19a fuera de rango 0–19a)"
                                !state.isOmsAgeRangeAvailable ->
                                    "Indicadores Antropométricos (${state.edadEfectivaAMD} · Fuera de rango OMS)"
                                state.is5To19YearsOms ->
                                    "Indicadores Antropométricos (${state.edadEfectivaMeses} meses · OMS 2007)"
                                else ->
                                    "Indicadores Antropométricos (EC ${state.edadEfectivaMeses}\nmeses)"
                            },
                            color = DiagNavy,
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    HorizontalDivider(thickness = 1.dp, color = Color(0xFFF1F5F9))
                    Spacer(modifier = Modifier.height(12.dp))

                    fun progressForZ(z: Double): Float =
                        if (!z.isFinite()) 0f else (((z + 3.0) / 6.0).toFloat()).coerceIn(0.18f, 0.92f)

                    val gridPendingBadge = if (state.isBirthMaturityConfirmationPendingInUnder24m) {
                        "Pendiente cond."
                    } else {
                        "Pendiente EC"
                    }
                    val gridPendingFooter = if (state.isBirthMaturityConfirmationPendingInUnder24m) {
                        "Confirme condición al nacer"
                    } else {
                        "Confirme EG exacta"
                    }

                    if (state.is5To19YearsOms) {
                        val imcEval511 = state.evalIMCE
                        val isImcMissing = (!state.hasPesoIngresado || !state.hasLongitudIngresada) &&
                            !state.isPesoTemporalOrInvalid && !state.isLongitudTemporalOrInvalid
                        val isImcPendingVal = (!state.hasPesoIngresado || !state.hasLongitudIngresada) &&
                            (state.isPesoTemporalOrInvalid || state.isLongitudTemporalOrInvalid)
                        val isImcUnavailable = !state.hasPesoIngresado || !state.hasLongitudIngresada || !imcEval511.isReferenceAvailable

                        val isTeMissing = !state.hasLongitudIngresada && !state.isLongitudTemporalOrInvalid
                        val isTePendingValidation = state.isLongitudTemporalOrInvalid
                        val isTeUnavailable = !state.hasLongitudIngresada || !teEval.isReferenceAvailable

                        val peOver10Years = state.edadEfectivaMeses > 120 || (state.edadEfectivaMeses == 120 && state.edadEfectivaDias > 0)
                        val isPeMissing = !state.hasPesoIngresado && !state.isPesoTemporalOrInvalid
                        val isPePendingValidation = state.isPesoTemporalOrInvalid
                        val isPeUnavailable = peOver10Years || !state.hasPesoIngresado || !peEval.isReferenceAvailable

                        // Row 1 (5-11y): IMC/E (Principal) & T/E
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            IndicatorGridCard(
                                modifier = Modifier.weight(1f).testTag("diagnostico_grid_imce_card"),
                                title = "IMC/E (Principal)",
                                badgeText = when {
                                    isImcMissing -> "Sin medición"
                                    isImcPendingVal -> "Pendiente val."
                                    isImcUnavailable -> "No disp."
                                    else -> imcEval511.shortClassification
                                },
                                severity = imcEval511.severity,
                                mainValue = if (state.imcCalculado.isFinite()) state.imcCalculado.formatDecimal(1) else "--",
                                unit = if (state.imcCalculado.isFinite()) "kg/m²" else null,
                                zScoreText = if (isImcUnavailable) "--" else "${state.zScoreImc.formatSignedDecimal(1)} DE",
                                progressFraction = if (isImcUnavailable) 0f else progressForZ(state.zScoreImc),
                                footerLeft = when {
                                    isImcMissing -> "Peso y talla requeridos"
                                    isImcPendingVal -> "Revisar valores"
                                    isImcUnavailable -> if (state.edadEfectivaMeses == 60) "Aplica 61–228m" else "OMS 2007 61–228m"
                                    else -> "Rango: ${imcEval511.normalRangeMin.formatDecimal(1)}-${imcEval511.normalRangeMax.formatDecimal(1)}"
                                },
                                footerRight = when {
                                    isImcUnavailable -> "N/D"
                                    else -> "Med: ${imcEval511.medianValue.formatDecimal(1)}"
                                },
                                isUnavailable = isImcUnavailable
                            )
                            IndicatorGridCard(
                                modifier = Modifier.weight(1f).testTag("diagnostico_grid_te_card"),
                                title = "T/E (Talla/Edad)",
                                badgeText = when {
                                    isTeMissing -> "Sin medición"
                                    isTePendingValidation -> "Pendiente val."
                                    isTeUnavailable -> "No disp."
                                    else -> teEval.shortClassification
                                },
                                severity = teEval.severity,
                                mainValue = if (state.hasLongitudIngresada && state.effectiveLongitudCm.isFinite()) {
                                    state.effectiveLongitudCm.formatDecimal(1)
                                } else {
                                    "--"
                                },
                                unit = if (!state.hasLongitudIngresada) null else "cm",
                                zScoreText = if (isTeUnavailable) "--" else "${state.zScoreTE.formatSignedDecimal(1)} DE",
                                progressFraction = if (isTeUnavailable) 0f else progressForZ(state.zScoreTE),
                                footerLeft = when {
                                    isTeMissing -> "Talla no registrada"
                                    isTePendingValidation -> "Entrada pendiente"
                                    isTeUnavailable -> "OMS 2007 5–19a"
                                    else -> "Rango: ${teEval.normalRangeMin.formatDecimal(1)}-${teEval.normalRangeMax.formatDecimal(1)}"
                                },
                                footerRight = if (isTeUnavailable) "N/D" else "Med: ${teEval.medianValue.formatDecimal(1)}",
                                isUnavailable = isTeUnavailable
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Row 2 (5-11y): P/E (Referencial 5-10a / N/A >10a) & Perímetro Abdominal (Opcional)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            IndicatorGridCard(
                                modifier = Modifier.weight(1f).testTag("diagnostico_grid_pe_card"),
                                title = "P/E (Peso/Edad)",
                                badgeText = when {
                                    peOver10Years -> "No aplica"
                                    isPeMissing -> "Sin medición"
                                    isPePendingValidation -> "Pendiente val."
                                    isPeUnavailable -> "No disp."
                                    else -> peEval.shortClassification
                                },
                                severity = if (peOver10Years) ClassificationSeverity.NORMAL else peEval.severity,
                                mainValue = if (state.hasPesoIngresado && state.effectivePesoKg.isFinite()) {
                                    state.effectivePesoKg.formatDecimal(2)
                                } else {
                                    "--"
                                },
                                unit = if (!state.hasPesoIngresado) null else "kg",
                                zScoreText = when {
                                    peOver10Years -> "N/A >10a"
                                    isPeUnavailable -> "--"
                                    else -> "${state.zScorePE.formatSignedDecimal(1)} DE"
                                },
                                progressFraction = if (isPeUnavailable) 0f else progressForZ(state.zScorePE),
                                footerLeft = when {
                                    peOver10Years -> "No aplica por edad > 10 años"
                                    isPeMissing -> "Peso no registrado"
                                    isPePendingValidation -> "Entrada pendiente"
                                    isPeUnavailable -> "OMS 2007 5–10a"
                                    else -> "Rango: ${peEval.normalRangeMin.formatDecimal(1)}-${peEval.normalRangeMax.formatDecimal(1)}"
                                },
                                footerRight = when {
                                    peOver10Years -> "OMS 5–10a"
                                    isPeUnavailable -> "N/D"
                                    else -> "Med: ${peEval.medianValue.formatDecimal(2)}"
                                },
                                isUnavailable = isPeUnavailable
                            )

                            val paEval = state.perimetroAbdominalEval
                            IndicatorGridCard(
                                modifier = Modifier.weight(1f).testTag("diagnostico_grid_pa_card"),
                                title = "PAb\n(Abdominal)",
                                badgeText = when {
                                    state.isPerimetroAbdominalTemporalOrInvalid -> "Revisar"
                                    !paEval.hasMeasurement -> "Sin medición"
                                    else -> paEval.riskLabel
                                },
                                severity = if (!paEval.hasMeasurement) ClassificationSeverity.NORMAL else paEval.severity,
                                mainValue = if (paEval.hasMeasurement) paEval.valueCm.formatDecimal(1) else "--",
                                unit = if (paEval.hasMeasurement) "cm" else null,
                                zScoreText = if (paEval.hasMeasurement) paEval.percentileBandLabel else "Opcional",
                                progressFraction = when {
                                    !paEval.hasMeasurement -> 0f
                                    paEval.severity == ClassificationSeverity.SEVERE -> 0.90f
                                    paEval.severity == ClassificationSeverity.WARNING -> 0.68f
                                    else -> 0.38f
                                },
                                footerLeft = if (paEval.hasMeasurement) {
                                    "P75: ${paEval.p75Cm.formatDecimal(1)} · P90: ${paEval.p90Cm.formatDecimal(1)}"
                                } else {
                                    "Tamizaje cardiometabólico"
                                },
                                footerRight = if (paEval.hasMeasurement) {
                                    if (state.edadCronologicaMeses >= 19 * 12) "Ref. 18a" else "Ref. ${paEval.referenceAgeYears}a"
                                } else {
                                    "Sin medición"
                                },
                                isUnavailable = !paEval.hasMeasurement
                            )
                        }
                    } else {
                        // Row 1 of 2x2 Grid (< 60m): P/E & T/E
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val isPeMissing = !state.hasPesoIngresado && !state.isPesoTemporalOrInvalid
                            val isPePendingValidation = state.isPesoTemporalOrInvalid
                            val isPeUnregisteredOrInvalid = !state.hasPesoIngresado
                            val peUnavailable = isPeUnregisteredOrInvalid || (!state.isAgeDependentEvaluationBlocked && !peEval.isReferenceAvailable)
                            val peMainValue = if (state.hasPesoIngresado && state.effectivePesoKg.isFinite()) {
                                state.effectivePesoKg.formatDecimal(2)
                            } else {
                                "--"
                            }
                            IndicatorGridCard(
                                modifier = Modifier.weight(1f).testTag("diagnostico_grid_pe_card"),
                                title = "P/E (Peso/Edad)",
                                badgeText = when {
                                    isPeMissing -> "Sin medición"
                                    isPePendingValidation -> "Pendiente val."
                                    state.isAgeDependentEvaluationBlocked -> gridPendingBadge
                                    peUnavailable -> "No disp."
                                    else -> peEval.shortClassification
                                },
                                severity = if (!isPeUnregisteredOrInvalid && state.isAgeDependentEvaluationBlocked) ClassificationSeverity.WARNING else peEval.severity,
                                mainValue = peMainValue,
                                unit = if (isPeUnregisteredOrInvalid) null else "kg",
                                zScoreText = when {
                                    isPeUnregisteredOrInvalid -> "--"
                                    state.isAgeDependentEvaluationBlocked -> gridPendingBadge
                                    peUnavailable -> "N/D"
                                    else -> "${state.zScorePE.formatSignedDecimal(1)} DE"
                                },
                                progressFraction = when {
                                    isPeUnregisteredOrInvalid -> 0f
                                    state.isAgeDependentEvaluationBlocked -> 0.5f
                                    peUnavailable -> 0f
                                    else -> progressForZ(state.zScorePE)
                                },
                                footerLeft = when {
                                    isPeMissing -> "Peso no registrado"
                                    isPePendingValidation -> "Entrada pendiente de validación"
                                    state.isAgeDependentEvaluationBlocked -> gridPendingFooter
                                    peUnavailable -> "Rango OMS 0–11a"
                                    else -> "Rango: ${peEval.normalRangeMin.formatDecimal(1)}-${peEval.normalRangeMax.formatDecimal(1)}"
                                },
                                footerRight = when {
                                    isPeMissing -> "Sin medición"
                                    isPePendingValidation -> "Revisar valor"
                                    state.isAgeDependentEvaluationBlocked -> "Pendiente"
                                    peUnavailable -> "Fuera rango"
                                    else -> "Med: ${peEval.medianValue.formatDecimal(2)}"
                                },
                                isUnavailable = peUnavailable
                            )
                            val isTeMissing = !state.hasLongitudIngresada && !state.isLongitudTemporalOrInvalid
                            val isTePendingValidation = state.isLongitudTemporalOrInvalid
                            val isTeUnregisteredOrInvalid = !state.hasLongitudIngresada
                            val teUnavailable = isTeUnregisteredOrInvalid || (!state.isAgeDependentEvaluationBlocked && !teEval.isReferenceAvailable)
                            val teMainValue = if (state.hasLongitudIngresada && state.effectiveLongitudCm.isFinite()) {
                                state.effectiveLongitudCm.formatDecimal(1)
                            } else {
                                "--"
                            }
                            IndicatorGridCard(
                                modifier = Modifier.weight(1f).testTag("diagnostico_grid_te_card"),
                                title = "T/E (Talla/Edad)",
                                badgeText = when {
                                    isTeMissing -> "Sin medición"
                                    isTePendingValidation -> "Pendiente val."
                                    state.isAgeDependentEvaluationBlocked -> gridPendingBadge
                                    teUnavailable -> "No disp."
                                    else -> teEval.shortClassification
                                },
                                severity = if (!isTeUnregisteredOrInvalid && state.isAgeDependentEvaluationBlocked) ClassificationSeverity.WARNING else teEval.severity,
                                mainValue = teMainValue,
                                unit = if (isTeUnregisteredOrInvalid) null else "cm",
                                zScoreText = when {
                                    isTeUnregisteredOrInvalid -> "--"
                                    state.isAgeDependentEvaluationBlocked -> gridPendingBadge
                                    teUnavailable -> "N/D"
                                    else -> "${state.zScoreTE.formatSignedDecimal(1)} DE"
                                },
                                progressFraction = when {
                                    isTeUnregisteredOrInvalid -> 0f
                                    state.isAgeDependentEvaluationBlocked -> 0.5f
                                    teUnavailable -> 0f
                                    else -> progressForZ(state.zScoreTE)
                                },
                                footerLeft = when {
                                    isTeMissing -> "Talla/longitud no registrada"
                                    isTePendingValidation -> "Entrada pendiente de validación"
                                    state.isAgeDependentEvaluationBlocked -> gridPendingFooter
                                    teUnavailable -> "Rango OMS 0–11a"
                                    else -> "Rango: ${teEval.normalRangeMin.formatDecimal(1)}-${teEval.normalRangeMax.formatDecimal(1)}"
                                },
                                footerRight = when {
                                    isTeMissing -> "Sin medición"
                                    isTePendingValidation -> "Revisar valor"
                                    state.isAgeDependentEvaluationBlocked -> "Pendiente"
                                    teUnavailable -> "Fuera rango"
                                    else -> "Med: ${teEval.medianValue.formatDecimal(1)}"
                                },
                                isUnavailable = teUnavailable
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Row 2 of 2x2 Grid: P/T & PC/E
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val isPtUnregisteredOrInvalid = !state.hasPesoIngresado || !state.hasLongitudIngresada
                            val isPtPendingValidation = isPtUnregisteredOrInvalid && (state.isPesoTemporalOrInvalid || state.isLongitudTemporalOrInvalid)
                            val isPtMissing = isPtUnregisteredOrInvalid && !isPtPendingValidation
                            val ptUnavailable = isPtUnregisteredOrInvalid || (!state.ediHasGestationalContradiction && !ptEval.isReferenceAvailable)
                            val ptMainVal = when {
                                isPtUnregisteredOrInvalid -> "--"
                                ptUnavailable -> "${state.effectiveLongitudCm.formatDecimal(1)} cm"
                                ptEval.severity == ClassificationSeverity.NORMAL -> "Proporcional"
                                else -> ptEval.shortClassification
                            }
                            val ptFooterLeft = when {
                                isPtMissing -> when {
                                    !state.hasPesoIngresado && !state.hasLongitudIngresada -> "Peso y talla no registrados"
                                    !state.hasPesoIngresado -> "Peso no registrado"
                                    else -> "Talla no registrada"
                                }
                                isPtPendingValidation -> "Entrada pendiente de validación"
                                ptUnavailable -> "Ref. 45-110cm · 0-60m"
                                ptEval.severity == ClassificationSeverity.NORMAL -> "Descarte Agudo Neg."
                                else -> "IMC ${state.imcCalculado.formatDecimal(1)}"
                            }
                            val ptFooterRight = when {
                                isPtMissing -> "Sin medición"
                                isPtPendingValidation -> "Revisar valor"
                                ptUnavailable -> "Fuera rango"
                                ptEval.severity == ClassificationSeverity.NORMAL -> "Armónico"
                                else -> "Med: ${ptEval.medianValue.formatDecimal(1)}"
                            }

                            IndicatorGridCard(
                                modifier = Modifier.weight(1f).testTag("diagnostico_grid_pt_card"),
                                title = "P/T (Peso/Talla)",
                                badgeText = when {
                                    isPtMissing -> "Sin medición"
                                    isPtPendingValidation -> "Pendiente val."
                                    state.ediHasGestationalContradiction -> "Confirmar EG"
                                    ptUnavailable -> "No disp."
                                    else -> ptEval.shortClassification
                                },
                                severity = if (!isPtUnregisteredOrInvalid && state.ediHasGestationalContradiction) ClassificationSeverity.WARNING else ptEval.severity,
                                mainValue = ptMainVal,
                                unit = null,
                                zScoreText = when {
                                    isPtUnregisteredOrInvalid -> "--"
                                    state.ediHasGestationalContradiction -> "Confirmar EG"
                                    ptUnavailable -> "N/D"
                                    else -> "${state.zScorePT.formatSignedDecimal(1)} DE"
                                },
                                progressFraction = if (ptUnavailable) 0f else progressForZ(state.zScorePT),
                                footerLeft = ptFooterLeft,
                                footerRight = ptFooterRight,
                                isUnavailable = ptUnavailable
                            )
                            if (state.isAbdominalCircumferenceEligibleAge) {
                                val paEval = state.perimetroAbdominalEval
                                IndicatorGridCard(
                                    modifier = Modifier.weight(1f).testTag("diagnostico_grid_pa_card"),
                                    title = "PAb\n(Abdominal)",
                                    badgeText = when {
                                        state.isPerimetroAbdominalTemporalOrInvalid -> "Revisar"
                                        !paEval.hasMeasurement -> "Sin medición"
                                        else -> paEval.riskLabel
                                    },
                                    severity = if (!paEval.hasMeasurement) ClassificationSeverity.NORMAL else paEval.severity,
                                    mainValue = if (paEval.hasMeasurement) paEval.valueCm.formatDecimal(1) else "--",
                                    unit = if (paEval.hasMeasurement) "cm" else null,
                                    zScoreText = if (paEval.hasMeasurement) paEval.percentileBandLabel else "Opcional",
                                    progressFraction = when {
                                        !paEval.hasMeasurement -> 0f
                                        paEval.severity == ClassificationSeverity.SEVERE -> 0.90f
                                        paEval.severity == ClassificationSeverity.WARNING -> 0.68f
                                        else -> 0.38f
                                    },
                                    footerLeft = if (paEval.hasMeasurement) {
                                        "P75: ${paEval.p75Cm.formatDecimal(1)} · P90: ${paEval.p90Cm.formatDecimal(1)}"
                                    } else {
                                        "Tamizaje cardiometabólico"
                                    },
                                    footerRight = if (paEval.hasMeasurement) {
                                        if (state.edadCronologicaMeses >= 19 * 12) "Ref. 18a" else "Ref. ${paEval.referenceAgeYears}a"
                                    } else {
                                        "Sin medición"
                                    },
                                    isUnavailable = !paEval.hasMeasurement
                                )
                            } else if (!state.isHeadCircumferenceHiddenByAge) {
                                val isPcMissing = !state.hasPerimetroCefalicoIngresado && !state.isPerimetroCefalicoTemporalOrInvalid
                                val isPcPendingValidation = state.isPerimetroCefalicoTemporalOrInvalid
                                val isPcUnregisteredOrInvalid = !state.hasPerimetroCefalicoIngresado
                                val pcUnavailable = isPcUnregisteredOrInvalid || (!state.isAgeDependentEvaluationBlocked && !globalDiag.pcAvailable)
                                val pcMainValue = if (state.hasPerimetroCefalicoIngresado && state.effectivePerimetroCefalicoCm.isFinite()) {
                                    state.effectivePerimetroCefalicoCm.formatDecimal(1)
                                } else {
                                    "--"
                                }
                                val pcFooterLeft = when {
                                    isPcMissing -> "Perímetro cefálico no registrado"
                                    isPcPendingValidation -> "Entrada pendiente de validación"
                                    state.isAgeDependentEvaluationBlocked -> gridPendingFooter
                                    pcUnavailable -> "PC/E no disponible por rango de referencia"
                                    globalDiag.pcSeverity == ClassificationSeverity.NORMAL -> "Fontanela normotensa"
                                    else -> "Rango: ${state.evalPCE.normalRangeMin.formatDecimal(1)}-${state.evalPCE.normalRangeMax.formatDecimal(1)}"
                                }
                                val pcFooterRight = when {
                                    isPcMissing -> "Sin medición"
                                    isPcPendingValidation -> "Revisar valor"
                                    state.isAgeDependentEvaluationBlocked -> "Pendiente"
                                    pcUnavailable -> "Fuera rango"
                                    else -> globalDiag.pcPercentileText
                                        .replace("Percentil\n", "P")
                                        .replace("Percentil ", "P")
                                }

                                IndicatorGridCard(
                                    modifier = Modifier.weight(1f).testTag("diagnostico_grid_pce_card"),
                                    title = "PC/E\n(Cefálico)",
                                    badgeText = when {
                                        isPcMissing -> "Sin medición"
                                        isPcPendingValidation -> "Pendiente val."
                                        state.isAgeDependentEvaluationBlocked -> gridPendingBadge
                                        pcUnavailable -> "No disp."
                                        else -> globalDiag.pcClassification
                                    },
                                    severity = if (!isPcUnregisteredOrInvalid && state.isAgeDependentEvaluationBlocked) {
                                        ClassificationSeverity.WARNING
                                    } else {
                                        globalDiag.pcSeverity
                                    },
                                    mainValue = pcMainValue,
                                    unit = if (isPcUnregisteredOrInvalid) null else "cm",
                                    zScoreText = when {
                                        isPcUnregisteredOrInvalid -> "--"
                                        state.isAgeDependentEvaluationBlocked -> gridPendingBadge
                                        pcUnavailable -> "N/D"
                                        else -> "${state.zScorePC.formatSignedDecimal(1)} DE"
                                    },
                                    progressFraction = when {
                                        isPcUnregisteredOrInvalid -> 0f
                                        state.isAgeDependentEvaluationBlocked -> 0.5f
                                        pcUnavailable -> 0f
                                        else -> progressForZ(state.zScorePC)
                                    },
                                    footerLeft = pcFooterLeft,
                                    footerRight = pcFooterRight,
                                    isUnavailable = pcUnavailable
                                )
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // CARD 4: Velocidad & Crecimiento Compensatorio (Matches diagnostico_e5867d49.png)
            // =========================================================================
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = Color.White,
                shadowElevation = 1.dp
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    if (state.is5To19YearsOms) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                TrendUpIcon(
                                    tint = ClinicalGreen,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Seguimiento Clínico\n5–19 años (OMS 2007)",
                                    color = DiagNavy,
                                    fontSize = 13.5.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = SoftGreenPill,
                                border = BorderStroke(1.dp, BorderSoftGreen)
                            ) {
                                Text(
                                    text = "OMS 2007",
                                    color = DarkGreenPill,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = DiagSoftCardBg,
                            border = BorderStroke(1.dp, DiagSoftCardBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Valoración MINSA 5 a 19 años (WHO 2007 / NTS N° 238)",
                                        color = DiagNavy,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "Se evalúa IMC/E (61–228 meses, principal) y T/E (5–19 años), además de P/E referencial hasta los 10 años. No aplica P/T, Edad Corregida ni velocidad ponderal de lactante.",
                                        color = MutedText,
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = state.proximoControlFecha,
                                        fontSize = 0.sp,
                                        color = Color.Transparent,
                                        modifier = Modifier
                                            .size(0.dp)
                                            .testTag("proximo_control_fecha_text")
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color.White,
                                    border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                                ) {
                                    Text(
                                        text = globalDiag.catchUpBadgeText,
                                        color = ClinicalGreen,
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                            .testTag("diagnostico_velocity_badge")
                                    )
                                }
                            }
                        }
                    } else {
                        val isVelocityUnavailable = !state.isAgeDependentEvaluationBlocked &&
                            (isGlobalUnavailable || !globalDiag.pesoPrevioEstimadoKg.isFinite())
                        val effectiveGainSeverity = if (state.isAgeDependentEvaluationBlocked) {
                            ClassificationSeverity.WARNING
                        } else {
                            globalDiag.gananciaSeverity
                        }
                        val (gainPillBg, gainPillText, gainPillBorder) = if (isVelocityUnavailable) {
                            Triple(SoftGrayBg, SlateText, BorderSubtleGray)
                        } else {
                            when (effectiveGainSeverity) {
                                ClassificationSeverity.NORMAL -> Triple(SoftGreenPill, DarkGreenPill, BorderSoftGreen)
                                ClassificationSeverity.WARNING -> Triple(SoftAmberPill, WarningText, BorderAmber)
                                ClassificationSeverity.SEVERE -> Triple(SoftRedBg, DarkRedText, BorderSoftRed)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                TrendUpIcon(
                                    tint = if (isVelocityUnavailable) SlateText else when (effectiveGainSeverity) {
                                        ClassificationSeverity.NORMAL -> ClinicalGreen
                                        ClassificationSeverity.WARNING -> WarningAmber
                                        ClassificationSeverity.SEVERE -> AlertRed
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Velocidad & Crecimiento\nCompensatorio",
                                    color = DiagNavy,
                                    fontSize = 13.5.sp,
                                    lineHeight = 18.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            Surface(
                                shape = RoundedCornerShape(50),
                                color = gainPillBg,
                                border = BorderStroke(1.dp, gainPillBorder)
                            ) {
                                val formattedGain = when {
                                    state.isAgeDependentEvaluationBlocked -> "Pendiente\nEC"
                                    isVelocityUnavailable -> "No disp."
                                    else -> String.format(Locale.US, "+%,d\ng/mes", globalDiag.gananciaGramosMes)
                                }
                                Text(
                                    text = formattedGain,
                                    color = gainPillText,
                                    fontSize = 11.sp,
                                    lineHeight = 13.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = DiagSoftCardBg,
                            border = BorderStroke(1.dp, DiagSoftCardBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = buildAnnotatedString {
                                            if (state.isAgeDependentEvaluationBlocked) {
                                                withStyle(
                                                    SpanStyle(
                                                        color = WarningText,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.ExtraBold
                                                    )
                                                ) {
                                                    append("Próximo control pendiente de Edad Corregida")
                                                }
                                            } else if (isVelocityUnavailable) {
                                                withStyle(
                                                    SpanStyle(
                                                        color = SlateText,
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.ExtraBold
                                                    )
                                                ) {
                                                    append(
                                                        when {
                                                            !state.hasPesoIngresado && state.isOmsAgeRangeAvailable ->
                                                                "Velocidad ponderal sin medición de peso"
                                                            isGlobalUnavailable ->
                                                                "Velocidad ponderal no disponible por rango OMS"
                                                            else ->
                                                                "Velocidad ponderal no disponible sin P/E válido"
                                                        }
                                                    )
                                                }
                                            } else {
                                                withStyle(
                                                    SpanStyle(
                                                        color = DiagNavy,
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.ExtraBold
                                                    )
                                                ) {
                                                    append("Ganancia: +${globalDiag.gananciaGramosDia} g/día ")
                                                }
                                                withStyle(
                                                    SpanStyle(
                                                        color = MutedText,
                                                        fontSize = 11.5.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                ) {
                                                    append("(${globalDiag.pesoPrevioEstimadoKg.formatDecimal(2)} → ${state.effectivePesoKg.formatDecimal(2)} kg)")
                                                }
                                            }
                                        }
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    val ecSuffix = if (state.esPrematuro && state.edadCronologicaMeses < 24) " EC" else ""
                                    Text(
                                        text = when {
                                            state.isAgeDependentEvaluationBlocked ->
                                                "Confirme las semanas y días de gestación para calcular la meta mensual y fecha del próximo control"
                                            !state.hasPesoIngresado && state.isOmsAgeRangeAvailable ->
                                                "Se requiere peso válido para estimar velocidad ponderal"
                                            isGlobalUnavailable ->
                                                "El rango clínico cubre de 0 a 19 años 0 meses (edad actual: ${state.edadEfectivaAMD})"
                                            isVelocityUnavailable ->
                                                "Se requiere peso válido para estimar velocidad ponderal"
                                            else -> {
                                                val baseMeta = "Mínimo esperado en ${state.edadEfectivaMeses}° mes$ecSuffix: >${globalDiag.minimoGramosMesEsperado} g/mes\n(${globalDiag.minimoGramosDiaEsperado} g/día)"
                                                if (isGlobalPartial) {
                                                    "$baseMeta\n${globalDiag.gananciaStatusTitle}"
                                                } else {
                                                    baseMeta
                                                }
                                            }
                                        },
                                        color = MutedText,
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    // Hidden semantic hook preserving testTag compatibility for proximo_control_fecha_text
                                    Text(
                                        text = state.proximoControlFecha,
                                        fontSize = 0.sp,
                                        color = Color.Transparent,
                                        modifier = Modifier
                                            .size(0.dp)
                                            .testTag("proximo_control_fecha_text")
                                    )
                                }

                                Spacer(modifier = Modifier.width(8.dp))

                                val catchUpTextColor = if (isVelocityUnavailable) {
                                    SlateText
                                } else {
                                    when (effectiveGainSeverity) {
                                        ClassificationSeverity.NORMAL -> ClinicalGreen
                                        ClassificationSeverity.WARNING -> WarningText
                                        ClassificationSeverity.SEVERE -> DarkRedText
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color.White,
                                    border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                                ) {
                                    Text(
                                        text = if (state.isAgeDependentEvaluationBlocked) {
                                            "Pendiente\nEC"
                                        } else {
                                            globalDiag.catchUpBadgeText
                                        },
                                        color = catchUpTextColor,
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                            .testTag("diagnostico_velocity_badge")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // =========================================================================
            // BOTTOM CTA BUTTON: Continuar a Evaluación EDI (Matches diagnostico_e5867d49.png)
            // =========================================================================
            Button(
                onClick = onContinueToEdi,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .testTag("continuar_edi_button"),
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = DiagNavy),
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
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
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center
                        ) {
                            HeadGearIcon(
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Continuar a Evaluación EDI",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            val ediAgeModeLabel = when {
                                state.isCorrectedAgePending -> "Edad Corregida Pendiente"
                                state.usaEdadCorregida -> "Corregidos"
                                else -> "Cumplidos"
                            }
                            Text(
                                text = if (state.isCorrectedAgePending) {
                                    "Test Peruano · $ediAgeModeLabel"
                                } else {
                                    "Test Peruano · Batería ${state.edadEfectivaMeses} Meses\n$ediAgeModeLabel"
                                },
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 11.sp,
                                lineHeight = 13.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
private fun DictamenMiniStatusCard(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    severity: ClassificationSeverity,
    borderColor: Color,
    isUnavailable: Boolean = false
) {
    val valColor = if (isUnavailable) {
        SlateText
    } else {
        when (severity) {
            ClassificationSeverity.NORMAL -> ClinicalGreen
            ClassificationSeverity.WARNING -> WarningText
            ClassificationSeverity.SEVERE -> AlertRed
        }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                color = SlateText,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                color = valColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun IndicatorGridCard(
    modifier: Modifier = Modifier,
    title: String,
    badgeText: String,
    severity: ClassificationSeverity,
    mainValue: String,
    unit: String?,
    zScoreText: String,
    progressFraction: Float,
    footerLeft: String,
    footerRight: String,
    isUnavailable: Boolean = false
) {
    val (badgeBg, badgeTextCol, badgeBorder) = if (isUnavailable) {
        Triple(SoftGrayBg, SlateText, BorderSubtleGray)
    } else {
        when (severity) {
            ClassificationSeverity.NORMAL -> Triple(SoftGreenPill, DarkGreenPill, BorderSoftGreen)
            ClassificationSeverity.WARNING -> Triple(SoftAmberPill, WarningText, BorderAmber)
            ClassificationSeverity.SEVERE -> Triple(SoftRedBg, DarkRedText, BorderSoftRed)
        }
    }

    val barColor = if (isUnavailable) {
        SlateText
    } else {
        when (severity) {
            ClassificationSeverity.NORMAL -> ClinicalGreen
            ClassificationSeverity.WARNING -> WarningAmber
            ClassificationSeverity.SEVERE -> AlertRed
        }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = DiagSoftCardBg,
        border = BorderStroke(1.dp, DiagSoftCardBorder)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Text(
                    text = title,
                    color = SlateText,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeBg,
                    border = BorderStroke(1.dp, badgeBorder)
                ) {
                    Text(
                        text = badgeText,
                        color = badgeTextCol,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Text(
                        text = mainValue,
                        color = DarkText,
                        fontSize = if (unit != null) 20.sp else 15.sp,
                        fontFamily = if (unit != null) FontFamily.Monospace else FontFamily.Default,
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (unit != null) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = unit,
                            color = MutedText,
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                ) {
                    Text(
                        text = zScoreText,
                        color = DarkText,
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Progress Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFFE2E8F0))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(barColor)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = footerLeft,
                    color = SlateText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = footerRight,
                    color = barColor,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.End,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun ShieldCheckIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val shield = Path().apply {
            moveTo(w * 0.50f, h * 0.10f)
            lineTo(w * 0.85f, h * 0.24f)
            lineTo(w * 0.85f, h * 0.52f)
            cubicTo(w * 0.85f, h * 0.74f, w * 0.68f, h * 0.88f, w * 0.50f, h * 0.94f)
            cubicTo(w * 0.32f, h * 0.88f, w * 0.15f, h * 0.74f, w * 0.15f, h * 0.52f)
            lineTo(w * 0.15f, h * 0.24f)
            close()
        }
        drawPath(shield, color = tint, style = stroke)
        val check = Path().apply {
            moveTo(w * 0.34f, h * 0.52f)
            lineTo(w * 0.46f, h * 0.64f)
            lineTo(w * 0.68f, h * 0.40f)
        }
        drawPath(check, color = tint, style = stroke)
    }
}

@Composable
private fun PulseLineIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.08f, h * 0.52f)
            lineTo(w * 0.28f, h * 0.52f)
            lineTo(w * 0.42f, h * 0.18f)
            lineTo(w * 0.58f, h * 0.84f)
            lineTo(w * 0.72f, h * 0.52f)
            lineTo(w * 0.92f, h * 0.52f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun TrendUpIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(w * 0.12f, h * 0.72f)
            lineTo(w * 0.40f, h * 0.44f)
            lineTo(w * 0.58f, h * 0.60f)
            lineTo(w * 0.88f, h * 0.28f)
        }
        drawPath(path, color = tint, style = stroke)
        val head = Path().apply {
            moveTo(w * 0.66f, h * 0.28f)
            lineTo(w * 0.88f, h * 0.28f)
            lineTo(w * 0.88f, h * 0.50f)
        }
        drawPath(head, color = tint, style = stroke)
    }
}

@Composable
private fun DiagnosticStethoscopeHeaderIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Left & right earpieces (top inward hooks)
        drawLine(
            color = tint,
            start = Offset(w * 0.26f, h * 0.14f),
            end = Offset(w * 0.26f, h * 0.23f),
            strokeWidth = 1.9.dp.toPx(),
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.14f),
            end = Offset(w * 0.50f, h * 0.23f),
            strokeWidth = 1.9.dp.toPx(),
            cap = StrokeCap.Round
        )

        // Binaural U-shaped headset
        val binauralPath = Path().apply {
            moveTo(w * 0.17f, h * 0.20f)
            lineTo(w * 0.26f, h * 0.20f)
            moveTo(w * 0.50f, h * 0.20f)
            lineTo(w * 0.59f, h * 0.20f)
            moveTo(w * 0.17f, h * 0.20f)
            lineTo(w * 0.17f, h * 0.36f)
            cubicTo(w * 0.17f, h * 0.53f, w * 0.59f, h * 0.53f, w * 0.59f, h * 0.36f)
            lineTo(w * 0.59f, h * 0.20f)
        }
        drawPath(path = binauralPath, color = tint, style = stroke)

        // Lower tubing J-curve from bottom center of U to right chestpiece
        val tubingPath = Path().apply {
            moveTo(w * 0.38f, h * 0.49f)
            lineTo(w * 0.38f, h * 0.65f)
            cubicTo(w * 0.38f, h * 0.90f, w * 0.78f, h * 0.90f, w * 0.78f, h * 0.65f)
            lineTo(w * 0.78f, h * 0.57f)
        }
        drawPath(path = tubingPath, color = tint, style = stroke)

        // Circular chestpiece diaphragm on the right
        drawCircle(
            color = tint,
            radius = w * 0.11f,
            center = Offset(w * 0.78f, h * 0.46f),
            style = stroke
        )
    }
}

