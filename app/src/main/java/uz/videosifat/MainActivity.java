package uz.videosifat;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_PICK = 1, REQ_SAVE = 2;
    private static final int AUTO_DENOISE = 60, AUTO_SHARP = 50, AUTO_LIGHT = 100, AUTO_COLOR = 100, AUTO_AI = 70;

    private final Handler ui = new Handler(Looper.getMainLooper());
    /** Bir vaqtda faqat bitta dekoder/GPU ishi bajarilishi uchun. */
    private final Object codecLock = new Object();

    private TextView fileInfo, previewHint, progressText, resultTitle, resultText;
    private TextView labelDenoise, labelSharp, labelLight, labelColor, labelAi;
    private CheckBox aiSwitch;
    private View previewCard, tuneCard, runCard, resultCard;
    private Button btnPick, btnAuto, btnStart, btnCancel, btnOpen, btnShare;
    private ImageView preview;
    private SeekBar seekTime, seekDenoise, seekSharp, seekLight, seekColor, seekAi;
    private ProgressBar progress, previewBusy;

    private Uri videoUri, outUri;
    private String videoName = "video.mp4";
    private VideoInfo video;
    private Analysis analysis;
    private Bitmap bmpBefore, bmpAfter;
    private boolean showingBefore;
    private boolean busy;                 // eksport ketmoqda
    private boolean analysing;
    private int session;                  // tanlangan video almashganda eskirgan natijalarni tashlash uchun
    private int previewTicket;            // eng so'nggi ko'rib chiqish so'rovi
    private boolean previewRunning, previewQueued;
    private volatile boolean cancelRequested;

    private final Runnable previewRequest = new Runnable() {
        @Override
        public void run() {
            startPreview();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.main);
        fileInfo = (TextView) findViewById(R.id.fileInfo);
        previewHint = (TextView) findViewById(R.id.previewHint);
        progressText = (TextView) findViewById(R.id.progressText);
        resultTitle = (TextView) findViewById(R.id.resultTitle);
        resultText = (TextView) findViewById(R.id.resultText);
        labelDenoise = (TextView) findViewById(R.id.labelDenoise);
        labelSharp = (TextView) findViewById(R.id.labelSharp);
        labelLight = (TextView) findViewById(R.id.labelLight);
        labelColor = (TextView) findViewById(R.id.labelColor);
        labelAi = (TextView) findViewById(R.id.labelAi);
        aiSwitch = (CheckBox) findViewById(R.id.aiSwitch);
        seekAi = (SeekBar) findViewById(R.id.seekAi);
        previewCard = findViewById(R.id.previewCard);
        tuneCard = findViewById(R.id.tuneCard);
        runCard = findViewById(R.id.runCard);
        resultCard = findViewById(R.id.resultCard);
        btnPick = (Button) findViewById(R.id.btnPick);
        btnAuto = (Button) findViewById(R.id.btnAuto);
        btnStart = (Button) findViewById(R.id.btnStart);
        btnCancel = (Button) findViewById(R.id.btnCancel);
        btnOpen = (Button) findViewById(R.id.btnOpen);
        btnShare = (Button) findViewById(R.id.btnShare);
        preview = (ImageView) findViewById(R.id.preview);
        seekTime = (SeekBar) findViewById(R.id.seekTime);
        seekDenoise = (SeekBar) findViewById(R.id.seekDenoise);
        seekSharp = (SeekBar) findViewById(R.id.seekSharp);
        seekLight = (SeekBar) findViewById(R.id.seekLight);
        seekColor = (SeekBar) findViewById(R.id.seekColor);
        progress = (ProgressBar) findViewById(R.id.progress);
        previewBusy = (ProgressBar) findViewById(R.id.previewBusy);

        btnPick.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickVideo();
            }
        });
        btnAuto.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setAuto();
                schedulePreview(0);
            }
        });
        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                askWhereToSave();
            }
        });
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cancelRequested = true;
                btnCancel.setEnabled(false);
            }
        });
        btnOpen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openResult(false);
            }
        });
        btnShare.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openResult(true);
            }
        });
        preview.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                int a = e.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    showingBefore = true;
                    showPreview();
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    showingBefore = false;
                    showPreview();
                }
                return true;
            }
        });
        SeekBar.OnSeekBarChangeListener l = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int value, boolean fromUser) {
                updateLabels();
                if (fromUser) schedulePreview(350);
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                schedulePreview(0);
            }
        };
        seekTime.setOnSeekBarChangeListener(l);
        seekDenoise.setOnSeekBarChangeListener(l);
        seekSharp.setOnSeekBarChangeListener(l);
        seekLight.setOnSeekBarChangeListener(l);
        seekColor.setOnSeekBarChangeListener(l);
        seekAi.setOnSeekBarChangeListener(l);
        aiSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean checked) {
                refreshUi();
                schedulePreview(0);
            }
        });
        setAuto();
        refreshUi();
    }

    @Override
    protected void onDestroy() {
        cancelRequested = true;
        session++;
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ------------------------------------------------------------------ sozlamalar

    private void setAuto() {
        seekDenoise.setProgress(AUTO_DENOISE);
        seekSharp.setProgress(AUTO_SHARP);
        seekLight.setProgress(AUTO_LIGHT);
        seekColor.setProgress(AUTO_COLOR);
        seekAi.setProgress(AUTO_AI);
        updateLabels();
    }

    private void updateLabels() {
        labelDenoise.setText(getString(R.string.label_denoise, seekDenoise.getProgress()));
        labelSharp.setText(getString(R.string.label_sharp, seekSharp.getProgress()));
        labelLight.setText(getString(R.string.label_light, seekLight.getProgress()));
        labelColor.setText(getString(R.string.label_color, seekColor.getProgress()));
        labelAi.setText(getString(R.string.label_ai, seekAi.getProgress()));
    }

    private Tuning currentTuning() {
        return Tuning.compute(analysis, seekDenoise.getProgress() / 100f, seekSharp.getProgress() / 100f,
                seekLight.getProgress() / 100f, seekColor.getProgress() / 100f, aiOn() ? seekAi.getProgress() / 100f : 0f);
    }

    private boolean aiPossible() {
        return video != null && GlPipeline.aiSupported(video.width & ~1, video.height & ~1);
    }

    private boolean aiOn() {
        return aiSwitch.isChecked() && aiPossible();
    }

    // ------------------------------------------------------------------ fayl tanlash va tahlil

    private void pickVideo() {
        if (busy) return;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("video/*");
        try {
            startActivityForResult(i, REQ_PICK);
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.err_open));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == REQ_PICK) {
            if (busy) return;
            videoUri = data.getData();
            analyse();
        } else if (requestCode == REQ_SAVE) {
            startExport(data.getData());
        }
    }

    private String[] nameAndSize(Uri uri) {
        String name = null;
        long size = -1;
        Cursor c = null;
        try {
            c = getContentResolver().query(uri, null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int si = c.getColumnIndex(OpenableColumns.SIZE);
                if (ni >= 0) name = c.getString(ni);
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si);
            }
        } catch (RuntimeException ignored) {
        } finally {
            if (c != null) c.close();
        }
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) name = "video.mp4";
        return new String[] {name, size >= 0 ? formatSize(size) : ""};
    }

    private void analyse() {
        final Uri uri = videoUri;
        final int mySession = ++session;
        final String[] ns = nameAndSize(uri);
        videoName = ns[0];
        video = null;
        analysis = null;
        outUri = null;
        bmpBefore = bmpAfter = null;
        preview.setImageBitmap(null);
        analysing = true;
        resultCard.setVisibility(View.GONE);
        fileInfo.setText(getString(R.string.file_line, ns[0], getString(R.string.analysing)));
        setAuto();
        seekTime.setProgress(300);
        refreshUi();
        new Thread(new Runnable() {
            @Override
            public void run() {
                VideoInfo v = null;
                Analysis a = null;
                String error = null;
                try {
                    v = VideoInfo.read(MainActivity.this, uri);
                    a = runAnalysis(uri, v);
                } catch (IOException e) {
                    error = getString(R.string.err_open);
                } catch (RuntimeException e) {
                    error = getString(R.string.err_unexpected, describe(e));
                } catch (OutOfMemoryError e) {
                    error = getString(R.string.err_memory);
                }
                final VideoInfo fv = v;
                final Analysis fa = a;
                final String fe = error;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (mySession != session) return;
                        analysing = false;
                        if (fe != null || fv == null || fa == null) {
                            videoUri = null;
                            fileInfo.setText(getString(R.string.file_line, ns[0], fe != null ? fe : getString(R.string.err_open)));
                        } else {
                            video = fv;
                            analysis = fa;
                            boolean portrait = fv.rotation == 90 || fv.rotation == 270;
                            String dims = (portrait ? fv.height : fv.width) + "×" + (portrait ? fv.width : fv.height);
                            fileInfo.setText(getString(R.string.file_line, ns[0],
                                    getString(R.string.file_details, ns[1], dims, formatDuration(fv.durationUs / 1000))));
                            schedulePreview(0);
                        }
                        refreshUi();
                    }
                });
            }
        }, "analyse").start();
    }

    /** Video bo'ylab bir nechta kadrni olib, yorug'lik va shovqinni baholaydi. */
    private Analysis runAnalysis(Uri uri, VideoInfo v) {
        AutoTune tune = new AutoTune();
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(this, uri);
            double[] at = {0.12, 0.3, 0.5, 0.7, 0.88};
            for (double p : at) {
                Bitmap b = null;
                try {
                    b = r.getFrameAtTime((long) (v.durationUs * p), MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                } catch (RuntimeException ignored) {
                }
                if (b != null) {
                    tune.addFrame(b);
                    b.recycle();
                }
            }
        } finally {
            try {
                r.release();
            } catch (Exception ignored) {
            }
        }
        return tune.result();
    }

    // ------------------------------------------------------------------ ko'rib chiqish

    private void schedulePreview(long delayMs) {
        ui.removeCallbacks(previewRequest);
        if (video == null || analysis == null || busy) return;
        ui.postDelayed(previewRequest, delayMs);
    }

    private void startPreview() {
        if (video == null || analysis == null || busy || videoUri == null) return;
        if (previewRunning) {
            previewQueued = true;   // joriy ish tugagach, eng so'nggi sozlamalar bilan qayta ishga tushadi
            return;
        }
        previewRunning = true;
        previewQueued = false;
        final int ticket = ++previewTicket;
        final int mySession = session;
        final Uri uri = videoUri;
        final VideoInfo v = video;
        final Tuning t = currentTuning();
        long span = Math.max(0, v.durationUs - 700000L);
        final long timeUs = span * seekTime.getProgress() / 1000L;
        previewBusy.setVisibility(View.VISIBLE);
        new Thread(new Runnable() {
            @Override
            public void run() {
                Previewer.Frames frames = null;
                String error = null;
                try {
                    synchronized (codecLock) {
                        frames = Previewer.render(MainActivity.this, uri, v, t, timeUs, 10,
                                t.aiMix > 0.01f ? AiEnhancer.get(MainActivity.this) : null);
                    }
                } catch (IOException e) {
                    error = describe(e);
                } catch (RuntimeException e) {
                    error = describe(e);
                } catch (OutOfMemoryError e) {
                    error = getString(R.string.err_memory);
                }
                final Previewer.Frames f = frames;
                final String fe = error;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        previewRunning = false;
                        if (mySession != session) return;
                        if (f != null) {
                            bmpBefore = f.before;
                            bmpAfter = f.after;
                            previewHint.setText(R.string.preview_hint);
                            showPreview();
                        } else if (ticket == previewTicket) {
                            previewHint.setText(getString(R.string.err_preview, fe));
                        }
                        if (previewQueued) startPreview();
                        else previewBusy.setVisibility(View.GONE);
                    }
                });
            }
        }, "preview").start();
    }

    private void showPreview() {
        Bitmap b = showingBefore ? bmpBefore : bmpAfter;
        if (b != null) preview.setImageBitmap(b);
    }

    // ------------------------------------------------------------------ holat

    private void refreshUi() {
        boolean ready = video != null && analysis != null;
        btnPick.setText(videoUri == null ? R.string.pick : R.string.pick_other);
        btnPick.setEnabled(!busy && !analysing);
        previewCard.setVisibility(ready ? View.VISIBLE : View.GONE);
        tuneCard.setVisibility(ready ? View.VISIBLE : View.GONE);
        runCard.setVisibility(ready ? View.VISIBLE : View.GONE);
        boolean edit = ready && !busy;
        seekTime.setEnabled(edit);
        seekDenoise.setEnabled(edit);
        seekSharp.setEnabled(edit);
        seekLight.setEnabled(edit);
        seekColor.setEnabled(edit);
        btnAuto.setEnabled(edit);
        boolean aiOk = aiPossible();
        aiSwitch.setEnabled(edit && aiOk);
        aiSwitch.setText(aiOk || !ready ? R.string.ai_switch : R.string.ai_unsupported);
        seekAi.setEnabled(edit && aiOn());
        btnStart.setVisibility(busy ? View.GONE : View.VISIBLE);
        btnCancel.setVisibility(busy ? View.VISIBLE : View.GONE);
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        progressText.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    // ------------------------------------------------------------------ eksport

    private void askWhereToSave() {
        if (busy || video == null || analysis == null) return;
        String base = videoName;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("video/mp4");
        i.putExtra(Intent.EXTRA_TITLE, base + getString(R.string.suffix) + ".mp4");
        try {
            startActivityForResult(i, REQ_SAVE);
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.err_open));
        }
    }

    private File tempFile() {
        File dir = getExternalFilesDir(null);
        if (dir == null || !(dir.isDirectory() || dir.mkdirs())) dir = getCacheDir();
        return new File(dir, "export-" + System.currentTimeMillis() + ".mp4");
    }

    private void startExport(final Uri target) {
        if (busy || video == null || analysis == null || videoUri == null) return;
        busy = true;
        cancelRequested = false;
        outUri = null;
        ui.removeCallbacks(previewRequest);
        previewQueued = false;
        final int mySession = session;
        final Uri uri = videoUri;
        final VideoInfo v = video;
        final Tuning t = currentTuning();
        final File temp = tempFile();
        final ContentResolver cr = getContentResolver();
        final long started = SystemClock.elapsedRealtime();
        resultCard.setVisibility(View.GONE);
        btnCancel.setEnabled(true);
        progress.setProgress(0);
        progressText.setText(getString(R.string.progress_wait) + "\n" + getString(R.string.keep_open));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        refreshUi();

        final Exporter.Listener listener = new Exporter.Listener() {
            private long last;

            @Override
            public void onProgress(final float fraction) {
                long now = SystemClock.elapsedRealtime();
                if (now - last < 250) return;
                last = now;
                final long elapsed = now - started;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!busy || mySession != session) return;
                        progress.setProgress((int) (fraction * 970));
                        String line = getString(R.string.progress_run, (int) (fraction * 100));
                        if (fraction > 0.03f && elapsed > 4000) {
                            long left = (long) (elapsed * (1f - fraction) / fraction);
                            line += " · " + getString(R.string.progress_left, formatDuration(left));
                        }
                        progressText.setText(line + "\n" + getString(R.string.keep_open));
                    }
                });
            }

            @Override
            public boolean isCancelled() {
                return cancelRequested;
            }
        };

        new Thread(new Runnable() {
            @Override
            public void run() {
                Exporter.Result result = null;
                String error = null;
                long size = 0;
                try {
                    synchronized (codecLock) {
                        result = new Exporter(MainActivity.this, uri, v, t, temp,
                                t.aiMix > 0.01f ? AiEnhancer.get(MainActivity.this) : null, listener).run();
                    }
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (busy) {
                                progress.setProgress(975);
                                progressText.setText(getString(R.string.progress_save) + "\n" + getString(R.string.keep_open));
                            }
                        }
                    });
                    size = copyTo(cr, temp, target);
                } catch (Exporter.Cancelled e) {
                    error = getString(R.string.err_cancelled);
                } catch (IOException e) {
                    error = cancelRequested ? getString(R.string.err_cancelled) : getString(R.string.err_io, describe(e));
                } catch (OutOfMemoryError e) {
                    error = getString(R.string.err_memory);
                } catch (RuntimeException e) {
                    error = getString(R.string.err_unexpected, describe(e));
                } finally {
                    //noinspection ResultOfMethodCallIgnored
                    temp.delete();
                }
                if (error != null) {
                    result = null;
                    try {
                        DocumentsContract.deleteDocument(cr, target);
                    } catch (Exception ignored) {
                    }
                }
                final Exporter.Result fr = result;
                final String fe = error;
                final long fs = size;
                final long took = SystemClock.elapsedRealtime() - started;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        onExportFinished(target, fr, fe, fs, took);
                    }
                });
            }
        }, "export").start();
    }

    private long copyTo(ContentResolver cr, File from, Uri to) throws IOException {
        InputStream in = new FileInputStream(from);
        OutputStream out = null;
        long total = 0;
        try {
            try {
                out = cr.openOutputStream(to, "wt");
            } catch (IOException e) {
                out = cr.openOutputStream(to, "w");
            } catch (RuntimeException e) {
                out = cr.openOutputStream(to, "w");
            }
            if (out == null) throw new IOException("output");
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (cancelRequested) throw new IOException("cancelled");
                out.write(buf, 0, n);
                total += n;
            }
            out.flush();
        } catch (SecurityException e) {
            throw new IOException(String.valueOf(e.getMessage()));
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
            if (out != null) out.close();
        }
        return total;
    }

    private void onExportFinished(Uri target, Exporter.Result r, String error, long size, long tookMs) {
        busy = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        resultCard.setVisibility(View.VISIBLE);
        if (r == null) {
            outUri = null;
            resultTitle.setText(R.string.result_fail);
            resultTitle.setTextColor(color(R.color.error));
            resultText.setText(error + "\n\n" + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE);
            btnOpen.setVisibility(View.GONE);
            btnShare.setVisibility(View.GONE);
        } else {
            outUri = target;
            resultTitle.setText(R.string.result_ok);
            resultTitle.setTextColor(color(R.color.ok));
            StringBuilder sb = new StringBuilder();
            sb.append(getString(R.string.result_line, r.frames, r.width + "×" + r.height, formatSize(size), formatDuration(tookMs)));
            if (r.aiBackend != null) sb.append('\n').append(getString(R.string.result_ai, r.aiBackend));
            if (r.audioDropped) sb.append('\n').append(getString(R.string.result_no_audio));
            resultText.setText(sb.toString());
            btnOpen.setVisibility(View.VISIBLE);
            btnShare.setVisibility(View.VISIBLE);
        }
        refreshUi();
    }

    private void openResult(boolean share) {
        if (outUri == null) return;
        Intent i;
        if (share) {
            i = new Intent(Intent.ACTION_SEND);
            i.setType("video/mp4");
            i.putExtra(Intent.EXTRA_STREAM, outUri);
        } else {
            i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(outUri, "video/mp4");
        }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(share ? Intent.createChooser(i, getString(R.string.share)) : i);
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.no_player));
        } catch (SecurityException e) {
            toast(getString(R.string.no_player));
        }
    }

    // ------------------------------------------------------------------ yordamchi

    /** Xatoni foydalanuvchi skrinshot qilib yuborishi mumkin bo'lgan qisqa ko'rinishda tasvirlaydi. */
    private static String describe(Throwable e) {
        StringBuilder sb = new StringBuilder();
        sb.append(e.getClass().getSimpleName());
        if (e.getMessage() != null) sb.append(": ").append(e.getMessage());
        StackTraceElement[] st = e.getStackTrace();
        int shown = 0;
        for (int i = 0; i < st.length && shown < 3; i++) {
            if (st[i].getClassName().startsWith("uz.videosifat")) {
                sb.append("\n  ").append(st[i].getFileName()).append(':').append(st[i].getLineNumber());
                shown++;
            }
        }
        return sb.toString();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    @SuppressWarnings("deprecation")
    private int color(int res) {
        return getResources().getColor(res);
    }

    private static String formatSize(long bytes) {
        if (bytes >= 1L << 30) return String.format(Locale.US, "%.2f GB", bytes / (double) (1L << 30));
        if (bytes >= 1L << 20) return String.format(Locale.US, "%.1f MB", bytes / (double) (1L << 20));
        return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
    }

    private static String formatDuration(long ms) {
        long s = (ms + 500) / 1000;
        if (s >= 3600) return String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }
}
