#Requires -Version 7.2
param([Parameter(Mandatory)][string]$GameJar)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$game = (Resolve-Path -LiteralPath $GameJar).Path
if ((Get-FileHash -LiteralPath $game -Algorithm SHA256).Hash -ne (Get-Content "$PSScriptRoot/projectzomboid.sha256")) {
    throw 'Unsupported projectzomboid.jar. Expected dedicated server 42.23.0 (build 27379959).'
}

function Run([string]$program) {
    & $program @args
    if ($LASTEXITCODE -ne 0) { throw "$program exited with $LASTEXITCODE" }
}

Push-Location $PSScriptRoot
try {
    $out = 'build/LowVibes'
    $asm = 'asm-9.11.1.jar'
    $asmHash = 'ae4e6e10d59d0a1500317764b21881ad883f8550e33c66e6142f7032c6fb566c'
    $sep = [IO.Path]::PathSeparator
    $archive = 'build/LowVibes-za-Zomboid-42.23.0.zip'
    # Never package old class files or anything from the server directory.
    foreach ($path in @($out, 'build/agent', 'build/tests', $archive)) {
        if (Test-Path $path) { Remove-Item -Recurse -Force $path }
    }
    New-Item -Type Directory -Path $out, 'build/agent', 'build/tests' | Out-Null
    if (!(Test-Path "build/$asm")) {
        Invoke-WebRequest "https://repo.maven.apache.org/maven2/org/ow2/asm/asm/9.11.1/$asm" -OutFile "build/$asm"
    }
    if ((Get-FileHash "build/$asm" -Algorithm SHA256).Hash -ne $asmHash) { throw 'Unexpected ASM checksum' }
    Copy-Item "build/$asm", 'LICENSE', 'third-party/ASM-LICENSE.txt', 'Start-LowVibes.ps1', 'projectzomboid.sha256' $out
    $sources = (Get-ChildItem src/pz/*.java).FullName
    $tests = (Get-ChildItem tests/*.java).FullName
    Run javac --release 25 '-proc:none' -cp "$out/$asm$sep$game" -d build/agent @sources
    Run jar --create --file "$out/lowvibes.jar" --manifest manifest.mf -C build/agent pz LICENSE
    Run javac --release 25 '-proc:none' -cp "$out/lowvibes.jar$sep$game" -d build/tests @tests
    foreach ($check in 'TrackCheck', 'pz.CacheCheck', 'pz.VoronoiCheck') {
        Run java -ea "-javaagent:$out/lowvibes.jar" -cp "build/tests$sep$game" $check
    }
    Compress-Archive -Path $out -DestinationPath $archive
    Get-FileHash $archive -Algorithm SHA256 | Format-List
} finally {
    Pop-Location
}
