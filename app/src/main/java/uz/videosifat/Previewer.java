package uz.videosifat;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.net.Uri;
import android.opengl.GLES20;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Videoning bitta joyidan bir nechta kadrni xuddi eksportdagi zanjirdan o'tkazib, "oldin/keyin" rasmlarini beradi. */
final class Previewer {
    static final class Frames {
        Bitmap before, after;
    }

    private Previewer() {}

    /**
     * @param warmup nechta ketma-ket kadrga ishlov berilishi (vaqt bo'yicha filtr to'liq ishlashi uchun)
     */
    static Frames render(Context ctx, Uri uri, VideoInfo video, Tuning tuning, long timeUs, int warmup, AiEnhancer ai) throws IOException {
        int w = video.width & ~1, h = video.height & ~1;
        EglCore egl = null;
        FrameSource source = null;
        try {
            egl = new EglCore(null, w, h);
            GlPipeline pipeline = new GlPipeline(ctx.getResources(), w, h);
            source = new FrameSource(ctx, uri, pipeline.oesTexture, timeUs);
            float[] matrix = new float[16];
            int frames = 0, idle = 0;
            while (frames < warmup) {
                int r = source.step(matrix);
                if (r == FrameSource.FRAME) {
                    // neyron tarmoq sekin: oraliq kadrlar usiz o'tadi, faqat oxirgi kadr u bilan qayta chiziladi
                    pipeline.process(matrix, tuning, null);
                    frames++;
                    idle = 0;
                } else if (r == FrameSource.END) {
                    break;
                } else if (++idle > 1500) {
                    break;
                }
            }
            if (frames == 0) throw new IOException("no frame decoded for preview");
            if (ai != null && tuning.aiMix > 0.01f) pipeline.redrawWithAi(tuning, ai);
            GlPipeline.checkError("preview");
            Frames out = new Frames();
            out.after = read(w, h, video.rotation);
            pipeline.drawOriginal(matrix);
            out.before = read(w, h, video.rotation);
            return out;
        } finally {
            if (source != null) source.release();
            if (egl != null) egl.release();
        }
    }

    private static Bitmap read(int w, int h, int rotation) {
        ByteBuffer buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1);
        GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf);
        buf.rewind();
        Bitmap raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        raw.copyPixelsFromBuffer(buf);
        // GL satrlari pastdan yuqoriga: aylantirib, video burilishini qo'llaymiz va ekran uchun kichraytiramiz
        Matrix m = new Matrix();
        m.postScale(1f, -1f);
        if (rotation != 0) m.postRotate(rotation);
        float s = Math.min(1f, 1600f / Math.max(w, h));
        if (s < 1f) m.postScale(s, s);
        Bitmap out = Bitmap.createBitmap(raw, 0, 0, w, h, m, true);
        if (out != raw) raw.recycle();
        return out;
    }
}
