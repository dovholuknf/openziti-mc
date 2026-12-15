<#
.SYNOPSIS
  Downloads other mods from Modrinth for a mod-compatibility run of scripts/compat-test.ps1 (-ExtraMods).

.DESCRIPTION
  For each Modrinth project slug, takes its newest Fabric version for the Minecraft version (a release if there is
  one), and the newest matching version of every project it requires, into OutDir. Fabric API, Cloth Config and
  ModMenu are skipped: the harness already installs the target's own. Writes OutDir/manifest.tsv (slug, version,
  file) and prints a line for each slug with no build for that Minecraft version.

.EXAMPLE
  ./scripts/fetch-mods.ps1 -Mc 1.21.11 -Mods sodium,lithium -OutDir compat/mods/perf-1.21.11
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Mc,
    [Parameter(Mandatory)][string[]]$Mods,
    [Parameter(Mandatory)][string]$OutDir,
    [string]$Loader = "fabric"
)

$ErrorActionPreference = "Stop"
$Mods = @($Mods | ForEach-Object { $_ -split "," } | Where-Object { $_ })
$api = "https://api.modrinth.com/v2"
$headers = @{ "User-Agent" = "openziti-mc-compat-test" }
# Installed by the harness itself, at the target's pinned versions.
$provided = @("P7dR8mSH", "9s6osm5g", "mOgUt4GM")   # fabric-api, cloth-config, modmenu
New-Item -ItemType Directory -Force $OutDir | Out-Null

$seen = @{}
$rows = @()
$missing = @()

function Get-Newest([string]$project) {
    $q = "loaders=" + [uri]::EscapeDataString("[`"$Loader`"]") + "&game_versions=" + [uri]::EscapeDataString("[`"$Mc`"]")
    # Invoke-RestMethod writes a JSON array as one object; unroll it.
    $versions = @(Invoke-RestMethod -Headers $headers "$api/project/$project/version?$q" | ForEach-Object { $_ })
    if ($versions.Count -eq 0) { return $null }
    $release = $versions | Where-Object version_type -eq "release" | Select-Object -First 1
    return $release ? $release : $versions[0]
}

function Add-Mod([string]$project, [string]$wantedBy) {
    if ($seen.ContainsKey($project)) { return }
    $info = Invoke-RestMethod -Headers $headers "$api/project/$project"
    $seen[$project] = $true
    $seen[$info.id] = $true
    $seen[$info.slug] = $true
    if ($provided -contains $info.id) { return }
    $v = Get-Newest $info.id
    if (-not $v) {
        $script:missing += "$($info.slug)$($wantedBy ? " (needed by $wantedBy)" : '')"
        return
    }
    $file = $v.files | Where-Object primary | Select-Object -First 1
    if (-not $file) { $file = $v.files[0] }
    $dest = Join-Path $OutDir $file.filename
    if (-not (Test-Path $dest)) { Invoke-WebRequest -Headers $headers $file.url -OutFile $dest }
    $script:rows += "$($info.slug)`t$($v.version_number)`t$($file.filename)$($wantedBy ? "`tfor $wantedBy" : '')"
    foreach ($d in $v.dependencies) {
        if ($d.dependency_type -ne "required" -or -not $d.project_id) { continue }
        Add-Mod $d.project_id $info.slug
    }
}

foreach ($m in $Mods) { Add-Mod $m $null }
$rows | Set-Content (Join-Path $OutDir "manifest.tsv")
$rows | ForEach-Object { Write-Host $_ }
foreach ($m in $missing) { Write-Host "no $Loader build for $Mc`: $m" }
