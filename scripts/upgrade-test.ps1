<#
.SYNOPSIS
  Real 0.4.x -> 0.5.0 upgrade test: a dedicated server and a client run the old jar, then the new jar in the same
  game folders, and must still host and join over OpenZiti with no change by hand.

.DESCRIPTION
  Uses the compat harness (compat/, Loom production runs) but keeps each game folder between runs, which
  compat-test.ps1 does not. Phases, each a server + client pair (one pair at a time):
    old    the old jar. The server binds -Service with -Identity (serverEnabled); the client saves a server entry with
           the bare service name, as 0.4.x did, and joins it from the list.
    new    the new jar swapped in (mods/ emptied, nothing else touched). Both must upgrade: originals backed up
           byte for byte, config in the new format, the server entry tagged OpenZiti; the server binds and the client
           joins the saved entry.
    again  the new jar a second time: the upgrade is a no-op (no new backup).
    rollback  the 0.4.x files copied back from the backup (as a player going back to 0.4.x would), then the new jar
           again: the 0.4.x config is seen despite the marker, a second backup is taken, and the files are upgraded
           again; the server binds and the client joins.
    pending  an install upgraded by an early 0.5.0 build, which left servers.dat untagged with serversDat "pending" in
           the marker: the untagged 0.4.x servers.dat is put back and the marker set so, then the new jar (no hosting)
           must tag the list on start and record serversDat "done", with no new backup.
    fresh  the new jar in empty folders: nothing to upgrade, no backup, the marker says "new install".
  Every game closes itself when its check ends; results go to compat/results/upgrade/summary.txt.

.EXAMPLE
  ./scripts/upgrade-test.ps1 -OldJar dl/openziti-mc-0.4.1.mc1.21.10.jar -NewJar mc-1.20.5/build/libs/openziti-mc-0.5.0.mc1.20.5-1.21.11.jar `
      -Target 1.21.10 -Service ozmc-upg041 -Identity path/to/identity.json
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$OldJar,
    [Parameter(Mandatory)][string]$NewJar,
    [string]$Target = "1.21.10",
    # An OpenZiti service the identity may Bind and Dial (a reserved zrok share token works: its environment
    # identity is an OpenZiti identity, with an access for Dial).
    [Parameter(Mandatory)][string]$Service,
    [Parameter(Mandatory)][string]$Identity,
    [string[]]$Phases = @("old", "new", "again", "rollback", "pending", "fresh"),
    [int]$TimeoutMinutes = 10,
    [string]$JdkPaths = $env:OPENZITI_COMPAT_JDKS
)

$ErrorActionPreference = "Stop"
$Phases = @($Phases | ForEach-Object { $_ -split "," } | Where-Object { $_ })
$repo = Split-Path -Parent $PSScriptRoot
$gradlew = Join-Path $repo ($IsWindows ? "gradlew.bat" : "gradlew")
$OldJar = (Resolve-Path $OldJar).Path
$NewJar = (Resolve-Path $NewJar).Path
$Identity = (Resolve-Path $Identity).Path
$out = Join-Path $repo "compat/results/upgrade"
New-Item -ItemType Directory -Force $out | Out-Null
$summary = Join-Path $out "summary.txt"
$script:failures = 0

function Write-Check([string]$phase, [string]$check, [bool]$ok, [string]$detail) {
    $line = "{0,-6} {1,-4} {2,-28} {3}" -f $phase, ($ok ? "PASS" : "FAIL"), $check, $detail
    if (-not $ok) { $script:failures++ }
    Write-Host $line
    Add-Content -Path $summary -Value $line
}

function Get-Hash([string]$path) {
    if (-not (Test-Path $path)) { return $null }
    return (Get-FileHash -Algorithm SHA256 $path).Hash
}

# Kills only game JVMs whose command line carries this folder.
function Stop-GameProcess([string]$Marker) {
    $needle = $Marker.Replace('/', '\')
    Get-CimInstance Win32_Process -Filter "Name = 'java.exe' OR Name = 'javaw.exe'" -ErrorAction SilentlyContinue |
        Where-Object { $_.CommandLine -and ($_.CommandLine.Replace('/', '\') -like "*$needle*") } |
        ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
}

function Start-Gradle([string[]]$GradleArgs, [string]$LogFile) {
    $all = @("--console=plain") + $GradleArgs
    if ($JdkPaths) { $all += "-Porg.gradle.java.installations.paths=$JdkPaths" }
    return Start-Process -FilePath $gradlew -ArgumentList $all -WorkingDirectory $repo -NoNewWindow -PassThru `
        -RedirectStandardOutput $LogFile -RedirectStandardError "$LogFile.err"
}

function Initialize-Game([string]$dir, [string]$side, [int]$port, [bool]$old) {
    New-Item -ItemType Directory -Force $dir | Out-Null
    if ($side -eq "server") {
        Set-Content -NoNewline -Path (Join-Path $dir "eula.txt") -Value "eula=true`n"
        $props = @("online-mode=false", "server-port=$port", "level-type=minecraft\:flat", "generate-structures=false",
            "spawn-protection=0", "view-distance=3", "simulation-distance=3", "sync-chunk-writes=false")
        Set-Content -NoNewline -Path (Join-Path $dir "server.properties") -Value (($props -join "`n") + "`n")
    } else {
        $opts = @("onboardAccessibility:false", "soundCategory_master:0.0", "narrator:0", "tutorialStep:none",
            "skipMultiplayerWarning:true", "joinedFirstServer:true", "pauseOnLostFocus:false", "fullscreen:false",
            "renderDistance:2", "simulationDistance:5", "realmsNotifications:false")
        Set-Content -NoNewline -Path (Join-Path $dir "options.txt") -Value (($opts -join "`n") + "`n")
    }
    if (-not $old) { return }
    # What a 0.4.x player set up: the identity in config/openziti/, and config/openziti.json in 0.4.x's format.
    $cfgDir = New-Item -ItemType Directory -Force (Join-Path $dir "config/openziti")
    Copy-Item $Identity (Join-Path $cfgDir "identity.json")
    $cfg = [ordered]@{ identityPath = "config/openziti/identity.json"; serverEnabled = ($side -eq "server")
        serviceName = ($side -eq "server" ? $Service : "openziti-mc") }
    Set-Content -NoNewline -Path (Join-Path $dir "config/openziti.json") -Value ($cfg | ConvertTo-Json)
}

# One server + client pair with $jar in mods/. Answers the client's result lines.
function Invoke-Pair([string]$phase, [string]$root, [string]$jar, [bool]$hosting, [string[]]$clientArgs) {
    foreach ($side in @("server", "client")) {
        # The jar swap: mods/ is emptied and refilled by the run; nothing else in the folder is touched.
        Remove-Item -Recurse -Force (Join-Path $root "$side/mods"), (Join-Path $root "$side/compat-result.txt") `
            -ErrorAction SilentlyContinue
    }
    $stop = Join-Path $root "stop-hosting"
    Remove-Item $stop -Force -ErrorAction SilentlyContinue
    $serverLog = Join-Path $out "$phase-server.gradle.log"
    $sArgs = @("-p", "compat", "-Pmc=$Target", "-PmodJar=$jar", "-PrunRoot=$root")
    if ($hosting) { $sArgs += @("-Pserve=$stop", "-PserveOpenZiti=true") }
    $sp = Start-Gradle ($sArgs + "compatServer") $serverLog
    $gameLog = Join-Path $root "server/logs/latest.log"
    $bound = "Ziti listener bound on service '$Service'"
    $up = $false
    $deadline = (Get-Date).AddMinutes($TimeoutMinutes)
    if ($hosting) {
        # Wait for a new latest.log (this run's) to say the listener is bound.
        $started = Get-Date
        while ((Get-Date) -lt $deadline) {
            if ((Test-Path $gameLog) -and (Get-Item $gameLog).LastWriteTime -gt $started -and
                (Select-String -Path $gameLog -SimpleMatch $bound -Quiet)) { $up = $true; break }
            if ($sp.WaitForExit(5000)) { break }
        }
        Write-Check $phase "server-bound" $up ($up ? $bound : "no '$bound' in server/logs/latest.log")
    } else {
        if (-not $sp.WaitForExit($TimeoutMinutes * 60000)) { Stop-GameProcess (Join-Path $root "server") }
    }
    $clientLog = Join-Path $out "$phase-client.gradle.log"
    $cp = Start-Gradle (@("-p", "compat", "-Pmc=$Target", "-PmodJar=$jar", "-PrunRoot=$root") + $clientArgs +
        "compatClient") $clientLog
    if (-not $cp.WaitForExit($TimeoutMinutes * 60000)) {
        Write-Warning "client timed out; killing"
        Stop-GameProcess (Join-Path $root "client")
    }
    Stop-GameProcess (Join-Path $root "client")
    Set-Content -Path $stop -Value "stop"
    if (-not $sp.WaitForExit(120000)) {
        Write-Warning "server did not stop; killing"
        Stop-GameProcess (Join-Path $root "server")
    }
    Stop-GameProcess (Join-Path $root "server")
    foreach ($side in @("server", "client")) {
        $l = Join-Path $root "$side/logs/latest.log"
        if (Test-Path $l) { Copy-Item $l (Join-Path $out "$phase-$side.latest.log") -Force }
        $r = Join-Path $root "$side/compat-result.txt"
        if (Test-Path $r) { Copy-Item $r (Join-Path $out "$phase-$side.result.txt") -Force }
    }
    $res = Join-Path $root "client/compat-result.txt"
    return (Test-Path $res) ? @(Get-Content $res) : @()
}

function Test-Join([string]$phase, [string[]]$res) {
    [string]$join = $res | Where-Object { $_ -like "CHECK live-join*" } | Select-Object -First 1
    Write-Check $phase "client-joined-saved-entry" ($join -like "CHECK live-join PASS*") ($join ? $join : "no live-join result")
}

function Test-ServersDatHas([string]$root, [string]$name) {
    $p = Join-Path $root "client/servers.dat"
    return (Test-Path $p) -and [Text.Encoding]::ASCII.GetString([IO.File]::ReadAllBytes($p)).Contains($name)
}

function Get-Log([string]$phase, [string]$side) {
    $p = Join-Path $out "$phase-$side.latest.log"
    return (Test-Path $p) ? (Get-Content $p -Raw) : ""
}

Set-Content -Path $summary -Value "upgrade test $(Get-Date -Format s): old=$(Split-Path -Leaf $OldJar) new=$(Split-Path -Leaf $NewJar) on $Target, service $Service"
$root = Join-Path $repo "compat/run/upgrade-$Target"
# No spaces: Start-Process would split the Gradle argument.
$entry = "UpgradeTest"
$files = @{
    "server config" = "server/config/openziti.json"; "server identity" = "server/config/openziti/identity.json"
    "client config" = "client/config/openziti.json"; "client identity" = "client/config/openziti/identity.json"
    "client servers.dat" = "client/servers.dat"
}
$before = @{}

if ($Phases -contains "old") {
    if (Test-Path $root) { Stop-GameProcess $root; Remove-Item -Recurse -Force $root }
    Initialize-Game (Join-Path $root "server") "server" 25871 $true
    Initialize-Game (Join-Path $root "client") "client" 0 $true
    $res = Invoke-Pair "old" $root $OldJar $true @("-PaddServer=$entry=$Service", "-PjoinSaved=$entry")
    Test-Join "old" $res
    # On 1.20.4 the 0.4.1 join run has ended with an empty servers.dat (cause not found; 0.4.1 has no ServerList
    # mixin). The upgrade needs a servers.dat that 0.4.x wrote, so save the entry again with 0.4.1, without a join.
    if (-not (Test-ServersDatHas $root $entry)) {
        Add-Content -Path $summary -Value "old    NOTE servers.dat lost '$entry' during the 0.4.x join; saving it again with 0.4.x, no join"
        $null = Invoke-Pair "old-resave" $root $OldJar $false @("-PaddServer=$entry=$Service")
        Write-Check "old" "servers-dat-has-entry" (Test-ServersDatHas $root $entry) "client/servers.dat holds '$entry'"
    }
}
foreach ($k in $files.Keys) { $before[$k] = Get-Hash (Join-Path $root $files[$k]) }

if ($Phases -contains "new") {
    $res = Invoke-Pair "new" $root $NewJar $true @("-PjoinSaved=$entry")
    Test-Join "new" $res
    foreach ($side in @("server", "client")) {
        $modDir = Join-Path $root "$side/config/openziti"
        $marker = Join-Path $modDir "upgrade.json"
        $m = (Test-Path $marker) ? (Get-Content $marker -Raw | ConvertFrom-Json) : $null
        Write-Check "new" "$side-marker" ($m -and $m.from -eq "0.4.x" -and $m.format -eq "0.5.0") `
            ($m ? "from=$($m.from) format=$($m.format) serversDat=$($m.serversDat)" : "no $marker")
        $backups = @(Get-ChildItem $modDir -Directory -Filter "backup-0.4.x-*" -ErrorAction SilentlyContinue)
        Write-Check "new" "$side-one-backup" ($backups.Count -eq 1) ("{0} backup folder(s): {1}" -f $backups.Count, ($backups.Name -join ", "))
        if ($backups.Count -ge 1) {
            $b = $backups[0].FullName
            $pairs = @(@("$side config", "openziti.json"), @("$side identity", "identity/identity.json"))
            if ($side -eq "client") { $pairs += , @("client servers.dat", "servers.dat") }
            foreach ($p in $pairs) {
                $same = $before[$p[0]] -and ((Get-Hash (Join-Path $b $p[1])) -eq $before[$p[0]])
                Write-Check "new" "backup-$($p[0] -replace ' ', '-')" $same "$($p[1]) in $($backups[0].Name) equals the 0.4.x file"
            }
            Write-Check "new" "$side-backup-manifest" (Test-Path (Join-Path $b "BACKUP.txt")) "BACKUP.txt"
        }
        $idSame = (Get-Hash (Join-Path $root "$side/config/openziti/identity.json")) -eq $before["$side identity"]
        Write-Check "new" "$side-identity-untouched" $idSame "config/openziti/identity.json unchanged"
        $cfg = Get-Content (Join-Path $root "$side/config/openziti.json") -Raw | ConvertFrom-Json
        $want = $side -eq "server" ? "openziti" : "internet"
        $ok = ($cfg.PSObject.Properties.Name -contains "zrok2Mode") -and $cfg.lanNetwork -eq $want -and
            $cfg.identityPath -eq "config/openziti/identity.json" -and $cfg.serverEnabled -eq ($side -eq "server")
        Write-Check "new" "$side-config-new-format" $ok "lanNetwork=$($cfg.lanNetwork) serverEnabled=$($cfg.serverEnabled) serviceName=$($cfg.serviceName)"
    }
    $dat = [IO.File]::ReadAllBytes((Join-Path $root "client/servers.dat"))
    $tagged = [Text.Encoding]::ASCII.GetString($dat).Contains("openzitiNetwork")
    Write-Check "new" "servers-dat-tagged" $tagged "servers.dat entry carries openzitiNetwork"
    $log = Get-Log "new" "client"
    Write-Check "new" "client-log-says-upgraded" ($log -match "\[upgrade\] Done: OpenZiti MC upgraded your 0.4.x") `
        (([regex]::Match($log, "\[upgrade\] Done: [^\r\n]*")).Value)
    $slog = Get-Log "new" "server"
    Write-Check "new" "server-log-says-upgraded" ($slog -match "\[upgrade\] Done:") (([regex]::Match($slog, "\[upgrade\] Done: [^\r\n]*")).Value)
}

if ($Phases -contains "again") {
    $snap = @{}
    foreach ($k in $files.Keys) { $snap[$k] = Get-Hash (Join-Path $root $files[$k]) }
    $res = Invoke-Pair "again" $root $NewJar $true @("-PjoinSaved=$entry")
    Test-Join "again" $res
    foreach ($side in @("server", "client")) {
        $n = @(Get-ChildItem (Join-Path $root "$side/config/openziti") -Directory -Filter "backup-*").Count
        Write-Check "again" "$side-no-new-backup" ($n -eq 1) "$n backup folder(s)"
        $log = Get-Log "again" $side
        Write-Check "again" "$side-noop-logged" ($log -match "already in the 0.5.0 format \([^)]*\); nothing to upgrade") "marker found, no-op logged"
    }
    $idsSame = ((Get-Hash (Join-Path $root $files["server identity"])) -eq $snap["server identity"]) -and
        ((Get-Hash (Join-Path $root $files["client identity"])) -eq $snap["client identity"])
    Write-Check "again" "identities-untouched" $idsSame ""
    Write-Check "again" "servers-dat-kept" (Test-ServersDatHas $root $entry) "client/servers.dat still holds '$entry' after a 0.5.0 join"
}

if ($Phases -contains "rollback") {
    foreach ($side in @("server", "client")) {
        $b = @(Get-ChildItem (Join-Path $root "$side/config/openziti") -Directory -Filter "backup-0.4.x-*")[0].FullName
        Copy-Item (Join-Path $b "openziti.json") (Join-Path $root "$side/config/openziti.json") -Force
        if ($side -eq "client") { Copy-Item (Join-Path $b "servers.dat") (Join-Path $root "client/servers.dat") -Force }
    }
    $res = Invoke-Pair "rollback" $root $NewJar $true @("-PjoinSaved=$entry")
    Test-Join "rollback" $res
    foreach ($side in @("server", "client")) {
        $modDir = Join-Path $root "$side/config/openziti"
        $n = @(Get-ChildItem $modDir -Directory -Filter "backup-0.4.x-*").Count
        Write-Check "rollback" "$side-second-backup" ($n -eq 2) "$n backup folder(s)"
        $m = Get-Content (Join-Path $modDir "upgrade.json") -Raw | ConvertFrom-Json
        Write-Check "rollback" "$side-marker" ($m.from -eq "0.4.x") "from=$($m.from) serversDat=$($m.serversDat)"
        $cfg = Get-Content (Join-Path $root "$side/config/openziti.json") -Raw | ConvertFrom-Json
        $want = $side -eq "server" ? "openziti" : "internet"
        Write-Check "rollback" "$side-config-new-format" ($cfg.lanNetwork -eq $want) "lanNetwork=$($cfg.lanNetwork)"
        $log = Get-Log "rollback" $side
        Write-Check "rollback" "$side-log-says-again" ($log -match "in the 0.4.x format again") "re-upgrade logged"
    }
    $dat = [IO.File]::ReadAllBytes((Join-Path $root "client/servers.dat"))
    Write-Check "rollback" "servers-dat-tagged" ([Text.Encoding]::ASCII.GetString($dat).Contains("openzitiNetwork")) "servers.dat entry carries openzitiNetwork"
}

if ($Phases -contains "pending") {
    $modDir = Join-Path $root "client/config/openziti"
    $backups = @(Get-ChildItem $modDir -Directory -Filter "backup-0.4.x-*" | Sort-Object Name)
    Copy-Item (Join-Path $backups[0].FullName "servers.dat") (Join-Path $root "client/servers.dat") -Force
    $markerPath = Join-Path $modDir "upgrade.json"
    $m = Get-Content $markerPath -Raw | ConvertFrom-Json
    # The marker as the early build wrote it: no state, serversDat pending, no count.
    $m.PSObject.Properties.Remove("state")
    $m.PSObject.Properties.Remove("serversTagged")
    $m.serversDat = "pending"
    Set-Content -NoNewline -Path $markerPath -Value ($m | ConvertTo-Json)
    $null = Invoke-Pair "pending" $root $NewJar $false @()
    $m = Get-Content $markerPath -Raw | ConvertFrom-Json
    Write-Check "pending" "client-marker-done" ($m.serversDat -eq "done") "serversDat=$($m.serversDat) serversTagged=$($m.serversTagged)"
    $dat = [IO.File]::ReadAllBytes((Join-Path $root "client/servers.dat"))
    Write-Check "pending" "servers-dat-tagged" ([Text.Encoding]::ASCII.GetString($dat).Contains("openzitiNetwork")) "servers.dat entry carries openzitiNetwork"
    $n = @(Get-ChildItem $modDir -Directory -Filter "backup-0.4.x-*").Count
    Write-Check "pending" "client-no-new-backup" ($n -eq $backups.Count) "$n backup folder(s)"
    $log = Get-Log "pending" "client"
    Write-Check "pending" "client-log-says-pending" ($log -match "left pending by an earlier upgrade") "pending list tagged and logged"
}

if ($Phases -contains "fresh") {
    $froot = Join-Path $repo "compat/run/upgrade-fresh-$Target"
    if (Test-Path $froot) { Stop-GameProcess $froot; Remove-Item -Recurse -Force $froot }
    Initialize-Game (Join-Path $froot "server") "server" 25872 $false
    Initialize-Game (Join-Path $froot "client") "client" 0 $false
    $null = Invoke-Pair "fresh" $froot $NewJar $false @("-PaddServer=Fresh=example.org")
    foreach ($side in @("server", "client")) {
        $modDir = Join-Path $froot "$side/config/openziti"
        $marker = Join-Path $modDir "upgrade.json"
        $m = (Test-Path $marker) ? (Get-Content $marker -Raw | ConvertFrom-Json) : $null
        Write-Check "fresh" "$side-marker" ($m -and $m.from -eq "new install") ($m ? "from=$($m.from)" : "no $marker")
        $n = @(Get-ChildItem $modDir -Directory -Filter "backup-*" -ErrorAction SilentlyContinue).Count
        Write-Check "fresh" "$side-no-backup" ($n -eq 0) "$n backup folder(s)"
    }
}

Write-Host ""
Write-Host ($script:failures -eq 0 ? "ALL PASS" : "$($script:failures) FAILED") "-- $summary"
Add-Content -Path $summary -Value ($script:failures -eq 0 ? "ALL PASS" : "$($script:failures) FAILED")
exit ($script:failures -eq 0 ? 0 : 1)
