package io.github.raidenplays.openrcs;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** HTTP Digest (RFC 2617), including the AKA variant (RFC 3310) where the password is the RES. */
public final class HttpDigest {
    private HttpDigest() {}

    private static final Pattern PARAM =
            Pattern.compile("(\\w+)\\s*=\\s*(?:\"([^\"]*)\"|([^,\\s]+))");

    public static Map<String, String> parseChallenge(String wwwAuthenticate) {
        Map<String, String> m = new HashMap<>();
        if (wwwAuthenticate == null) return m;
        String s = wwwAuthenticate.trim();
        if (s.regionMatches(true, 0, "Digest", 0, 6)) s = s.substring(6);
        Matcher mt = PARAM.matcher(s);
        while (mt.find()) m.put(mt.group(1).toLowerCase(), mt.group(2) != null ? mt.group(2) : mt.group(3));
        return m;
    }

    /** The base64 nonce in a Digest-AKA challenge is RAND(16) || AUTN(16) [|| server data]. */
    public static byte[][] randAutnFromNonce(String nonceB64) {
        byte[] n = java.util.Base64.getDecoder().decode(nonceB64);
        if (n.length < 32) throw new IllegalArgumentException("AKA nonce too short");
        byte[] rand = new byte[16], autn = new byte[16];
        System.arraycopy(n, 0, rand, 0, 16);
        System.arraycopy(n, 16, autn, 0, 16);
        return new byte[][] {rand, autn};
    }

    /** Builds the Authorization header value. qop defaults to auth when the server offers it. */
    public static String authorization(String user, String password, String realm, String nonce,
            String method, String uri, String cnonce, String nc, String qop, String opaque,
            String algorithm) {
        String a1 = md5hex(user + ":" + realm + ":" + password);
        String a2 = md5hex(method + ":" + uri);
        String response;
        StringBuilder h = new StringBuilder();
        h.append("Digest username=\"").append(user).append("\", realm=\"").append(realm)
         .append("\", nonce=\"").append(nonce).append("\", uri=\"").append(uri).append('"');
        if (qop != null && !qop.isEmpty()) {
            String q = qop.contains("auth-int") && !qop.contains("auth,") ? "auth" : "auth";
            response = md5hex(a1 + ":" + nonce + ":" + nc + ":" + cnonce + ":" + q + ":" + a2);
            h.append(", qop=").append(q).append(", nc=").append(nc)
             .append(", cnonce=\"").append(cnonce).append('"');
        } else {
            response = md5hex(a1 + ":" + nonce + ":" + a2);
        }
        h.append(", response=\"").append(response).append('"');
        if (algorithm != null) h.append(", algorithm=").append(algorithm);
        if (opaque != null) h.append(", opaque=\"").append(opaque).append('"');
        return h.toString();
    }

    static String md5hex(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) sb.append(Character.forDigit((b >> 4) & 0xF, 16))
                               .append(Character.forDigit(b & 0xF, 16));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
