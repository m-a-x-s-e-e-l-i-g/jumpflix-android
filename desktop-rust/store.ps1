# SPDX-License-Identifier: GPL-3.0-only
# Run package.ps1 first. Both channels use the same release executable.
[CmdletBinding(DefaultParameterSetName='Store')]
param(
    [Parameter(Mandatory, ParameterSetName='Preview')][switch]$Preflight,
    [Parameter(Mandatory, ParameterSetName='Store')][string]$IdentityName,
    [Parameter(Mandatory, ParameterSetName='Store')][string]$Publisher,
    [Parameter(Mandatory, ParameterSetName='Store')][string]$PublisherDisplayName,
    [string]$MakeAppx
)
$ErrorActionPreference = 'Stop'
if ($Preflight) {
    $IdentityName = 'Jumpflix.LocalPreview'
    $Publisher = 'CN=Jumpflix Local Preview'
    $PublisherDisplayName = 'Jumpflix Local Preview'
    $channel = 'preflight'
} else {
    if ($IdentityName -notmatch '^[A-Za-z0-9.-]{3,50}$' -or $IdentityName -eq 'Jumpflix.LocalPreview' -or
        $Publisher -notmatch '^CN=\S' -or $Publisher -eq 'CN=Jumpflix Local Preview' -or
        [string]::IsNullOrWhiteSpace($PublisherDisplayName)) {
        throw 'Use the exact package identity values from Partner Center.'
    }
    $channel = 'store'
}
if (!$MakeAppx) {
    $MakeAppx = Get-ChildItem "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\makeappx.exe" |
        Sort-Object { [version]$_.Directory.Parent.Name } -Descending | Select-Object -First 1 -ExpandProperty FullName
}
if (!$MakeAppx) { throw 'Install Windows SDK or pass -MakeAppx with the path to MakeAppx.exe.' }

Add-Type -AssemblyName System.Drawing
$root = Resolve-Path "$PSScriptRoot/.."
$output = New-Item -ItemType Directory -Force "$root/build/windows-store"
$temp = New-Item -ItemType Directory "$output/$([guid]::NewGuid())"
try {
    $stage = "$temp/package"
    Expand-Archive -LiteralPath "$root/build/rust-preview5/jumpflix-rust-windows-x64.zip" -DestinationPath $stage
    $expected = 'jumpflix.exe','WebView2Loader.dll','README.md','LICENSE','BebasNeue-OFL.txt','hls-LICENSE.txt'
    if (Compare-Object $expected (Get-ChildItem -Force $stage).Name) { throw 'Unexpected portable package contents.' }
    $loader = Get-AuthenticodeSignature "$stage/WebView2Loader.dll"
    if ($loader.Status -ne 'Valid' -or $loader.SignerCertificate.Subject -notlike 'CN=Microsoft Corporation,*') {
        throw 'WebView2Loader.dll must have a valid Microsoft signature.'
    }
    $info = (Get-Item "$stage/jumpflix.exe").VersionInfo
    $version = [version]$info.ProductVersion
    if ($info.ProductName -cne 'JUMPFLIX' -or $info.OriginalFilename -cne 'jumpflix.exe' -or
        $version.Major -lt 1 -or $version.Revision -ne 0 -or $info.FileVersion -ne $info.ProductVersion -or
        "$($info.ProductMajorPart).$($info.ProductMinorPart).$($info.ProductBuildPart).$($info.ProductPrivatePart)" -ne "$version") {
        throw 'Invalid Windows version resource. Check windows.rc and rebuild.'
    }
    $assets = New-Item -ItemType Directory "$stage/Assets"
    $icon = [Drawing.Image]::FromFile("$root/app/src/main/res/drawable-nodpi/mascot_icon.png")
    try {
        foreach ($size in 44,50,150) {
            $bitmap = [Drawing.Bitmap]::new($icon, $size, $size)
            try { $bitmap.Save("$assets/Logo$size.png", [Drawing.Imaging.ImageFormat]::Png) }
            finally { $bitmap.Dispose() }
        }
    } finally { $icon.Dispose() }

    [xml]$xml = Get-Content -Raw "$PSScriptRoot/AppxManifest.xml"
    $xml.Package.Identity.SetAttribute('Name', $IdentityName)
    $xml.Package.Identity.SetAttribute('Publisher', $Publisher)
    $xml.Package.Identity.SetAttribute('Version', "$version")
    $xml.Package.Properties.PublisherDisplayName = $PublisherDisplayName
    $xml.Save("$stage/AppxManifest.xml")
    $name = "jumpflix-$channel-x64-$version.msix"
    & $MakeAppx pack /d $stage /p "$temp/$name"
    if ($LASTEXITCODE) { throw 'MSIX validation or packaging failed.' }
    & $MakeAppx unpack /p "$temp/$name" /d "$temp/check"
    if ($LASTEXITCODE) { throw 'MSIX extraction failed.' }
    foreach ($file in Get-ChildItem $stage -Recurse -File) {
        $relative = [IO.Path]::GetRelativePath($stage, $file.FullName)
        if ((Get-FileHash $file.FullName).Hash -ne (Get-FileHash "$temp/check/$relative").Hash) {
            throw "MSIX round-trip mismatch for $relative"
        }
    }
    Copy-Item -LiteralPath "$temp/$name" -Destination "$output/$name" -Force
    Get-FileHash "$output/$name"
} finally {
    if ($temp.Parent.FullName -eq $output.FullName -and !$temp.LinkType -and
        !(Get-ChildItem $temp.FullName -Recurse -Force -Attributes ReparsePoint)) {
        Remove-Item -LiteralPath $temp.FullName -Recurse -Force
    }
}
