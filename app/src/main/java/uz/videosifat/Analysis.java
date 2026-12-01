package uz.videosifat;

/** Videoning avtomatik tahlili natijasi: yorug'lik darajalari, rang tusi va shovqin tavsifi. */
final class Analysis {
    float black = 0f, white = 1f, gamma = 1f, median = 0.45f;
    float[] wb = {1f, 1f, 1f};
    /** Avto yoritishdan KEYINGI tasvirdagi yorqinlik shovqini (st. og'ish, 0..1 shkalada, to'liq o'lchamda). */
    float sigma = 0.01f;
    /**
     * Shovqinning "donadorligi": korrelyatsiya uzunligining kvadrati (piksel^2). 0 - mayda (oq) shovqin,
     * kattaroq qiymat - yirik donali, dog'simon shovqin.
     */
    float grain2 = 4f;

    /** x marta kichraytirilgan tasvirda shovqin qanchaga kamayishi (to'liq o'lchamdagiga nisbatan). */
    float falloff(float x) {
        if (grain2 < 0.05f) return 1f / x;
        return (float) Math.sqrt((1f + 1f / grain2) / (1f + x * x / grain2));
    }
}
