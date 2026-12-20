# Agent Messenger

A single-chat Android messenger app for devices without Google Play
services: one conversation with one conversational agent, voice
messages with server-side transcription, image and file attachments,
and a live stream of messages sent from other surfaces.

Built for a tablet that cannot run the first-party apps, so it
carries no Play-services dependencies at all: plain OkHttp over
HTTPS, local notifications, on-device recording.

## What it does

- One chat thread with your agent. Type a message, or hold the mic
  button and talk: the recording is uploaded and transcribed
  server-side, the transcript lands in the composer for review, and
  sending is a separate confirm.
- Image URLs in a reply render inline as images; file URLs (media,
  documents, data and text files — `.json` included) render as a visible
  card with filename, type, and size when the server names them. Tapping
  the card downloads into shared Downloads with visible progress; the
  finished card opens the file via a VIEW chooser, and a failed download
  shows the raw server error with a retry.
- Attach a photo (delivered to the agent as an image it can look at)
  or any other file (delivered as a URL the agent can fetch).
- A server-sent event stream keeps the thread live while the app is
  open: messages sent from other surfaces (a phone, another device)
  and replies to your own sends arrive in real time; the app dedupes
  the stream copy against the send response.
- Conversation notifications with inline reply.
- Fully offline UI: nothing is baked into the build, the server URL
  and bearer token are entered once in Settings and stored
  Keystore-encrypted.

The conversation shown is the agent's MAIN chat: what the app sends
goes to the same thread every other surface sees. The app keeps its
own local history of what it sent and received (the server API has
no history backfill); "Clear local history" removes exactly that.

## Setup

Settings asks for two values: the server base URL and the bearer
token the server owner issued you. Both persist across app updates;
the token never ships in any build variant.

## The server API

The app talks to a small HTTP+SSE API:

- `POST /api/send` `{"text": "...", "attachment_id": optional}`:
  sends the message and holds the request until the reply arrives
  (`200 {"reply": {"text": "..."}}`). A `202` (or a Cloudflare 524
  at ~100s, or any dropped held request) means the reply must be
  polled from `GET /api/pending` (204 while still waiting). `409`
  means a previous send is still holding the chat: poll pending for
  its reply, then re-send.
- `POST /api/attach` (multipart): stages a file, returns
  `{"attachment_id": "..."}`. Images ride the send as image
  attachments; anything else is served at a capability URL that the
  endpoint appends to the message text.
- `POST /api/transcribe` (multipart audio): returns `{"text": "..."}`.
- `GET /api/stream` (SSE, optional): `event: message` with
  `data {"role": "user"|"assistant", "text": ..., "message_id": ...}`
  for chat messages originating outside this app (other surfaces and
  replies to own sends, which the app dedupes); keepalives every 15
  seconds. Consumed when present, never required.

## Build

JDK 17, Android Gradle Plugin 8.7.3, compileSdk 35, Kotlin +
Compose. minSdk 26, targetSdk 35. With a local SDK:

    ./gradlew :app:assembleDebug

APK out: `app/build/outputs/apk/debug/app-debug.apk`. Signing is the
machine debug keystore, wired through the machine-local config (see
`local.properties.example`; the build fails without it).

## License

MIT, see [LICENSE](LICENSE).

## Settings import over ADB

The same settings bundle the in-app import takes (Settings > Import
settings) can be applied over adb, so a script or agent can bootstrap a
fresh install without touching the screen. Two surfaces, both explicit
component only (no intent filters):

```sh
# silent path (needs the one-time grant; result bundle + logcat):
adb shell content call --uri content://com.connor.agentmessenger.adbimport \
    --method import --arg "$(cat settings-blob.json)"

# or the approval screen (field names only, one Import tap):
adb shell am start -n com.connor.agentmessenger/.AdbImportActivity \
    --es content "$(cat settings-blob.json)"

adb logcat -d -s AdbSettingsImport
```

(The blob is passed as one device-side command with the JSON in single
quotes; `--es path /path/on/device` also works when the file is
somewhere the app can read — its own dirs only, on modern Android.)

How it stays safe:

- Only the adb shell (or root) can reach the silent path: a provider
  call carries the sender's Binder uid, and the provider refuses every
  other caller outright, so no other app on the device can trigger an
  import, silently or with a tap.
- The silent path additionally needs the one-time grant: "Allow future
  ADB imports without asking" on the approval screen (or Allow/Revoke
  in the import section), flipped in person once. Without it the
  provider refuses with `reason=needs_grant`, and the screen always
  shows the field-names-only summary and the same one approval tap as
  the in-app import — an activity cannot verify who started it, so
  the tap is the gate there.
- Values never reach the screen or the log: summaries name fields,
  results name sections plus the raw probe outcome (OK (HTTP 200) or
  the same error the section's own Test connection button shows).
  A malformed file's error is shown raw on screen; the logcat line
  carries the reason only.
- After applying, the filled sections are probed exactly like the
  in-app import and the raw outcomes are shown; the content call
  returns `result=applied|rejected`, `reason=…`, `fields=…` (sorted),
  and `test.<section>=ok|fail`, and logcat carries `RESULT APPLIED
  fields=…`, `TEST <section> ok|fail`, and `RESULT REJECTED reason=…`
  under the `AdbSettingsImport` tag for scripts to read.

Threat model, plainly: ADB access on an unlocked, authorized device is
already game over for anything on it, so the gate is not against adb
itself — it is against every other app on the device (which can never
reach this surface) and against a rogue adb host applying settings
silently (which needs the one-time grant, granted on the screen, in
person). Rotate a token, revoke the grant, and a stale host is back to
needing the tap.

