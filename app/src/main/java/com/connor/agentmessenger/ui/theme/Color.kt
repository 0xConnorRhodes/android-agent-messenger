package com.connor.agentmessenger.ui.theme

import androidx.compose.ui.graphics.Color

// The app honours the system light/dark setting. Both palettes lean messaging-
// app: primary = user bubble, surfaceVariant = assistant bubble, tertiary =
// online status, secondary = idle status.

// -- Dark palette ----------------------------------------------------------
val DarkBackground = Color(0xFF0E0E11)
val DarkSurface = Color(0xFF17171B)
val DarkSurfaceVariant = Color(0xFF212127)
val DarkSurfaceContainer = Color(0xFF1C1C21)
val DarkPrimary = Color(0xFF8AB4F8)          // accent / user bubble
val DarkPrimaryContainer = Color(0xFF2A3A5C) // avatar fill
val DarkOnPrimary = Color(0xFF0B0B0F)
val DarkOnSurface = Color(0xFFE6E6EA)
val DarkOnSurfaceVariant = Color(0xFF9A9AA2)
val DarkIdle = Color(0xFF6B6B73)             // offline / idle status dot
val DarkOnline = Color(0xFF48BB78)           // online status dot

// -- Light palette ---------------------------------------------------------
val LightBackground = Color(0xFFF7F7F8)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFE9E9EE)
val LightSurfaceContainer = Color(0xFFF0F0F3)
val LightPrimary = Color(0xFF2B6CB0)          // user bubble blue
val LightPrimaryContainer = Color(0xFFDCE7F8) // avatar fill
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainerText = Color(0xFF1A3A6B)
val LightOnSurface = Color(0xFF1B1B1F)
val LightOnSurfaceVariant = Color(0xFF5A5A63)
val LightIdle = Color(0xFFB5B5BD)             // offline / idle status dot
val LightOnline = Color(0xFF2E7D32)           // online status dot
