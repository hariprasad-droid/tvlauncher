# TV Launcher

A custom home screen for Android TV, styled like an open-world game HUD: full-screen wallpaper, a frosted-glass top bar, big app tiles and a flip-clock screensaver. Built in Kotlin with plain Android views and no third-party libraries, so it stays light enough for budget TVs.

Tested on an MStar-based Smart TV (Android TV, installed over Wi-Fi with adb).

## Features

**Home screen**
- Full-screen wallpaper with a frosted-glass top bar: Search, Assistant, Inputs, Quick, Settings
- Big app tiles that zoom with a white ring when focused
- A favourites row first (YouTube, Netflix, Prime Video, JioHotstar, Sony LIV, YouTube Music and Play Store, for the ones that are installed), then **Music & Audio**, **Games** and **Tools & More**
- Remote number keys **1–9** open the matching favourite
- Clock, Wi-Fi signal icon, and round buttons for notifications, account and power

**Inputs**
- One menu for **HDMI 1, HDMI 2, AV, VGA**, plus a full list of every input the TV reports

**Wallpapers**
- Live-preview wallpaper picker (move to preview, OK to set, Back to cancel)
- Built-in drawn wallpapers, plus your own JPG/PNG images

**Screensaver**
- Full-screen wallpaper with a slow zoom, a big flip-card clock and the date
- Slideshow of all wallpapers, or one chosen wallpaper
- Starts after 1–30 minutes idle on the home screen (or never), or from the power button
- The clock moves slightly every minute to avoid screen burn-in

**Notifications**
- The bell lists the TV's notifications, with a red dot when there are new ones (after you allow notification access)

**Performance**
- Apps and images load in the background; tiles only rebuild when apps are installed or removed
- No translucent or shadowed tiles, which are expensive on weak TV graphics chips

## Safety

The launcher only lists and opens apps. It does not install, remove or change anything on the TV.

Permissions it uses:
- `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`: read-only, for the Wi-Fi icon
- Notification access: optional, and only after you switch it on in the TV's settings

To remove it: `adb uninstall com.hari.tvlauncher`

## Build and install

Requirements: Android Studio (with JDK 21 as the Gradle JDK) and a TV with USB debugging enabled in Developer options.

1. Open the project folder in Android Studio and let Gradle sync.
2. Connect to the TV over Wi-Fi (TV and computer on the same network):
   ```
   adb connect <TV-IP>:5555
   ```
   Accept the "Allow USB debugging?" prompt on the TV.
3. Pick the TV in the device list and press **Run**.
4. Press **Home** on the remote and choose **TV Launcher**. Pick **Just once** to try it, or **Always** to keep it.

If you install the APK manually with adb, add `-t`:
```
adb install -r -t app/build/intermediates/apk/debug/app-debug.apk
```

## Adding your own wallpapers

Put images in `app/src/main/assets/wallpapers/`, named like `01_My Wallpaper.jpg`. The number sets the order and the rest becomes the label. 1920×1080 JPG works well. Then rebuild.

Or push them to the TV without rebuilding:
```
adb push my-wallpaper.jpg /sdcard/Android/data/com.hari.tvlauncher/files/wallpapers/
```

That folder is git-ignored, so personal or copyrighted images aren't committed.

## Project structure

```
app/src/main/java/com/hari/tvlauncher/
  MainActivity.kt         Home screen: top bar, app rows, menus, wallpaper picker
  ScreensaverActivity.kt  Screensaver page (slideshow + flip clock)
  FlipClockView.kt        Flip-card clock with animation
  Glass.kt                Frosted-glass panel and pop-up menu
  WifiIconView.kt         Wi-Fi signal icon
  NotiListener.kt         Notification access for the bell
  Wallpapers.kt           Procedurally drawn wallpapers
  WallpaperStore.kt       Wallpaper list and decoding
```

## Credits

- UI icons: [Material Design Icons](https://github.com/google/material-design-icons) (Apache License 2.0)
- Built by Hari Prasad
