# open-rcs

An experiment in open-source RCS messaging for Android — registering for RCS without
Google Messages, authenticating with the SIM.

See **[FINDINGS.md](FINDINGS.md)** for where this stands and where the walls are, so anyone
can pick it up.

## Layout

- **[`probe/`](probe/)** — a small app that asks the carrier/Google config server whether an
  independent client gets a config, a code request, or a device check. Runs on any phone.
- **[`client/`](client/)** — the real client: RCS auto-configuration with GBA SIM
  authentication (`getIccAuthentication`). Needs carrier privileges, so it runs as a
  privileged app on a ROM you control (e.g. Bramble), not a normal install. The crypto and
  bootstrap flow are unit-tested; the SIM-dependent path needs on-device validation.

## Building

Each folder is a self-contained Gradle project. Push to GitHub and the **Build** workflow
tests and uploads both APKs, or run `gradle assembleDebug` in either folder with the Android
SDK (platform 35) and JDK 17.

## Licence

Apache-2.0 (see [LICENSE](LICENSE)), matching the `rust-rcs-client` reference.

## Line we won't cross

This project authenticates as the user, with the user's own SIM. It will not impersonate
Google Messages or forge device/app attestation to get past Google's approved-app gate —
that's deceptive and can get a number blocked from RCS. If that gate is the only thing left,
the honest answer is that independent RCS isn't currently possible on that network.
