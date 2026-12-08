# Makes the files for a public release in dist-release\ (not in git):
#   .\tools\make-release.ps1
#
# They are signed with the RELEASE keys in signing-release\, never with the keys that sign your
# own builds (signing\). Make the release keys once, and keep them private and backed up:
#   .\tools\make-signing.ps1 -Name 'Arena J2ME Release 1' -Dir signing-release
#
# Whoever puts the release's root certificate on a phone trusts everything signed with these keys.
# Do not lose them, do not share them, and do not sign anything but this app with them.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$keys = Join-Path $root 'signing-release'
$out  = Join-Path $root 'dist-release'

if (-not (Test-Path (Join-Path $keys 'arena.jks'))) {
    throw "No release keys in $keys. Make them first (see the head of this script)."
}
$dirty = git -C $root status --porcelain --untracked-files=no
if ($dirty) { throw "There are uncommitted changes. A release is built from a commit:`n$dirty" }

if (Test-Path $out) { Remove-Item -Recurse -Force $out }
& (Join-Path $root 'build.ps1') -SigningDir $keys -DistDir $out | Out-Null
if ($LASTEXITCODE -ne 0 -and $null -ne $LASTEXITCODE) { throw 'build failed' }
Remove-Item (Join-Path $out '*') -Include 'ArenaProbe.*', 'ArenaEmuTest.*', 'ArenaShowcase.*' -ErrorAction SilentlyContinue
# A release must not look for updates where your own builds do (update.txt).
if (Select-String -Path (Join-Path $out 'Arena.jad') -Pattern '^Arena-Update:' -Quiet) { throw 'The release has an update address in it.' }

$version = ((Get-Content (Join-Path $out 'Arena.jad')) | Where-Object { $_ -like 'MIDlet-Version:*' }) -replace '^MIDlet-Version:\s*', ''
$commit  = (git -C $root rev-parse --short HEAD).Trim()

# What the phone needs for the root certificate.
Copy-Item (Join-Path $keys 'phone\arena-ca2.cer'), (Join-Path $keys 'phone\default_upgrade.xml') $out

# Licences of everything in the files, as the licences ask.
$notice = @(
    "Are.na for the Sony Ericsson W910i $version (commit $commit)",
    'https://github.com/AntonSoeffing/are.na-j2me', '',
    '=== The app ===', (Get-Content -Raw (Join-Path $root 'LICENSE')), '',
    '=== TinyTLS (src/arena/tls), from Discofi by gtrxAC ===', (Get-Content -Raw (Join-Path $root 'src\arena\tls\LICENSE.TinyTLS')), '',
    '=== Twemoji (res/emoji) ===', (Get-Content -Raw (Join-Path $root 'res\emoji\LICENSE.txt')))
[IO.File]::WriteAllText((Join-Path $out 'NOTICE.txt'), (($notice -join "`n") -replace "`r`n", "`n"))

# Checksums, so a download can be checked against the release page.
$files = 'Arena.jar', 'Arena.jad', 'arena-ca2.cer', 'default_upgrade.xml', 'NOTICE.txt'
$sha = [Security.Cryptography.SHA256]::Create()
$sums = $files | ForEach-Object {
    $hash = $sha.ComputeHash([IO.File]::ReadAllBytes((Join-Path $out $_))) | ForEach-Object { $_.ToString('x2') }
    "$($hash -join '')  $_"
}
[IO.File]::WriteAllText((Join-Path $out 'SHA256SUMS.txt'), (($sums -join "`n") + "`n"))

$zip = Join-Path $out "arena-j2me-$version.zip"
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::Open($zip, 'Create')
try {
    foreach ($name in $files + 'SHA256SUMS.txt') {
        [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, (Join-Path $out $name), $name)
    }
} finally { $archive.Dispose() }
"Release $version ($commit) is in $out"
Get-ChildItem $out | Select-Object Name, Length
