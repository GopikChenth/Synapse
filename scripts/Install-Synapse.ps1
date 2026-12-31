# Optional deployment helper. The MSI alone never changes network access.
[CmdletBinding(SupportsShouldProcess)]
param(
    [Parameter(Mandatory)][string]$Msi,
    [switch]$AllowLocalNetworkAccess
)
$ErrorActionPreference = 'Stop'
$installer = Get-Item -LiteralPath $Msi
if ($installer.Extension -ne '.msi') { throw 'Select the Synapse MSI.' }
$windowsInstaller = New-Object -ComObject WindowsInstaller.Installer
$database = $windowsInstaller.OpenDatabase($installer.FullName, 0)
function Read-MsiProperty([string]$name) {
    $view = $database.OpenView("SELECT Value FROM Property WHERE Property='$name'")
    $view.Execute()
    $view.Fetch().StringData(1)
}
if ((Read-MsiProperty ProductName) -ne 'Synapse') { throw 'Expected the Synapse MSI.' }
$product = Read-MsiProperty ProductCode
if (!$PSCmdlet.ShouldProcess($installer.FullName, 'Install Synapse')) { return }
$process = Start-Process -FilePath (Join-Path $env:SystemRoot 'System32\msiexec.exe') -ArgumentList ('/i "' + $installer.FullName + '" /norestart') -PassThru -Wait
if ($process.ExitCode -notin 0,3010) { throw "Installer exited with code $($process.ExitCode)." }
if (!$AllowLocalNetworkAccess) { return }
$folder = $windowsInstaller.ProductInfo($product, 'InstallLocation')
if (!$folder) { throw 'Open Synapse Settings to finish network setup.' }
$check = Join-Path $PSScriptRoot 'synapse-network.ps1'
if (!(Test-Path -LiteralPath $check)) {
    $check = Join-Path $PSScriptRoot '../app/shared/src/jvmMain/resources/synapse-network.ps1'
}
$previousEngine = $env:SYNAPSE_CHECK_ENGINE
$previousAction = $env:SYNAPSE_CHECK_ACTION
try {
    $env:SYNAPSE_CHECK_ENGINE = Join-Path $folder 'app\resources\synapse-core.exe'
    $env:SYNAPSE_CHECK_ACTION = 'allow'
    $result = & $check
    if ($result -ne 'ALLOWED') { Write-Warning "Network setup returned $result. Open Settings > Local network access." }
    else { Write-Output 'Local network rule confirmed.' }
} finally {
    $env:SYNAPSE_CHECK_ENGINE = $previousEngine
    $env:SYNAPSE_CHECK_ACTION = $previousAction
}
