$ErrorActionPreference = 'Stop'
$engine = $env:SYNAPSE_CHECK_ENGINE
if (!(Test-Path -LiteralPath $engine -PathType Leaf) -or
    [IO.Path]::GetFileName($engine) -ne 'synapse-core.exe' -or
    $engine -notmatch '^[A-Za-z]:\\' -or $engine -match '[\x22*?\r\n]') { return 'UNKNOWN' }

function Get-SynapseAccess {
    if (!(Get-NetConnectionProfile | Where-Object NetworkCategory -eq Private)) { return 'NO_PRIVATE' }
    $policy = Get-NetFirewallProfile -Name Private -PolicyStore ActiveStore
    if ($policy.Enabled -eq 'False') { return 'DISABLED' }
    if ($policy.AllowInboundRules -eq 'False' -or $policy.AllowLocalFirewallRules -eq 'False') { return 'POLICY' }
    $rules = Get-NetFirewallApplicationFilter -PolicyStore ActiveStore -Program $engine -ErrorAction SilentlyContinue |
        Get-NetFirewallRule | Where-Object {
            $_.Enabled -eq 'True' -and $_.Direction -eq 'Inbound' -and
            ($_.Profile -eq 'Any' -or $_.Profile -match 'Private')
        }
    $allowed = @()
    foreach ($rule in $rules) {
        $ports = $rule | Get-NetFirewallPortFilter
        if ($ports.Protocol -notin 'UDP','Any',17) { continue }
        $matchesPort = $ports.LocalPort -contains 'Any' -or $ports.LocalPort -contains '9190' -or $ports.LocalPort -contains '21027'
        if (!$matchesPort) { continue }
        if ($rule.Action -eq 'Block') { return 'BLOCKED' }
        $sources = ($rule | Get-NetFirewallAddressFilter).RemoteAddress
        if ($rule.Action -eq 'Allow' -and ($sources -contains 'LocalSubnet' -or $sources -contains 'Any')) {
            $allowed += $ports.LocalPort
        }
    }
    if ($allowed -contains 'Any' -or ($allowed -contains '9190' -and $allowed -contains '21027')) { return 'ALLOWED' }
    return 'MISSING'
}

$status = Get-SynapseAccess
if ($status -ne 'MISSING' -or $env:SYNAPSE_CHECK_ACTION -ne 'allow') { return $status }

# Only the fixed netsh operation runs elevated. Never change firewall profiles.
$arguments = 'advfirewall firewall add rule name={0}Synapse Core - LAN pairing and sync{0} dir=in action=allow profile=private protocol=UDP localport=21027,9190 remoteip=localsubnet program={0}{1}{0} enable=yes' -f [char]34, $engine
try {
    $process = Start-Process -FilePath (Join-Path $env:SystemRoot 'System32\netsh.exe') -ArgumentList $arguments -Verb RunAs -WindowStyle Hidden -PassThru -Wait
    if ($process.ExitCode -ne 0) { return 'FAILED' }
} catch {
    if ($_.Exception.NativeErrorCode -eq 1223) { return 'CANCELLED' }
    return 'FAILED'
}
Get-SynapseAccess
