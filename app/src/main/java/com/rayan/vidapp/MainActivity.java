package com.rayan.vidapp;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.VideoView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

public class MainActivity extends Activity {

    private static final String API = "https://vidbot.hdhyfhslamh480.workers.dev";
    private static final int PICK = 77;
    private static final int MAX_SIDE = 1024;
    private static final int POLL_MS = 3000;
    private static final int MAX_WAIT_MS = 170000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private ImageView preview;
    private TextView status;
    private ProgressBar bar;
    private Button pick, convert, save, share;
    private VideoView player;
    private byte[] jpeg;
    private String videoUrl;
    private String lastError;
    private volatile boolean cancelled = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 17) getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        buildUi();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = dp(18);
        root.setPadding(p, p, p, p);
        scroll.addView(root, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(this);
        title.setText(R.string.title);
        title.setTextSize(22);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText(R.string.subtitle);
        sub.setTextSize(14);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(8), 0, dp(14));
        root.addView(sub);

        preview = new ImageView(this);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260));
        preview.setLayoutParams(ip);
        preview.setAdjustViewBounds(true);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(preview);

        pick = new Button(this);
        pick.setText(R.string.pick);
        root.addView(pick, buttonParams());

        convert = new Button(this);
        convert.setText(R.string.convert);
        convert.setEnabled(false);
        root.addView(convert, buttonParams());

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setIndeterminate(true);
        bar.setVisibility(View.GONE);
        root.addView(bar, buttonParams());

        status = new TextView(this);
        status.setTextSize(15);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(12), 0, dp(6));
        root.addView(status);

        player = new VideoView(this);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(320));
        player.setLayoutParams(vp);
        player.setVisibility(View.GONE);
        root.addView(player);

        save = new Button(this);
        save.setText(R.string.save);
        save.setVisibility(View.GONE);
        root.addView(save, buttonParams());

        share = new Button(this);
        share.setText(R.string.share);
        share.setVisibility(View.GONE);
        root.addView(share, buttonParams());

        setContentView(scroll);

        pick.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { openPicker(); }
        });
        convert.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startConvert(); }
        });
        save.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { saveVideo(); }
        });
        share.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { shareVideo(); }
        });
    }

    private LinearLayout.LayoutParams buttonParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        return lp;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private void openPicker() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, getString(R.string.pick)), PICK);
        } catch (Exception e) {
            setStatus(getString(R.string.no_picker), false);
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != PICK || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        setStatus(getString(R.string.preparing), true);
        new Thread(new Runnable() {
            public void run() {
                try {
                    byte[] bytes = loadScaledJpeg(uri);
                    if (bytes == null || bytes.length == 0) throw new Exception("empty");
                    jpeg = bytes;
                    final Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    ui.post(new Runnable() {
                        public void run() {
                            preview.setImageBitmap(bmp);
                            convert.setEnabled(true);
                            save.setVisibility(View.GONE);
                            share.setVisibility(View.GONE);
                            player.setVisibility(View.GONE);
                            videoUrl = null;
                            setStatus(getString(R.string.ready), false);
                        }
                    });
                } catch (Exception e) {
                    ui.post(new Runnable() {
                        public void run() { setStatus(getString(R.string.bad_image), false); }
                    });
                }
            }
        }).start();
    }

    private byte[] loadScaledJpeg(Uri uri) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        InputStream in = getContentResolver().openInputStream(uri);
        BitmapFactory.decodeStream(in, null, bounds);
        in.close();
        int sample = 1;
        int longest = Math.max(bounds.outWidth, bounds.outHeight);
        while (longest / sample > MAX_SIDE) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        in = getContentResolver().openInputStream(uri);
        Bitmap bmp = BitmapFactory.decodeStream(in, null, opts);
        in.close();
        if (bmp == null) throw new Exception("decode");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, 88, out);
        byte[] bytes = out.toByteArray();
        bmp.recycle();
        return bytes;
    }

    private void startConvert() {
        if (jpeg == null) return;
        cancelled = true;
        ui.post(new Runnable() {
            public void run() {
                cancelled = false;
                convert.setEnabled(false);
                pick.setEnabled(false);
                bar.setVisibility(View.VISIBLE);
                player.setVisibility(View.GONE);
                save.setVisibility(View.GONE);
                share.setVisibility(View.GONE);
                setStatus(getString(R.string.uploading), true);
            }
        });
        new Thread(new Runnable() {
            public void run() {
                try {
                    String id = upload(jpeg);
                    ui.post(new Runnable() {
                        public void run() { setStatus(getString(R.string.processing), true); }
                    });
                    long start = System.currentTimeMillis();
                    while (System.currentTimeMillis() - start < MAX_WAIT_MS) {
                        Thread.sleep(POLL_MS);
                        JSONObject st = poll(id);
                        String state = st.optString("state");
                        if ("done".equals(state)) {
                            String url = st.optString("video_url", "");
                            if (url.length() == 0) throw new Exception(getString(R.string.upstream_empty));
                            showVideo(url);
                            return;
                        }
                        if ("failed".equals(state)) {
                            throw new Exception(st.optString("message", getString(R.string.failed)));
                        }
                    }
                    throw new Exception(getString(R.string.timeout));
                } catch (final Exception e) {
                    lastError = e.getMessage();
                    ui.post(new Runnable() {
                        public void run() {
                            bar.setVisibility(View.GONE);
                            convert.setEnabled(true);
                            pick.setEnabled(true);
                            boolean showDetail = lastError != null && lastError.matches(".*[\u0600-\u06FF].*");
                            setStatus(getString(R.string.failed) + (showDetail ? "\n" + lastError : ""), false);
                        }
                    });
                }
            }
        }).start();
    }

    private String upload(byte[] bytes) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(API + "/api/convert").openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(20000);
        c.setReadTimeout(60000);
        c.setFixedLengthStreamingMode(bytes.length);
        c.setRequestProperty("Content-Type", "image/jpeg");
        c.setRequestProperty("Accept", "application/json");
        OutputStream os = c.getOutputStream();
        os.write(bytes);
        os.flush();
        os.close();
        String body = readAll(c);
        int code = c.getResponseCode();
        c.disconnect();
        JSONObject o = new JSONObject(body);
        if (code != 200 || !o.optBoolean("ok", false)) {
            String m = o.optString("message", "");
            if (m.length() == 0) m = o.optString("error", getString(R.string.failed));
            throw new Exception(m);
        }
        return o.optString("id");
    }

    private JSONObject poll(String id) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(API + "/api/result?id=" + URLEncoder.encode(id, "UTF-8")).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        String body = readAll(c);
        c.disconnect();
        return new JSONObject(body);
    }

    private String readAll(HttpURLConnection c) throws Exception {
        InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
        if (in == null) return "{}";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }

    private void showVideo(final String url) {
        videoUrl = url;
        ui.post(new Runnable() {
            public void run() {
                bar.setVisibility(View.GONE);
                convert.setEnabled(true);
                pick.setEnabled(true);
                setStatus(getString(R.string.done), false);
                try {
                    player.setVideoURI(Uri.parse(url));
                    player.setVisibility(View.VISIBLE);
                    player.start();
                } catch (Exception e) { }
                save.setVisibility(View.VISIBLE);
                share.setVisibility(View.VISIBLE);
            }
        });
    }

    private void saveVideo() {
        if (videoUrl == null) return;
        setStatus(getString(R.string.saving), true);
        new Thread(new Runnable() {
            public void run() {
                try {
                    File out = new File(getExternalFilesDir(null), "video_" + System.currentTimeMillis() + ".mp4");
                    InputStream in = new URL(videoUrl).openStream();
                    FileOutputStream fos = new FileOutputStream(out);
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                    fos.close();
                    in.close();
                    final String msg;
                    if (Build.VERSION.SDK_INT >= 29) {
                        ContentValues cv = new ContentValues();
                        cv.put(MediaStore.Video.Media.DISPLAY_NAME, out.getName());
                        cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
                        cv.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/PhotoVideo");
                        Uri uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
                        OutputStream os = getContentResolver().openOutputStream(uri);
                        InputStream in2 = new java.io.FileInputStream(out);
                        while ((n = in2.read(buf)) > 0) os.write(buf, 0, n);
                        in2.close();
                        os.close();
                        msg = getString(R.string.saved);
                    } else {
                        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "PhotoVideo");
                        if (!dir.exists()) dir.mkdirs();
                        File dest = new File(dir, out.getName());
                        InputStream in3 = new java.io.FileInputStream(out);
                        FileOutputStream fos2 = new FileOutputStream(dest);
                        while ((n = in3.read(buf)) > 0) fos2.write(buf, 0, n);
                        in3.close();
                        fos2.close();
                        MediaScannerConnection.scanFile(MainActivity.this, new String[]{dest.getAbsolutePath()}, null, null);
                        msg = getString(R.string.saved);
                    }
                    ui.post(new Runnable() {
                        public void run() { setStatus(msg, false); }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        public void run() { setStatus(getString(R.string.save_failed), false); }
                    });
                }
            }
        }).start();
    }

    private void shareVideo() {
        if (videoUrl == null) return;
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, videoUrl);
        startActivity(Intent.createChooser(i, getString(R.string.share)));
    }

    private void setStatus(String text, boolean busy) {
        status.setText(text);
        bar.setVisibility(busy ? View.VISIBLE : View.GONE);
    }
}
