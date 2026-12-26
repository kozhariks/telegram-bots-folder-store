import Foundation

/// Strings added by the Mini App home screen. Follows the Telegram language.
public enum BotsFolderStrings {
    public static var languageCode: String = Locale.preferredLanguages.first ?? "en"

    public static var russian: Bool {
        return normalizedLanguage(languageCode) == "ru"
    }

    public static func update(languageCode: String) {
        let trimmed = languageCode.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty {
            self.languageCode = trimmed
        }
    }

    public static func normalizedLanguage(_ raw: String) -> String {
        let code = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased().replacingOccurrences(of: "_", with: "-")
        if code.hasPrefix("zh-hant") || code.hasPrefix("zh-tw") || code.hasPrefix("zh-hk") || code.hasPrefix("zh-mo") {
            return "zh-hant"
        }
        if code.hasPrefix("zh") {
            return "zh-hans"
        }
        if code.hasPrefix("pt") {
            return "pt"
        }
        if code.hasPrefix("nb") || code == "no" || code.hasPrefix("no-") {
            return "nb"
        }
        if code == "in" || code.hasPrefix("id") {
            return "id"
        }
        if code == "tl" || code.hasPrefix("fil") {
            return "fil"
        }
        if code.hasPrefix("iw") || code.hasPrefix("he") {
            return "he"
        }
        if let dash = code.firstIndex(of: "-") {
            return String(code[..<dash])
        }
        return code.isEmpty ? "en" : code
    }

    public static func t(_ english: String, _ russian: String) -> String {
        let code = normalizedLanguage(languageCode)
        if code == "ru" {
            return russian
        }
        if let translated = BotsFolderTranslations.lookup(english, language: code) {
            return translated
        }
        return english
    }

    public static func isBuiltInGroupTitle(_ id: String, _ title: String) -> Bool {
        if title.caseInsensitiveCompare(id) == .orderedSame {
            return true
        }
        if title.caseInsensitiveCompare(groupTitle(id)) == .orderedSame {
            return true
        }
        let russian: String
        switch id {
        case "shopping": russian = "Покупки"
        case "games": russian = "Игры"
        case "finance": russian = "Финансы"
        case "services": russian = "Сервисы"
        case "media": russian = "Медиа"
        case "utilities": russian = "Утилиты"
        case "other": russian = "Другое"
        case "new": russian = "Новые"
        default: russian = "Папка"
        }
        if title.caseInsensitiveCompare(russian) == .orderedSame {
            return true
        }
        return BotsFolderTranslations.groupTitles(for: id).contains { $0.caseInsensitiveCompare(title) == .orderedSame }
    }

    public static var settings: String { t("Settings", "Настройки") }
    public static var done: String { t("Done", "Готово") }
    public static var wallpaper: String { t("Wallpaper", "Обои") }
    public static var effects: String { t("Effects", "Эффекты") }
    public static var wallpaperBlurToggle: String { t("Wallpaper blur", "Размытие обоев") }
    public static var openApp: String { t("Open", "Открыть") }
    public static var openChat: String { t("Open chat", "Открыть чат") }
    public static var chatList: String { t("Chats", "Чаты") }
    public static var homeDesktop: String { t("Home", "Рабочий стол") }
    public static var search: String { t("Search", "Поиск") }
    public static var searchApps: String { t("Search apps", "Поиск приложений") }
    public static var dockHint: String { t("Drag an app to the bottom bar", "Перетащите приложение в нижнюю панель") }
    public static var myApps: String { t("My apps", "Мои приложения") }
    public static var inStore: String { t("In the store", "В магазине") }
    public static var typeAppName: String { t("Enter an app name", "Введите название приложения") }
    public static var nothingFound: String { t("Nothing found", "Ничего не найдено") }
    public static var emptyHome: String { t("No apps yet\nOpen a Mini App once — it will appear here", "Пока нет приложений\nОткройте Mini App один раз — оно появится здесь") }
    public static var emptyGroup: String { t("This group has no apps yet", "В этой группе пока нет приложений") }
    public static var deleteAndBlock: String { t("Delete and Block", "Удалить и заблокировать") }
    public static var cancel: String { t("Cancel", "Отмена") }
    public static var deleteFolder: String { t("Delete Folder", "Удалить папку") }
    public static var editGroup: String { t("Edit Group", "Изменить группу") }
    public static var size: String { t("Size", "Размер") }
    public static var form: String { t("Shape", "Форма") }
    public static var sizeRegular: String { t("Regular", "Обычный") }
    public static var sizeLarge: String { t("Large", "Увеличенный") }
    public static var formSquare: String { t("Square", "Квадрат") }
    public static var formPlate: String { t("Plate", "Плашка") }
    public static var folder: String { t("Folder", "Папка") }
    public static var other: String { t("Other", "Другое") }

    public static var homeScreen: String { t("Mini App home screen", "Главный экран Mini App") }
    public static var homeScreenInfo: String { t("Show bots folder as a home screen. New Mini Apps land in New. Open one and it moves to its group. Inside a group: unread, then recently opened.", "Показывать папку ботов как главный экран. Новые Mini App попадают в «Новые». После открытия приложение переходит в свою группу. В группе: сначала непрочитанные, затем недавно открытые.") }
    public static var iphoneGroups: String { t("iPhone-style groups", "Группы как на iPhone") }
    public static var iphoneGroupsInfo: String { t("Open a group by expanding it from its icon. Turn off to open the group without that motion.", "Открывать группу, раскрывая её из иконки. Выключите, чтобы открывать группу без этой анимации.") }
    public static var folderWallpaper: String { t("Folder wallpaper", "Обои папок") }
    public static var folderWallpaperInfo: String { t("Your own wallpaper behind the folder list and the Mini App home screen, separate from the chat background.", "Свои обои за списком папок и рабочим столом Mini App, отдельно от фона чата.") }
    public static var folderWallpaperBlur: String { t("Folder wallpaper blur", "Размытие обоев папок") }
    public static var folderWallpaperBlurInfo: String { t("Same as chat wallpaper: blur and motion are chosen when the background is set.", "Как у обоев чата: размытие и движение выбираются при установке фона.") }
    public static var chooseFolderWallpaper: String { t("Choose folder wallpaper", "Выбрать обои папок") }
    public static var blurAndMotion: String { t("Blur and motion", "Размытие и движение") }
    public static var blur: String { t("Blur", "Размытие") }
    public static var motion: String { t("Motion", "Движение") }
    public static var lighterOrDarker: String { t("Lighter or darker", "Светлее или темнее") }
    public static var setWallpaper: String { t("Set Wallpaper", "Установить обои") }

    public static func groupTitle(_ id: String) -> String {
        switch id {
        case "shopping": return t("Shopping", "Покупки")
        case "games": return t("Games", "Игры")
        case "finance": return t("Finance", "Финансы")
        case "services": return t("Services", "Сервисы")
        case "media": return t("Media", "Медиа")
        case "utilities": return t("Utilities", "Утилиты")
        case "other": return other
        case "new": return newApps
        default: return folder
        }
    }

    public static var newApps: String { t("New", "Новые") }
    public static var newAppsHint: String { t("Open an app and it moves to its group", "Откройте приложение — оно перейдёт в свою группу") }
}
