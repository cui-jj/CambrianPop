<#
  CambrianPop 一键构建脚本（无 Gradle）

  常用：
    .\build.ps1                    # 自动找工具链，构建出 CambrianPop.apk
    .\build.ps1 -Install           # 构建完直接 adb 安装到已连接手机
    .\build.ps1 -Version 1.11 -Build 12
    .\build.ps1 -Tools "D:\android\tools"
    .\build.ps1 -Clean             # 只清理 build/ 和旧产物

  工具链目录（默认自动在 ./tools、../tools、../../tools 中查找）：
    tools\jdk\jdk-17*\            JDK（javac / keytool / java）
    tools\sdk\build-tools\<ver>\  aapt2 / zipalign / lib\d8.jar / lib\apksigner.jar
    tools\sdk\platforms\android-<n>\android.jar
    tools\debug.keystore          首次构建自动生成
#>
param(
    [string]$Proj    = $PSScriptRoot,
    [string]$Tools   = "",
    [string]$Version = "1.10",
    [int]$Build     = 11,
    [string]$OutName = "CambrianPop.apk",
    [string]$Adb     = "",
    [switch]$Install,
    [switch]$Clean
)

$ErrorActionPreference = "Stop"
$sw = [Diagnostics.Stopwatch]::StartNew()

function Step([string]$name) { Write-Host ("== {0,-14} {1}" -f $name, "") -NoNewline; Write-Host "…" }
function Fail([string]$msg) { Write-Host ""; throw "构建失败：$msg" }
function Latest([string]$path, [string]$filter) {
    if (-not (Test-Path -LiteralPath $path)) { return $null }
    Get-ChildItem -LiteralPath $path -Directory | Where-Object { $_.Name -like $filter } |
        Sort-Object { try { [version]($_.Name -replace '^[^0-9]*', '') } catch { [version]'0.0' } } |
        Select-Object -Last 1
}

# ---------- 定位工具链 ----------
if (-not $Tools) {
    foreach ($p in @($Proj, (Split-Path $Proj -Parent), (Split-Path (Split-Path $Proj -Parent) -Parent))) {
        if (-not $p) { continue }
        $c = Join-Path $p "tools"
        if ((Test-Path (Join-Path $c "jdk")) -and (Test-Path (Join-Path $c "sdk"))) { $Tools = $c; break }
    }
    if (-not $Tools -and $env:CBPOP_TOOLS) { $Tools = $env:CBPOP_TOOLS }
}
if (-not $Tools) { Fail "找不到工具链目录。请用 -Tools 指定，或把 tools\ 放到仓库同级。" }

$jdkDir = Latest (Join-Path $Tools "jdk") "jdk*"
if (-not $jdkDir) { Fail "缺少 JDK：$Tools\jdk\jdk-17" }
$btDir = Latest (Join-Path $Tools "sdk\build-tools") "*"
if (-not $btDir) { Fail "缺少 build-tools：$Tools\sdk\build-tools" }
$platDir = Latest (Join-Path $Tools "sdk\platforms") "android-*"
if (-not $platDir -or -not (Test-Path (Join-Path $platDir.FullName "android.jar"))) {
    Fail "缺少 android.jar：$Tools\sdk\platforms\android-<n>"
}

$jdk = $jdkDir.FullName
$bt = $btDir.FullName
$jar = Join-Path $platDir.FullName "android.jar"
$env:JAVA_HOME = $jdk
$env:PATH = "$jdk\bin;$env:PATH"

$bd = Join-Path $Proj "build"
$apk = Join-Path $Proj $OutName

Write-Host "工具链: JDK $(Split-Path $jdk -Leaf) / build-tools $($btDir.Name) / platform $($platDir.Name)"
Write-Host "输出: $apk  (v$Version / code $Build)"

if (Test-Path -LiteralPath $bd) { Remove-Item -LiteralPath $bd -Recurse -Force }
if (Test-Path -LiteralPath $apk) { Remove-Item -LiteralPath $apk -Force }
if ($Clean) { Write-Host "已清理。"; return }
New-Item -ItemType Directory -Force -Path "$bd\gen", "$bd\classes", "$bd\dex", "$bd\xstub" | Out-Null

function Run([string]$exe, [string[]]$argv) {
    & $exe @argv
    if ($LASTEXITCODE -ne 0) { Fail "$(Split-Path $exe -Leaf) 返回 $LASTEXITCODE" }
}

# 编译源代码里带 package 的文件时，javac 需要按包路径找到它们；
# 本项目把 .java 全部平铺在目录里，因此统一显式传文件清单。
# 这比标准 Maven/Gradle 布局少了两层空目录，读代码/审查 diff 更直观。
try {
    Step "aapt2 res"
    Run "$bt\aapt2.exe" @("compile", "--dir", (Join-Path $Proj "res"), "-o", "$bd\res.zip")

    Step "aapt2 link"
    $linkArgs = @("link", "-o", "$bd\base.apk", "-I", $jar,
        "--manifest", (Join-Path $Proj "AndroidManifest.xml"),
        "--min-sdk-version", "26", "--target-sdk-version", "28",
        "--version-code", "$Build", "--version-name", "$Version",
        "--java", "$bd\gen", "--auto-add-overlay")
    if (Test-Path (Join-Path $Proj "assets")) { $linkArgs += @("-A", (Join-Path $Proj "assets")) }
    $linkArgs += "$bd\res.zip"
    Run "$bt\aapt2.exe" $linkArgs

    Step "javac xstub"
    $xs = @(Get-ChildItem (Join-Path $Proj "xstub") -Recurse -Filter *.java | ForEach-Object { $_.FullName })
    if ($xs.Count -gt 0) {
        [IO.File]::WriteAllLines("$bd\xstub.txt", $xs, (New-Object Text.ASCIIEncoding))
        & "$jdk\bin\javac.exe" "-J-Duser.language=en" -encoding UTF-8 -source 8 -target 8 `
            -bootclasspath $jar -nowarn -d "$bd\xstub" "@$bd\xstub.txt" 2>&1 |
            Where-Object { $_ -notmatch 'bootstrap class path|source value 8|target value 8|deprecat' }
        if ($LASTEXITCODE -ne 0) { Fail "xstub 编译失败" }
    }

    Step "javac"
    $srcs = @(Get-ChildItem (Join-Path $Proj "src") -Recurse -Filter *.java | ForEach-Object { $_.FullName })
    $srcs += @(Get-ChildItem "$bd\gen" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
    [IO.File]::WriteAllLines("$bd\sources.txt", $srcs, (New-Object Text.ASCIIEncoding))
    & "$jdk\bin\javac.exe" "-J-Duser.language=en" -encoding UTF-8 -source 8 -target 8 -nowarn `
        -bootclasspath "$jar;$bt\core-lambda-stubs.jar" -cp "$bd\xstub" -d "$bd\classes" "@$bd\sources.txt" 2>&1 |
        Where-Object { $_ -notmatch 'bootstrap class path|source value 8|target value 8|deprecat' }
    if ($LASTEXITCODE -ne 0) { Fail "javac 编译失败" }

    Step "d8"
    $cls = @(Get-ChildItem "$bd\classes" -Recurse -Filter *.class |
        Where-Object { $_.FullName -notmatch '\\de\\robv\\' } | ForEach-Object { $_.FullName })
    Run "$jdk\bin\java.exe" (@("-cp", "$bt\lib\d8.jar", "com.android.tools.r8.D8",
        "--release", "--lib", $jar, "--min-api", "26", "--output", "$bd\dex") + $cls)

    Step "pack dex"
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $z = [IO.Compression.ZipFile]::Open("$bd\base.apk", 'Update')
    try {
        $old = $z.GetEntry("classes.dex"); if ($old) { $old.Delete() }
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z, "$bd\dex\classes.dex", "classes.dex") | Out-Null
    } finally { $z.Dispose() }

    Step "zipalign"
    Run "$bt\zipalign.exe" @("-f", "4", "$bd\base.apk", "$bd\aligned.apk")

    $ks = Join-Path $Tools "debug.keystore"
    if (-not (Test-Path -LiteralPath $ks)) {
        Step "keytool"
        Run "$jdk\bin\keytool.exe" @("-genkeypair", "-keystore", $ks, "-alias", "key",
            "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000",
            "-storepass", "android", "-keypass", "android",
            "-dname", "CN=CambrianPop, OU=Dev, O=Local, C=CN")
    }

    Step "apksigner"
    Run "$jdk\bin\java.exe" @("-jar", "$bt\lib\apksigner.jar", "sign",
        "--ks", $ks, "--ks-pass", "pass:android", "--key-pass", "pass:android",
        "--out", $apk, "$bd\aligned.apk")
} catch {
    Write-Host $_.Exception.Message
    exit 1
}

$size = [math]::Round((Get-Item -LiteralPath $apk).Length / 1KB, 1)
Write-Host ''
Write-Host ("完成：{0}  {1} KB  用时 {2:N1}s" -f $OutName, $size, $sw.Elapsed.TotalSeconds)

# ---------- 可选：直接装机 ----------
if ($Install) {
    if (-not $Adb) {
        foreach ($c in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT)) {
            if ($c -and (Test-Path "$c\platform-tools\adb.exe")) { $Adb = "$c\platform-tools\adb.exe"; break }
        }
        if (-not $Adb) {
            $cmd = Get-Command adb -ErrorAction SilentlyContinue
            if ($cmd) { $Adb = $cmd.Source }
        }
    }
    if (-not $Adb) { Write-Host "未找到 adb，跳过安装（可用 -Adb 指定路径）"; exit 0 }

    Step "adb install"
    & $Adb install -r $apk
    if ($LASTEXITCODE -ne 0) { Write-Host "安装失败"; exit 1 }
    # MIUI 覆盖安装会把悬浮窗权限重置成 ignore，顺手补回来
    & $Adb shell "appops set com.doubao.cambrian SYSTEM_ALERT_WINDOW allow" 2>$null
    Write-Host "已安装，并已把悬浮窗权限设置为 allow（失败可忽略，非 MIUI 无此问题）"
}
