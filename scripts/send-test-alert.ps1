# Ornek Alertmanager alarmini OpenShift'teki sre-hub'a gonderir.
# Token sirasiyla: -Token, SRE_HUB_API_TOKEN ortam degiskeni, cluster'daki sre-hub-secret (oc login gerekir)
# Kullanim:
#   .\scripts\send-test-alert.ps1            # firing (olay acar)
#   .\scripts\send-test-alert.ps1 -Resolved  # resolved (olayi kapatir)
param(
    [switch]$Resolved,
    # Bos birakilirsa cluster'daki sre-hub Route adresi kullanilir
    [string]$BaseUrl = "",
    [string]$Token
)
. (Join-Path $PSScriptRoot "common.ps1")
$Token = Get-SreHubApiToken $Token
$BaseUrl = Get-SreHubBaseUrl $BaseUrl

$file = if ($Resolved) { "alert-resolved.json" } else { "alert-firing.json" }
$body = Get-Content -Raw -Encoding UTF8 (Join-Path $PSScriptRoot "..\examples\$file")
# Ornek dosyadaki sabit tarihleri gercekci zamanlarla degistir (baslangic: 12 dk once, bitis: simdi)
$now = [DateTime]::UtcNow
$body = $body.Replace("2026-12-01T10:00:00Z", $now.AddMinutes(-12).ToString("yyyy-MM-ddTHH:mm:ssZ")).
              Replace("2026-12-01T10:12:00Z", $now.ToString("yyyy-MM-ddTHH:mm:ssZ"))

$result = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/v1/alerts/alertmanager" `
    -Headers @{ Authorization = "Bearer $Token" } `
    -ContentType "application/json; charset=utf-8" -Body ([System.Text.Encoding]::UTF8.GetBytes($body))

Write-Host "Gonderildi ($file):" ($result | ConvertTo-Json -Compress)
Write-Host "Olaylar:"
Invoke-RestMethod -Uri "$BaseUrl/api/v1/incidents" -Headers @{ Authorization = "Bearer $Token" } |
    Format-Table id, alertName, namespace, status, acknowledgedBy, startedAt
