# Fix Stale GPS Location in Background Alerts

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Eliminate stale/inaccurate GPS locations in background alert processing by consolidating GPS logic, adding accuracy filtering, and caching known-good locations.

**Architecture:** Merge all GPS capabilities from `LocationService` into `LocationRepository`, add accuracy-based filtering (500m threshold), cache last known-good location in the `AppSettings` database table for fallback. Extract duplicate `calculateDistance` implementations into a shared `GeoUtils` utility. Delete `LocationService` entirely.

**Tech Stack:** Kotlin, Google Play Services FusedLocationProviderClient, Room, Android AlarmManager

---

## Summary of Changes

| File | Action |
|------|--------|
| `app/src/main/java/fi/pp/tee/laivahalytin/util/GeoUtils.kt` | **Create** — shared `calculateDistance` utility |
| `app/src/main/java/fi/pp/tee/laivahalytin/data/model/DataModels.kt` | **Modify** — add 3 fields to `AppSettings` |
| `app/src/main/java/fi/pp/tee/laivahalytin/data/database/Daos.kt` | **Modify** — add DAO method for updating cached location |
| `app/src/main/java/fi/pp/tee/laivahalytin/data/database/AppDatabase.kt` | **Modify** — bump version to 3 |
| `app/src/main/java/fi/pp/tee/laivahalytin/data/repository/LocationRepository.kt` | **Modify** — add smart GPS with accuracy filter + fallback |
| `app/src/main/java/fi/pp/tee/laivahalytin/service/AlertService.kt` | **Modify** — remove LocationService, use GeoUtils, pass `isBackground=true` |
| `app/src/main/java/fi/pp/tee/laivahalytin/ui/viewmodel/NearbyViewModel.kt` | **Modify** — use GeoUtils, remove local calculateDistance |
| `app/src/main/java/fi/pp/tee/laivahalytin/service/LocationService.kt` | **Delete** |
| `app/src/androidTest/java/fi/pp/tee/laivahalytin/service/LocationServiceTest.kt` | **Modify** — repoint to GeoUtils |

---

### Task 1: Create GeoUtils Utility

Extract the duplicated Haversine `calculateDistance` into a shared utility object.

**Files:**
- Create: `app/src/main/java/fi/pp/tee/laivahalytin/util/GeoUtils.kt`

**Step 1: Create GeoUtils.kt**

```kotlin
package fi.pp.tee.laivahalytin.util

object GeoUtils {

    /**
     * Calculate distance between two coordinates using Haversine formula
     * @return Distance in kilometers
     */
    fun calculateDistance(
        lat1: Double, lon1: Double,
        lat2: Double, lon2: Double
    ): Double {
        val earthRadiusKm = 6371.0

        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)

        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
                kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
                kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)

        val c = 2 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))

        return earthRadiusKm * c
    }
}
```

**Step 2: Build to verify**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL

**Step 3: Commit**

```bash
git add app/src/main/java/fi/pp/tee/laivahalytin/util/GeoUtils.kt
git commit -m "feat: add shared GeoUtils for distance calculation"
```

---

### Task 2: Add Cached Location Fields to AppSettings

Add database fields to store the last known-good GPS location for fallback when current GPS is inaccurate.

**Files:**
- Modify: `app/src/main/java/fi/pp/tee/laivahalytin/data/model/DataModels.kt` (lines 36-45)
- Modify: `app/src/main/java/fi/pp/tee/laivahalytin/data/database/Daos.kt` (lines 157-182)
- Modify: `app/src/main/java/fi/pp/tee/laivahalytin/data/database/AppDatabase.kt` (line 27)

**Step 1: Add fields to AppSettings entity**

In `DataModels.kt`, add three nullable fields to the `AppSettings` data class:

```kotlin
@Entity(tableName = "app_settings")
data class AppSettings(
    @PrimaryKey val id: Int = 1, // Single row table
    val notificationsEnabled: Boolean = true,
    val backgroundSyncEnabled: Boolean = true,
    val syncIntervalMinutes: Int = 15,
    val alertDistanceKm: Double = 10.0,
    val useShipAsLocation: Boolean = false,
    val selectedShipMmsi: Long? = null,
    val lastKnownLatitude: Double? = null,
    val lastKnownLongitude: Double? = null,
    val lastKnownLocationTime: Long? = null
)
```

**Step 2: Add DAO method for updating cached location**

In `Daos.kt`, add this method to `AppSettingsDao`:

```kotlin
@Query("UPDATE app_settings SET lastKnownLatitude = :latitude, lastKnownLongitude = :longitude, lastKnownLocationTime = :timeMillis WHERE id = 1")
suspend fun updateCachedLocation(latitude: Double, longitude: Double, timeMillis: Long)
```

**Step 3: Bump database version**

In `AppDatabase.kt`, change version from 2 to 3:

```kotlin
@Database(
    entities = [
        Port::class,
        PortSettings::class,
        AppSettings::class,
        NearbyShip::class,
        PortCall::class,
        AlertHistory::class,
        BlockedShip::class
    ],
    version = 3,
    exportSchema = false
)
```

**Step 4: Build to verify**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL (destructive migration handles the version bump)

**Step 5: Commit**

```bash
git add app/src/main/java/fi/pp/tee/laivahalytin/data/model/DataModels.kt \
       app/src/main/java/fi/pp/tee/laivahalytin/data/database/Daos.kt \
       app/src/main/java/fi/pp/tee/laivahalytin/data/database/AppDatabase.kt
git commit -m "feat: add cached GPS location fields to AppSettings"
```

---

### Task 3: Rewrite LocationRepository with Smart GPS

Replace the naive `fusedLocationClient.lastLocation` call with proper GPS logic: active location request, freshness checks, accuracy filtering (500m), and fallback to the last known-good cached location.

**Files:**
- Modify: `app/src/main/java/fi/pp/tee/laivahalytin/data/repository/LocationRepository.kt`

**Step 1: Rewrite LocationRepository**

Replace the entire file with the following. Key changes:
- `getCurrentLocation()` now takes `isBackground: Boolean` parameter
- New `getGpsLocation()` implementation with active GPS request, freshness check, accuracy filter
- Caches good GPS fixes to database via `appSettingsDao.updateCachedLocation()`
- Falls back to cached location when current fix is rejected
- Removes its own `fusedLocationClient` — uses `FusedLocationProviderClient` through `getCurrentLocation()` API

```kotlin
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
    }

    private val fusedLocationClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    /**
     * Get the current location based on app settings.
     * Returns ship location if ship-as-location mode is enabled, otherwise GPS location.
     *
     * @param isBackground true when called from background alert processing (relaxed freshness)
     * @return Pair of (latitude, longitude) or null if location unavailable
     */
    suspend fun getCurrentLocation(isBackground: Boolean = false): Pair<Double, Double>? {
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
            Log.d(TAG, "Using GPS location (background: $isBackground)")
        }

        return getGpsLocation(isBackground)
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
    private suspend fun getGpsLocation(isBackground: Boolean): Pair<Double, Double>? {
        if (!hasLocationPermission()) {
            Log.w(TAG, "GPS location permission not granted")
            return null
        }

        val freshnessThreshold = if (isBackground) {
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
            Log.d(TAG, "Requesting active GPS fix (background: $isBackground)")
            val cancellationTokenSource = CancellationTokenSource()
            val priority = if (isBackground) {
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
     * Cache a known-good GPS location to the database for future fallback.
     */
    private suspend fun cacheGoodLocation(latitude: Double, longitude: Double) {
        try {
            appSettingsDao.updateCachedLocation(latitude, longitude, System.currentTimeMillis())
            Log.d(TAG, "Cached good GPS location: $latitude, $longitude")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to cache GPS location: ${e.message}")
        }
    }

    /**
     * Retrieve the last known-good cached GPS location from the database.
     * Returns null if no cached location exists or it's too old (>24h).
     */
    private suspend fun getCachedLocation(): Pair<Double, Double>? {
        try {
            val settings = appSettingsDao.getAppSettings()
            val lat = settings?.lastKnownLatitude
            val lon = settings?.lastKnownLongitude
            val time = settings?.lastKnownLocationTime

            if (lat != null && lon != null && time != null) {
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
        } catch (e: Exception) {
            Log.w(TAG, "Error reading cached location: ${e.message}")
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
```

**Step 2: Build to verify**

Run: `./gradlew assembleDebug`
Expected: BUILD FAILURE — `AlertService` and `NearbyViewModel` still call `getCurrentLocation()` without the new `isBackground` parameter, and `AlertService` still references `LocationService`. This is expected; we fix callers in the next tasks.

**Step 3: Commit (even though build fails — this is an intermediate commit of the core change)**

```bash
git add app/src/main/java/fi/pp/tee/laivahalytin/data/repository/LocationRepository.kt
git commit -m "feat: rewrite LocationRepository with smart GPS, accuracy filtering, cached fallback"
```

---

### Task 4: Update AlertService — Remove LocationService, Use GeoUtils

Remove the `LocationService` dependency from `AlertService`. Use `GeoUtils.calculateDistance` instead. Pass `isBackground = true` to `LocationRepository.getCurrentLocation()`.

**Files:**
- Modify: `app/src/main/java/fi/pp/tee/laivahalytin/service/AlertService.kt`

**Step 1: Update imports**

Remove:
```kotlin
import fi.pp.tee.laivahalytin.service.LocationService  // (implicit, same package)
```

Add:
```kotlin
import fi.pp.tee.laivahalytin.util.GeoUtils
```

**Step 2: Remove locationService field**

Delete line 42:
```kotlin
private val locationService = LocationService(context)
```

**Step 3: Update getCurrentLocation call**

In `checkLocationBasedAlertsInternal()` (around line 348), change:
```kotlin
val currentLocation = locationRepository.getCurrentLocation()
```
to:
```kotlin
val currentLocation = locationRepository.getCurrentLocation(isBackground = true)
```

**Step 4: Update calculateDistance call**

In `checkShipLocationAlert()` (around line 435), change:
```kotlin
val distanceKm = locationService.calculateDistance(
    currentLocation.first,
    currentLocation.second,
    ship.latitude,
    ship.longitude
)
```
to:
```kotlin
val distanceKm = GeoUtils.calculateDistance(
    currentLocation.first,
    currentLocation.second,
    ship.latitude,
    ship.longitude
)
```

**Step 5: Build to verify**

Run: `./gradlew assembleDebug`
Expected: BUILD FAILURE — `NearbyViewModel` still calls `getCurrentLocation()` without parameter. This is expected; fixed in next task.

**Step 6: Commit**

```bash
git add app/src/main/java/fi/pp/tee/laivahalytin/service/AlertService.kt
git commit -m "refactor: remove LocationService from AlertService, use GeoUtils"
```

---

### Task 5: Update NearbyViewModel — Use GeoUtils, Pass isBackground

Replace the local `calculateDistance` implementation with `GeoUtils.calculateDistance`. Update `getCurrentLocation()` calls to pass `isBackground = false`.

**Files:**
- Modify: `app/src/main/java/fi/pp/tee/laivahalytin/ui/viewmodel/NearbyViewModel.kt`

**Step 1: Add import**

Add:
```kotlin
import fi.pp.tee.laivahalytin.util.GeoUtils
```

**Step 2: Update getCurrentLocation calls**

In `combineSources()` (line 76), change:
```kotlin
val currentLocation = locationRepository.getCurrentLocation()
```
to:
```kotlin
val currentLocation = locationRepository.getCurrentLocation(isBackground = false)
```

In `refreshFromApi()` (line 173), change:
```kotlin
val currentLocation = locationRepository.getCurrentLocation()
```
to:
```kotlin
val currentLocation = locationRepository.getCurrentLocation(isBackground = false)
```

**Step 3: Replace local calculateDistance calls**

In `combineSources()` (around line 91), change:
```kotlin
val distance = calculateDistance(
    referenceLocation.first, referenceLocation.second,
    ship.latitude, ship.longitude
)
```
to:
```kotlin
val distance = GeoUtils.calculateDistance(
    referenceLocation.first, referenceLocation.second,
    ship.latitude, ship.longitude
)
```

**Step 4: Delete local calculateDistance method**

Remove the entire `calculateDistance` private method (lines 346-362):
```kotlin
private fun calculateDistance(
    lat1: Double, lon1: Double,
    lat2: Double, lon2: Double
): Double {
    // ... entire method
}
```

**Step 5: Build to verify**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL — all callers now use the updated API.

**Step 6: Commit**

```bash
git add app/src/main/java/fi/pp/tee/laivahalytin/ui/viewmodel/NearbyViewModel.kt
git commit -m "refactor: use GeoUtils in NearbyViewModel, pass isBackground to location"
```

---

### Task 6: Delete LocationService

Remove `LocationService.kt` now that all its functionality has been absorbed.

**Files:**
- Delete: `app/src/main/java/fi/pp/tee/laivahalytin/service/LocationService.kt`

**Step 1: Delete the file**

```bash
rm app/src/main/java/fi/pp/tee/laivahalytin/service/LocationService.kt
```

**Step 2: Build to verify**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL — nothing references LocationService anymore.

**Step 3: Commit**

```bash
git add -A
git commit -m "refactor: delete LocationService, consolidated into LocationRepository"
```

---

### Task 7: Update LocationServiceTest to Test GeoUtils

The existing instrumented test tests `calculateDistance` via `LocationService`. Repoint it to `GeoUtils`.

**Files:**
- Modify: `app/src/androidTest/java/fi/pp/tee/laivahalytin/service/LocationServiceTest.kt`

**Step 1: Rewrite the test file**

Replace the entire file. Remove tests that depended on `LocationService` instance (`testDistanceToShip` which used `UserLocation` data class, `testPermissionCheck`). Keep the distance calculation test, pointed at `GeoUtils`:

```kotlin
package fi.pp.tee.laivahalytin.service

import androidx.test.ext.junit.runners.AndroidJUnit4
import fi.pp.tee.laivahalytin.util.GeoUtils
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class LocationServiceTest {

    @Test
    fun testDistanceCalculation() {
        // Test distance calculation between Helsinki and Turku (approximately 150km)
        val helsinkiLat = 60.1699
        val helsinkiLon = 24.9384
        val turkuLat = 60.4518
        val turkuLon = 22.2666

        val distance = GeoUtils.calculateDistance(
            helsinkiLat, helsinkiLon, turkuLat, turkuLon
        )

        // Should be approximately 150km, allow 10km tolerance
        assert(abs(distance - 150.0) < 10.0) {
            "Expected distance around 150km, got ${distance}km"
        }
    }

    @Test
    fun testDistanceToNearbyPoint() {
        // Ship near Helsinki (about 1km away)
        val distance = GeoUtils.calculateDistance(
            60.1699, 24.9384,
            60.1799, 24.9384
        )

        // Should be approximately 1km
        assert(distance < 2.0) {
            "Expected distance less than 2km, got ${distance}km"
        }
    }
}
```

**Step 2: Build to verify**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL

**Step 3: Commit**

```bash
git add app/src/androidTest/java/fi/pp/tee/laivahalytin/service/LocationServiceTest.kt
git commit -m "test: update distance tests to use GeoUtils"
```

---

### Task 8: Final Verification

Run a full build and unit tests to verify everything compiles and tests pass.

**Step 1: Clean build**

Run: `./gradlew clean assembleDebug`
Expected: BUILD SUCCESSFUL

**Step 2: Run unit tests**

Run: `./gradlew test`
Expected: All tests pass

**Step 3: Verify no remaining LocationService references**

Run: `grep -r "LocationService" app/src/main/java/`
Expected: No matches (only `LocationServices` from Google Play Services import should appear)

**Step 4: Final commit (squash or leave as-is based on preference)**

No commit needed — all changes already committed in previous tasks.

---

## Verification Checklist

After implementation, verify these behaviors:

- [ ] **Foreground (UI):** NearbyViewModel gets location with 5-min freshness and 500m accuracy threshold
- [ ] **Background (alerts):** AlertService gets location with 60-min freshness and 500m accuracy threshold
- [ ] **Accuracy rejection:** GPS fixes with accuracy > 500m are rejected, falls back to cached location
- [ ] **Cache updates:** Good GPS fixes are saved to AppSettings database
- [ ] **Cache fallback:** When GPS is rejected and cache exists (< 24h old), cached location is used
- [ ] **Cache expiry:** Cached locations older than 24h are not used
- [ ] **Ship location:** Ship-as-location mode still works as before (unchanged)
- [ ] **No LocationService references:** The class is fully removed
- [ ] **GeoUtils:** Distance calculation works identically to before (same Haversine formula)
