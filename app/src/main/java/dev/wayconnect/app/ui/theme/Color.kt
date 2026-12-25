package dev.wayconnect.app.ui.theme

import androidx.compose.ui.graphics.Color

// Graphite: near-black neutrals with a slight cool cast, darkest to lightest.
val WayCrust    = Color(0xFF07090D)  // Text on accents, scrims
val WayMantle   = Color(0xFF0D1016)  // App surface
val WayBase     = Color(0xFF12161E)  // Dialogs
val WaySurface0 = Color(0xFF1B202A)
val WaySurface1 = Color(0xFF272E3A)
val WaySurface2 = Color(0xFF3A4352)

val WayOverlay  = Color(0xFF7C8698)  // Inactive marks such as status dots; too dim for text

// Text
val WayText     = Color(0xFFE9ECF2)  // Primary text
val WaySubtext1 = Color(0xFFA8B0BF)  // Secondary text

// One accent. The other colors carry meaning and are not for decoration.
val WayBlue     = Color(0xFF82A9F9)  // Accent
val WayGreen    = Color(0xFF62CBA0)  // Connected, done
val WayYellow   = Color(0xFFE5BE6C)  // Warning
val WayPink     = Color(0xFFF2808A)  // Error, destructive

val WayBlueContainer  = Color(0xFF17233C)
val WayGreenContainer = Color(0xFF10271F)
val WayPinkContainer  = Color(0xFF34151A)

// Glass: clear fills over the backdrop (see Glass.kt)
val WayGlassRaised    = Color(0x1Fffffff)   // tracks and dividers on glass
val WayGlassDeep      = Color(0x5907090D)   // recessed wells such as text fields
val WayGlassBorder    = Color(0x29ffffff)
val WayBackdropTop    = Color(0xFF10141C)
val WayBackdropBottom = Color(0xFF07090D)
