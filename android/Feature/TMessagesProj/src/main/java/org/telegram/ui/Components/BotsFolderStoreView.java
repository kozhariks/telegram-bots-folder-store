package org.telegram.ui.Components;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.InputType;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

/**
 * Home-screen style grid of Mini Apps for a Bots folder.
 * Tap → bot chat; long-press → Mini App.
 * Apps are grouped by purpose. Edit moves an app, pins it to the dock, or creates a group.
 */
public class BotsFolderStoreView extends FrameLayout implements NotificationCenter.NotificationCenterDelegate {

    public interface Callback {
        /** Open Mini App (long-press). */
        void onOpenBot(TLRPC.User bot);

        /** Open bot chat (short tap). */
        void onOpenBotChat(TLRPC.User bot);
    }

    private static final int COLUMNS = 4;
    private static final int DOCK_LIMIT = 4;
    private static final int HEADER_HEIGHT_DP = 36;

    private final Theme.ResourcesProvider resourcesProvider;
    private final int currentAccount;
    private final Callback callback;

    private final RecyclerListView gridView;
    private final GridAdapter adapter;
    private final TextView emptyView;
    private final TextView backView;
    private final TextView titleView;
    private final TextView editView;
    private final FrameLayout dockView;
    private final AppIconCell[] dockCells = new AppIconCell[DOCK_LIMIT];
    private Runnable onScrollInvalidate;

    private BotsFolderStoreCatalog.State state;
    private String openGroupId;
    private boolean editingLayout;
    private int chromeTopPadding;

    public BotsFolderStoreView(Context context, int currentAccount, Theme.ResourcesProvider resourcesProvider, Callback callback) {
        super(context);
        this.currentAccount = currentAccount;
        this.resourcesProvider = resourcesProvider;
        this.callback = callback;
        this.state = BotsFolderStoreCatalog.load(currentAccount);

        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        setClickable(true);
        setFocusable(false);
        setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider));

        emptyView = new TextView(context);
        emptyView.setText("No apps yet\nOpen a Mini App once — it will appear here");
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        emptyView.setLineSpacing(AndroidUtilities.dp(4), 1f);
        addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 24, 0, 24, 0));

        gridView = new RecyclerListView(context, resourcesProvider);
        gridView.setClipToPadding(false);
        gridView.setClipChildren(false);
        gridView.setPadding(AndroidUtilities.dp(12), 0, AndroidUtilities.dp(12), 0);
        GridLayoutManager layoutManager = new GridLayoutManager(context, COLUMNS);
        gridView.setLayoutManager(layoutManager);
        gridView.setOverScrollMode(OVER_SCROLL_NEVER);
        gridView.setVerticalScrollBarEnabled(false);
        adapter = new GridAdapter();
        layoutManager.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                Entry entry = adapter.getEntry(position);
                if (entry != null && entry.type == Entry.HEADER) {
                    return COLUMNS;
                }
                if (entry != null && entry.type == Entry.GROUP && BotsFolderStoreCatalog.isLarge(entry.groupId, state)) {
                    return 2;
                }
                return 1;
            }
        });
        gridView.setAdapter(adapter);
        gridView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (onScrollInvalidate != null) {
                    onScrollInvalidate.run();
                }
            }
        });
        gridView.setOnItemClickListener((view, position) -> {
            Entry entry = adapter.getEntry(position);
            if (entry == null) {
                return;
            }
            if (entry.type == Entry.GROUP) {
                if (editingLayout) {
                    state.shapes.put(entry.groupId, BotsFolderStoreCatalog.isLarge(entry.groupId, state) ? "compact" : "large");
                    persistAndRefresh();
                    return;
                }
                openGroupOverlay(entry.groupId, view);
                return;
            }
            if (entry.type != Entry.APP || entry.user == null) {
                return;
            }
            if (editingLayout) {
                showAppActions(entry.user);
            } else if (callback != null) {
                callback.onOpenBot(entry.user);
            }
        });
        gridView.setOnItemLongClickListener((view, position) -> {
            if (editingLayout) {
                return false;
            }
            Entry entry = adapter.getEntry(position);
            if (entry == null || entry.type != Entry.APP || entry.user == null) {
                return false;
            }
            if (callback != null) {
                callback.onOpenBotChat(entry.user);
            }
            return true;
        });
        addView(gridView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        backView = headerButton(context, "Back");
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

        editView = headerButton(context, "Edit");
        editView.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        editView.setOnClickListener(v -> toggleEdit());
        addView(editView, LayoutHelper.createFrame(64, HEADER_HEIGHT_DP, Gravity.RIGHT | Gravity.TOP, 0, 0, 8, 0));

        dockView = new FrameLayout(context);
        dockView.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(8), AndroidUtilities.dp(10), AndroidUtilities.dp(8));
        for (int i = 0; i < DOCK_LIMIT; i++) {
            AppIconCell cell = new AppIconCell(context);
            dockCells[i] = cell;
            dockView.addView(cell, LayoutHelper.createFrame(72, 84, Gravity.LEFT | Gravity.TOP));
        }
        addView(dockView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 100, Gravity.BOTTOM, 16, 0, 16, 12));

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
        chromeTopPadding = Math.max(0, topPadding);
        int left = AndroidUtilities.dp(12);
        int right = AndroidUtilities.dp(12);
        int gridTop = chromeTopPadding + AndroidUtilities.dp(HEADER_HEIGHT_DP);
        int gridBottom = Math.max(0, bottomPadding) + AndroidUtilities.dp(112);
        if (gridView.getPaddingTop() != gridTop
                || gridView.getPaddingBottom() != gridBottom
                || gridView.getPaddingLeft() != left
                || gridView.getPaddingRight() != right) {
            gridView.setPadding(left, gridTop, right, gridBottom);
        }
        placeHeader(backView, Gravity.LEFT | Gravity.TOP, 8, 0);
        placeHeader(editView, Gravity.RIGHT | Gravity.TOP, 0, 8);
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
        if (!(gridView.getLayoutManager() instanceof GridLayoutManager) || adapter.getItemCount() == 0) {
            return;
        }
        ((GridLayoutManager) gridView.getLayoutManager()).scrollToPositionWithOffset(0, scrollYOffset);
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
        dockView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray, resourcesProvider));
        dockView.setVisibility(openGroupId == null ? VISIBLE : GONE);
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
        updateColors();
        adapter.reload();
        updateEmptyVisibility();
        updateHeader();
        layoutDock();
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
        boolean show = openGroupId == null && !adapter.apps.isEmpty();
        dockView.setVisibility(show ? VISIBLE : GONE);
        if (!show) {
            return;
        }
        ArrayList<Long> dock = dockIds();
        int width = dockView.getWidth() > 0 ? dockView.getWidth() : AndroidUtilities.displaySize.x - AndroidUtilities.dp(32);
        int cell = AndroidUtilities.dp(72);
        int gap = Math.max(AndroidUtilities.dp(8), (width - cell * DOCK_LIMIT) / (DOCK_LIMIT + 1));
        for (int i = 0; i < DOCK_LIMIT; i++) {
            AppIconCell view = dockCells[i];
            if (i < dock.size()) {
                TLRPC.User user = adapter.userById(dock.get(i));
                if (user == null) {
                    view.setVisibility(GONE);
                    continue;
                }
                view.setVisibility(VISIBLE);
                view.setUser(user, 0);
                final TLRPC.User bot = user;
                view.setOnClickListener(v -> {
                    if (callback != null) {
                        callback.onOpenBot(bot);
                    }
                });
                view.setOnLongClickListener(v -> {
                    if (callback != null) {
                        callback.onOpenBotChat(bot);
                    }
                    return true;
                });
                LayoutParams lp = (LayoutParams) view.getLayoutParams();
                lp.leftMargin = gap + i * (cell + gap);
                lp.topMargin = AndroidUtilities.dp(8);
                lp.width = cell;
                lp.height = AndroidUtilities.dp(84);
                view.setLayoutParams(lp);
            } else {
                view.setVisibility(GONE);
            }
        }
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        layoutDock();
    }

    private void updateEmptyVisibility() {
        boolean empty = adapter.apps.isEmpty();
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        gridView.setVisibility(empty ? View.GONE : View.VISIBLE);
        editView.setVisibility(empty ? View.GONE : View.VISIBLE);
        titleView.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (empty) {
            backView.setVisibility(View.GONE);
        }
    }

    private void updateHeader() {
        boolean empty = adapter.apps.isEmpty();
        titleView.setVisibility(empty ? View.GONE : View.VISIBLE);
        editView.setVisibility(empty ? View.GONE : View.VISIBLE);
        editView.setText(editingLayout ? "Done" : "Edit");
        if (openGroupId == null) {
            backView.setVisibility(View.GONE);
            titleView.setText(editingLayout ? "Edit Home" : "Apps");
        } else {
            backView.setVisibility(empty ? View.GONE : View.VISIBLE);
            titleView.setText(BotsFolderStoreCatalog.title(openGroupId, state));
        }
    }

    private void openGroupOverlay(String groupId, View source) {
        ArrayList<TLRPC.User> members = new ArrayList<>();
        for (TLRPC.User user : adapter.apps) {
            if (groupId.equals(BotsFolderStoreCatalog.groupId(user, state))) {
                members.add(user);
            }
        }
        Context context = dialogContext();
        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(0x66000000);
        android.widget.GridLayout grid = new android.widget.GridLayout(context);
        grid.setColumnCount(4);
        grid.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(16), AndroidUtilities.dp(16), AndroidUtilities.dp(16));
        TextView title = new TextView(context);
        title.setText(BotsFolderStoreCatalog.title(groupId, state));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        title.setTypeface(AndroidUtilities.bold());
        title.setGravity(Gravity.CENTER);
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        android.widget.LinearLayout panel = new android.widget.LinearLayout(context);
        panel.setOrientation(android.widget.LinearLayout.VERTICAL);
        panel.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider));
        panel.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 12, 12, 12, 4));
        for (TLRPC.User user : members) {
            AppIconCell cell = new AppIconCell(context);
            cell.setUser(user, unreadForUser(user.id));
            cell.setOnClickListener(v -> {
                if (callback != null) {
                    callback.onOpenBot(user);
                }
            });
            cell.setOnLongClickListener(v -> {
                if (callback != null) {
                    callback.onOpenBotChat(user);
                }
                return true;
            });
            android.widget.GridLayout.LayoutParams cellLp = new android.widget.GridLayout.LayoutParams();
            cellLp.width = AndroidUtilities.dp(76);
            cellLp.height = AndroidUtilities.dp(100);
            grid.addView(cell, cellLp);
        }
        panel.addView(grid);
        root.addView(panel, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 16, 16, 16, 16));
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setView(root);
        AlertDialog dialog = builder.create();
        root.setOnClickListener(v -> dialog.dismiss());
        panel.setOnClickListener(v -> {});
        dialog.show();
        if (BotsFolderViewHelper.isIphoneFolders() && source != null) {
            panel.setScaleX(0.2f);
            panel.setScaleY(0.2f);
            panel.setAlpha(0.2f);
            panel.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(280).start();
        }
    }

    private void toggleEdit() {
        editingLayout = !editingLayout;
        updateHeader();
        adapter.notifyDataSetChanged();
        if (editingLayout) {
            showEditMenu();
        }
    }

    private void persistAndRefresh() {
        BotsFolderStoreCatalog.save(currentAccount, state);
        if (openGroupId != null && !BotsFolderStoreCatalog.hasGroup(openGroupId, state)) {
            openGroupId = null;
        }
        adapter.rebuild();
        updateHeader();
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

    private void showEditMenu() {
        AlertDialog.Builder builder = new AlertDialog.Builder(dialogContext(), resourcesProvider);
        builder.setTitle("Edit Home");
        builder.setMessage("Tap an app to move it or pin it to the dock.");
        builder.setItems(new CharSequence[]{"New Group", "Done"}, (dialog, which) -> {
            if (which == 0) {
                promptNewGroup(null);
            } else {
                editingLayout = false;
                updateHeader();
                adapter.notifyDataSetChanged();
            }
        });
        builder.show();
    }

    private void showAppActions(TLRPC.User user) {
        boolean pinned = dockIds().contains(user.id);
        ArrayList<CharSequence> items = new ArrayList<>();
        items.add(pinned ? "Remove from Dock" : "Pin to Dock");
        items.add("Move to Group");
        items.add("Cancel");
        AlertDialog.Builder builder = new AlertDialog.Builder(dialogContext(), resourcesProvider);
        builder.setTitle(UserObject.getUserName(user));
        builder.setItems(items.toArray(new CharSequence[0]), (dialog, which) -> {
            if (which == 0) {
                if (pinned) {
                    removeFromDock(user.id);
                } else {
                    pinToDock(user.id);
                }
            } else if (which == 1) {
                showGroupPicker(user);
            }
        });
        builder.show();
    }

    private void showGroupPicker(TLRPC.User user) {
        String current = BotsFolderStoreCatalog.groupId(user, state);
        ArrayList<BotsFolderStoreCatalog.Group> choices = new ArrayList<>();
        ArrayList<CharSequence> labels = new ArrayList<>();
        for (BotsFolderStoreCatalog.Group group : BotsFolderStoreCatalog.groups(state)) {
            if (!group.id.equals(current)) {
                choices.add(group);
                labels.add(group.title);
            }
        }
        labels.add("New Group");
        boolean overridden = state.overrides.containsKey(String.valueOf(user.id));
        if (overridden) {
            labels.add("Use Automatic Group");
        }
        labels.add("Cancel");
        AlertDialog.Builder builder = new AlertDialog.Builder(dialogContext(), resourcesProvider);
        builder.setTitle("Move to Group");
        builder.setItems(labels.toArray(new CharSequence[0]), (dialog, which) -> {
            if (which < choices.size()) {
                state.overrides.put(String.valueOf(user.id), choices.get(which).id);
                persistAndRefresh();
            } else if (which == choices.size()) {
                promptNewGroup(user);
            } else if (overridden && which == choices.size() + 1) {
                state.overrides.remove(String.valueOf(user.id));
                persistAndRefresh();
            }
        });
        builder.show();
    }

    private void promptNewGroup(TLRPC.User moving) {
        Context context = dialogContext();
        EditText input = new EditText(context);
        input.setHint("Group name");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resourcesProvider));
        FrameLayout box = new FrameLayout(context);
        box.addView(input, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 24, 0, 24, 0));
        AlertDialog.Builder builder = new AlertDialog.Builder(context, resourcesProvider);
        builder.setTitle("New Group");
        builder.setView(box);
        builder.setNegativeButton("Cancel", null);
        builder.setPositiveButton("Create", (dialog, which) -> {
            String title = input.getText() == null ? "" : input.getText().toString().trim();
            if (TextUtils.isEmpty(title)) {
                return;
            }
            String id = BotsFolderStoreCatalog.newCustomGroupId();
            state.customGroups.add(new BotsFolderStoreCatalog.Group(id, title, true));
            if (moving != null) {
                state.overrides.put(String.valueOf(moving.id), id);
            }
            persistAndRefresh();
        });
        builder.show();
    }

    private ArrayList<Long> dockIds() {
        ArrayList<Long> result = new ArrayList<>();
        if (state.dock != null) {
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
        for (int i = 0; i < adapter.apps.size() && result.size() < DOCK_LIMIT; i++) {
            result.add(adapter.apps.get(i).id);
        }
        return result;
    }

    private void pinToDock(long userId) {
        ArrayList<Long> dock = new ArrayList<>(dockIds());
        dock.remove(userId);
        dock.add(0, userId);
        while (dock.size() > DOCK_LIMIT) {
            dock.remove(dock.size() - 1);
        }
        state.dock = dock;
        persistAndRefresh();
    }

    private void removeFromDock(long userId) {
        ArrayList<Long> dock = new ArrayList<>(dockIds());
        dock.remove(userId);
        state.dock = dock;
        persistAndRefresh();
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

    private static class Entry {
        static final int HEADER = 0;
        static final int APP = 1;
        static final int GROUP = 2;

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
                    if (user == null || !user.bot || seen.contains(user.id)) {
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
                    if (user == null || !user.bot || seen.contains(user.id)) {
                        continue;
                    }
                    seen.add(user.id);
                    apps.add(user);
                    users.put(user.id, user);
                }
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
                    entry.title = group.title;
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
                entries.addAll(groups);
            }
            notifyDataSetChanged();
            layoutDock();
        }

        private ArrayList<TLRPC.User> members(String groupId) {
            ArrayList<TLRPC.User> result = new ArrayList<>();
            for (TLRPC.User user : apps) {
                if (groupId.equals(BotsFolderStoreCatalog.groupId(user, state))) {
                    result.add(user);
                }
            }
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
            return entry != null && entry.type != Entry.HEADER;
        }

        @Override
        public int getItemViewType(int position) {
            Entry entry = getEntry(position);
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
                ((GroupFolderCell) holder.itemView).setGroup(entry.title, entry.preview, entry.unread);
            } else if (entry.user != null) {
                ((AppIconCell) holder.itemView).setUser(entry.user, unreadForUser(entry.user.id));
                holder.itemView.setAlpha(editingLayout ? 0.72f : 1f);
            }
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

        GroupFolderCell(Context context) {
            super(context);
            setWillNotDraw(false);
            setClipChildren(false);
            plate = new View(context);
            addView(plate, LayoutHelper.createFrame(64, 64, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            for (int i = 0; i < 9; i++) {
                images[i] = new BackupImageView(context);
                images[i].setRoundRadius(AndroidUtilities.dp(4));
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
            nameView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
            platePaint.setColor(Theme.getColor(Theme.key_windowBackgroundGray, resourcesProvider));
            badgePaint.setColor(Theme.getColor(Theme.key_chats_unreadCounter, resourcesProvider));
            badgeTextPaint.setColor(Theme.getColor(Theme.key_chats_unreadCounterText, resourcesProvider));
            invalidate();
        }

        void setGroup(String title, ArrayList<TLRPC.User> preview, int unread) {
            applyTheme();
            unreadCount = unread;
            nameView.setText(title);
            for (int i = 0; i < 9; i++) {
                if (preview != null && i < preview.size()) {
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
            super.onLayout(changed, left, top, right, bottom);
            int plateLeft = plate.getLeft();
            int plateTop = plate.getTop();
            int gap = AndroidUtilities.dp(3);
            int mini = AndroidUtilities.dp(16);
            for (int i = 0; i < 9; i++) {
                int column = i % 3;
                int row = i / 3;
                int x = plateLeft + gap + column * (mini + gap);
                int y = plateTop + gap + row * (mini + gap);
                images[i].layout(x, y, x + mini, y + mini);
            }
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            plateRect.set(plate.getLeft(), plate.getTop(), plate.getRight(), plate.getBottom());
            canvas.drawRoundRect(plateRect, AndroidUtilities.dp(16), AndroidUtilities.dp(16), platePaint);
            super.dispatchDraw(canvas);
            if (unreadCount <= 0) {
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
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(100), MeasureSpec.EXACTLY));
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

        AppIconCell(Context context) {
            super(context);
            setWillNotDraw(false);
            setClipToPadding(false);
            setClipChildren(false);

            imageView = new BackupImageView(context);
            imageView.setRoundRadius(AndroidUtilities.dp(16));
            addView(imageView, LayoutHelper.createFrame(60, 60, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 0, 0, 0));

            nameView = new TextView(context);
            nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
            nameView.setGravity(Gravity.CENTER_HORIZONTAL);
            nameView.setMaxLines(2);
            nameView.setEllipsize(TextUtils.TruncateAt.END);
            nameView.setLineSpacing(0, 0.95f);
            addView(nameView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 4, 68, 4, 0));

            badgeTextPaint.setTypeface(Typeface.DEFAULT_BOLD);
            badgeTextPaint.setTextAlign(Paint.Align.CENTER);
            badgeTextPaint.setTextSize(AndroidUtilities.dp(11));
            applyTheme();
        }

        void applyTheme() {
            nameView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
            badgePaint.setColor(Theme.getColor(Theme.key_chats_unreadCounter, resourcesProvider));
            badgeTextPaint.setColor(Theme.getColor(Theme.key_chats_unreadCounterText, resourcesProvider));
            invalidate();
        }

        void setUnread(int unread) {
            if (unreadCount == unread) {
                return;
            }
            unreadCount = unread;
            invalidate();
        }

        void setUser(TLRPC.User user, int unread) {
            applyTheme();
            unreadCount = unread;
            avatarDrawable.setInfo(currentAccount, user);
            imageView.setForUserOrChat(user, avatarDrawable);
            String title = UserObject.getUserName(user);
            if (TextUtils.isEmpty(title) && user.username != null) {
                title = user.username;
            }
            nameView.setText(title);
            invalidate();
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (unreadCount <= 0 || imageView.getVisibility() != View.VISIBLE) {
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
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(AndroidUtilities.dp(100), MeasureSpec.EXACTLY));
        }
    }
}
