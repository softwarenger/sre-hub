# OpenShift'teki n8n'e bildirim credential'larini (SRE Hub webhook token'i, Zoom, Gmail SMTP) yukler,
# Zoom adresini n8n-secret'a yazar ve SRE Hub workflow'unu yayinlar. Ayni script bilgileri yenilemek
# (or. Gmail uygulama sifresi veya Zoom token'i degistiginde) icin de kullanilir.
#
# Kullanim:
#   1. openshift\n8n\notify.secret.env.example dosyasini openshift\n8n\notify.secret.env olarak kopyalayip doldurun
#   2. .\scripts\configure-n8n-openshift.ps1
# Basarili olunca notify.secret.env SILINIR (bilgiler n8n'de sifreli ve cluster Secret'inda durur).
# Gizli degerler ekrana yazilmaz; gecici dosyalar islem sonunda silinir.
param(
    # Dosyayi silmeden birak
    [switch]$KeepFile
)
Set-Location (Join-Path $PSScriptRoot "..")
. (Join-Path $PSScriptRoot "common.ps1")
$oc = Get-OcPath

function Stop-WithError([string]$Message) {
    Write-Host "HATA: $Message" -ForegroundColor Red
    exit 1
}

# --- Bilgileri oku ---
$envFile = "openshift\n8n\notify.secret.env"
if (-not (Test-Path $envFile)) {
    Stop-WithError "$envFile bulunamadi. Ornek: Copy-Item $envFile.example $envFile ve doldurun."
}
$cfg = @{}
foreach ($line in Get-Content -Encoding UTF8 $envFile) {
    # -cmatch: buyuk/kucuk harf duyarli. Turkce Windows'ta -match "I" harfini "ı" ile eslestirip
    # ZOOM_VERIFICATION_TOKEN gibi adlari taniyamaz.
    if ($line -cmatch '^\s*([A-Z_]+)\s*=(.*)$') { $cfg[$Matches[1]] = $Matches[2].Trim().Trim('"') }
}
foreach ($key in "ZOOM_WEBHOOK_URL", "ZOOM_VERIFICATION_TOKEN", "GMAIL_ADDRESS", "GMAIL_APP_PASSWORD") {
    if (-not $cfg[$key]) { Stop-WithError "$envFile icinde $key bos" }
}
if ($cfg.ZOOM_WEBHOOK_URL -notmatch '^https://') { Stop-WithError "ZOOM_WEBHOOK_URL https:// ile baslamali" }
$appPassword = $cfg.GMAIL_APP_PASSWORD -replace '\s', ''

$webhookToken = Get-ClusterSecretValue "sre-hub-secret" "N8N_WEBHOOK_TOKEN"
if (-not $webhookToken) { Stop-WithError "sre-hub-secret icinde N8N_WEBHOOK_TOKEN yok (oc login gecerli mi?)" }

# --- Zoom adresini n8n secret'ina yaz ---
Write-Host "-> Zoom adresi n8n-secret'a yaziliyor"
Set-ClusterSecretValues "n8n-secret" @{ ZOOM_WEBHOOK_URL = $cfg.ZOOM_WEBHOOK_URL }

# --- Credential dosyasi (workflow'daki credential id'leriyle ayni) ---
$credentials = @(
    @{ id = "srehubWebhook001"; name = "SRE Hub Webhook"; type = "httpHeaderAuth"
       data = @{ name = "X-Webhook-Token"; value = $webhookToken } },
    @{ id = "srehubZoomChat01"; name = "Zoom Chat"; type = "httpHeaderAuth"
       data = @{ name = "Authorization"; value = $cfg.ZOOM_VERIFICATION_TOKEN } },
    @{ id = "srehubSmtpDev001"; name = "SRE Hub SMTP"; type = "smtp"
       data = @{ user = $cfg.GMAIL_ADDRESS; password = $appPassword; host = "smtp.gmail.com"
                 port = 465; secure = $true; disableStartTls = $false } }
)
$tmp = Join-Path $env:TEMP ("n8n-creds-" + [guid]::NewGuid() + ".json")
try {
    [IO.File]::WriteAllText($tmp, (ConvertTo-Json -InputObject $credentials -Depth 5), (New-Object Text.UTF8Encoding $false))

    $pod = & $oc get pod -l app=n8n --field-selector=status.phase=Running -o jsonpath='{.items[0].metadata.name}'
    if (-not $pod) { Stop-WithError "Calisan n8n pod'u bulunamadi" }

    Write-Host "-> Credential'lar n8n'e yukleniyor"
    # oc cp, "C:\..." yolundaki ":" isaretini pod adi sanir; goreli yol ile kopyalanir
    Push-Location (Split-Path $tmp)
    & $oc cp (Split-Path -Leaf $tmp) "${pod}:/tmp/creds.json"
    Pop-Location
    & $oc exec $pod -- n8n import:credentials --input=/tmp/creds.json 2>&1 | Select-String "Successfully|rror"
    $importExit = $LASTEXITCODE
    & $oc exec $pod -- rm -f /tmp/creds.json
    if ($importExit -ne 0) { Stop-WithError "Credential'lar yuklenemedi" }

    Write-Host "-> Workflow yayinlaniyor"
    & $oc exec $pod -- n8n publish:workflow --id=srehubIncidentWf 2>&1 | Select-String "Publishing|rror"
} finally {
    Remove-Item $tmp -Force -ErrorAction SilentlyContinue
}

# Yeni Zoom adresi (env) ve aktif workflow'un webhook'u yeniden baslatinca devreye girer
Write-Host "-> n8n yeniden baslatiliyor"
& $oc rollout restart deployment/n8n | Out-Null
& $oc rollout status deployment/n8n --timeout=300s
if ($LASTEXITCODE -ne 0) { Stop-WithError "n8n yeniden baslamadi" }

if (-not $KeepFile) {
    Remove-Item $envFile -Force
    Write-Host "-> $envFile silindi (bilgiler n8n'de ve cluster'da)"
}
Write-Host "Tamam: n8n bildirimlere hazir." -ForegroundColor Green
