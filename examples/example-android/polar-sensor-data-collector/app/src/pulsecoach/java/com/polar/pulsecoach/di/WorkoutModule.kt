package com.polar.pulsecoach.di

import com.polar.polarsensordatacollector.di.IoDispatcher
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.data.PulseDatabase
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.sessions.WorkoutRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object WorkoutModule {

    @Provides
    @Singleton
    fun provideWorkoutRepository(
        db: PulseDatabase,
        verity: VerityRepository,
        auth: AuthRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher
    ): WorkoutRepository = WorkoutRepository(db.workoutDao(), verity, auth, ioDispatcher)
}
