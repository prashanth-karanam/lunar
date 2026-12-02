$ErrorActionPreference = "Stop"
$env:PATH = "$env:USERPROFILE\.cargo\bin;$env:PATH"

Write-Host "=== 1. Running Rust DSP & Brain Tests ==="
Set-Location "$PSScriptRoot\rust"
cargo test --workspace

Write-Host "=== 2. Building Rust JNI Libraries (.so) ==="
$targets = @(
    @{ Triple = "aarch64-linux-android"; Abi = "arm64-v8a" },
    @{ Triple = "armv7-linux-androideabi"; Abi = "armeabi-v7a" },
    @{ Triple = "x86_64-linux-android"; Abi = "x86_64" }
)
foreach ($t in $targets) {
    cargo build --release -p lunar-jni --target $t.Triple
    $dest = "$PSScriptRoot\android\app\src\main\jniLibs\$($t.Abi)"
    New-Item -ItemType Directory -Force -Path $dest | Out-Null
    Copy-Item "target\$($t.Triple)\release\liblunar_jni.so" "$dest\liblunar_jni.so" -Force
}

Write-Host "=== 3. Building Lunar Android Debug APK ==="
Set-Location "$PSScriptRoot\android"
.\gradlew.bat testDebugUnitTest assembleDebug
Write-Host "BUILD COMPLETE: $PSScriptRoot\android\app\build\outputs\apk\debug\app-debug.apk"
