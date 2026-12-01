package uz.videosifat;

import android.content.Context;

import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.gpu.GpuDelegate;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Neyron tarmoq (Real-ESRGAN "general v3", BSD-3 litsenziyasi) bilan kadr bo'laklarini tiniqlashtirish.
 * Model kirishdagi bo'lakni 2 marta kattalashtirib, detallarni tiklaydi. Barcha chaqiruvlar alohida oqimda
 * bajariladi: GPU tezlatgichi o'z grafik kontekstini talab qiladi va ilovaning OpenGL konteksti bilan aralashmasligi kerak.
 */
final class AiEnhancer {
    /** Bo'laklar bir-birini shuncha pikselga yopadi (choklar ko'rinmasligi uchun). */
    static final int PAD = 16;

    private static AiEnhancer instance;

    static synchronized AiEnhancer get(Context ctx) {
        if (instance == null) instance = new AiEnhancer(ctx.getApplicationContext());
        return instance;
    }

    private final Context ctx;
    private final ExecutorService thread = Executors.newSingleThreadExecutor();
    private Interpreter interpreter;
    private GpuDelegate gpu;
    private int tile;
    private ByteBuffer inBuf, outBuf;
    FloatBuffer input, output;
    /** "GPU" yoki "CPU" - model qayerda ishlayotgani. */
    String backend = "";

    private AiEnhancer(Context ctx) {
        this.ctx = ctx;
    }

    /** Kirish o'lchamiga mos bo'lak o'lchami; 0 - video AI uchun juda kichik. */
    static int tileFor(int w, int h) {
        int m = Math.min(w, h);
        return m >= 384 ? 384 : (m >= 256 ? 256 : 0);
    }

    int tile() {
        return tile;
    }

    private <T> T call(Callable<T> c) throws IOException {
        try {
            return thread.submit(c).get();
        } catch (ExecutionException e) {
            Throwable t = e.getCause() != null ? e.getCause() : e;
            throw new IOException("AI: " + t.getClass().getSimpleName() + ": " + t.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("AI: interrupted");
        }
    }

    /** Berilgan bo'lak o'lchami uchun modelni yuklaydi (kerak bo'lsa). */
    void prepare(final int size) throws IOException {
        if (size == tile && interpreter != null) return;
        call(new Callable<Void>() {
            @Override
            public Void call() throws Exception {
                closeNow();
                ByteBuffer model = loadModel("enhance_x2_" + size + ".tflite");
                inBuf = ByteBuffer.allocateDirect(size * size * 3 * 4).order(ByteOrder.nativeOrder());
                outBuf = ByteBuffer.allocateDirect(4 * size * size * 3 * 4).order(ByteOrder.nativeOrder());
                input = inBuf.asFloatBuffer();
                output = outBuf.asFloatBuffer();
                // avval grafik protsessorda; ishlamasa - markaziy protsessorda (ancha sekin)
                String gpuError = null;
                try {
                    gpu = new GpuDelegate();
                    Interpreter.Options o = new Interpreter.Options();
                    o.addDelegate(gpu);
                    interpreter = new Interpreter(model, o);
                    runNow(); // ba'zi qurilmalarda xato faqat birinchi ishga tushirishda chiqadi
                    backend = "GPU";
                } catch (Throwable t) {
                    gpuError = t.getClass().getSimpleName();
                    closeNow();
                }
                if (interpreter == null) {
                    model.rewind();
                    Interpreter.Options o = new Interpreter.Options();
                    o.setNumThreads(Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors())));
                    interpreter = new Interpreter(model, o);
                    runNow();
                    backend = "CPU" + (gpuError != null ? " (GPU: " + gpuError + ")" : "");
                }
                tile = size;
                return null;
            }
        });
    }

    private ByteBuffer loadModel(String name) throws IOException {
        InputStream in = ctx.getAssets().open(name);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(1 << 22);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            byte[] all = bos.toByteArray();
            ByteBuffer b = ByteBuffer.allocateDirect(all.length).order(ByteOrder.nativeOrder());
            b.put(all);
            b.rewind();
            return b;
        } finally {
            in.close();
        }
    }

    private void runNow() {
        inBuf.rewind();
        outBuf.rewind();
        interpreter.run(inBuf, outBuf);
    }

    /** input ichidagi bo'lakni (tile x tile x RGB, 0..1) qayta ishlaydi; natija output da (2*tile x 2*tile x RGB). */
    void run() throws IOException {
        call(new Callable<Void>() {
            @Override
            public Void call() {
                runNow();
                return null;
            }
        });
    }

    private void closeNow() {
        if (interpreter != null) {
            try {
                interpreter.close();
            } catch (RuntimeException ignored) {
            }
        }
        interpreter = null;
        if (gpu != null) {
            try {
                gpu.close();
            } catch (RuntimeException ignored) {
            }
        }
        gpu = null;
        tile = 0;
    }
}
