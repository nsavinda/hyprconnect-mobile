package dev.wayconnect.app.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

// Fixed dark scheme — no dynamic color
private val WayColorScheme = darkColorScheme(
    primary              = WayBlue,
    onPrimary            = WayCrust,
    primaryContainer     = WayBlueContainer,
    onPrimaryContainer   = WayBlue,

    secondary            = WaySubtext1,
    onSecondary          = WayCrust,
    secondaryContainer   = WaySurface1,
    onSecondaryContainer = WayText,

    tertiary             = WayGreen,
    onTertiary           = WayCrust,
    tertiaryContainer    = WayGreenContainer,
    onTertiaryContainer  = WayGreen,

    error                = WayPink,
    onError              = WayCrust,
    errorContainer       = WayPinkContainer,
    onErrorContainer     = WayPink,

    background           = WayBase,
    onBackground         = WayText,

    surface              = WayMantle,
    onSurface            = WayText,
    surfaceVariant       = WaySurface0,
    onSurfaceVariant     = WaySubtext1,

    outline              = WaySurface2,
    outlineVariant       = WaySurface1,

    scrim                = WayCrust,
    inverseSurface       = WayText,
    inverseOnSurface     = WayBase,
    inversePrimary       = Color(0xFF3a5db5),
    surfaceTint          = WayBlue
)

private val WayShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small      = RoundedCornerShape(10.dp),
    medium     = RoundedCornerShape(14.dp),
    large      = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun WayConnectTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            // Transparent system bars so the gradient backdrop bleeds edge to edge.
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = Color.Transparent.toArgb()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
        }
    }

    MaterialTheme(
        colorScheme = WayColorScheme,
        shapes      = WayShapes,
        typography  = Typography,
        content     = content
    )
}
