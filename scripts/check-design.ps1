# 防止页面里重新长出硬编码字号、圆角和已删除的旧令牌。有问题时退出码 1。
#
# - 字号走 ZoomType / ZoomDimens。确实要偏离字阶时，必须从某个 ZoomType 样式 copy 出来，
#   并写在同一行，让偏离一眼可见。
# - 圆角走 ZoomDimens（rCtl / rCard / rStage / rXs）。6dp 以下的小装饰条不管。
# - 主题色分两种：填充用 live/onLive，文字和图标用 ink。旧名 accent 已删除。
# - 文字样式只从 ZoomType 出，页面里不 new TextStyle。
# - 颜色走 ZoomColors。纯黑透明的投影、和主题无关的物理色（灯光、车漆）可以留，
#   但后者要起名成文件级 private val，别散在调用处。
$ErrorActionPreference = "Stop"
$root = Split-Path $PSScriptRoot -Parent
$src = Join-Path $root "app\src\main\java"

$rules = @(
    @{ Name = "硬编码字号"; Pattern = 'fontSize\s*=\s*[0-9.]+\.sp'; Allow = 'ZoomType\.' },
    @{ Name = "硬编码圆角"; Pattern = 'RoundedCornerShape\(\s*([0-9.]+)\.dp\s*\)'; MinDp = 7 },
    @{ Name = "已删除的舞台令牌"; Pattern = '\bstage(Hi|Lo|Bd|Text|Text2|Text3|Tick|Accent)\b|zoomStage\(' },
    @{ Name = "已删除的 paintAccent"; Pattern = '\bpaintAccent\(|\bPaintAccent\b' },
    @{ Name = "主题色当填充却用了文字色"; Pattern = '\.background\(\s*c\.ink\b|drawArc\(\s*color\s*=\s*c\.ink\b' },
    @{ Name = "已删除的 accent"; Pattern = '\.accent\b' },
    @{ Name = "页面里自建 TextStyle"; Pattern = '(?<![\w.])TextStyle\(' },
    @{ Name = "硬编码颜色"; Pattern = '(?<![\w.])Color\(0x(?![0-9A-Fa-f]{2}000000\))'; Allow = '^private val [A-Z_]+ = Color\(' }
)

$bad = 0
Get-ChildItem -Path $src -Recurse -Filter *.kt | ForEach-Object {
    $file = $_.FullName
    $rel = $file.Substring($root.Length + 1)
    $lines = @(Get-Content -LiteralPath $file -Encoding UTF8)
    for ($i = 0; $i -lt $lines.Count; $i++) {
        $line = $lines[$i]
        foreach ($r in $rules) {
            $m = [regex]::Match($line, $r.Pattern)
            if (-not $m.Success) { continue }
            if ($r.Allow -and $line -match $r.Allow) { continue }
            if ($r.MinDp -and [double]$m.Groups[1].Value -lt $r.MinDp) { continue }
            Write-Output ("{0}:{1}  [{2}]  {3}" -f $rel, ($i + 1), $r.Name, $line.Trim())
            $bad++
        }
    }
}

if ($bad -gt 0) {
    Write-Output "DESIGN_CHECK_FAILED $bad"
    exit 1
}
Write-Output "DESIGN_CHECK_OK"
