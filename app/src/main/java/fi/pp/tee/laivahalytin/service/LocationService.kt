package fi.pp.tee.laivahalytin.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.tasks.await

/**
 * Service for getting user's current location using Google Play Services
 */
class LocationService(private val context: Context) {

    companion object {
        private const val TAG = "LocationService"
    }

    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    /**
     * Data class for user location
     */
    data class UserLocation(
        val latitude: Double,
        val longitude: Double,
        val accuracy: Float? = null
    )

    /**
     * Check if location permissions are granted
     */
    fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Get user's current location with background-friendly fallback strategy
     * @param allowBackgroundFallback If true, uses more relaxed accuracy for background operation
     * @return UserLocation if successful, null if failed or no permission
     */
    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocation(allowBackgroundFallback: Boolean = false): UserLocation? {
        if (!hasLocationPermission()) {
            Log.w(TAG, "Location permission not granted")
            return null
        }

        return try {
            Log.d(
                TAG,
                "Attempting to get current location (background fallback: $allowBackgroundFallback)"
            )

            // Create cancellation token with timeout
            val cancellationTokenSource = CancellationTokenSource()

            // Try to get last known location first (faster and works better in background)
            val lastLocation = getLastKnownLocation()
            if (lastLocation != null && isLocationRecent(lastLocation, allowBackgroundFallback)) {
                Log.d(
                    TAG,
                    "Using recent last known location: ${lastLocation.latitude}, ${lastLocation.longitude}"
                )
                return UserLocation(
                    latitude = lastLocation.latitude,
                    longitude = lastLocation.longitude,
                    accuracy = lastLocation.accuracy
                )
            }

            // Determine priority based on context
            val priority = if (allowBackgroundFallback) {
                // Use balanced accuracy for background to improve reliability
                Priority.PRIORITY_BALANCED_POWER_ACCURACY
            } else {
                Priority.PRIORITY_HIGH_ACCURACY
            }

            // Get current location with appropriate priority
            Log.d(TAG, "Requesting current location with priority: $priority")
            val location = fusedLocationClient.getCurrentLocation(
                priority,
                cancellationTokenSource.token
            ).await()

            if (location != null) {
                Log.d(
                    TAG,
                    "Successfully obtained current location: ${location.latitude}, ${location.longitude}"
                )
                UserLocation(
                    latitude = location.latitude,
                    longitude = location.longitude,
                    accuracy = location.accuracy
                )
            } else {
                Log.w(TAG, "Failed to get current location - location is null")
                // In background fallback mode, return last known location even if older
                if (allowBackgroundFallback && lastLocation != null) {
                    Log.d(TAG, "Falling back to last known location (potentially older)")
                    UserLocation(
                        latitude = lastLocation.latitude,
                        longitude = lastLocation.longitude,
                        accuracy = lastLocation.accuracy
                    )
                } else {
                    null
                }
            }

        } catch (e: SecurityException) {
            Log.e(TAG, "Security exception getting location: ${e.message}")
            null
        } catch (e: Exception) {
            Log.e(TAG, "Exception getting location: ${e.message}", e)
            // In background fallback mode, try to return last known location
            if (allowBackgroundFallback) {
                val lastLocation = getLastKnownLocation()
                if (lastLocation != null) {
                    Log.d(TAG, "Exception occurred, falling back to last known location")
                    UserLocation(
                        latitude = lastLocation.latitude,
                        longitude = lastLocation.longitude,
                        accuracy = lastLocation.accuracy
                    )
                } else {
                    null
                }
            } else {
                null
            }
        }
    }

    /**
     * Get last known location (faster but might be outdated)
     */
    @SuppressLint("MissingPermission")
    private suspend fun getLastKnownLocation(): Location? {
        if (!hasLocationPermission()) {
            return null
        }

        return try {
            fusedLocationClient.lastLocation.await()
        } catch (e: Exception) {
            Log.e(TAG, "Error getting last known location: ${e.message}")
            null
        }
    }

    /**
     * Check if the location is recent enough to use
     * @param location The location to check
     * @param relaxedThreshold If true, uses a more relaxed time threshold for background operation
     */
    private fun isLocationRecent(location: Location, relaxedThreshold: Boolean = false): Boolean {
        val currentTime = System.currentTimeMillis()
        val locationTime = location.time
        val ageMillis = currentTime - locationTime

        // Use different thresholds based on context
        val maxAgeMillis = if (relaxedThreshold) {
            60 * 60 * 1000L // 60 minutes for background operation
        } else {
            5 * 60 * 1000L // 5 minutes for foreground operation
        }

        val isRecent = ageMillis <= maxAgeMillis
        Log.d(
            TAG,
            "Location age: ${ageMillis / 1000}s, recent: $isRecent (relaxed: $relaxedThreshold)"
        )
        return isRecent
    }

    /**
     * Calculate distance between two points using Haversine formula
     * @param lat1 Latitude of first point
     * @param lon1 Longitude of first point
     * @param lat2 Latitude of second point
     * @param lon2 Longitude of second point
     * @return Distance in kilometers
     */
    fun calculateDistance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusKm = 6371.0

        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)

        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
                kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
                kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)

        val c = 2 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))

        return earthRadiusKm * c
    }

    /**
     * Calculate distance between user location and ship location
     * @param userLocation User's current location
     * @param shipLatitude Ship's latitude
     * @param shipLongitude Ship's longitude
     * @return Distance in kilometers
     */
    fun calculateDistanceToShip(
        userLocation: UserLocation,
        shipLatitude: Double,
        shipLongitude: Double
    ): Double {
        return calculateDistance(
            userLocation.latitude,
            userLocation.longitude,
            shipLatitude,
            shipLongitude
        )
    }
}
