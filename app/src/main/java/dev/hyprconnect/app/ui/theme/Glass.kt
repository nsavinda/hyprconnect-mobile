package dev.hyprconnect.app.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

val GlassShape = RoundedCornerShape(20.dp)
val GlassShapeSmall = RoundedCornerShape(14.dp)

private class Glow(val color: Color, val x: Float, val y: Float, val radius: Float)

// One cool light from the top right and its weak reflection at the bottom left.
private val Glows = listOf(
    Glow(Color(0xFF3F6FD0), x = 0.95f, y = 0.02f, radius = 1.25f),
    Glow(Color(0xFF2C4F86), x = -0.05f, y = 0.80f, radius = 1.05f),
)

/**
 * The dark, softly lit background that glass surfaces let through. Painted once
 * into a small image: full-screen gradients are too slow to repeat every frame.
 */
fun Modifier.glassBackdrop(): Modifier = drawWithCache {
    val small = Size(ceil(size.width / 8).coerceAtLeast(1f), ceil(size.height / 8).coerceAtLeast(1f))
    val image = ImageBitmap(small.width.toInt(), small.height.toInt(), hasAlpha = false)
    CanvasDrawScope().draw(this, layoutDirection, Canvas(image), small) {
        drawRect(Brush.verticalGradient(listOf(HyprBackdropTop, HyprBackdropBottom)))
        Glows.forEach { glow ->
            drawRect(
                Brush.radialGradient(
                    0f to glow.color.copy(alpha = 0.40f),
                    0.5f to glow.color.copy(alpha = 0.13f),
                    1f to glow.color.copy(alpha = 0f),
                    center = Offset(small.width * glow.x, small.height * glow.y),
                    radius = small.width * glow.radius
                )
            )
        }
    }
    val screen = IntSize(ceil(size.width).toInt(), ceil(size.height).toInt())
    onDrawBehind { drawImage(image, dstSize = screen) }
}

/**
 * A pane of glass: a clear fill and an edge that catches light from the top
 * left. Give it a [tint] to mark state, e.g. a connected device.
 *
 * The backdrop is soft already, so panes on it need no blur of their own.
 * Use [frosted] for surfaces that content scrolls under.
 */
fun Modifier.glass(shape: Shape = GlassShape, tint: Color = Color.White, edge: Brush = glassEdge(tint)): Modifier {
    val accent = tint != Color.White
    return clip(shape)
        .background(
            Brush.linearGradient(
                listOf(tint.copy(alpha = if (accent) 0.17f else 0.09f), tint.copy(alpha = if (accent) 0.07f else 0.04f))
            )
        )
        .border(1.dp, edge, shape)
}

private fun glassEdge(tint: Color): Brush = Brush.linearGradient(
    listOf(
        tint.copy(alpha = if (tint != Color.White) 0.42f else 0.24f),
        tint.copy(alpha = 0.06f),
        tint.copy(alpha = 0.12f)
    )
)

/** For bars attached to the top of the screen: only the lower edge shows. */
val TopBarEdge: Brush = Brush.verticalGradient(0.97f to Color.Transparent, 1f to Color.White.copy(alpha = 0.14f))

/** Screen content recorded so that [frosted] surfaces can blur it. */
class FrostSource internal constructor(internal val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberFrostSource(): FrostSource {
    val layer = rememberGraphicsLayer()
    return remember(layer) {
        // Keep the result as an image: it is drawn several times per frame.
        layer.compositingStrategy = CompositingStrategy.Offscreen
        FrostSource(layer)
    }
}

fun Modifier.frostSource(source: FrostSource): Modifier = this
    .onGloballyPositioned { source.origin = it.positionInRoot() }
    .drawWithContent {
        source.layer.record { this@drawWithContent.drawContent() }
        drawLayer(source.layer)
    }

// Blurring a smaller copy looks the same and costs a fraction.
private const val BlurScale = 4f

/** Frosted glass: blurs the part of [source] that lies behind it. */
@Composable
fun Modifier.frosted(
    source: FrostSource,
    shape: Shape,
    tint: Color = Color.White,
    edge: Brush = glassEdge(tint)
): Modifier {
    val blurred = rememberGraphicsLayer()
    val radius = with(LocalDensity.current) { 22.dp.toPx() }
    val effect = remember(radius) { BlurEffect(radius / BlurScale, radius / BlurScale, TileMode.Clamp) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    return this
        .onGloballyPositioned { origin = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                blurred.renderEffect = effect
                // Blur fades out at the edges of what it is given, so give it a
                // margin; otherwise sharp content would show along our edges.
                val margin = radius * 2
                val blurSize = IntSize(
                    ((size.width + margin * 2) / BlurScale).toInt(),
                    ((size.height + margin * 2) / BlurScale).toInt()
                )
                blurred.record(size = blurSize) {
                    scale(1f / BlurScale, Offset.Zero) {
                        translate(source.origin.x - origin.x + margin, source.origin.y - origin.y + margin) {
                            // Nothing lies beyond the screen edge. A slightly enlarged copy
                            // underneath fills that margin, or the blur would darken there.
                            val content = source.layer.size
                            scale(1f + margin * 2 / content.width, Offset(content.width / 2f, content.height / 2f)) {
                                drawLayer(source.layer)
                            }
                            drawLayer(source.layer)
                        }
                    }
                }
                translate(-margin, -margin) {
                    scale(BlurScale, Offset.Zero) { drawLayer(blurred) }
                }
                drawRect(HyprCrust.copy(alpha = 0.45f))
            } else {
                // Android cannot blur before version 12.
                drawRect(HyprMantle.copy(alpha = 0.95f))
            }
        }
        .glass(shape, tint, edge)
}
