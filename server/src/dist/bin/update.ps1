# Copyright (c) 2026 Multimedia Entertainment Hub LLC
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# Updates an eTimetable install on Windows to the newest release MEH has
# published. The installer runs it every hour (scheduled task "eTimetable
# update"). It builds the new version from source on this machine, backs up
# the database, switches through the new release's bin\install.ps1 -Upgrade,
# which puts the old version back if the new one does not answer. Every
# update, and every failed one, is in the dashboard's audit log.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File C:\eTimetable\bin\update.ps1 [-Check]

<#
.SYNOPSIS
Updates the eTimetable server to the newest release.

.PARAMETER Dir
The install to update. Default: the one this script is in.
.PARAMETER Check
Only say which version is installed and which is newest.
.PARAMETER Version
Update to this release instead of the newest; with -Force also to an older one.
.PARAMETER Source
Build from this source folder instead of downloading the release (no signature check).
.PARAMETER Repo
The GitHub repository releases come from. Default: MEH-Studios-Incorporated/UNSTPB-eTimetable.
.PARAMETER NoBackup
Do not back up the database first.
.PARAMETER Force
Update even to the same or an older version.
#>
[CmdletBinding()]
param(
	[string]$Dir = "",
	[switch]$Check,
	[string]$Version = "",
	[string]$Source = "",
	[string]$Repo = "MEH-Studios-Incorporated/UNSTPB-eTimetable",
	[switch]$NoBackup,
	[switch]$Force
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version 2
# Windows PowerShell 5.1 offers TLS 1.0 by default, which GitHub refuses
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

function Say([string]$Text) { Write-Host $Text }
function Fail([string]$Text) { Write-Host "update.ps1: $Text" -ForegroundColor Red; exit 1 }

if (-not $Dir) { $Dir = Split-Path -Parent $PSScriptRoot }
$Dir = [IO.Path]::GetFullPath($Dir)
$settingsFile = Join-Path $Dir "conf\etimetable.env"
if (-not (Test-Path $settingsFile)) { Fail "no install in $Dir (no conf\etimetable.env)" }
Set-Location $Dir

function Setting([string]$Name) {
	$line = Get-Content $settingsFile | Where-Object { $_ -like "$Name=*" } | Select-Object -Last 1
	if (-not $line) { return "" }
	return ($line.Substring($Name.Length + 1)).Trim("'", '"')
}

$installed = Get-ChildItem (Join-Path $Dir "lib\server-*.jar") | Select-Object -First 1 |
	ForEach-Object { $_.BaseName -replace '^server-', '' }
if (-not $installed) { Fail "cannot tell which version is installed in $Dir" }
$asked = [bool]$Version

function GitHub([string]$Path) {
	return Invoke-RestMethod -UseBasicParsing -Headers @{ Accept = "application/vnd.github+json" } "https://api.github.com/repos/$Repo/$Path"
}

if (-not $Version -and -not $Source) {
	$Version = (GitHub "releases/latest").tag_name -replace '^v', ''
}
if (-not $Version) { Fail "-Source needs -Version, the version to build" }
if ($Version -notmatch '^\d+\.\d+\.\d+$') { Fail "not a version: $Version" }

Say "Installed: $installed ($Dir). Newest: $Version."
if ($Check) { exit 0 }
if (-not $Force -and [version]$Version -le [version]$installed) { Say "Nothing to do."; exit 0 }
$updates = Join-Path $Dir "updates"
New-Item -ItemType Directory -Force -Path $updates | Out-Null
# a version that failed here is not tried every hour; a newer release or -Version is
if ((Test-Path (Join-Path $updates "failed-$Version")) -and -not $asked -and -not $Force) {
	Say "$Version failed here before; waiting for a newer release (or use -Version $Version)."
	exit 0
}

# held until this process ends; not inherited by the server it starts
try {
	$lock = [IO.File]::Open((Join-Path $updates ".lock"), "OpenOrCreate", "ReadWrite", "None")
} catch {
	Fail "another update is running"
}

$javaHome = ""
$serviceBat = Join-Path $Dir "bin\service.bat"
if (Test-Path $serviceBat) {
	$javaHome = (Select-String -Path $serviceBat -Pattern 'set "JAVA_HOME=(.*)"' | Select-Object -First 1).Matches.Groups[1].Value
}
if (-not $javaHome) { $javaHome = [string]$env:JAVA_HOME }

# the server words the note; only versions and build or start pass through the command line
function Failed([string]$Stage, [string]$Why) {
	New-Item -ItemType File -Force -Path (Join-Path $updates "failed-$Version") | Out-Null
	if (Test-Path $serviceBat) {
		$ErrorActionPreference = "Continue"
		& cmd.exe /c "`"$serviceBat`" --update-failed $Version $installed $Stage" *> $null
	}
	Fail "update to ${Version} failed: $Why"
}

$work = Join-Path $updates $Version
if (Test-Path $work) { Remove-Item -Recurse -Force $work }
$src = Join-Path $work "source"
New-Item -ItemType Directory -Force -Path $src | Out-Null

Say "== Source of $Version"
if ($Source) {
	& robocopy $Source $src /E /XD .git .gradle build node_modules /NFL /NDL /NJH /NJS /NP | Out-Null
	if ($LASTEXITCODE -ge 8) { Fail "could not copy $Source" }
	Say "  copied from $Source"
} else {
	# release tags are signed (AGENTS.md section 8); GitHub checks the signature
	$ref = GitHub "git/ref/tags/v$Version"
	if ($ref.object.type -ne "tag") { Fail "v$Version is not a signed tag" }
	$tag = GitHub "git/tags/$($ref.object.sha)"
	if (-not $tag.verification.verified) { Fail "GitHub does not show a verified signature on v$Version; not updating" }
	$archive = Join-Path $work "source.zip"
	Invoke-WebRequest -UseBasicParsing -OutFile $archive "https://github.com/$Repo/archive/refs/tags/v$Version.zip"
	Expand-Archive $archive -DestinationPath (Join-Path $work "unpacked")
	$top = Get-ChildItem (Join-Path $work "unpacked") -Directory | Select-Object -First 1
	Remove-Item $src
	Move-Item $top.FullName $src
	Say "  v$Version, signature verified by GitHub"
}

if (-not $NoBackup) {
	Say "== Database backup"
	$pgDump = Get-Command pg_dump.exe -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source
	if (-not $pgDump) {
		$pgDump = Get-ChildItem "C:\Program Files\PostgreSQL\*\bin\pg_dump.exe" -ErrorAction SilentlyContinue |
			Sort-Object { [int]($_.FullName -replace '^.*PostgreSQL\\(\d+).*$', '$1') } | Select-Object -Last 1 -ExpandProperty FullName
	}
	if (-not $pgDump) { Fail "pg_dump.exe is needed for the backup (or use -NoBackup)" }
	if ((Setting "ETT_DB_URL") -notmatch '^jdbc:postgresql://([^:/]+)(:(\d+))?/([^?]+)') { Fail "cannot read ETT_DB_URL" }
	$dbHost = $Matches[1]
	$dbPort = if ($Matches[3]) { $Matches[3] } else { "5432" }
	$dbName = $Matches[4]
	$backups = Join-Path $Dir "backups"
	New-Item -ItemType Directory -Force -Path $backups | Out-Null
	& icacls $backups /inheritance:r /grant:r "*S-1-5-32-544:(OI)(CI)F" "*S-1-5-18:(OI)(CI)F" | Out-Null
	$file = Join-Path $backups "etimetable-$installed-$(Get-Date -Format 'yyyyMMdd-HHmmss').dump"
	$env:PGPASSWORD = Setting "ETT_DB_PASSWORD"
	& $pgDump -Fc -h $dbHost -p $dbPort -U (Setting "ETT_DB_USER") -f $file $dbName
	$dumped = $LASTEXITCODE
	Remove-Item Env:\PGPASSWORD
	if ($dumped -ne 0) { Fail "the backup failed (pg_dump exit code $dumped)" }
	Say "  $file"
	# the newest five stay
	Get-ChildItem (Join-Path $backups "etimetable-*.dump") | Sort-Object LastWriteTime -Descending | Select-Object -Skip 5 | Remove-Item
}

Say "== Build"
if (-not $javaHome -or -not (Test-Path (Join-Path $javaHome "bin\javac.exe"))) {
	Fail "building needs a JDK 21 (javac.exe) in $(if ($javaHome) { $javaHome } else { 'JAVA_HOME' })"
}
$env:JAVA_HOME = $javaHome
Push-Location $src
& .\gradlew.bat --no-daemon -q "-PappVersion=$Version" :server:distZip
$built = $LASTEXITCODE
Pop-Location
if ($built -ne 0) { Failed "build" "the build failed" }
Expand-Archive (Join-Path $src "server\build\distributions\etimetable-server-$Version.zip") -DestinationPath $work
Say "  built etimetable-server-$Version.zip"

Say "== Switch"
$install = Join-Path $work "etimetable-server-$Version\bin\install.ps1"
& powershell.exe -NoProfile -ExecutionPolicy Bypass -File $install -Upgrade -Dir $Dir -JavaHome $javaHome
if ($LASTEXITCODE -ne 0) { Failed "start" "the new version did not answer and the old one was put back" }

$lock.Close()
Remove-Item -Recurse -Force $work
Say "Updated from $installed to $Version."
