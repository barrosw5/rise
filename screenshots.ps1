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
#   5. makes the smaller pictures of the README from them (readme-images.ps1)
param(
    # The emulator to start when none is running
    [string]$Avd = "Medium_Phone_API_37.0",
    # Where the pictures are copied to
    [string]$Out = "$PSScriptRoot\screenshots"
)

# Stop if a PowerShell command fails
$ErrorActionPreference = "Stop"
. "$PSScriptRoot\emulator.ps1"

# 1. The Rust library for the emulator
& "$PSScriptRoot\build-rust.ps1" -Emulator

# 2. An emulator running
$serial = Start-RiseEmulator $Avd

# A clean status bar for the pictures: 12:00, full battery, no notification icons
& $Adb -s $serial shell settings put global sysui_demo_allowed 1
& $Adb -s $serial shell am broadcast -a com.android.systemui.demo -e command enter | Out-Null
& $Adb -s $serial shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1200 | Out-Null
& $Adb -s $serial shell am broadcast -a com.android.systemui.demo -e command battery -e level 100 -e plugged false | Out-Null
& $Adb -s $serial shell am broadcast -a com.android.systemui.demo -e command network -e wifi show -e level 4 | Out-Null
& $Adb -s $serial shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false | Out-Null

# 3. Install the app and the test, and run the test
& "$PSScriptRoot\gradlew.bat" :app:installDebug :app:installDebugAndroidTest
if ($LASTEXITCODE -ne 0) { throw "Install failed" }

$result = & $Adb -s $serial shell am instrument -w -e class dev.barrosw5.rise.ScreenshotsTest dev.barrosw5.rise.test/androidx.test.runner.AndroidJUnitRunner
$result | Write-Host
if (-not ($result -match "^OK \(")) { throw "The screenshots test failed (see above)" }

# 4. Copy the pictures to the PC
if (Test-Path $Out) { Remove-Item $Out -Recurse -Force }
New-Item -ItemType Directory -Path $Out | Out-Null
& $Adb -s $serial pull /sdcard/Android/data/dev.barrosw5.rise/files/screenshots/. $Out
& $Adb -s $serial shell am broadcast -a com.android.systemui.demo -e command exit | Out-Null
Write-Host "Done: the pictures are in $Out"

# 5. The smaller pictures of the README, made from these
& "$PSScriptRoot\readme-images.ps1" -Src $Out
