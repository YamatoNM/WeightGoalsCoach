package com.polar.pulsecoach.di

import android.content.Context
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.KeyValueStore
import com.polar.pulsecoach.body.BodyRepository
import com.polar.pulsecoach.heart.HrvRepository
import com.polar.pulsecoach.reminders.ReminderRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object ReminderModule {

    @Provides
    @Singleton
    fun provideReminderRepository(
        @ApplicationContext context: Context,
        auth: AuthRepository,
        body: BodyRepository,
        hrv: HrvRepository
    ): ReminderRepository {
        val prefs = context.getSharedPreferences("pulse_coach_reminders", Context.MODE_PRIVATE)
        val store = object : KeyValueStore {
            override fun getString(key: String): String? = prefs.getString(key, null)
            override fun putString(key: String, value: String?) {
                prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
            }
        }
        return ReminderRepository(context, auth, store, body, hrv, CoroutineScope(SupervisorJob() + Dispatchers.Default))
    }
}
