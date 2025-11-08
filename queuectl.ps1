param(
    [Parameter(ValueFromRemainingArguments=$true)]
    $args
)
$jar = Join-Path $PSScriptRoot 'target\queuectl-1.0-SNAPSHOT.jar'
if (-not (Test-Path $jar)) {
    Write-Error "Jar not found. Build with: mvn -DskipTests package"
    exit 1
}
# Forward args to java
& java -jar $jar @args
