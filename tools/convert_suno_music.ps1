param(
    [Parameter(Mandatory=$true)][string]$InputFile,
    [Parameter(Mandatory=$true)][string]$OutputName # e.g. self_destruct or infected_liquidation
)
$outPath = Join-Path $PSScriptRoot "..\src\main\resources\assets\basenexus\sounds\$OutputName.ogg"
ffmpeg -y -i $InputFile -ac 1 -ar 44100 -c:a libvorbis -q:a 5 $outPath
if ($LASTEXITCODE -eq 0) {
    Write-Host "[OK] Exported Minecraft OGG: $outPath" -ForegroundColor Green
} else {
    Write-Host "[ERROR] FFmpeg failed!" -ForegroundColor Red
}
