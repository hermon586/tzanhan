# Tzanhan · צנחן

Tzanhan is an independent Hebrew, right-to-left Android client for Skydive. Ask by voice or text, share a screen and let the assistant tap, type and scroll. A separate display lets you keep using your phone while the assistant works. The app is unofficial and requires a ChatGPT account with Skydive access.

## Get started

1. Download the ARM64 APK from [Releases](https://github.com/hermon586/tzanhan/releases). [Check its signing certificate](../README.md#verify) before installing.
2. Sign in using the device code. On Android 11 or newer, enable the built-in accessibility service for screen capture and control. A separate display requires Android 13 or newer and Shizuku. A compatible local Portal server is another option on Android 7 or newer.
3. Try asking the assistant to show you how to set a timer without starting it. Use **סיום** in the app, bubble or notification to end sharing.

## Before sharing

The selected screen, requests, action results and live microphone audio go to OpenAI. Muting the mic leaves screen sharing on. Side-key activation can buffer the start of your speech in memory during connection. Personal instructions and saved memories are sent at session start. A separate display still uses your accounts.

An explicit request can place a call or send a message immediately. Ask for a draft if you want to review it first. When Skydive requests confirmation, choose **אישור** (approve) or **ביטול** (cancel). If the overlay is unavailable, open the app from the session notification. No response within a minute means denial.

[Setup](../SETUP.md) · [Usage](USAGE.md) · [Security](../SECURITY.md) · [Contributing](../CONTRIBUTING.md) · [Hebrew README](../README.md)

Tzanhan is maintained by Naor Hermon and based on [Freefall](https://github.com/colonelpanic8/freefall) by Ivan Malison, under the [MIT license](../LICENSE).
