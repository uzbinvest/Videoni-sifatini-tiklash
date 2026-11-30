package uz.videosifat;

import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import java.io.IOException;

/** Tanlangan video haqidagi asosiy ma'lumotlar. */
final class VideoInfo {
    int width, height, rotation, frameRate = 30;
    long durationUs, bitrate;
    String mime = "";
    boolean hasAudio;

    static VideoInfo read(Context ctx, Uri uri) throws IOException {
        VideoInfo v = new VideoInfo();
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(ctx, uri, null);
            boolean found = false;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                if (mime.startsWith("video/") && !found) {
                    found = true;
                    v.mime = mime;
                    v.width = f.getInteger(MediaFormat.KEY_WIDTH);
                    v.height = f.getInteger(MediaFormat.KEY_HEIGHT);
                    if (f.containsKey(MediaFormat.KEY_DURATION)) v.durationUs = f.getLong(MediaFormat.KEY_DURATION);
                    if (f.containsKey("rotation-degrees")) v.rotation = f.getInteger("rotation-degrees");
                    if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        try {
                            v.frameRate = f.getInteger(MediaFormat.KEY_FRAME_RATE);
                        } catch (ClassCastException e) {
                            v.frameRate = Math.round(f.getFloat(MediaFormat.KEY_FRAME_RATE));
                        }
                    }
                    if (f.containsKey(MediaFormat.KEY_BIT_RATE)) v.bitrate = f.getInteger(MediaFormat.KEY_BIT_RATE);
                } else if (mime.startsWith("audio/")) {
                    v.hasAudio = true;
                }
            }
            if (!found) throw new IOException("no video track");
        } finally {
            ex.release();
        }
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(ctx, uri);
            if (v.rotation == 0) v.rotation = parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION), 0);
            if (v.bitrate <= 0) v.bitrate = parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE), 0);
            if (v.durationUs <= 0) v.durationUs = 1000L * parse(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION), 0);
        } catch (RuntimeException ignored) {
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
            }
        }
        v.rotation = (((Math.round(v.rotation / 90f) * 90) % 360) + 360) % 360;
        if (v.frameRate < 5 || v.frameRate > 240) v.frameRate = 30;
        if (v.width <= 0 || v.height <= 0) throw new IOException("bad video size");
        return v;
    }

    private static int parse(String s, int def) {
        if (s == null) return def;
        try {
            return (int) Math.min(Long.parseLong(s.trim()), Integer.MAX_VALUE);
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
