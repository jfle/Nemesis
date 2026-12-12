# Changelog

What changed in each Nemesis Player release. Download releases from [GitHub Releases](https://github.com/jfle/Nemesis/releases).

## 6.1.0: first public release

- **Installs as Nemesis Player** (`gr.fletouris.nemesis`), signed with the project's release key. It installs next to older test builds; see [Moving from an older Nemesis Player](INSTALL.md#moving-from-an-older-nemesis-player) to bring settings across with Config Master.
- **Works out of the box in your language:** on first start the interface, subtitle language, catalogue country and metadata language follow the device. Change any of them in Settings.
- **Updates without a GitHub token:** Check for updates downloads public releases directly.
- **New settings:** *Downloads at the same time* (Settings › Downloads) and *Subtitles kept per language* (Settings › Subtitles).
- **Translate with Claude** now targets your subtitle language instead of always Greek.
- **Stream providers on any port:** self-hosted providers on ports such as 8443 are accepted, and provider install links with an app scheme are converted to their https address.
- **Home Assistant:** events are now `nemesis_playback`, `nemesis_media` and `nemesis_activity`, and links use `nemesis://play/…` and `nemesis://open/…`. Update automations that used the old names.
- Downloads go to a `Nemesis` folder.
- New README and install guide covering every feature.

Earlier versions were private test builds. Every feature is described in the [README](README.md).
