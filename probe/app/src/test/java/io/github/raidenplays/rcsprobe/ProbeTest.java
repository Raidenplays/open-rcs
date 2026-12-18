package io.github.raidenplays.rcsprobe;

import static org.junit.Assert.*;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

public class ProbeTest {
    private static final String CONFIG = "<?xml version=\"1.0\"?><wap-provisioningdoc>"
            + "<characteristic type=\"VERS\"><parm name=\"version\" value=\"%s\"/>"
            + "</characteristic><parm name=\"UserPwd\" value=\"hunter2\"/></wap-provisioningdoc>";

    private static final AtomicReference<String> seen = new AtomicReference<>();

    private static Probe.Result serve(int code, String type, String cookie, String body, String num)
            throws Exception {
        // Plain sockets: com.sun.net.httpserver isn't on the Android test classpath.
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Thread t = new Thread(() -> {
                try (Socket x = server.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(x.getInputStream()));
                    String first = in.readLine();
                    seen.set(first.split(" ")[1].replaceFirst("^/\\?", ""));
                    while (!in.readLine().isEmpty()) { }
                    StringBuilder h = new StringBuilder("HTTP/1.1 " + code + " X\r\nConnection: close\r\n");
                    if (type != null) h.append("Content-Type: ").append(type).append("\r\n");
                    if (cookie != null) h.append("Set-Cookie: ").append(cookie).append("\r\n");
                    if (code == 302) h.append("Location: https://a.example/x?secret=1\r\n");
                    h.append("Content-Length: ").append(body.length()).append("\r\n\r\n").append(body);
                    x.getOutputStream().write(h.toString().getBytes("UTF-8"));
                    x.getOutputStream().flush();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            t.start();
            Probe.Result r = Probe.run("http://127.0.0.1:" + server.getLocalPort(),
                    Probe.query("samsung", "SM-S918W LONG", "16", num), !num.isEmpty(),
                    URL::openConnection);
            t.join();
            return r;
        }
    }

    @Test public void hosts() {
        assertEquals("config.rcs.mnc220.mcc302.pub.3gppnetwork.org", Probe.host("302220"));
        assertEquals("config.rcs.mnc015.mcc234.pub.3gppnetwork.org", Probe.host("23415"));
        assertThrows(IllegalArgumentException.class, () -> Probe.host(""));
    }

    @Test public void fallsBackToGoogle() {
        assertArrayEquals(new String[] {"config.rcs.mnc220.mcc302.pub.3gppnetwork.org",
                "rcs-acs-mcc302.jibe.google.com"}, Probe.hosts("302220"));
    }

    @Test public void numbers() {
        assertEquals("", Probe.normalizeNumber(" "));
        assertEquals("+19025550123", Probe.normalizeNumber("(902) 555-0123"));
        assertEquals("+19025550123", Probe.normalizeNumber("1 902 555 0123"));
        assertThrows(IllegalArgumentException.class, () -> Probe.normalizeNumber("12"));
    }

    @Test public void requestFields() throws Exception {
        serve(403, null, null, "", "+19025550123");
        String q = "&" + seen.get() + "&";
        assertTrue(q.contains("&terminal_vendor=sams&"));
        assertTrue(q.contains("&terminal_model=SM-S918W%20L&"));
        assertTrue(q.contains("&app=ap2002&"));
        assertTrue(q.contains("&msisdn=%2B19025550123&"));
        assertFalse(q.contains("client_authenticity_support"));
        serve(403, null, null, "", "");
        assertFalse(seen.get().contains("msisdn"));
    }

    @Test public void simIdsOnlyWhenGiven() {
        String plain = Probe.query("samsung", "x", "16", "");
        assertFalse(plain.contains("IMSI") || plain.contains("IMEI"));
        assertTrue(plain.contains("default_sms_app=2"));
        String sim = Probe.query("samsung", "x", "16", "", "302220000000001", "000000000000000");
        assertTrue(sim.contains("&IMSI=302220000000001&IMEI=000000000000000"));
        assertTrue(sim.contains("default_sms_app=1"));
    }

    @Test public void olderFormatAndFieldNames() throws Exception {
        String q = Probe.olderFormat(Probe.query("samsung", "x", "16", ""));
        assertTrue(q.contains("provisioning_version=2.0") && q.contains("rcs_profile=UP_T"));
        String d = serve(200, "text/xml", null, String.format(CONFIG, "0")
                + "<parm name=\"validity\" value=\"0\"/>", "").details;
        assertTrue(d.contains("Config validity: 0"));
        assertTrue(d.contains("Fields: VERS, version, UserPwd, validity")
                || d.contains("Fields: VERS, version, UserPwd"));
        assertFalse(d.contains("hunter2"));
    }

    @Test public void verdicts() throws Exception {
        assertEquals(Probe.Verdict.CONFIG,
                serve(200, "text/xml", null, String.format(CONFIG, "3"), "").verdict);
        assertEquals(Probe.Verdict.NOT_ENABLED,
                serve(200, "text/xml", null, String.format(CONFIG, "-1"), "").verdict);
        assertEquals(Probe.Verdict.NEEDS_CODE, serve(200, null, "a=secret", "", "").verdict);
        assertEquals(Probe.Verdict.REFUSED, serve(403, null, null, "", "").verdict);
        assertEquals(Probe.Verdict.REFUSED, serve(511, null, null, "", "").verdict);
        assertEquals(Probe.Verdict.BAD_REQUEST, serve(400, null, null, "", "").verdict);
        assertEquals(Probe.Verdict.BUSY, serve(503, null, null, "", "").verdict);
        assertEquals(Probe.Verdict.DEVICE_CHECK, serve(426, null, null, "", "").verdict);
        Probe.Result r = serve(200, "application/vnd.gsma.cfg-clientauth+xml", "a=b",
                "<client-authenticity-request><method>m1</method></client-authenticity-request>", "");
        assertEquals(Probe.Verdict.DEVICE_CHECK, r.verdict);
        assertTrue(r.details.contains("m1"));
        Probe.Result redirect = serve(302, null, null, "", "");
        assertEquals(Probe.Verdict.UNCLEAR, redirect.verdict);
        assertTrue(redirect.details.contains("a.example"));
    }

    @Test public void reportHidesSecrets() throws Exception {
        String d = serve(200, "text/xml", "sid=cookiesecret", String.format(CONFIG, "3"),
                "+19025550123").details + serve(302, null, null, "", "").details;
        assertFalse(d.contains("hunter2"));
        assertFalse(d.contains("cookiesecret"));
        assertFalse(d.contains("9025550123"));
        assertFalse(d.contains("secret=1"));
    }
}
