# Google Play 업로드용 AAB를 만든다. 업로드 키가 없으면 먼저 만든다.
# 비밀번호는 이 창에서만 입력하며 파일로 저장하지 않는다.
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$buildJdkPath = 'C:\Program Files\Microsoft\jdk-17.0.21.21-hotspot'
if (Test-Path "$buildJdkPath\bin\java.exe") { $env:JAVA_HOME = $buildJdkPath }
if (-not $env:JAVA_HOME) { throw 'JAVA_HOME 또는 Microsoft JDK 17이 필요합니다.' }
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$keytool = "$env:JAVA_HOME\bin\keytool.exe"
$keyFolder = Join-Path $env:USERPROFILE 'AndroidKeys'
$keystore = Join-Path $keyFolder 'floatick-upload.jks'
function Read-KeyPassword([string]$Prompt) {
    $secure = Read-Host $Prompt -AsSecureString
    return (New-Object System.Net.NetworkCredential('', $secure)).Password
}
Push-Location $projectRoot
try {
    if (Test-Path $keystore) {
        $env:UPLOAD_KEY_PASSWORD = Read-KeyPassword '업로드 키 비밀번호'
    } else {
        Write-Host '업로드 키를 새로 만듭니다. 비밀번호(6자 이상)를 정해 안전한 곳에 보관하세요.'
        $env:UPLOAD_KEY_PASSWORD = Read-KeyPassword '새 비밀번호'
        if ($env:UPLOAD_KEY_PASSWORD.Length -lt 6) { throw '비밀번호는 6자 이상이어야 합니다.' }
        if ($env:UPLOAD_KEY_PASSWORD -cne (Read-KeyPassword '새 비밀번호 확인')) { throw '비밀번호가 서로 다릅니다.' }
        New-Item -ItemType Directory -Force $keyFolder | Out-Null
        & $keytool -genkeypair -keystore $keystore -storetype PKCS12 -alias upload -keyalg RSA -keysize 4096 `
            -validity 10000 -dname 'CN=Floatick' -storepass:env UPLOAD_KEY_PASSWORD
        if ($LASTEXITCODE -ne 0) { throw "업로드 키 생성 실패: $LASTEXITCODE" }
    }
    $env:UPLOAD_KEYSTORE = $keystore
    & .\gradlew.bat bundleRelease --console=plain --no-daemon
    if ($LASTEXITCODE -ne 0) { throw "Gradle 실패: $LASTEXITCODE" }
    Write-Host "완료: $projectRoot\app\build\outputs\bundle\release\app-release.aab"
    Write-Host "업로드 키: $keystore (파일과 비밀번호를 함께 백업하세요)"
} finally {
    Remove-Item Env:UPLOAD_KEY_PASSWORD, Env:UPLOAD_KEYSTORE -ErrorAction SilentlyContinue
    Pop-Location
}
