param(
    [string]$Serial = 'emulator-5554',
    [string]$Avd = 'AKTimeLab',
    [string]$VoiceFixtures
)
$ErrorActionPreference='Stop'
if ($Serial -notmatch '^emulator-[0-9]+$') { throw 'Emulator serial required' }
$identity = (adb -s $Serial emu avd name | Select-Object -First 1).Trim()
$guest = (adb -s $Serial shell getprop ro.kernel.qemu).Trim()
$api = (adb -s $Serial shell getprop ro.build.version.sdk).Trim()
$ready = (adb -s $Serial shell getprop sys.boot_completed).Trim()
if ($identity -ne $Avd -or $guest -ne '1' -or $ready -ne '1' -or $api -ne '37') {
    throw 'Expected the isolated Android 37 lab AVD'
}
# AGP 9.5.3 removes items from an immutable list with --serial.
# ConnectedDeviceProvider filters by ANDROID_SERIAL before installation.
$prior = $env:ANDROID_SERIAL
$env:ANDROID_SERIAL = $Serial
try {
    Write-Output "Instrumentation target $Serial / $identity / API $api"
    $parameters = @('connectedDebugAndroidTest','--continue','--console=plain','--max-workers=2')
    if ($VoiceFixtures) {
        $fixtures = (Resolve-Path -LiteralPath $VoiceFixtures).Path
        if (-not (Test-Path -LiteralPath "$fixtures\files-ru.zip")) { throw 'Missing voice fixture' }
        $parameters += "-PaktimeVoiceFixtures=$fixtures"
    }
    & .\gradlew.bat @parameters
    if ($LASTEXITCODE -ne 0) { throw "Instrumentation failed with code $LASTEXITCODE" }
} finally { $env:ANDROID_SERIAL = $prior }
