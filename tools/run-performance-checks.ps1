$ErrorActionPreference='Stop'
$tempRoot=[IO.Path]::GetFullPath([IO.Path]::GetTempPath())
$out=Join-Path $tempRoot ('maple-perf-'+[Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $out | Out-Null
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $sources=@('PageTasks','TouchKeyOwners','RoomCode','DirectRoom') | ForEach-Object {"FCL/src/main/java/com/maplecraft/$_.java"}
    & javac -d $out @sources tools/perf-baseline/PageTasks.java tools/perf-baseline/DirectRoom.java tools/PerformanceCheck.java tools/DirectRoomTest.java
    if($LASTEXITCODE -ne 0){throw 'Performance checks could not compile'}
    & java --add-opens=java.base/java.util.concurrent=ALL-UNNAMED -Xmx512m -cp $out PerformanceCheck
    if($LASTEXITCODE -ne 0){throw 'Allocation/queue checks failed'}
    $key=Join-Path $out 'fixture.p12'
    & keytool -genkeypair -alias room-test -keyalg EC -groupname secp256r1 -dname CN=MaplePerformanceTest -validity 2 -storetype PKCS12 -keystore $key -storepass test-only-pass -keypass test-only-pass
    if($LASTEXITCODE -ne 0){throw 'Could not generate an ephemeral test certificate'}
    & java -cp $out com.maplecraft.DirectRoomTest $key
    if($LASTEXITCODE -ne 0){throw 'Direct-room regression checks failed'}
    & java -cp $out com.maplecraft.DirectRoomTest $key TLSv1.2
    if($LASTEXITCODE -ne 0){throw 'TLS 1.2 direct-room regression checks failed'}
} finally {
    Pop-Location
    $target=[IO.Path]::GetFullPath($out)
    if(-not $target.StartsWith($tempRoot,[StringComparison]::OrdinalIgnoreCase)){throw 'Unexpected temporary directory'}
    if(Test-Path -LiteralPath $target){Remove-Item -LiteralPath $target -Recurse -Force}
}
