# FerrumOBD Android App (`com.autometrics.ferrumobd`)

Aplicativo Android (API 26+ / Android 8.0–15) em **Kotlin + Jetpack Compose** conectado via **JNI Zero-Copy (`DirectByteBuffer` 4 KB + SeqLock)** ao motor Rust `ferrum-obd` (`libferrum_android_jni.so`), projetado para smartphones e centrais multimídia Android 10 com 1 GB de RAM.

## Recursos Principais
- **Core Rust Multi-ABI:** Empacota `libferrum_android_jni.so` (stripped, 16 KB page-aligned em 64-bit) para `arm64-v8a`, `armeabi-v7a` e `x86_64`.
- **Cockpit & Modo HUD:** Tacômetro `Canvas` zero-alloc, 10 cards em tempo real (MAP, ECT, IAT, Bateria, TPS, tempo de injeção `K7M/D4D`, vMAF, % Etanol Flex, L/h + km/L + DFCO, 0–100 km/h) e modo **HUD espelhado para para-brisa**.
- **Frota Universal (15 perfis):** Cobertura dedicada para **Dacia/Renault `K7M` 1.6 8V** e **`D4D` 1.0 16V** (`ATSP5` K-Line `817AF1`, bloco `21 A0`), além de VAG, Stellantis, GM, Ford, Toyota, Honda, Hyundai/Kia, Nissan e EV BMS.
- **Transportes:** Simulador integrado offline, Bluetooth Classic (RFCOMM SPP), BLE GATT (`FFF0`/`FFE0`) com detector de **Bad Adapters**, e Wi-Fi TCP.
- **AutoMetrics / OBDLog:** Upload 1 Hz compatível com `/OBDLog/upload` (`collector-rs`) e gravação local em `.BRC v2`.

## Compilação

### 1. Recompilar bibliotecas nativas Rust (`.so`) — opcional
Caso altere o código em `../ferrum-obd/`:
```powershell
docker run --rm -v "c:\Users\jerff\Documents\OBDLog:/workspace" -v "C:\Users\jerff\AppData\Local\Android\Sdk\ndk\27.1.12297006\toolchains\llvm\prebuilt\windows-x86_64:/ndk:ro" rust:latest bash -c "tr -d '\r' < /workspace/ferrum-obd/scripts/build-android-jni.sh | bash"
```

### 2. Compilar APK e rodar testes unitários
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "C:\Users\jerff\AppData\Local\Android\Sdk"
cd c:\Users\jerff\Documents\OBDLog\android-app
.\gradlew.bat testDebugUnitTest assembleDebug
```
> Sempre que `assembleDebug` ou `assembleRelease` é executado, o Gradle copia automaticamente o APK para a raiz do projeto em `..\FerrumOBD-debug.apk` (ou `..\FerrumOBD-release.apk`).

### 3. Instalar via ADB
```powershell
adb install -r c:\Users\jerff\Documents\OBDLog\FerrumOBD-debug.apk
```
