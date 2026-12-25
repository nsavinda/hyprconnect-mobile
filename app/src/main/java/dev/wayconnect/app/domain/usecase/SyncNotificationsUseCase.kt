package dev.wayconnect.app.domain.usecase

import dev.wayconnect.app.domain.repository.SettingsRepository
import javax.inject.Inject

class SyncNotificationsUseCase @Inject constructor(
    private val settingsRepository: SettingsRepository
) {
    suspend fun setEnabled(enabled: Boolean) {
        settingsRepository.setNotificationSync(enabled)
    }
}
