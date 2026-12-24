package dev.hyprconnect.app.ui.pairing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import dev.hyprconnect.app.ui.components.VerificationCodeDisplay
import dev.hyprconnect.app.ui.theme.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairingScreen(
    deviceId: String,
    viewModel: PairingViewModel = hiltViewModel(),
    onNavigateBack: () -> Unit,
    onPairingSuccess: () -> Unit
) {
    val state by viewModel.state.collectAsState()

    LaunchedEffect(deviceId) { viewModel.start(deviceId) }
    LaunchedEffect(state) {
        if (state is PairingUiState.Paired) onPairingSuccess()
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Pair Device",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = HyprText
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = HyprSubtext1)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = HyprGlassDeep)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            when (val current = state) {
                PairingUiState.Connecting, PairingUiState.Paired -> {
                    CircularProgressIndicator(
                        color = HyprBlue,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(Modifier.height(20.dp))
                    Body("Connecting to $deviceId…")
                    Spacer(Modifier.height(32.dp))
                    SecondaryButton("Cancel", onClick = onNavigateBack)
                }

                is PairingUiState.Failed -> {
                    Title("Not paired", HyprPink)
                    Spacer(Modifier.height(12.dp))
                    Body(current.message)
                    Spacer(Modifier.height(32.dp))
                    PrimaryButton("Try again") { viewModel.retry(deviceId) }
                    Spacer(Modifier.height(8.dp))
                    SecondaryButton("Back", onClick = onNavigateBack)
                }

                is PairingUiState.Compare -> {
                    Title(if (current.confirmed) "Confirm on the desktop" else "Compare the codes")
                    Spacer(Modifier.height(12.dp))
                    Body(
                        if (current.confirmed) {
                            "Choose “Codes match” in HyprConnect on $deviceId, or run: hyprconnect pair"
                        } else {
                            "$deviceId must show exactly this code. If it differs, do not continue."
                        }
                    )
                    Spacer(Modifier.height(32.dp))
                    VerificationCodeDisplay(code = current.code)
                    Spacer(Modifier.height(32.dp))
                    if (current.confirmed) {
                        CircularProgressIndicator(
                            color = HyprBlue,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.height(24.dp))
                        SecondaryButton("Cancel", onClick = onNavigateBack)
                    } else {
                        PrimaryButton("Codes match", onClick = viewModel::confirmMatch)
                        Spacer(Modifier.height(8.dp))
                        SecondaryButton("Codes are different", onClick = viewModel::rejectMismatch)
                    }
                }
            }
        }
    }
}

@Composable
private fun Title(text: String, color: Color = HyprText) = Text(
    text,
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Bold,
    fontSize = 20.sp,
    color = color,
    textAlign = TextAlign.Center
)

@Composable
private fun Body(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyMedium,
    color = HyprSubtext1,
    textAlign = TextAlign.Center
)

@Composable
private fun PrimaryButton(label: String, onClick: () -> Unit) = Button(
    onClick = onClick,
    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    shape = RoundedCornerShape(12.dp),
    colors = ButtonDefaults.buttonColors(containerColor = HyprBlue, contentColor = HyprCrust)
) {
    Text(label, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
}

@Composable
private fun SecondaryButton(label: String, onClick: () -> Unit) = OutlinedButton(
    onClick = onClick,
    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    shape = RoundedCornerShape(12.dp),
    colors = ButtonDefaults.outlinedButtonColors(contentColor = HyprSubtext1),
    border = BorderStroke(1.dp, HyprSurface2)
) {
    Text(label, fontFamily = FontFamily.Monospace)
}
