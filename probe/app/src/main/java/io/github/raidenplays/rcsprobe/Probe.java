package io.github.raidenplays.rcsprobe;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * First request of GSMA RCC.14 auto-configuration, with the RCS parameters from RCC.07.
 * No Android imports, so it can be tested on a desktop JVM. It sends one request and
 * stops: it never submits a code, stores a config, or registers the number.
 */
final class Probe {
    interface Opener { URLConnection open(URL url) throws IOException; }

    enum Verdict { CONFIG, DEVICE_CHECK, NEEDS_CODE, NOT_ENABLED, REFUSED, BAD_REQUEST, BUSY, UNCLEAR }

    static final class Result {
        Verdict verdict;
        String summary;
        String details;
    }

    private static final int MAX_BODY = 512 * 1024;
    private static final Pattern VERSION = Pattern.compile(
            "<parm\\s+name=\"version\"\\s+value=\"(-?\\d+)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern VALIDITY = Pattern.compile(
            "<parm\\s+name=\"validity\"\\s+value=\"(-?\\d+)\"", Pattern.CASE_INSENSITIVE);
    private static final Pattern FIELD = Pattern.compile(
            "<(?:parm\\s+name|characteristic\\s+type)=\"([A-Za-z0-9_.-]{1,40})\"",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern METHOD = Pattern.compile("<method>\\s*([^<]{1,120})</method>");

    private Probe() {}

    /** simOperator is MCC+MNC, e.g. 302220. A two-digit MNC is zero-padded. */
    static String host(String simOperator) {
        if (simOperator == null || !simOperator.matches("\\d{5,6}")) {
            throw new IllegalArgumentException("No SIM carrier code found");
        }
        String mnc = simOperator.substring(3);
        if (mnc.length() == 2) mnc = "0" + mnc;
        return "config.rcs.mnc" + mnc + ".mcc" + simOperator.substring(0, 3)
                + ".pub.3gppnetwork.org";
    }

    /**
     * Addresses to try in order: the GSMA default, then Google's per-country Jibe server.
     * Some carriers (Koodo/Telus, Dec 2026) publish the default name but serve nothing there.
     */
    static String[] hosts(String simOperator) {
        return new String[] {host(simOperator),
                "rcs-acs-mcc" + simOperator.substring(0, 3) + ".jibe.google.com"};
    }

    static String query(String vendor, String model, String software, String msisdn) {
        return query(vendor, model, software, msisdn, null, null);
    }

    static String query(String vendor, String model, String software, String msisdn,
                        String imsi, String imei) {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("vers", "0");
        p.put("provisioning_version", "5.0");
        p.put("terminal_vendor", cut(vendor, 4));
        p.put("terminal_model", cut(model, 10));
        p.put("terminal_sw_version", cut(software, 20));
        p.put("app", "ap2002");
        p.put("rcs_state", "0");
        p.put("rcs_profile", "UP_2.4");
        p.put("client_vendor", "BRMB");
        p.put("client_version", "RCSAndrd-1.0");
        p.put("default_sms_app", imsi == null ? "2" : "1");
        p.put("SMS_port", "0");
        p.put("token", "");
        if (msisdn != null && !msisdn.isEmpty()) p.put("msisdn", msisdn);
        if (imsi != null && imsi.matches("\\d{14,15}")) p.put("IMSI", imsi);
        if (imei != null && imei.matches("\\d{15}")) p.put("IMEI", imei);
        // client_authenticity_support is left out on purpose: this app can't pass an
        // attestation check, so it must not claim to. A server that insists says 426.
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : p.entrySet()) {
            if (b.length() > 0) b.append('&');
            b.append(e.getKey()).append('=').append(enc(e.getValue()));
        }
        return b.toString();
    }

    /** Same request in the older wording (provisioning 2.0, transitional profile). */
    static String olderFormat(String query) {
        return query.replace("provisioning_version=5.0", "provisioning_version=2.0")
                .replace("rcs_profile=UP_2.4", "rcs_profile=UP_T");
    }

    /** "" if blank, +1XXXXXXXXXX for a 10-digit number, otherwise E.164 or an error. */
    static String normalizeNumber(String raw) {
        String s = raw == null ? "" : raw.replaceAll("[\\s().-]", "");
        if (s.isEmpty()) return "";
        if (s.matches("\\d{10}")) return "+1" + s;
        if (s.matches("1\\d{10}")) return "+" + s;
        if (s.matches("\\+[1-9]\\d{7,14}")) return s;
        throw new IllegalArgumentException("That phone number doesn't look right");
    }

    static Result run(String base, String query, boolean sentNumber, Opener opener)
            throws IOException {
        HttpURLConnection c = (HttpURLConnection) opener.open(new URL(base + "/?" + query));
        try {
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Accept-Language", Locale.getDefault().toLanguageTag());
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            return classify(code, c.getContentType(), c.getHeaderField("Set-Cookie") != null,
                    c.getHeaderField("Location"), c.getHeaderField("Server"), read(in), sentNumber);
        } finally {
            c.disconnect();
        }
    }

    static Result classify(int code, String type, boolean cookie, String location,
                           String server, String body, boolean sentNumber) {
        Result r = new Result();
        Matcher v = VERSION.matcher(body);
        Integer version = null;
        if (v.find()) {
            try { version = Integer.valueOf(v.group(1)); } catch (NumberFormatException ignored) { }
        }
        boolean auth = (type != null && type.toLowerCase(Locale.ROOT).contains("cfg-clientauth"))
                || body.contains("client-authenticity-request");
        StringBuilder methods = new StringBuilder();

        if (auth || code == 426) {
            r.verdict = Verdict.DEVICE_CHECK;
            r.summary = "The server wants proof that this is an approved app on a trusted phone.";
            Matcher m = METHOD.matcher(body);
            while (m.find()) methods.append(methods.length() > 0 ? ", " : "").append(m.group(1).trim());
        } else if (code == 200 && version != null && version > 0) {
            r.verdict = Verdict.CONFIG;
            r.summary = "The server handed over a config. Registering is worth trying.";
        } else if (code == 200 && version != null) {
            r.verdict = Verdict.NOT_ENABLED;
            r.summary = "The server accepted the request, but gave no RCS config (version "
                    + version + ").";
        } else if (code == 200 && cookie) {
            r.verdict = Verdict.NEEDS_CODE;
            r.summary = "The server accepted the request and wants a texted code next.";
        } else if (code == 511 && sentNumber) {
            r.verdict = Verdict.REFUSED;
            r.summary = "The server is live, but wouldn't verify this app and number.";
        } else if (code == 403 || code == 511) {
            r.verdict = Verdict.REFUSED;
            r.summary = sentNumber
                    ? "The server refused this app or number."
                    : "Refused without a phone number. That can be normal: add your number and retry.";
        } else if (code == 400) {
            r.verdict = Verdict.BAD_REQUEST;
            r.summary = "The server is live, but something in the request is missing or wrong.";
        } else if (code == 503 || code == 429) {
            r.verdict = Verdict.BUSY;
            r.summary = "The server says try again later. Wait a while before retrying.";
        } else {
            r.verdict = Verdict.UNCLEAR;
            r.summary = "Unexpected answer. The details below should help.";
        }

        StringBuilder d = new StringBuilder();
        d.append("HTTP ").append(code).append('\n');
        d.append("Content-Type: ").append(type).append('\n');
        d.append("Server: ").append(server).append('\n');
        d.append("Cookie set: ").append(cookie ? "yes" : "no").append('\n');
        if (location != null) d.append("Redirect host: ").append(hostOf(location)).append('\n');
        if (version != null) d.append("Config version: ").append(version).append('\n');
        Matcher val = VALIDITY.matcher(body);
        if (val.find()) d.append("Config validity: ").append(val.group(1)).append('\n');
        // Field names only. Values can hold passwords and the phone number.
        java.util.LinkedHashSet<String> fields = new java.util.LinkedHashSet<>();
        Matcher f = FIELD.matcher(body);
        while (f.find() && fields.size() < 60) fields.add(f.group(1));
        if (!fields.isEmpty()) d.append("Fields: ").append(String.join(", ", fields)).append('\n');
        if (methods.length() > 0) d.append("Check methods: ").append(methods).append('\n');
        d.append("Phone number sent: ").append(sentNumber ? "yes" : "no").append('\n');
        d.append("Body: ").append(body.length()).append(" characters (not shown, may be private)");
        r.details = d.toString();
        return r;
    }

    private static String hostOf(String url) {
        try {
            String h = java.net.URI.create(url).getHost();
            return h == null ? "(same server)" : h;
        } catch (IllegalArgumentException e) {
            return "(unreadable)";
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while (out.size() < MAX_BODY && (n = s.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String cut(String s, int max) {
        s = s == null || s.isEmpty() ? "unkn" : s;
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }
}
