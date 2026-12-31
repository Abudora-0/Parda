# Draws the Parda art: the mark (a TV with its curtains parting) and the script wordmark, in every
# size and format the Windows app, TV app, phone app and website use.
param([string]$Preview)
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing

function New-RoundRect([float]$x, [float]$y, [float]$w, [float]$h, [float]$r) {
    $path = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    $path.AddArc($x, $y, $d, $d, 180, 90)
    $path.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $path.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $path.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $path.CloseFigure()
    $path
}

function New-Brush([string]$hex) {
    New-Object System.Drawing.SolidBrush ([System.Drawing.ColorTranslator]::FromHtml($hex))
}

function New-Mark([int]$size) {
    $bitmap = New-Object System.Drawing.Bitmap $size, $size
    $g = [System.Drawing.Graphics]::FromImage($bitmap)
    $g.SmoothingMode = "AntiAlias"
    $g.PixelOffsetMode = "HighQuality"
    $g.ScaleTransform($size / 256.0, $size / 256.0)

    $velvet = New-Brush "#8E2339"
    $ivory = New-Brush "#F6ECDD"
    $g.FillPath($velvet, (New-RoundRect 4 4 248 248 58))
    $g.FillPath($ivory, (New-RoundRect 34 56 188 122 24))
    $g.FillPath((New-Brush "#F2A93B"), (New-RoundRect 50 72 156 90 10))

    $left = New-Object System.Drawing.Drawing2D.GraphicsPath
    $left.AddLine(50, 72, 112, 72)
    $left.AddBezier(112, 72, 102, 108, 82, 136, 50, 150)
    $left.CloseFigure()
    $g.FillPath($velvet, $left)
    $right = New-Object System.Drawing.Drawing2D.GraphicsPath
    $right.AddLine(206, 72, 144, 72)
    $right.AddBezier(144, 72, 154, 108, 174, 136, 206, 150)
    $right.CloseFigure()
    $g.FillPath($velvet, $right)

    $g.FillRectangle($ivory, 116, 176, 24, 16)
    $g.FillPath($ivory, (New-RoundRect 80 188 96 17 8.5))
    $g.Dispose()
    $bitmap
}

# "Parda" written with one round pen: only M and C commands, inside a 272 x 104 box at 8,4.
$word = "M16,34 C18,18 38,9 56,11 C76,13 84,28 76,42 C69,54 54,60 38,57 M44,13 C40,42 33,74 22,100 " +
    "M94,62 C88,54 72,56 65,70 C58,85 60,100 71,100 C83,100 91,84 95,60 C92,74 87,92 93,98 C99,104 110,94 116,84 " +
    "C121,75 125,66 126,57 C129,65 136,66 147,62 C143,73 138,86 140,93 C143,104 156,100 164,88 " +
    "M196,64 C190,54 174,56 167,70 C160,85 162,100 173,100 C185,100 194,82 198,64 " +
    "M213,10 C208,38 196,72 195,86 C193,104 206,103 217,92 " +
    "M250,62 C244,54 228,56 221,70 C214,85 216,100 227,100 C239,100 247,84 251,60 C248,74 243,92 249,98 C255,104 265,96 272,86"
$stroke = 8

function New-Wordmark([int]$width) {
    $scale = $width / 272.0
    $bitmap = New-Object System.Drawing.Bitmap $width, ([int](104 * $scale))
    $g = [System.Drawing.Graphics]::FromImage($bitmap)
    $g.SmoothingMode = "AntiAlias"
    $g.PixelOffsetMode = "HighQuality"
    $g.ScaleTransform($scale, $scale)
    $g.TranslateTransform(-8, -4)

    $path = New-Object System.Drawing.Drawing2D.GraphicsPath
    foreach ($command in [regex]::Matches($word, "([MC])([^MC]+)")) {
        $n = [single[]]($command.Groups[2].Value.Trim() -split "[ ,]+")
        if ($command.Groups[1].Value -eq "M") {
            $path.StartFigure()
        } else {
            $path.AddBezier($x, $y, $n[0], $n[1], $n[2], $n[3], $n[4], $n[5])
        }
        $x = $n[-2]; $y = $n[-1]
    }
    $pen = New-Object System.Drawing.Pen ([System.Drawing.ColorTranslator]::FromHtml("#F6ECDD")), $stroke
    $pen.StartCap = "Round"; $pen.EndCap = "Round"; $pen.LineJoin = "Round"
    $g.DrawPath($pen, $path)
    $g.Dispose()
    $bitmap
}

$sizes = 16, 20, 24, 32, 40, 48, 64, 128, 256
$images = foreach ($size in $sizes) {
    $bitmap = New-Mark $size
    $stream = New-Object System.IO.MemoryStream
    $bitmap.Save($stream, [System.Drawing.Imaging.ImageFormat]::Png)
    $bitmap.Dispose()
    , $stream.ToArray()
}

# ICO container: header, one directory entry per size, then the PNG data.
$ico = Join-Path $PSScriptRoot "..\windows\parda.ico"
$writer = New-Object System.IO.BinaryWriter ([System.IO.File]::Create($ico))
$writer.Write([uint16]0)
$writer.Write([uint16]1)
$writer.Write([uint16]$sizes.Count)
$offset = 6 + 16 * $sizes.Count
for ($i = 0; $i -lt $sizes.Count; $i++) {
    $dimension = [byte]($sizes[$i] % 256)
    $writer.Write($dimension)
    $writer.Write($dimension)
    $writer.Write([uint16]0)
    $writer.Write([uint16]1)
    $writer.Write([uint16]32)
    $writer.Write([uint32]$images[$i].Length)
    $writer.Write([uint32]$offset)
    $offset += $images[$i].Length
}
foreach ($image in $images) { $writer.Write($image) }
$writer.Close()

$root = Join-Path $PSScriptRoot ".."
function Save-Text([string]$path, [string]$text) {
    [System.IO.File]::WriteAllText((Join-Path $root $path), $text.Replace("`r`n", "`n") + "`n")
}

# The TV app's art and its 320x180 launcher banner.
$res = Join-Path $root "tv-app\res\drawable"
New-Item -ItemType Directory -Force $res | Out-Null
(New-Mark 192).Save((Join-Path $res "icon.png"))
(New-Wordmark 272).Save((Join-Path $res "wordmark.png"))

$banner = New-Object System.Drawing.Bitmap 320, 180
$g = [System.Drawing.Graphics]::FromImage($banner)
$g.SmoothingMode = "AntiAlias"
$g.Clear([System.Drawing.ColorTranslator]::FromHtml("#1C1216"))
$g.DrawImage((New-Mark 96), 24, 42, 96, 96)
$g.DrawImage((New-Wordmark 170), 134, 58, 170, 65)
$g.Dispose()
$banner.Save((Join-Path $res "banner.png"))

(New-Mark 192).Save((Join-Path $root "site\img\icon.png"))
(New-Wordmark 178).Save((Join-Path $root "windows\wordmark.png"))

Save-Text "site\img\wordmark.svg" @"
<svg xmlns="http://www.w3.org/2000/svg" width="272" height="104" viewBox="8 4 272 104">
  <path fill="none" stroke="#f6ecdd" stroke-width="$stroke" stroke-linecap="round" stroke-linejoin="round" d="$word"/>
</svg>
"@

Save-Text "android\res\drawable\wordmark.xml" @"
<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="105dp"
    android:height="40dp"
    android:viewportWidth="272"
    android:viewportHeight="104">
    <group
        android:translateX="-8"
        android:translateY="-4">
        <path
            android:pathData="$word"
            android:strokeColor="#FFF6ECDD"
            android:strokeLineCap="round"
            android:strokeLineJoin="round"
            android:strokeWidth="$stroke" />
    </group>
</vector>
"@

if ($Preview) {
    $sheet = New-Object System.Drawing.Bitmap 760, 280
    $g = [System.Drawing.Graphics]::FromImage($sheet)
    $g.Clear([System.Drawing.ColorTranslator]::FromHtml("#1C1216"))
    $g.DrawImage((New-Mark 256), 12, 12)
    $x = 290
    foreach ($size in 64, 32, 24, 16) { $g.DrawImage((New-Mark $size), $x, 40); $x += $size + 12 }
    $g.DrawImage((New-Wordmark 420), 290, 110, 420, 161)
    $g.Dispose()
    $sheet.Save($Preview)
}
"Wrote {0} ({1:N0} KB)" -f $ico, ((Get-Item $ico).Length / 1KB)
