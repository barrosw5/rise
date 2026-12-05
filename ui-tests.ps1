# Runs the UI tests of the app on the ANDROID EMULATOR (never on the phone, so your own data
# is not touched):
#
#   .\ui-tests.ps1
#
# What it does:
#   1. builds the Rust library for the emulator (x86_64) as well
#   2. starts the emulator, if none is running
#   3. runs every test in app/src/androidTest except the screenshots robot (that one has
#      its own script, screenshots.ps1)
#
# The report is in app\build\reports\androidTests\connected\debug\index.html
param(
    # The emulator to start when none is running
    [string]$Avd = "Medium_Phone_API_37.0"
)

# Stop if a PowerShell command fails
$ErrorActionPreference = "Stop"
. "$PSScriptRoot\emulator.ps1"

& "$PSScriptRoot\build-rust.ps1" -Emulator
Start-RiseEmulator $Avd | Out-Null

& "$PSScriptRoot\gradlew.bat" :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.notClass=dev.barrosw5.rise.ScreenshotsTest"
if ($LASTEXITCODE -ne 0) { throw "The UI tests failed (see the report above)" }
Write-Host "The UI tests passed"
