#requires -Version 5.1
<#
.SYNOPSIS
    Publishes a multi-MC-version OpenZiti MC release.

.DESCRIPTION
    Self-contained release pipeline. Two modes:

      1. **Local mode** (default): builds every release module (an `mc-X.Y.Z`
         module whose gradle.properties sets `mc_band`, see
         scripts/list-modules.ps1 -Release), then enumerates the produced jars
         under their `build/libs/openziti-mc-<Version>.mc<band>.jar`.

      2. **Artifacts mode** (`-ArtifactsDir <dir>`): skips the build and
         enumerates jars under that directory (recursively). Used by the
         matrix release workflow: each matrix job builds one module and
         uploads the jar as an artifact; the final release job downloads all
         artifacts into one dir and runs publish.ps1 over it.

    Both modes converge on the same upload flow:
      - one Modrinth version per jar, tagged with every MC version the jar
        covers (fabric.mod.json custom "openziti:game_versions" in the jar)
      - one GitHub Release with every jar attached, created as a draft and
        published last

    Re-runnable after a partial failure: Modrinth versions that exist are
    skipped, an existing release (draft or not) is reused, and assets already
    attached with the right size are skipped (others are replaced).

    One jar covers a band of Minecraft versions, e.g.
    openziti-mc-0.5.0.mc1.20-1.20.4.jar. Releasing for one more Minecraft
    version means adding it to a band module's mc_band (after
    scripts/compat-test.ps1 passes on it) or adding a new band module.

.PARAMETER Version
    Semantic version for this release, e.g. "0.3.3". Must match
    gradle.properties mod_version.

.PARAMETER ArtifactsDir
    Optional directory containing pre-built jars (matrix-build flow). When
    set, skips the local gradle build and scans this dir recursively for
    `openziti-mc-<Version>.mc<band>.jar` files (the -dev-shadow and -sources
    jars are ignored).

.PARAMETER SkipBuild
    Local mode only: skip `./gradlew build` even though no ArtifactsDir was
    supplied. The jars must already exist under each module's build/libs.

.PARAMETER ModrinthToken
    Modrinth API token. Empty = skip Modrinth.

.PARAMETER ModrinthProjectId
    Modrinth slug or short ID. Required when ModrinthToken is set.

.PARAMETER GitHubToken
    GitHub token with contents: write. In Actions this is the auto-provided
    GITHUB_TOKEN. Empty = skip GitHub Release.

.PARAMETER GitHubRepo
    "owner/name", e.g. dovholuknf/openziti-mc. Required when GitHubToken is set.

.PARAMETER Changelog
    Release notes body. Used for both Modrinth and GitHub Release. Default: the version's section of
    docs/CHANGELOG.md (scripts/release-notes.ps1), followed by a SHA-256 table of the jars being uploaded.

.PARAMETER ModrinthApiBase
    Modrinth API root. Only a local test stub overrides it.

.PARAMETER GitHubApiBase
    GitHub API root. Only a local test stub overrides it.

.PARAMETER VersionType
    "release", "beta", or "alpha". Modrinth metadata.

.EXAMPLE
    # Dry run, local: build everything, no uploads.
    .\scripts\publish.ps1 -Version 0.3.3

.EXAMPLE
    # Full local release.
    .\scripts\publish.ps1 -Version 0.3.3 `
        -ModrinthToken $env:MODRINTH_TOKEN -ModrinthProjectId openziti-mc `
        -GitHubToken $env:GITHUB_TOKEN -GitHubRepo dovholuknf/openziti-mc `
        -Changelog "Matrix build + 9 more MC version targets."

.EXAMPLE
    # CI artifacts mode (after matrix build).
    .\scripts\publish.ps1 -Version 0.3.3 -ArtifactsDir artifacts `
        -ModrinthToken $env:MODRINTH_TOKEN -ModrinthProjectId openziti-mc `
        -GitHubToken $env:GITHUB_TOKEN -GitHubRepo dovholuknf/openziti-mc
#>

[CmdletBinding()]
param(
    [Parameter(Mandatory)] [string]   $Version,
    [string]                          $ArtifactsDir      = "",
    [switch]                          $SkipBuild,
    [string]                          $ModrinthToken     = "",
    [string]                          $ModrinthProjectId = "",
    [string]                          $GitHubToken       = "",
    [string]                          $GitHubRepo        = "",
    [string]                          $Changelog         = "",
    [string]                          $ModrinthApiBase   = "https://api.modrinth.com/v2",
    [string]                          $GitHubApiBase     = "https://api.github.com",
    [ValidateSet("release","beta","alpha")]
    [string]                          $VersionType       = "release"
)

$ErrorActionPreference = 'Stop'
$ProgressPreference    = 'SilentlyContinue'

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
Set-Location $repoRoot

# Invoke-RestMethod hands back a JSON array as ONE object when it is empty (`[]` counts as 1 under @()), and as a
# plain object or an unrolled list otherwise. This returns the items as a flat array: an empty page is 0 items.
function Get-JsonItems([string]$Uri, [hashtable]$Headers) {
    $resp = Invoke-RestMethod -Method Get -Uri $Uri -Headers $Headers
    $items = New-Object System.Collections.ArrayList
    foreach ($r in @($resp)) {
        if ($r -is [System.Array]) { foreach ($x in $r) { if ($null -ne $x) { [void]$items.Add($x) } } }
        elseif ($null -ne $r) { [void]$items.Add($r) }
    }
    return ,$items.ToArray()
}

# -------------------------------------------------------------------------
# 1. Sanity: requested version must match gradle.properties mod_version.
# -------------------------------------------------------------------------

$gradleProps   = Get-Content (Join-Path $repoRoot "gradle.properties")
$gradleVersion = ($gradleProps | Select-String '^mod_version=(.+)$').Matches[0].Groups[1].Value.Trim()
if ($gradleVersion -ne $Version) {
    throw "Requested version '$Version' does not match gradle.properties mod_version '$gradleVersion'. Bump gradle.properties first."
}

# -------------------------------------------------------------------------
# 2. Build (local mode only).
# -------------------------------------------------------------------------

$releaseModules = @(& (Join-Path $PSScriptRoot "list-modules.ps1") -Release | ConvertFrom-Json)
if (-not $ArtifactsDir -and -not $SkipBuild) {
    $tasks = $releaseModules | ForEach-Object { ":mc-${_}:build" }
    Write-Host "Building the release modules: $($tasks -join ' ') ..."
    & ./gradlew @tasks --no-daemon --configure-on-demand
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed (exit $LASTEXITCODE)." }
}

# -------------------------------------------------------------------------
# 3. Discover jars. Naming: openziti-mc-<Version>.mc<first>-<last>.jar for a
#    band, openziti-mc-<Version>.mc<MC>.jar for a single version. The versions
#    a jar covers come from its own fabric.mod.json.
# -------------------------------------------------------------------------

if ($ArtifactsDir) {
    if (-not (Test-Path $ArtifactsDir)) {
        throw "ArtifactsDir '$ArtifactsDir' does not exist."
    }
    $jarRoot = (Resolve-Path $ArtifactsDir).Path
    Write-Host "Using pre-built jars from $jarRoot"
} else {
    $jarRoot = @($releaseModules | ForEach-Object { Join-Path $repoRoot "mc-$_/build/libs" })
    Write-Host "Discovering jars under the release modules' build/libs ..."
}

# Match openziti-mc-<exact version>.mc<MC>[-<MC>].jar where each <MC> is
# strictly digits-and-dots. Rejects Loom's -dev-shadow.jar and -sources.jar
# variants: their classifier is not digits-and-dots.
$verEscaped = [regex]::Escape($Version)
$jarRegex   = "^openziti-mc-$verEscaped\.mc(\d+(?:\.\d+)*(?:-\d+(?:\.\d+)*)?)\.jar$"

# The Minecraft versions a jar is for: fabric.mod.json custom "openziti:game_versions".
function Get-GameVersions([string]$JarPath, [string]$Tag) {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::OpenRead($JarPath)
    try {
        $entry = $zip.GetEntry("fabric.mod.json")
        $reader = New-Object System.IO.StreamReader($entry.Open())
        $json = $reader.ReadToEnd() | ConvertFrom-Json
        $reader.Dispose()
    } finally {
        $zip.Dispose()
    }
    $listed = $null
    if ($json.custom) { $listed = $json.custom.'openziti:game_versions' }
    if ($listed) { return @("$listed".Split(",") | ForEach-Object { $_.Trim() } | Where-Object { $_ }) }
    if ($Tag -match '-') { throw "$JarPath is named for a band but lists no openziti:game_versions." }
    return @($Tag)
}

$targets = New-Object System.Collections.ArrayList
$allJars = Get-ChildItem -Path $jarRoot -Filter "openziti-mc-*.jar" -Recurse -File -ErrorAction SilentlyContinue
foreach ($jar in $allJars) {
    if ($jar.Name -match $jarRegex) {
        $mc = $matches[1]
        [void]$targets.Add([PSCustomObject]@{
            mc           = $mc
            gameVersions = @(Get-GameVersions $jar.FullName $mc)
            jarPath      = $jar.FullName
            jarName      = $jar.Name
            jarSize      = $jar.Length
        })
    }
}

# A Minecraft version in two jars would leave players (and the installer) two jars to pick from.
$seen = @{}
foreach ($t in $targets) {
    foreach ($v in $t.gameVersions) {
        if ($seen.ContainsKey($v)) { throw "Minecraft $v is in both $($seen[$v]) and $($t.jarName)." }
        $seen[$v] = $t.jarName
    }
}

if ($targets.Count -eq 0) {
    throw "No jars matching 'openziti-mc-$Version.mc*.jar' found under $jarRoot. Build first, or pass -ArtifactsDir to a directory containing them."
}

# Sort MC versions naturally (so "1.20" < "1.20.1" < "1.21" etc.) by
# splitting each version into its dotted components and comparing as ints.
$targets = $targets | Sort-Object {
    $parts = $_.gameVersions[0].Split('.') | ForEach-Object { [int]$_ }
    # Pad to 4 parts so 1.21 sorts before 1.21.1.
    while ($parts.Count -lt 4) { $parts += -1 }
    [int64]($parts[0] * 1000000000 + $parts[1] * 1000000 + ($parts[2] + 1) * 1000 + ($parts[3] + 1))
}

if (-not $Changelog) {
    $notesRepo = if ($GitHubRepo) { $GitHubRepo } else { "dovholuknf/openziti-mc" }
    $notes = & (Join-Path $PSScriptRoot "release-notes.ps1") -Version $Version -GitHubRepo $notesRepo
    $hashRows = foreach ($t in $targets) {
        "| ``$($t.jarName)`` | ``$((Get-FileHash -Algorithm SHA256 $t.jarPath).Hash.ToLowerInvariant())`` |"
    }
    $Changelog = (@($notes, "", "### SHA-256 sums", "", "| Jar | SHA-256 |", "|---|---|") + $hashRows) -join "`n"
}

Write-Host ""
Write-Host "Targets to publish ($($targets.Count)):"
foreach ($t in $targets) {
    Write-Host ("  {0,-16}  {1,7:F2} MB  {2}  ({3})" -f $t.mc, ($t.jarSize / 1MB), $t.jarName, ($t.gameVersions -join ", "))
}

# -------------------------------------------------------------------------
# 4. Modrinth uploads -- one version per jar, tagged with all its MC versions.
# -------------------------------------------------------------------------

if ($ModrinthToken) {
    if (-not $ModrinthProjectId) { throw "ModrinthProjectId is required when ModrinthToken is set." }

    $modrinthHeaders = @{
        Authorization = $ModrinthToken
        "User-Agent"  = "dovholuknf/openziti-mc publish.ps1"
    }

    Write-Host ""
    Write-Host "Resolving Modrinth project '$ModrinthProjectId' ..."
    try {
        $projectInfo       = Invoke-RestMethod -Method Get -Uri "$ModrinthApiBase/project/$ModrinthProjectId" -Headers $modrinthHeaders
        $resolvedProjectId = $projectInfo.id
        Write-Host "  -> ID: $resolvedProjectId (slug: $($projectInfo.slug))"
    } catch {
        $errBody = if ($_.ErrorDetails -and $_.ErrorDetails.Message) { $_.ErrorDetails.Message } else { "" }
        throw "Failed to look up Modrinth project '$ModrinthProjectId': $($_.Exception.Message)`n$errBody"
    }

    # A re-run after a partial failure skips the versions already there (Modrinth rejects a duplicate version_number).
    $existingVersions = @{}
    try {
        $versionList = Get-JsonItems "$ModrinthApiBase/project/$resolvedProjectId/version" $modrinthHeaders
        foreach ($v in $versionList) { $existingVersions[$v.version_number] = $v.id }
    } catch {
        $errBody = if ($_.ErrorDetails -and $_.ErrorDetails.Message) { $_.ErrorDetails.Message } else { "" }
        throw "Failed to list Modrinth versions of '$ModrinthProjectId': $($_.Exception.Message)`n$errBody"
    }

    foreach ($t in $targets) {
        # Use "." separator so the Modrinth version_number matches the GitHub asset
        # filename (GitHub sanitizes "+" to "." in asset names).
        $modrinthVersion = "$Version.mc$($t.mc)"
        if ($existingVersions.ContainsKey($modrinthVersion)) {
            Write-Host "Modrinth: $modrinthVersion already exists (id $($existingVersions[$modrinthVersion])), skipping."
            continue
        }
        Write-Host "Uploading to Modrinth: $modrinthVersion (mc=$($t.mc)) ..."

        $metadata = @{
            name           = "OpenZiti MC $modrinthVersion"
            version_number = $modrinthVersion
            version_type   = $VersionType
            loaders        = @("fabric")
            game_versions  = @($t.gameVersions)
            featured       = $false
            dependencies   = @(
                @{ project_id = "P7dR8mSH"; dependency_type = "required" }   # Fabric API
                @{ project_id = "9s6osm5g"; dependency_type = "required" }   # Cloth Config
                @{ project_id = "mOgUt4GM"; dependency_type = "optional" }   # Mod Menu
            )
            project_id     = $resolvedProjectId
            file_parts     = @("file_0")
            primary_file   = "file_0"
            changelog      = $Changelog
        } | ConvertTo-Json -Depth 5 -Compress

        $boundary  = [System.Guid]::NewGuid().ToString("N")
        $lf        = "`r`n"
        $jarBytes  = [System.IO.File]::ReadAllBytes($t.jarPath)
        $enc       = [System.Text.Encoding]::UTF8

        $bodyStream = New-Object System.IO.MemoryStream
        $bw         = New-Object System.IO.BinaryWriter($bodyStream)

        $part  = "--$boundary$lf"
        $part += "Content-Disposition: form-data; name=`"data`"$lf$lf"
        $part += "$metadata$lf"
        $bw.Write($enc.GetBytes($part))

        $header  = "--$boundary$lf"
        $header += "Content-Disposition: form-data; name=`"file_0`"; filename=`"$($t.jarName)`"$lf"
        $header += "Content-Type: application/java-archive$lf$lf"
        $bw.Write($enc.GetBytes($header))
        $bw.Write($jarBytes)
        $bw.Write($enc.GetBytes($lf))
        $bw.Write($enc.GetBytes("--$boundary--$lf"))
        $bw.Flush()
        $bodyBytes = $bodyStream.ToArray()

        try {
            $resp = Invoke-RestMethod -Method Post -Uri "$ModrinthApiBase/version" `
                -Headers $modrinthHeaders -ContentType "multipart/form-data; boundary=$boundary" `
                -Body $bodyBytes
            Write-Host "  -> Modrinth version id: $($resp.id)"
            Write-Host "  -> https://modrinth.com/mod/$($projectInfo.slug)/version/$($resp.version_number)"
        } catch {
            $errBody = if ($_.ErrorDetails -and $_.ErrorDetails.Message) { $_.ErrorDetails.Message } else { "" }
            throw "Modrinth upload failed for $modrinthVersion : $($_.Exception.Message)`n$errBody"
        }
    }
} else {
    Write-Host "Modrinth upload skipped (no token)."
}

# -------------------------------------------------------------------------
# 5. GitHub Release -- one release with every jar attached. Built as a draft (invisible to releases/latest, which
#    scripts/install-mods.ps1 reads) and published only after every asset is up. A re-run reuses the draft and
#    uploads only the assets that are missing or the wrong size.
# -------------------------------------------------------------------------

if ($GitHubToken) {
    if (-not $GitHubRepo) { throw "GitHubRepo is required when GitHubToken is set." }

    $tag = "v$Version"
    $ghHeaders = @{
        Authorization          = "Bearer $GitHubToken"
        Accept                 = "application/vnd.github+json"
        "X-GitHub-Api-Version" = "2022-11-28"
        "User-Agent"           = "dovholuknf/openziti-mc publish.ps1"
    }
    $apiBase = "$GitHubApiBase/repos/$GitHubRepo"

    Write-Host ""
    Write-Host "Looking for an existing GitHub Release $tag in $GitHubRepo ..."
    # releases/tags/<tag> does not return drafts, so list them all.
    $release = $null
    try {
        # Stop on a short or empty page. Paging past the last page is not safe: GitHub answers 422 beyond its page limit.
        $perPage = 100
        for ($page = 1; -not $release; $page++) {
            $batch = Get-JsonItems "$apiBase/releases?per_page=$perPage&page=$page" $ghHeaders
            $release = $batch | Where-Object { $_.tag_name -eq $tag } | Select-Object -First 1
            if ($batch.Count -lt $perPage) { break }
        }
    } catch {
        throw "Listing GitHub Releases failed: $($_.Exception.Message)"
    }

    if ($release) {
        Write-Host "  -> reusing release id $($release.id) (draft=$($release.draft))"
    } else {
        Write-Host "Creating draft GitHub Release $tag ..."
        $createBody = @{
            tag_name   = $tag
            name       = $tag
            body       = $Changelog
            draft      = $true
            prerelease = ($VersionType -ne "release")
        } | ConvertTo-Json -Compress
        try {
            $release = Invoke-RestMethod -Method Post -Uri "$apiBase/releases" `
                -Headers $ghHeaders -ContentType "application/json" -Body $createBody
        } catch {
            throw "GitHub Release creation failed: $($_.Exception.Message)"
        }
        Write-Host "  -> Release id: $($release.id)"
    }

    $assetHeaders = @{
        Authorization = "Bearer $GitHubToken"
        Accept        = "application/vnd.github+json"
        "User-Agent"  = "dovholuknf/openziti-mc publish.ps1"
    }
    $existingAssets = @{}
    foreach ($a in @($release.assets)) { if ($a) { $existingAssets[$a.name] = $a } }

    foreach ($t in $targets) {
        $have = $existingAssets[$t.jarName]
        if ($have -and $have.state -eq "uploaded" -and [int64]$have.size -eq [int64]$t.jarSize) {
            Write-Host "GitHub: $($t.jarName) already attached, skipping."
            continue
        }
        if ($have) {
            Write-Host "GitHub: replacing incomplete or different $($t.jarName) (asset $($have.id)) ..."
            try {
                Invoke-RestMethod -Method Delete -Uri "$apiBase/releases/assets/$($have.id)" -Headers $ghHeaders | Out-Null
            } catch {
                throw "Deleting GitHub asset $($t.jarName) failed: $($_.Exception.Message)"
            }
        }
        Write-Host "Uploading $($t.jarName) ..."
        $uploadUrl  = $release.upload_url -replace '\{\?.*\}', ""
        $uploadUrl += "?name=$($t.jarName)"
        try {
            $assetResp = Invoke-RestMethod -Method Post -Uri $uploadUrl `
                -Headers $assetHeaders -ContentType "application/java-archive" `
                -InFile $t.jarPath
        } catch {
            throw "GitHub asset upload failed for $($t.jarName) (release $tag stays a draft; re-run to resume): $($_.Exception.Message)"
        }
        Write-Host "  -> $($assetResp.browser_download_url)"
    }

    if ($release.draft) {
        Write-Host "Every asset is up; publishing release $tag ..."
        $publishBody = @{ draft = $false; body = $Changelog } | ConvertTo-Json -Compress
        try {
            $release = Invoke-RestMethod -Method Patch -Uri "$apiBase/releases/$($release.id)" `
                -Headers $ghHeaders -ContentType "application/json" -Body $publishBody
        } catch {
            throw "Publishing the GitHub Release failed (assets are uploaded; re-run to retry): $($_.Exception.Message)"
        }
    }
    Write-Host "  -> $($release.html_url)"
} else {
    Write-Host "GitHub Release skipped (no token)."
}

if (-not $ModrinthToken -and -not $GitHubToken) {
    Write-Host ""
    Write-Host "Release notes:"
    Write-Host $Changelog
}

Write-Host ""
Write-Host "Done."
