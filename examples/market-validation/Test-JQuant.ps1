# Run from the built JQuant repository root. Requires JDK 17 and a local Maven build.
param([string]$MavenRepo = "$HOME/.m2/repository")
$ErrorActionPreference = 'Stop'
# Terms and factors:
# https://zwgls.mof.gov.cn/ywgg/202604/t20260401_3986722.htm
# https://www.jrqh.com.cn/detail/8031
# https://zwgls.mof.gov.cn/ywgg/202605/t20260513_3989744.htm
# https://finance.eastmoney.com/a/202604293724593373.html
# Futures and cash prices of 100, repo rate of zero and selected dates are test inputs.
# Check ONLY conversion factors. Ignore all other delivery outputs.
# Auction sources in TreasuryCheck.java. The reopening FLAT row is diagnostic only.
$expected = [ordered]@{
    TS2606='0.9712'; TS2609='0.9752'
    TL2606='0.8430'; TL2609='0.8438'; TL2612='0.8446'
    '91282CKQ3'='99.137260'; '91282CKQ3-reopen'='99.492212'
}
$lines = & .\jquant.cmd batch --input "$PSScriptRoot/jquant-public.ndjson"
$code = $LASTEXITCODE
$seen = @{}
$failed = $false
foreach ($line in $lines) {
    $row = ConvertFrom-Json -InputObject $line
    $id = $row.id
    if ($row.error) { Write-Warning $line; $failed = $true; continue }
    if (!$id -or !$expected.Contains($id) -or $seen.ContainsKey($id)) { throw "Unexpected or duplicate ID $id" }
    $seen[$id] = $true
    if ($id -like '91282CKQ3*') {
        $v = $row.result.cleanPrice
        $fmt = 'F6'
    } else {
        if ($row.result.deliveries.Count -ne 1) { throw "Missing eligible bond for $id" }
        $v = $row.result.deliveries[0].conversionFactor
        $fmt = 'F4'
    }
    if ($null -eq $v -or !([double]$v -gt 0) -or [double]::IsInfinity($v)) { throw "Invalid result for $id" }
    $actual = $v.ToString($fmt, [cultureinfo]::InvariantCulture)
    $status = 'PASS'
    if ($actual -ne $expected[$id]) {
        if ($id -eq '91282CKQ3-reopen') { $status = 'DIFF (flat curve vs auction, diagnostic)' }
        else { $status = 'FAIL'; $failed = $true }
    }
    Write-Output "$id CLI $actual | published $($expected[$id]) | $status"
}
foreach ($id in $expected.Keys) {
    if (!$seen.ContainsKey($id)) { Write-Warning "Missing $id"; $failed = $true }
}
$java = if ($env:JAVA_HOME) { "$env:JAVA_HOME/bin/java.exe" } else { 'java' }
$cp = "jquant-service/target/classes;JQuanlib/target/classes;$MavenRepo/org/apache/commons/commons-math3/3.6.1/*;$MavenRepo/org/slf4j/slf4j-api/2.0.16/*"
& $java -cp $cp "$PSScriptRoot/TreasuryCheck.java"
if ($LASTEXITCODE -ne 0 -or $code -ne 0 -or $failed) { throw 'JQuant verification failed' }
