param(
    [string]$EmscriptenRoot = 'C:\Program Files\Unity\Hub\Editor\6000.4.7f1\Editor\Data\PlaybackEngines\WebGLSupport\BuildTools\Emscripten',
    [string]$ArduinoJsonInclude = 'C:\Users\jeff5\OneDrive\Documents\Arduino\libraries\ArduinoJson\src'
)
$ErrorActionPreference = 'Stop'
$testRoot = $PSScriptRoot
$sketch = Join-Path (Split-Path $testRoot) 'Solar_Shade_Controller\Solar_Shade_Controller.ino'
$original = Get-Content -LiteralPath $sketch -Raw
if ($original -match '\b(pinMode|digitalWrite|analogWrite|ledc\w*)\s*\(') { throw 'Physical GPIO/PWM call found in bench sketch' }
foreach ($expected in @('const bool SIMULATE_SENSORS = true;', 'const bool SIMULATE_MOVEMENT = true;', 'const bool ENABLE_MOTOR_OUTPUTS = false;')) {
    if (-not $original.Contains($expected)) { throw "Unexpected production flag; update the explicit harness variants: $expected" }
}
$env:EM_CONFIG = Join-Path $EmscriptenRoot '.emscripten'
$variants = @('normal', 'motor-flag-true', 'sensors-disabled', 'movement-disabled')
foreach ($variant in $variants) {
    $buildDir = Join-Path $testRoot "build\$variant"
    New-Item -ItemType Directory -Path $buildDir -Force | Out-Null
    $source = $original
    if ($variant -eq 'motor-flag-true') { $source = $source.Replace('const bool ENABLE_MOTOR_OUTPUTS = false;', 'const bool ENABLE_MOTOR_OUTPUTS = true;') }
    if ($variant -eq 'sensors-disabled') { $source = $source.Replace('const bool SIMULATE_SENSORS = true;', 'const bool SIMULATE_SENSORS = false;') }
    if ($variant -eq 'movement-disabled') { $source = $source.Replace('const bool SIMULATE_MOVEMENT = true;', 'const bool SIMULATE_MOVEMENT = false;') }
    Set-Content -LiteralPath (Join-Path $buildDir 'BenchUnderTest.ino') -Value $source -Encoding utf8
    $output = Join-Path $buildDir 'harness.js'
    & (Join-Path $EmscriptenRoot 'python\python.exe') (Join-Path $EmscriptenRoot 'emscripten\em++.py') (Join-Path $testRoot 'BenchHarness.cpp') '-std=c++17' '-fexceptions' '-sDISABLE_EXCEPTION_CATCHING=0' '-sENVIRONMENT=node' '-sEXIT_RUNTIME=1' "-I$buildDir" "-I$(Join-Path $testRoot 'stubs')" "-I$ArduinoJsonInclude" '-o' $output
    if ($LASTEXITCODE -ne 0) { throw "Harness compilation failed: $variant" }
    Write-Output "Variant: $variant"
    $result = & (Join-Path $EmscriptenRoot 'node\node.exe') $output
    if ($LASTEXITCODE -ne 0) { throw "Harness execution failed: $variant" }
    foreach ($line in $result) {
        if ($line -match '^FIXTURE:([^:]+):(.*)$' -and $variant -eq 'normal') {
            $fixtureDir = Join-Path $testRoot 'fixtures'
            New-Item -ItemType Directory -Path $fixtureDir -Force | Out-Null
            Set-Content -LiteralPath (Join-Path $fixtureDir "$($Matches[1]).json") -Value $Matches[2] -Encoding utf8
        } elseif ($line -notmatch '^FIXTURE:') { Write-Output $line }
    }
}
