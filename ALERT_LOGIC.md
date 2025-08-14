# Alert Logic Implementation

## Overview

The Laivahälytin app now has a fully functional time-based alert system that monitors ship arrivals and departures at selected ports and triggers notifications based on user-configured timing preferences.

## Recent Fixes

### API Model Corrections
- **Fixed discharge field**: Changed from `Boolean?` to `Int?` to match API specification (values 1-4)
- **Fixed portCallId field**: Changed from `String` to `Long` to match API specification (int64 format)
- **Fixed agentInfo field**: Changed from single object to `List<ApiAgentInfo>?` to match API specification (array format)
- **Updated ApiAgentInfo**: Added missing `portCallDirection` field and corrected `role` field type from String to Int
- **Fixed vessel name field**: Changed from `shipName` to `vesselName` to match API specification

### Date Parsing Improvements
- **Enhanced ISO 8601 support**: Updated date parsing to handle timezone offsets (e.g., `+00:00`) in addition to UTC 'Z' format
- **Robust parsing**: Uses Java 8 `Instant.parse()` and `ZonedDateTime.parse()` for better ISO 8601 compatibility
- **API format support**: Now correctly parses API dates like `"2025-08-09T17:10:00.000+00:00"`

These fixes resolve JSON parsing errors when calling the Digitraffic port-calls API

### Immediate Alert Checking
- **App startup**: Alerts are checked immediately when the app is opened (no 15-minute wait)
- **Settings configuration**: When user configures alert settings for a port, alerts are checked immediately for that port
- **Port selection**: When user selects a port with existing alert settings, alerts are checked immediately
- **Background processing**: Continues to run every 15 minutes via WorkManager for ongoing monitoring

## How It Works

### 1. Data Collection

The system uses the Digitraffic Marine API's port-calls endpoint:
- **API Endpoint**: `https://meri.digitraffic.fi/api/v1/port-calls/{portCode}`
- **Data Source**: `portAreaDetails` section containing timing information
- **Time Fields Used**:
  - **ATA** (Actual Time of Arrival) - when ship has actually arrived
  - **ETA** (Estimated Time of Arrival) - when ship is expected to arrive
  - **ATD** (Actual Time of Departure) - when ship has actually departed
  - **ETD** (Estimated Time of Departure) - when ship is expected to depart

### 2. Alert Triggering Logic

#### Arrival Alerts
- Uses **ATA** if available (ship has arrived), otherwise **ETA** (ship is expected)
- Triggers when: `current_time >= (arrival_time - user_offset) AND current_time < arrival_time`
- User can configure offset in hours and minutes (e.g., "Alert me 1 hour 30 minutes before arrival")

#### Departure Alerts
- Uses **ATD** if available (ship has departed), otherwise **ETD** (ship is expected)
- Supports both before and after departure alerts:
  - **Negative offset** (e.g., -30 minutes): Alert before departure
  - **Positive offset** (e.g., +15 minutes): Alert after departure
- Triggering logic adjusts based on offset sign

### 3. Alert Deduplication

To prevent spam, the system implements smart deduplication:
- Each port call gets a unique ID: `{portCallId}_{portAreaCode}_{eventType}`
- System tracks alert history in `alert_history` table
- Re-alerts only if estimated time changes significantly (>30 minutes difference)
- This handles cases where ship schedules are updated

### 4. Background Processing

- **WorkManager** schedules periodic checks every 15 minutes
- **ShipTrackingWorker** executes the alert checking logic
- Only processes ports with enabled alerts (performance optimization)
- Continues working even when app is backgrounded or device is sleeping

### 5. Immediate Alert Checking

The system provides immediate feedback to users through:

#### App Startup (LaivahalytinApplication.onCreate())
```kotlin
// Check for alerts immediately when app starts
checkAlertsImmediately()
```

#### Settings Configuration (PortSettingsViewModel.savePortSettings())
```kotlin
// If alerts are enabled, check for alerts immediately
if (hasEnabledAlerts) {
    app.checkPortAlertsImmediately(settings.portId)
}
```

#### Port Selection (PortSelectionViewModel.togglePortSelection())
```kotlin
// Check if there are existing alert settings, and if so, trigger immediate alert check
val existingSettings = portSettingsDao.getPortSettings(port.portId)
if (existingSettings != null && (existingSettings.arrivalAlertEnabled || existingSettings.departureAlertEnabled)) {
    app.checkPortAlertsImmediately(port.portId)
}
```

### 6. Notifications

Rich notifications include:
- Ship name
- Port name and area
- Event type (arriving/departing)
- Formatted time information
- Vibration pattern for attention

## Configuration

Users configure alerts per port with:
- **Enable/disable** arrival and departure alerts separately
- **Time offsets** for when to trigger alerts relative to ship timing
- **Distance thresholds** (for future location-based alerts)

## Technical Architecture

### Key Classes

1. **AlertService** (`AlertService.kt`)
   - Main alert logic coordinator
   - Fetches port calls from API
   - Evaluates timing conditions
   - Triggers notifications

2. **ShipTrackingWorker** (`ShipTrackingWorker.kt`)
   - WorkManager-based background processor
   - Scheduled every 15 minutes
   - Handles exceptions gracefully

3. **NotificationService** (`NotificationService.kt`)
   - Creates and displays system notifications
   - Handles notification styling and behavior

### Database Tables

- **port_settings**: User alert preferences per port
- **alert_history**: Tracks triggered alerts for deduplication
- **port_calls**: Caches ship arrival/departure data

## Testing

The system includes:
- Unit tests for AlertService functionality
- Debug method `testAlertsForPort()` for manual testing
- Comprehensive logging for troubleshooting

## Future Enhancements

1. **Distance-based alerts**: Using GPS location and ship positions
2. **Advanced filtering**: Alert only for specific ship types or sizes
3. **Alert management UI**: View, acknowledge, or snooze alerts
4. **Push notifications**: For real-time updates beyond periodic polling
5. **Multiple port area support**: Handle complex ports with multiple areas
