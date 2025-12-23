# Laivahälytin

## 📱 Installation

To install the app on an Android device:

```
.\gradlew.bat assembleRelease

C:\Users\tero\AppData\Local\Android\Sdk\build-tools\36.0.0\apksigner.bat sign --ks "%USERPROFILE%\.android\debug.keystore" --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out app-release-signed.apk app\build\outputs\apk\release\app-release-unsigned.apk

C:\Users\tero\AppData\Local\Android\Sdk\platform-tools\adb.exe install -r app-release-signed.apk
```
