package com.example.rummypulse.utils;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.example.rummypulse.ui.festive.NewYearSeason;

import java.util.Calendar;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Plays a looping festive bell tune during the holiday season: "Jingle Bells" through
 * Christmas and "Auld Lang Syne" during the New Year days ({@link NewYearSeason}).
 *
 * <p>Each screen passes itself as the owner. A new owner takes over the music that is
 * already playing, so moving between screens does not restart it, and {@link #stop(Object)}
 * only stops the music if the caller still owns it. Must be called on the main thread.
 */
public final class ChristmasJinglePlayer {

    private static final String TAG = "ChristmasJingle";
    /** Lets the next screen take over before the music is released. */
    private static final long HANDOVER_GRACE_MS = 400L;
    private static final long FADE_OUT_MS = 1200L;
    private static final int FADE_STEPS = 12;
    /** Window in which {@link AudioManager#isMusicActive()} may still report our own track. */
    private static final long OWN_AUDIO_SETTLE_MS = 1500L;

    @Nullable
    private static Handler mainHandler;
    private static final ExecutorService renderExecutor = Executors.newSingleThreadExecutor();

    @Nullable
    private static short[] loopPcm;
    private static boolean loopIsNewYear;
    @Nullable
    private static Object owner;
    @Nullable
    private static AudioTrack track;
    private static boolean rendering;
    private static float volume = 1f;
    private static int fadeStep;
    private static long lastReleaseUptimeMs = -OWN_AUDIO_SETTLE_MS;

    private static final Runnable releaseRunnable = ChristmasJinglePlayer::release;
    private static final Runnable fadeStepRunnable = new Runnable() {
        @Override
        public void run() {
            fadeStep++;
            float next = 1f - (float) fadeStep / FADE_STEPS;
            if (next <= 0f) {
                owner = null;
                release();
                return;
            }
            applyVolume(next);
            mainHandler().postDelayed(this, FADE_OUT_MS / FADE_STEPS);
        }
    };

    private ChristmasJinglePlayer() {
    }

    private static Handler mainHandler() {
        Handler handler = mainHandler;
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
            mainHandler = handler;
        }
        return handler;
    }

    /** {@code calendarMonth} uses {@link Calendar} month constants. Season runs 1 Dec to 6 Jan. */
    static boolean isChristmasSeason(int calendarMonth, int dayOfMonth) {
        return calendarMonth == Calendar.DECEMBER
                || (calendarMonth == Calendar.JANUARY && dayOfMonth <= 6);
    }

    /** Loops the music until {@code requester} calls {@link #stop(Object)}. */
    public static void playContinuously(@NonNull Context context, @NonNull Object requester) {
        start(context, requester, 0L);
    }

    /** Plays the music for {@code durationMs}, fading out at the end, unless stopped earlier. */
    public static void playFor(@NonNull Context context, @NonNull Object requester, long durationMs) {
        start(context, requester, durationMs);
    }

    public static void stop(@NonNull Object requester) {
        if (owner != requester) {
            return;
        }
        owner = null;
        mainHandler().removeCallbacks(fadeStepRunnable);
        mainHandler().removeCallbacks(releaseRunnable);
        mainHandler().postDelayed(releaseRunnable, HANDOVER_GRACE_MS);
    }

    private static void start(@NonNull Context context, @NonNull Object requester, long durationMs) {
        boolean audioAlive = track != null || rendering;
        if (!audioAlive && !canStart(context)) {
            return;
        }
        mainHandler().removeCallbacks(releaseRunnable);
        mainHandler().removeCallbacks(fadeStepRunnable);
        owner = requester;
        applyVolume(1f);
        if (durationMs > 0) {
            fadeStep = 0;
            mainHandler().postDelayed(fadeStepRunnable, Math.max(0L, durationMs - FADE_OUT_MS));
        }
        if (audioAlive) {
            return;
        }
        boolean newYear = NewYearSeason.isActiveNow();
        if (loopPcm != null && loopIsNewYear == newYear) {
            startTrack(loopPcm);
            return;
        }
        rendering = true;
        renderExecutor.execute(() -> {
            short[] pcm = newYear ? BellMelodySynth.auldLangSyne() : BellMelodySynth.jingleBells();
            mainHandler().post(() -> {
                rendering = false;
                loopPcm = pcm;
                loopIsNewYear = newYear;
                if (owner != null) {
                    startTrack(pcm);
                }
            });
        });
    }

    private static boolean canStart(@NonNull Context context) {
        Calendar now = Calendar.getInstance();
        if (!isChristmasSeason(now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH))) {
            Log.d(TAG, "Skipped: outside Christmas season");
            return false;
        }
        AudioManager audioManager = context.getSystemService(AudioManager.class);
        if (audioManager == null) {
            Log.d(TAG, "Skipped: no AudioManager");
            return false;
        }
        // Stay quiet when the phone is silenced or the user is already listening to something.
        if (audioManager.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) {
            Log.d(TAG, "Skipped: ringer is silent/vibrate");
            return false;
        }
        boolean recentlyPlayedOurOwn =
                SystemClock.uptimeMillis() - lastReleaseUptimeMs < OWN_AUDIO_SETTLE_MS;
        if (!recentlyPlayedOurOwn && audioManager.isMusicActive()) {
            Log.d(TAG, "Skipped: other music is playing");
            return false;
        }
        return true;
    }

    private static void startTrack(@NonNull short[] pcm) {
        AudioTrack created;
        try {
            created = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(BellMelodySynth.SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.length * 2)
                    .build();
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not create AudioTrack", e);
            return;
        }
        int written = created.write(pcm, 0, pcm.length);
        if (written < 0) {
            Log.w(TAG, "AudioTrack write failed: " + written);
            created.release();
            return;
        }
        int loopResult = created.setLoopPoints(0, pcm.length, -1);
        if (loopResult != AudioTrack.SUCCESS) {
            Log.w(TAG, "AudioTrack loop setup failed: " + loopResult);
        }
        created.setVolume(volume);
        try {
            created.play();
        } catch (IllegalStateException e) {
            Log.w(TAG, "AudioTrack play failed", e);
            created.release();
            return;
        }
        track = created;
        Log.d(TAG, "Playing jingle");
    }

    private static void applyVolume(float newVolume) {
        volume = newVolume;
        if (track != null) {
            track.setVolume(newVolume);
        }
    }

    private static void release() {
        mainHandler().removeCallbacks(fadeStepRunnable);
        if (track == null) {
            return;
        }
        try {
            track.stop();
        } catch (IllegalStateException ignored) {
            // Track was never started or already stopped.
        }
        track.release();
        track = null;
        lastReleaseUptimeMs = SystemClock.uptimeMillis();
        Log.d(TAG, "Stopped jingle");
    }
}
