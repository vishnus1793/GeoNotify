package com.geonotify.attendance

import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.*
import com.google.android.gms.location.*
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.ConnectionResult

/** One lifecycle-owned subscription. Native providers run in parallel so Play Services failure cannot block fixes. */
class HybridLocation(context: Context, private val receive: (Location) -> Unit) {
    private val ctx = context.applicationContext
    private val lm = ctx.getSystemService(LocationManager::class.java)
    private var generation = 0
    private var native: LocationListener? = null
    private var client: FusedLocationProviderClient? = null
    private var callback: LocationCallback? = null
    private var lastElapsed = -1L
    fun enabled() = runCatching { lm.isLocationEnabled }.getOrDefault(false)
    companion object {
        fun valid(l: Location, maxAgeMs: Long = 20_000L): Boolean {
            val mock = if (Build.VERSION.SDK_INT >= 31) l.isMock else l.isFromMockProvider
            val age = SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos
            return !mock && l.hasAccuracy() && l.accuracy.isFinite() && l.accuracy > 0f &&
                l.latitude.isFinite() && l.longitude.isFinite() && l.latitude in -90.0..90.0 && l.longitude in -180.0..180.0 && age in 0..(maxAgeMs * 1_000_000L)
        }
    }
    fun start(interval: Long = 5000L, cached: Boolean = false): Boolean {
        stop()
        if (!enabled()) return false
        val token = generation
        fun deliver(l: Location) {
            if (token != generation || !valid(l) || l.elapsedRealtimeNanos <= lastElapsed) return
            lastElapsed = l.elapsedRealtimeNanos
            receive(l)
        }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) = deliver(location)
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        }
        native = listener
        var started = false
        val providers = listOf(LocationManager.GPS_PROVIDER, "fused", LocationManager.NETWORK_PROVIDER)
        for (provider in providers) {
            if (runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)) {
                if (runCatching { lm.requestLocationUpdates(provider, interval, 0f, listener, Looper.getMainLooper()) }.isSuccess) started = true
            }
        }
        if (runCatching { GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(ctx) == ConnectionResult.SUCCESS }.getOrDefault(false)) {
            runCatching {
                val c = LocationServices.getFusedLocationProviderClient(ctx)
                val cb = object : LocationCallback() {
                    override fun onLocationResult(result: LocationResult) { result.locations.forEach { deliver(it) } }
                }
                client = c; callback = cb
                val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, interval)
                    .setMinUpdateIntervalMillis(1000L).setWaitForAccurateLocation(true).setMaxUpdateAgeMillis(0L).build()
                c.requestLocationUpdates(request, cb, Looper.getMainLooper()).addOnSuccessListener {
                    if (token != generation) c.removeLocationUpdates(cb)
                }.addOnFailureListener { android.util.Log.w("GeoNotifyLocation", "Play Services request failed", it) }
                started = true
            }
        }
        if (cached) {
            val best = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                .filter { valid(it) }.minByOrNull { it.accuracy }
            // Post so caller has finished assigning its subscription state.
            if (best != null) Handler(Looper.getMainLooper()).post { deliver(best) }
        }
        return started
    }
    fun stop() {
        generation++; lastElapsed = -1L
        native?.let { runCatching { lm.removeUpdates(it) } }; native = null
        callback?.let { cb -> runCatching { client?.removeLocationUpdates(cb) } }
        callback = null; client = null
    }
}
