package com.polar.pulsecoach.di

import android.content.Context
import com.polar.polarsensordatacollector.di.IoDispatcher
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.backup.BackupRepository
import com.polar.pulsecoach.body.PhotoStore
import com.polar.pulsecoach.data.PulseDatabase
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.heart.HrvRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object BackupModule {

    @Provides
    @Singleton
    fun provideBackupRepository(
        @ApplicationContext context: Context,
        db: PulseDatabase,
        auth: AuthRepository,
        hrv: HrvRepository,
        verity: VerityRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher
    ): BackupRepository = BackupRepository(context, db, auth, PhotoStore(context), hrv, verity, ioDispatcher)
}
