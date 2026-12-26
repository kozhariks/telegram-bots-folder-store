package org.telegram.ui.Components;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;

/**
 * Home-screen style grid of Mini Apps for a Bots folder.
 * Tap opens the Mini App. Long-press drags an icon onto another icon or folder.
 * The folder tab already names the screen, so this view has no Apps/Edit header.
 */
public class BotsFolderStoreView extends FrameLayout implements NotificationCenter.NotificationCenterDelegate {

    public interface Callback {
        /** Open Mini App (long-press). */
        void onOpenBot(TLRPC.User bot);

        /** Open bot chat (short tap). */
        void onOpenBotChat(TLRPC.User bot);

        /** Edit mode changed, so the host can hide the photo and plus buttons. */
        void onEditingChanged(boolean editing);

        /** Open chat settings from the edit-mode button. */
        void onOpenSettings();

        /** Open the folder wallpaper picker from the edit-mode bar. */
        void onOpenWallpaper();

        /** Wallpaper blur or folder style changed and the host must redraw. */
        void onHomeAppearanceChanged();
    }

    private static final int COLUMNS = 4;
    private static final int DOCK_LIMIT = 5;
    private static final int HEADER_HEIGHT_DP = 36;
    private static final int EDIT_HOLD_MS = 500;
    private static final int CELL_HEIGHT_DP = 100;

    private final Theme.ResourcesProvider resourcesProvider;
    private final int currentAccount;
    private final Callback callback;

    private final RecyclerListView gridView;
    private final GridAdapter adapter;
    private final TextView emptyView;
    private final TextView backView;
    private final TextView titleView;
    private final TextView editView;
    private final TextView doneView;
    private final TextView settingsView;
    private final TextView dockHintView;
    private final FrameLayout dockView;
    private final AppIconCell[] dockCells = new AppIconCell[DOCK_LIMIT];
    private final BotsFolderViewHelper.FolderWallpaperView wallpaperView;
    private View draggedView;
    private View overlayView;
    private View overlayPanel;
    private View overlayDim;
    private View overlaySource;
    private LinearLayout overlayRows;
    private boolean editingWhenPressStarted;
    private boolean sheetGesture;
    private boolean editHoldArmed;
    private float editHoldX;
    private float editHoldY;
    private final Runnable enterEditHold = this::finishEditHold;
    private long settleUserId;
    private float lastGridTouchX;
    private float lastGridTouchY;
    private float lastTouchX;
    private float lastTouchY;
    private boolean ghostLayoutPosted;
    private String overlayGroupId;
    private boolean overlayIconsSettled;
    private final ArrayList<TLRPC.User> overlayMembers = new ArrayList<>();
    private TLRPC.User folderDragUser;
    private boolean overlayClosing;
    private GridPlaceholderView gridPlaceholder;
    private TLRPC.User extractingUser;
    private AppIconCell extractGhost;
    private TLRPC.User homeDragUser;
    private String homeDragGroupId;
    private View homeDragSource;
    private int highlightCell = -1;
    private int originCell = -1;
    private boolean homeDragMoved;
    private float homeDragStartX;
    private float homeDragStartY;
    private LinearLayout editBar;
    private FrameLayout effectsSheet;
    private int dockInsertIndex = -1;
    private Runnable onScrollInvalidate;
    private boolean searchActive;
    private String searchQuery = "";
    private FrameLayout searchPanel;
    private LinearLayout searchResults;
    private int searchRequestId;
    private final ArrayList<TLRPC.User> storeResults = new ArrayList<>();
    private final Runnable storeSearchRunnable = this::runStoreSearch;

    private BotsFolderStoreCatalog.State state;
    private String openGroupId;
    private boolean editingLayout;
    private int chromeTopPadding;
    private int chromeBottomPadding;
    private final Runnable editMotion = this::tickEditingVisuals;
    private final GestureDetector editDetector;

    public BotsFolderStoreView(Context context, int currentAccount, Theme.ResourcesProvider resourcesProvider, Callback callback) {
        super(context);
        this.currentAccount = currentAccount;
        this.resourcesProvider = resourcesProvider;
        this.callback = callback;
        this.state = BotsFolderStoreCatalog.load(currentAccount);
        editDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public void onLongPress(MotionEvent e) {
                // Edit mode starts only after the dedicated two-second hold.
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (editingLayout && overlayView == null && effectsSheet == null && !sheetGesture && !touchOnHomeIcon(e.getX(), e.getY())) {
                    setEditing(false);
                }
                return false;
            }
        });

        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        setClickable(true);
        setFocusable(false);
        setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider));

        wallpaperView = new BotsFolderViewHelper.FolderWallpaperView(context);
        addView(wallpaperView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        emptyView = new TextView(context);
        emptyView.setText(BotsFolderStrings.emptyHome());
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        emptyView.setLineSpacing(AndroidUtilities.dp(4), 1f);
        addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 24, 0, 24, 0));

        gridView = new RecyclerListView(context, resourcesProvider);
        gridView.setClipToPadding(false);
        gridView.setClipChildren(false);
        gridView.setPadding(AndroidUtilities.dp(12), 0, AndroidUtilities.dp(12), 0);
        gridView.setLayoutManager(new HomeGridLayoutManager());
        gridView.setOverScrollMode(OVER_SCROLL_NEVER);
        gridView.setVerticalScrollBarEnabled(false);
        gridView.setSelectorType(9);
        gridView.setSelectorDrawableColor(0);
        adapter = new GridAdapter();
        gridView.setAdapter(adapter);
        gridView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (onScrollInvalidate != null) {
                    onScrollInvalidate.run();
                }
                if (gridPlaceholder != null) {
                    gridPlaceholder.invalidate();
                }
            }
        });
        gridView.setOnItemClickListener((view, position) -> {
            Entry entry = adapter.getEntry(position);
            if (entry == null || overlayView != null) {
                return;
            }
            GroupFolderCell plate = plateAt(lastTouchX, lastTouchY);
            if (plate != null) {
                int platePosition = gridView.getChildAdapterPosition(plate);
                entry = adapter.getEntry(platePosition);
                view = plate;
            } else {
                View visual = gridChildAt(lastGridTouchX, lastGridTouchY);
                if (visual != view || !touchHitsEntry(view, entry, lastTouchX, lastTouchY)) {
                    return;
                }
            }
            if (entry == null) {
                return;
            }
            if (entry.type == Entry.HOLD) {
                entry = groupForHold(entry);
                if (entry == null) {
                    return;
                }
                view = groupView(entry.groupId);
            }
            if (editingLayout) {
                if (entry.type == Entry.GROUP) {
                    openGroupOverlay(entry.groupId, view);
                }
                return;
            }
            if (entry.type == Entry.GROUP) {
                openGroupOverlay(entry.groupId, view);
                return;
            }
            if (entry.type != Entry.APP || entry.user == null) {
                return;
            }
            if (callback != null) {
                noteOpened(entry.user);
                callback.onOpenBot(entry.user);
            }
        });
        gridView.setOnItemLongClickListener((view, position) -> {
            Entry entry = adapter.getEntry(position);
            GroupFolderCell plate = plateAt(lastTouchX, lastTouchY);
            if (plate != null) {
                entry = adapter.getEntry(gridView.getChildAdapterPosition(plate));
                view = plate;
            } else if (entry == null || overlayView != null || gridChildAt(lastGridTouchX, lastGridTouchY) != view || !touchHitsEntry(view, entry, lastTouchX, lastTouchY)) {
                return entry != null && (entry.type == Entry.SPACER || entry.type == Entry.HOLD);
            }
            if (entry == null || overlayView != null) {
                return true;
            }
            if (entry.type == Entry.HOLD) {
                entry = groupForHold(entry);
                if (entry != null) {
                    View groupView = groupView(entry.groupId);
                    if (groupView != null) {
                        view = groupView;
                    }
                }
            }
            if (!editingLayout) {
                if (entry != null && entry.type == Entry.APP && entry.user != null) {
                    beginHomeDrag(entry.user, view);
                } else if (entry != null && entry.type == Entry.GROUP) {
                    beginHomeGroupDrag(entry.groupId, view);
                }
                return true;
            }
            if (entry != null && entry.type == Entry.GROUP) {
                beginHomeGroupDrag(entry.groupId, view);
                return true;
            }
            if (entry != null && entry.type == Entry.APP && entry.user != null) {
                beginHomeDrag(entry.user, view);
                return true;
            }
            return entry != null && entry.type == Entry.SPACER;
        });
        gridPlaceholder = new GridPlaceholderView(context);
        gridPlaceholder.setVisibility(GONE);
        addView(gridPlaceholder, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        addView(gridView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        backView = headerButton(context, BotsFolderStrings.t("Back", "Назад"));
        backView.setOnClickListener(v -> {
            openGroupId = null;
            updateHeader();
            adapter.rebuild();
        });
        addView(backView, LayoutHelper.createFrame(64, HEADER_HEIGHT_DP, Gravity.LEFT | Gravity.TOP, 8, 0, 0, 0));

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setGravity(Gravity.CENTER);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        addView(titleView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, HEADER_HEIGHT_DP, Gravity.TOP, 72, 0, 72, 0));

        editView = headerButton(context, BotsFolderStrings.t("Edit", "Изменить"));
        editView.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        editView.setOnClickListener(v -> toggleEdit());
        addView(editView, LayoutHelper.createFrame(64, HEADER_HEIGHT_DP, Gravity.RIGHT | Gravity.TOP, 0, 0, 8, 0));

        doneView = new TextView(context);
        doneView.setText(BotsFolderStrings.done());
        doneView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        doneView.setTypeface(AndroidUtilities.bold());
        doneView.setGravity(Gravity.CENTER);
        doneView.setTextColor(0xFFFFFFFF);
        doneView.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(6), AndroidUtilities.dp(14), AndroidUtilities.dp(6));
        GradientDrawable doneBg = new GradientDrawable();
        doneBg.setCornerRadius(AndroidUtilities.dp(16));
        doneBg.setColor(0xFF2A9DFF);
        doneView.setBackground(doneBg);
        doneView.setVisibility(GONE);
        doneView.setOnClickListener(v -> setEditing(false));
        addView(doneView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.RIGHT | Gravity.TOP, 0, 8, 12, 0));

        settingsView = new TextView(context);
        settingsView.setText(BotsFolderStrings.settings());
        settingsView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        settingsView.setTypeface(AndroidUtilities.bold());
        settingsView.setGravity(Gravity.CENTER);
        settingsView.setTextColor(0xFFFFFFFF);
        settingsView.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(6), AndroidUtilities.dp(14), AndroidUtilities.dp(6));
        GradientDrawable settingsBg = new GradientDrawable();
        settingsBg.setCornerRadius(AndroidUtilities.dp(16));
        settingsBg.setColor(0xCC1C1C1E);
        settingsView.setBackground(settingsBg);
        settingsView.setVisibility(GONE);
        settingsView.setOnClickListener(v -> {
            if (callback != null) {
                callback.onOpenSettings();
            }
        });
        addView(settingsView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.RIGHT | Gravity.TOP, 0, 4, 96, 0));

        editBar = new LinearLayout(context);
        editBar.setOrientation(LinearLayout.HORIZONTAL);
        editBar.setGravity(Gravity.CENTER);
        editBar.setVisibility(GONE);
        editBar.addView(editBarButton(context, BotsFolderStrings.wallpaper(), v -> {
            if (callback != null) {
                callback.onOpenWallpaper();
            }
        }), editBarButtonParams(true));
        editBar.addView(editBarButton(context, BotsFolderStrings.effects(), v -> showEffectsSheet()), editBarButtonParams(false));
        editBar.addView(editBarButton(context, BotsFolderStrings.settings(), v -> showHomeSettingsSheet()), editBarButtonParams(false));
        addView(editBar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 64, Gravity.BOTTOM, 16, 0, 16, 16));

        dockView = new FrameLayout(context);
        dockView.setClipChildren(false);
        dockView.setClipToPadding(false);
        dockView.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(10));
        for (int i = 0; i < DOCK_LIMIT; i++) {
            AppIconCell cell = new AppIconCell(context);
            dockCells[i] = cell;
            dockView.addView(cell, new LayoutParams(AndroidUtilities.dp(72), AndroidUtilities.dp(108)));
        }
        addView(dockView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 112, Gravity.BOTTOM, 12, 0, 12, 12));
        dockHintView = new TextView(context);
        dockHintView.setText(BotsFolderStrings.dockHint());
        dockHintView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        dockHintView.setGravity(Gravity.CENTER);
        dockHintView.setTextColor(0xEEFFFFFF);
        dockHintView.setShadowLayer(AndroidUtilities.dp(3), 0, AndroidUtilities.dp(1), 0xCC000000);
        dockHintView.setVisibility(GONE);
        addView(dockHintView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM, 16, 0, 16, 130));

        searchPanel = new FrameLayout(context);
        searchPanel.setVisibility(GONE);
        ScrollView searchScroll = new ScrollView(context);
        searchScroll.setFillViewport(true);
        searchResults = new LinearLayout(context);
        searchResults.setOrientation(LinearLayout.VERTICAL);
        searchResults.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(8), AndroidUtilities.dp(12), AndroidUtilities.dp(24));
        searchScroll.addView(searchResults, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        searchPanel.addView(searchScroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        addView(searchPanel, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        titleView.setVisibility(GONE);
        editView.setVisibility(GONE);
        backView.setVisibility(GONE);

        updateColors();
        updateHeader();
    }

    private TextView headerButton(Context context, String text) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        view.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        return view;
    }

    public void syncListPaddings(int topPadding, int bottomPadding) {
        syncListPaddings(topPadding, bottomPadding, 0);
    }

    public void syncListPaddings(int topPadding, int bottomPadding, int scrollYOffset) {
        // topPadding is the expanded header. scrollYOffset is negative while stories/search collapse,
        // so the grid starts under whatever part of the header is still visible.
        chromeTopPadding = Math.max(0, topPadding + scrollYOffset);
        chromeBottomPadding = Math.max(0, bottomPadding);
        int left = AndroidUtilities.dp(12);
        int right = AndroidUtilities.dp(12);
        int gridTop = chromeTopPadding + AndroidUtilities.dp(8);
        int dockBottom = chromeBottomPadding + AndroidUtilities.dp(12);
        int gridBottom = dockBottom + AndroidUtilities.dp(editingLayout ? 148 : 124);
        if (dockView.getLayoutParams() instanceof LayoutParams) {
            LayoutParams dockLp = (LayoutParams) dockView.getLayoutParams();
            if (dockLp.bottomMargin != dockBottom || dockLp.leftMargin != left || dockLp.rightMargin != right) {
                dockLp.bottomMargin = dockBottom;
                dockLp.leftMargin = left;
                dockLp.rightMargin = right;
                dockView.setLayoutParams(dockLp);
            }
        }
        if (dockHintView != null && dockHintView.getLayoutParams() instanceof LayoutParams) {
            LayoutParams hintLp = (LayoutParams) dockHintView.getLayoutParams();
            int hintBottom = dockBottom + AndroidUtilities.dp(118);
            if (hintLp.bottomMargin != hintBottom) {
                hintLp.bottomMargin = hintBottom;
                dockHintView.setLayoutParams(hintLp);
            }
        }
        if (gridView.getPaddingTop() != gridTop
                || gridView.getPaddingBottom() != gridBottom
                || gridView.getPaddingLeft() != left
                || gridView.getPaddingRight() != right) {
            gridView.setPadding(left, gridTop, right, gridBottom);
        }
        placeHeader(backView, Gravity.LEFT | Gravity.TOP, 8, 0);
        placeHeader(editView, Gravity.RIGHT | Gravity.TOP, 0, 8);
        if (doneView != null && doneView.getLayoutParams() instanceof LayoutParams) {
            LayoutParams doneLp = (LayoutParams) doneView.getLayoutParams();
            int doneTop = Math.max(AndroidUtilities.dp(8), chromeTopPadding - AndroidUtilities.dp(40));
            if (doneLp.topMargin != doneTop) {
                doneLp.topMargin = doneTop;
                doneLp.gravity = Gravity.RIGHT | Gravity.TOP;
                doneView.setLayoutParams(doneLp);
            }
        }
        if (titleView.getLayoutParams() instanceof LayoutParams) {
            LayoutParams lp = (LayoutParams) titleView.getLayoutParams();
            if (lp.topMargin != chromeTopPadding) {
                lp.topMargin = chromeTopPadding;
                titleView.setLayoutParams(lp);
            }
        }
        if (emptyView.getLayoutParams() instanceof LayoutParams) {
            LayoutParams lp = (LayoutParams) emptyView.getLayoutParams();
            if (lp.topMargin != 0) {
                lp.topMargin = 0;
                emptyView.setLayoutParams(lp);
            }
        }
        if (searchResults != null) {
            int searchTop = chromeTopPadding + AndroidUtilities.dp(8);
            if (searchResults.getPaddingTop() != searchTop) {
                searchResults.setPadding(AndroidUtilities.dp(12), searchTop, AndroidUtilities.dp(12), AndroidUtilities.dp(24));
            }
        }
    }

    private void placeHeader(TextView view, int gravity, int left, int right) {
        if (!(view.getLayoutParams() instanceof LayoutParams)) {
            return;
        }
        LayoutParams lp = (LayoutParams) view.getLayoutParams();
        if (lp.topMargin != chromeTopPadding) {
            lp.topMargin = chromeTopPadding;
            lp.gravity = gravity;
            view.setLayoutParams(lp);
        }
    }

    public void setOnScrollInvalidate(Runnable runnable) {
        onScrollInvalidate = runnable;
    }

    public RecyclerListView getGridView() {
        return gridView;
    }

    public Float computeVisiblePartAfterScroll() {
        if (getVisibility() != View.VISIBLE || gridView.getVisibility() != View.VISIBLE || adapter.getItemCount() == 0) {
            return null;
        }
        RecyclerView.ViewHolder holder = gridView.findViewHolderForAdapterPosition(0);
        if (holder == null || holder.itemView == null) {
            return null;
        }
        return gridView.getPaddingTop() - holder.itemView.getY();
    }

    public void syncScrollToOffset(int scrollYOffset) {
        if (!(gridView.getLayoutManager() instanceof HomeGridLayoutManager) || adapter.getItemCount() == 0) {
            return;
        }
        ((HomeGridLayoutManager) gridView.getLayoutManager()).scrollToOffset(-scrollYOffset);
    }

    private void applyHomeLabel(TextView view) {
        if (BotsFolderViewHelper.isHomeWallpaperActive()) {
            view.setTextColor(0xFFFFFFFF);
            view.setShadowLayer(AndroidUtilities.dp(3), 0, AndroidUtilities.dp(1), 0xCC000000);
        } else {
            view.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
            view.setShadowLayer(0, 0, 0, 0);
        }
    }

    public void updateColors() {
        setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider));
        gridView.setBackgroundColor(0);
        emptyView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
        int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, resourcesProvider);
        int title = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        backView.setTextColor(accent);
        editView.setTextColor(accent);
        titleView.setTextColor(title);
        GradientDrawable dockFill = new GradientDrawable();
        dockFill.setCornerRadius(AndroidUtilities.dp(28));
        int dockText = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        boolean dockDark = Color.red(dockText) + Color.green(dockText) + Color.blue(dockText) > 380;
        dockFill.setColor(dockDark ? 0xF21C1C1E : 0xF2F2F2F4);
        dockView.setBackground(dockFill);
        dockView.setVisibility(openGroupId == null ? VISIBLE : GONE);
        applyWallpaper();
        for (int i = 0; i < gridView.getChildCount(); i++) {
            View child = gridView.getChildAt(i);
            if (child instanceof AppIconCell) {
                ((AppIconCell) child).applyTheme();
            } else if (child instanceof GroupFolderCell) {
                ((GroupFolderCell) child).applyTheme();
            } else if (child instanceof SectionHeaderCell) {
                ((SectionHeaderCell) child).applyTheme();
            }
        }
        invalidate();
    }

    public void onShown(int scrollYOffset) {
        state = BotsFolderStoreCatalog.load(currentAccount);
        applyWallpaper();
        updateColors();
        adapter.reload();
        updateEmptyVisibility();
        updateHeader();
        layoutDock();
        if (searchActive) {
            renderSearchResults();
        }
        syncScrollToOffset(scrollYOffset);
    }

    public void refreshUnreadBadges() {
        if (getVisibility() != View.VISIBLE || adapter.getItemCount() == 0) {
            return;
        }
        adapter.rebuild();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.updateInterfaces);
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.dialogsNeedReload);
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.dialogsUnreadCounterChanged);
        NotificationCenter.getInstance(currentAccount).addObserver(this, NotificationCenter.openedChatChanged);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.updateInterfaces);
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.dialogsNeedReload);
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.dialogsUnreadCounterChanged);
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.openedChatChanged);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.dialogsNeedReload) {
            if (getVisibility() == View.VISIBLE) {
                adapter.reload();
                updateEmptyVisibility();
                updateHeader();
                if (searchActive) {
                    renderSearchResults();
                }
            }
            return;
        }
        if (id == NotificationCenter.updateInterfaces) {
            int mask = args != null && args.length > 0 && args[0] instanceof Integer ? (Integer) args[0] : ~0;
            final int unreadMask = MessagesController.UPDATE_MASK_READ_DIALOG_MESSAGE
                    | MessagesController.UPDATE_MASK_NEW_MESSAGE
                    | MessagesController.UPDATE_MASK_SELECT_DIALOG;
            if ((mask & unreadMask) != 0) {
                refreshUnreadBadges();
            }
            return;
        }
        if (id == NotificationCenter.dialogsUnreadCounterChanged
                || id == NotificationCenter.openedChatChanged) {
            refreshUnreadBadges();
        }
    }

    private void layoutDock() {
        if (dockView == null) {
            return;
        }
        ArrayList<Long> dock = dockIds();
        boolean show = openGroupId == null && !searchActive && !editingLayout && (!dock.isEmpty() || homeDragUser != null || extractingUser != null);
        dockView.setVisibility(show ? VISIBLE : GONE);
        if (dockHintView != null) {
            dockHintView.setVisibility(GONE);
        }
        if (editBar != null) {
            editBar.setVisibility(editingLayout && openGroupId == null && !searchActive ? VISIBLE : GONE);
        }
        if (!show) {
            for (int i = 0; i < dockCells.length; i++) {
                if (dockCells[i] != null) {
                    dockCells[i].setEditBadge(false);
                    dockCells[i].setVisibility(GONE);
                }
            }
            return;
        }
        int width = dockView.getWidth() > 0 ? dockView.getWidth() : AndroidUtilities.displaySize.x - AndroidUtilities.dp(24);
        int inner = Math.max(1, width - dockView.getPaddingLeft() - dockView.getPaddingRight());
        int cell = Math.max(1, inner / DOCK_LIMIT);
        int gap = Math.max(0, (inner - cell * DOCK_LIMIT) / 2);
        ArrayList<Long> shown = new ArrayList<>(dock);
        boolean previewGap = dockInsertIndex >= 0 && draggingDockApp() && shown.size() < DOCK_LIMIT && !shown.contains(draggedDockUserId());
        if (previewGap) {
            int insert = Math.max(0, Math.min(dockInsertIndex, shown.size()));
            shown.add(insert, 0L);
        }
        int columns = dockColumns(shown.size());
        cell = Math.max(1, inner / columns);
        gap = Math.max(0, (inner - cell * columns) / 2);
        int slot = 0;
        for (int i = 0; i < DOCK_LIMIT; i++) {
            AppIconCell view = dockCells[i];
            if (slot < shown.size() && shown.get(slot) != 0L) {
                TLRPC.User user = adapter.userById(shown.get(slot));
                if (user == null) {
                    view.setVisibility(GONE);
                    slot++;
                    continue;
                }
                view.setVisibility(VISIBLE);
                view.setUser(user, 0);
                view.setSingleLineName();
                view.setEditBadge(editingLayout);
                final TLRPC.User bot = user;
                view.setOnClickListener(v -> {
                    if (editingLayout || overlayView != null) {
                        return;
                    }
                    if (callback != null) {
                        noteOpened(bot);
                        callback.onOpenBot(bot);
                    }
                });
                view.setOnLongClickListener(v -> {
                    if (overlayView != null) {
                        return true;
                    }
                    if (editingLayout) {
                        beginExtract(bot);
                        moveExtract(lastTouchX, lastTouchY);
                        return true;
                    }
                    beginHomeDrag(bot, v);
                    return true;
                });
                LayoutParams lp = (LayoutParams) view.getLayoutParams();
                lp.leftMargin = gap + slot * cell;
                lp.topMargin = AndroidUtilities.dp(6);
                lp.width = cell;
                lp.height = AndroidUtilities.dp(92);
                lp.gravity = Gravity.LEFT | Gravity.TOP;
                view.setLayoutParams(lp);
                slot++;
            } else if (slot < shown.size()) {
                view.setVisibility(INVISIBLE);
                slot++;
            } else {
                view.setVisibility(editingLayout ? INVISIBLE : GONE);
            }
        }
    }

    private int dockColumns(int shownCount) {
        if (shownCount <= 0) {
            return 4;
        }
        if (shownCount < 4) {
            return shownCount;
        }
        return Math.min(DOCK_LIMIT, shownCount);
    }

    private boolean draggingDockApp() {
        return homeDragUser != null || extractingUser != null;
    }

    private long draggedDockUserId() {
        if (homeDragUser != null) {
            return homeDragUser.id;
        }
        if (extractingUser != null) {
            return extractingUser.id;
        }
        return 0;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        layoutDock();
    }

    private void updateEmptyVisibility() {
        boolean empty = adapter.apps.isEmpty();
        emptyView.setVisibility(!searchActive && empty ? View.VISIBLE : View.GONE);
        gridView.setVisibility(!searchActive && !empty ? View.VISIBLE : View.GONE);
        if (searchPanel != null) {
            searchPanel.setVisibility(searchActive ? View.VISIBLE : View.GONE);
        }
        editView.setVisibility(View.GONE);
        titleView.setVisibility(View.GONE);
        backView.setVisibility(View.GONE);
    }

    private void updateHeader() {
        boolean empty = adapter.apps.isEmpty();
        titleView.setVisibility(View.GONE);
        editView.setVisibility(View.GONE);
        backView.setVisibility(View.GONE);
    }

    public void toggleEditing() {
        toggleEdit();
    }

    public void setEditing(boolean editing) {
        if (editingLayout == editing) {
            return;
        }
        editingLayout = editing;
        adapter.rebuild();
        applyEditingVisuals();
        removeCallbacks(editMotion);
        if (doneView != null) {
            doneView.setVisibility(GONE);
        }
        if (settingsView != null) {
            settingsView.setVisibility(GONE);
        }
        if (editBar != null) {
            editBar.setVisibility(editingLayout ? VISIBLE : GONE);
        }
        if (!editingLayout) {
            hideEffectsSheet();
        }
        layoutDock();
        syncListPaddings(chromeTopPadding, chromeBottomPadding);
        if (gridPlaceholder != null) {
            gridPlaceholder.setVisibility(editingLayout ? VISIBLE : GONE);
            gridPlaceholder.invalidate();
        }
        if (callback != null) {
            callback.onEditingChanged(editingLayout);
        }
    }

    public boolean isEditing() {
        return editingLayout;
    }

    private LinearLayout.LayoutParams editBarButtonParams(boolean first) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, AndroidUtilities.dp(40), 1f);
        lp.leftMargin = first ? 0 : AndroidUtilities.dp(10);
        return lp;
    }

    private TextView editBarButton(Context context, String title, View.OnClickListener listener) {
        TextView button = new TextView(context);
        button.setText(title);
        button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        button.setTypeface(AndroidUtilities.bold());
        button.setGravity(Gravity.CENTER);
        button.setTextColor(0xFFFFFFFF);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(16));
        bg.setColor(0xCC1C1C1E);
        button.setBackground(bg);
        button.setOnClickListener(listener);
        return button;
    }

    private View toggleRow(String title, boolean on, Runnable toggle) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, AndroidUtilities.dp(12), 0, AndroidUtilities.dp(4));
        TextView label = new TextView(getContext());
        label.setText(title);
        label.setTextColor(0xFFFFFFFF);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        View toggleView = new View(getContext()) {
            boolean checked = on;
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            final RectF rect = new RectF();

            @Override
            protected void onDraw(Canvas canvas) {
                float h = getHeight();
                float w = getWidth();
                rect.set(0, 0, w, h);
                paint.setColor(checked ? 0xFF2A9DFF : 0xFF5C5C5E);
                canvas.drawRoundRect(rect, h / 2f, h / 2f, paint);
                float r = h / 2f - AndroidUtilities.dp(2);
                float cx = checked ? w - h / 2f : h / 2f;
                paint.setColor(0xFFFFFFFF);
                canvas.drawCircle(cx, h / 2f, r, paint);
            }

            @Override
            public boolean performClick() {
                checked = !checked;
                invalidate();
                toggle.run();
                return super.performClick();
            }
        };
        toggleView.setClickable(true);
        row.addView(toggleView, new LinearLayout.LayoutParams(AndroidUtilities.dp(46), AndroidUtilities.dp(28)));
        row.setClickable(true);
        row.setOnClickListener(v -> toggleView.performClick());
        return row;
    }

    private void showHomeSettingsSheet() {
        hideEffectsSheet();
        effectsSheet = new FrameLayout(getContext());
        effectsSheet.setBackgroundColor(0x66000000);
        effectsSheet.setOnClickListener(v -> hideEffectsSheet());
        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(AndroidUtilities.dp(18), AndroidUtilities.dp(16), AndroidUtilities.dp(18), AndroidUtilities.dp(18));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(22));
        bg.setColor(0xF21C1C1E);
        panel.setBackground(bg);
        panel.setOnClickListener(v -> {});
        TextView title = new TextView(getContext());
        title.setText(BotsFolderStrings.settings());
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        title.setTypeface(AndroidUtilities.bold());
        title.setGravity(Gravity.CENTER);
        panel.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(toggleRow(BotsFolderStrings.iphoneGroups(), BotsFolderViewHelper.isIphoneFolders(), () -> {
            BotsFolderViewHelper.toggleIphoneFolders();
            adapter.rebuild();
            restoreEditChrome();
            if (callback != null) {
                callback.onHomeAppearanceChanged();
            }
        }), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        effectsSheet.addView(panel, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM, 16, 0, 16, 108));
        addView(effectsSheet, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    private void showAppMenu(TLRPC.User user) {
        if (user == null || activity() == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), resourcesProvider);
        builder.setTitle(UserObject.getUserName(user));
        builder.setItems(new CharSequence[]{
                BotsFolderStrings.openApp(),
                BotsFolderStrings.openChat(),
                BotsFolderStrings.deleteAndBlock()
        }, (dialog, which) -> {
            if (which == 0 && callback != null) {
                noteOpened(user);
                callback.onOpenBot(user);
            } else if (which == 1 && callback != null) {
                noteOpened(user);
                callback.onOpenBotChat(user);
            } else if (which == 2) {
                confirmDeleteApp(user);
            }
        });
        builder.setNegativeButton(BotsFolderStrings.cancel(), null);
        builder.show();
    }

    private void showEffectsSheet() {
        hideEffectsSheet();
        effectsSheet = new FrameLayout(getContext());
        effectsSheet.setBackgroundColor(0x66000000);
        effectsSheet.setOnClickListener(v -> hideEffectsSheet());
        LinearLayout panel = new LinearLayout(getContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(AndroidUtilities.dp(18), AndroidUtilities.dp(16), AndroidUtilities.dp(18), AndroidUtilities.dp(18));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(22));
        bg.setColor(0xF21C1C1E);
        panel.setBackground(bg);
        panel.setOnClickListener(v -> {});
        TextView title = new TextView(getContext());
        title.setText(BotsFolderStrings.effects());
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        title.setTypeface(AndroidUtilities.bold());
        title.setGravity(Gravity.CENTER);
        panel.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.addView(toggleRow(BotsFolderStrings.wallpaperBlurToggle(), BotsFolderViewHelper.isHomeWallpaperBlur(), () -> {
            BotsFolderViewHelper.toggleHomeWallpaperBlur();
            if (callback != null) {
                callback.onHomeAppearanceChanged();
            }
            if (onScrollInvalidate != null) {
                onScrollInvalidate.run();
            }
        }), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        effectsSheet.addView(panel, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM, 16, 0, 16, 108));
        addView(effectsSheet, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    private void hideEffectsSheet() {
        if (effectsSheet != null) {
            removeView(effectsSheet);
            effectsSheet = null;
        }
        restoreEditChrome();
    }

    private void restoreEditChrome() {
        if (!editingLayout) {
            return;
        }
        if (editBar != null) {
            editBar.setVisibility(openGroupId == null && !searchActive ? VISIBLE : GONE);
            editBar.bringToFront();
        }
        layoutDock();
        if (editBar != null && editBar.getVisibility() == VISIBLE) {
            editBar.bringToFront();
        }
        if (effectsSheet != null) {
            effectsSheet.bringToFront();
        }
    }

    private void applyEditingVisuals() {
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < gridView.getChildCount(); i++) {
            applyEditingVisual(gridView.getChildAt(i), i, now);
        }
        for (int i = 0; i < dockCells.length; i++) {
            if (dockCells[i] != null && dockCells[i].getVisibility() == VISIBLE) {
                applyEditingVisual(dockCells[i], i + 17, now);
            }
        }
    }

    private void tickEditingVisuals() {
        if (!editingLayout) {
            return;
        }
        applyEditingVisuals();
        if (draggedView != null) {
            highlightCell = adapterPositionAt(draggedView.getX() + draggedView.getWidth() / 2f + gridView.getLeft(), draggedView.getY() + draggedView.getHeight() / 2f + gridView.getTop());
            if (gridPlaceholder != null) {
                gridPlaceholder.invalidate();
            }
        }
        postOnAnimation(editMotion);
    }

    private void applyEditingVisual(View child, int index, long now) {
        if (child == null) {
            return;
        }
        if (!editingLayout) {
            child.setRotation(0f);
            child.setScaleX(1f);
            child.setScaleY(1f);
            child.setTranslationY(0f);
            child.setTranslationZ(0f);
            child.setAlpha(1f);
            if (child instanceof AppIconCell) {
                ((AppIconCell) child).setEditBadge(false);
            } else if (child instanceof GroupFolderCell) {
                ((GroupFolderCell) child).setEditBadge(false);
            }
            return;
        }
        child.setRotation(0f);
        child.setTranslationY(0f);
        if (child == draggedView) {
            child.setScaleX(0.92f);
            child.setScaleY(0.92f);
            child.setTranslationZ(AndroidUtilities.dp(16));
            child.setAlpha(1f);
        } else {
            child.setScaleX(0.94f);
            child.setScaleY(0.94f);
            child.setTranslationZ(0f);
            child.setAlpha(1f);
        }
            if (child instanceof AppIconCell) {
                ((AppIconCell) child).setEditBadge(true);
            } else if (child instanceof GroupFolderCell) {
                ((GroupFolderCell) child).setEditBadge(true);
            }
        }

    public boolean isDragging() {
        return homeDragUser != null || homeDragGroupId != null || extractingUser != null || folderDragUser != null;
    }

    private boolean touchHitsEntry(View view, Entry entry, float x, float y) {
        if (entry == null) {
            return false;
        }
        if (entry.type == Entry.HOLD || entry.type == Entry.GROUP) {
            Entry group = entry.type == Entry.HOLD ? groupForHold(entry) : entry;
            View groupChild = group == null ? null : groupView(group.groupId);
            if (!(groupChild instanceof GroupFolderCell)) {
                return false;
            }
            return ((GroupFolderCell) groupChild).plateContains(
                    x - gridView.getLeft() - groupChild.getX(),
                    y - gridView.getTop() - groupChild.getY());
        }
        if (entry.type != Entry.APP || !(view instanceof AppIconCell)) {
            return false;
        }
        float localX = x - gridView.getLeft();
        float localY = y - gridView.getTop();
        if (localX < view.getX() || localX > view.getX() + view.getWidth()
                || localY < view.getY() || localY > view.getY() + Math.min(view.getHeight(), AndroidUtilities.dp(CELL_HEIGHT_DP))) {
            return false;
        }
        return ((AppIconCell) view).iconContains(localX - view.getX(), localY - view.getY())
                || (localY - view.getY() >= ((AppIconCell) view).iconTop()
                && localY - view.getY() <= AndroidUtilities.dp(CELL_HEIGHT_DP));
    }

    private View gridChildAt(float localX, float localY) {
        View best = null;
        float bestDistance = Float.MAX_VALUE;
        for (int i = 0; i < gridView.getChildCount(); i++) {
            View child = gridView.getChildAt(i);
            if (localX < child.getX() || localX > child.getX() + child.getWidth()
                    || localY < child.getY() || localY > child.getY() + child.getHeight()) {
                continue;
            }
            float dx = localX - (child.getX() + child.getWidth() / 2f);
            float dy = localY - (child.getY() + child.getHeight() / 2f);
            float distance = dx * dx + dy * dy;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = child;
            }
        }
        return best;
    }

    private GroupFolderCell plateAt(float x, float y) {
        if (gridView.getVisibility() != VISIBLE) {
            return null;
        }
        float localX = x - gridView.getLeft();
        float localY = y - gridView.getTop();
        for (int i = 0; i < gridView.getChildCount(); i++) {
            View child = gridView.getChildAt(i);
            if (child instanceof GroupFolderCell
                    && ((GroupFolderCell) child).plateContains(localX - child.getX(), localY - child.getY())) {
                return (GroupFolderCell) child;
            }
        }
        return null;
    }

    private boolean touchOnHomeIcon(float x, float y) {
        if (plateAt(x, y) != null) {
            return true;
        }
        if (gridView.getVisibility() == VISIBLE) {
            View child = gridChildAt(x - gridView.getLeft(), y - gridView.getTop());
            if (child instanceof AppIconCell) {
                int position = gridView.getChildAdapterPosition(child);
                if (touchHitsEntry(child, adapter.getEntry(position), x, y)) {
                    return true;
                }
            }
        }
        if (dockView != null && dockView.getVisibility() == VISIBLE) {
        for (AppIconCell cell : dockCells) {
            if (cell == null || cell.getVisibility() != VISIBLE) {
                continue;
            }
            float left = dockView.getLeft() + cell.getLeft();
            float top = dockView.getTop() + cell.getTop();
            if (x >= left && x <= left + cell.getWidth() && y >= top && y <= top + cell.getHeight()) {
                return true;
            }
        }
        }
        return false;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        lastTouchX = ev.getX();
        lastTouchY = ev.getY();
        if (folderDragUser != null) {
            if (ev.getAction() == MotionEvent.ACTION_MOVE) {
                moveFolderDrag(ev.getRawX(), ev.getRawY());
                return true;
            }
            if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                finishFolderDrag(ev.getRawX(), ev.getRawY());
                return true;
            }
        }
        if (homeDragGroupId != null) {
            if (ev.getAction() == MotionEvent.ACTION_MOVE) {
                float dx = ev.getX() - homeDragStartX;
                float dy = ev.getY() - homeDragStartY;
                if (dx * dx + dy * dy > AndroidUtilities.dp(8) * AndroidUtilities.dp(8)) {
                    homeDragMoved = true;
                }
                moveGroupGhost(ev.getX(), ev.getY());
                highlightCell = adapterPositionAt(ev.getX(), ev.getY());
                if (gridPlaceholder != null) {
                    gridPlaceholder.invalidate();
                }
                return true;
            }
            if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                finishHomeGroupDrag();
                return true;
            }
            return true;
        }
        if (homeDragUser != null) {
            if (ev.getAction() == MotionEvent.ACTION_MOVE) {
                float dx = ev.getX() - homeDragStartX;
                float dy = ev.getY() - homeDragStartY;
                if (dx * dx + dy * dy > AndroidUtilities.dp(8) * AndroidUtilities.dp(8)) {
                    homeDragMoved = true;
                }
                moveExtract(ev.getRawX(), ev.getRawY());
                return true;
            }
            if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                finishHomeDrag(ev.getRawX(), ev.getRawY());
                return true;
            }
            return true;
        }
        if (extractingUser != null) {
            if (ev.getAction() == MotionEvent.ACTION_MOVE) {
                moveExtract(ev.getRawX(), ev.getRawY());
                return true;
            }
            if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                finishExtract(ev.getRawX(), ev.getRawY());
                return true;
            }
        }
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            editingWhenPressStarted = editingLayout;
            sheetGesture = effectsSheet != null;
            armEditHold(ev);
        } else if (ev.getAction() == MotionEvent.ACTION_MOVE && editHoldArmed) {
            float dx = ev.getX() - editHoldX;
            float dy = ev.getY() - editHoldY;
            int slop = AndroidUtilities.dp(24);
            if (dx * dx + dy * dy > slop * slop) {
                cancelEditHold();
            }
        } else if (ev.getAction() == MotionEvent.ACTION_UP || ev.getAction() == MotionEvent.ACTION_CANCEL) {
            boolean tappedMinus = effectsSheet == null && ev.getAction() == MotionEvent.ACTION_UP && editingLayout && !editHoldArmed && handleMinusTap(ev);
            cancelEditHold();
            if (tappedMinus) {
                return true;
            }
        }
        lastGridTouchX = ev.getX() - gridView.getLeft();
        lastGridTouchY = ev.getY() - gridView.getTop();
        if (effectsSheet == null) {
            editDetector.onTouchEvent(ev);
        }
        return super.dispatchTouchEvent(ev);
    }

    private void armEditHold(MotionEvent ev) {
        cancelEditHold();
        if (editingLayout || overlayView != null || searchActive || touchOnHomeIcon(ev.getX(), ev.getY())) {
            return;
        }
        editHoldArmed = true;
        editHoldX = ev.getX();
        editHoldY = ev.getY();
        postDelayed(enterEditHold, EDIT_HOLD_MS);
    }

    private void cancelEditHold() {
        editHoldArmed = false;
        removeCallbacks(enterEditHold);
    }

    private void finishEditHold() {
        if (!editHoldArmed || editingLayout || overlayView != null) {
            editHoldArmed = false;
            return;
        }
        editHoldArmed = false;
        setEditing(true);
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private boolean handleMinusTap(MotionEvent ev) {
        float x = ev.getX();
        float y = ev.getY();
        if (overlayView != null) {
            if (overlayRows == null) {
                return false;
            }
            for (int r = 0; r < overlayRows.getChildCount(); r++) {
                View row = overlayRows.getChildAt(r);
                if (!(row instanceof LinearLayout)) {
                    continue;
                }
                LinearLayout line = (LinearLayout) row;
                for (int i = 0; i < line.getChildCount(); i++) {
                    View child = line.getChildAt(i);
                    if (child instanceof AppIconCell && child.getTag() instanceof TLRPC.User
                            && ((AppIconCell) child).editBadgeContains(rawToLocalX(child, ev.getRawX()), rawToLocalY(child, ev.getRawY()))) {
                        confirmDeleteApp((TLRPC.User) child.getTag());
                        return true;
                    }
                }
            }
            return false;
        }
        if (dockView != null && dockView.getVisibility() == VISIBLE) {
        for (int i = 0; i < dockCells.length; i++) {
            AppIconCell cell = dockCells[i];
            if (cell == null || cell.getVisibility() != VISIBLE || cell.userId() == 0) {
                continue;
            }
            float left = dockView.getLeft() + cell.getLeft();
            float top = dockView.getTop() + cell.getTop();
            if (cell.editBadgeContains(x - left, y - top)) {
                TLRPC.User user = adapter.userById(cell.userId());
                if (user != null) {
                    confirmDeleteApp(user);
                    return true;
                }
            }
        }
        }
        View child = gridChildAt(x - gridView.getLeft(), y - gridView.getTop());
        if (child instanceof AppIconCell) {
            AppIconCell icon = (AppIconCell) child;
            if (icon.editBadgeContains(x - gridView.getLeft() - child.getX(), y - gridView.getTop() - child.getY())) {
                int position = gridView.getChildAdapterPosition(child);
                Entry entry = adapter.getEntry(position);
                if (entry != null && entry.user != null) {
                    confirmDeleteApp(entry.user);
                    return true;
                }
            }
        }
        GroupFolderCell group = plateAt(x, y);
        if (group != null && group.editBadgeContains(x - gridView.getLeft() - group.getX(), y - gridView.getTop() - group.getY())) {
            int position = gridView.getChildAdapterPosition(group);
            Entry entry = adapter.getEntry(position);
            if (entry != null && entry.groupId != null) {
                confirmDeleteGroup(entry.groupId);
                return true;
            }
        }
        return false;
    }

    private float rawToLocalX(View view, float rawX) {
        int[] loc = new int[2];
        view.getLocationOnScreen(loc);
        return rawX - loc[0];
    }

    private float rawToLocalY(View view, float rawY) {
        int[] loc = new int[2];
        view.getLocationOnScreen(loc);
        return rawY - loc[1];
    }

    private void confirmDeleteApp(TLRPC.User user) {
        if (user == null) {
            return;
        }
        String name = UserObject.getUserName(user);
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), resourcesProvider);
        builder.setTitle(BotsFolderStrings.deleteAndBlock());
        builder.setMessage(name);
        builder.setPositiveButton(BotsFolderStrings.deleteAndBlock(), (dialog, which) -> {
            MessagesController.getInstance(currentAccount).blockPeer(user.id);
            MessagesController.getInstance(currentAccount).deleteDialog(user.id, 0);
            BotsFolderStoreCatalog.hideApp(user.id, state);
            persistAndRefresh();
            if (overlayGroupId != null) {
                overlayMembers.clear();
                overlayMembers.addAll(adapter.members(overlayGroupId));
                if (overlayPanel != null) {
                    fillOverlayRows(overlayPanel.getWidth() > 0 ? overlayPanel.getWidth() : AndroidUtilities.dp(320));
                }
            }
        });
        builder.setNegativeButton(BotsFolderStrings.cancel(), null);
        builder.show();
    }

    private void confirmDeleteGroup(String groupId) {
        AlertDialog.Builder builder = new AlertDialog.Builder(getContext(), resourcesProvider);
        builder.setTitle(BotsFolderStrings.deleteFolder());
        builder.setMessage(BotsFolderStoreCatalog.title(groupId, state));
        builder.setPositiveButton(BotsFolderStrings.deleteFolder(), (dialog, which) -> {
            ArrayList<TLRPC.User> members = adapter.members(groupId);
            for (int i = 0; i < members.size(); i++) {
                BotsFolderStoreCatalog.markPlaced(members.get(i).id, state);
                state.overrides.put(String.valueOf(members.get(i).id), BotsFolderStoreCatalog.HOME);
            }
            BotsFolderStoreCatalog.dissolveGroup(groupId, state);
            persistAndRefresh();
            closeOverlay(false);
        });
        builder.setNegativeButton(BotsFolderStrings.cancel(), null);
        builder.show();
    }

    private Activity activity() {
        Context context = getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) {
                return (Activity) context;
            }
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }

    private Entry groupForHold(Entry hold) {
        if (hold == null || hold.groupId == null) {
            return null;
        }
        for (int i = 0; i < adapter.entries.size(); i++) {
            Entry entry = adapter.entries.get(i);
            if (entry.type == Entry.GROUP && hold.groupId.equals(entry.groupId)) {
                return entry;
            }
        }
        return null;
    }

    private View groupView(String groupId) {
        for (int i = 0; i < gridView.getChildCount(); i++) {
            View child = gridView.getChildAt(i);
            int position = gridView.getChildAdapterPosition(child);
            Entry entry = adapter.getEntry(position);
            if (entry != null && entry.type == Entry.GROUP && groupId.equals(entry.groupId)) {
                return child;
            }
        }
        return null;
    }

    private void beginExtract(TLRPC.User user) {
        extractingUser = user;
        if (overlayView != null) {
            overlayView.animate().cancel();
            overlayView.setAlpha(0f);
            overlayView.setVisibility(INVISIBLE);
        }
        hideOverlayUser(user.id);
        if (editingLayout) {
            originCell = -1;
        }
        extractGhost = new AppIconCell(getContext());
        extractGhost.setUser(user, unreadForUser(user.id));
        int size = AndroidUtilities.dp(72);
        addView(extractGhost, new FrameLayout.LayoutParams(size, AndroidUtilities.dp(96)));
        extractGhost.setScaleX(1.08f);
        extractGhost.setScaleY(1.08f);
        extractGhost.setEditBadge(true);
        extractGhost.setElevation(AndroidUtilities.dp(12));
        moveExtract(lastTouchX, lastTouchY);
        if (getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private void moveExtract(float rawX, float rawY) {
        if (extractGhost == null) {
            return;
        }
        float ghostW = extractGhost.getWidth() > 0 ? extractGhost.getWidth() : AndroidUtilities.dp(72);
        float ghostH = extractGhost.getHeight() > 0 ? extractGhost.getHeight() : AndroidUtilities.dp(96);
        float iconCenterX = ghostW / 2f;
        float iconCenterY = ghostH / 2f;
        if (extractGhost instanceof AppIconCell && ((AppIconCell) extractGhost).iconWidth() > 0) {
            AppIconCell ghost = (AppIconCell) extractGhost;
            iconCenterX = ghost.iconLeft() + ghost.iconWidth() / 2f;
            iconCenterY = ghost.iconTop() + ghost.iconHeight() / 2f;
        }
        extractGhost.setX(lastTouchX - iconCenterX);
        extractGhost.setY(lastTouchY - iconCenterY);
        if (extractGhost.getWidth() == 0 && !ghostLayoutPosted) {
            ghostLayoutPosted = true;
            extractGhost.post(() -> {
                ghostLayoutPosted = false;
                if (extractGhost != null) {
                    moveExtract(lastTouchX, lastTouchY);
                }
            });
        }
        updateDockInsert(lastTouchX, lastTouchY);
        highlightCell = adapterPositionAt(lastTouchX, lastTouchY);
        if (gridPlaceholder != null) {
            gridPlaceholder.invalidate();
        }
    }

    private float dropX() {
        return lastTouchX;
    }

    private float dropY() {
        return lastTouchY;
    }

    private void updateDockInsert(float x, float y) {
        int next = -1;
        if (dockView != null && dockView.getVisibility() == VISIBLE && y >= dockView.getTop() - AndroidUtilities.dp(36) && y <= getHeight()) {
            next = dockIndexAt(x);
        }
        if (next != dockInsertIndex) {
            dockInsertIndex = next;
            layoutDock();
        }
    }

    private int dockIndexAt(float x) {
        ArrayList<Long> dock = dockIds();
        int columns = dockColumns(dock.size() + (dockInsertIndex >= 0 && dock.size() < DOCK_LIMIT ? 1 : 0));
        if (columns < 1) {
            columns = 1;
        }
        int width = dockView.getWidth() > 0 ? dockView.getWidth() : AndroidUtilities.displaySize.x - AndroidUtilities.dp(24);
        int inner = Math.max(1, width - dockView.getPaddingLeft() - dockView.getPaddingRight());
        int cell = Math.max(1, inner / columns);
        int gap = Math.max(0, (inner - cell * columns) / 2);
        float local = x - dockView.getLeft() - dockView.getPaddingLeft() - gap;
        int index = (int) Math.floor(local / cell);
        if (index < 0) {
            index = 0;
        }
        if (index > dock.size()) {
            index = dock.size();
        }
        return index;
    }

    private void clearDockInsert() {
        if (dockInsertIndex != -1) {
            dockInsertIndex = -1;
            layoutDock();
        }
    }

    private void finishExtract(float rawX, float rawY) {
        TLRPC.User user = extractingUser;
        extractingUser = null;
        float x = dropX();
        float y = dropY();
        if (extractGhost != null) {
            removeView(extractGhost);
            extractGhost = null;
        }
        highlightCell = -1;
        if (gridPlaceholder != null) {
            gridPlaceholder.invalidate();
        }
        if (user == null) {
            clearDockInsert();
            return;
        }
        closeOverlay(false);
        dropHomeApp(user, x, y);
        clearDockInsert();
    }

    private void hideOverlayUser(long userId) {
        if (overlayRows == null) {
            return;
        }
        for (int r = 0; r < overlayRows.getChildCount(); r++) {
            View row = overlayRows.getChildAt(r);
            if (!(row instanceof LinearLayout)) {
                continue;
            }
            LinearLayout line = (LinearLayout) row;
            for (int i = 0; i < line.getChildCount(); i++) {
                View child = line.getChildAt(i);
                if (child.getTag() instanceof TLRPC.User && ((TLRPC.User) child.getTag()).id == userId) {
                    child.setVisibility(INVISIBLE);
                }
            }
        }
    }

    private ArrayList<Entry> orderHomeEntries(ArrayList<Entry> available) {
        HashMap<String, Entry> byToken = new HashMap<>();
        ArrayList<String> fallback = new ArrayList<>();
        for (int i = 0; i < available.size(); i++) {
            Entry entry = available.get(i);
            String token = homeToken(entry);
            if (token == null || byToken.containsKey(token)) {
                continue;
            }
            byToken.put(token, entry);
            fallback.add(token);
        }
        ArrayList<String> layout = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (int i = 0; i < state.homeLayout.size(); i++) {
            String token = state.homeLayout.get(i);
            if (token == null || token.length() == 0) {
                layout.add("");
            } else if (byToken.containsKey(token) && seen.add(token)) {
                layout.add(token);
            } else if (!seen.contains(token)) {
                // The item left the home screen. Keep the cell so the hole stays.
                layout.add("");
            }
        }
        for (int i = 0; i < fallback.size(); i++) {
            String token = fallback.get(i);
            if (seen.add(token)) {
                layout.add(token);
            }
        }
        while (!layout.isEmpty() && layout.get(layout.size() - 1).length() == 0) {
            layout.remove(layout.size() - 1);
        }
        state.homeLayout.clear();
        state.homeLayout.addAll(layout);
        ArrayList<Entry> ordered = new ArrayList<>();
        for (int i = 0; i < layout.size(); i++) {
            String token = layout.get(i);
            if (token.length() == 0) {
                ordered.add(new Entry(Entry.SPACER));
            } else {
                ordered.add(byToken.get(token));
            }
        }
        return ordered;
    }

    private String homeToken(Entry entry) {
        if (entry == null) {
            return null;
        }
        if (entry.type == Entry.GROUP && entry.groupId != null) {
            return "g:" + entry.groupId;
        }
        if (entry.type == Entry.APP && entry.user != null) {
            return "a:" + entry.user.id;
        }
        return null;
    }

    private void placeHomeToken(String token, float x, float y) {
        if (token != null && token.startsWith("a:")) {
            try {
                long userId = Long.parseLong(token.substring(2));
                BotsFolderStoreCatalog.markPlaced(userId, state);
                state.overrides.put(String.valueOf(userId), BotsFolderStoreCatalog.HOME);
            } catch (Exception ignored) {
            }
        }
        ArrayList<String> layout = new ArrayList<>(state.homeLayout);
        int from = layout.indexOf(token);
        int target = homeLayoutIndexAt(x, y);
        if (from >= 0) {
            layout.set(from, "");
        }
        if (target < 0) {
            target = layout.size();
        }
        while (layout.size() <= target) {
            layout.add("");
        }
        String displaced = layout.get(target);
        if (from >= 0 && target == from) {
            layout.set(from, token);
        } else if (displaced == null || displaced.length() == 0 || displaced.equals(token)) {
            layout.set(target, token);
        } else if (from >= 0) {
            layout.set(target, token);
            layout.set(from, displaced);
        } else {
            layout.add(target, token);
        }
        while (!layout.isEmpty() && layout.get(layout.size() - 1).length() == 0) {
            layout.remove(layout.size() - 1);
        }
        state.homeLayout.clear();
        state.homeLayout.addAll(layout);
        if (token != null && token.startsWith("a:")) {
            try {
                settleUserId = Long.parseLong(token.substring(2));
            } catch (Exception ignored) {
            }
        } else if (token != null && token.startsWith("g:")) {
            settleGroupId = token.substring(2);
        }
        persistAndRefresh();
        if (settleUserId != 0) {
            post(this::animateSettledIcon);
        } else if (settleGroupId != null) {
            post(this::animateSettledGroup);
        }
    }

    private int homeLayoutIndexAt(float x, float y) {
        View child = homeCellAt(x, y);
        if (child == null) {
            return state.homeLayout.size();
        }
        int position = gridView.getChildAdapterPosition(child);
        if (position < 0) {
            return state.homeLayout.size();
        }
        Entry dest = adapter.getEntry(position);
        if (dest != null && dest.type == Entry.HOLD) {
            Entry group = groupForHold(dest);
            if (group != null && group.groupId != null) {
                int groupIndex = state.homeLayout.indexOf("g:" + group.groupId);
                if (groupIndex >= 0) {
                    return groupIndex;
                }
            }
        }
        int index = 0;
        for (int i = 0; i < position && i < adapter.entries.size(); i++) {
            Entry entry = adapter.entries.get(i);
            if (entry != null && entry.type == Entry.HOLD) {
                continue;
            }
            index++;
        }
        return index;
    }

    private void beginHomeGroupDrag(String groupId, View source) {
        if (groupId == null) {
            return;
        }
        homeDragGroupId = groupId;
        homeDragMoved = false;
        homeDragStartX = lastTouchX;
        homeDragStartY = lastTouchY;
        homeDragSource = source;
        if (homeDragSource != null) {
            homeDragSource.setAlpha(0.25f);
        }
        if (gridPlaceholder != null) {
            gridPlaceholder.setVisibility(VISIBLE);
            gridPlaceholder.invalidate();
        }
        GroupFolderCell ghost = new GroupFolderCell(getContext());
        Entry entry = null;
        for (int i = 0; i < adapter.entries.size(); i++) {
            Entry candidate = adapter.entries.get(i);
            if (candidate.type == Entry.GROUP && groupId.equals(candidate.groupId)) {
                entry = candidate;
                break;
            }
        }
        if (entry != null) {
            ghost.setGroup(entry.title, entry.preview, entry.unread, BotsFolderStoreCatalog.shape(groupId, state), BotsFolderStoreCatalog.form(groupId, state));
        }
        int span = Math.max(1, BotsFolderStoreCatalog.span(groupId, state));
        int width = Math.max(AndroidUtilities.dp(72), (gridView.getWidth() - gridView.getPaddingLeft() - gridView.getPaddingRight()) / COLUMNS * span);
        extractGhost = null;
        homeGroupGhost = ghost;
        addView(ghost, new FrameLayout.LayoutParams(width, AndroidUtilities.dp(96)));
        ghost.setScaleX(1.04f);
        ghost.setScaleY(1.04f);
        ghost.setElevation(AndroidUtilities.dp(12));
        moveGroupGhost(lastTouchX, lastTouchY);
        if (getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private GroupFolderCell homeGroupGhost;

    private void moveGroupGhost(float x, float y) {
        if (homeGroupGhost == null) {
            return;
        }
        homeGroupGhost.setX(x - homeGroupGhost.getLayoutParams().width / 2f);
        homeGroupGhost.setY(y - AndroidUtilities.dp(36));
    }

    private void finishHomeGroupDrag() {
        String groupId = homeDragGroupId;
        boolean moved = homeDragMoved;
        boolean startedEditing = editingWhenPressStarted;
        homeDragGroupId = null;
        homeDragMoved = false;
        float x = dropX();
        float y = dropY();
        if (homeDragSource != null) {
            homeDragSource.setAlpha(1f);
            homeDragSource = null;
        }
        if (homeGroupGhost != null) {
            removeView(homeGroupGhost);
            homeGroupGhost = null;
        }
        if (gridPlaceholder != null) {
            gridPlaceholder.setVisibility(editingLayout ? VISIBLE : GONE);
            gridPlaceholder.invalidate();
        }
        if (groupId == null) {
            return;
        }
        if (!moved) {
            if (startedEditing) {
                showShapePicker(groupId);
            }
            return;
        }
        placeHomeToken("g:" + groupId, x, y);
    }

    private void beginHomeDrag(TLRPC.User user, View source) {
        if (user == null) {
            return;
        }
        homeDragUser = user;
        homeDragMoved = false;
        homeDragStartX = lastTouchX;
        homeDragStartY = lastTouchY;
        homeDragSource = source;
        for (int i = 0; i < gridView.getChildCount(); i++) {
            View child = gridView.getChildAt(i);
            int position = gridView.getChildAdapterPosition(child);
            Entry entry = adapter.getEntry(position);
            if (entry != null && entry.type == Entry.APP && entry.user != null && entry.user.id == user.id) {
                homeDragSource = child;
                break;
            }
        }
        if (homeDragSource != null) {
            homeDragSource.setAlpha(0.25f);
            originCell = gridView.getChildAdapterPosition(homeDragSource);
        } else {
            originCell = -1;
        }
        if (gridPlaceholder != null) {
            gridPlaceholder.setVisibility(VISIBLE);
            gridPlaceholder.invalidate();
        }
        layoutDock();
        extractGhost = new AppIconCell(getContext());
        extractGhost.setUser(user, unreadForUser(user.id));
        int size = AndroidUtilities.dp(72);
        addView(extractGhost, new FrameLayout.LayoutParams(size, AndroidUtilities.dp(96)));
        extractGhost.setScaleX(1.08f);
        extractGhost.setScaleY(1.08f);
        extractGhost.setEditBadge(true);
        extractGhost.setElevation(AndroidUtilities.dp(12));
        moveExtract(lastTouchX, lastTouchY);
        if (getParent() != null) {
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private void finishHomeDrag(float rawX, float rawY) {
        TLRPC.User user = homeDragUser;
        boolean moved = homeDragMoved;
        homeDragUser = null;
        homeDragMoved = false;
        float x = dropX();
        float y = dropY();
        if (homeDragSource != null) {
            homeDragSource.setAlpha(1f);
            homeDragSource = null;
        }
        if (extractGhost != null) {
            removeView(extractGhost);
            extractGhost = null;
        }
        highlightCell = -1;
        originCell = -1;
        if (gridPlaceholder != null) {
            gridPlaceholder.setVisibility(editingLayout ? VISIBLE : GONE);
            gridPlaceholder.invalidate();
        }
        layoutDock();
        if (user == null) {
            clearDockInsert();
            return;
        }
        if (!moved) {
            clearDockInsert();
            showAppMenu(user);
            return;
        }
        dropHomeApp(user, x, y);
        clearDockInsert();
    }

    private void dropHomeApp(TLRPC.User user, float x, float y) {
        if (dropOnDock(user, x, y)) {
            return;
        }
        removeFromDock(user.id);
        GroupFolderCell plate = plateAt(x, y);
        View target = plate != null ? plate : homeCellAt(x, y);
        if (target != null) {
            int position = gridView.getChildAdapterPosition(target);
            Entry dest = adapter.getEntry(position);
            if (dest != null && dest.type == Entry.HOLD) {
                int slot = homeSlotAt(x, y);
                if (slot >= 0) {
                    placeHomeApp(user, slot);
                } else if (BotsFolderStoreCatalog.HOME.equals(BotsFolderStoreCatalog.groupId(user, state))) {
                    persistAndRefresh();
                } else {
                    placeHomeApp(user, -1);
                }
                return;
            }
            if (dest != null && dest.type == Entry.GROUP && dest.groupId != null && plate != null) {
                BotsFolderStoreCatalog.markPlaced(user.id, state);
                state.overrides.put(String.valueOf(user.id), dest.groupId);
                ArrayList<TLRPC.User> members = adapter.members(dest.groupId);
                ArrayList<Long> order = new ArrayList<>();
                for (int i = 0; i < members.size(); i++) {
                    if (members.get(i).id != user.id) {
                        order.add(members.get(i).id);
                    }
                }
                order.add(user.id);
                BotsFolderStoreCatalog.setOrder(dest.groupId, order, state);
                settleGroupId = dest.groupId;
                persistAndRefresh();
                post(this::animateSettledGroup);
                return;
            }
            if (homeLooseEntry(dest) || (dest != null && (dest.type == Entry.GROUP || dest.type == Entry.SPACER || dest.type == Entry.HOLD))) {
                placeHomeToken("a:" + user.id, x, y);
                return;
            }
            if (dest != null && dest.type == Entry.APP) {
                placeHomeToken("a:" + user.id, x, y);
                return;
            }
        }
        placeHomeToken("a:" + user.id, x, y);
    }

    private boolean homeLooseEntry(Entry entry) {
        if (entry == null) {
            return false;
        }
        if (entry.type == Entry.SPACER) {
            return true;
        }
        return entry.type == Entry.APP && entry.user != null
                && BotsFolderStoreCatalog.HOME.equals(BotsFolderStoreCatalog.groupId(entry.user, state));
    }

    private int looseIndex(int adapterPosition) {
        int index = 0;
        for (int i = 0; i < adapterPosition && i < adapter.entries.size(); i++) {
            if (homeLooseEntry(adapter.entries.get(i))) {
                index++;
            }
        }
        return index;
    }

    private View homeCellAt(float x, float y) {
        float localX = x - gridView.getLeft();
        float localY = y - gridView.getTop();
        View best = null;
        float bestDistance = Float.MAX_VALUE;
        for (int i = 0; i < gridView.getChildCount(); i++) {
            View child = gridView.getChildAt(i);
            if (localX < child.getX() || localX > child.getX() + child.getWidth()) {
                continue;
            }
            if (localY < child.getY() || localY > child.getY() + child.getHeight()) {
                continue;
            }
            float dx = localX - (child.getX() + child.getWidth() / 2f);
            float dy = localY - (child.getY() + child.getHeight() / 2f);
            float distance = dx * dx + dy * dy;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = child;
            }
        }
        return best;
    }

    private int homeSlotAt(float x, float y) {
        View child = homeCellAt(x, y);
        if (child == null) {
            return -1;
        }
        int position = gridView.getChildAdapterPosition(child);
        Entry entry = adapter.getEntry(position);
        if (homeLooseEntry(entry)) {
            return looseIndex(position);
        }
        return -1;
    }

    private ArrayList<Long> homeSlots(ArrayList<TLRPC.User> looseApps) {
        return homeSlots(looseApps, 0L);
    }

    private ArrayList<Long> homeSlots(ArrayList<TLRPC.User> looseApps, long movingId) {
        HashSet<Long> allowed = new HashSet<>();
        for (int i = 0; i < looseApps.size(); i++) {
            allowed.add(looseApps.get(i).id);
        }
        ArrayList<Long> saved = state.orders.get(BotsFolderStoreCatalog.HOME);
        ArrayList<Long> slots = new ArrayList<>();
        HashSet<Long> placed = new HashSet<>();
        if (saved != null) {
            for (int i = 0; i < saved.size(); i++) {
                Long id = saved.get(i);
                if (id == null || id == 0L) {
                    // Empty saved cells are packed away so apps fill the holes.
                } else if (id == movingId) {
                    // Keep the vacated cell so the other apps stay where they are.
                    slots.add(movingId);
                    placed.add(movingId);
                } else if (allowed.contains(id) && placed.add(id)) {
                    slots.add(id);
                } else if (!placed.contains(id)) {
                    // Drop stale ids instead of leaving an empty cell.
                }
            }
        }
        for (int i = 0; i < looseApps.size(); i++) {
            long id = looseApps.get(i).id;
            if (placed.add(id)) {
                slots.add(id);
            }
        }
        while (!slots.isEmpty() && slots.get(slots.size() - 1) == 0L) {
            slots.remove(slots.size() - 1);
        }
        return slots;
    }

    private void placeHomeApp(TLRPC.User user, int slot) {
        BotsFolderStoreCatalog.markPlaced(user.id, state);
        state.overrides.put(String.valueOf(user.id), BotsFolderStoreCatalog.HOME);
        ArrayList<TLRPC.User> looseApps = new ArrayList<>();
        for (int i = 0; i < adapter.apps.size(); i++) {
            TLRPC.User candidate = adapter.apps.get(i);
            if (isDocked(candidate.id) || candidate.id == user.id) {
                continue;
            }
            if (BotsFolderStoreCatalog.HOME.equals(BotsFolderStoreCatalog.groupId(candidate, state))) {
                looseApps.add(candidate);
            }
        }
        ArrayList<Long> slots = homeSlots(looseApps, user.id);
        int from = slots.indexOf(user.id);
        if (from >= 0) {
            slots.set(from, 0L);
        }
        if (slot < 0) {
            slot = slots.size();
        }
        while (slots.size() <= slot) {
            slots.add(0L);
        }
        long displaced = slots.get(slot);
        slots.set(slot, user.id);
        if (displaced != 0L && displaced != user.id) {
            if (from >= 0) {
                slots.set(from, displaced);
            } else {
                int free = slots.indexOf(0L);
                if (free >= 0) {
                    slots.set(free, displaced);
                } else {
                    slots.add(displaced);
                }
            }
        }
        while (!slots.isEmpty() && slots.get(slots.size() - 1) == 0L) {
            slots.remove(slots.size() - 1);
        }
        BotsFolderStoreCatalog.setOrder(BotsFolderStoreCatalog.HOME, slots, state);
        settleUserId = user.id;
        persistAndRefresh();
        post(this::animateSettledIcon);
    }

    private String settleGroupId;

    private void animateSettledGroup() {
        if (settleGroupId == null) {
            return;
        }
        View group = groupView(settleGroupId);
        settleGroupId = null;
        if (group == null) {
            return;
        }
        group.animate().cancel();
        group.setScaleX(1.08f);
        group.setScaleY(1.08f);
        group.animate().scaleX(1f).scaleY(1f).setDuration(220).start();
    }

    private void animateSettledIcon() {
        if (settleUserId == 0) {
            return;
        }
        long id = settleUserId;
        settleUserId = 0;
        for (int i = 0; i < gridView.getChildCount(); i++) {
            View child = gridView.getChildAt(i);
            int position = gridView.getChildAdapterPosition(child);
            Entry entry = adapter.getEntry(position);
            if (entry == null || entry.type != Entry.APP || entry.user == null || entry.user.id != id) {
                continue;
            }
            child.animate().cancel();
            child.setScaleX(0.72f);
            child.setScaleY(0.72f);
            child.setAlpha(0.35f);
            child.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).start();
            if (gridPlaceholder != null) {
                highlightCell = position;
                gridPlaceholder.invalidate();
                gridPlaceholder.postDelayed(() -> {
                    if (highlightCell == position) {
                        highlightCell = -1;
                        gridPlaceholder.invalidate();
                    }
                }, 220);
            }
            return;
        }
    }

    private boolean dropOnDock(TLRPC.User user, float x, float y) {
        if (dockView == null || dockView.getVisibility() != VISIBLE) {
            return false;
        }
        int dockTop = dockView.getTop() - AndroidUtilities.dp(36);
        if (y < dockTop || y > getHeight()) {
            return false;
        }
        if (dockInsertIndex < 0) {
            dockInsertIndex = dockIndexAt(x);
        }
        pinToDock(user.id);
        return true;
    }

    private void pinToDock(long userId) {
        BotsFolderStoreCatalog.markPlaced(userId, state);
        if (state.dock == null) {
            state.dock = new ArrayList<>();
        }
        boolean moving = state.dock.contains(userId);
        if (!moving && state.dock.size() >= DOCK_LIMIT) {
            persistAndRefresh();
            return;
        }
        if (moving) {
            state.dock.remove(userId);
        }
        int index = dockInsertIndex < 0 ? state.dock.size() : dockInsertIndex;
        if (index < 0) {
            index = 0;
        }
        if (index > state.dock.size()) {
            index = state.dock.size();
        }
        state.dock.add(index, userId);
        persistAndRefresh();
    }

    private void removeFromDock(long userId) {
        if (state.dock == null) {
            return;
        }
        state.dock.remove(userId);
    }

    private boolean isDocked(long userId) {
        if (state.dock == null) {
            return false;
        }
        return state.dock.contains(userId);
    }

    private int adapterPositionAt(float x, float y) {
        View target = gridChildAt(x - gridView.getLeft(), y - gridView.getTop());
        if (target == null) {
            return -1;
        }
        return gridView.getChildAdapterPosition(target);
    }

    private void closeOverlay() {
        closeOverlay(overlayPanel != null);
    }

    private void closeOverlay(boolean animated) {
        if (overlayView == null || overlayClosing) {
            if (!animated) {
                removeOverlayNow();
            }
            return;
        }
        final View root = overlayView;
        final View panel = overlayPanel;
        if (!animated || panel == null) {
            removeOverlayNow();
            return;
        }
        overlayClosing = true;
        animateFolder(false, () -> {
            if (overlayView == root) {
                removeOverlayNow();
            }
        });
    }

    private static final PathInterpolator FOLDER_OPEN = new PathInterpolator(0.18f, 0.9f, 0.22f, 1f);
    private static final PathInterpolator FOLDER_CLOSE = new PathInterpolator(0.4f, 0f, 0.2f, 1f);

    private ValueAnimator folderAnimator;
    private GradientDrawable overlayGlass;
    private float folderFromScaleX = 1f;
    private float folderFromScaleY = 1f;
    private float folderFromTx;
    private float folderFromTy;
    private float folderPlateRadius;
    private boolean folderFromIcon;
    private int folderBlurRadius = -1;
    private ImageView folderMorph;
    private GradientDrawable folderMorphGlass;
    private Bitmap folderMorphBitmap;
    private float morphFromL;
    private float morphFromT;
    private float morphFromW;
    private float morphFromH;
    private float morphToL;
    private float morphToT;
    private float morphToW;
    private float morphToH;

    private void removeOverlayNow() {
        if (folderAnimator != null) {
            folderAnimator.cancel();
            folderAnimator = null;
        }
        if (overlayView != null) {
            overlayView.animate().cancel();
            if (overlayPanel != null) {
                overlayPanel.animate().cancel();
            }
            removeView(overlayView);
            overlayView = null;
        }
        overlayPanel = null;
        overlayGlass = null;
        overlayDim = null;
        folderMorph = null;
        folderMorphGlass = null;
        if (folderMorphBitmap != null) {
            folderMorphBitmap.recycle();
            folderMorphBitmap = null;
        }
        if (overlaySource != null) {
            overlaySource.setAlpha(1f);
        }
        overlaySource = null;
        overlayRows = null;
        overlayGroupId = null;
        overlayMembers.clear();
        overlayClosing = false;
        folderDragUser = null;
        gridView.setScaleX(1f);
        gridView.setScaleY(1f);
        if (Build.VERSION.SDK_INT >= 31) {
            gridView.setRenderEffect(null);
        }
        folderBlurRadius = -1;
    }

    private GradientDrawable glassDrawable(int radiusDp) {
        GradientDrawable glass = new GradientDrawable();
        glass.setCornerRadius(AndroidUtilities.dp(radiusDp));
        boolean dark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
        glass.setColor(dark ? 0x3DFFFFFF : 0x66FFFFFF);
        glass.setStroke(AndroidUtilities.dp(1), 0x66FFFFFF);
        return glass;
    }

    private void openGroupOverlay(String groupId, View source) {
        closeOverlay(false);
        overlayGroupId = groupId;
        overlayIconsSettled = false;
        overlayMembers.clear();
        overlayMembers.addAll(adapter.members(groupId));
        Context context = getContext();
        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(0);
        View dim = new View(context);
        dim.setBackgroundColor(0x59000000);
        dim.setAlpha(0f);
        root.addView(dim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlayDim = dim;
        root.setClickable(true);
        root.setClipChildren(false);
        root.setClipToPadding(false);
        overlaySource = source;
        int panelWidth = Math.min(getWidth() > 0 ? getWidth() - AndroidUtilities.dp(32) : AndroidUtilities.displaySize.x - AndroidUtilities.dp(32), AndroidUtilities.dp(360));

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        overlayGlass = glassDrawable(28);
        panel.setBackground(overlayGlass);
        panel.setClickable(true);
        panel.setClipChildren(true);
        panel.setClipToPadding(true);
        panel.setClipToOutline(true);
        panel.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(14), AndroidUtilities.dp(8), AndroidUtilities.dp(12));

        TextView title = new TextView(context);
        title.setText(BotsFolderStoreCatalog.title(groupId, state));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        title.setTypeface(AndroidUtilities.bold());
        title.setGravity(Gravity.CENTER);
        title.setTextColor(0xFFFFFFFF);
        title.setShadowLayer(AndroidUtilities.dp(4), 0, AndroidUtilities.dp(1), 0x99000000);
        panel.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (BotsFolderStoreCatalog.NEW.equals(groupId)) {
            TextView hint = new TextView(context);
            hint.setText(BotsFolderStrings.newAppsHint());
            hint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            hint.setGravity(Gravity.CENTER);
            hint.setTextColor(0xDDFFFFFF);
            hint.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(4), AndroidUtilities.dp(8), 0);
            panel.addView(hint, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setClipChildren(false);
        rows.setClipToPadding(false);
        rows.setPadding(0, AndroidUtilities.dp(12), 0, AndroidUtilities.dp(8));
        overlayRows = rows;
        fillOverlayRows(panelWidth);

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        scroll.setClipChildren(true);
        scroll.setClipToPadding(true);
        scroll.setNestedScrollingEnabled(false);
        scroll.setVerticalScrollBarEnabled(overlayMembers.size() > 8);
        scroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            if (scrollY != oldScrollY || overlayIconsSettled) {
                revealOverlayIcons();
            }
        });
        scroll.addView(rows, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int rowCount = Math.max(1, (overlayMembers.size() + 3) / 4);
        int contentHeight = AndroidUtilities.dp(104) * rowCount + AndroidUtilities.dp(24);
        int maxScroll = AndroidUtilities.dp(360);
        if (getHeight() > 0) {
            maxScroll = Math.max(AndroidUtilities.dp(180), getHeight() - chromeTopPadding - chromeBottomPadding - AndroidUtilities.dp(120));
        }
        int scrollHeight = Math.min(contentHeight, Math.min(maxScroll, AndroidUtilities.dp(420)));
        panel.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scrollHeight));

        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(panelWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        root.addView(panel, panelLp);
        root.setOnClickListener(v -> {
            if (folderDragUser == null && extractingUser == null) {
                closeOverlay(true);
            }
        });
        overlayView = root;
        overlayPanel = panel;
        addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setAlpha(0f);
        panel.setAlpha(BotsFolderViewHelper.isIphoneFolders() ? 0f : 1f);
        final View openSource = source;
        if (panel.getWidth() > 0 && panel.getHeight() > 0) {
            startFolderOpen(panel, openSource, 0);
        } else {
            panel.post(() -> startFolderOpen(panel, openSource, 0));
        }
    }

    private void startFolderOpen(View panel, View source, int attempt) {
        if (overlayPanel != panel) {
            return;
        }
        if ((panel.getWidth() <= 0 || panel.getHeight() <= 0 || (source != null && source.getWidth() <= 0)) && attempt < 4) {
            panel.post(() -> startFolderOpen(panel, source, attempt + 1));
            return;
        }
        captureFolderGeometry(panel, source);
        if (folderFromIcon) {
            prepareFolderMorph(source);
            if (overlaySource != null) {
                overlaySource.setAlpha(0f);
            }
            revealOverlayIcons();
        }
        applyFolderProgress(0f);
        animateFolder(true, this::revealOverlayIcons);
    }

    private void captureFolderGeometry(View panel, View source) {
        folderFromIcon = source != null && source.getWidth() > 0 && panel.getWidth() > 0 && panel.getHeight() > 0 && BotsFolderViewHelper.isIphoneFolders();
        panel.setPivotX(panel.getWidth() / 2f);
        panel.setPivotY(panel.getHeight() / 2f);
        if (!folderFromIcon) {
            folderFromScaleX = 0.94f;
            folderFromScaleY = 0.94f;
            folderFromTx = 0f;
            folderFromTy = 0f;
            folderPlateRadius = AndroidUtilities.dp(28);
            return;
        }
        int[] rootLoc = new int[2];
        int[] sourceLoc = new int[2];
        overlayView.getLocationOnScreen(rootLoc);
        source.getLocationOnScreen(sourceLoc);
        float plateLeft = sourceLoc[0];
        float plateTop = sourceLoc[1];
        float plateWidth = source.getWidth();
        float plateHeight = source.getHeight();
        folderPlateRadius = AndroidUtilities.dp(16);
        if (source instanceof GroupFolderCell) {
            GroupFolderCell cell = (GroupFolderCell) source;
            plateLeft += cell.plateLeft();
            plateTop += cell.plateTop();
            plateWidth = Math.max(1, cell.plateWidth());
            plateHeight = Math.max(1, cell.plateHeight());
            folderPlateRadius = cell.plateRadius();
        }
        float plateCx = plateLeft + plateWidth / 2f - rootLoc[0];
        float plateCy = plateTop + plateHeight / 2f - rootLoc[1];
        float panelCx = panel.getLeft() + panel.getWidth() / 2f;
        float panelCy = panel.getTop() + panel.getHeight() / 2f;
        folderFromScaleX = Math.max(0.12f, plateWidth / panel.getWidth());
        folderFromScaleY = Math.max(0.12f, plateHeight / panel.getHeight());
        folderFromTx = plateCx - panelCx;
        folderFromTy = plateCy - panelCy;
        morphFromL = plateLeft - rootLoc[0];
        morphFromT = plateTop - rootLoc[1];
        morphFromW = plateWidth;
        morphFromH = plateHeight;
        morphToL = panel.getLeft();
        morphToT = panel.getTop();
        morphToW = panel.getWidth();
        morphToH = panel.getHeight();
    }

    private void prepareFolderMorph(View source) {
        if (!(overlayView instanceof FrameLayout)) {
            return;
        }
        FrameLayout root = (FrameLayout) overlayView;
        if (folderMorph != null) {
            root.removeView(folderMorph);
        }
        if (folderMorphBitmap != null) {
            folderMorphBitmap.recycle();
            folderMorphBitmap = null;
        }
        folderMorphBitmap = snapshotFolderPlate(source);
        folderMorphGlass = glassDrawable(Math.round(folderPlateRadius / Math.max(1f, AndroidUtilities.density)));
        folderMorphGlass.setCornerRadius(folderPlateRadius);
        folderMorph = new ImageView(getContext());
        folderMorph.setBackground(folderMorphGlass);
        folderMorph.setScaleType(ImageView.ScaleType.CENTER_CROP);
        folderMorph.setClipToOutline(true);
        if (folderMorphBitmap != null) {
            folderMorph.setImageBitmap(folderMorphBitmap);
        }
        root.addView(folderMorph, new FrameLayout.LayoutParams(1, 1));
    }

    private Bitmap snapshotFolderPlate(View source) {
        if (!(source instanceof GroupFolderCell) || source.getWidth() <= 0 || source.getHeight() <= 0) {
            return null;
        }
        GroupFolderCell cell = (GroupFolderCell) source;
        int plateW = Math.max(1, cell.plateWidth());
        int plateH = Math.max(1, cell.plateHeight());
        int left = Math.max(0, cell.plateLeft());
        int top = Math.max(0, cell.plateTop());
        if (left + plateW > source.getWidth() || top + plateH > source.getHeight()) {
            return null;
        }
        Bitmap full = Bitmap.createBitmap(source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(full);
        source.draw(canvas);
        Bitmap plate = Bitmap.createBitmap(full, left, top, plateW, plateH);
        if (plate != full) {
            full.recycle();
        }
        return plate;
    }

    private static float smoothStep(float edge0, float edge1, float value) {
        float t = Math.max(0f, Math.min(1f, (value - edge0) / Math.max(0.001f, edge1 - edge0)));
        return t * t * (3f - 2f * t);
    }

    private void layoutFolderMorph(float t) {
        if (folderMorph == null) {
            return;
        }
        float left = morphFromL + (morphToL - morphFromL) * t;
        float top = morphFromT + (morphToT - morphFromT) * t;
        int width = Math.max(1, Math.round(morphFromW + (morphToW - morphFromW) * t));
        int height = Math.max(1, Math.round(morphFromH + (morphToH - morphFromH) * t));
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) folderMorph.getLayoutParams();
        lp.width = width;
        lp.height = height;
        lp.leftMargin = Math.round(left);
        lp.topMargin = Math.round(top);
        lp.gravity = Gravity.LEFT | Gravity.TOP;
        folderMorph.setLayoutParams(lp);
        if (folderMorphGlass != null) {
            float radius = folderPlateRadius + (AndroidUtilities.dp(28) - folderPlateRadius) * t;
            folderMorphGlass.setCornerRadius(radius);
            folderMorph.invalidateOutline();
        }
        float preview = 1f - smoothStep(0.04f, 0.38f, t);
        folderMorph.setImageAlpha(Math.round(255f * preview));
        float morphAlpha = 1f - smoothStep(0.70f, 0.96f, t);
        folderMorph.setAlpha(morphAlpha);
        folderMorph.setVisibility(morphAlpha <= 0.01f ? GONE : VISIBLE);
    }

    private void animateFolder(boolean opening, Runnable end) {
        float current = opening ? 0f : 1f;
        if (folderAnimator != null) {
            current = (float) folderAnimator.getAnimatedValue();
            ValueAnimator previous = folderAnimator;
            folderAnimator = null;
            previous.cancel();
        }
        final float from = current;
        final float to = opening ? 1f : 0f;
        folderAnimator = ValueAnimator.ofFloat(from, to);
        folderAnimator.setDuration(opening ? 480 : 340);
        folderAnimator.setInterpolator(opening ? FOLDER_OPEN : FOLDER_CLOSE);
        folderAnimator.addUpdateListener(animation -> applyFolderProgress((float) animation.getAnimatedValue()));
        folderAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
            private boolean canceled;

            @Override
            public void onAnimationCancel(android.animation.Animator animation) {
                canceled = true;
            }

            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (!canceled && folderAnimator == animation && end != null) {
                    end.run();
                }
            }
        });
        folderAnimator.start();
    }

    private void applyFolderProgress(float t) {
        View panel = overlayPanel;
        View root = overlayView;
        if (panel == null || root == null) {
            return;
        }
        float clamped = Math.max(0f, Math.min(1f, t));
        root.setAlpha(1f);
        if (overlayDim != null) {
            overlayDim.setAlpha(clamped);
        }
        if (folderFromIcon) {
            panel.setScaleX(1f);
            panel.setScaleY(1f);
            panel.setTranslationX(0f);
            panel.setTranslationY(0f);
            panel.setAlpha(smoothStep(0.68f, 0.94f, clamped));
            layoutFolderMorph(clamped);
            if (overlaySource != null) {
                overlaySource.setAlpha(0f);
            }
        } else {
            float scaleX = folderFromScaleX + (1f - folderFromScaleX) * clamped;
            float scaleY = folderFromScaleY + (1f - folderFromScaleY) * clamped;
            panel.setAlpha(clamped);
            panel.setScaleX(scaleX);
            panel.setScaleY(scaleY);
            panel.setTranslationX(folderFromTx * (1f - clamped));
            panel.setTranslationY(folderFromTy * (1f - clamped));
            if (overlayGlass != null) {
                float visual = folderPlateRadius + (AndroidUtilities.dp(28) - folderPlateRadius) * clamped;
                float scale = Math.max(0.2f, Math.min(scaleX, scaleY));
                overlayGlass.setCornerRadius(visual / scale);
                panel.invalidateOutline();
            }
            if (overlaySource != null) {
                float hide = Math.max(0f, Math.min(1f, (clamped - 0.08f) / 0.28f));
                overlaySource.setAlpha(1f - hide);
            }
        }
        gridView.setPivotX(gridView.getWidth() / 2f);
        gridView.setPivotY(gridView.getHeight() / 2f);
        float gridScale = 1f - 0.045f * clamped;
        gridView.setScaleX(gridScale);
        gridView.setScaleY(gridScale);
        if (Build.VERSION.SDK_INT >= 31) {
            int blur = Math.round(AndroidUtilities.dp(16) * clamped);
            if (blur != folderBlurRadius) {
                folderBlurRadius = blur;
                if (blur <= 0) {
                    gridView.setRenderEffect(null);
                } else {
                    gridView.setRenderEffect(RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP));
                }
            }
        }
        applyOverlayIconProgress(clamped);
    }

    private void applyOverlayIconProgress(float t) {
        if (overlayRows == null) {
            return;
        }
        int total = 0;
        for (int r = 0; r < overlayRows.getChildCount(); r++) {
            View row = overlayRows.getChildAt(r);
            if (row instanceof ViewGroup) {
                total += ((ViewGroup) row).getChildCount();
            }
        }
        float step = total <= 1 ? 0f : Math.min(0.02f, 0.34f / (total - 1));
        int index = 0;
        for (int r = 0; r < overlayRows.getChildCount(); r++) {
            View row = overlayRows.getChildAt(r);
            if (!(row instanceof ViewGroup)) {
                continue;
            }
            ViewGroup group = (ViewGroup) row;
            for (int c = 0; c < group.getChildCount(); c++) {
                View icon = group.getChildAt(c);
                if (overlayIconsSettled || folderFromIcon) {
                    icon.setAlpha(1f);
                    icon.setScaleX(1f);
                    icon.setScaleY(1f);
                    index++;
                    continue;
                }
                float start = 0.32f + index * step;
                float iconT = t >= 0.999f ? 1f : Math.max(0f, Math.min(1f, (t - start) / 0.28f));
                icon.setAlpha(iconT);
                float iconScale = 0.84f + 0.16f * iconT;
                icon.setScaleX(iconScale);
                icon.setScaleY(iconScale);
                index++;
            }
        }
    }

    private void revealOverlayIcons() {
        overlayIconsSettled = true;
        if (overlayRows == null) {
            return;
        }
        for (int r = 0; r < overlayRows.getChildCount(); r++) {
            View row = overlayRows.getChildAt(r);
            if (!(row instanceof ViewGroup)) {
                continue;
            }
            ViewGroup group = (ViewGroup) row;
            for (int c = 0; c < group.getChildCount(); c++) {
                View icon = group.getChildAt(c);
                icon.setAlpha(1f);
                icon.setScaleX(1f);
                icon.setScaleY(1f);
            }
        }
    }

    private void fillOverlayRows(int panelWidth) {
        if (overlayRows == null) {
            return;
        }
        overlayRows.removeAllViews();
        int cell = Math.max(AndroidUtilities.dp(68), (panelWidth - AndroidUtilities.dp(24)) / 4);
        LinearLayout row = null;
        for (int i = 0; i < overlayMembers.size(); i++) {
            if (i % 4 == 0) {
                row = new LinearLayout(getContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.LEFT);
                row.setClipChildren(false);
                row.setClipToPadding(false);
                overlayRows.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(104)));
            }
            TLRPC.User user = overlayMembers.get(i);
            AppIconCell icon = new AppIconCell(getContext());
            icon.setTag(user);
            icon.setUser(user, unreadForUser(user.id));
            icon.setFresh(BotsFolderStoreCatalog.isFresh(user.id, state));
            if (editingLayout) {
                icon.setEditBadge(true);
                icon.setScaleX(0.94f);
                icon.setScaleY(0.94f);
            }
            icon.setOnClickListener(v -> {
                if (editingLayout) {
                    return;
                }
                closeOverlay(true);
                if (callback != null) {
                    noteOpened(user);
                    callback.onOpenBot(user);
                }
            });
            icon.setLongClickable(true);
            icon.setOnLongClickListener(v -> {
                if (editingLayout) {
                    beginExtract(user);
                    return true;
                }
                showAppMenu(user);
                return true;
            });
            row.addView(icon, new LinearLayout.LayoutParams(cell, AndroidUtilities.dp(104)));
        }
        if (overlayMembers.isEmpty()) {
            TextView empty = new TextView(getContext());
            empty.setText(BotsFolderStrings.emptyGroup());
            empty.setGravity(Gravity.CENTER);
            empty.setTextColor(0xEEFFFFFF);
            overlayRows.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(72)));
        }
    }

    private void startFolderDrag(TLRPC.User user) {
        folderDragUser = user;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private void moveFolderDrag(float rawX, float rawY) {
        if (folderDragUser == null || overlayPanel == null) {
            return;
        }
        if (!pointInside(overlayPanel, rawX, rawY)) {
            TLRPC.User user = folderDragUser;
            folderDragUser = null;
            beginExtract(user);
            moveExtract(rawX, rawY);
            return;
        }
        TLRPC.User target = overlayUserAt(rawX, rawY);
        if (target == null || target.id == folderDragUser.id) {
            return;
        }
        int from = indexOfOverlayUser(folderDragUser.id);
        int to = indexOfOverlayUser(target.id);
        if (from < 0 || to < 0 || from == to) {
            return;
        }
        TLRPC.User moved = overlayMembers.remove(from);
        overlayMembers.add(to, moved);
        int panelWidth = overlayPanel.getWidth() > 0 ? overlayPanel.getWidth() : AndroidUtilities.dp(320);
        fillOverlayRows(panelWidth);
    }

    private void finishFolderDrag(float rawX, float rawY) {
        if (extractingUser != null) {
            finishExtract(rawX, rawY);
            folderDragUser = null;
            return;
        }
        if (folderDragUser != null && overlayGroupId != null) {
            ArrayList<Long> order = new ArrayList<>();
            for (int i = 0; i < overlayMembers.size(); i++) {
                order.add(overlayMembers.get(i).id);
            }
            BotsFolderStoreCatalog.setOrder(overlayGroupId, order, state);
            BotsFolderStoreCatalog.save(currentAccount, state);
            adapter.rebuild();
        }
        folderDragUser = null;
    }

    private int indexOfOverlayUser(long id) {
        for (int i = 0; i < overlayMembers.size(); i++) {
            if (overlayMembers.get(i).id == id) {
                return i;
            }
        }
        return -1;
    }

    private TLRPC.User overlayUserAt(float rawX, float rawY) {
        if (overlayRows == null) {
            return null;
        }
        for (int r = 0; r < overlayRows.getChildCount(); r++) {
            View row = overlayRows.getChildAt(r);
            if (!(row instanceof LinearLayout)) {
                continue;
            }
            LinearLayout line = (LinearLayout) row;
            for (int i = 0; i < line.getChildCount(); i++) {
                View child = line.getChildAt(i);
                if (child.getTag() instanceof TLRPC.User && pointInside(child, rawX, rawY)) {
                    return (TLRPC.User) child.getTag();
                }
            }
        }
        return null;
    }

    private boolean pointInside(View view, float rawX, float rawY) {
        if (view == null || view.getWidth() <= 0) {
            return false;
        }
        int[] loc = new int[2];
        view.getLocationOnScreen(loc);
        return rawX >= loc[0] && rawX <= loc[0] + view.getWidth() && rawY >= loc[1] && rawY <= loc[1] + view.getHeight();
    }

    public void setAppSearch(String query, boolean active) {
        searchActive = active;
        searchQuery = query == null ? "" : query.trim();
        removeCallbacks(storeSearchRunnable);
        if (!active) {
            storeResults.clear();
            searchRequestId++;
            updateEmptyVisibility();
            layoutDock();
            return;
        }
        closeOverlay(false);
        adapter.reload();
        renderSearchResults();
        updateEmptyVisibility();
        layoutDock();
        if (searchQuery.length() > 0) {
            postDelayed(storeSearchRunnable, 280);
        } else {
            storeResults.clear();
        }
    }

    private void runStoreSearch() {
        final String query = searchQuery;
        if (!searchActive || query.length() == 0) {
            return;
        }
        final int requestId = ++searchRequestId;
        TLRPC.TL_contacts_search req = new TLRPC.TL_contacts_search();
        req.q = query;
        req.limit = 30;
        req.bots = true;
        ConnectionsManager.getInstance(currentAccount).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (requestId != searchRequestId || !searchActive || !query.equals(searchQuery)) {
                return;
            }
            storeResults.clear();
            if (response instanceof TLRPC.TL_contacts_found) {
                TLRPC.TL_contacts_found found = (TLRPC.TL_contacts_found) response;
                MessagesController.getInstance(currentAccount).putUsers(found.users, false);
                HashSet<Long> seen = new HashSet<>();
                for (int i = 0; i < adapter.apps.size(); i++) {
                    seen.add(adapter.apps.get(i).id);
                }
                addStoreUsers(found.my_results, seen);
                addStoreUsers(found.results, seen);
            }
            renderSearchResults();
        }));
    }

    private void addStoreUsers(ArrayList<TLRPC.Peer> peers, HashSet<Long> seen) {
        if (peers == null) {
            return;
        }
        for (int i = 0; i < peers.size(); i++) {
            TLRPC.Peer peer = peers.get(i);
            if (!(peer instanceof TLRPC.TL_peerUser)) {
                continue;
            }
            TLRPC.User user = MessagesController.getInstance(currentAccount).getUser(peer.user_id);
            if (user == null || !user.bot || seen.contains(user.id)) {
                continue;
            }
            seen.add(user.id);
            storeResults.add(user);
        }
    }

    private void renderSearchResults() {
        if (searchResults == null) {
            return;
        }
        searchResults.removeAllViews();
        if (searchResults.getParent() instanceof ScrollView) {
            ((ScrollView) searchResults.getParent()).scrollTo(0, 0);
        }
        ArrayList<TLRPC.User> mine = new ArrayList<>();
        String needle = searchQuery.toLowerCase(Locale.ROOT);
        for (int i = 0; i < adapter.apps.size(); i++) {
            TLRPC.User user = adapter.apps.get(i);
            if (needle.length() == 0 || appMatches(user, needle)) {
                mine.add(user);
            }
        }
        addSearchSection(BotsFolderStrings.myApps(), mine, true);
        if (searchQuery.length() > 0) {
            addSearchSection(BotsFolderStrings.inStore(), storeResults, false);
        }
        if (mine.isEmpty() && storeResults.isEmpty()) {
            TextView empty = new TextView(getContext());
            empty.setText(searchQuery.length() == 0 ? BotsFolderStrings.typeAppName() : BotsFolderStrings.nothingFound());
            empty.setTextColor(0xEEFFFFFF);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, AndroidUtilities.dp(28), 0, 0);
            searchResults.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private void addSearchSection(String title, ArrayList<TLRPC.User> users, boolean mine) {
        if (users.isEmpty()) {
            return;
        }
        TextView header = new TextView(getContext());
        header.setText(title);
        header.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        header.setTypeface(AndroidUtilities.bold());
        header.setTextColor(0xCCFFFFFF);
        header.setPadding(AndroidUtilities.dp(4), AndroidUtilities.dp(10), AndroidUtilities.dp(4), AndroidUtilities.dp(6));
        searchResults.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        for (int i = 0; i < users.size(); i++) {
            TLRPC.User user = users.get(i);
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(AndroidUtilities.dp(4), AndroidUtilities.dp(6), AndroidUtilities.dp(4), AndroidUtilities.dp(6));
            AppIconCell icon = new AppIconCell(getContext());
            icon.setUser(user, mine ? unreadForUser(user.id) : 0);
            icon.hideName();
            row.addView(icon, new LinearLayout.LayoutParams(AndroidUtilities.dp(64), AndroidUtilities.dp(64)));
            TextView name = new TextView(getContext());
            String label = UserObject.getUserName(user);
            if (!TextUtils.isEmpty(user.username)) {
                label = label + "\n@" + user.username;
            }
            name.setText(label);
            name.setTextColor(0xFFFFFFFF);
            name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            name.setPadding(AndroidUtilities.dp(8), 0, 0, 0);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.setOnClickListener(v -> {
                if (callback != null) {
                    if (mine) {
                        noteOpened(user);
                    }
                    callback.onOpenBot(user);
                }
            });
            searchResults.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private boolean appMatches(TLRPC.User user, String needle) {
        if (containsNeedle(UserObject.getUserName(user), needle)
                || containsNeedle(user.username, needle)
                || containsNeedle(user.first_name, needle)
                || containsNeedle(user.last_name, needle)) {
            return true;
        }
        if (user.usernames != null) {
            for (int i = 0; i < user.usernames.size(); i++) {
                TLRPC.TL_username username = user.usernames.get(i);
                if (username != null && containsNeedle(username.username, needle)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean containsNeedle(String value, String needle) {
        if (value == null || needle == null) {
            return false;
        }
        String haystack = value.toLowerCase(Locale.ROOT);
        if (haystack.contains(needle)) {
            return true;
        }
        return haystack.replace(" ", "").contains(needle.replace(" ", ""));
    }

    private void applyWallpaper() {
        // The chat list draws one full-screen wallpaper behind the header and the grid,
        // so this view stays transparent and does not crop a second copy.
        boolean wallpaper = BotsFolderViewHelper.isHomeWallpaperActive();
        wallpaperView.setVisibility(GONE);
        setBackgroundColor(wallpaper ? Color.TRANSPARENT : Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider));
    }

    public void refreshAppearance() {
        applyWallpaper();
        updateColors();
    }

    private void showShapePicker(String groupId) {
        closeOverlay(false);
        final String[] selected = {BotsFolderStoreCatalog.shape(groupId, state)};
        ArrayList<TLRPC.User> preview = new ArrayList<>();
        preview.addAll(adapter.members(groupId));
        if (preview.size() > 9) {
            preview.subList(9, preview.size()).clear();
        }
        Context context = getContext();
        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(0x99000000);
        root.setClickable(true);

        LinearLayout sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider));
        sheetBg.setCornerRadii(new float[]{
                AndroidUtilities.dp(28), AndroidUtilities.dp(28),
                AndroidUtilities.dp(28), AndroidUtilities.dp(28),
                0, 0, 0, 0
        });
        sheet.setBackground(sheetBg);
        sheet.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(8), AndroidUtilities.dp(16), AndroidUtilities.dp(24));
        sheet.setClickable(true);

        FrameLayout header = new FrameLayout(context);
        TextView cancel = new TextView(context);
        cancel.setText("✕");
        cancel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        cancel.setGravity(Gravity.CENTER);
        cancel.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        TextView headerTitle = new TextView(context);
        headerTitle.setText(BotsFolderStrings.editGroup());
        headerTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        headerTitle.setTypeface(AndroidUtilities.bold());
        headerTitle.setGravity(Gravity.CENTER);
        headerTitle.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        TextView done = new TextView(context);
        done.setText("✓");
        done.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        done.setGravity(Gravity.CENTER);
        done.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, resourcesProvider));
        header.addView(cancel, new FrameLayout.LayoutParams(AndroidUtilities.dp(40), AndroidUtilities.dp(40), Gravity.LEFT | Gravity.CENTER_VERTICAL));
        header.addView(headerTitle, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(40), Gravity.CENTER));
        header.addView(done, new FrameLayout.LayoutParams(AndroidUtilities.dp(40), AndroidUtilities.dp(40), Gravity.RIGHT | Gravity.CENTER_VERTICAL));
        sheet.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(44)));

        EditText name = new EditText(context);
        name.setText(BotsFolderStoreCatalog.title(groupId, state));
        name.setSingleLine(true);
        name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        name.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        name.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
        name.setBackgroundColor(Color.TRANSPARENT);
        name.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(10), AndroidUtilities.dp(12), AndroidUtilities.dp(10));
        GradientDrawable nameBg = new GradientDrawable();
        nameBg.setCornerRadius(AndroidUtilities.dp(14));
        nameBg.setColor(0x22FFFFFF);
        name.setBackground(nameBg);
        sheet.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout previewCard = new FrameLayout(context);
        GradientDrawable previewBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF7B6CFF, 0xFF4EA1FF});
        previewBg.setCornerRadius(AndroidUtilities.dp(22));
        previewCard.setBackground(previewBg);
        GroupFolderCell previewFolder = new GroupFolderCell(context);
        previewCard.addView(previewFolder, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(228));
        previewLp.topMargin = AndroidUtilities.dp(12);
        sheet.addView(previewCard, previewLp);

        TextView sizeLabel = new TextView(context);
        sizeLabel.setText(BotsFolderStrings.size());
        sizeLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        sizeLabel.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
        LinearLayout.LayoutParams sizeLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sizeLp.topMargin = AndroidUtilities.dp(14);
        sheet.addView(sizeLabel, sizeLp);

        LinearLayout sizes = new LinearLayout(context);
        sizes.setOrientation(LinearLayout.HORIZONTAL);
        sizes.setGravity(Gravity.CENTER);
        String[] shapeIds = {"compact", "large", "xxl"};
        String[] shapeNames = {BotsFolderStrings.sizeRegular(), BotsFolderStrings.sizeLarge(), "XXL"};
        SizeChoiceView[] sizeButtons = new SizeChoiceView[3];
        Runnable refreshPreview = () -> {
            previewFolder.setGroup(name.getText().toString(), preview, 0, selected[0], "square");
            int previewWidth = "xxl".equals(selected[0]) ? AndroidUtilities.dp(220) : "large".equals(selected[0]) ? AndroidUtilities.dp(180) : AndroidUtilities.dp(96);
            int previewHeight = "xxl".equals(selected[0]) ? AndroidUtilities.dp(210) : "large".equals(selected[0]) ? AndroidUtilities.dp(200) : AndroidUtilities.dp(100);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) previewFolder.getLayoutParams();
            lp.width = previewWidth;
            lp.height = previewHeight;
            lp.gravity = Gravity.CENTER;
            previewFolder.setLayoutParams(lp);
            ViewGroup.LayoutParams cardLp = previewCard.getLayoutParams();
            int cardHeight = Math.max(AndroidUtilities.dp(168), previewHeight + AndroidUtilities.dp(24));
            if (cardLp.height != cardHeight) {
                cardLp.height = cardHeight;
                previewCard.setLayoutParams(cardLp);
            }
            for (int i = 0; i < sizeButtons.length; i++) {
                sizeButtons[i].setChoice(shapeIds[i], shapeNames[i], shapeIds[i].equals(selected[0]), "square");
            }
        };
        for (int i = 0; i < 3; i++) {
            final String shape = shapeIds[i];
            SizeChoiceView button = new SizeChoiceView(context);
            sizeButtons[i] = button;
            button.setOnClickListener(v -> {
                selected[0] = shape;
                refreshPreview.run();
            });
            LinearLayout.LayoutParams buttonLp = new LinearLayout.LayoutParams(0, AndroidUtilities.dp(118), 1f);
            buttonLp.leftMargin = AndroidUtilities.dp(4);
            buttonLp.rightMargin = AndroidUtilities.dp(4);
            sizes.addView(button, buttonLp);
        }
        sheet.addView(sizes, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        refreshPreview.run();

        if (BotsFolderStoreCatalog.isCustomGroup(groupId, state) && adapter.members(groupId).isEmpty()) {
            TextView delete = new TextView(context);
            delete.setText(BotsFolderStrings.deleteFolder());
            delete.setGravity(Gravity.CENTER);
            delete.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            delete.setTextColor(0xFFE53935);
            delete.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(14), AndroidUtilities.dp(8), AndroidUtilities.dp(4));
            delete.setOnClickListener(v -> {
                BotsFolderStoreCatalog.removeCustomGroup(groupId, state);
                persistAndRefresh();
                closeOverlay();
            });
            sheet.addView(delete, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        cancel.setOnClickListener(v -> closeOverlay());
        done.setOnClickListener(v -> {
            state.shapes.put(groupId, selected[0]);
            state.forms.put(groupId, "square");
            BotsFolderStoreCatalog.setTitle(groupId, name.getText().toString(), state);
            persistAndRefresh();
            closeOverlay();
        });
        root.setOnClickListener(v -> closeOverlay());

        ScrollView sheetScroll = new ScrollView(context);
        sheetScroll.setFillViewport(false);
        sheetScroll.setClickable(true);
        sheetScroll.addView(sheet, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sheetScroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        overlayView = root;
        addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sheetScroll.post(() -> {
            if (overlayView != root || getHeight() <= 0) {
                return;
            }
            int limit = Math.max(AndroidUtilities.dp(280), getHeight() - chromeTopPadding - AndroidUtilities.dp(12));
            int height = Math.min(Math.max(sheet.getHeight(), sheetScroll.getHeight()), limit);
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) sheetScroll.getLayoutParams();
            if (lp.height != height) {
                lp.height = height;
                lp.gravity = Gravity.BOTTOM;
                sheetScroll.setLayoutParams(lp);
            }
        });
    }

    private void toggleEdit() {
        setEditing(!editingLayout);
        updateHeader();
    }

    private void finishDrag(View dragged) {
        if (dragged == null || adapter == null) {
            return;
        }
        int from = gridView.getChildAdapterPosition(dragged);
        Entry source = adapter.getEntry(from);
        if (source == null || source.type != Entry.APP || source.user == null) {
            applyEditingVisuals();
            return;
        }
        float dropX = dragged.getX() + dragged.getWidth() / 2f + gridView.getLeft();
        float dropY = dragged.getY() + dragged.getHeight() / 2f + gridView.getTop();
        if (dropOnDock(source.user, dropX, dropY)) {
            return;
        }
        View target = childUnder(dragged);
        if (target == null) {
            BotsFolderStoreCatalog.markPlaced(source.user.id, state);
            state.overrides.put(String.valueOf(source.user.id), BotsFolderStoreCatalog.HOME);
            persistAndRefresh();
            return;
        }
        int to = gridView.getChildAdapterPosition(target);
        Entry dest = adapter.getEntry(to);
        if (dest == null || dest == source) {
            applyEditingVisuals();
            return;
        }
        if (dest.type == Entry.GROUP && dest.groupId != null) {
            BotsFolderStoreCatalog.markPlaced(source.user.id, state);
            state.overrides.put(String.valueOf(source.user.id), dest.groupId);
            persistAndRefresh();
            return;
        }
        if (dest.type == Entry.APP && dest.user != null && dest.user.id != source.user.id) {
            String groupId = BotsFolderStoreCatalog.newCustomGroupId();
            state.customGroups.add(new BotsFolderStoreCatalog.Group(groupId, BotsFolderStrings.folder(), true));
            BotsFolderStoreCatalog.markPlaced(source.user.id, state);
            BotsFolderStoreCatalog.markPlaced(dest.user.id, state);
            state.overrides.put(String.valueOf(source.user.id), groupId);
            state.overrides.put(String.valueOf(dest.user.id), groupId);
            persistAndRefresh();
            return;
        }
        applyEditingVisuals();
    }

    private View childUnder(View dragged) {
        float cx = dragged.getX() + dragged.getWidth() / 2f;
        float cy = dragged.getY() + dragged.getHeight() / 2f;
        for (int i = 0; i < gridView.getChildCount(); i++) {
            View child = gridView.getChildAt(i);
            if (child == dragged) {
                continue;
            }
            if (cx >= child.getX() && cx <= child.getX() + child.getWidth() && cy >= child.getY() && cy <= child.getY() + child.getHeight()) {
                return child;
            }
        }
        return null;
    }

    private void persistAndRefresh() {
        BotsFolderStoreCatalog.save(currentAccount, state);
        if (openGroupId != null && !BotsFolderStoreCatalog.hasGroup(openGroupId, state)) {
            openGroupId = null;
        }
        adapter.rebuild();
        updateHeader();
        applyEditingVisuals();
    }

    private Context dialogContext() {
        Context context = getContext();
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) {
                return context;
            }
            context = ((ContextWrapper) context).getBaseContext();
        }
        return getContext();
    }

    private ArrayList<Long> dockIds() {
        ArrayList<Long> result = new ArrayList<>();
        if (state.dock == null) {
            return result;
        }
        for (Long id : state.dock) {
            if (adapter.userById(id) != null) {
                result.add(id);
            }
            if (result.size() == DOCK_LIMIT) {
                break;
            }
        }
        return result;
    }

    private void noteOpened(TLRPC.User user) {
        if (user == null) {
            return;
        }
        boolean wasFresh = BotsFolderStoreCatalog.isFresh(user.id, state);
        BotsFolderStoreCatalog.markOpened(user.id, state);
        BotsFolderStoreCatalog.save(currentAccount, state);
        if (wasFresh && adapter != null) {
            adapter.rebuild();
        }
    }

    private int unreadForUser(long userId) {
        TLRPC.Dialog dialog = MessagesController.getInstance(currentAccount).dialogs_dict.get(userId);
        if (dialog == null) {
            return 0;
        }
        int count = dialog.unread_count;
        if (count <= 0 && dialog.unread_mark) {
            return 1;
        }
        return Math.max(0, count);
    }

    private class HomeGridLayoutManager extends RecyclerView.LayoutManager {
        private int scrollOffset;
        private int contentHeight;

        @Override
        public RecyclerView.LayoutParams generateDefaultLayoutParams() {
            return new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(CELL_HEIGHT_DP));
        }

        @Override
        public boolean canScrollVertically() {
            return true;
        }

        void scrollToOffset(int offset) {
            int max = Math.max(0, contentHeight - getHeight());
            scrollOffset = Math.max(0, Math.min(max, offset));
            requestLayout();
        }

        @Override
        public void onLayoutChildren(RecyclerView.Recycler recycler, RecyclerView.State state) {
            detachAndScrapAttachedViews(recycler);
            if (adapter == null || getItemCount() == 0 || getWidth() == 0) {
                contentHeight = 0;
                return;
            }
            int width = getWidth() - getPaddingLeft() - getPaddingRight();
            int columnWidth = Math.max(1, width / COLUMNS);
            int cellHeight = AndroidUtilities.dp(CELL_HEIGHT_DP);
            boolean[] occupied = new boolean[Math.max(COLUMNS, getItemCount() * COLUMNS * 2)];
            int cursor = 0;
            int maxBottom = 0;
            for (int position = 0; position < getItemCount(); position++) {
                Entry entry = adapter.getEntry(position);
                int span = 1;
                int rows = 1;
                if (entry != null && entry.type == Entry.GROUP) {
                    span = Math.max(1, Math.min(COLUMNS, BotsFolderStoreCatalog.span(entry.groupId, BotsFolderStoreView.this.state)));
                    rows = Math.max(1, BotsFolderStoreCatalog.stackRows(entry.groupId, entry.preview == null ? 0 : entry.preview.size(), BotsFolderStoreView.this.state));
                } else if (entry != null && entry.type == Entry.HEADER) {
                    span = COLUMNS;
                }
                while (true) {
                    if (cursor + rows * COLUMNS >= occupied.length) {
                        occupied = java.util.Arrays.copyOf(occupied, occupied.length + COLUMNS * 4);
                    }
                    int column = cursor % COLUMNS;
                    if (column + span > COLUMNS) {
                        cursor += COLUMNS - column;
                        continue;
                    }
                    boolean free = true;
                    for (int row = 0; row < rows && free; row++) {
                        for (int col = 0; col < span; col++) {
                            if (occupied[cursor + row * COLUMNS + col]) {
                                free = false;
                                break;
                            }
                        }
                    }
                    if (free) {
                        break;
                    }
                    cursor++;
                }
                for (int row = 0; row < rows; row++) {
                    for (int col = 0; col < span; col++) {
                        occupied[cursor + row * COLUMNS + col] = true;
                    }
                }
                int column = cursor % COLUMNS;
                int row = cursor / COLUMNS;
                int left = getPaddingLeft() + column * columnWidth;
                int top = getPaddingTop() + row * cellHeight - scrollOffset;
                int childWidth = columnWidth * span;
                int childHeight = cellHeight * rows;
                View child = recycler.getViewForPosition(position);
                addView(child);
                child.measure(
                        View.MeasureSpec.makeMeasureSpec(childWidth, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(childHeight, View.MeasureSpec.EXACTLY));
                layoutDecorated(child, left, top, left + childWidth, top + childHeight);
                maxBottom = Math.max(maxBottom, getPaddingTop() + (row + rows) * cellHeight);
                cursor += span;
            }
            contentHeight = maxBottom + getPaddingBottom();
            int maxScroll = Math.max(0, contentHeight - getHeight());
            if (scrollOffset > maxScroll) {
                scrollOffset = maxScroll;
            }
        }

        @Override
        public int scrollVerticallyBy(int dy, RecyclerView.Recycler recycler, RecyclerView.State state) {
            int max = Math.max(0, contentHeight - getHeight());
            int next = Math.max(0, Math.min(max, scrollOffset + dy));
            int consumed = next - scrollOffset;
            if (consumed != 0) {
                scrollOffset = next;
                offsetChildrenVertical(-consumed);
            }
            return consumed;
        }

        @Override
        public int computeVerticalScrollOffset(RecyclerView.State state) {
            return scrollOffset;
        }

        @Override
        public int computeVerticalScrollRange(RecyclerView.State state) {
            return Math.max(contentHeight, getHeight());
        }

        @Override
        public int computeVerticalScrollExtent(RecyclerView.State state) {
            return getHeight();
        }

        @Override
        public void scrollToPosition(int position) {
            scrollToOffset(0);
        }
    }

    private static class Entry {
        static final int HEADER = 0;
        static final int APP = 1;
        static final int GROUP = 2;
        static final int SPACER = 3;
        static final int HOLD = 4;

        final int type;
        String title;
        TLRPC.User user;
        String groupId;
        ArrayList<TLRPC.User> preview;
        int unread;

        Entry(int type) {
            this.type = type;
        }
    }

    private class GridAdapter extends RecyclerListView.SelectionAdapter {
        private final ArrayList<TLRPC.User> apps = new ArrayList<>();
        private final ArrayList<Entry> entries = new ArrayList<>();
        private final HashMap<Long, TLRPC.User> users = new HashMap<>();

        void reload() {
            apps.clear();
            users.clear();
            HashSet<Long> seen = new HashSet<>();
            MessagesController mc = MessagesController.getInstance(currentAccount);

            ArrayList<TLRPC.TL_topPeer> webapps = MediaDataController.getInstance(currentAccount).webapps;
            if (webapps != null) {
                for (int i = 0; i < webapps.size(); i++) {
                    long dialogId = DialogObject.getPeerDialogId(webapps.get(i).peer);
                    TLRPC.User user = mc.getUser(dialogId);
                    if (user == null || !user.bot || seen.contains(user.id) || BotsFolderStoreCatalog.isHiddenApp(user.id, state)) {
                        continue;
                    }
                    seen.add(user.id);
                    apps.add(user);
                    users.put(user.id, user);
                }
            }

            ArrayList<TLRPC.Dialog> dialogs = mc.getDialogs(0);
            if (dialogs != null) {
                for (int i = 0; i < dialogs.size(); i++) {
                    TLRPC.Dialog d = dialogs.get(i);
                    if (d == null || d.id <= 0) {
                        continue;
                    }
                    TLRPC.User user = mc.getUser(d.id);
                    if (user == null || !user.bot || seen.contains(user.id) || BotsFolderStoreCatalog.isHiddenApp(user.id, state)) {
                        continue;
                    }
                    seen.add(user.id);
                    apps.add(user);
                    users.put(user.id, user);
                }
            }
            ArrayList<Long> visibleIds = new ArrayList<>();
            for (int i = 0; i < apps.size(); i++) {
                visibleIds.add(apps.get(i).id);
            }
            if (BotsFolderStoreCatalog.noteVisibleApps(visibleIds, state)) {
                BotsFolderStoreCatalog.save(currentAccount, state);
            }
            rebuild();
        }

        void rebuild() {
            entries.clear();
            if (openGroupId != null) {
                for (TLRPC.User user : members(openGroupId)) {
                    Entry entry = new Entry(Entry.APP);
                    entry.user = user;
                    entries.add(entry);
                }
            } else {
                ArrayList<Entry> groups = new ArrayList<>();
                for (BotsFolderStoreCatalog.Group group : BotsFolderStoreCatalog.groups(state)) {
                    ArrayList<TLRPC.User> members = members(group.id);
                    if (members.isEmpty() && !group.custom) {
                        continue;
                    }
                    if (members.size() == 1) {
                        Entry single = new Entry(Entry.APP);
                        single.user = members.get(0);
                        groups.add(single);
                        continue;
                    }
                    Entry entry = new Entry(Entry.GROUP);
                    entry.groupId = group.id;
                    entry.title = BotsFolderStoreCatalog.title(group.id, state);
                    entry.preview = new ArrayList<>();
                    int unread = 0;
                    for (int i = 0; i < members.size(); i++) {
                        unread += unreadForUser(members.get(i).id);
                        if (entry.preview.size() < 9) {
                            entry.preview.add(members.get(i));
                        }
                    }
                    entry.unread = unread;
                    groups.add(entry);
                }
                for (TLRPC.User user : apps) {
                    if (isDocked(user.id)) {
                        continue;
                    }
                    if (!BotsFolderStoreCatalog.HOME.equals(BotsFolderStoreCatalog.groupId(user, state))) {
                        continue;
                    }
                    boolean already = false;
                    for (int i = 0; i < groups.size(); i++) {
                        Entry existing = groups.get(i);
                        if (existing.type == Entry.APP && existing.user != null && existing.user.id == user.id) {
                            already = true;
                            break;
                        }
                    }
                    if (already) {
                        continue;
                    }
                    Entry app = new Entry(Entry.APP);
                    app.user = user;
                    groups.add(app);
                }
                ArrayList<Entry> ordered = orderHomeEntries(groups);
                if (editingLayout) {
                    int extra = COLUMNS - (ordered.size() % COLUMNS);
                    if (extra == COLUMNS) {
                        extra = 0;
                    }
                    extra += COLUMNS;
                    for (int i = 0; i < extra; i++) {
                        ordered.add(new Entry(Entry.SPACER));
                    }
                }
                placeHomeEntries(ordered, new ArrayList<Entry>());
            }
            notifyDataSetChanged();
            layoutDock();
        }

        private void placeHomeEntries(ArrayList<Entry> groups, ArrayList<Entry> loose) {
            ArrayList<Entry> items = new ArrayList<>();
            items.addAll(groups);
            items.addAll(loose);
            ArrayList<Entry> grid = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                Entry item = items.get(i);
                int span = 1;
                int rows = 1;
                if (item.type == Entry.GROUP) {
                    span = Math.max(1, Math.min(COLUMNS, BotsFolderStoreCatalog.span(item.groupId, state)));
                    rows = BotsFolderStoreCatalog.stackRows(item.groupId, item.preview == null ? 0 : item.preview.size(), state);
                }
                int slot = firstFit(grid, span, rows);
                while (grid.size() <= slot + (rows - 1) * COLUMNS + span - 1) {
                    grid.add(null);
                }
                grid.set(slot, item);
                for (int r = 0; r < rows; r++) {
                    for (int c = 0; c < span; c++) {
                        int index = slot + r * COLUMNS + c;
                        while (grid.size() <= index) {
                            grid.add(null);
                        }
                        if (r == 0 && c == 0) {
                            continue;
                        }
                        Entry hold = new Entry(Entry.HOLD);
                        hold.groupId = item.groupId;
                        grid.set(index, hold);
                    }
                }
            }
            for (int i = 0; i < grid.size(); i++) {
                Entry cell = grid.get(i);
                if (cell != null && cell.type == Entry.HOLD) {
                    continue;
                }
                entries.add(cell == null ? new Entry(Entry.SPACER) : cell);
            }
        }

        private int firstFit(ArrayList<Entry> grid, int span, int rows) {
            int slot = 0;
            while (true) {
                int col = slot % COLUMNS;
                if (col + span > COLUMNS) {
                    slot += COLUMNS - col;
                    continue;
                }
                boolean free = true;
                for (int r = 0; r < rows && free; r++) {
                    for (int c = 0; c < span; c++) {
                        int index = slot + r * COLUMNS + c;
                        if (index < grid.size() && grid.get(index) != null) {
                            free = false;
                            break;
                        }
                    }
                }
                if (free) {
                    return slot;
                }
                slot++;
            }
        }

        private ArrayList<TLRPC.User> members(String groupId) {
            ArrayList<TLRPC.User> result = new ArrayList<>();
            for (TLRPC.User user : apps) {
                if (isDocked(user.id)) {
                    continue;
                }
                if (groupId.equals(BotsFolderStoreCatalog.groupId(user, state))) {
                    result.add(user);
                }
            }
            BotsFolderStoreCatalog.sortMembers(groupId, result, state, BotsFolderStoreView.this::unreadForUser);
            return result;
        }

        TLRPC.User userById(long id) {
            return users.get(id);
        }

        Entry getEntry(int position) {
            if (position < 0 || position >= entries.size()) {
                return null;
            }
            return entries.get(position);
        }

        TLRPC.User getItem(int position) {
            Entry entry = getEntry(position);
            return entry == null ? null : entry.user;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            Entry entry = getEntry(holder.getAdapterPosition());
            return entry != null && entry.type != Entry.HEADER && entry.type != Entry.SPACER && entry.type != Entry.HOLD;
        }

        @Override
        public int getItemViewType(int position) {
            Entry entry = getEntry(position);
            if (entry != null && entry.type == Entry.HOLD) {
                return Entry.SPACER;
            }
            return entry == null ? Entry.APP : entry.type;
        }

        @Override
        public int getItemCount() {
            return entries.size();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view;
            if (viewType == Entry.HEADER) {
                view = new SectionHeaderCell(parent.getContext());
            } else if (viewType == Entry.GROUP) {
                view = new GroupFolderCell(parent.getContext());
            } else if (viewType == Entry.SPACER) {
                view = new View(parent.getContext());
                view.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(CELL_HEIGHT_DP)));
            } else {
                view = new AppIconCell(parent.getContext());
            }
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Entry entry = entries.get(position);
            if (entry.type == Entry.HEADER) {
                ((SectionHeaderCell) holder.itemView).setTitle(entry.title);
            } else if (entry.type == Entry.GROUP) {
                ((GroupFolderCell) holder.itemView).setGroup(entry.title, entry.preview, entry.unread, BotsFolderStoreCatalog.shape(entry.groupId, state), BotsFolderStoreCatalog.form(entry.groupId, state), BotsFolderStoreCatalog.groupHasFresh(entry.preview, state));
                holder.itemView.setTranslationZ("stack".equals(BotsFolderStoreCatalog.form(entry.groupId, state)) ? AndroidUtilities.dp(2) : 0);
                applyEditingVisual(holder.itemView, position, SystemClock.uptimeMillis());
            } else if (entry.type == Entry.APP && entry.user != null) {
                ((AppIconCell) holder.itemView).setUser(entry.user, unreadForUser(entry.user.id));
                ((AppIconCell) holder.itemView).setFresh(BotsFolderStoreCatalog.isFresh(entry.user.id, state));
                applyEditingVisual(holder.itemView, position, SystemClock.uptimeMillis());
            }
        }
    }

    private class GridPlaceholderView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        GridPlaceholderView(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if ((!editingLayout && homeDragUser == null && homeDragGroupId == null && extractingUser == null) || gridView.getWidth() == 0) {
                return;
            }
            paint.setStrokeWidth(Math.max(1f, AndroidUtilities.dp(1)));
            int icon = AndroidUtilities.dp(60);
            int iconTop = AndroidUtilities.dp(6);
            for (int i = 0; i < gridView.getChildCount(); i++) {
                View child = gridView.getChildAt(i);
                int position = gridView.getChildAdapterPosition(child);
                float left;
                float top;
                float right;
                float bottom;
                float radius;
                if (child instanceof AppIconCell) {
                    left = gridView.getLeft() + child.getX() + (child.getWidth() - icon) / 2f;
                    top = gridView.getTop() + child.getY() + iconTop;
                    right = left + icon;
                    bottom = top + icon;
                    radius = Math.round(icon * 0.25f);
                } else if (child instanceof GroupFolderCell) {
                    GroupFolderCell group = (GroupFolderCell) child;
                    left = gridView.getLeft() + child.getX() + group.plateLeft();
                    top = gridView.getTop() + child.getY() + group.plateTop();
                    right = left + group.plateWidth();
                    bottom = top + group.plateHeight();
                    radius = group.plateRadius();
            } else {
                Entry slotEntry = adapter.getEntry(position);
                if (slotEntry != null && slotEntry.type == Entry.HOLD) {
                    continue;
                }
                left = gridView.getLeft() + child.getX() + (child.getWidth() - icon) / 2f;
                top = gridView.getTop() + child.getY() + iconTop;
                right = left + icon;
                bottom = top + icon;
                radius = Math.round(icon * 0.25f);
            }
            rect.set(Math.round(left), Math.round(top), Math.round(right), Math.round(bottom));
            drawSlot(canvas, rect, radius, position == highlightCell || position == originCell);
            }
        }

        private void drawSlot(Canvas canvas, RectF slot, float radius, boolean hot) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(hot ? 0x3DFFFFFF : 0x1AFFFFFF);
            canvas.drawRoundRect(slot, radius, radius, paint);
        }
    }

    private class SizeChoiceView extends FrameLayout {
        private final View diagram;
        private final TextView label;
        private String size = "compact";
        private String form = "square";
        private boolean selected;

        SizeChoiceView(Context context) {
            super(context);
            diagram = new View(context) {
                private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final RectF rect = new RectF();

                @Override
                protected void onDraw(Canvas canvas) {
                    paint.setColor(selected ? 0xFF2F6BFF : 0xFFD0D3D8);
                    float w = getWidth();
                    float h = getHeight();
                    float pad = AndroidUtilities.dp(10);
                    if ("stack".equals(form)) {
                        int rows = "xxl".equals(size) ? 4 : "large".equals(size) ? 3 : 2;
                        int icons = "compact".equals(size) ? 2 : 4;
                        float gap = AndroidUtilities.dp(3);
                        float plateW = Math.min(w - pad * 2, AndroidUtilities.dp(28));
                        float plateH = Math.min(h - pad * 2, rows * AndroidUtilities.dp(16) + (rows - 1) * gap);
                        float left = (w - plateW) / 2f;
                        float top = (h - plateH) / 2f;
                        rect.set(left, top, left + plateW, top + plateH);
                        canvas.drawRoundRect(rect, AndroidUtilities.dp(8), AndroidUtilities.dp(8), paint);
                        paint.setColor(selected ? 0xFFFFFFFF : 0xFF8E8E93);
                        float icon = Math.min(plateW - AndroidUtilities.dp(8), (plateH - AndroidUtilities.dp(8) - gap * (icons - 1)) / icons);
                        float iconLeft = left + (plateW - icon) / 2f;
                        float iconTop = top + (plateH - (icon * icons + gap * (icons - 1))) / 2f;
                        for (int row = 0; row < icons; row++) {
                            rect.set(iconLeft, iconTop + row * (icon + gap), iconLeft + icon, iconTop + row * (icon + gap) + icon);
                            canvas.drawRoundRect(rect, icon * 0.28f, icon * 0.28f, paint);
                        }
                        return;
                    }
                    if ("xxl".equals(size)) {
                        float gap = AndroidUtilities.dp(4);
                        float cell = (Math.min(w, h) - pad * 2 - gap * 2) / 3f;
                        for (int row = 0; row < 3; row++) {
                            for (int col = 0; col < 3; col++) {
                                float left = (w - cell * 3 - gap * 2) / 2f + col * (cell + gap);
                                float top = (h - cell * 3 - gap * 2) / 2f + row * (cell + gap);
                                rect.set(left, top, left + cell, top + cell);
                                canvas.drawRoundRect(rect, cell * 0.28f, cell * 0.28f, paint);
                            }
                        }
                    } else if ("large".equals(size)) {
                        float gap = AndroidUtilities.dp(5);
                        float cell = (Math.min(w, h) - pad * 2 - gap) / 2f;
                        float originX = (w - cell * 2 - gap) / 2f;
                        float originY = (h - cell * 2 - gap) / 2f;
                        for (int row = 0; row < 2; row++) {
                            for (int col = 0; col < 2; col++) {
                                float left = originX + col * (cell + gap);
                                float top = originY + row * (cell + gap);
                                if (row == 1 && col == 1) {
                                    float miniGap = AndroidUtilities.dp(2);
                                    float mini = (cell - miniGap) / 2f;
                                    for (int mr = 0; mr < 2; mr++) {
                                        for (int mc = 0; mc < 2; mc++) {
                                            rect.set(left + mc * (mini + miniGap), top + mr * (mini + miniGap), left + mc * (mini + miniGap) + mini, top + mr * (mini + miniGap) + mini);
                                            canvas.drawRoundRect(rect, mini * 0.28f, mini * 0.28f, paint);
                                        }
                                    }
                                } else {
                                    rect.set(left, top, left + cell, top + cell);
                                    canvas.drawRoundRect(rect, cell * 0.28f, cell * 0.28f, paint);
                                }
                            }
                        }
                    } else {
                        float side = Math.min(w, h) - pad * 2;
                        float left = (w - side) / 2f;
                        float top = (h - side) / 2f;
                        rect.set(left, top, left + side, top + side);
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(AndroidUtilities.dp(2));
                        canvas.drawRoundRect(rect, side * 0.22f, side * 0.22f, paint);
                        paint.setStyle(Paint.Style.FILL);
                        float gap = side * 0.08f;
                        float cell = (side - gap * 4) / 3f;
                        for (int row = 0; row < 3; row++) {
                            for (int col = 0; col < 3; col++) {
                                float x = left + gap + col * (cell + gap);
                                float y = top + gap + row * (cell + gap);
                                rect.set(x, y, x + cell, y + cell);
                                canvas.drawRoundRect(rect, cell * 0.25f, cell * 0.25f, paint);
                            }
                        }
                    }
                }
            };
            addView(diagram, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(84), Gravity.TOP));
            label = new TextView(context);
            label.setGravity(Gravity.CENTER);
            label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            addView(label, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(28), Gravity.BOTTOM));
        }

        void setChoice(String size, String title, boolean selected) {
            setChoice(size, title, selected, "square");
        }

        void setChoice(String size, String title, boolean selected, String form) {
            this.size = size;
            this.form = form == null ? "square" : form;
            this.selected = selected;
            label.setText(title);
            label.setTextColor(selected ? 0xFF2F6BFF : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(AndroidUtilities.dp(18));
            bg.setColor(Theme.getColor(Theme.key_windowBackgroundGray, resourcesProvider));
            bg.setStroke(AndroidUtilities.dp(selected ? 2 : 0), 0xFF2F6BFF);
            setBackground(bg);
            diagram.invalidate();
        }
    }

    private class SectionHeaderCell extends FrameLayout {
        private final TextView titleView;

        SectionHeaderCell(Context context) {
            super(context);
            titleView = new TextView(context);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            titleView.setTypeface(AndroidUtilities.bold());
            addView(titleView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER_VERTICAL, 4, 0, 4, 0));
            applyTheme();
        }

        void applyTheme() {
            titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
        }

        void setTitle(String title) {
            applyTheme();
            titleView.setText(title);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(28), MeasureSpec.EXACTLY));
        }
    }

    private class GroupFolderCell extends FrameLayout {
        private final View plate;
        private final BackupImageView[] images = new BackupImageView[9];
        private final AvatarDrawable[] avatars = new AvatarDrawable[9];
        private final TextView nameView;
        private final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint badgeTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF badgeRect = new RectF();
        private final RectF plateRect = new RectF();
        private final Paint platePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int unreadCount;
        private boolean freshMark;
        private String shape = "compact";
        private String form = "square";
        private int stackRows = 1;
        private boolean editBadge;
        private final Paint editBadgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        GroupFolderCell(Context context) {
            super(context);
            setWillNotDraw(false);
            setClipChildren(false);
            plate = new View(context);
            addView(plate, LayoutHelper.createFrame(64, 64, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            for (int i = 0; i < 9; i++) {
                images[i] = new BackupImageView(context);
                images[i].setRoundRadius(AndroidUtilities.dp(8));
                avatars[i] = new AvatarDrawable();
                addView(images[i], LayoutHelper.createFrame(16, 16, Gravity.TOP | Gravity.LEFT));
            }
            nameView = new TextView(context);
            nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
            nameView.setGravity(Gravity.CENTER_HORIZONTAL);
            nameView.setMaxLines(2);
            nameView.setEllipsize(TextUtils.TruncateAt.END);
            addView(nameView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 4, 68, 4, 0));
            badgeTextPaint.setTypeface(Typeface.DEFAULT_BOLD);
            badgeTextPaint.setTextAlign(Paint.Align.CENTER);
            badgeTextPaint.setTextSize(AndroidUtilities.dp(11));
            applyTheme();
        }

        void applyTheme() {
            applyHomeLabel(nameView);
            int text = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
            boolean dark = Color.red(text) + Color.green(text) + Color.blue(text) > 380;
            platePaint.setColor(dark ? 0x33FFFFFF : 0x14000000);
            badgePaint.setColor(Theme.getColor(Theme.key_chats_unreadCounter, resourcesProvider));
            badgeTextPaint.setColor(Theme.getColor(Theme.key_chats_unreadCounterText, resourcesProvider));
            invalidate();
        }

        boolean plateContains(float x, float y) {
            return x >= plate.getLeft() && x <= plate.getRight() && y >= plate.getTop() && y <= plate.getBottom();
        }

        int plateLeft() {
            return plate.getLeft();
        }

        int plateTop() {
            return plate.getTop();
        }

        int plateWidth() {
            return plate.getWidth();
        }

        int plateHeight() {
            return plate.getHeight();
        }

        float plateRadius() {
            return "compact".equals(shape) ? AndroidUtilities.dp(16) : AndroidUtilities.dp(22);
        }

        void setGroup(String title, ArrayList<TLRPC.User> preview, int unread, String shape, String form) {
            setGroup(title, preview, unread, shape, form, false);
        }

        void setGroup(String title, ArrayList<TLRPC.User> preview, int unread, String shape, String form, boolean fresh) {
            applyTheme();
            unreadCount = unread;
            freshMark = fresh;
            this.shape = shape == null ? "compact" : shape;
            this.form = form == null ? "square" : form;
            stackRows = 1;
            if ("stack".equals(this.form)) {
                stackRows = "xxl".equals(this.shape) ? 4 : "large".equals(this.shape) ? 3 : 2;
            } else if ("large".equals(this.shape) || "xxl".equals(this.shape)) {
                stackRows = 2;
            }
            nameView.setText(title);
            requestLayout();
            int slots = "stack".equals(this.form) ? ("compact".equals(this.shape) ? 3 : 4) : "large".equals(this.shape) ? 7 : 9;
            for (int i = 0; i < 9; i++) {
                if (preview != null && i < preview.size() && i < slots) {
                    images[i].setVisibility(View.VISIBLE);
                    avatars[i].setInfo(currentAccount, preview.get(i));
                    images[i].setForUserOrChat(preview.get(i), avatars[i]);
                } else {
                    images[i].setVisibility(View.INVISIBLE);
                }
            }
            invalidate();
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int width = right - left;
            int plateSize;
            if ("xxl".equals(shape)) {
                plateSize = Math.min(width - AndroidUtilities.dp(24), AndroidUtilities.dp(168));
            } else if ("large".equals(shape)) {
                plateSize = Math.min(width - AndroidUtilities.dp(16), AndroidUtilities.dp(156));
            } else {
                plateSize = AndroidUtilities.dp(64);
            }
            int plateHeight = plateSize;
            if ("stack".equals(form)) {
                plateSize = Math.min(width - AndroidUtilities.dp(16), AndroidUtilities.dp(64));
                int spanHeight = Math.max(bottom - top, stackRows * AndroidUtilities.dp(CELL_HEIGHT_DP));
                plateHeight = Math.max(AndroidUtilities.dp(92), spanHeight - AndroidUtilities.dp(52));
            }
            int plateLeft = (width - plateSize) / 2;
            int plateTop = AndroidUtilities.dp(4);
            plate.layout(plateLeft, plateTop, plateLeft + plateSize, plateTop + plateHeight);
            nameView.layout(AndroidUtilities.dp(4), plateTop + plateHeight + AndroidUtilities.dp(4), width - AndroidUtilities.dp(4), bottom - top);
            if ("stack".equals(form)) {
                layoutStackIcons(plateLeft, plateTop, plateSize, plateHeight);
                return;
            }
            if ("large".equals(shape)) {
                layoutLargeIcons(plateLeft, plateTop, plateSize);
                return;
            }
            int pad = Math.max(AndroidUtilities.dp(7), Math.round(plateSize * 0.12f));
            int gap = Math.max(AndroidUtilities.dp(3), Math.round(plateSize * 0.06f));
            int mini = Math.max(AndroidUtilities.dp(12), (plateSize - pad * 2 - gap * 2) / 3);
            int radius = Math.max(AndroidUtilities.dp(4), mini / 4);
            for (int i = 0; i < 9; i++) {
                int column = i % 3;
                int row = i / 3;
                int x = plateLeft + pad + column * (mini + gap);
                int y = plateTop + pad + row * (mini + gap);
                images[i].setRoundRadius(radius);
                images[i].layout(x, y, x + mini, y + mini);
            }
        }

        private void layoutStackIcons(int plateLeft, int plateTop, int plateWidth, int plateHeight) {
            int pad = Math.max(AndroidUtilities.dp(8), Math.round(plateWidth * 0.14f));
            int gap = Math.max(AndroidUtilities.dp(5), Math.round(plateHeight * 0.05f));
            int count = 0;
            for (int i = 0; i < images.length; i++) {
                if (images[i].getVisibility() == View.VISIBLE) {
                    count++;
                }
            }
            count = Math.max(1, Math.min(4, count));
            int section = (plateHeight - pad * 2 - gap * (count - 1)) / count;
            int icon = Math.max(AndroidUtilities.dp(14), Math.min(plateWidth - pad * 2, section));
            int radius = Math.max(AndroidUtilities.dp(6), icon / 5);
            for (int i = 0; i < 9; i++) {
                if (i < count) {
                    int x = plateLeft + (plateWidth - icon) / 2;
                    int y = plateTop + pad + i * (section + gap) + (section - icon) / 2;
                    images[i].setRoundRadius(radius);
                    images[i].layout(x, y, x + icon, y + icon);
                } else {
                    images[i].layout(0, 0, 0, 0);
                }
            }
        }

        /** Enlarged folder: three large icons and a 2×2 cluster of four small icons. */
        private void layoutLargeIcons(int plateLeft, int plateTop, int plateSize) {
            int gap = Math.max(AndroidUtilities.dp(6), plateSize / 16);
            int big = (plateSize - gap * 3) / 2;
            int bigRadius = Math.max(AndroidUtilities.dp(8), big / 5);
            int[][] bigCells = {{0, 0}, {1, 0}, {0, 1}};
            for (int i = 0; i < 3; i++) {
                int x = plateLeft + gap + bigCells[i][0] * (big + gap);
                int y = plateTop + gap + bigCells[i][1] * (big + gap);
                images[i].setRoundRadius(bigRadius);
                images[i].layout(x, y, x + big, y + big);
            }
            int quadLeft = plateLeft + gap + big + gap;
            int quadTop = plateTop + gap + big + gap;
            int miniGap = Math.max(AndroidUtilities.dp(3), big / 12);
            int mini = Math.max(AndroidUtilities.dp(12), (big - miniGap) / 2);
            int miniRadius = Math.max(AndroidUtilities.dp(3), mini / 4);
            for (int i = 0; i < 4; i++) {
                int column = i % 2;
                int row = i / 2;
                int x = quadLeft + column * (mini + miniGap);
                int y = quadTop + row * (mini + miniGap);
                images[3 + i].setRoundRadius(miniRadius);
                images[3 + i].layout(x, y, x + mini, y + mini);
            }
            images[7].layout(0, 0, 0, 0);
            images[8].layout(0, 0, 0, 0);
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            plateRect.set(plate.getLeft(), plate.getTop(), plate.getRight(), plate.getBottom());
            float radius = "compact".equals(shape) ? AndroidUtilities.dp(16) : AndroidUtilities.dp(22);
            canvas.drawRoundRect(plateRect, radius, radius, platePaint);
            boolean dark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
            platePaint.setColor(dark ? 0x33FFFFFF : 0x14000000);
            super.dispatchDraw(canvas);
            if (editBadge) {
                editBadgePaint.setStyle(Paint.Style.FILL);
                editBadgePaint.setColor(0xCCF2F2F2);
                float editRadius = AndroidUtilities.dp(8);
                float cx = plate.getLeft() + editRadius;
                float cy = plate.getTop() + editRadius;
                canvas.drawCircle(cx, cy, editRadius, editBadgePaint);
                editBadgePaint.setColor(0xFF5C5C5C);
                editBadgePaint.setStyle(Paint.Style.STROKE);
                editBadgePaint.setStrokeWidth(AndroidUtilities.dp(1.6f));
                canvas.drawLine(cx - AndroidUtilities.dp(3), cy, cx + AndroidUtilities.dp(3), cy, editBadgePaint);
                editBadgePaint.setStyle(Paint.Style.FILL);
            }
            if (unreadCount <= 0) {
                if (freshMark) {
                    badgePaint.setColor(0xFF2AABEE);
                    canvas.drawCircle(plate.getRight() - AndroidUtilities.dp(4), plate.getTop() + AndroidUtilities.dp(4), AndroidUtilities.dp(5), badgePaint);
                    badgePaint.setColor(Theme.getColor(Theme.key_chats_unreadCounter, resourcesProvider));
                }
                return;
            }
            String text = unreadCount > 99 ? "99+" : String.valueOf(unreadCount);
            float textW = badgeTextPaint.measureText(text);
            float h = AndroidUtilities.dp(18);
            float w = Math.max(h, textW + AndroidUtilities.dp(10));
            float cx = plate.getRight() - AndroidUtilities.dp(2);
            float cy = plate.getTop() + AndroidUtilities.dp(2);
            badgeRect.set(cx - w, cy, cx, cy + h);
            canvas.drawRoundRect(badgeRect, h / 2f, h / 2f, badgePaint);
            float textY = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f;
            canvas.drawText(text, badgeRect.centerX(), textY, badgeTextPaint);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int height = Math.max(1, stackRows) * CELL_HEIGHT_DP;
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(height), MeasureSpec.EXACTLY));
        }

        void setEditBadge(boolean show) {
            if (editBadge == show) {
                return;
            }
            editBadge = show;
            invalidate();
        }

        boolean editBadgeContains(float x, float y) {
            if (!editBadge) {
                return false;
            }
            float cx = plate.getLeft() + AndroidUtilities.dp(8);
            float cy = plate.getTop() + AndroidUtilities.dp(8);
            float dx = x - cx;
            float dy = y - cy;
            return dx * dx + dy * dy <= AndroidUtilities.dp(16) * AndroidUtilities.dp(16);
        }
    }

    private class AppIconCell extends FrameLayout {
        private final BackupImageView imageView;
        private final AvatarDrawable avatarDrawable = new AvatarDrawable();
        private final TextView nameView;
        private final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint badgeTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF badgeRect = new RectF();
        private int unreadCount;
        private boolean freshMark;
        private long userId;
        private boolean editBadge;
        private final Paint editBadgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        AppIconCell(Context context) {
            super(context);
            setWillNotDraw(false);
            setClipToPadding(false);
            setClipChildren(false);

            imageView = new BackupImageView(context);
            imageView.setRoundRadius(Math.round(AndroidUtilities.dp(60) * 0.25f));
            addView(imageView, LayoutHelper.createFrame(60, 60, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 6, 0, 0));

            nameView = new TextView(context);
            nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
            nameView.setGravity(Gravity.CENTER_HORIZONTAL);
            nameView.setMaxLines(2);
            nameView.setEllipsize(TextUtils.TruncateAt.END);
            nameView.setLineSpacing(0, 0.95f);
            addView(nameView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 4, 72, 4, 0));

            badgeTextPaint.setTypeface(Typeface.DEFAULT_BOLD);
            badgeTextPaint.setTextAlign(Paint.Align.CENTER);
            badgeTextPaint.setTextSize(AndroidUtilities.dp(11));
            applyTheme();
        }

        void applyTheme() {
            applyHomeLabel(nameView);
            badgePaint.setColor(Theme.getColor(Theme.key_chats_unreadCounter, resourcesProvider));
            badgeTextPaint.setColor(Theme.getColor(Theme.key_chats_unreadCounterText, resourcesProvider));
            invalidate();
        }

        void setEditBadge(boolean show) {
            if (editBadge == show) {
                return;
            }
            editBadge = show;
            invalidate();
        }

        long userId() {
            return userId;
        }

        boolean editBadgeContains(float x, float y) {
            if (!editBadge || imageView.getVisibility() != VISIBLE) {
                return false;
            }
            float cx = imageView.getLeft() + AndroidUtilities.dp(8);
            float cy = imageView.getTop() + AndroidUtilities.dp(8);
            float dx = x - cx;
            float dy = y - cy;
            return dx * dx + dy * dy <= AndroidUtilities.dp(16) * AndroidUtilities.dp(16);
        }

        void setUnread(int unread) {
            if (unreadCount == unread) {
                return;
            }
            unreadCount = unread;
            invalidate();
        }

        void setFresh(boolean fresh) {
            if (freshMark == fresh) {
                return;
            }
            freshMark = fresh;
            invalidate();
        }

        void setUser(TLRPC.User user, int unread) {
            applyTheme();
            unreadCount = unread;
            userId = user == null ? 0 : user.id;
            avatarDrawable.setInfo(currentAccount, user);
            imageView.setForUserOrChat(user, avatarDrawable);
            String title = UserObject.getUserName(user);
            if (TextUtils.isEmpty(title) && user.username != null) {
                title = user.username;
            }
            nameView.setText(title);
            invalidate();
        }

        void setSingleLineName() {
            nameView.setMaxLines(1);
            nameView.setSingleLine(true);
        }

        void hideName() {
            nameView.setVisibility(GONE);
        }

        boolean iconContains(float x, float y) {
            return x >= imageView.getLeft() && x <= imageView.getRight() && y >= imageView.getTop() && y <= imageView.getBottom();
        }

        int iconLeft() {
            return imageView.getLeft();
        }

        int iconTop() {
            return imageView.getTop();
        }

        int iconWidth() {
            return imageView.getWidth();
        }

        int iconHeight() {
            return imageView.getHeight();
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (editBadge && imageView.getVisibility() == View.VISIBLE) {
                editBadgePaint.setColor(0xCCF2F2F2);
                float radius = AndroidUtilities.dp(7);
                canvas.drawCircle(imageView.getLeft() + AndroidUtilities.dp(8), imageView.getTop() + AndroidUtilities.dp(8), radius, editBadgePaint);
                editBadgePaint.setColor(0xFF5C5C5C);
                editBadgePaint.setStyle(Paint.Style.STROKE);
                editBadgePaint.setStrokeWidth(AndroidUtilities.dp(1.6f));
                float cx = imageView.getLeft() + AndroidUtilities.dp(8);
                float cy = imageView.getTop() + AndroidUtilities.dp(8);
                canvas.drawLine(cx - AndroidUtilities.dp(3), cy, cx + AndroidUtilities.dp(3), cy, editBadgePaint);
                editBadgePaint.setStyle(Paint.Style.FILL);
            }
            if (imageView.getVisibility() != View.VISIBLE) {
                return;
            }
            if (unreadCount <= 0) {
                if (freshMark) {
                    badgePaint.setColor(0xFF2AABEE);
                    canvas.drawCircle(imageView.getRight() - AndroidUtilities.dp(3), imageView.getTop() + AndroidUtilities.dp(3), AndroidUtilities.dp(5), badgePaint);
                    badgePaint.setColor(Theme.getColor(Theme.key_chats_unreadCounter, resourcesProvider));
                }
                return;
            }
            String text = unreadCount > 99 ? "99+" : String.valueOf(unreadCount);
            float textW = badgeTextPaint.measureText(text);
            float h = AndroidUtilities.dp(18);
            float w = Math.max(h, textW + AndroidUtilities.dp(10));
            float cx = imageView.getRight() - AndroidUtilities.dp(2);
            float cy = imageView.getTop() + AndroidUtilities.dp(2);
            badgeRect.set(cx - w, cy, cx, cy + h);
            canvas.drawRoundRect(badgeRect, h / 2f, h / 2f, badgePaint);
            float textY = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f;
            canvas.drawText(text, badgeRect.centerX(), textY, badgeTextPaint);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int height = MeasureSpec.getSize(heightMeasureSpec);
            if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY || height <= 0) {
                height = AndroidUtilities.dp(100);
            }
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        }
    }
}
