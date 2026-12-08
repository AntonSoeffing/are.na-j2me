# Puts your own build (dist\Arena.jad and .jar) online, from where the phone updates itself.
#   .\build.ps1
#   .\tools\publish.ps1 -Note "What is new"
#
# update.txt in the project root (not in git) says where:
#   url http://your.host/some/folder      what the phone fetches from, over plain HTTP
#   kv  <id of a Cloudflare KV namespace> where the files are put
# Behind the url is whatever hands out the namespace's keys by name ("some/folder/Arena.jad"), such as a
# small Worker, with the types text/vnd.sun.j2me.app-descriptor and application/java-archive. The same
# must answer over https too, which is what this script checks with. Needs Node, and Wrangler logged in.
param(
    # Shown on the phone before installing. Plain ASCII.
    [string]$Note = ''
)

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent

$config = Join-Path $root 'update.txt'
if (-not (Test-Path $config)) { throw "No update.txt in $root (see the head of this script)." }
function Get-Setting([string]$name) {
    $value = (Get-Content $config | Where-Object { $_ -match "^$name\s+\S" }) -replace "^$name\s+", ''
    if (-not $value) { throw "update.txt has no '$name' line." }
    return $value.Trim()
}
$base = (Get-Setting 'url').TrimEnd('/')
$namespace = Get-Setting 'kv'
if ($base -notmatch '^http://[^/:]+/(.+)$') { throw 'The url must be http://host/folder.' }
$folder = $Matches[1]
if ($Note -and $Note -notmatch '^[ -~]{1,120}$') { throw 'The note must be up to 120 plain ASCII characters.' }

$jadUrl = "$base/Arena.jad"
$jad = Join-Path $root 'dist\Arena.jad'
$jar = Join-Path $root 'dist\Arena.jar'
if (-not (Test-Path $jad) -or -not (Test-Path $jar)) { throw 'Nothing built. Run .\build.ps1 first.' }

function Get-Attribute([string[]]$lines, [string]$name) {
    foreach ($line in $lines) {
        if ($line.StartsWith("${name}: ")) { return $line.Substring($name.Length + 2).Trim() }
    }
    return $null
}

$lines = @(Get-Content $jad)
$version = Get-Attribute $lines 'MIDlet-Version'
if ((Get-Attribute $lines 'MIDlet-Jar-Size') -ne "$((Get-Item $jar).Length)") { throw 'dist\Arena.jad does not belong to dist\Arena.jar. Build again.' }
if (-not (Get-Attribute $lines 'MIDlet-Jar-RSA-SHA1')) { throw 'The build is not signed.' }
# Without it, whoever installs this could not update again over the air.
if ((Get-Attribute $lines 'Arena-Update') -ne $jadUrl) { throw 'This build does not look for updates where this publishes to. Build again.' }

$work = Join-Path $root 'build\publish'
if (Test-Path $work) { Remove-Item -Recurse -Force $work }
New-Item -ItemType Directory -Force $work | Out-Null

# Downloads to a file and says what the server answered. Over HTTPS unless told: the PC can, and
# then nothing on the way can have changed what is compared.
function Get-Url([string]$url, [string]$file, [switch]$AsThePhone) {
    if (-not $AsThePhone) { $url = $url -replace '^http:', 'https:' }
    $answer = & curl.exe -sS --max-time 60 -o $file -w '%{http_code} %{content_type}' $url
    if ($LASTEXITCODE -ne 0) { return @{ Status = 0; Type = '' } }
    $status, $type = "$answer" -split ' ', 2
    return @{ Status = [int]$status; Type = "$type".Trim() }
}

# Never publish over the same or a newer version: the phone would not see it as an update.
$live = Get-Url $jadUrl "$work\live.jad"
if ($live.Status -eq 200) {
    $published = Get-Attribute @(Get-Content "$work\live.jad") 'MIDlet-Version'
    if ([version]$version -le [version]$published) {
        throw "Version $published is published already. Raise the version in build.ps1 (built: $version)."
    }
} elseif ($live.Status -ne 404) {
    throw "Cannot ask the host what is published (status $($live.Status))."
}

# The signature covers the JAR alone, so lines of the JAD can still be changed. The JAR is named by
# its version, so that a JAD and its JAR never mismatch.
$jarName = "Arena-$version.jar"
$hosted = @($lines | Where-Object { $_ -and -not $_.StartsWith('Arena-Note:') } | ForEach-Object {
        if ($_.StartsWith('MIDlet-Jar-URL:')) { "MIDlet-Jar-URL: $base/$jarName" } else { $_ }
    })
if ($Note) { $hosted += "Arena-Note: $Note" }
[IO.File]::WriteAllText("$work\Arena.jad", (($hosted -join "`r`n") + "`r`n"))
Copy-Item $jar "$work\$jarName"

# The bulk form takes key, type and bytes from a file, which spares quoting JSON on a command line.
function Send-File([string]$name, [string]$type) {
    $entry = @{
        key      = "$folder/$name"
        value    = [Convert]::ToBase64String([IO.File]::ReadAllBytes("$work\$name"))
        base64   = $true
        metadata = @{ type = $type }
    }
    [IO.File]::WriteAllText("$work\$name.upload.json", (ConvertTo-Json -InputObject @($entry) -Depth 4))
    Push-Location $work
    try {
        & npx --yes wrangler kv bulk put "$work\$name.upload.json" --namespace-id $namespace --remote
        if ($LASTEXITCODE -ne 0) { throw "Upload of $name failed." }
    } finally {
        Pop-Location
    }
}

# The JAR first, so that no JAD ever names a file that is not there yet.
$jarType = 'application/java-archive'
$jadType = 'text/vnd.sun.j2me.app-descriptor'
Send-File $jarName $jarType
Send-File 'Arena.jad' $jadType

# Download both again and compare. A changed file can take a minute or two to show.
function Confirm-File([string]$name, [string]$type) {
    $wanted = (Get-FileHash "$work\$name" -Algorithm SHA256).Hash
    $until = (Get-Date).AddMinutes(3)
    while ($true) {
        $got = Get-Url "$base/$name" "$work\$name.back"
        if ($got.Status -eq 200 -and (Get-FileHash "$work\$name.back" -Algorithm SHA256).Hash -eq $wanted) {
            if ($got.Type -ne $type) { throw "$name comes with the type '$($got.Type)' instead of '$type'." }
            return
        }
        if ((Get-Date) -gt $until) { throw "$name does not come back as uploaded (status $($got.Status))." }
        Start-Sleep -Seconds 10
    }
}

Confirm-File $jarName $jarType
Confirm-File 'Arena.jad' $jadType
"Published $version. Install URL:"
$jadUrl

$plain = Get-Url $jadUrl "$work\plain.jad" -AsThePhone
if ($plain.Status -ne 200) {
    Write-Warning "The phone cannot fetch it: plain HTTP answers $($plain.Status) instead of 200."
}
