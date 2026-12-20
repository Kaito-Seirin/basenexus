$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $Root

$ModVersion = "6.0.0"
$PropsPath = Join-Path $Root "gradle.properties"
if (Test-Path $PropsPath) {
    $VerLine = Get-Content $PropsPath | Where-Object { $_ -match '^mod_version=(.+)$' } | Select-Object -First 1
    if ($VerLine -match '^mod_version=(.+)$') { $ModVersion = $Matches[1].Trim() }
}

Write-Host "============================================================" -ForegroundColor Cyan
Write-Host "  Base Nexus v$ModVersion (NeoForge 1.21.1) - Auto-Builder" -ForegroundColor Cyan
Write-Host "============================================================" -ForegroundColor Cyan

$Toolchain = Join-Path $Root ".toolchain"
$JdkDir = Join-Path $Toolchain "jdk21"
$GradleDir = Join-Path $Toolchain "gradle"
New-Item -ItemType Directory -Force -Path $Toolchain | Out-Null

function Find-File($dir, $name) {
    if (Test-Path $dir) {
        $found = Get-ChildItem -Path $dir -Recurse -Filter $name -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($found) { return $found.FullName }
    }
    return $null
}

$JavaExe = Find-File $JdkDir "java.exe"
if (-not $JavaExe) {
    Write-Host "[1/3] Downloading Portable Eclipse Temurin JDK 21..." -ForegroundColor Yellow
    $JdkZip = Join-Path $Toolchain "jdk21.zip"
    $JdkUrl = "https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jdk/hotspot/normal/eclipse?project=jdk"
    & curl.exe -L -o $JdkZip $JdkUrl
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $JdkZip)) { Invoke-WebRequest -Uri $JdkUrl -OutFile $JdkZip }
    Expand-Archive -Path $JdkZip -DestinationPath $JdkDir -Force
    Remove-Item $JdkZip -Force
    $JavaExe = Find-File $JdkDir "java.exe"
}

$JavaHome = Split-Path -Parent (Split-Path -Parent $JavaExe)
$env:JAVA_HOME = $JavaHome
$env:PATH = "$JavaHome\bin;$env:PATH"
Write-Host "[OK] JAVA_HOME = $JavaHome" -ForegroundColor Green

$GradleBat = Find-File $GradleDir "gradle.bat"
if (-not $GradleBat) {
    Write-Host "[2/3] Downloading Portable Gradle 8.10.2..." -ForegroundColor Yellow
    $GradleZip = Join-Path $Toolchain "gradle.zip"
    $GradleUrl = "https://services.gradle.org/distributions/gradle-8.10.2-bin.zip"
    & curl.exe -L -o $GradleZip $GradleUrl
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $GradleZip)) { Invoke-WebRequest -Uri $GradleUrl -OutFile $GradleZip }
    Expand-Archive -Path $GradleZip -DestinationPath $GradleDir -Force
    Remove-Item $GradleZip -Force
    $GradleBat = Find-File $GradleDir "gradle.bat"
}

Write-Host "[3/3] Compiling basenexus-$ModVersion.jar..." -ForegroundColor Yellow
& $GradleBat build --no-daemon

if ($LASTEXITCODE -ne 0) {
    Write-Host "[ERROR] Gradle build failed!" -ForegroundColor Red
    exit 1
}

$OutJar = Join-Path $Root "build\libs\basenexus-$ModVersion.jar"
if (-not (Test-Path $OutJar)) {
    $FoundJar = Get-ChildItem -Path (Join-Path $Root "build\libs") -Filter "basenexus-*.jar" -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notlike "*-sources.jar" -and $_.Name -notlike "*-javadoc.jar" } |
        Select-Object -First 1
    if ($FoundJar) { $OutJar = $FoundJar.FullName }
}

if (Test-Path $OutJar) {
    Get-ChildItem -Path $Root -Filter "basenexus-*.jar" -File -ErrorAction SilentlyContinue | Remove-Item -Force
    $DestJar = Join-Path $Root "basenexus-$ModVersion.jar"
    Copy-Item -Path $OutJar -Destination $DestJar -Force
    Write-Host ""
    Write-Host "============================================================" -ForegroundColor Green
    Write-Host "  SUCCESS! Ready mod: $DestJar" -ForegroundColor Green
    Write-Host "============================================================" -ForegroundColor Green
} else {
    Write-Host "[ERROR] Compiled JAR not found in build\libs!" -ForegroundColor Red
    exit 1
}
