package fi.pp.tee.laivahalytin.data.repository

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.ActivityCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import fi.pp.tee.laivahalytin.data.database.AppSettingsDao
import fi.pp.tee.laivahalytin.data.database.NearbyShipDao
import kotlinx.coroutines.tasks.await

class LocationRepository(
    private val context: Context,
    private val appSettingsDao: AppSettingsDao,
    private val nearbyShipDao: NearbyShipDao,
    private val shipRepository: ShipRepository
) {
    companion object {
        private const val TAG = "LocationRepository"
        private const val SHIP_FRESHNESS_THRESHOLD_MILLIS = 1 * 60 * 1000L // 1 minute
        private const val SHIP_USEFULNESS_THRESHOLD_MILLIS = 15 * 60 * 1000L // 15 minutes
        private const val GPS_FRESHNESS_FOREGROUND_MILLIS = 5 * 60 * 1000L // 5 minutes
        private const val GPS_FRESHNESS_BACKGROUND_MILLIS = 60 * 60 * 1000L // 60 minutes
        private const val GPS_ACCURACY_THRESHOLD_METERS = 500f // reject fixes worse than 500m
        private const val CACHED_LOCATION_MAX_AGE_MILLIS = 24 * 60 * 60 * 1000L // 24 hours
        private const val KEY_CACHED_LAT = "cached_lat"
        private const val KEY_CACHED_LON = "cached_lon"
        private const val KEY_CACHED_TIME = "cached_time"
    }

    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    private val locationPrefs: SharedPreferences =
        context.getSharedPreferences("gps_cache", Context.MODE_PRIVATE)

    /**
     * Get the current location based on app settings.
     * Returns ship location if ship-as-location mode is enabled, otherwise GPS location.
     *
     * @param lowPower true to use relaxed freshness and balanced GPS accuracy (saves battery)
     * @return Pair of (latitude, longitude) or null if location unavailable
     */
    suspend fun getCurrentLocation(lowPower: Boolean = false): Pair<Double, Double>? {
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
            return getGpsLocation(lowPower = false)
        }

        Log.d(TAG, "Using GPS location (lowPower: $lowPower)")
        return getGpsLocation(lowPower)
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

        if (ageMillis > SHIP_FRESHNESS_THRESHOLD_MILLIS) {
            Log.w(TAG, "Ship data for MMSI $mmsi is stale (${ageMillis / 1000}s old), refreshing")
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
     * Get the current GPS location with accuracy filtering and cached fallback.
     *
     * Strategy:
     * 1. Check lastLocation — if fresh and accurate, use it (fast path)
     * 2. Request active GPS fix — if accurate, use it and cache it
     * 3. Fall back to last known-good cached location from database
     */
    @SuppressLint("MissingPermission")
    private suspend fun getGpsLocation(lowPower: Boolean): Pair<Double, Double>? {
        if (!hasLocationPermission()) {
            Log.w(TAG, "GPS location permission not granted")
            return null
        }

        val freshnessThreshold = if (lowPower) {
            GPS_FRESHNESS_BACKGROUND_MILLIS
        } else {
            GPS_FRESHNESS_FOREGROUND_MILLIS
        }

        try {
            // Step 1: Try lastLocation (fast path)
            val lastLocation = fusedLocationClient.lastLocation.await()
            if (lastLocation != null) {
                val ageMillis = System.currentTimeMillis() - lastLocation.time
                val isRecent = ageMillis <= freshnessThreshold
                val isAccurate = lastLocation.accuracy <= GPS_ACCURACY_THRESHOLD_METERS

                Log.d(TAG, "lastLocation: age=${ageMillis / 1000}s, accuracy=${lastLocation.accuracy}m, recent=$isRecent, accurate=$isAccurate")

                if (isRecent && isAccurate) {
                    val location = Pair(lastLocation.latitude, lastLocation.longitude)
                    cacheGoodLocation(lastLocation.latitude, lastLocation.longitude)
                    return location
                }
            }

            // Step 2: Request active GPS fix
            Log.d(TAG, "Requesting active GPS fix (lowPower: $lowPower)")
            val cancellationTokenSource = CancellationTokenSource()
            val priority = if (lowPower) {
                Priority.PRIORITY_BALANCED_POWER_ACCURACY
            } else {
                Priority.PRIORITY_HIGH_ACCURACY
            }

            val activeLocation = fusedLocationClient.getCurrentLocation(
                priority,
                cancellationTokenSource.token
            ).await()

            if (activeLocation != null) {
                val isAccurate = activeLocation.accuracy <= GPS_ACCURACY_THRESHOLD_METERS
                Log.d(TAG, "Active fix: accuracy=${activeLocation.accuracy}m, accurate=$isAccurate")

                if (isAccurate) {
                    cacheGoodLocation(activeLocation.latitude, activeLocation.longitude)
                    return Pair(activeLocation.latitude, activeLocation.longitude)
                } else {
                    Log.w(TAG, "Active GPS fix rejected: accuracy ${activeLocation.accuracy}m > ${GPS_ACCURACY_THRESHOLD_METERS}m threshold")
                }
            } else {
                Log.w(TAG, "Active GPS fix returned null")
            }

            // Step 3: Fall back to cached known-good location
            return getCachedLocation()

        } catch (e: SecurityException) {
            Log.e(TAG, "Security exception getting GPS location: ${e.message}")
            return getCachedLocation()
        } catch (e: Exception) {
            Log.e(TAG, "Exception getting GPS location: ${e.message}", e)
            return getCachedLocation()
        }
    }

    /**
     * Cache a known-good GPS location to SharedPreferences for future fallback.
     * Uses SharedPreferences instead of Room to avoid triggering LiveData observers
     * on the AppSettings table.
     */
    private fun cacheGoodLocation(latitude: Double, longitude: Double) {
        locationPrefs.edit()
            .putLong(KEY_CACHED_LAT, latitude.toRawBits())
            .putLong(KEY_CACHED_LON, longitude.toRawBits())
            .putLong(KEY_CACHED_TIME, System.currentTimeMillis())
            .apply()
        Log.d(TAG, "Cached good GPS location: $latitude, $longitude")
    }

    /**
     * Retrieve the last known-good cached GPS location from SharedPreferences.
     * Returns null if no cached location exists or it's too old (>24h).
     */
    private fun getCachedLocation(): Pair<Double, Double>? {
        val latBits = locationPrefs.getLong(KEY_CACHED_LAT, Long.MIN_VALUE)
        val lonBits = locationPrefs.getLong(KEY_CACHED_LON, Long.MIN_VALUE)
        val time = locationPrefs.getLong(KEY_CACHED_TIME, 0L)

        if (latBits != Long.MIN_VALUE && lonBits != Long.MIN_VALUE && time != 0L) {
            val lat = Double.fromBits(latBits)
            val lon = Double.fromBits(lonBits)
            val ageMillis = System.currentTimeMillis() - time
            if (ageMillis <= CACHED_LOCATION_MAX_AGE_MILLIS) {
                Log.d(TAG, "Using cached location: $lat, $lon (age: ${ageMillis / 1000}s)")
                return Pair(lat, lon)
            } else {
                Log.w(TAG, "Cached location too old: ${ageMillis / 1000}s")
            }
        } else {
            Log.w(TAG, "No cached location available")
        }
        return null
    }

    private fun hasLocationPermission(): Boolean {
        return ActivityCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED || ActivityCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }
}
