package de.wanddisplay.kamera;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;

/** Einstellungen: Kamera-Zugang, Bildqualität, Dunkel-Modus, Autostart. */
public class SettingsActivity extends Activity {

    private Prefs prefs;

    private EditText host;
    private EditText channel;
    private EditText user;
    private EditText password;
    private EditText port;
    private EditText customUrl;
    private EditText dimMinutes;
    private EditText returnMinutes;
    private RadioGroup streamGroup;
    private RadioGroup resizeGroup;
    private RadioGroup orientationGroup;
    private Switch motionSwitch;
    private Switch audioSwitch;
    private Switch autostartSwitch;
    private TextView permissionText;
    private Button permissionButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        prefs = new Prefs(this);

        host = findViewById(R.id.edit_host);
        channel = findViewById(R.id.edit_channel);
        user = findViewById(R.id.edit_user);
        password = findViewById(R.id.edit_password);
        port = findViewById(R.id.edit_port);
        customUrl = findViewById(R.id.edit_custom_url);
        dimMinutes = findViewById(R.id.edit_dim);
        returnMinutes = findViewById(R.id.edit_return);
        streamGroup = findViewById(R.id.group_stream);
        resizeGroup = findViewById(R.id.group_resize);
        orientationGroup = findViewById(R.id.group_orientation);
        motionSwitch = findViewById(R.id.switch_motion);
        audioSwitch = findViewById(R.id.switch_audio);
        autostartSwitch = findViewById(R.id.switch_autostart);
        permissionText = findViewById(R.id.text_permission);
        permissionButton = findViewById(R.id.btn_permission);

        findViewById(R.id.btn_save).setOnClickListener(v -> save());
        permissionButton.setOnClickListener(v -> requestOverlayPermission());

        TextView version = findViewById(R.id.text_version);
        version.setText("Kamera Live, Version " + versionName());

        load();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePermissionText();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (!prefs.isConfigured()) {
            // Ohne Kamera-Adresse gibt es nichts anzuzeigen: App ganz schließen.
            finishAffinity();
            return;
        }
        super.onBackPressed();
    }

    private void load() {
        host.setText(prefs.host());
        channel.setText(String.valueOf(prefs.channel()));
        user.setText(prefs.user());
        password.setText(prefs.password());
        port.setText(String.valueOf(prefs.port()));
        customUrl.setText(prefs.customUrl());
        dimMinutes.setText(String.valueOf(prefs.dimMinutes()));
        returnMinutes.setText(String.valueOf(prefs.returnMinutes()));
        motionSwitch.setChecked(prefs.motionWake());
        audioSwitch.setChecked(prefs.audio());
        autostartSwitch.setChecked(prefs.autostart());

        String stream = prefs.stream();
        if (Prefs.STREAM_SUB.equals(stream)) {
            streamGroup.check(R.id.radio_sub);
        } else if (Prefs.STREAM_EXT.equals(stream)) {
            streamGroup.check(R.id.radio_ext);
        } else {
            streamGroup.check(R.id.radio_main);
        }

        resizeGroup.check(Prefs.RESIZE_ZOOM.equals(prefs.resize()) ? R.id.radio_zoom : R.id.radio_fit);

        String orientation = prefs.orientation();
        if (Prefs.ORIENT_PORTRAIT.equals(orientation)) {
            orientationGroup.check(R.id.radio_portrait);
        } else if (Prefs.ORIENT_AUTO.equals(orientation)) {
            orientationGroup.check(R.id.radio_auto);
        } else {
            orientationGroup.check(R.id.radio_landscape);
        }
    }

    private void save() {
        String hostValue = host.getText().toString().trim();
        // Versehentlich mitkopiertes "http://" oder "/" am Ende entfernen.
        hostValue = hostValue.replaceFirst("^[a-zA-Z]+://", "");
        while (hostValue.endsWith("/")) {
            hostValue = hostValue.substring(0, hostValue.length() - 1);
        }
        String customValue = customUrl.getText().toString().trim();
        if (hostValue.isEmpty() && customValue.isEmpty()) {
            host.setError("Bitte die IP-Adresse der Kamera eintragen");
            host.requestFocus();
            return;
        }

        int checkedStream = streamGroup.getCheckedRadioButtonId();
        String stream;
        if (checkedStream == R.id.radio_sub) {
            stream = Prefs.STREAM_SUB;
        } else if (checkedStream == R.id.radio_ext) {
            stream = Prefs.STREAM_EXT;
        } else {
            stream = Prefs.STREAM_MAIN;
        }

        int checkedOrientation = orientationGroup.getCheckedRadioButtonId();
        String orientation;
        if (checkedOrientation == R.id.radio_portrait) {
            orientation = Prefs.ORIENT_PORTRAIT;
        } else if (checkedOrientation == R.id.radio_auto) {
            orientation = Prefs.ORIENT_AUTO;
        } else {
            orientation = Prefs.ORIENT_LANDSCAPE;
        }

        String resize = resizeGroup.getCheckedRadioButtonId() == R.id.radio_zoom
                ? Prefs.RESIZE_ZOOM : Prefs.RESIZE_FIT;
        int portValue = parseInt(port, 554, 1, 65_535);
        // "192.168.178.50:554" im IP-Feld: Port übernehmen und von der Adresse trennen.
        if (hostValue.matches("[^:]+:\\d{1,5}")) {
            int colon = hostValue.lastIndexOf(':');
            portValue = Math.max(1, Math.min(65_535, Integer.parseInt(hostValue.substring(colon + 1))));
            hostValue = hostValue.substring(0, colon);
        }
        int channelValue = parseInt(channel, 1, 1, 128);
        String userValue = user.getText().toString().trim();

        boolean addressChanged = !hostValue.equals(prefs.host())
                || !stream.equals(prefs.stream())
                || portValue != prefs.port()
                || channelValue != prefs.channel()
                || !customValue.equals(prefs.customUrl());

        SharedPreferences.Editor editor = prefs.edit();
        editor.putString(Prefs.KEY_HOST, hostValue);
        editor.putString(Prefs.KEY_USER, userValue.isEmpty() ? "admin" : userValue);
        editor.putString(Prefs.KEY_PASSWORD, password.getText().toString());
        editor.putString(Prefs.KEY_STREAM, stream);
        editor.putInt(Prefs.KEY_PORT, portValue);
        editor.putInt(Prefs.KEY_CHANNEL, channelValue);
        editor.putString(Prefs.KEY_CUSTOM_URL, customValue);
        editor.putInt(Prefs.KEY_DIM_MINUTES, parseInt(dimMinutes, 2, 0, 1_440));
        editor.putBoolean(Prefs.KEY_MOTION_WAKE, motionSwitch.isChecked());
        editor.putString(Prefs.KEY_RESIZE, resize);
        editor.putString(Prefs.KEY_ORIENTATION, orientation);
        editor.putBoolean(Prefs.KEY_AUDIO, audioSwitch.isChecked());
        editor.putInt(Prefs.KEY_RETURN_MINUTES, parseInt(returnMinutes, 10, 0, 1_440));
        editor.putBoolean(Prefs.KEY_AUTOSTART, autostartSwitch.isChecked());
        if (addressChanged) {
            editor.putInt(Prefs.KEY_PATH_VARIANT, 0);
        }
        editor.apply();
        finish();
    }

    private static int parseInt(EditText field, int fallback, int min, int max) {
        try {
            int value = Integer.parseInt(field.getText().toString().trim());
            return Math.max(min, Math.min(max, value));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // ------------------------------------------------------------------ Berechtigung

    private boolean hasOverlayPermission() {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this);
    }

    private void updatePermissionText() {
        if (hasOverlayPermission()) {
            permissionText.setText("Berechtigung „Über anderen Apps einblenden“ ist erteilt: "
                    + "Autostart und automatische Rückkehr funktionieren.");
            permissionButton.setVisibility(View.GONE);
        } else {
            permissionText.setText("Für den Autostart nach einem Neustart und die automatische "
                    + "Rückkehr aus der Reolink-App braucht die App die Berechtigung "
                    + "„Über anderen Apps einblenden“.");
            permissionButton.setVisibility(View.VISIBLE);
        }
    }

    private void requestOverlayPermission() {
        if (Build.VERSION.SDK_INT < 23) {
            return;
        }
        Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            new AlertDialog.Builder(this)
                    .setTitle("Berechtigung")
                    .setMessage("Dieses Tablet bietet die Einstellung nicht direkt an. "
                            + "Am PC mit ADB lässt sie sich so erteilen:\n\n"
                            + "adb shell appops set " + getPackageName()
                            + " SYSTEM_ALERT_WINDOW allow")
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    @SuppressWarnings("deprecation")
    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }
}
