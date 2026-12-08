param(
    [string]$EmscriptenRoot = 'C:\Program Files\Unity\Hub\Editor\6000.4.7f1\Editor\Data\PlaybackEngines\WebGLSupport\BuildTools\Emscripten',
    [string]$ArduinoJsonInclude = 'C:\Users\jeff5\OneDrive\Documents\Arduino\libraries\ArduinoJson\src'
)
$ErrorActionPreference = 'Stop'
$env:EM_CONFIG = Join-Path $EmscriptenRoot '.emscripten'
$build = Join-Path $PSScriptRoot 'build\live'
New-Item -ItemType Directory -Force -Path $build | Out-Null
foreach ($variant in @('diagnostics', 'motion', 'auto', 'auto-witness')) {
    $harness = Join-Path $build "harness-$variant.js"
    $enableAuto = $variant.StartsWith('auto')
    $flags = @("-DSHADE_ENABLE_LOADED_OUTPUTS=$([int]($variant -ne 'diagnostics'))", "-DSHADE_ENABLE_AUTO=$([int]$enableAuto)", '-DSHADE_ENABLE_DS18B20=0')
    if ($enableAuto) {
        $flags += @('-DSHADE_VERIFIED_PROTECTIVE_PATHS=1', '-DSHADE_VERIFIED_WIND_DISCONNECT=1', '-DSHADE_WIND_OPEN_MIN_MV=1600', '-DSHADE_WIND_OPEN_MAX_MV=1700')
    }
    if ($variant -eq 'auto-witness') {
        $flags += @('-DSHADE_UPPER_NO_PIN=D8', '-DSHADE_LOWER_NO_PIN=D9')
    }
    & (Join-Path $EmscriptenRoot 'python\python.exe') (Join-Path $EmscriptenRoot 'emscripten\em++.py') (Join-Path $PSScriptRoot 'LiveHarness.cpp') '-std=c++17' '-fexceptions' '-sDISABLE_EXCEPTION_CATCHING=0' '-sENVIRONMENT=node' '-sEXIT_RUNTIME=1' @flags "-I$(Join-Path $PSScriptRoot 'stubs')" "-I$ArduinoJsonInclude" '-o' $harness
    if ($LASTEXITCODE -ne 0) { throw "Harness compile failed" }
    $result = & (Join-Path $EmscriptenRoot 'node\node.exe') $harness
    if ($LASTEXITCODE -ne 0) { throw "Harness test failed" }
    Write-Output "Software harness variant $variant"
    foreach ($line in $result) {
        if ($line -match '^FIXTURE:([^:]+):(.*)$') {
            $fixture = Join-Path $PSScriptRoot "fixtures\$($Matches[1]).json"
            $json = $Matches[2]
            if (!(Test-Path -LiteralPath $fixture) -or [IO.File]::ReadAllText($fixture).TrimEnd() -cne $json) {
                [IO.File]::WriteAllText($fixture, $json + "`n")
            }
        } else { Write-Output $line }
    }
}

$temperatureHarness = Join-Path $build 'harness-temperature.js'
& (Join-Path $EmscriptenRoot 'python\python.exe') (Join-Path $EmscriptenRoot 'emscripten\em++.py') (Join-Path $PSScriptRoot 'TemperatureHarness.cpp') '-std=c++17' '-fexceptions' '-sDISABLE_EXCEPTION_CATCHING=0' '-sENVIRONMENT=node' '-sEXIT_RUNTIME=1' '-DSHADE_ENABLE_DS18B20=1' "-I$(Join-Path $PSScriptRoot 'stubs')" "-I$ArduinoJsonInclude" '-o' $temperatureHarness
if ($LASTEXITCODE -ne 0) { throw 'Temperature harness compile failed' }
Write-Output 'Software harness variant temperature'
& (Join-Path $EmscriptenRoot 'node\node.exe') $temperatureHarness
if ($LASTEXITCODE -ne 0) { throw 'Temperature harness test failed' }
