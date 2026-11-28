$ErrorActionPreference = 'Stop'
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $out = Join-Path ([IO.Path]::GetTempPath()) ('maple-check-' + [Guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $out | Out-Null
    $classes = @('TouchKeyOwners','ButtonKeyState','DownloadNavigation','UiErrors','PackPreparation','PageTasks','ImportSession','CorruptConfigRecovery','ImportLease','MinecraftStatus','ServerAddress','ServerResolver') | ForEach-Object {"FCL/src/main/java/com/maplecraft/$_.java"}
    $tests = @('TouchOwnersTest','ImportErrorsTest','ImportSessionTest','InputStateTest','PackPreparationTest','PageTasksTest','RecoveryAndLeaseTest','RoomStartupCancelTest','ServerProtocolTest')
    $sources = $tests | ForEach-Object {"tools/$_.java"}
    & javac -encoding UTF-8 -d $out @classes @sources
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed' }
    foreach ($test in $tests) {
        $main = if ($test -in 'RoomStartupCancelTest','ServerProtocolTest') { "com.maplecraft.$test" } else { $test }
        & java -cp $out $main
        if ($LASTEXITCODE -ne 0) { throw "Check failed: $test" }
    }
    Write-Host 'All local Java checks passed. Android build and device tests are separate.'
} finally { Pop-Location }
