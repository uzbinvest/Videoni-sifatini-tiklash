package uz.videosifat;

/** Shaderlarga beriladigan yakuniy qiymatlar: tahlil natijasi + foydalanuvchi sozlamalari. */
final class Tuning {
    float black, white, gamma;
    final float[] wb = new float[3];
    boolean denoise;
    float sigmaY, sigmaC, blend, thresh;
    float sharp, gate, contrast, sat;

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /**
     * @param denoise 0..1 (0.6 - avto), 0 = o'chirilgan
     * @param sharp   0..1 (0.5 - avto)
     * @param light   0..1.5 (1 - avto tuzatish to'liq qo'llanadi, 0 - tegilmaydi)
     * @param color   0..1.5 (1 - avto)
     */
    static Tuning compute(Analysis a, float denoise, float sharp, float light, float color) {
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
        t.sat = 1f + 0.12f * color;
        t.contrast = 0.15f * Math.min(light, 1f);

        // yoritishdan keyingi shovqin darajasi: yoritish shovqinni ham kuchaytiradi
        float nm = clamp((a.median - t.black) / (t.white - t.black), 0.02f, 0.98f);
        float gain = t.gamma * (float) Math.pow(nm, t.gamma - 1f) / (t.white - t.black);
        float so = clamp(a.sigma * gain, 0.002f, 0.06f);

        t.denoise = denoise > 0.02f;
        float m = denoise / 0.6f;
        t.sigmaY = clamp(2.2f * so * m, 0.006f, 0.09f);
        t.sigmaC = 2.6f * t.sigmaY;
        t.blend = Math.min(0.42f + 0.55f * denoise, 0.86f);
        // past bo'sag'a: harakatdagi joylarda "iz" qolmasligi uchun vaqt bo'yicha aralashtirish ehtiyotkor
        t.thresh = clamp(1.6f * so * m, 0.012f, 0.09f);

        t.sharp = sharp * 1.6f;
        t.gate = 0.004f + (t.denoise ? 0.25f : 0.8f) * so;
        return t;
    }
}
