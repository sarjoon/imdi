param(
    [Parameter(Mandatory=$true)][string]$JdkHome,
    [Parameter(Mandatory=$true)][string]$YamlJar
)
$ErrorActionPreference = 'Stop'
$projectDirectory = Split-Path -Parent $PSScriptRoot
$verificationDirectory = Join-Path $projectDirectory 'work/core-checks'
New-Item -ItemType Directory -Force -Path $verificationDirectory | Out-Null
$localYaml = Join-Path $verificationDirectory 'snakeyaml.jar'
Copy-Item -LiteralPath $YamlJar -Destination $localYaml -Force
$classes = Join-Path $verificationDirectory 'classes'
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$sources = @(Get-ChildItem -LiteralPath (Join-Path $projectDirectory 'src/main/java/com/pbi/imdi/transform') -Filter '*.java' |
    ForEach-Object { $_.FullName })
$sources += Join-Path $projectDirectory 'src/test/java/com/pbi/imdi/transform/TransformationChecks.java'
$sources += Join-Path $projectDirectory 'src/test/java/com/pbi/imdi/transform/FileOutputChecks.java'
$sources += Join-Path $projectDirectory 'src/test/java/com/pbi/imdi/transform/LookupCsvChecks.java'
$sources += Join-Path $projectDirectory 'src/test/java/com/pbi/imdi/transform/FullFileChecks.java'
$sources += Join-Path $projectDirectory 'src/main/java/com/pbi/imdi/BloombergParser.java'
& (Join-Path $JdkHome 'bin/javac.exe') --release 11 -cp $localYaml -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw "Transformation compilation failed: $LASTEXITCODE" }
& (Join-Path $JdkHome 'bin/java.exe') -cp "$localYaml;$classes" com.pbi.imdi.transform.TransformationChecks (
    Join-Path $projectDirectory 'src/main/resources/mappings/bloomberg/catalog.json')
if ($LASTEXITCODE -ne 0) { throw "Transformation checks failed: $LASTEXITCODE" }
& (Join-Path $JdkHome 'bin/java.exe') -cp "$localYaml;$classes" com.pbi.imdi.transform.FileOutputChecks (
    Join-Path $projectDirectory 'src/main/resources/mappings/bloomberg/catalog.json')
if ($LASTEXITCODE -ne 0) { throw "File output checks failed: $LASTEXITCODE" }
& (Join-Path $JdkHome 'bin/java.exe') -cp "$localYaml;$classes" com.pbi.imdi.transform.LookupCsvChecks (
    Join-Path $projectDirectory 'src/main/resources/mappings/bloomberg/catalog.json') (
    Join-Path $projectDirectory 'config/lookups.csv')
if ($LASTEXITCODE -ne 0) { throw "Lookup CSV checks failed: $LASTEXITCODE" }

& (Join-Path $JdkHome 'bin/java.exe') -cp "$localYaml;$classes" com.pbi.imdi.transform.FullFileChecks $projectDirectory
if ($LASTEXITCODE -ne 0) { throw "Full file-engine checks failed: $LASTEXITCODE" }