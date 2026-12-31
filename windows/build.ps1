$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
Set-Location $PSScriptRoot
$zip=Join-Path $env:RUNNER_TEMP 'wireguard-nt-1.1.zip'
Invoke-WebRequest 'https://download.wireguard.com/wireguard-nt/wireguard-nt-1.1.zip' -OutFile $zip
if ((Get-FileHash $zip -Algorithm SHA256).Hash -ne 'dceb30a9bc4be48cce0f74160fc88a585a2c2627366e8f846fc6658f9038dace') {
    throw 'Unexpected WireGuardNT SDK hash'
}
Expand-Archive $zip -DestinationPath sdk -Force
$dll=Get-ChildItem sdk -Recurse -Filter wireguard.dll | Where-Object {$_.Directory.Name -eq 'amd64'} | Select-Object -First 1
if (!$dll) {throw 'Missing AMD64 component'}
Copy-Item $dll.FullName wireguard.dll
python ../tools/render_icons.py --windows
@'
1 24 "app.manifest"
101 ICON "app.ico"
wireguard.dll RCDATA "wireguard.dll"
'@ | Set-Content resources.rc -Encoding ascii
$windres=Get-Command windres.exe -ErrorAction SilentlyContinue
if (!$windres) { $env:PATH="C:\msys64\mingw64\bin;$env:PATH" }
windres.exe -i resources.rc -O coff -o resources_windows_amd64.syso
go mod download
go mod verify
go test -mod=readonly -tags load_wgnt_from_rsrc -v -timeout 40s .
go build -mod=readonly -tags load_wgnt_from_rsrc -trimpath -ldflags '-H windowsgui -s -w' -o AirLace-Windows-x64.exe .
$exe=Get-Item AirLace-Windows-x64.exe
if ($exe.Length -lt $dll.Length) {throw 'Incomplete application'}
$notices='NOTICE-Windows.txt'
Get-Content (Join-Path (go env GOROOT) 'LICENSE') | Set-Content $notices -Encoding utf8
Get-ChildItem sdk -Recurse -File | Where-Object Name -Match 'license|copying' | ForEach-Object {
  Get-Content $_.FullName | Add-Content $notices
}
go list -m -f '{{if .Dir}}{{.Dir}}{{end}}' all | ForEach-Object {
  if ($_) {
    $license=Join-Path $_ 'LICENSE'
    if(Test-Path $license){Get-Content $license | Add-Content $notices}
  }
}
