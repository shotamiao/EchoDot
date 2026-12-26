# Keep existing callers working. All switches produce the same Windows client.
param([switch]$Preview, [switch]$Glass, [switch]$NativeOnly)
$ErrorActionPreference = 'Stop'
& "$PSScriptRoot\..\fluent\build.ps1" -NativeOnly:$NativeOnly
