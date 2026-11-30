package uz.videosifat;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Videoni dekodlab, kadrlarni OpenGL teksturasiga (SurfaceTexture) uzatadi. */
final class FrameSource implements SurfaceTexture.OnFrameAvailableListener {
    static final int FRAME = 1, NOTHING = 0, END = -1;

    private final MediaExtractor extractor = new MediaExtractor();
    private MediaCodec decoder;
    private SurfaceTexture surfaceTexture;
    private Surface surface;
    private HandlerThread callbackThread;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private final Object frameLock = new Object();
    private boolean frameAvailable;
    private boolean inputDone, ended;
    private int missed;

    /** Oxirgi tayyor kadrning vaqti (mikrosoniya). */
    long presentationTimeUs;

    /**
     * Joriy oqimda EGL konteksti faol bo'lishi kerak.
     *
     * @param seekUs manfiy bo'lmasa, shu vaqtdan oldingi eng yaqin kalit kadrdan boshlanadi
     */
    FrameSource(Context ctx, Uri uri, int oesTexture, long seekUs) throws IOException {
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

            callbackThread = new HandlerThread("frame-callback");
            callbackThread.start();
            surfaceTexture = new SurfaceTexture(oesTexture);
            surfaceTexture.setOnFrameAvailableListener(this, new Handler(callbackThread.getLooper()));
            surface = new Surface(surfaceTexture);

            // Burilishni dekoder emas, yakuniy fayl belgilaydi - aks holda kadr ikki marta buriladi.
            format.setInteger("rotation-degrees", 0);
            // HDR videolar oddiy (SDR) ranglarga o'tkazib dekodlanadi (Android 12+).
            if (Build.VERSION.SDK_INT >= 31) format.setInteger("color-transfer-request", 3);
            String mime = format.getString(MediaFormat.KEY_MIME);
            decoder = MediaCodec.createDecoderByType(mime);
            decoder.configure(format, surface, null, 0);
            decoder.start();
            ok = true;
        } finally {
            if (!ok) release();
        }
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

    /**
     * Dekoderni bir qadam yurgizadi.
     *
     * @param matrix FRAME qaytsa, teksturaning koordinata matritsasi shu yerga yoziladi (16 element)
     */
    int step(float[] matrix) {
        if (ended) return END;
        if (!inputDone) {
            int in = decoder.dequeueInputBuffer(5000);
            if (in >= 0) {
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
        }
        int out = decoder.dequeueOutputBuffer(info, 5000);
        if (out < 0) return NOTHING;
        boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
        boolean render = info.size > 0;
        long pts = info.presentationTimeUs;
        decoder.releaseOutputBuffer(out, render);
        if (eos) ended = true;
        if (render) {
            if (awaitFrame()) {
                missed = 0;
                surfaceTexture.updateTexImage();
                surfaceTexture.getTransformMatrix(matrix);
                presentationTimeUs = pts;
                return FRAME;
            }
            if (++missed > 5) throw new RuntimeException("decoder produced no frames");
        }
        return eos ? END : NOTHING;
    }

    void release() {
        try {
            if (decoder != null) {
                try {
                    decoder.stop();
                } catch (RuntimeException ignored) {
                }
                decoder.release();
            }
        } catch (RuntimeException ignored) {
        }
        decoder = null;
        if (surface != null) surface.release();
        surface = null;
        if (surfaceTexture != null) {
            surfaceTexture.setOnFrameAvailableListener(null);
            surfaceTexture.release();
        }
        surfaceTexture = null;
        if (callbackThread != null) callbackThread.quitSafely();
        callbackThread = null;
        try {
            extractor.release();
        } catch (RuntimeException ignored) {
        }
    }
}
