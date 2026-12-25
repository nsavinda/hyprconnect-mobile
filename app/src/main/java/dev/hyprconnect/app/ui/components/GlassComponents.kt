package dev.hyprconnect.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.hyprconnect.app.ui.theme.*

/**
 * Screen frame with the backdrop and a frosted top bar. Content fills the
 * whole screen: lists should use the given padding as contentPadding (see
 * [listPadding]) so that they scroll under the bar.
 *
 * @param behindDialog blurs the screen while a dialog is open on top of it
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassScaffold(
    title: String,
    subtitle: String? = null,
    onNavigateBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    floatingButton: @Composable (FrostSource) -> Unit = {},
    behindDialog: Boolean = false,
    content: @Composable BoxScope.(PaddingValues) -> Unit
) {
    val frost = rememberFrostSource()
    Scaffold(
        modifier = if (behindDialog) Modifier.blur(18.dp) else Modifier,
        containerColor = Color.Transparent,
        // Includes the keyboard, so text fields stay visible above it.
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                modifier = Modifier.frosted(frost, RectangleShape, edge = TopBarEdge),
                title = {
                    Column {
                        Text(
                            title,
                            modifier = Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleLarge,
                            color = HyprText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (subtitle != null) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = HyprSubtext1,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (onNavigateBack != null) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = HyprText)
                        }
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
            )
        },
        floatingActionButton = { floatingButton(frost) }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .frostSource(frost)
                .glassBackdrop()
        ) {
            content(padding)
        }
    }
}

/** Scaffold padding plus the usual margins, for use as contentPadding. */
@Composable
fun PaddingValues.listPadding(extraBottom: Dp = 0.dp) = PaddingValues(
    start = 16.dp,
    end = 16.dp,
    top = calculateTopPadding() + 18.dp,
    bottom = calculateBottomPadding() + 18.dp + extraBottom
)

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: Shape = GlassShape,
    tint: Color = Color.White,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier
            .glass(shape, tint)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
        content = content
    )
}

/** Icon on a small tinted pane. */
@Composable
fun GlassIcon(
    icon: ImageVector,
    accent: Color = HyprBlue,
    size: Dp = 44.dp,
    contentDescription: String? = null
) {
    Box(
        Modifier.size(size).glass(RoundedCornerShape(size * 0.3f), accent),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription, Modifier.size(size * 0.5f), tint = accent)
    }
}

/** [solid] is for the one main action of a screen; others are tinted glass. */
@Composable
fun GlassButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = HyprBlue,
    solid: Boolean = false,
    enabled: Boolean = true
) {
    Box(
        modifier
            .heightIn(min = 50.dp)
            .then(
                if (solid) {
                    Modifier
                        .clip(GlassShapeSmall)
                        .background(accent)
                        .border(1.dp, HyprGlassBorder, GlassShapeSmall)
                } else {
                    Modifier.glass(GlassShapeSmall, accent)
                }
            )
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = (if (solid) HyprCrust else accent).copy(alpha = if (enabled) 1f else 0.5f)
        )
    }
}

/** Floating pill that frosts whatever scrolls under it. */
@Composable
fun GlassFloatingButton(
    frost: FrostSource,
    icon: ImageVector,
    label: String,
    accent: Color,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .frosted(frost, CircleShape, accent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = accent)
        Text(label, style = MaterialTheme.typography.labelLarge, color = HyprText)
    }
}

/** Confirmation for something that cannot be undone. */
@Composable
fun GlassConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .clip(RoundedCornerShape(28.dp))
                .background(HyprBase.copy(alpha = 0.88f))
                .glass(RoundedCornerShape(28.dp))
                .padding(24.dp)
        ) {
            Text(
                title,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                color = HyprText
            )
            Spacer(Modifier.height(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = HyprSubtext1)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton("Cancel", onDismiss, Modifier.weight(1f), accent = HyprSubtext1)
                GlassButton(confirmLabel, onConfirm, Modifier.weight(1f), accent = HyprPink)
            }
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = HyprSubtext1
    )
}

@Composable
fun GlassDivider() = HorizontalDivider(
    modifier = Modifier.padding(horizontal = 16.dp),
    thickness = 1.dp,
    color = HyprGlassRaised
)

@Composable
fun GlassProgressBar(progress: Float, accent: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CircleShape)
            .background(HyprGlassRaised)
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(CircleShape)
                .background(accent)
        )
    }
}

/** A row with a thin slider, to be placed on a [GlassCard]. */
@Composable
fun GlassSlider(
    title: String,
    icon: ImageVector,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit
) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), tint = HyprSubtext1)
            Spacer(Modifier.width(12.dp))
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = HyprText)
            Text("${(value * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium, color = HyprSubtext1)
        }
        ThinSlider(title, value, onValueChange, onValueChangeFinished)
    }
}

/** A slim slider from 0 to 1. [description] is read out by screen readers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThinSlider(
    description: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.semantics { contentDescription = description },
        onValueChangeFinished = onValueChangeFinished,
        thumb = {
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(HyprText)
                    .border(5.dp, HyprBlue, CircleShape)
            )
        },
        track = { GlassProgressBar(it.value, HyprBlue) }
    )
}

/** Centered icon and message for screens with nothing to show. */
@Composable
fun GlassEmptyState(icon: ImageVector, title: String, hint: String, modifier: Modifier = Modifier) {
    Column(
        modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        GlassIcon(icon, accent = HyprSubtext1, size = 72.dp)
        Spacer(Modifier.height(20.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = HyprText
        )
        Spacer(Modifier.height(6.dp))
        Text(
            hint,
            style = MaterialTheme.typography.bodyMedium,
            color = HyprSubtext1,
            textAlign = TextAlign.Center
        )
    }
}
