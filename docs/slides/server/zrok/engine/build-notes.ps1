<#
.SYNOPSIS
    Write <deck dir>/notes.html: every slide's speaker notes on one page, in deck order, for a read-through.

.DESCRIPTION
    Reads <deck dir>/src/slides/*.html in name order. For each slide it prints the number, the title (data-title,
    else the first h1, else the file name), a link to index.html#N, and the <aside class="notes"> text. A slide with
    no notes is flagged so it stands out.

    ./build-notes.ps1 -Dir ../v4-preview
#>
param([Parameter(Mandatory)][string]$Dir)

$deckDir = (Resolve-Path $Dir).Path
$slides = @(Get-ChildItem (Join-Path $deckDir 'src/slides') -Filter *.html | Sort-Object Name)
$enc = { param($s) [System.Net.WebUtility]::HtmlEncode($s) }
$strip = { param($s) ([regex]::Replace($s, '<[^>]+>', '') -replace '\s+', ' ').Trim() }

$rows = for ($i = 0; $i -lt $slides.Count; $i++) {
    $n = $i + 1
    $raw = [IO.File]::ReadAllText($slides[$i].FullName)
    $title = if ($raw -match 'data-title="([^"]+)"') { $Matches[1] }
             elseif ($raw -match '(?s)<h1[^>]*>(.*?)</h1>') { & $strip $Matches[1] }
             else { $slides[$i].BaseName }
    $title = [System.Net.WebUtility]::HtmlDecode($title)
    $notes = if ($raw -match '(?s)<aside class="notes">(.*?)</aside>') {
        [System.Net.WebUtility]::HtmlDecode((& $strip $Matches[1])) } else { '' }
    $body = if ($notes) { & $enc $notes } else { '<em class="none">no notes</em>' }
    "<section><h2><a href=""index.html#$n"">$n</a> $(& $enc $title)</h2>" +
        "<div class=""file"">$(& $enc $slides[$i].Name)</div><p>$body</p></section>"
}

$html = @"
<!doctype html>
<html><head><meta charset="utf-8"><title>Speaker notes</title>
<style>
  body { font: 18px/1.55 system-ui, sans-serif; max-width: 900px; margin: 40px auto; padding: 0 20px;
    background: #111; color: #ddd; }
  h1 { font-size: 28px; }
  section { border-top: 1px solid #333; padding: 14px 0; }
  h2 { font-size: 20px; margin: 0; color: #fff; }
  h2 a { color: #f5b942; text-decoration: none; margin-right: 8px; }
  .file { font: 13px monospace; color: #777; }
  p { margin: 8px 0 0; }
  .none { color: #e55; }
</style></head><body>
<h1>Speaker notes, $($slides.Count) slides</h1>
<p><a href="index.html" style="color:#f5b942">Full deck</a> &middot; <a href="slides.html" style="color:#f5b942">Slide list</a></p>
$($rows -join "`n")
</body></html>
"@
$out = Join-Path $deckDir 'notes.html'
[IO.File]::WriteAllText($out, $html)
"wrote $($slides.Count) slides of notes into $out"
