package com.mdm.agent.sync

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Tasks
import com.mdm.agent.admin.PolicyManager
import com.mdm.agent.kiosk.KioskActivity
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

object DeviceLocationTracker : LocationListener {
    private const val PREFS = "device_location"
    private const val REFRESH_INTERVAL_MS = 30 * 60 * 1000L
    private const val LOW_POWER_REFRESH_INTERVAL_MS = 60 * 60 * 1000L
    private const val REQUEST_TIMEOUT_MS = 20 * 1000L
    private const val BACKGROUND_REQUEST_TIMEOUT_MS = 10 * 1000L
    private const val FUSED_MAX_AGE_MS = 5 * 60 * 1000L
    private const val LAST_KNOWN_MAX_AGE_MS = 24 * 60 * 60 * 1000L
    private var applicationContext: Context? = null
    private val trackingLock = Any()
    private var continuousCallback: LocationCallback? = null

    fun startContinuousTracking(context: Context) {
        // Continuous background location listeners drain battery; periodic sync uses refreshPassiveOrDue.
        applicationContext = context.applicationContext
        stopContinuousTracking()
    }

    fun stopContinuousTracking() = synchronized(trackingLock) {
        val app = applicationContext
        val callback = continuousCallback
        if (app != null && callback != null) {
            LocationServices.getFusedLocationProviderClient(app).removeLocationUpdates(callback)
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("continuous_tracking", false).apply()
        }
        continuousCallback = null
    }

    fun metrics(context: Context): Map<String, Any?> {
        val app = context.applicationContext
        applicationContext = app
        return storedMetrics(app)
    }

    fun currentMetrics(context: Context): Map<String, Any?> {
        val app = context.applicationContext
        applicationContext = app
        return storedMetrics(app)
    }

    fun refreshPassiveOrDue(context: Context): Map<String, Any?> {
        val app = context.applicationContext
        applicationContext = app
        if (!hasPermission(app)) return storedMetrics(app)
        val manager = app.getSystemService(LocationManager::class.java)
        if (!manager.isLocationEnabled) return storedMetrics(app)

        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        bestLastKnown(manager)?.let { passive ->
            val currentTs = prefs.getLong("timestamp", 0L)
            if (passive.time > currentTs) save(passive)
        }

        val freshnessWindowMs = passiveRefreshWindowMs(app)
        val savedTs = prefs.getLong("timestamp", 0L)
        val lastRequestAt = prefs.getLong("last_request_at", 0L)
        if ((savedTs > 0L && now - savedTs < freshnessWindowMs) ||
            (lastRequestAt > 0L && now - lastRequestAt < freshnessWindowMs)
        ) {
            return storedMetrics(app)
        }

        prefs.edit().putLong("last_request_at", now).apply()
        val cancellation = CancellationTokenSource()
        val latch = CountDownLatch(1)
        val priority = if (isLowBatteryOrPowerSave(app)) {
            Priority.PRIORITY_LOW_POWER
        } else {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        }
        runCatching {
            val request = CurrentLocationRequest.Builder()
                .setPriority(priority)
                .setMaxUpdateAgeMillis(freshnessWindowMs)
                .setDurationMillis(BACKGROUND_REQUEST_TIMEOUT_MS)
                .build()
            LocationServices.getFusedLocationProviderClient(app)
                .getCurrentLocation(request, cancellation.token)
                .addOnSuccessListener(app.mainExecutor) { location ->
                    location?.let(::save)
                    latch.countDown()
                }
                .addOnFailureListener(app.mainExecutor) { error ->
                    Log.w("MDM-EU", "balanced location refresh failed: ${error.message}")
                    latch.countDown()
                }
            latch.await(BACKGROUND_REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        }.onFailure {
            Log.w("MDM-EU", "passive location refresh skipped: ${it.message}")
        }
        cancellation.cancel()
        return storedMetrics(app)
    }

    private fun isLowBatteryOrPowerSave(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java)
        if (pm?.isPowerSaveMode == true) return true
        val battery = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return false
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        if (charging || level < 0 || scale <= 0) return false
        return (level * 100 / scale) <= 20
    }

    private fun passiveRefreshWindowMs(context: Context): Long =
        if (isLowBatteryOrPowerSave(context)) LOW_POWER_REFRESH_INTERVAL_MS else REFRESH_INTERVAL_MS

    fun requestNow(context: Context): Map<String, Any?> {
        check(Looper.myLooper() != Looper.getMainLooper()) { "La ubicación no puede solicitarse desde el hilo principal" }
        val app = context.applicationContext
        applicationContext = app
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong("last_request_at", System.currentTimeMillis())
            .apply()
        try {
            PolicyManager(app).prepareAgentPermissions()
            check(hasPermission(app)) { "Falta el permiso de ubicación" }
            val manager = app.getSystemService(LocationManager::class.java)
            check(manager.isLocationEnabled) { "La ubicación de Android está desactivada" }
            val providers = enabledProviders(manager)
            val googleStatus = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(app)
            prefs.edit()
                .putString("providers", providers.joinToString(", "))
                .putInt("google_play_services_status", googleStatus)
                .putBoolean("foreground_session_started", false)
                .apply()

            val recentLocation = bestLastKnown(manager)?.takeIf {
                System.currentTimeMillis() - it.time <= FUSED_MAX_AGE_MS
            }
            val result = AtomicReference(recentLocation)
            val fusedError = AtomicReference<String>()
            val completed = CountDownLatch(1)
            if (recentLocation != null) completed.countDown()
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    if (result.compareAndSet(null, location)) completed.countDown()
                }
            }
            val cancellations = mutableListOf<CancellationSignal>()
            val fusedCancellation = CancellationTokenSource()
            val fusedClient = LocationServices.getFusedLocationProviderClient(app)
            val updates = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, FUSED_UPDATE_INTERVAL_MS)
                .setMinUpdateIntervalMillis(FUSED_MIN_UPDATE_INTERVAL_MS)
                .setMaxUpdates(FUSED_MAX_UPDATES)
                .setDurationMillis(REQUEST_TIMEOUT_MS)
                .build()
            ensureLocationSettings(app, prefs, updates)
            val fusedCallback = object : LocationCallback() {
                override fun onLocationResult(locationResult: LocationResult) {
                    locationResult.lastLocation?.let { location ->
                        if (result.compareAndSet(null, location)) completed.countDown()
                    }
                }
            }
            runCatching {
                val request = CurrentLocationRequest.Builder()
                    .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                    .setMaxUpdateAgeMillis(FUSED_MAX_AGE_MS)
                    .setDurationMillis(REQUEST_TIMEOUT_MS)
                    .build()
                fusedClient.getCurrentLocation(request, fusedCancellation.token)
                    .addOnSuccessListener(app.mainExecutor) { location ->
                        if (location != null && result.compareAndSet(null, location)) completed.countDown()
                    }
                    .addOnFailureListener(app.mainExecutor) { error ->
                        fusedError.set(error.message ?: error.javaClass.simpleName)
                    }
                fusedClient.requestLocationUpdates(updates, fusedCallback, Looper.getMainLooper())
                    .addOnFailureListener(app.mainExecutor) { error ->
                        fusedError.set(error.message ?: error.javaClass.simpleName)
                    }
            }.onFailure { error ->
                fusedError.set(error.message ?: error.javaClass.simpleName)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                providers.forEach { provider ->
                    val cancellation = CancellationSignal()
                    cancellations.add(cancellation)
                    manager.getCurrentLocation(provider, cancellation, app.mainExecutor) { location ->
                        if (location != null && result.compareAndSet(null, location)) completed.countDown()
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                providers.forEach { manager.requestSingleUpdate(it, listener, Looper.getMainLooper()) }
            }
            try {
                completed.await(REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            } finally {
                fusedCancellation.cancel()
                fusedClient.removeLocationUpdates(fusedCallback)
                cancellations.forEach(CancellationSignal::cancel)
                manager.removeUpdates(listener)
            }

            val location = result.get() ?: bestLastKnown(manager)?.takeIf {
                System.currentTimeMillis() - it.time <= LAST_KNOWN_MAX_AGE_MS
            }
            check(location != null) {
                val detail = fusedError.get()?.take(180)
                val diagnostics = buildList {
                    if (!hasBackgroundPermission(app)) add("permiso en segundo plano ausente")
                    if (googleStatus != 0) add("servicios de Google código $googleStatus")
                    if (providers.isEmpty()) add("ningún proveedor Android habilitado")
                    if (!detail.isNullOrBlank()) add("servicio fusionado: $detail")
                }
                if (diagnostics.isEmpty())
                    "No se recibió ubicación a tiempo. Activa Ubicación > Precisión de la ubicación de Google en el dispositivo."
                else "No se recibió ubicación a tiempo (${diagnostics.joinToString("; ")})"
            }
            save(location)
            return storedMetrics(app)
        } catch (error: Exception) {
            prefs.edit().putString("last_error", error.message ?: error.javaClass.simpleName).apply()
            throw error
        }
    }

    private fun storedMetrics(context: Context): Map<String, Any?> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val manager = context.getSystemService(LocationManager::class.java)
        return buildMap {
            put("location_permission_granted", hasPermission(context))
            put("location_background_permission_granted", hasBackgroundPermission(context))
            put("location_enabled", manager?.isLocationEnabled == true)
            put("location_last_request_timestamp", prefs.getLong("last_request_at", 0L).coerceAtLeast(0L))
            put("location_last_success_timestamp", prefs.getLong("last_success_at", 0L).coerceAtLeast(0L))
            put("location_last_error", prefs.getString("last_error", null)?.take(500))
            put("location_providers", prefs.getString("providers", null)?.take(255))
            put("location_strategy", "continuous_balanced_fused+on_sync_high_accuracy+android_fallback".take(100))
            put("location_google_play_services_status", prefs.getInt("google_play_services_status", -1))
            put("location_settings_status", prefs.getInt("settings_status", -1))
            put("location_foreground_session_started", prefs.getBoolean("foreground_session_started", false))
            put("location_continuous_tracking", prefs.getBoolean("continuous_tracking", false))
            if (prefs.contains("timestamp")) {
                val lat = prefs.getString("latitude", null)?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -90.0..90.0 }
                val lon = prefs.getString("longitude", null)?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -180.0..180.0 }
                val acc = prefs.getFloat("accuracy", 0f).toDouble().takeIf { it.isFinite() && it >= 0.0 }
                put("location_latitude", lat)
                put("location_longitude", lon)
                put("location_accuracy_meters", acc)
                put("location_provider", prefs.getString("provider", null)?.take(64))
                put("location_timestamp", prefs.getLong("timestamp", 0L).coerceAtLeast(0L))
            }
        }
    }

    override fun onLocationChanged(location: Location) = save(location)
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit
    @Deprecated("Kept for Android 9 compatibility")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    private fun save(location: Location) {
        val app = applicationContext ?: return
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("latitude", location.latitude.toString())
            .putString("longitude", location.longitude.toString())
            .putFloat("accuracy", location.accuracy)
            .putString("provider", location.provider)
            .putLong("timestamp", location.time)
            .putLong("last_success_at", System.currentTimeMillis())
            .remove("last_error")
            .apply()
    }

    private fun bestLastKnown(manager: LocationManager): Location? = manager.getProviders(true)
        .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
        .maxWithOrNull(compareBy<Location> { it.time }.thenBy { -it.accuracy })

    private fun enabledProviders(manager: LocationManager): List<String> =
        listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .filter { manager.allProviders.contains(it) && manager.isProviderEnabled(it) }

    private fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun hasBackgroundPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun ensureLocationSettings(context: Context, prefs: android.content.SharedPreferences, request: LocationRequest) {
        val settingsRequest = LocationSettingsRequest.Builder().addLocationRequest(request).setAlwaysShow(true).build()
        try {
            Tasks.await(LocationServices.getSettingsClient(context).checkLocationSettings(settingsRequest), SETTINGS_CHECK_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            prefs.edit().putInt("settings_status", 0).apply()
        } catch (error: Exception) {
            val cause = if (error is ExecutionException) error.cause ?: error else error
            val status = (cause as? ApiException)?.statusCode ?: -1
            prefs.edit().putInt("settings_status", status).apply()
            if (cause is ResolvableApiException) {
                val displayed = KioskActivity.requestLocationSettingsResolution(cause)
                error(if (displayed) {
                    "Android solicita activar la precisión de ubicación. Acepta el diálogo en el dispositivo y vuelve a intentarlo."
                } else {
                    "Activa Ubicación > Precisión de la ubicación de Google en los ajustes del dispositivo."
                })
            }
            Log.w("MDM-EU", "location settings check failed: ${cause.message}")
        }
    }

    private const val FUSED_UPDATE_INTERVAL_MS = 2_000L
    private const val FUSED_MIN_UPDATE_INTERVAL_MS = 1_000L
    private const val FUSED_MAX_UPDATES = 3
    private const val SETTINGS_CHECK_TIMEOUT_SECONDS = 5L
}
