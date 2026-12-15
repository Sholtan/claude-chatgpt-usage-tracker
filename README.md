# Claude & ChatGPT Usage Tracker

An Android app and home-screen widget that shows how much of your **Claude** plan limits and **ChatGPT (Codex)** limits you've used — without opening either website.

<table>
  <tr>
    <th>Home-screen widget</th>
    <th>App</th>
  </tr>
  <tr>
    <td valign="top"><img src="docs/widget.png" alt="Widget showing Claude and ChatGPT Codex 5-hour and weekly usage bars" width="380"></td>
    <td valign="top"><img src="docs/app.png" alt="App screen with usage rings and bars for Claude and ChatGPT" width="300"></td>
  </tr>
</table>

- 5-hour and weekly limits as percentages, with reset times
- Extra Claude limits when your plan has them (for example Claude Duet)
- Home-screen widget that refreshes about every 15 minutes, or on tap
- Bars turn red at 90% and above
- Runs entirely on your phone: no server, no account, no analytics

> **Unofficial.** This project is not affiliated with, endorsed by or supported by Anthropic or OpenAI. "Claude" and "ChatGPT" are trademarks of their respective owners.

## How it works

You sign in to claude.ai and chatgpt.com once, inside the app, in an ordinary web view. The app then reads your usage the same way each site's own usage page does: a hidden web view on that site's origin runs a small `fetch()` with your existing session.

- Claude: `/api/organizations` → `/api/organizations/{id}/usage`
- ChatGPT: `/api/auth/session` → `/backend-api/wham/usage` (Codex limits)

Your sign-in sessions stay in the app's private storage on the phone. Requests go only to claude.ai and chatgpt.com.

### Caveats

- These are **private, undocumented endpoints**. They can change at any time, and the widget will show "Couldn't update" until the app is updated. Check each service's terms before relying on this.
- ChatGPT numbers are your **Codex** limits, not chat message limits.
- If "Continue with Google" is refused inside the app, use the email sign-in instead.

## Install

Download the APK from [Releases](../../releases), open it on your phone and allow installing from that source. Then:

1. Open the app, tap **Sign in to Claude** and **Sign in to ChatGPT**.
2. Long-press your home screen → **Widgets** → **Claude & ChatGPT Usage Tracker**.

Requires Android 8.0 or newer.

## Build

Requires JDK 17 and the Android SDK (platform 35).

```sh
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

## License

MIT
