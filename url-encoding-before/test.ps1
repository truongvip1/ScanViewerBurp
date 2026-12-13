[CmdletBinding()]
param(
    [string]$MontoyaApiVersion = "2026.7"
)

$ErrorActionPreference = "Stop"
$projectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$apiJar = Join-Path $projectRoot "lib/montoya-api-$MontoyaApiVersion.jar"
$testClasses = Join-Path $projectRoot "target/test-classes"

& (Join-Path $projectRoot "build.ps1") -MontoyaApiVersion $MontoyaApiVersion
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if (Test-Path -LiteralPath $testClasses) { Remove-Item -LiteralPath $testClasses -Recurse -Force }
New-Item -ItemType Directory -Force -Path $testClasses | Out-Null
$tests = Get-ChildItem -Path (Join-Path $projectRoot "src/test/java") -Filter *.java -Recurse | ForEach-Object FullName
& javac --release 17 -encoding UTF-8 -cp "$apiJar;$(Join-Path $projectRoot 'target/classes')" -d $testClasses $tests
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java -ea -cp "$apiJar;$(Join-Path $projectRoot 'target/classes');$testClasses" com.scanviewer.ExtendedCodecRegression
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java -ea -cp "$apiJar;$(Join-Path $projectRoot 'target/classes');$testClasses" com.scanviewer.SoapInsertionRegression
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java -ea -cp "$apiJar;$(Join-Path $projectRoot 'target/classes');$testClasses" com.scanviewer.ResponseMappingRegression
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java -ea -cp "$apiJar;$(Join-Path $projectRoot 'target/active-scan-timeline-viewer.jar');$testClasses" com.scanviewer.HtmlResponseMappingRegression
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java -ea -cp "$apiJar;$(Join-Path $projectRoot 'target/classes');$testClasses" com.scanviewer.ResponseMappingCountRegression
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java -ea -cp "$apiJar;$(Join-Path $projectRoot 'target/classes');$testClasses" com.scanviewer.RegressionTests
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& java -ea -cp "$apiJar;$(Join-Path $projectRoot 'target/classes');$testClasses" com.scanviewer.TimedRefreshRegression
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
