# Location-Based Alert Implementation

## Overview

This implementation adds location-based alerts to the Laivahälytin app. The system now monitors ships within a configurable radius from the user's current location and triggers alerts when ships are nearby.

## Key Features

### 1. Location Service (`LocationService.kt`)
- **User Location Retrieval**: Uses Google Play Services FusedLocationProviderClient for accurate location
- **Permission Handling**: Checks for location permissions before attempting to get location
- **Smart Caching**: Uses last known location if it's recent (less than 5 minutes old) for better performance
- **Distance Calculations**: Implements Haversine formula for accurate distance calculations
- **Error Handling**: Graceful handling of permission denials and location service errors

### 2. Enhanced Alert Service
- **Integration Point**: Location-based alerts are checked after time-based alerts in `checkAllPortAlerts()`
- **Radius Configuration**: Respects the `alertDistanceKm` setting from app settings
- **Zero Radius Handling**: Skips location-based alerts when radius is set to 0 (as specified in requirements)
- **Deduplication**: Prevents duplicate alerts for the same ship within 1 hour
- **Area-Based Ship Query**: Uses the Digitraffic API's area-based ship location endpoint

### 3. Database Enhancements
- **New DAO Method**: Added `getRecentAlert()` method to `AlertHistoryDao` for checking recent location-based alerts
- **Alert History Integration**: Location-based alerts are saved with `eventType = "location"`

## How It Works

### Flow
1. **Configuration Check**: System checks if location-based alerts are enabled (radius > 0)
2. **Location Retrieval**: Gets user's current location using GPS/network
3. **Ship Query**: Queries the Digitraffic API for ships within the configured radius
4. **Distance Verification**: Double-checks that each ship is actually within the alert radius
5. **Deduplication**: Checks if we've already alerted for this ship recently
6. **Alert Trigger**: Shows notification and saves to alert history

### API Integration
- **Endpoint**: Uses `/api/ais/v1/locations` with latitude, longitude, and radius parameters
- **Time Range**: Queries for ship locations from the last 30 minutes
- **Ship Filtering**: Only includes ships with speed >= 1.0 knots (moving ships)

### Alert Format
Location-based alerts show:
- Ship name (or "Alus {MMSI}" if name unavailable)
- "Lähellä sijaintiasi" (Near your location) with distance in km
- Standard notification format with vibration

## Configuration

### User Settings
- **Alert Distance**: Configurable in Settings tab (0-1000 km)
- **Value 0**: Disables location-based alerts completely
- **Default**: 10 km radius

### Permissions Required
- `ACCESS_FINE_LOCATION`: For getting user's current location
- `ACCESS_BACKGROUND_LOCATION`: For location access when app is backgrounded (API 29+)

## Technical Details

### Dependencies Added
- `kotlinx-coroutines-play-services`: For await() support with Google Play Services Tasks
- Uses existing `play-services-location` dependency

### Performance Considerations
- **Location Caching**: Uses last known location if recent enough
- **Background Execution**: Runs as part of existing WorkManager periodic task
- **Error Resilience**: Location failures don't affect time-based alerts
- **Minimal Battery Impact**: Only requests location during scheduled checks (every 15 minutes)

### Alert Deduplication
- **Unique ID Format**: `"location_{mmsi}_{distance}"`
- **Time Window**: 1 hour cooldown per ship
- **Distance Threshold**: Only alerts if ship is actually within radius

## Testing

To test location-based alerts:

1. **Enable Location Services**: Ensure location permissions are granted
2. **Set Alert Distance**: Configure a reasonable radius (e.g., 10-50 km) in Settings
3. **Wait for Background Check**: System checks every 15 minutes via WorkManager
4. **Manual Trigger**: Call `checkAlertsImmediately()` for immediate testing

### Debug Logging
Look for log entries with tag "LocationService" and "AlertService" to monitor:
- Location retrieval success/failure
- Ship query results
- Alert trigger decisions

## Integration Points

### Background Worker
- Location-based alerts integrated into existing `ShipTrackingWorker`
- No additional worker needed
- Runs after time-based alert processing

### Notification System
- Uses existing `NotificationService`
- Same notification channel and styling
- Unique identifier for location-based alerts

### Alert History
- Location-based alerts saved with `portId = "location"`
- `eventType = "location"`
- Visible in alerts tab alongside time-based alerts

## Future Enhancements

Possible improvements for location-based alerts:

1. **Geofencing**: Use Android's geofencing API for more efficient background monitoring
2. **Ship Type Filtering**: Alert only for specific types of ships (cargo, passenger, etc.)
3. **Direction Awareness**: Alert based on ship heading (approaching vs. departing)
4. **Smart Frequency**: Adjust alert frequency based on ship density
5. **Location History**: Track and learn from user movement patterns
6. **Multiple Zones**: Support for different alert radii for different ship types

## Error Scenarios

The implementation handles these error cases gracefully:

- **No Location Permission**: Skips location-based alerts, logs warning
- **Location Service Unavailable**: Falls back gracefully, doesn't affect time-based alerts
- **API Failure**: Logs error, continues with next scheduled check
- **Network Issues**: Handled by existing retry mechanisms
- **Invalid Coordinates**: Validation prevents crashes

All errors are logged with appropriate severity levels for debugging.
