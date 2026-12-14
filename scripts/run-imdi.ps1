$ErrorActionPreference = 'Stop'
$projectDirectory = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $projectDirectory
try {
    & java -jar (Join-Path $projectDirectory 'target\imdi.jar') @args
    $batchExitCode = $LASTEXITCODE
} finally {
    Pop-Location
}
exit $batchExitCode
