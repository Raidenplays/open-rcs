# RCS Probe

Sends the first GSMA RCS auto-configuration request to your SIM carrier's server over
mobile data, falls back to Google's per-country Jibe server, and explains the answer. It stops there: no code entry, no registration.

## Build

Every push runs the "Build RCS Probe" action, which tests it and uploads `rcs-probe-apk`.
Or run `gradle assembleDebug` in this folder with the Android SDK (platform 35) and JDK 17.

## Use

1. Turn on mobile data and leave the number blank. Tap **Run test**.
2. If it says REFUSED, add your number and run it once more. The carrier may text you a
   code. Ignore it, the app doesn't use it.
3. Tap **Copy result**. Your number, cookies and any config contents are left out.

**SIM test** also sends your IMSI and IMEI to Google's server. Android only shares those with
the default texting app, so the app asks for that role. Switch back right after: normal texts
are saved meanwhile, but picture messages are lost.

| Result | Meaning |
|---|---|
| CONFIG | Got a config, registration is worth trying |
| NEEDS_CODE | Server is open to the app, SMS code is the next step |
| DEVICE_CHECK | Server requires app or device attestation |
| NOT_ENABLED | RCS is off for this client |
| REFUSED | Refused, retry with a number if it was blank |
| BAD_REQUEST | Server is live, but a field is missing or wrong |
| BUSY | Wait before retrying |
