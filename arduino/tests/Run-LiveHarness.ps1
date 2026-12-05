param(
    [string]$EmscriptenRoot = 'C:\Program Files\Unity\Hub\Editor\6000.4.7f1\Editor\Data\PlaybackEngines\WebGLSupport\BuildTools\Emscripten',
    [string]$ArduinoJsonInclude = 'C:\Users\jeff5\OneDrive\Documents\Arduino\libraries\ArduinoJson\src'
)
$ErrorActionPreference = 'Stop'
$env:EM_CONFIG = Join-Path $EmscriptenRoot '.emscripten'
$build = Join-Path $PSScriptRoot 'build\live'
New-Item -ItemType Directory -Force -Path $build | Out-Null
foreach ($variant in @('diagnostics', 'motion', 'auto')) {
    $harness = Join-Path $build "harness-$variant.js"
    $flags = @("-DSHADE_ENABLE_LOADED_OUTPUTS=$([int]($variant -ne 'diagnostics'))")
    if ($variant -eq 'auto') {
        $flags += @('-DSHADE_ENABLE_AUTO=1', '-DSHADE_VERIFIED_PROTECTIVE_PATHS=1', '-DSHADE_VERIFIED_WIND_DISCONNECT=1', '-DSHADE_WIND_OPEN_MIN_MV=1600', '-DSHADE_WIND_OPEN_MAX_MV=1700')
    }
    & (Join-Path $EmscriptenRoot 'python\python.exe') (Join-Path $EmscriptenRoot 'emscripten\em++.py') (Join-Path $PSScriptRoot 'LiveHarness.cpp') '-std=c++17' '-fexceptions' '-sDISABLE_EXCEPTION_CATCHING=0' '-sENVIRONMENT=node' '-sEXIT_RUNTIME=1' @flags "-I$(Join-Path $PSScriptRoot 'stubs')" "-I$ArduinoJsonInclude" '-o' $harness
    if ($LASTEXITCODE -ne 0) { throw "Harness compile failed" }
    $result = & (Join-Path $EmscriptenRoot 'node\node.exe') $harness
    if ($LASTEXITCODE -ne 0) { throw "Harness test failed" }
    Write-Output "Software harness variant $variant"
    foreach ($line in $result) {
        if ($line -match '^FIXTURE:([^:]+):(.*)$') {
            Set-Content -Encoding utf8NoBOM -LiteralPath (Join-Path $PSScriptRoot "fixtures\$($Matches[1]).json") -Value $Matches[2]
        } else { Write-Output $line }
    }
}
