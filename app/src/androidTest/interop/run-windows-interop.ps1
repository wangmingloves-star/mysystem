# Requires the current app and androidTest APKs installed in a running Android emulator.
# Example: .\run-windows-interop.ps1 -WindowsProject 'E:\061901\记事本' -Serial emulator-5554
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$WindowsProject,
    [switch]$TrailPreview,
    [string]$Serial = 'emulator-5554',
    [string]$Adb = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
)
$ErrorActionPreference = 'Stop'
$packageName = if ($TrailPreview) { 'com.mysystem.app.preview' } else { 'com.mysystem.app' }
$project = (Resolve-Path -LiteralPath $WindowsProject).Path
$fixture = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot 'windows_peer_test.dart')).Path
$wrapper = Join-Path $project 'tool\flutter-e.ps1'
if (!(Test-Path -LiteralPath $wrapper)) { throw "找不到 Windows 工程的 Flutter 工具入口 $wrapper" }
if (!(Test-Path -LiteralPath (Join-Path $project '.dart_tool\package_config.json'))) {
    throw '请在 Windows 工程先运行 .\tool\flutter-e.ps1 pub get'
}
if ((& $Adb -s $Serial get-state) -ne 'device') { throw "模拟器 $Serial 未连接" }
if ((& $Adb -s $Serial shell getprop ro.kernel.qemu).Trim() -ne '1') { throw '此夹具使用 Android 模拟器的 10.0.2.2 主机回环映射' }
$api = [int](& $Adb -s $Serial shell getprop ro.build.version.sdk)
if ($api -ge 37) {
    & $Adb -s $Serial shell pm grant $packageName android.permission.ACCESS_LOCAL_NETWORK
    if ($LASTEXITCODE -ne 0) { throw '模拟器授予局域网权限失败' }
}
$work = Join-Path ([IO.Path]::GetTempPath()) ('native-windows-sync-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work | Out-Null
$job = Start-Job -ArgumentList $project,$wrapper,$fixture,$work -ScriptBlock {
    param($projectDir, $flutterWrapper, $testPath, $temporaryRoot)
    Set-Location -LiteralPath $projectDir
    $env:SYNC_FIXTURE_ROOT = $temporaryRoot
    & powershell -NoProfile -ExecutionPolicy Bypass -File $flutterWrapper test --no-pub --reporter expanded $testPath
    if ($LASTEXITCODE -ne 0) { throw "Windows 服务端测试失败（$LASTEXITCODE）" }
}
function Wait-ForFixtureFile([string]$name, [int]$seconds) {
    $deadline = [datetime]::UtcNow.AddSeconds($seconds)
    $file = Join-Path $work $name
    while (!(Test-Path -LiteralPath $file)) {
        if ($job.State -notin @('Running','NotStarted')) {
            Receive-Job $job
            throw 'Windows 服务端提前结束'
        }
        if ([datetime]::UtcNow -ge $deadline) { throw "等待 $name 超时" }
        Start-Sleep -Milliseconds 200
    }
    return $file
}
try {
    Wait-ForFixtureFile READY 120 | Out-Null
    New-Item -Path (Join-Path $work START) -ItemType File | Out-Null
    $offer = [IO.File]::ReadAllText((Wait-ForFixtureFile 'offer.b64' 30))
    $result = & $Adb -s $Serial shell am instrument -w -e class 'com.example.mysystem.SyncInteropTest#exchangeWithOriginalWindowsPeer' -e syncOffer $offer "$packageName.test/androidx.test.runner.AndroidJUnitRunner"
    $result
    if ($LASTEXITCODE -ne 0 -or !($result -match 'OK \(1 test\)')) { throw '原生 Android 客户端测试失败' }
    Wait-Job $job -Timeout 45 | Out-Null
    Receive-Job $job
    if ($job.State -ne 'Completed') { throw 'Windows 服务端未正常完成' }
} finally {
    Stop-Job $job
    Remove-Job $job
    # The working directory contains only this run's synthetic DB, media and expired offer.
    $target = [IO.Path]::GetFullPath($work)
    $parent = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
    if ([IO.Path]::GetDirectoryName($target) -eq $parent -and [IO.Path]::GetFileName($target) -match '^native-windows-sync-[0-9a-f]{32}$') {
        Remove-Item -LiteralPath $target -Recurse -Force
    }
}
