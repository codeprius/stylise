# Builds Stylise and installs it on your phone and watch.
# Run:  powershell -ExecutionPolicy Bypass -File install.ps1
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$sdk = @($env:ANDROID_HOME, "$env:LOCALAPPDATA\Android\Sdk", "$HOME\Android\Sdk") | Where-Object { $_ -and (Test-Path "$_\platform-tools\adb.exe") } | Select-Object -First 1
if (-not $sdk) { throw "Android SDK not found. Install Android Studio, open it once, then run this again." }
if (-not (Test-Path local.properties)) { "sdk.dir=" + ($sdk -replace '\\', '/') | Set-Content local.properties -Encoding ascii }
if (-not $env:JAVA_HOME) {
    $java = @("$env:ProgramFiles\Android\Android Studio\jbr", "$env:LOCALAPPDATA\Programs\Android Studio\jbr") | Where-Object { Test-Path $_ } | Select-Object -First 1
    if ($java) { $env:JAVA_HOME = $java }
}
$adb = "$sdk\platform-tools\adb.exe"

Write-Host "Building both apps (the first time downloads a few hundred MB)..."
& .\gradlew.bat :phone:assembleDebug :wear:assembleDebug
if ($LASTEXITCODE -ne 0) { throw "The build failed. Copy the lines above that start with 'e:' or 'What went wrong'." }

$devices = & $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "\tdevice$" } | ForEach-Object { ($_ -split "\t")[0] }
if (-not $devices) { throw "Built, but no phone or watch is connected. Connect them (see README) and run this again." }
$got = @()
foreach ($d in $devices) {
    $kind = & $adb -s $d shell getprop ro.build.characteristics
    if ($kind -match "watch") { $m = "wear"; $n = "watch" } else { $m = "phone"; $n = "phone" }
    Write-Host "Installing on your $n ($d)..."
    & $adb -s $d install -r "$m\build\outputs\apk\debug\$m-debug.apk"
    if ($LASTEXITCODE -ne 0) { throw "Stylise did not install on your $n. Copy the lines above." }
    $now = & $adb -s $d shell dumpsys package com.tree.slipring.studio | Select-String "versionName" | Select-Object -First 1
    Write-Host "  Your $n now has: $("$now".Trim())"
    $got += $n
}
foreach ($n in "phone", "watch") { if ($got -notcontains $n) { Write-Warning "Your $n was not connected, so it still has the old version. Connect it and run this again." } }
Write-Host "Done. Open Stylise on your phone and tap Put on watch once."
