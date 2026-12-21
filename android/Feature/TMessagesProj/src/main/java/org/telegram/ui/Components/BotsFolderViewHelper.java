package org.telegram.ui.Components;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessagesController;

import java.util.Locale;

/**
 * Helpers for List / Store display mode inside a Bots chat folder.
 */
public final class BotsFolderViewHelper {

    public static final String PREFS = "bots_folder_view";
    public static final String KEY_STORE_MODE = "store_mode";
    public static final String KEY_IPHONE_FOLDERS = "iphone_folders";
    public static final String KEY_HOME_WALLPAPER = "home_wallpaper";
    public static final String KEY_HOME_WALLPAPER_BLUR = "home_wallpaper_blur";

    private BotsFolderViewHelper() {
    }

    public static boolean isStoreMode() {
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_STORE_MODE, true);
    }

    public static void setStoreMode(boolean storeMode) {
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_STORE_MODE, storeMode).apply();
    }

    public static void toggleStoreMode() {
        setStoreMode(!isStoreMode());
    }

    public static boolean isIphoneFolders() {
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_IPHONE_FOLDERS, true);
    }

    public static void toggleIphoneFolders() {
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_IPHONE_FOLDERS, !isIphoneFolders()).apply();
    }

    public static boolean isHomeWallpaper() {
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_HOME_WALLPAPER, true);
    }

    public static void toggleHomeWallpaper() {
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_HOME_WALLPAPER, !isHomeWallpaper()).apply();
    }

    public static boolean isHomeWallpaperBlur() {
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_HOME_WALLPAPER_BLUR, false);
    }

    public static void toggleHomeWallpaperBlur() {
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_HOME_WALLPAPER_BLUR, !isHomeWallpaperBlur()).apply();
    }

    /**
     * True when the folder is a pure "Bots" type filter (chat types include only bots).
     */
    public static boolean isBotsOnlyFilter(MessagesController.DialogFilter filter) {
        if (filter == null || filter.isDefault()) {
            return false;
        }
        final int chatFlags = filter.flags & MessagesController.DIALOG_FILTER_FLAG_ALL_CHATS;
        if (chatFlags == MessagesController.DIALOG_FILTER_FLAG_BOTS) {
            return true;
        }
        // A folder the user named Bots still opens as the home screen when Telegram
        // stored the chats as an explicit list instead of the Bots category flag.
        if (chatFlags == 0 && filter.name != null) {
            String name = filter.name.trim().toLowerCase(Locale.US);
            return name.equals("bots") || name.equals("bot") || name.equals("боты") || name.equals("бот") || name.contains("mini app");
        }
        return false;
    }
}
