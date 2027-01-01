#Requires -Version 5.1
param([switch]$NoSteam, [switch]$Check)
$ErrorActionPreference = 'Stop'
$server = (Get-Location).Path
$game = Join-Path $server 'java/projectzomboid.jar'
$java = Join-Path $server 'jre64/bin/java.exe'
if (!(Test-Path -LiteralPath $java) -or !(Test-Path -LiteralPath $game)) {
    throw 'Run this script from the Project Zomboid dedicated server directory (next to StartServer64.bat).'
}
if ((Get-FileHash -LiteralPath $game -Algorithm SHA256).Hash -ne (Get-Content -LiteralPath "$PSScriptRoot/projectzomboid.sha256")) {
    throw 'LowVibes only supports dedicated server 42.23.0 (build 27379959). Use the stock launcher instead.'
}
$steam = [int](!$NoSteam)
$options = @(
    "-javaagent:$PSScriptRoot/lowvibes.jar", '-Djava.awt.headless=true', "-Dzomboid.steam=$steam", '-Dzomboid.znetlog=1',
    '-XX:+UseZGC', '-Xms512m', '-Xmx6g', '-XX:SoftMaxHeapSize=2g', '-XX:ZUncommitDelay=5',
    '-XX:-CreateCoredumpOnCrash', '-XX:-OmitStackTraceInFastThrow', '-Djava.library.path=natives/',
    '-cp', 'java/;java/projectzomboid.jar'
)
if ($Check) {
    & $java @options -version
    if ($LASTEXITCODE -ne 0) { throw 'Agent preflight failed.' }
    Write-Host 'LowVibes: server checksum and agent preflight passed. No world opened.'
} else {
    & $java @options zombie.network.GameServer -statistic 0 @args
    exit $LASTEXITCODE
}
