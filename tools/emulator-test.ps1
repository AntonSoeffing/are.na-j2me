# Runs the emulator checks and saves pictures of the screens.
#   .\tools\emulator-test.ps1
# Log and pictures go to build\emulator-run. Needs Node and ffmpeg.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$wtk  = if ($env:WTK2_HOME) { $env:WTK2_HOME } else { 'C:\SonyEricsson\JavaME_SDK_CLDC\WTK2' }
$run  = Join-Path $root 'build\emulator-run'

& (Join-Path $root 'build.ps1') -Target emutest -NoSign | Out-Null

if (Test-Path $run) { Remove-Item -Recurse -Force $run }
New-Item -ItemType Directory -Force $run | Out-Null
$log = Join-Path $run 'emulator.log'

# Only processes started from here on are stopped again.
$before = @(Get-Process emulator, zayit -ErrorAction SilentlyContinue | ForEach-Object Id)
try {
    Start-Process "$wtk\bin\emulator.exe" -WorkingDirectory $run `
        -RedirectStandardOutput $log -RedirectStandardError "$run\emulator.err" -ArgumentList @(
        '-Xdevice:SonyEricsson_JP8_240x320_Emu', '-Xdomain:maximum',
        '-classpath', "`"$root\dist\ArenaEmuTest.jar`"", 'arena.emutest.EmuTestMIDlet')
    $deadline = (Get-Date).AddSeconds(180)
    do {
        Start-Sleep -Seconds 2
        $done = (Test-Path $log) -and (Select-String -Path $log -Pattern 'EMUTEST DONE' -Quiet)
    } until ($done -or (Get-Date) -gt $deadline)
} finally {
    Get-Process emulator, zayit -ErrorAction SilentlyContinue |
        Where-Object { $before -notcontains $_.Id } | Stop-Process -Force -Confirm:$false
}

& node (Join-Path $PSScriptRoot 'emulator-shots.js') $log $run
if ($LASTEXITCODE -ne 0) { throw 'could not convert the pictures' }
Select-String -Path $log -Pattern '^(pass|FAIL|ping|token file|camera|recorder|EMUTEST)' | ForEach-Object Line
if (-not $done) { throw "the emulator did not finish; see $log" }
if (-not (Select-String -Path $log -Pattern 'EMUTEST DONE .*failures=0$' -Quiet)) {
    throw 'emulator checks failed'
}
