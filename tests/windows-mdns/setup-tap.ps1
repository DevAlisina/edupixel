$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$log = (Resolve-Path diagnostics).Path
$msi = Join-Path $env:RUNNER_TEMP 'OpenVPN-2.7.9-I002-arm64.msi'
Invoke-WebRequest 'https://swupdate.openvpn.org/community/releases/OpenVPN-2.7.9-I002-arm64.msi' -OutFile $msi
$signature = Get-AuthenticodeSignature $msi
$signature | Format-List * | Out-File "$log/installer-signature.txt"
Get-FileHash $msi -Algorithm SHA256 | Out-File -Append "$log/installer-signature.txt"
if ($signature.Status -ne 'Valid' -or $signature.SignerCertificate.Subject -notmatch 'OpenVPN') {
    throw 'OpenVPN installer signature not valid'
}
$process = Start-Process msiexec.exe -ArgumentList "/i `"$msi`" /qn /norestart ADDLOCAL=OpenVPN,Drivers,Drivers.TAPWindows6 /L*v `"$log\msi.log`"" -Wait -PassThru
if ($process.ExitCode -ne 0) { throw "OpenVPN MSI failed: $($process.ExitCode)" }
$tapctl = Join-Path $env:ProgramFiles 'OpenVPN\bin\tapctl.exe'
if (!(Test-Path $tapctl)) { throw 'tapctl.exe not installed' }
& $tapctl create --hwid 'root\tap0901' --name 'EduPixel-TAP'
& $tapctl list | Out-File "$log/tapctl.txt"
$adapter = Get-NetAdapter -Name 'EduPixel-TAP'
$adapter | Format-List * | Out-File "$log/tap-adapter.txt"
Set-NetAdapterAdvancedProperty -Name 'EduPixel-TAP' -RegistryKeyword 'MediaStatus' -RegistryValue '1'
Set-NetIPInterface -InterfaceAlias 'EduPixel-TAP' -AddressFamily IPv4 -Dhcp Disabled
New-NetIPAddress -InterfaceAlias 'EduPixel-TAP' -IPAddress '192.0.2.10' -PrefixLength 24 | Out-Null
for ($i = 0; $i -lt 30; $i++) {
    $adapter = Get-NetAdapter -Name 'EduPixel-TAP'
    $ip = Get-NetIPAddress -InterfaceAlias 'EduPixel-TAP' -IPAddress '192.0.2.10'
    if ($adapter.Status -eq 'Up' -and $ip.AddressState -eq 'Preferred') { break }
    Start-Sleep -Seconds 1
}
$adapter | Format-List * | Out-File "$log/tap-adapter.txt"
$ip | Format-List * | Out-File "$log/tap-ip.txt"
if ($adapter.Status -ne 'Up' -or $ip.AddressState -ne 'Preferred') { throw 'TAP is not connected with preferred IPv4 address' }
