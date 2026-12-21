# Bots Folder Store — Mini App home screen for a bots-only folder

A bots-only chat folder can show a **home screen of Mini Apps**.

* **Tap** an icon → open the Mini App  
* Android: the folder tab already names the screen, so there is no Apps / Edit header  
* Android: long-press an empty spot on the home screen to enter edit mode. Icons shake and lift off the plane. Tap an empty spot to leave edit mode  
* Android: press and hold an icon, then drag it onto a folder to move it there, or onto another icon to make a new folder  
* iOS long-press still opens the bot chat  
* Groups: Shopping, Games, Finance, Services, Media, Utilities, Other  
* A group opens by expanding from its icon, like an iPhone folder. **Settings → iPhone-style groups** turns that motion off  
* iOS keeps a blurred dock of recent apps at the bottom  
* Unread badges on icons and groups  
* Toggle in settings (on by default)

Telegram concept for **iOS** (UIKit / AsyncDisplayKit) and **Android** (Java), built on top of the official sources — same packaging style as concepts sent to [@designers](https://t.me/designers) (feature files + integration patches, not a full client fork).

| Android | iOS |
|---|---|
| [Media/android.mp4](Media/android.mp4) *(add recording)* | [Media/ios.mp4](Media/ios.mp4) *(add recording)* |

## Downloads

Ready-to-try builds (sideload / install — not App Store / Play Store):

| Platform | File | Release |
|---|---|---|
| **Android** | [Telegram-bots-folder-android-13.4.6.apk](https://github.com/kozhariks/telegram-bots-folder-store/releases/download/v0.4.7/Telegram-bots-folder-android-13.4.6.apk) *(13.4.6, debug)* | [v0.4.7](https://github.com/kozhariks/telegram-bots-folder-store/releases/tag/v0.4.7) |
| **iOS** | [Telegram-bots-folder-ios-13.5.ipa](https://github.com/kozhariks/telegram-bots-folder-store/releases/download/v0.4.0/Telegram-bots-folder-ios-13.5.ipa) *(13.5 release_arm64, fake-codesigned, 90 MB)* | [v0.4.0](https://github.com/kozhariks/telegram-bots-folder-store/releases/tag/v0.4.0) |

**All releases:** https://github.com/kozhariks/telegram-bots-folder-store/releases  

iOS: install with [Sideloadly](https://sideloadly.io/) / AltStore / your Apple Developer resign. The IPA is **fake-codesigned** (same idea as official Telegram-iOS CI unsigned builds).

## Behaviour

* Folder must be **bots-only** (chat types → only Bots).
* **Settings → Appearance / Chat settings → Mini App home screen**.
* Home screen groups apps by name and username.  
* **iPhone-style groups** (on by default) expands a group from its icon. Turn it off for a plain open.  
* Android: opening the bots folder collapses search and stories, and the icons sit directly under the folder tabs. Pulling down brings search back. A vertical pull does not switch folders.
* Android grouping: hold an icon and drop it on a folder, or on another icon to create a folder. Long-press an empty spot to edit. In edit mode the photo and plus buttons hide, the home grid is visible, and a tap on a folder opens it so an app can be dragged out onto the desktop. Long-press a folder to open the size and shape sheet: live preview, size tiles Обычный / Увеличенный / XXL, and form Скругление / Круг / Суперэллипс.
* Android folder wallpaper is separate from the chat background and shows only inside the bots folder. The gallery marks the wallpaper already chosen for folders. Settings → Chat settings has a slider to make that wallpaper lighter or darker. Blur and motion are chosen on the wallpaper preview.
* An opened group shows the apps inside, scrolls when they do not fit, and uses a translucent glass panel.
* The dock sits above the bottom bar, names stay on one line, and the photo and plus buttons sit above the dock.  
* iOS dock: up to 4 recent apps, pinned to the bottom.

## Repository

| Path | What |
|---|---|
| `ios/Feature/submodules/…` | New iOS files — same paths as in Telegram-iOS; copy over a checkout |
| `ios/Integration/telegram-ios.patch` | Hooks in existing Telegram-iOS files (`git apply`) |
| `android/Feature/TMessagesProj/…` | New Android files |
| `android/Integration/telegram-android.patch` | Hooks in existing Telegram-Android files (`git apply`) |
| `Media/` | Demo recordings for [@designers](https://t.me/designers) (`ios.mp4` / `android.mp4`) |
| `.github/workflows/` | CI: Android APK + iOS IPA |

## iOS

| File | What |
|---|---|
| `ChatListUI/Sources/BotsFolderStoreHelper.swift` | Detect bots-only filter |
| `ChatListUI/Sources/BotsFolderStoreCatalog.swift` | Purpose groups, dock, and saved layout |
| `ChatListUI/Sources/BotsFolderStoreNode.swift` | Home screen, groups, badges, tap / long-press |

Hooks (see patch): `ChatListV2PageView` and `ChatListContainerItemNode` (embed / show-hide), `ChatSettings` (`botsFolderStoreMode`), `ThemeSettingsController` (settings switch). Telegram 13.5 opens the chat list through `ChatListV2Screen`, so the home screen has to be attached there.

Base commit: `4334a025cfdfcbf10ed5d98d5f07914797e7c19f` (TelegramMessenger/Telegram-iOS).

```sh
cd Telegram-iOS
git checkout 4334a025cfdfcbf10ed5d98d5f07914797e7c19f
cp -R /path/to/this-repo/ios/Feature/submodules/ submodules/
git apply /path/to/this-repo/ios/Integration/telegram-ios.patch
```

Build as usual (`build-system/Make/Make.py` or the generated Xcode project). Use your own `api_id` / `api_hash` from [my.telegram.org](https://my.telegram.org/apps) in the build configuration JSON — do not commit secrets.

CI produces an unsigned **debug** IPA on Xcode 26.6 (`debug_arm64`); tip release opts need Xcode 27.1.

## Android

| File | What |
|---|---|
| `org/telegram/ui/Components/BotsFolderStoreView.java` | Home screen, groups, badges, tap, and drag to group |
| `org/telegram/ui/Components/BotsFolderStoreCatalog.java` | Purpose groups, dock, and saved layout |
| `org/telegram/ui/Components/BotsFolderViewHelper.java` | Prefs + bots-only filter detect |

Hooks (see patch): `DialogsActivity` (attach / padding / chrome sync), `ThemeActivity` (settings row and tone slider), `ThemePreviewActivity` (save the chosen wallpaper, blur, and motion as the folder background), `WallpapersListActivity` (mark the folder wallpaper already selected).

Base commit: `4a0740dc2a41e53bbb563eee9dafdcf3999bb8d7` (DrKLO/Telegram).

```sh
cd Telegram
git checkout 4a0740dc2a41e53bbb563eee9dafdcf3999bb8d7
cp -R /path/to/this-repo/android/Feature/TMessagesProj/ TMessagesProj/
git apply /path/to/this-repo/android/Integration/telegram-android.patch
```

Build as usual (Gradle). Set your own `APP_ID` / `APP_HASH` in `BuildVars` locally — not included in this repo.

## Notes

* Telegram sources are GPLv2 / upstream terms; these files are meant to be used **on top of** them.
* Full Telegram-iOS / Telegram-Android trees are **not** mirrored here — only the feature delta ([@designers](https://t.me/designers)-style).
* Demo videos: drop `Media/ios.mp4` and `Media/android.mp4` when recorded (1920×1920, 60 fps is the usual designers format).

## Want your project featured?

Working code + a video of the feature in action → [@designers](https://t.me/designers).  
Requirements: https://t.me/designers/266
