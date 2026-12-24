package dev.hyprconnect.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.hyprconnect.app.ui.theme.*

/** The 6-digit code in two equal halves, grouped like on the desktop. */
@Composable
fun VerificationCodeDisplay(
    code: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 360.dp)
            // Read digit by digit rather than as two numbers.
            .clearAndSetSemantics { contentDescription = "Code " + code.toList().joinToString(" ") },
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        code.chunked(3).forEach { part ->
            Text(
                text = part,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(HyprGlass)
                    .border(BorderStroke(0.5.dp, HyprGlassBorder), RoundedCornerShape(12.dp))
                    .padding(vertical = 16.dp),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 36.sp,
                letterSpacing = 4.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                color = HyprText
            )
        }
    }
}
