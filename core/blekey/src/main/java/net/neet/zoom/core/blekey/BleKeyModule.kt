package net.neet.zoom.core.blekey

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BleKeyModule {
    @Binds
    @Singleton
    abstract fun gateway(impl: AndroidBleKeyGateway): BleKeyGateway
}
