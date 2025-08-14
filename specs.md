# Laivahälytin App (name to be decided)

Laivahälytin is a native Android app. It utilized Digitraffic Marine API for ship real time port calls (and AIS data?). See [OpenAPI spec](Digitraffic-Marine-API-openapi.json) of the API. It will alert the user using audible and visible notifications on the Android device when a ship position fulfills the criteria set by the user.

## Features

### Port selection

The user can select ports from a list of ports.

For each selected port, the user can set alerting settings:

1. For a ship entering the port:
    1. How much before the estimated arrival time should there be an alert (in hours and minutes).
    2. When the distance of the ship to the user's current location is less than the specified distance in km.
2. For a ship leaving a port:
    1. How much before or after the departure time there should be an alert (in hours and minutes).
    2. When the distance of the ship to the user's current location is less than the specified distance in km. (This distance may be different than for an entering ship.)

Configured alerts can be disabled.

### Alerting

When the alerting criteria set by the user triggers an alert, the Android device should alert using audible and visible notifications. This should happen even when the app is in the background or the phone screen is off.

The notification should show:
- Name of the ship
- Is it entering or leaving a port, and which port
- Current arrival/departure time

After an alert has been triggered and the user acknowledges it, the same ship should not trigger an alert for that port and direction (entering/leaving) anymore. An exception to this rule is if the data from the API changes in such a way that the ship would not trigger an alert anymore. After such a state, when the alerting criteria is met again, then it's OK to alert the user. For example if the estimated arrival time is postponed after an alert has been triggered for an earlier estimated arrival time.

### Background polling

Even when the app is in the background, or the phone screen is off, it should keep on polling the Digitraffic API. Frequency of ~5 minutes is OK. For AIS data, it should query the ships that are close to the alert threshold based on arrival and departure times. If there are no alerts configured, or all alerts are disabled, polling should not happen.

## Users of the app

The app is for personal hobby use and Play store integration is not required. It's OK to use whatever is the simplest way to get the app to one Android device.

## Technical specs

### Development Platform
- **Android Studio** - Primary IDE for Android development
- **Kotlin** - Primary programming language (modern, concise, and fully interoperable with Java)
- **Minimum SDK**: API 26 (Android 8.0) - for broader device compatibility while supporting modern features
- **Target SDK**: API 34 (Android 14) - latest stable version

### Architecture & Framework
- **MVVM (Model-View-ViewModel)** architecture pattern
- **Android Architecture Components**:
  - **LiveData** - for reactive UI updates
  - **ViewModel** - for UI-related data handling
  - **Room Database** - for local data persistence (port settings, alert history)
  - **WorkManager** - for background data polling and scheduling
- **Data Binding** - for binding UI components to data sources

### Networking & API Integration
- **Retrofit2** - for REST API calls to Digitraffic Marine API
- **OkHttp3** - HTTP client with interceptors for logging and error handling
- **Gson** - JSON serialization/deserialization
- **Coroutines** - for asynchronous operations and API calls

### Background Processing & Notifications
- **WorkManager** - for periodic background polling (every ~5 minutes)
- **Android Notification API** - for local notifications
- **Foreground Service** - to ensure background processing continues when app is not active
- **AlarmManager** (fallback) - for critical time-based alerts

### Location Services
- **Google Play Services Location API** - for user's current location
- **FusedLocationProviderClient** - for efficient location updates

### UI Components
- **Material Design 3** - for modern, consistent UI
- **RecyclerView** - for displaying lists of ports and ships
- **ViewPager2 with Fragments** - for tabbed interface (ports, settings, alerts)
- **Navigation Component** - for app navigation

### Permissions Required
- `INTERNET` - for API calls
- `ACCESS_FINE_LOCATION` - for user location
- `ACCESS_BACKGROUND_LOCATION` - for location access when app is not active
- `WAKE_LOCK` - to keep device awake for critical notifications
- `VIBRATE` - for notification vibration
- `FOREGROUND_SERVICE` - for background polling
- `POST_NOTIFICATIONS` (API 33+) - for notification permissions

### Data Storage
- **SharedPreferences** - for simple app settings
- **Room Database** - for complex data (user preferences, alert configurations, ship tracking history)

### Testing
- **JUnit 4** - for unit testing
- **Espresso** - for UI testing
- **MockWebServer** - for API testing

### Build Configuration
- **Gradle Kotlin DSL** - for build configuration
- **ProGuard/R8** - for code obfuscation and optimization in release builds

### Key Libraries Dependencies
```kotlin
// Networking
implementation 'com.squareup.retrofit2:retrofit:2.9.0'
implementation 'com.squareup.retrofit2:converter-gson:2.9.0'
implementation 'com.squareup.okhttp3:logging-interceptor:4.11.0'

// Architecture Components
implementation 'androidx.lifecycle:lifecycle-viewmodel-ktx:2.7.0'
implementation 'androidx.lifecycle:lifecycle-livedata-ktx:2.7.0'
implementation 'androidx.room:room-runtime:2.5.0'
implementation 'androidx.room:room-ktx:2.5.0'
implementation 'androidx.work:work-runtime-ktx:2.8.1'

// UI
implementation 'androidx.recyclerview:recyclerview:1.3.1'
implementation 'androidx.viewpager2:viewpager2:1.0.0'
implementation 'com.google.android.material:material:1.9.0'
implementation 'androidx.navigation:navigation-fragment-ktx:2.6.0'

// Location
implementation 'com.google.android.gms:play-services-location:21.0.1'

// Coroutines
implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3'
```

### Deployment
- **Debug APK** - for personal installation via ADB or direct file transfer
- **Signed Release APK** - for secure distribution
- No Google Play Store publication required