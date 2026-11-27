package de.wanddisplay.kamera;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Fragt die Bewegungserkennung der Reolink-Kamera ab (Befehl GetMdState der
 * Kamera-Schnittstelle). Läuft nur, solange der Bildschirm abgedunkelt ist.
 */
final class MotionPoller {

    interface Listener {
        void onMotionDetected();
    }

    private static final long POLL_MS = 2_000;
    /** Nach einem Fehler (Kamera aus, falsches Passwort, HTTP aus) länger warten. */
    private static final long ERROR_PAUSE_MS = 60_000;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Listener listener;

    private volatile boolean running;
    private Thread thread;
    private String host;
    private String user;
    private String password;
    /** Kanal für die Kamera-Schnittstelle, zählt ab 0. */
    private int channelIndex;
    /** false = zuerst HTTPS probieren, true = zuerst HTTP. */
    private boolean useHttp;

    MotionPoller(Listener listener) {
        this.listener = listener;
    }

    void start(String host, String user, String password, int channelIndex) {
        if (running || host == null || host.isEmpty()) {
            return;
        }
        this.host = host;
        this.user = user;
        this.password = password;
        this.channelIndex = Math.max(0, channelIndex);
        running = true;
        thread = new Thread(this::loop, "MotionPoller");
        thread.setDaemon(true);
        thread.start();
    }

    void stop() {
        running = false;
        Thread t = thread;
        thread = null;
        if (t != null) {
            t.interrupt();
        }
    }

    private void loop() {
        while (running) {
            long pause = POLL_MS;
            try {
                Boolean motion = queryMotion();
                if (motion == null) {
                    pause = ERROR_PAUSE_MS;
                } else if (motion) {
                    mainHandler.post(() -> {
                        if (running) {
                            listener.onMotionDetected();
                        }
                    });
                }
            } catch (Exception e) {
                pause = ERROR_PAUSE_MS;
            }
            try {
                Thread.sleep(pause);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    /** true = Bewegung, false = keine Bewegung, null = Fehler. */
    private Boolean queryMotion() throws Exception {
        String path = "/cgi-bin/api.cgi?cmd=GetMdState&channel=" + channelIndex + "&user=" + Uri.encode(user)
                + "&password=" + Uri.encode(password);
        String body;
        try {
            body = get((useHttp ? "http://" : "https://") + host + path);
        } catch (Exception first) {
            useHttp = !useHttp; // das andere Protokoll probieren
            body = get((useHttp ? "http://" : "https://") + host + path);
        }
        String compact = body.replaceAll("\\s", "");
        if (!compact.contains("\"code\":0")) {
            return null;
        }
        return compact.contains("\"state\":1");
    }

    private static String get(String address) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(4_000);
        c.setReadTimeout(4_000);
        c.setUseCaches(false);
        if (c instanceof HttpsURLConnection) {
            HttpsURLConnection https = (HttpsURLConnection) c;
            https.setSSLSocketFactory(trustAllFactory());
            https.setHostnameVerifier(TRUST_ALL_HOSTS);
        }
        try {
            int code = c.getResponseCode();
            if (code != 200) {
                throw new IllegalStateException("HTTP " + code);
            }
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                    if (out.size() > 65_536) {
                        break;
                    }
                }
                return out.toString("UTF-8");
            }
        } catch (Exception e) {
            c.disconnect();
            throw e;
        }
    }

    // Reolink-Kameras nutzen ein selbst ausgestelltes Zertifikat. Die Abfrage geht nur
    // an die eingetragene Kamera im Heimnetz, darum wird das Zertifikat hier akzeptiert.
    private static final HostnameVerifier TRUST_ALL_HOSTS = (hostname, session) -> true;
    private static SSLSocketFactory trustAllSocketFactory;

    private static synchronized SSLSocketFactory trustAllFactory() throws Exception {
        if (trustAllSocketFactory == null) {
            TrustManager[] trustAll = new TrustManager[]{new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }};
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, trustAll, new SecureRandom());
            trustAllSocketFactory = context.getSocketFactory();
        }
        return trustAllSocketFactory;
    }
}
