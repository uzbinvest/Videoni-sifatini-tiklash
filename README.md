# Video Sifat

Old kamerada yoki yomon yorug'likda olingan xira, shovqinli videolarni tiniqlashtiradigan Android ilova (Android 5.0+).

## Nima qiladi

1. **Yorug'lik va rang** - video bo'ylab bir nechta kadr tahlil qilinadi: qora/oq nuqta, gamma va oq balansi avtomatik tanlanadi.
2. **Shovqinni kamaytirish** - chegaralarni saqlaydigan fazoviy filtr (rang shovqini kuchliroq tekislanadi) va
   harakat yo'q joylarda qo'shni kadrlarni birlashtiradigan vaqt bo'yicha filtr.
3. **Aniqlik** - ikki masshtabli "unsharp mask"; qolgan shovqin kuchaytirilmaydi.
4. Natija H.264 bilan qayta kodlanadi, ovoz o'zgarishsiz ko'chiriladi. Asl fayl o'zgarmaydi.

Hammasi telefonning GPU'sida (OpenGL ES 2.0 shaderlari, `app/src/main/res/raw`) bajariladi.

**Cheklov:** ilova yo'qolgan detallarni qayta yarata olmaydi - juda xira yoki fokusdan chiqqan video to'liq tiklanmaydi.

## Tuzilishi

| Fayl | Vazifasi |
|---|---|
| `AutoTune`, `Analysis`, `Tuning` | kadrlarni tahlil qilish va shader qiymatlarini hisoblash |
| `GlPipeline`, `EglCore` | GPU'dagi ishlov zanjiri |
| `FrameSource` | videoni dekodlab, kadrlarni teksturaga uzatish |
| `Exporter` | qayta kodlash va MP4 ga yozish |
| `Previewer` | "oldin/keyin" ko'rinishi (xuddi eksportdagi zanjir orqali) |

## Yig'ish

`main` tarmog'iga yuklanganda `.github/workflows/build.yml` APK'ni yig'ib, **Releases** bo'limiga `VideoSifat.apk` nomi bilan joylaydi.
Kompyuterda: Android Studio -> Build -> Build APK(s) yoki `gradle assembleRelease`.
