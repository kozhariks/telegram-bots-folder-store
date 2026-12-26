package org.telegram.ui.Components;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Build;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.ui.ActionBar.Theme;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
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
    public static final String KEY_HOME_WALLPAPER_MOTION = "home_wallpaper_motion";
    public static final String KEY_HOME_WALLPAPER_SLUG = "home_wallpaper_slug";
    public static final String KEY_HOME_WALLPAPER_TONE = "home_wallpaper_tone";
    public static final String KEY_HOME_WALLPAPER_REV = "home_wallpaper_rev";

    private static boolean pickingFolderWallpaper;
    private static boolean prefersChatList;

    private static Bitmap cachedWallpaper;
    private static int cachedWallpaperRev = -1;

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

    public static boolean prefersChatList() {
        return prefersChatList;
    }

    public static void setPrefersChatList(boolean prefers) {
        prefersChatList = prefers;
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

    public static boolean isHomeWallpaperMotion() {
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_HOME_WALLPAPER_MOTION, false);
    }

    public static void beginFolderWallpaperPick() {
        pickingFolderWallpaper = true;
    }

    public static boolean isPickingFolderWallpaper() {
        return pickingFolderWallpaper;
    }

    public static void cancelFolderWallpaperPick() {
        pickingFolderWallpaper = false;
    }

    public static String getHomeWallpaperSlug() {
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getString(KEY_HOME_WALLPAPER_SLUG, "");
    }

    public static float getHomeWallpaperTone() {
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getFloat(KEY_HOME_WALLPAPER_TONE, 0f);
    }

    public static void setHomeWallpaperTone(float tone) {
        if (tone < -1f) {
            tone = -1f;
        } else if (tone > 1f) {
            tone = 1f;
        }
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putFloat(KEY_HOME_WALLPAPER_TONE, tone).apply();
    }

    public static boolean saveHomeWallpaperBitmap(Bitmap bitmap, boolean blur, boolean motion) {
        return saveHomeWallpaperBitmap(bitmap, blur, motion, getHomeWallpaperSlug());
    }

    public static boolean saveHomeWallpaperBitmap(Bitmap bitmap, boolean blur, boolean motion, String slug) {
        if (bitmap == null || bitmap.isRecycled()) {
            return false;
        }
        FileOutputStream output = null;
        try {
            int maxSide = Math.max(bitmap.getWidth(), bitmap.getHeight());
            Bitmap stored = bitmap;
            if (maxSide > 1920) {
                float scale = 1920f / maxSide;
                stored = Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(bitmap.getWidth() * scale)), Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
            }
            output = new FileOutputStream(wallpaperFile());
            stored.compress(Bitmap.CompressFormat.JPEG, 90, output);
            if (stored != bitmap) {
                stored.recycle();
            }
            output.flush();
            SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            prefs.edit()
                    .putBoolean(KEY_HOME_WALLPAPER, true)
                    .putBoolean(KEY_HOME_WALLPAPER_BLUR, blur)
                    .putBoolean(KEY_HOME_WALLPAPER_MOTION, motion)
                    .putString(KEY_HOME_WALLPAPER_SLUG, slug == null ? "" : slug)
                    .putInt(KEY_HOME_WALLPAPER_REV, prefs.getInt(KEY_HOME_WALLPAPER_REV, 0) + 1)
                    .apply();
            cachedWallpaper = null;
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        } finally {
            try {
                if (output != null) {
                    output.close();
                }
            } catch (Exception ignored) {
            }
        }
    }

    public static File wallpaperFile() {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "bots_folder_wallpaper.jpg");
    }

    public static boolean hasCustomWallpaper() {
        File file = wallpaperFile();
        return file.exists() && file.length() > 0;
    }

    public static boolean isHomeWallpaperActive() {
        return isHomeWallpaper() && hasCustomWallpaper();
    }

    public static void drawToneOverlay(Canvas canvas) {
        drawToneOverlay(canvas, getHomeWallpaperTone());
    }

    public static void drawToneOverlay(Canvas canvas, float tone) {
        if (canvas == null) {
            return;
        }
        if (tone > 0.01f) {
            canvas.drawColor(((int) (tone * 120) << 24));
        } else if (tone < -0.01f) {
            canvas.drawColor(0x00FFFFFF | ((int) (-tone * 110) << 24));
        }
    }

    public static Bitmap loadHomeWallpaperBitmap() {
        SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int rev = prefs.getInt(KEY_HOME_WALLPAPER_REV, 0);
        if (cachedWallpaper != null && !cachedWallpaper.isRecycled() && cachedWallpaperRev == rev) {
            return cachedWallpaper;
        }
        File file = wallpaperFile();
        if (!file.exists()) {
            cachedWallpaper = null;
            cachedWallpaperRev = rev;
            return null;
        }
        cachedWallpaper = BitmapFactory.decodeFile(file.getAbsolutePath());
        cachedWallpaperRev = rev;
        return cachedWallpaper;
    }

    public static boolean saveHomeWallpaper(Context context, Uri uri) {
        if (context == null || uri == null) {
            return false;
        }
        InputStream input = null;
        FileOutputStream output = null;
        try {
            input = context.getContentResolver().openInputStream(uri);
            Bitmap bitmap = BitmapFactory.decodeStream(input);
            if (bitmap == null) {
                return false;
            }
            int maxSide = Math.max(bitmap.getWidth(), bitmap.getHeight());
            if (maxSide > 1920) {
                float scale = 1920f / maxSide;
                Bitmap scaled = Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(bitmap.getWidth() * scale)), Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
                if (scaled != bitmap) {
                    bitmap.recycle();
                    bitmap = scaled;
                }
            }
            output = new FileOutputStream(wallpaperFile());
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output);
            output.flush();
            SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            prefs.edit()
                    .putBoolean(KEY_HOME_WALLPAPER, true)
                    .putInt(KEY_HOME_WALLPAPER_REV, prefs.getInt(KEY_HOME_WALLPAPER_REV, 0) + 1)
                    .apply();
            cachedWallpaper = null;
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        } finally {
            try {
                if (input != null) {
                    input.close();
                }
            } catch (Exception ignored) {
            }
            try {
                if (output != null) {
                    output.close();
                }
            } catch (Exception ignored) {
            }
        }
    }

    public static void applyWallpaperBlur(View view) {
        if (view == null || Build.VERSION.SDK_INT < 31) {
            return;
        }
        if (isHomeWallpaper() && isHomeWallpaperBlur() && hasCustomWallpaper()) {
            view.setRenderEffect(RenderEffect.createBlurEffect(AndroidUtilities.dp(18), AndroidUtilities.dp(18), Shader.TileMode.CLAMP));
        } else {
            view.setRenderEffect(null);
        }
    }

    /** Wallpaper chosen for chat folders, independent of the in-chat background. */
    public static class FolderWallpaperView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Rect src = new Rect();
        private final RectF dst = new RectF();
        private float shownTone = Float.NaN;

        public FolderWallpaperView(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (isHomeWallpaperMotion()) {
                postInvalidateOnAnimation();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (!isHomeWallpaper()) {
                return;
            }
            Bitmap bitmap = loadHomeWallpaperBitmap();
            if (bitmap == null || bitmap.isRecycled() || getWidth() == 0 || getHeight() == 0) {
                canvas.drawColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                return;
            }
            float viewRatio = getWidth() / (float) getHeight();
            float imageRatio = bitmap.getWidth() / (float) bitmap.getHeight();
            if (imageRatio > viewRatio) {
                int width = Math.round(bitmap.getHeight() * viewRatio);
                int left = (bitmap.getWidth() - width) / 2;
                src.set(left, 0, left + width, bitmap.getHeight());
            } else {
                int height = Math.round(bitmap.getWidth() / viewRatio);
                int top = (bitmap.getHeight() - height) / 2;
                src.set(0, top, bitmap.getWidth(), top + height);
            }
            dst.set(0, 0, getWidth(), getHeight());
            if (isHomeWallpaperMotion()) {
                float t = (android.os.SystemClock.uptimeMillis() % 18000L) / 18000f;
                float dx = (float) Math.sin(t * Math.PI * 2) * AndroidUtilities.dp(6);
                float dy = (float) Math.cos(t * Math.PI * 2) * AndroidUtilities.dp(4);
                canvas.save();
                canvas.translate(dx, dy);
                canvas.scale(1.03f, 1.03f, getWidth() / 2f, getHeight() / 2f);
                canvas.drawBitmap(bitmap, src, dst, paint);
                canvas.restore();
                postInvalidateOnAnimation();
            } else {
                canvas.drawBitmap(bitmap, src, dst, paint);
            }
            float targetTone = getHomeWallpaperTone();
            if (Float.isNaN(shownTone)) {
                shownTone = targetTone;
            } else if (Math.abs(targetTone - shownTone) > 0.004f) {
                shownTone += (targetTone - shownTone) * 0.16f;
                postInvalidateOnAnimation();
            } else {
                shownTone = targetTone;
            }
            drawToneOverlay(canvas, shownTone);
        }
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
