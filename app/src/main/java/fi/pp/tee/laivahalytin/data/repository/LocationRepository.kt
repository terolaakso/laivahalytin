package fi.pp.tee.laivahalytin.data.repository

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ActivityCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import fi.pp.tee.laivahalytin.data.database.AppSettingsDao
import fi.pp.tee.laivahalytin.data.database.NearbyShipDao
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

class LocationRepository(
    private val context: Context,
    private val appSettingsDao: AppSettingsDao,
    private val nearbyShipDao: NearbyShipDao,
    private val shipRepository: ShipRepository
) {
    companion object {
        private const val TAG = "LocationRepository"
        private const val SHIP_REFETCH_INTERVAL_MILLIS = 1 * 60 * 1000L // 1 minute
        private const val SHIP_USEFULNESS_THRESHOLD_MILLIS = 15 * 60 * 1000L // 15 minutes
        private const val GPS_FRESHNESS_FOREGROUND_MILLIS = 5 * 60 * 1000L // 5 minutes
        private const val GPS_FRESHNESS_BACKGROUND_MILLIS = 60 * 60 * 1000L // 60 minutes
        private const val GPS_FIX_TIMEOUT_FOREGROUND_MILLIS = 30 * 1000L
        // Background runs inside an alarm receiver's goAsync() window, which the system cuts
        // off after roughly ten seconds — including the API calls that follow. On timeout the
        // cached satellite fix is used, which background alerts prefer over a network fix
        // anyway, so waiting longer buys little.
        private const val GPS_FIX_TIMEOUT_BACKGROUND_MILLIS = 8 * 1000L
        const val GPS_ACCURACY_THRESHOLD_METERS = 500f // reject fixes worse than 500m
        const val CACHED_LOCATION_MAX_AGE_MILLIS = 24 * 60 * 60 * 1000L // 24 hours
        // In the foreground a network fix may win over a cached satellite fix older than this;
        // background alerts keep trusting the cache for its whole lifetime.
        const val CACHE_PREFERRED_OVER_NETWORK_FOREGROUND_MILLIS = 60 * 60 * 1000L
        // Keys deliberately differ from the old cached_* ones: entries written by earlier
        // versions may hold a network-derived position and must not pass as a satellite fix.
        private const val KEY_CACHED_LAT = "gps_lat"
        private const val KEY_CACHED_LON = "gps_lon"
        private const val KEY_CACHED_TIME = "gps_time"

        fun isUsableFix(ageMillis: Long, accuracyMeters: Float, maxAgeMillis: Long): Boolean =
            ageMillis <= maxAgeMillis && accuracyMeters <= GPS_ACCURACY_THRESHOLD_METERS

        /**
         * Measured from our own last fetch, never from the ship's AIS timestamp: a moored ship
         * reports every few minutes, so by that clock even a just-fetched position is stale.
         * As each fetch writes to nearby_ships, which re-triggers the Nearby tab's location
         * lookup, that would loop as fast as the API answers. A fetch time in the future
         * (device clock moved back) counts as expired.
         */
        fun shouldRefetchShip(lastFetchMillis: Long, nowMillis: Long): Boolean =
            nowMillis - lastFetchMillis !in 0..SHIP_REFETCH_INTERVAL_MILLIS

        fun preferCachedOverNetwork(cachedAgeMillis: Long, background: Boolean): Boolean {
            val limit = if (background) {
                CACHED_LOCATION_MAX_AGE_MILLIS
            } else {
                CACHE_PREFERRED_OVER_NETWORK_FOREGROUND_MILLIS
            }
            return cachedAgeMillis <= limit
        }
    }

    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    private val locationManager: LocationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val locationPrefs: SharedPreferences =
        context.getSharedPreferences("gps_cache", Context.MODE_PRIVATE)

    private class CachedFix(val latitude: Double, val longitude: Double, val ageMillis: Long)

    /**
     * Get the current location based on app settings.
     * Returns ship location if ship-as-location mode is enabled, otherwise GPS location.
     *
     * @param background true for alarm-driven checks: relaxed freshness, shorter GPS wait,
     *        and the cached satellite fix is preferred over network positioning for its
     *        whole lifetime
     * @return Pair of (latitude, longitude) or null if location unavailable
     */
    suspend fun getCurrentLocation(background: Boolean = false): Pair<Double, Double>? {
        val appSettings = appSettingsDao.getAppSettings()

        if (appSettings?.useShipAsLocation == true && appSettings.selectedShipMmsi != null) {
            val mmsi = appSettings.selectedShipMmsi
            Log.d(TAG, "Ship location mode enabled for MMSI: $mmsi")

            val shipLocation = getShipLocation(mmsi)
            if (shipLocation != null) {
                Log.d(TAG, "Using ship location: ${shipLocation.first}, ${shipLocation.second}")
                return shipLocation
            }
            Log.w(TAG, "Failed to get ship location, falling back to GPS with strict freshness")
            return getGpsLocation(background = false)
        }

        Log.d(TAG, "Using GPS location (background: $background)")
        return getGpsLocation(background)
    }

    /**
     * Get the location of a specific ship by MMSI.
     */
    private suspend fun getShipLocation(mmsi: Long): Pair<Double, Double>? {
        val ship = nearbyShipDao.getNearbyShip(mmsi)
        if (ship == null) {
            Log.w(TAG, "Ship with MMSI $mmsi not found in database, fetching from API")
            return refreshAndGetShipLocation(mmsi)
        }

        val now = System.currentTimeMillis()
        val ageMillis = now - ship.lastUpdated.time

        if (shouldRefetchShip(ship.lastSeenTime.time, now)) {
            Log.d(
                TAG,
                "Ship $mmsi last fetched ${(now - ship.lastSeenTime.time) / 1000}s ago (AIS report ${ageMillis / 1000}s old), refreshing"
            )
            val refreshedLocation = refreshAndGetShipLocation(mmsi)
            if (refreshedLocation != null) {
                return refreshedLocation
            }
            if (ageMillis < SHIP_USEFULNESS_THRESHOLD_MILLIS) {
                Log.w(TAG, "Ship location refresh for MMSI $mmsi failed, but previous location is new enough and will be used")
                return Pair(ship.latitude, ship.longitude)
            }
            Log.w(TAG, "Location for MMSI $mmsi cannot be determined")
            return null
        }

        Log.d(TAG, "Using cached ship location for MMSI $mmsi: ${ship.latitude}, ${ship.longitude}")
        return Pair(ship.latitude, ship.longitude)
    }

    /**
     * Fetch fresh ship location from API and return coordinates.
     */
    private suspend fun refreshAndGetShipLocation(mmsi: Long): Pair<Double, Double>? {
        Log.d(TAG, "Fetching fresh location for ship MMSI $mmsi from API")

        return try {
            val refreshResult = shipRepository.refreshShipLocationByMmsi(mmsi)

            if (refreshResult.isSuccess) {
                val refreshedShip = refreshResult.getOrNull()
                if (refreshedShip != null) {
                    Log.d(TAG, "Fresh ship location obtained: ${refreshedShip.latitude}, ${refreshedShip.longitude}")
                    Pair(refreshedShip.latitude, refreshedShip.longitude)
                } else {
                    Log.w(TAG, "Ship $mmsi not found from API")
                    null
                }
            } else {
                Log.w(TAG, "API refresh failed for ship $mmsi: ${refreshResult.exceptionOrNull()?.message}")
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception fetching ship location: ${e.message}", e)
            null
        }
    }

    /**
     * Resolve the device position, trusting satellite fixes only.
     *
     * The fused provider's accuracy field cannot tell a satellite fix from a Wi-Fi/cell one:
     * network fixes have been observed labelled 100 m while kilometres off (no Wi-Fi in the
     * archipelago, so they are cell-tower guesses), and once accepted they poisoned the cache.
     *
     * Order of preference:
     * 1. Last GPS-provider fix from any app, if fresh
     * 2. A fresh GPS-provider fix requested here
     * 3. Cached satellite fix, while [preferCachedOverNetwork] holds
     * 4. Fused/network fix as a last resort — never cached
     * 5. Cached satellite fix past the preferred window, better than nothing
     */
    private suspend fun getGpsLocation(background: Boolean): Pair<Double, Double>? {
        if (!hasLocationPermission()) {
            Log.w(TAG, "GPS location permission not granted")
            return null
        }

        val freshnessThreshold = if (background) {
            GPS_FRESHNESS_BACKGROUND_MILLIS
        } else {
            GPS_FRESHNESS_FOREGROUND_MILLIS
        }
        val fixTimeout = if (background) {
            GPS_FIX_TIMEOUT_BACKGROUND_MILLIS
        } else {
            GPS_FIX_TIMEOUT_FOREGROUND_MILLIS
        }

        if (hasFineLocationPermission()) {
            val lastGps = getLastGpsFix()
            if (lastGps != null) {
                val usable = isUsableFix(ageMillis(lastGps), accuracyOf(lastGps), freshnessThreshold)
                Log.d(TAG, "Last GPS fix: ${describe(lastGps)}, usable=$usable")
                if (usable) {
                    cacheSatelliteFix(lastGps)
                    return use("GPS_LAST", lastGps.latitude, lastGps.longitude)
                }
            } else {
                Log.d(TAG, "No last GPS fix available")
            }

            Log.d(TAG, "Requesting GPS fix (timeout ${fixTimeout / 1000}s)")
            val activeGps = requestGpsFix(fixTimeout)
            if (activeGps != null) {
                val usable = isUsableFix(0, accuracyOf(activeGps), freshnessThreshold)
                Log.d(TAG, "Fresh GPS fix: ${describe(activeGps)}, usable=$usable")
                if (usable) {
                    cacheSatelliteFix(activeGps)
                    return use("GPS_ACTIVE", activeGps.latitude, activeGps.longitude)
                }
            } else {
                Log.w(TAG, "No GPS fix within ${fixTimeout / 1000}s")
            }
        } else {
            Log.w(TAG, "Precise location not granted, GPS provider unavailable")
        }

        val cached = getCachedSatelliteFix()
        if (cached != null && preferCachedOverNetwork(cached.ageMillis, background)) {
            return use("CACHE", cached.latitude, cached.longitude)
        }

        val network = getNetworkLocation(freshnessThreshold)
        if (network != null) {
            Log.w(TAG, "Falling back to non-satellite fix (not cached): ${describe(network)}")
            return use("NETWORK", network.latitude, network.longitude)
        }

        if (cached != null) {
            return use("CACHE_STALE", cached.latitude, cached.longitude)
        }

        Log.w(TAG, "Location cannot be determined")
        return null
    }

    @SuppressLint("MissingPermission")
    private fun getLastGpsFix(): Location? = try {
        locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
    } catch (e: Exception) {
        Log.w(TAG, "Last GPS fix unavailable: ${e.message}")
        null
    }

    /**
     * Wait for a single fix from the GPS provider, or null on timeout / provider disabled.
     */
    @SuppressLint("MissingPermission")
    private suspend fun requestGpsFix(timeoutMillis: Long): Location? {
        val enabled = try {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        } catch (e: Exception) {
            false
        }
        if (!enabled) {
            Log.w(TAG, "GPS provider disabled")
            return null
        }

        return withTimeoutOrNull(timeoutMillis) {
            suspendCancellableCoroutine { continuation ->
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        locationManager.removeUpdates(this)
                        if (continuation.isActive) continuation.resume(location)
                    }

                    override fun onProviderDisabled(provider: String) {
                        locationManager.removeUpdates(this)
                        if (continuation.isActive) continuation.resume(null)
                    }

                    override fun onProviderEnabled(provider: String) {}

                    // Abstract on API < 30, so it must be implemented despite deprecation
                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                }

                try {
                    locationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER, 0L, 0f, listener, Looper.getMainLooper()
                    )
                    continuation.invokeOnCancellation { locationManager.removeUpdates(listener) }
                } catch (e: Exception) {
                    Log.e(TAG, "GPS request failed: ${e.message}")
                    if (continuation.isActive) continuation.resume(null)
                }
            }
        }
    }

    /**
     * Fused-provider position (Wi-Fi/cell when GPS is unavailable). Accuracy-filtered, but
     * its accuracy claim is not to be trusted beyond that — callers must never cache it.
     */
    @SuppressLint("MissingPermission")
    private suspend fun getNetworkLocation(freshnessThreshold: Long): Location? {
        try {
            val last = fusedLocationClient.lastLocation.await()
            if (last != null && isUsableFix(ageMillis(last), accuracyOf(last), freshnessThreshold)) {
                return last
            }

            val fresh = fusedLocationClient.getCurrentLocation(
                Priority.PRIORITY_BALANCED_POWER_ACCURACY,
                CancellationTokenSource().token
            ).await()
            if (fresh != null && isUsableFix(0, accuracyOf(fresh), freshnessThreshold)) {
                return fresh
            }

            Log.w(
                TAG,
                "No usable fused fix: last=${last?.let { describe(it) }}, fresh=${fresh?.let { describe(it) }}"
            )
        } catch (e: Exception) {
            Log.e(TAG, "Exception getting fused location: ${e.message}", e)
        }
        return null
    }

    private fun cacheSatelliteFix(location: Location) {
        val fixTimeMillis = System.currentTimeMillis() - ageMillis(location)
        locationPrefs.edit()
            .putLong(KEY_CACHED_LAT, location.latitude.toRawBits())
            .putLong(KEY_CACHED_LON, location.longitude.toRawBits())
            .putLong(KEY_CACHED_TIME, fixTimeMillis)
            .apply()
    }

    private fun getCachedSatelliteFix(): CachedFix? {
        val latBits = locationPrefs.getLong(KEY_CACHED_LAT, Long.MIN_VALUE)
        val lonBits = locationPrefs.getLong(KEY_CACHED_LON, Long.MIN_VALUE)
        val time = locationPrefs.getLong(KEY_CACHED_TIME, 0L)

        if (latBits == Long.MIN_VALUE || lonBits == Long.MIN_VALUE || time == 0L) {
            Log.w(TAG, "No cached satellite fix available")
            return null
        }

        val ageMillis = System.currentTimeMillis() - time
        if (ageMillis > CACHED_LOCATION_MAX_AGE_MILLIS) {
            Log.w(TAG, "Cached satellite fix too old: ${ageMillis / 1000}s")
            return null
        }
        return CachedFix(Double.fromBits(latBits), Double.fromBits(lonBits), ageMillis)
    }

    private fun use(source: String, latitude: Double, longitude: Double): Pair<Double, Double> {
        Log.i(TAG, String.format(Locale.US, "Location source=%s %.5f,%.5f", source, latitude, longitude))
        return Pair(latitude, longitude)
    }

    // Age from the monotonic clock: unaffected by wall-clock changes, unlike Location.time
    private fun ageMillis(location: Location): Long =
        (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / 1_000_000

    private fun accuracyOf(location: Location): Float =
        if (location.hasAccuracy()) location.accuracy else Float.MAX_VALUE

    private fun describe(location: Location): String = String.format(
        Locale.US,
        "%s %.5f,%.5f acc=%.0fm age=%ds alt=%b spd=%b",
        location.provider,
        location.latitude,
        location.longitude,
        accuracyOf(location),
        ageMillis(location) / 1000,
        location.hasAltitude(),
        location.hasSpeed()
    )

    private fun hasLocationPermission(): Boolean {
        return hasFineLocationPermission() || ActivityCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasFineLocationPermission(): Boolean =
        ActivityCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
}
