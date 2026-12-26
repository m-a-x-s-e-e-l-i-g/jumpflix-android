# SPDX-License-Identifier: GPL-3.0-only
# Run from a normal Windows session after closing other Jumpflix windows.
param(
    [ValidateSet('Rust', 'Compose')][string]$Client = 'Rust',
    [ValidateRange(1,10)][int]$Runs = 1
)
$ErrorActionPreference = 'Stop'
if ($Client -eq 'Rust') {
    $file = Resolve-Path "$PSScriptRoot/target/release/jumpflix.exe"
    $title = 'JUMPFLIX Rust'
} else {
    $file = Resolve-Path "$PSScriptRoot/../desktop/build/compose/binaries/main/app/Jumpflix/Jumpflix.exe"
    $title = 'JUMPFLIX'
}
foreach ($run in 1..$Runs) {
    if (Get-Process -Name Jumpflix -ErrorAction SilentlyContinue) { throw 'Close existing Jumpflix windows first.' }
    $options = @{FilePath=$file.Path; WorkingDirectory=(Split-Path $file.Path); WindowStyle='Hidden'; PassThru=$true}
    if ($Client -eq 'Rust') { $options.ArgumentList = '--probe' }
    $watch = [Diagnostics.Stopwatch]::StartNew()
    $launcher = Start-Process @options
    $window = $null
    try {
        do {
            Start-Sleep -Milliseconds 25
            $window = Get-Process -Name Jumpflix -ErrorAction SilentlyContinue |
                Where-Object { $_.Path -eq $file.Path -and $_.MainWindowTitle -eq $title -and $_.Responding } |
                Select-Object -First 1
        } until ($window -or $watch.Elapsed.TotalSeconds -gt 20)
        if (!$window) { throw 'No responsive app window after 20 seconds.' }
        $startup = $watch.ElapsedMilliseconds
        Start-Sleep -Seconds 8
        # Include the jpackage launcher and all WebView2 descendants.
        $all = Get-CimInstance Win32_Process -Property ProcessId,ParentProcessId,PrivatePageCount,WorkingSetSize
        $ids = @($launcher.Id,$window.Id)
        do {
            $children = @($all | Where-Object { $_.ParentProcessId -in $ids -and $_.ProcessId -notin $ids })
            $ids += @($children | ForEach-Object ProcessId)
        } while ($children.Count)
        $tree = @($all | Where-Object { $_.ProcessId -in $ids })
        [pscustomobject]@{
            Client=$Client; Run=$run; WindowMs=$startup; Processes=$tree.Count
            PrivateMiB=[Math]::Round(($tree | Measure-Object PrivatePageCount -Sum).Sum / 1MB,1)
            WorkingSetMiB=[Math]::Round(($tree | Measure-Object WorkingSetSize -Sum).Sum / 1MB,1)
        }
    } finally {
        if ($window -and !$window.HasExited) { $null = $window.CloseMainWindow(); $null = $window.WaitForExit(5000) }
    }
    Start-Sleep -Seconds 2
}
