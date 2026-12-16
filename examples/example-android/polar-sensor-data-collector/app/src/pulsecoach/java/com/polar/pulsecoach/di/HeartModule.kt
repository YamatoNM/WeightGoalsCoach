package com.polar.pulsecoach.di

import android.content.Context
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.KeyValueStore
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.heart.HeartSummarySource
import com.polar.pulsecoach.heart.HrvRepository
import com.polar.pulsecoach.heart.PrefsHrvRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object HeartModule {

    /** HRV check results per account, in plain preferences (no Room schema change). */
    @Provides
    @Singleton
    fun provideHrvRepository(@ApplicationContext context: Context, auth: AuthRepository): HrvRepository {
        val prefs = context.getSharedPreferences("pulse_coach_hrv", Context.MODE_PRIVATE)
        return PrefsHrvRepository(auth, object : KeyValueStore {
            override fun getString(key: String): String? = prefs.getString(key, null)
            override fun putString(key: String, value: String?) {
                prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
            }
        })
    }

    @Provides
    @Singleton
    fun provideHeartSummarySource(auth: AuthRepository, verity: VerityRepository, hrv: HrvRepository): HeartSummarySource =
        HeartSummarySource(auth, verity, hrv)
}
