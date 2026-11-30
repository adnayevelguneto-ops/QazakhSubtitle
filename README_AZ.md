# Qazakh Subtitle (Android)

Bu Android layihəsi videodakı audio treki çıxarır və OpenAI Whisper API-yə `language=kk` parametri ilə göndərərək qazax dilində `.srt` subtitr yaradır.

## Vacib tələblər
- Android 8.0 (API 26) və ya daha yeni.
- İnternet bağlantısı.
- OpenAI API açarı. ChatGPT abunəliyi API istifadəsini avtomatik daxil etmir; API ayrıca ödənişlidir.
- Whisper API-yə göndərilən audio 25 MB-dan kiçik olmalıdır (bu ilkin versiya uzun audionu hissələrə bölmür).

## APK necə yığılır?
1. Bu layihəni GitHub-a yeni repository kimi yüklə.
2. GitHub-da **Actions** bölməsinə keç.
3. `Build Android APK` workflow-unu seç və **Run workflow** bas.
4. Bitdikdən sonra workflow run səhifəsində `QazakhSubtitle-debug-apk` artifact-ını yüklə.
5. ZIP-i aç; içində `app-debug.apk` olacaq. APK-nı Android telefonunda quraşdır.

## İstifadə
1. Tətbiqi aç.
2. Öz OpenAI API açarını daxil et.
3. Videonu seç.
4. “Qazaxca subtitr yarat” düyməsinə bas.
5. Hazır SRT faylını saxla.

## Məxfilik
Seçilmiş videonun yalnız audio treki çıxarılır və transkripsiya üçün OpenAI API-yə göndərilir. API açarı cihazda tətbiqin lokal parametrlərində saxlanılır. Bu, şəxsi istifadə üçün ilkin prototipdir; geniş yayım üçün API açarını mobil tətbiqdə saxlamaq təhlükəsiz arxitektura sayılmır və server-proxy qurmaq tövsiyə olunur.
