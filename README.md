# GenCode

Kotlin + Jetpack Compose ile yazılmış tek bir Android uygulaması, iki mod:

- **Sunucu (tablet):** Termux/proot-distro içindeki OpenCode'u yönetir, Ktor ile HTTP API sunar.
- **Kumanda (telefon):** Tailscale IP'si üzerinden sunucuya bağlanır (Sohbet, Dosyalar, Modeller).

Hazır olanlar: mod seçimi, QR ile eşleştirme, Sohbet, Dosyalar ve Modeller ekranları; sunucuda OpenCode proxy'si,
dosya API'si ve ücretsiz kotası biten sağlayıcıdan sıradakine otomatik geçiş.

## Paket yapısı (`com.gencode.app`)

| Paket | İçerik |
|---|---|
| `core/model`, `core/settings` | `AppMode`, DataStore tabanlı `SettingsRepository` |
| `server/` | SUNUCU modu: kurulum rehberi + OpenCode denetim paneli |
| `server/termux/` | `TermuxBridge` (RUN_COMMAND köprüsü), komut üreticileri, modeller |
| `server/setup/` | Termux kurulum ekranı (kopyalanabilir komutlar) |
| `server/proxy/`, `server/files/` | OpenCode proxy'si (`/api/sessions`, `/api/events`), dosya API'si |
| `server/models/` | Sağlayıcı geçişi: `ProviderManager`, kota tanıma, `/api/models` uçları |
| `server/team/` | Ekip: oturumlar arası aktarım motoru `TeamRelay`, `/api/team` uçları |
| `client/team/` | KUMANDA Ekip ekranı (Sohbet üst çubuğundaki Ekip düğmesiyle açılır) |
| `client/` | KUMANDA modu: eşleştirme, Sohbet (`chat/`), Dosyalar (`files/`), Modeller (`models/`) |
| `ui/theme`, `ui/components` | AMOLED tema, Haze cam yüzeyleri, logo, hareket ayarı (bkz. `docs/TASARIM_PLANI.md`) |
| `ui/navigation`, `ui/selection`, `ui/settings` | Rotalar, mod seçimi, ayarlar |
| `ui/browser` | Uygulama içi tarayıcı: tüm http(s) bağlantıları (sohbetteki linkler dahil) uygulamada açılır |
| `client/github/` | GitHub görevleri: cihaz kodu ile giriş, token iptali, `/opencode` talimatları ve izleme |

## Gereksinimler

- Android Studio'nun AGP 9.5 + Kotlin 2.4 destekleyen güncel kararlı sürümü
- JDK 17 veya üstü (Android Studio'nun gömülü JDK'sı yeterli)
- Android SDK Platform 37
- Gradle'ı kurmanız gerekmez: `gradlew` Gradle 9.7.1'i kendisi indirir

## Derleme ve doğrulama

1. Android Studio → **Open** → bu klasörü seç → Gradle sync'in bitmesini bekle.
   SDK 37 eksikse Studio kurmayı önerir (SDK Manager → Android 17 / API 37).
2. Komut satırından derleme:
   ```
   ./gradlew :app:assembleDebug
   ```
   Çıktı: `app/build/outputs/apk/debug/app-debug.apk`
3. Birim test: `./gradlew :app:testDebugUnitTest`
4. Cihaza kur: `./gradlew :app:installDebug` (veya Studio'da ▶ Run). minSdk 26 → Android 8.0+.
5. Elle doğrulama:
   - İlk açılış: **"Bu cihaz ne olacak?"** ekranı, [Sunucu] ve [Kumanda] butonları.
   - [Kumanda]'ya bas → Kumanda placeholder'ı açılır. Geri tuşu uygulamadan çıkar (seçim ekranına dönmez).
   - Uygulamayı tamamen kapatıp yeniden aç → doğrudan Kumanda ekranı açılır (seçim DataStore'dan okunur).
   - Sağ üstteki ⚙ → Ayarlar → "Sunucu"yu seç → Sunucu placeholder'ına geçer; yeniden açınca yine Sunucu.
   - Sıfırlamak için: Ayarlar → Uygulama bilgisi → Depolamayı temizle.

## Notlar

- GitHub'a uygulama içinden giriş (cihaz kodu) bir OAuth uygulamasının Client ID'sini ister. Uygulama ilk girişte
  sorar; derlemeye gömmek için `-Pgencode.githubClientId=Ov23li...` ya da `GENCODE_GITHUB_CLIENT_ID` ortam değişkeni.

- `applicationId` debug derlemesinde `com.gencode.app.debug` olur (release ile yan yana kurulabilsin diye).
- Düz HTTP (cleartext) trafiği açıktır, çünkü kumanda sunucuya Tailscale IP'siyle HTTP üzerinden
  bağlanır; trafik Tailscale tüneli içinde şifrelidir. Ayrıntı: `res/xml/network_security_config.xml`.
- Release için `isMinifyEnabled` şimdilik kapalıdır.
- Ktor sunucusu SUNUCU modundaki ön plan servisinde (`GenCodeServerService`) çalışır.
- Lisans/kaynak: `NOTICE` dosyasına bak.

## Sunucu modu: Termux köprüsü

`TermuxBridge` (`server/termux/`) Termux'un `RUN_COMMAND` intent'iyle komut çalıştırır; Termux'u açmak gerekmez.

- API: `startOpenCode()`, `stopOpenCode()`, `restartOpenCode()`, `isOpenCodeRunning()`, `runCustomCommand(cmd)`, ayrıca `checkSetup()` ve `readLogTail()`.
- Varsayılan komut: `proot-distro login ubuntu -- opencode serve --hostname 127.0.0.1 --port 4096`
  (`TermuxBridgeConfig` ile değiştirilebilir). Gerçekte `--detach` ve günlük yönlendirmesiyle sarmalanır; bkz. `TermuxCommands.start`.
- OpenCode yalnızca loopback'e bağlanır; `TermuxBridgeConfig` başka adresi reddeder.
- Güncel `opencode serve` her açılışta rastgele parola üretir; bu yüzden GenCode ilk açılışta bir parola üretip
  DataStore'a kaydeder ve OpenCode'u `OPENCODE_PASSWORD` ile bu parolayla başlatır (`GenCodeApplication`).
  Sağlık kontrolü 401'i de "çalışıyor" sayar.
- Test için adım adım liste: `TEST_CHECKLIST.md`.

## Sunucu modu: OpenCode proxy (`server/proxy/`, `core/api/`)

Kumanda OpenCode'u doğrudan görmez; GenCode sunucusunun sade API'sini kullanır (hepsi `Authorization: Bearer <token>`):

| Uç | Açıklama |
|---|---|
| `GET /api/sessions` | Oturum listesi (`?limit=&directory=&search=`) |
| `POST /api/sessions` | Yeni oturum (`{title?, directory?, model?, agent?}`), 201 |
| `POST /api/sessions/{id}/prompt` | Yönerge (`{text, model?, delivery?}`), 202; yanıt SSE ile gelir |
| `POST /api/sessions/{id}/abort` | Çalışanı durdur |
| `GET /api/events` | SSE olay akışı (`?sessionId=` ile süzülebilir) |
| `POST /api/permissions/{id}` | İzne yanıt (`{decision: once|always|reject}`) |

- OpenCode tarafı **v2 API**'dir (`/api/session`, `/api/event`, Basic auth); eşleştirme tek yerde: `HttpOpenCodeGateway` +
  `OpenCodeEventTranslator`. Ortak modeller `core/api/` (kumanda da kullanır).
- OpenCode'un tek SSE bağlantısı `OpenCodeEventHub` ile tüm kumandalara dağıtılır; kopunca yeniden bağlanır,
  `OpenCodeSupervisor` OpenCode'u otomatik yeniden başlatmayı dener. OpenCode kapalıyken istekler `503` + `Retry-After` döner.
- Akış canlıdır (replay yok): `stream.ready` / `opencode.status{resync:true}` geldiğinde oturum durumu `GET /api/sessions` ile tazelenmeli.
- Sınama: `PROXY_TESTLERI.md` (curl) ve `tools/fake_opencode.py` (model gerektirmeyen sahte OpenCode).

## GitHub görevleri (`client/github/`)

Git sekmesindeki **GitHub görevleri** bölümü, OpenCode'un GitHub entegrasyonunu (https://opencode.ai/docs/github/)
telefondan kullanmak içindir. Kumanda doğrudan api.github.com ile konuşur; sunucuya (tablete) bağlı olmak gerekmez.

- Kullanıcı yalnızca seçili repolara izin veren bir **fine-grained token** girer (Issues ve Pull requests okuma/yazma,
  Actions okuma). Token `GitHubTokenStore` ile Android Keystore'da (AES-256-GCM, ayrı anahtar) şifreli saklanır.
- Token doğrulanır (`GET /user`, son kullanma tarihi `github-authorization-token-expiration` başlığından), erişilen repolar
  listelenir (`GET /user/repos`), seçili repoda `.github/workflows/opencode.yml` aranır (`GET .../actions/workflows`).
  Yoksa kurulum adımları gösterilir.
- Workflow hazırsa **talimat gönderme** açılır: repodaki açık issue/PR'lar listelenir (`GET .../issues?state=open`),
  seçilene `/opencode <talimat>` yorumu atılır (`POST .../issues/{n}/comments`).
- Gönderilen talimatlar telefonda saklanır ve 10 saniyede bir izlenir (`GitHubTaskTracker`): OpenCode workflow'unun
  `issue_comment` çalışmaları yorum zamanından sonrası için okunur (`GET .../actions/workflows/{id}/runs`), yorumdan sonra
  başlayan ilk (atlanmamış) çalışma göreve bağlanır ve durumu Bekliyor / Çalışıyor / Başarılı / Hatalı olarak gösterilir.
  Görev bitince ya da bir saat geçince izleme durur.
- OpenCode'un açtığı PR'lar (`opencode/` dalı ya da `opencode-agent[bot]`) listelenir (`GET .../pulls?state=all`). Issue'ya
  verilen talimatın PR'ı dal adındaki `issue<n>` ya da gövdedeki `#<n>` ile bulunur; PR'a verilen talimatta sonuç PR'ın kendisidir.

## Sağlayıcı geçişi ve Modeller ekranı (`server/models/`, `client/models/`)

Ücretsiz kotası biten sağlayıcıdan öncelik listesinde sıradaki **farklı** sağlayıcıya otomatik geçilir
(ör. Gemini → OpenRouter → Groq → OpenCode Zen). Aynı sağlayıcının birden çok hesabını döndürmek kullanım şartlarına
aykırıdır; GenCode bunu yapmaz ("dolu" işareti sağlayıcı düzeyindedir).

- **API anahtarları OpenCode'da kalır.** Sağlayıcılar tabletteki OpenCode'a `/connect` (ya da `opencode auth login`)
  ile bir kez bağlanır; özel sağlayıcılar `~/.config/opencode/opencode.json` → `providers`. GenCode yalnızca hangi
  modelin kullanılacağını seçer (`POST /api/session/{id}/model`) ve listeyi `GET /api/model` ile okur.
- Sıra, "dolu" işaretleri ve sıfırlama saati DataStore'da (`provider_state`) saklanır.
- Kota tanıma (`QuotaDetector`): OpenCode'un `Session.StructuredError` alanları (`type`, `status`, `retryAfterMs`).
  `provider.quota`, `provider.free-limit`, `provider.go-limit`... (OpenCode yeniden denemez) hemen; `provider.rate-limit`
  (OpenCode ~10 kez yeniden dener) 3. denemede ya da sağlayıcı ≥60 sn beklemek isterse OpenCode kesilip geçilir.
  Yedek: HTTP 429/402 ve "quota / rate limit / resource exhausted" metinleri.
- Hata gelince: sağlayıcı dolu işaretlenir (hatadaki süre kadar; yoksa bir sonraki sıfırlama saatine kadar, varsayılan 03:00),
  sıradaki model seçilir, son yönerge yeni modelle otomatik yeniden gönderilir (yönerge başına en fazla 5 kez).
  Hepsi doluysa `providers_exhausted` olayı ve en erken açılış zamanı; yeni yönergeler `503 providers_exhausted` alır.
- Liste boşsa eski davranış sürer: OpenCode kendi modelini kullanır.

| Uç | Açıklama |
|---|---|
| `GET /api/models` | Liste + durum (`active` / `ready` / `exhausted`, `reopensAtMillis`) + OpenCode'daki kullanılabilir modeller |
| `PUT /api/models/order` | Listenin tamamı yeni sırayla (`{entries, resetHour?}`); ekleme/çıkarma da bununla |
| `POST /api/models/active` | Elle aktif yap (`{providerId, modelId}`); doluysa işareti kaldırır |

SSE olayları: `provider_switched` (`from`, `to`, `reason`, `message`, `reopensAtMillis`, `resent`) ve `providers_exhausted`.
Kumandada Modeller ekranı sürükle-bırak ([Calvin-LL/Reorderable](https://github.com/Calvin-LL/Reorderable), Apache-2.0)
ile sıralar; geçişte Sohbet'te ince bir bilgi satırı çıkar ("Gemini kotası doldu, OpenRouter'a geçildi").
Test senaryoları ve sahte 429: `MODELLER_TESTLERI.md`.

## Ekip: oturumlar arası aktarım (`server/team/`)

Bir **ekip**, sırayla çalışan OpenCode oturumlarından oluşur (2–6 üye; her üyenin bir rolü, isteğe bağlı rol talimatı ve
sağlayıcı/modeli vardır). `TeamRelay`, `ProviderManager` ile aynı yapıdadır: ayar DataStore'da (`team_config`), çalışma
durumu bellektedir; OpenCode olaylarını sırayla dinler.

- Başlatınca her üye için yeni bir oturum açılır ("Ekip · Kod yazan" gibi) ve ilk yönerge ilk üyeye gider. Her üyenin
  ilk mesajının başına rolü, ekip sırası ve bitiş sözcüğü eklenir.
- Cevabı beklenen oturum `idle` olunca son asistan mesajının metni sıradaki üyeye "‹rol› şunu yazdı:" diye iletilir;
  sonuncudan sonra ilk üyeye dönülür. Metin olayları kaçtıysa oturum geçmişinden okunur.
- **Durma:** cevap bitiş sözcüğünü içerirse (varsayılan `BİTTİ`; büyük/küçük harf ve ı/i farkı gözetilmez, sözcük
  olarak aranır) ya da döngü sınırına gelinirse (her üyenin bir cevabı = bir tur, 1–20) ekip `finished` olur. Kullanıcı
  durdurursa çalışan oturum da kesilir (`stopped`). Hata, silinen oturum ya da dışarıdan kesme `failed` / `stopped` yapar.
- Yönergeler sağlayıcı geçişinden geçer: modeli seçilmeyen üye aktif modeli kullanır; kota dolarsa geçiş yönergeyi
  yeniden gönderir ve ekip beklemeye devam eder.

| Uç | Açıklama |
|---|---|
| `GET /api/team` | Ayar + durum (`idle` / `running` / `finished` / `stopped` / `failed`), üyelerin oturumları, tur, giden mesajlar |
| `PUT /api/team` | Ayarı kaydet (`{members, maxRounds, stopWord, directory?}`); çalışırken `409 team_running` |
| `POST /api/team/start` | Başlat (`{prompt, config?}`); çalışırken `409` |
| `POST /api/team/stop` | Durdur |

SSE olayı: `team.updated` (`state`, `revision`, yeni `message`); kumanda bunu görünce `GET /api/team` okur.

**Kumandada Ekip ekranı:** Sohbet sekmesinin üst çubuğundaki Ekip düğmesiyle açılır (alt çubuğa yeni sekme eklenmez,
geri tuşu sohbete döner). Üyeler eklenir / çıkarılır / yukarı-aşağı taşınır; her üyeye rol, isteğe bağlı talimat ve
model (OpenCode'un listesinden ya da "aktif model") verilir; döngü sınırı ve bitiş sözcüğü ayarlanır. İlk öneri:
Kod yazan → İnceleyen → Test eden. Başlat ayarı kaydedip motoru çalıştırır; ekip çalışırken kurulum kilitlenir,
ekran 1,5 sn'de bir yoklanarak giden mesajlar canlı gösterilir (dururken 10 sn).

## Ajan işleri: kontrol noktası, iş özeti, geri alma (`server/jobs/`, `client/jobs/`)

Kumandadan gönderilen her yönerge bir **iş**tir. `JobTracker` (`TeamRelay` ile aynı yapıda) işi izler:

- **Kontrol noktası:** yönerge OpenCode'a gitmeden hemen önce oturumun proje klasöründe tek bir bash betiğiyle
  (`CheckpointService`, Termux üzerinden proot içinde) anlık kayıt alınır. Kayıt geçici bir index dosyasıyla
  (`GIT_INDEX_FILE`) alındığı için kullanıcının dalı, sahnelemesi ve dosyaları değişmez; izlenmeyen dosyalar da kayda
  girer (.gitignore hariç). Commit `refs/gencode/checkpoints/<iş>` altında saklanır. Klasör git deposu değilse iş yine
  izlenir, kartta "kontrol noktası yok" ve nedeni yazar.
- **İş özeti:** oturum boşa düşünce iş kapanır: değişen dosyalar (`+/-`), ajanın son turda çalıştırdığı testlerin
  sonucu (gradle, npm, pytest, go, cargo... çıktısından), işin maliyeti ve token farkı. Kota hatasında sağlayıcı geçişi
  yönergeyi yeniden gönderirse iş bitmiş sayılmaz.
- **Onayla / Geri al:** Sohbet'te yazı kutusunun üstündeki kart. Geri al, projeyi kontrol noktasına döndürür: ajanın
  değiştirdiği/sildiği/eklediği dosyalar ve açtığı commit'ler geri alınır (dal kontrol noktasındaki HEAD'e geri sarılır).
  Önce şimdiki hal güvenlik kaydına alınır; **Geri almayı geri al** ile ajanın işi geri gelir. Aynı projede sonradan
  yapılan işler de birlikte geri alınır (onay penceresinde uyarılır).
- Ekip motorunun gönderdiği yönergeler iş olarak izlenmez. Kayıtlar sunucuda `files/jobs.json` (son 200 iş).

| Uç | Açıklama |
|---|---|
| `GET /api/jobs?sessionId=` | İşler, en yeni önce |
| `GET /api/jobs/{id}` | Tek iş |
| `POST /api/jobs/{id}/approve` | Onayla |
| `POST /api/jobs/{id}/rollback` | Kontrol noktasına dön (çalışan iş varsa `409`) |
| `POST /api/jobs/{id}/undo-rollback` | Geri almayı geri al |

SSE olayı: `job.updated` (işin son hali). Sohbet ⋮ menüsü → **İş geçmişi ve geri alma** tüm işleri listeler.

## Hazır görev şablonları (`client/templates/`)

Sohbet'te yazı kutusunun hemen üstünde şablon çipleri durur: **Hatayı düzelt, Test yaz, PR'ı incele, Kodu açıkla,
Yeniden düzenle, Özellik ekle, Belgele**. Çipe dokununca şablon yazı kutusundaki metinle birleşir ve kutuya yazılır
(gönderilmez). Örneğin "giriş ekranı çöküyor" yazıp **Hatayı düzelt**'e dokunmak; nedeni bulmayı, en küçük düzeltmeyi,
test eklemeyi ve testleri çalıştırmayı isteyen tam bir talimat üretir. Kutu boşsa şablonun ilk satırı sona alınır,
ayrıntı doğrudan yazılır. **+ Şablon** ile kendi şablonların eklenir/silinir (`{girdi}` yer tutucusu desteklenir);
kumandada saklanır.

## Sağlık ekranı ve kurulum sihirbazı (`server/health/`, `client/health/`)

Sohbet ⋮ menüsü → **Sağlık ve kurulum**. Tüm parçaların durumu tek ekranda yeşil / sarı / kırmızı görünür; **Sihirbaz**
sekmesi aynı kontrolleri ilk sorunlu adımdan başlayarak adım adım gezdirir. Her sorunda nedeni ve tek dokunuşla düzeltme:

| Kontrol | Nerede | Düzeltme |
|---|---|---|
| Sunucu bağlantısı | kumanda | Sunucular ekranı (eşleştir / bağlan) |
| OpenCode | sunucu | OpenCode'u yeniden başlat |
| Model sağlayıcısı | sunucu (`GET /api/model`) | Modeller sekmesi (API anahtarı) |
| Git | sunucu (proot Ubuntu) | Tek dokunuşla `apt-get install git` |
| Git kimliği | sunucu | Ad / e-posta gir (`git config --global`) |
| Push için kimlik | sunucu (SSH anahtarı, credential helper, gh) | Açıklama |
| GitHub bağlantısı | kumanda (kayıtlı GitHub erişimi) | Git sekmesi → GitHub görevleri |

| Uç | Açıklama |
|---|---|
| `GET /api/health/checks` | Sunucu kontrolleri |
| `POST /api/health/git-identity` | `{name, email}` |
| `POST /api/health/install-git` | Ubuntu'ya git kurar (birkaç dakika) |

## Harcama ve kota sayacı (`server/usage/`, `client/models/`)

Modeller sekmesinin en üstünde **Harcama ve kota** kartı durur. Dönem çipleri: **Son sıfırlamadan beri** (kotaların
sıfırlandığı saatten beri), **7 gün**, **Tümü**. Kart toplam maliyeti, token ve oturum sayısını, ardından model başına
maliyet çubuklarını gösterir; her modelin altında Modeller listesindeki kota durumu yazar (kota dolu ve ne zaman açılacağı,
şu an kullanılıyor, sırada). Değerler yaklaşıktır: OpenCode'un oturum toplamlarından hesaplanır ve model değiştiren oturum
son modeline yazılır.

| Uç | Açıklama |
|---|---|
| `GET /api/usage/summary?sinceMillis=` | Dönemde güncellenen oturumların toplamı ve model başına dağılım (son 500 oturum) |

## Sunucu modu: Dosya API'si

`server/files/` — tabletin dosyalarını yöneten `/api/files...` uçları (listele, indir, akışlı yükle, taşı, kopyala,
yeniden adlandır, klasör aç, çöpe at / çöpü boşalt). Tüm yollar `PathGuard` ile canonical hale getirilir; izinli kökler
dışına çıkan her istek 403 döner. Ayrıntı ve curl örnekleri: `DOSYA_API_TESTLERI.md`.

## Git ve Terminal (`server/git/`, `server/terminal/`, `client/git/`, `client/terminal/`)

- **Git**: `/api/git/...` uçları git'i OpenCode'un çalıştığı proot Ubuntu içinde Termux üzerinden çalıştırır
  (`TermuxGitRunner`). Gereken: Ubuntu'da `apt install git`, bir kez `git config --global user.name/user.email`;
  push/pull için SSH anahtarı ya da kimlik bilgisi kaydedici (parola sorusu kapalıdır, eksikse hata döner).
  Pull yalnızca ileri sarar (`--ff-only`); push'tan önce kumanda onay sorar.
- **Terminal**: kabuk OpenCode'un PTY API'siyle (`/api/pty`) sunucuda açılır; GenCode bunu
  `WS /api/terminals/{id}/connect` olarak token korumalı şekilde kumandaya taşır. Terminal sunucuda yaşar:
  kumanda kopup geri gelince aynı kabuğa bağlanır ve ekran saklanan çıktıdan yeniden kurulur. Kumandadaki
  ekran küçük bir VT100/xterm öykünücüsüdür (`TerminalEmulator`). PTY API'si olmayan eski OpenCode
  sürümlerinde "OpenCode'u güncelle" hatası gösterilir.

## Eşleştirme (QR)

**Sunucu (tablet):** Sunucu ekranındaki *Eşleştirme* kartında **Eşleştir** QR kodu gösterir. İçerik:
`{"v":1,"name":"<cihaz adı>","hosts":["100.x.x.x","192.168.x.x"],"port":8080,"token":"<token>"}`
(Tailscale IP'si listenin başında). QR görünürken ekran görüntüsü engellenir (FLAG_SECURE) ve 2 dk sonra gizlenir.
**Token'ı yenile** yeni token üretir; çalışan sunucu token'ı her istekte güncel değerden okuduğu için eski token
durdurmadan anında geçersiz olur ve kumandalar yeniden eşleşmek zorunda kalır.

**Kumanda (telefon):** Kayıtlı tablet yoksa "Tabletteki QR kodu okut" ekranı açılır (elle IP/port/token girişi de var).
Birden fazla tablet kaydedilebilir. Bağlanırken `hosts` sırayla denenir (`GET /health`), ilk yanıt veren kullanılır, sonra
token `/status` ile doğrulanır. Hata: "Tablet kapalı olabilir veya Tailscale bağlı değil." (token reddedilirse ayrı bir uyarı).

| Dosya | Görev |
|---|---|
| `core/pairing/PairingPayload.kt` | QR JSON'u: üretme, ayrıştırma, doğrulama |
| `core/pairing/PairedServerRepository.kt` | Eşleşmiş tabletlerin şifreli deposu |
| `core/pairing/AndroidSecureStorage.kt` | Android Keystore AES-256-GCM + SharedPreferences |
| `client/connection/ConnectionManager.kt`, `OkHttpServerProbe.kt` | Sıralı host denemesi, bağlantı durumu |
| `client/PairingScreen.kt`, `ClientHomeScreen.kt`, `ClientViewModel.kt` | QR okuma (zxing-android-embedded), elle giriş, tablet listesi |
| `server/pairing/PairingCard.kt`, `QrCodeGenerator.kt` | QR üretme (zxing core), Eşleştir / Token'ı yenile |

Bilinen sınır: token yenilenmeden önce açılmış uzun ömürlü bir SSE (`/api/events`) bağlantısı, kopana kadar açık kalabilir;
yeni istekler eski token ile reddedilir.

## CI (GitHub Actions)

`.github/workflows/android.yml` her push ve pull request'te şunları yapar:

- `./gradlew :app:testDebugUnitTest` ile tüm birim testlerini çalıştırır, raporları `test-raporlari` artifact'ı olarak yükler.
- `./gradlew :app:assembleDebug` ile debug APK'yı derler ve `gencode-debug-apk` artifact'ı olarak yükler (Actions sekmesi → ilgili çalıştırma → Artifacts). Debug APK yalnızca test içindir ve herkese açık bir sürüm olarak yayımlanmaz.
- `./gradlew :app:assembleRelease` ile R8 ile küçültülmüş release derlemesi yapar. Repo secret'larında `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` tanımlıysa (eski `ANDROID_` önekli adlar da olur) APK imzalanır, imzası `apksigner verify` ile doğrulanır ve `gencode-release-apk` artifact'ı olarak yüklenir; secret yoksa yalnızca derlemenin geçtiği sınanır. Gradle imza bilgisini yalnızca `GENCODE_KEYSTORE_FILE`, `GENCODE_KEYSTORE_PASSWORD`, `GENCODE_KEY_ALIAS`, `GENCODE_KEY_PASSWORD` ortam değişkenlerinden okur; keystore repoya konmaz.
- `main`'e her push'ta imzalı release APK'yı `release-latest` ön sürümüne koyar (yalnızca secret'lar tanımlıysa). **Günlük kullanım için bu APK'yı kur.**
- `v*` biçiminde bir etiket gönderildiğinde (ör. `git tag v0.1.0 && git push origin v0.1.0`) imzalı APK'yı GitHub Release'e ekler.

## Debug APK güncelleme ve uzaktan aç/kapa

- **Debug APK yalnızca test içindir:** Debug APK, derlendiği makinenin (CI'da her çalıştırmada yeni) Android debug anahtarıyla imzalanır. Eskiden repoda duran sabit `app/debug.keystore` kaldırıldı: herkese açık bir anahtarla imzalı APK'yı günlük kullanan birine, aynı anahtarla imzalanmış zararlı bir APK "güncelleme" olarak kurulup eşleşme token'ını ve diğer sırları okuyabilirdi. Günlük kullanım için gizli anahtarla imzalı release APK'sını (`release-latest`) kullan; debug sürümü (`com.gencode.app.debug`) ayrı bir uygulama olarak kurulur, release'e geçince yeniden eşleştirmen gerekir.
- **Yerel ağ erişimi:** Sunucu varsayılan olarak yalnızca Tailscale ve aynı cihazdan gelen istekleri kabul eder ve QR'a yalnızca Tailscale adresini koyar; kumanda da token'ı yerel ağ adreslerine göndermez. Yerel ağ (Wi-Fi) trafiği şifresiz olduğundan token aynı ağdaki biri tarafından yakalanabilir. Gerekirse Sunucu ekranındaki "Yerel ağdan (Wi-Fi) bağlantıya izin ver" seçeneğini açıp yeniden eşleştir; yalnızca güvendiğin ağlarda kullan.
- **Uzaktan durdur / başlat:** Kumanda → Sunucular ekranındaki "Sunucuyu uzaktan yönet" kartı tabletteki OpenCode'u ve izlemeyi durdurur / yeniden başlatır (`POST /api/power/stop`, `POST /api/power/start`, `GET /api/power`; Bearer token ister). API (Ktor) açık kalır ki tekrar başlatılabilsin. Tailscale'e dokunulmaz (Android başka bir uygulamanın VPN'ini kapatamaz). Kapalıyken OpenCode'a giden istekler otomatik başlatmayı tetiklemez, `server_stopped` hatası döner.
