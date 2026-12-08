param([string]$DockerExe = 'docker', [switch]$VerificaScenari)
$ErrorActionPreference = 'Stop'

# Supporta Docker Desktop installato per il solo utente, anche se manca nel PATH.
if (-not (Get-Command $DockerExe -CommandType Application -ErrorAction SilentlyContinue)) {
    $candidati = @(
        "$env:LOCALAPPDATA/Programs/DockerDesktop/resources/bin/docker.exe",
        "$env:ProgramFiles/Docker/Docker/resources/bin/docker.exe"
    )
    $DockerExe = $candidati | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
    if (-not $DockerExe) { throw 'Docker non trovato. Avvia Docker Desktop o specifica -DockerExe.' }
}

function Invoke-Docker {
    & $DockerExe @args
    if ($LASTEXITCODE -ne 0) { throw "Docker ha restituito un errore ($LASTEXITCODE). Operazione interrotta." }
}

$progetto = Split-Path -Parent $PSScriptRoot
$identificativo = [Guid]::NewGuid().ToString('N')
$copiaLocale = Join-Path $progetto "target/schema-$identificativo"
$copiaContainer = "/tmp/turnogiusto-schema-$identificativo"
$cartellaBackup = Join-Path $progetto '.local-backups'
$backupLocale = Join-Path $cartellaBackup "schema-$identificativo.sql"
Push-Location $progetto
try {
    Invoke-Docker compose up -d --wait db
    New-Item -ItemType Directory -Path $copiaLocale | Out-Null
    New-Item -ItemType Directory -Path $cartellaBackup -Force | Out-Null
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'migrations') -Destination $copiaLocale -Recurse
    # Git su Windows puo' usare CRLF: normalizziamo solo la copia dello script Linux.
    $script = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'aggiorna-schema.sh')).Replace("`r`n", "`n")
    [IO.File]::WriteAllText((Join-Path $copiaLocale 'aggiorna-schema.sh'), $script, [Text.UTF8Encoding]::new($false))
    if ($VerificaScenari) {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'init') -Destination $copiaLocale -Recurse
        $verifica = [IO.File]::ReadAllText((Join-Path $PSScriptRoot 'verifica-aggiornamento.sh')).Replace("`r`n", "`n")
        [IO.File]::WriteAllText((Join-Path $copiaLocale 'verifica-aggiornamento.sh'), $verifica, [Text.UTF8Encoding]::new($false))
    }
    Invoke-Docker compose cp $copiaLocale "db:$copiaContainer"
    if ($VerificaScenari) {
        Invoke-Docker compose exec -T db sh "$copiaContainer/verifica-aggiornamento.sh"
        return
    }
    try {
        Invoke-Docker compose exec -T db sh "$copiaContainer/aggiorna-schema.sh"
    } finally {
        # Il backup rimane disponibile anche se una migrazione fallisce.
        & $DockerExe compose exec -T db test -f "$copiaContainer/backup-prima.sql"
        if ($LASTEXITCODE -eq 0) {
            Invoke-Docker compose cp "db:$copiaContainer/backup-prima.sql" $backupLocale
            Write-Host "Backup locale (non versionato, conservato anche dopo mvn clean): $backupLocale"
        }
    }
} finally {
    Pop-Location
}
