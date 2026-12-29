# Laivahälytin

Laivahälytin on Android-sovellus, joka ilmoittaa, kun laiva tulee lähellesi. Valitset itse, kuinka läheltä hälytetään, ja voit mykistää laivat, joista et halua ilmoituksia.

Näet sovelluksesta myös lähistön laivat sekä valitsemiesi Suomen satamien saapuvat ja lähtevät alukset. Jos matkustat laivalla, voit käyttää hälytyksissä sen sijaintia puhelimen GPS:n sijaan.

Tämä on harrastusprojekti. Älä käytä sovellusta navigointiin.

<img src="docs/nearby.png" width="300" alt="Lähistöllä-välilehti: lähimmät laivat, niiden etäisyydet ja hälytyskellot">

**In English:** An Android app that notifies you when a ship comes near you. It also lists nearby ships and the arrivals and departures of the Finnish ports you choose. The user interface is in Finnish.

This is a hobby project, provided as is. Do not use it for navigation.

## Building

You need JDK 17 or newer and the Android SDK. Open the project in Android Studio, or set `ANDROID_HOME` and run:

```
./gradlew installDebug   # build and install on a connected device
./gradlew test           # run the unit tests
```

The app runs on Android 8.0 (API 26) or newer. No API keys are needed.

### Release build

The release APK is built unsigned. To sign it with your debug key and install it (Windows command prompt, adjust the build-tools version to the one you have):

```
gradlew.bat assembleRelease

"%LOCALAPPDATA%\Android\Sdk\build-tools\36.0.0\apksigner.bat" sign --ks "%USERPROFILE%\.android\debug.keystore" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out app-release-signed.apk app\build\outputs\apk\release\app-release-unsigned.apk

"%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe" install -r app-release-signed.apk
```

## License

The source code is licensed under the [MIT License](LICENSE).

Ship and port data comes from the Digitraffic Marine API and is not covered by the MIT License. Source: Fintraffic / [digitraffic.fi](https://www.digitraffic.fi/en/), license [CC 4.0 BY](https://creativecommons.org/licenses/by/4.0/). The same applies to the API description in `Digitraffic-Marine-API-openapi.json`.
