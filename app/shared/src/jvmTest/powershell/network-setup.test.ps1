# Exercise the production decision tree with no live firewall or UAC calls.
$ErrorActionPreference = 'Stop'
$source = Join-Path $PSScriptRoot '../../jvmMain/resources/synapse-network.ps1'
$env:SYNAPSE_CHECK_ENGINE = 'C:\Program Files\Synapse\app\resources\synapse-core.exe'
$mock = @{starts=0;action=$null}
function Test-Path { return $true }
function Get-NetConnectionProfile { [pscustomobject]@{NetworkCategory=$category} }
function Get-NetFirewallProfile { [pscustomobject]@{Enabled='True';AllowInboundRules=$exceptions;AllowLocalFirewallRules='True'} }
function Get-NetFirewallApplicationFilter { 'app' }
function Get-NetFirewallRule {
    if ($mock.action) { [pscustomobject]@{Enabled='True';Direction='Inbound';Profile='Private';Action=$mock.action} }
}
function Get-NetFirewallPortFilter { [pscustomobject]@{Protocol='UDP';LocalPort=$ports} }
function Get-NetFirewallAddressFilter { [pscustomobject]@{RemoteAddress='LocalSubnet'} }
function Start-Process {
    param($FilePath,$ArgumentList,$Verb,$WindowStyle,[switch]$PassThru,[switch]$Wait)
    if ($Verb -ne 'RunAs' -or $FilePath -ne "$env:SystemRoot\System32\netsh.exe" -or
        $ArgumentList -ne ('advfirewall firewall add rule name="Synapse Core - LAN pairing and sync" dir=in action=allow profile=private protocol=UDP localport=21027,9190 remoteip=localsubnet program="' + $env:SYNAPSE_CHECK_ENGINE + '" enable=yes')) {
        throw 'Unexpected firewall action'
    }
    $mock.starts++
    $mock.action = 'Allow'
    [pscustomobject]@{ExitCode=0}
}
function Assert-Access($expected, $expectedStarts) {
    $actual = & $source
    if ($actual -ne $expected -or $mock.starts -ne $expectedStarts) {
        throw "Expected $expected and $expectedStarts prompts, got $actual and $($mock.starts)"
    }
}
$env:SYNAPSE_CHECK_ACTION = 'allow'
$category='Public'
$exceptions='False'
$ports=@('9190','21027')
Assert-Access NO_PRIVATE 0
$category='Private'
Assert-Access POLICY 0
$exceptions='True'
$mock.action='Block'
Assert-Access BLOCKED 0
$mock.action=$null
$env:SYNAPSE_CHECK_ACTION = 'check'
Assert-Access MISSING 0
$env:SYNAPSE_CHECK_ACTION = 'allow'
Assert-Access ALLOWED 1
Assert-Access ALLOWED 1
$ports=@('9190')
$env:SYNAPSE_CHECK_ACTION = 'check'
Assert-Access MISSING 1
Write-Output 'Firewall scenarios passed'
