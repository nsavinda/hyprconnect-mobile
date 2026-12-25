package dev.hyprconnect.app.ui.theme

import androidx.compose.ui.graphics.Color

// Graphite: near-black neutrals with a slight cool cast, darkest to lightest.
val HyprCrust    = Color(0xFF07090D)  // Text on accents, scrims
val HyprMantle   = Color(0xFF0D1016)  // App surface
val HyprBase     = Color(0xFF12161E)  // Dialogs
val HyprSurface0 = Color(0xFF1B202A)
val HyprSurface1 = Color(0xFF272E3A)
val HyprSurface2 = Color(0xFF3A4352)

val HyprOverlay  = Color(0xFF7C8698)  // Inactive marks such as status dots; too dim for text

// Text
val HyprText     = Color(0xFFE9ECF2)  // Primary text
val HyprSubtext1 = Color(0xFFA8B0BF)  // Secondary text

// One accent. The other colors carry meaning and are not for decoration.
val HyprBlue     = Color(0xFF82A9F9)  // Accent
val HyprGreen    = Color(0xFF62CBA0)  // Connected, done
val HyprYellow   = Color(0xFFE5BE6C)  // Warning
val HyprPink     = Color(0xFFF2808A)  // Error, destructive

val HyprBlueContainer  = Color(0xFF17233C)
val HyprGreenContainer = Color(0xFF10271F)
val HyprPinkContainer  = Color(0xFF34151A)

// Glass: clear fills over the backdrop (see Glass.kt)
val HyprGlassRaised    = Color(0x1Fffffff)   // tracks and dividers on glass
val HyprGlassDeep      = Color(0x5907090D)   // recessed wells such as text fields
val HyprGlassBorder    = Color(0x29ffffff)
val HyprBackdropTop    = Color(0xFF10141C)
val HyprBackdropBottom = Color(0xFF07090D)
