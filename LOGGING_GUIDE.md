# API Connection Logging Guide

## What Was Added

I've enhanced the app with comprehensive logging for API connection attempts and failures. Here's what was implemented:

### 1. Network Layer Logging (LaivahalytinApplication.kt)

**OkHttp Logging Interceptor:**
- Full HTTP request/response logging in DEBUG builds
- Basic logging in RELEASE builds
- Custom interceptor that logs:
  - Request URLs
  - Response codes
  - Network errors with full stack traces
  - Connection timeouts (30 seconds for connect, read, write)

**Log Tags:** `DigitrafficAPI`

### 2. Repository Layer Logging

**PortRepository.kt:**
- Detailed logging for port data fetching
- Logs number of ports received and processed
- Error response body logging for troubleshooting

**ShipRepository.kt:**
- Comprehensive logging for port calls fetching
- Ship location API methods with detailed logging
- Database insertion success/failure logging
- Error response body capture

**Log Tags:** `PortRepository`, `ShipRepository`

## How to Test the Logging

### Option 1: Using Android Studio Logcat

1. **Connect your Android device** or start an **Android Emulator**
2. **Install the app:**
   ```bash
   cd "c:\Users\tero\Source\laivahalytin"
   .\gradlew installDebug
   ```
3. **Open Android Studio Logcat** (View → Tool Windows → Logcat)
4. **Filter logs** by entering one of these tags:
   - `DigitrafficAPI` - for network layer logs
   - `PortRepository` - for port-related API calls
   - `ShipRepository` - for ship/port call API calls

5. **Launch the app** and navigate to the Ports tab
6. **Pull to refresh** or wait for automatic API calls
7. **Watch the logs** for connection attempts and responses

### Option 2: Using ADB Command Line

```bash
# Filter for all our custom logs
adb logcat -s DigitrafficAPI:* PortRepository:* ShipRepository:*

# Or filter for specific component
adb logcat -s DigitrafficAPI:*
```

### Option 3: Testing Specific Scenarios

**Test Network Failures:**
1. Turn off WiFi/mobile data while app is running
2. Try to refresh ports
3. Check logs for connection error messages

**Test API Response Issues:**
1. Monitor logs during normal operation
2. Look for HTTP response codes other than 200
3. Check error response body logging

## Expected Log Output

### Successful API Call:
```
D/DigitrafficAPI: Making request to: https://meri.digitraffic.fi/api/v1/metadata/ports
D/PortRepository: Starting to fetch ports from API
D/DigitrafficAPI: Response code: 200 for https://meri.digitraffic.fi/api/v1/metadata/ports
D/PortRepository: API response received - code: 200, successful: true
D/PortRepository: Successfully parsed 45 ports from API response
D/PortRepository: Successfully inserted 45 ports into database
```

### Failed Connection:
```
D/DigitrafficAPI: Making request to: https://meri.digitraffic.fi/api/v1/metadata/ports
E/DigitrafficAPI: Network error for https://meri.digitraffic.fi/api/v1/metadata/ports: timeout
E/PortRepository: Exception occurred while fetching ports: timeout
```

### HTTP Error Response:
```
D/DigitrafficAPI: Making request to: https://meri.digitraffic.fi/api/v1/metadata/ports
D/DigitrafficAPI: Response code: 500 for https://meri.digitraffic.fi/api/v1/metadata/ports
E/PortRepository: Failed to fetch ports: HTTP 500 - Internal Server Error
E/PortRepository: Error response body: {"error": "Service temporarily unavailable"}
```

## Logging Levels

- **DEBUG**: Detailed request/response information (only in debug builds)
- **INFO**: Basic operation status
- **ERROR**: Connection failures, HTTP errors, exceptions

## Performance Impact

- **DEBUG builds**: Full logging enabled, some performance impact expected
- **RELEASE builds**: Minimal logging, optimized for production

## Troubleshooting Common Issues

1. **No logs appearing**: Make sure the app is in DEBUG mode and logs are not filtered out
2. **Connection timeouts**: Check internet connectivity and Digitraffic API status
3. **HTTP 4xx/5xx errors**: Check API endpoint URLs and request parameters
4. **SSL/Certificate errors**: May indicate network security restrictions

## Future Enhancements

The logging framework is now in place for:
- Ship location tracking (AIS data)
- Background WorkManager polling
- Real-time position updates
- Alert triggering mechanisms

All new API integrations should follow the same logging pattern for consistent troubleshooting.
