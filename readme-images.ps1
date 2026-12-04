# Makes the pictures of the README from the screenshots (see screenshots.ps1, which calls this
# at the end). The full-size screenshots are 1080 x 2400, too big for a README: here each one
# is shrunk to 360 x 800 with rounded corners, and four of them are put side by side for the
# picture at the top ("the tour"), in light and dark.
#
#   .\readme-images.ps1
#
# Output: docs\screenshots\{screen}-{theme}-{language}.png and tour-{theme}-{language}.png
param(
    [string]$Src = "$PSScriptRoot\screenshots",
    [string]$Dst = "$PSScriptRoot\docs\screenshots"
)

# Stop if a PowerShell command fails
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing

$Width = 360
$Height = 800
$Gap = 28

# A rectangle with round corners, as a shape to clip the picture to
function New-RoundedPath([int]$x, [int]$y, [int]$w, [int]$h, [int]$r) {
    $path = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    $path.AddArc($x, $y, $d, $d, 180, 90)
    $path.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $path.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $path.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $path.CloseFigure()
    return , $path
}

function New-Canvas([int]$w, [int]$h) {
    $bitmap = New-Object System.Drawing.Bitmap($w, $h, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bitmap)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    return @{ Bitmap = $bitmap; Graphics = $g }
}

# Draws one screenshot at (x, y), shrunk, with round corners and a thin grey edge (so a light
# screenshot does not melt into a white page)
function Add-Shot($g, [string]$file, [int]$x, [int]$y) {
    $image = [System.Drawing.Image]::FromFile($file)
    $path = New-RoundedPath $x $y $Width $Height ([int]($Width * 0.07))
    $g.SetClip($path)
    $g.DrawImage($image, $x, $y, $Width, $Height)
    $g.ResetClip()
    $pen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(70, 128, 128, 128), 2)
    $g.DrawPath($pen, $path)
    $pen.Dispose(); $path.Dispose(); $image.Dispose()
}

function Save-Canvas($canvas, [string]$file) {
    $canvas.Bitmap.Save($file, [System.Drawing.Imaging.ImageFormat]::Png)
    $canvas.Graphics.Dispose(); $canvas.Bitmap.Dispose()
}

if (Test-Path $Dst) { Remove-Item $Dst -Recurse -Force }
New-Item -ItemType Directory -Path $Dst | Out-Null

# The screens shown one by one: the number in the screenshot's name, its name in the README,
# and the theme it is shown in (mixed on purpose, so both themes are seen)
$singles = @(
    @{ N = "1-home"; Name = "home"; Theme = "dark" },
    @{ N = "2-workouts"; Name = "workouts"; Theme = "light" },
    @{ N = "3-routine"; Name = "routine"; Theme = "dark" },
    @{ N = "4-exercise"; Name = "exercise"; Theme = "light" },
    @{ N = "5-stats"; Name = "stats"; Theme = "dark" },
    @{ N = "8-workout"; Name = "workout"; Theme = "dark" }
)
# The four screens of the picture at the top, in order
$tour = @("1-home", "3-routine", "8-workout", "5-stats")

foreach ($language in "en", "pt") {
    foreach ($item in $singles) {
        $canvas = New-Canvas $Width $Height
        Add-Shot $canvas.Graphics "$Src\$($item.N)-$($item.Theme)-$language.png" 0 0
        Save-Canvas $canvas "$Dst\$($item.Name)-$($item.Theme)-$language.png"
    }
    foreach ($theme in "light", "dark") {
        $total = $tour.Count * $Width + ($tour.Count - 1) * $Gap
        $canvas = New-Canvas $total $Height
        for ($i = 0; $i -lt $tour.Count; $i++) {
            Add-Shot $canvas.Graphics "$Src\$($tour[$i])-$theme-$language.png" ($i * ($Width + $Gap)) 0
        }
        Save-Canvas $canvas "$Dst\tour-$theme-$language.png"
    }
}
Write-Host "Done: the README pictures are in $Dst"
