package com.macbernardsoft.handled.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.macbernardsoft.handled.ui.theme.CoddyRoundFontFamily
import com.macbernardsoft.handled.ui.theme.EchoAmber
import com.macbernardsoft.handled.ui.theme.EchoCoral
import com.macbernardsoft.handled.ui.theme.EchoGlassBottomShade
import com.macbernardsoft.handled.ui.theme.EchoGlassFill
import com.macbernardsoft.handled.ui.theme.EchoGlassMidSheen
import com.macbernardsoft.handled.ui.theme.EchoGlassRim
import com.macbernardsoft.handled.ui.theme.EchoGlassTopSheen
import com.macbernardsoft.handled.ui.theme.EchoInk
import com.macbernardsoft.handled.ui.theme.EchoLime
import com.macbernardsoft.handled.ui.theme.EchoLimeBorder
import com.macbernardsoft.handled.ui.theme.EchoLimeBright
import com.macbernardsoft.handled.ui.theme.EchoLimeDeep
import com.macbernardsoft.handled.ui.theme.EchoLimeDim
import com.macbernardsoft.handled.ui.theme.EchoLine
import com.macbernardsoft.handled.ui.theme.EchoMuted
import com.macbernardsoft.handled.ui.theme.EchoMutedBright
import com.macbernardsoft.handled.ui.theme.EchoPaper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Liquid-glass card inspired by echo and flutter-uikit-liquid-glass:
 * layered translucent fill, vertical specular highlight, lit top edge, crisp rim.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    accentGlow: Boolean = false,
    warningGlow: Boolean = false,
    cornerRadius: Dp = 20.dp,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val rimColor = when {
        warningGlow -> EchoCoral.copy(alpha = 0.45f)
        accentGlow -> EchoLimeBorder
        else -> EchoGlassRim
    }
    val tintBrush = when {
        warningGlow -> Brush.verticalGradient(
            listOf(
                EchoCoral.copy(alpha = 0.14f),
                Color(0x12000000),
                EchoGlassBottomShade,
            ),
        )
        accentGlow -> Brush.verticalGradient(
            listOf(
                EchoLime.copy(alpha = 0.11f),
                EchoGlassMidSheen,
                EchoGlassBottomShade,
            ),
        )
        else -> Brush.verticalGradient(
            listOf(
                EchoGlassTopSheen,
                EchoGlassMidSheen,
                EchoGlassBottomShade,
            ),
        )
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(EchoGlassFill)
            .background(tintBrush)
            .border(width = 1.dp, color = rimColor, shape = shape)
            .drawBehind {
                // Lit top specular edge
                drawLine(
                    color = Color.White.copy(alpha = 0.22f),
                    start = Offset(cornerRadius.toPx() * 0.7f, 1f),
                    end = Offset(size.width - cornerRadius.toPx() * 0.7f, 1f),
                    strokeWidth = 1.5f,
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
 * Signature echo lime gradient pill CTA button.
 */
@Composable
fun EchoLimePillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(999.dp)
    val brush = if (enabled) {
        Brush.verticalGradient(listOf(EchoLimeBright, EchoLimeDeep))
    } else {
        Brush.verticalGradient(listOf(EchoMuted.copy(alpha = 0.35f), EchoMuted.copy(alpha = 0.25f)))
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(brush)
            .border(1.dp, Color.White.copy(alpha = if (enabled) 0.45f else 0.12f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (enabled) EchoInk else EchoMuted,
        )
    }
}

/**
 * Echo-styled source pill above an AI explanation (e.g. "WhatsApp · 97% · rule_based_v1").
 */
@Composable
fun EchoSourcePill(
    primary: String,
    secondary: String? = null,
    accentColor: Color = EchoPaper,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = Color.White.copy(alpha = 0.04f),
        border = BorderStroke(1.dp, EchoLine),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = primary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = accentColor,
            )
            if (!secondary.isNullOrBlank()) {
                Text(
                    text = "· $secondary",
                    style = MaterialTheme.typography.labelSmall,
                    color = EchoMuted,
                )
            }
        }
    }
}

/**
 * Mechanic #1 (echo): Streaming reply with focus words + blinking lime caret.
 * Words stream in beat-by-beat; focus words highlight in bright acid lime.
 */
@Composable
fun StreamingExplanationText(
    fullText: String,
    focusWords: List<String>,
    streamKey: Any,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    wordDelayMs: Long = 34L,
) {
    val words = remember(fullText) {
        fullText.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    }
    var visibleCount by remember(streamKey, fullText) { mutableIntStateOf(0) }

    LaunchedEffect(streamKey, fullText) {
        visibleCount = 0
        for (i in 1..words.size) {
            visibleCount = i
            delay(wordDelayMs)
        }
    }

    val isStreaming = visibleCount < words.size
    val infinite = rememberInfiniteTransition(label = "echo_caret")
    val caretAlpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 550, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "caret_blink",
    )

    val normalizedFocus = remember(focusWords) {
        focusWords
            .map { it.trim().lowercase() }
            .filter { it.length >= 2 }
    }

    val displayed = remember(words, visibleCount, normalizedFocus) {
        val current = words.take(visibleCount).joinToString(" ")
        buildAnnotatedString {
            var cursor = 0
            val lower = current.lowercase()
            while (cursor < current.length) {
                var bestStart = Int.MAX_VALUE
                var bestLength = 0
                for (focus in normalizedFocus) {
                    val idx = lower.indexOf(focus, startIndex = cursor)
                    if (idx >= 0 && idx < bestStart) {
                        bestStart = idx
                        bestLength = focus.length
                    }
                }
                if (bestStart == Int.MAX_VALUE) {
                    append(current.substring(cursor))
                    break
                } else {
                    if (bestStart > cursor) {
                        append(current.substring(cursor, bestStart))
                    }
                    withStyle(
                        SpanStyle(
                            color = EchoLime,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    ) {
                        append(current.substring(bestStart, bestStart + bestLength))
                    }
                    cursor = bestStart + bestLength
                }
            }
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = buildAnnotatedString {
                append(displayed)
                if (isStreaming) {
                    withStyle(SpanStyle(color = EchoLime.copy(alpha = caretAlpha), fontWeight = FontWeight.Bold)) {
                        append(" ▎")
                    }
                }
            },
            style = style,
            color = EchoPaper,
        )
    }
}

/**
 * Mechanic #2 (echo): Hold-to-think depth ring for the consent moment.
 * Press and hold fills a 360° conic lime ring and narrates live local verification stages.
 */
@Composable
fun HoldToConfirmRingButton(
    idleLabel: String,
    stages: List<String> = listOf(
        "verifying offline manifest",
        "sealing SQLCipher key locally",
        "ready — entering Handled",
    ),
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var isHolding by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var completed by remember { mutableStateOf(false) }

    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 45, easing = LinearEasing),
        label = "hold_ring_progress",
    )

    val activeStage = remember(progress, isHolding, completed) {
        when {
            completed -> stages.last()
            !isHolding -> "hold 1s to seal consent · or tap quick enter"
            progress < 0.38f -> stages.getOrElse(0) { "verifying..." }
            progress < 0.78f -> stages.getOrElse(1) { "sealing..." }
            else -> stages.last()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InlineStatusLine(
            text = activeStage,
            dotColor = if (isHolding || completed) EchoLime else EchoMuted,
        )

        Box(
            modifier = Modifier
                .size(104.dp)
                .pointerInput(completed) {
                    detectTapGestures(
                        onPress = {
                            if (completed) return@detectTapGestures
                            isHolding = true
                            val holdJob = scope.launch {
                                val stepMs = 24L
                                val totalSteps = 44 // ~1.05s
                                for (step in 1..totalSteps) {
                                    delay(stepMs)
                                    progress = step.toFloat() / totalSteps.toFloat()
                                }
                                completed = true
                                isHolding = false
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onConfirmed()
                            }
                            tryAwaitRelease()
                            if (!completed) {
                                holdJob.cancel()
                                isHolding = false
                                progress = 0f
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 5.dp.toPx()
                val pad = strokeWidth / 2f + 2.dp.toPx()
                val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)

                // Subtle resting track ring
                drawArc(
                    color = EchoLime.copy(alpha = 0.16f),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(pad, pad),
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )

                // Filling depth ring
                if (animatedProgress > 0f) {
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(EchoLimeDeep, EchoLime, EchoLimeBright, EchoLime),
                        ),
                        startAngle = -90f,
                        sweepAngle = animatedProgress * 360f,
                        useCenter = false,
                        topLeft = Offset(pad, pad),
                        size = arcSize,
                        style = Stroke(width = strokeWidth + 1.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(82.dp)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(EchoLimeBright, EchoLimeDeep)))
                    .border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (isHolding) "${(animatedProgress * 100).toInt()}%" else idleLabel,
                    fontFamily = CoddyRoundFontFamily,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp,
                    color = EchoInk,
                )
            }
        }
    }
}

/**
 * Mechanic #3 (echo): Inline status line with breathing pulse dot for live extraction status.
 */
@Composable
fun InlineStatusLine(
    text: String,
    modifier: Modifier = Modifier,
    dotColor: Color = EchoLime,
) {
    val infinite = rememberInfiniteTransition(label = "status_pulse")
    val pulseAlpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "dot_alpha",
    )

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .border(1.dp, EchoLine, RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor.copy(alpha = pulseAlpha)),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = EchoMutedBright,
        )
    }
}

data class GooeyNavTab(
    val label: String,
    val badgeCount: Int = 0,
)

/**
 * Mechanic #4 (echo): Gooey navigation bottom bar inside a floating liquid-glass pill.
 * A spring-animated lime metaball capsule stretches and glides between active tabs.
 */
@Composable
fun GooeyBottomNavBar(
    tabs: List<GooeyNavTab>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .height(64.dp)
            .clip(shape)
            .background(EchoGlassFill)
            .background(
                Brush.verticalGradient(
                    listOf(EchoGlassTopSheen, EchoGlassMidSheen, EchoGlassBottomShade),
                ),
            )
            .border(1.dp, EchoGlassRim, shape)
            .padding(6.dp),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val count = tabs.size.coerceAtLeast(1)
            val slotWidth = maxWidth / count

            val targetOffset = slotWidth * selectedIndex
            val animatedOffset by animateDpAsState(
                targetValue = targetOffset,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                label = "gooey_pill_offset",
            )
            // Elastic stretch while transitioning between tabs
            val travelDelta = kotlin.math.abs((animatedOffset - targetOffset).value)
            val stretchExtra = (travelDelta * 0.18f).coerceAtMost(14f).dp

            // Active gooey lime pill
            Box(
                modifier = Modifier
                    .offset(x = (animatedOffset - stretchExtra / 2f).coerceAtLeast(0.dp))
                    .width((slotWidth + stretchExtra).coerceAtMost(maxWidth))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(Brush.verticalGradient(listOf(EchoLimeBright, EchoLimeDeep)))
                    .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(999.dp)),
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEachIndexed { index, tab ->
                    val isSelected = index == selectedIndex
                    val contentColor = if (isSelected) EchoInk else EchoMutedBright

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onSelect(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                TabCanvasIcon(
                                    index = index,
                                    tint = contentColor,
                                    modifier = Modifier.size(20.dp),
                                )
                                if (tab.badgeCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .offset(x = 8.dp, y = (-4).dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) EchoInk else EchoCoral)
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                    ) {
                                        Text(
                                            text = tab.badgeCount.coerceAtMost(99).toString(),
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isSelected) EchoLime else Color.White,
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = tab.label,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = contentColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabCanvasIcon(
    index: Int,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = Stroke(width = 1.9.dp.toPx(), cap = StrokeCap.Round)
        when (index) {
            0 -> {
                // Calendar / Home grid glyph
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.22f),
                    size = Size(w * 0.72f, h * 0.64f),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                    style = stroke,
                )
                drawLine(tint, Offset(w * 0.16f, h * 0.44f), Offset(w * 0.84f, h * 0.44f), stroke.width)
                drawCircle(tint, radius = 1.8.dp.toPx(), center = Offset(w * 0.5f, h * 0.65f))
            }
            1 -> {
                // Review pulse ring / inbox spark
                drawCircle(
                    color = tint,
                    radius = w * 0.34f,
                    center = Offset(w * 0.5f, h * 0.5f),
                    style = stroke,
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.11f,
                    center = Offset(w * 0.5f, h * 0.5f),
                )
            }
            2 -> {
                // History timeline lines
                drawLine(tint, Offset(w * 0.18f, h * 0.28f), Offset(w * 0.82f, h * 0.28f), stroke.width)
                drawLine(tint, Offset(w * 0.18f, h * 0.52f), Offset(w * 0.72f, h * 0.52f), stroke.width)
                drawLine(tint, Offset(w * 0.18f, h * 0.76f), Offset(w * 0.56f, h * 0.76f), stroke.width)
            }
            else -> {
                // Settings sliders glyph
                drawLine(tint, Offset(w * 0.16f, h * 0.34f), Offset(w * 0.84f, h * 0.34f), stroke.width)
                drawCircle(tint, radius = 2.6.dp.toPx(), center = Offset(w * 0.65f, h * 0.34f))
                drawLine(tint, Offset(w * 0.16f, h * 0.68f), Offset(w * 0.84f, h * 0.68f), stroke.width)
                drawCircle(tint, radius = 2.6.dp.toPx(), center = Offset(w * 0.36f, h * 0.68f))
            }
        }
    }
}

/**
 * Mechanic #5 (echo): Rolling digit-by-digit odometer counter in Coddy Round display face.
 */
@Composable
fun OdometerStat(
    valueText: String,
    label: String,
    modifier: Modifier = Modifier,
    accentColor: Color = EchoLime,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            valueText.forEachIndexed { idx, ch ->
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        (slideInVertically(animationSpec = tween(280 + idx * 35)) { -it / 2 } + fadeIn())
                            .togetherWith(
                                slideOutVertically(animationSpec = tween(240)) { it / 2 } + fadeOut(),
                            )
                    },
                    label = "odometer_digit_$idx",
                ) { digit ->
                    Text(
                        text = digit.toString(),
                        fontFamily = CoddyRoundFontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 26.sp,
                        color = accentColor,
                    )
                }
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = EchoMuted,
        )
    }
}

/**
 * Subtle ambient fluid lime orb (echo's drifting metaball header glow) in Compose Canvas.
 */
@Composable
fun EchoFluidOrbBackdrop(
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "echo_fluid_orb")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orb_phase",
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val baseRadius = minOf(w, h) * 0.42f

        val centers = listOf(
            Offset(
                x = w * (0.78f + 0.08f * cos(phase)),
                y = h * (0.35f + 0.12f * sin(phase * 1.2f)),
            ),
            Offset(
                x = w * (0.64f + 0.10f * sin(phase * 0.9f)),
                y = h * (0.52f + 0.09f * cos(phase * 1.1f)),
            ),
            Offset(
                x = w * (0.86f + 0.06f * cos(phase * 1.4f)),
                y = h * (0.62f + 0.08f * sin(phase * 0.8f)),
            ),
        )

        centers.forEachIndexed { idx, c ->
            val r = baseRadius * (1f - idx * 0.15f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        EchoLime.copy(alpha = 0.24f),
                        Color(0x1678BE3C),
                        Color.Transparent,
                    ),
                    center = c,
                    radius = r,
                ),
                radius = r,
                center = c,
            )
        }
    }
}

/**
 * Collapsible AI reasoning disclosure (inspired by Stream AI's foldable reasoning panel).
 */
@Composable
fun FoldableReasoningDisclosure(
    reasoning: String,
    sourceLabel: String,
    confidencePct: Int,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(EchoLimeDim)
                .border(1.dp, EchoLimeBorder, RoundedCornerShape(999.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (expanded) "Hide reasoning" else "Why Handled caught this",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = EchoLime,
            )
            Text(
                text = "· $confidencePct%",
                style = MaterialTheme.typography.labelSmall,
                color = EchoMutedBright,
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.03f))
                    .border(1.dp, EchoLine, RoundedCornerShape(14.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                EchoSourcePill(primary = sourceLabel, secondary = "$confidencePct% confidence")
                Text(
                    text = reasoning,
                    style = MaterialTheme.typography.bodySmall,
                    color = EchoMutedBright,
                )
            }
        }
    }
}
