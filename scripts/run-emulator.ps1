$ErrorActionPreference = 'Stop'
$env:ANDROID_AVD_HOME = Join-Path $env:USERPROFILE '.android\avd'
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$emulator = Join-Path $sdk 'emulator\emulator.exe'
if (-not (Test-Path $emulator)) { throw 'Android Emulator 설치가 필요합니다.' }
# Visible emulator is intentional: this script is for the developer to interact with.
& $emulator -avd FloatingScreenTime_API36 -no-snapshot-load
