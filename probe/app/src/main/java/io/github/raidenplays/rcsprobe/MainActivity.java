package io.github.raidenplays.rcsprobe;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity {
    private static final int ROLE_REQUEST = 1;
    private Button test;
    private Button simTest;
    private EditText number;
    private TextView output;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        TextView intro = new TextView(this);
        intro.setText("Asks your carrier's RCS setup server for settings over mobile data, "
                + "then Google's if the carrier's doesn't answer. A number you enter is sent "
                + "to them. It does not register your number.");
        number = new EditText(this);
        number.setHint("Phone number (leave blank first)");
        number.setInputType(InputType.TYPE_CLASS_PHONE);
        test = new Button(this);
        test.setText("Run test");
        test.setOnClickListener(v -> start(false));
        TextView simIntro = new TextView(this);
        simIntro.setText("\nSIM test: also sends your SIM ID (IMSI) and phone ID (IMEI) to Google's "
                + "RCS server. Android only shows those to the default texting app, so it asks "
                + "to become that. Switch back right after: picture messages that arrive "
                + "meanwhile are lost. Normal texts are saved.");
        simTest = new Button(this);
        simTest.setText("Run SIM test");
        simTest.setOnClickListener(v -> startSimTest());
        Button restore = new Button(this);
        restore.setText("Switch texting app back");
        restore.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)));
        output = new TextView(this);
        output.setTextIsSelectable(true);
        Button copy = new Button(this);
        copy.setText("Copy result");
        copy.setOnClickListener(v -> getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("RCS Probe", output.getText())));

        root.addView(intro);
        root.addView(number);
        root.addView(test);
        root.addView(simIntro);
        root.addView(simTest);
        root.addView(restore);
        root.addView(output);
        root.addView(copy);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void startSimTest() {
        RoleManager roles = getSystemService(RoleManager.class);
        if (roles.isRoleHeld(RoleManager.ROLE_SMS)) {
            start(true);
        } else if (roles.isRoleAvailable(RoleManager.ROLE_SMS)) {
            startActivityForResult(
                    roles.createRequestRoleIntent(RoleManager.ROLE_SMS), ROLE_REQUEST);
        } else {
            output.setText("This phone can't change its texting app.");
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != ROLE_REQUEST) return;
        if (getSystemService(RoleManager.class).isRoleHeld(RoleManager.ROLE_SMS)) {
            start(true);
        } else {
            output.setText("Not set as the texting app, so nothing was sent. If Android blocked "
                    + "it: App info > three dots > Allow restricted settings, then try again.");
        }
    }

    private void start(boolean withSim) {
        String[] hosts;
        final String[] queries;
        final boolean[] numbered;
        try {
            // Follow the SIM used for mobile data. The carrier code needs no permission.
            TelephonyManager tm = getSystemService(TelephonyManager.class)
                    .createForSubscriptionId(
                            SubscriptionManager.getDefaultDataSubscriptionId());
            hosts = Probe.hosts(tm.getSimOperator());
            String msisdn = Probe.normalizeNumber(number.getText().toString());
            if (withSim) {
                String imsi = tm.getSubscriberId();
                String imei = tm.getImei();
                if (imsi == null) throw new IllegalArgumentException("Couldn't read the SIM ID");
                // The carrier address was already tried by the basic test.
                hosts = new String[] {hosts[1], hosts[1], hosts[1]};
                String plain = build("", imsi, imei);
                queries = msisdn.isEmpty() ? new String[] {plain}
                        : new String[] {plain, build(msisdn, imsi, imei),
                                Probe.olderFormat(build(msisdn, imsi, imei))};
                numbered = new boolean[] {false, true, true};
            } else {
                String q = build(msisdn, null, null);
                queries = new String[] {q, q};
                numbered = new boolean[] {!msisdn.isEmpty(), !msisdn.isEmpty()};
            }
        } catch (IllegalArgumentException e) {
            output.setText(e.getMessage());
            return;
        } catch (SecurityException e) {
            output.setText("Android wouldn't share the SIM ID. Nothing was sent.");
            return;
        }
        final String[] targets = hosts;
        test.setEnabled(false);
        simTest.setEnabled(false);
        output.setText("Connecting over mobile data...");

        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        NetworkRequest request = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build();
        AtomicBoolean used = new AtomicBoolean();
        cm.requestNetwork(request, new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                if (!used.compareAndSet(false, true)) return;
                ConnectivityManager.NetworkCallback self = this;
                new Thread(() -> {
                    String text = probeAll(network, targets, queries, numbered, withSim);
                    cm.unregisterNetworkCallback(self);
                    finish(text);
                }).start();
            }

            @Override
            public void onUnavailable() {
                finish("No mobile data. Turn it on and try again.");
            }
        }, 20000);
    }

    private static String build(String msisdn, String imsi, String imei) {
        return Probe.query(Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE,
                msisdn, imsi, imei);
    }

    private String probeAll(Network network, String[] hosts, String[] queries,
                            boolean[] numbered, boolean withSim) {
        StringBuilder report = new StringBuilder(withSim ? "SIM test\n\n" : "Basic test\n\n");
        for (int i = 0; i < queries.length; i++) {
            if (i > 0) report.append("\n\n----------\n\n");
            report.append("Asked: ").append(hosts[i]).append('\n');
            try {
                Probe.Result r = Probe.run("https://" + hosts[i], queries[i], numbered[i],
                        network::openConnection);
                report.append(r.verdict).append('\n').append(r.summary)
                        .append("\n\n").append(r.details);
                // With the SIM, anything short of a useful answer is worth the next variation.
                boolean retry = r.verdict == Probe.Verdict.UNCLEAR
                        || (withSim && (r.verdict == Probe.Verdict.BAD_REQUEST
                        || r.verdict == Probe.Verdict.NOT_ENABLED
                        || r.verdict == Probe.Verdict.REFUSED));
                if (!retry) break;
            } catch (Exception e) {
                // Class names only: messages can contain the full URL, number and SIM ID.
                report.append("No working RCS server here (")
                        .append(e.getClass().getSimpleName()).append(')');
            }
        }
        return report.toString();
    }

    private void finish(String text) {
        runOnUiThread(() -> {
            output.setText(text);
            test.setEnabled(true);
            simTest.setEnabled(true);
        });
    }
}
