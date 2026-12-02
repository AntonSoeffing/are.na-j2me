# Makes pictures of the app's main screens, with made-up channels and real public pictures,
# for a presentation:  .\tools\showcase.ps1
# Output: build\showcase-shots\*.png (240x320, as the phone draws them). Needs Node and ffmpeg,
# and arena-token.txt (only to fetch the public pictures of the "my work" channels).
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$wtk  = if ($env:WTK2_HOME) { $env:WTK2_HOME } else { 'C:\SonyEricsson\JavaME_SDK_CLDC\WTK2' }
$run  = Join-Path $root 'build\showcase-shots'
$res  = Join-Path $root 'build\showcase-res'

if (-not (Test-Path "$res\s\channels.json")) {
    New-Item -ItemType Directory -Force $res | Out-Null
    Copy-Item -Recurse -Force "$root\res\*" $res
    & node (Join-Path $PSScriptRoot 'showcase-data.js') $root $res
    if ($LASTEXITCODE -ne 0) { throw 'could not make the data' }
}
& (Join-Path $root 'build.ps1') -Target showcase -NoSign | Out-Null

if (Test-Path $run) { Get-ChildItem $run | Remove-Item -Recurse -Force }
New-Item -ItemType Directory -Force $run | Out-Null
$log = Join-Path $run 'emulator.log'
$before = @(Get-Process emulator, zayit -ErrorAction SilentlyContinue | ForEach-Object Id)
try {
    Start-Process "$wtk\bin\emulator.exe" -WorkingDirectory $run `
        -RedirectStandardOutput $log -RedirectStandardError "$run\emulator.err" -ArgumentList @(
        '-Xdevice:SonyEricsson_JP8_240x320_Emu', '-Xdomain:maximum',
        '-classpath', "`"$root\dist\ArenaShowcase.jar`"", 'arena.emutest.ShowcaseMIDlet')
    $deadline = (Get-Date).AddSeconds(240)
    do {
        Start-Sleep -Seconds 2
        $done = (Test-Path $log) -and (Select-String -Path $log -Pattern 'SHOWCASE DONE' -Quiet)
    } until ($done -or (Get-Date) -gt $deadline)
} finally {
    Get-Process emulator, zayit -ErrorAction SilentlyContinue |
        Where-Object { $before -notcontains $_.Id } | Stop-Process -Force -Confirm:$false
}
& node (Join-Path $PSScriptRoot 'emulator-shots.js') $log $run
Select-String -Path $log -Pattern '^FAIL' | ForEach-Object Line
if (-not $done) { throw "the emulator did not finish; see $log" }
Get-ChildItem $run -Filter *.png | Measure-Object | ForEach-Object { "$($_.Count) pictures in $run" }
