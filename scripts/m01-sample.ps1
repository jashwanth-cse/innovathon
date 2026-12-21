param(
    [ValidateSet('person','chair','bottle','backpack','cup','negative')]
    [string]$Class,
    [int]$Samples = 10
)

$ErrorActionPreference = 'Stop'
if ($Samples -lt 1) { throw 'Samples must be positive' }

function Read-LatestDetection {
    $lines = (& adb logcat -d -s 'AccessPathM01:I' '*:S') -join "`n"
    if ($LASTEXITCODE -ne 0) { throw 'ADB logcat unavailable' }
    $matches = [regex]::Matches($lines, 'timeMs=(\d+) labels=([^\s]+) inferenceMs=(\d+)')
    if ($matches.Count -eq 0) { throw 'No M01 detector logs found; open the harness and start the camera' }
    $last = $matches[$matches.Count - 1]
    return [pscustomobject]@{
        timeMs = [long]$last.Groups[1].Value
        labels = $last.Groups[2].Value
        inferenceMs = [long]$last.Groups[3].Value
    }
}

$previous = (Read-LatestDetection).timeMs
$results = @()
for ($i = 1; $i -le $Samples; $i++) {
    $sample = $null
    for ($attempt = 0; $attempt -lt 20; $attempt++) {
        Start-Sleep -Milliseconds 500
        $candidate = Read-LatestDetection
        if ($candidate.timeMs -gt $previous) { $sample = $candidate; break }
    }
    if ($null -eq $sample) { throw "No fresh detector output for trial $i" }
    $found = if ($Class -eq 'negative') {
        $sample.labels -ne 'none'
    } else {
        $sample.labels -match "(^|,)$($Class):\d+"
    }
    $results += [pscustomobject]@{ trial = $i; expected = $Class; matched = [bool]$found; labels = $sample.labels; inferenceMs = $sample.inferenceMs }
    Write-Output "trial=$i expected=$Class matched=$found labels=$($sample.labels) inferenceMs=$($sample.inferenceMs)"
    $previous = $sample.timeMs
    if ($i -lt $Samples) { Start-Sleep -Seconds 2 }
}
$count = @($results | Where-Object matched).Count
Write-Output "SUMMARY expected=$Class matches=$count total=$Samples"
