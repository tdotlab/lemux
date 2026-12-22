Lemux puts an AI agent and a working Linux computer on your Android phone, in one app. The agent is [Hermes](https://github.com/NousResearch/hermes-agent) from Nous Research. You chat with it, and it can run commands, work with files and install programs right on the phone. No root needed.

**This is a pre-release.** It works on a real phone, but it's rough around the edges. Please don't trust it with anything you can't afford to lose.

### [Download Lemux @VERSION@](https://github.com/tdotlab/lemux/releases/download/@TAG@/@APK@) (@SIZE@ MB)

That's the one file you need. Ignore "Source code" below, and the other downloads on the releases page, which are older versions and test builds.

Already on 0.6.0? You don't need this one. It's the same app with a new number.

## What you need

- **A 64-bit Android phone.** Most phones from recent years are. If yours is 32-bit, Android won't install it.
- **Android 7 or newer.** It has only been tried on recent versions, so older ones are a gamble.
- **About 2.1 GB of free space to install.** It settles at about 1.4 GB once you delete the download.
- **An account for the AI model.** You can sign in with a ChatGPT subscription or Nous Portal, or paste a key from OpenRouter, Anthropic, OpenAI or Gemini. Any other OpenAI-compatible server works too. What it costs is up to the service you pick.

## Install it

1. On your phone, tap the download link above. If the browser warns about this type of file, keep it.
2. Open the downloaded file. The first time, Android asks you to let your browser install unknown apps. Allow it, then go back.
3. Tap **Install**.
4. Google Play Protect may say the app was built for an older version of Android. That's expected: Lemux targets an older version so it can run Linux programs. To carry on, tap **More details**, then **Install anyway**.

On a Samsung phone, **Auto Blocker** can stop the install. It's in Settings, under Security and privacy. Turn it back on afterwards.

## The first time you open it

1. Lemux unpacks everything it needs. This happens once, takes a few minutes and downloads nothing. If there isn't enough space, it tells you how much to clear.
2. Pick the service your model comes from, then sign in or paste a key.
3. Say hello. This is your main chat, and it's home from now on.

Swipe right, or tap the lines at the top left, for your other chats and agents, your files and the terminal. The button beside the model name sets how hard it thinks. The notification shows that Hermes is running, and **Quit** there stops it.

## Updating

Install the new version over the old one. Your chats, agents and keys stay.

**Don't uninstall Lemux to update it.** That deletes all of them.

Only take updates from Lemux's own [releases page](https://github.com/tdotlab/lemux/releases). These early builds are signed with a public test key, so Android can't tell a real Lemux update from someone else's copy.

## Good to know

- Your chats are kept on the phone. What you send also goes to the model service you picked.
- The agent can run commands and change files inside Lemux, and in your phone's shared folders if you give Lemux access to them. Keep an eye on what you ask for.
- Anonymous usage stats for Nous are off unless you turn them on in Settings.

## Known rough edges

- Hermes may fail when asked to watch a video, because its video tool doesn't start.
- When asked to install a program, Hermes sometimes tries installers made for ordinary Linux, and they fail. Tell it to use `pkg install` instead.
- The model button doesn't say which service the model comes from.
- Thinking text shows raw `**` marks, and every thought gets its own box.
- On Android 11 there's a gap around the edges of the side drawer.
- Programs should keep running with the app closed, but nobody has confirmed a whole night yet. Some phones stop background apps to save battery.

## Something broke?

[Open an issue](https://github.com/tdotlab/lemux/issues/new) and say what you did, what happened, and your phone and Android version. Issues are public, so leave out keys, sign-in codes and private chats.

<details>
<summary>Checksum and build details</summary>

- Package `com.lmxlab`, arm64 only, Android 7.0 (API 24) and up, targets API 28
- SHA-256 of `@APK@`: `@SHA256@`
- Bundled Hermes: `@HERMES@`, SHA-256 `@HERMES_SHA256@`
- Linux side: `@BOOTSTRAP@`, renamed from `com.cdxlab`
- [Build log](@RUN@)
- Built on [Termux](https://github.com/termux/termux-app) and licensed GPLv3. Lemux is independent of Nous Research and the Termux project. Credits are in [NOTICE](https://github.com/tdotlab/lemux/blob/@TAG@/NOTICE).

</details>
