package com.delhibus.live.ui.theme

import androidx.compose.ui.graphics.Color

// User's Pastel Palette
val PinkOrchid = Color(0xFFF1C0E8)
val Periwinkle = Color(0xFFCFBAF0)
val BabyBlueIce = Color(0xFFA3C4F3)
val SkyBlueLight = Color(0xFF90DBF4)
val ElectricAqua = Color(0xFF8EECF5)
val SoftCyan = Color(0xFF98F5E1)
val Celadon = Color(0xFFB9FBC0)

// High-contrast ink & accent tones paired with the pastel palette
val DeepInk = Color(0xFF172033)
val MutedInk = Color(0xFF475569)
val DeepBlueAccent = Color(0xFF3A60A8)
val DeepPurpleAccent = Color(0xFF6B4EA8)
val DeepOrchidAccent = Color(0xFF8B3D7E)
val DeepTealAccent = Color(0xFF0E7490)
val DeepGreenAccent = Color(0xFF15803D)

// Light Scheme (airy pastel-tinted surfaces)
val primaryLight = DeepBlueAccent
val onPrimaryLight = Color(0xFFFFFFFF)
val primaryContainerLight = BabyBlueIce
val onPrimaryContainerLight = DeepInk
val secondaryLight = DeepPurpleAccent
val onSecondaryLight = Color(0xFFFFFFFF)
val secondaryContainerLight = Periwinkle
val onSecondaryContainerLight = DeepInk
val tertiaryLight = DeepOrchidAccent
val onTertiaryLight = Color(0xFFFFFFFF)
val tertiaryContainerLight = PinkOrchid
val onTertiaryContainerLight = DeepInk
val backgroundLight = Color(0xFFF5F7FF)
val onBackgroundLight = DeepInk
val surfaceLight = Color(0xFFFFFFFF)
val onSurfaceLight = DeepInk
val surfaceVariantLight = Color(0xFFEBEFFF)
val onSurfaceVariantLight = MutedInk
val surfaceContainerLowestLight = Color(0xFFFCFDFF)
val surfaceContainerHighLight = Color(0xFFECF1FF)
val outlineLight = Color(0xFF94A3C4)
val outlineVariantLight = Color(0xFFD5DCF7)

// Dark Scheme (styled directly with the pastel palette on deep indigo-periwinkle surfaces)
val primaryDark = SkyBlueLight
val onPrimaryDark = DeepInk
val primaryContainerDark = Color(0xFF2D365C)
val onPrimaryContainerDark = SkyBlueLight
val secondaryDark = Periwinkle
val onSecondaryDark = DeepInk
val secondaryContainerDark = Color(0xFF362C54)
val onSecondaryContainerDark = Periwinkle
val tertiaryDark = PinkOrchid
val onTertiaryDark = DeepInk
val tertiaryContainerDark = Color(0xFF4A2B4B)
val onTertiaryContainerDark = PinkOrchid
val backgroundDark = Color(0xFF141326)
val onBackgroundDark = Color(0xFFF2EEFF)
val surfaceDark = Color(0xFF1D1B36)
val onSurfaceDark = Color(0xFFF2EEFF)
val surfaceVariantDark = Color(0xFF272447)
val onSurfaceVariantDark = Periwinkle.copy(alpha = 0.85f)
val surfaceContainerLowestDark = Color(0xFF111021)
val surfaceContainerHighDark = Color(0xFF262346)
val outlineDark = Periwinkle.copy(alpha = 0.55f)
val outlineVariantDark = Periwinkle.copy(alpha = 0.28f)
