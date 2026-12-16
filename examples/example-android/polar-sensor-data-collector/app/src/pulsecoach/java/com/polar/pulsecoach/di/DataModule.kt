package com.polar.pulsecoach.di

import android.content.Context
import androidx.room.Room
import com.polar.polarsensordatacollector.di.IoDispatcher
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.body.BodyRepository
import com.polar.pulsecoach.body.PhotoStore
import com.polar.pulsecoach.data.PulseDatabase
import com.polar.pulsecoach.goals.GoalRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): PulseDatabase =
        Room.databaseBuilder(context, PulseDatabase::class.java, "pulse_coach.db")
            .addMigrations(*PulseDatabase.ALL_MIGRATIONS)
            .build()

    @Provides
    @Singleton
    fun provideBodyRepository(
        db: PulseDatabase,
        auth: AuthRepository,
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher
    ): BodyRepository = BodyRepository(db.bodyDao(), auth, PhotoStore(context), ioDispatcher)

    @Provides
    @Singleton
    fun provideGoalRepository(
        db: PulseDatabase,
        auth: AuthRepository,
        body: BodyRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher
    ): GoalRepository = GoalRepository(db.goalDao(), db.deviceDao(), auth, body, ioDispatcher)
}
