package com.example.model

import com.example.ui.screens.HuancaNeuroArea
import java.util.UUID

/**
 * Aviso obligatorio de transparencia clínica para HUANCA-03A:
 * Indica expresamente que las respuestas de esta subfase se mantienen únicamente en memoria
 * durante la sesión activa y aún no se persisten en Room.
 */
const val HUANCA_TEMPORARY_MEMORY_NOTICE =
    "Registro temporal en memoria. El guardado permanente estará disponible en una etapa posterior"

/**
 * Mensajes oficiales de las próximas etapas (sin información contradictoria):
 * - HUANCA-03B corresponde a guardado permanente, autoguardado e historial.
 * - HUANCA-03C corresponde a interpretación clínica y resultados definitivos.
 */
const val HUANCA_STAGE_03B_PERSISTENCE_NOTICE =
    "HUANCA-03B corresponde a guardado permanente, autoguardado e historial."

const val HUANCA_STAGE_03C_INTERPRETATION_NOTICE =
    "HUANCA-03C corresponde a interpretación clínica y resultados definitivos."

const val HUANCA_NEXT_STAGES_ROADMAP_NOTICE =
    "HUANCA-03B: guardado permanente, autoguardado e historial · HUANCA-03C: interpretación clínica y resultados definitivos"

/**
 * Advertencia obligatoria de protección contra pérdida de información temporal en memoria (HUANCA-03A)
 * antes de cualquier acción que descarte una sesión Huanca con respuestas u observaciones registradas.
 */
const val HUANCA_UNSAVED_DISCARD_WARNING_MESSAGE =
    "Esta evaluación de Huanca Test contiene información temporal que todavía no está guardada permanentemente. Si continúas, perderás las respuestas y observaciones registradas"

/**
 * Generador de identificadores únicos de evaluación para Huanca Test.
 * Elimina cualquier identificador estático o reutilizable accidentalmente.
 */
object HuancaEvaluationIdGenerator {
    fun generateUniqueUuid(excludedUuids: Set<String> = emptySet()): String {
        var candidate: String
        do {
            candidate = "HUANCA_${UUID.randomUUID()}"
        } while (candidate in excludedUuids)
        return candidate
    }

    fun isValidEvaluationUuid(uuid: String?): Boolean {
        val clean = uuid?.trim().orEmpty()
        return clean.startsWith("HUANCA_") &&
            clean != "HUANCA_DEFAULT_SESSION" &&
            clean.length >= 20
    }
}

/**
 * Respuestas posibles para las 3 preguntas iniciales al padre, madre o cuidador
 * según el Anexo N.º 10 (pág. 102) de la NTS N.º 238-MINSA/DGIESP-2025.
 */
enum class HuancaBinaryAnswer(
    val displayLabel: String,
    val tagSuffix: String
) {
    SIN_RESPONDER("Sin responder", "sin_responder"),
    SI("Sí", "si"),
    NO("No", "no");

    val label: String
        get() = displayLabel
}

/**
 * Las tres preguntas iniciales al padre, madre o cuidador (Anexo N.º 10, pág. 102).
 *
 * REGLA NORMATIVA:
 * - Ninguna pregunta viene respondida por defecto.
 * - Generan alertas clínicas independientes cuando alguna respuesta es «Sí» (con prioridad
 *   especial ante pérdida/regresión de habilidades antes adquiridas).
 * - Jamás alteran el conteo matemático de los 34 hitos oficiales de la Tabla N.º 2.
 */
data class HuancaInitialCaregiverQuestions(
    val preocupacionPorDesarrollo: HuancaBinaryAnswer = HuancaBinaryAnswer.SIN_RESPONDER,
    val problemasConductaAprendizaje: HuancaBinaryAnswer = HuancaBinaryAnswer.SIN_RESPONDER,
    val perdidaHabilidadesPrevias: HuancaBinaryAnswer = HuancaBinaryAnswer.SIN_RESPONDER,
    val observacionPreguntasIniciales: String = ""
) {
    val answeredCount: Int
        get() = listOf(
            preocupacionPorDesarrollo,
            problemasConductaAprendizaje,
            perdidaHabilidadesPrevias
        ).count { it != HuancaBinaryAnswer.SIN_RESPONDER }

    val isComplete: Boolean
        get() = answeredCount == 3

    val hasAnyRecordedInput: Boolean
        get() = answeredCount > 0 || observacionPreguntasIniciales.isNotBlank()

    val hasSkillRegressionAlert: Boolean
        get() = perdidaHabilidadesPrevias == HuancaBinaryAnswer.SI

    val hasDevelopmentalRegressionAlert: Boolean
        get() = hasSkillRegressionAlert

    val hasCaregiverConcernAlert: Boolean
        get() = preocupacionPorDesarrollo == HuancaBinaryAnswer.SI ||
            problemasConductaAprendizaje == HuancaBinaryAnswer.SI

    val hasAnyAlert: Boolean
        get() = hasSkillRegressionAlert || hasCaregiverConcernAlert

    val activeAlertMessages: List<String>
        get() {
            val alerts = mutableListOf<String>()
            if (perdidaHabilidadesPrevias == HuancaBinaryAnswer.SI) {
                alerts.add(
                    "Alerta clínica prioritaria (Pregunta inicial 3): El cuidador reporta pérdida de habilidades que la niña o niño ya había adquirido (Anexo 10, pág. 102)."
                )
            }
            if (preocupacionPorDesarrollo == HuancaBinaryAnswer.SI) {
                alerts.add(
                    "Alerta de vigilancia (Pregunta inicial 1): El cuidador manifiesta preocupación sobre cómo la niña o niño se desarrolla, habla o aprende."
                )
            }
            if (problemasConductaAprendizaje == HuancaBinaryAnswer.SI) {
                alerts.add(
                    "Alerta de vigilancia (Pregunta inicial 2): El cuidador percibe problemas de desarrollo o comportamiento frente a otros niños de su edad."
                )
            }
            return alerts
        }
}

/**
 * Calificación clínica individual de un hito del Huanca Test.
 */
enum class HuancaMilestoneRating(
    val displayLabel: String,
    val shortLabel: String,
    val tagSuffix: String
) {
    SIN_EVALUAR("Sin evaluar", "No evaluado", "no_evaluado"),
    SI("Sí (Cumple)", "Cumple", "cumple"),
    NO("No (No cumple)", "No cumple", "no_cumple");

    val clinicalLabel: String
        get() = displayLabel
}

/**
 * Fuente de información de la evaluación del hito (Anexo N.º 10, págs. 103 y 105).
 *
 * REGLA OBLIGATORIA:
 * - No se preselecciona `OBSERVACION_DIRECTA`.
 * - Inicia siempre en `SIN_SELECCIONAR`, obligando al evaluador a registrar expresamente
 *   la fuente antes de que una calificación `SI` o `NO` sea clínicamente válida.
 */
enum class HuancaInformationSource(
    val displayLabel: String,
    val tagSuffix: String
) {
    SIN_SELECCIONAR("Sin seleccionar", "sin_seleccionar"),
    OBSERVACION_DIRECTA("Observación directa", "observacion_directa"),
    REPORTE_CUIDADOR("Reporte del cuidador", "reporte_cuidador")
}

/**
 * Valoración profesional de la confiabilidad del reporte del padre, madre o cuidador
 * cuando el hito no pudo ser observado directamente (Anexo N.º 10, pág. 105).
 */
enum class HuancaCaregiverReportReliability(
    val displayLabel: String,
    val tagSuffix: String
) {
    NO_APLICA("No aplica (Observación directa)", "no_aplica"),
    SIN_ESPECIFICAR("Sin especificar confiabilidad", "sin_especificar"),
    CONFIABLE("Reporte confiable", "confiable"),
    NO_CONFIABLE("Reporte no confiable (se registra como No logrado, pág. 105)", "no_confiable")
}

/**
 * Trazabilidad específica del origen de una calificación `NO` (hito no logrado),
 * distinguiendo un `NO` por observación directa, un `NO` por reporte confiable del cuidador
 * y un `NO` asignado automáticamente por reporte del cuidador valorado como NO confiable
 * (Anexo N.º 10, pág. 105).
 */
enum class HuancaNoAchievementOrigin(val description: String) {
    NO_APLICA(
        "No aplica (hito logrado o sin evaluar)"
    ),
    OBSERVACION_DIRECTA_NO_LOGRADO(
        "No logrado por observación directa del evaluador"
    ),
    REPORTE_CUIDADOR_CONFIABLE_NO_LOGRADO(
        "No logrado según reporte confiable del cuidador"
    ),
    REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO(
        "Asignado como NO logrado por reporte del cuidador valorado como NO confiable (Anexo 10, pág. 105)"
    )
}

/**
 * Registro clínico en memoria de un hito individual del Huanca Test.
 */
data class HuancaMilestoneEvaluationRecord(
    val hitoId: String,
    val rating: HuancaMilestoneRating = HuancaMilestoneRating.SIN_EVALUAR,
    val hasExplicitRatingSelection: Boolean = false,
    val source: HuancaInformationSource = HuancaInformationSource.SIN_SELECCIONAR,
    val caregiverReliability: HuancaCaregiverReportReliability = HuancaCaregiverReportReliability.NO_APLICA,
    val noAchievementOrigin: HuancaNoAchievementOrigin = HuancaNoAchievementOrigin.NO_APLICA,
    val clinicalObservation: String = "",
    val requiresRevalidationAfterSourceChange: Boolean = false,
    val validationNotice: String? = null
) {
    /**
     * Indica si la fuente de información ha sido completada válidamente:
     * - `OBSERVACION_DIRECTA`, o
     * - `REPORTE_CUIDADOR` con confiabilidad explícita (`CONFIABLE` o `NO_CONFIABLE`).
     */
    val hasCompleteValidSource: Boolean
        get() = when (source) {
            HuancaInformationSource.SIN_SELECCIONAR -> false
            HuancaInformationSource.OBSERVACION_DIRECTA -> true
            HuancaInformationSource.REPORTE_CUIDADOR ->
                caregiverReliability == HuancaCaregiverReportReliability.CONFIABLE ||
                    caregiverReliability == HuancaCaregiverReportReliability.NO_CONFIABLE
        }

    /**
     * Un hito solo se contabiliza como válidamente evaluado (logrado o no logrado) cuando:
     * 1) Tiene calificación `SI` o `NO` seleccionada (`hasExplicitRatingSelection == true`).
     * 2) Tiene fuente de información completa y válida (`hasCompleteValidSource == true`).
     * 3) No tiene pendiente una revalidación por cambio posterior de fuente o confiabilidad.
     * 4) Si la fuente es reporte no confiable, la calificación es obligatoriamente `NO`.
     */
    val isClinicallyEvaluated: Boolean
        get() {
            if (!hasExplicitRatingSelection) return false
            if (requiresRevalidationAfterSourceChange) return false
            if (!hasCompleteValidSource) return false
            if (rating != HuancaMilestoneRating.SI && rating != HuancaMilestoneRating.NO) return false
            if (source == HuancaInformationSource.REPORTE_CUIDADOR &&
                caregiverReliability == HuancaCaregiverReportReliability.NO_CONFIABLE &&
                rating != HuancaMilestoneRating.NO
            ) {
                return false
            }
            return true
        }

    val isValidlyEvaluated: Boolean
        get() = isClinicallyEvaluated

    val isAchieved: Boolean
        get() = isClinicallyEvaluated && rating == HuancaMilestoneRating.SI

    val isNotAchieved: Boolean
        get() = isClinicallyEvaluated && rating == HuancaMilestoneRating.NO

    val isUnachieved: Boolean
        get() = isNotAchieved

    val isUnachievedDueToUnreliableCaregiverReport: Boolean
        get() = isNotAchieved &&
            noAchievementOrigin == HuancaNoAchievementOrigin.REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO

    val hasAnyRecordedInteraction: Boolean
        get() = hasExplicitRatingSelection ||
            source != HuancaInformationSource.SIN_SELECCIONAR ||
            clinicalObservation.isNotBlank() ||
            requiresRevalidationAfterSourceChange

    /**
     * Actualiza la fuente de información del hito.
     * - Si el hito ya tenía una fuente previa distinta o una calificación registrada, exige
     *   revalidación obligatoria limpiando la calificación anterior para impedir conservar
     *   calificaciones incompatibles entre fuentes distintas.
     */
    fun withSelectedSource(newSource: HuancaInformationSource): HuancaMilestoneEvaluationRecord {
        if (newSource == source) return this

        val hadPreviousSourceOrRating =
            source != HuancaInformationSource.SIN_SELECCIONAR || hasExplicitRatingSelection

        val targetReliability = when (newSource) {
            HuancaInformationSource.OBSERVACION_DIRECTA -> HuancaCaregiverReportReliability.NO_APLICA
            HuancaInformationSource.REPORTE_CUIDADOR -> HuancaCaregiverReportReliability.SIN_ESPECIFICAR
            HuancaInformationSource.SIN_SELECCIONAR -> HuancaCaregiverReportReliability.NO_APLICA
        }

        return if (hadPreviousSourceOrRating) {
            copy(
                source = newSource,
                caregiverReliability = targetReliability,
                rating = HuancaMilestoneRating.SIN_EVALUAR,
                hasExplicitRatingSelection = false,
                noAchievementOrigin = HuancaNoAchievementOrigin.NO_APLICA,
                requiresRevalidationAfterSourceChange = true,
                validationNotice = when (newSource) {
                    HuancaInformationSource.OBSERVACION_DIRECTA ->
                        "Se cambió la fuente a «Observación directa». Revalide y seleccione nuevamente la calificación del hito."
                    HuancaInformationSource.REPORTE_CUIDADOR ->
                        "Se cambió la fuente a «Reporte del cuidador». Seleccione la confiabilidad del reporte y revalide la calificación del hito."
                    HuancaInformationSource.SIN_SELECCIONAR ->
                        "Fuente de información desmarcada. Seleccione una fuente válida y confirme nuevamente la calificación."
                }
            )
        } else {
            copy(
                source = newSource,
                caregiverReliability = targetReliability,
                requiresRevalidationAfterSourceChange = false,
                validationNotice = when (newSource) {
                    HuancaInformationSource.OBSERVACION_DIRECTA ->
                        "Fuente seleccionada: Observación directa. Seleccione la calificación del hito («Cumple», «No cumple» o «No evaluado»)."
                    HuancaInformationSource.REPORTE_CUIDADOR ->
                        "Fuente seleccionada: Reporte del cuidador. Indique si el reporte es «Confiable» o «No confiable»."
                    HuancaInformationSource.SIN_SELECCIONAR -> null
                }
            )
        }
    }

    /**
     * Actualiza la confiabilidad del reporte del cuidador.
     * - Si se selecciona `NO_CONFIABLE`, conforme al Anexo 10 (pág. 105), asigna automáticamente
     *   `rating = NO` con trazabilidad `REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO`.
     * - Si cambia desde `NO_CONFIABLE` hacia `CONFIABLE` (o ya existía calificación previa),
     *   limpia la calificación previa y exige revalidación explícita.
     */
    fun withCaregiverReliability(
        newReliability: HuancaCaregiverReportReliability
    ): HuancaMilestoneEvaluationRecord {
        val base = if (source != HuancaInformationSource.REPORTE_CUIDADOR) {
            withSelectedSource(HuancaInformationSource.REPORTE_CUIDADOR)
        } else {
            this
        }
        if (newReliability == base.caregiverReliability && !base.requiresRevalidationAfterSourceChange) {
            return base
        }

        return when (newReliability) {
            HuancaCaregiverReportReliability.NO_CONFIABLE -> {
                base.copy(
                    source = HuancaInformationSource.REPORTE_CUIDADOR,
                    caregiverReliability = HuancaCaregiverReportReliability.NO_CONFIABLE,
                    rating = HuancaMilestoneRating.NO,
                    hasExplicitRatingSelection = true,
                    noAchievementOrigin = HuancaNoAchievementOrigin.REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO,
                    requiresRevalidationAfterSourceChange = false,
                    validationNotice = "Reporte del cuidador valorado como «No confiable»: calificado automáticamente como «No cumple» (hito no logrado) con trazabilidad según Anexo 10, pág. 105."
                )
            }

            HuancaCaregiverReportReliability.CONFIABLE -> {
                val hadPreviousRatingOrUnreliable =
                    base.caregiverReliability == HuancaCaregiverReportReliability.NO_CONFIABLE ||
                        base.hasExplicitRatingSelection
                if (hadPreviousRatingOrUnreliable) {
                    base.copy(
                        source = HuancaInformationSource.REPORTE_CUIDADOR,
                        caregiverReliability = HuancaCaregiverReportReliability.CONFIABLE,
                        rating = HuancaMilestoneRating.SIN_EVALUAR,
                        hasExplicitRatingSelection = false,
                        noAchievementOrigin = HuancaNoAchievementOrigin.NO_APLICA,
                        requiresRevalidationAfterSourceChange = true,
                        validationNotice = "Confiabilidad establecida en «Reporte confiable»: revalide y seleccione explícitamente la calificación referida («Cumple» o «No cumple»)."
                    )
                } else {
                    base.copy(
                        source = HuancaInformationSource.REPORTE_CUIDADOR,
                        caregiverReliability = HuancaCaregiverReportReliability.CONFIABLE,
                        requiresRevalidationAfterSourceChange = false,
                        validationNotice = "Reporte confiable seleccionado: registre la calificación del hito («Cumple» o «No cumple»)."
                    )
                }
            }

            HuancaCaregiverReportReliability.SIN_ESPECIFICAR,
            HuancaCaregiverReportReliability.NO_APLICA -> {
                base.copy(
                    caregiverReliability = HuancaCaregiverReportReliability.SIN_ESPECIFICAR,
                    rating = HuancaMilestoneRating.SIN_EVALUAR,
                    hasExplicitRatingSelection = false,
                    noAchievementOrigin = HuancaNoAchievementOrigin.NO_APLICA,
                    requiresRevalidationAfterSourceChange = true,
                    validationNotice = "Confiabilidad del reporte sin especificar: indique si el reporte es «Confiable» o «No confiable»."
                )
            }
        }
    }

    /**
     * Actualiza la calificación del hito (`SI`, `NO`, `SIN_EVALUAR`) verificando compatibilidad
     * con la fuente de información y con la confiabilidad del reporte del cuidador.
     * - Si no se ha seleccionado fuente (`SIN_SELECCIONAR`) o falta la confiabilidad del reporte,
     *   impide confirmar una respuesta `SI` o `NO` y conserva `SIN_EVALUAR` con aviso obligatorio.
     */
    fun withSelectedRating(newRating: HuancaMilestoneRating): HuancaMilestoneEvaluationRecord {
        return when (newRating) {
            HuancaMilestoneRating.SIN_EVALUAR -> {
                val updatedReliability = if (
                    source == HuancaInformationSource.REPORTE_CUIDADOR &&
                    caregiverReliability == HuancaCaregiverReportReliability.NO_CONFIABLE
                ) {
                    HuancaCaregiverReportReliability.SIN_ESPECIFICAR
                } else {
                    caregiverReliability
                }
                copy(
                    rating = HuancaMilestoneRating.SIN_EVALUAR,
                    hasExplicitRatingSelection = true,
                    caregiverReliability = updatedReliability,
                    noAchievementOrigin = HuancaNoAchievementOrigin.NO_APLICA,
                    requiresRevalidationAfterSourceChange = false,
                    validationNotice = "Hito registrado como «No evaluado» (pendiente de evaluación clínica)."
                )
            }

            HuancaMilestoneRating.SI -> {
                when {
                    source == HuancaInformationSource.SIN_SELECCIONAR -> {
                        copy(
                            rating = HuancaMilestoneRating.SIN_EVALUAR,
                            hasExplicitRatingSelection = false,
                            noAchievementOrigin = HuancaNoAchievementOrigin.NO_APLICA,
                            requiresRevalidationAfterSourceChange = false,
                            validationNotice = "Seleccione obligatoriamente la fuente de información («Observación directa» o «Reporte del cuidador») antes de confirmar la calificación."
                        )
                    }

                    source == HuancaInformationSource.REPORTE_CUIDADOR &&
                        caregiverReliability == HuancaCaregiverReportReliability.NO_CONFIABLE -> {
                        // Prohibido asignar Cumple (SI) a un reporte no confiable (Anexo 10, pág. 105)
                        copy(
                            rating = HuancaMilestoneRating.NO,
                            hasExplicitRatingSelection = true,
                            noAchievementOrigin = HuancaNoAchievementOrigin.REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO,
                            requiresRevalidationAfterSourceChange = false,
                            validationNotice = "Incompatibilidad clínica: un reporte del cuidador «No confiable» se califica automáticamente como «No cumple» (Anexo 10, pág. 105). Para registrar «Cumple», cambie la confiabilidad a «Reporte confiable» o la fuente a «Observación directa»."
                        )
                    }

                    source == HuancaInformationSource.REPORTE_CUIDADOR &&
                        caregiverReliability != HuancaCaregiverReportReliability.CONFIABLE -> {
                        copy(
                            rating = HuancaMilestoneRating.SIN_EVALUAR,
                            hasExplicitRatingSelection = false,
                            noAchievementOrigin = HuancaNoAchievementOrigin.NO_APLICA,
                            requiresRevalidationAfterSourceChange = false,
                            validationNotice = "Indique primero si el reporte del cuidador es «Confiable» o «No confiable» (Anexo 10, pág. 105) antes de confirmar la calificación."
                        )
                    }

                    else -> {
                        copy(
                            rating = HuancaMilestoneRating.SI,
                            hasExplicitRatingSelection = true,
                            noAchievementOrigin = HuancaNoAchievementOrigin.NO_APLICA,
                            requiresRevalidationAfterSourceChange = false,
                            validationNotice = "Calificación clínica registrada en memoria: «Cumple» · Fuente: ${source.displayLabel}."
                        )
                    }
                }
            }

            HuancaMilestoneRating.NO -> {
                when {
                    source == HuancaInformationSource.SIN_SELECCIONAR -> {
                        copy(
                            rating = HuancaMilestoneRating.SIN_EVALUAR,
                            hasExplicitRatingSelection = false,
                            noAchievementOrigin = HuancaNoAchievementOrigin.NO_APLICA,
                            requiresRevalidationAfterSourceChange = false,
                            validationNotice = "Seleccione obligatoriamente la fuente de información («Observación directa» o «Reporte del cuidador») antes de confirmar la calificación."
                        )
                    }

                    source == HuancaInformationSource.REPORTE_CUIDADOR &&
                        caregiverReliability == HuancaCaregiverReportReliability.SIN_ESPECIFICAR -> {
                        copy(
                            rating = HuancaMilestoneRating.SIN_EVALUAR,
                            hasExplicitRatingSelection = false,
                            noAchievementOrigin = HuancaNoAchievementOrigin.NO_APLICA,
                            requiresRevalidationAfterSourceChange = false,
                            validationNotice = "Indique primero si el reporte del cuidador es «Confiable» o «No confiable» (Anexo 10, pág. 105) antes de confirmar la calificación."
                        )
                    }

                    source == HuancaInformationSource.REPORTE_CUIDADOR &&
                        caregiverReliability == HuancaCaregiverReportReliability.NO_CONFIABLE -> {
                        copy(
                            rating = HuancaMilestoneRating.NO,
                            hasExplicitRatingSelection = true,
                            noAchievementOrigin = HuancaNoAchievementOrigin.REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO,
                            requiresRevalidationAfterSourceChange = false,
                            validationNotice = "Calificación clínica registrada en memoria: «No cumple» · Derivado de reporte del cuidador NO confiable (Anexo 10, pág. 105)."
                        )
                    }

                    source == HuancaInformationSource.REPORTE_CUIDADOR &&
                        caregiverReliability == HuancaCaregiverReportReliability.CONFIABLE -> {
                        copy(
                            rating = HuancaMilestoneRating.NO,
                            hasExplicitRatingSelection = true,
                            noAchievementOrigin = HuancaNoAchievementOrigin.REPORTE_CUIDADOR_CONFIABLE_NO_LOGRADO,
                            requiresRevalidationAfterSourceChange = false,
                            validationNotice = "Calificación clínica registrada en memoria: «No cumple» · Fuente: Reporte confiable del cuidador."
                        )
                    }

                    else -> {
                        copy(
                            rating = HuancaMilestoneRating.NO,
                            hasExplicitRatingSelection = true,
                            noAchievementOrigin = HuancaNoAchievementOrigin.OBSERVACION_DIRECTA_NO_LOGRADO,
                            requiresRevalidationAfterSourceChange = false,
                            validationNotice = "Calificación clínica registrada en memoria: «No cumple» · Fuente: Observación directa."
                        )
                    }
                }
            }
        }
    }

    fun withClinicalObservation(observation: String): HuancaMilestoneEvaluationRecord =
        copy(clinicalObservation = observation)
}

/**
 * Resumen dinámico de contadores de hitos para un área específica del neurodesarrollo.
 */
data class HuancaAreaProgressSummary(
    val area: HuancaNeuroArea,
    val applicableCount: Int,
    val evaluatedCount: Int,
    val achievedCount: Int,
    val notAchievedCount: Int,
    val notAchievedByDirectObservationCount: Int,
    val notAchievedByReliableCaregiverCount: Int,
    val notAchievedByUnreliableCaregiverCount: Int,
    val pendingCount: Int,
    val incompleteValidationCount: Int
) {
    val totalApplicableCount: Int
        get() = applicableCount

    val unachievedCount: Int
        get() = notAchievedCount

    val isAreaComplete: Boolean
        get() = applicableCount > 0 && evaluatedCount == applicableCount && pendingCount == 0

    val statusBadgeText: String
        get() = when {
            evaluatedCount == 0 && incompleteValidationCount == 0 -> "Pendiente"
            evaluatedCount == 0 && incompleteValidationCount > 0 -> "Falta fuente"
            evaluatedCount < applicableCount -> "En progreso ($evaluatedCount/$applicableCount)"
            else -> "Completada ($evaluatedCount/$applicableCount)"
        }
}

/**
 * Resumen dinámico global de hitos aplicables a la pauta activa en memoria.
 */
data class HuancaGlobalProgressSummary(
    val activePauta: HuancaAgeColumn?,
    val totalApplicableCount: Int,
    val evaluatedCount: Int,
    val achievedCount: Int,
    val notAchievedCount: Int,
    val notAchievedByDirectObservationCount: Int,
    val notAchievedByReliableCaregiverCount: Int,
    val notAchievedByUnreliableCaregiverCount: Int,
    val pendingCount: Int,
    val incompleteValidationCount: Int,
    val areasWithPendingCount: Int,
    val areaSummaries: Map<HuancaNeuroArea, HuancaAreaProgressSummary>
) {
    val unachievedCount: Int
        get() = notAchievedCount

    val progressFraction: Float
        get() = if (totalApplicableCount > 0 && activePauta != null) {
            (evaluatedCount.toFloat() / totalApplicableCount.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

    val progressStatusBadgeText: String
        get() = when {
            evaluatedCount == 0 -> "SIN INICIAR"
            activePauta != null && evaluatedCount >= totalApplicableCount -> "COMPLETADO"
            else -> "EN PROGRESO"
        }

    val statusBadgeText: String
        get() = progressStatusBadgeText

    val evaluatedCountLabel: String
        get() = if (evaluatedCount == 1) "1 hito evaluado" else "$evaluatedCount hitos evaluados"

    val balanceEvaluadosText: String
        get() = "$evaluatedCount de $totalApplicableCount hitos"

    val balanceAlcanzadosText: String
        get() = "$achievedCount logrados"

    val balanceNoAlcanzadosText: String
        get() = "$notAchievedCount no logrados"

    val balancePendientesText: String
        get() = "$pendingCount pendientes"
}

/**
 * Acción pendiente que requiere confirmación explícita del usuario antes de descartar
 * una sesión temporal de Huanca Test con respuestas u observaciones registradas.
 */
sealed class HuancaPendingDiscardAction(val actionDescription: String) {
    data object StartNewPatientEvaluation : HuancaPendingDiscardAction(
        "Iniciar una nueva evaluación"
    )

    data class CreateNewPatientWithIdentification(
        val fullName: String,
        val dni: String,
        val allowPendingIdentification: Boolean
    ) : HuancaPendingDiscardAction(
        "Crear una nueva evaluación de paciente"
    )

    data class ContinueEvaluationFromHistory(
        val targetEvaluationUuid: String
    ) : HuancaPendingDiscardAction(
        "Restaurar evaluación desde el historial que cambia la identidad activa"
    )

    data class ViewCompletedEvaluationFromHistory(
        val targetEvaluationUuid: String
    ) : HuancaPendingDiscardAction(
        "Abrir evaluación completada del historial que cambia la identidad activa"
    )

    data object ConfirmDeleteActiveEvaluationFromHistory : HuancaPendingDiscardAction(
        "Eliminar la evaluación activa"
    )

    data class StartNewEdiEvaluationEpisode(
        val reason: String
    ) : HuancaPendingDiscardAction(
        "Cambiar de paciente e iniciar un nuevo episodio de evaluación"
    )

    data class ChangePatientDni(
        val newDni: String
    ) : HuancaPendingDiscardAction(
        "Modificar el DNI registrado del paciente activo"
    )

    data class ChangePatientSexo(
        val newSexo: SexoBiologico
    ) : HuancaPendingDiscardAction(
        "Modificar el sexo biológico registrado del paciente activo"
    )

    data class ChangePatientFechaNacimiento(
        val newFechaNacimiento: String
    ) : HuancaPendingDiscardAction(
        "Modificar la fecha de nacimiento registrada del paciente activo"
    )

    data class ResetHuancaTemporarySession(
        val reason: String
    ) : HuancaPendingDiscardAction(
        "Reiniciar la sesión temporal de Huanca Test"
    )
}

/**
 * Estado de confirmación explícita previa al descarte de una sesión temporal de Huanca Test.
 * Opciones obligatorias:
 * - Cancelar: conservar intacta la sesión actual.
 * - Descartar y continuar: permitir el cambio y generar una nueva sesión Huanca con UUID único.
 */
data class HuancaPendingDiscardConfirmation(
    val pendingAction: HuancaPendingDiscardAction,
    val warningMessage: String = HUANCA_UNSAVED_DISCARD_WARNING_MESSAGE,
    val cancelOptionLabel: String = "Cancelar",
    val confirmDiscardOptionLabel: String = "Descartar y continuar"
)

/**
 * Estado de persistencia de una evaluación de Huanca Test en Room (HUANCA-03B).
 * Separa estrictamente los borradores editables (`DRAFT`) de las evaluaciones finalizadas
 * de solo lectura (`COMPLETED_READ_ONLY`, cuya finalización clínica definitiva e interpretación
 * corresponden a HUANCA-03C).
 */
enum class HuancaPersistenceStatus(val displayLabel: String) {
    DRAFT("Borrador"),
    COMPLETED_READ_ONLY("Evaluación finalizada · Solo lectura")
}

/**
 * Contexto demográfico, etario y de pauta capturado y persistido junto con una evaluación
 * de Huanca Test en Room (HUANCA-03B).
 */
data class HuancaCapturedClinicalContext(
    val linkedCredEvaluationUuid: String,
    val patientIdentifierOrAlias: String,
    val clinicalRecordCode: String,
    val generalClinicalNote: String = "",
    val sexo: SexoBiologico = SexoBiologico.NINO,
    val fechaNacimiento: String = "",
    val fechaEvaluacion: String = "",
    val esPrematuro: Boolean = false,
    val egSemanas: Int = 32,
    val egDias: Int = 0,
    val ediEgRegistrada: Boolean = false,
    val ediBirthMaturityCondition: EdiBirthMaturityCondition = EdiBirthMaturityCondition.UNSPECIFIED,
    val chronologicalAgeLabel: String = "No disponible",
    val correctedAgeLabel: String = "No disponible",
    val effectiveAgeLabel: String = "No disponible",
    val pautaAgeColumnCode: String = "NONE",
    val pautaDisplayLabel: String = "Por determinar",
    val pautaStatusCategoryName: String = HuancaPautaStateCategory.NOT_DETERMINED_MISSING_DATA.name,
    val pautaStatusTitle: String = HuancaPautaStateCategory.NOT_DETERMINED_MISSING_DATA.officialStatusTitle,
    val esDecisionImplementacionEdadCorregida: Boolean = false,
    val historicalMilestonesSnapshot: List<HuancaMilestone> = emptyList(),
    val patientSubjectUuid: String? = null
) {
    /**
     * Verifica que el snapshot histórico contenga los datos indispensables (fechas de nacimiento
     * y evaluación, edad cronológica verificada y estado/código de pauta válido) para mostrarse en
     * modo de solo lectura sin inventar datos ni recurrir al estado actual del paciente.
     */
    val hasIndispensableHistoricalData: Boolean
        get() = fechaNacimiento.isNotBlank() &&
            fechaEvaluacion.isNotBlank() &&
            chronologicalAgeLabel.isNotBlank() &&
            chronologicalAgeLabel != "No disponible" &&
            pautaAgeColumnCode.isNotBlank() &&
            (pautaAgeColumnCode == "NONE" || HuancaAgeColumn.entries.any { it.name == pautaAgeColumnCode }) &&
            HuancaPautaStateCategory.entries.any { it.name == pautaStatusCategoryName }

    val historicalPautaColumn: HuancaAgeColumn?
        get() = HuancaAgeColumn.entries.firstOrNull { it.name == pautaAgeColumnCode }

    /**
     * Devuelve la copia histórica del catálogo almacenada en el snapshot cuando existe,
     * o el catálogo oficial en su defecto para snapshots anteriores sin copia embebida.
     */
    fun resolveCatalogMilestones(): List<HuancaMilestone> =
        historicalMilestonesSnapshot.takeIf { it.isNotEmpty() } ?: HuancaOfficialCatalog.allMilestones

    fun getApplicableMilestonesForAreaAndPauta(
        area: HuancaNeuroArea,
        pauta: HuancaAgeColumn? = historicalPautaColumn
    ): List<HuancaMilestone> {
        val sourceCatalog = resolveCatalogMilestones()
        return sourceCatalog
            .filter { it.area == area && (pauta == null || it.edadColumna.ordenColumna <= pauta.ordenColumna) }
            .sortedBy { it.edadColumna.ordenColumna }
    }

    /**
     * Reconstruye el resultado de selección de pauta exclusivamente a partir de los datos
     * persistidos en el snapshot histórico, sin consultar ni recalcular con la edad actual.
     */
    fun toHistoricalPautaSelectionResult(): HuancaPautaSelectionResult {
        val pautaCol = historicalPautaColumn
        val resolvedCategory = HuancaPautaStateCategory.entries.firstOrNull {
            it.name == pautaStatusCategoryName
        } ?: if (pautaCol != null) {
            HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY
        } else {
            HuancaPautaStateCategory.NOT_DETERMINED_MISSING_DATA
        }
        val badge = when {
            pautaDisplayLabel.isNotBlank() -> pautaDisplayLabel
            pautaCol != null -> "Pauta: ${pautaCol.displayLabel}"
            pautaStatusTitle.isNotBlank() -> pautaStatusTitle
            else -> resolvedCategory.officialStatusTitle
        }
        val govAgeLabel = if (esDecisionImplementacionEdadCorregida) {
            "Edad corregida (control histórico)"
        } else {
            "Edad cronológica (control histórico)"
        }
        val govAgeValue = if (
            esDecisionImplementacionEdadCorregida &&
            correctedAgeLabel.isNotBlank() &&
            correctedAgeLabel != "No aplica" &&
            correctedAgeLabel != "No disponible"
        ) {
            correctedAgeLabel
        } else {
            chronologicalAgeLabel.ifBlank { effectiveAgeLabel.ifBlank { "Dato histórico no disponible" } }
        }
        val evalDateLabel = fechaEvaluacion.ifBlank { "No registrada" }
        val reason = if (pautaCol != null) {
            "Snapshot histórico inmutable del control ($evalDateLabel): pauta utilizada «${pautaCol.displayLabel}» (${pautaCol.rangoNormativoExpreso})."
        } else {
            "Snapshot histórico inmutable del control ($evalDateLabel): ${pautaStatusTitle.ifBlank { resolvedCategory.officialStatusTitle }}."
        }
        val opNotice = if (esDecisionImplementacionEdadCorregida) {
            "Nota de implementación registrada en el control histórico: Se empleó la edad corregida ($correctedAgeLabel) como criterio operativo para la selección de pauta en paciente prematuro menor de 24 meses."
        } else {
            null
        }
        return HuancaPautaSelectionResult(
            category = resolvedCategory,
            pautaOficial = pautaCol,
            badgeText = badge,
            governingAgeLabel = govAgeLabel,
            governingAgeValueAMD = govAgeValue,
            reasonDescription = reason,
            usesCorrectedAgeAsOperationalCriterion = esDecisionImplementacionEdadCorregida,
            operationalCriterionNotice = opNotice
        )
    }
}

/**
 * Resumen descifrado de una evaluación histórica de Huanca Test almacenada en Room (HUANCA-03B)
 * para el historial clínico del paciente.
 */
data class SavedHuancaEvaluationSummary(
    val huancaEvaluationUuid: String,
    val linkedCredEvaluationUuid: String,
    val patientIdentityHmac: String,
    val status: HuancaPersistenceStatus,
    val isActiveDraft: Boolean,
    val patientIdentification: PatientIdentificationData,
    val sexo: SexoBiologico,
    val fechaNacimiento: String,
    val fechaEvaluacion: String,
    val esPrematuro: Boolean,
    val egSemanas: Int,
    val egDias: Int,
    val ediEgRegistrada: Boolean,
    val ediBirthMaturityCondition: EdiBirthMaturityCondition,
    val chronologicalAgeLabel: String,
    val correctedAgeLabel: String,
    val effectiveAgeLabel: String,
    val pautaAgeColumnCode: String,
    val pautaDisplayLabel: String,
    val pautaStatusCategoryName: String,
    val pautaStatusTitle: String,
    val evaluatedMilestonesCount: Int,
    val applicableMilestonesCount: Int,
    val achievedMilestonesCount: Int,
    val notAchievedMilestonesCount: Int,
    val pendingMilestonesCount: Int,
    val hasInitialQuestionsAlert: Boolean,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val monotonicRevision: Long
) {
    val shortUuidDisplay: String
        get() = huancaEvaluationUuid.take(15)

    val isReadOnlyFinalized: Boolean
        get() = status == HuancaPersistenceStatus.COMPLETED_READ_ONLY
}

/**
 * HUANCA-03C:
 * Decisión clínica explícita y fundamento documentados por el profesional evaluador.
 * Requerida obligatoriamente antes de finalizar evaluaciones con 2 o más hitos no logrados
 * distribuidos entre distintas áreas (criterio normativo pendiente de validación clínica).
 *
 * REGLA NORMATIVA:
 * - Nunca se presenta como un dictamen automático oficial del MINSA.
 */
data class HuancaProfessionalClinicalDecision(
    val decisionSummary: String = "",
    val clinicalRationale: String = "",
    val recordedAtEpochMillis: Long? = null
) {
    val hasAnyContent: Boolean
        get() = decisionSummary.isNotBlank() || clinicalRationale.isNotBlank()

    val isDocumented: Boolean
        get() = decisionSummary.trim().isNotEmpty() && clinicalRationale.trim().isNotEmpty()
}

/**
 * HUANCA-03C:
 * Snapshot inmutable de la interpretación clínica generada al finalizar una evaluación de
 * Huanca Test, persistido dentro del payload JSON cifrado de Room v3 sin alterar el esquema SQL.
 */
data class HuancaPersistedClinicalInterpretationSnapshot(
    val statusName: String,
    val statusBadgeText: String,
    val primaryHeadline: String,
    val descriptiveSummary: String,
    val normativeReferenceNote: String,
    val normativeInterventions: List<String> = emptyList(),
    val appliedOfficialPautaCode: String = "NONE",
    val totalApplicableCount: Int = 0,
    val evaluatedCount: Int = 0,
    val achievedCount: Int = 0,
    val notAchievedCount: Int = 0,
    val pendingCount: Int = 0,
    val notAchievedByUnreliableCaregiverCount: Int = 0,
    val areasWithTwoOrMoreNotAchievedNames: List<String> = emptyList(),
    val notAchievedMilestoneSummaryLines: List<String> = emptyList(),
    val caregiverAlertMessages: List<String> = emptyList(),
    val hasRegressionAlert: Boolean = false,
    val isPendingNormativeValidation: Boolean = false,
    val professionalDecisionDocumented: Boolean = false,
    val finalizedAtEpochMillis: Long = 0L
) {
    val parsedStatus: HuancaClinicalInterpretationStatus?
        get() = HuancaClinicalInterpretationStatus.entries.firstOrNull { it.name == statusName }
}

/**
 * HUANCA-03C:
 * Resultado verificable de la finalización clínica de una evaluación de Huanca Test.
 * Nunca devuelve [Success] antes de que Room v3 confirme la escritura cifrada y su verificación SHA-256.
 */
sealed class FinalizeHuancaEvaluationResult {
    data class Success(
        val huancaEvaluationUuid: String,
        val linkedCredEvaluationUuid: String,
        val patientSubjectUuid: String?,
        val interpretationStatus: HuancaClinicalInterpretationStatus,
        val finalizedAtEpochMillis: Long,
        val monotonicRevision: Long,
        val plaintextSha256: String
    ) : FinalizeHuancaEvaluationResult()

    data class Blocked(
        val huancaEvaluationUuid: String,
        val reason: String,
        val interpretationStatus: HuancaClinicalInterpretationStatus? = null
    ) : FinalizeHuancaEvaluationResult()

    data class Failure(
        val huancaEvaluationUuid: String,
        val reason: String,
        val cause: Throwable? = null
    ) : FinalizeHuancaEvaluationResult()
}

/**
 * Estado de la sesión de evaluación de Huanca Test (Lotes HUANCA-03A, HUANCA-03B y HUANCA-03C).
 *
 * - Cada instancia recibe un `huancaEvaluationUuid` único generado dinámicamente.
 * - En modo memoria (`isRoomPersistenceEnabled == false`), exige confirmación explícita mediante
 *   [pendingDiscardConfirmation] antes de cualquier acción que descarte una sesión con respuestas.
 * - En modo persistente Room (`isRoomPersistenceEnabled == true`, HUANCA-03B), gestiona el estado real
 *   de autoguardado/guardado manual cifrado (`AES-256-GCM`), el modo consulta de solo lectura para
 *   evaluaciones finalizadas y el historial clínico de Huanca Test aislado por paciente.
 * - En HUANCA-03C incorpora la decisión profesional documentada ([professionalClinicalDecision]) y el
 *   snapshot inmutable de interpretación clínica finalizada ([finalizedClinicalInterpretation]).
 */
data class HuancaEvaluationSessionState(
    val huancaEvaluationUuid: String = HuancaEvaluationIdGenerator.generateUniqueUuid(),
    val initialCaregiverQuestions: HuancaInitialCaregiverQuestions = HuancaInitialCaregiverQuestions(),
    val milestoneRecords: Map<String, HuancaMilestoneEvaluationRecord> = emptyMap(),
    val generalClinicalObservation: String = "",
    val lastSessionStatusMessage: String? = null,
    val pendingDiscardConfirmation: HuancaPendingDiscardConfirmation? = null,
    val persistenceStatus: HuancaPersistenceStatus = HuancaPersistenceStatus.DRAFT,
    val isReadOnlyConsultationMode: Boolean = false,
    val isRoomPersistenceEnabled: Boolean = false,
    val persistenceIndicatorState: AutosaveUiIndicatorState = AutosaveUiIndicatorState.IDLE,
    val persistenceStatusMessage: String? = null,
    val lastSavedAtEpochMillis: Long? = null,
    val lastPersistedRevision: Long = 0L,
    val wasRestoredFromPersistence: Boolean = false,
    val persistenceRecoveryErrorMessage: String? = null,
    val savedPatientHuancaHistory: List<SavedHuancaEvaluationSummary> = emptyList(),
    val isHuancaHistoryExpanded: Boolean = false,
    val capturedContext: HuancaCapturedClinicalContext? = null,
    val professionalClinicalDecision: HuancaProfessionalClinicalDecision = HuancaProfessionalClinicalDecision(),
    val finalizedAtEpochMillis: Long? = null,
    val finalizedClinicalInterpretation: HuancaPersistedClinicalInterpretationSnapshot? = null
) {
    val shortUuidDisplay: String
        get() = huancaEvaluationUuid.take(15)

    val hasAnyRecordedData: Boolean
        get() = initialCaregiverQuestions.hasAnyRecordedInput ||
            generalClinicalObservation.isNotBlank() ||
            professionalClinicalDecision.hasAnyContent ||
            milestoneRecords.values.any { it.hasAnyRecordedInteraction }

    val hasPendingDiscardConfirmation: Boolean
        get() = pendingDiscardConfirmation != null

    /**
     * Indica si la sesión actual ya se encuentra guardada en Room sin cambios pendientes en memoria.
     * Nunca es `true` antes de que una operación de escritura en Room haya concluido con éxito.
     */
    val isPersistedUpToDateInRoom: Boolean
        get() = isRoomPersistenceEnabled &&
            lastSavedAtEpochMillis != null &&
            persistenceIndicatorState == AutosaveUiIndicatorState.SAVED &&
            lastPersistedRevision > 0L

    fun recordForMilestone(hitoId: String): HuancaMilestoneEvaluationRecord =
        milestoneRecords[hitoId] ?: HuancaMilestoneEvaluationRecord(hitoId = hitoId)

    fun getRecordForMilestone(hitoId: String): HuancaMilestoneEvaluationRecord =
        recordForMilestone(hitoId)

    /**
     * Resuelve el catálogo de hitos a utilizar:
     * - Si se proporciona un [catalogOverride] no vacío, lo utiliza.
     * - Si la sesión está en modo histórico de solo lectura y su [capturedContext] conserva una
     *   copia histórica del catálogo ([HuancaCapturedClinicalContext.historicalMilestonesSnapshot]),
     *   la utiliza en lugar del catálogo vigente (Hallazgo 2A).
     * - En caso contrario, utiliza el catálogo oficial vigente ([HuancaOfficialCatalog.allMilestones]).
     */
    fun resolveEffectiveCatalogMilestones(
        catalogOverride: List<HuancaMilestone>? = null
    ): List<HuancaMilestone> {
        if (!catalogOverride.isNullOrEmpty()) {
            return catalogOverride
        }
        val historicalCatalog = capturedContext?.historicalMilestonesSnapshot
        if (isReadOnlyConsultationMode && !historicalCatalog.isNullOrEmpty()) {
            return historicalCatalog
        }
        return HuancaOfficialCatalog.allMilestones
    }

    /**
     * Calcula los contadores dinámicos por área y globales para la pauta indicada
     * (o sobre todos los hitos del catálogo efectivo si se consulta sin pauta determinada).
     * Las 3 preguntas iniciales al cuidador son completamente independientes y no se suman aquí.
     * Los hitos pertenecientes a una pauta superior que no correspondan a [activePauta]
     * jamás alteran los conteos activos.
     */
    fun computeProgressSummary(
        activePauta: HuancaAgeColumn?,
        catalogOverride: List<HuancaMilestone>? = null
    ): HuancaGlobalProgressSummary {
        val effectiveCatalog = resolveEffectiveCatalogMilestones(catalogOverride)
        val areaMap = linkedMapOf<HuancaNeuroArea, HuancaAreaProgressSummary>()
        var globalTotal = 0
        var globalEvaluated = 0
        var globalAchieved = 0
        var globalNotAchieved = 0
        var globalNotAchievedDirect = 0
        var globalNotAchievedReliable = 0
        var globalNotAchievedUnreliable = 0
        var globalIncompleteValidation = 0
        var areasWithPending = 0

        HuancaNeuroArea.entries.forEach { area ->
            val milestones = effectiveCatalog
                .filter { it.area == area && (activePauta == null || it.edadColumna.ordenColumna <= activePauta.ordenColumna) }
                .sortedBy { it.edadColumna.ordenColumna }
            val records = milestones.map { recordForMilestone(it.idInterno) }
            val totalArea = milestones.size
            val evaluatedArea = records.count { it.isClinicallyEvaluated }
            val achievedArea = records.count { it.isAchieved }
            val notAchievedArea = records.count { it.isNotAchieved }
            val notAchievedDirectArea = records.count {
                it.isNotAchieved && it.noAchievementOrigin == HuancaNoAchievementOrigin.OBSERVACION_DIRECTA_NO_LOGRADO
            }
            val notAchievedReliableArea = records.count {
                it.isNotAchieved && it.noAchievementOrigin == HuancaNoAchievementOrigin.REPORTE_CUIDADOR_CONFIABLE_NO_LOGRADO
            }
            val notAchievedUnreliableArea = records.count {
                it.isNotAchieved && it.noAchievementOrigin == HuancaNoAchievementOrigin.REPORTE_CUIDADOR_NO_CONFIABLE_ASIGNADO_NO_LOGRADO
            }
            val pendingArea = (totalArea - evaluatedArea).coerceAtLeast(0)
            val incompleteArea = records.count {
                !it.isClinicallyEvaluated && (it.hasExplicitRatingSelection || it.source != HuancaInformationSource.SIN_SELECCIONAR || it.requiresRevalidationAfterSourceChange)
            }

            if (pendingArea > 0) {
                areasWithPending += 1
            }

            val areaSummary = HuancaAreaProgressSummary(
                area = area,
                applicableCount = totalArea,
                evaluatedCount = evaluatedArea,
                achievedCount = achievedArea,
                notAchievedCount = notAchievedArea,
                notAchievedByDirectObservationCount = notAchievedDirectArea,
                notAchievedByReliableCaregiverCount = notAchievedReliableArea,
                notAchievedByUnreliableCaregiverCount = notAchievedUnreliableArea,
                pendingCount = pendingArea,
                incompleteValidationCount = incompleteArea
            )
            areaMap[area] = areaSummary

            globalTotal += totalArea
            globalEvaluated += evaluatedArea
            globalAchieved += achievedArea
            globalNotAchieved += notAchievedArea
            globalNotAchievedDirect += notAchievedDirectArea
            globalNotAchievedReliable += notAchievedReliableArea
            globalNotAchievedUnreliable += notAchievedUnreliableArea
            globalIncompleteValidation += incompleteArea
        }

        val globalPending = (globalTotal - globalEvaluated).coerceAtLeast(0)

        return HuancaGlobalProgressSummary(
            activePauta = activePauta,
            totalApplicableCount = globalTotal,
            evaluatedCount = globalEvaluated,
            achievedCount = globalAchieved,
            notAchievedCount = globalNotAchieved,
            notAchievedByDirectObservationCount = globalNotAchievedDirect,
            notAchievedByReliableCaregiverCount = globalNotAchievedReliable,
            notAchievedByUnreliableCaregiverCount = globalNotAchievedUnreliable,
            pendingCount = globalPending,
            incompleteValidationCount = globalIncompleteValidation,
            areasWithPendingCount = areasWithPending,
            areaSummaries = areaMap
        )
    }

    /**
     * Construye la lista consolidada de observaciones clínicas correspondientes a la pauta actual
     * (observación general + alertas y observación de preguntas iniciales + observaciones individuales
     * de los hitos aplicables a [activePauta]).
     *
     * Hallazgo 2B: Cuando [activePauta] no es nula, las observaciones de hitos pertenecientes a una
     * pauta superior que ya no aplica NO se mezclan en esta lista activa, sino que se conservan y
     * exponen por separado mediante [buildOutOfPautaObservationsList].
     */
    fun buildConsolidatedObservationsList(
        activePauta: HuancaAgeColumn? = null
    ): List<String> {
        val result = mutableListOf<String>()
        if (generalClinicalObservation.isNotBlank()) {
            result.add("Observación general del control: ${generalClinicalObservation.trim()}")
        }
        initialCaregiverQuestions.activeAlertMessages.forEach { alert ->
            result.add(alert)
        }
        if (initialCaregiverQuestions.observacionPreguntasIniciales.isNotBlank()) {
            result.add("Detalle de preguntas iniciales al cuidador: ${initialCaregiverQuestions.observacionPreguntasIniciales.trim()}")
        }
        resolveEffectiveCatalogMilestones().forEach { milestone ->
            val isApplicableToCurrentPauta =
                activePauta == null || milestone.edadColumna.ordenColumna <= activePauta.ordenColumna
            if (isApplicableToCurrentPauta) {
                val obs = milestoneRecords[milestone.idInterno]?.clinicalObservation?.trim().orEmpty()
                if (obs.isNotEmpty()) {
                    result.add("${milestone.area.title} · ${milestone.nombreCorto} (${milestone.edadColumna.displayLabel}): $obs")
                }
            }
        }
        return result
    }

    /**
     * Hallazgo 2B: Construye la lista separada de observaciones conservadas en memoria o persistencia
     * pertenecientes a hitos de una pauta previa superior que ya no aplica tras un ajuste de fechas,
     * edad gestacional o condición de prematuridad.
     *
     * Garantiza que ninguna observación ni respuesta clínica sea eliminada al disminuir la pauta,
     * manteniéndolas claramente diferenciadas de las observaciones de la pauta actual y sin alterar
     * los conteos activos.
     */
    fun buildOutOfPautaObservationsList(
        activePauta: HuancaAgeColumn? = null
    ): List<String> {
        if (activePauta == null) {
            return emptyList()
        }
        val result = mutableListOf<String>()
        resolveEffectiveCatalogMilestones().forEach { milestone ->
            if (milestone.edadColumna.ordenColumna > activePauta.ordenColumna) {
                val obs = milestoneRecords[milestone.idInterno]?.clinicalObservation?.trim().orEmpty()
                if (obs.isNotEmpty()) {
                    result.add(
                        "${milestone.area.title} · ${milestone.nombreCorto} (Pauta previa ${milestone.edadColumna.displayLabel} — fuera de la pauta actual ${activePauta.displayLabel}): $obs"
                    )
                }
            }
        }
        return result
    }

    companion object {
        fun createNewSession(
            excludedUuids: Set<String> = emptySet(),
            statusMessage: String? = null,
            isRoomPersistenceEnabled: Boolean = false,
            savedPatientHuancaHistory: List<SavedHuancaEvaluationSummary> = emptyList(),
            isHuancaHistoryExpanded: Boolean = false
        ): HuancaEvaluationSessionState {
            return HuancaEvaluationSessionState(
                huancaEvaluationUuid = HuancaEvaluationIdGenerator.generateUniqueUuid(excludedUuids),
                initialCaregiverQuestions = HuancaInitialCaregiverQuestions(),
                milestoneRecords = emptyMap(),
                generalClinicalObservation = "",
                lastSessionStatusMessage = statusMessage,
                isRoomPersistenceEnabled = isRoomPersistenceEnabled,
                savedPatientHuancaHistory = savedPatientHuancaHistory,
                isHuancaHistoryExpanded = isHuancaHistoryExpanded
            )
        }
    }
}
