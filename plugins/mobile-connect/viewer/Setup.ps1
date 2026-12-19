$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { throw "Node.js 22 or later required." }
if (Test-Path config.json) {
  $answer = Read-Host "Configuration exists. Reset password? (y/N)"
  if ($answer -notin @('y', 'j')) { exit 0 }
}
$secure = Read-Host "New app password (min. 12 characters, not your Eagle password)" -AsSecureString
$ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
  $env:EAGLE_MOBILE_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr)
  & node setup.mjs
  if ($LASTEXITCODE -ne 0) { throw "Setup failed." }
} finally {
  Remove-Item Env:EAGLE_MOBILE_PASSWORD -ErrorAction SilentlyContinue
  [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr)
}
