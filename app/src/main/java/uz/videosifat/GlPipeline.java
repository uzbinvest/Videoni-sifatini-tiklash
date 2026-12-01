package uz.videosifat;

import android.content.res.Resources;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Kadrga ishlov berish zanjiri (joriy EGL kontekstida ishlaydi):
 * dekoder kadri -> yoritish -> kamera siljishini aniqlash -> kadrlarni vaqt bo'yicha jamlash ->
 * ko'p masshtabli fazoviy shovqin filtri -> aniqlik va rang -> chiqish sirti.
 */
final class GlPipeline {
    private static final float[] IDENTITY = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

    final int width, height;
    final int oesTexture;
    private final int pTone, pThumb, pDenoise, pTemporal, pFinish;
    private final int[] fbo = new int[5], tex = new int[5];   // 0: yoritilgan, 1-2: filtr bosqichlari, 3-4: jamlangan tarix
    private final int[] thumbFbo = new int[1], thumbTex = new int[1];
    private final int thumbW, thumbH;
    private final ByteBuffer thumbPixels;
    private final MotionEstimator motion;
    private final FloatBuffer quad;
    private int history = 0;
    private boolean firstFrame = true;

    GlPipeline(Resources res, int width, int height) {
        this.width = width;
        this.height = height;
        String vertex = load(res, R.raw.vertex);
        pTone = program(vertex, "#extension GL_OES_EGL_image_external : require\n#define SAMPLER samplerExternalOES\n" + load(res, R.raw.tone));
        pThumb = program(vertex, load(res, R.raw.thumb));
        pDenoise = program(vertex, load(res, R.raw.denoise));
        pTemporal = program(vertex, load(res, R.raw.temporal));
        pFinish = program(vertex, load(res, R.raw.finish));

        quad = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        quad.put(new float[] {-1, -1, 0, 0, 1, -1, 1, 0, -1, 1, 0, 1, 1, 1, 1, 1}).position(0);

        int[] t = new int[1];
        GLES20.glGenTextures(1, t, 0);
        oesTexture = t[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

        GLES20.glGenTextures(tex.length, tex, 0);
        GLES20.glGenFramebuffers(fbo.length, fbo, 0);
        for (int i = 0; i < tex.length; i++) target(tex[i], fbo[i], width, height);
        // harakatni baholash uchun kichraytirilgan nusxa (taxminan 4 marta kichik)
        int f = Math.min(width, height) >= 480 ? 4 : 2;
        thumbW = Math.max(16, width / f);
        thumbH = Math.max(16, height / f);
        GLES20.glGenTextures(1, thumbTex, 0);
        GLES20.glGenFramebuffers(1, thumbFbo, 0);
        target(thumbTex[0], thumbFbo[0], thumbW, thumbH);
        thumbPixels = ByteBuffer.allocateDirect(thumbW * thumbH * 4).order(ByteOrder.nativeOrder());
        motion = new MotionEstimator(thumbW, thumbH);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDisable(GLES20.GL_CULL_FACE);
    }

    private static void target(int texture, int framebuffer, int w, int h) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer);
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0);
        int status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
        if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) throw new RuntimeException("GL: framebuffer " + w + "x" + h + " status " + status);
    }

    private static String load(Resources res, int id) {
        InputStream in = res.openRawResource(id);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), "UTF-8");
        } catch (IOException e) {
            throw new RuntimeException("shader read failed", e);
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static int shader(int type, String source) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, source);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(s);
            GLES20.glDeleteShader(s);
            throw new RuntimeException("GL: shader compile: " + log);
        }
        return s;
    }

    private static int program(String vertex, String fragment) {
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, shader(GLES20.GL_VERTEX_SHADER, vertex));
        GLES20.glAttachShader(p, shader(GLES20.GL_FRAGMENT_SHADER, fragment));
        GLES20.glBindAttribLocation(p, 0, "aPos");
        GLES20.glBindAttribLocation(p, 1, "aUv");
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException("GL: program link: " + GLES20.glGetProgramInfoLog(p));
        return p;
    }

    private void begin(int program, int framebuffer, float[] texMatrix) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer);
        GLES20.glViewport(0, 0, width, height);
        GLES20.glUseProgram(program);
        quad.position(0);
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glEnableVertexAttribArray(0);
        quad.position(2);
        GLES20.glVertexAttribPointer(1, 2, GLES20.GL_FLOAT, false, 16, quad);
        GLES20.glEnableVertexAttribArray(1);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTexMatrix"), 1, false, texMatrix, 0);
        int px = GLES20.glGetUniformLocation(program, "uPx");
        if (px >= 0) GLES20.glUniform2f(px, 1f / width, 1f / height);
    }

    private static void bind(int program, String name, int unit, int target, int texture) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit);
        GLES20.glBindTexture(target, texture);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, name), unit);
    }

    private static void set(int program, String name, float v) {
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, name), v);
    }

    private static void draw() {
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void tone(float[] stMatrix, int target, float black, float white, float gamma, float r, float g, float b) {
        begin(pTone, target, stMatrix);
        bind(pTone, "uTex", 0, GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture);
        set(pTone, "uBlack", black);
        set(pTone, "uWhite", white);
        set(pTone, "uGamma", gamma);
        GLES20.glUniform3f(GLES20.glGetUniformLocation(pTone, "uWb"), r, g, b);
        draw();
    }

    /** Dekoderdagi joriy kadrni o'zgartirmasdan chiqish sirtiga chizadi ("oldin" ko'rinishi uchun). */
    void drawOriginal(float[] stMatrix) {
        tone(stMatrix, 0, 0f, 1f, 1f, 1f, 1f, 1f);
    }

    /** Dekoderdagi joriy kadrga to'liq ishlov berib, chiqish sirtiga chizadi. */
    void process(float[] stMatrix, Tuning t) {
        tone(stMatrix, fbo[0], t.black, t.white, t.gamma, t.wb[0], t.wb[1], t.wb[2]);
        int current = tex[0];
        if (t.denoise) {
            // 1) kameraning umumiy siljishi: kichraytirilgan yorqinlik rasmini o'qib, oldingi kadr bilan solishtiramiz
            begin(pThumb, thumbFbo[0], IDENTITY);
            GLES20.glViewport(0, 0, thumbW, thumbH);
            bind(pThumb, "uTex", 0, GLES20.GL_TEXTURE_2D, tex[0]);
            set(pThumb, "uF", width / (float) thumbW);
            draw();
            thumbPixels.position(0);
            GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1);
            GLES20.glReadPixels(0, 0, thumbW, thumbH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, thumbPixels);
            motion.push(thumbPixels, 4);
            boolean accumulate = !firstFrame && motion.valid;

            // 2) vaqt bo'yicha jamlash: tarix siljishga moslab olinadi
            int dst = history == 0 ? 4 : 3;
            int prev = history == 0 ? 3 : 4;
            begin(pTemporal, fbo[dst], IDENTITY);
            bind(pTemporal, "uTex", 0, GLES20.GL_TEXTURE_2D, tex[0]);
            bind(pTemporal, "uPrev", 1, GLES20.GL_TEXTURE_2D, tex[prev]);
            GLES20.glUniform2f(GLES20.glGetUniformLocation(pTemporal, "uShift"), -motion.dx / thumbW, -motion.dy / thumbH);
            set(pTemporal, "uThresh", t.thresh);
            set(pTemporal, "uMaxN", accumulate ? t.maxFrames : 0f);
            draw();
            history = 1 - history;
            firstFrame = false;
            current = tex[dst];

            // 3) ko'p masshtabli fazoviy filtr: qadam 1, 2, 4, 8 piksel
            int ping = 1;
            for (int i = 0; i < Tuning.LEVELS; i++) {
                begin(pDenoise, fbo[ping], IDENTITY);
                bind(pDenoise, "uTex", 0, GLES20.GL_TEXTURE_2D, current);
                set(pDenoise, "uStep", (float) (1 << i));
                set(pDenoise, "uSigmaY", t.sigmaY[i]);
                set(pDenoise, "uSigmaC", t.sigmaC[i]);
                set(pDenoise, "uRef", i == 0 ? 0.5f : 0f);
                draw();
                current = tex[ping];
                ping = ping == 1 ? 2 : 1;
            }
        }
        begin(pFinish, 0, IDENTITY);
        bind(pFinish, "uTex", 0, GLES20.GL_TEXTURE_2D, current);
        bind(pFinish, "uOrig", 1, GLES20.GL_TEXTURE_2D, tex[0]);
        set(pFinish, "uGrain", t.grain);
        set(pFinish, "uSharp", t.sharp);
        set(pFinish, "uGate", t.gate);
        set(pFinish, "uContrast", t.contrast);
        set(pFinish, "uSat", t.sat);
        draw();
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
    }

    static void checkError(String where) {
        int e = GLES20.glGetError();
        if (e != GLES20.GL_NO_ERROR) throw new RuntimeException("GL error 0x" + Integer.toHexString(e) + " (" + where + ")");
    }
}
