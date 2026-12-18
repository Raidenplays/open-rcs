package io.github.raidenplays.openrcs;

import android.telephony.TelephonyManager;

/** Real SIM authentication via getIccAuthentication. Needs carrier privileges or system. */
public final class TelephonyAuthenticator implements SimAuthenticator {
    private final TelephonyManager tm;
    public TelephonyAuthenticator(TelephonyManager tm) { this.tm = tm; }

    @Override
    public String authenticate(String base64Challenge) {
        String out = tm.getIccAuthentication(
                TelephonyManager.APPTYPE_USIM,
                TelephonyManager.AUTHTYPE_EAP_AKA,
                base64Challenge);
        if (out == null) {
            // Null means the platform refused (no carrier privileges) or the SIM has no ISIM/AKA.
            throw new SecurityException("SIM authentication returned nothing — likely missing "
                    + "carrier privileges, or the SIM has no AKA applet.");
        }
        return out;
    }
}
