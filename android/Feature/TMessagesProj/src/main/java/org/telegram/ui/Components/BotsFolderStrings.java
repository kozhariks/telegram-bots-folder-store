package org.telegram.ui.Components;

import org.telegram.messenger.LocaleController;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Strings added by the Mini App home screen.
 * Follows the Telegram language.
 */
public final class BotsFolderStrings {

    private BotsFolderStrings() {
    }

    public static String languageTag() {
        try {
            Locale locale = LocaleController.getInstance().getCurrentLocale();
            if (locale != null) {
                String tag = locale.toLanguageTag();
                if (tag != null && !tag.isEmpty() && !"und".equalsIgnoreCase(tag)) {
                    return tag;
                }
                if (locale.getLanguage() != null) {
                    return locale.getLanguage();
                }
            }
        } catch (Throwable ignored) {
        }
        return "en";
    }

    public static String normalizedLanguage(String raw) {
        if (raw == null) {
            return "en";
        }
        String code = raw.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        if (code.startsWith("zh-hant") || code.startsWith("zh-tw") || code.startsWith("zh-hk") || code.startsWith("zh-mo")) {
            return "zh-hant";
        }
        if (code.startsWith("zh")) {
            return "zh-hans";
        }
        if (code.startsWith("pt")) {
            return "pt";
        }
        if (code.startsWith("nb") || "no".equals(code) || code.startsWith("no-")) {
            return "nb";
        }
        if ("in".equals(code) || code.startsWith("id")) {
            return "id";
        }
        if ("tl".equals(code) || code.startsWith("fil")) {
            return "fil";
        }
        if (code.startsWith("iw") || code.startsWith("he")) {
            return "he";
        }
        int dash = code.indexOf('-');
        if (dash > 0) {
            return code.substring(0, dash);
        }
        return code.isEmpty() ? "en" : code;
    }

    public static boolean russian() {
        return "ru".equals(normalizedLanguage(languageTag()));
    }

    public static String t(String english, String russian) {
        String code = normalizedLanguage(languageTag());
        if ("ru".equals(code)) {
            return russian;
        }
        String translated = BotsFolderTranslations.lookup(english, code);
        return translated != null ? translated : english;
    }

    public static boolean isBuiltInGroupTitle(String id, String title) {
        if (id == null || title == null) {
            return false;
        }
        if (title.equalsIgnoreCase(id) || title.equalsIgnoreCase(groupTitle(id))) {
            return true;
        }
        String russian;
        if ("shopping".equals(id)) russian = "Покупки";
        else if ("games".equals(id)) russian = "Игры";
        else if ("finance".equals(id)) russian = "Финансы";
        else if ("services".equals(id)) russian = "Сервисы";
        else if ("media".equals(id)) russian = "Медиа";
        else if ("utilities".equals(id)) russian = "Утилиты";
        else if ("other".equals(id)) russian = "Другое";
        else if ("new".equals(id)) russian = "Новые";
        else russian = "Папка";
        if (title.equalsIgnoreCase(russian)) {
            return true;
        }
        ArrayList<String> titles = BotsFolderTranslations.groupTitles(id);
        for (int i = 0; i < titles.size(); i++) {
            if (title.equalsIgnoreCase(titles.get(i))) {
                return true;
            }
        }
        return false;
    }

    public static String settings() {
        return t("Settings", "Настройки");
    }

    public static String wallpaper() {
        return t("Wallpaper", "Обои");
    }

    public static String effects() {
        return t("Effects", "Эффекты");
    }

    public static String wallpaperBlurToggle() {
        return t("Wallpaper blur", "Размытие обоев");
    }

    public static String openApp() {
        return t("Open", "Открыть");
    }

    public static String openChat() {
        return t("Open chat", "Открыть чат");
    }

    public static String chatList() {
        return t("Chats", "Чаты");
    }

    public static String homeDesktop() {
        return t("Home", "Рабочий стол");
    }

    public static String done() {
        return t("Done", "Готово");
    }

    public static String searchApps() {
        return t("Search apps", "Поиск приложений");
    }

    public static String dockHint() {
        return t("Drag an app to the bottom bar", "Перетащите приложение в нижнюю панель");
    }

    public static String myApps() {
        return t("My apps", "Мои приложения");
    }

    public static String inStore() {
        return t("In the store", "В магазине");
    }

    public static String typeAppName() {
        return t("Enter an app name", "Введите название приложения");
    }

    public static String nothingFound() {
        return t("Nothing found", "Ничего не найдено");
    }

    public static String emptyHome() {
        return t("No apps yet\nOpen a Mini App once — it will appear here", "Пока нет приложений\nОткройте Mini App один раз — оно появится здесь");
    }

    public static String emptyGroup() {
        return t("This group has no apps yet", "В этой группе пока нет приложений");
    }

    public static String deleteAndBlock() {
        return t("Delete and Block", "Удалить и заблокировать");
    }

    public static String cancel() {
        return t("Cancel", "Отмена");
    }

    public static String deleteFolder() {
        return t("Delete Folder", "Удалить папку");
    }

    public static String editGroup() {
        return t("Edit Group", "Изменить группу");
    }

    public static String size() {
        return t("Size", "Размер");
    }

    public static String form() {
        return t("Shape", "Форма");
    }

    public static String sizeRegular() {
        return t("Regular", "Обычный");
    }

    public static String sizeLarge() {
        return t("Large", "Увеличенный");
    }

    public static String formSquare() {
        return t("Square", "Квадрат");
    }

    public static String formPlate() {
        return t("Plate", "Плашка");
    }

    public static String folder() {
        return t("Folder", "Папка");
    }

    public static String other() {
        return t("Other", "Другое");
    }

    public static String homeScreen() {
        return t("Mini App home screen", "Главный экран Mini App");
    }

    public static String homeScreenInfo() {
        return t("Show bots folder as a home screen. New Mini Apps land in New. Open one and it moves to its group. Inside a group: unread, then recently opened.", "Показывать папку ботов как главный экран. Новые Mini App попадают в «Новые». После открытия приложение переходит в свою группу. В группе: сначала непрочитанные, затем недавно открытые.");
    }

    public static String homeScreenOn() {
        return t("Mini App home screen: On", "Главный экран Mini App: вкл.");
    }

    public static String homeScreenOff() {
        return t("Mini App home screen: Off", "Главный экран Mini App: выкл.");
    }

    public static String iphoneGroups() {
        return t("iPhone-style groups", "Группы как на iPhone");
    }

    public static String iphoneGroupsInfo() {
        return t("Open a group by expanding it from its icon.", "Открывать группу, раскрывая её из иконки.");
    }

    public static String folderWallpaper() {
        return t("Folder wallpaper", "Обои папок");
    }

    public static String folderWallpaperInfo() {
        return t("Your own wallpaper behind the folder list and the Mini App home screen, separate from the chat background.", "Свои обои за списком папок и рабочим столом Mini App, отдельно от фона чата.");
    }

    public static String folderWallpaperBlur() {
        return t("Folder wallpaper blur", "Размытие обоев папок");
    }

    public static String folderWallpaperBlurInfo() {
        return t("Same as chat wallpaper: blur and motion are chosen when the background is set.", "Как у обоев чата: размытие и движение выбираются при установке фона.");
    }

    public static String chooseFolderWallpaper() {
        return t("Choose folder wallpaper", "Выбрать обои папок");
    }

    public static String blurAndMotion() {
        return t("Blur and motion", "Размытие и движение");
    }

    public static String blur() {
        return t("Blur", "Размытие");
    }

    public static String motion() {
        return t("Motion", "Движение");
    }

    public static String lighterOrDarker() {
        return t("Lighter or darker", "Светлее или темнее");
    }

    public static String groupTitle(String id) {
        if ("shopping".equals(id)) {
            return t("Shopping", "Покупки");
        }
        if ("games".equals(id)) {
            return t("Games", "Игры");
        }
        if ("finance".equals(id)) {
            return t("Finance", "Финансы");
        }
        if ("services".equals(id)) {
            return t("Services", "Сервисы");
        }
        if ("media".equals(id)) {
            return t("Media", "Медиа");
        }
        if ("utilities".equals(id)) {
            return t("Utilities", "Утилиты");
        }
        if ("other".equals(id)) {
            return other();
        }
        if ("new".equals(id)) {
            return newApps();
        }
        return folder();
    }

    public static String newApps() {
        return t("New", "Новые");
    }

    public static String newAppsHint() {
        return t("Open an app and it moves to its group", "Откройте приложение — оно перейдёт в свою группу");
    }
}
