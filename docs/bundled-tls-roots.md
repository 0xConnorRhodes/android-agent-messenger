# Bundled TLS roots: provenance and refresh

The app bundles the Mozilla root CA certificate set as a PEM asset at
`app/src/main/assets/cacert.pem` and builds its TLS trust manager from it
(`data/Tls.kt`), paired with the Conscrypt security provider installed at
app startup.

## Why both are needed

The app's minSdk is 24 (Android 7.0). Android 7 has two independent TLS
gaps against a modern server:

1. Its platform TLS stack cannot negotiate current ECDSA server
   certificates. The server's edge certificate renewed as ECDSA P-384 on
   2026-12-31 and every connection from Android 7 died during the
   handshake, before any HTTP request was sent. Conscrypt
   (`org.conscrypt:conscrypt-android`) replaces the TLS implementation
   for the whole process and fixes this part.
2. Its platform root store lacks the current generation of root CAs (for
   example ISRG Root X1), so even with Conscrypt, certificate validation
   fails. The trust manager must therefore come from the bundled roots,
   not the platform store.

Both are wired in `data/Tls.kt`, gated by Android version: on API 29 and
above nothing is applied (the platform TLS stack and platform root store
stay exactly as they are, so modern devices are unaffected beyond APK
size); below API 29, `install()` inserts Conscrypt at the top of the
provider list and builds the trust manager from the asset, before any
network code runs in `Application.onCreate`. Every OkHttp client in the
app calls `Tls.configure()` on its builder, which is a no-op when the
bundle was not installed. OkHttp's default hostname verification is
touched nowhere; nothing anywhere accepts all certificates or names. If
the setup fails below API 29, startup continues on the platform stack.

## Where the bundle comes from

`cacert.pem` is the curl project's packaging of the Mozilla root CA set,
downloaded from:

    https://curl.se/ca/cacert.pem

It is generated weekly from Mozilla's NSS `certdata.txt` (the same source
Firefox uses). Each download has a published SHA-256 beside it:

    https://curl.se/ca/cacert.pem.sha256

Always verify the hash before committing the asset.

## How to refresh (mechanical)

1. Download and verify:

       curl -sS -O https://curl.se/ca/cacert.pem
       curl -sS -O https://curl.se/ca/cacert.pem.sha256
       sha256sum cacert.pem   # must match the .sha256 file

2. Replace the asset: `cp cacert.pem app/src/main/assets/cacert.pem`.
3. Add a row to the table below (date, cert count, bundle hash).
4. `./gradlew testDebugUnitTest`: the `TlsTest` unit test parses the
   asset and asserts it still carries the current generation of roots
   (ISRG Root X1, the Google Trust Services roots); an empty, truncated,
   or stale asset fails there.
5. Release as usual.

## Refresh history

| Date       | Bundle                      | Certs | SHA-256 (first 12) |
|------------|-----------------------------|-------|--------------------|
| 2026-01-01 | Mozilla as of 2026-12-03    | 113   | e356a5219f23       |
