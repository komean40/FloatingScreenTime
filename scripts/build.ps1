param([string[]]$Tasks = @('assembleDebug', 'testDebugUnitTest', 'lintDebug'))
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$buildJdkPath = 'C:\Program Files\Microsoft\jdk-17.0.21.21-hotspot'
if (Test-Path "$buildJdkPath\bin\java.exe") { $env:JAVA_HOME = $buildJdkPath }
if (-not $env:JAVA_HOME) { throw 'JAVA_HOME 또는 Microsoft JDK 17이 필요합니다.' }
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$env:Path = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:Path"
Push-Location $projectRoot
try {
    & .\gradlew.bat @Tasks --console=plain --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "Gradle 실패: $LASTEXITCODE" }
} finally { Pop-Location }

