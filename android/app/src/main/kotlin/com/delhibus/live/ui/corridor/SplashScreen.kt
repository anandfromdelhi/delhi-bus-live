package com.delhibus.live.ui.corridor

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delhibus.live.R
import com.delhibus.live.ui.theme.DeepBlueAccent
import com.delhibus.live.ui.theme.DeepInk
import com.delhibus.live.ui.theme.DelhiBusLiveTheme
import com.delhibus.live.ui.theme.ElectricAqua
import com.delhibus.live.ui.theme.LocalIsDarkTheme
import com.delhibus.live.ui.theme.SkyBlueLight
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

internal const val SPLASH_TOTAL_DURATION_MS = 1000

@Immutable
internal data class SplashTimelineState(
    val t: Float,
    val streetZoom: Float,
    val roadScroll: Float,
    val busScale: Float,
    val busNormX: Float,
    val busNormY: Float,
    val motionBlurIntensity: Float,
    val busCoverAlpha: Float,
    val brandingBgAlpha: Float,
    val brandTextAlpha: Float,
    val brandTextScale: Float,
)

/**
 * Computes deterministic animation state for normalized time [rawT] in `0f..1f`:
 * - `0.00..0.25`: Establishing shot (Delhi street, aqua DTC bus approaching from right)
 * - `0.25..0.70`: Rapid acceleration toward center camera with 3D scale & motion blur
 * - `0.70..0.85`: Bus front fills the entire screen for seamless transition
 * - `0.85..1.00`: Clean themed background revealing centered "DELHI BUS LIVE"
 */
internal fun computeSplashTimeline(rawT: Float): SplashTimelineState {
    val t = rawT.coerceIn(0f, 1f)

    val streetProgress = (t / 0.80f).coerceIn(0f, 1f)
    val streetZoom = 1f + 0.16f * (streetProgress * streetProgress)
    val roadScroll = streetProgress * 1.4f

    val busScale: Float
    val busNormX: Float
    val busNormY: Float

    when {
        t <= 0.25f -> {
            val p1 = t / 0.25f
            busScale = 0.11f + 0.10f * p1
            busNormX = 0.19f - 0.05f * p1
            busNormY = 0.445f + 0.035f * p1
        }
        t <= 0.70f -> {
            val u = (t - 0.25f) / 0.45f
            val accel = u * u * (0.35f + 0.65f * u)
            val invU = 1f - u
            val easeOut = 1f - invU * invU * invU
            busScale = 0.21f + 1.34f * accel
            busNormX = 0.14f * (1f - easeOut)
            busNormY = 0.48f + 0.10f * accel
        }
        t <= 0.85f -> {
            val v = (t - 0.70f) / 0.15f
            val vSmooth = v * v * (3f - 2f * v)
            val vSurge = v * v * 0.6f + v * 0.4f
            busScale = 1.55f + 3.85f * vSurge
            busNormX = 0f
            busNormY = 0.58f - 0.08f * vSmooth
        }
        else -> {
            busScale = 5.40f
            busNormX = 0f
            busNormY = 0.50f
        }
    }

    val motionBlurIntensity = when {
        t < 0.22f -> 0f
        t < 0.56f -> ((t - 0.22f) / 0.34f).coerceIn(0f, 1f)
        t < 0.82f -> (1f - (t - 0.56f) / 0.26f).coerceIn(0f, 1f)
        else -> 0f
    }

    val busCoverAlpha = ((t - 0.76f) / 0.08f).coerceIn(0f, 1f)
    val brandingBgAlpha = ((t - 0.84f) / 0.07f).coerceIn(0f, 1f)

    val brandRaw = ((t - 0.85f) / 0.15f).coerceIn(0f, 1f)
    val invBrand = 1f - brandRaw
    val brandEase = 1f - invBrand * invBrand * invBrand
    val brandTextAlpha = (brandRaw / 0.55f).coerceIn(0f, 1f)
    val brandTextScale = 0.88f + 0.12f * brandEase

    return SplashTimelineState(
        t = t,
        streetZoom = streetZoom,
        roadScroll = roadScroll,
        busScale = busScale,
        busNormX = busNormX,
        busNormY = busNormY,
        motionBlurIntensity = motionBlurIntensity,
        busCoverAlpha = busCoverAlpha,
        brandingBgAlpha = brandingBgAlpha,
        brandTextAlpha = brandTextAlpha,
        brandTextScale = brandTextScale,
    )
}

/**
 * 1-second cinematic launch splash:
 * Cartoony Delhi urban street with an aqua blue DTC city bus accelerating toward the camera,
 * filling the entire viewport, and revealing centered "DELHI BUS LIVE" branding.
 */
@Composable
fun DelhiRoadSplashScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val timeline = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        timeline.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = SPLASH_TOTAL_DURATION_MS,
                easing = LinearEasing,
            ),
        )
        onFinished()
    }

    DelhiBusSplashFrame(
        progress = timeline.value,
        modifier = modifier,
    )
}

@Composable
internal fun DelhiBusSplashFrame(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalIsDarkTheme.current
    val finalBgColor = MaterialTheme.colorScheme.background
    val titleColor = if (isDark) Color(0xFFF8FAFC) else DeepInk
    val accentColor = if (isDark) ElectricAqua else DeepBlueAccent

    val s = computeSplashTimeline(progress)
    val reusablePath = remember { Path() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0891B2)),
    ) {
        // Scene + Approaching Bus (visible until branding background seals the screen at 0.85s+)
        if (s.brandingBgAlpha < 1f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val vpX = w * 0.50f
                val vpY = h * 0.44f

                withTransform({
                    scale(s.streetZoom, s.streetZoom, pivot = Offset(vpX, vpY))
                }) {
                    drawDelhiStreetScene(
                        w = w,
                        h = h,
                        vpX = vpX,
                        vpY = vpY,
                        roadScroll = s.roadScroll,
                        workPath = reusablePath,
                    )
                }

                // Speed lines & radial motion blur during high-speed approach
                if (s.motionBlurIntensity > 0.01f) {
                    drawMotionStreaks(
                        w = w,
                        h = h,
                        vpX = vpX,
                        vpY = vpY,
                        intensity = s.motionBlurIntensity,
                    )
                }

                val minDim = min(w, h)
                val baseBusW = minDim * 0.48f
                val baseBusH = baseBusW * 1.04f
                // Ensure bus scale is always large enough to completely cover extreme aspect ratios
                val coverBoost = max(w / baseBusW, h / baseBusH) / 4.2f
                val effectiveScale = s.busScale * max(1f, coverBoost)

                val busCx = w * 0.50f + s.busNormX * w
                val busCy = h * s.busNormY

                // Trailing motion-blur ghost passes behind main bus
                if (s.motionBlurIntensity > 0.08f && s.busScale < 2.8f) {
                    val ghost1Alpha = 0.15f * s.motionBlurIntensity
                    val ghost2Alpha = 0.08f * s.motionBlurIntensity
                    drawDtcBusFront(
                        cx = busCx + w * 0.016f * s.motionBlurIntensity,
                        cy = busCy - h * 0.012f * s.motionBlurIntensity,
                        baseW = baseBusW,
                        baseH = baseBusH,
                        scale = effectiveScale * 0.88f,
                        alpha = ghost2Alpha,
                        headlightBoost = s.motionBlurIntensity,
                        workPath = reusablePath,
                    )
                    drawDtcBusFront(
                        cx = busCx + w * 0.008f * s.motionBlurIntensity,
                        cy = busCy - h * 0.006f * s.motionBlurIntensity,
                        baseW = baseBusW,
                        baseH = baseBusH,
                        scale = effectiveScale * 0.94f,
                        alpha = ghost1Alpha,
                        headlightBoost = s.motionBlurIntensity,
                        workPath = reusablePath,
                    )
                }

                drawDtcBusFront(
                    cx = busCx,
                    cy = busCy,
                    baseW = baseBusW,
                    baseH = baseBusH,
                    scale = effectiveScale,
                    alpha = 1f,
                    headlightBoost = s.motionBlurIntensity,
                    workPath = reusablePath,
                )

                // Full-screen aqua bus-body transition veil (0.76..0.85s)
                if (s.busCoverAlpha > 0f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF06B6D4).copy(alpha = s.busCoverAlpha),
                                Color(0xFF0891B2).copy(alpha = s.busCoverAlpha),
                            ),
                        ),
                        size = size,
                    )
                }
            }
        }

        // Clean full-screen themed background & centered "DELHI BUS LIVE" branding (0.85..1.00s)
        if (s.brandingBgAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(s.brandingBgAlpha)
                    .background(finalBgColor),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .padding(horizontal = 28.dp)
                        .graphicsLayer {
                            alpha = s.brandTextAlpha
                            scaleX = s.brandTextScale
                            scaleY = s.brandTextScale
                        },
                ) {
                    Text(
                        text = stringResource(R.string.app_name_caps),
                        style = MaterialTheme.typography.headlineMedium.copy(
                            fontSize = 30.sp,
                            letterSpacing = 2.6.sp,
                        ),
                        fontWeight = FontWeight.Black,
                        color = titleColor,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .width(72.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(SkyBlueLight, ElectricAqua, accentColor),
                                )
                            ),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawDelhiStreetScene(
    w: Float,
    h: Float,
    vpX: Float,
    vpY: Float,
    roadScroll: Float,
    workPath: Path,
) {
    // 1. Warm sunny Delhi sky
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color(0xFF7DD3FC),
                Color(0xFFBAE6FD),
                Color(0xFFFEF3C7),
            ),
            startY = 0f,
            endY = vpY + h * 0.06f,
        ),
        topLeft = Offset.Zero,
        size = Size(w, vpY + h * 0.08f),
    )

    // Soft cartoony clouds
    drawCartoonCloud(cx = w * 0.22f, cy = h * 0.14f, scale = w * 0.16f)
    drawCartoonCloud(cx = w * 0.78f, cy = h * 0.19f, scale = w * 0.13f)

    // 2. Distant India Gate silhouette (left of horizon center)
    val igX = vpX - w * 0.16f
    val igBaseY = vpY + h * 0.004f
    val igW = w * 0.11f
    val igH = h * 0.085f
    drawRect(
        color = Color(0xFFD9B282),
        topLeft = Offset(igX - igW * 0.5f, igBaseY - igH),
        size = Size(igW, igH),
    )
    drawRect(
        color = Color(0xFFC2955D),
        topLeft = Offset(igX - igW * 0.56f, igBaseY - igH * 1.07f),
        size = Size(igW * 1.12f, igH * 0.16f),
    )
    drawRoundRect(
        color = Color(0xFFFEF3C7),
        topLeft = Offset(igX - igW * 0.22f, igBaseY - igH * 0.62f),
        size = Size(igW * 0.44f, igH * 0.64f),
        cornerRadius = CornerRadius(igW * 0.22f, igW * 0.22f),
    )

    // 3. Distant Delhi Metro elevated viaduct & pillars on the right horizon
    val viaductY = vpY - h * 0.055f
    drawRect(
        color = Color(0xFFCBD5E1),
        topLeft = Offset(vpX + w * 0.05f, viaductY),
        size = Size(w * 0.48f, h * 0.016f),
    )
    for (pIdx in 0..3) {
        val px = vpX + w * (0.11f + pIdx * 0.11f)
        drawRect(
            color = Color(0xFF94A3B8),
            topLeft = Offset(px, viaductY + h * 0.014f),
            size = Size(w * 0.018f, vpY - viaductY),
        )
    }
    // Stylized sleek Metro coach on viaduct
    drawRoundRect(
        color = Color(0xFFF8FAFC),
        topLeft = Offset(vpX + w * 0.16f, viaductY - h * 0.020f),
        size = Size(w * 0.20f, h * 0.020f),
        cornerRadius = CornerRadius(4f, 4f),
    )
    drawRect(
        color = Color(0xFF2563EB),
        topLeft = Offset(vpX + w * 0.16f, viaductY - h * 0.008f),
        size = Size(w * 0.20f, h * 0.004f),
    )

    // 4. Ground plane / sidewalks
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFFCBD5E1), Color(0xFF94A3B8)),
            startY = vpY,
            endY = h,
        ),
        topLeft = Offset(0f, vpY),
        size = Size(w, h - vpY),
    )

    // 5. Perspective urban buildings flanking the street
    drawSideBuildings(w = w, h = h, vpX = vpX, vpY = vpY, workPath = workPath)

    // 6. Asphalt road trapezoid
    val topHalfW = w * 0.055f
    val botHalfW = w * 0.44f
    workPath.reset()
    workPath.moveTo(vpX - topHalfW, vpY)
    workPath.lineTo(vpX + topHalfW, vpY)
    workPath.lineTo(vpX + botHalfW, h)
    workPath.lineTo(vpX - botHalfW, h)
    workPath.close()
    drawPath(
        path = workPath,
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFF475569), Color(0xFF334155), Color(0xFF1E293B)),
            startY = vpY,
            endY = h,
        ),
    )

    // 7. Delhi iconic yellow-and-black painted curbs along both edges
    val curbSegments = 10
    for (i in 0 until curbSegments) {
        val f0 = (i.toFloat() / curbSegments)
        val f1 = ((i + 1).toFloat() / curbSegments)
        val p0 = f0 * f0
        val p1 = f1 * f1
        val y0 = vpY + (h - vpY) * p0
        val y1 = vpY + (h - vpY) * p1
        val l0 = vpX - (topHalfW + (botHalfW - topHalfW) * p0)
        val l1 = vpX - (topHalfW + (botHalfW - topHalfW) * p1)
        val r0 = vpX + (topHalfW + (botHalfW - topHalfW) * p0)
        val r1 = vpX + (topHalfW + (botHalfW - topHalfW) * p1)
        val curbColor = if (i % 2 == 0) Color(0xFFFACC15) else Color(0xFF0F172A)
        val curbThick0 = 4f + 12f * p0
        val curbThick1 = 4f + 12f * p1

        // Left curb segment
        workPath.reset()
        workPath.moveTo(l0 - curbThick0, y0)
        workPath.lineTo(l0, y0)
        workPath.lineTo(l1, y1)
        workPath.lineTo(l1 - curbThick1, y1)
        workPath.close()
        drawPath(workPath, color = curbColor)

        // Right curb segment
        workPath.reset()
        workPath.moveTo(r0, y0)
        workPath.lineTo(r0 + curbThick0, y0)
        workPath.lineTo(r1 + curbThick1, y1)
        workPath.lineTo(r1, y1)
        workPath.close()
        drawPath(workPath, color = curbColor)
    }

    // 8. Animated perspective dashed lane markings
    val dashCount = 7
    val scrollFrac = roadScroll % 1f
    for (i in 0 until dashCount) {
        val base0 = ((i + scrollFrac) / dashCount).coerceIn(0f, 1f)
        val base1 = ((i + 0.52f + scrollFrac) / dashCount).coerceIn(0f, 1f)
        if (base1 <= base0) continue
        val p0 = base0 * base0
        val p1 = base1 * base1
        val y0 = vpY + (h - vpY) * p0
        val y1 = vpY + (h - vpY) * p1
        val hw0 = 1.5f + 5.5f * p0
        val hw1 = 1.5f + 5.5f * p1
        workPath.reset()
        workPath.moveTo(vpX - hw0, y0)
        workPath.lineTo(vpX + hw0, y0)
        workPath.lineTo(vpX + hw1, y1)
        workPath.lineTo(vpX - hw1, y1)
        workPath.close()
        drawPath(workPath, color = Color(0xFFF8FAFC).copy(alpha = 0.85f))
    }

    // 9. Cartoony Delhi roadside Neem trees & blue DTC bus-stop sign
    drawRoadsideTree(cx = w * 0.14f, groundY = h * 0.66f, radius = w * 0.085f)
    drawRoadsideTree(cx = w * 0.27f, groundY = h * 0.54f, radius = w * 0.052f)
    drawRoadsideTree(cx = w * 0.86f, groundY = h * 0.67f, radius = w * 0.082f)
    drawRoadsideTree(cx = w * 0.74f, groundY = h * 0.54f, radius = w * 0.050f)

    // Blue DTC Bus Stop sign on left sidewalk
    val signX = w * 0.10f
    val signGroundY = h * 0.82f
    drawLine(
        color = Color(0xFF334155),
        start = Offset(signX, signGroundY),
        end = Offset(signX, signGroundY - h * 0.12f),
        strokeWidth = 6f,
    )
    drawRoundRect(
        color = Color(0xFF0284C7),
        topLeft = Offset(signX - w * 0.036f, signGroundY - h * 0.155f),
        size = Size(w * 0.072f, h * 0.042f),
        cornerRadius = CornerRadius(6f, 6f),
    )
    drawRoundRect(
        color = Color(0xFFFFFFFF),
        topLeft = Offset(signX - w * 0.022f, signGroundY - h * 0.146f),
        size = Size(w * 0.044f, h * 0.024f),
        cornerRadius = CornerRadius(3f, 3f),
    )
}

private fun DrawScope.drawCartoonCloud(cx: Float, cy: Float, scale: Float) {
    val c = Color.White.copy(alpha = 0.88f)
    drawCircle(color = c, radius = scale * 0.36f, center = Offset(cx, cy))
    drawCircle(color = c, radius = scale * 0.27f, center = Offset(cx - scale * 0.30f, cy + scale * 0.07f))
    drawCircle(color = c, radius = scale * 0.29f, center = Offset(cx + scale * 0.32f, cy + scale * 0.05f))
}

private fun DrawScope.drawSideBuildings(
    w: Float,
    h: Float,
    vpX: Float,
    vpY: Float,
    workPath: Path,
) {
    // Left warm terracotta & cream Delhi buildings
    workPath.reset()
    workPath.moveTo(0f, h * 0.16f)
    workPath.lineTo(w * 0.24f, h * 0.28f)
    workPath.lineTo(w * 0.24f, h * 0.56f)
    workPath.lineTo(0f, h * 0.72f)
    workPath.close()
    drawPath(workPath, color = Color(0xFFE07A5F))

    workPath.reset()
    workPath.moveTo(w * 0.24f, h * 0.32f)
    workPath.lineTo(w * 0.37f, vpY - h * 0.02f)
    workPath.lineTo(w * 0.37f, vpY + h * 0.04f)
    workPath.lineTo(w * 0.24f, h * 0.56f)
    workPath.close()
    drawPath(workPath, color = Color(0xFFF2CC8F))

    // Right sandstone & pastel urban buildings
    workPath.reset()
    workPath.moveTo(w, h * 0.18f)
    workPath.lineTo(w * 0.76f, h * 0.29f)
    workPath.lineTo(w * 0.76f, h * 0.56f)
    workPath.lineTo(w, h * 0.72f)
    workPath.close()
    drawPath(workPath, color = Color(0xFFF4A261))

    workPath.reset()
    workPath.moveTo(w * 0.76f, h * 0.33f)
    workPath.lineTo(w * 0.63f, vpY - h * 0.02f)
    workPath.lineTo(w * 0.63f, vpY + h * 0.04f)
    workPath.lineTo(w * 0.76f, h * 0.56f)
    workPath.close()
    drawPath(workPath, color = Color(0xFFE9C46A))

    // Simple cartoony window accents on foreground buildings
    for (row in 0..2) {
        val wy = h * (0.28f + row * 0.09f)
        drawRoundRect(
            color = Color(0xFF1E293B).copy(alpha = 0.25f),
            topLeft = Offset(w * 0.05f, wy),
            size = Size(w * 0.055f, h * 0.048f),
            cornerRadius = CornerRadius(4f, 4f),
        )
        drawRoundRect(
            color = Color(0xFF1E293B).copy(alpha = 0.25f),
            topLeft = Offset(w * 0.88f, wy),
            size = Size(w * 0.055f, h * 0.048f),
            cornerRadius = CornerRadius(4f, 4f),
        )
    }
}

private fun DrawScope.drawRoadsideTree(cx: Float, groundY: Float, radius: Float) {
    // Trunk
    drawRect(
        color = Color(0xFF78350F),
        topLeft = Offset(cx - radius * 0.14f, groundY - radius * 0.95f),
        size = Size(radius * 0.28f, radius * 0.95f),
    )
    // Cartoony canopy layers
    drawCircle(
        color = Color(0xFF15803D),
        radius = radius,
        center = Offset(cx, groundY - radius * 1.18f),
    )
    drawCircle(
        color = Color(0xFF22C55E),
        radius = radius * 0.74f,
        center = Offset(cx - radius * 0.18f, groundY - radius * 1.32f),
    )
}

private fun DrawScope.drawMotionStreaks(
    w: Float,
    h: Float,
    vpX: Float,
    vpY: Float,
    intensity: Float,
) {
    val streakCount = 14
    val maxR = max(w, h) * 0.75f
    val innerR = min(w, h) * 0.18f
    for (i in 0 until streakCount) {
        val angle = (i * (360f / streakCount) + 12f) * (Math.PI / 180.0)
        val cosA = cos(angle).toFloat()
        val sinA = sin(angle).toFloat()
        val r0 = innerR + (i % 3) * innerR * 0.25f
        val r1 = maxR
        drawLine(
            color = Color.White.copy(alpha = 0.24f * intensity),
            start = Offset(vpX + cosA * r0, vpY + sinA * r0),
            end = Offset(vpX + cosA * r1, vpY + sinA * r1),
            strokeWidth = (2.5f + (i % 2) * 2f) * intensity,
            cap = StrokeCap.Round,
        )
    }
}

/**
 * Draws the front-facing cartoony Aqua Blue DTC city bus centered at ([cx], [cy]).
 * Uses vector primitives inside `withTransform` so it stays razor-sharp from 0.11x to 5.4x scale.
 */
private fun DrawScope.drawDtcBusFront(
    cx: Float,
    cy: Float,
    baseW: Float,
    baseH: Float,
    scale: Float,
    alpha: Float,
    headlightBoost: Float,
    workPath: Path,
) {
    val left = -baseW * 0.5f
    val top = -baseH * 0.5f
    val outlineColor = Color(0xFF0F172A).copy(alpha = alpha)
    val outlineStroke = Stroke(
        width = baseW * 0.024f,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )

    withTransform({
        translate(cx, cy)
        scale(scale, scale, pivot = Offset.Zero)
    }) {
        // Ground shadow
        drawOval(
            color = Color.Black.copy(alpha = 0.34f * alpha),
            topLeft = Offset(left - baseW * 0.04f, top + baseH * 0.90f),
            size = Size(baseW * 1.08f, baseH * 0.11f),
        )

        // Left & right tires
        val tireW = baseW * 0.17f
        val tireH = baseH * 0.15f
        drawRoundRect(
            color = Color(0xFF0F172A).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.07f, top + baseH * 0.81f),
            size = Size(tireW, tireH),
            cornerRadius = CornerRadius(baseW * 0.04f, baseW * 0.04f),
        )
        drawRoundRect(
            color = Color(0xFF0F172A).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.76f, top + baseH * 0.81f),
            size = Size(tireW, tireH),
            cornerRadius = CornerRadius(baseW * 0.04f, baseW * 0.04f),
        )

        // Left & right side wing mirrors
        val mirrorArmColor = Color(0xFF1E293B).copy(alpha = alpha)
        val mirrorHousingColor = Color(0xFF0891B2).copy(alpha = alpha)
        // Left mirror arm & housing
        drawRect(
            color = mirrorArmColor,
            topLeft = Offset(left - baseW * 0.09f, top + baseH * 0.25f),
            size = Size(baseW * 0.11f, baseH * 0.032f),
        )
        drawRoundRect(
            color = mirrorHousingColor,
            topLeft = Offset(left - baseW * 0.125f, top + baseH * 0.24f),
            size = Size(baseW * 0.068f, baseH * 0.16f),
            cornerRadius = CornerRadius(baseW * 0.025f, baseW * 0.025f),
        )
        drawRoundRect(
            color = outlineColor,
            topLeft = Offset(left - baseW * 0.125f, top + baseH * 0.24f),
            size = Size(baseW * 0.068f, baseH * 0.16f),
            cornerRadius = CornerRadius(baseW * 0.025f, baseW * 0.025f),
            style = outlineStroke,
        )
        // Right mirror arm & housing
        drawRect(
            color = mirrorArmColor,
            topLeft = Offset(left + baseW * 0.98f, top + baseH * 0.25f),
            size = Size(baseW * 0.11f, baseH * 0.032f),
        )
        drawRoundRect(
            color = mirrorHousingColor,
            topLeft = Offset(left + baseW * 1.057f, top + baseH * 0.24f),
            size = Size(baseW * 0.068f, baseH * 0.16f),
            cornerRadius = CornerRadius(baseW * 0.025f, baseW * 0.025f),
        )
        drawRoundRect(
            color = outlineColor,
            topLeft = Offset(left + baseW * 1.057f, top + baseH * 0.24f),
            size = Size(baseW * 0.068f, baseH * 0.16f),
            cornerRadius = CornerRadius(baseW * 0.025f, baseW * 0.025f),
            style = outlineStroke,
        )

        // Roof AC / Electric pod
        drawRoundRect(
            color = Color(0xFFE0F2FE).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.18f, top + baseH * 0.01f),
            size = Size(baseW * 0.64f, baseH * 0.11f),
            cornerRadius = CornerRadius(baseW * 0.06f, baseW * 0.06f),
        )
        drawRoundRect(
            color = Color(0xFF0891B2).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.26f, top + baseH * 0.035f),
            size = Size(baseW * 0.48f, baseH * 0.045f),
            cornerRadius = CornerRadius(baseW * 0.02f, baseW * 0.02f),
        )
        drawRoundRect(
            color = outlineColor,
            topLeft = Offset(left + baseW * 0.18f, top + baseH * 0.01f),
            size = Size(baseW * 0.64f, baseH * 0.11f),
            cornerRadius = CornerRadius(baseW * 0.06f, baseW * 0.06f),
            style = outlineStroke,
        )

        // Main Aqua Blue DTC Bus Body
        val bodyTop = top + baseH * 0.09f
        val bodyH = baseH * 0.77f
        val bodyRadius = CornerRadius(baseW * 0.13f, baseW * 0.13f)
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF67E8F9).copy(alpha = alpha),
                    Color(0xFF06B6D4).copy(alpha = alpha),
                    Color(0xFF0891B2).copy(alpha = alpha),
                ),
                startY = bodyTop,
                endY = bodyTop + bodyH,
            ),
            topLeft = Offset(left, bodyTop),
            size = Size(baseW, bodyH),
            cornerRadius = bodyRadius,
        )
        drawRoundRect(
            color = outlineColor,
            topLeft = Offset(left, bodyTop),
            size = Size(baseW, bodyH),
            cornerRadius = bodyRadius,
            style = outlineStroke,
        )

        // Dark upper surround for LED route board + windshield
        drawRoundRect(
            color = Color(0xFF0F172A).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.065f, bodyTop + bodyH * 0.055f),
            size = Size(baseW * 0.87f, bodyH * 0.56f),
            cornerRadius = CornerRadius(baseW * 0.08f, baseW * 0.08f),
        )

        // Amber LED Destination Display strip
        drawRoundRect(
            color = Color(0xFF1E293B).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.12f, bodyTop + bodyH * 0.082f),
            size = Size(baseW * 0.76f, bodyH * 0.082f),
            cornerRadius = CornerRadius(baseW * 0.025f, baseW * 0.025f),
        )
        val ledAmber = Color(0xFFFBBF24).copy(alpha = alpha)
        drawRoundRect(
            color = ledAmber,
            topLeft = Offset(left + baseW * 0.16f, bodyTop + bodyH * 0.105f),
            size = Size(baseW * 0.16f, bodyH * 0.036f),
            cornerRadius = CornerRadius(2f, 2f),
        )
        drawRoundRect(
            color = ledAmber,
            topLeft = Offset(left + baseW * 0.36f, bodyTop + bodyH * 0.105f),
            size = Size(baseW * 0.34f, bodyH * 0.036f),
            cornerRadius = CornerRadius(2f, 2f),
        )
        drawRoundRect(
            color = ledAmber,
            topLeft = Offset(left + baseW * 0.74f, bodyTop + bodyH * 0.105f),
            size = Size(baseW * 0.10f, bodyH * 0.036f),
            cornerRadius = CornerRadius(2f, 2f),
        )

        // Panoramic front windshield
        val glassLeft = left + baseW * 0.095f
        val glassTop = bodyTop + bodyH * 0.185f
        val glassW = baseW * 0.81f
        val glassH = bodyH * 0.39f
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF38BDF8).copy(alpha = alpha),
                    Color(0xFFBAE6FD).copy(alpha = alpha),
                ),
                startY = glassTop,
                endY = glassTop + glassH,
            ),
            topLeft = Offset(glassLeft, glassTop),
            size = Size(glassW, glassH),
            cornerRadius = CornerRadius(baseW * 0.055f, baseW * 0.055f),
        )

        // Stylized driver silhouette on the right side (India right-hand drive)
        drawCircle(
            color = Color(0xFF0F172A).copy(alpha = 0.55f * alpha),
            radius = baseW * 0.065f,
            center = Offset(glassLeft + glassW * 0.74f, glassTop + glassH * 0.56f),
        )
        drawRoundRect(
            color = Color(0xFF0F172A).copy(alpha = 0.55f * alpha),
            topLeft = Offset(glassLeft + glassW * 0.64f, glassTop + glassH * 0.66f),
            size = Size(baseW * 0.17f, glassH * 0.34f),
            cornerRadius = CornerRadius(baseW * 0.05f, baseW * 0.05f),
        )

        // Diagonal cartoon glass reflections
        workPath.reset()
        workPath.moveTo(glassLeft + glassW * 0.12f, glassTop)
        workPath.lineTo(glassLeft + glassW * 0.28f, glassTop)
        workPath.lineTo(glassLeft + glassW * 0.09f, glassTop + glassH)
        workPath.lineTo(glassLeft, glassTop + glassH)
        workPath.close()
        drawPath(workPath, color = Color.White.copy(alpha = 0.42f * alpha))

        workPath.reset()
        workPath.moveTo(glassLeft + glassW * 0.34f, glassTop)
        workPath.lineTo(glassLeft + glassW * 0.41f, glassTop)
        workPath.lineTo(glassLeft + glassW * 0.22f, glassTop + glassH)
        workPath.lineTo(glassLeft + glassW * 0.15f, glassTop + glassH)
        workPath.close()
        drawPath(workPath, color = Color.White.copy(alpha = 0.28f * alpha))

        // Twin windshield wipers
        drawLine(
            color = Color(0xFF0F172A).copy(alpha = alpha),
            start = Offset(glassLeft + glassW * 0.15f, glassTop + glassH * 0.90f),
            end = Offset(glassLeft + glassW * 0.42f, glassTop + glassH * 0.74f),
            strokeWidth = baseW * 0.018f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = Color(0xFF0F172A).copy(alpha = alpha),
            start = Offset(glassLeft + glassW * 0.56f, glassTop + glassH * 0.90f),
            end = Offset(glassLeft + glassW * 0.83f, glassTop + glassH * 0.74f),
            strokeWidth = baseW * 0.018f,
            cap = StrokeCap.Round,
        )

        // Authentic DTC white/cream front nose stripe + center emblem
        drawRoundRect(
            color = Color(0xFFF8FAFC).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.03f, bodyTop + bodyH * 0.65f),
            size = Size(baseW * 0.94f, bodyH * 0.055f),
            cornerRadius = CornerRadius(baseW * 0.02f, baseW * 0.02f),
        )
        drawRoundRect(
            color = Color(0xFF0E7490).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.39f, bodyTop + bodyH * 0.642f),
            size = Size(baseW * 0.22f, bodyH * 0.072f),
            cornerRadius = CornerRadius(baseW * 0.025f, baseW * 0.025f),
        )

        // Front dark grille
        drawRoundRect(
            color = Color(0xFF0F172A).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.28f, bodyTop + bodyH * 0.74f),
            size = Size(baseW * 0.44f, bodyH * 0.13f),
            cornerRadius = CornerRadius(baseW * 0.03f, baseW * 0.03f),
        )
        drawLine(
            color = Color(0xFF64748B).copy(alpha = alpha),
            start = Offset(left + baseW * 0.32f, bodyTop + bodyH * 0.785f),
            end = Offset(left + baseW * 0.68f, bodyTop + bodyH * 0.785f),
            strokeWidth = baseW * 0.015f,
        )
        drawLine(
            color = Color(0xFF64748B).copy(alpha = alpha),
            start = Offset(left + baseW * 0.32f, bodyTop + bodyH * 0.828f),
            end = Offset(left + baseW * 0.68f, bodyTop + bodyH * 0.828f),
            strokeWidth = baseW * 0.015f,
        )

        // Headlight glow flares
        if (headlightBoost > 0.05f) {
            val glowAlpha = 0.26f * headlightBoost * alpha
            drawCircle(
                color = Color(0xFFFEF08A).copy(alpha = glowAlpha),
                radius = baseW * 0.16f,
                center = Offset(left + baseW * 0.14f, bodyTop + bodyH * 0.79f),
            )
            drawCircle(
                color = Color(0xFFFEF08A).copy(alpha = glowAlpha),
                radius = baseW * 0.16f,
                center = Offset(left + baseW * 0.86f, bodyTop + bodyH * 0.79f),
            )
        }

        // Twin bright LED headlights + outer amber indicators
        val lampW = baseW * 0.16f
        val lampH = bodyH * 0.095f
        val lampY = bodyTop + bodyH * 0.745f
        drawRoundRect(
            color = Color(0xFF0F172A).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.06f, lampY),
            size = Size(lampW, lampH),
            cornerRadius = CornerRadius(baseW * 0.03f, baseW * 0.03f),
        )
        drawRoundRect(
            color = Color(0xFF0F172A).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.78f, lampY),
            size = Size(lampW, lampH),
            cornerRadius = CornerRadius(baseW * 0.03f, baseW * 0.03f),
        )
        drawCircle(
            color = Color(0xFFFFFFFF).copy(alpha = alpha),
            radius = baseW * 0.038f,
            center = Offset(left + baseW * 0.15f, lampY + lampH * 0.5f),
        )
        drawCircle(
            color = Color(0xFFFFFFFF).copy(alpha = alpha),
            radius = baseW * 0.038f,
            center = Offset(left + baseW * 0.85f, lampY + lampH * 0.5f),
        )
        drawCircle(
            color = Color(0xFFF59E0B).copy(alpha = alpha),
            radius = baseW * 0.024f,
            center = Offset(left + baseW * 0.088f, lampY + lampH * 0.5f),
        )
        drawCircle(
            color = Color(0xFFF59E0B).copy(alpha = alpha),
            radius = baseW * 0.024f,
            center = Offset(left + baseW * 0.912f, lampY + lampH * 0.5f),
        )

        // Front bumper number plate
        drawRoundRect(
            color = Color(0xFFFFFFFF).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.36f, bodyTop + bodyH * 0.895f),
            size = Size(baseW * 0.28f, bodyH * 0.065f),
            cornerRadius = CornerRadius(baseW * 0.018f, baseW * 0.018f),
        )
        drawRect(
            color = Color(0xFF334155).copy(alpha = alpha),
            topLeft = Offset(left + baseW * 0.40f, bodyTop + bodyH * 0.92f),
            size = Size(baseW * 0.20f, bodyH * 0.018f),
        )
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 820)
@Composable
private fun SplashEstablishPreview() {
    DelhiBusLiveTheme(darkTheme = false) {
        DelhiBusSplashFrame(progress = 0.15f)
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 820)
@Composable
private fun SplashApproachPreview() {
    DelhiBusLiveTheme(darkTheme = false) {
        DelhiBusSplashFrame(progress = 0.58f)
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 820)
@Composable
private fun SplashBrandingLightPreview() {
    DelhiBusLiveTheme(darkTheme = false) {
        DelhiBusSplashFrame(progress = 0.98f)
    }
}

@Preview(showBackground = true, widthDp = 390, heightDp = 820)
@Composable
private fun SplashBrandingDarkPreview() {
    DelhiBusLiveTheme(darkTheme = true) {
        DelhiBusSplashFrame(progress = 0.98f)
    }
}
