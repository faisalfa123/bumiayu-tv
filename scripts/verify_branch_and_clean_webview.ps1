$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
Set-Location $repoRoot

$failures = New-Object System.Collections.Generic.List[string]

function Assert-Condition {
    param(
        [bool]$Condition,
        [string]$Message
    )
    if (-not $Condition) {
        $failures.Add($Message)
        Write-Host "[FAIL] $Message" -ForegroundColor Red
    } else {
        Write-Host "[PASS] $Message" -ForegroundColor Green
    }
}

Write-Host "=== Bumiayu TV v3 Task 1 Verification ===" -ForegroundColor Cyan

# 1. Branch checks
$currentBranch = (& git rev-parse --abbrev-ref HEAD).Trim()
Assert-Condition ($currentBranch -eq "v3-nextgen") "Current git branch is 'v3-nextgen' (got '$currentBranch')"

& git show-ref --verify --quiet refs/heads/legacy-v2
Assert-Condition ($LASTEXITCODE -eq 0) "Local branch 'legacy-v2' exists"

& git show-ref --verify --quiet refs/remotes/origin/legacy-v2
Assert-Condition ($LASTEXITCODE -eq 0) "Remote branch 'origin/legacy-v2' exists"

& git cat-file -e "legacy-v2:tv-hub/index.html" 2>$null
Assert-Condition ($LASTEXITCODE -eq 0) "Branch 'legacy-v2' preserves archived v2 'tv-hub/index.html'"

# 2. Deleted WebView & legacy v2 artifacts on v3-nextgen
$removedPaths = @(
    "tv-hub",
    "tv-hub-android/app/src/main/assets/hub",
    "tv-hub-android/app/src/main/assets/error.html",
    "tv-hub-android/app/src/main/java/com/bumiayu/tvlauncher/WebAppActivity.kt",
    "tv-hub-android/app/src/main/java/com/bumiayu/tvlauncher/VirtualPointerView.kt",
    "INSTALL-OFFLINE.bat",
    "UPDATE-TV.bat",
    "update-tv.ps1",
    "apks_release"
)

foreach ($relPath in $removedPaths) {
    $fullPath = Join-Path $repoRoot $relPath
    Assert-Condition (-not (Test-Path $fullPath)) "Legacy path removed on v3-nextgen: $relPath"
}

# 3. Zero-WebView scan across Android sources and XML
$androidSourceFiles = Get-ChildItem -Path (Join-Path $repoRoot "tv-hub-android/app/src") -Recurse -File -Include *.kt,*.java,*.xml -ErrorAction SilentlyContinue
$forbiddenTokens = @("android.webkit", "WebView", "WebChromeClient", "WebViewClient", "JavascriptInterface", "WebAppActivity")
$webViewHits = New-Object System.Collections.Generic.List[string]

foreach ($file in $androidSourceFiles) {
    $content = Get-Content -Path $file.FullName -Raw
    foreach ($token in $forbiddenTokens) {
        if ($content -match [regex]::Escape($token)) {
            $rel = $file.FullName.Substring($repoRoot.Length + 1)
            $webViewHits.Add("$rel contains '$token'")
        }
    }
}
Assert-Condition ($webViewHits.Count -eq 0) ("Zero WebView references in tv-hub-android/app/src" + ($(if ($webViewHits.Count -gt 0) { " (" + ($webViewHits -join "; ") + ")" } else { "" })))

# 4. Keystore & .gitignore checks
$gitignorePath = Join-Path $repoRoot ".gitignore"
$gitignoreContent = if (Test-Path $gitignorePath) { Get-Content -Path $gitignorePath -Raw } else { "" }
Assert-Condition ($gitignoreContent -match [regex]::Escape(".superpowers/")) ".gitignore keeps '.superpowers/' ignored"
Assert-Condition ($gitignoreContent -match [regex]::Escape("tv-hub-android/keystore/*.jks")) ".gitignore ignores 'tv-hub-android/keystore/*.jks'"
Assert-Condition ($gitignoreContent -match [regex]::Escape("tv-hub-android/keystore/keystore.properties")) ".gitignore ignores 'tv-hub-android/keystore/keystore.properties'"

$examplePropsPath = Join-Path $repoRoot "tv-hub-android/keystore/keystore.properties.example"
Assert-Condition (Test-Path $examplePropsPath) "keystore.properties.example exists"

$jksPath = Join-Path $repoRoot "tv-hub-android/keystore/bumiayu-release-key.jks"
$localPropsPath = Join-Path $repoRoot "tv-hub-android/keystore/keystore.properties"
Assert-Condition ((Test-Path $jksPath) -and ((Get-Item $jksPath).Length -gt 0)) "Permanent PKCS12 keystore exists at tv-hub-android/keystore/bumiayu-release-key.jks"
Assert-Condition (Test-Path $localPropsPath) "Local tv-hub-android/keystore/keystore.properties exists"

if (Test-Path $jksPath) {
    & git check-ignore -q "tv-hub-android/keystore/bumiayu-release-key.jks"
    Assert-Condition ($LASTEXITCODE -eq 0) "bumiayu-release-key.jks is git-ignored"
}
if (Test-Path $localPropsPath) {
    & git check-ignore -q "tv-hub-android/keystore/keystore.properties"
    Assert-Condition ($LASTEXITCODE -eq 0) "keystore.properties is git-ignored"
}

$opensslExe = "C:\Program Files\Git\usr\bin\openssl.exe"
if ((Test-Path $jksPath) -and (Test-Path $localPropsPath) -and (Test-Path $opensslExe)) {
    $propsLines = Get-Content -Path $localPropsPath
    $storePass = ""
    foreach ($line in $propsLines) {
        if ($line -match "^\s*storePassword\s*=\s*(.+)$") {
            $storePass = $Matches[1].Trim()
        }
    }
    Assert-Condition ($storePass.Length -ge 12) "keystore.properties defines a strong storePassword"
    if ($storePass.Length -gt 0) {
        $prevEap = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        $null = & $opensslExe pkcs12 -in $jksPath -passin "pass:$storePass" -noout -info 2>&1
        $opensslExit = $LASTEXITCODE
        $ErrorActionPreference = $prevEap
        Assert-Condition ($opensslExit -eq 0) "OpenSSL validates PKCS12 keystore integrity and password"
    }
}

# 5. Gradle & Manifest checks
$rootGradlePath = Join-Path $repoRoot "tv-hub-android/build.gradle.kts"
$rootGradle = if (Test-Path $rootGradlePath) { Get-Content -Path $rootGradlePath -Raw } else { "" }
Assert-Condition ($rootGradle -match 'id\("com\.android\.application"\)\s+version\s+"8\.2\.2"') "Root build.gradle.kts uses AGP 8.2.2"
Assert-Condition ($rootGradle -match 'id\("org\.jetbrains\.kotlin\.android"\)\s+version\s+"1\.9\.22"') "Root build.gradle.kts uses Kotlin 1.9.22"

$appGradlePath = Join-Path $repoRoot "tv-hub-android/app/build.gradle.kts"
$appGradle = if (Test-Path $appGradlePath) { Get-Content -Path $appGradlePath -Raw } else { "" }
Assert-Condition ($appGradle -match 'namespace\s*=\s*"com\.bumiayu\.tvlauncher"') "App build.gradle.kts sets namespace com.bumiayu.tvlauncher"
Assert-Condition ($appGradle -match 'compileSdk\s*=\s*34') "App build.gradle.kts sets compileSdk = 34"
Assert-Condition ($appGradle -match 'minSdk\s*=\s*21') "App build.gradle.kts sets minSdk = 21"
Assert-Condition ($appGradle -match 'targetSdk\s*=\s*33') "App build.gradle.kts sets targetSdk = 33"
Assert-Condition ($appGradle -match 'versionCode\s*=\s*300') "App build.gradle.kts sets versionCode = 300"
Assert-Condition ($appGradle -match 'versionName\s*=\s*"3\.0\.0"') "App build.gradle.kts sets versionName = 3.0.0"
Assert-Condition ($appGradle -match 'storeType\s*=\s*"PKCS12"') "App build.gradle.kts configures storeType = PKCS12"
$signingMatches = [regex]::Matches($appGradle, 'signingConfig\s*=\s*signingConfigs\.getByName\("release"\)')
Assert-Condition ($signingMatches.Count -ge 2) "App build.gradle.kts assigns release signingConfig to both release and debug buildTypes"
Assert-Condition ($appGradle -match 'BUMIAYU_KEYSTORE_PATH' -and $appGradle -match 'BUMIAYU_KEYSTORE_PASSWORD' -and $appGradle -match 'BUMIAYU_KEY_ALIAS' -and $appGradle -match 'BUMIAYU_KEY_PASSWORD') "App build.gradle.kts supports BUMIAYU_KEYSTORE_* env vars"
Assert-Condition ($appGradle -match 'isUniversalApk\s*=\s*true') "App build.gradle.kts enables universal APK split"

$requiredDeps = @(
    "androidx.recyclerview:recyclerview:1.3.2",
    "androidx.media3:media3-exoplayer:1.3.1",
    "androidx.media3:media3-exoplayer-hls:1.3.1",
    "androidx.media3:media3-exoplayer-dash:1.3.1",
    "androidx.media3:media3-ui:1.3.1",
    "com.squareup.okhttp3:okhttp:4.12.0",
    "com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0",
    "junit:junit:4.13.2"
)
foreach ($dep in $requiredDeps) {
    Assert-Condition ($appGradle -match [regex]::Escape($dep)) "App build.gradle.kts declares dependency: $dep"
}

# 6. Zero em-dash check on created/modified files
$emDashChar = [string][char]0x2014
$checkedFiles = @(
    ".gitignore",
    "scripts/verify_branch_and_clean_webview.ps1",
    "tv-hub-android/keystore/keystore.properties.example",
    "tv-hub-android/build.gradle.kts",
    "tv-hub-android/settings.gradle.kts",
    "tv-hub-android/app/build.gradle.kts",
    "tv-hub-android/app/src/main/AndroidManifest.xml",
    "tv-hub-android/app/src/main/java/com/bumiayu/tvlauncher/MainActivity.kt"
)
foreach ($relFile in $checkedFiles) {
    $fp = Join-Path $repoRoot $relFile
    if (Test-Path $fp) {
        $raw = Get-Content -Path $fp -Raw
        Assert-Condition (-not $raw.Contains($emDashChar)) "Zero em-dash characters in $relFile"
    }
}

Write-Host ""
if ($failures.Count -gt 0) {
    Write-Host "Verification FAILED with $($failures.Count) issue(s)." -ForegroundColor Red
    exit 1
}

Write-Host "All Task 1 checks PASSED!" -ForegroundColor Green
exit 0
