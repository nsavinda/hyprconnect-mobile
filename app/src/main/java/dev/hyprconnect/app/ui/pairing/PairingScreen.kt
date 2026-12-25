package dev.hyprconnect.app.ui.pairing

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import dev.hyprconnect.app.ui.components.*
import dev.hyprconnect.app.ui.theme.*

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

    GlassScaffold(title = "Pair device", onNavigateBack = onNavigateBack) { padding ->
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
                    Spacer(Modifier.height(12.dp))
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
                        Spacer(Modifier.height(12.dp))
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
    style = MaterialTheme.typography.headlineSmall,
    color = color,
    textAlign = TextAlign.Center
)

@Composable
private fun Body(text: String) = Text(
    text,
    style = MaterialTheme.typography.bodyLarge,
    color = HyprSubtext1,
    textAlign = TextAlign.Center
)

@Composable
private fun PrimaryButton(label: String, onClick: () -> Unit) =
    GlassButton(label, onClick, Modifier.fillMaxWidth(), solid = true)

@Composable
private fun SecondaryButton(label: String, onClick: () -> Unit) =
    GlassButton(label, onClick, Modifier.fillMaxWidth(), accent = HyprSubtext1)
