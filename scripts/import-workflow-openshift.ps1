# SRE Hub workflow'unu OpenShift'teki n8n'e yukler.
# On kosul: oc login yapilmis ve dogru projede olunmali (oc project sre-tools)
# Kullanim:  .\scripts\import-workflow-openshift.ps1 [-Namespace sre-tools]
#
# Not: Credential'lar (Zoom token, SMTP sifresi) bu script ile YUKLENMEZ; gercek gizli
# degerler oldugu icin n8n arayuzunden elle olusturulur. Ardindan workflow arayuzden aktif edilir.
param(
    [string]$Namespace = ""
)

Set-Location (Join-Path $PSScriptRoot "..")
. (Join-Path $PSScriptRoot "common.ps1")
$oc = Get-OcPath

$nsArgs = if ($Namespace) { @("-n", $Namespace) } else { @() }
# oc cp, "C:\..." yolundaki ":" isaretini pod adi sanir; goreli yol kullanilir
$workflow = "n8n/sre-hub-incident-workflow.json"

$pod = & $oc get pod @nsArgs -l app=n8n --field-selector=status.phase=Running -o jsonpath='{.items[0].metadata.name}'
if ($LASTEXITCODE -ne 0 -or -not $pod) {
    Write-Host "HATA: Calisan n8n pod'u bulunamadi (oc login ve namespace'i kontrol edin)" -ForegroundColor Red
    exit 1
}
Write-Host "-> n8n pod'u: $pod"

& $oc cp @nsArgs $workflow "${pod}:/tmp/workflow.json"
if ($LASTEXITCODE -ne 0) { Write-Host "HATA: Dosya kopyalanamadi" -ForegroundColor Red; exit 1 }

& $oc exec @nsArgs $pod -- n8n import:workflow --input=/tmp/workflow.json
if ($LASTEXITCODE -ne 0) { Write-Host "HATA: Workflow yuklenemedi" -ForegroundColor Red; exit 1 }

Write-Host ""
Write-Host "Workflow yuklendi. Simdi n8n arayuzunde:" -ForegroundColor Green
Write-Host "  1. Credentials > 'SRE Hub Webhook', 'Zoom Chat', 'SRE Hub SMTP' olusturun (README'deki tablo)"
Write-Host "  2. Workflow'u acip her node'da ilgili credential'i secin"
Write-Host "  3. Sag ustten workflow'u yayinlayin (Publish / Active)"
