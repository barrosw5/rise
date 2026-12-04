# Helpers shared by screenshots.ps1 and ui-tests.ps1. They are not run directly: the other
# scripts load this file with   . "$PSScriptRoot\emulator.ps1"

$Sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$Adb = "$Sdk\platform-tools\adb.exe"
$EmulatorExe = "$Sdk\emulator\emulator.exe"

# The serial of a running emulator ("emulator-5554"), or nothing
function Get-EmulatorSerial {
    $line = & $Adb devices | Select-String "^(emulator-\d+)\s+device"
    if ($line) { return $line.Matches[0].Groups[1].Value }
}

# Makes sure an emulator is running (starting it if needed) and returns its serial. It also
# sets ANDROID_SERIAL, so Gradle installs only there: with a phone plugged in too, it would
# otherwise install on both.
function Start-RiseEmulator([string]$Avd) {
    $serial = Get-EmulatorSerial
    if (-not $serial) {
        Write-Host "Starting the emulator $Avd ..."
        Start-Process $EmulatorExe -ArgumentList "-avd", $Avd, "-no-snapshot-save", "-no-audio"
        # Wait until it shows up, and then until Android has finished starting
        while (-not ($serial = Get-EmulatorSerial)) { Start-Sleep -Seconds 3 }
        while ((& $Adb -s $serial shell getprop sys.boot_completed).Trim() -ne "1") { Start-Sleep -Seconds 3 }
    }
    Write-Host "Using $serial"
    $env:ANDROID_SERIAL = $serial
    return $serial
}
