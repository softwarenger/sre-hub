# SRE Hub – SRE Otomasyon Merkezi

OpenShift'teki Alertmanager alarmlarını **olay (incident)** kayıtlarına dönüştürür, yaşam döngüsünü takip eder
(açıldı → üstlenildi → çözüldü) ve her değişiklikte **n8n**'i tetikler. n8n de ekibe **Zoom Team Chat** mesajı ve
**e-posta** gönderir.

```
OpenShift Alertmanager ──webhook──▶ SRE Hub (Spring Boot + PostgreSQL) ──webhook──▶ n8n ──┬──▶ Zoom Team Chat
                                                                                         └──▶ E-posta (SMTP)
```

**İş bölümü:** İş mantığı, geçmiş verisi (olay kayıtları, MTTA/MTTR) ve mesaj metinleri Java'da hazırlanır.
n8n gelen başlık ve metni kanallara iletir; alıcıları değiştirmek veya yeni bir kanal (Slack, SMS...) eklemek kod
yazmadan n8n'de yapılır.

## Özellikler

- **Olay takibi:** Alertmanager alarmı → olay kaydı (açıldı → üstlenildi → çözüldü), MTTA / MTTR.
- **Gruplanmış bildirim:** İlk olaydan sonra 20 sn beklenir; bu sürede gelen olaylar namespace başına **tek mesajda**
  toplanır (6 alarm = 1 mesaj). Süre: `NOTIFY_BATCH_WINDOW`.
- **Tek tıkla üstlen:** Mesajlarda imzalı, 7 gün geçerli **Üstlen** / **Hepsini üstlen** bağlantıları. Bağlantı onay
  sayfası açar; ad girilip onaylanınca olay üstlenilir (e-posta tarayıcıları linki açsa bile olay üstlenilmez).
- **Web paneli:** `https://<sre-hub adresi>/` – aktif olaylar (Üstlen / Kapat), MTTA/MTTR, günlük olay grafiği,
  en çok alarm üreten servisler. API token ile giriş yapılır.
- **Günlük rapor:** Her gün 09:00'da (İstanbul) Zoom'a ve e-postaya özet: yeni/çözülen olaylar, MTTA/MTTR, en
  sorunlu servisler, hâlâ açık olaylar. Zaman: `REPORT_CRON`.

## Proje yapısı

| Yol | İçerik |
|---|---|
| `src/main/java/com/srehub/alert` | Alertmanager webhook endpoint'i ve payload modeli |
| `src/main/java/com/srehub/incident` | Olay entity'si, servis (iş mantığı), REST API |
| `src/main/java/com/srehub/notify` | Bildirim gruplama, mesaj metinleri, n8n'e gönderim (tekrar denemeli) |
| `src/main/java/com/srehub/ack` | İmzalı "Üstlen" bağlantısı ve onay sayfası |
| `src/main/java/com/srehub/report` | Günlük SRE raporu |
| `src/main/resources/static` | Web paneli |
| `src/main/java/com/srehub/config` | Ayarlar ve Bearer token filtresi |
| `src/main/resources/db/migration` | Flyway veritabanı şeması |
| `n8n/` | n8n workflow'u (Zoom + e-posta) |
| `openshift/` | sre-hub için Deployment, Service, Route, ServiceMonitor, Alertmanager ayarları |
| `openshift/n8n/` | n8n için Deployment, Service, Route, PVC, ayarlar |
| `openshift/postgres/` | Hazır veritabanı yoksa: PostgreSQL 17 (`srehub` + `n8n` veritabanları) |
| `openshift/demo/` | CPU / memory alarm kuralları ve yük testi iş yükleri |
| `examples/`, `scripts/` | Örnek alarmlar, test ve kurulum scriptleri |

## API

Tüm `/api/**` istekleri `Authorization: Bearer <SRE_HUB_API_TOKEN>` başlığı ister.

| Metot | Yol | Açıklama |
|---|---|---|
| POST | `/api/v1/alerts/alertmanager` | Alertmanager webhook alıcısı |
| GET | `/api/v1/incidents?status=OPEN` | Olay listesi (son 100) |
| GET | `/api/v1/incidents/{id}` | Olay detayı |
| POST | `/api/v1/incidents/{id}/acknowledge` | Üstlen – body: `{"by":"ayse"}` |
| POST | `/api/v1/incidents/{id}/resolve` | Manuel kapat – body: `{"by":"ayse"}` |
| GET | `/api/v1/stats?days=30` | Açık olaylar, MTTA, MTTR, önem dağılımı, en çok alarm üreten servisler, günlük sayılar |
| GET | `/api/v1/reports/daily?days=1` | Günlük raporu önizle (göndermez) |
| POST | `/api/v1/reports/daily?days=1` | Günlük raporu hemen gönder |

Token gerektirmeyenler: panel (`/`), imzalı üstlenme bağlantıları (`/ack/...`), `/actuator/health`,
`/actuator/prometheus`.

n8n'e giden mesaj örneği (olay bildirimi ve günlük rapor aynı biçimde):

```json
{ "eventType": "INCIDENT_OPENED", "occurredAt": "...", "title": "🔴 6 yeni olay - shop",
  "text": "Namespace: shop\n• #12 [critical] YuksekMemory - yuk-api\n   Üstlen: https://.../ack/...",
  "namespace": "shop", "incidents": [ { "id": 12, "alertName": "...", ... } ],
  "ackAllUrl": "https://.../ack/...", "dashboardUrl": "https://.../" }
```

`eventType` değerleri: `INCIDENT_OPENED`, `INCIDENT_ACKNOWLEDGED`, `INCIDENT_RESOLVED`, `DAILY_REPORT`.
n8n'e ulaşılamazsa bildirim artan beklemeyle 4 kez denenir (~12 sn).

## Geliştirme ve test

Uygulama doğrudan OpenShift'te çalışır; bilgisayarda Docker gerekmez. İmaj, `Dockerfile` ile
**OpenShift içinde** derlenir (`oc start-build`). Base imajlar Docker Hub indirme limitine takılmamak için
`mirror.gcr.io` aynasından çekilir.

**Gereksinimler:** Java 17, Maven 3.9 (birim testleri için), `oc` CLI (kurulum ve test için)

Birim testleri (H2 bellek-içi veritabanı ile):

```powershell
mvn test
```

Kurulu sisteme örnek alarm gönderip olayı açın, ardından kapatın (API token'ı cluster'daki `sre-hub-secret`'tan
okunur; `oc login` gerekir):

```powershell
.\scripts\send-test-alert.ps1
```

```powershell
.\scripts\send-test-alert.ps1 -Resolved
```

Gerçek yük senaryosu: 3 iş yükü CPU'yu limitine kadar kullanır ve memory'nin ~%86'sını doldurur.

```powershell
oc apply -k openshift/demo/
```

```powershell
.\scripts\send-resource-alerts.ps1          # metrikleri okuyup esigi asanlar icin alarm gonderir
```

```powershell
oc delete -k openshift/demo/                # yuku kaldirir
```

> `send-resource-alerts.ps1`, kullanıcı projeleri için Alertmanager'ın kapalı olduğu cluster'larda (ör. Developer
> Sandbox) köprü görevi görür. Alertmanager açıksa `openshift/demo/alert-rules.yaml` kuralları alarmları doğrudan
> sre-hub'a iletir.

Kaynak harcamamak için sistemi durdurma / yeniden başlatma (veriler korunur):

```powershell
oc scale deployment/sre-hub deployment/n8n deployment/postgresql --replicas=0
```

```powershell
oc scale deployment/postgresql deployment/n8n deployment/sre-hub --replicas=1
```

## n8n'i gerçek Zoom ve e-posta ile kullanma

Workflow, adresleri n8n'in **ortam değişkenlerinden** okur; workflow dosyasını düzenlemeniz gerekmez:

| Değişken | Açıklama |
|---|---|
| `ZOOM_WEBHOOK_URL` | Zoom Team Chat **Incoming Webhook** uygulamasının kanal endpoint'i (kanalda `/inc connect <isim>` ile alınır) |
| `ALERT_EMAIL_FROM` | Gönderen adresi |
| `ALERT_EMAIL_TO` | Alıcılar (virgülle ayrılmış birden fazla adres olabilir) |
| `N8N_BLOCK_ENV_ACCESS_IN_NODE` | `false` olmalı (workflow'un bu değişkenleri okuyabilmesi için) |

> **Güvenlik notu:** `N8N_BLOCK_ENV_ACCESS_IN_NODE=false` iken workflow düzenleyebilen herkes n8n'in ortam
> değişkenlerini okuyabilir. Paylaşımlı bir n8n'de bunun yerine adresleri doğrudan node'lara yazmayı tercih edin.

Credential'ları en kolay şekilde script ile yükleyin: `openshift/n8n/notify.secret.env.example` dosyasını
`notify.secret.env` olarak kopyalayıp doldurun ve `.\scripts\configure-n8n-openshift.ps1` çalıştırın. Script Zoom ve
Gmail SMTP credential'larını yükler, Zoom adresini `n8n-secret`'a yazar, workflow'u yayınlar ve **bilgi dosyasını
siler**. Gmail uygulama şifresi veya Zoom token'ı değiştiğinde aynı adımlar tekrarlanır. Elle oluşturmak
isterseniz n8n arayüzünde:

| Credential | Tip | Değer |
|---|---|---|
| SRE Hub Webhook | Header Auth | Ad: `X-Webhook-Token`, Değer: sre-hub'daki `N8N_WEBHOOK_TOKEN` |
| Zoom Chat | Header Auth | Ad: `Authorization`, Değer: Zoom Incoming Webhook "Verification Token" |
| SRE Hub SMTP | SMTP | Şirket mail sunucusu (host, port, kullanıcı, şifre, TLS) |

Zoom ve e-posta node'ları birbirinden bağımsızdır; biri hata verirse diğeri yine gönderilir.
Her node hata durumunda 3 kez dener. Hataları n8n'in **Executions** sekmesinden takip edebilirsiniz.

> **Gizli değerlerin tek kaynağı OpenShift Secret'larıdır** (`sre-hub-secret`, `n8n-secret`); yerelde secret dosyası
> tutulmaz. Bir değeri görmek: `oc extract secret/sre-hub-secret --keys=SRE_HUB_API_TOKEN --to=-` (ör. panele giriş
> için). Değiştirmek: `oc set data secret/<ad> ANAHTAR=deger`, ardından ilgili deployment'ı yeniden başlatın.

## OpenShift'e kurulum

### 0. Ön hazırlık

- Proje (namespace) oluşturun (Developer Sandbox'ta size verilen hazır projeyi kullanın):

```powershell
oc new-project sre-tools
```

- Secret dosyalarını oluşturun. Token'lar, DB şifreleri ve `N8N_ENCRYPTION_KEY` rastgele üretilir:

```powershell
.\scripts\generate-secrets.ps1
```

> Script secret'ları doğrudan cluster'da oluşturur, yerelde dosya bırakmaz. `N8N_ENCRYPTION_KEY` değerini hemen bir
> **şifre kasasına** kaydedin; kaybolursa n8n'deki kayıtlı credential'lar (Zoom token, SMTP şifresi) açılamaz:
> `oc extract secret/n8n-secret --keys=N8N_ENCRYPTION_KEY --to=-`

- **PostgreSQL:** İki veritabanı gerekir: `srehub` ve `n8n`. Şirketinizdeki veritabanını kullanacaksanız
  configmap'lerdeki adresleri ve secret'lardaki kullanıcıları düzenleyin. Hazır veritabanı yoksa PostgreSQL 17'yi
  kurun (iki veritabanını da kendisi oluşturur):

```powershell
oc apply -k openshift/postgres/
```

### 1. Ortama özel ayarları yazın

Depodaki configmap'lerde yalnızca örnek değerler (`*.example.com`) vardır. Gerçek Route adresleri ve e-posta
adresleri, git'e eklenmeyen `openshift-local/` katmanında tutulur:

```powershell
Copy-Item -Recurse openshift-local.example openshift-local
notepad openshift-local\kustomization.yaml
```

Route adresleri `<ad>-<namespace>.<cluster apps domain>` biçimindedir (ör. `sre-hub-ekip.apps.cluster.example.com`).
sre-hub ve n8n'i birlikte uygulayın (sre-hub pod'u, 3. adımda imaj derlenene kadar bekler):

```powershell
oc apply -k openshift-local
oc rollout status deployment/n8n
```

### 2. n8n'i hazırlayın (şirkette hazır bir n8n varsa `openshift-local` içinden `../openshift/n8n` satırını silin)

Route adresini öğrenip tarayıcıda açın ve yönetici hesabını oluşturun:

```powershell
oc get route n8n -o jsonpath='{.spec.host}'
```

Workflow'u yükleyin:

```powershell
.\scripts\import-workflow-openshift.ps1
```

`openshift/n8n/notify.secret.env.example` dosyasını `notify.secret.env` olarak kopyalayıp Zoom ve Gmail bilgilerini
yazın, credential'ları yükleyip workflow'u yayınlayın (`N8N_WEBHOOK_TOKEN` cluster'daki `sre-hub-secret`'tan alınır):

```powershell
.\scripts\configure-n8n-openshift.ps1
```

### 3. sre-hub imajını derleyin

```powershell
oc new-build --name=sre-hub --binary --strategy=docker
oc start-build sre-hub --from-dir=. --follow
oc set image-lookup sre-hub
oc rollout restart deployment/sre-hub
```

Ayarları değiştirdikten sonra her zaman `oc apply -k openshift-local` kullanın; `oc apply -k openshift/`
gerçek adreslerin yerine örnek değerleri yazar.

Kod değiştikten sonra yeni sürüm: `oc start-build sre-hub --from-dir=. --follow` ve
`oc rollout restart deployment/sre-hub`.

### 4. Alarmları yönlendirin

İhtiyacınıza göre ikisinden birini kullanın:
- `openshift/alertmanager/alertmanager-config.yaml`: Kendi projelerinizin alarmları (user-workload)
- `openshift/alertmanager/platform-alertmanager-snippet.yaml`: Cluster/platform alarmları (cluster admin gerekir)

### OpenShift ile ilgili notlar

- Her iki uygulama da OpenShift'in varsayılan `restricted-v2` güvenlik politikasıyla (rastgele kullanıcı ID'si,
  root yok) çalışacak şekilde ayarlandı; ek izin (SCC) gerekmez. n8n bu koşullarda yerelde test edildi.
- n8n tek pod olarak çalışır (`replicas: 1`). Birden fazla pod için n8n'in "queue mode"u ve Redis gerekir.
- n8n arayüzünü sadece şirket ağına açmak için `openshift/n8n/route.yaml` içindeki `ip_whitelist` satırını kullanın.

## Yol haritası

- [x] **Aşama 1:** Alertmanager → olay kaydı → n8n → Zoom + e-posta
- [ ] **Aşama 2:** Eskalasyon (10 dk içinde üstlenilmezse nöbetçiye bildir), başarısız bildirimleri kalıcı
      kuyrukta tutup sonra tekrar deneme (outbox)
- [x] Bildirim gruplama, tek tıkla üstlenme bağlantısı, web paneli
- [x] **Aşama 3:** Günlük SRE raporu (MTTA, MTTR, en çok alarm üreten servisler) → Zoom + e-posta
- [ ] Haftalık rapor, panelde giriş (SSO) ve rol bazlı yetki
- [ ] **Aşama 4:** Onaylı otomatik iyileştirme (runbook): pod restart, scale up vb. OpenShift API üzerinden
- [ ] Jira entegrasyonu (ihtiyaç olursa tekrar eklenebilir)
