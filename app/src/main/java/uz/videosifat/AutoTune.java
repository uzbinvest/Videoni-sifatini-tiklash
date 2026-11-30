package uz.videosifat;

import android.graphics.Bitmap;

/** Bir nechta kadr asosida yorug'lik, oq balansi va shovqin darajasini baholaydi. */
final class AutoTune {
    private final long[] hist = new long[256];
    private double sumR, sumG, sumB;
    private long midCount;
    private final float[] sigmas = new float[32];
    private int sigmaCount;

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
        // shovqin: kadr bo'ylab 64x64 bloklarda Laplas filtri javobi; bir tekis (detalsiz) bloklar shovqinni ko'rsatadi
        final int bs = 64;
        int nx = w / bs, ny = h / bs;
        if (nx < 1 || ny < 1) return;
        int skip = Math.max(1, (int) Math.ceil(Math.sqrt(nx * ny / 160.0)));
        int[] px = new int[bs * bs];
        int[] lum = new int[bs * bs];
        float[] est = new float[nx * ny / (skip * skip) + nx + ny + 4];
        int count = 0;
        for (int by = 0; by < ny; by += skip) {
            for (int bx = 0; bx < nx; bx += skip) {
                frame.getPixels(px, 0, bs, bx * bs, by * bs, bs, bs);
                long sum = 0;
                for (int i = 0; i < px.length; i++) {
                    int p = px[i];
                    lum[i] = 299 * ((p >> 16) & 255) + 587 * ((p >> 8) & 255) + 114 * (p & 255); // x1000
                    sum += lum[i];
                }
                float mean = sum / (float) px.length / 1000f;
                if (mean < 14f || mean > 240f) continue; // qirqilgan qora/oq joylarda shovqin ko'rinmaydi
                long acc = 0;
                for (int y = 1; y < bs - 1; y++) {
                    int o = y * bs;
                    for (int x = 1; x < bs - 1; x++) {
                        int i = o + x;
                        acc += Math.abs(lum[i - bs] + lum[i + bs] + lum[i - 1] + lum[i + 1] - 4 * lum[i]);
                    }
                }
                float meanAbs = acc / (float) ((bs - 2) * (bs - 2)) / 1000f;
                // Gauss shovqini uchun: o'rtacha |L| = sigma * sqrt(20) * sqrt(2/pi)
                if (count < est.length) est[count++] = meanAbs / 4.4721f / 0.7979f / 255f;
            }
        }
        if (count >= 4 && sigmaCount < sigmas.length) {
            float[] e = java.util.Arrays.copyOf(est, count);
            java.util.Arrays.sort(e);
            sigmas[sigmaCount++] = e[count / 4];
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
        if (sigmaCount > 0) {
            float[] s = java.util.Arrays.copyOf(sigmas, sigmaCount);
            java.util.Arrays.sort(s);
            a.sigma = s[sigmaCount / 2];
        }
        return a;
    }
}
