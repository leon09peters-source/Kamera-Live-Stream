package de.wanddisplay.kamera;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import java.util.Locale;

/** Alle Einstellungen der App an einer Stelle. */
final class Prefs {

    static final String KEY_HOST = "host";
    static final String KEY_USER = "user";
    static final String KEY_PASSWORD = "password";
    static final String KEY_STREAM = "stream";
    static final String KEY_PORT = "port";
    static final String KEY_CUSTOM_URL = "custom_url";
    static final String KEY_DIM_MINUTES = "dim_minutes";
    static final String KEY_MOTION_WAKE = "motion_wake";
    static final String KEY_RESIZE = "resize";
    static final String KEY_ORIENTATION = "orientation";
    static final String KEY_AUDIO = "audio";
    static final String KEY_RETURN_MINUTES = "return_minutes";
    static final String KEY_AUTOSTART = "autostart";
    static final String KEY_PATH_VARIANT = "path_variant";
    static final String KEY_CHANNEL = "channel";

    static final String STREAM_MAIN = "main";
    static final String STREAM_SUB = "sub";
    static final String STREAM_EXT = "ext";

    static final String RESIZE_FIT = "fit";
    static final String RESIZE_ZOOM = "zoom";

    static final String ORIENT_LANDSCAPE = "landscape";
    static final String ORIENT_PORTRAIT = "portrait";
    static final String ORIENT_AUTO = "auto";

    /**
     * Übliche RTSP-Pfade von Reolink-Kameras. Ist keine eigene Adresse eingetragen,
     * probiert die App sie der Reihe nach und merkt sich den, der funktioniert.
     */
    private static final String[] PATH_PREFIXES = {"Preview_", "h264Preview_"};

    private final SharedPreferences sp;

    Prefs(Context context) {
        sp = context.getApplicationContext()
                .getSharedPreferences("kamera_live", Context.MODE_PRIVATE);
    }

    String host() { return sp.getString(KEY_HOST, "").trim(); }
    String user() { return sp.getString(KEY_USER, "admin"); }
    String password() { return sp.getString(KEY_PASSWORD, ""); }
    String stream() { return sp.getString(KEY_STREAM, STREAM_MAIN); }
    int port() { return sp.getInt(KEY_PORT, 554); }
    String customUrl() { return sp.getString(KEY_CUSTOM_URL, "").trim(); }
    int dimMinutes() { return sp.getInt(KEY_DIM_MINUTES, 2); }
    boolean motionWake() { return sp.getBoolean(KEY_MOTION_WAKE, false); }
    String resize() { return sp.getString(KEY_RESIZE, RESIZE_FIT); }
    String orientation() { return sp.getString(KEY_ORIENTATION, ORIENT_LANDSCAPE); }
    boolean audio() { return sp.getBoolean(KEY_AUDIO, false); }
    int returnMinutes() { return sp.getInt(KEY_RETURN_MINUTES, 10); }
    boolean autostart() { return sp.getBoolean(KEY_AUTOSTART, true); }
    int pathVariant() { return sp.getInt(KEY_PATH_VARIANT, 0); }
    /** Kanal der Kamera am NVR/Home Hub (1, 2, 3 …). Bei direkt verbundener Kamera 1. */
    int channel() { return sp.getInt(KEY_CHANNEL, 1); }

    boolean isConfigured() {
        return !host().isEmpty() || !customUrl().isEmpty();
    }

    void setPathVariant(int variant) {
        sp.edit().putInt(KEY_PATH_VARIANT, variant).apply();
    }

    SharedPreferences.Editor edit() {
        return sp.edit();
    }

    static int pathVariantCount() {
        return PATH_PREFIXES.length;
    }

    private static String prefix(int variant) {
        int n = PATH_PREFIXES.length;
        return PATH_PREFIXES[((variant % n) + n) % n];
    }

    /**
     * Zum Beispiel rtsp://admin:passwort@192.168.178.50:554/Preview_01_main.
     * Bei einer Kamera am NVR: IP und Zugangsdaten des NVR, Kanal der Kamera (Preview_03_main).
     */
    String rtspUrl(int variant) {
        String custom = customUrl();
        if (!custom.isEmpty()) {
            return custom;
        }
        String userInfo = Uri.encode(user()) + ":" + Uri.encode(password()) + "@";
        String channelText = String.format(Locale.US, "%02d", channel());
        return "rtsp://" + userInfo + host() + ":" + port() + "/" + prefix(variant)
                + channelText + "_" + stream();
    }
}
