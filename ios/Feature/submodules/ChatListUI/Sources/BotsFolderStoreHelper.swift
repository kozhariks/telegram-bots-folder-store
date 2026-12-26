import Foundation
import UIKit
import TelegramCore
import TelegramUIPreferences
import AccountContext
import Display

/// Helpers for List / Store display mode inside a Bots chat folder.
/// Parity with Android `BotsFolderViewHelper` and Desktop `bots_folder_store`.
public enum BotsFolderStoreHelper {
    /// True when the folder is a pure "Bots" type filter (chat types include only bots).
    public static func isBotsOnlyFilter(_ filter: ChatListFilter?) -> Bool {
        guard case let .filter(_, _, _, data) = filter else {
            return false
        }
        return data.categories == .bots
    }
    
    public static func isStoreMode(_ settings: ChatSettings) -> Bool {
        return settings.botsFolderStoreMode
    }
    
    public static func shouldShowStore(filter: ChatListFilter?, settings: ChatSettings, isSearching: Bool, isEditing: Bool) -> Bool {
        return isBotsOnlyFilter(filter)
            && isStoreMode(settings)
            && !isSearching
            && !isEditing
    }

    /// Home-screen edit mode. Folder swipes stay off until editing ends.
    public static var blocksFolderSwipe = false

    /// Session switch: the bots folder shows its chat list until the user returns to the home screen.
    public static var prefersChatList = false
    public static let chatListPreferenceChanged = Notification.Name("botsFolderStore.chatListPreferenceChanged")

    public static func setPrefersChatList(_ prefers: Bool) {
        guard prefersChatList != prefers else {
            return
        }
        prefersChatList = prefers
        NotificationCenter.default.post(name: chatListPreferenceChanged, object: nil)
    }

    /// Set by the app so the chat list can open Chat Settings without importing SettingsUI.
    public static var presentChatSettings: ((AccountContext, ViewController) -> Void)?

    public static let wallpaperEnabledKey = "botsFolderStore.wallpaperEnabled"
    public static let wallpaperBlurKey = "botsFolderStore.wallpaperBlur"
    public static let wallpaperMotionKey = "botsFolderStore.wallpaperMotion"
    public static let wallpaperToneKey = "botsFolderStore.wallpaperTone"
    public static let wallpaperRevisionKey = "botsFolderStore.wallpaperRevision"

    public static func wallpaperURL() -> URL {
        let folder = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first ?? URL(fileURLWithPath: NSTemporaryDirectory())
        return folder.appendingPathComponent("bots-home-wallpaper.jpg")
    }

    public static func isWallpaperEnabled() -> Bool {
        if UserDefaults.standard.object(forKey: wallpaperEnabledKey) == nil {
            return true
        }
        return UserDefaults.standard.bool(forKey: wallpaperEnabledKey)
    }

    public static func hasCustomWallpaper() -> Bool {
        let url = wallpaperURL()
        guard let values = try? url.resourceValues(forKeys: [.fileSizeKey]), let size = values.fileSize else {
            return false
        }
        return size > 0
    }

    public static func isWallpaperActive() -> Bool {
        return isWallpaperEnabled() && hasCustomWallpaper()
    }

    public static func wallpaperImage() -> UIImage? {
        guard let data = try? Data(contentsOf: wallpaperURL()) else {
            return nil
        }
        return UIImage(data: data)
    }

    public static func wallpaperTone() -> CGFloat {
        return CGFloat(UserDefaults.standard.double(forKey: wallpaperToneKey))
    }

    public static func isWallpaperBlur() -> Bool {
        return UserDefaults.standard.bool(forKey: wallpaperBlurKey)
    }

    public static func setWallpaperBlur(_ blur: Bool) {
        UserDefaults.standard.set(blur, forKey: wallpaperBlurKey)
        UserDefaults.standard.set(UserDefaults.standard.integer(forKey: wallpaperRevisionKey) + 1, forKey: wallpaperRevisionKey)
    }

    public static func isWallpaperMotion() -> Bool {
        return UserDefaults.standard.bool(forKey: wallpaperMotionKey)
    }

    public static func saveWallpaper(_ image: UIImage, blur: Bool, motion: Bool, tone: CGFloat) -> Bool {
        let maxSide = max(image.size.width, image.size.height)
        let rendered: UIImage
        if maxSide > 1920 {
            let scale = 1920 / maxSide
            let size = CGSize(width: max(1, image.size.width * scale), height: max(1, image.size.height * scale))
            let renderer = UIGraphicsImageRenderer(size: size)
            rendered = renderer.image { _ in
                image.draw(in: CGRect(origin: .zero, size: size))
            }
        } else {
            rendered = image
        }
        guard let data = rendered.jpegData(compressionQuality: 0.9) else {
            return false
        }
        do {
            try data.write(to: wallpaperURL(), options: .atomic)
        } catch {
            return false
        }
        UserDefaults.standard.set(true, forKey: wallpaperEnabledKey)
        UserDefaults.standard.set(blur, forKey: wallpaperBlurKey)
        UserDefaults.standard.set(motion, forKey: wallpaperMotionKey)
        UserDefaults.standard.set(Double(tone), forKey: wallpaperToneKey)
        UserDefaults.standard.set(UserDefaults.standard.integer(forKey: wallpaperRevisionKey) + 1, forKey: wallpaperRevisionKey)
        return true
    }
}
