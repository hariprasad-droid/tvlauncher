TV Launcher (game-HUD style home screen)

WHAT IT DOES
- Shows installed apps as big tiles (YouTube, Netflix, Prime, JioHotstar, Sony LIV first),
  then MUSIC & AUDIO / GAMES / TOOLS & MORE.
- Top bar: Search, Assistant, Inputs, Quick (wallpaper picker), Settings. Clock top-right.
- 5 built-in drawn wallpapers. Add your own JPG/PNG:
    adb push mypic.jpg /sdcard/Android/data/com.hari.tvlauncher/files/wallpapers/
- It only launches apps. It never installs, removes or changes anything on the TV.

BUILD + INSTALL (Windows)
1. Android Studio -> Open -> C:\TvLauncher -> wait for Gradle sync (accept SDK 34 download if asked).
2. Build -> Build APK(s). APK: app\build\outputs\apk\debug\app-debug.apk
3. In Command Prompt:
     cd %USERPROFILE%\platform-tools
     adb connect 192.168.137.77:5555
     adb install -r C:\TvLauncher\app\build\outputs\apk\debug\app-debug.apk
     adb shell monkey -p com.hari.tvlauncher 1
   (the last line just opens it)

HOME BUTTON
Pressing Home on the remote will ask which launcher to use. Choose "TV Launcher" -> "Just once"
to test. Choose "Always" only when you are happy with it.

REMOVE IT
  adb uninstall com.hari.tvlauncher
