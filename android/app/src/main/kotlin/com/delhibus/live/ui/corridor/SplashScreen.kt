package com.delhibus.live.ui.corridor

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.delhibus.live.R
import kotlinx.coroutines.delay

/**
 * Full-screen launch splash: plays a top-down DTC bus animation, fades out into the centered
 * Delhi Bus Live logo with credit, then enters the app.
 */
@Composable
fun DelhiRoadSplashScreen(
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = remember { Animatable(0f) }
    val roadAlpha = remember { Animatable(1f) }
    val logoAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 950, easing = LinearEasing),
        )
        roadAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 260, easing = LinearEasing),
        )
        logoAlpha.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 260, easing = LinearEasing),
        )
        delay(650L)
        onFinished()
    }

    val p = progress.value

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0F172A)),
    ) {
        // Stage 2: Centered Delhi Bus Live logo & credit (revealed as road animation fades out)
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .alpha(logoAlpha.value)
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .clip(RoundedCornerShape(28.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_background),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                    contentDescription = "Delhi Bus Live Logo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Delhi Bus Live",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "developed by An@nD",
                style = MaterialTheme.typography.bodySmall,
                fontSize = 12.sp,
                color = Color(0xFF94A3B8),
            )
        }

        // Stage 1: Animated Delhi road + DTC bus overlay
        Box(
            modifier = Modifier
                .fillMaxSize()
                .alpha(roadAlpha.value),
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Roadside Delhi greenery
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF1B3B22), Color(0xFF234B2B), Color(0xFF1A3520)),
                ),
                size = size,
            )

            // Sidewalks / curbs
            val roadWidth = w * 0.56f
            val roadLeft = (w - roadWidth) / 2f
            val curbWidth = w * 0.032f

            drawRect(
                color = Color(0xFFB4B9C2),
                topLeft = Offset(roadLeft - curbWidth, 0f),
                size = Size(roadWidth + curbWidth * 2f, h),
            )

            // Asphalt carriageway
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF242B38), Color(0xFF2B3444), Color(0xFF212834)),
                ),
                topLeft = Offset(roadLeft, 0f),
                size = Size(roadWidth, h),
            )

            // Edge shoulder lines
            val shoulderInset = roadWidth * 0.06f
            drawLine(
                color = Color(0xFFE5E7EB).copy(alpha = 0.7f),
                start = Offset(roadLeft + shoulderInset, 0f),
                end = Offset(roadLeft + shoulderInset, h),
                strokeWidth = 4f,
            )
            drawLine(
                color = Color(0xFFE5E7EB).copy(alpha = 0.7f),
                start = Offset(roadLeft + roadWidth - shoulderInset, 0f),
                end = Offset(roadLeft + roadWidth - shoulderInset, h),
                strokeWidth = 4f,
            )

            // Animated dashed lane divider moving downward as bus drives upward
            val dashCycle = 110f
            val dashOffset = (p * 520f) % dashCycle
            drawLine(
                color = Color(0xFFF8FAFC).copy(alpha = 0.9f),
                start = Offset(w / 2f, -dashCycle + dashOffset),
                end = Offset(w / 2f, h + dashCycle),
                strokeWidth = 7f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(58f, 52f), 0f),
            )

            // Passing roadside trees along both avenues
            val treeScroll = p * 520f
            val treeSpacing = h / 4.2f
            val leftTreeX = roadLeft * 0.45f
            val rightTreeX = roadLeft + roadWidth + (w - (roadLeft + roadWidth)) * 0.55f
            for (i in -1..5) {
                val baseY = ((i * treeSpacing + treeScroll) % (h + treeSpacing * 2f)) - treeSpacing
                val radius = w * 0.068f
                // Left tree
                drawCircle(
                    color = Color(0xFF0F2212).copy(alpha = 0.45f),
                    radius = radius * 1.08f,
                    center = Offset(leftTreeX + 6f, baseY + 8f),
                )
                drawCircle(
                    color = Color(0xFF2F6E3E),
                    radius = radius,
                    center = Offset(leftTreeX, baseY),
                )
                drawCircle(
                    color = Color(0xFF428E52),
                    radius = radius * 0.62f,
                    center = Offset(leftTreeX - radius * 0.16f, baseY - radius * 0.14f),
                )
                // Right tree (staggered)
                val rightY = baseY + treeSpacing * 0.48f
                drawCircle(
                    color = Color(0xFF0F2212).copy(alpha = 0.45f),
                    radius = radius * 1.08f,
                    center = Offset(rightTreeX + 6f, rightY + 8f),
                )
                drawCircle(
                    color = Color(0xFF2B6538),
                    radius = radius * 0.95f,
                    center = Offset(rightTreeX, rightY),
                )
                drawCircle(
                    color = Color(0xFF3E874D),
                    radius = radius * 0.58f,
                    center = Offset(rightTreeX - radius * 0.14f, rightY - radius * 0.14f),
                )
            }

            // Top-down DTC green bus driving smoothly upward in the left lane
            val busW = roadWidth * 0.34f
            val busH = busW * 2.48f
            val busCenterX = roadLeft + roadWidth * 0.29f
            val busTop = h * 0.60f - (p * h * 0.24f) - busH * 0.5f
            val busLeft = busCenterX - busW * 0.5f

            // Soft headlight cones ahead of the bus
            val beamHeight = busH * 0.58f
            val leftBeam = Path().apply {
                moveTo(busLeft + busW * 0.18f, busTop)
                lineTo(busLeft - busW * 0.12f, busTop - beamHeight)
                lineTo(busLeft + busW * 0.44f, busTop - beamHeight)
                close()
            }
            val rightBeam = Path().apply {
                moveTo(busLeft + busW * 0.82f, busTop)
                lineTo(busLeft + busW * 0.56f, busTop - beamHeight)
                lineTo(busLeft + busW * 1.12f, busTop - beamHeight)
                close()
            }
            val beamBrush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, Color(0xFFFFF59D).copy(alpha = 0.26f)),
                startY = busTop - beamHeight,
                endY = busTop,
            )
            drawPath(leftBeam, brush = beamBrush)
            drawPath(rightBeam, brush = beamBrush)

            // Drop shadow under bus
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.42f),
                topLeft = Offset(busLeft + 7f, busTop + 10f),
                size = Size(busW, busH),
                cornerRadius = CornerRadius(busW * 0.22f, busW * 0.22f),
            )

            // Side mirrors
            drawRoundRect(
                color = Color(0xFF14532D),
                topLeft = Offset(busLeft - busW * 0.08f, busTop + busH * 0.11f),
                size = Size(busW * 0.10f, busH * 0.045f),
                cornerRadius = CornerRadius(4f, 4f),
            )
            drawRoundRect(
                color = Color(0xFF14532D),
                topLeft = Offset(busLeft + busW * 0.98f, busTop + busH * 0.11f),
                size = Size(busW * 0.10f, busH * 0.045f),
                cornerRadius = CornerRadius(4f, 4f),
            )

            // Main DTC green bus body
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color(0xFF15803D), Color(0xFF22C55E), Color(0xFF16A34A)),
                    startX = busLeft,
                    endX = busLeft + busW,
                ),
                topLeft = Offset(busLeft, busTop),
                size = Size(busW, busH),
                cornerRadius = CornerRadius(busW * 0.20f, busW * 0.20f),
            )

            // Cream/white DTC roof stripe along center
            drawRoundRect(
                color = Color(0xFFECFDF5).copy(alpha = 0.88f),
                topLeft = Offset(busLeft + busW * 0.13f, busTop + busH * 0.14f),
                size = Size(busW * 0.74f, busH * 0.78f),
                cornerRadius = CornerRadius(busW * 0.12f, busW * 0.12f),
            )

            // Front panoramic windshield
            drawRoundRect(
                color = Color(0xFF0F172A),
                topLeft = Offset(busLeft + busW * 0.12f, busTop + busH * 0.035f),
                size = Size(busW * 0.76f, busH * 0.095f),
                cornerRadius = CornerRadius(busW * 0.14f, busW * 0.14f),
            )

            // Roof AC unit & vents
            drawRoundRect(
                color = Color(0xFFCBD5E1),
                topLeft = Offset(busLeft + busW * 0.22f, busTop + busH * 0.28f),
                size = Size(busW * 0.56f, busH * 0.22f),
                cornerRadius = CornerRadius(10f, 10f),
            )
            drawRoundRect(
                color = Color(0xFF94A3B8),
                topLeft = Offset(busLeft + busW * 0.30f, busTop + busH * 0.32f),
                size = Size(busW * 0.40f, busH * 0.14f),
                cornerRadius = CornerRadius(6f, 6f),
            )

            // Rear roof hatch
            drawRoundRect(
                color = Color(0xFF94A3B8),
                topLeft = Offset(busLeft + busW * 0.30f, busTop + busH * 0.65f),
                size = Size(busW * 0.40f, busH * 0.11f),
                cornerRadius = CornerRadius(6f, 6f),
            )

            // Tail lights
            drawCircle(
                color = Color(0xFFEF4444),
                radius = busW * 0.075f,
                center = Offset(busLeft + busW * 0.20f, busTop + busH - 6f),
            )
            drawCircle(
                color = Color(0xFFEF4444),
                radius = busW * 0.075f,
                center = Offset(busLeft + busW * 0.80f, busTop + busH - 6f),
            )
        }

        // App branding overlay
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(bottom = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF0F172A).copy(alpha = 0.82f),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Delhi Bus Live",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "DELHI TRANSIT CORRIDORS",
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.6.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF86EFAC),
                    )
                }
            }
        }
        }
    }
}
