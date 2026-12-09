[CmdletBinding()]
param(
    [ValidateSet('26.2','26.3','26.4','Todas')][string]$Minecraft = 'Todas',
    [ValidateSet('Fabric','Forge','Todos')][string]$Loader = 'Todos',
    [string]$JdkPath
)
$ErrorActionPreference = 'Stop'
try {
    if ($JdkPath) { $env:JAVA_HOME = $JdkPath }
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
    foreach ($root in @("$env:ProgramFiles\Eclipse Adoptium", "$env:ProgramFiles\Java", "$env:ProgramFiles\Microsoft", "$env:USERPROFILE\.jdks")) {
        if (Test-Path $root) { $candidates += @(Get-ChildItem $root -Directory | Select-Object -ExpandProperty FullName) }
    }
    $jdk = $null
    foreach ($candidate in $candidates) {
        $release = Join-Path $candidate 'release'
        if ((Test-Path (Join-Path $candidate 'bin\javac.exe')) -and (Test-Path $release)) {
            if ((Get-Content $release -Raw) -match 'JAVA_VERSION="25(?:\.|\+|")') { $jdk = $candidate; break }
        }
    }
    if (-not $jdk) { throw 'No se encontro JDK 25. Instala JDK 25 o ejecuta: .\Compilar.ps1 -JdkPath "C:\ruta\jdk-25"' }
    $env:JAVA_HOME = $jdk
    $env:PATH = "$jdk\bin;$env:PATH"
    $versions = if ($Minecraft -eq 'Todas') { @('26.2','26.3') } else { @($Minecraft) }
    $loaders = if ($Loader -eq 'Todos') { @('Fabric','Forge') } else { @($Loader) }
    $runId = Get-Date -Format 'yyyyMMdd_HHmmss_fff'
    $output = Join-Path $PSScriptRoot "Salida\$runId"
    New-Item $output -ItemType Directory -Force | Out-Null
    $results = @()
    foreach ($mc in $versions) {
        foreach ($platform in $loaders) {
            $project = Join-Path $PSScriptRoot "$mc\$($platform.ToLowerInvariant())"
            $log = Join-Path $output "$mc-$platform.log"
            Write-Host "`nCompilando ALN 1.1.0 / Minecraft $mc / $platform" -ForegroundColor Cyan
            $ok = $false
            Push-Location $project
            try {
                $ErrorActionPreference = 'Continue'
                $commandLine = 'call "{0}" clean build --no-configuration-cache --console=plain 2>&1' -f (Join-Path $project 'gradlew.bat')
                & $env:ComSpec /d /c $commandLine | Tee-Object -FilePath $log | Out-Host
                $gradleExit = $LASTEXITCODE
                $ErrorActionPreference = 'Stop'
                if ($gradleExit -ne 0) { throw "Gradle termino con codigo $gradleExit" }
                $name = "atlasluminanexus-$platform-$mc-1.1.0.jar"
                $artifact = Join-Path $project "build\libs\$name"
                if (-not (Test-Path $artifact)) { throw "No se genero el JAR esperado: $name" }
                Copy-Item $artifact (Join-Path $output $name)
                $ok = $true
            } catch {
                $_ | Out-String | Add-Content $log
                Write-Host $_ -ForegroundColor Red
            } finally { $ErrorActionPreference = 'Stop'; Pop-Location }
            $results += [pscustomobject]@{ Minecraft=$mc; Loader=$platform; Compilado=$ok; Registro="$mc-$platform.log" }
        }
    }
    $results | ConvertTo-Json | Set-Content (Join-Path $output 'resultado.json') -Encoding UTF8
    Get-ChildItem $output -Filter '*.jar' | ForEach-Object { $h=Get-FileHash $_.FullName -Algorithm SHA256; "$($h.Hash.ToLowerInvariant())  $($_.Name)" } | Set-Content (Join-Path $output 'SHA256SUMS.txt')
    $results | Format-Table | Out-Host
    Write-Host "Salida: $output"
    if (@($results | Where-Object { -not $_.Compilado }).Count -gt 0) { exit 1 }
    Write-Host 'Compilacion completada. Prueba los JAR en Minecraft antes de publicarlos.' -ForegroundColor Green
    exit 0
} catch { Write-Host $_ -ForegroundColor Red; exit 1 }
