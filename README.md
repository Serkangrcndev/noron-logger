# Nöron

![Nöron altyapı gözlemlenebilirlik platformu — temsili panel görünümü](docs/noron-readme-cover.svg)

**Nöron**, sunucu ve uygulama altyapısını tek bir yerde izlemek için geliştirilen Türkçe bir gözlemlenebilirlik platformudur. Canlı kaynak kullanımını, logları, süreçleri ve operasyonel alarmları merkezi bir panelde sunar.

## Öne çıkanlar

- CPU, bellek ve disk kullanımını zaman aralıklarına göre grafiklerle izleme
- Sunucu envanteri, süreç anlık görüntüleri ve filtrelenebilir log kayıtları
- Eşik değerlerine göre alarm üretimi, alarm yönetimi ve güvenlik denetim izi
- Yönetici ve salt okunur görüntüleyici rolleri
- İlk girişte zorunlu TOTP çok faktörlü kimlik doğrulama (MFA)
- Windows için Java Collector Agent ve görev zamanlayıcısıyla otomatik başlatma
- Docker Compose ile yerel kurulum; Caddy ile şirket ağı üzerinden HTTPS erişimi
- Yapılandırılabilir veri saklama süreleri ve PostgreSQL yedekleme araçları

## İçindekiler

- [Mimari](#mimari)
- [Hızlı başlangıç](#hızlı-başlangıç)
- [İlk kurulum ve hesap güvenliği](#ilk-kurulum-ve-hesap-güvenliği)
- [Geliştirme ortamı](#geliştirme-ortamı)
- [Yedekleme ve geri yükleme](#yedekleme-ve-geri-yükleme)
- [NEXMON kurulumundan geçiş](#nexmon-kurulumundan-geçiş)
- [Şirket ağına kurulum](#şirket-ağına-kurulum)
- [Collector Agent](#collector-agent)
- [API özeti](#api-özeti)
- [Veri saklama](#veri-saklama)
- [Güvenlik ve mevcut sınırlar](#güvenlik-ve-mevcut-sınırlar)

## Mimari

- `src/`: React 19 ve TypeScript ile geliştirilmiş web arayüzü. Vite, React Router, TanStack Query, Recharts ve Lucide kullanır.
- `backend/`: Spring Boot 4 ve Java 25 tabanlı REST API.
- `backend/src/main/resources/db/migration/`: PostgreSQL şemasını yöneten Flyway geçişleri. Hibernate şemayı yalnızca doğrular; kendiliğinden değiştirmez.
- `collector-agent/`: Sunuculardan ölçüm ve log toplayıp API’ye gönderen Java ajanı.
- `compose.yaml`: PostgreSQL, API ve web arayüzünü birlikte çalıştırır.

Panelde gösterilen tüm ölçümler ve kayıtlar `/api/v1` üzerinden alınır; arayüz örnek operasyon verisi üretmez. Veritabanı boşsa boş durum ekranları gösterilir, backend bağlantı sorunları kullanıcıya bildirilir.

## Hızlı başlangıç

Docker Desktop çalışırken proje kök dizininde şu komutu çalıştırın:

```powershell
docker compose up --build
```

Arayüzü [http://localhost:5173](http://localhost:5173) adresinden açın. API dokümantasyonu [http://localhost:5173/api/docs](http://localhost:5173/api/docs), OpenAPI belgesi ise `/api/openapi` adresindedir.

PostgreSQL yalnızca Compose iç ağında erişilebilirdir. Varsayılan `noron_local` veritabanı parolası yalnızca yerel geliştirme içindir. Servisleri başka makinelerden erişilebilir hâle getirmeden önce `.env` dosyasında güçlü bir `NORON_POSTGRES_PASSWORD` belirleyin. Eski kurulumlarla geçişi kolaylaştırmak için `POSTGRES_PASSWORD` yedek değişken olarak desteklenir.

## İlk kurulum ve hesap güvenliği

İlk açılışta kurulum ekranından yönetici hesabı oluşturun. Varsayılan kullanıcı adı veya parola tanımlı değildir. Parola en az 12 karakter olmalıdır.

Her kullanıcı ilk girişinde TOTP tabanlı MFA kurulumunu tamamlar; sonraki girişlerde authenticator uygulamasındaki kodu veya tek kullanımlık kurtarma kodunu kullanır. Kurulumda 10 kurtarma kodu bir kez gösterilir. Kullanıcı bu kodları **Ayarlar** sayfasından yenileyebilir; başka bir yönetici, kullanıcının MFA kaydını **Kullanıcılar** sayfasından sıfırlayabilir.

Oturum açma, HTTP-only ve 8 saat geçerli bir oturum çerezi kullanır; oturum değiştiren istekler CSRF korumalıdır. NGINX, her istemci IP’si için giriş ve MFA doğrulama isteklerini dakikada 10 istek ve 5 isteklik ani artış sınırıyla kısıtlar. MFA doğrulama isteği beş dakika geçerlidir ve en fazla beş denemeye izin verir.

TOTP sırları ve webhook adresleri AES-GCM ile şifrelenir. Kullanıcılar MFA kurmadan veya webhook kaydetmeden önce `NORON_WEBHOOK_ENCRYPTION_KEY` için sabit ve güvenli biçimde yedeklenmiş bir anahtar yapılandırın. Anahtar kaybolursa mevcut şifreli sırlar geri alınamaz. HTTPS kurulumlarında `SESSION_COOKIE_SECURE=true` ayarlayın; uygulamayı TLS arkasında çalıştırın ve doğrudan genel internete açmayın.

## Geliştirme ortamı

### Web arayüzünü ayrı çalıştırma

Proje kök dizininde:

```powershell
npm.cmd ci
npm.cmd run dev
```

Vite, `/api` isteklerini varsayılan olarak `http://localhost:8080` adresine yönlendirir. API başka bir yerde çalışıyorsa proxy hedefini `NORON_API_URL` ile, tarayıcının API temel yolunu değiştirmek için `VITE_API_BASE_URL` ile yapılandırın.

### API’yi ayrı çalıştırma

Java 25, Maven 3.9 veya üzeri ve erişilebilir bir PostgreSQL örneği gerekir:

```powershell
cd backend
mvn spring-boot:run
```

Veritabanı bağlantısını `DB_URL`, `DB_USERNAME` ve `DB_PASSWORD` değişkenleriyle ayarlayın. Flyway başlangıçta gerekli şema geçişlerini uygular; Hibernate `ddl-auto: validate` ile şemayı doğrular.

### Geliştirme kontrolleri

Proje kök dizininde web arayüzü kontrolleri:

```powershell
npm.cmd run build
npm.cmd run lint
```

API testleri:

```powershell
cd backend
mvn test
```

GitHub Actions; web arayüzü derleme ve lint kontrollerini, backend testlerini, Windows Collector testlerini, PowerShell betiklerinin ayrıştırılmasını ve Docker Compose yapılandırmasını doğrular.

## Yedekleme ve geri yükleme

Servisler çalışırken tutarlı bir PostgreSQL yedeği almak için proje kök dizininde:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\backup-postgres.ps1
```

Betik zaman damgalı özel biçimli (`.dump`) yedeği `backups/` dizinine yazar. Başka bir konum belirtmek için `-OutputDirectory` kullanın. `pg_dump` başarısız olursa eksik yedek dosyası silinir.

Yedekler operasyon ve hesap verileri içerir. Erişimi sınırlandırın, beklemede şifreleyin ve makineden ayrı bir depolama alanında saklayın. Yedekleme sıklığını kurumun kurtarma noktası hedeflerine göre belirleyin; yedeklere güvenmeden önce izole bir veritabanına geri yükleyerek düzenli olarak doğrulayın.

Mevcut kullanıcı hesabıyla çalışan Docker Desktop üzerinden, erişilebilir bir SMB paylaşımına her gün saat 02.00’de yedek yazan Görev Zamanlayıcı işini kaydetmek için:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\register-backup-task.ps1 `
  -OutputDirectory "\\fileserver\Nöron\backups" -Hour 2 -Minute 0
```

Görev mevcut etkileşimli kullanıcı hesabıyla çalışır, başarısız denemeleri en fazla üç kez yineler ve kullanıcı yeniden oturum açtığında kaçırılmış çalıştırmayı başlatır. Hedef, aynı kullanıcının erişebildiği bir UNC yolu olmalıdır. Betik yedekleri kendisi şifrelemez; SMB paylaşımını kurumunuzun erişim ve şifreleme politikalarına göre güvenli hâle getirin. Görevin son sonucunu Görev Zamanlayıcı’dan kontrol edin.

Canlı veritabanına dokunmadan yedeği geçici ve dış porta açılmamış bir PostgreSQL container’ında doğrulamak için:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\verify-postgres-restore.ps1 `
  -BackupPath "\\fileserver\Nöron\backups\noron-20261227-020000-000.dump"
```

Doğrulayıcı temel Nöron tablolarını kontrol eder ve işlem sonunda geçici container’ı kaldırır.

## NEXMON kurulumundan geçiş

Mevcut NEXMON veritabanı volume’unu geçirmeden yeniden adlandırılmış Compose yığınını başlatmayın. Proje kök dizininden:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\migrate-nexmon-to-noron.ps1 -ConfirmLiveMigration
```

Betik önce yeni bir yedek oluşturup izole geri yüklemeyle doğrular; ardından eski servisleri durdurur, PostgreSQL 18 veri volume’unu kopyalar, veritabanı ve rol adını `noron` olarak değiştirir, herkese açık tabloların satır sayılarını karşılaştırır ve Nöron Compose yığınını başlatır.

Geri dönüş için eski durdurulmuş container’lar ve `java_nexmon-postgres` volume’u korunur. Geçişi kabul edene kadar bunları silmeyin ve `docker compose down --volumes` çalıştırmayın. Şirket kurulumu için `-CompanyDeployment` parametresini kullanın ve yeni ya da eski LAN bind adresi değişkeninin tanımlı olduğundan emin olun.

## Şirket ağına kurulum

Şirket içinden erişim için Caddy overlay’ini ve Caddy’nin kurum içi sertifika yetkilisini kullanın. Genel DNS adı veya herkese açık sertifika gerekmez. `.env` dosyasında sunucunun sabit LAN IP’sini belirtin:

```dotenv
NORON_BIND_ADDRESS=192.168.1.20
```

Yığını başlatın:

```powershell
docker compose -f compose.yaml -f compose.company.yaml up -d --build
```

Paneli `https://<LAN-IP>` adresinden açın. Yalnızca Caddy, yapılandırılmış LAN adresinde 443 numaralı portu yayımlar; backend Compose ağı içinde kalır ve oturum çerezleri `Secure` olarak işaretlenir.

Caddy’nin istemcilere dağıtılacak genel kök sertifikasını dışa aktarın:

```powershell
docker compose -f compose.yaml -f compose.company.yaml cp caddy:/data/caddy/pki/authorities/local/root.crt .\noron-caddy-root.crt
```

Sertifikayı şirket cihaz yönetimi sürecinizle istemcilerin güvenilen kök sertifika deposuna yükleyin. Java Collector Agent için, ajanın kullandığı JDK’nın truststore’una da ekleyin. Sistem genelindeki truststore için yükseltilmiş yetki gerekebilir:

```powershell
keytool -importcert -trustcacerts -alias noron-caddy-root -file .\noron-caddy-root.crt -cacerts -storepass changeit -noprompt
```

Windows Collector kurulumunda `-ApiUrl "https://<LAN-IP>"` kullanın. Caddy’nin **özel CA anahtarını** dağıtmayın; bu anahtar `noron-caddy-data` volume’unda tutulur. Bu volume’a erişimi yalnızca yöneticilerle sınırlandırın ve güvenli biçimde yedekleyin. Ana makinenin güvenlik duvarında 443 numaralı portu şirket ağıyla sınırlandırın. Yerel geliştirme arayüzü `127.0.0.1:5173` adresine bağlı kalır.

## Collector Agent

Collector Agent, makinenin CPU, bellek ve kök disk kullanımını beş saniyede bir toplar. Windows üzerinde ayrıca:

- Süreç adı, PID, CPU ve bellek anlık görüntülerini; süreç başlangıç ve çıkış olaylarını gönderir.
- Yeni gözlemlenen kurulu TCP hedeflerini kaydeder.
- Her 30 saniyede `System` ve `Application` Windows olay günlüklerinden yalnızca uyarı, hata ve kritik olayların kanal, olay kimliği, sağlayıcı, önem derecesi ve zaman bilgisini okur. `Security` günlüğünü okumaz ve olay mesajı metnini göndermez.
- İndirilen dosyaları yalnızca Windows `Zone.Identifier` akışında kaynak ana bilgisayar bulunduğunda kaydeder. Dosya adı ve boyutu tutulur; dosya içeriği veya tam yolu alınmaz. Windows güvenilir bir uygulama ilişkisi sağlamadığından indirmeyi başlatan uygulama “bilinmiyor” olarak gösterilir.

Uygulamaya göre ağ bayt sayıları, tam URL’ler, tarayıcı geçmişi ve dosya içerikleri toplanmaz. TCP görünürlüğü Windows hesabının izinlerine bağlıdır. Agent, JVM işletim sistemi MXBean’ini ve ana makinenin kök dosya sistemini kullanır; bu nedenle container içinde değil, izlenen makinede çalıştırılmalıdır.

### Collector kimlik doğrulaması

Collector kaydı için en az 32 karakterlik rastgele bir `NORON_COLLECTOR_ENROLLMENT_TOKEN` belirleyin. Eski `COLLECTOR_ENROLLMENT_TOKEN` değişkeni geçiş amacıyla desteklenir. Değişken boşsa kayıt kapalıdır.

Kayıt yanıtında verilen `agentToken` yalnızca bir kez gösterilir; veritabanında yalnızca SHA-256 özeti tutulur. Agent token’larını URL yerine `Authorization: Bearer <token>` başlığında gönderin ve güvenli biçimde saklayın.

Yerel Compose kurulumu için aynı PowerShell oturumunda token üretip backend’i yeniden oluşturabilirsiniz:

```powershell
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$env:NORON_COLLECTOR_ENROLLMENT_TOKEN = [Convert]::ToBase64String($bytes)
docker compose up -d --force-recreate backend
```

`POST /api/v1/collector/servers` adresine enrollment token ile kayıt isteği gönderin. Dönen `agentToken` ile `POST /api/v1/collector/metrics` ve `POST /api/v1/collector/logs` uç noktalarını kullanın. Ölçümler CPU, bellek ve disk yüzdelerini `0–100` aralığında kabul eder. Log paketi en fazla 100 kayıt içerebilir; sunucu adı ve kimliği doğrulanmış agent kaydından alınır. Başarılı veri alımı sunucuyu çevrimiçi duruma getirir ve son görülme zamanını günceller.

### Windows’a kurulum

Java 25 ve Maven 3.9 veya üzeriyle agent’ı derleyip kurun:

```powershell
cd collector-agent
mvn package

# Enrollment token yalnızca ilk kayıt için kullanılır;
# görev veya agent yapılandırmasına yazılmaz.
$env:NORON_API_URL = "http://127.0.0.1:5173"
$env:NORON_ENROLLMENT_TOKEN = $env:NORON_COLLECTOR_ENROLLMENT_TOKEN
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\install-windows.ps1
```

Kurulum betiği makineyi bir kez kaydeder, kullanıcıya özel agent token’ını `%LOCALAPPDATA%\Nöron\Collector` altında saklar ve **Nöron Collector** Görev Zamanlayıcı görevini oluşturur. Görev, etkileşimli kullanıcının oturum açmasıyla o kullanıcının izinleriyle çalışır; `LocalSystem` servisi değildir ve kullanıcı oturum açmadan başlamaz. Çalışma günlükleri `%LOCALAPPDATA%\Nöron\Collector\collector.log` konumuna yazılır ve tek bir eski günlük dosyası tutulur.

Mevcut NEXMON kurulumunu yükseltirken API adresi, sunucu adı, aralık, günlükler ve token korunur; eski görev, yeni Nöron görevi kaydedildikten sonra değiştirilir. Geçiş sırasında `NEXMON_*` değişkenleri, `.nexmon` token yolu ve eski görev adı desteklenmeye devam eder.

Token ve günlükleri silmeden Windows görevini kaldırmak için:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\uninstall-windows.ps1
```

### Agent’ı elle çalıştırma

İlk çalıştırmada `NORON_API_URL` ve `NORON_ENROLLMENT_TOKEN` değişkenlerini aynı PowerShell sürecinde tanımlayıp agent’ı başlatın:

```powershell
java -jar target/noron-collector-agent-0.1.0.jar
```

Agent yerel makineyi kaydeder ve tek seferlik token’ını Windows’ta `%USERPROFILE%\.noron\agent-token`, Linux/macOS’ta `$HOME/.noron/agent-token` konumuna yazar. Yeniden kayıt için token dosyasını kaldırıp agent’ı `NORON_ENROLLMENT_TOKEN` tanımlıyken yeniden başlatın. Aynı sunucu adını tekrar kaydetmek token’ı yeniler ve önceki token’ı geçersiz kılar.

Desteklenen ayarlar:

| Değişken | Açıklama |
| --- | --- |
| `NORON_API_URL` | API adresi; uzak bağlantılarda HTTPS kullanın |
| `NORON_HOSTNAME` | Otomatik bulunan sunucu adını geçersiz kılar |
| `NORON_AGENT_TOKEN_FILE` | Agent token dosyasının konumunu değiştirir |
| `NORON_COLLECTION_INTERVAL_SECONDS` | Toplama aralığı; 5–3600 saniye |

Eski NEXMON değişken adları kabul edilmeye devam eder; yeni kurulumlarda `NORON_*` adlarını kullanın.

## API özeti

Temel API yolu `/api/v1`’dir. Tam şema ve istek/yanıt ayrıntıları `/api/openapi` belgesinde bulunur.

| Uç nokta | Açıklama |
| --- | --- |
| `GET /dashboard/summary?range=24h` | Sunucu, alarm ve log sayıları; ortalama CPU/bellek |
| `GET /dashboard/metrics?range=24h` | Zaman sıralı CPU, bellek ve disk ölçümleri |
| `GET /servers?limit=20&status=ONLINE&search=web` | Son ölçümle birlikte filtrelenmiş sunucu envanteri |
| `GET /logs?level=ERROR&search=timeout&page=0&size=25&from=24h` | Filtrelenebilir ve sayfalanabilir log kayıtları |
| `GET /alerts?limit=20&status=ACTIVE` | Son alarmlar |
| `POST /alerts/{id}/acknowledge` | Alarmı kabul edildi olarak işaretler (yönetici) |
| `POST /alerts/{id}/resolve` | Alarmı çözüldü olarak işaretler (yönetici) |
| `GET /settings` / `PUT /settings` | Alarm kuralları ve uygulama içi bildirim ayarları |
| `GET /settings/webhook` / `PUT /settings/webhook` | Webhook durumunu okur veya ayarlar; adres API yanıtında gösterilmez |
| `POST /settings/webhook/test` | Test bildirimi gönderir (yönetici) |
| `GET /security/events?limit=20&eventType=LOGIN_FAILED&severity=MEDIUM` | Filtrelenmiş güvenlik denetim olayları |
| `GET /auth/setup-status` / `POST /auth/setup` | İlk yönetici kurulumunu kontrol eder veya tamamlar |
| `POST /auth/login` | Parolayı doğrular ve zorunlu MFA adımını başlatır |
| `POST /auth/mfa/totp/verify` | MFA kodunu doğrular veya ilk MFA kaydını tamamlar |
| `GET /auth/mfa/totp/status` | Kullanıcının MFA durumunu döndürür |
| `POST /auth/mfa/totp/recovery-codes` | Tek kullanımlık MFA kurtarma kodlarını yeniler |
| `POST /auth/password` | Oturum açmış kullanıcının parolasını değiştirir |
| `GET /auth/me` / `POST /auth/logout` | Mevcut kullanıcıyı döndürür veya oturumu kapatır |
| `POST /users/{id}/mfa/reset` | Kullanıcının MFA kaydını sıfırlar (yönetici) |
| `/users` | Kullanıcı ve rol yönetimi (yönetici) |
| `GET /actuator/health` | Uygulama sağlık durumu |
| `GET /actuator/prometheus` | Prometheus biçiminde uygulama ölçümleri |

Dashboard ve log zaman aralıkları `1h`, `24h`, `7d` ve `30d` değerlerini destekler. Log seviyeleri `DEBUG`, `INFO`, `WARN`, `ERROR` ve `FATAL`’dır. **Raporlar** sayfası seçilen dönem için özet ve ölçüm aralıklarını UTF-8 CSV olarak dışa aktarır.

### Collector uç noktaları

| Uç nokta | Kimlik doğrulama | Açıklama |
| --- | --- | --- |
| `POST /api/v1/collector/servers` | Enrollment bearer token | Collector kaydı ve tek seferlik agent token üretimi |
| `POST /api/v1/collector/metrics` | Sunucuya özel agent bearer token | CPU, bellek ve disk ölçümünü alır |
| `POST /api/v1/collector/logs` | Sunucuya özel agent bearer token | En fazla 100 log kaydını alır |
| `POST /api/v1/collector/processes` | Sunucuya özel agent bearer token | Son süreç anlık görüntüsünü alır (en fazla 1.000 süreç) |
| `GET /api/v1/processes` | Dashboard oturumu | Kayıtlı sunucuların son süreç görüntüsünü döndürür |

## Alarmlar ve bildirimler

CPU, bellek ve disk eşikleri varsayılan olarak sırasıyla `%85`, `%90` ve `%90`’dır. Sunucunun çevrimdışı kabul edilme eşiği 60 saniyedir. Kurallar **Ayarlar** sayfasından etkinleştirilebilir, eşik ve önem derecesi değiştirilebilir.

Bir eşik aşımı için koşul sürdüğü sürece tek bir alarm açılır. Ölçüm normale döndüğünde alarm otomatik çözülür. Yöneticiler alarmı kabul edebilir veya elle çözebilir; bu işlemler güvenlik denetim izine kaydedilir. Uygulama içi bildirimler kapatılabilir veya en düşük önem derecesine göre filtrelenebilir.

İsteğe bağlı webhook tabanlı alarm bildirimleri desteklenir; e-posta gönderimi mevcut değildir. Webhook adresleri ve TOTP sırları AES-256-GCM ile şifrelenir ve ayarlar API’sinden geri döndürülmez. Bu özelliği kullanacaksanız `.env` dosyasına özel ve kalıcı bir 32 baytlık anahtar ekleyin:

```powershell
$bytes = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$env:NORON_WEBHOOK_ENCRYPTION_KEY = [Convert]::ToBase64String($bytes)
Add-Content -Path .env -Value "NORON_WEBHOOK_ENCRYPTION_KEY=$env:NORON_WEBHOOK_ENCRYPTION_KEY"
Remove-Variable bytes
docker compose up -d --force-recreate backend
```

Anahtarı güvenli biçimde yedekleyin ve değiştirmeyin; kaybolması kayıtlı webhook adreslerinin ve MFA sırlarının kullanılamamasına yol açar. **Ayarlar** sayfasından bildirim sağlayıcısını seçin, HTTPS webhook adresini girin, teslimatı etkinleştirip kaydedin ve test bildirimi gönderin. Yalnızca izin verilen sağlayıcıların resmî webhook sunucuları kabul edilir; yönlendirmeler ve rastgele URL’ler reddedilir. Alarm açma, kabul ve çözme olayları kalıcı bir outbox üzerinden sınırlı sayıda yeniden denenir. Tükenen denemeler yönetici tarafından yeniden kuyruğa alınabilir. Webhook’a yalnızca alarm bilgisi gönderilir; loglar, süreç listeleri, dosya içerikleri ve token’lar gönderilmez.

## Veri saklama

Varsayılan saklama süreleri:

| Veri | Saklama süresi |
| --- | --- |
| Ölçüm örnekleri | 90 gün |
| Operasyon logları | 180 gün |
| Güvenlik denetim olayları | 365 gün |

Temizlik işlemi veritabanı yükünü sınırlamak için 15 dakikada bir, küçük partiler hâlinde çalışır. Süreleri `.env` dosyasında `NORON_RETENTION_METRIC_DAYS`, `NORON_RETENTION_LOG_DAYS` ve `NORON_RETENTION_SECURITY_EVENT_DAYS` ile değiştirebilirsiniz; her değer en az bir gün olmalıdır. Alarmlar ve Collector envanteri otomatik silinmez.

## Güvenlik ve mevcut sınırlar

- Sistem tek bir kuruluşun kullanımı için tasarlanmıştır; çok kiracılı (multi-tenant) izolasyon sunmaz. Birbirinden bağımsız kuruluşları aynı örnekte barındırmayın.
- Dashboard rolleri yönetici (`ADMIN`) ve salt okunur görüntüleyici (`VIEWER`) rolleridir. Kurumsal SSO henüz uygulanmamıştır.
- Parola değişiklikleri ve hesap, ayar, webhook, kimlik doğrulama ve alarm işlemleri güvenlik denetim izine kaydedilir.
- Yerel Compose kurulumu yalnızca `localhost` üzerinde yayımlanır. Şirket ağı erişiminde TLS kullanın; agent token’larını güvenilmeyen ağlardan göndermeyin.
- Collector kayıt token’ını ve tek seferlik agent token’larını sır olarak yönetin; token’ları URL’lere eklemeyin veya günlüklerde paylaşmayın.
- İsteğe bağlı webhook’lara yalnızca alarm metaverisi gönderilir. E-posta, kurumsal SSO ve çok kiracılı kullanım mevcut kapsamda değildir.
