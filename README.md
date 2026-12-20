<p align="center"><img src="docs/images/paper.svg" alt="" width="76"></p>
<h1 align="center">Paper Launcher</h1>

<p align="center">
  An Android home screen that fits the clock around your photos and learns which apps you reach for.
</p>

<p align="center">
  <strong><a href="https://github.com/EvanSunde/paper-launcher/releases/download/v0.19.0/Paper-Launcher-0.19.0.apk">Download the APK · v0.19.0</a></strong>
  &nbsp; · &nbsp; <a href="https://github.com/EvanSunde/paper-launcher/releases">All releases</a>
  &nbsp; · &nbsp; <a href="https://github.com/EvanSunde/paper-launcher/issues">Report an issue</a>
</p>

<p align="center">
  <img src="docs/images/alpine.webp" width="31%" alt="Paper Home with a sunrise over the mountains">
  <img src="docs/images/tide.webp" width="31%" alt="Submerged clock digits reflected at the surface of an ocean wave">
  <img src="docs/images/stars.webp" width="31%" alt="The Neon clock above a mountain under the Milky Way">
</p>

<p align="center"><sub>Android 12 and newer &nbsp; · &nbsp; 32-bit and 64-bit ARM &nbsp; · &nbsp; <a href="https://github.com/EvanSunde/paper-launcher/releases/download/v0.19.0/Paper-Launcher-0.19.0.apk.sha256">APK checksum</a></sub></p>

## Make it yours

1. **Set Paper as Home.** Install the APK, then choose **Paper Launcher** as your default Home app in Android settings.
2. **Pick a photo.** Hold an empty spot on Home and tap **Wallpaper**. Turn on Paper wallpapers, then add photos or a folder. Choose **Home only** to keep your current lock screen.
3. **Place the clock.** Hold an empty spot again and choose **Edit clock**. In Clock Studio, move the digits, resize them or tuck them behind the subject. Lock a layout you like to that photo.

## A few gestures to try

| On Home | What happens |
| --- | --- |
| Swipe up | Open the app drawer. Try `timer 12 minutes` or `alarm at noon` in search. |
| Swipe left | Open Station for music controls, notes, reminders and widgets. |
| Double-tap an empty spot | Move to the next wallpaper in your playlist. Double-tap with two fingers to go back. |
| Hold an app icon | Slide to an available shortcut and lift your finger to run it. |

<p align="center">
  <img src="docs/images/studio.webp" width="31%" alt="Clock Studio open over the current wallpaper">
  <img src="docs/images/drawer.webp" width="31%" alt="App drawer with a search bar and apps grouped by category">
  <img src="docs/images/station.webp" width="31%" alt="Station with a train update, music controls and reminders">
</p>

## What Paper learns

The dock learns from the apps you open in Paper. Grant **Usage access** if you want it to use your existing app history too.

Your wallpaper playlist can learn from the photos you keep and skip. Turn on **Learn from what I keep and skip** in **Settings → Wallpaper & Spatial**. It changes which photo comes next. Paper still designs the clock around each photo.

<details>
<summary><strong>Optional downloads and privacy</strong></summary>

Open **Settings → Permissions and downloads** to manage access and add on-device models. You can use Paper without downloading any of them.

| Download | Size | What it adds |
| --- | ---: | --- |
| Language understanding | 23 MB | Search by task, like `something to edit photos`. |
| Wallpaper understanding | 23 MB | Find similar photos and let the clock respond to the scene. |
| Wallpaper search | 45 MB | With Wallpaper understanding installed, search by description, like `snowy peaks at dawn`. |

To search your collection, go to **Settings → Wallpaper & Spatial → Find wallpapers** and tap **Read my wallpapers now**.

These models process queries and photos on your phone. Notification access lets Paper show live updates and media controls. Optional online features, including weather and cloud AI, use the network.

</details>

<details>
<summary><strong>Build from source</strong></summary>

Use JDK 17, Android SDK Platform 36 and Build Tools 35.0.0.

```sh
./gradlew :app:assembleDebug
```

The debug APK is in `app/build/outputs/apk/debug/` and installs alongside the release. See the [signing guide](RELEASING.md) and [archived development notes](HISTORY.md).

</details>

---

Made by **Evan** · [Roboto Flex license](FONT_LICENSE_OFL.txt) · [Screenshot credits](docs/images/credits.md)
