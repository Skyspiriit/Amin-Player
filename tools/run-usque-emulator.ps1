param([Parameter(Mandatory=$true)][string]$ToolchainRoot)
$ErrorActionPreference = 'Stop'
$taskRoot = $ToolchainRoot
$env:ANDROID_HOME = "$taskRoot/sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:ANDROID_USER_HOME = "$taskRoot/android-user"
$env:ANDROID_AVD_HOME = "$PSScriptRoot/../build/usque-avd"
$avdRoot = [IO.Path]::GetFullPath($env:ANDROID_AVD_HOME)
$avdPath = "$avdRoot/AminUsque64.avd"
New-Item -ItemType Directory -Force -Path $avdPath | Out-Null
@"
avd.ini.encoding=UTF-8
path=$avdPath
target=android-35
"@ | Set-Content -Encoding ascii "$avdRoot/AminUsque64.ini"
@'
AvdId=AminUsque64
abi.type=x86_64
avd.ini.encoding=UTF-8
disk.dataPartition.size=6442450944
hw.audioInput=no
hw.cpu.arch=x86_64
hw.cpu.ncore=2
hw.dPad=yes
hw.gpu.enabled=yes
hw.gpu.mode=swiftshader_indirect
hw.keyboard=no
hw.lcd.density=320
hw.lcd.height=1080
hw.lcd.width=1920
hw.mainKeys=yes
hw.ramSize=2048
image.sysdir.1=system-images/android-35/google_apis/x86_64/
showDeviceFrame=no
skin.dynamic=yes
tag.display=Google APIs
tag.id=google_apis
'@ | Set-Content -Encoding ascii "$avdPath/config.ini"
$adb = "$taskRoot/sdk/platform-tools/adb.exe"
$ErrorActionPreference = 'Continue'
& $adb start-server
$ErrorActionPreference = 'Stop'
$serial = 'emulator-5590'
$stop = "$PSScriptRoot/../build/stop-usque-emulator"
if (Test-Path -LiteralPath $stop) { Remove-Item -LiteralPath $stop }
$emulator = Start-Process -FilePath "$taskRoot/emulator-v37.3.10/emulator/emulator.exe" -ArgumentList @('-avd','AminUsque64','-port','5590','-no-window','-no-snapshot','-no-audio','-gpu','swiftshader_indirect') -WindowStyle Hidden -PassThru -RedirectStandardOutput "$PSScriptRoot/../build/usque-emulator.out.log" -RedirectStandardError "$PSScriptRoot/../build/usque-emulator.err.log"
try {
    $deadline = (Get-Date).AddMinutes(5)
    while ((Get-Date) -lt $deadline) {
        if ($emulator.HasExited) { throw 'Test emulator exited before boot' }
        $ErrorActionPreference = 'Continue'
        $boot = & $adb -s $serial shell getprop sys.boot_completed 2>$null
        $ErrorActionPreference = 'Stop'
        if ($boot -match '1') { break }
        Start-Sleep -Seconds 2
    }
    if ($boot -notmatch '1') { throw 'Test emulator boot timeout' }
    & $adb -s $serial shell input keyevent 82
    & $adb -s $serial install -r "$PSScriptRoot/../app/build/outputs/apk/debug/app-debug.apk"
    if ($LASTEXITCODE -ne 0) { throw 'Install failed' }
    Write-Output "USQUE_EMULATOR_READY $serial"
    $deadline = (Get-Date).AddMinutes(90)
    while (!(Test-Path -LiteralPath $stop) -and (Get-Date) -lt $deadline -and !$emulator.HasExited) { Start-Sleep -Seconds 3 }
} finally {
    & $adb -s $serial emu kill
}
