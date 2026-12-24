# Hotspot Monitor (Android)

Telefonun internetini Wi-Fi Direct + proxy ile paylaşır; bağlı cihazları, girilen siteleri ve
kullanılan uygulamaları gösterir; geçen trafiği `İndirilenler/HotspotMonitor/hotspot_YYYY-MM-DD.csv`
dosyasına kaydeder.

## Kurulum
[Son sürümü indir](https://github.com/technostyle400-creator/hotspot-monitor/releases/latest/download/HotspotMonitor.apk)

## Bağlanan cihazda
Wi-Fi ağına bağlanın → ağ ayarları → Proxy: **Manuel**, sunucu `192.168.49.1`, port `8282`
(veya Otomatik: `http://192.168.49.1:8282/proxy.pac`).

## Güncelleme
Uygulama her açılışta `version.json` dosyasını kontrol eder. `force: true` ise güncelleme zorunludur.
Yeni sürüm: `app/build.gradle` içinde `versionCode`/`versionName` artırın, sonra:

```powershell
.\release.ps1 -Notes "Neler değişti"
```

İmza anahtarı depoda değildir (`%USERPROFILE%\.android\hotspot-monitor-release.jks`, şifreler
`%USERPROFILE%\.gradle\gradle.properties`). Bu dosyaları yedekleyin; kaybolursa güncelleme yayınlanamaz.

## Not
HTTPS içeriği görünmez, sadece alan adı görünür. Ağınızı kullananları kayıt tuttuğunuz konusunda bilgilendirin.
