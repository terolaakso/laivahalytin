# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Finnish Android app monitoring ship arrivals/departures at Finnish ports using Digitraffic Marine API. Users receive alerts based on configured time offsets and can track nearby ships via AIS data.

**Stack:** Kotlin, MVVM, Room, Retrofit, Coroutines, AlarmManager
**Package:** `fi.pp.tee.laivahalytin`

## Build & Test

```bash
# Use gradlew.bat on Windows
./gradlew assembleDebug        # Debug build
./gradlew assembleRelease      # Release build (unsigned)
./gradlew installDebug         # Build + install to connected device
./gradlew test                 # Unit tests
./gradlew connectedAndroidTest # Instrumentation tests
```

**Release signing & install** (Windows, debug keystore):
```bash
apksigner.bat sign --ks "%USERPROFILE%\.android\debug.keystore" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out app-release-signed.apk app\build\outputs\apk\release\app-release-unsigned.apk
adb install -r app-release-signed.apk
```

**Dependencies:** Managed via version catalog in [libs.versions.toml](gradle/libs.versions.toml).

## Architecture

### Layer Structure

```
ui/ → viewmodel/ → repository/ → [database/ | network/]
```

- **ViewModels** extend `AndroidViewModel`, access singletons via `(application as LaivahalytinApplication)`
- **Repositories** encapsulate Room DAOs + Retrofit service calls (PortRepository, ShipRepository, LocationRepository)
- **Services** (`service/`) handle background work: `AlertService` (core alert logic), `AlarmManagerScheduler` (periodic checks), `LocationService` (GPS), `NotificationService` (notifications)

### Key Singletons (LaivahalytinApplication)

`database` (Room, 7 entities), `apiService` (Retrofit), `portRepository`, `alertService` — all initialized in [LaivahalytinApplication.kt](app/src/main/java/fi/pp/tee/laivahalytin/LaivahalytinApplication.kt).

### Background Work

App uses `AlarmManager` (not WorkManager) for exact alert timing. Flow:
`AlarmManagerScheduler` → `AlertCheckReceiver` → `AlertService.checkLocationBasedAlerts()`

Each alarm is one-shot, so [AlertCheckReceiver](app/src/main/java/fi/pp/tee/laivahalytin/service/AlertCheckReceiver.kt) re-arms the chain **before** running the poll — the work can outlive the receiver's `goAsync()` window, and an alarm set afterwards would be lost with the process. Keep that ordering; the alarm is cancelled again only in the branch that deliberately stops the cycle (notifications disabled).

A reboot wipes all pending alarms, so the same receiver also handles `BOOT_COMPLETED` and restarts both chains.

### Location System

`LocationRepository` centralizes GPS vs ship-based location. `getCurrentLocation(background)` returns coordinates from either GPS or a user-selected ship's AIS position (with 15-min staleness threshold and automatic refresh). Both `AlertService` (background = true) and `NearbyViewModel` consume this.

The GPS side trusts **satellite fixes only** (GPS provider via `LocationManager`, last-known then a fresh request). The fused provider's accuracy field does not distinguish Wi-Fi/cell fixes — they were observed labelled 100 m while kilometres off in the archipelago — so fused/network positions are a last resort and never enter the 24 h satellite-fix cache.

## Critical Patterns

### Database Changes

Database uses Room migrations (see `MIGRATION_*` in [AppDatabase.kt](app/src/main/java/fi/pp/tee/laivahalytin/data/database/AppDatabase.kt)). `fallbackToDestructiveMigration()` is kept only as a last-resort net for installs with no defined migration path. When modifying entities:
1. Change entity in [DataModels.kt](app/src/main/java/fi/pp/tee/laivahalytin/data/model/DataModels.kt)
2. Increment version in [AppDatabase.kt](app/src/main/java/fi/pp/tee/laivahalytin/data/database/AppDatabase.kt)
3. Add a `Migration(old, new)` covering the schema change and register it via `addMigrations(...)` in [LaivahalytinApplication.kt](app/src/main/java/fi/pp/tee/laivahalytin/LaivahalytinApplication.kt) — do not rely on destructive fallback for data you want to keep

### Alerts

Notifications fire only from GPS-proximity checks ([AlertService.checkLocationBasedAlerts](app/src/main/java/fi/pp/tee/laivahalytin/service/AlertService.kt)). The per-port `arrivalTimeOffset*` / `departureTimeOffset*` fields on `PortSettings` are display-only offsets applied by [ShipsViewModel.calculateAlertTime](app/src/main/java/fi/pp/tee/laivahalytin/ui/viewmodel/ShipsViewModel.kt) when sorting/labelling rows in the Ships tab — they do not trigger any notification.

### API Time Windows

Port call queries use ±24 hours from current time. Format: ISO 8601.

## Conventions

- **Language:** Finnish UI strings in `res/values/strings.xml`
- **ViewBinding:** Enabled, use `binding.viewId` in fragments/activities
- **Coroutines:** `viewModelScope` / `CoroutineScope(Dispatchers.IO)` for background work
- **Date handling:** `java.util.Date` with Room TypeConverters in [Converters.kt](app/src/main/java/fi/pp/tee/laivahalytin/data/database/Converters.kt)
- **RecyclerView:** All adapters use `ListAdapter` with `DiffUtil.ItemCallback`
- **Comment policy:** Comment non-obvious logic; avoid self-explanatory and diary-style comments

## External API

**Digitraffic Marine API** (`https://meri.digitraffic.fi/`)

- Port calls: `/api/port-call/v1/port-calls?locode={code}&etaFrom={iso8601}`
- Ship locations: `/api/ais/v1/locations?latitude={lat}&longitude={lon}&radius={km}` or `?mmsi={mmsi}`
- Ship metadata: `/api/ais/v1/vessels/{mmsi}`

OpenAPI spec: [Digitraffic-Marine-API-openapi.json](Digitraffic-Marine-API-openapi.json)
