# Read the retained timeline, or add -Watch to follow it until Ctrl+C.
# Log buffers roll over independently. A chooser can draw without ever taking focus.
param([string]$Serial, [switch]$Watch)
$ErrorActionPreference = 'Stop'
$sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk") |
    Where-Object { $_ -and (Test-Path -LiteralPath "$_\platform-tools\adb.exe") } |
    Select-Object -First 1
$adb = if ($sdk) { "$sdk\platform-tools\adb.exe" } else { 'adb' }
$options = @()
if ($Serial) { $options += @('-s', $Serial) }
$options += @('logcat', '-b', 'main', '-b', 'system', '-b', 'events', '-v', 'time')
if (-not $Watch) { $options += '-d' }
$options += @('-s', 'FlyKit:V', 'ShellRecents:V', 'input_focus:I', 'input_cancel:I', 'input_interaction:I')

# Only emit known markers. Do not print app names, window lists or selected shortcuts.
# [Gesture Monitor] FlyKit receives ordinary touches too. It is not the chooser.
function Get-GestureMarker([string]$Entry) {
    switch -Regex ($Entry) {
        '^FlyKit:\s+((?:Inner c|C)orner down|Corner replay|Corner claimed|Skipped canceled Home copy|Chooser shown|Waiting for tap|Navigation dismissed chooser)$' { return "FlyKit $($Matches[1])" }
        '^FlyKit:\s+Interrupted action=(\d+)' { return "FlyKit interrupted action=$($Matches[1])" }
        '^FlyKit:\s+Selected slot=-1$' { return 'FlyKit dismissed' }
        '^FlyKit:\s+Selected slot=\d+' { return 'FlyKit selected' }
        '^ShellRecents:\s+startRecentsTransition' { return 'Recents start' }
        '^ShellRecents:.*RecentsController\.start: calling onAnimationStart' { return 'Recents animation' }
        '^ShellRecents:.*RecentsController\.finishInner: toHome=(true|false)' { return "Recents finish toHome=$($Matches[1])" }
        '^ShellRecents:.*RecentsController\.cancel' { return 'Recents cancel' }
        '^input_focus: ViewRootImpl focus=(true|false) for FlyKit$' { return "FlyKit focus=$($Matches[1])" }
        '^input_interaction: Interaction with: \[[0-9a-f]+ FlyKit,' { return 'FlyKit chooser touch' }
        '^input_cancel: \[(?:\[Gesture Monitor\] )?(swipe-up|recents_animation_input_consumer),' { return "Input cancelled: $($Matches[1])" }
    }
}

& $adb @options | ForEach-Object {
    if ($_ -match '^(\d\d-\d\d \d\d:\d\d:\d\d\.\d+)\s+\w/(\w+)\s*\(\s*\d+\)(: .*)$') {
        $time = $Matches[1]
        $marker = Get-GestureMarker ($Matches[2] + $Matches[3])
        if ($marker) { "$time  $marker" }
    }
}
if ($LASTEXITCODE -ne 0) { throw "adb logcat failed ($LASTEXITCODE)" }
