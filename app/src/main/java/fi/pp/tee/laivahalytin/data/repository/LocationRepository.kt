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
        private const val FRESHNESS_THRESHOLD_MILLIS = 15 * 60 * 1000L // 15 minutes
    }

    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    /**
     * Get the current location to use for alerts
     * Returns ship location if enabled, otherwise GPS location
     *
     * @return Pair of (latitude, longitude) or null if location unavailable
     */
    suspend fun getCurrentLocationForAlerts(): Pair<Double, Double>? {
        val appSettings = appSettingsDao.getAppSettings()

        // Check if ship location mode is enabled
        if (appSettings?.useShipAsLocation == true && appSettings.selectedShipMmsi != null) {
            Log.d(
                TAG,
                "Ship location mode enabled, trying to get location for MMSI: ${appSettings.selectedShipMmsi}"
            )
            // Try to get ship location
            val shipLocation = getShipLocation(appSettings.selectedShipMmsi)
            if (shipLocation != null) {
                Log.d(
                    TAG,
                    "Successfully got ship location: ${shipLocation.first}, ${shipLocation.second}"
                )
                return shipLocation
            }
            // If ship location fails, fall back to GPS
            Log.w(TAG, "Failed to get ship location, falling back to GPS")
        }

        // Use GPS location
        Log.d(TAG, "Using GPS location")
        return getGpsLocation()
    }

    /**
     * Get the location of a specific ship by MMSI
     *
     * @param mmsi The MMSI of the ship
     * @return Pair of (latitude, longitude) or null if ship not found or data is stale
     */
    private suspend fun getShipLocation(mmsi: Long): Pair<Double, Double>? {
        var ship = nearbyShipDao.getNearbyShip(mmsi)
        if (ship == null) {
            Log.w(TAG, "Ship with MMSI $mmsi not found in database")
            // Try an immediate API refresh by MMSI to recover the selected ship record
            try {
                val refreshResult = shipRepository.refreshShipLocationByMmsi(mmsi)
                if (refreshResult.isSuccess) {
                    val refreshedShip = refreshResult.getOrNull()
                    if (refreshedShip != null) {
                        Log.d(
                            TAG,
                            "Recovered ship $mmsi via API refresh at ${refreshedShip.latitude}, ${refreshedShip.longitude}"
                        )
                        return Pair(refreshedShip.latitude, refreshedShip.longitude)
                    } else {
                        Log.w(TAG, "Ship $mmsi not found from API during recovery refresh")
                    }
                } else {
                    Log.w(
                        TAG,
                        "API refresh failed for ship $mmsi: ${refreshResult.exceptionOrNull()?.message}"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Exception refreshing missing ship $mmsi: ${e.message}", e)
            }
            // Still not found, give up
            return null
        }

        val now = System.currentTimeMillis()
        val ageMillis = now - ship.lastUpdated.time

        if (ageMillis > FRESHNESS_THRESHOLD_MILLIS) {
            Log.w(
                TAG,
                "Ship data for MMSI $mmsi is stale by ${ageMillis / 1000}s (last updated: ${ship.lastUpdated}). Attempting API refresh."
            )

            try {
                // Query latest ship position by MMSI using last known location
                val refreshResult = shipRepository.refreshShipLocationByMmsi(
                    mmsi,
                )

                if (refreshResult.isFailure) {
                    Log.w(
                        TAG,
                        "Ship refresh failed for MMSI $mmsi: ${refreshResult.exceptionOrNull()?.message}"
                    )
                } else {
                    val refreshedShip = refreshResult.getOrNull()
                    if (refreshedShip != null) {
                        val newAge = now - refreshedShip.lastUpdated.time
                        if (newAge <= FRESHNESS_THRESHOLD_MILLIS) {
                            Log.d(
                                TAG,
                                "Ship location refreshed. Using ${refreshedShip.latitude}, ${refreshedShip.longitude}"
                            )
                            return Pair(refreshedShip.latitude, refreshedShip.longitude)
                        } else {
                            Log.w(
                                TAG,
                                "Ship location still stale after refresh (age ${newAge / 1000}s)"
                            )
                        }
                    } else {
                        Log.w(TAG, "Ship $mmsi not found in API response")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Exception refreshing ship location: ${e.message}", e)
            }

            // Could not refresh to fresh data
            return null
        }

        Log.d(TAG, "Ship location for MMSI $mmsi: ${ship.latitude}, ${ship.longitude}")
        return Pair(ship.latitude, ship.longitude)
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

    /**
     * Get information about the selected ship (if any)
     *
     * @return NearbyShip object or null if no ship is selected or not found
     */
    suspend fun getSelectedShip(): fi.pp.tee.laivahalytin.data.model.NearbyShip? {
        val mmsi = appSettingsDao.getSelectedShipMmsi()
        if (mmsi == null) {
            Log.d(TAG, "No ship selected")
            return null
        }
        val ship = nearbyShipDao.getNearbyShip(mmsi)
        if (ship == null) {
            Log.w(TAG, "Selected ship MMSI $mmsi not found in database")
        } else {
            Log.d(TAG, "Selected ship: ${ship.name} (MMSI: $mmsi)")
        }
        return ship
    }

    /**
     * Check if ship location mode is currently active and functional
     *
     * @return true if using ship location and ship data is available and fresh
     */
    suspend fun isShipLocationActive(): Boolean {
        val appSettings = appSettingsDao.getAppSettings() ?: return false
        if (!appSettings.useShipAsLocation || appSettings.selectedShipMmsi == null) {
            Log.d(TAG, "Ship location mode not enabled")
            return false
        }

        val shipLocation = getShipLocation(appSettings.selectedShipMmsi)
        val isActive = shipLocation != null
        Log.d(TAG, "Ship location mode active: $isActive (MMSI: ${appSettings.selectedShipMmsi})")
        return isActive
    }
}
