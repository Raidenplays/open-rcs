package io.github.raidenplays.rcsprobe;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Bundle;
import android.telephony.TelephonyManager;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends Activity {
    private Button test;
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
        test.setOnClickListener(v -> start());
        output = new TextView(this);
        output.setTextIsSelectable(true);
        Button copy = new Button(this);
        copy.setText("Copy result");
        copy.setOnClickListener(v -> getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("RCS Probe", output.getText())));

        root.addView(intro);
        root.addView(number);
        root.addView(test);
        root.addView(output);
        root.addView(copy);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void start() {
        final String[] hosts;
        final String msisdn;
        try {
            // Follow the SIM used for mobile data. The carrier code needs no permission.
            TelephonyManager tm = getSystemService(TelephonyManager.class)
                    .createForSubscriptionId(
                            android.telephony.SubscriptionManager.getDefaultDataSubscriptionId());
            hosts = Probe.hosts(tm.getSimOperator());
            msisdn = Probe.normalizeNumber(number.getText().toString());
        } catch (IllegalArgumentException e) {
            output.setText(e.getMessage());
            return;
        }
        test.setEnabled(false);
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
                    String text = probeAll(network, hosts, msisdn);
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

    private String probeAll(Network network, String[] hosts, String msisdn) {
        String query = Probe.query(Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, msisdn);
        StringBuilder report = new StringBuilder();
        for (String host : hosts) {
            if (report.length() > 0) report.append("\n\n----------\n\n");
            report.append("Asked: ").append(host).append('\n');
            try {
                Probe.Result r = Probe.run("https://" + host, query, !msisdn.isEmpty(),
                        network::openConnection);
                report.append(r.verdict).append('\n').append(r.summary)
                        .append("\n\n").append(r.details);
                if (r.verdict != Probe.Verdict.UNCLEAR) break;
            } catch (Exception e) {
                // Class names only: messages can contain the full URL and number.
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
        });
    }
}
