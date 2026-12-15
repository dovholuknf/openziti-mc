#Requires -Version 7
<#
.SYNOPSIS
    Rename every file in <deck dir>/src/slides to NNN-<slug>.html, where NNN is its 1-based position in the deck and
    <slug> comes from the slide title.
.DESCRIPTION
    The file number then matches the index.html#N link and the slide counter. The slide order stays the same: files
    are read in name order, the order build-deck.ps1 uses.

    To add a slide, name it so it sorts where it belongs, such as 078a-new-thing.html to land after 078, then build.
    To remove a slide, delete its file, then build. Either way the next run closes the gap.

    The slug is the slide's data-title, else the first h1, else the slug the file already had. Notes that cite
    another slide as "slide NNN" are rewritten to that slide's new number. A cited number that matches no current
    file (a cut slide, say) is left alone.
.EXAMPLE
    ./renumber-slides.ps1 -Dir ../v4-preview
#>
param([Parameter(Mandatory)] [string] $Dir)
$ErrorActionPreference = 'Stop'
$slidesDir = Join-Path (Resolve-Path $Dir).Path 'src/slides'
$slides = @(Get-ChildItem $slidesDir -Filter *.html | Sort-Object Name)
$width = [Math]::Max(3, "$($slides.Count)".Length)

function Get-Slug([string] $raw, [string] $baseName) {
    $sec = [regex]::Match($raw, '<section\b[^>]*>').Value
    $m = [regex]::Match($sec, '\bdata-title="([^"]*)"')
    $title = if ($m.Success) { $m.Groups[1].Value } else {
        $h1 = [regex]::Match($raw, '(?s)<h1\b[^>]*>(.*?)</h1>')
        if ($h1.Success) { $h1.Groups[1].Value -replace '<[^>]+>', ' ' }
    }
    if (-not $title) { return ($baseName -replace '^[0-9]+[a-z]?-', '') }
    $s = [Net.WebUtility]::HtmlDecode($title).ToLowerInvariant() -replace "['’]", '' -replace '[^a-z0-9]+', '-'
    $s = $s.Trim('-')
    if ($s.Length -gt 40) { $s = $s.Substring(0, 40).TrimEnd('-') }
    if ($s) { $s } else { $baseName -replace '^[0-9]+[a-z]?-', '' }
}

$plan = for ($i = 0; $i -lt $slides.Count; $i++) {
    $f = $slides[$i]
    $raw = Get-Content $f.FullName -Raw
    $oldNum = [regex]::Match($f.BaseName, '^[0-9]+[a-z]?').Value
    $newNum = ($i + 1).ToString().PadLeft($width, '0')
    [pscustomobject]@{ File = $f; Raw = $raw; OldNum = $oldNum; NewNum = $newNum
        NewName = "$newNum-$(Get-Slug $raw $f.BaseName).html" }
}

# Old number -> new number, for "slide NNN" references in notes.
$map = @{}
foreach ($p in $plan) { if ($p.OldNum -and -not $map.ContainsKey($p.OldNum)) { $map[$p.OldNum] = $p.NewNum } }
# Also matches lists such as "slides 026, 035 and 067": every number in the list is mapped.
$num = '[0-9]{2,4}[a-z]?'
$refRx = "(?i)\b(slides?\s+)($num(?:(?:\s*,\s*|\s*,?\s+(?:and|or|to)\s+)$num)*)\b"
$fixRef = { param($m)
    $list = [regex]::Replace($m.Groups[2].Value, "\b$num\b",
        { param($n) if ($map.ContainsKey($n.Value)) { $map[$n.Value] } else { $n.Value } })
    $m.Groups[1].Value + $list }

$renamed = 0; $refsFixed = 0
foreach ($p in $plan) {
    $new = [regex]::Replace($p.Raw, $refRx, $fixRef)
    if ($new -ne $p.Raw) { [IO.File]::WriteAllText($p.File.FullName, $new); $refsFixed++ }
}
# Two passes so a new name never collides with an old name not yet moved.
$tmp = foreach ($p in $plan) {
    if ($p.File.Name -ceq $p.NewName) { continue }
    $t = Join-Path $slidesDir ".renumber-$([guid]::NewGuid().ToString('N')).tmp"
    Move-Item -LiteralPath $p.File.FullName -Destination $t
    [pscustomobject]@{ Tmp = $t; Dest = Join-Path $slidesDir $p.NewName }
}
foreach ($t in $tmp) { Move-Item -LiteralPath $t.Tmp -Destination $t.Dest; $renamed++ }
"renumbered $($slides.Count) slides: $renamed renamed, $refsFixed with slide references updated"
