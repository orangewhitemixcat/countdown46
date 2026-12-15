package com.yuyuan.countdown46;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int DEFAULT_SECONDS = 46;
    private static final int NOTIFICATION_COUNT = 6;
    private static final long NOTIFICATION_INTERVAL_MS = 500L;
    private static final String CHANNEL_ID = "countdown46_done";
    private static final int NOTIFICATION_ID = 4600;
    private static final int REQ_NOTIFICATION = 4601;
    private static final String PREFS_NAME = "countdown46";
    private static final String KEY_SECONDS = "seconds";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView secondsView;
    private TextView cycleView;
    private ProgressBar progressBar;
    private Button startButton;
    private GradientDrawable startButtonBg;
    private EditText secondsInput;
    private ScrollView mainView;
    private LinearLayout osdView;
    private TextView osdSecondsView;
    private boolean osdMode = false;

    private int totalSeconds = DEFAULT_SECONDS;
    private long totalMs = DEFAULT_SECONDS * 1000L;
    private long endAtElapsed = 0L;
    private int alertCount = 0;
    private int cycleCount = 0;
    private boolean running = false;
    private boolean alerting = false;
    private ToneGenerator toneGenerator;
    private Vibrator vibrator;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            long remaining = endAtElapsed - SystemClock.elapsedRealtime();
            if (remaining <= 0) {
                finishCountdown();
                return;
            }
            updateDisplay(remaining);
            handler.postDelayed(this, 100L);
        }
    };

    private final Runnable notificationLoop = new Runnable() {
        @Override
        public void run() {
            if (!alerting) return;
            alertCount++;
            showNotification(alertCount);
            beepOnce();
            vibrateOnce();
            if (alertCount < NOTIFICATION_COUNT) {
                handler.postDelayed(this, NOTIFICATION_INTERVAL_MS);
            } else {
                // After the 6th notification, wait one interval,
                // then automatically start the next countdown.
                handler.postDelayed(restartAfterAlert, NOTIFICATION_INTERVAL_MS);
            }
        }
    };

    private final Runnable restartAfterAlert = new Runnable() {
        @Override
        public void run() {
            if (!alerting) return;
            stopAlert();
            int seconds = parseInputSeconds();
            if (seconds < 0) seconds = totalSeconds;
            cycleCount++;
            if (cycleView != null) cycleView.setText("循環次數：" + cycleCount);
            startWithSeconds(seconds);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int savedSeconds = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getInt(KEY_SECONDS, DEFAULT_SECONDS);
        if (savedSeconds >= 1 && savedSeconds <= 999) {
            totalSeconds = savedSeconds;
            totalMs = savedSeconds * 1000L;
        }
        createNotificationChannel();
        requestNotificationPermissionIfNeeded();
        buildUi();
        updateDisplay(totalMs);
    }

    private void buildUi() {
        int pad = dp(24);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(pad, dp(32), pad, pad);
        root.setBackgroundColor(Color.rgb(255, 247, 237));

        TextView title = new TextView(this);
        title.setText("倒數計時");
        title.setTextSize(28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.rgb(67, 20, 7));
        title.setGravity(Gravity.CENTER);
        root.addView(title, matchWrap());

        secondsView = new TextView(this);
        secondsView.setText(String.valueOf(totalSeconds));
        secondsView.setTextSize(104);
        secondsView.setTypeface(Typeface.DEFAULT_BOLD);
        setSecondsColor(Color.rgb(234, 88, 12));
        secondsView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams secondsParams = matchWrap();
        secondsParams.topMargin = dp(16);
        root.addView(secondsView, secondsParams);

        TextView unit = new TextView(this);
        unit.setText("秒");
        unit.setTextSize(20);
        unit.setTextColor(Color.rgb(124, 45, 18));
        unit.setGravity(Gravity.CENTER);
        root.addView(unit, matchWrap());

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax((int) totalMs);
        progressBar.setProgress((int) totalMs);
        LinearLayout.LayoutParams progressParams = matchWrap();
        progressParams.topMargin = dp(20);
        progressParams.height = dp(14);
        root.addView(progressBar, progressParams);

        cycleView = new TextView(this);
        cycleView.setText("循環次數：0");
        cycleView.setTextSize(22);
        cycleView.setTypeface(Typeface.DEFAULT_BOLD);
        cycleView.setTextColor(Color.rgb(67, 20, 7));
        cycleView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cycleParams = matchWrap();
        cycleParams.topMargin = dp(20);
        root.addView(cycleView, cycleParams);

        TextView inputLabel = new TextView(this);
        inputLabel.setText("倒數秒數（1～999，最多 3 位數）");
        inputLabel.setTextSize(16);
        inputLabel.setTextColor(Color.rgb(124, 45, 18));
        inputLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams labelParams = matchWrap();
        labelParams.topMargin = dp(22);
        root.addView(inputLabel, labelParams);

        secondsInput = new EditText(this);
        secondsInput.setText(String.valueOf(totalSeconds));
        secondsInput.setHint("例如 46");
        secondsInput.setTextSize(30);
        secondsInput.setTypeface(Typeface.DEFAULT_BOLD);
        secondsInput.setGravity(Gravity.CENTER);
        secondsInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        secondsInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});
        secondsInput.setSelectAllOnFocus(true);
        secondsInput.setSingleLine(true);
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.WHITE);
        inputBg.setCornerRadius(dp(14));
        inputBg.setStroke(dp(2), Color.rgb(249, 115, 22));
        secondsInput.setBackground(inputBg);
        secondsInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (running || alerting) return;
                int seconds = parseInputSeconds();
                if (seconds > 0) {
                    totalSeconds = seconds;
                    totalMs = seconds * 1000L;
                    saveSeconds(seconds);
                    progressBar.setMax((int) totalMs);
                    updateDisplay(totalMs);
                }
            }
        });
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
                dp(190), dp(64));
        inputParams.topMargin = dp(8);
        root.addView(secondsInput, inputParams);

        startButton = new Button(this);
        startButton.setText("開始倒數");
        startButton.setTextSize(22);
        startButton.setTypeface(Typeface.DEFAULT_BOLD);
        startButton.setTextColor(Color.WHITE);
        startButton.setAllCaps(false);
        startButtonBg = new GradientDrawable();
        startButtonBg.setColor(Color.rgb(249, 115, 22));
        startButtonBg.setCornerRadius(dp(999));
        startButton.setBackground(startButtonBg);
        startButton.setOnClickListener(v -> {
            if (running || alerting) {
                closeApp();
            } else {
                startCountdown();
            }
        });
        LinearLayout.LayoutParams startParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(68));
        startParams.topMargin = dp(22);
        root.addView(startButton, startParams);

        Button resetButton = new Button(this);
        resetButton.setText("重設（停止循環）");
        resetButton.setTextSize(17);
        resetButton.setAllCaps(false);
        resetButton.setOnClickListener(v -> resetCountdown());
        LinearLayout.LayoutParams resetParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        resetParams.topMargin = dp(12);
        root.addView(resetButton, resetParams);

        Button osdButton = new Button(this);
        osdButton.setText("OSD（只顯示數字）");
        osdButton.setTextSize(17);
        osdButton.setTypeface(Typeface.DEFAULT_BOLD);
        osdButton.setAllCaps(false);
        osdButton.setOnClickListener(v -> enterOsdMode());
        LinearLayout.LayoutParams osdParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        osdParams.topMargin = dp(12);
        root.addView(osdButton, osdParams);

        mainView = new ScrollView(this);
        mainView.setFillViewport(true);
        mainView.addView(root, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        osdView = new LinearLayout(this);
        osdView.setOrientation(LinearLayout.VERTICAL);
        osdView.setGravity(Gravity.CENTER);
        osdView.setBackgroundColor(Color.BLACK);
        osdView.setVisibility(View.GONE);
        osdSecondsView = new TextView(this);
        osdSecondsView.setText(String.valueOf(totalSeconds));
        osdSecondsView.setTextSize(150);
        osdSecondsView.setTypeface(Typeface.DEFAULT_BOLD);
        osdSecondsView.setTextColor(Color.WHITE);
        osdSecondsView.setGravity(Gravity.CENTER);
        osdSecondsView.setPadding(dp(48), dp(32), dp(48), dp(32));
        osdSecondsView.setOnClickListener(v -> exitOsdMode());
        osdView.addView(osdSecondsView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.BLACK);
        frame.addView(mainView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        frame.addView(osdView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(frame);
    }

    private void setSecondsColor(int color) {
        secondsView.setTextColor(color);
        // OSD 數字固定白色，不跟主畫面變色
        if (osdSecondsView != null) osdSecondsView.setTextColor(Color.WHITE);
    }

    private void enterOsdMode() {
        osdMode = true;
        osdSecondsView.setText(secondsView.getText());
        mainView.setVisibility(View.GONE);
        osdView.setVisibility(View.VISIBLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setSystemBarsVisible(false);
    }

    private void exitOsdMode() {
        if (!osdMode) return;
        osdMode = false;
        osdView.setVisibility(View.GONE);
        mainView.setVisibility(View.VISIBLE);
        setSystemBarsVisible(true);
        if (!running && !alerting) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void setSystemBarsVisible(boolean visible) {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                if (visible) {
                    controller.show(WindowInsets.Type.statusBars()
                            | WindowInsets.Type.navigationBars());
                } else {
                    controller.setSystemBarsBehavior(
                            WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    controller.hide(WindowInsets.Type.statusBars()
                            | WindowInsets.Type.navigationBars());
                }
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(visible
                    ? View.SYSTEM_UI_FLAG_VISIBLE
                    : View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    @Override
    public void onBackPressed() {
        if (osdMode) {
            exitOsdMode();
        } else {
            super.onBackPressed();
        }
    }

    private void saveSeconds(int seconds) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit().putInt(KEY_SECONDS, seconds).apply();
    }

    private int parseInputSeconds() {
        if (secondsInput == null) return -1;
        String text = secondsInput.getText().toString().trim();
        if (text.isEmpty()) return -1;
        try {
            int seconds = Integer.parseInt(text);
            if (seconds < 1 || seconds > 999) return -1;
            return seconds;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void startCountdown() {
        int seconds = parseInputSeconds();
        if (seconds < 0) {
            Toast.makeText(this, "請輸入 1～999 的秒數", Toast.LENGTH_SHORT).show();
            secondsInput.requestFocus();
            return;
        }
        startWithSeconds(seconds);
    }

    private void startWithSeconds(int seconds) {
        stopAlert();
        handler.removeCallbacks(tick);
        totalSeconds = seconds;
        totalMs = seconds * 1000L;
        saveSeconds(seconds);
        if (!String.valueOf(seconds).equals(secondsInput.getText().toString())) {
            secondsInput.setText(String.valueOf(seconds));
        }
        running = true;
        endAtElapsed = SystemClock.elapsedRealtime() + totalMs;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setSecondsColor(Color.rgb(234, 88, 12));
        startButton.setText("結束程式");
        startButtonBg.setColor(Color.rgb(220, 38, 38));
        progressBar.setMax((int) totalMs);
        updateDisplay(totalMs);
        handler.post(tick);
    }

    private void resetCountdown() {
        stopAlert();
        handler.removeCallbacks(tick);
        running = false;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        int seconds = parseInputSeconds();
        if (seconds > 0) {
            totalSeconds = seconds;
            totalMs = seconds * 1000L;
        }
        setSecondsColor(Color.rgb(234, 88, 12));
        startButton.setText("開始倒數");
        startButtonBg.setColor(Color.rgb(249, 115, 22));
        progressBar.setMax((int) totalMs);
        updateDisplay(totalMs);
    }

    private void finishCountdown() {
        running = false;
        alerting = true;
        alertCount = 0;
        updateDisplay(0L);
        setSecondsColor(Color.rgb(220, 38, 38));
        startButton.setText("結束程式");
        startButtonBg.setColor(Color.rgb(220, 38, 38));
        Toast.makeText(this, "時間到！", Toast.LENGTH_SHORT).show();
        handler.post(notificationLoop);
    }

    private void closeApp() {
        stopAlert();
        handler.removeCallbacks(tick);
        running = false;
        finishAndRemoveTask();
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
                manager.cancel(NOTIFICATION_ID + i);
            }
        }
    }

    private void updateDisplay(long remainingMs) {
        long shown = remainingMs <= 0 ? 0 : (remainingMs + 999L) / 1000L;
        if (shown > totalSeconds) shown = totalSeconds;
        secondsView.setText(String.valueOf(shown));
        if (osdSecondsView != null) osdSecondsView.setText(String.valueOf(shown));
        progressBar.setProgress((int) Math.max(0L, Math.min(totalMs, remainingMs)));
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

    private void createNotificationChannel() {
        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "倒數結束", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("倒數到 0 時每 0.5 秒通知一次，共 6 次");
        channel.enableVibration(true);
        manager.createNotificationChannel(channel);
    }

    private void showNotification(int index) {
        NotificationManager manager =
                (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
                .setContentTitle("時間到！（" + index + "/" + NOTIFICATION_COUNT + "）")
                .setContentText(totalSeconds + " 秒倒數結束，第 "
                        + NOTIFICATION_COUNT + " 次通知後重新開始倒數")
                .setOnlyAlertOnce(false)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .build();
        manager.notify(NOTIFICATION_ID + index - 1, notification);
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQ_NOTIFICATION);
        }
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        stopAlert();
        handler.removeCallbacksAndMessages(null);
        if (toneGenerator != null) {
            toneGenerator.release();
            toneGenerator = null;
        }
        super.onDestroy();
    }
}
