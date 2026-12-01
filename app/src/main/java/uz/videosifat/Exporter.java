package uz.videosifat;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Build;
import android.view.Surface;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Butun videoni qayta ishlab, yangi MP4 faylga yozadi (video qayta kodlanadi, ovoz o'zgarishsiz ko'chiriladi). */
final class Exporter {
    interface Listener {
        void onProgress(float fraction);

        boolean isCancelled();
    }

    static final class Cancelled extends Exception {
        private static final long serialVersionUID = 1L;
    }

    static final class Result {
        int frames;
        boolean audioCopied, audioDropped;
        /** Neyron tarmoq ishlatilgan bo'lsa: "GPU" yoki "CPU"; aks holda null. */
        String aiBackend;
        int width, height;
    }

    private final Context ctx;
    private final Uri uri;
    private final VideoInfo video;
    private final Tuning tuning;
    private final File outFile;
    private final Listener listener;
    private final AiEnhancer ai;

    private MediaCodec encoder;
    private Surface inputSurface;
    private EglCore egl;
    private FrameSource source;
    private MediaMuxer muxer;
    private MediaExtractor audio;
    private MediaFormat audioFormat;
    private ByteBuffer audioBuffer;
    private final MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
    private final MediaCodec.BufferInfo audioInfo = new MediaCodec.BufferInfo();
    private int videoTrack = -1, audioTrack = -1;
    private boolean muxerStarted, encoderDone, audioDone;
    private long lastVideoUs = -1;
    private int written;
    private final Result result = new Result();

    Exporter(Context ctx, Uri uri, VideoInfo video, Tuning tuning, File outFile, AiEnhancer ai, Listener listener) {
        this.ctx = ctx;
        this.uri = uri;
        this.video = video;
        this.tuning = tuning;
        this.outFile = outFile;
        this.listener = listener;
        this.ai = ai;
    }

    private void startEncoder(int w, int h) throws IOException {
        long byQuality = (long) (w * (double) h * video.frameRate * 0.12);
        long bitrate = Math.max((long) (video.bitrate * 1.15), byQuality);
        bitrate = Math.max(2000000L, Math.min(bitrate, 40000000L));
        MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, h);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, (int) bitrate);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, video.frameRate);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        if (Build.VERSION.SDK_INT >= 24) {
            f.setInteger("color-standard", 1); // BT.709
            f.setInteger("color-range", 2);    // cheklangan diapazon
            f.setInteger("color-transfer", 3); // SDR
        }
        MediaCodec c = MediaCodec.createEncoderByType("video/avc");
        try {
            c.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            inputSurface = c.createInputSurface();
            c.start();
        } catch (RuntimeException e) {
            c.release();
            if (inputSurface != null) inputSurface.release();
            inputSurface = null;
            throw e;
        }
        encoder = c;
    }

    Result run() throws IOException, Cancelled {
        try {
            int w = video.width & ~1, h = video.height & ~1;
            try {
                startEncoder(w, h);
            } catch (RuntimeException first) {
                // Qurilma bu o'lchamni kodlay olmasa: Full HD gacha kichraytirib ko'ramiz
                double scale = Math.min(1.0, 1920.0 / Math.max(w, h));
                int w2 = ((int) Math.round(w * scale)) & ~15, h2 = ((int) Math.round(h * scale)) & ~15;
                if (w2 == w && h2 == h) throw first;
                w = Math.max(w2, 16);
                h = Math.max(h2, 16);
                startEncoder(w, h);
            }
            result.width = w;
            result.height = h;
            egl = new EglCore(inputSurface, w, h);
            GlPipeline pipeline = new GlPipeline(ctx.getResources(), w, h);
            source = new FrameSource(ctx, uri, pipeline.oesTexture, -1);
            openAudio();
            muxer = new MediaMuxer(outFile.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            muxer.setOrientationHint(video.rotation);

            float[] matrix = new float[16];
            boolean inputEnded = false;
            long lastPts = -1;
            int idle = 0;
            while (!encoderDone) {
                if (listener.isCancelled()) throw new Cancelled();
                if (!inputEnded) {
                    int r = source.step(matrix);
                    if (r == FrameSource.FRAME) {
                        idle = 0;
                        pipeline.process(matrix, tuning, ai);
                        if (result.frames == 0) GlPipeline.checkError("first frame");
                        long pts = Math.max(source.presentationTimeUs, lastPts + 1);
                        lastPts = pts;
                        egl.setPresentationTime(pts * 1000L);
                        if (!egl.swap()) throw new RuntimeException("EGL: swap failed");
                        result.frames++;
                        if (video.durationUs > 0) listener.onProgress(Math.min(1f, pts / (float) video.durationUs));
                    } else if (r == FrameSource.END) {
                        inputEnded = true;
                        encoder.signalEndOfInputStream();
                    } else if (++idle > 3000) {
                        throw new RuntimeException("decoder stalled");
                    }
                }
                drainEncoder(inputEnded);
                if (muxerStarted && lastVideoUs >= 0) copyAudio(lastVideoUs + 500000L);
            }
            if (result.frames == 0 || written == 0) throw new IOException("no frames were encoded");
            copyAudio(Long.MAX_VALUE);
            muxer.stop();
            muxerStarted = false;
            if (ai != null && tuning.aiMix > 0.01f && GlPipeline.aiSupported(w, h)) result.aiBackend = ai.backend;
            result.audioCopied = audioTrack >= 0;
            result.audioDropped = video.hasAudio && audioTrack < 0;
            return result;
        } finally {
            release();
        }
    }

    private void openAudio() {
        if (!video.hasAudio) return;
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(ctx, uri, null);
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    ex.selectTrack(i);
                    audio = ex;
                    audioFormat = f;
                    int cap = 1 << 20;
                    if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) cap = Math.max(cap, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE));
                    audioBuffer = ByteBuffer.allocateDirect(cap);
                    return;
                }
            }
            ex.release();
        } catch (IOException e) {
            ex.release();
        } catch (RuntimeException e) {
            ex.release();
        }
    }

    private void drainEncoder(boolean endOfStream) {
        int waits = 0;
        while (true) {
            int i = encoder.dequeueOutputBuffer(info, endOfStream ? 10000 : 0);
            if (i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) return;
                if (++waits > 1000) throw new RuntimeException("encoder did not finish");
            } else if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (muxerStarted) throw new RuntimeException("encoder format changed twice");
                videoTrack = muxer.addTrack(encoder.getOutputFormat());
                if (audio != null) {
                    try {
                        audioTrack = muxer.addTrack(audioFormat);
                    } catch (RuntimeException e) {
                        audioTrack = -1; // bu ovoz formati MP4 ga yozilmaydi
                    }
                }
                muxer.start();
                muxerStarted = true;
            } else if (i >= 0) {
                waits = 0;
                ByteBuffer data = encoder.getOutputBuffer(i);
                if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0;
                if (info.size > 0 && data != null) {
                    if (!muxerStarted) throw new RuntimeException("muxer not started");
                    data.position(info.offset);
                    data.limit(info.offset + info.size);
                    muxer.writeSampleData(videoTrack, data, info);
                    lastVideoUs = info.presentationTimeUs;
                    written++;
                }
                boolean eos = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                encoder.releaseOutputBuffer(i, false);
                if (eos) {
                    encoderDone = true;
                    return;
                }
            }
        }
    }

    private void copyAudio(long untilUs) {
        if (audio == null || audioTrack < 0 || audioDone) return;
        while (true) {
            long t = audio.getSampleTime();
            if (t < 0) {
                audioDone = true;
                return;
            }
            if (t > untilUs) return;
            audioBuffer.clear();
            int size = audio.readSampleData(audioBuffer, 0);
            if (size < 0) {
                audioDone = true;
                return;
            }
            int flags = (audio.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
            audioInfo.set(0, size, t, flags);
            muxer.writeSampleData(audioTrack, audioBuffer, audioInfo);
            audio.advance();
        }
    }

    private void release() {
        if (source != null) source.release();
        source = null;
        if (egl != null) egl.release();
        egl = null;
        if (encoder != null) {
            try {
                encoder.stop();
            } catch (RuntimeException ignored) {
            }
            encoder.release();
        }
        encoder = null;
        if (inputSurface != null) inputSurface.release();
        inputSurface = null;
        if (muxer != null) {
            try {
                if (muxerStarted) muxer.stop();
            } catch (RuntimeException ignored) {
            }
            try {
                muxer.release();
            } catch (RuntimeException ignored) {
            }
        }
        muxer = null;
        if (audio != null) audio.release();
        audio = null;
    }
}
