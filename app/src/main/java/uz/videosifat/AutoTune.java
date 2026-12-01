package uz.videosifat;

import android.graphics.Bitmap;

import java.util.ArrayList;
import java.util.List;

/** Bir nechta kadr asosida yorug'lik, oq balansi va shovqin darajasini baholaydi. */
final class AutoTune {
    private static final int BS = 32;              // shovqin o'lchanadigan blok o'lchami
    private static final int MAX_BLOCKS = 260;     // bitta kadrdan olinadigan bloklar soni

    private final long[] hist = new long[256];
    private double sumR, sumG, sumB;
    private long midCount;
    private final List<int[]> blocks = new ArrayList<int[]>();

    void addFrame(Bitmap frame) {
        int w = frame.getWidth(), h = frame.getHeight();
        if (w < 16 || h < 16) return;
        // gistogramma va rang: butun kadr bo'ylab siyrak to'r
        int step = Math.max(1, Math.max(w, h) / 320);
        int[] row = new int[w];
        for (int y = step / 2; y < h; y += step) {
            frame.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = step / 2; x < w; x += step) {
                int p = row[x];
                int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
                int lum = (299 * r + 587 * g + 114 * b + 500) / 1000;
                hist[lum]++;
                if (lum > 30 && lum < 225) {
                    sumR += r;
                    sumG += g;
                    sumB += b;
                    midCount++;
                }
            }
        }
        // shovqin tahlili uchun kadr bo'ylab bloklar saqlab qo'yiladi (yoritish parametrlari ma'lum bo'lgach hisoblanadi)
        int nx = w / BS, ny = h / BS;
        if (nx < 1 || ny < 1) return;
        int skip = Math.max(1, (int) Math.ceil(Math.sqrt(nx * ny / (double) MAX_BLOCKS)));
        for (int by = 0; by < ny; by += skip) {
            for (int bx = 0; bx < nx; bx += skip) {
                int[] px = new int[BS * BS];
                frame.getPixels(px, 0, BS, bx * BS, by * BS, BS, BS);
                blocks.add(px);
            }
        }
    }

    private float percentile(double p, long total) {
        long acc = 0;
        for (int i = 0; i < 256; i++) {
            acc += hist[i];
            if (acc >= p * total) return i / 255f;
        }
        return 1f;
    }

    private static float pick(float[] values, int count, double fraction) {
        float[] v = java.util.Arrays.copyOf(values, count);
        java.util.Arrays.sort(v);
        return v[Math.min(count - 1, (int) (count * fraction))];
    }

    Analysis result() {
        Analysis a = new Analysis();
        long total = 0;
        for (long v : hist) total += v;
        if (total == 0) return a;
        float lo = percentile(0.005, total), med = percentile(0.5, total), hi = percentile(0.995, total);
        a.median = med;
        a.black = Math.min(lo, 0.10f) * 0.9f;
        a.white = Math.min(1f, Math.max(hi * 1.03f, 0.45f));
        float nm = Math.min(Math.max((med - a.black) / (a.white - a.black), 0.02f), 0.98f);
        float gamma = (float) (Math.log(0.45) / Math.log(nm));
        // qorong'ini ochish erkin, yorug' sahnani qoraytirish esa cheklangan
        gamma = Math.min(Math.max(gamma, 0.5f), 1.15f);
        a.gamma = 1f + (gamma - 1f) * 0.9f;
        if (midCount > 0) {
            double mr = sumR / midCount, mg = sumG / midCount, mb = sumB / midCount;
            double avg = (mr + mg + mb) / 3.0;
            double[] m = {mr, mg, mb};
            for (int i = 0; i < 3; i++) {
                double k = 1.0 + (avg / Math.max(m[i], 1.0) - 1.0) * 0.5;
                a.wb[i] = (float) Math.min(Math.max(k, 0.75), 1.35);
            }
        }
        measureNoise(a);
        return a;
    }

    /**
     * Shovqin yoritilgan tasvirda o'lchanadi (filtrlar ham o'sha yerda ishlaydi): bir tekis bloklar ichidagi
     * yorqinlik tarqoqligi. To'liq o'lchamda (16x16) va 4 marta kichraytirilgan holda (8x8) o'lchab,
     * ularning nisbatidan shovqinning donadorligi topiladi.
     */
    private void measureNoise(Analysis a) {
        if (blocks.size() < 12) return;
        // yoritish jadvali: 0..255 -> yoritilgan qiymat (kanal ko'paytuvchisisiz)
        float[] lut = new float[256];
        for (int i = 0; i < 256; i++) {
            float v = Math.min(Math.max((i / 255f - a.black) / (a.white - a.black), 0f), 1f);
            lut[i] = (float) Math.pow(v, a.gamma);
        }
        float[] fine = new float[blocks.size() * 4];
        float[] coarse = new float[blocks.size()];
        int nf = 0, nc = 0;
        float[] lum = new float[BS * BS];
        float[] small = new float[64];
        for (int[] px : blocks) {
            double mean = 0;
            for (int i = 0; i < px.length; i++) {
                int p = px[i];
                float r = Math.min(lut[(p >> 16) & 255] * a.wb[0], 1f);
                float g = Math.min(lut[(p >> 8) & 255] * a.wb[1], 1f);
                float b = Math.min(lut[p & 255] * a.wb[2], 1f);
                lum[i] = 0.299f * r + 0.587f * g + 0.114f * b;
                mean += lum[i];
            }
            mean /= px.length;
            if (mean < 0.06 || mean > 0.94) continue; // qirqilgan qora/oq joylarda shovqin ko'rinmaydi
            for (int q = 0; q < 4; q++) fine[nf++] = std(lum, BS, (q & 1) * 16, (q >> 1) * 16, 16);
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    float s = 0;
                    for (int j = 0; j < 4; j++) for (int i = 0; i < 4; i++) s += lum[(y * 4 + j) * BS + x * 4 + i];
                    small[y * 8 + x] = s / 16f;
                }
            }
            coarse[nc++] = std(small, 8, 0, 0, 8);
        }
        if (nc < 8) return;
        float sFine = pick(fine, nf, 0.20), sCoarse = pick(coarse, nc, 0.20);
        // kalit kadrlar odatdagi kadrlardan biroz shovqinliroq siqiladi, shuning uchun 0.75
        a.sigma = Math.min(Math.max(0.75f * sFine, 0.003f), 0.07f);
        float r = Math.min(Math.max(sCoarse / Math.max(sFine, 1e-4f), 0.26f), 0.92f);
        // model: sigma(x) ~ 1/sqrt(1 + x^2/L^2);  r = sigma(4)/sigma(1)  =>  L^2 = (16 r^2 - 1) / (1 - r^2)
        a.grain2 = Math.min(Math.max((16f * r * r - 1f) / (1f - r * r), 0f), 60f);
    }

    private static float std(float[] v, int stride, int x0, int y0, int n) {
        double s = 0, s2 = 0;
        for (int y = 0; y < n; y++) {
            int o = (y0 + y) * stride + x0;
            for (int x = 0; x < n; x++) {
                float t = v[o + x];
                s += t;
                s2 += t * t;
            }
        }
        double m = s / (n * n);
        return (float) Math.sqrt(Math.max(0, s2 / (n * n) - m * m));
    }
}
