#Requires -Version 5.1
<#
.SYNOPSIS
    Build SharedBag offline. No Gradle required.

.DESCRIPTION
    Compiles the sources with a JDK's javac, using the jars of an already installed
    Minecraft + NeoForge profile as the classpath, then packs
    META-INF/neoforge.mods.toml, the mixin config and the compiled classes into one jar.

    Library versions are read from the launcher profile json (versions\<id>\<id>.json),
    so the build matches the exact versions that profile runs with.

    Output: build\libs\sharedbag-<mc version>-<mod version>.jar

.PARAMETER McRoot
    Game directory (the folder containing libraries, versions and mods).
    Defaults to %APPDATA%\.minecraft when it exists.

.PARAMETER JavaHome
    JDK home (needs bin\javac.exe, JDK 21+). Defaults to JAVA_HOME, javac on PATH,
    a launcher-bundled runtime under .minecraft\runtime, or a common JDK install dir.

.PARAMETER NeoForgeVersion
    NeoForge version to compile against. Default 21.1.268.

.PARAMETER McVersion
    Minecraft version. Defaults to the one in neoforge.mods.toml (1.21.1).

.PARAMETER Profile
    Launcher profile id to take library versions from (e.g. "NeoForge 1.21.1").
    Defaults to the most recently used NeoForge profile for McVersion.

.EXAMPLE
    .\build.ps1
    .\build.ps1 -McRoot 'C:\Users\me\AppData\Roaming\.minecraft' -JavaHome 'C:\Program Files\Java\jdk-21'
#>
[CmdletBinding()]
param(
    [string]$McRoot = '',
    [string]$JavaHome = '',
    [string]$NeoForgeVersion = '21.1.268',
    [string]$McVersion = '',
    [string]$Profile = ''
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path

function Fail([string]$message) {
    Write-Host "[build] ERROR: $message" -ForegroundColor Red
    exit 1
}

function Info([string]$message) {
    Write-Host "[build] $message"
}

function Get-VersionKey([string]$name) {
    $match = [regex]::Match($name, '\d+(\.\d+)+')
    if (-not $match.Success) { return [version]'0.0.0.0' }
    $parts = $match.Value.Split('.')
    while ($parts.Count -lt 4) { $parts += '0' }
    return [version]::Parse(($parts[0..3] -join '.'))
}

# ---------- locate the game directory ----------
if (-not $McRoot) {
    $guess = Join-Path $env:APPDATA '.minecraft'
    if (Test-Path (Join-Path $guess 'libraries')) { $McRoot = $guess }
}
if (-not $McRoot -or -not (Test-Path (Join-Path $McRoot 'libraries'))) {
    Fail "Cannot find the Minecraft game directory (no 'libraries' folder). Pass -McRoot, e.g. -McRoot '$env:APPDATA\.minecraft'."
}
$libraryRoot = Join-Path $McRoot 'libraries'
Info "Game directory: $McRoot"

# ---------- locate a JDK ----------
if ($JavaHome -and -not (Test-Path (Join-Path $JavaHome 'bin\javac.exe'))) {
    Fail "'$JavaHome' has no bin\javac.exe. Point -JavaHome at a JDK (21+), not a JRE."
}
if (-not $JavaHome) {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }

    $onPath = Get-Command 'javac.exe' -ErrorAction SilentlyContinue
    if ($onPath) { $candidates += (Split-Path -Parent (Split-Path -Parent $onPath.Source)) }

    foreach ($homeDir in @((Join-Path $env:APPDATA '.minecraft'), $McRoot)) {
        if (-not $homeDir) { continue }
        $runtimeRoot = Join-Path $homeDir 'runtime'
        if (Test-Path $runtimeRoot) {
            $candidates += (Get-ChildItem $runtimeRoot -Directory |
                Where-Object { Test-Path (Join-Path $_.FullName 'bin\javac.exe') } |
                Sort-Object Name -Descending | ForEach-Object FullName)
        }
    }

    foreach ($base in @("$env:ProgramFiles\Java", "$env:ProgramFiles\Eclipse Adoptium",
                        "$env:ProgramFiles\Microsoft", "${env:ProgramFiles(x86)}\Java")) {
        if ($base -and (Test-Path $base)) {
            $candidates += (Get-ChildItem $base -Directory |
                Where-Object { Test-Path (Join-Path $_.FullName 'bin\javac.exe') } |
                Sort-Object Name -Descending | ForEach-Object FullName)
        }
    }

    foreach ($candidate in $candidates) {
        if ($candidate -and (Test-Path (Join-Path $candidate 'bin\javac.exe'))) { $JavaHome = $candidate; break }
    }
    if (-not $JavaHome) {
        Fail "No JDK with javac found. Install JDK 21+ or pass -JavaHome, e.g. -JavaHome 'C:\Program Files\Java\jdk-21'."
    }
}
$javacExe = Join-Path $JavaHome 'bin\javac.exe'
$jarExe = Join-Path $JavaHome 'bin\jar.exe'
Info "JDK: $JavaHome"

# ---------- read versions from the mods.toml ----------
$tomlPath = Join-Path $root 'src\main\resources\META-INF\neoforge.mods.toml'
$toml = Get-Content $tomlPath -Raw -Encoding UTF8
$modVersion = [regex]::Match($toml, '(?m)^version\s*=\s*"([^"]+)"').Groups[1].Value
if (-not $modVersion) { Fail 'Cannot read version="..." from neoforge.mods.toml.' }
if (-not $McVersion) {
    $McVersion = [regex]::Match($toml, 'modId\s*=\s*"minecraft"[\s\S]*?versionRange\s*=\s*"\[([^,\]]+),').Groups[1].Value
    if (-not $McVersion) { $McVersion = '1.21.1' }
}

# ---------- find the launcher profile that describes this mod's runtime ----------
$versionsRoot = Join-Path $McRoot 'versions'
$profiles = @()
if (Test-Path $versionsRoot) {
    foreach ($dir in Get-ChildItem $versionsRoot -Directory) {
        $jsonPath = Join-Path $dir.FullName ($dir.Name + '.json')
        if (-not (Test-Path $jsonPath)) { continue }
        try { $json = Get-Content $jsonPath -Raw -Encoding UTF8 | ConvertFrom-Json } catch { continue }
        if (-not $json.libraries) { continue }
        if (-not ($json.libraries | Where-Object { $_.name -like 'net.neoforged.fancymodloader:loader:*' })) { continue }
        if ($McVersion -and $json.clientVersion -and $json.clientVersion -ne $McVersion) { continue }
        $profiles += [pscustomobject]@{
            Name     = $dir.Name
            Path     = $jsonPath
            Json     = $json
            Modified = (Get-Item $jsonPath).LastWriteTime
        }
    }
}
if ($Profile) {
    $profiles = @($profiles | Where-Object { $_.Name -eq $Profile })
    if (-not $profiles) { Fail "Profile '$Profile' not found (no NeoForge profile with that id for Minecraft $McVersion)." }
}
if (-not $profiles) { Fail "No NeoForge launcher profile for Minecraft $McVersion found under '$versionsRoot'." }
$chosen = $profiles | Sort-Object Modified -Descending | Select-Object -First 1
Info "Profile: $($chosen.Name)"
$profileLibs = $chosen.Json.libraries

# ---------- assemble the classpath ----------
$classpathJars = [System.Collections.Generic.List[string]]::new()

function Add-ProfileJar([string]$prefix, [string]$label) {
    $lib = $profileLibs | Where-Object { $_.name -like "$prefix*" } | Select-Object -First 1
    if (-not $lib) { Fail "Launcher profile '$($chosen.Name)' does not list $label ($prefix...)." }
    $relative = $lib.downloads.artifact.path
    if (-not $relative) { Fail "Launcher profile lists $label without a download path." }
    $full = Join-Path $libraryRoot ($relative -replace '/', '\')
    if (-not (Test-Path $full)) {
        Fail "Missing $label jar: $full. Launch this profile once so the launcher downloads every library."
    }
    Info "  $($label): $full"
    $classpathJars.Add($full)
}

Add-ProfileJar 'net.neoforged.fancymodloader:loader:' 'FancyModLoader'
Add-ProfileJar 'net.neoforged:bus:' 'EventBus'
Add-ProfileJar 'net.fabricmc:sponge-mixin:' 'SpongeMixins'
Add-ProfileJar 'org.slf4j:slf4j-api:' 'slf4j'
Add-ProfileJar 'net.neoforged:mergetool:' 'MergerTool'
Add-ProfileJar 'com.mojang:authlib:' 'authlib'
Add-ProfileJar 'com.mojang:brigadier:' 'Brigadier'

# NeoForge itself first: its patched classes must win over the vanilla ones
# (for example SavedData.Factory has an extra two-argument constructor in NeoForge).
foreach ($suffix in @('client', 'universal')) {
    $jar = Get-ChildItem (Join-Path $libraryRoot 'net\neoforged\neoforge') -Recurse -File -Filter "neoforge-$NeoForgeVersion-$suffix.jar" -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if (-not $jar) { Fail "Missing neoforge-$NeoForgeVersion-$suffix.jar. Install NeoForge $NeoForgeVersion first." }
    Info "  NeoForge $($suffix): $($jar.FullName)"
    $classpathJars.Add($jar.FullName)
}

# Minecraft client (official names, produced by the NeoForge installer)
$clientJar = Get-ChildItem (Join-Path $libraryRoot 'net\minecraft\client') -Recurse -File -Filter "client-$McVersion-*-srg.jar" -ErrorAction SilentlyContinue |
    Sort-Object { Get-VersionKey $_.Name } -Descending | Select-Object -First 1
if (-not $clientJar) { Fail "Missing the Minecraft client jar (client-$McVersion-*-srg.jar). Install NeoForge $NeoForgeVersion with this launcher first." }
Info "  Minecraft client: $($clientJar.FullName)"
$classpathJars.Add($clientJar.FullName)

$classpath = $classpathJars -join [IO.Path]::PathSeparator

# ---------- compile ----------
# Each build compiles into a fresh temp folder, so stale classes never leak into the jar.
$classesDir = Join-Path ([IO.Path]::GetTempPath()) ('sharedbag-build\' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $classesDir | Out-Null

$sources = @(Get-ChildItem (Join-Path $root 'src\main\java') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
if ($sources.Count -eq 0) { Fail 'No .java files under src\main\java.' }
Info "Compiling $($sources.Count) source file(s)..."
& $javacExe '--release' '21' '-encoding' 'UTF-8' '-proc:none' '-nowarn' '-d' $classesDir '-cp' $classpath $sources
if ($LASTEXITCODE -ne 0) { Fail 'javac failed.' }

# ---------- package ----------
Copy-Item (Join-Path $root 'src\main\resources\*') $classesDir -Recurse -Force
$libsDir = Join-Path $root 'build\libs'
New-Item -ItemType Directory -Force -Path $libsDir | Out-Null
$jarName = "sharedbag-$McVersion-$modVersion.jar"
$jarPath = Join-Path $libsDir $jarName
$tmpJar = Join-Path ([IO.Path]::GetTempPath()) ($jarName + '.tmp')
& $jarExe '--create' '--file' $tmpJar '-C' $classesDir '.'
if ($LASTEXITCODE -ne 0) { Fail 'jar failed.' }
Copy-Item $tmpJar $jarPath -Force

$size = [math]::Round((Get-Item $jarPath).Length / 1KB, 1)
Info "Built: $jarPath ($size KB)"
Info 'Drop it into the mods folder.'