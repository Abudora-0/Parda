# Draws the Parda mark (a "P" that is a lit screen on a stem, on a velvet curtain) and writes
# windows\parda.ico with every size Windows asks for.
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

    $tile = New-RoundRect 4 4 248 248 58
    $g.FillPath((New-Brush "#8E2339"), $tile)
    if ($size -ge 40) {
        # Soft folds of the curtain; too fine to read at small sizes.
        $g.SetClip($tile)
        foreach ($x in 4, 66, 128, 190) {
            $area = New-Object System.Drawing.RectangleF $x, 0, 62, 256
            $fold = New-Object System.Drawing.Drawing2D.LinearGradientBrush $area, ([System.Drawing.Color]::Black), ([System.Drawing.Color]::Black), 0.0
            $blend = New-Object System.Drawing.Drawing2D.ColorBlend 3
            $blend.Colors = [System.Drawing.Color[]]@(
                [System.Drawing.ColorTranslator]::FromHtml("#76182D"),
                [System.Drawing.ColorTranslator]::FromHtml("#A22D45"),
                [System.Drawing.ColorTranslator]::FromHtml("#76182D"))
            $blend.Positions = [single[]]@(0, 0.5, 1)
            $fold.InterpolationColors = $blend
            $g.FillRectangle($fold, $area)
        }
        $g.ResetClip()
    }

    $ivory = New-Brush "#F6ECDD"
    $g.FillPath($ivory, (New-RoundRect 58 50 40 160 12))
    $g.FillPath($ivory, (New-RoundRect 58 50 152 112 30))
    $g.FillPath((New-Brush "#F2A93B"), (New-RoundRect 98 80 82 52 10))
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

# The TV app's icon and its 320x180 launcher banner.
$res = Join-Path $PSScriptRoot "..\tv-app\res\drawable"
New-Item -ItemType Directory -Force $res | Out-Null
(New-Mark 192).Save((Join-Path $res "icon.png"))

$banner = New-Object System.Drawing.Bitmap 320, 180
$g = [System.Drawing.Graphics]::FromImage($banner)
$g.SmoothingMode = "AntiAlias"
$g.TextRenderingHint = "AntiAliasGridFit"
$g.Clear([System.Drawing.ColorTranslator]::FromHtml("#1C1216"))
$g.DrawImage((New-Mark 96), 34, 42, 96, 96)
$font = New-Object System.Drawing.Font "Bahnschrift", 40, ([System.Drawing.FontStyle]::Bold), ([System.Drawing.GraphicsUnit]::Pixel)
$g.DrawString("Parda", $font, (New-Brush "#F6ECDD"), 140, 64)
$g.Dispose()
$banner.Save((Join-Path $res "banner.png"))

if ($Preview) {
    $sheet = New-Object System.Drawing.Bitmap 460, 280
    $g = [System.Drawing.Graphics]::FromImage($sheet)
    $g.Clear([System.Drawing.ColorTranslator]::FromHtml("#1C1216"))
    $g.DrawImage((New-Mark 256), 12, 12)
    $x = 290
    foreach ($size in 64, 32, 24, 16) { $g.DrawImage((New-Mark $size), $x, 40); $x += $size + 12 }
    $g.Dispose()
    $sheet.Save($Preview)
}
"Wrote {0} ({1:N0} KB)" -f $ico, ((Get-Item $ico).Length / 1KB)
