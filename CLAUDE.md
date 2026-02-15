# Laivahälytin AI Development Guide

## Project Overview

Finnish Android app monitoring ship arrivals/departures at Finnish ports using Digitraffic Marine API. Users receive alerts based on configured time offsets and can track nearby ships via AIS data.

**Stack:** Kotlin, MVVM, Room, Retrofit, Coroutines, AlarmManager
**Package:** `fi.pp.tee.laivahalytin`

## Architecture Quick Reference

### Layer Structure

```
ui/ → viewmodel/ → repository/ → [database/ | network/]
```

- **ViewModels** extend `AndroidViewModel`, access singletons via `(application as LaivahalytinApplication)`
- **Repositories** encapsulate Room DAOs + Retrofit service calls (PortRepository, ShipRepository, LocationRepository)
- **Services** (`service/`) handle background work: `AlertService` (core alert logic), `AlarmManagerScheduler` (periodic checks), `LocationService` (GPS operations), `NotificationService` (notification display)

### Key Singletons (LaivahalytinApplication)

- `database` - Room database with 7 entities (Port, PortSettings, AppSettings, PortCall, NearbyShip, AlertHistory, BlockedShip)
- `apiService` - Retrofit client for Digitraffic API
- `portRepository` - Port data management
- `alertService` - Alert processing and scheduling

## Critical Patterns

### Database Changes

Database is v2 with `fallbackToDestructiveMigration()`. When modifying entities:

1. Change entity in [data/model/DataModels.kt](app/src/main/java/fi/pp/tee/laivahalytin/data/model/DataModels.kt)
2. Increment version in [AppDatabase.kt](app/src/main/java/fi/pp/tee/laivahalytin/data/database/AppDatabase.kt)
3. Add proper Migration or accept data loss (current mode)

### Alert Timing Logic

Alerts trigger at `estimatedTime - offset`. Example: departure alert 30min before ETD means alert fires at `ETD - 30min`.
See [AlertService.kt](app/src/main/java/fi/pp/tee/laivahalytin/service/AlertService.kt) `processArrivalAlerts()` and `processDepartureAlerts()`.

### RecyclerView Adapters

All adapters use `ListAdapter` with `DiffUtil.ItemCallback`. Example: [NearbyShipsAdapter.kt](app/src/main/java/fi/pp/tee/laivahalytin/ui/adapter/NearbyShipsAdapter.kt)

```kotlin
class NearbyShipsAdapter : ListAdapter<NearbyShip, NearbyShipsAdapter.ViewHolder>(DiffCallback())
```

### API Time Windows

Query ±24 hours from current time for port calls. Format: ISO 8601. See [AlertService.kt](app/src/main/java/fi/pp/tee/laivahalytin/service/AlertService.kt) `fetchAllPortCalls()`.

## Essential Files

| File | Purpose |
| --- | --- |
| [LaivahalytinApplication.kt](app/src/main/java/fi/pp/tee/laivahalytin/LaivahalytinApplication.kt) | App initialization, singletons (database, apiService, repositories) |
| [DataModels.kt](app/src/main/java/fi/pp/tee/laivahalytin/data/model/DataModels.kt) | All 7 Room entities |
| [Daos.kt](app/src/main/java/fi/pp/tee/laivahalytin/data/database/Daos.kt) | All DAO interfaces |
| [AlertService.kt](app/src/main/java/fi/pp/tee/laivahalytin/service/AlertService.kt) | Core alert processing and API polling logic |
| [DigitrafficApiService.kt](app/src/main/java/fi/pp/tee/laivahalytin/network/DigitrafficApiService.kt) | Retrofit API endpoints |
| [LocationRepository.kt](app/src/main/java/fi/pp/tee/laivahalytin/data/repository/LocationRepository.kt) | Centralized location handling (GPS & ship-based location) |
| [ShipRepository.kt](app/src/main/java/fi/pp/tee/laivahalytin/data/repository/ShipRepository.kt) | Ship data fetching and caching |
| [MainActivity.kt](app/src/main/java/fi/pp/tee/laivahalytin/ui/MainActivity.kt) | TabLayout + ViewPager2 with 4 tabs (Nearby, Ships, Ports, Settings) |
| [LocationService.kt](app/src/main/java/fi/pp/tee/laivahalytin/service/LocationService.kt) | GPS location service using FusedLocationProviderClient |
| [NotificationService.kt](app/src/main/java/fi/pp/tee/laivahalytin/service/NotificationService.kt) | Notification creation and display for alerts |
| [ApiModels.kt](app/src/main/java/fi/pp/tee/laivahalytin/network/model/ApiModels.kt) | All API response data classes |

## Build & Test

```bash
# Standard Android Gradle commands (use gradlew.bat on Windows)
./gradlew clean
./gradlew assembleDebug
./gradlew installDebug
./gradlew test
./gradlew connectedAndroidTest
```

**Dependencies:** Managed via [libs.versions.toml](gradle/libs.versions.toml) catalog

## Common Tasks

### Adding New API Endpoint

1. Add method to [DigitrafficApiService.kt](app/src/main/java/fi/pp/tee/laivahalytin/network/DigitrafficApiService.kt)
2. Create response models in [ApiModels.kt](app/src/main/java/fi/pp/tee/laivahalytin/network/model/ApiModels.kt)
3. Update repository to call endpoint
4. Consume in ViewModel/Service

### Adding Alert Type

1. Add enable flag to `PortSettings` entity
2. Implement processing in [AlertService.kt](app/src/main/java/fi/pp/tee/laivahalytin/service/AlertService.kt)
3. Update [NotificationService.kt](app/src/main/java/fi/pp/tee/laivahalytin/service/NotificationService.kt) for notification display
4. Add UI toggle in `PortSettingsFragment`

### Background Work

App uses `AlarmManager` (not WorkManager) for exact alert timing. Flow:
`AlarmManagerScheduler` → `AlertCheckReceiver` → `AlertService.checkAlertsForSelectedPorts()`

## Project Conventions

- **Language:** Finnish UI strings in `res/values/strings.xml`
- **No migrations:** Database uses destructive fallback (acceptable for development)
- **ViewBinding:** Enabled, use `binding.viewId` in fragments/activities
- **Coroutines:** Use `viewModelScope`/`CoroutineScope(Dispatchers.IO)` for background work
- **Date handling:** `java.util.Date` with Room TypeConverters in [Converters.kt](app/src/main/java/fi/pp/tee/laivahalytin/data/database/Converters.kt)
- **Utilities:** Shared utility functions in `util/` package (e.g., [PortCallUtils.kt](app/src/main/java/fi/pp/tee/laivahalytin/util/PortCallUtils.kt) for port call operations)
- **Comment policy:** Comment non-obvious logic; avoid self-explanatory and diary-style comments

## Ship as Location Feature

Implemented feature that allows users to use a ship's position as reference location for distance-based alerts instead of GPS.

**Key Components:**

- **Database:** `AppSettings` entity has fields: `useShipAsLocation: Boolean`, `selectedShipMmsi: Long?`
- **LocationRepository:** Class centralizing GPS vs ship location logic
  - `getCurrentLocationForAlerts()` returns pair(latitude, longitude) using ship or GPS
  - Handles stale data refresh and fallback scenarios
  - Checks data freshness with 15-min threshold
- **UI Implementation:**
  - Settings tab: Toggle switch + display selected ship + clear button
  - Nearby ships: Long-press to select ship, visual indicator shows selected ship
- **AlertService & NearbyViewModel:** Both use `LocationRepository.getCurrentLocationForAlerts()`
  - Ship location filters out stopped ships from display (unless it's the selected ship)
  - Distance calculations work for both GPS and ship locations

**Implementation Details:** Database v2 includes AppSettings fields. Ship data freshness checked at alert time with automatic API refresh if stale.

## External Integration

**API:** Digitraffic Marine API (`https://meri.digitraffic.fi/`)

- Port calls: `/api/port-call/v1/port-calls?locode={code}&etaFrom={iso8601}`
- Ship locations: `/api/ais/v1/locations?latitude={lat}&longitude={lon}&radius={km}` or `?mmsi={mmsi}`
- Ship metadata: `/api/ais/v1/vessels/{mmsi}`

OpenAPI spec: [Digitraffic-Marine-API-openapi.json](Digitraffic-Marine-API-openapi.json)
