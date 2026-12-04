# 从已连接的手机把 zoom 诊断日志拉到仓库 tmp/diag/。
# 优先应用专属外部目录（adb pull 即可）；不行再 run-as 读内部文件；再不行只抓 logcat。
$ErrorActionPreference = "Continue"
$outDir = Join-Path (Split-Path $PSScriptRoot -Parent) "tmp\diag"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

function Invoke-Adb {
    param([string[]]$AdbArgs)
    & adb @AdbArgs
}

$devices = @(Invoke-Adb -AdbArgs @("devices") | Select-Object -Skip 1 | Where-Object { $_ -match "\tdevice$" })
if ($devices.Count -eq 0) {
    Write-Output "NO_DEVICE"
    exit 2
}

$ext = "/sdcard/Android/data/net.neet.zoom/files/diag"
$got = $false

Invoke-Adb -AdbArgs @("pull", "$ext/zoom.log", (Join-Path $outDir "zoom.log")) | Out-Null
if (Test-Path (Join-Path $outDir "zoom.log")) { $got = $true }
Invoke-Adb -AdbArgs @("pull", "$ext/zoom.log.1", (Join-Path $outDir "zoom.log.1")) | Out-Null

if (-not $got) {
    $inner = Invoke-Adb -AdbArgs @("shell", "run-as", "net.neet.zoom", "cat", "files/diag/zoom.log")
    if ($LASTEXITCODE -eq 0 -and $inner) {
        Set-Content -Path (Join-Path $outDir "zoom.log") -Value $inner -Encoding utf8
        $got = $true
    }
}

$logcat = Join-Path $outDir "zoom.logcat.txt"
Invoke-Adb -AdbArgs @("logcat", "-d", "-s", "zoom.diag:I") | Set-Content -Path $logcat -Encoding utf8

if ($got) {
    Write-Output "OK $($outDir)\zoom.log"
    exit 0
}
if (Test-Path $logcat) {
    Write-Output "LOGCAT_ONLY $($logcat)"
    exit 0
}
Write-Output "EMPTY"
exit 1
