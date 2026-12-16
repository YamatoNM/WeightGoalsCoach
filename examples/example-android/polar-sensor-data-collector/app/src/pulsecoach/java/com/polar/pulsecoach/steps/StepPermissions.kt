package com.polar.pulsecoach.steps

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

object StepPermissions {
    /** Physical activity, needed for the step counter on Android 10+. */
    val required: String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Manifest.permission.ACTIVITY_RECOGNITION else null

    fun granted(context: Context): Boolean =
        required == null || ContextCompat.checkSelfPermission(context, required) == PackageManager.PERMISSION_GRANTED
}
