# Copyright (c) 2026 Multimedia Entertainment Hub LLC
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# Installs and configures the eTimetable server on Windows, without Docker,
# from the unpacked release zip. Asks for what it needs; every answer can also
# be given as a parameter, and -Yes takes the defaults for the rest. Run it
# again to change the settings: the old settings file is kept beside the new
# one. From an administrator prompt, in the unpacked folder:
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File bin\install.ps1
#
# Get-Help bin\install.ps1 -Detailed lists the parameters.

<#
.SYNOPSIS
Installs the eTimetable server on Windows.

.PARAMETER Dir
Where to install. Default: C:\eTimetable.
.PARAMETER Address
The address students and the apps use, for example https://etimetable.faima.upb.ro. No path.
.PARAMETER Port
The port the server listens on. Default: 8080.
.PARAMETER BehindProxy
yes or no: an HTTPS reverse proxy (IIS, Caddy) forwards the requests. Default: yes for an https address.
.PARAMETER ListenHost
The address to listen on. Default: 127.0.0.1 behind a proxy, 0.0.0.0 otherwise.
.PARAMETER Database
local: create the database in the PostgreSQL on this machine. existing: use one that exists. Default: local.
.PARAMETER DbUrl
With -Database existing, for example jdbc:postgresql://db.upb.ro:5432/etimetable.
.PARAMETER DbName
Default: etimetable.
.PARAMETER DbUser
Default: etimetable.
.PARAMETER DbPassword
Default with -Database local: a new random password.
.PARAMETER PostgresPassword
With -Database local: the password of the PostgreSQL superuser postgres. Default: the PGPASSWORD variable.
.PARAMETER Psql
With -Database local: path to psql.exe. Default: found on the PATH, in PGBIN or under C:\Program Files\PostgreSQL.
.PARAMETER JavaHome
The Java 21 the server runs on. Default: JAVA_HOME, or the java on the PATH.
.PARAMETER AdminEmail
The first dashboard account. Its password is made here and shown once at the end.
.PARAMETER AndroidUrl
Where the public page sends students for the Android app; empty shows "coming soon".
.PARAMETER IosUrl
The same for iOS.
.PARAMETER FcmKey
A Firebase service account key file (JSON) for push notifications; none turns push off.
.PARAMETER Service
task: a scheduled task that starts the server with Windows, as SYSTEM, built into Windows.
winsw: a Windows service through WinSW; give its exe with -WinSW. none: start it now only.
Default: winsw if -WinSW is given, otherwise task.
.PARAMETER WinSW
Path to WinSW's exe (https://github.com/winsw/winsw), for -Service winsw.
.PARAMETER Updates
auto: check every hour for a release MEH has published and update to it (bin\update.ps1,
scheduled task "eTimetable update"). off: update by hand. Default: auto.
.PARAMETER Upgrade
Put this release in place of the install in -Dir, keeping its settings, and put the old files
back if it does not answer. bin\update.ps1 runs this; nothing is asked.
.PARAMETER Yes
Do not ask; use the parameters and the defaults.
.PARAMETER DryRun
Show what would be done, change nothing.
#>
[CmdletBinding()]
param(
	[string]$Dir = "",
	[string]$Address = "",
	[int]$Port = 8080,
	[string]$BehindProxy = "",
	[string]$ListenHost = "",
	[string]$Database = "",
	[string]$DbUrl = "",
	[string]$DbName = "etimetable",
	[string]$DbUser = "etimetable",
	[string]$DbPassword = "",
	[string]$PostgresPassword = "",
	[string]$Psql = "",
	[string]$JavaHome = "",
	[string]$AdminEmail = "",
	[string]$AndroidUrl = "",
	[string]$IosUrl = "",
	[string]$FcmKey = "",
	[string]$Service = "",
	[string]$WinSW = "",
	[string]$Updates = "",
	[switch]$Upgrade,
	[switch]$Yes,
	[switch]$DryRun
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version 2

$Here = Split-Path -Parent $PSScriptRoot
# from the server's jar, so a renamed folder does not matter
$ReleaseVersion = Get-ChildItem (Join-Path $Here "lib\server-*.jar") -ErrorAction SilentlyContinue | Select-Object -First 1 |
	ForEach-Object { $_.BaseName -replace '^server-', '' }
if (-not $ReleaseVersion) { Write-Host "install.ps1: no lib\server-*.jar next to bin\; run it from the unpacked release zip"; exit 1 }
$Asked = $PSBoundParameters

function Say([string]$Text) { Write-Host $Text }
function Step([string]$Text) { Write-Host ""; Write-Host "== $Text" }
function Fail([string]$Text) { Write-Host "install.ps1: $Text" -ForegroundColor Red; exit 1 }

# Keeps a value given as a parameter, asks otherwise.
function Ask([string]$Name, [string]$Question, [string]$Default) {
	if ($Asked.ContainsKey($Name)) { return (Get-Variable -Name $Name -ValueOnly) }
	if ($Yes -or -not [Environment]::UserInteractive) { return $Default }
	if ($Default) { $answer = Read-Host "$Question [$Default]" } else { $answer = Read-Host $Question }
	if ($answer) { return $answer } else { return $Default }
}

function YesNo([string]$Value) {
	switch -Regex ($Value) {
		'^(y|yes|da|true|1)$' { return $true }
		'^(n|no|nu|false|0)$' { return $false }
		default { Fail "answer yes or no, not `"$Value`"" }
	}
}

function RandomSecret([int]$Bytes) {
	$buffer = New-Object byte[] $Bytes
	$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
	$rng.GetBytes($buffer)
	return -join ($buffer | ForEach-Object { $_.ToString("x2") })
}

function IsAdministrator {
	$identity = [Security.Principal.WindowsIdentity]::GetCurrent()
	return (New-Object Security.Principal.WindowsPrincipal $identity).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}

# The settings are written in single quotes, so they must not contain one.
function CheckValue([string]$Name, [string]$Value) {
	if ($Value -match "['`r`n]") { Fail "$Name must not contain a quote or a line break" }
}

# Runs a native command and stops on a non-zero exit code.
function Native([string]$What, [scriptblock]$Command) {
	if ($DryRun) { Say "  would run: $What"; return }
	& $Command
	if ($LASTEXITCODE -ne 0) { Fail "$What failed (exit code $LASTEXITCODE)" }
}

# UTF-8 without a byte order mark, which Windows PowerShell 5.1 cannot write otherwise
function WriteText([string]$Path, [string[]]$Lines) {
	[IO.File]::WriteAllLines($Path, $Lines, (New-Object Text.UTF8Encoding $false))
}

## Starting and stopping, for an install and for -Upgrade

function ServerProcesses {
	$libDir = (Join-Path $Dir "lib\").ToLowerInvariant()
	return @(Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" |
			Where-Object { $_.CommandLine -and $_.CommandLine.ToLowerInvariant().Contains($libDir) })
}

# new jars under a running server can crash it
function StopServer {
	$task = Get-ScheduledTask -TaskName "eTimetable" -ErrorAction SilentlyContinue
	$svc = Get-Service -Name "etimetable" -ErrorAction SilentlyContinue
	if ($DryRun) {
		if ($task -or $svc) { Say "  would stop the running server" }
		return
	}
	if ($task) { Stop-ScheduledTask -TaskName "eTimetable" }
	if ($svc -and $svc.Status -ne "Stopped") { Stop-Service -Name "etimetable" }
	# @() because a function returns nothing, not an empty list, when no server runs
	$running = @(ServerProcesses)
	# one may exit between the listing and the stop (Stop-ScheduledTask above ends it); that is fine
	foreach ($p in $running) { Stop-Process -Id $p.ProcessId -Force -ErrorAction SilentlyContinue }
	if ($task -or $svc -or $running.Count -gt 0) { Say "  stopped the running server"; Start-Sleep 3 }
}

function StartServer([string]$How) {
	if ($DryRun) { return }
	switch ($How) {
		"task" { Start-ScheduledTask -TaskName "eTimetable" }
		"winsw" { Start-Service -Name "etimetable" }
		default {
			Start-Process -FilePath "cmd.exe" -ArgumentList "/c `"`"$serviceBat`" >> `"$logs\server.log`" 2>&1`"" -WorkingDirectory $Dir -WindowStyle Hidden
		}
	}
}

# bin\service.bat starts the server with the Java found, whoever runs it
function WriteServiceBat {
	if ($DryRun) { return }
	New-Item -ItemType Directory -Force -Path $logs | Out-Null
	WriteText $serviceBat @(
		"@echo off",
		"rem Written by bin\install.ps1: the server with the Java it found.",
		"set `"JAVA_HOME=$JavaHome`"",
		"call `"%~dp0server.bat`" %*"
	)
}

# Waits up to 3 minutes for the server to answer, as $Want if given.
function HealthOk([string]$Want) {
	$target = if ($ListenHost -eq "0.0.0.0") { "127.0.0.1" } else { $ListenHost }
	$url = "http://${target}:$Port/api/v1/health"
	if ($DryRun) { Say "  would wait for $url"; return $true }
	foreach ($i in 1..90) {
		try {
			$health = Invoke-RestMethod -UseBasicParsing -TimeoutSec 5 $url
			if ($health.status -eq "ok" -and (-not $Want -or $health.version -eq $Want)) {
				Say "  $url answers$(if ($Want) { " as $Want" })"
				return $true
			}
		} catch {
			# not listening yet
		}
		Start-Sleep 2
		if ($i % 10 -eq 0) { Say "  still starting..." }
		# a server that already stopped will not answer: no need to wait the 3 minutes
		if ($i -ge 8 -and @(ServerProcesses).Count -eq 0) { Say "  the server stopped; see the logs in $logs"; return $false }
	}
	return $false
}

function WaitForHealth([string]$Want) {
	if (-not (HealthOk $Want)) { Fail "the server did not answer on port $Port within 3 minutes; see the logs in $logs" }
}

function RegisterUpdates {
	Step "Updates"
	if ($Updates -eq "off") { Say "  automatic updates off: bin\update.ps1 updates by hand"; return }
	if ($DryRun) { Say "  would register the scheduled task `"eTimetable update`", every hour"; return }
	if (-not (IsAdministrator)) { Say "  not an administrator, so no automatic updates: run bin\update.ps1 by hand"; return }
	$script = Join-Path $Dir "bin\update.ps1"
	$action = New-ScheduledTaskAction -Execute "cmd.exe" -WorkingDirectory $Dir `
		-Argument "/c `"powershell.exe -NoProfile -ExecutionPolicy Bypass -File `"$script`" -Dir `"$Dir`" >> `"$logs\update.log`" 2>&1`""
	$trigger = New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(10) -RepetitionInterval (New-TimeSpan -Hours 1) -RandomDelay (New-TimeSpan -Minutes 20)
	$principal = New-ScheduledTaskPrincipal -UserId "S-1-5-18" -LogonType ServiceAccount -RunLevel Highest
	$taskSettings = New-ScheduledTaskSettingsSet -StartWhenAvailable -ExecutionTimeLimit (New-TimeSpan -Hours 2)
	Register-ScheduledTask -TaskName "eTimetable update" -Action $action -Trigger $trigger -Principal $principal -Settings $taskSettings -Force | Out-Null
	Say "  every hour, scheduled task `"eTimetable update`"; log in $logs\update.log"
}

function Setting([string]$Name) {
	$line = Get-Content (Join-Path $Dir "conf\etimetable.env") | Where-Object { $_ -like "$Name=*" } | Select-Object -Last 1
	if (-not $line) { return "" }
	return ($line.Substring($Name.Length + 1)).Trim("'", '"')
}

if ($Upgrade) {
	if (-not $Dir) { Fail "-Upgrade needs -Dir" }
	$Dir = [IO.Path]::GetFullPath($Dir)
	if (-not (Test-Path (Join-Path $Dir "conf\etimetable.env"))) { Fail "-Upgrade needs an install in $Dir" }
	if (-not $DryRun -and -not (IsAdministrator)) { Fail "run it from an administrator prompt" }
	$Port = [int](Setting "ETT_PORT")
	if ($Port -eq 0) { $Port = 8080 }
	$ListenHost = Setting "ETT_HOST"
	if (-not $ListenHost) { $ListenHost = "0.0.0.0" }
	$serviceBat = Join-Path $Dir "bin\service.bat"
	$logs = Join-Path $Dir "logs"
	if (-not $JavaHome -and (Test-Path $serviceBat)) {
		$JavaHome = (Select-String -Path $serviceBat -Pattern 'set "JAVA_HOME=(.*)"' | Select-Object -First 1).Matches.Groups[1].Value
	}
	$how = if (Get-ScheduledTask -TaskName "eTimetable" -ErrorAction SilentlyContinue) { "task" }
	elseif (Get-Service -Name "etimetable" -ErrorAction SilentlyContinue) { "winsw" } else { "none" }
	$old = Get-ChildItem (Join-Path $Dir "lib\server-*.jar") | Select-Object -First 1 | ForEach-Object { $_.BaseName -replace '^server-', '' }

	Step "Upgrade from $old to $ReleaseVersion"
	StopServer
	# service\ stays: a WinSW service is registered to the exe in it
	$previous = Join-Path $Dir "previous"
	if (Test-Path $previous) { Remove-Item -Recurse -Force $previous }
	New-Item -ItemType Directory -Force -Path $previous | Out-Null
	foreach ($item in @("bin", "lib", "README.txt")) {
		if (Test-Path (Join-Path $Dir $item)) { Move-Item (Join-Path $Dir $item) $previous }
	}
	Copy-Item -Recurse -Force (Join-Path $Here "bin"), (Join-Path $Here "lib"), (Join-Path $Here "README.txt") $Dir
	Copy-Item -Recurse -Force (Join-Path $Here "conf\proxy\*") (Join-Path $Dir "conf\proxy")
	Copy-Item -Force (Join-Path $Here "conf\etimetable.env.example") (Join-Path $Dir "conf")
	WriteServiceBat
	StartServer $how
	if (HealthOk $ReleaseVersion) {
		Say "  $ReleaseVersion is running; the old files are in $previous"
		exit 0
	}
	Say "  $ReleaseVersion did not answer; putting $old back"
	StopServer
	foreach ($item in @("bin", "lib", "README.txt")) {
		$current = Join-Path $Dir $item
		if (Test-Path $current) { Remove-Item -Recurse -Force $current }
		if (Test-Path (Join-Path $previous $item)) { Move-Item (Join-Path $previous $item) $Dir }
	}
	StartServer $how
	if (-not (HealthOk $old)) { Say "  the old version does not answer either; see the logs in $logs" }
	exit 1
}

## The questions

Say "eTimetable $ReleaseVersion installer"

$Dir = Ask "Dir" "Install folder" "C:\eTimetable"
$Dir = [IO.Path]::GetFullPath($Dir)

$Address = (Ask "Address" "Address students will use, for example https://etimetable.faima.upb.ro (empty: decide later)" "").TrimEnd("/")
if ($Address -and $Address -notmatch '^https?://([A-Za-z0-9.-]+|\[[0-9A-Fa-f:.]+\])(:[0-9]+)?$') {
	Fail "the address must look like https://etimetable.faima.upb.ro, with no path: `"$Address`""
}
if ($Port -lt 1 -or $Port -gt 65535) { Fail "-Port must be a number from 1 to 65535" }

$defaultProxy = if ($Address -like "https://*") { "yes" } else { "no" }
$proxy = YesNo (Ask "BehindProxy" "Is there an HTTPS reverse proxy in front of it (yes/no)" $defaultProxy)
$defaultHost = if ($proxy) { "127.0.0.1" } else { "0.0.0.0" }
$ListenHost = Ask "ListenHost" "Listen on which address (127.0.0.1: only a proxy on this machine)" $defaultHost

$Database = Ask "Database" "PostgreSQL: create a database on this machine, or use one that exists (local/existing)" "local"
switch ($Database) {
	"local" {
		$DbUrl = "jdbc:postgresql://localhost:5432/$DbName"
		if (-not $PostgresPassword) { $PostgresPassword = [string]$env:PGPASSWORD }
		if (-not $PostgresPassword -and -not $Yes) {
			$secure = Read-Host "Password of the PostgreSQL user postgres" -AsSecureString
			$PostgresPassword = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure))
		}
		if (-not $PostgresPassword) { Fail "-PostgresPassword is needed to create the database" }
	}
	"existing" {
		$DbUrl = Ask "DbUrl" "JDBC address of the database, for example jdbc:postgresql://db.upb.ro:5432/etimetable" ""
		if (-not $DbUrl) { Fail "-DbUrl is needed with -Database existing" }
		$DbUser = Ask "DbUser" "Database user" "etimetable"
		$DbPassword = Ask "DbPassword" "Database password" ""
		if (-not $DbPassword) { Fail "-DbPassword is needed with -Database existing" }
	}
	default { Fail "-Database is local or existing, not `"$Database`"" }
}
if ($DbName -cnotmatch '^[a-z_][a-z0-9_]*$') { Fail "-DbName may only have lowercase letters, digits and _" }
if ($DbUser -cnotmatch '^[a-z_][a-z0-9_]*$') { Fail "-DbUser may only have lowercase letters, digits and _" }
if (-not $DbPassword) { $DbPassword = RandomSecret 18 }

$defaultService = if ($WinSW) { "winsw" } else { "task" }
$Service = Ask "Service" "Start it with Windows as a scheduled task, a WinSW service, or not (task/winsw/none)" $defaultService
if ($Service -notin @("task", "winsw", "none")) { Fail "-Service is task, winsw or none, not `"$Service`"" }
if ($Service -eq "winsw" -and -not (Test-Path -PathType Leaf $WinSW)) { Fail "-Service winsw needs -WinSW with the path to WinSW's exe" }

$AdminEmail = Ask "AdminEmail" "Email of the first dashboard administrator (empty: none, if this database already has one)" ""
$adminPassword = if ($AdminEmail) { RandomSecret 12 } else { "" }
$AndroidUrl = Ask "AndroidUrl" "Android download link for the public page (empty: coming soon)" ""
$IosUrl = Ask "IosUrl" "iOS download link for the public page (empty: coming soon)" ""
$FcmKey = Ask "FcmKey" "Firebase service account key file for push notifications (empty: push off)" ""
$fcmJson = ""
if ($FcmKey) {
	if (-not (Test-Path -PathType Leaf $FcmKey)) { Fail "cannot read the key file $FcmKey" }
	# one line; the private key inside has escaped \n, never real line breaks
	$fcmJson = (Get-Content -Raw $FcmKey) -replace "[`r`n]", ""
	if ($fcmJson -notmatch '"type"\s*:\s*"service_account"') { Fail "$FcmKey is not a Firebase service account key" }
}

$Updates = Ask "Updates" "Update automatically when MEH publishes a release (auto/off)" "auto"
if ($Updates -notin @("auto", "off")) { Fail "-Updates is auto or off, not `"$Updates`"" }

foreach ($name in @("Address", "ListenHost", "DbUrl", "DbPassword", "PostgresPassword", "AdminEmail", "AndroidUrl", "IosUrl")) {
	CheckValue $name (Get-Variable -Name $name -ValueOnly)
}
CheckValue "FcmKey" $fcmJson

if (-not $DryRun -and -not (IsAdministrator) -and $Service -ne "none") {
	Fail "run it from an administrator prompt to install a service, or use -Service none"
}

## Java

Step "Java 21"
if (-not $JavaHome) { $JavaHome = [string]$env:JAVA_HOME }
if (-not $JavaHome) {
	$java = Get-Command java.exe -ErrorAction SilentlyContinue
	if ($java) { $JavaHome = Split-Path -Parent (Split-Path -Parent $java.Source) }
}
$javaExe = Join-Path $JavaHome "bin\java.exe"
if (-not $JavaHome -or -not (Test-Path $javaExe)) {
	Fail "a JDK 21 or newer is needed (for example Eclipse Temurin 21 JDK); install it, or point -JavaHome at one"
}
# java -version writes to stderr, which "Stop" would turn into an error
$ErrorActionPreference = "Continue"
$javaVersion = & $javaExe -version 2>&1 | ForEach-Object { "$_" } | Select-Object -First 1
$ErrorActionPreference = "Stop"
if ($javaVersion -notmatch 'version "(2[1-9]|[3-9][0-9])') { Fail "Java 21 or newer is needed, found: $javaVersion in $JavaHome" }
Say "  found: $javaVersion, in $JavaHome"
# updates build from source: they need the compiler, not only the runtime
if ($Updates -eq "auto" -and -not (Test-Path (Join-Path $JavaHome "bin\javac.exe"))) {
	Say "  warning: this is a runtime without javac.exe; updates need a JDK 21"
}

## Database

Step "Database"
if ($Database -eq "local") {
	if (-not $Psql) {
		$found = Get-Command psql.exe -ErrorAction SilentlyContinue
		if ($found) { $Psql = $found.Source }
		elseif ($env:PGBIN -and (Test-Path (Join-Path $env:PGBIN "psql.exe"))) { $Psql = Join-Path $env:PGBIN "psql.exe" }
		else {
			$Psql = Get-ChildItem "C:\Program Files\PostgreSQL\*\bin\psql.exe" -ErrorAction SilentlyContinue |
				Sort-Object { [int]($_.FullName -replace '^.*PostgreSQL\\(\d+).*$', '$1') } | Select-Object -Last 1 -ExpandProperty FullName
		}
	}
	if (-not $Psql) { Fail "PostgreSQL is not installed (https://www.postgresql.org/download/windows/), or give -Psql" }
	if ($DryRun) {
		Say "  would create (or update) the role $DbUser and the database $DbName with $Psql"
	} else {
		$env:PGPASSWORD = $PostgresPassword
		$sql = { param($q) & $Psql -h localhost -U postgres -d postgres -v ON_ERROR_STOP=1 -tAc $q }
		$role = & $sql "SELECT 1 FROM pg_roles WHERE rolname = '$DbUser'"
		if ($LASTEXITCODE -ne 0) { Fail "cannot connect to PostgreSQL on localhost as postgres" }
		# the names were checked above, and the password has no quote
		if ("$role".Trim() -eq "1") { $verb = "ALTER" } else { $verb = "CREATE" }
		& $sql "$verb ROLE $DbUser LOGIN PASSWORD '$DbPassword'" | Out-Null
		if ($LASTEXITCODE -ne 0) { Fail "could not set up the role $DbUser" }
		$db = & $sql "SELECT 1 FROM pg_database WHERE datname = '$DbName'"
		if ("$db".Trim() -ne "1") {
			& $sql "CREATE DATABASE $DbName OWNER $DbUser" | Out-Null
			if ($LASTEXITCODE -ne 0) { Fail "could not create the database $DbName" }
		}
		Remove-Item Env:\PGPASSWORD
		Say "  database $DbName, owned by $DbUser, on this machine"
	}
} else {
	Say "  using $DbUrl as $DbUser"
}

## Files

Step "Files"
$svc = Get-Service -Name "etimetable" -ErrorAction SilentlyContinue
StopServer
if ($Here -ne $Dir) {
	if ($DryRun) {
		Say "  would copy bin, lib, service, conf\proxy and README.txt to $Dir"
	} else {
		# conf\etimetable.env and old copies of it stay; everything else is this release
		foreach ($folder in @("bin", "lib", "service", "conf\proxy")) {
			$target = Join-Path $Dir $folder
			New-Item -ItemType Directory -Force -Path $target | Out-Null
			Copy-Item -Recurse -Force (Join-Path $Here "$folder\*") $target
		}
		Copy-Item -Force (Join-Path $Here "README.txt") $Dir
		Copy-Item -Force (Join-Path $Here "conf\etimetable.env.example") (Join-Path $Dir "conf")
		# a reinstall over an older release must not keep its jars
		Get-ChildItem (Join-Path $Dir "lib\*.jar") | Where-Object { -not (Test-Path (Join-Path $Here "lib\$($_.Name)")) } | Remove-Item
		Say "  copied to $Dir"
	}
} else {
	Say "  installing in place, in $Dir"
}

## Settings

Step "Settings"
$settingsFile = Join-Path $Dir "conf\etimetable.env"
$proxyValue = if ($proxy) { "true" } else { "false" }
$settings = @(
	"# Written by bin\install.ps1 on $(Get-Date -Format 'yyyy-MM-dd HH:mm'). See conf\etimetable.env.example.",
	"ETT_PORT=$Port",
	"ETT_HOST='$ListenHost'",
	"ETT_DB_URL='$DbUrl'",
	"ETT_DB_USER='$DbUser'",
	"ETT_DB_PASSWORD='$DbPassword'",
	"ETT_PUBLIC_URL='$Address'",
	"ETT_BEHIND_PROXY=$proxyValue",
	"ETT_ADMIN_EMAIL='$AdminEmail'",
	"ETT_ADMIN_PASSWORD='$adminPassword'",
	"ETT_ANDROID_URL='$AndroidUrl'",
	"ETT_IOS_URL='$IosUrl'",
	"ETT_FCM_SERVICE_ACCOUNT='$fcmJson'"
)
if ($DryRun) {
	Say "  would write ${settingsFile}:"
	$settings | ForEach-Object { Say ("    " + ($_ -replace "PASSWORD='[^']*'", "PASSWORD='(hidden)'" -replace "ACCOUNT='.+'", "ACCOUNT='(the key)'")) }
} else {
	if (Test-Path $settingsFile) {
		$kept = "$settingsFile.$(Get-Date -Format 'yyyyMMdd-HHmmss')"
		Copy-Item $settingsFile $kept
		Say "  kept the old settings as $kept"
	}
	WriteText $settingsFile $settings
	if (IsAdministrator) {
		# Administrators and SYSTEM only, by SID so it works in any Windows language
		Native "icacls" { icacls $settingsFile /inheritance:r /grant:r "*S-1-5-32-544:F" "*S-1-5-18:F" | Out-Null }
		Say "  $settingsFile (Administrators and SYSTEM only)"
	} else {
		Say "  $settingsFile"
	}
}

## Start

$serviceBat = Join-Path $Dir "bin\service.bat"
$logs = Join-Path $Dir "logs"
WriteServiceBat

# the admin password is only needed until the account exists
function ForgetAdminPassword {
	if ($DryRun -or -not $adminPassword) { return }
	$lines = Get-Content $settingsFile | ForEach-Object { if ($_ -like "ETT_ADMIN_PASSWORD=*") { "ETT_ADMIN_PASSWORD=" } else { $_ } }
	WriteText $settingsFile $lines
}

Step "Start"
switch ($Service) {
	"task" {
		if ($DryRun) {
			Say "  would register the scheduled task eTimetable, at startup as SYSTEM, and start it"
		} else {
			$action = New-ScheduledTaskAction -Execute "cmd.exe" -Argument "/c `"`"$serviceBat`" >> `"$logs\server.log`" 2>&1`"" -WorkingDirectory $Dir
			$trigger = New-ScheduledTaskTrigger -AtStartup
			$principal = New-ScheduledTaskPrincipal -UserId "S-1-5-18" -LogonType ServiceAccount -RunLevel Highest
			$taskSettings = New-ScheduledTaskSettingsSet -StartWhenAvailable -RestartCount 999 -RestartInterval (New-TimeSpan -Minutes 1) -ExecutionTimeLimit ([TimeSpan]::Zero)
			Register-ScheduledTask -TaskName "eTimetable" -Action $action -Trigger $trigger -Principal $principal -Settings $taskSettings -Force | Out-Null
			Start-ScheduledTask -TaskName "eTimetable"
		}
		Say "  scheduled task eTimetable, at startup; log in $logs\server.log"
	}
	"winsw" {
		$exe = Join-Path $Dir "service\etimetable-service.exe"
		$xml = Join-Path $Dir "service\etimetable-service.xml"
		if ($DryRun) {
			Say "  would install WinSW as $exe and start the service etimetable"
		} else {
			if ($svc) { Native "WinSW uninstall" { & $exe uninstall | Out-Null } }
			Copy-Item -Force $WinSW $exe
			WriteText $xml ((Get-Content $xml) -replace '\\bin\\server\.bat', '\bin\service.bat')
			Native "WinSW install" { & $exe install | Out-Null }
			Native "WinSW start" { & $exe start | Out-Null }
		}
		Say "  Windows service etimetable, automatic; logs in $logs"
	}
	"none" {
		StartServer "none"
		Say "  no service: running in the background for now; start it again with $serviceBat"
	}
}
WaitForHealth $ReleaseVersion
ForgetAdminPassword
RegisterUpdates

Step "Done"
$base = if ($Address) { $Address } else { "http://<this machine>:$Port" }
Say "  Public page:  $base/"
Say "  Dashboard:    $base/admin"
if ($AdminEmail) {
	$shown = if ($DryRun) { "(made when it runs for real)" } else { $adminPassword }
	Say "  Sign in as $AdminEmail with the password $shown"
	Say "  It is shown only now; choose your own in Contul meu. If the database"
	Say "  already had an administrator, no account was made and it does nothing."
}
if (-not $Address) {
	Say "  No address yet: set ETT_PUBLIC_URL when the university has chosen one,"
	Say "  so the apps can follow the server if it ever moves (docs/deploy.md)."
}
if ($proxy) {
	Say "  Point the HTTPS proxy at http://127.0.0.1:$Port; examples in $Dir\conf\proxy."
}
