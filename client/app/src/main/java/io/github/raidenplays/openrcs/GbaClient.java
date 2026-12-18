package io.github.raidenplays.openrcs;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

/**
 * GBA bootstrapping (TS 24.109 / 33.220) against the carrier BSF.
 * Returns a B-TID and the Ks_NAF to use as the HTTP password against the config server (NAF).
 * Default BSF host: bsf.mnc<MNC>.mcc<MCC>.pub.3gppnetwork.org.
 */
public final class GbaClient {
    public interface Opener { URLConnection open(URL url) throws IOException; }

    public static final class Bootstrap {
        public final String btid;
        public final byte[] ksNaf;
        Bootstrap(String btid, byte[] ksNaf) { this.btid = btid; this.ksNaf = ksNaf; }
    }

    private final SimAuthenticator sim;
    private final SecureRandom rng = new SecureRandom();

    public GbaClient(SimAuthenticator sim) { this.sim = sim; }

    public static String bsfHost(String mcc, String mnc) {
        if (mnc.length() == 2) mnc = "0" + mnc;
        return "bsf.mnc" + mnc + ".mcc" + mcc + ".pub.3gppnetwork.org";
    }

    /**
     * Bootstraps and derives Ks_NAF for the given config-server host.
     * @param impi the IMS private identity, usually IMSI@ims.mnc<MNC>.mcc<MCC>.3gppnetwork.org
     */
    public Bootstrap bootstrap(String bsfBase, String impi, String nafHost, Opener opener)
            throws IOException {
        // 1. Unauthenticated GET to the BSF; expect 401 with a Digest-AKA challenge.
        HttpURLConnection c1 = get(bsfBase, impi, null, opener);
        if (c1.getResponseCode() != 401) {
            throw new IOException("BSF did not challenge (HTTP " + c1.getResponseCode() + ")");
        }
        Map<String, String> ch = HttpDigest.parseChallenge(c1.getHeaderField("WWW-Authenticate"));
        c1.disconnect();
        String nonce = ch.get("nonce"), realm = ch.get("realm");
        if (nonce == null || realm == null) throw new IOException("BSF challenge missing fields");

        // 2. Run AKA on the SIM over the RAND/AUTN carried in the nonce.
        byte[][] ra = HttpDigest.randAutnFromNonce(nonce);
        AkaChallenge.Result aka = AkaChallenge.parse(sim.authenticate(
                AkaChallenge.encode(ra[0], ra[1])));
        if (aka.syncFailure) throw new IOException("SIM reported sync failure (AUTS); retry");
        if (!aka.ok()) throw new IOException("SIM did not authenticate the network");

        // 3. Answer the BSF: password is the RES (RFC 3310 Digest-AKA).
        String cnonce = hex(16);
        String auth = HttpDigest.authorization(impi, Base64.getEncoder().encodeToString(aka.res),
                realm, nonce, "GET", "/", cnonce, "00000001", ch.get("qop"),
                ch.get("opaque"), ch.get("algorithm"));
        HttpURLConnection c2 = get(bsfBase, impi, auth, opener);
        int code = c2.getResponseCode();
        if (code != 200) { c2.disconnect(); throw new IOException("BSF rejected auth (HTTP " + code + ")"); }
        String body = Util.read(code >= 400 ? c2.getErrorStream() : c2.getInputStream());
        c2.disconnect();
        String btid = between(body, "<btid>", "</btid>");
        if (btid == null) btid = c2.getHeaderField("X-3GPP-Intended-Identity");
        if (btid == null) throw new IOException("BSF gave no B-TID");

        // 4. Ks = CK||IK; Ks_NAF keyed to the config server.
        byte[] ksNaf = Kdf.ksNaf(aka.ck, aka.ik, ra[0], impi, nafHost);
        return new Bootstrap(btid, ksNaf);
    }

    private HttpURLConnection get(String base, String impi, String auth, Opener opener)
            throws IOException {
        HttpURLConnection c = (HttpURLConnection) opener.open(new URL(base + "/"));
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(20000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", "open-rcs/0.1 3gpp-gba");
        c.setRequestProperty("X-3GPP-Intended-Identity", "\"" + impi + "\"");
        if (auth != null) c.setRequestProperty("Authorization", auth);
        return c;
    }

    private String hex(int n) {
        byte[] b = new byte[n];
        rng.nextBytes(b);
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(Character.forDigit((x >> 4) & 0xF, 16))
                          .append(Character.forDigit(x & 0xF, 16));
        return s.toString();
    }

    static String between(String s, String a, String b) {
        int i = s.indexOf(a);
        if (i < 0) return null;
        int j = s.indexOf(b, i + a.length());
        return j < 0 ? null : s.substring(i + a.length(), j);
    }
}
