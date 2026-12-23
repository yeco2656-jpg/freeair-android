# build-apk.ps1 — 用 Android SDK build-tools 手动构建 FreeAir 手机端 APK（不需要 Gradle）
# 用法： pwsh -NoProfile -File build-apk.ps1 -Root D:\_apkbuild
# 注意：aapt2 在 Windows 下不认含中文的路径 → 工程必须放在纯英文路径（如 D:\_apkbuild）下构建。
# 目录： <Root>\src（=本项目）、<Root>\dl、<Root>\hov、<Root>\build（输出 FreeAir-1.0.0.apk）

param([string]$Root = 'D:\_apkbuild', [switch]$UseDebug)

$ErrorActionPreference = 'Stop'
$here   = Join-Path $Root 'src'
$work   = $Root
$bt     = 'D:\APP\Android\sdk\build-tools\34.0.0'
$aj     = 'D:\APP\Android\sdk\platforms\android-34\android.jar'
$hov    = Join-Path $work 'hov'
$dl     = Join-Path $work 'dl'
$out    = Join-Path $work 'build'
$gen    = Join-Path $out 'gen'
$classes= Join-Path $out 'classes'
$dex    = Join-Path $out 'dex'
$jdk    = $env:JAVA_HOME

# v1.10.0：版本号从 AndroidManifest.xml 读（单一事实源），产物名跟着版本走 FreeAir-<version>-arm64.apk
$manifestText = Get-Content -LiteralPath (Join-Path $here 'AndroidManifest.xml') -Raw -Encoding UTF8
$verMatch = [regex]::Match($manifestText, 'android:versionName="([^"]+)"')
$ver = if ($verMatch.Success) { $verMatch.Groups[1].Value } else { '0.0.0' }
Write-Host "versionName = $ver"

if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory -Path $gen, $classes, $dex -Force | Out-Null

Write-Host '[1/7] aapt2 compile + link'
& "$bt\aapt2.exe" compile --dir (Join-Path $here 'res') -o (Join-Path $out 'res.zip')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }
& "$bt\aapt2.exe" link -o (Join-Path $out 'base.apk') -I $aj --manifest (Join-Path $here 'AndroidManifest.xml') -R (Join-Path $out 'res.zip') --java $gen --auto-add-overlay --min-sdk-version 26 --target-sdk-version 34 -A (Join-Path $here 'assets')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Write-Host '[2/7] javac'
$files = @()
$files += (Get-ChildItem (Join-Path $here 'src') -Recurse -Filter *.java | ForEach-Object { $_.FullName })
$files += (Get-ChildItem $gen -Recurse -Filter *.java | ForEach-Object { $_.FullName })
& "$jdk\bin\javac.exe" -encoding UTF-8 -source 8 -target 8 -bootclasspath "$aj;$bt\core-lambda-stubs.jar" -cp (Join-Path $hov 'classes.jar') -d $classes @files 2>&1 | Where-Object { $_ -notmatch 'bootstrap class path|source value 8|target value 8|deprecated' }
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

Write-Host '[3/7] d8'
$classFiles = Get-ChildItem $classes -Recurse -Filter *.class | ForEach-Object { $_.FullName }
& "$bt\d8.bat" --release --lib $aj --min-api 26 --output $dex @classFiles (Join-Path $hov 'classes.jar') 2>&1 | Where-Object { $_ -notmatch '^Warning|^$' }
if ($LASTEXITCODE -ne 0 -or -not (Test-Path (Join-Path $dex 'classes.dex'))) { throw 'd8 failed' }

Write-Host '[4/7] package classes.dex + native libs'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$apk = Join-Path $out 'unsigned.apk'
Copy-Item (Join-Path $out 'base.apk') $apk -Force
$zip = [System.IO.Compression.ZipFile]::Open($apk, 'Update')
$add = @(
    @{ Path = (Join-Path $dex 'classes.dex'); Name = 'classes.dex'; Level = [System.IO.Compression.CompressionLevel]::Optimal },
    @{ Path = (Join-Path $hov 'jni\arm64-v8a\libhev-socks5-tunnel.so'); Name = 'lib/arm64-v8a/libhev-socks5-tunnel.so'; Level = [System.IO.Compression.CompressionLevel]::Optimal },
    @{ Path = (Join-Path $dl 'mihomo-android-arm64-v8'); Name = 'lib/arm64-v8a/libmihomo.so'; Level = [System.IO.Compression.CompressionLevel]::Optimal }
)
foreach ($a in $add) {
    $e = $zip.CreateEntry($a.Name, $a.Level)
    $s = [System.IO.File]::OpenRead($a.Path)
    $t = $e.Open()
    $s.CopyTo($t)
    $t.Close(); $s.Close()
}
$zip.Dispose()

Write-Host '[5/7] zipalign'
& "$bt\zipalign.exe" -f -p 4 $apk (Join-Path $out 'aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

Write-Host '[6/7] apksigner sign'
$final = Join-Path $out "FreeAir-$ver-arm64.apk"
if ($UseDebug) {
  # 仅开发调试用（debug.keystore，不可发布：与正式签名不一致会导致无法覆盖安装）
  $ks = Join-Path $env:USERPROFILE '.android\debug.keystore'
  & "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey --v1-signing-enabled true --v2-signing-enabled true --out $final (Join-Path $out 'aligned.apk') 2>&1
} else {
  # v1.12.0：独立 release 签名密钥（本地 D:\Tools\FreeAir\keys\，绝不进 git；密码来自 env 或 keys\release.pass）
  $ks = 'D:\Tools\FreeAir\keys\freeair-release.p12'
  if (-not (Test-Path -LiteralPath $ks)) { throw "正式签名 keystore 不存在：$ks" }
  if (-not $env:FREEAIR_KS_PASS) {
    $pf = 'D:\Tools\FreeAir\keys\release.pass'
    if (Test-Path -LiteralPath $pf) { $env:FREEAIR_KS_PASS = (Get-Content -LiteralPath $pf -Raw -Encoding UTF8).Trim() }
  }
  if (-not $env:FREEAIR_KS_PASS) { throw '缺 keystore 密码：设置 env FREEAIR_KS_PASS 或放 D:\Tools\FreeAir\keys\release.pass' }
  & "$bt\apksigner.bat" sign --ks $ks --ks-type PKCS12 --ks-key-alias freeair --ks-pass env:FREEAIR_KS_PASS --key-pass env:FREEAIR_KS_PASS --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --out $final (Join-Path $out 'aligned.apk') 2>&1
}
if ($LASTEXITCODE -ne 0) { throw 'apksigner sign failed' }

Write-Host '[7/7] verify'
& "$bt\apksigner.bat" verify --print-certs $final 2>&1 | Select-Object -First 6
Get-Item $final | Select-Object FullName, @{n='MB';e={[math]::Round($_.Length/1MB,2)}} | Format-List
Write-Host ("SHA256 " + (Get-FileHash -LiteralPath $final -Algorithm SHA256).Hash.ToLower())
Write-Host ("SIZE   " + (Get-Item -LiteralPath $final).Length)