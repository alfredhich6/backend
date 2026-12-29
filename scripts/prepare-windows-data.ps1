param(
    [string]$DatabaseDirectory = "C:\ProgramData\AICafe\Data",
    [string]$RunAs = "$env:USERDOMAIN\$env:USERNAME"
)

$ErrorActionPreference = "Stop"
New-Item -ItemType Directory -Path $DatabaseDirectory -Force | Out-Null

# Remove inherited broad access and grant full control only to the API identity,
# local Administrators, and SYSTEM. New database/WAL files inherit these entries.
icacls $DatabaseDirectory /inheritance:r | Out-Null
icacls $DatabaseDirectory /grant:r "$($RunAs):(OI)(CI)F" "BUILTIN\Administrators:(OI)(CI)F" "NT AUTHORITY\SYSTEM:(OI)(CI)F" | Out-Null

Write-Host "SQLite data directory is ready: $DatabaseDirectory"
Write-Host "Run the API under '$RunAs' or change -RunAs to the Windows service identity."
