package com.cityzip.live.ui.corridor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cityzip.live.R
import com.cityzip.live.feed.AppFeedManager

private enum class SupportContactKind { PHONE, EMAIL, LINK }

private data class SupportContactItem(
    val title: String,
    val value: String,
    val kind: SupportContactKind,
    val description: String,
    val example: String,
)

private data class SupportContactGroup(
    val heading: String,
    val items: List<SupportContactItem>,
)

private val HELP_CONTACT_GROUPS = listOf(
    SupportContactGroup(
        heading = "Delhi Bus (DTC & Cluster)",
        items = listOf(
            SupportContactItem(
                title = "DTC Toll-Free Helpline",
                value = "1800-11-8181",
                kind = SupportContactKind.PHONE,
                description = "24×7 toll-free number for DTC & Cluster bus complaints.",
                example = "Example: Bus skipped your stop, overcharging, or driver/conductor misbehavior.",
            ),
            SupportContactItem(
                title = "DTC Central Control Room",
                value = "+91-11-23370209",
                kind = SupportContactKind.PHONE,
                description = "Central Control Room for urgent route or breakdown issues (alt: +91-11-41400400).",
                example = "Example: Bus broke down mid-route or urgent operational complaint.",
            ),
            SupportContactItem(
                title = "DTC WhatsApp / Mobile Helpline",
                value = "+91-8744073229",
                kind = SupportContactKind.PHONE,
                description = "Mobile complaint line for sharing bus details quickly.",
                example = "Example: Report a bus number, route, and time of incident.",
            ),
            SupportContactItem(
                title = "DTC Central Complaint Email",
                value = "ccc@dtc.nic.in",
                kind = SupportContactKind.EMAIL,
                description = "Official email for written DTC bus complaints and follow-ups.",
                example = "Example: Attach ticket photo, bus registration number, and date/time.",
            ),
            SupportContactItem(
                title = "DTC Official Website & Feedback",
                value = "https://dtc.delhi.gov.in",
                kind = SupportContactKind.LINK,
                description = "Official Delhi Transport Corporation portal for passenger feedback and route notices.",
                example = "Example: Submit an online complaint or check official DTC circulars.",
            ),
            SupportContactItem(
                title = "Delhi Govt PGMS Grievance Portal",
                value = "https://pgms.delhi.gov.in",
                kind = SupportContactKind.LINK,
                description = "Public Grievance Monitoring System for escalating unresolved bus issues.",
                example = "Example: Escalate a complaint if no action was taken on your earlier ticket.",
            ),
        ),
    ),
    SupportContactGroup(
        heading = "Delhi Metro (DMRC)",
        items = listOf(
            SupportContactItem(
                title = "24×7 DMRC Customer Care",
                value = "155370",
                kind = SupportContactKind.PHONE,
                description = "Official Delhi Metro helpline for station, train, and lost-item queries.",
                example = "Example: Left a bag on Yellow Line or need urgent station assistance.",
            ),
            SupportContactItem(
                title = "DMRC Customer Care Email",
                value = "helpline@dmrc.org",
                kind = SupportContactKind.EMAIL,
                description = "Official email for DMRC feedback, smart card issues, and station complaints.",
                example = "Example: Smart card recharge deduction issue or station facility complaint.",
            ),
            SupportContactItem(
                title = "DMRC Digital Feedback Portal (PCMS)",
                value = "https://pcms.dmrc.org/careqr",
                kind = SupportContactKind.LINK,
                description = "Official online complaint & feedback portal for Delhi Metro.",
                example = "Example: Report dirty coaches, faulty escalators, or staff feedback.",
            ),
            SupportContactItem(
                title = "CISF Metro Security Helpline",
                value = "155655",
                kind = SupportContactKind.PHONE,
                description = "24×7 CISF security helpline inside Delhi Metro premises.",
                example = "Example: Unattended baggage, security threat, or urgent help at a station.",
            ),
            SupportContactItem(
                title = "CISF Metro Security Email",
                value = "dmrc-delhi@cisf.gov.in",
                kind = SupportContactKind.EMAIL,
                description = "Email for CISF Metro security unit follow-ups.",
                example = "Example: Share details or CCTV reference for a station security incident.",
            ),
            SupportContactItem(
                title = "Delhi Police Metro Unit",
                value = "1511",
                kind = SupportContactKind.PHONE,
                description = "Dedicated Delhi Police helpline for crimes inside Metro stations or trains.",
                example = "Example: Pickpocketing, theft, or filing a police report in the Metro.",
            ),
        ),
    ),
    SupportContactGroup(
        heading = "Emergency & Women Safety",
        items = listOf(
            SupportContactItem(
                title = "All-in-One Emergency",
                value = "112",
                kind = SupportContactKind.PHONE,
                description = "National emergency number for Police, Ambulance, or Fire.",
                example = "Example: Any immediate medical, accident, or safety emergency.",
            ),
            SupportContactItem(
                title = "Women Helpline (Delhi)",
                value = "1091",
                kind = SupportContactKind.PHONE,
                description = "24×7 helpline for women facing harassment or unsafe situations.",
                example = "Example: Harassment on a bus, at a bus stand, or near a Metro station.",
            ),
        ),
    ),
)

@Composable
fun HelpAndComplaintsScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var pendingExternalLink by remember { mutableStateOf<SupportContactItem?>(null) }

    val filteredGroups = remember(query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) {
            HELP_CONTACT_GROUPS
        } else {
            HELP_CONTACT_GROUPS.mapNotNull { group ->
                val matching = group.items.filter {
                    it.title.lowercase().contains(q) ||
                        it.value.lowercase().contains(q) ||
                        it.description.lowercase().contains(q) ||
                        it.example.lowercase().contains(q) ||
                        group.heading.lowercase().contains(q)
                }
                if (matching.isEmpty()) null else group.copy(items = matching)
            }
        }
    }

    pendingExternalLink?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingExternalLink = null },
            title = { Text("Leaving CityZip", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "You are about to open an external website (${item.value}) in your browser. " +
                        "This portal is operated by the respective public service provider, not CityZip.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingExternalLink = null
                        AppFeedManager.openExternalDestination(context, item.value)
                    },
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingExternalLink = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Help & Complaints",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Not monitored by CityZip",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "These helplines, emails, and links are operated and monitored by the respective public service providers (DTC, DMRC, Delhi Police), not by our app. Contacts verified: Dec 2026.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search helpline, email, DTC, Metro...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            filteredGroups.forEach { group ->
                item(key = "hdr_${group.heading}") {
                    Text(
                        text = group.heading,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp, start = 2.dp),
                    )
                }
                items(group.items, key = { "${group.heading}_${it.value}" }) { item ->
                    SupportContactCard(
                        item = item,
                        onCopy = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText(item.title, item.value))
                            Toast.makeText(context, "Copied ${item.value}", Toast.LENGTH_SHORT).show()
                        },
                        onClick = {
                            when (item.kind) {
                                SupportContactKind.PHONE -> {
                                    val dial = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${item.value}"))
                                    runCatching { context.startActivity(dial) }
                                }
                                SupportContactKind.EMAIL -> {
                                    openEmailInGmail(context, item.value, item.title)
                                }
                                SupportContactKind.LINK -> {
                                    pendingExternalLink = item
                                }
                            }
                        },
                    )
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@Composable
private fun SupportContactCard(
    item: SupportContactItem,
    onCopy: () -> Unit,
    onClick: () -> Unit,
) {
    val actionIcon = when (item.kind) {
        SupportContactKind.PHONE -> Icons.Filled.Call
        SupportContactKind.EMAIL -> Icons.Filled.Email
        SupportContactKind.LINK -> Icons.Filled.OpenInNew
    }
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = actionIcon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = item.value,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                IconButton(onClick = onCopy) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = "Copy",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Text(
                text = item.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = item.example,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun openEmailInGmail(context: Context, email: String, subject: String) {
    val gmailIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
        putExtra(Intent.EXTRA_SUBJECT, subject)
        setPackage("com.google.android.gm")
    }
    if (gmailIntent.resolveActivity(context.packageManager) != null) {
        runCatching { context.startActivity(gmailIntent) }
        return
    }
    val fallback = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email")).apply {
        putExtra(Intent.EXTRA_SUBJECT, subject)
    }
    runCatching { context.startActivity(Intent.createChooser(fallback, "Send email")) }
}
