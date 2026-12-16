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
  server-side, and the transcript is what gets sent.
- Attach a photo (delivered to the agent as an image it can look at)
  or any other file (delivered as a URL the agent can fetch).
- A server-sent event stream keeps the thread live: messages sent
  from other surfaces (a phone, another device) and the agent's
  proactive messages appear in the thread while the app is open.
- Conversation notifications with inline reply, and a
  quick-voice entry point that can replace the system digital
  assistant (power-button hold).
- Fully offline UI: nothing is baked into the build, the server URL
  and bearer token are entered once in Settings.

## Setup

Settings asks for two values: the server base URL and the bearer
token the server owner issued you. Both persist across app updates.

## The server API

The app talks to a small HTTP+SSE API:

- `POST /api/send` `{"text": "...", "attachment_id": optional}`:
  sends the message and holds the request until the reply arrives
  (`200 {"reply": {"text": "..."}}`); on timeout it answers `202`
  and the reply is polled from `GET /api/pending` (204 while still
  waiting).
- `POST /api/attach` (multipart): stages a file, returns
  `{"attachment_id": "..."}`.
- `POST /api/transcribe` (multipart audio): returns
  `{"text": "..."}`.
- `GET /api/stream` (SSE): `event: message` with
  `data {"role": "user"|"assistant", "text": ..., "message_id": ...}`
  for chat messages originating outside this app; keepalive comments
  arrive every 15 seconds.

## Build

JDK 17, Android Gradle Plugin 8.7.3, compileSdk 35, Kotlin +
Compose. With a local SDK:

    ./gradlew :app:assembleDebug

APK out: `app/build/outputs/apk/debug/app-debug.apk`. Signing is the
machine debug keystore, wired through the machine-local config (see
`local.properties.example`; the build fails without it).

## License

MIT, see [LICENSE](LICENSE).
