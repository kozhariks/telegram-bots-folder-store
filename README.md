# Bots Folder Store — Mini App home screen for a bots-only folder

Разработка [TEZAM.by](https://tezam.by)

A bots-only chat folder can show a **home screen of Mini Apps**.

* **Tap** an icon → open the Mini App  
* Android: the folder tab already names the screen, so there is no Apps / Edit header  
* Android: icons and folders have no frame, including in edit mode. A large or XXL folder covers two rows, and the cells beside it can hold an icon. A drop stays in the cell under the finger, including an empty cell. Hold an empty spot for about half a second to enter edit mode. Empty cells are highlighted without a frame. In edit mode Готово replaces the three-dot button in the Telegram header, and a tap on it leaves edit mode. The settings and effects switches stay open and change state. After Группы как на iPhone changes, the bottom bar Обои, Эффекты, and Настройки stays on screen. Wallpaper blur applies as soon as the switch changes. A tap on an empty cell does not open a delete dialog for a dock app. A long press on an icon inside an open folder opens the app menu. The bottom bar is Обои, Эффекты, and Настройки, with space between the smaller buttons. Эффекты has a switch for Размытие обоев. Настройки opens the home sheet with Группы как на iPhone. A tap on an empty spot leaves edit mode. Outside edit mode, hold an icon and drag it, including onto the dock. A hold that does not move opens Открыть, Открыть чат, and Удалить и заблокировать. When the dock has fewer than four apps, the icons spread from the center across the bar.
* Android: in edit mode, press and hold an icon, then drag it onto a group to move it there, or onto an empty cell to place it there  
* From the bots home, Чаты opens the folder chat list, and Рабочий стол returns to the home screen. On Android this is in the three-dot menu. On iOS Чаты is in the header, and the chat list shows Рабочий стол.
* iOS: icons and folders have no frame, including in edit mode. A large or XXL folder covers two rows, and the cells beside it can hold an icon. A drop stays in the cell under the finger. Hold an empty spot for about half a second to enter edit mode. Empty cells are highlighted without a frame. In edit mode the header shows Готово. The bottom bar is Обои, Эффекты, and Настройки, with space between the smaller buttons. Эффекты has a switch for Размытие обоев. Настройки opens the home sheet with Группы как на iPhone. Готово or a tap on an empty spot leaves edit mode. Outside edit mode, hold an icon and drag it, including onto the dock. A hold that does not move opens the item menu. In edit mode, drag an icon onto a group, an empty cell, or the dock. A full dock of four apps accepts a fifth. A long press on a group opens Изменить группу: Обычный / Увеличенный / XXL. The minus badge asks Удалить и заблокировать, or removes the folder and returns its apps. Search finds Мои приложения and bots from В магазине. A horizontal swipe changes folders, and edit mode keeps that swipe off. On the bots home the tab bar, edit, compose, and story buttons hide. Entering edit mode closes search. Settings → Обои папок turns the folder wallpaper on, Размытие обоев папок blurs it, and Выбрать обои папок opens the gallery. The preview has Светлее или темнее, Размытие, and Движение, then Установить обои. The same wallpaper sits behind the home screen and the chat folders.
* Groups: New, Shopping, Games, Finance, Services, Media, Utilities, Other  
* A Mini App that appears after the first home screen lands in **New**. Opening it moves it into the group matched by its name, or into Other. Dragging it files it immediately.  
* Inside a group the order is: apps you arranged, then unread, then recently opened, then recently used.  
* A group grows out of its folder icon and folds back into it. The open grid appears after the plate has opened, and a drag anywhere inside the group scrolls the apps. The home screen eases back and blurs while the group is open. **Settings → iPhone-style groups** turns that motion off  
* The dock holds up to 5 pinned apps. With fewer than four apps, the icons spread from the center across the bar.  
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
| **Android** | [Telegram-bots-folder-android-13.4.6.apk](https://github.com/kozhariks/telegram-bots-folder-store/releases/download/v0.4.33/Telegram-bots-folder-android-13.4.6.apk) *(13.4.6, debug)* | [v0.4.33](https://github.com/kozhariks/telegram-bots-folder-store/releases/tag/v0.4.33) |
| **iOS** | [Telegram-bots-folder.ipa](https://github.com/kozhariks/telegram-bots-folder-store/releases/download/v0.1.0-ios-118/Telegram-bots-folder.ipa) *(13.2 release_arm64, fake-codesigned, 78 MB)* | [v0.1.0-ios-118](https://github.com/kozhariks/telegram-bots-folder-store/releases/tag/v0.1.0-ios-118) |

**All releases:** https://github.com/kozhariks/telegram-bots-folder-store/releases  

iOS: install with [Sideloadly](https://sideloadly.io/) / AltStore / LCSign / your Apple Developer resign. The IPA is **fake-codesigned** (same idea as official Telegram-iOS CI unsigned builds). After resign, Telegram opens even when the new signature has no App Group: data then lives in the app Documents folder.

## Behaviour

* Folder must be **bots-only** (chat types → only Bots).
* **Settings → Appearance / Chat settings → Mini App home screen**.
* Home screen groups apps by name and username. A bot that shows up later goes to **New** until it is opened or moved.  
* Inside a group: unread first, then recently opened, then recently used. A manual order stays until you rearrange it.  
* **iPhone-style groups** (on by default) expands a group from its icon and folds it back. Turn it off for a plain open.  
* Android: the search bar stays at the same height when switching folder tabs. Scrolling the home grid hides the search bar and stories, and pulling down at the top brings them back. Search on this screen finds Mini Apps: **Мои приложения** are the ones already on the home screen, **В магазине** are bots from the Telegram catalog. The first result sits below the folder tabs, and the name is shown once, to the right of the icon. A horizontal swipe leaves search and changes the folder. A vertical pull does not switch folders.
* Android grouping: hold an icon and drop it on a group. Dropping on a cell places the app in that cell, including an empty cell, and the previous cell can stay empty. Moving one app leaves the other apps in their cells. The cell animates as it takes the icon. Hold an icon and drag it without entering edit mode. A hold that does not move opens the item menu. Hold an empty spot for about half a second to edit. In edit mode the bottom bar is Обои, Эффекты, and Настройки, and search stays in the header. Empty cells pack shut so apps fill the holes. A short last row inside an open group stays left-aligned. Entering edit mode keeps the search field in the header. In edit mode apps and folders show a minus badge on the grid and inside an open group. The minus on an app asks Удалить и заблокировать. The minus on a folder removes the folder and returns its apps to the grid. An app can be dropped onto the bottom dock, and a horizontal swipe does not change folders. On the bots home screen the photo and plus buttons stay hidden, the bottom tab bar hides, and the home grid is visible. A tap on a group opens it so an app can be dragged out onto the desktop. While already editing, a long press on a group opens the size sheet, titled Изменить группу: the preview shows the whole group at the chosen size, with size tiles Обычный / Увеличенный / XXL. The folder stays square, with padding around the small icons. Увеличенный and XXL shrink the icons so the apps in the group stay visible. A tap opens the app or folder that is drawn under the finger, and a tap on an empty cell does nothing. The settings sheet keeps taps from reaching the dock behind it. A drop lands in the cell under the dragged icon, including an empty cell. A horizontal swipe on an empty spot changes folders. The dock icons stay centered. A full dock of four apps slides apart and accepts a fifth app. An empty custom folder can be deleted from that sheet. Увеличенный shows three large icons and four small icons, matching the size tile.
* Android wallpaper chosen for the bots home is separate from the in-chat background and covers the chat list screen, including the header. The same lighten or darken tone is used on the apps home and on the chat folders. The gallery marks the wallpaper already chosen. On the wallpaper preview, above Установить обои, a Светлее / Темнее slider lightens or darkens it.
* An opened group expands from its icon and closes back into that icon. A long list stays inside the glass panel and scrolls. The panel is translucent glass, so the home screen stays visible through it. In edit mode a tap inside the group does not open the app. In edit mode a long press lifts the app out of the group so it can be dropped on the desktop or on another group.
* The dock sits above the system gesture area on the bots home screen, with a solid fill and the same margin on the sides and bottom. The tab bar and action buttons hide as soon as the switch to this screen starts. Names stay on one line. In edit mode the empty cells follow the same columns and icon positions as the apps. Inside an open group the minus badge stays fully visible.  
* iOS dock: up to 5 pinned apps. Drag an app onto the dock to pin it, and drag a dock app back onto the grid to unpin it.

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
| `ChatListUI/Sources/BotsFolderStoreCatalog.swift` | Purpose groups, dock, home order, shapes, and saved layout |
| `ChatListUI/Sources/BotsFolderStoreNode.swift` | Home screen, groups, dock, edit, drag, search, tap / long-press |
| `ChatListUI/Sources/ChatListControllerNode.swift` | Folder swipe stays off while the bots home is in edit mode. Folder wallpaper sits behind the chat list |
| `ChatListUI/Sources/ChatListController.swift` | Bots-home search, hidden tab bar and header buttons, edit mode closes search |
| `TelegramUI/Sources/AppDelegate.swift` | If a sideload resign strips App Groups, store Telegram data in Documents so the app opens |

Hooks (see patch): `ChatListV2PageView` and `ChatListContainerItemNode` (embed / show-hide), `ChatSettings` (`botsFolderStoreMode`), `ThemeSettingsController` (settings switch). Telegram 13.5 opens the chat list through `ChatListV2Screen`, so the home screen has to be attached there.

Base commit: `4334a025cfdfcbf10ed5d98d5f07914797e7c19f` (TelegramMessenger/Telegram-iOS).

```sh
cd Telegram-iOS
git checkout 4334a025cfdfcbf10ed5d98d5f07914797e7c19f
cp -R /path/to/this-repo/ios/Feature/submodules/ submodules/
git apply /path/to/this-repo/ios/Integration/telegram-ios.patch
```

Build as usual (`build-system/Make/Make.py` or the generated Xcode project). Use your own `api_id` / `api_hash` from [my.telegram.org](https://my.telegram.org/apps) in the build configuration JSON — do not commit secrets.

CI produces an unsigned **release** IPA on Xcode 27.1 (`release_arm64`), under 100 MB. Debug IPAs around 650 MB are rejected.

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

Разработка [TEZAM.by](https://tezam.by)
