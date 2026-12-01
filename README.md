# Video Sifat

Old kamerada yoki yomon yorug'likda olingan xira, shovqinli videolarni tiniqlashtiradigan Android ilova (Android 5.0+).

## Nima qiladi

1. **Yorug'lik va rang** - video bo'ylab bir nechta kadr tahlil qilinadi: qora/oq nuqta, gamma va oq balansi avtomatik tanlanadi.
2. **Shovqinni o'lchash** - yoritilgan kadrlarning bir tekis joylaridan shovqin kuchi va "donadorligi" aniqlanadi.
3. **Kadrlarni jamlash** - kameraning umumiy siljishi (qo'l titrashi) har kadrda topiladi va oldingi kadrlar shunga moslab
   joriy kadr bilan o'rtachalanadi (8 kadrgacha). Harakatlanayotgan obyektlar joyida jamlash qaytadan boshlanadi.
4. **Ko'p masshtabli fazoviy filtr** - chegaralarni saqlaydigan filtr 1, 2, 4, 8 piksel qadam bilan to'rt marta qo'llanadi:
   yirik donali rang dog'lari ham tekislanadi; yorqinlik ehtiyotkor, rang kuchliroq tozalanadi.
5. **Aniqlik** - ikki masshtabli "unsharp mask"; tabiiy ko'rinish uchun asl yorqinlik to'qimasidan ozgina qaytariladi.
6. **AI tiniqlashtirish (ixtiyoriy)** - tozalangan kadr yarim o'lchamga kichraytirilib, bo'lak-bo'lak Real-ESRGAN
   ("general v3", BSD-3 litsenziyasi) neyron tarmog'idan o'tkaziladi va natija asl kadr bilan aralashtiriladi.
   Model TensorFlow Lite orqali telefon GPU'sida ishlaydi (bo'lmasa - CPU'da, ancha sekin).
7. Natija H.264 bilan qayta kodlanadi, ovoz o'zgarishsiz ko'chiriladi. Asl fayl o'zgarmaydi.

Hammasi telefonning GPU'sida (OpenGL ES 2.0 shaderlari, `app/src/main/res/raw`) bajariladi.

**Cheklov:** ilova yo'qolgan detallarni qayta yarata olmaydi - juda xira yoki fokusdan chiqqan video to'liq tiklanmaydi.

## Tuzilishi

| Fayl | Vazifasi |
|---|---|
| `AutoTune`, `Analysis`, `Tuning` | kadrlarni tahlil qilish va shader qiymatlarini hisoblash |
| `GlPipeline`, `EglCore` | GPU'dagi ishlov zanjiri |
| `MotionEstimator` | kadrlar orasidagi kamera siljishini topish |
| `AiEnhancer` | neyron tarmoqni yuklash va ishga tushirish (`assets/enhance_x2_*.tflite`) |
| `FrameSource` | videoni dekodlab, kadrlarni teksturaga uzatish |
| `Exporter` | qayta kodlash va MP4 ga yozish |
| `Previewer` | "oldin/keyin" ko'rinishi (xuddi eksportdagi zanjir orqali) |

## Yig'ish

`main` tarmog'iga yuklanganda `.github/workflows/build.yml` APK'ni yig'ib, **Releases** bo'limiga `VideoSifat.apk` nomi bilan joylaydi.
Kompyuterda: Android Studio -> Build -> Build APK(s) yoki `gradle assembleRelease`.
