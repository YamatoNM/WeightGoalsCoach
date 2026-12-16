package com.polar.pulsecoach.di

import android.content.Context
import android.content.SharedPreferences
import com.polar.polarsensordatacollector.di.IoDispatcher
import com.polar.polarsensordatacollector.repository.PolarDeviceRepository
import com.polar.pulsecoach.account.AuthRepository
import com.polar.pulsecoach.account.KeyValueStore
import com.polar.pulsecoach.data.PulseDatabase
import com.polar.pulsecoach.device.BluetoothPermissions
import com.polar.pulsecoach.device.PolarVerityRepository
import com.polar.pulsecoach.device.VerityBackgroundRunner
import com.polar.pulsecoach.device.VerityRepository
import com.polar.pulsecoach.steps.PhoneStepsRepository
import com.polar.pulsecoach.steps.StepPermissions
import com.polar.pulsecoach.steps.StepsRepository
import com.polar.sdk.impl.BDBleApiImpl
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DeviceModule {

    /**
     * Uses the app's single PolarBleApi from PSDC's PolarBleSdkModule, and PSDC's
     * PolarDeviceRepository, which owns the SDK callback. Never create a second SDK instance.
     */
    @Provides
    @Singleton
    fun provideVerityRepository(
        api: BDBleApiImpl,
        psdc: PolarDeviceRepository,
        db: PulseDatabase,
        auth: AuthRepository,
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher
    ): VerityRepository = PolarVerityRepository(
        api = api,
        psdc = psdc,
        dao = db.deviceDao(),
        auth = auth,
        prefs = PlainPreferencesStore(context.getSharedPreferences("pulse_coach_device", Context.MODE_PRIVATE)),
        hasPermissions = { BluetoothPermissions.granted(context) },
        ioDispatcher = ioDispatcher
    )

    @Provides
    @Singleton
    fun provideStepsRepository(
        @ApplicationContext context: Context,
        db: PulseDatabase,
        auth: AuthRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher
    ): StepsRepository = PhoneStepsRepository(
        context = context,
        dao = db.stepsDao(),
        auth = auth,
        prefs = PlainPreferencesStore(context.getSharedPreferences("pulse_coach_steps", Context.MODE_PRIVATE)),
        hasPermission = { StepPermissions.granted(context) },
        ioDispatcher = ioDispatcher
    )

    @Provides
    @Singleton
    fun provideVerityBackgroundRunner(@ApplicationContext context: Context, verity: VerityRepository): VerityBackgroundRunner =
        VerityBackgroundRunner(context, verity)
}

/** Device ids and names per account; not secret, so plain preferences. */
private class PlainPreferencesStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}
