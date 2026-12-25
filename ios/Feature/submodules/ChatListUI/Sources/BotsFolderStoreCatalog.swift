import Foundation
import TelegramCore
import TelegramUIPreferences

/// Groups Mini Apps by purpose and stores the user's dock and group edits.
enum BotsFolderStoreCatalog {
    struct Group: Equatable {
        let id: String
        let title: String
        let custom: Bool
    }

    struct State: Codable, Equatable {
        var overrides: [String: String]
        var customGroups: [CustomGroup]
        var dock: [String]?
        var shapes: [String: String]
        var forms: [String: String]
        var titles: [String: String]
        var orders: [String: [String]]
        var hiddenApps: [String]
        var hiddenGroups: [String]
        var knownApps: [String]
        var freshApps: [String]
        var openedAt: [String: Double]
        var knownReady: Bool
        var iphoneFolders: Bool

        static let empty = State(overrides: [:], customGroups: [], dock: nil, shapes: [:], forms: [:], titles: [:], orders: [:], hiddenApps: [], hiddenGroups: [], knownApps: [], freshApps: [], openedAt: [:], knownReady: false, iphoneFolders: true)

        init(overrides: [String: String], customGroups: [CustomGroup], dock: [String]?, shapes: [String: String], forms: [String: String], titles: [String: String], orders: [String: [String]], hiddenApps: [String], hiddenGroups: [String], knownApps: [String], freshApps: [String], openedAt: [String: Double], knownReady: Bool, iphoneFolders: Bool) {
            self.overrides = overrides
            self.customGroups = customGroups
            self.dock = dock
            self.shapes = shapes
            self.forms = forms
            self.titles = titles
            self.orders = orders
            self.hiddenApps = hiddenApps
            self.hiddenGroups = hiddenGroups
            self.knownApps = knownApps
            self.freshApps = freshApps
            self.openedAt = openedAt
            self.knownReady = knownReady
            self.iphoneFolders = iphoneFolders
        }

        init(from decoder: Decoder) throws {
            let container = try decoder.container(keyedBy: CodingKeys.self)
            self.overrides = try container.decodeIfPresent([String: String].self, forKey: .overrides) ?? [:]
            self.customGroups = try container.decodeIfPresent([CustomGroup].self, forKey: .customGroups) ?? []
            self.dock = try container.decodeIfPresent([String].self, forKey: .dock)
            self.shapes = try container.decodeIfPresent([String: String].self, forKey: .shapes) ?? [:]
            self.forms = try container.decodeIfPresent([String: String].self, forKey: .forms) ?? [:]
            self.titles = try container.decodeIfPresent([String: String].self, forKey: .titles) ?? [:]
            self.orders = try container.decodeIfPresent([String: [String]].self, forKey: .orders) ?? [:]
            self.hiddenApps = try container.decodeIfPresent([String].self, forKey: .hiddenApps) ?? []
            self.hiddenGroups = try container.decodeIfPresent([String].self, forKey: .hiddenGroups) ?? []
            self.knownApps = try container.decodeIfPresent([String].self, forKey: .knownApps) ?? []
            self.freshApps = try container.decodeIfPresent([String].self, forKey: .freshApps) ?? []
            self.openedAt = try container.decodeIfPresent([String: Double].self, forKey: .openedAt) ?? [:]
            self.knownReady = try container.decodeIfPresent(Bool.self, forKey: .knownReady) ?? false
            self.iphoneFolders = try container.decodeIfPresent(Bool.self, forKey: .iphoneFolders) ?? true
        }
    }

    struct CustomGroup: Codable, Equatable {
        let id: String
        var title: String
    }

    static let home = "home"
    static let newGroup = "new"

    static let builtIn: [Group] = [
        Group(id: "new", title: "New", custom: false),
        Group(id: "shopping", title: "Shopping", custom: false),
        Group(id: "games", title: "Games", custom: false),
        Group(id: "finance", title: "Finance", custom: false),
        Group(id: "services", title: "Services", custom: false),
        Group(id: "media", title: "Media", custom: false),
        Group(id: "utilities", title: "Utilities", custom: false),
        Group(id: "other", title: "Other", custom: false)
    ]

    private static let keywords: [(String, [String])] = [
        ("shopping", ["shop", "store", "market", "buy", "order", "delivery", "cart", "mall", "магазин", "маркет", "покуп", "заказ", "доставк", "wildberries", "ozon", "avito"]),
        ("games", ["game", "games", "play", "quiz", "casino", "puzzle", "игр", "квиз", "казино", "пазл"]),
        ("finance", ["bank", "pay", "wallet", "crypto", "invest", "card", "money", "finance", "банк", "оплат", "кошел", "крипт", "инвест", "карт", "деньг", "финанс"]),
        ("services", ["taxi", "food", "book", "ticket", "hotel", "travel", "support", "help", "doctor", "такси", "еда", "билет", "отель", "путеш", "поддерж", "врач", "услуг"]),
        ("media", ["music", "video", "news", "photo", "radio", "podcast", "movie", "музык", "видео", "новост", "фото", "радио", "подкаст", "кино"]),
        ("utilities", ["vpn", "weather", "translate", "calc", "note", "file", "download", "tool", "погод", "перевод", "калькул", "замет", "файл", "утилит"])
    ]

    static func peerKey(_ id: EnginePeer.Id) -> String {
        return "\(id.toInt64())"
    }

    static func groups(in state: State) -> [Group] {
        var result = builtIn.filter { !state.hiddenGroups.contains($0.id) }.map { Group(id: $0.id, title: BotsFolderStrings.groupTitle($0.id), custom: false) }
        for custom in state.customGroups where !state.hiddenGroups.contains(custom.id) {
            result.append(Group(id: custom.id, title: custom.title, custom: true))
        }
        return result
    }

    static func isHiddenApp(_ key: String, state: State) -> Bool {
        return state.hiddenApps.contains(key)
    }

    static func hideApp(_ key: String, state: inout State) {
        if !state.hiddenApps.contains(key) {
            state.hiddenApps.append(key)
        }
        state.freshApps.removeAll { $0 == key }
        state.overrides.removeValue(forKey: key)
        if var dock = state.dock {
            dock.removeAll { $0 == key }
            state.dock = dock
        }
    }

    static func isCustomGroup(_ groupId: String, state: State) -> Bool {
        return state.customGroups.contains { $0.id == groupId }
    }

    static func removeCustomGroup(_ groupId: String, state: inout State) {
        guard isCustomGroup(groupId, state: state) else {
            return
        }
        state.customGroups.removeAll { $0.id == groupId }
        state.shapes.removeValue(forKey: groupId)
        state.forms.removeValue(forKey: groupId)
        state.titles.removeValue(forKey: groupId)
        state.orders.removeValue(forKey: groupId)
        state.overrides = state.overrides.filter { $0.value != groupId }
    }

    /// Removes a folder from the home screen and returns its apps to the grid.
    static func dissolveGroup(_ groupId: String, state: inout State) {
        if isCustomGroup(groupId, state: state) {
            removeCustomGroup(groupId, state: &state)
        } else {
            if !state.hiddenGroups.contains(groupId) {
                state.hiddenGroups.append(groupId)
            }
            state.shapes.removeValue(forKey: groupId)
            state.forms.removeValue(forKey: groupId)
            state.titles.removeValue(forKey: groupId)
            state.orders.removeValue(forKey: groupId)
            state.overrides = state.overrides.filter { $0.value != groupId }
        }
    }

    static func title(for groupId: String, state: State) -> String {
        if let custom = state.titles[groupId], !custom.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, !isBuiltInTitle(groupId, custom) {
            return custom
        }
        return groups(in: state).first(where: { $0.id == groupId })?.title ?? BotsFolderStrings.other
    }

    private static func isBuiltInTitle(_ groupId: String, _ title: String) -> Bool {
        let localized = BotsFolderStrings.groupTitle(groupId)
        let builtIn = ["Other", "Shopping", "Games", "Finance", "Services", "Media", "Utilities", "New", "Другое", "Покупки", "Игры", "Финансы", "Сервисы", "Медиа", "Утилиты", "Новые"]
        return title == localized || title.caseInsensitiveCompare(groupId) == .orderedSame || builtIn.contains(where: { $0.caseInsensitiveCompare(title) == .orderedSame })
    }

    static func setTitle(_ groupId: String, title: String, state: inout State) {
        let trimmed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty {
            state.titles.removeValue(forKey: groupId)
        } else {
            state.titles[groupId] = trimmed
        }
    }

    static func shape(for groupId: String, state: State) -> String {
        let shape = state.shapes[groupId]
        if shape == "large" || shape == "xxl" {
            return shape ?? "compact"
        }
        return "compact"
    }

    static func form(for groupId: String, state: State) -> String {
        return state.forms[groupId] == "stack" ? "stack" : "square"
    }

    static func span(for groupId: String, state: State) -> Int {
        if form(for: groupId, state: state) == "stack" {
            return 1
        }
        switch shape(for: groupId, state: state) {
        case "xxl":
            return 4
        case "large":
            return 2
        default:
            return 1
        }
    }

    /// Vertical plate height in home-grid cells: 2, 3 or 4.
    static func stackRows(for groupId: String, state: State) -> Int {
        if form(for: groupId, state: state) != "stack" {
            return 1
        }
        switch shape(for: groupId, state: state) {
        case "xxl":
            return 4
        case "large":
            return 3
        default:
            return 2
        }
    }

    static func setOrder(_ groupId: String, ids: [String], state: inout State) {
        state.orders[groupId] = ids
    }

    /// Manual order stays. Apps the user has not placed yet come first.
    /// Otherwise: unread, then recently opened, then the recent-apps order, then the key.
    static func sortedKeys(_ keys: [String], groupId: String, state: State, unread: [String: Int] = [:]) -> [String] {
        guard keys.count > 1 else {
            return keys
        }
        let order = state.orders[groupId] ?? []
        var source: [String: Int] = [:]
        for (index, key) in keys.enumerated() {
            source[key] = index
        }
        return keys.sorted { left, right in
            if !order.isEmpty {
                let leftIndex = order.firstIndex(of: left)
                let rightIndex = order.firstIndex(of: right)
                if let leftIndex, let rightIndex {
                    return leftIndex < rightIndex
                }
                if (leftIndex != nil) != (rightIndex != nil) {
                    return leftIndex == nil
                }
            }
            let leftUnread = unread[left] ?? 0
            let rightUnread = unread[right] ?? 0
            if (leftUnread > 0) != (rightUnread > 0) {
                return leftUnread > 0
            }
            let leftOpened = state.openedAt[left] ?? 0
            let rightOpened = state.openedAt[right] ?? 0
            if leftOpened != rightOpened {
                return leftOpened > rightOpened
            }
            let leftSource = source[left] ?? Int.max
            let rightSource = source[right] ?? Int.max
            if leftSource != rightSource {
                return leftSource < rightSource
            }
            return left < right
        }
    }

    static func isFresh(_ key: String, state: State) -> Bool {
        return state.freshApps.contains(key)
    }

    /// First snapshot is the current home. Later unknown bots land in New.
    @discardableResult
    static func noteVisibleApps(_ keys: [String], state: inout State) -> Bool {
        if !state.knownReady {
            state.knownApps = keys
            state.knownReady = true
            return true
        }
        var changed = false
        var known = Set(state.knownApps)
        for key in keys where known.insert(key).inserted {
            state.knownApps.append(key)
            if !state.freshApps.contains(key) {
                state.freshApps.append(key)
            }
            changed = true
        }
        return changed
    }

    static func markOpened(_ key: String, state: inout State) {
        state.freshApps.removeAll { $0 == key }
        state.openedAt[key] = Date().timeIntervalSince1970
        if !state.knownApps.contains(key) {
            state.knownApps.append(key)
        }
    }

    static func markPlaced(_ key: String, state: inout State) {
        state.freshApps.removeAll { $0 == key }
        if !state.knownApps.contains(key) {
            state.knownApps.append(key)
        }
    }

    static let iphoneFoldersKey = "botsFolderStore.iphoneFolders"

    static func iphoneFoldersEnabled() -> Bool {
        if UserDefaults.standard.object(forKey: iphoneFoldersKey) == nil {
            return true
        }
        return UserDefaults.standard.bool(forKey: iphoneFoldersKey)
    }

    static func setIphoneFoldersEnabled(_ enabled: Bool) {
        UserDefaults.standard.set(enabled, forKey: iphoneFoldersKey)
    }

    static func groupId(for peer: EnginePeer, state: State) -> String {
        let key = peerKey(peer.id)
        if let override = state.overrides[key] {
            if override == home {
                return home
            }
            if groups(in: state).contains(where: { $0.id == override }) {
                return override
            }
        }
        if state.freshApps.contains(key) {
            return newGroup
        }
        return classify(peer)
    }

    static func classify(_ peer: EnginePeer) -> String {
        var parts: [String] = [peer.compactDisplayTitle]
        if case let .user(user) = peer {
            if let username = user.username {
                parts.append(username)
            }
            for username in user.usernames {
                parts.append(username.username)
            }
            if let placeholder = user.botInfo?.inlinePlaceholder {
                parts.append(placeholder)
            }
        }
        let haystack = normalize(parts.joined(separator: " "))
        for (groupId, words) in keywords {
            for word in words {
                if contains(haystack, keyword: normalize(word)) {
                    return groupId
                }
            }
        }
        return "other"
    }

    static func load(accountId: Int64) -> State {
        let key = storageKey(accountId)
        guard let data = UserDefaults.standard.data(forKey: key) else {
            return .empty
        }
        return (try? JSONDecoder().decode(State.self, from: data)) ?? .empty
    }

    static func save(_ state: State, accountId: Int64) {
        if let data = try? JSONEncoder().encode(state) {
            UserDefaults.standard.set(data, forKey: storageKey(accountId))
        }
    }

    private static func storageKey(_ accountId: Int64) -> String {
        return "botsFolderStore.layout.\(accountId)"
    }

    private static func normalize(_ text: String) -> String {
        let lowered = text.lowercased()
        let scalars = lowered.unicodeScalars.map { scalar -> Character in
            if CharacterSet.alphanumerics.contains(scalar) {
                return Character(scalar)
            }
            return " "
        }
        return " " + String(scalars).split(separator: " ").joined(separator: " ") + " "
    }

    private static func contains(_ haystack: String, keyword: String) -> Bool {
        let needle = keyword.trimmingCharacters(in: .whitespaces)
        if needle.isEmpty {
            return false
        }
        if needle.count <= 3 {
            return haystack.contains(" \(needle) ")
        }
        return haystack.contains(needle)
    }
}
