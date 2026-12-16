<#
.SYNOPSIS
  Launches one built openziti-mc jar on other Minecraft versions and reports whether it works there.

.DESCRIPTION
  For each target version this runs the compat/ harness (a Loom production run: real Fabric install, intermediary
  names at runtime) with the jar under test, the target's own Fabric API / Cloth Config / ModMenu, and a probe mod.
  The probe checks, per side:
    server: the dedicated server starts; every server mixin applies; Mixin audit passes; every class, method and field
            the mod references outside itself resolves.
    client: the title screen is reached; every client mixin applies; audit and linkage as above; the mod's config
            screen and the multiplayer screen open and render; a bare service name resolves through the resolver
            mixin.
  The run also fails on any Mixin error in the log, a crash report, a missing result, or a timeout.

  The jar's own "minecraft", "fabricloader" and "cloth-config" ranges are relaxed in a copy so the code is tested
  on versions it does not (yet) declare; its "java" requirement is kept, since that is a real limit.

  Every game process exits by itself once its checks finish; one that runs past -TimeoutMinutes is killed.

.EXAMPLE
  ./scripts/compat-test.ps1 -JarVersion 1.21.4 -Targets 1.21.4,1.21.5
.EXAMPLE
  ./scripts/compat-test.ps1 -Jar build/x.jar -Targets 1.21.6 -Sides server
#>
[CmdletBinding()]
param(
    # Path to the jar under test. Or use -JarVersion to take mc-<version>/build/libs (built if missing or older than
    # the checkout's HEAD commit, so a jar left from another branch is never the one tested).
    [string]$Jar,
    [string]$JarVersion,
    [Parameter(Mandatory)][string[]]$Targets,
    [string[]]$Sides = @("server", "client"),
    [int]$TimeoutMinutes = 10,
    # Drop io/netty/** from the copy, so the jar runs on the Netty Minecraft ships (as jars built without a bundled
    # Netty do).
    [switch]$StripNetty,
    # Override target pins, e.g. "cloth_config_version=26.4.173" (passed as -Ppin.<key>=<value>).
    [string[]]$Pin = @(),
    # Extra JDK homes for Gradle toolchains (26.x needs Java 25). Defaults to $env:OPENZITI_COMPAT_JDKS.
    [string]$JdkPaths = $env:OPENZITI_COMPAT_JDKS,
    # Where per-run results (one line each, plus copied logs) are written.
    [string]$OutDir,
    # A live zrok share token: the client joins it after Add Server (instead of making a world) and must reach the
    # world. Servers ignore it.
    [string]$Join,
    # Delete each run's game directory (worlds, logs, libraries copy) once its result, log and screenshots are copied.
    [switch]$Clean,
    # Live hosting instead of -Sides: the target's dedicated server hosts a zrok share (serverEnabled, serverNetwork) and a
    # client of the same version joins it.
    [switch]$ServerHost,
    # Live hosting instead of -Sides: a client opens its world to LAN on zrok and a second client of the same version
    # joins it.
    [switch]$LanHost,
    # Simple Voice Chat's Modrinth version (e.g. fabric-1.21.1-2.6.28) for -ServerHost / -LanHost: every game gets it,
    # and the joiner must connect voice chat and hear the host's test tone through the share.
    [string]$Voicechat,
    # A directory of other mods' jars (scripts/fetch-mods.ps1 fills one) that go into mods/ next to the jar under
    # test, for mod-compatibility runs.
    [string]$ExtraMods,
    # Appended to the jar tag in result names and run directories, e.g. the mod set under test.
    [string]$Label,
    # A zrok2 environment directory to host and join with instead of ~/.zrok2 (written to each run's openziti.json
    # as zrok2Root, and used for "zrok2 delete share"). Its parent stands in for the home directory of the zrok2 CLI,
    # so it has to be named .zrok2.
    [string]$Zrok2Root,
    # Each client starts with an empty zrok2 environment, as a player with no zrok account yet: the screens then ask
    # for the account token and offer "Get a zrok account". Ignored with -Zrok2Root.
    [switch]$FreshZrok,
    # Live hosting network: zrok (default) or openziti. OpenZiti needs -ZitiService and the two identity files below,
    # whose identities may bind and dial that service.
    [ValidateSet("zrok", "openziti")][string]$Network = "zrok",
    [string]$ZitiService,
    [string]$ZitiHostIdentity,
    [string]$ZitiJoinIdentity,
    # Failure scenarios instead of the plain checks: the dedicated server runs NegativeProbe (bad identities, a dead
    # controller, a fake zrok API that refuses, corrupt config; see docs/NEGATIVE-TESTS.md). Needs no network or account.
    [switch]$Negative
)

$ErrorActionPreference = "Stop"
# "pwsh -File" hands a comma list over as one string.
$Targets = @($Targets | ForEach-Object { $_ -split "," } | Where-Object { $_ })
$Pin = @($Pin | ForEach-Object { $_ -split "," } | Where-Object { $_ })
$Sides = @($Sides | ForEach-Object { $_ -split "," } | Where-Object { $_ })
$repo = Split-Path -Parent $PSScriptRoot
# One absolute -Zrok2Root for everything: the games resolve a relative path from their own run directory, and the
# share cleanup from this shell's. It must be an enabled zrok2 environment named .zrok2, checked before any game
# starts: the zrok2 CLI that deletes the test share finds its environment only as <home>/.zrok2.
if ($Zrok2Root) {
    $resolved = Resolve-Path -LiteralPath $Zrok2Root -ErrorAction SilentlyContinue
    if (-not $resolved -or (Split-Path -Leaf $resolved.Path) -ne ".zrok2") {
        throw "-Zrok2Root $Zrok2Root must be an existing directory named .zrok2"
    }
    if (-not (Test-Path -LiteralPath (Join-Path $resolved.Path "environment.json"))) {
        throw "-Zrok2Root $Zrok2Root is no enabled zrok2 environment (no environment.json)"
    }
    $Zrok2Root = $resolved.Path
}
$gradlew = Join-Path $repo ($IsWindows ? "gradlew.bat" : "gradlew")
if (-not $OutDir) { $OutDir = Join-Path $repo "compat/results" }
New-Item -ItemType Directory -Force $OutDir | Out-Null

# Start-Process joins -ArgumentList with spaces and does not quote, so an argument with a space (a JDK under
# "C:/Program Files") splits in two.
function ConvertTo-ArgList([string[]]$List) {
    @($List | ForEach-Object { $_ -match '\s' ? ('"' + $_ + '"') : $_ })
}

# A game that logs one of these has failed to start, and often waits on a modal dialog (Sodium's "Unsupported LWJGL",
# Fabric's incompatible-mods window) that nobody will click. The run is killed at once instead of at the timeout.
$fatalStartPattern = 'The game failed to start because|Incompatible mods found|Mod resolution encountered an incompatible mod set'

# The first fatal-startup line in a game log under $Dir (the run dir, or a run root holding server/ and client*/)
# written since $Since, so an earlier run's log in the same root does not count.
function Get-FatalStartLine([string]$Dir, [datetime]$Since) {
    if (-not $Dir) { return $null }
    $logs = @(Join-Path $Dir "logs/latest.log") + @(Get-ChildItem $Dir -Directory -ErrorAction SilentlyContinue |
        ForEach-Object { Join-Path $_.FullName "logs/latest.log" })
    foreach ($l in $logs) {
        if (-not (Test-Path $l) -or (Get-Item $l).LastWriteTime -lt $Since) { continue }
        $hit = Select-String -Path $l -Pattern $fatalStartPattern -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($hit) { return $hit.Line.Trim() }
    }
    return $null
}

# Answers the Gradle exit code, -1 on a timeout, or -2 when the game logged a fatal-startup line (see above) and was killed.
function Invoke-Gradle([string[]]$GradleArgs, [string]$LogFile, [int]$Minutes, [string]$KillMarker) {
    $all = @("--console=plain") + $GradleArgs
    if ($JdkPaths) { $all += "-Porg.gradle.java.installations.paths=$JdkPaths" }
    $p = Start-Process -FilePath $gradlew -ArgumentList (ConvertTo-ArgList $all) -WorkingDirectory $repo -NoNewWindow -PassThru `
        -RedirectStandardOutput $LogFile -RedirectStandardError "$LogFile.err"
    $started = Get-Date
    $deadline = $started.AddMinutes($Minutes)
    $done = $false
    while (-not $done -and (Get-Date) -lt $deadline) {
        $done = $p.WaitForExit(3000)
        if (-not $done -and ($fatal = Get-FatalStartLine $KillMarker $started)) {
            Write-Warning "game failed to start ($fatal); killing"
            Stop-GameProcess $KillMarker
            Stop-ProcessTree $p
            return -2
        }
    }
    if (-not $done) {
        Write-Warning "timed out after $Minutes min; killing"
        Stop-GameProcess $KillMarker
        Stop-ProcessTree $p
        return -1
    }
    # No bare WaitForExit() here: it also waits for the redirected output to close, and a Gradle daemon this run
    # spawned keeps that open for as long as the daemon lives.
    return $p.ExitCode
}

# Kills only the game JVM(s) whose command line carries this run's own directory. Never throws: cleanup goes on.
function Stop-GameProcess([string]$Marker) {
    if (-not $Marker) { return }
    try {
        if ($IsWindows) {
            $needle = $Marker.Replace('/', '\')
            Get-CimInstance Win32_Process -Filter "Name = 'java.exe' OR Name = 'javaw.exe'" -ErrorAction SilentlyContinue |
                Where-Object { $_.CommandLine -and ($_.CommandLine.Replace('/', '\') -like "*$needle*") } |
                # /T: with the processes it started, such as an error window in a child JVM.
                ForEach-Object { & taskkill /T /F /PID $_.ProcessId 2>$null | Out-Null }
        } else {
            & ps -axo "pid=,command=" | ForEach-Object {
                if ($_ -notmatch '^\s*(\d+)\s+(.*)$') { return }
                # Saved before the next -match, which replaces $Matches.
                $procId = [int]$Matches[1]
                $command = $Matches[2]
                if ($command -match 'java' -and $command.Contains($Marker)) {
                    Stop-Process -Id $procId -Force -ErrorAction SilentlyContinue
                }
            }
        }
    } catch {
        Write-Warning "could not stop the games under ${Marker}: $_"
    }
}

# Kills a process and its children (the Gradle wrapper and what it started).
function Stop-ProcessTree([System.Diagnostics.Process]$Process) {
    try {
        if ($IsWindows) { & taskkill /T /F /PID $Process.Id 2>$null | Out-Null }
        else { $Process.Kill($true) }
    } catch {
        Write-Warning "could not kill process $($Process.Id): $_"
    }
}

# Deletes the test share from the -Zrok2Root env (or the machine's ~/.zrok2). zrok2 reads its environment from
# <home>/.zrok2, home being USERPROFILE on Windows and HOME elsewhere (Go's os.UserHomeDir), so both point there.
function Remove-TestShare([string]$Token, [string]$Label) {
    $savedProfile = $env:USERPROFILE
    $savedHome = $env:HOME
    try {
        if ($Zrok2Root) {
            # $Zrok2Root is absolute and named .zrok2 (checked at the top), so the CLI reads exactly it.
            $zrokHome = Split-Path -Parent $Zrok2Root
            $env:USERPROFILE = $zrokHome
            $env:HOME = $zrokHome
        }
        $deleted = & zrok2 delete share $Token 2>&1
        Write-Host "[$Label] zrok2 delete share $Token -> $($LASTEXITCODE) $deleted"
    } catch {
        Write-Warning "[$Label] zrok2 delete share $Token failed: $_"
    } finally {
        $env:USERPROFILE = $savedProfile
        $env:HOME = $savedHome
    }
}

# Copies the jar with fabric.mod.json's minecraft / fabricloader / cloth-config ranges set to "*".
function New-RelaxedJar([string]$Source, [string]$Dest, [bool]$NoNetty) {
    Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
    # A fresh archive, not ZipFile "Update": Update rewrites directory entries as STORED with a data descriptor, and
    # ZipInputStream (the libsodium loader reads the mod jar with it) throws "only DEFLATED entries can have EXT
    # descriptor", so every Ziti dial failed.
    $src = [System.IO.Compression.ZipFile]::OpenRead($Source)
    $fs = [System.IO.File]::Create($Dest)
    $out = [System.IO.Compression.ZipArchive]::new($fs, "Create")
    try {
        $reader = [System.IO.StreamReader]::new($src.GetEntry("fabric.mod.json").Open())
        $json = $reader.ReadToEnd() | ConvertFrom-Json -AsHashtable
        $reader.Dispose()
        $declared = @{}
        foreach ($k in @("minecraft", "fabricloader", "cloth-config")) {
            if ($json.depends.ContainsKey($k)) { $declared[$k] = $json.depends[$k]; $json.depends[$k] = "*" }
        }
        foreach ($e in $src.Entries) {
            $name = $e.FullName
            if ($NoNetty -and ($name -like "io/netty/*" -or $name -like "META-INF/maven/io.netty/*" -or
                $name -eq "META-INF/io.netty.versions.properties" -or $name -like "META-INF/native/*netty*")) { continue }
            $n = $out.CreateEntry($name, [System.IO.Compression.CompressionLevel]::Optimal)
            $n.LastWriteTime = $e.LastWriteTime
            if ($name.EndsWith("/")) { continue }
            $o = $n.Open()
            if ($name -eq "fabric.mod.json") {
                $w = [System.IO.StreamWriter]::new($o)
                $w.Write(($json | ConvertTo-Json -Depth 20))
                $w.Dispose()
            } else {
                $i = $e.Open()
                $i.CopyTo($o)
                $i.Dispose()
                $o.Dispose()
            }
        }
        return $declared
    } finally {
        $out.Dispose()
        $fs.Dispose()
        $src.Dispose()
    }
}

function Initialize-RunDir([string]$Dir, [string]$Side, [int]$Port) {
    if (Test-Path $Dir) {
        foreach ($stale in @("compat-result.txt", "logs", "crash-reports", "mods", "world", "config")) {
            Remove-Item -Recurse -Force (Join-Path $Dir $stale) -ErrorAction SilentlyContinue
        }
    }
    New-Item -ItemType Directory -Force $Dir | Out-Null
    if ($Side -eq "server") {
        Set-Content -NoNewline -Path (Join-Path $Dir "eula.txt") -Value "eula=true`n"
        $props = @(
            "online-mode=false", "server-port=$Port", "level-type=minecraft\:flat", "generate-structures=false",
            "spawn-protection=0", "view-distance=3", "simulation-distance=3", "enable-query=false",
            "enable-rcon=false", "sync-chunk-writes=false",
            # 26.3+ servers default white-list to true; the harness's offline players are not on it.
            "white-list=false"
        )
        Set-Content -NoNewline -Path (Join-Path $Dir "server.properties") -Value (($props -join "`n") + "`n")
    } else {
        # Muted, windowed, no first-run screens between launch and the title screen.
        $opts = @(
            "onboardAccessibility:false", "narrator:0",
            "tutorialStep:none", "skipMultiplayerWarning:true", "joinedFirstServer:true", "pauseOnLostFocus:false",
            "fullscreen:false", "renderDistance:2", "simulationDistance:5", "realmsNotifications:false"
        ) + @("master", "music", "record", "weather", "block", "hostile", "neutral", "player", "ambient", "voice", "ui" |
            ForEach-Object { "soundCategory_${_}:0.0" })
        Set-Content -NoNewline -Path (Join-Path $Dir "options.txt") -Value (($opts -join "`n") + "`n")
    }
}

# Writes a run's config/openziti.json: the given settings plus zrok2Root from -Zrok2Root. Writes nothing when both are empty.
function Set-RunZrokRoot([string]$Dir, [hashtable]$Cfg = @{}) {
    if ($Zrok2Root) { $Cfg.zrok2Root = $Zrok2Root }
    elseif ($FreshZrok) { $Cfg.zrok2Root = (New-Item -ItemType Directory -Force (Join-Path $Dir "fresh-zrok/.zrok2")).FullName }
    if ($Cfg.Count -eq 0) { return }
    $cfgDir = New-Item -ItemType Directory -Force (Join-Path $Dir "config")
    Set-Content -NoNewline -Path (Join-Path $cfgDir "openziti.json") -Value ($Cfg | ConvertTo-Json)
}

$mixinErrorPattern = 'Mixin apply .*failed|InvalidInjectionException|InvalidMixinException|MixinTransformerError|' +
    'MixinApplyError|InjectionError|Critical injection failure|was not located in the target|' +
    'Mixin target .* could not be found|Incompatible mods found|NoSuchMethodError|NoSuchFieldError|' +
    'NoClassDefFoundError|AbstractMethodError|IncompatibleClassChangeError|Error loading class'

# Reads one game run's result: the probe's checks, Mixin or linkage errors in the logs, a crash report. Copies the
# result, log and screenshots to OutDir under <jarTag>-on-<target>-<label>.
function Get-RunRow([string]$target, [string]$side, [string]$dir, [string]$log, [int]$code, [datetime]$started) {
    $secs = [int]((Get-Date) - $started).TotalSeconds
    $status = "FAIL"
    $why = @()
    $resultFile = Join-Path $dir "compat-result.txt"
    if (Test-Path $resultFile) {
        $res = Get-Content $resultFile
        if ($res -contains "RESULT PASS") { $status = "PASS" }
        $why += $res | Where-Object { $_ -like "CHECK * FAIL*" } | ForEach-Object { $_ -replace '^CHECK ', '' }
    } else {
        $fatal = Get-FatalStartLine $dir $started
        $why += $fatal ? "failed to start: $fatal" : ($code -eq -1 ? "timeout, no result" : "no result (gradle exit $code)")
    }
    # Scan the game log for Mixin or linkage errors even if the probe passed.
    $gameLog = Join-Path $dir "logs/latest.log"
    $logText = @()
    if (Test-Path $gameLog) { $logText += Get-Content $gameLog }
    $logText += Get-Content $log -ErrorAction SilentlyContinue
    # The probe's own window/mouse mixins are optional and may miss on some versions; that is not the mod's fault.
    # Another mod's own mixin that misses (it names only its own mixin config, as Essential's optional OptiFine and
    # Fabric API hooks do under -Dmixin.debug.countInjections) is that mod's warning, not a conflict with this one.
    $hits = $logText | Select-String -Pattern $mixinErrorPattern |
        Where-Object { $_.Line -notmatch 'openziti_compat_probe' } |
        # Mods probe for optional integrations (C2ME for Starlight, others for VulkanMod) and log a class they could
        # not load; only a missing class of this mod counts.
        Where-Object { $_.Line -notmatch 'Error loading class: ' -or $_.Line -match 'Error loading class: org/openziti/' } |
        Where-Object {
            $configs = [regex]::Matches($_.Line, '[\w.-]*mixins[\w.-]*\.json') | ForEach-Object Value
            -not $configs -or ($configs | Where-Object { $_ -like 'openziti*' })
        } | Select-Object -First 5
    if ($hits) {
        $status = "FAIL"
        $why += $hits | ForEach-Object { $_.Line.Trim() }
    }
    $crash = Get-ChildItem (Join-Path $dir "crash-reports") -ErrorAction SilentlyContinue | Select-Object -First 1
    # A native crash writes no crash report, only hs_err_pid*.log in the run root (-XX:ErrorFile), which -Clean deletes.
    $hsErr = @(Get-ChildItem (Split-Path -Parent $dir) -Filter "hs_err_pid*.log" -ErrorAction SilentlyContinue |
        Where-Object { $_.LastWriteTime -ge $started })
    foreach ($h in $hsErr) {
        Copy-Item $h.FullName (Join-Path $OutDir "$jarTag-on-$target-$side.$($h.Name)") -Force
        $frame = Select-String -Path $h.FullName -Pattern '^# (C|J|j|V)\s+\[?.*' | Select-Object -First 1
        $status = "FAIL"
        $why += "native crash: " + ($frame ? $frame.Line.TrimStart('#', ' ') : $h.Name)
    }
    if ($crash) {
        $status = "FAIL"
        $why += "crash: " + ((Get-Content $crash.FullName | Select-Object -Skip 6 -First 1) -join " ")
    }
    if (Test-Path $gameLog) { Copy-Item $gameLog (Join-Path $OutDir "$jarTag-on-$target-$side.latest.log") -Force }
    if (Test-Path $resultFile) { Copy-Item $resultFile (Join-Path $OutDir "$jarTag-on-$target-$side.result.txt") -Force }
    Get-ChildItem (Join-Path $dir "screenshots") -Filter *.png -ErrorAction SilentlyContinue | ForEach-Object {
        Copy-Item $_.FullName (Join-Path $OutDir "$jarTag-on-$target-$side.$($_.Name)") -Force
    }

    $row = [pscustomobject]@{
        Jar = $jarTag; Target = $target; Side = $side; Status = $status; Seconds = $secs
        Why = ($why | Select-Object -Unique) -join " | "
    }
    return $row
}

# One live hosting run: start the host (dedicated server, or a client that opens its world to LAN on zrok), wait
# until the mod has bound the zrok share, run a client of the same version that joins it, then stop the host and
# delete the share. Answers the host's row and the joiner's row.
# Simple Voice Chat keeps a client's voice off (no playback) until its onboarding is done; a player does that once by
# pressing V. Test clients skip it. Without config_version, its migration from version 0 resets onboarding. Voice
# plays at its own volume, past Minecraft's master volume, so it is set to 0: the probe counts frames before playback.
function Skip-VoiceOnboarding([string]$Dir) {
    $cfg = New-Item -ItemType Directory -Force (Join-Path $Dir "config/voicechat")
    Set-Content -Path (Join-Path $cfg "voicechat-client.properties") -Value "config_version=1`nonboarding_finished=true`nvoice_chat_volume=0.0"
}

function Invoke-LiveHost([string]$target, [string]$runRoot, [string]$relaxed, [bool]$lan) {
    $name = ($lan ? "cl-" : "cj-") + ($target -replace '\.', '-')
    $token = "ozmc-$name"
    $ziti = $Network -eq "openziti"
    if ($ziti) { $name = $ZitiService; $token = $ZitiService }
    $stop = Join-Path $runRoot "stop-hosting"
    Remove-Item $stop -Force -ErrorAction SilentlyContinue
    $script:port++
    $hostSide = $lan ? "lan-host" : "server-host"
    $hostDir = Join-Path $runRoot ($lan ? "client" : "server")
    Initialize-RunDir $hostDir ($lan ? "client" : "server") $script:port
    $hostArgs = @("-p", "compat", "-Pmc=$target", "-PmodJar=$relaxed", "-PrunRoot=$runRoot", "-Pserve=$stop") + $extraArgs
    if ($ziti) { $hostArgs += "-Pnetwork=openziti" }
    if ($Voicechat) { $hostArgs += "-Pvoicechat=$Voicechat" }
    if ($lan) {
        Set-RunZrokRoot $hostDir ($ziti ? @{ identityPath = $ZitiHostIdentity; serviceName = $name } : @{})
        if ($Voicechat) { Skip-VoiceOnboarding $hostDir }
        $hostArgs += @("-PlanHost=$name", "compatClient")
    } elseif ($ziti) {
        Set-RunZrokRoot $hostDir @{ serverEnabled = $true; serverNetwork = 'openziti'; serviceName = $name; identityPath = $ZitiHostIdentity }
        $hostArgs += "compatServer"
    } else {
        Set-RunZrokRoot $hostDir @{ serverEnabled = $true; serverNetwork = 'zrok'; zrok2ShareName = $name; zrok2ShareOpen = $false }
        $hostArgs += "compatServer"
    }
    if ($JdkPaths) { $hostArgs += "-Porg.gradle.java.installations.paths=$JdkPaths" }
    $hostLog = Join-Path $OutDir "$jarTag-on-$target-$hostSide.gradle.log"
    Write-Host "[$jarTag on $target $hostSide] hosting $token"
    $hostStarted = Get-Date
    $hp = $null
    $up = $false
    $joinSide = $lan ? "lan-join" : "client-join"
    $joinDir = Join-Path $runRoot ($lan ? "client2" : "client")
    $joinRow = $null
    # The share is deleted whatever happens below, even when the run throws.
    try {
        $hp = Start-Process -FilePath $gradlew -ArgumentList (ConvertTo-ArgList (@("--console=plain") + $hostArgs)) -WorkingDirectory $repo `
            -NoNewWindow -PassThru -RedirectStandardOutput $hostLog -RedirectStandardError "$hostLog.err"

        # The mod logs this once the Ziti listener is up on the share. Checked every 5 s, or until the host exits.
        $bound = "Ziti listener bound on service '$token'"
        $gameLog = Join-Path $hostDir "logs/latest.log"
        $deadline = (Get-Date).AddMinutes($TimeoutMinutes)
        while ((Get-Date) -lt $deadline) {
            if ((Test-Path $gameLog) -and (Select-String -Path $gameLog -SimpleMatch $bound -Quiet)) { $up = $true; break }
            if ($hp.WaitForExit(5000)) { break }
            if ($fatal = Get-FatalStartLine $hostDir $hostStarted) {
                Write-Warning "host failed to start ($fatal); killing"
                Stop-GameProcess $hostDir
                break
            }
        }

        $joinLog = Join-Path $OutDir "$jarTag-on-$target-$joinSide.gradle.log"
        if ($up) {
            Write-Host "[$jarTag on $target $joinSide] joining $token"
            $script:port++
            Initialize-RunDir $joinDir "client" $script:port
            Set-RunZrokRoot $joinDir ($ziti ? @{ identityPath = $ZitiJoinIdentity } : @{})
            if ($Voicechat) { Skip-VoiceOnboarding $joinDir }
            $joinStarted = Get-Date
            $joinArgs = @("-p", "compat", "-Pmc=$target", "-PmodJar=$relaxed", "-PrunRoot=$runRoot",
                "-PclientDir=$(Split-Path -Leaf $joinDir)", "-Pjoin=$token", "compatClient") + $extraArgs
            if ($ziti) { $joinArgs += "-Pnetwork=openziti" }
            if ($Voicechat) { $joinArgs += "-Pvoicechat=$Voicechat" }
            $code = Invoke-Gradle $joinArgs $joinLog $TimeoutMinutes $joinDir
            $joinRow = Get-RunRow $target $joinSide $joinDir $joinLog $code $joinStarted
        }

        # Stop the host: the probe sees the file, writes its result and halts.
        Set-Content -Path $stop -Value "stop"
        if (-not $hp.WaitForExit(120000)) {
            Write-Warning "host did not stop; killing"
            Stop-GameProcess $hostDir
            Stop-ProcessTree $hp
        }
        Stop-GameProcess $runRoot
        $hostRow = Get-RunRow $target $hostSide $hostDir $hostLog ($hp.HasExited ? $hp.ExitCode : -1) $hostStarted
        if (-not $up) {
            $hostRow.Status = "FAIL"
            $hostRow.Why = (@("share $token never bound") + @($hostRow.Why | Where-Object { $_ })) -join " | "
            $joinRow = [pscustomobject]@{ Jar = $jarTag; Target = $target; Side = $joinSide; Status = "SKIP"; Seconds = 0
                Why = "host never bound" }
        }
    } finally {
        if ($hp -and -not $hp.HasExited) {
            Stop-GameProcess $runRoot
            Stop-ProcessTree $hp
        }
        if (-not $ziti) { Remove-TestShare $token "$jarTag on $target" }
    }
    if ($Clean) {
        Remove-Item -Recurse -Force $hostDir, $joinDir -ErrorAction SilentlyContinue
    }
    return @($hostRow, $joinRow)
}

# Resolve the jar under test.
if (-not $Jar) {
    if (-not $JarVersion) { throw "pass -Jar or -JarVersion" }
    $libs = Join-Path $repo "mc-$JarVersion/build/libs"
    # openziti-mc-<ver>.mc<JarVersion>.jar, or a band module's openziti-mc-<ver>.mc<first>-<last>.jar.
    $releaseJar = { Get-ChildItem $libs -Filter "openziti-mc-*.jar" -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match '\.mc\d+(\.\d+)*(-\d+(\.\d+)*)?\.jar$' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1 -ExpandProperty FullName }
    $Jar = & $releaseJar
    # A jar from before HEAD's commit may be another branch's build: rebuild (Gradle skips it if it is up to date).
    $headTime = [DateTimeOffset]::FromUnixTimeSeconds([long](& git -C $repo log -1 --format=%ct HEAD)).UtcDateTime
    if ($Jar -and (Get-Item $Jar).LastWriteTimeUtc -lt $headTime) {
        Write-Host "jar $(Split-Path -Leaf $Jar) is older than HEAD; rebuilding"
        $Jar = $null
    }
    if (-not $Jar) {
        Write-Host "building mc-$JarVersion"
        $code = Invoke-Gradle @("--configure-on-demand", ":mc-${JarVersion}:assemble") `
            (Join-Path $OutDir "build-$JarVersion.log") 30 $null
        if ($code -ne 0) { throw "build of mc-$JarVersion failed; see $OutDir/build-$JarVersion.log" }
        $Jar = & $releaseJar
    }
}
$Jar = (Resolve-Path $Jar).Path
$jarTag = [IO.Path]::GetFileNameWithoutExtension($Jar) -replace '^openziti-mc-[^.]+\.[^.]+\.[^.]+\.', ''
if ($StripNetty) { $jarTag += "-nonetty" }
if ($Label) { $jarTag += "+$Label" }
if ($Network -eq "openziti" -and ($ServerHost -or $LanHost)) { $jarTag += "+ziti" }
$baseExtraArgs = @()
if ($Negative) {
    # -Sides client-negative runs just the client scenarios.
    if (-not $PSBoundParameters.ContainsKey("Sides")) { $Sides = @("server", "server-bindfail", "client-negative") }
    $jarTag += "+negative"
}
if ($ExtraMods) { $baseExtraArgs += "-PextraMods=$((Resolve-Path $ExtraMods).Path)" }
Write-Host "jar under test: $Jar ($jarTag)"

$results = @()
$port = 25790
foreach ($target in $Targets) {
    # Loom picks the game's LWJGL from the Java that runs Gradle, not the toolchain: on Gradle's Java 21+ it swaps a
    # Java 17 version's LWJGL 3.3.1 for 3.3.2-snapshot, which no launcher ships and Sodium refuses to start on. Telling
    # it the target's own Java keeps the LWJGL a player has.
    $javaLine = Select-String -Path (Join-Path $repo "mc-$target/gradle.properties") -Pattern '^java_version=(\d+)' -ErrorAction SilentlyContinue |
        Select-Object -First 1
    $targetJava = $javaLine ? $javaLine.Matches[0].Groups[1].Value : $null
    $extraArgs = $baseExtraArgs + @($targetJava ? @("-Pfabric.loom.runtimeJavaCompatibilityVersion=$targetJava") : @())
    $runRoot = Join-Path $repo "compat/run/$jarTag-on-$target"
    New-Item -ItemType Directory -Force $runRoot | Out-Null
    $relaxed = Join-Path $runRoot "jar-under-test.jar"
    $declared = New-RelaxedJar $Jar $relaxed $StripNetty.IsPresent
    if ($ServerHost -or $LanHost) {
        $modes = @()
        if ($ServerHost) { $modes += $false }
        if ($LanHost) { $modes += $true }
        foreach ($lan in $modes) {
            foreach ($row in (Invoke-LiveHost $target $runRoot $relaxed $lan)) {
                Write-Host "[$jarTag on $target $($row.Side)] $($row.Status) $($row.Why)"
                $results += $row
            }
        }
        if ($Clean) { Remove-Item -Recurse -Force $runRoot -ErrorAction SilentlyContinue }
        continue
    }
    foreach ($side in $Sides) {
        $port++
        # "server-bindfail" (-Negative) is a second run of the dedicated server, in the same folder.
        $kind = $side -like "server*" ? "server" : "client"
        $dir = Join-Path $runRoot $kind
        Initialize-RunDir $dir $kind $port
        if ($side -eq "client") { Set-RunZrokRoot $dir }
        # A servers.dat that is not NBT, there before the game starts (7.2: the startup path, not only a reload).
        if ($side -eq "client-negative") { [IO.File]::WriteAllBytes((Join-Path $dir "servers.dat"), [byte[]](0x0a, 0xff, 0x00, 0x41, 0x42, 0x13, 0x37)) }
        $task = $kind -eq "server" ? "compatServer" : "compatClient"
        $log = Join-Path $OutDir "$jarTag-on-$target-$side.gradle.log"
        Write-Host "[$jarTag on $target $side] running"
        $started = Get-Date
        $pinArgs = @($Pin | ForEach-Object { "-Ppin.$_" })
        if ($Join -and $side -eq "client") { $pinArgs += "-Pjoin=$Join" }
        if ($Negative) { $pinArgs += "-Pnegative=" + ($side -eq "server-bindfail" ? "bindfail" : $side -eq "client-negative" ? "client" : "true") }
        $code = Invoke-Gradle (@("-p", "compat", "-Pmc=$target", "-PmodJar=$relaxed", "-PrunRoot=$runRoot", $task) + $pinArgs + $extraArgs) `
            $log $TimeoutMinutes $runRoot
        Stop-GameProcess $runRoot

        $row = Get-RunRow $target $side $dir $log $code $started
        $results += $row
        Write-Host "[$jarTag on $target $side] $($row.Status) $($row.Why)"
        if ($Clean) { Remove-Item -Recurse -Force $dir -ErrorAction SilentlyContinue }
    }
    if ($Clean) { Remove-Item -Recurse -Force $runRoot -ErrorAction SilentlyContinue }
}

$summary = Join-Path $OutDir "summary.tsv"
if (-not (Test-Path $summary)) { "jar`ttarget`tside`tstatus`tseconds`twhy" | Set-Content $summary }
$results | ForEach-Object { "$($_.Jar)`t$($_.Target)`t$($_.Side)`t$($_.Status)`t$($_.Seconds)`t$($_.Why)" } |
    Add-Content $summary
$results | Format-Table Jar, Target, Side, Status, Seconds, Why -AutoSize -Wrap
if ($results | Where-Object Status -ne "PASS") { exit 1 }
