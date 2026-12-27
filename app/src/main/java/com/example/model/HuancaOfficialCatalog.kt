package com.example.model

import com.example.ui.screens.HuancaNeuroArea

/**
 * Columnas oficiales de edad del Huanca Test según Tabla N.º 2 (pág. 106) y Gráfico N.º 1 (pág. 107)
 * del Anexo N.º 10 de la NTS N.º 238-MINSA/DGIESP-2025.
 */
enum class HuancaAgeColumn(
    val ordenColumna: Int,
    val displayLabel: String,
    val shortChipLabel: String,
    val tagSuffix: String,
    val rangoNormativoExpreso: String
) {
    RECIEN_NACIDO(
        ordenColumna = 1,
        displayLabel = "Recién nacido",
        shortChipLabel = "RN",
        tagSuffix = "rn",
        rangoNormativoExpreso = "Entre 15 y 21 días / 2 meses"
    ),
    MESES_3(
        ordenColumna = 2,
        displayLabel = "3 meses",
        shortChipLabel = "3m",
        tagSuffix = "3m",
        rangoNormativoExpreso = "3 a 5 meses"
    ),
    MESES_6(
        ordenColumna = 3,
        displayLabel = "6 meses",
        shortChipLabel = "6m",
        tagSuffix = "6m",
        rangoNormativoExpreso = "6 a 8 meses"
    ),
    MESES_9(
        ordenColumna = 4,
        displayLabel = "9 meses",
        shortChipLabel = "9m",
        tagSuffix = "9m",
        rangoNormativoExpreso = "9 a 11 meses"
    ),
    MESES_12(
        ordenColumna = 5,
        displayLabel = "12 meses",
        shortChipLabel = "12m",
        tagSuffix = "12m",
        rangoNormativoExpreso = "12 a 17 meses"
    ),
    MESES_18(
        ordenColumna = 6,
        displayLabel = "18 meses",
        shortChipLabel = "18m",
        tagSuffix = "18m",
        rangoNormativoExpreso = "18 a 23 meses"
    ),
    MESES_24(
        ordenColumna = 7,
        displayLabel = "24 meses",
        shortChipLabel = "24m",
        tagSuffix = "24m",
        rangoNormativoExpreso = "24 a 29 meses"
    ),
    MESES_30(
        ordenColumna = 8,
        displayLabel = "30 meses",
        shortChipLabel = "30m",
        tagSuffix = "30m",
        rangoNormativoExpreso = "30 a 36 meses"
    )
}

/**
 * Modelo inmutable de un hito oficial del Huanca Test (Anexo N.º 10, Tabla N.º 2, pág. 106).
 *
 * NOTA IMPORTANTE: [idInterno] es exclusivamente un identificador técnico de la aplicación y
 * jamás debe mostrarse en la interfaz como si fuera un código oficial del MINSA.
 */
data class HuancaMilestone(
    val idInterno: String,
    val area: HuancaNeuroArea,
    val edadColumna: HuancaAgeColumn,
    val nombreCorto: String,
    val descripcionOficial: String,
    val ordenArea: Int,
    val ordenColumna: Int,
    val fuenteNormativa: String = "NTS N.º 238-MINSA/DGIESP-2025",
    val paginaFuente: Int = 106
)

/**
 * Categoría oficial de estado de selección de pauta según las reglas del Anexo N.º 10 (pág. 104).
 */
enum class HuancaPautaStateCategory(val officialStatusTitle: String) {
    DETERMINED_AUTOMATICALLY("Pauta determinada automáticamente"),
    NOT_DETERMINED_MISSING_DATA("Pauta no determinada por ausencia de datos"),
    PENDING_NORMATIVE_CONFIRMATION("Pauta pendiente de confirmación normativa"),
    OUT_OF_RANGE_OVER_36M("Edad fuera del alcance de Huanca Test (máximo 36 meses)")
}

/**
 * Resultado completo y auditable del motor de selección de pauta por edad para Huanca Test.
 *
 * Distingue explícitamente el texto normativo expreso del Anexo N.º 10 (págs. 102 y 104) de la
 * decisión operativa de implementación sobre el uso de la edad corregida en prematuros menores
 * de 24 meses, la cual queda sujeta a validación clínica.
 */
data class HuancaPautaSelectionResult(
    val category: HuancaPautaStateCategory,
    val pautaOficial: HuancaAgeColumn?,
    val badgeText: String,
    val governingAgeLabel: String,
    val governingAgeValueAMD: String,
    val reasonDescription: String,
    val usesCorrectedAgeAsOperationalCriterion: Boolean,
    val operationalCriterionNotice: String?
)

/**
 * Catálogo Oficial e Inmutable de los 34 hitos del Huanca Test y motor de selección de pauta
 * conforme a la NTS N.º 238-MINSA/DGIESP-2025, Anexo N.º 10 (páginas 102–107).
 */
object HuancaOfficialCatalog {

    const val FUENTE_NORMATIVA_OFICIAL = "NTS N.º 238-MINSA/DGIESP-2025"
    const val ANEXO_OFICIAL = "Anexo N.º 10 — Guía de procedimiento para la vigilancia y tamizaje del desarrollo infantil"
    const val INSTRUCCION_APLICACION_OFICIAL =
        "Priorizar la observación directa de la conducta del niño o niña; si algún hito no puede ser observado directamente, preguntar al padre, madre o cuidador si realiza la acción (Anexo 10, págs. 103 y 105). Comprobar los hitos en la línea de su pauta de edad y en todas las columnas a su izquierda."

    const val NOTA_CRITERIO_OPERATIVO_EDAD_CORREGIDA =
        "Nota de validación clínica: El Anexo 10 (pág. 102) establece calcular la edad corregida en prematuros menores de 2 años, pero la pág. 104 no especifica de forma inequívoca que siempre gobierne automáticamente la tabla de pautas. Su uso aquí es un criterio operativo de implementación sujeto a validación clínica."

    /**
     * Lista inmutable con los 34 hitos oficiales de la Tabla N.º 2 (página 106),
     * verificados con el Gráfico N.º 1 (página 107).
     *
     * No se inventan hitos para las celdas vacías oficiales:
     * - Motor grueso: 24 meses y 30 meses vacíos (6 hitos).
     * - Motor fino: 18 meses, 24 meses y 30 meses vacíos (5 hitos).
     * - Social: 30 meses vacío (7 hitos).
     * - Cognitivo: 8 hitos completos.
     * - Habla: 8 hitos completos.
     */
    val allMilestones: List<HuancaMilestone> = listOf(
        // ====================================================================
        // 1. MOTOR GRUESO (6 hitos; 24 meses y 30 meses vacíos)
        // ====================================================================
        HuancaMilestone(
            idInterno = "HUANCA_MG_RN",
            area = HuancaNeuroArea.MOTOR_GRUESO,
            edadColumna = HuancaAgeColumn.RECIEN_NACIDO,
            nombreCorto = "Postura fetal",
            descripcionOficial = "Permanece con las extremidades flexionadas, por momentos las estira.",
            ordenArea = 1,
            ordenColumna = 1
        ),
        HuancaMilestone(
            idInterno = "HUANCA_MG_3M",
            area = HuancaNeuroArea.MOTOR_GRUESO,
            edadColumna = HuancaAgeColumn.MESES_3,
            nombreCorto = "Sostén cefálico",
            descripcionOficial = "Al sostenerlo por los hombros mantiene la cabeza erguida firmemente.",
            ordenArea = 1,
            ordenColumna = 2
        ),
        HuancaMilestone(
            idInterno = "HUANCA_MG_6M",
            area = HuancaNeuroArea.MOTOR_GRUESO,
            edadColumna = HuancaAgeColumn.MESES_6,
            nombreCorto = "Se mantiene sentado",
            descripcionOficial = "Permanece sentado sin apoyo y sin caerse cuando lo sientan.",
            ordenArea = 1,
            ordenColumna = 3
        ),
        HuancaMilestone(
            idInterno = "HUANCA_MG_9M",
            area = HuancaNeuroArea.MOTOR_GRUESO,
            edadColumna = HuancaAgeColumn.MESES_9,
            nombreCorto = "Se sienta",
            descripcionOficial = "Estando echado, se impulsa y sin ayuda se sienta solo.",
            ordenArea = 1,
            ordenColumna = 4
        ),
        HuancaMilestone(
            idInterno = "HUANCA_MG_12M",
            area = HuancaNeuroArea.MOTOR_GRUESO,
            edadColumna = HuancaAgeColumn.MESES_12,
            nombreCorto = "Camina",
            descripcionOficial = "Sin apoyo da unos pasos de un lado a otro.",
            ordenArea = 1,
            ordenColumna = 5
        ),
        HuancaMilestone(
            idInterno = "HUANCA_MG_18M",
            area = HuancaNeuroArea.MOTOR_GRUESO,
            edadColumna = HuancaAgeColumn.MESES_18,
            nombreCorto = "Corre",
            descripcionOficial = "Estando echado se sienta, se para sin ayuda, camina y corre.",
            ordenArea = 1,
            ordenColumna = 6
        ),

        // ====================================================================
        // 2. MOTOR FINO (5 hitos; 18 meses, 24 meses y 30 meses vacíos)
        // ====================================================================
        HuancaMilestone(
            idInterno = "HUANCA_MF_RN",
            area = HuancaNeuroArea.MOTOR_FINO,
            edadColumna = HuancaAgeColumn.RECIEN_NACIDO,
            nombreCorto = "Manos cerradas",
            descripcionOficial = "Mantiene las manos empuñadas y abre los dedos por momentos.",
            ordenArea = 2,
            ordenColumna = 1
        ),
        HuancaMilestone(
            idInterno = "HUANCA_MF_3M",
            area = HuancaNeuroArea.MOTOR_FINO,
            edadColumna = HuancaAgeColumn.MESES_3,
            nombreCorto = "Manos abiertas",
            descripcionOficial = "Mantiene las manos abiertas la mayor parte del tiempo.",
            ordenArea = 2,
            ordenColumna = 2
        ),
        HuancaMilestone(
            idInterno = "HUANCA_MF_6M",
            area = HuancaNeuroArea.MOTOR_FINO,
            edadColumna = HuancaAgeColumn.MESES_6,
            nombreCorto = "Transfiere",
            descripcionOficial = "Lleva un objeto de una mano a otra.",
            ordenArea = 2,
            ordenColumna = 3
        ),
        HuancaMilestone(
            idInterno = "HUANCA_MF_9M",
            area = HuancaNeuroArea.MOTOR_FINO,
            edadColumna = HuancaAgeColumn.MESES_9,
            nombreCorto = "Pinza inmadura",
            descripcionOficial = "Coge objetos con toda la mano.",
            ordenArea = 2,
            ordenColumna = 4
        ),
        HuancaMilestone(
            idInterno = "HUANCA_MF_12M",
            area = HuancaNeuroArea.MOTOR_FINO,
            edadColumna = HuancaAgeColumn.MESES_12,
            nombreCorto = "Pinza madura",
            descripcionOficial = "Coge objetos pequeños entre el pulgar y el índice.",
            ordenArea = 2,
            ordenColumna = 5
        ),

        // ====================================================================
        // 3. SOCIAL (7 hitos; 30 meses vacío)
        // ====================================================================
        HuancaMilestone(
            idInterno = "HUANCA_SO_RN",
            area = HuancaNeuroArea.SOCIAL,
            edadColumna = HuancaAgeColumn.RECIEN_NACIDO,
            nombreCorto = "Mira",
            descripcionOficial = "Fija la mirada en los ojos de la persona que le mira.",
            ordenArea = 3,
            ordenColumna = 1
        ),
        HuancaMilestone(
            idInterno = "HUANCA_SO_3M",
            area = HuancaNeuroArea.SOCIAL,
            edadColumna = HuancaAgeColumn.MESES_3,
            nombreCorto = "Sonríe-ríe",
            descripcionOficial = "Mira a los ojos y sonríe-ríe a las personas sin necesidad de hacerle cosquillas.",
            ordenArea = 3,
            ordenColumna = 2
        ),
        HuancaMilestone(
            idInterno = "HUANCA_SO_6M",
            area = HuancaNeuroArea.SOCIAL,
            edadColumna = HuancaAgeColumn.MESES_6,
            nombreCorto = "Abraza",
            descripcionOficial = "Mira a los ojos, sonríe, estira los brazos para que lo carguen y se abraza fuertemente.",
            ordenArea = 3,
            ordenColumna = 3
        ),
        HuancaMilestone(
            idInterno = "HUANCA_SO_9M",
            area = HuancaNeuroArea.SOCIAL,
            edadColumna = HuancaAgeColumn.MESES_9,
            nombreCorto = "Imita",
            descripcionOficial = "Mira a los ojos, sonríe, hace “ojitos”, dice adiós con la mano, aplaude, da besos, se tapa con el pañal como juego, se esconde y juega a “¿Dónde está el bebé? ¡Aquí está!”",
            ordenArea = 3,
            ordenColumna = 4
        ),
        HuancaMilestone(
            idInterno = "HUANCA_SO_12M",
            area = HuancaNeuroArea.SOCIAL,
            edadColumna = HuancaAgeColumn.MESES_12,
            nombreCorto = "Señala",
            descripcionOficial = "Cuando quiere algo que no puede alcanzar, mira a los ojos y con la mano o con el dedo lo señala. Siempre mira a los ojos de las personas y les sonríe.",
            ordenArea = 3,
            ordenColumna = 5
        ),
        HuancaMilestone(
            idInterno = "HUANCA_SO_18M",
            area = HuancaNeuroArea.SOCIAL,
            edadColumna = HuancaAgeColumn.MESES_18,
            nombreCorto = "Muestra",
            descripcionOficial = "Mira a los ojos, sonríe y trae objetos para jugar, muestra y comparte su interés.",
            ordenArea = 3,
            ordenColumna = 6
        ),
        HuancaMilestone(
            idInterno = "HUANCA_SO_24M",
            area = HuancaNeuroArea.SOCIAL,
            edadColumna = HuancaAgeColumn.MESES_24,
            nombreCorto = "Juega",
            descripcionOficial = "Mira a los ojos, sonríe y se acerca a otros niños para jugar.",
            ordenArea = 3,
            ordenColumna = 7
        ),

        // ====================================================================
        // 4. COGNITIVO (8 hitos; todas las columnas completas)
        // ====================================================================
        HuancaMilestone(
            idInterno = "HUANCA_CO_RN",
            area = HuancaNeuroArea.COGNITIVA,
            edadColumna = HuancaAgeColumn.RECIEN_NACIDO,
            nombreCorto = "Mira",
            descripcionOficial = "Fija la mirada en los ojos de la persona que le mira.",
            ordenArea = 4,
            ordenColumna = 1
        ),
        HuancaMilestone(
            idInterno = "HUANCA_CO_3M",
            area = HuancaNeuroArea.COGNITIVA,
            edadColumna = HuancaAgeColumn.MESES_3,
            nombreCorto = "Se interesa",
            descripcionOficial = "Intenta coger objetos que ve, como un juguete en movimiento delante de él o ella.",
            ordenArea = 4,
            ordenColumna = 2
        ),
        HuancaMilestone(
            idInterno = "HUANCA_CO_6M",
            area = HuancaNeuroArea.COGNITIVA,
            edadColumna = HuancaAgeColumn.MESES_6,
            nombreCorto = "Examina",
            descripcionOficial = "Coge objetos, examina juguetes: Los mira, los huele, los lleva a la boca y los tira.",
            ordenArea = 4,
            ordenColumna = 3
        ),
        HuancaMilestone(
            idInterno = "HUANCA_CO_9M",
            area = HuancaNeuroArea.COGNITIVA,
            edadColumna = HuancaAgeColumn.MESES_9,
            nombreCorto = "Busca",
            descripcionOficial = "Busca y encuentra objetos o juguetes que ve esconder o tapar con un pañal.",
            ordenArea = 4,
            ordenColumna = 4
        ),
        HuancaMilestone(
            idInterno = "HUANCA_CO_12M",
            area = HuancaNeuroArea.COGNITIVA,
            edadColumna = HuancaAgeColumn.MESES_12,
            nombreCorto = "Voltea",
            descripcionOficial = "Gira la cabeza y mira a la persona cuando lo llaman por su nombre. Entiende de 3 a 5 palabras, incluyendo su nombre. Sabe quién es mamá, quién es papá.",
            ordenArea = 4,
            ordenColumna = 5
        ),
        HuancaMilestone(
            idInterno = "HUANCA_CO_18M",
            area = HuancaNeuroArea.COGNITIVA,
            edadColumna = HuancaAgeColumn.MESES_18,
            nombreCorto = "Reconoce",
            descripcionOficial = "Reconoce partes de su cuerpo. Entre tres o más objetos que están a la vista en la habitación, selecciona y trae el que se le pide.",
            ordenArea = 4,
            ordenColumna = 6
        ),
        HuancaMilestone(
            idInterno = "HUANCA_CO_24M",
            area = HuancaNeuroArea.COGNITIVA,
            edadColumna = HuancaAgeColumn.MESES_24,
            nombreCorto = "Recuerda",
            descripcionOficial = "Cuando se le indica, sale a buscar y trae objetos que le piden y que están en otra habitación.",
            ordenArea = 4,
            ordenColumna = 7
        ),
        HuancaMilestone(
            idInterno = "HUANCA_CO_30M",
            area = HuancaNeuroArea.COGNITIVA,
            edadColumna = HuancaAgeColumn.MESES_30,
            nombreCorto = "Obedece",
            descripcionOficial = "Sigue dos órdenes seguidas, como: “Abre la boca y tócate la nariz” o “cierra la puerta y apaga la luz”.",
            ordenArea = 4,
            ordenColumna = 8
        ),

        // ====================================================================
        // 5. HABLA (8 hitos; todas las columnas completas)
        // ====================================================================
        HuancaMilestone(
            idInterno = "HUANCA_HA_RN",
            area = HuancaNeuroArea.HABLA_LENGUAJE,
            edadColumna = HuancaAgeColumn.RECIEN_NACIDO,
            nombreCorto = "Llora",
            descripcionOficial = "Comunica sus necesidades a través de distintos tipos de llanto.",
            ordenArea = 5,
            ordenColumna = 1
        ),
        HuancaMilestone(
            idInterno = "HUANCA_HA_3M",
            area = HuancaNeuroArea.HABLA_LENGUAJE,
            edadColumna = HuancaAgeColumn.MESES_3,
            nombreCorto = "Guturea",
            descripcionOficial = "Emite sonidos guturales. Son consonantes y vocales aisladas: “aaa”, “mmm”, “eee”.",
            ordenArea = 5,
            ordenColumna = 2
        ),
        HuancaMilestone(
            idInterno = "HUANCA_HA_6M",
            area = HuancaNeuroArea.HABLA_LENGUAJE,
            edadColumna = HuancaAgeColumn.MESES_6,
            nombreCorto = "Silabea",
            descripcionOficial = "Une una consonante con una vocal. Dice sílabas aisladas como: “ma”, “pa”, “ta”, “ka”.",
            ordenArea = 5,
            ordenColumna = 3
        ),
        HuancaMilestone(
            idInterno = "HUANCA_HA_9M",
            area = HuancaNeuroArea.HABLA_LENGUAJE,
            edadColumna = HuancaAgeColumn.MESES_9,
            nombreCorto = "Balbucea",
            descripcionOficial = "Une dos o más sílabas y las repite, todavía sin un sentido o significado, por ejemplo: “mamamama”, “papapapa”.",
            ordenArea = 5,
            ordenColumna = 4
        ),
        HuancaMilestone(
            idInterno = "HUANCA_HA_12M",
            area = HuancaNeuroArea.HABLA_LENGUAJE,
            edadColumna = HuancaAgeColumn.MESES_12,
            nombreCorto = "Palabrea",
            descripcionOficial = "Dice una palabra suelta con sentido o significado. Le dice “mamá” a la mamá, “papá” al papá.",
            ordenArea = 5,
            ordenColumna = 5
        ),
        HuancaMilestone(
            idInterno = "HUANCA_HA_18M",
            area = HuancaNeuroArea.HABLA_LENGUAJE,
            edadColumna = HuancaAgeColumn.MESES_18,
            nombreCorto = "Parlotea",
            descripcionOficial = "Dice algunas palabras en medio de muchos sonidos: “uhmm mamá, uhmmm papá”.",
            ordenArea = 5,
            ordenColumna = 6
        ),
        HuancaMilestone(
            idInterno = "HUANCA_HA_24M",
            area = HuancaNeuroArea.HABLA_LENGUAJE,
            edadColumna = HuancaAgeColumn.MESES_24,
            nombreCorto = "Frasea",
            descripcionOficial = "Dice dos o más palabras juntas, sin verbo: “mamá leche”, “mamá pan”.",
            ordenArea = 5,
            ordenColumna = 7
        ),
        HuancaMilestone(
            idInterno = "HUANCA_HA_30M",
            area = HuancaNeuroArea.HABLA_LENGUAJE,
            edadColumna = HuancaAgeColumn.MESES_30,
            nombreCorto = "Oraciones",
            descripcionOficial = "Dice dos o más palabras juntas incluyendo el verbo: “mamá dame leche”.",
            ordenArea = 5,
            ordenColumna = 8
        )
    )

    /**
     * Devuelve todos los hitos del catálogo correspondientes a un área específica,
     * ordenados cronológicamente por columna de edad.
     */
    fun getMilestonesByArea(area: HuancaNeuroArea): List<HuancaMilestone> =
        allMilestones.filter { it.area == area }.sortedBy { it.ordenColumna }

    /**
     * Devuelve el hito ubicado en la celda exacta (área, columna de edad), o `null`
     * si dicha celda está vacía en la Tabla N.º 2 (pág. 106).
     */
    fun getMilestoneAtCell(area: HuancaNeuroArea, column: HuancaAgeColumn): HuancaMilestone? =
        allMilestones.firstOrNull { it.area == area && it.edadColumna == column }

    /**
     * Regla oficial de hitos acumulados (Anexo N.º 10, pág. 105):
     * «Para la aplicación de las preguntas del Huanca Test, se comprueban los hitos de desarrollo
     * en la línea de su edad y a la izquierda».
     *
     * Devuelve todos los hitos cuya columna tenga `ordenColumna <= pauta.ordenColumna`,
     * ordenados por área (`1..5`) y luego por columna (`1..8`).
     *
     * Totales acumulados oficiales:
     * - Recién nacido: 5
     * - 3 meses: 10
     * - 6 meses: 15
     * - 9 meses: 20
     * - 12 meses: 25
     * - 18 meses: 29
     * - 24 meses: 32
     * - 30 meses: 34
     */
    fun getApplicableMilestonesForPauta(pauta: HuancaAgeColumn): List<HuancaMilestone> =
        allMilestones
            .filter { it.ordenColumna <= pauta.ordenColumna }
            .sortedWith(compareBy<HuancaMilestone> { it.ordenArea }.thenBy { it.ordenColumna })

    /**
     * Devuelve los hitos aplicables para un área específica y una pauta dada
     * (los hitos del área en la columna de la pauta y todas las columnas a su izquierda),
     * ordenados cronológicamente desde Recién nacido hasta la columna aplicable más reciente.
     */
    fun getApplicableMilestonesForAreaAndPauta(
        area: HuancaNeuroArea,
        pauta: HuancaAgeColumn
    ): List<HuancaMilestone> =
        allMilestones
            .filter { it.area == area && it.ordenColumna <= pauta.ordenColumna }
            .sortedBy { it.ordenColumna }

    /**
     * Devuelve el hito seleccionado por defecto al abrir «Registro de Hito» para un área y pauta:
     * el hito de la columna de la pauta activa o, si esa celda está vacía en la Tabla N.º 2,
     * el hito aplicable más reciente de esa área (el de mayor `ordenColumna <= pauta.ordenColumna`).
     */
    fun getDefaultMilestoneForAreaAndPauta(
        area: HuancaNeuroArea,
        pauta: HuancaAgeColumn
    ): HuancaMilestone =
        getApplicableMilestonesForAreaAndPauta(area, pauta).last()

    /**
     * Determina la pauta oficial del Huanca Test reutilizando exclusivamente los cálculos
     * de edad cronológica y edad corregida existentes en [CredEdiUiState] ([ClinicalAgeCalculator]).
     *
     * Reglas de límites de edad:
     * - Emplea meses calendario cumplidos y días del mes calendario reales calculados por
     *   [ClinicalAgeCalculator], sin usar jamás topes fijos de 29 o 30 días.
     * - La pauta de Recién nacido cubre:
     *   a) Entre 15 y 21 días (`mesesCumplidos == 0 && dias in 15..21`).
     *   b) 2 meses (`mesesCumplidos == 2`, todo el mes calendario completo hasta el día anterior a cumplir 3 meses).
     * - La pauta de 30 meses cubre desde los 30 meses cumplidos hasta el día anterior a cumplir 37 meses (`mesesCumplidos in 30..36`).
     * - A partir de los 37 meses cumplidos (`mesesCumplidos >= 37`), la edad está fuera del alcance de Huanca Test.
     * - Los intervalos antes de los 2 meses no definidos expresamente en la tabla de la pág. 104
     *   (`0 a 14 días` y `22 días hasta el día anterior a cumplir 2 meses`) se marcan como
     *   «Pauta pendiente de confirmar» (`PENDING_NORMATIVE_CONFIRMATION`), sin inventar pauta automática.
     */
    fun selectPautaForState(state: CredEdiUiState): HuancaPautaSelectionResult {
        if (!state.ediHasFechaNacimientoValida) {
            return HuancaPautaSelectionResult(
                category = HuancaPautaStateCategory.NOT_DETERMINED_MISSING_DATA,
                pautaOficial = null,
                badgeText = "Por determinar",
                governingAgeLabel = "Sin fecha válida",
                governingAgeValueAMD = "No disponible",
                reasonDescription = "Pauta no determinada por ausencia de datos: registre una fecha de nacimiento y evaluación válidas en CRED.",
                usesCorrectedAgeAsOperationalCriterion = false,
                operationalCriterionNotice = null
            )
        }

        // Validaciones de integridad de datos gestacionales en menores de 24 meses:
        // Nunca asignar pauta automática si hay contradicción gestacional o si falta confirmar
        // la condición al nacer o las semanas gestacionales en un prematuro < 24 meses.
        if (state.ediHasGestationalContradiction) {
            return HuancaPautaSelectionResult(
                category = HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION,
                pautaOficial = null,
                badgeText = "Pauta pendiente de confirmar",
                governingAgeLabel = "Datos gestacionales en revisión",
                governingAgeValueAMD = state.edadCronologicaAMD,
                reasonDescription = "Pauta pendiente de confirmación normativa: existe contradicción en los datos gestacionales registrados.",
                usesCorrectedAgeAsOperationalCriterion = false,
                operationalCriterionNotice = null
            )
        }

        if (state.isCorrectedAgePending) {
            return HuancaPautaSelectionResult(
                category = HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION,
                pautaOficial = null,
                badgeText = "Pauta pendiente de confirmar",
                governingAgeLabel = "Edad corregida pendiente de EG",
                governingAgeValueAMD = state.edadCronologicaAMD,
                reasonDescription = "Pauta pendiente de confirmación normativa: paciente prematuro (< 37 semanas) menor de 24 meses sin semanas gestacionales completas para calcular edad corregida.",
                usesCorrectedAgeAsOperationalCriterion = false,
                operationalCriterionNotice = null
            )
        }

        if (state.isBirthMaturityConfirmationPendingInUnder24m) {
            return HuancaPautaSelectionResult(
                category = HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION,
                pautaOficial = null,
                badgeText = "Pauta pendiente de confirmar",
                governingAgeLabel = "Condición al nacer por confirmar",
                governingAgeValueAMD = state.edadCronologicaAMD,
                reasonDescription = "Pauta pendiente de confirmación normativa: confirme la condición al nacer (a término o prematuro) en menor de 24 meses.",
                usesCorrectedAgeAsOperationalCriterion = false,
                operationalCriterionNotice = null
            )
        }

        // Criterio operativo de implementación sobre Edad Corregida (Anexo 10, pág. 102):
        // En prematuros (< 37 semanas) con edad cronológica < 24 meses, ClinicalAgeCalculator
        // activa `aplicaEdadCorregida = true`.
        val useCorrectedAge = state.aplicaEdadCorregida
        if (useCorrectedAge) {
            // Si la edad corregida aún no alcanza las 40 semanas postmenstruales
            // (los días cronológicos vividos son menores que los días a restar por prematuridad,
            // o los valores calculados son negativos), nunca asignar pauta automática.
            val isPreTermPostmenstrual = state.edadCronologicaTotalDias < state.diasRestarPrematuridad
            if (isPreTermPostmenstrual || state.edadCorregidaTotalDias < 0 || state.edadCorregidaMeses < 0 || state.edadCorregidaDias < 0) {
                return HuancaPautaSelectionResult(
                    category = HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION,
                    pautaOficial = null,
                    badgeText = "Pauta pendiente de confirmar",
                    governingAgeLabel = "Edad corregida (< 24m prematuro)",
                    governingAgeValueAMD = state.edadCorregidaNumericaAMD,
                    reasonDescription = "Pauta pendiente de confirmación normativa: la edad corregida actual (${state.edadCorregidaNumericaAMD}, cronológica ${state.edadCronologicaAMD}) aún no alcanza las 40 semanas postmenstruales.",
                    usesCorrectedAgeAsOperationalCriterion = true,
                    operationalCriterionNotice = NOTA_CRITERIO_OPERATIVO_EDAD_CORREGIDA
                )
            }

            return evaluateCalendarAgeToPauta(
                completedMonths = state.edadCorregidaMeses,
                remainingDaysInMonth = state.edadCorregidaDias,
                totalDays = state.edadCorregidaTotalDias.toLong(),
                governingAgeLabel = "Edad corregida (criterio operativo < 24m)",
                governingAgeValueAMD = state.edadCorregidaNumericaAMD,
                chronologicalAgeValueAMD = state.edadCronologicaAMD,
                usesCorrectedAgeAsOperationalCriterion = true
            )
        }

        // Paciente a término o prematuro con edad cronológica >= 24 meses: gobierna la edad cronológica.
        val governingLabel = if (state.esPrematuro && state.edadCronologicaMeses >= 24) {
            "Edad cronológica (≥ 24 meses, sin corrección)"
        } else {
            "Edad cronológica"
        }

        return evaluateCalendarAgeToPauta(
            completedMonths = state.edadCronologicaMeses,
            remainingDaysInMonth = state.edadCronologicaDias,
            totalDays = state.edadCronologicaTotalDias.toLong(),
            governingAgeLabel = governingLabel,
            governingAgeValueAMD = state.edadCronologicaAMD,
            chronologicalAgeValueAMD = state.edadCronologicaAMD,
            usesCorrectedAgeAsOperationalCriterion = false
        )
    }

    /**
     * Evalúa meses calendario cumplidos y días reales contra la tabla expresa de la pág. 104
     * del Anexo N.º 10 (NTS N.º 238-MINSA/DGIESP-2025), sin topes fijos de 29 o 30 días.
     */
    fun evaluateCalendarAgeToPauta(
        completedMonths: Int,
        remainingDaysInMonth: Int,
        totalDays: Long,
        governingAgeLabel: String = "Edad cronológica",
        governingAgeValueAMD: String = "${completedMonths / 12}a ${completedMonths % 12}m ${remainingDaysInMonth}d",
        chronologicalAgeValueAMD: String = governingAgeValueAMD,
        usesCorrectedAgeAsOperationalCriterion: Boolean = false
    ): HuancaPautaSelectionResult {
        val operationalNotice = if (usesCorrectedAgeAsOperationalCriterion) {
            NOTA_CRITERIO_OPERATIVO_EDAD_CORREGIDA
        } else {
            null
        }

        if (totalDays < 0 || completedMonths < 0 || remainingDaysInMonth < 0) {
            return HuancaPautaSelectionResult(
                category = HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION,
                pautaOficial = null,
                badgeText = "Pauta pendiente de confirmar",
                governingAgeLabel = governingAgeLabel,
                governingAgeValueAMD = governingAgeValueAMD,
                reasonDescription = "Pauta pendiente de confirmación normativa: edad calculada negativa o fuera de rango válido ($governingAgeValueAMD).",
                usesCorrectedAgeAsOperationalCriterion = usesCorrectedAgeAsOperationalCriterion,
                operationalCriterionNotice = operationalNotice
            )
        }

        val mappedPauta: HuancaAgeColumn? = when {
            // Entre 15 y 21 días -> Recién nacido
            completedMonths == 0 && remainingDaysInMonth in 15..21 -> HuancaAgeColumn.RECIEN_NACIDO
            // 2 meses (todo el mes calendario completo desde que cumple 2 meses hasta el día anterior a cumplir 3 meses) -> Recién nacido
            completedMonths == 2 -> HuancaAgeColumn.RECIEN_NACIDO
            // 3 a 5 meses -> 3 meses
            completedMonths in 3..5 -> HuancaAgeColumn.MESES_3
            // 6 a 8 meses -> 6 meses
            completedMonths in 6..8 -> HuancaAgeColumn.MESES_6
            // 9 a 11 meses -> 9 meses
            completedMonths in 9..11 -> HuancaAgeColumn.MESES_9
            // 12 a 17 meses (incluye 15 meses -> 12 meses) -> 12 meses
            completedMonths in 12..17 -> HuancaAgeColumn.MESES_12
            // 18 a 23 meses -> 18 meses
            completedMonths in 18..23 -> HuancaAgeColumn.MESES_18
            // 24 a 29 meses -> 24 meses
            completedMonths in 24..29 -> HuancaAgeColumn.MESES_24
            // 30 a 36 meses (desde los 30 meses cumplidos hasta el día anterior a cumplir 37 meses) -> 30 meses
            completedMonths in 30..36 -> HuancaAgeColumn.MESES_30
            else -> null
        }

        if (mappedPauta != null) {
            val ageExplanation = if (usesCorrectedAgeAsOperationalCriterion) {
                "Pauta ${mappedPauta.displayLabel} seleccionada con $governingAgeLabel ($governingAgeValueAMD; edad cronológica $chronologicalAgeValueAMD) según tramo «${mappedPauta.rangoNormativoExpreso}» (Anexo 10, pág. 104)."
            } else {
                "Pauta ${mappedPauta.displayLabel} determinada con $governingAgeLabel ($governingAgeValueAMD) según tramo «${mappedPauta.rangoNormativoExpreso}» (Anexo 10, pág. 104)."
            }
            return HuancaPautaSelectionResult(
                category = HuancaPautaStateCategory.DETERMINED_AUTOMATICALLY,
                pautaOficial = mappedPauta,
                badgeText = "Pauta: ${mappedPauta.displayLabel}",
                governingAgeLabel = governingAgeLabel,
                governingAgeValueAMD = governingAgeValueAMD,
                reasonDescription = ageExplanation,
                usesCorrectedAgeAsOperationalCriterion = usesCorrectedAgeAsOperationalCriterion,
                operationalCriterionNotice = operationalNotice
            )
        }

        // Si tiene 37 meses cumplidos o más -> Edad fuera del alcance de Huanca Test (máximo 36 meses)
        if (completedMonths >= 37) {
            return HuancaPautaSelectionResult(
                category = HuancaPautaStateCategory.OUT_OF_RANGE_OVER_36M,
                pautaOficial = null,
                badgeText = "Edad fuera del alcance (> 36 meses)",
                governingAgeLabel = governingAgeLabel,
                governingAgeValueAMD = governingAgeValueAMD,
                reasonDescription = "Edad fuera del alcance de Huanca Test (máximo 36 meses): el paciente registra $governingAgeValueAMD ($governingAgeLabel).",
                usesCorrectedAgeAsOperationalCriterion = usesCorrectedAgeAsOperationalCriterion,
                operationalCriterionNotice = operationalNotice
            )
        }

        // Intervalos antes de los 2 meses no definidos de manera expresa en la tabla de la pág. 104:
        // - 0 a 14 días (completedMonths == 0 && remainingDaysInMonth in 0..14)
        // - 22 días hasta el día anterior a cumplir 2 meses ((completedMonths == 0 && remainingDaysInMonth >= 22) || completedMonths == 1)
        return HuancaPautaSelectionResult(
            category = HuancaPautaStateCategory.PENDING_NORMATIVE_CONFIRMATION,
            pautaOficial = null,
            badgeText = "Pauta pendiente de confirmar",
            governingAgeLabel = governingAgeLabel,
            governingAgeValueAMD = governingAgeValueAMD,
            reasonDescription = "Pauta pendiente de confirmar: la edad actual ($governingAgeValueAMD, $governingAgeLabel) se encuentra en un intervalo antes de los 2 meses no asignado de forma expresa en la tabla de la pág. 104 (Anexo 10).",
            usesCorrectedAgeAsOperationalCriterion = usesCorrectedAgeAsOperationalCriterion,
            operationalCriterionNotice = operationalNotice
        )
    }
}
