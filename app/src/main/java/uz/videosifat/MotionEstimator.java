package uz.videosifat;

/**
 * Ikki ketma-ket kadrning kichraytirilgan yorqinlik rasmlari orasidagi umumiy siljishni topadi
 * (qo'l titrashi, kameraning sekin harakati). Avval dag'al to'liq qidiruv, keyin Lukas-Kanade usulida aniqlashtirish.
 */
final class MotionEstimator {
    private final int w, h, cw, ch;
    private final float[] prev, cur, prevC, curC;
    private boolean hasPrev;

    /** Natija: joriy kadr mazmuni oldingi kadrga nisbatan (dx, dy) pikselga (kichik rasm o'lchovida) siljigan. */
    float dx, dy;
    /** Siljishga ishonsa bo'ladimi (sahna almashganda yoki juda keskin harakatda false). */
    boolean valid;

    MotionEstimator(int w, int h) {
        this.w = w;
        this.h = h;
        cw = w / 2;
        ch = h / 2;
        prev = new float[w * h];
        cur = new float[w * h];
        prevC = new float[cw * ch];
        curC = new float[cw * ch];
    }

    private void coarse(float[] src, float[] dst) {
        for (int y = 0; y < ch; y++) {
            int o = 2 * y * w;
            for (int x = 0; x < cw; x++) {
                int i = o + 2 * x;
                dst[y * cw + x] = 0.25f * (src[i] + src[i + 1] + src[i + w] + src[i + w + 1]);
            }
        }
    }

    /**
     * @param rgba   glReadPixels natijasi (RGBA, qator-qator), yorqinlik R kanalida
     * @param stride bir piksel uchun baytlar soni (4)
     */
    void push(java.nio.ByteBuffer rgba, int stride) {
        System.arraycopy(cur, 0, prev, 0, cur.length);
        System.arraycopy(curC, 0, prevC, 0, curC.length);
        for (int i = 0, n = w * h; i < n; i++) cur[i] = (rgba.get(i * stride) & 0xFF) / 255f;
        coarse(cur, curC);
        estimate();
    }

    /** Sinovlar uchun: yorqinlik qiymatlari to'g'ridan-to'g'ri beriladi (0..1). */
    void push(float[] luma) {
        System.arraycopy(cur, 0, prev, 0, cur.length);
        System.arraycopy(curC, 0, prevC, 0, curC.length);
        System.arraycopy(luma, 0, cur, 0, cur.length);
        coarse(cur, curC);
        estimate();
    }

    void reset() {
        hasPrev = false;
    }

    private void estimate() {
        dx = dy = 0f;
        if (!hasPrev) {
            hasPrev = true;
            valid = false;
            return;
        }
        // 1) dag'al qidiruv: yarim o'lchamda +-R piksel
        final int R = Math.max(2, Math.min(7, Math.min(cw, ch) / 6));
        int bestX = 0, bestY = 0;
        double best = Double.MAX_VALUE, zero = 0;
        for (int sy = -R; sy <= R; sy++) {
            for (int sx = -R; sx <= R; sx++) {
                double sad = 0;
                for (int y = R; y < ch - R; y += 2) {
                    int o = y * cw, po = (y - sy) * cw - sx;
                    for (int x = R; x < cw - R; x += 2) sad += Math.abs(curC[o + x] - prevC[po + x]);
                }
                // nolga yaqin siljishga ozgina ustunlik: shovqinli tekis sahnada tasodifiy sakrashlar bo'lmasin
                sad *= 1.0 + 0.004 * (Math.abs(sx) + Math.abs(sy));
                if (sx == 0 && sy == 0) zero = sad;
                if (sad < best) {
                    best = sad;
                    bestX = sx;
                    bestY = sy;
                }
            }
        }
        float sx = 2f * bestX, sy = 2f * bestY;
        // 2) aniqlashtirish: to'liq kichik rasmda Lukas-Kanade (piksel ulushlarigacha)
        final int m = 2 * R + 3;
        double residual = 0;
        for (int iter = 0; iter < 4; iter++) {
            double a = 0, b = 0, c = 0, p = 0, q = 0, res = 0;
            int count = 0;
            int ix = (int) Math.floor(sx), iy = (int) Math.floor(sy);
            float fx = sx - ix, fy = sy - iy;
            for (int y = m; y < h - m; y += 2) {
                for (int x = m; x < w - m; x += 2) {
                    int i = y * w + x;
                    // oldingi kadrning (x - s) nuqtasidagi qiymati (ikki chiziqli interpolyatsiya)
                    int j = (y - iy) * w + (x - ix);
                    float v00 = prev[j], v10 = prev[j - 1], v01 = prev[j - w], v11 = prev[j - w - 1];
                    float pv = (v00 * (1 - fx) + v10 * fx) * (1 - fy) + (v01 * (1 - fx) + v11 * fx) * fy;
                    float gx = 0.5f * (cur[i + 1] - cur[i - 1]), gy = 0.5f * (cur[i + w] - cur[i - w]);
                    float it = cur[i] - pv;
                    a += gx * gx;
                    b += gx * gy;
                    c += gy * gy;
                    p += gx * it;
                    q += gy * it;
                    res += Math.abs(it);
                    count++;
                }
            }
            residual = count > 0 ? res / count : 1;
            double det = a * c - b * b;
            if (det < 1e-9 * count * count || count == 0) break;
            // cur(x) = prev(x - s): qoldiq it = -grad . ds  =>  ds = -(A^-1) (p, q)
            float ux = (float) (-(c * p - b * q) / det), uy = (float) (-(a * q - b * p) / det);
            ux = Math.max(-1.5f, Math.min(1.5f, ux));
            uy = Math.max(-1.5f, Math.min(1.5f, uy));
            sx += ux;
            sy += uy;
            if (Math.abs(ux) < 0.01f && Math.abs(uy) < 0.01f) break;
        }
        float limit = 2f * R + 1.5f;
        valid = residual < 0.10 && Math.abs(sx) <= limit && Math.abs(sy) <= limit;
        if (valid) {
            dx = sx;
            dy = sy;
        }
    }
}
