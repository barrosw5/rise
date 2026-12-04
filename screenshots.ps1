# Takes the screenshots of the app on the ANDROID EMULATOR (never on the phone, so your own
# data is not touched): the main screens, light and dark, English and Portuguese.
#
#   .\screenshots.ps1
#
# The pictures end up in the "screenshots" folder (not tracked by Git). What it does:
#   1. builds the Rust library for the emulator (x86_64) as well
#   2. starts the emulator, if none is running
#   3. installs the app and the test, and runs ScreenshotsTest (it opens each screen with
#      the demo data from DemoData.kt and photographs it)
#   4. copies the pictures to the PC
param(
    # The emulator to start when none is running
    [string]$Avd = "Medium_Phone_API_37.0",
    # Where the pictures are copied to
    [string]$Out = "$PSScriptRoot\screenshots"
)

# Stop if a PowerShell command fails
$ErrorActionPreference = "Stop"

$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$adb = "$sdk\platform-tools\adb.exe"
$emulator = "$sdk\emulator\emulator.exe"

# The serial of a running emulator ("emulator-5554"), or nothing
function Get-EmulatorSerial {
    $line = & $adb devices | Select-String "^(emulator-\d+)\s+device"
    if ($line) { return $line.Matches[0].Groups[1].Value }
}

# 1. The Rust library for the emulator
& "$PSScriptRoot\build-rust.ps1" -Emulator

# 2. An emulator running
$serial = Get-EmulatorSerial
if (-not $serial) {
    Write-Host "Starting the emulator $Avd ..."
    Start-Process $emulator -ArgumentList "-avd", $Avd, "-no-snapshot-save", "-no-audio"
    # Wait until it shows up, and then until Android has finished starting
    while (-not ($serial = Get-EmulatorSerial)) { Start-Sleep -Seconds 3 }
    while ((& $adb -s $serial shell getprop sys.boot_completed).Trim() -ne "1") { Start-Sleep -Seconds 3 }
}
Write-Host "Using $serial"

# With a phone plugged in too, Gradle would install on both. This makes it use only the emulator.
$env:ANDROID_SERIAL = $serial

# A clean status bar for the pictures: 12:00, full battery, no notification icons
& $adb -s $serial shell settings put global sysui_demo_allowed 1
& $adb -s $serial shell am broadcast -a com.android.systemui.demo -e command enter | Out-Null
& $adb -s $serial shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1200 | Out-Null
& $adb -s $serial shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false | Out-Null
& $adb -s $serial shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 | Out-Null
& $adb -s $serial shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false | Out-Null

# 3. Install the app and the test, and run the test
& "$PSScriptRoot\gradlew.bat" :app:installDebug :app:installDebugAndroidTest
if ($LASTEXITCODE -ne 0) { throw "Install failed" }

$result = & $adb -s $serial shell am instrument -w -e class dev.barrosw5.rise.ScreenshotsTest dev.barrosw5.rise.test/androidx.test.runner.AndroidJUnitRunner
$result | Write-Host
if (-not ($result -match "^OK \(")) { throw "The screenshots test failed (see above)" }

# 4. Copy the pictures to the PC
if (Test-Path $Out) { Remove-Item $Out -Recurse -Force }
New-Item -ItemType Directory -Path $Out | Out-Null
& $adb -s $serial pull /sdcard/Android/data/dev.barrosw5.rise/files/screenshots/. $Out
& $adb -s $serial shell am broadcast -a com.android.systemui.demo -e command exit | Out-Null
Write-Host "Done: the pictures are in $Out"
