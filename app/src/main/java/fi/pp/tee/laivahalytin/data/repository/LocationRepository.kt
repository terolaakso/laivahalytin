package fi.pp.tee.laivahalytin.data.repository

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.util.Log
import androidx.core.app.ActivityCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import fi.pp.tee.laivahalytin.data.database.AppSettingsDao
import fi.pp.tee.laivahalytin.data.database.NearbyShipDao
import kotlinx.coroutines.tasks.await

/**
 * Repository for managing location data, including GPS and ship-based location
 */
class LocationRepository(
    private val context: Context,
    private val appSettingsDao: AppSettingsDao,
    private val nearbyShipDao: NearbyShipDao,
    private val shipRepository: ShipRepository
) {
    companion object {
        private const val TAG = "LocationRepository"
        private const val FRESHNESS_THRESHOLD_MILLIS = 1 * 60 * 1000L // 1 minute
        private const val USEFULNESS_THRESHOLD_MILLIS = 15 * 60 * 1000L // 15 minutes
    }

    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    /**
     * Get the current location based on app settings.
     * Returns ship location if ship-as-location mode is enabled, otherwise GPS location.
     *
     * @return Pair of (latitude, longitude) or null if location unavailable
     */
    suspend fun getCurrentLocation(): Pair<Double, Double>? {
        val appSettings = appSettingsDao.getAppSettings()

        if (appSettings?.useShipAsLocation == true && appSettings.selectedShipMmsi != null) {
            val mmsi = appSettings.selectedShipMmsi
            Log.d(TAG, "Ship location mode enabled for MMSI: $mmsi")

            val shipLocation = getShipLocation(mmsi)
            if (shipLocation != null) {
                Log.d(TAG, "Using ship location: ${shipLocation.first}, ${shipLocation.second}")
                return shipLocation
            }
            Log.w(TAG, "Failed to get ship location, falling back to GPS")
        } else {
            Log.d(TAG, "Using GPS location")
        }

        return getGpsLocation()
    }

    /**
     * Get the location of a specific ship by MMSI.
     *
     * @param mmsi The MMSI of the ship
     * @return Pair of (latitude, longitude) or null if ship not found or data is stale
     */
    private suspend fun getShipLocation(mmsi: Long): Pair<Double, Double>? {
        // Try to use cached data first
        val ship = nearbyShipDao.getNearbyShip(mmsi)
        if (ship == null) {
            Log.w(TAG, "Ship with MMSI $mmsi not found in database, fetching from API")
            return refreshAndGetShipLocation(mmsi)
        }

        val now = System.currentTimeMillis()
        val ageMillis = now - ship.lastUpdated.time

        if (ageMillis > FRESHNESS_THRESHOLD_MILLIS) {
            Log.w(TAG, "Ship data for MMSI $mmsi is stale (${ageMillis / 1000}s old), refreshing")
            val refreshedLocation = refreshAndGetShipLocation(mmsi)
            if (refreshedLocation != null) {
                return refreshedLocation
            }
            if (ageMillis < USEFULNESS_THRESHOLD_MILLIS) {
                Log.w(
                    TAG,
                    "Ship location refresh for MMSI $mmsi failed, but previous location is new enough and will be used"
                )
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
                    Log.d(
                        TAG,
                        "Fresh ship location obtained: ${refreshedShip.latitude}, ${refreshedShip.longitude}"
                    )
                    Pair(refreshedShip.latitude, refreshedShip.longitude)
                } else {
                    Log.w(TAG, "Ship $mmsi not found from API")
                    null
                }
            } else {
                Log.w(
                    TAG,
                    "API refresh failed for ship $mmsi: ${refreshResult.exceptionOrNull()?.message}"
                )
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception fetching ship location: ${e.message}", e)
            null
        }
    }

    /**
     * Get the current GPS location
     *
     * @return Pair of (latitude, longitude) or null if location unavailable
     */
    @SuppressLint("MissingPermission")
    private suspend fun getGpsLocation(): Pair<Double, Double>? {
        // Check if we have location permission
        if (!hasLocationPermission()) {
            Log.w(TAG, "GPS location permission not granted")
            return null
        }

        return try {
            val location: Location? = fusedLocationClient.lastLocation.await()
            if (location != null) {
                Log.d(TAG, "GPS location obtained: ${location.latitude}, ${location.longitude}")
                Pair(location.latitude, location.longitude)
            } else {
                Log.w(TAG, "Failed to get GPS location - location is null")
                null
            }
        } catch (e: Exception) {
            // Failed to get location
            Log.e(TAG, "Exception getting GPS location: ${e.message}", e)
            null
        }
    }

    /**
     * Check if the app has location permission
     */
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
