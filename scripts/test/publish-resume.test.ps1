# Runs scripts/publish.ps1 against a stubbed Invoke-RestMethod (no network, no credentials) and checks that it can
# resume after a failure at each step. Usage: pwsh scripts/test/publish-resume.test.ps1
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
$version = ((Get-Content (Join-Path $root "gradle.properties") | Select-String '^mod_version=(.+)$').Matches[0].Groups[1].Value).Trim()

# Fake jars: a zip holding fabric.mod.json, named like release jars.
$work = Join-Path ([System.IO.Path]::GetTempPath()) ("publish-resume-" + [guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory $work | Out-Null
Add-Type -AssemblyName System.IO.Compression.FileSystem
foreach ($b in @(@("1.20","1.20,1.20.1"), @("1.21","1.21,1.21.1"), @("26.1","26.1,26.1.1"))) {
    $stage = Join-Path $work "stage-$($b[0])"; New-Item -ItemType Directory $stage | Out-Null
    @{ custom = @{ "openziti:game_versions" = $b[1] } } | ConvertTo-Json | Set-Content (Join-Path $stage "fabric.mod.json")
    [System.IO.Compression.ZipFile]::CreateFromDirectory($stage, (Join-Path $work "openziti-mc-$version.mc$($b[0]).jar"))
}
$jars = Get-ChildItem $work -Filter *.jar

$global:state = $null
$global:failAt = $null   # "modrinth:<n>", "asset:<n>", "publish"
$global:calls = @()

function New-State {
    $global:state = @{ modrinth = @{}; release = $null; nextId = 100 }
    $global:calls = @()
}

function Invoke-RestMethod {
    param($Method, $Uri, $Headers, $ContentType, $Body, $InFile)
    $global:calls += "$Method $Uri"
    $st = $global:state
    if ($Uri -match 'modrinth.com/v2/project/[^/]+$') { return [pscustomobject]@{ id = "PID"; slug = "openziti-mc" } }
    if ($Uri -match 'modrinth.com/v2/project/PID/version$') {
        return @($st.modrinth.Keys | ForEach-Object { [pscustomobject]@{ version_number = $_; id = $st.modrinth[$_] } })
    }
    if ($Uri -match 'modrinth.com/v2/version$') {
        $n = $st.modrinth.Count + 1
        if ($global:failAt -eq "modrinth:$n") { throw "boom modrinth $n" }
        $num = ([System.Text.Encoding]::UTF8.GetString($Body) | Select-String '"version_number":"([^"]+)"').Matches[0].Groups[1].Value
        if ($st.modrinth.ContainsKey($num)) { throw "duplicate version_number $num" }
        $st.modrinth[$num] = "mv$n"
        return [pscustomobject]@{ id = "mv$n"; version_number = $num }
    }
    if ($Uri -match 'api.github.com/repos/[^/]+/[^/]+/releases\?') {
        if ($Uri -match 'page=1') { return @(, @($st.release) | Where-Object { $_ }) }
        return @()
    }
    if ($Uri -match 'releases$' -and $Method -eq 'Post') {
        $b = $Body | ConvertFrom-Json
        $st.release = [pscustomobject]@{ id = 7; tag_name = $b.tag_name; draft = $b.draft; assets = @();
            upload_url = "https://uploads.github.com/repos/o/r/releases/7/assets{?name,label}"; html_url = "https://gh/rel" }
        return $st.release
    }
    if ($Uri -match 'releases/assets/(\d+)$' -and $Method -eq 'Delete') {
        $id = [int]$matches[1]; $st.release.assets = @($st.release.assets | Where-Object { $_.id -ne $id }); return
    }
    if ($Uri -match 'uploads.github.com.*\?name=(.+)$') {
        $name = $matches[1]
        $n = @($st.release.assets).Count + 1
        if ($global:failAt -eq "asset:$n") { throw "boom asset $n" }
        if ($st.release.assets | Where-Object { $_.name -eq $name }) { throw "already_exists $name" }
        $a = [pscustomobject]@{ id = $st.nextId++; name = $name; state = "uploaded"; size = (Get-Item $InFile).Length
            browser_download_url = "https://gh/dl/$name" }
        $st.release.assets = @($st.release.assets) + $a
        return $a
    }
    if ($Uri -match 'releases/7$' -and $Method -eq 'Patch') {
        if ($global:failAt -eq "publish") { throw "boom publish" }
        $st.release.draft = ($Body | ConvertFrom-Json).draft
        return $st.release
    }
    throw "unstubbed call: $Method $Uri"
}

$failures = 0
function Run-Publish([string]$failAt) {
    $global:failAt = $failAt; $global:calls = @()
    try {
        & (Join-Path $root "scripts/publish.ps1") -Version $version -ArtifactsDir $work -Changelog "notes" `
            -ModrinthToken "t" -ModrinthProjectId "openziti-mc" -GitHubToken "t" -GitHubRepo "o/r" | Out-Null
        return $true
    } catch { Write-Host "  (run failed: $($_.Exception.Message) at $($_.ScriptStackTrace))"; return $false }
}
function Expect([bool]$cond, [string]$what) {
    if ($cond) { Write-Host "ok   $what" } else { Write-Host "FAIL $what"; $global:failures++ }
}

# 1. Clean run.
New-State
Expect (Run-Publish $null) "clean run succeeds"
Expect ($state.modrinth.Count -eq 3 -and @($state.release.assets).Count -eq 3 -and -not $state.release.draft) "clean run: 3 versions, 3 assets, published"

# 2. Failure at each Modrinth upload, then resume.
foreach ($n in 1..3) {
    New-State
    Expect (-not (Run-Publish "modrinth:$n")) "modrinth failure at $n makes the run fail"
    Expect ($state.release -eq $null) "modrinth failure at $n leaves no GitHub release"
    Expect (Run-Publish $null) "re-run after modrinth failure at $n succeeds"
    Expect ($state.modrinth.Count -eq 3 -and @($state.release.assets).Count -eq 3 -and -not $state.release.draft) "re-run after modrinth ${n}: complete"
}

# 3. Failure at each asset upload: release stays draft, resume reuses it.
foreach ($n in 1..3) {
    New-State
    Expect (-not (Run-Publish "asset:$n")) "asset failure at $n makes the run fail"
    Expect ($state.release.draft -eq $true) "asset failure at $n leaves the release a draft"
    Expect (Run-Publish $null) "re-run after asset failure at $n succeeds"
    Expect (@($calls | Where-Object { $_ -match 'Post https://api.github.com/.*/releases$' }).Count -eq 0) "re-run after asset $n reuses the draft"
    Expect (@($state.release.assets).Count -eq 3 -and -not $state.release.draft) "re-run after asset ${n}: 3 assets, published"
}

# 4. Failure at publish, then resume.
New-State
Expect (-not (Run-Publish "publish")) "publish failure makes the run fail"
Expect ($state.release.draft -eq $true -and @($state.release.assets).Count -eq 3) "publish failure: draft with all assets"
Expect (Run-Publish $null) "re-run after publish failure succeeds"
Expect (-not $state.release.draft) "re-run after publish failure publishes"
Expect (@($calls | Where-Object { $_ -match '^Post https://uploads' }).Count -eq 0) "re-run uploads no assets again"

# 5. Partial (wrong-size) asset gets replaced.
New-State
Run-Publish "asset:3" | Out-Null
$state.release.assets[0].size = 1
Expect (Run-Publish $null) "re-run with a wrong-size asset succeeds"
Expect (@($calls | Where-Object { $_ -match '^Delete ' }).Count -eq 1 -and @($state.release.assets).Count -eq 3) "wrong-size asset deleted and re-uploaded"

# 6. Fully published: a re-run changes nothing.
New-State
Run-Publish $null | Out-Null
$global:calls = @()
Expect (Run-Publish $null) "re-run of a finished release succeeds"
Expect (@($calls | Where-Object { $_ -match '^(Post|Patch|Delete) ' }).Count -eq 0) "re-run of a finished release writes nothing"

Remove-Item -Recurse -Force $work
if ($failures) { Write-Host "$failures FAILED"; exit 1 }
Write-Host "ALL PASS"
