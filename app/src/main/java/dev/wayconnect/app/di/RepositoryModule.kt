package dev.wayconnect.app.di

import dev.wayconnect.app.data.repository.DeviceRepositoryImpl
import dev.wayconnect.app.data.repository.SettingsRepositoryImpl
import dev.wayconnect.app.domain.repository.DeviceRepository
import dev.wayconnect.app.domain.repository.SettingsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindDeviceRepository(
        deviceRepositoryImpl: DeviceRepositoryImpl
    ): DeviceRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(
        settingsRepositoryImpl: SettingsRepositoryImpl
    ): SettingsRepository
}
