# Namespace'teki pod'larin GERCEK CPU / memory kullanimini (metrics API) limitleriyle karsilastirir
# ve esigi asanlar icin Alertmanager formatinda alarm gonderir; esigin altina inenler icin
# "resolved" gonderir (sre-hub ilgili olayi kapatir).
#
# Ne zaman gerekir: Cluster'da kullanici projeleri icin Alertmanager kapaliysa (or. Developer
# Sandbox) PrometheusRule alarmlari sre-hub'a ulasmaz. Bu script o kopruyu kurar.
# Gercek ortamda openshift/demo/alert-rules.yaml + AlertmanagerConfig yeterlidir.
#
# Kullanim:
#   .\scripts\send-resource-alerts.ps1                    # tek kontrol
#   .\scripts\send-resource-alerts.ps1 -Watch             # her 30 sn kontrol (Ctrl+C ile durur)
param(
    # Bos birakilirsa cluster'daki sre-hub Route adresi kullanilir
    [string]$BaseUrl = "",
    [double]$CpuThreshold = 0.8,
    [double]$MemoryThreshold = 0.8,
    [switch]$Watch,
    [int]$IntervalSeconds = 30
)
Set-Location (Join-Path $PSScriptRoot "..")
. (Join-Path $PSScriptRoot "common.ps1")
$oc = Get-OcPath
$token = Get-SreHubApiToken
$BaseUrl = Get-SreHubBaseUrl $BaseUrl

function ConvertTo-Cores([string]$q) {
    if (-not $q) { return $null }
    if ($q -cmatch '^(\d+(?:\.\d+)?)n$') { return [double]$Matches[1] / 1e9 }
    if ($q -cmatch '^(\d+(?:\.\d+)?)u$') { return [double]$Matches[1] / 1e6 }
    if ($q -cmatch '^(\d+(?:\.\d+)?)m$') { return [double]$Matches[1] / 1000 }
    return [double]$q
}

function ConvertTo-Bytes([string]$q) {
    if (-not $q) { return $null }
    $units = @{ Ki = 1KB; Mi = 1MB; Gi = 1GB; Ti = 1TB; k = 1e3; M = 1e6; G = 1e9; T = 1e12 }
    if ($q -cmatch '^(\d+(?:\.\d+)?)([A-Za-z]+)$') { return [double]$Matches[1] * $units[$Matches[2]] }
    return [double]$q
}

function Send-Check {
    $ns = (& $oc project -q).Trim()
    $pods = (& $oc get pods -o json | Out-String | ConvertFrom-Json).items
    $metrics = (& $oc get --raw "/apis/metrics.k8s.io/v1beta1/namespaces/$ns/pods" | Out-String | ConvertFrom-Json).items

    $now = [DateTime]::UtcNow.ToString("yyyy-MM-ddTHH:mm:ssZ")
    $alerts = @()
    $rows = @()
    foreach ($m in $metrics) {
        $pod = $pods | Where-Object { $_.metadata.name -eq $m.metadata.name } | Select-Object -First 1
        if (-not $pod) { continue }
        $app = $pod.metadata.labels.app
        foreach ($c in $m.containers) {
            $spec = $pod.spec.containers | Where-Object { $_.name -eq $c.name } | Select-Object -First 1
            $checks = @(
                @{ Name = "YuksekCPU"; Severity = "warning"; Threshold = $CpuThreshold; What = "CPU"
                   Used = ConvertTo-Cores $c.usage.cpu; Limit = ConvertTo-Cores $spec.resources.limits.cpu },
                @{ Name = "YuksekMemory"; Severity = "critical"; Threshold = $MemoryThreshold; What = "Memory"
                   Used = ConvertTo-Bytes $c.usage.memory; Limit = ConvertTo-Bytes $spec.resources.limits.memory }
            )
            foreach ($k in $checks) {
                if (-not $k.Limit) { continue }   # limiti olmayan konteyner icin oran hesaplanamaz
                $ratio = $k.Used / $k.Limit
                $firing = $ratio -gt $k.Threshold
                $pct = "{0:P0}" -f $ratio
                $rows += [pscustomobject]@{ Pod = $m.metadata.name; Kontrol = $k.What; Kullanim = $pct; Durum = $(if ($firing) { "ALARM" } else { "normal" }) }
                $alerts += @{
                    status      = $(if ($firing) { "firing" } else { "resolved" })
                    labels      = @{ alertname = $k.Name; severity = $k.Severity; namespace = $ns
                                     pod = $m.metadata.name; container = $c.name; app = $app }
                    annotations = @{ summary = "$($k.What) kullanimi limitin %$([int]($k.Threshold * 100))'ini asti"
                                     description = "$ns/$($m.metadata.name) ($($c.name)) $($k.What) limitinin $pct kadarini kullaniyor." }
                    startsAt    = $now
                    endsAt      = $(if ($firing) { "0001-01-01T00:00:00Z" } else { $now })
                    # Ayni pod+konteyner+alarm = ayni olay (tekrar gonderimde yeni olay acilmaz)
                    fingerprint = "$($k.Name)-$ns-$($m.metadata.name)-$($c.name)"
                }
            }
        }
    }

    $rows | Sort-Object Durum, Pod | Format-Table -AutoSize | Out-String | Write-Host
    if (-not $alerts) { Write-Host "Kontrol edilecek pod yok"; return }

    $body = @{ version = "4"; status = "firing"; receiver = "sre-hub-resource-bridge"; alerts = $alerts } |
        ConvertTo-Json -Depth 6
    $result = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/v1/alerts/alertmanager" `
        -Headers @{ Authorization = "Bearer $token" } -ContentType "application/json; charset=utf-8" `
        -Body ([Text.Encoding]::UTF8.GetBytes($body))
    Write-Host ("sre-hub: yeni={0} guncellenen={1} kapanan={2} yok sayilan={3}" -f `
        $result.opened, $result.updated, $result.resolved, $result.ignored)
}

do {
    Send-Check
    if ($Watch) { Start-Sleep -Seconds $IntervalSeconds }
} while ($Watch)
