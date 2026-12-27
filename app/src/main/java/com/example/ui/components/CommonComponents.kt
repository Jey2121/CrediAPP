package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.AppTab
import com.example.ui.theme.CardSurface
import com.example.ui.theme.ClinicalGreen
import com.example.ui.theme.LocalGenderPalette
import com.example.ui.theme.MutedText
import com.example.ui.theme.SoftGreenPill

@Composable
fun ClinicalSectionCard(
    modifier: Modifier = Modifier,
    borderColor: Color = LocalGenderPalette.current.borderLight,
    backgroundColor: Color = CardSurface,
    cornerRadius: Dp = 20.dp,
    contentPadding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = backgroundColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content
        )
    }
}

@Composable
fun PillBadge(
    text: String,
    backgroundColor: Color,
    textColor: Color,
    borderColor: Color? = null,
    fontSizeSp: Int = 11,
    horizontalPadding: Dp = 10.dp,
    verticalPadding: Dp = 4.dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(backgroundColor)
            .then(
                if (borderColor != null) {
                    Modifier.border(1.dp, borderColor, RoundedCornerShape(50))
                } else {
                    Modifier
                }
            )
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = fontSizeSp.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = (fontSizeSp + 2).sp
        )
    }
}

@Composable
fun StatusGreenDot(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(SoftGreenPill),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(ClinicalGreen)
        )
    }
}

/**
 * Top-right hamburger button (☰) matching Captura_de_pantalla_2026-11-19_115818_24397e30.png:
 * White rounded card (40.dp visual box within a 48.dp accessible touch target) with 3 horizontal dark navy bars.
 */
@Composable
fun CredTopMenuButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "btn_open_nav_drawer"
) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(13.dp))
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = "Abrir menú de navegación CRED"
                role = Role.Button
            }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.size(40.dp),
            shape = RoundedCornerShape(12.dp),
            color = Color.White,
            border = BorderStroke(1.dp, Color(0xFFEAF0F6)),
            shadowElevation = 1.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                HamburgerThreeLinesIcon(
                    tint = Color(0xFF1E2638),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Right-side navigation drawer matching Captura_de_pantalla_2026-11-19_130543_b77269f5.png:
 * - Approx. 65% of screen width, aligned to the right edge
 * - White background, rounded left corners, pastel badges, dark navy text
 * - Header «CRED» and subtitle «Crecimiento y Desarrollo Infantil — MINSA»
 * - Close button «X»
 * - Soft dark scrim over content behind
 * - No version number, no DNI, no "Evaluación en curso" card, and no footer information
 * - Exactly 5 options:
 *   1. Calculadora
 *   2. Curvas OMS
 *   3. Diagnóstico nutricional
 *   4. Prueba EDI
 *   5. Huanca Test
 */
@Composable
fun CredRightNavigationDrawer(
    isOpen: Boolean,
    currentTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!isOpen) return

    val scrimInteractionSource = remember { MutableInteractionSource() }
    val drawerInteractionSource = remember { MutableInteractionSource() }
    var accumulatedRightSwipe by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("cred_right_nav_drawer_overlay")
    ) {
        // Dimmed background scrim behind the drawer
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF1E293B).copy(alpha = 0.42f))
                .clickable(
                    interactionSource = scrimInteractionSource,
                    indication = null,
                    onClick = onClose
                )
                .semantics {
                    contentDescription = "Cerrar menú tocando fuera"
                }
                .testTag("nav_drawer_scrim")
        )

        // Drawer panel on the right (~65% width)
        Surface(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxWidth(0.65f)
                .fillMaxHeight()
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { accumulatedRightSwipe = 0f },
                        onHorizontalDrag = { change, dragAmount ->
                            if (dragAmount > 0f) {
                                accumulatedRightSwipe += dragAmount
                            }
                            if (accumulatedRightSwipe > 36f) {
                                change.consume()
                                accumulatedRightSwipe = 0f
                                onClose()
                            }
                        }
                    )
                }
                .clickable(
                    interactionSource = drawerInteractionSource,
                    indication = null,
                    onClick = {} // Consume taps inside panel so they don't hit scrim
                )
                .testTag("cred_right_nav_drawer"),
            shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp),
            color = Color.White,
            shadowElevation = 12.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp, vertical = 22.dp)
            ) {
                // Header Row: Squircle turquoise logo + CRED title & MINSA subtitle + Close button «X»
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Color(0xFFF0FDFA))
                            .border(1.8.dp, Color(0xFF06B6D4), RoundedCornerShape(13.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        CredSparkleCrossIcon(
                            tint = Color(0xFF0891B2),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "CRED",
                            color = Color(0xFF0F172A),
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.testTag("nav_drawer_header_title")
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Crecimiento y Desarrollo\nInfantil — MINSA",
                            color = Color(0xFF64748B),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.testTag("nav_drawer_header_subtitle")
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    // Close Button «X»
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onClose)
                            .semantics {
                                contentDescription = "Cerrar menú lateral X"
                                role = Role.Button
                            }
                            .testTag("btn_close_nav_drawer"),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFF1F5F9)),
                            contentAlignment = Alignment.Center
                        ) {
                            CloseCrossIcon(
                                tint = Color(0xFF64748B),
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(26.dp))

                // 5 Menu Options
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DrawerMenuOptionItem(
                        label = "Calculadora",
                        selected = currentTab == AppTab.CALCULADORA,
                        testTag = "tab_calculadora",
                        unselectedBadgeBg = Color(0xFFE0F2FE),
                        unselectedIconTint = Color(0xFF0284C7),
                        onClick = {
                            onSelectTab(AppTab.CALCULADORA)
                            onClose()
                        },
                        iconContent = { tint ->
                            CalculatorMenuIcon(tint = tint, modifier = Modifier.size(19.dp))
                        }
                    )

                    DrawerMenuOptionItem(
                        label = "Curvas OMS",
                        selected = currentTab == AppTab.CURVAS_OMS,
                        testTag = "tab_curvas",
                        unselectedBadgeBg = Color(0xFFECFDF5),
                        unselectedIconTint = Color(0xFF0D9488),
                        onClick = {
                            onSelectTab(AppTab.CURVAS_OMS)
                            onClose()
                        },
                        iconContent = { tint ->
                            OmsCurveMenuIcon(tint = tint, modifier = Modifier.size(19.dp))
                        }
                    )

                    DrawerMenuOptionItem(
                        label = "Diagnóstico nutricional",
                        selected = currentTab == AppTab.DIAGNOSTICO,
                        testTag = "tab_diagnostico",
                        unselectedBadgeBg = Color(0xFFEEF2FF),
                        unselectedIconTint = Color(0xFF3B82F6),
                        onClick = {
                            onSelectTab(AppTab.DIAGNOSTICO)
                            onClose()
                        },
                        iconContent = { tint ->
                            ClipboardCheckMenuIcon(tint = tint, modifier = Modifier.size(19.dp))
                        }
                    )

                    DrawerMenuOptionItem(
                        label = "Prueba EDI",
                        selected = currentTab == AppTab.EDI,
                        testTag = "tab_edi",
                        unselectedBadgeBg = Color(0xFFF3E8FF),
                        unselectedIconTint = Color(0xFF7C3AED),
                        onClick = {
                            onSelectTab(AppTab.EDI)
                            onClose()
                        },
                        iconContent = { tint ->
                            ChildDevelopmentMenuIcon(tint = tint, modifier = Modifier.size(19.dp))
                        }
                    )

                    DrawerMenuOptionItem(
                        label = "Huanca Test",
                        selected = currentTab == AppTab.HUANCA_TEST,
                        testTag = "tab_huanca_test",
                        unselectedBadgeBg = Color(0xFFE0F2FE),
                        unselectedIconTint = Color(0xFF0284C7),
                        onClick = {
                            onSelectTab(AppTab.HUANCA_TEST)
                            onClose()
                        },
                        iconContent = { tint ->
                            BrainNeuroMenuIcon(tint = tint, modifier = Modifier.size(19.dp))
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerMenuOptionItem(
    label: String,
    selected: Boolean,
    testTag: String,
    unselectedBadgeBg: Color,
    unselectedIconTint: Color,
    onClick: () -> Unit,
    iconContent: @Composable (Color) -> Unit
) {
    val activeAccentBlue = Color(0xFF0284C7)
    val selectedContainerBg = Color(0xFFEFF8FF)
    val navyTextColor = Color(0xFF0F172A)
    val unselectedTextColor = Color(0xFF475569)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) selectedContainerBg else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics {
                this.selected = selected
                this.role = Role.Tab
                this.contentDescription = label
            }
            .testTag(testTag)
    ) {
        // Left vertical blue accent indicator bar for the selected item
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(4.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                    .background(activeAccentBlue)
                    .testTag("${testTag}_selected_indicator")
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Rounded square icon container
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) activeAccentBlue else unselectedBadgeBg),
                contentAlignment = Alignment.Center
            ) {
                iconContent(if (selected) Color.White else unselectedIconTint)
            }

            Spacer(modifier = Modifier.width(12.dp))

            Text(
                text = label,
                color = if (selected) navyTextColor else unselectedTextColor,
                fontSize = 13.5.sp,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )

            Spacer(modifier = Modifier.width(8.dp))

            if (selected) {
                // Blue indicator dot on the right for selected item
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(activeAccentBlue)
                        .testTag("${testTag}_active_dot")
                )
            } else {
                // Subtle right chevron '>' for unselected items
                ChevronRightMenuIcon(
                    tint = Color(0xFFCBD5E1),
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

@Composable
fun HamburgerThreeLinesIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeWidth = 2.dp.toPx()
        val xStart = w * 0.14f
        val xEnd = w * 0.86f
        drawLine(
            color = tint,
            start = Offset(xStart, h * 0.24f),
            end = Offset(xEnd, h * 0.24f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(xStart, h * 0.50f),
            end = Offset(xEnd, h * 0.50f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(xStart, h * 0.76f),
            end = Offset(xEnd, h * 0.76f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun CredSparkleCrossIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val starPath = Path().apply {
            moveTo(cx, h * 0.12f)
            quadraticTo(cx, cy, w * 0.88f, cy)
            quadraticTo(cx, cy, cx, h * 0.88f)
            quadraticTo(cx, cy, w * 0.12f, cy)
            quadraticTo(cx, cy, cx, h * 0.12f)
            close()
        }
        drawPath(path = starPath, color = tint, style = stroke)
    }
}

@Composable
private fun CloseCrossIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeWidth = 2.dp.toPx()
        drawLine(
            color = tint,
            start = Offset(w * 0.18f, h * 0.18f),
            end = Offset(w * 0.82f, h * 0.82f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        drawLine(
            color = tint,
            start = Offset(w * 0.82f, h * 0.18f),
            end = Offset(w * 0.18f, h * 0.82f),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun ChevronRightMenuIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.32f, h * 0.20f)
            lineTo(w * 0.68f, h * 0.50f)
            lineTo(w * 0.32f, h * 0.80f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun CalculatorMenuIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.20f, h * 0.12f),
            size = Size(w * 0.60f, h * 0.76f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = stroke
        )
        // Top display bar
        drawLine(
            color = tint,
            start = Offset(w * 0.32f, h * 0.30f),
            end = Offset(w * 0.68f, h * 0.30f),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round
        )
        // 4 keypad dots
        val dotRadius = 1.2.dp.toPx()
        drawCircle(tint, radius = dotRadius, center = Offset(w * 0.37f, h * 0.52f))
        drawCircle(tint, radius = dotRadius, center = Offset(w * 0.63f, h * 0.52f))
        drawCircle(tint, radius = dotRadius, center = Offset(w * 0.37f, h * 0.70f))
        drawCircle(tint, radius = dotRadius, center = Offset(w * 0.63f, h * 0.70f))
    }
}

@Composable
private fun OmsCurveMenuIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Axes L-shape
        val axesPath = Path().apply {
            moveTo(w * 0.18f, h * 0.18f)
            lineTo(w * 0.18f, h * 0.82f)
            lineTo(w * 0.84f, h * 0.82f)
        }
        drawPath(axesPath, color = tint, style = stroke)
        // Rising smooth growth curve
        val curvePath = Path().apply {
            moveTo(w * 0.22f, h * 0.74f)
            quadraticTo(w * 0.42f, h * 0.35f, w * 0.82f, h * 0.26f)
        }
        drawPath(curvePath, color = tint, style = stroke)
    }
}

@Composable
private fun ClipboardCheckMenuIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.20f, h * 0.20f),
            size = Size(w * 0.60f, h * 0.68f),
            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            style = stroke
        )
        // Top clip tab
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.36f, h * 0.12f),
            size = Size(w * 0.28f, h * 0.14f),
            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            style = stroke
        )
        // Checkmark inside
        val check = Path().apply {
            moveTo(w * 0.36f, h * 0.56f)
            lineTo(w * 0.46f, h * 0.66f)
            lineTo(w * 0.66f, h * 0.46f)
        }
        drawPath(check, color = tint, style = stroke)
    }
}

@Composable
private fun ChildDevelopmentMenuIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Head circle
        drawCircle(
            color = tint,
            radius = w * 0.16f,
            center = Offset(w * 0.50f, h * 0.30f),
            style = stroke
        )
        // Open arms & body arc
        val bodyPath = Path().apply {
            moveTo(w * 0.24f, h * 0.56f)
            quadraticTo(w * 0.50f, h * 0.48f, w * 0.76f, h * 0.56f)
            moveTo(w * 0.32f, h * 0.84f)
            quadraticTo(w * 0.50f, h * 0.54f, w * 0.68f, h * 0.84f)
        }
        drawPath(bodyPath, color = tint, style = stroke)
    }
}

@Composable
private fun BrainNeuroMenuIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        // Center vertical division
        drawLine(
            color = tint,
            start = Offset(w * 0.50f, h * 0.18f),
            end = Offset(w * 0.50f, h * 0.82f),
            strokeWidth = 1.5.dp.toPx(),
            cap = StrokeCap.Round
        )
        // Left hemisphere lobes
        val leftPath = Path().apply {
            moveTo(w * 0.50f, h * 0.20f)
            cubicTo(w * 0.24f, h * 0.16f, w * 0.16f, h * 0.38f, w * 0.26f, h * 0.50f)
            cubicTo(w * 0.14f, h * 0.62f, w * 0.24f, h * 0.84f, w * 0.50f, h * 0.80f)
        }
        drawPath(leftPath, color = tint, style = stroke)
        // Right hemisphere lobes
        val rightPath = Path().apply {
            moveTo(w * 0.50f, h * 0.20f)
            cubicTo(w * 0.76f, h * 0.16f, w * 0.84f, h * 0.38f, w * 0.74f, h * 0.50f)
            cubicTo(w * 0.86f, h * 0.62f, w * 0.76f, h * 0.84f, w * 0.50f, h * 0.80f)
        }
        drawPath(rightPath, color = tint, style = stroke)
    }
}

@Composable
fun MathGridIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = size.width
        val h = size.height
        val pad = w * 0.12f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, pad),
            size = Size(w - 2 * pad, h - 2 * pad),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            style = stroke
        )
        // Mid lines
        drawLine(tint, Offset(w * 0.5f, pad), Offset(w * 0.5f, h - pad), strokeWidth = 1.3.dp.toPx())
        drawLine(tint, Offset(pad, h * 0.5f), Offset(w - pad, h * 0.5f), strokeWidth = 1.3.dp.toPx())
        // Top-left: +
        val tlX = w * 0.31f
        val tlY = h * 0.31f
        val s = w * 0.07f
        drawLine(tint, Offset(tlX - s, tlY), Offset(tlX + s, tlY), strokeWidth = 1.5.dp.toPx())
        drawLine(tint, Offset(tlX, tlY - s), Offset(tlX, tlY + s), strokeWidth = 1.5.dp.toPx())
        // Top-right: -
        val trX = w * 0.69f
        val trY = h * 0.31f
        drawLine(tint, Offset(trX - s, trY), Offset(trX + s, trY), strokeWidth = 1.5.dp.toPx())
        // Bottom-left: x
        val blX = w * 0.31f
        val blY = h * 0.69f
        val sx = s * 0.8f
        drawLine(tint, Offset(blX - sx, blY - sx), Offset(blX + sx, blY + sx), strokeWidth = 1.5.dp.toPx())
        drawLine(tint, Offset(blX - sx, blY + sx), Offset(blX + sx, blY - sx), strokeWidth = 1.5.dp.toPx())
        // Bottom-right: =
        val brX = w * 0.69f
        val brY = h * 0.69f
        drawLine(tint, Offset(brX - s, brY - s * 0.45f), Offset(brX + s, brY - s * 0.45f), strokeWidth = 1.4.dp.toPx())
        drawLine(tint, Offset(brX - s, brY + s * 0.45f), Offset(brX + s, brY + s * 0.45f), strokeWidth = 1.4.dp.toPx())
    }
}

@Composable
fun TrendLineIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.12f, h * 0.72f)
            lineTo(w * 0.38f, h * 0.44f)
            lineTo(w * 0.58f, h * 0.62f)
            lineTo(w * 0.88f, h * 0.28f)
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun CheckBoxOutlineIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = size.width
        val h = size.height
        val pad = w * 0.14f
        drawRoundRect(
            color = tint,
            topLeft = Offset(pad, pad),
            size = Size(w - 2 * pad, h - 2 * pad),
            cornerRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx()),
            style = stroke
        )
        val check = Path().apply {
            moveTo(w * 0.32f, h * 0.52f)
            lineTo(w * 0.46f, h * 0.65f)
            lineTo(w * 0.70f, h * 0.37f)
        }
        drawPath(check, color = tint, style = stroke)
    }
}

@Composable
fun HeadGearIcon(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = size.width
        val h = size.height
        // Head profile silhouette
        val headPath = Path().apply {
            moveTo(w * 0.32f, h * 0.86f)
            lineTo(w * 0.32f, h * 0.70f)
            cubicTo(w * 0.16f, h * 0.58f, w * 0.18f, h * 0.25f, w * 0.46f, h * 0.15f)
            cubicTo(w * 0.72f, h * 0.12f, w * 0.84f, h * 0.32f, w * 0.82f, h * 0.50f)
            lineTo(w * 0.88f, h * 0.58f)
            lineTo(w * 0.80f, h * 0.62f)
            lineTo(w * 0.78f, h * 0.74f)
            lineTo(w * 0.62f, h * 0.74f)
            lineTo(w * 0.62f, h * 0.86f)
        }
        drawPath(headPath, color = tint, style = stroke)
        // Inner gear circle
        val cx = w * 0.49f
        val cy = h * 0.42f
        val r = w * 0.12f
        drawCircle(color = tint, radius = r, center = Offset(cx, cy), style = stroke)
        // Gear spokes
        val spoke = w * 0.18f
        drawLine(tint, Offset(cx, cy - spoke), Offset(cx, cy + spoke), strokeWidth = 1.4.dp.toPx())
        drawLine(tint, Offset(cx - spoke, cy), Offset(cx + spoke, cy), strokeWidth = 1.4.dp.toPx())
    }
}
