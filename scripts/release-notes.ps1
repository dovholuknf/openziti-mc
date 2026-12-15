<#
.SYNOPSIS
    Prints the release notes for one version, made from its section of docs/CHANGELOG.md.

.DESCRIPTION
    Takes the "## <Version>" section of docs/CHANGELOG.md, up to the next "## " heading. Drops its "### SHA-256 sums"
    subsection: publish.ps1 appends one made from the jars it uploads, because a CI build does not reproduce the hashes
    of a local one. Rewrites relative links to GitHub URLs at the release tag, so they work on the GitHub Release and
    on Modrinth.

.PARAMETER Version
    The version, as in the heading, e.g. 0.5.1.

.PARAMETER GitHubRepo
    "owner/name" for the link URLs. Default dovholuknf/openziti-mc.

.EXAMPLE
    ./scripts/release-notes.ps1 -Version 0.5.1
#>

[CmdletBinding()]
param(
    [Parameter(Mandatory)] [string] $Version,
    [string]                        $GitHubRepo = "dovholuknf/openziti-mc"
)

$ErrorActionPreference = 'Stop'

$changelogPath = Join-Path $PSScriptRoot "../docs/CHANGELOG.md"
$lines = Get-Content $changelogPath

$heading = "## $Version"
$start = [Array]::FindIndex([string[]]$lines, [Predicate[string]] { param($l) $l.Trim() -eq $heading })
if ($start -lt 0) { throw "docs/CHANGELOG.md has no '$heading' section. Write the release notes there first." }

$section = [System.Collections.Generic.List[string]]::new()
$inHashes = $false
for ($i = $start + 1; $i -lt $lines.Count; $i++) {
    $line = $lines[$i]
    if ($line -match '^## ') { break }
    if ($line -match '^### ') { $inHashes = $line -match '^### SHA-256' }
    if (-not $inHashes) { $section.Add($line) }
}

$docsUrl = "https://github.com/$GitHubRepo/blob/v$Version/docs"
$rootUrl = "https://github.com/$GitHubRepo/blob/v$Version"
$text = ($section -join "`n").Trim()
$text = $text -replace '\]\(#', "]($docsUrl/CHANGELOG.md#"
$text = $text -replace '\]\(\.\./', "]($rootUrl/"
$text = $text -replace '\]\((?!https?://|mailto:|/|#)', "]($docsUrl/"
$text
