package com.cityzip.live.ui.corridor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.cityzip.live.R
import com.cityzip.live.feed.AppAdBannerDto
import com.cityzip.live.feed.AppAnnouncementDto

@Composable
fun ExternalAdDisclaimerDialog(
    destinationUrl: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text = stringResource(R.string.external_ad_dialog_title),
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.external_ad_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = destinationUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Text(stringResource(R.string.external_ad_continue))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun AdsLabelChip(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = Color(0xD90B1220),
        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.28f)),
    ) {
        Text(
            text = stringResource(R.string.ad_label_badge),
            color = Color.White,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * Full-width Home banner slot placed directly below the Home top bar (`1080x540` 2:1 creative,
 * or dynamically matched to server-reported `widthPx / heightPx`).
 */
@Composable
fun HomeTopAdBanner(
    ad: AppAdBannerDto,
    mediaUrl: String,
    onImpression: (String) -> Unit,
    onOpenConfirmed: (AppAdBannerDto) -> Unit,
) {
    var pendingConfirm by remember(ad.id) { mutableStateOf(false) }

    LaunchedEffect(ad.id) {
        onImpression(ad.id)
    }

    if (pendingConfirm) {
        ExternalAdDisclaimerDialog(
            destinationUrl = ad.targetUrl,
            onConfirm = {
                pendingConfirm = false
                onOpenConfirmed(ad)
            },
            onDismiss = { pendingConfirm = false },
        )
    }

    val bannerAspect = if (ad.widthPx > 0 && ad.heightPx > 0) {
        (ad.widthPx.toFloat() / ad.heightPx.toFloat()).coerceIn(1.2f, 6f)
    } else {
        1080f / 540f
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 2.dp,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(bannerAspect)
                .clip(RoundedCornerShape(14.dp))
                .clickable { pendingConfirm = true },
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                val context = LocalContext.current
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(mediaUrl)
                        .size(1080, 300)
                        .crossfade(true)
                        .build(),
                    contentDescription = ad.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                AdsLabelChip(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                )
            }
        }
    }
}

/**
 * Compact non-home bottom ad strip (`1080x150` creative rendered cleanly at `52.dp` height).
 */
@Composable
fun BottomCompactAdBar(
    ad: AppAdBannerDto,
    mediaUrl: String,
    onImpression: (String) -> Unit,
    onOpenConfirmed: (AppAdBannerDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingConfirm by remember(ad.id) { mutableStateOf(false) }

    LaunchedEffect(ad.id) {
        onImpression(ad.id)
    }

    if (pendingConfirm) {
        ExternalAdDisclaimerDialog(
            destinationUrl = ad.targetUrl,
            onConfirm = {
                pendingConfirm = false
                onOpenConfirmed(ad)
            },
            onDismiss = { pendingConfirm = false },
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { pendingConfirm = true },
        ) {
            val context = LocalContext.current
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(mediaUrl)
                    .size(1080, 150)
                    .crossfade(true)
                    .build(),
                contentDescription = ad.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            AdsLabelChip(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp),
            )
        }
    }
}

/**
 * Dismissible server-scheduled announcement banner stacked cleanly above any bottom ad bar.
 */
@Composable
fun BottomAnnouncementBanner(
    announcement: AppAnnouncementDto,
    onDismiss: (String) -> Unit,
    onInternalAction: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val (bgColor, accentColor, icon) = when (announcement.severity.lowercase()) {
        "critical" -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Filled.Warning,
        )
        "warning" -> Triple(
            Color(0xFF3A2A0A),
            Color(0xFFFCD34D),
            Icons.Filled.Campaign,
        )
        else -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Filled.Info,
        )
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = announcement.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = announcement.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = accentColor.copy(alpha = 0.92f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (announcement.actionRoute.isNotBlank()) {
                TextButton(
                    onClick = {
                        onInternalAction(announcement.actionRoute)
                        onDismiss(announcement.id)
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = announcement.actionLabel.ifBlank { stringResource(R.string.open_action) },
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                    )
                }
            }
            TextButton(
                onClick = { onDismiss(announcement.id) },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    text = stringResource(R.string.ok_action),
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                )
            }
            IconButton(
                onClick = { onDismiss(announcement.id) },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.cd_dismiss),
                    tint = accentColor,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
fun PlayUpdateReadyBanner(
    onRestartToInstall: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.update_downloaded_prompt),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRestartToInstall) {
                Text(stringResource(R.string.update_restart_btn), fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = stringResource(R.string.cd_dismiss),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
fun ServerRequiredUpdateDialog(
    onOpenPlayStore: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.SystemUpdate,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text = stringResource(R.string.update_available_title),
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.update_available_body),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            Button(onClick = onOpenPlayStore) {
                Text(stringResource(R.string.update_now_btn))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.later_action))
            }
        },
    )
}
