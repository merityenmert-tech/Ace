# Asistan 0.3 (Android)

Ekranda yüzü olan, sesle çalışan, telefonu kontrol edebilen kişisel yapay zekâ asistanı.

## Neler yapar
- **Yüz:** Ekranın üstünde sürüklenebilir animasyonlu yüz. Dokun → dinler, düşünürken/konuşurken ifadesi değişir. Basılı tut → uygulamayı açar.
- **Hızlı cevap:** Akışlı (streaming) cevap; ilk cümle bitince sesli okumaya başlar. Sürekli sohbet: cevaptan sonra tekrar dinler.
- **İnternet araştırması:** `web_search`, `fetch_url`.
- **Kod yazma:** Kodu sohbette gösterir (basılı tutup kopyala), istenirse `Belgeler/Asistan` klasörüne dosya olarak kaydeder. Ayarlardan ayrı "kod modeli" seçilebilir.
- **Mesaj / arama:** `send_whatsapp`, `send_sms`, `call_phone`, `find_contact` (rehberden isimle). Göndermeden önce ekranda **Evet/Hayır** onayı (sesle "evet/hayır" da olur).
- **Telefon kontrolü (Erişilebilirlik):** `read_screen`, `tap_text`, `tap_index`, `tap_xy`, `type_text`, `scroll`, `press_key` (geri, ana ekran, bildirimler, hızlı ayarlar, kilit, ekran görüntüsü). Şifre alanlarını okumaz/yazmaz.
- **Sistem:** uygulama aç, ses, fener, parlaklık, alarm, takvim, plan/hatırlatıcı, ayarlar, pil/saat bilgisi.
- **Yerel model:** İnternetsiz çalışma için `.task` modeli (ayarlardan indir veya seç).
- **Mesaj yakalama:** WhatsApp/Telegram/Instagram bildirimleri + SMS (isteğe bağlı otomatik cevap).

## İlk kurulum
1. Ayarlar → sunucu adresi + API anahtarı gir (ör. Groq).
2. Ayarlar → **Kurulum ve izinler**: tüm ✅'leri aç.
   - Android 13+: Erişilebilirlik/Bildirim erişimi kilitliyse "Uygulama bilgisi" → ⋮ → **Kısıtlanmış ayarlara izin ver**.
3. Ana ekranda **Yüz** → yüz ekrana gelir. Dokun ve konuş: "Ahmet'e WhatsApp'tan akşam geliyorum yaz", "YouTube'u aç", "dolar kaç oldu araştır", "Python ile hesap makinesi yaz".

## Güncelleme sorunu olmasın
- Repoda sabit imza anahtarı var (`app/asistan.keystore`); her derleme aynı anahtarla imzalanır → yeni APK eskinin üstüne sorunsuz kurulur.
- Her sürümde `app/build.gradle` içinde `versionCode` artırılmalı.
- **Bir kereye mahsus:** 0.2 (başka anahtarla imzalı) telefondaysa önce kaldır, sonra 0.3'ü kur. Bundan sonraki tüm sürümler üstüne kurulur.

## Derleme (GitHub Actions)
Depoya yükle → Actions → "APK derle" → `Asistan-APK` çıktısını indir (`Asistan-0.3.apk`). Yerelde: JDK 17 + Android SDK 35 ile `gradle assembleRelease`.

## Yapı
`FaceService` (yüz, ses, sohbet akışı) · `FaceView` · `Agent` (akışlı ajan döngüsü) · `ToolRegistry` / `DeviceTools` / `AppTools` / `WebTools` (araçlar) · `AsistanAccessibility` (ekran kontrolü) · `Confirmer` (onay) · `LlmClient` · `LocalLlm` · `SetupActivity` · `MainActivity` / `SettingsActivity` · `NotifierService`, `SmsReceiver`, `MsgDb`, `PlanAlarms`.
