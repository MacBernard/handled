package com.macbernardsoft.handled.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macbernardsoft.handled.ui.theme.ConfidenceHighDot
import com.macbernardsoft.handled.ui.theme.ConfidenceLowDot
import com.macbernardsoft.handled.ui.theme.FlagshipDarkTopHighlight
import com.macbernardsoft.handled.ui.theme.FlagshipError
import com.macbernardsoft.handled.ui.theme.HandledFontFamily

/**
 * Prompt D1 flagship card:
 * - 24dp corner radius
 * - Flat surfaceContainer (#17191C) with 1dp hairline outlineVariant (#2B2F33) border
 * - Subtle 1dp top-edge light highlight only (zero glow, zero gradient)
 */
@Composable
fun HandledCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    contentPadding: Dp = 18.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(containerColor)
            .border(width = 1.dp, color = borderColor, shape = shape)
            .drawBehind {
                // Only allowed flourish per D1: subtle 1dp top-edge light highlight
                val inset = cornerRadius.toPx() * 0.7f
                drawLine(
                    color = FlagshipDarkTopHighlight,
                    start = Offset(inset, 1f),
                    end = Offset(size.width - inset, 1f),
                    strokeWidth = 1.dp.toPx(),
                )
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(contentPadding),
            content = content,
        )
    }
}

/**
 * Prompt D1 primary action pill: 24dp radius, flat muted sage green (#93B49B), dark ink text.
 */
@Composable
fun HandledPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(24.dp)
    val bg = if (enabled) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val fg = if (enabled) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            color = fg,
        )
    }
}

/**
 * Prompt D1 secondary pill button: 24dp radius, neutral hairline border, warm off-white text.
 */
@Composable
fun HandledSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color.Transparent)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Prompt D1 neutral chip: surfaceContainerHigh (#1D2024), 1dp hairline border,
 * optional 6dp confidence dot (no green background tint).
 */
@Composable
fun HandledChip(
    text: String,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(24.dp)
    Surface(
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * Tabular numeral stat readout (e.g. "caught 03"). Zero bounce or pulse animation.
 */
@Composable
fun TabularStatItem(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accentValue: Boolean = false,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(
                fontFamily = HandledFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 18.sp,
                fontFeatureSettings = "tnum",
            ),
            color = if (accentValue) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

/**
 * Collapsible confidence/reasoning chip (200ms emphasized easing, neutral chip with confidence dot).
 */
@Composable
fun ReasoningDisclosureChip(
    reasoning: String,
    sourceLabel: String,
    confidencePct: Int,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val dot = if (confidencePct >= 80) ConfidenceHighDot else ConfidenceLowDot

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HandledChip(
            text = if (expanded) "Hide reasoning" else "Why caught · $confidencePct%",
            dotColor = dot,
            onClick = { expanded = !expanded },
        )

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(200, easing = FastOutSlowInEasing)) +
                expandVertically(tween(200, easing = FastOutSlowInEasing)),
            exit = fadeOut(tween(180, easing = FastOutSlowInEasing)) +
                shrinkVertically(tween(180, easing = FastOutSlowInEasing)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "$sourceLabel · $confidencePct% confidence",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = reasoning,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

data class HandledNavTab(
    val label: String,
    val badgeCount: Int = 0,
)

/**
 * Prompt D1 floating pill bottom navigation bar:
 * - surfaceContainerHigh (#1D2024), 28dp radius, 16dp side margins, 16dp bottom margin
 * - Active item indicated by a small primary (#93B49B) pill, 250ms emphasized tab transition
 * - No bounce, no pulse, no glow
 */
@Composable
fun HandledBottomNavBar(
    tabs: List<HandledNavTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val barShape = RoundedCornerShape(28.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
            .height(64.dp)
            .clip(barShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, barShape)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val count = tabs.size.coerceAtLeast(1)
            val slotWidth = maxWidth / count
            val pillWidth = (slotWidth - 16.dp).coerceAtLeast(36.dp)
            val targetX = slotWidth * selectedIndex + (slotWidth - pillWidth) / 2f

            val indicatorX by animateDpAsState(
                targetValue = targetX,
                animationSpec = tween(durationMillis = 250, easing = FastOutSlowInEasing),
                label = "nav_pill_x",
            )

            // Subtle small primary indicator pill under active tab
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .offset(x = indicatorX)
                    .width(pillWidth)
                    .height(3.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { index, tab ->
                    val isSelected = index == selectedIndex
                    val tint = if (isSelected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(22.dp))
                            .clickable { onSelect(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                FlagshipTabIcon(
                                    index = index,
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else tint,
                                    modifier = Modifier.size(19.dp),
                                )
                                if (tab.badgeCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .offset(x = 8.dp, y = (-4).dp)
                                            .clip(CircleShape)
                                            .background(FlagshipError)
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            text = tab.badgeCount.coerceAtMost(99).toString(),
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Text(
                                text = tab.label,
                                fontSize = if (tabs.size >= 5) 10.5.sp else 11.5.sp,
                                maxLines = 1,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = tint,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FlagshipTabIcon(
    index: Int,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
        when (index) {
            0 -> {
                // Clean calendar/home frame
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.22f),
                    size = Size(w * 0.72f, h * 0.64f),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.16f, h * 0.44f), Offset(w * 0.84f, h * 0.44f), stroke.width)
                drawCircle(tint, radius = 1.6.dp.toPx(), center = Offset(w * 0.5f, h * 0.65f))
            }
            1 -> {
                // Review ring
                drawCircle(
                    color = tint,
                    radius = w * 0.34f,
                    center = Offset(w * 0.5f, h * 0.5f),
                    style = stroke,
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.10f,
                    center = Offset(w * 0.5f, h * 0.5f),
                )
            }
            2 -> {
                // Records / vault folder frame
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.26f),
                    size = Size(w * 0.72f, h * 0.56f),
                    cornerRadius = CornerRadius(3.5.dp.toPx()),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.14f, h * 0.42f), Offset(w * 0.86f, h * 0.42f), stroke.width)
            }
            3 -> {
                // History timeline lines
                drawLine(tint, Offset(w * 0.18f, h * 0.28f), Offset(w * 0.82f, h * 0.28f), stroke.width)
                drawLine(tint, Offset(w * 0.18f, h * 0.52f), Offset(w * 0.72f, h * 0.52f), stroke.width)
                drawLine(tint, Offset(w * 0.18f, h * 0.76f), Offset(w * 0.56f, h * 0.76f), stroke.width)
            }
            else -> {
                // Settings sliders
                drawLine(tint, Offset(w * 0.16f, h * 0.34f), Offset(w * 0.84f, h * 0.34f), stroke.width)
                drawCircle(tint, radius = 2.4.dp.toPx(), center = Offset(w * 0.65f, h * 0.34f))
                drawLine(tint, Offset(w * 0.16f, h * 0.68f), Offset(w * 0.84f, h * 0.68f), stroke.width)
                drawCircle(tint, radius = 2.4.dp.toPx(), center = Offset(w * 0.36f, h * 0.68f))
            }
        }
    }
}
