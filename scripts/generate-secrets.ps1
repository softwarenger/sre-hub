# sre-hub-secret ve n8n-secret'i OpenShift'te olusturur; token, sifre ve sifreleme anahtarini rastgele uretir.
# Yerelde dosya birakmaz, degerleri ekrana yazmaz. Secret zaten varsa dokunmaz.
# On kosul: oc login yapilmis ve dogru projede olunmali.
#
# Kullanim:  .\scripts\generate-secrets.ps1
#
# ONEMLI: Olusturduktan sonra N8N_ENCRYPTION_KEY'i bir sifre kasasina kaydedin:
#   oc extract secret/n8n-secret --keys=N8N_ENCRYPTION_KEY --to=-
. (Join-Path $PSScriptRoot "common.ps1")
$oc = Get-OcPath

function Test-SecretExists([string]$Name) {
    & $oc get secret $Name -o name 2>$null | Out-Null
    return $LASTEXITCODE -eq 0
}

if (Test-SecretExists "sre-hub-secret") {
    Write-Host "Atlandi (zaten var): sre-hub-secret" -ForegroundColor Yellow
} else {
    Set-ClusterSecretValues "sre-hub-secret" @{
        DB_USER           = "srehub"
        DB_PASSWORD       = New-RandomHex 16
        SRE_HUB_API_TOKEN = New-RandomHex
        N8N_WEBHOOK_TOKEN = New-RandomHex
    }
    Write-Host "Olusturuldu: sre-hub-secret" -ForegroundColor Green
}

if (Test-SecretExists "n8n-secret") {
    Write-Host "Atlandi (zaten var): n8n-secret" -ForegroundColor Yellow
} else {
    Set-ClusterSecretValues "n8n-secret" @{
        N8N_ENCRYPTION_KEY     = New-RandomHex
        DB_POSTGRESDB_USER     = "n8n"
        DB_POSTGRESDB_PASSWORD = New-RandomHex 16
        # .\scripts\configure-n8n-openshift.ps1 gercek adresi yazar
        ZOOM_WEBHOOK_URL       = "https://integrations.zoom.us/chat/webhooks/incomingwebhook/CHANGE_ME"
    }
    Write-Host "Olusturuldu: n8n-secret" -ForegroundColor Green
    Write-Host ""
    Write-Host "ONEMLI: N8N_ENCRYPTION_KEY'i bir sifre kasasina kaydedin (kaybolursa n8n credential'lari acilamaz):"
    Write-Host "  oc extract secret/n8n-secret --keys=N8N_ENCRYPTION_KEY --to=-"
}
