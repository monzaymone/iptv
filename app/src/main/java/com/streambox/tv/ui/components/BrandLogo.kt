package com.streambox.tv.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.streambox.tv.ui.theme.SbBrushes
import com.streambox.tv.ui.theme.SbColors
import kotlin.math.max

/**
 * Signature "Aurora Prism" emblem: deep arctic glass squircle rimmed with an iridescent
 * borealis spectrum, sweeping aurora curtains, a 3D faceted play prism, and a polar star.
 */
@Composable
fun StreamBoxLogo(
    size: Dp = 44.dp,
    modifier: Modifier = Modifier,
    animated: Boolean = false,
) {
    val pulse = if (animated) {
        val transition = rememberInfiniteTransition(label = "logoPulse")
        val value by transition.animateFloat(
            initialValue = 0.72f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "haloAlpha",
        )
        value
    } else {
        0.78f
    }

    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val s = minOf(w, h)
        val u = s / 100f

        // Soft ambient aurora halo behind the squircle.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    SbColors.AuroraMint.copy(alpha = 0.24f * pulse),
                    SbColors.AuroraCyan.copy(alpha = 0.14f * pulse),
                    Color.Transparent,
                ),
                center = Offset(w * 0.34f, h * 0.30f),
                radius = s * 0.72f,
            ),
            radius = s * 0.72f,
            center = Offset(w * 0.34f, h * 0.30f),
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    SbColors.AuroraViolet.copy(alpha = 0.22f * pulse),
                    SbColors.AuroraMagenta.copy(alpha = 0.10f * pulse),
                    Color.Transparent,
                ),
                center = Offset(w * 0.70f, h * 0.74f),
                radius = s * 0.64f,
            ),
            radius = s * 0.64f,
            center = Offset(w * 0.70f, h * 0.74f),
        )

        val inset = 8f * u
        val boxSize = s - inset * 2f
        val corner = 24f * u
        val topLeft = Offset((w - boxSize) / 2f, (h - boxSize) / 2f)

        // Deep arctic frosted glass body.
        drawRoundRect(
            color = Color(0xFF070E20),
            topLeft = topLeft,
            size = Size(boxSize, boxSize),
            cornerRadius = CornerRadius(corner, corner),
        )

        // Flowing aurora ribbons clipped cleanly inside the squircle.
        val innerClip = Path().apply {
            addRoundRect(
                RoundRect(
                    left = topLeft.x + 1.5f * u,
                    top = topLeft.y + 1.5f * u,
                    right = topLeft.x + boxSize - 1.5f * u,
                    bottom = topLeft.y + boxSize - 1.5f * u,
                    cornerRadius = CornerRadius(corner - 1.5f * u, corner - 1.5f * u),
                ),
            )
        }
        clipPath(innerClip) {
            // Subtle top-left mint aura inside glass.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(SbColors.AuroraMint.copy(alpha = 0.24f), Color.Transparent),
                    center = Offset(topLeft.x + boxSize * 0.2f, topLeft.y + boxSize * 0.2f),
                    radius = boxSize * 0.75f,
                ),
                center = Offset(topLeft.x + boxSize * 0.2f, topLeft.y + boxSize * 0.2f),
                radius = boxSize * 0.75f,
            )

            // Sweeping translucent silk curtain.
            val curtain = Path().apply {
                moveTo(topLeft.x - 2f * u, topLeft.y + boxSize * 0.68f)
                cubicTo(
                    topLeft.x + boxSize * 0.20f, topLeft.y + boxSize * 0.34f,
                    topLeft.x + boxSize * 0.44f, topLeft.y + boxSize * 0.72f,
                    topLeft.x + boxSize * 0.66f, topLeft.y + boxSize * 0.34f,
                )
                cubicTo(
                    topLeft.x + boxSize * 0.80f, topLeft.y + boxSize * 0.14f,
                    topLeft.x + boxSize * 0.90f, topLeft.y + boxSize * 0.24f,
                    topLeft.x + boxSize + 2f * u, topLeft.y + boxSize * 0.12f,
                )
                lineTo(topLeft.x + boxSize + 2f * u, topLeft.y + boxSize + 2f * u)
                lineTo(topLeft.x - 2f * u, topLeft.y + boxSize + 2f * u)
                close()
            }
            drawPath(
                path = curtain,
                brush = Brush.linearGradient(
                    colors = listOf(
                        SbColors.AuroraMint.copy(alpha = 0.34f),
                        SbColors.AuroraCyan.copy(alpha = 0.26f),
                        SbColors.AuroraViolet.copy(alpha = 0.32f),
                        SbColors.AuroraMagenta.copy(alpha = 0.22f),
                    ),
                    start = Offset(topLeft.x, topLeft.y + boxSize * 0.35f),
                    end = Offset(topLeft.x + boxSize, topLeft.y + boxSize * 0.95f),
                ),
            )

            // Primary luminous aurora ribbon crest.
            val crest = Path().apply {
                moveTo(topLeft.x - 2f * u, topLeft.y + boxSize * 0.56f)
                cubicTo(
                    topLeft.x + boxSize * 0.22f, topLeft.y + boxSize * 0.24f,
                    topLeft.x + boxSize * 0.46f, topLeft.y + boxSize * 0.64f,
                    topLeft.x + boxSize * 0.68f, topLeft.y + boxSize * 0.26f,
                )
                cubicTo(
                    topLeft.x + boxSize * 0.80f, topLeft.y + boxSize * 0.08f,
                    topLeft.x + boxSize * 0.90f, topLeft.y + boxSize * 0.18f,
                    topLeft.x + boxSize + 2f * u, topLeft.y + boxSize * 0.10f,
                )
            }
            drawPath(
                path = crest,
                brush = Brush.linearGradient(
                    colors = listOf(SbColors.AuroraMint, SbColors.AuroraCyan, SbColors.AuroraViolet),
                    start = Offset(topLeft.x, topLeft.y + boxSize * 0.56f),
                    end = Offset(topLeft.x + boxSize, topLeft.y + boxSize * 0.12f),
                ),
                style = Stroke(width = 4.6f * u, cap = StrokeCap.Round),
            )

            // Secondary violet-magenta whisper wave.
            val whisper = Path().apply {
                moveTo(topLeft.x - 2f * u, topLeft.y + boxSize * 0.80f)
                cubicTo(
                    topLeft.x + boxSize * 0.24f, topLeft.y + boxSize * 0.56f,
                    topLeft.x + boxSize * 0.48f, topLeft.y + boxSize * 0.84f,
                    topLeft.x + boxSize * 0.74f, topLeft.y + boxSize * 0.52f,
                )
                cubicTo(
                    topLeft.x + boxSize * 0.86f, topLeft.y + boxSize * 0.38f,
                    topLeft.x + boxSize * 0.94f, topLeft.y + boxSize * 0.42f,
                    topLeft.x + boxSize + 2f * u, topLeft.y + boxSize * 0.34f,
                )
            }
            drawPath(
                path = whisper,
                brush = Brush.linearGradient(
                    colors = listOf(
                        SbColors.AuroraCyan.copy(alpha = 0.80f),
                        SbColors.AuroraViolet.copy(alpha = 0.85f),
                        SbColors.AuroraMagenta.copy(alpha = 0.85f),
                    ),
                    start = Offset(topLeft.x, topLeft.y + boxSize * 0.80f),
                    end = Offset(topLeft.x + boxSize, topLeft.y + boxSize * 0.36f),
                ),
                style = Stroke(width = 3.2f * u, cap = StrokeCap.Round),
            )
        }

        // Iridescent squircle border rim.
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(SbColors.AuroraMint, SbColors.AuroraCyan, SbColors.AuroraViolet, SbColors.AuroraMagenta),
                start = topLeft,
                end = Offset(topLeft.x + boxSize, topLeft.y + boxSize),
            ),
            topLeft = topLeft,
            size = Size(boxSize, boxSize),
            cornerRadius = CornerRadius(corner, corner),
            style = Stroke(width = 3.4f * u),
        )

        // Faceted 3D Play Prism centered optically inside the squircle.
        val cx = w / 2f
        val cy = h / 2f
        val pLeft = cx - 12.5f * u
        val pRight = cx + 19.5f * u
        val pTop = cy - 18.5f * u
        val pBot = cy + 18.5f * u
        val pSpineX = cx - 3.5f * u

        val shadow = Path().apply {
            moveTo(pLeft, pTop + 2.5f * u)
            lineTo(pRight, cy + 2.5f * u)
            lineTo(pLeft, pBot + 2.5f * u)
            close()
        }
        drawPath(shadow, color = Color(0x66020612))

        val upperFacet = Path().apply {
            moveTo(pLeft, pTop)
            lineTo(pRight, cy)
            lineTo(pSpineX, cy)
            close()
        }
        drawPath(
            upperFacet,
            brush = Brush.linearGradient(
                colors = listOf(Color.White, Color(0xFFD8FAFF)),
                start = Offset(pLeft, pTop),
                end = Offset(pRight, cy),
            ),
        )

        val lowerFacet = Path().apply {
            moveTo(pLeft, pBot)
            lineTo(pRight, cy)
            lineTo(pSpineX, cy)
            close()
        }
        drawPath(
            lowerFacet,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFB3FFE8), Color(0xFF8BE4FF)),
                start = Offset(pLeft, pBot),
                end = Offset(pRight, cy),
            ),
        )

        val spineFacet = Path().apply {
            moveTo(pLeft, pTop)
            lineTo(pSpineX, cy)
            lineTo(pLeft, pBot)
            close()
        }
        drawPath(spineFacet, color = Color(0xEBFFFFFF))

        // 4-point Polar Star spark in the top-right corner of the prism badge.
        val sx = topLeft.x + boxSize * 0.81f
        val sy = topLeft.y + boxSize * 0.19f
        val srOuter = 6.2f * u
        val srInner = 1.9f * u
        val star = Path().apply {
            moveTo(sx, sy - srOuter)
            lineTo(sx + srInner, sy - srInner)
            lineTo(sx + srOuter, sy)
            lineTo(sx + srInner, sy + srInner)
            lineTo(sx, sy + srOuter)
            lineTo(sx - srInner, sy + srInner)
            lineTo(sx - srOuter, sy)
            lineTo(sx - srInner, sy - srInner)
            close()
        }
        drawPath(star, color = SbColors.AuroraMint)
    }
}

/** Brand lockup combining the Aurora Prism emblem with a gradient-tipped "StreamBox" wordmark. */
@Composable
fun StreamBoxWordmark(
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    logoSize: Dp = 40.dp,
    fontSize: TextUnit = (logoSize.value * 0.54f).sp,
    animated: Boolean = false,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        StreamBoxLogo(size = logoSize, animated = animated)
        Spacer(Modifier.width((logoSize.value * 0.28f).dp))
        Column {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = SbColors.Text, fontWeight = FontWeight.Bold)) {
                        append("Stream")
                    }
                    withStyle(SpanStyle(brush = SbBrushes.AuroraRibbon, fontWeight = FontWeight.ExtraBold)) {
                        append("Box")
                    }
                },
                style = TextStyle(fontSize = fontSize, letterSpacing = (-0.5).sp),
                maxLines = 1,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = SbColors.TextDim, maxLines = 1)
            }
        }
    }
}

/**
 * Lightweight animated Aurora Borealis sky canopy rendered behind non-player screens.
 * Uses three slowly drifting radial curtains over deep Arctic midnight.
 */
@Composable
fun AuroraBackdrop(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "auroraSky")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 16_000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "drift",
    )

    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val span = max(w, h)

        drawRect(color = SbColors.Background)

        // Curtain 1: Boreal Mint canopy drifting across upper-left sky.
        val mintCenter = Offset(w * (0.14f + 0.14f * drift), h * (0.04f + 0.08f * drift))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(SbColors.AuroraMint.copy(alpha = 0.13f), Color.Transparent),
                center = mintCenter,
                radius = span * 0.56f,
            ),
            radius = span * 0.56f,
            center = mintCenter,
        )

        // Curtain 2: Glacial Cyan sweeping across upper center.
        val cyanCenter = Offset(w * (0.56f - 0.18f * drift), h * (-0.02f + 0.14f * drift))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(SbColors.AuroraCyan.copy(alpha = 0.10f), Color.Transparent),
                center = cyanCenter,
                radius = span * 0.48f,
            ),
            radius = span * 0.48f,
            center = cyanCenter,
        )

        // Curtain 3: Solar Violet & Magenta glow along right / bottom-right horizon.
        val violetCenter = Offset(w * (0.88f - 0.12f * drift), h * (0.22f + 0.18f * drift))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    SbColors.AuroraViolet.copy(alpha = 0.12f),
                    SbColors.AuroraMagenta.copy(alpha = 0.06f),
                    Color.Transparent,
                ),
                center = violetCenter,
                radius = span * 0.54f,
            ),
            radius = span * 0.54f,
            center = violetCenter,
        )
    }
}
