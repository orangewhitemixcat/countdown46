package com.yuyuan.countdown46;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Foreground service that owns the countdown loop.
 *
 * The timer used to run on a Handler inside MainActivity. That stops
 * working when the screen is turned off: the activity is paused, the
 * CPU goes to sleep, Handler messages (based on uptime) stop firing,
 * and Android may freeze/kill the background process. FLAG_KEEP_SCREEN_ON
 * only prevents the automatic screen timeout while the app is in the
 * foreground; it does nothing once the user locks the phone.
 *
 * Running the loop here, as a foreground service holding a partial
 * wake lock, keeps the CPU awake and the process alive with the
 * screen off, so the countdown, the 6 alerts and the auto-restart
 * all happen on time.
 */
public class TimerService extends Service {
    public static final String ACTION_START = "com.yuyuan.countdown46.START";
    public static final String EXTRA_SECONDS = "seconds";

    private static final int NOTIFICATION_COUNT = 6;
    private static final long NOTIFICATION_INTERVAL_MS = 500L;
    private static final String ALERT_CHANNEL_ID = "countdown46_done";
    private static final String RUNNING_CHANNEL_ID = "countdown46_running";
    private static final int ALERT_NOTIFICATION_ID = 4600;
    private static final int FOREGROUND_NOTIFICATION_ID = 4599;
    private static final String PREFS_NAME = "countdown46";
    private static final String KEY_SECONDS = "seconds";

    // State read by MainActivity to draw the UI.
    public static volatile boolean active = false;
    public static volatile boolean running = false;
    public static volatile boolean alerting = false;
    public static volatile int totalSeconds = 46;
    public static volatile long totalMs = 46000L;
    public static volatile long endAtElapsed = 0L;
    public static volatile int cycleCount = 0;
    /** Seconds to use for the next cycle; updated when the user edits the input. */
    public static volatile int nextSeconds = 46;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wakeLock;
    private ToneGenerator toneGenerator;
    private Vibrator vibrator;
    private int alertCount = 0;
    private long lastShownSecond = -1L;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            long remaining = endAtElapsed - SystemClock.elapsedRealtime();
            if (remaining <= 0) {
                finishCountdown();
                return;
            }
            long shown = (remaining + 999L) / 1000L;
            if (shown != lastShownSecond) {
                lastShownSecond = shown;
                updateForegroundNotification("剩餘 " + shown + " 秒・循環 "
                        + cycleCount + " 次");
            }
            handler.postDelayed(this, 100L);
        }
    };

    private final Runnable notificationLoop = new Runnable() {
        @Override
        public void run() {
            if (!alerting) return;
            alertCount++;
            showAlertNotification(alertCount);
            beepOnce();
            vibrateOnce();
            if (alertCount < NOTIFICATION_COUNT) {
                handler.postDelayed(this, NOTIFICATION_INTERVAL_MS);
            } else {
                handler.postDelayed(restartAfterAlert, NOTIFICATION_INTERVAL_MS);
            }
        }
    };

    private final Runnable restartAfterAlert = new Runnable() {
        @Override
        public void run() {
            if (!alerting) return;
            stopAlert();
            cycleCount++;
            int seconds = nextSeconds;
            if (seconds < 1 || seconds > 999) seconds = totalSeconds;
            startWithSeconds(seconds);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannels();
        PowerManager powerManager =
                (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (powerManager != null) {
            wakeLock = powerManager.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK, "countdown46:timer");
            wakeLock.setReferenceCounted(false);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        int seconds;
        if (intent != null && intent.hasExtra(EXTRA_SECONDS)) {
            seconds = intent.getIntExtra(EXTRA_SECONDS, totalSeconds);
        } else {
            // Restarted by the system after being killed: resume with saved seconds.
            seconds = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .getInt(KEY_SECONDS, totalSeconds);
        }
        if (seconds < 1 || seconds > 999) seconds = 46;
        nextSeconds = seconds;

        active = true;
        startForegroundWithNotification("倒數計時進行中");
        if (wakeLock != null && !wakeLock.isHeld()) {
            wakeLock.acquire();
        }
        startWithSeconds(seconds);
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        stopAlert();
        running = false;
        alerting = false;
        active = false;
        if (toneGenerator != null) {
            toneGenerator.release();
            toneGenerator = null;
        }
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        super.onDestroy();
    }

    private void startWithSeconds(int seconds) {
        stopAlert();
        handler.removeCallbacks(tick);
        totalSeconds = seconds;
        totalMs = seconds * 1000L;
        nextSeconds = seconds;
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit().putInt(KEY_SECONDS, seconds).apply();
        alerting = false;
        running = true;
        lastShownSecond = -1L;
        endAtElapsed = SystemClock.elapsedRealtime() + totalMs;
        updateForegroundNotification("剩餘 " + seconds + " 秒・循環 "
                + cycleCount + " 次");
        handler.post(tick);
    }

    private void finishCountdown() {
        running = false;
        alerting = true;
        alertCount = 0;
        updateForegroundNotification("時間到！通知中・循環 " + cycleCount + " 次");
        handler.post(notificationLoop);
    }

    private void stopAlert() {
        if (!alerting) return;
        alerting = false;
        handler.removeCallbacks(notificationLoop);
        handler.removeCallbacks(restartAfterAlert);
        try {
            if (toneGenerator != null) toneGenerator.stopTone();
        } catch (RuntimeException ignored) {
        }
        if (vibrator != null) vibrator.cancel();
        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            for (int i = 0; i < NOTIFICATION_COUNT; i++) {
                manager.cancel(ALERT_NOTIFICATION_ID + i);
            }
        }
    }

    private void beepOnce() {
        try {
            if (toneGenerator == null) {
                toneGenerator = new ToneGenerator(AudioManager.STREAM_ALARM, 100);
            }
            toneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP2, 420);
        } catch (RuntimeException ignored) {
            // Vibration and notification still alert the user if sound is unavailable.
        }
    }

    private void vibrateOnce() {
        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator == null || !vibrator.hasVibrator()) return;
        vibrator.vibrate(VibrationEffect.createOneShot(
                250L, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    private void createNotificationChannels() {
        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel alertChannel = new NotificationChannel(
                ALERT_CHANNEL_ID, "倒數結束", NotificationManager.IMPORTANCE_HIGH);
        alertChannel.setDescription("倒數到 0 時每 0.5 秒通知一次，共 6 次");
        alertChannel.enableVibration(true);
        manager.createNotificationChannel(alertChannel);

        NotificationChannel runningChannel = new NotificationChannel(
                RUNNING_CHANNEL_ID, "倒數進行中", NotificationManager.IMPORTANCE_LOW);
        runningChannel.setDescription("倒數計時在背景／關閉螢幕時繼續計時");
        manager.createNotificationChannel(runningChannel);
    }

    private PendingIntent openAppIntent() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification buildForegroundNotification(String text) {
        return new Notification.Builder(this, RUNNING_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("倒數計時")
                .setContentText(text)
                .setContentIntent(openAppIntent())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    private void startForegroundWithNotification(String text) {
        Notification notification = buildForegroundNotification(text);
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(FOREGROUND_NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(FOREGROUND_NOTIFICATION_ID, notification);
        }
    }

    private void updateForegroundNotification(String text) {
        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(FOREGROUND_NOTIFICATION_ID,
                    buildForegroundNotification(text));
        }
    }

    private void showAlertNotification(int index) {
        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Notification notification = new Notification.Builder(this, ALERT_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("時間到！（" + index + "/" + NOTIFICATION_COUNT + "）")
                .setContentText(totalSeconds + " 秒倒數結束，第 "
                        + NOTIFICATION_COUNT + " 次通知後重新開始倒數")
                .setOnlyAlertOnce(false)
                .setContentIntent(openAppIntent())
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .build();
        manager.notify(ALERT_NOTIFICATION_ID + index - 1, notification);
    }
}
