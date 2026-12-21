[CmdletBinding()]
param(
    [string]$MySqlHome = 'D:\BaiduNetdiskDownload\mysql\01MySQL\mysql-8.0.31-winx64',
    [string]$RedisHome = 'D:\BaiduNetdiskDownload\ruoyi_envir',
    [string]$Java = '',
    [int]$TimeoutSeconds = 120,
    [switch]$BuildBackend
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$app = Join-Path $root 'RuoYi-Vue-master'
$logs = Join-Path $root 'logs\local-start'
New-Item -ItemType Directory -Path $logs -Force | Out-Null

function Test-Port([int]$Port) {
    $client = New-Object System.Net.Sockets.TcpClient
    try { $client.Connect('127.0.0.1', $Port); return $true } catch { return $false } finally { $client.Dispose() }
}
function Wait-For([scriptblock]$Check, [string]$Name, [int]$Seconds) {
    $deadline = (Get-Date).AddSeconds($Seconds)
    do { if (& $Check) { return }; Start-Sleep -Seconds 2 } while ((Get-Date) -lt $deadline)
    throw "$Name did not become ready within $Seconds seconds. Check logs in $logs."
}
function Test-Http([string]$Url) {
    try { $r = Invoke-WebRequest -Uri $Url -UseBasicParsing -TimeoutSec 3; return ($r.StatusCode -eq 200) } catch { return $false }
}
function Launch([string]$Exe, [string[]]$Arguments, [string]$WorkingDirectory, [string]$Name) {
    if (-not (Test-Path -LiteralPath $Exe -PathType Leaf)) { throw "Missing executable: $Exe" }
    Start-Process -FilePath $Exe -ArgumentList $Arguments -WorkingDirectory $WorkingDirectory -WindowStyle Hidden -RedirectStandardOutput (Join-Path $logs "$Name.out.log") -RedirectStandardError (Join-Path $logs "$Name.err.log") | Out-Null
}

function Stop-ProjectBackend {
    if (!(Test-Port 8080)) { return }
    $listeners = @(Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue |
        Where-Object { $_.LocalAddress -in '127.0.0.1', '0.0.0.0', '::' } |
        Select-Object -ExpandProperty OwningProcess -Unique)
    $projectPath = [regex]::Escape($app)
    $jarArgument = '\s-jar\s+"?' + $projectPath + '\\target\\[^"]*ruoyi-admin\.jar(?:"|\s|$)'
    if ($listeners.Count -ne 1) { throw 'Could not identify the local backend on port 8080.' }
    $backendProcess = Get-CimInstance Win32_Process -Filter "ProcessId = $($listeners[0])"
    if ($backendProcess.Name -ne 'java.exe' -or $backendProcess.CommandLine -notmatch $jarArgument) {
        throw "Port 8080 belongs to another process (PID $($listeners[0])). No process was stopped."
    }
    Write-Host "Stopping the previous project backend (PID $($listeners[0]))..."
    Stop-Process -Id $listeners[0]
    Wait-For { !(Test-Port 8080) } 'Port 8080 release' 15
}

try {
    if ($BuildBackend -and !$Java) {
        $localJdk = Join-Path $env:USERPROFILE 'Documents\Codex\2026-07-17\ge\jdk-17.0.14.7-hotspot\bin\java.exe'
        if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\java.exe') -PathType Leaf)) {
            $Java = Join-Path $env:JAVA_HOME 'bin\java.exe'
        } elseif (Test-Path -LiteralPath $localJdk -PathType Leaf) {
            $Java = $localJdk
        } else {
            $Java = (Get-Command java.exe -ErrorAction Stop).Source
        }
    }
    $mysql = Join-Path $MySqlHome 'bin\mysql.exe'
    $mysqld = Join-Path $MySqlHome 'bin\mysqld.exe'
    $redis = Join-Path $RedisHome 'redis-server.exe'
    $redisCli = Join-Path $RedisHome 'redis-cli.exe'
    foreach ($file in @($mysql, $mysqld, $redis, $redisCli)) { if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing executable: $file" } }
    if (!$env:MYSQL_PASSWORD) {
        $securePassword = Read-Host 'MySQL root password' -AsSecureString
        $ptr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
        try { $env:MYSQL_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($ptr) } finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($ptr) }
    }
    if (!$env:MYSQL_PASSWORD) { throw 'A MySQL password is required.' }
    if (!(Test-Port 3306)) {
        Write-Host 'Starting MySQL...'
        Launch $mysqld @("--defaults-file=`"$(Join-Path $MySqlHome 'my.ini')`"", "--basedir=`"$MySqlHome`"", "--datadir=`"$(Join-Path $MySqlHome 'data')`"", '--console') $MySqlHome 'mysql'
        Wait-For { Test-Port 3306 } 'MySQL' $TimeoutSeconds
    } else { Write-Host 'MySQL port is already open; checking database...' }
    $oldMysqlPwd = $env:MYSQL_PWD
    try {
        $env:MYSQL_PWD = $env:MYSQL_PASSWORD
        $db = & $mysql --host=127.0.0.1 --user=root --connect-timeout=5 --batch --skip-column-names -e 'SELECT SCHEMA_NAME FROM INFORMATION_SCHEMA.SCHEMATA WHERE SCHEMA_NAME=CHAR(109,105,110,103,121,117,97,110,101,100,117,109,105,110,105,97,112,112)' 2>$null
        if ($LASTEXITCODE -ne 0 -or $db -ne 'mingyuaneduminiapp') { throw 'MySQL login or database check failed. Check the password and database.' }
        $schemaCheck = & $mysql --host=127.0.0.1 --user=root --connect-timeout=5 --batch --skip-column-names mingyuaneduminiapp -e "SELECT IF((SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='edu_course_schedule' AND column_name IN ('custom_dates','schedule_rule_id','schedule_rule_name','schedule_rule_version','lesson_hours','lesson_hours_manual'))=6 AND (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('edu_schedule_rule','edu_schedule_rule_date','edu_attendance_lesson_guest'))=3 AND (SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='edu_miniapp_password' AND column_name='password_set')=1,'ready','missing')" 2>$null
        if ($LASTEXITCODE -ne 0 -or $schemaCheck -ne 'ready') { throw 'Database schema is incomplete. Review database/migrations/20261123_schedule_rules.sql, 20261118_attendance_lesson_guests.sql and 20261130_course_lesson_hours.sql and 20261201_miniapp_password_setup_required.sql after making a backup. Startup does not apply migrations automatically.' }
    } finally { $env:MYSQL_PWD = $oldMysqlPwd }
    Write-Host 'MySQL database: ready'

    if (!(Test-Port 6379)) {
        Write-Host 'Starting Redis...'
        Launch $redis @("`"$(Join-Path $RedisHome 'redis.windows.conf')`"") $RedisHome 'redis'
        Wait-For { Test-Port 6379 } 'Redis' $TimeoutSeconds
    } else { Write-Host 'Redis port is already open; checking service...' }
    $pong = & $redisCli -h 127.0.0.1 -p 6379 ping 2>$null
    if ($LASTEXITCODE -ne 0 -or $pong -ne 'PONG') { throw 'Redis is not responding to PING on port 6379.' }
    Write-Host 'Redis: ready'

    $jarPath = $null
    if ($BuildBackend) {
        $javaHomeForBuild = Split-Path -Parent (Split-Path -Parent (Resolve-Path -LiteralPath $Java).Path)
        Write-Host 'Building backend from the current checkout...'
        # Keep the old server alive until Maven has produced a complete replacement.
        & (Join-Path $PSScriptRoot 'build_backend_local.ps1') -JavaHome $javaHomeForBuild |
            Tee-Object -Variable buildOutput
        $artifact = $buildOutput | Where-Object { $_ -like 'Verified backend artifact: *' } | Select-Object -Last 1
        if (!$artifact) { throw 'The backend build did not report an artifact.' }
        $jarPath = $artifact.Substring('Verified backend artifact: '.Length)
        if (!(Test-Path -LiteralPath $jarPath -PathType Leaf)) { throw 'The built backend JAR is missing.' }
        Stop-ProjectBackend
    }
    if (!(Test-Port 8080)) {
        if (!$Java) { $Java = (Get-Command java.exe -ErrorAction Stop).Source }
        if (!$jarPath) {
            $jar = Get-ChildItem (Join-Path $app 'target') -Filter 'ruoyi-admin.jar' -Recurse -File -ErrorAction SilentlyContinue | Where-Object { $_.Length -gt 50000000 } | Sort-Object LastWriteTime -Descending | Select-Object -First 1
            if (!$jar) { throw 'No packaged backend found. Build it using scripts\build_backend_local.ps1 first.' }
            $jarPath = $jar.FullName
        }
        Write-Host "Starting backend from $jarPath"
        Launch $Java @('-jar', "`"$jarPath`"", '--spring.profiles.active=druid,local', '--server.address=127.0.0.1') $app 'backend'
        Wait-For { Test-Http 'http://127.0.0.1:8080/captchaImage' } 'Backend' $TimeoutSeconds
    } elseif ($BuildBackend -or !(Test-Http 'http://127.0.0.1:8080/captchaImage')) {
        throw 'Port 8080 is occupied. Could not start the requested backend.'
    }
    Write-Host 'Backend: ready at http://localhost:8080/'

    if (!(Test-Port 8081)) {
        $ui = Join-Path $app 'ruoyi-ui'
        $cli = Join-Path $ui 'node_modules\@vue\cli-service\bin\vue-cli-service.js'
        if (!(Test-Path -LiteralPath $cli)) { throw 'Frontend dependencies are missing. Run npm install in RuoYi-Vue-master\ruoyi-ui.' }
        $node = (Get-Command node.exe -ErrorAction Stop).Source
        Write-Host 'Starting frontend (first compilation can take a while)...'
        Launch $node @("`"$cli`"", 'serve') $ui 'frontend'
        Wait-For { Test-Http 'http://127.0.0.1:8081/' } 'Frontend' $TimeoutSeconds
    } elseif (!(Test-Http 'http://127.0.0.1:8081/')) { throw 'Port 8081 is occupied but the frontend health check failed.' }
    Write-Host 'Frontend: ready at http://localhost:8081/'
    if ($BuildBackend) {
        Wait-For {
            try {
                $response = Invoke-WebRequest 'http://127.0.0.1:8081/dev-api/captchaImage' -UseBasicParsing -TimeoutSec 3
                return ($response.StatusCode -eq 200 -and ($response.Content | ConvertFrom-Json).code -eq 200)
            } catch { return $false }
        } 'Frontend API proxy' 20
        Write-Host 'Frontend API proxy: ready'
    }
    Write-Host "Logs: $logs"
} catch {
    Write-Error $_
    exit 1
}
