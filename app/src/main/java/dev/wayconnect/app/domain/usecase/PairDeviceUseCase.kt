package dev.wayconnect.app.domain.usecase

import dev.wayconnect.app.domain.model.Device
import dev.wayconnect.app.domain.repository.DeviceRepository
import dev.wayconnect.app.domain.repository.PairingSession
import javax.inject.Inject

class PairDeviceUseCase @Inject constructor(
    private val deviceRepository: DeviceRepository
) {
    suspend operator fun invoke(device: Device): PairingSession = deviceRepository.startPairing(device)
}
