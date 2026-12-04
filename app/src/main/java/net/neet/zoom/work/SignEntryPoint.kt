package net.neet.zoom.work

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import net.neet.zoom.core.auth.SignInRepository

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SignEntryPoint {
    fun signIn(): SignInRepository
}
