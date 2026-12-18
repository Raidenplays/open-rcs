package io.github.raidenplays.openrcs;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** 3GPP TS 33.220 Annex B key derivation: HMAC-SHA256 over FC || (Pi || Li). */
public final class Kdf {
    private Kdf() {}

    static final byte[] FC = {0x01};
    static final byte[] P0_GBA_ME = "gba-me".getBytes(StandardCharsets.UTF_8);
    /** Ua security protocol identifier for HTTP Digest (TS 33.220 Annex H). Verify on-device. */
    static final byte[] UA_HTTP_DIGEST = {0x01, 0x00, 0x00, 0x00, 0x02};

    static byte[] derive(byte[] key, byte[]... params) {
        try {
            ByteArrayOutputStream s = new ByteArrayOutputStream();
            s.write(FC);
            for (byte[] p : params) {
                s.write(p);
                int len = p.length;
                s.write((len >> 8) & 0xFF);
                s.write(len & 0xFF);
            }
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(s.toByteArray());
        } catch (Exception e) {
            throw new IllegalStateException("KDF failed", e);
        }
    }

    /** Ks_NAF = KDF(Ks, "gba-me", RAND, IMPI, NAF_Id); Ks = CK||IK. */
    public static byte[] ksNaf(byte[] ck, byte[] ik, byte[] rand, String impi, String nafHost) {
        byte[] ks = new byte[ck.length + ik.length];
        System.arraycopy(ck, 0, ks, 0, ck.length);
        System.arraycopy(ik, 0, ks, ck.length, ik.length);
        byte[] host = nafHost.getBytes(StandardCharsets.UTF_8);
        byte[] nafId = new byte[host.length + UA_HTTP_DIGEST.length];
        System.arraycopy(host, 0, nafId, 0, host.length);
        System.arraycopy(UA_HTTP_DIGEST, 0, nafId, host.length, UA_HTTP_DIGEST.length);
        return derive(ks, P0_GBA_ME, rand, impi.getBytes(StandardCharsets.UTF_8), nafId);
    }
}
