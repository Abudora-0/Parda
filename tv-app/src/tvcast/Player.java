package tvcast;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.AudioManager;
import android.media.ExifInterface;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plays what a DLNA controller sends: a video, a song or a photo. It may be called from any thread;
 * the views and the media player are only touched on the main thread.
 */
final class Player {
    interface Screen {
        /** True while a Parda cast has the screen. */
        boolean isCasting();
        void playingSound(String title);
        void playbackEnded(boolean failed);
        void playbackState(String state);
    }

    private static final int MAX_PHOTO = 40 * 1024 * 1024;

    private final Activity activity;
    private final FrameLayout layout;
    private final Screen screen;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaPlayer media;
    private SurfaceView video;
    private ImageView photo;
    private boolean prepared;
    private int resumeAt;
    private volatile String url = "";
    private volatile String metadata = "";
    private volatile String state = "NO_MEDIA_PRESENT";
    private volatile int position;
    private volatile int duration;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (media == null || !prepared) return;
            position = media.getCurrentPosition();
            main.postDelayed(this, 500);
        }
    };

    Player(Activity activity, FrameLayout layout, Screen screen) {
        this.activity = activity;
        this.layout = layout;
        this.screen = screen;
    }

    String url() {
        return url;
    }

    String metadata() {
        return metadata;
    }

    String state() {
        return state;
    }

    int position() {
        return position;
    }

    int duration() {
        return duration;
    }

    boolean active() {
        return state.equals("PLAYING") || state.equals("PAUSED_PLAYBACK") || state.equals("TRANSITIONING");
    }

    boolean load(final String newUrl, final String newMetadata) {
        if (screen.isCasting()) return false;
        url = newUrl;
        metadata = newMetadata;
        position = 0;
        duration = 0;
        state = "STOPPED";
        main.post(new Runnable() {
            @Override
            public void run() {
                // A photo stays up until the next one is ready.
                closeMedia();
                resumeAt = 0;
            }
        });
        return true;
    }

    void play() {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (url.length() == 0 || screen.isCasting()) return;
                if (media == null) {
                    open();
                } else if (prepared) {
                    media.start();
                    setState("PLAYING");
                    main.post(tick);
                }
            }
        });
    }

    void pause() {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (media == null || !prepared || !media.isPlaying()) return;
                media.pause();
                setState("PAUSED_PLAYBACK");
            }
        });
    }

    void toggle() {
        if (state.equals("PLAYING")) pause();
        else play();
    }

    void seek(final int ms) {
        main.post(new Runnable() {
            @Override
            public void run() {
                if (media != null && prepared) {
                    position = Math.max(0, Math.min(ms, duration));
                    media.seekTo(position);
                } else {
                    resumeAt = ms;
                }
            }
        });
    }

    void stop() {
        main.post(new Runnable() {
            @Override
            public void run() {
                end(false);
            }
        });
    }

    /** Main thread only: takes everything off the screen. */
    void release() {
        closeMedia();
        removePhoto();
        url = "";
        metadata = "";
        state = "NO_MEDIA_PRESENT";
    }

    private void end(boolean failed) {
        if (media == null && photo == null && !active()) return;
        closeMedia();
        removePhoto();
        position = 0;
        setState("STOPPED");
        screen.playbackEnded(failed);
    }

    private void setState(String value) {
        state = value;
        screen.playbackState(value);
    }

    private void open() {
        setState("TRANSITIONING");
        String kind = field("class");
        if (kind.contains("imageItem") || url.matches("(?i).*\\.(jpe?g|png|gif|webp)(\\?.*)?$")) {
            showPhoto(url);
        } else if (kind.contains("audioItem")) {
            removePhoto();
            screen.playingSound(field("title"));
            startMedia(null);
        } else {
            removePhoto();
            video = new SurfaceView(activity);
            video.getHolder().addCallback(new SurfaceHolder.Callback() {
                @Override
                public void surfaceCreated(SurfaceHolder holder) {
                    if (media == null) startMedia(holder);
                }

                @Override
                public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                }

                @Override
                public void surfaceDestroyed(SurfaceHolder holder) {
                }
            });
            layout.addView(video, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        }
    }

    private void startMedia(SurfaceHolder holder) {
        media = new MediaPlayer();
        media.setAudioStreamType(AudioManager.STREAM_MUSIC);
        if (holder != null) media.setDisplay(holder);
        media.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
            @Override
            public void onVideoSizeChanged(MediaPlayer mp, int width, int height) {
                fit(width, height);
            }
        });
        media.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
            @Override
            public void onPrepared(MediaPlayer mp) {
                prepared = true;
                duration = Math.max(0, mp.getDuration());
                if (resumeAt > 0) mp.seekTo(resumeAt);
                mp.start();
                setState("PLAYING");
                main.post(tick);
            }
        });
        media.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
            @Override
            public void onCompletion(MediaPlayer mp) {
                end(false);
            }
        });
        media.setOnErrorListener(new MediaPlayer.OnErrorListener() {
            @Override
            public boolean onError(MediaPlayer mp, int what, int extra) {
                end(true);
                return true;
            }
        });
        try {
            media.setDataSource(url);
            media.prepareAsync();
        } catch (IOException e) {
            end(true);
        } catch (IllegalArgumentException e) {
            end(true);
        }
    }

    // Keeps the picture's shape inside the screen.
    private void fit(int width, int height) {
        if (video == null || width <= 0 || height <= 0) return;
        float scale = Math.min(layout.getWidth() / (float) width, layout.getHeight() / (float) height);
        video.setLayoutParams(new FrameLayout.LayoutParams(Math.round(width * scale), Math.round(height * scale),
                Gravity.CENTER));
    }

    private void closeMedia() {
        main.removeCallbacks(tick);
        prepared = false;
        if (media != null) {
            media.release();
            media = null;
        }
        if (video != null) {
            layout.removeView(video);
            video = null;
        }
    }

    private void removePhoto() {
        if (photo != null) {
            layout.removeView(photo);
            photo = null;
        }
    }

    private void showPhoto(final String from) {
        new Thread() {
            @Override
            public void run() {
                Bitmap bitmap = null;
                try {
                    bitmap = decode(download(from));
                } catch (IOException e) {
                    e.printStackTrace();
                } catch (OutOfMemoryError e) {
                    e.printStackTrace();
                }
                final Bitmap picture = bitmap;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!from.equals(url) || !state.equals("TRANSITIONING")) return;
                        if (picture == null) {
                            end(true);
                            return;
                        }
                        if (photo == null) {
                            photo = new ImageView(activity);
                            photo.setBackgroundColor(0xff000000);
                            layout.addView(photo);
                        }
                        photo.setImageBitmap(picture);
                        setState("PLAYING");
                    }
                });
            }
        }.start();
    }

    private static byte[] download(String from) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(from).openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(10000);
        try {
            InputStream in = connection.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[32 * 1024];
            for (int got = in.read(buffer); got >= 0; got = in.read(buffer)) {
                out.write(buffer, 0, got);
                if (out.size() > MAX_PHOTO) throw new IOException("photo too large");
            }
            return out.toByteArray();
        } finally {
            connection.disconnect();
        }
    }

    // Scaled down to about the screen's size, and turned the way the camera held it.
    private static Bitmap decode(byte[] data) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 1920) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (bitmap == null || Build.VERSION.SDK_INT < 24) return bitmap;
        int orientation = new ExifInterface(new ByteArrayInputStream(data))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        int degrees = orientation == ExifInterface.ORIENTATION_ROTATE_90 ? 90
                : orientation == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                : orientation == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
        if (degrees == 0) return bitmap;
        Matrix turn = new Matrix();
        turn.postRotate(degrees);
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), turn, true);
    }

    // A value from the DIDL-Lite description, such as <dc:title>.
    private String field(String name) {
        Matcher m = Pattern.compile("<(?:\\w+:)?" + name + "(?:\\s[^>]*)?>([^<]*)<").matcher(metadata);
        return m.find() ? m.group(1) : "";
    }
}
