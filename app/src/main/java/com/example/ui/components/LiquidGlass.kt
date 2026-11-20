package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalLiquidGlass

@Composable
fun AmbientBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val glass = LocalLiquidGlass.current
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val base = MaterialTheme.colorScheme.background

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(base)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            primary.copy(alpha = if (glass.isDark) 0.16f else 0.10f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.85f, size.height * 0.08f),
                        radius = size.maxDimension * 0.65f
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            secondary.copy(alpha = if (glass.isDark) 0.13f else 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.12f, size.height * 0.72f),
                        radius = size.maxDimension * 0.60f
                    )
                )
            },
        content = content
    )
}

@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    contentPadding: PaddingValues = PaddingValues(16.dp),
    accentGlow: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val glass = LocalLiquidGlass.current
    val glowColor = accentGlow ?: MaterialTheme.colorScheme.primary
    val fillBrush = Brush.verticalGradient(
        colors = listOf(
            accentGlow?.copy(alpha = if (glass.isDark) 0.18f else 0.11f) ?: glass.fillTop,
            glass.fillBottom
        )
    )
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            accentGlow?.copy(alpha = if (glass.isDark) 0.65f else 0.45f) ?: glass.borderHighlight,
            glass.borderSubtle,
            accentGlow?.copy(alpha = 0.22f) ?: glass.borderSubtle
        )
    )

    val interactiveModifier = if (onClick != null) {
        Modifier
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = if (glass.isDark) 14.dp else 8.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.40f),
                spotColor = glowColor.copy(alpha = 0.28f)
            )
            .clip(shape)
            .background(fillBrush)
            .drawBehind {
                // Specular radial sheen near top-left edge for realistic frosted crystal depth
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = if (glass.isDark) 0.09f else 0.35f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.18f, 0f),
                        radius = size.width * 0.65f
                    ),
                    radius = size.width * 0.65f,
                    center = Offset(size.width * 0.18f, 0f)
                )
            }
            .border(width = 1.dp, brush = borderBrush, shape = shape)
            .then(interactiveModifier)
            .padding(contentPadding),
        content = content
    )
}

@Composable
fun PulsingBeaconDot(
    color: Color,
    pulsing: Boolean = true,
    size: Dp = 10.dp
) {
    val infiniteTransition = rememberInfiniteTransition(label = "beacon_pulse")
    val ringScale by infiniteTransition.animateFloat(
        initialValue = 0.6f,
        targetValue = 1.9f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "beacon_scale"
    )
    val ringAlpha by infiniteTransition.animateFloat(
        initialValue = 0.65f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "beacon_alpha"
    )

    Canvas(modifier = Modifier.size(size * 1.8f)) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val coreRadius = (size.toPx() / 2f) * 0.72f
        if (pulsing) {
            drawCircle(
                color = color.copy(alpha = ringAlpha),
                radius = coreRadius * ringScale,
                center = center
            )
        }
        drawCircle(
            color = color,
            radius = coreRadius,
            center = center
        )
    }
}

@Composable
fun LiquidGlassPill(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    dotColor: Color? = null,
    pulsingDot: Boolean = false,
    tint: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null
) {
    val glass = LocalLiquidGlass.current
    val shape = CircleShape
    val fillBrush = Brush.horizontalGradient(
        colors = listOf(glass.fillTop, glass.fillBottom)
    )
    val borderBrush = Brush.linearGradient(
        colors = listOf(glass.borderHighlight, glass.borderSubtle)
    )
    val clickableMod = if (onClick != null) {
        Modifier
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Button, onClick = onClick)
    } else Modifier

    Row(
        modifier = modifier
            .shadow(
                elevation = if (glass.isDark) 8.dp else 4.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.30f),
                spotColor = tint.copy(alpha = 0.22f)
            )
            .clip(shape)
            .background(fillBrush)
            .border(1.dp, borderBrush, shape)
            .then(clickableMod)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (dotColor != null) {
            if (pulsingDot) {
                PulsingBeaconDot(color = dotColor, pulsing = true, size = 8.dp)
            } else {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
            }
        }
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun BatteryMeterChip(
    level: Int,
    charging: Boolean,
    modifier: Modifier = Modifier
) {
    val glass = LocalLiquidGlass.current
    val clamped = level.coerceIn(0, 100)
    val barColor = when {
        charging -> glass.liveGreen
        clamped <= 20 -> glass.urgentCoral
        clamped <= 45 -> glass.offlineAmber
        else -> MaterialTheme.colorScheme.primary
    }

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(barColor.copy(alpha = 0.14f))
            .border(0.75.dp, barColor.copy(alpha = 0.35f), CircleShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (charging) {
            Icon(
                imageVector = Icons.Rounded.Bolt,
                contentDescription = "Charging",
                tint = barColor,
                modifier = Modifier.size(13.dp)
            )
        }
        Box(
            modifier = Modifier
                .width(22.dp)
                .height(7.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))
        ) {
            Box(
                modifier = Modifier
                    .width((22f * (clamped / 100f)).dp.coerceAtLeast(3.dp))
                    .height(7.dp)
                    .clip(CircleShape)
                    .background(barColor)
            )
        }
        Text(
            text = "$clamped%",
            style = MaterialTheme.typography.labelSmall,
            color = barColor
        )
    }
}

@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    activeGlow: Color? = null,
    size: Dp = 48.dp
) {
    val glass = LocalLiquidGlass.current
    Surface(
        onClick = onClick,
        modifier = modifier.size(size),
        shape = CircleShape,
        color = activeGlow?.copy(alpha = 0.22f) ?: glass.fillTop,
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                listOf(
                    activeGlow?.copy(alpha = 0.70f) ?: glass.borderHighlight,
                    glass.borderSubtle
                )
            )
        ),
        shadowElevation = 8.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
