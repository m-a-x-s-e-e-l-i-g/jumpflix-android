# SPDX-License-Identifier: GPL-3.0-only
# Portable x64 Windows build. The GNU linker requires the matching WebView2 loader.
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    if ((rustc -vV) -notcontains 'host: x86_64-pc-windows-gnu') {
        throw 'Use the x86_64-pc-windows-gnu Rust toolchain for this package.'
    }
    cargo build --locked --release
    if ($LASTEXITCODE) {throw 'Build failed'}
    $meta = cargo metadata --format-version 1 --locked --filter-platform x86_64-pc-windows-gnu | ConvertFrom-Json
    if ($LASTEXITCODE) {throw 'Cargo metadata failed'}
    $manifest = ($meta.packages | Where-Object name -eq 'webview2-com-sys').manifest_path
    $loader = Join-Path (Split-Path $manifest) 'x64/WebView2Loader.dll'
    $release = Join-Path $meta.target_directory 'release'
    Copy-Item -LiteralPath $loader -Destination $release
    $out = New-Item -ItemType Directory -Force -Path ../build/rust-preview4
    $zip = Join-Path $out 'jumpflix-rust-windows-x64.zip'
    $files = @("$release/jumpflix.exe", "$release/WebView2Loader.dll", '../LICENSE',
        '../app/src/main/assets/licenses/BebasNeue-OFL.txt', 'vendor/hls-LICENSE.txt', 'README.md')
    Compress-Archive -LiteralPath $files -DestinationPath $zip -Force
    $hash = (Get-FileHash $zip -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  jumpflix-rust-windows-x64.zip" | Set-Content "$out/SHA256SUMS.txt" -Encoding ascii
    Get-Item $zip | Select-Object Name,Length
} finally {
    Pop-Location
}
