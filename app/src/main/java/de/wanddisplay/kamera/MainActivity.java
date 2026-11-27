package de.wanddisplay.kamera;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.rtsp.RtspMediaSource;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.PlayerView;

/**
 * Vollbild-Livebild der Kamera.
 *
 * Nach einigen Minuten ohne Berührung wird der Bildschirm schwarz und auf die kleinste
 * Helligkeit gestellt. Technisch bleibt er dabei an: Er reagiert auf Berührung und der
 * Stream läuft weiter, darum ist das Livebild nach einem Tipper sofort da.
 */
public class MainActivity extends Activity implements MotionPoller.Listener {

    static final String REOLINK_PACKAGE = "com.mcu.reolink";

    private static final long CONTROLS_HIDE_MS = 6_000;
    private static final long WATCHDOG_MS = 10_000;
    /** So oft hintereinander ohne neues Bild, dann wird neu verbunden (3 x 10 s). */
    private static final int MAX_STUCK_CHECKS = 3;
    private static final long FIRST_RETRY_MS = 2_000;
    private static final long MAX_RETRY_MS = 30_000;
    private static final int RETURN_REQUEST_CODE = 42;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private Prefs prefs;
    private PlayerView playerView;
    private View blackOverlay;
    private View controls;
    private TextView statusText;

    private ExoPlayer player;
    private MotionPoller motionPoller;
    private WifiManager.WifiLock wifiLock;

    private boolean started;
    private boolean dimmed;
    private boolean swallowGesture;
    private boolean reconnectPending;
    private boolean variantConfirmed;
    private long retryDelayMs = FIRST_RETRY_MS;
    private int pathVariant;
    private long lastProgress = -1;
    private int stuckChecks;

    private final Runnable dimRunnable = this::enterDim;
    private final Runnable hideControlsRunnable = this::hideControls;
    private final Runnable reconnectRunnable = () -> {
        reconnectPending = false;
        startPlayer();
    };
    private final Runnable watchdogRunnable = new Runnable() {
        @Override
        public void run() {
            checkStream();
            handler.postDelayed(this, WATCHDOG_MS);
        }
    };

    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onPlaybackStateChanged(int playbackState) {
            if (playbackState == Player.STATE_READY) {
                hideStatus();
                retryDelayMs = FIRST_RETRY_MS;
                if (!variantConfirmed) {
                    variantConfirmed = true;
                    prefs.setPathVariant(pathVariant);
                }
            } else if (playbackState == Player.STATE_ENDED) {
                scheduleReconnect("Stream beendet");
            }
        }

        @Override
        public void onPlayerError(PlaybackException error) {
            scheduleReconnect(describe(error));
        }
    };

    // ------------------------------------------------------------------ Lebenszyklus

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        motionPoller = new MotionPoller(this);

        Window window = getWindow();
        // Solange das Livebild vorne ist, geht der Bildschirm nie von selbst aus –
        // auch ohne Ladekabel und ohne die Entwickler-Option „Aktiv bleiben“.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                    | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON);
        }

        setContentView(R.layout.activity_main);
        playerView = findViewById(R.id.player_view);
        blackOverlay = findViewById(R.id.black_overlay);
        controls = findViewById(R.id.controls);
        statusText = findViewById(R.id.status_text);

        playerView.setUseController(false);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER);
        playerView.setKeepContentOnPlayerReset(true);
        playerView.setShutterBackgroundColor(Color.BLACK);

        findViewById(R.id.touch_layer).setOnClickListener(v -> toggleControls());
        findViewById(R.id.btn_recordings).setOnClickListener(v -> openRecordings());
        findViewById(R.id.btn_reconnect).setOnClickListener(v -> {
            hideControls();
            retryDelayMs = FIRST_RETRY_MS;
            restartPlayerNow();
        });
        View settingsButton = findViewById(R.id.btn_settings);
        settingsButton.setOnClickListener(v -> Toast.makeText(this,
                "Zum Öffnen der Einstellungen gedrückt halten", Toast.LENGTH_SHORT).show());
        settingsButton.setOnLongClickListener(v -> {
            openSettings();
            return true;
        });

        WifiManager wifi = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wifi != null) {
            int mode = Build.VERSION.SDK_INT >= 29
                    ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            wifiLock = wifi.createWifiLock(mode, "KameraLive");
            wifiLock.setReferenceCounted(false);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        cancelAutoReturn();
        applyOrientation();
        if (!prefs.isConfigured()) {
            openSettings();
            return;
        }
        if (wifiLock != null) {
            wifiLock.acquire();
        }
        playerView.setResizeMode(Prefs.RESIZE_ZOOM.equals(prefs.resize())
                ? AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                : AspectRatioFrameLayout.RESIZE_MODE_FIT);
        pathVariant = prefs.pathVariant();
        variantConfirmed = false;
        retryDelayMs = FIRST_RETRY_MS;
        startPlayer();
        handler.postDelayed(watchdogRunnable, WATCHDOG_MS);
        wakeUp();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemBars();
        }
    }

    @Override
    protected void onStop() {
        started = false;
        handler.removeCallbacksAndMessages(null);
        reconnectPending = false;
        motionPoller.stop();
        releasePlayer();
        if (wifiLock != null && wifiLock.isHeld()) {
            wifiLock.release();
        }
        super.onStop();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // Die Zurück-Taste soll das Wand-Display nicht versehentlich schließen.
        hideControls();
    }

    // ------------------------------------------------------------------ Berührung & Dunkel-Modus

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            swallowGesture = false;
            if (dimmed) {
                // Dieser Tipper weckt nur auf und löst sonst nichts aus.
                wakeUp();
                swallowGesture = true;
                return true;
            }
            scheduleDim();
            if (controls.getVisibility() == View.VISIBLE) {
                handler.removeCallbacks(hideControlsRunnable);
                handler.postDelayed(hideControlsRunnable, CONTROLS_HIDE_MS);
            }
        }
        if (swallowGesture) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                swallowGesture = false;
            }
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    /** Bildschirm hell machen und den Dunkel-Timer neu starten. */
    private void wakeUp() {
        if (dimmed) {
            dimmed = false;
            blackOverlay.setVisibility(View.GONE);
            setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
            motionPoller.stop();
        }
        scheduleDim();
    }

    private void scheduleDim() {
        handler.removeCallbacks(dimRunnable);
        int minutes = prefs.dimMinutes();
        if (minutes > 0) {
            handler.postDelayed(dimRunnable, minutes * 60_000L);
        }
    }

    private void enterDim() {
        if (!started || dimmed) {
            return;
        }
        dimmed = true;
        hideControls();
        blackOverlay.setVisibility(View.VISIBLE);
        setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF);
        if (prefs.motionWake()) {
            motionPoller.start(prefs.host(), prefs.user(), prefs.password(), prefs.channel() - 1);
        }
    }

    private void setBrightness(float value) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = value;
        getWindow().setAttributes(lp);
    }

    @Override
    public void onMotionDetected() {
        if (started && dimmed) {
            wakeUp();
        }
    }

    // ------------------------------------------------------------------ Stream

    private void startPlayer() {
        if (!started || player != null) {
            return;
        }
        if (statusText.getVisibility() != View.VISIBLE) {
            showStatus("Verbinde mit der Kamera …");
        }

        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                .setBufferDurationsMs(1_000, 3_000, 250, 500)
                .build();
        DefaultRenderersFactory renderersFactory = new DefaultRenderersFactory(this)
                .setEnableDecoderFallback(true);
        player = new ExoPlayer.Builder(this, renderersFactory)
                .setLoadControl(loadControl)
                .build();
        player.setVolume(prefs.audio() ? 1f : 0f);
        player.addListener(playerListener);
        playerView.setPlayer(player);

        RtspMediaSource source = new RtspMediaSource.Factory()
                .setForceUseRtpTcp(true)
                .setTimeoutMs(8_000)
                .createMediaSource(MediaItem.fromUri(prefs.rtspUrl(pathVariant)));
        player.setMediaSource(source);
        player.setPlayWhenReady(true);
        player.prepare();

        lastProgress = -1;
        stuckChecks = 0;
    }

    private void releasePlayer() {
        if (player != null) {
            player.removeListener(playerListener);
            playerView.setPlayer(null);
            player.release();
            player = null;
        }
    }

    private void restartPlayerNow() {
        handler.removeCallbacks(reconnectRunnable);
        reconnectPending = false;
        releasePlayer();
        startPlayer();
    }

    private void scheduleReconnect(String reason) {
        if (!started || reconnectPending) {
            return;
        }
        reconnectPending = true;
        // Nicht direkt im Player-Callback freigeben, sondern gleich danach.
        handler.post(this::releasePlayer);
        if (!variantConfirmed && prefs.customUrl().isEmpty()) {
            // Noch nie ein Bild bekommen: beim nächsten Versuch den anderen Reolink-Pfad nehmen.
            pathVariant = (pathVariant + 1) % Prefs.pathVariantCount();
        }
        long seconds = Math.max(1, retryDelayMs / 1000);
        showStatus("Keine Verbindung zur Kamera: " + reason
                + "\nNeuer Versuch in " + seconds + " s …");
        handler.postDelayed(reconnectRunnable, retryDelayMs);
        retryDelayMs = Math.min(retryDelayMs * 2, MAX_RETRY_MS);
    }

    /** Erkennt ein eingefrorenes Bild und verbindet dann neu. */
    private void checkStream() {
        if (!started || reconnectPending || player == null) {
            return;
        }
        long progress;
        DecoderCounters counters = player.getVideoDecoderCounters();
        if (counters != null) {
            counters.ensureUpdated();
            progress = counters.renderedOutputBufferCount;
        } else {
            progress = player.getCurrentPosition();
        }
        boolean advancing = progress != lastProgress;
        lastProgress = progress;
        if (player.getPlaybackState() == Player.STATE_READY && advancing) {
            stuckChecks = 0;
        } else if (++stuckChecks >= MAX_STUCK_CHECKS) {
            stuckChecks = 0;
            scheduleReconnect("kein neues Bild");
        }
    }

    private static String describe(PlaybackException error) {
        StringBuilder all = new StringBuilder(String.valueOf(error.getMessage()));
        Throwable cause = error.getCause();
        for (int i = 0; cause != null && i < 6; i++) {
            all.append(' ').append(cause.getMessage());
            cause = cause.getCause();
        }
        String text = all.toString();
        if (text.contains("401")) {
            return "Benutzername oder Passwort falsch";
        }
        if (text.contains("404")) {
            return "Stream-Adresse nicht gefunden";
        }
        switch (error.errorCode) {
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED:
            case PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT:
                return "Kamera nicht erreichbar (IP-Adresse und RTSP prüfen)";
            case PlaybackException.ERROR_CODE_DECODER_INIT_FAILED:
            case PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_FAILED:
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES:
            case PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED:
                return "Das Tablet schafft dieses Bild nicht – in den Einstellungen den Substream wählen";
            default:
                return error.getErrorCodeName();
        }
    }

    private void showStatus(String text) {
        statusText.setText(text);
        statusText.setVisibility(View.VISIBLE);
    }

    private void hideStatus() {
        statusText.setVisibility(View.GONE);
    }

    // ------------------------------------------------------------------ Knöpfe

    private void toggleControls() {
        if (controls.getVisibility() == View.VISIBLE) {
            hideControls();
        } else {
            controls.setVisibility(View.VISIBLE);
            handler.removeCallbacks(hideControlsRunnable);
            handler.postDelayed(hideControlsRunnable, CONTROLS_HIDE_MS);
        }
    }

    private void hideControls() {
        handler.removeCallbacks(hideControlsRunnable);
        controls.setVisibility(View.GONE);
    }

    private void openSettings() {
        hideControls();
        startActivity(new Intent(this, SettingsActivity.class));
    }

    /** Öffnet die Reolink-App für die Aufnahmen. */
    private void openRecordings() {
        hideControls();
        Intent launch = getPackageManager().getLaunchIntentForPackage(REOLINK_PACKAGE);
        if (launch == null) {
            Toast.makeText(this, "Die Reolink-App ist auf diesem Tablet nicht installiert.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        scheduleAutoReturn();
        startActivity(launch);
    }

    private PendingIntent returnIntent() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getActivity(this, RETURN_REQUEST_CODE, intent, flags);
    }

    /** Holt das Livebild nach einigen Minuten in der Reolink-App von selbst zurück. */
    private void scheduleAutoReturn() {
        int minutes = prefs.returnMinutes();
        AlarmManager alarms = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        if (minutes <= 0 || alarms == null) {
            return;
        }
        alarms.set(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + minutes * 60_000L, returnIntent());
    }

    private void cancelAutoReturn() {
        AlarmManager alarms = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        if (alarms != null) {
            alarms.cancel(returnIntent());
        }
    }

    // ------------------------------------------------------------------ Anzeige

    private void applyOrientation() {
        String orientation = prefs.orientation();
        int value;
        if (Prefs.ORIENT_PORTRAIT.equals(orientation)) {
            value = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT;
        } else if (Prefs.ORIENT_AUTO.equals(orientation)) {
            value = ActivityInfo.SCREEN_ORIENTATION_FULL_USER;
        } else {
            value = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
        }
        if (getRequestedOrientation() != value) {
            setRequestedOrientation(value);
        }
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        Window window = getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController insets = window.getInsetsController();
            if (insets != null) {
                insets.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                insets.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            window.getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }
}
