package de.wanddisplay.kamera;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Startet das Livebild nach einem Neustart des Tablets (z. B. nach einem Stromausfall).
 * Ab Android 10 klappt das nur mit der Berechtigung „Über anderen Apps einblenden“.
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!new Prefs(context).autostart()) {
            return;
        }
        Intent start = new Intent(context, MainActivity.class);
        start.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(start);
        } catch (Exception ignored) {
            // Ohne Berechtigung lässt das System den Start nicht zu.
        }
    }
}
