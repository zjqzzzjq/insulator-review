[CmdletBinding()]
param([switch]$SetupAdmin)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { (Get-Command java.exe).Source }
$enteredPassword = $false
Push-Location -LiteralPath $projectRoot
try {
    if (-not (Test-Path -LiteralPath 'desktop/target/desktop-1.0.0.jar') -or
        -not (Test-Path -LiteralPath 'desktop/target/dist/server-1.0.0.jar')) {
        $maven = (Get-Command mvn.cmd -ErrorAction Stop).Source
        & $maven -B package
        if ($LASTEXITCODE -ne 0) { throw 'Maven build failed.' }
    }
    if (-not $env:DB_URL) { $env:DB_URL = 'jdbc:oracle:thin:@//localhost:1521/FREEPDB1' }
    if (-not $env:DB_USERNAME) { $env:DB_USERNAME = 'INSULATOR_APP' }
    if (-not $env:DB_PASSWORD) {
        $secret = Read-Host "Oracle schema password for $env:DB_USERNAME" -AsSecureString
        try {
            $env:DB_PASSWORD = [Net.NetworkCredential]::new('', $secret).Password
            $enteredPassword = $true
        } finally { $secret.Dispose() }
    }
    if ($SetupAdmin) {
        & $java -cp 'desktop/target/dist/*' 'tools/SetDemoAdmin.java'
        if ($LASTEXITCODE -ne 0) { throw 'Admin setup failed.' }
    }
    $dataRoot = if ($env:APP_FILE_ROOT) { $env:APP_FILE_ROOT } else { Join-Path $env:USERPROFILE 'insulator-data' }
    $selection = Join-Path $dataRoot 'selected-onnx.txt'
    $visualArgs = @()
    if (-not $env:VISUAL_ENGINE -and (Test-Path -LiteralPath $selection)) {
        $modelPath = (Get-Content -LiteralPath $selection -Raw -Encoding UTF8).Trim()
        if (!(Test-Path -LiteralPath $modelPath -PathType Leaf)) { throw "Selected ONNX model is missing: $modelPath" }
        $visualArgs = @('-Dvisual.engine=onnx', "-Dvisual.model-path=$modelPath")
    }
    & $java @visualArgs -cp 'desktop/target/desktop-1.0.0.jar;desktop/target/dist/*' com.insulator.desktop.DesktopMain
    if ($LASTEXITCODE -ne 0) { throw 'Desktop application failed to start.' }
} finally {
    if ($enteredPassword) { [Environment]::SetEnvironmentVariable('DB_PASSWORD', $null, 'Process') }
    Pop-Location
}
