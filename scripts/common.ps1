# Scriptlerin ortak yardimcilari. Kullanim:  . (Join-Path $PSScriptRoot "common.ps1")
#
# Gizli degerlerin tek kaynagi OpenShift Secret'laridir (sre-hub-secret, n8n-secret); yerelde dosya tutulmaz.

function Get-OcPath {
    $cmd = Get-Command oc -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $fallback = Join-Path $env:USERPROFILE "Tools\oc\oc.exe"
    if (Test-Path $fallback) { return $fallback }
    Write-Host "HATA: oc bulunamadi (PATH'e ekleyin veya $fallback konumuna koyun)" -ForegroundColor Red
    exit 1
}

# Cluster'daki Secret'tan bir degeri okur (oc login gerekir). Deger yoksa $null doner.
function Get-ClusterSecretValue([string]$Secret, [string]$Key) {
    $oc = Get-OcPath
    $b64 = & $oc get secret $Secret -o "jsonpath={.data.$Key}" 2>$null
    if ($LASTEXITCODE -ne 0 -or -not $b64) { return $null }
    return [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($b64))
}

# sre-hub API token'i: -Token parametresi > SRE_HUB_API_TOKEN ortam degiskeni > cluster Secret'i
function Get-SreHubApiToken([string]$Token) {
    if ($Token) { return $Token }
    if ($env:SRE_HUB_API_TOKEN) { return $env:SRE_HUB_API_TOKEN }
    $value = Get-ClusterSecretValue "sre-hub-secret" "SRE_HUB_API_TOKEN"
    if (-not $value) {
        Write-Host "HATA: API token okunamadi (oc login gecerli mi? sre-hub-secret var mi?)" -ForegroundColor Red
        exit 1
    }
    return $value
}

function New-RandomHex([int]$Bytes = 32) {
    $b = New-Object byte[] $Bytes
    [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
    -join ($b | ForEach-Object { $_.ToString("x2") })
}

# Secret'i olusturur ya da verilen anahtarlari gunceller (digerlerine dokunmaz).
# Degerler komut satirinda degil, hemen silinen gecici bir dosya uzerinden gecer.
function Set-ClusterSecretValues([string]$Secret, [hashtable]$Values) {
    $oc = Get-OcPath
    $data = @{}
    foreach ($k in $Values.Keys) { $data[$k] = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($Values[$k])) }
    & $oc get secret $Secret -o name 2>$null | Out-Null
    $exists = $LASTEXITCODE -eq 0
    $tmp = Join-Path $env:TEMP ("srehub-" + [guid]::NewGuid() + ".json")
    try {
        if ($exists) {
            [IO.File]::WriteAllText($tmp, (@{ data = $data } | ConvertTo-Json -Depth 4))
            & $oc patch secret $Secret --type=merge --patch-file $tmp | Out-Null
        } else {
            $manifest = @{ apiVersion = "v1"; kind = "Secret"; type = "Opaque"; data = $data
                           metadata = @{ name = $Secret } }
            [IO.File]::WriteAllText($tmp, ($manifest | ConvertTo-Json -Depth 4))
            & $oc create -f $tmp | Out-Null
        }
        if ($LASTEXITCODE -ne 0) { Write-Host "HATA: $Secret yazilamadi" -ForegroundColor Red; exit 1 }
    } finally {
        Remove-Item $tmp -Force -ErrorAction SilentlyContinue
    }
}

# sre-hub adresi: -BaseUrl parametresi > SRE_HUB_URL ortam degiskeni > cluster'daki "sre-hub" Route'u
function Get-SreHubBaseUrl([string]$BaseUrl) {
    if ($BaseUrl) { return $BaseUrl.TrimEnd('/') }
    if ($env:SRE_HUB_URL) { return $env:SRE_HUB_URL.TrimEnd('/') }
    $oc = Get-OcPath
    $routeHost = & $oc get route sre-hub -o "jsonpath={.spec.host}" 2>$null
    if ($LASTEXITCODE -ne 0 -or -not $routeHost) {
        Write-Host "HATA: sre-hub adresi bulunamadi (oc login gecerli mi? -BaseUrl ile de verebilirsiniz)" -ForegroundColor Red
        exit 1
    }
    return "https://$routeHost"
}
