#!/usr/bin/env pwsh
# Relocation smoke test on the release jar(s) of one MC module: runs scripts/ShadowKotlinSmoke.java against each jar.
#
#   ./scripts/smoke-release.ps1 -Mc 1.20.1
#
# The release jar leaves org.slf4j out on purpose (the game supplies slf4j-api), so the classpath is the jar plus the
# slf4j-api jar the module's dependencies resolve to (task printSlf4jApiJar). -NoSlf4j leaves it off, to prove the
# libsodium check needs it. Build first: ./gradlew ":mc-<Mc>:build" --no-daemon --configure-on-demand
param(
    [Parameter(Mandatory)][string]$Mc,
    [switch]$NoSlf4j
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$libs = Join-Path $root "mc-$Mc/build/libs"
$jars = @(Get-ChildItem $libs -Filter "openziti-mc-*.mc*.jar" |
    Where-Object { $_.Name -notmatch '-(dev-shadow|dev|sources)\.jar$' })
if ($jars.Count -eq 0) { throw "No release jar under $libs" }

$cp = @()
if (-not $NoSlf4j) {
    $gradleArgs = @(":mc-${Mc}:printSlf4jApiJar", '--no-daemon', '--configure-on-demand', '-q')
    if ($IsWindows) { $out = & (Join-Path $root 'gradlew.bat') @gradleArgs }
    else { $out = & sh (Join-Path $root 'gradlew') @gradleArgs }
    if ($LASTEXITCODE -ne 0) { throw "printSlf4jApiJar failed for mc-$Mc" }
    $line = $out | Where-Object { $_ -like 'SLF4J_API_JAR=*' } | Select-Object -First 1
    if (-not $line) { throw "printSlf4jApiJar printed no jar for mc-$Mc" }
    $slf4j = $line.Substring('SLF4J_API_JAR='.Length)
    Write-Host "slf4j-api: $slf4j"
    $cp += $slf4j
}

foreach ($jar in $jars) {
    Write-Host "Smoke test: $($jar.Name)"
    $sep = [IO.Path]::PathSeparator
    java -cp (($jar.FullName) + $cp.ForEach({ "$sep$_" }) -join '') (Join-Path $root 'scripts/ShadowKotlinSmoke.java')
    if ($LASTEXITCODE -ne 0) { throw "Relocation smoke test failed on $($jar.Name)" }
}
