package io.github.raidenplays.openrcs;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Bundle;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicBoolean;

/** Drives one full provisioning attempt with SIM authentication, and reports the outcome. */
public class MainActivity extends Activity {
    private Button run;
    private TextView output;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView intro = new TextView(this);
        intro.setText("Registers for RCS against the carrier/Google server, authenticating with "
                + "the SIM (GBA). Needs carrier privileges — it only works as a privileged app "
                + "on Bramble, not on a normal install.");
        run = new Button(this);
        run.setText("Run provisioning");
        run.setOnClickListener(v -> start());
        output = new TextView(this);
        output.setTextIsSelectable(true);
        Button copy = new Button(this);
        copy.setText("Copy result");
        copy.setOnClickListener(v -> getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("open-rcs", output.getText())));

        root.addView(intro);
        root.addView(run);
        root.addView(output);
        root.addView(copy);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void start() {
        final TelephonyManager tm;
        final String mcc, mnc, imsi, imei, impi, naf, bsf;
        try {
            tm = getSystemService(TelephonyManager.class)
                    .createForSubscriptionId(SubscriptionManager.getDefaultDataSubscriptionId());
            String op = tm.getSimOperator();
            if (op == null || op.length() < 5) throw new IllegalStateException("No SIM carrier code");
            mcc = op.substring(0, 3);
            mnc = op.substring(3);
            imsi = tm.getSubscriberId();
            imei = tm.getImei();
            if (imsi == null) throw new SecurityException("Couldn't read the SIM ID");
            String m = mnc.length() == 2 ? "0" + mnc : mnc;
            impi = imsi + "@ims.mnc" + m + ".mcc" + mcc + ".3gppnetwork.org";
            naf = "rcs-acs-mcc" + mcc + ".jibe.google.com";
            bsf = GbaClient.bsfHost(mcc, mnc);
        } catch (SecurityException e) {
            output.setText("Android wouldn't share SIM identity: " + e.getMessage()
                    + "\nThis app needs carrier privileges, so run it as a privileged app on Bramble.");
            return;
        } catch (RuntimeException e) {
            output.setText(e.getMessage());
            return;
        }
        run.setEnabled(false);
        output.setText("Authenticating over mobile data...");

        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        NetworkRequest req = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build();
        AtomicBoolean used = new AtomicBoolean();
        cm.requestNetwork(req, new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) {
                if (!used.compareAndSet(false, true)) return;
                ConnectivityManager.NetworkCallback self = this;
                new Thread(() -> {
                    String text = go(new TelephonyAuthenticator(tm), network, naf, bsf, impi, imsi, imei);
                    cm.unregisterNetworkCallback(self);
                    finish(text);
                }).start();
            }
            @Override public void onUnavailable() { finish("No mobile data available."); }
        }, 25000);
    }

    private String go(SimAuthenticator sim, Network network, String naf, String bsf,
                      String impi, String imsi, String imei) {
        try {
            String q = Provisioning.query(imsi, imei, "", 0);
            Provisioning.Result r = Provisioning.provision(naf, bsf, q, impi, sim,
                    network::openConnection);
            return r.note + "\n\nNAF: " + naf + "\nBSF: " + bsf
                    + "\nHTTP " + r.httpCode
                    + (r.configVersion != null ? "\nConfig version: " + r.configVersion : "")
                    + "\nProvisioned: " + r.provisioned;
        } catch (SecurityException e) {
            return "SIM authentication blocked: " + e.getMessage()
                    + "\nGrant this app carrier privileges on Bramble and retry.";
        } catch (Exception e) {
            // Class + short message only; no URLs or identifiers.
            return "Stopped: " + e.getClass().getSimpleName()
                    + (e.getMessage() != null ? " — " + e.getMessage() : "");
        }
    }

    private void finish(String text) {
        runOnUiThread(() -> { output.setText(text); run.setEnabled(true); });
    }
}
