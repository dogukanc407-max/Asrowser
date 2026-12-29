# Tarayıcı (Android)

GeckoView (Firefox motoru) kullanan, eklenti destekli tarayıcı. Android 10+ ve arm64 telefon gerekir.

## APK alma (GitHub ile, bilgisayara program kurmadan)
1. github.com'da yeni bir depo aç.
2. Zip'i aç, `tarayici` klasörünün **içindekileri** depoya yükle. `.github` klasörü gizli sayılır;
   yüklenmediyse "Add file > Create new file" ile `.github/workflows/build.yml` dosyasını elle oluştur.
3. "Actions" sekmesinde "APK derle" işinin bitmesini bekle.
4. Alttaki `tarayici-apk` dosyasını indir, zip'i aç, APK'yı telefona kur.

Android Studio kullanıyorsan klasörü açıp Run'a basman yeterli.

## Özellikler
Sekmeler, gizli sekme, yer imleri, geçmiş (uzun bas: tek kaydı sil), indirme, izleyici engelleme,
menüden uBlock Origin kurulumu, addons.mozilla.org'dan eklenti kurma ve yönetme.

## Sınırlar
- Chrome Web Mağazası eklentileri çalışmaz; yalnızca Firefox eklentileri.
- Eklentiler gizli sekmelerde kapalıdır.
- Uygulama kapanınca açık sekmeler geri gelmez.
