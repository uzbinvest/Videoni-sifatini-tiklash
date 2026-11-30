package uz.videosifat;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Surface;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Videoni dekodlab, kadrlarni OpenGL teksturasiga (SurfaceTexture) uzatadi.
 * Qurilmaning asosiy dekoderi ishlamasa, navbat bilan boshqa dekoderlar (jumladan dasturiy) sinab ko'riladi.
 */
final class FrameSource implements SurfaceTexture.OnFrameAvailableListener {
    static final int FRAME = 1, NOTHING = 0, END = -1;

    private final MediaExtractor extractor = new MediaExtractor();
    private final int oesTexture;
    private MediaCodec decoder;
    private String decoderName = "?";
    private String formatSummary = "";
    private SurfaceTexture surfaceTexture;
    private Surface surface;
    private HandlerThread callbackThread;
    private Handler callbackHandler;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private final Object frameLock = new Object();
    private boolean frameAvailable;
    private boolean inputDone, ended;
    private int missed, framesOut;

    // sinov bosqichida olingan, hali qaytarilmagan natijalar
    private boolean probedFrame;
    private long probedPts;
    private final float[] probedMatrix = new float[16];
    private int pendingIndex = -1, pendingFlags, pendingSize;
    private long pendingPts;

    /** Oxirgi tayyor kadrning vaqti (mikrosoniya). */
    long presentationTimeUs;

    /**
     * Joriy oqimda EGL konteksti faol bo'lishi kerak.
     *
     * @param seekUs musbat bo'lsa, shu vaqtdan oldingi eng yaqin kalit kadrdan boshlanadi
     */
    FrameSource(Context ctx, Uri uri, int oesTexture, long seekUs) throws IOException {
        this.oesTexture = oesTexture;
        boolean ok = false;
        try {
            extractor.setDataSource(ctx, uri, null);
            int track = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) {
                    track = i;
                    format = f;
                    break;
                }
            }
            if (track < 0) throw new IOException("no video track");
            extractor.selectTrack(track);
            if (seekUs > 0) extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            final long startUs = Math.max(0, extractor.getSampleTime());

            String mime = format.getString(MediaFormat.KEY_MIME);
            int transfer = format.containsKey("color-transfer") ? format.getInteger("color-transfer") : 0;
            boolean hdr = transfer == 6 || transfer == 7;
            formatSummary = mime + " " + format.getInteger(MediaFormat.KEY_WIDTH) + "x" + format.getInteger(MediaFormat.KEY_HEIGHT)
                    + (format.containsKey("profile") ? " profile=" + format.getInteger("profile") : "")
                    + (hdr ? " HDR" + transfer : "");

            // Burilishni dekoder emas, yakuniy fayl belgilaydi - aks holda kadr ikki marta buriladi.
            format.setInteger("rotation-degrees", 0);
            // Har bir kadr kerak: dekoder kadr tashlab yubormasin (Android 10+).
            if (Build.VERSION.SDK_INT >= 29) format.setInteger("allow-frame-drop", 0);
            // Faqat HDR videolar uchun: oddiy (SDR) ranglarga o'tkazib dekodlash so'raladi (Android 12+).
            if (hdr && Build.VERSION.SDK_INT >= 31) format.setInteger("color-transfer-request", 3);

            callbackThread = new HandlerThread("frame-callback");
            callbackThread.start();
            callbackHandler = new Handler(callbackThread.getLooper());

            StringBuilder log = new StringBuilder();
            List<String> candidates = candidates(mime);
            for (int attempt = 0; attempt < candidates.size() && attempt < 4 && !ok; attempt++) {
                String name = candidates.get(attempt);
                try {
                    openDecoder(name, mime, format);
                    probe();
                    ok = true;
                } catch (IOException e) {
                    log.append('\n').append(decoderName).append(": ").append(brief(e));
                } catch (RuntimeException e) {
                    log.append('\n').append(decoderName).append(": ").append(brief(e));
                }
                if (!ok) {
                    closeDecoder();
                    extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
                }
            }
            if (!ok) throw new IllegalStateException("video decoding failed [" + formatSummary + "]" + log);
        } finally {
            if (!ok) release();
        }
    }

    /** Sinab ko'riladigan dekoderlar: avval tizim tanlagani (null), keyin shu formatni biladigan boshqalari. */
    private static List<String> candidates(String mime) {
        List<String> out = new ArrayList<String>();
        out.add(null);
        try {
            List<String> hardware = new ArrayList<String>(), software = new ArrayList<String>();
            for (MediaCodecInfo ci : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (ci.isEncoder()) continue;
                String n = ci.getName();
                if (n.endsWith(".secure")) continue;
                for (String t : ci.getSupportedTypes()) {
                    if (t.equalsIgnoreCase(mime)) {
                        boolean soft = n.startsWith("c2.android.") || n.startsWith("OMX.google.");
                        (soft ? software : hardware).add(n);
                        break;
                    }
                }
            }
            // dasturiy dekoder sekinroq, lekin eng ishonchli zaxira - uni albatta sinash uchun oldinroq qo'yamiz
            if (!hardware.isEmpty()) out.add(hardware.get(0));
            out.addAll(software);
            for (int i = 1; i < hardware.size(); i++) out.add(hardware.get(i));
        } catch (RuntimeException ignored) {
        }
        return out;
    }

    private void openDecoder(String name, String mime, MediaFormat format) throws IOException {
        decoderName = name == null ? "default" : name;
        inputDone = ended = false;
        probedFrame = false;
        pendingIndex = -1;
        missed = 0;
        framesOut = 0;
        synchronized (frameLock) {
            frameAvailable = false;
        }
        surfaceTexture = new SurfaceTexture(oesTexture);
        surfaceTexture.setDefaultBufferSize(format.getInteger(MediaFormat.KEY_WIDTH), format.getInteger(MediaFormat.KEY_HEIGHT));
        surfaceTexture.setOnFrameAvailableListener(this, callbackHandler);
        surface = new Surface(surfaceTexture);
        decoder = name == null ? MediaCodec.createDecoderByType(mime) : MediaCodec.createByCodecName(name);
        try {
            decoderName = decoder.getName();
        } catch (RuntimeException ignored) {
        }
        decoder.configure(format, surface, null, 0);
        decoder.start();
    }

    /**
     * Dekoder haqiqatan ishlashini tekshiradi: birinchi kadr teksturaga tushishi va undan keyin ham
     * dekoder xatosiz davom etishi kerak. Olingan kadr yo'qolmaydi - uni birinchi step() qaytaradi.
     */
    private void probe() {
        long deadline = SystemClock.elapsedRealtime() + 8000;
        while (!probedFrame) {
            if (SystemClock.elapsedRealtime() > deadline) throw new IllegalStateException("no frame within 8 s");
            feed();
            int out = decoder.dequeueOutputBuffer(info, 10000);
            if (out < 0) continue;
            boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            boolean render = info.size > 0;
            long pts = info.presentationTimeUs;
            decoder.releaseOutputBuffer(out, render);
            if (render) {
                if (!awaitFrame()) throw new IllegalStateException("frame was not delivered to the texture");
                surfaceTexture.updateTexImage();
                surfaceTexture.getTransformMatrix(probedMatrix);
                probedPts = pts;
                probedFrame = true;
                framesOut = 1;
            }
            if (eos) {
                ended = true;
                if (!probedFrame) throw new IllegalStateException("stream ended without frames");
                return;
            }
        }
        // birinchi kadrdan keyin ham dekoder tirikligini tekshiramiz
        long until = SystemClock.elapsedRealtime() + 400;
        while (SystemClock.elapsedRealtime() < until) {
            feed();
            int out = decoder.dequeueOutputBuffer(info, 10000);
            if (out >= 0) {
                pendingIndex = out;
                pendingFlags = info.flags;
                pendingSize = info.size;
                pendingPts = info.presentationTimeUs;
                return;
            }
        }
    }

    private static String brief(Throwable e) {
        String s = e.getClass().getSimpleName() + (e.getMessage() != null ? ": " + e.getMessage() : "");
        if (e instanceof MediaCodec.CodecException) {
            try {
                s += " (" + ((MediaCodec.CodecException) e).getDiagnosticInfo() + ")";
            } catch (RuntimeException ignored) {
            }
        }
        return s.length() > 220 ? s.substring(0, 220) : s;
    }

    @Override
    public void onFrameAvailable(SurfaceTexture st) {
        synchronized (frameLock) {
            frameAvailable = true;
            frameLock.notifyAll();
        }
    }

    private boolean awaitFrame() {
        final long deadline = System.nanoTime() + 3000000000L;
        synchronized (frameLock) {
            while (!frameAvailable) {
                long leftMs = (deadline - System.nanoTime()) / 1000000L;
                if (leftMs <= 0) return false;
                try {
                    frameLock.wait(leftMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            frameAvailable = false;
            return true;
        }
    }

    private void feed() {
        if (inputDone) return;
        int in = decoder.dequeueInputBuffer(5000);
        if (in < 0) return;
        ByteBuffer buf = decoder.getInputBuffer(in);
        int size = buf == null ? -1 : extractor.readSampleData(buf, 0);
        if (size < 0) {
            decoder.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            inputDone = true;
        } else {
            decoder.queueInputBuffer(in, 0, size, extractor.getSampleTime(), 0);
            extractor.advance();
        }
    }

    /**
     * Dekoderni bir qadam yurgizadi.
     *
     * @param matrix FRAME qaytsa, teksturaning koordinata matritsasi shu yerga yoziladi (16 element)
     */
    int step(float[] matrix) {
        if (probedFrame) {
            probedFrame = false;
            System.arraycopy(probedMatrix, 0, matrix, 0, 16);
            presentationTimeUs = probedPts;
            return FRAME;
        }
        if (ended && pendingIndex < 0) return END;
        try {
            int out, flags, size;
            long pts;
            if (pendingIndex >= 0) {
                out = pendingIndex;
                flags = pendingFlags;
                size = pendingSize;
                pts = pendingPts;
                pendingIndex = -1;
            } else {
                feed();
                out = decoder.dequeueOutputBuffer(info, 5000);
                if (out < 0) return NOTHING;
                flags = info.flags;
                size = info.size;
                pts = info.presentationTimeUs;
            }
            boolean eos = (flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
            boolean render = size > 0;
            decoder.releaseOutputBuffer(out, render);
            if (eos) ended = true;
            if (render) {
                if (awaitFrame()) {
                    missed = 0;
                    surfaceTexture.updateTexImage();
                    surfaceTexture.getTransformMatrix(matrix);
                    presentationTimeUs = pts;
                    framesOut++;
                    return FRAME;
                }
                if (++missed > 5) throw new IllegalStateException("frames are not delivered to the texture");
            }
            return eos ? END : NOTHING;
        } catch (IllegalStateException e) {
            throw new IllegalStateException("decoder " + decoderName + " [" + formatSummary + "] failed after " + framesOut
                    + " frames: " + brief(e), e);
        }
    }

    private void closeDecoder() {
        if (decoder != null) {
            try {
                decoder.stop();
            } catch (RuntimeException ignored) {
            }
            try {
                decoder.release();
            } catch (RuntimeException ignored) {
            }
        }
        decoder = null;
        if (surface != null) surface.release();
        surface = null;
        if (surfaceTexture != null) {
            surfaceTexture.setOnFrameAvailableListener(null);
            surfaceTexture.release();
        }
        surfaceTexture = null;
    }

    void release() {
        closeDecoder();
        if (callbackThread != null) callbackThread.quitSafely();
        callbackThread = null;
        try {
            extractor.release();
        } catch (RuntimeException ignored) {
        }
    }
}
