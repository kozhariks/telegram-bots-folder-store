package org.telegram.ui.Components;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.UUID;

/**
 * Groups Mini Apps by purpose and stores the user's dock and group edits.
 */
public final class BotsFolderStoreCatalog {
    public static final class Group {
        public final String id;
        public final String title;
        public final boolean custom;

        Group(String id, String title, boolean custom) {
            this.id = id;
            this.title = title;
            this.custom = custom;
        }
    }

    public static final class State {
        public final HashMap<String, String> overrides = new HashMap<>();
        public final ArrayList<Group> customGroups = new ArrayList<>();
        public ArrayList<Long> dock;
        public final HashMap<String, String> shapes = new HashMap<>();
        public final HashMap<String, String> forms = new HashMap<>();
        public final HashMap<String, String> titles = new HashMap<>();
        public final HashMap<String, ArrayList<Long>> orders = new HashMap<>();
        public final HashSet<Long> hiddenApps = new HashSet<>();
        public final HashSet<String> hiddenGroups = new HashSet<>();
        public final HashSet<Long> knownApps = new HashSet<>();
        public final HashSet<Long> freshApps = new HashSet<>();
        public final HashMap<Long, Long> openedAt = new HashMap<>();
        public boolean knownReady;
        public boolean iphoneFolders = true;
    }

    public interface UnreadLookup {
        int unread(long userId);
    }

    private static final String[][] KEYWORDS = {
            {"shopping", "shop", "store", "market", "buy", "order", "delivery", "cart", "mall", "магазин", "маркет", "покуп", "заказ", "доставк", "wildberries", "ozon", "avito"},
            {"games", "game", "games", "play", "quiz", "casino", "puzzle", "игр", "квиз", "казино", "пазл"},
            {"finance", "bank", "pay", "wallet", "crypto", "invest", "card", "money", "finance", "банк", "оплат", "кошел", "крипт", "инвест", "карт", "деньг", "финанс"},
            {"services", "taxi", "food", "book", "ticket", "hotel", "travel", "support", "help", "doctor", "такси", "еда", "билет", "отель", "путеш", "поддерж", "врач", "услуг"},
            {"media", "music", "video", "news", "photo", "radio", "podcast", "movie", "музык", "видео", "новост", "фото", "радио", "подкаст", "кино"},
            {"utilities", "vpn", "weather", "translate", "calc", "note", "file", "download", "tool", "погод", "перевод", "калькул", "замет", "файл", "утилит"}
    };

    private static final String[][] BUILT_IN = {
            {"new", "New"},
            {"shopping", "Shopping"},
            {"games", "Games"},
            {"finance", "Finance"},
            {"services", "Services"},
            {"media", "Media"},
            {"utilities", "Utilities"},
            {"other", "Other"}
    };

    private BotsFolderStoreCatalog() {
    }

    public static ArrayList<Group> groups(State state) {
        ArrayList<Group> result = new ArrayList<>();
        for (String[] builtIn : BUILT_IN) {
            if (!state.hiddenGroups.contains(builtIn[0])) {
                result.add(new Group(builtIn[0], BotsFolderStrings.groupTitle(builtIn[0]), false));
            }
        }
        for (int i = 0; i < state.customGroups.size(); i++) {
            Group group = state.customGroups.get(i);
            if (!state.hiddenGroups.contains(group.id)) {
                result.add(group);
            }
        }
        return result;
    }

    public static boolean isHiddenApp(long userId, State state) {
        return state.hiddenApps.contains(userId);
    }

    public static void hideApp(long userId, State state) {
        state.hiddenApps.add(userId);
        state.freshApps.remove(userId);
        state.overrides.remove(String.valueOf(userId));
        if (state.dock != null) {
            state.dock.remove(userId);
        }
    }

    /** Removes a folder from the home screen and returns its apps to the grid. */
    public static void dissolveGroup(String groupId, State state) {
        if (groupId == null) {
            return;
        }
        if (isCustomGroup(groupId, state)) {
            removeCustomGroup(groupId, state);
        } else {
            state.hiddenGroups.add(groupId);
            state.shapes.remove(groupId);
            state.forms.remove(groupId);
            state.titles.remove(groupId);
            state.orders.remove(groupId);
        }
        Iterator<String> keys = state.overrides.keySet().iterator();
        while (keys.hasNext()) {
            String key = keys.next();
            if (groupId.equals(state.overrides.get(key))) {
                keys.remove();
            }
        }
    }

    public static boolean isLarge(String groupId, State state) {
        return "large".equals(shape(groupId, state));
    }

    public static String shape(String groupId, State state) {
        String shape = state.shapes.get(groupId);
        if ("large".equals(shape) || "xxl".equals(shape)) {
            return shape;
        }
        return "compact";
    }

    public static String form(String groupId, State state) {
        String form = state.forms.get(groupId);
        if ("stack".equals(form)) {
            return "stack";
        }
        return "square";
    }

    public static int span(String groupId, State state) {
        if ("stack".equals(form(groupId, state))) {
            return 1;
        }
        String shape = shape(groupId, state);
        if ("xxl".equals(shape)) {
            return 4;
        }
        if ("large".equals(shape)) {
            return 2;
        }
        return 1;
    }

    /** Vertical plate height in home-grid cells: 2, 3 or 4. */
    public static int stackRows(String groupId, int memberCount, State state) {
        if (!"stack".equals(form(groupId, state))) {
            return 1;
        }
        String shape = shape(groupId, state);
        return "xxl".equals(shape) ? 4 : "large".equals(shape) ? 3 : 2;
    }

    public static String title(String groupId, State state) {
        String custom = state.titles.get(groupId);
        if (!TextUtils.isEmpty(custom) && !isBuiltInTitle(groupId, custom)) {
            return custom;
        }
        for (Group group : groups(state)) {
            if (group.id.equals(groupId)) {
                return group.title;
            }
        }
        return BotsFolderStrings.other();
    }

    private static boolean isBuiltInTitle(String groupId, String title) {
        if (TextUtils.isEmpty(groupId) || TextUtils.isEmpty(title)) {
            return false;
        }
        String localized = BotsFolderStrings.groupTitle(groupId);
        return title.equals(localized)
                || title.equalsIgnoreCase(groupId)
                || title.equalsIgnoreCase("Other")
                || title.equalsIgnoreCase("Shopping")
                || title.equalsIgnoreCase("Games")
                || title.equalsIgnoreCase("Finance")
                || title.equalsIgnoreCase("Services")
                || title.equalsIgnoreCase("Media")
                || title.equalsIgnoreCase("Utilities")
                || title.equalsIgnoreCase("New")
                || title.equals("Другое")
                || title.equals("Покупки")
                || title.equals("Игры")
                || title.equals("Финансы")
                || title.equals("Сервисы")
                || title.equals("Медиа")
                || title.equals("Утилиты")
                || title.equals("Новые");
    }

    public static void setTitle(String groupId, String title, State state) {
        if (TextUtils.isEmpty(groupId)) {
            return;
        }
        if (TextUtils.isEmpty(title)) {
            state.titles.remove(groupId);
        } else {
            state.titles.put(groupId, title.trim());
        }
    }

    public static final String HOME = "home";
    public static final String NEW = "new";

    public static boolean hasGroup(String groupId, State state) {
        for (Group group : groups(state)) {
            if (group.id.equals(groupId)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isCustomGroup(String groupId, State state) {
        if (groupId == null) {
            return false;
        }
        for (int i = 0; i < state.customGroups.size(); i++) {
            if (groupId.equals(state.customGroups.get(i).id)) {
                return true;
            }
        }
        return false;
    }

    public static void removeCustomGroup(String groupId, State state) {
        if (!isCustomGroup(groupId, state)) {
            return;
        }
        for (int i = state.customGroups.size() - 1; i >= 0; i--) {
            if (groupId.equals(state.customGroups.get(i).id)) {
                state.customGroups.remove(i);
            }
        }
        state.shapes.remove(groupId);
        state.forms.remove(groupId);
        state.titles.remove(groupId);
        state.orders.remove(groupId);
        Iterator<String> keys = state.overrides.keySet().iterator();
        while (keys.hasNext()) {
            String key = keys.next();
            if (groupId.equals(state.overrides.get(key))) {
                keys.remove();
            }
        }
    }

    public static void sortMembers(String groupId, ArrayList<TLRPC.User> members, State state) {
        sortMembers(groupId, members, state, null);
    }

    /**
     * Manual order stays. Apps the user has not placed yet come first.
     * Otherwise: unread, then recently opened, then the recent-apps order, then the name.
     */
    public static void sortMembers(String groupId, ArrayList<TLRPC.User> members, State state, UnreadLookup unread) {
        if (members.size() < 2) {
            return;
        }
        final HashMap<Long, Integer> source = new HashMap<>();
        for (int i = 0; i < members.size(); i++) {
            source.put(members.get(i).id, i);
        }
        final ArrayList<Long> order = state.orders.get(groupId);
        members.sort((left, right) -> {
            if (order != null && !order.isEmpty()) {
                int leftIndex = order.indexOf(left.id);
                int rightIndex = order.indexOf(right.id);
                boolean leftPlaced = leftIndex >= 0;
                boolean rightPlaced = rightIndex >= 0;
                if (leftPlaced && rightPlaced) {
                    return Integer.compare(leftIndex, rightIndex);
                }
                if (leftPlaced != rightPlaced) {
                    return leftPlaced ? 1 : -1;
                }
            }
            return compareRank(left, right, state, unread, source);
        });
    }

    private static int compareRank(TLRPC.User left, TLRPC.User right, State state, UnreadLookup unread, HashMap<Long, Integer> source) {
        int leftUnread = unread == null ? 0 : unread.unread(left.id);
        int rightUnread = unread == null ? 0 : unread.unread(right.id);
        if ((leftUnread > 0) != (rightUnread > 0)) {
            return leftUnread > 0 ? -1 : 1;
        }
        long leftOpened = openedAt(left.id, state);
        long rightOpened = openedAt(right.id, state);
        if (leftOpened != rightOpened) {
            return Long.compare(rightOpened, leftOpened);
        }
        int leftSource = source.containsKey(left.id) ? source.get(left.id) : Integer.MAX_VALUE;
        int rightSource = source.containsKey(right.id) ? source.get(right.id) : Integer.MAX_VALUE;
        if (leftSource != rightSource) {
            return Integer.compare(leftSource, rightSource);
        }
        String leftName = UserObject.getUserName(left);
        String rightName = UserObject.getUserName(right);
        if (leftName == null) {
            leftName = "";
        }
        if (rightName == null) {
            rightName = "";
        }
        return leftName.compareToIgnoreCase(rightName);
    }

    private static long openedAt(long userId, State state) {
        Long value = state.openedAt.get(userId);
        return value == null ? 0L : value;
    }

    public static boolean isFresh(long userId, State state) {
        return state.freshApps.contains(userId);
    }

    public static boolean groupHasFresh(ArrayList<TLRPC.User> members, State state) {
        for (int i = 0; i < members.size(); i++) {
            if (isFresh(members.get(i).id, state)) {
                return true;
            }
        }
        return false;
    }

    /** First snapshot is the current home. Later unknown bots land in New. */
    public static boolean noteVisibleApps(ArrayList<Long> ids, State state) {
        boolean changed = false;
        if (!state.knownReady) {
            for (int i = 0; i < ids.size(); i++) {
                state.knownApps.add(ids.get(i));
            }
            state.knownReady = true;
            return true;
        }
        for (int i = 0; i < ids.size(); i++) {
            Long id = ids.get(i);
            if (state.knownApps.add(id)) {
                state.freshApps.add(id);
                changed = true;
            }
        }
        return changed;
    }

    public static void markOpened(long userId, State state) {
        state.freshApps.remove(userId);
        state.openedAt.put(userId, System.currentTimeMillis());
        state.knownApps.add(userId);
    }

    public static void markPlaced(long userId, State state) {
        state.freshApps.remove(userId);
        state.knownApps.add(userId);
    }

    public static void setOrder(String groupId, ArrayList<Long> ids, State state) {
        if (TextUtils.isEmpty(groupId) || ids == null) {
            return;
        }
        state.orders.put(groupId, new ArrayList<>(ids));
    }

    public static String groupId(TLRPC.User user, State state) {
        String override = state.overrides.get(String.valueOf(user.id));
        if (HOME.equals(override)) {
            return HOME;
        }
        if (override != null && hasGroup(override, state)) {
            return override;
        }
        if (state.freshApps.contains(user.id)) {
            return NEW;
        }
        return classify(user);
    }

    public static String classify(TLRPC.User user) {
        StringBuilder text = new StringBuilder();
        String name = UserObject.getUserName(user);
        if (!TextUtils.isEmpty(name)) {
            text.append(name).append(' ');
        }
        if (!TextUtils.isEmpty(user.username)) {
            text.append(user.username).append(' ');
        }
        if (user.usernames != null) {
            for (int i = 0; i < user.usernames.size(); i++) {
                TLRPC.TL_username username = user.usernames.get(i);
                if (username != null && !TextUtils.isEmpty(username.username)) {
                    text.append(username.username).append(' ');
                }
            }
        }
        String haystack = normalize(text.toString());
        for (String[] row : KEYWORDS) {
            for (int i = 1; i < row.length; i++) {
                if (contains(haystack, normalize(row[i]).trim())) {
                    return row[0];
                }
            }
        }
        return "other";
    }

    public static String newCustomGroupId() {
        return "custom-" + UUID.randomUUID();
    }

    public static State load(int account) {
        State state = new State();
        SharedPreferences prefs = prefs();
        String raw = prefs.getString(key(account), null);
        if (TextUtils.isEmpty(raw)) {
            return state;
        }
        try {
            JSONObject json = new JSONObject(raw);
            JSONObject overrides = json.optJSONObject("overrides");
            if (overrides != null) {
                Iterator<String> keys = overrides.keys();
                while (keys.hasNext()) {
                    String id = keys.next();
                    state.overrides.put(id, overrides.optString(id));
                }
            }
            JSONArray custom = json.optJSONArray("custom");
            if (custom != null) {
                for (int i = 0; i < custom.length(); i++) {
                    JSONObject group = custom.optJSONObject(i);
                    if (group == null) {
                        continue;
                    }
                    String id = group.optString("id");
                    String title = group.optString("title");
                    if (!TextUtils.isEmpty(id) && !TextUtils.isEmpty(title)) {
                        state.customGroups.add(new Group(id, title, true));
                    }
                }
            }
            JSONObject shapes = json.optJSONObject("shapes");
            if (shapes != null) {
                Iterator<String> shapeKeys = shapes.keys();
                while (shapeKeys.hasNext()) {
                    String id = shapeKeys.next();
                    state.shapes.put(id, shapes.optString(id));
                }
            }
            JSONObject forms = json.optJSONObject("forms");
            if (forms != null) {
                Iterator<String> formKeys = forms.keys();
                while (formKeys.hasNext()) {
                    String id = formKeys.next();
                    state.forms.put(id, forms.optString(id));
                }
            }
            JSONObject titles = json.optJSONObject("titles");
            if (titles != null) {
                Iterator<String> titleKeys = titles.keys();
                while (titleKeys.hasNext()) {
                    String id = titleKeys.next();
                    state.titles.put(id, titles.optString(id));
                }
            }
            if (json.has("iphoneFolders")) {
                state.iphoneFolders = json.optBoolean("iphoneFolders", true);
            }
            state.knownReady = json.optBoolean("knownReady", false);
            readLongSet(json.optJSONArray("knownApps"), state.knownApps);
            readLongSet(json.optJSONArray("freshApps"), state.freshApps);
            JSONObject opened = json.optJSONObject("openedAt");
            if (opened != null) {
                Iterator<String> openedKeys = opened.keys();
                while (openedKeys.hasNext()) {
                    String id = openedKeys.next();
                    try {
                        state.openedAt.put(Long.parseLong(id), opened.optLong(id));
                    } catch (Exception ignored) {
                    }
                }
            }
            JSONArray hiddenApps = json.optJSONArray("hiddenApps");
            if (hiddenApps != null) {
                for (int i = 0; i < hiddenApps.length(); i++) {
                    state.hiddenApps.add(hiddenApps.optLong(i));
                }
            }
            JSONArray hiddenGroups = json.optJSONArray("hiddenGroups");
            if (hiddenGroups != null) {
                for (int i = 0; i < hiddenGroups.length(); i++) {
                    String id = hiddenGroups.optString(i);
                    if (!TextUtils.isEmpty(id)) {
                        state.hiddenGroups.add(id);
                    }
                }
            }
            JSONObject orders = json.optJSONObject("orders");
            if (orders != null) {
                Iterator<String> orderKeys = orders.keys();
                while (orderKeys.hasNext()) {
                    String id = orderKeys.next();
                    JSONArray list = orders.optJSONArray(id);
                    if (list == null) {
                        continue;
                    }
                    ArrayList<Long> ids = new ArrayList<>();
                    for (int i = 0; i < list.length(); i++) {
                        ids.add(list.optLong(i));
                    }
                    state.orders.put(id, ids);
                }
            }
            if (json.has("dock") && !json.isNull("dock")) {
                state.dock = new ArrayList<>();
                JSONArray dock = json.optJSONArray("dock");
                if (dock != null) {
                    for (int i = 0; i < dock.length(); i++) {
                        state.dock.add(dock.optLong(i));
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return state;
    }

    public static void save(int account, State state) {
        try {
            JSONObject json = new JSONObject();
            JSONObject overrides = new JSONObject();
            for (String id : state.overrides.keySet()) {
                overrides.put(id, state.overrides.get(id));
            }
            json.put("overrides", overrides);
            JSONArray custom = new JSONArray();
            for (Group group : state.customGroups) {
                JSONObject item = new JSONObject();
                item.put("id", group.id);
                item.put("title", group.title);
                custom.put(item);
            }
            json.put("custom", custom);
            JSONObject shapes = new JSONObject();
            for (String id : state.shapes.keySet()) {
                shapes.put(id, state.shapes.get(id));
            }
            json.put("shapes", shapes);
            JSONObject forms = new JSONObject();
            for (String id : state.forms.keySet()) {
                forms.put(id, state.forms.get(id));
            }
            json.put("forms", forms);
            JSONObject titles = new JSONObject();
            for (String id : state.titles.keySet()) {
                titles.put(id, state.titles.get(id));
            }
            json.put("titles", titles);
            JSONObject orders = new JSONObject();
            for (String id : state.orders.keySet()) {
                JSONArray list = new JSONArray();
                ArrayList<Long> ids = state.orders.get(id);
                if (ids != null) {
                    for (Long userId : ids) {
                        list.put(userId);
                    }
                }
                orders.put(id, list);
            }
            json.put("orders", orders);
            json.put("iphoneFolders", state.iphoneFolders);
            json.put("knownReady", state.knownReady);
            json.put("knownApps", longArray(state.knownApps));
            json.put("freshApps", longArray(state.freshApps));
            JSONObject openedAt = new JSONObject();
            for (Long id : state.openedAt.keySet()) {
                openedAt.put(String.valueOf(id), state.openedAt.get(id));
            }
            json.put("openedAt", openedAt);
            JSONArray hiddenApps = new JSONArray();
            for (Long id : state.hiddenApps) {
                hiddenApps.put(id);
            }
            json.put("hiddenApps", hiddenApps);
            JSONArray hiddenGroups = new JSONArray();
            for (String id : state.hiddenGroups) {
                hiddenGroups.put(id);
            }
            json.put("hiddenGroups", hiddenGroups);
            if (state.dock != null) {
                JSONArray dock = new JSONArray();
                for (Long id : state.dock) {
                    dock.put(id);
                }
                json.put("dock", dock);
            }
            prefs().edit().putString(key(account), json.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private static void readLongSet(JSONArray array, HashSet<Long> target) {
        if (array == null) {
            return;
        }
        for (int i = 0; i < array.length(); i++) {
            target.add(array.optLong(i));
        }
    }

    private static JSONArray longArray(HashSet<Long> values) {
        JSONArray array = new JSONArray();
        for (Long id : values) {
            array.put(id);
        }
        return array;
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("bots_folder_store_layout", Context.MODE_PRIVATE);
    }

    private static String key(int account) {
        return "layout_" + account;
    }

    private static String normalize(String text) {
        if (text == null) {
            return " ";
        }
        String lowered = text.toLowerCase(Locale.US);
        StringBuilder builder = new StringBuilder(" ");
        boolean space = true;
        for (int i = 0; i < lowered.length(); i++) {
            char c = lowered.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                builder.append(c);
                space = false;
            } else if (!space) {
                builder.append(' ');
                space = true;
            }
        }
        if (!space) {
            builder.append(' ');
        }
        return builder.toString();
    }

    private static boolean contains(String haystack, String keyword) {
        if (TextUtils.isEmpty(keyword)) {
            return false;
        }
        if (keyword.length() <= 3) {
            return haystack.contains(" " + keyword + " ");
        }
        return haystack.contains(keyword);
    }
}
