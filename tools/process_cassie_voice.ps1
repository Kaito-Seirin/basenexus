param(
    [string]$InputFile,
    [string]$InputDir,
    [Parameter(Mandatory=$true)][ValidateSet("ru","en")][string]$Lang,
    [string]$ClipName,
    [switch]$Infected,
    [switch]$LightFilter
)

$outDir = Join-Path $PSScriptRoot "..\src\main\resources\assets\basenexus\voice\$Lang"
if (-not (Test-Path $outDir)) {
    New-Item -ItemType Directory -Path $outDir -Force | Out-Null
}

function Convert-Clip([string]$src, [string]$name, [bool]$isInfected, [bool]$isLight) {
    $outPath = Join-Path $outDir "$name.wav"
    if ($isInfected) {
        # Corrupted/Infected C.A.S.S.I.E. filter chain: bandpass + pitch-drop + metallic echo
        $filter = "highpass=f=220,lowpass=f=3400,asetrate=16000*0.86,aresample=16000,aecho=0.8:0.7:45|90:0.45|0.25,compand=attacks=0.01:decays=0.15:points=-80/-80|-20/-12|0/-2"
    } elseif ($isLight) {
        # Light PA radio filter + loudness normalization (no pitch shift, ideal for Fish Audio)
        $filter = "highpass=f=280,lowpass=f=3800,loudnorm=I=-14:TP=-1"
    } else {
        # Clean SCP:SL C.A.S.S.I.E. PA Intercom filter chain: bandpass + crisp presence + facility hall echo
        $filter = "highpass=f=280,lowpass=f=3800,asetrate=16000*0.94,aresample=16000,aecho=0.8:0.85:60|140:0.35|0.18,compand=attacks=0.01:decays=0.15:points=-80/-80|-20/-10|0/-2"
    }
    ffmpeg -y -i $src -af $filter -ac 1 -ar 16000 -c:a pcm_s16le $outPath
    if ($LASTEXITCODE -eq 0) {
        Write-Host "[OK] Exported C.A.S.S.I.E. WAV ($Lang): $outPath" -ForegroundColor Green
    } else {
        Write-Host "[ERROR] FFmpeg failed for $src!" -ForegroundColor Red
    }
}

if ($InputDir) {
    if (-not (Test-Path $InputDir)) {
        Write-Host "[ERROR] InputDir not found: $InputDir" -ForegroundColor Red
        exit 1
    }
    $files = Get-ChildItem -Path $InputDir -File | Where-Object { $_.Extension -in ".wav", ".mp3", ".ogg", ".flac", ".m4a" }
    foreach ($f in $files) {
        $name = [System.IO.Path]::GetFileNameWithoutExtension($f.Name)
        $autoInfected = $Infected.IsPresent -or $name.StartsWith("infected_") -or ($name -eq "anom_hive_surge")
        Convert-Clip -src $f.FullName -name $name -isInfected $autoInfected -isLight $LightFilter.IsPresent
    }
} elseif ($InputFile -and $ClipName) {
    Convert-Clip -src $InputFile -name $ClipName -isInfected $Infected.IsPresent -isLight $LightFilter.IsPresent
} else {
    Write-Host "Usage:" -ForegroundColor Yellow
    Write-Host "  Single: .\process_cassie_voice.ps1 -InputFile clip.mp3 -Lang ru -ClipName final_countdown [-LightFilter] [-Infected]"
    Write-Host "  Batch:  .\process_cassie_voice.ps1 -InputDir .\fish_ru -Lang ru [-LightFilter]"
    exit 1
}
