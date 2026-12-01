package uz.videosifat;

/** Shaderlarga beriladigan yakuniy qiymatlar: tahlil natijasi + foydalanuvchi sozlamalari. */
final class Tuning {
    static final int LEVELS = 4;

    float black, white, gamma;
    final float[] wb = new float[3];
    boolean denoise;
    /** Vaqt bo'yicha jamlash: harakat bo'sag'asi va eng ko'p jamlanadigan kadrlar soni. */
    float thresh;
    int maxFrames;
    /** Fazoviy filtr bosqichlari: qadam 1, 2, 4, 8 piksel. */
    final float[] sigmaY = new float[LEVELS], sigmaC = new float[LEVELS];
    float sharp, gate, contrast, sat;
    /** Asl mayda yorqinlik to'qimasining qaytariladigan ulushi. */
    float grain;
    /** Neyron tarmoq natijasining ulushi (0 = AI o'chirilgan). */
    float aiMix;

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float gain(Analysis a, float black, float white, float gamma) {
        float nm = clamp((a.median - black) / (white - black), 0.02f, 0.98f);
        return gamma * (float) Math.pow(nm, gamma - 1f) / (white - black);
    }

    /**
     * @param denoise 0..1 (0.6 - avto), 0 = o'chirilgan
     * @param sharp   0..1 (0.5 - avto)
     * @param light   0..1.5 (1 - avto tuzatish to'liq qo'llanadi, 0 - tegilmaydi)
     * @param color   0..1.5 (1 - avto)
     * @param ai      0..1 neyron tarmoq natijasining ulushi (0 - o'chirilgan)
     */
    static Tuning compute(Analysis a, float denoise, float sharp, float light, float color, float ai) {
        Tuning t = new Tuning();
        t.black = clamp(a.black * light, 0f, 0.3f);
        t.white = clamp(1f + (a.white - 1f) * light, t.black + 0.2f, 1f);
        t.gamma = clamp(1f + (a.gamma - 1f) * light, 0.4f, 1.3f);
        float c = Math.min(color, 1f);
        float ysum = 0f;
        float[] lum = {0.299f, 0.587f, 0.114f};
        for (int i = 0; i < 3; i++) {
            t.wb[i] = 1f + (a.wb[i] - 1f) * c;
            ysum += t.wb[i] * lum[i];
        }
        for (int i = 0; i < 3; i++) t.wb[i] /= ysum;
        t.sat = 1f + 0.08f * color;
        t.contrast = 0.10f * Math.min(light, 1f);

        // Shovqin avto yoritilgan tasvirda o'lchangan; yoritish kuchi o'zgarsa, shovqin ham shunga mos o'zgaradi.
        float ratio = gain(a, t.black, t.white, t.gamma) / gain(a, a.black, a.white, a.gamma);
        float s = clamp(a.sigma * clamp(ratio, 0.2f, 2f), 0.003f, 0.07f);

        t.denoise = denoise > 0.02f;
        float m = denoise / 0.6f;
        // harakat bo'sag'asi ~1/4 masshtabdagi shovqinga bog'langan (hududiy farq shu masshtabda o'lchanadi)
        t.thresh = clamp(3.0f * s * a.falloff(4f) * Math.min(m, 1.5f), 0.01f, 0.16f);
        t.maxFrames = t.denoise ? Math.max(2, Math.min(8, Math.round(3f + 8.4f * denoise))) : 0;
        for (int i = 0; i < LEVELS; i++) {
            float e = s * a.falloff(1 << i);
            // yorqinlik ehtiyotkor tekislanadi (aks holda "chizilgan" ko'rinish paydo bo'ladi), rang - kuchliroq
            t.sigmaY[i] = clamp(1.2f * e * m, 0.002f, 0.2f);
            t.sigmaC[i] = clamp(4.0f * e * m, 0.004f, 0.4f);
        }

        t.sharp = sharp * 1.2f;
        t.grain = t.denoise ? 0.15f : 0f;
        t.aiMix = clamp(ai, 0f, 1f);
        if (t.aiMix > 0.01f) {
            // neyron tarmoq natijasi o'zi tiniq: qo'shimcha aniqlik kuchaytirishi kamaytiriladi
            t.sharp *= 1f - 0.6f * t.aiMix;
            t.grain *= 1f - 0.4f * t.aiMix;
        }
        // filtrdan keyin qolgan shovqin kuchaytirilmasligi uchun aniqlik bo'sag'asi
        t.gate = 0.003f + (t.denoise ? 0.12f : 0.8f) * s;
        return t;
    }
}
