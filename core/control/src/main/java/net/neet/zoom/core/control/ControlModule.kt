package net.neet.zoom.core.control

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ControlModule {
    @Binds
    @Singleton
    abstract fun cloud(impl: CloudControlImpl): CloudControl
}
