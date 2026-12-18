# open-rcs: findings so far

Goal: an open-source RCS client for Android that registers a number without Google
Messages. Tested on a Koodo (Telus network, MCC 302 / MNC 220) line in Nova Scotia,
December 2026. No personal identifiers are recorded here.

## What works

- **The GSMA default config address is dead for this carrier.**
  `config.rcs.mnc220.mcc302.pub.3gppnetwork.org` resolves (CNAME to Google hosting) but
  fails the TLS handshake / returns a parked 404. Not usable.
- **Google runs a live per-country config server:** `rcs-acs-mcc302.jibe.google.com`
  (ESF server). `rcs-acs-mcc<MCC>.jibe.google.com`. Made-up subdomains return a plain 404,
  so these are real endpoints.
- An empty request returns `511`. Any single ordinary parameter returns `400`.
- A request carrying the SIM's **IMSI and IMEI** is accepted: `HTTP 200`, but with
  **config `version=0`, `validity=2592000`** (30 days) and no credentials — i.e. accepted,
  not provisioned. Adding the MSISDN or using the older (`provisioning_version=2.0`,
  `UP_T`) format changed nothing.

## The remaining gate: SIM authentication (GBA)

The Apache-licensed reference client (`rust-rcs-client`) shows the missing step. Its request
is leaner and includes `rcs_version=11.0`, `Channel_ID=`, and three app IDs
(`ap2001`, `ap2002`, `urn:oma:mo:ext-3gpp-ims:1.0`). More importantly, it authenticates:

1. Config server (NAF) returns `401 WWW-Authenticate: Digest` (AKAv1-MD5).
2. Client bootstraps GBA against the carrier BSF (`bsf.mnc<MNC>.mcc<MCC>.pub.3gppnetwork.org`):
   the BSF's Digest-AKA `nonce` carries `RAND||AUTN`; the SIM runs AKA and returns `RES/CK/IK`;
   the client answers the BSF digest with `RES` as the password; the BSF returns a `B-TID`.
3. `Ks = CK||IK`; `Ks_NAF = KDF(Ks, "gba-me", RAND, IMPI, NAF_Id)` (TS 33.220 Annex B,
   HMAC-SHA256).
4. Client retries the config server with HTTP Digest: `username = B-TID`,
   `password = base64(Ks_NAF)`. The server then returns the real config.

This is implemented in [`client/`](client/). The crypto (KDF, AKA encode/parse, Digest, the
full Ub bootstrap) is unit-tested off-device against reference vectors. The SIM call is
isolated behind `SimAuthenticator`; the Android implementation uses
`TelephonyManager.getIccAuthentication`.

## The hard constraint

`getIccAuthentication` is granted only to apps with **carrier privileges** (a certificate on
the SIM, which we can't add) or **system apps**. A normal app on a stock phone gets `null` /
`SecurityException`. So the client must run as a privileged app on a ROM we control — i.e.
[Bramble](https://github.com/Raidenplays/Bramble) on the Titan Pocket, signed with the
platform key or listed as privileged. This matches why GrapheneOS said RCS needs OS-level
integration.

## Unverified / needs on-device work (good entry points for a contributor)

- Whether the SIM exposes a usable **ISIM/AKA** applet via `getIccAuthentication`
  (try `APPTYPE_USIM` and `APPTYPE_ISIM`).
- The exact **NAF_Id Ua security-protocol identifier** (TS 33.220 Annex H); we use the
  HTTP-digest value `01 00 00 00 02` — confirm against a real 401.
- The correct **IMPI** form when the SIM has no ISIM (currently
  `IMSI@ims.mnc<MNC>.mcc<MCC>.3gppnetwork.org`).
- Whether Google's server, after GBA, then demands a **client-authenticity / Play Integrity
  attestation** (spec RCC.14 §2.11). If it does, that gate is app-identity verification Google
  does not grant third parties. **This project will not forge it** (impersonating Google
  Messages or faking attestation); that is also what risks getting a number blocked from RCS.

## Known-good references

- GSMA RCC.14 (device configuration), RCC.07 (RCS parameters), TS 33.220 (GBA / KDF),
  RFC 3310 (HTTP Digest AKA).
- `rust-rcs-client` (Apache-2.0): a working client, including its GBA path.
- GrapheneOS proof-of-concept RCS app (Nov 2026): independent registration, still on
  sandboxed Google Play; OS-integrated, so GrapheneOS-only.
