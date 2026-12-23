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
        var iphoneFolders: Bool

        static let empty = State(overrides: [:], customGroups: [], dock: nil, shapes: [:], forms: [:], titles: [:], orders: [:], hiddenApps: [], hiddenGroups: [], iphoneFolders: true)

        init(overrides: [String: String], customGroups: [CustomGroup], dock: [String]?, shapes: [String: String], forms: [String: String], titles: [String: String], orders: [String: [String]], hiddenApps: [String], hiddenGroups: [String], iphoneFolders: Bool) {
            self.overrides = overrides
            self.customGroups = customGroups
            self.dock = dock
            self.shapes = shapes
            self.forms = forms
            self.titles = titles
            self.orders = orders
            self.hiddenApps = hiddenApps
            self.hiddenGroups = hiddenGroups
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
            self.iphoneFolders = try container.decodeIfPresent(Bool.self, forKey: .iphoneFolders) ?? true
        }
    }

    struct CustomGroup: Codable, Equatable {
        let id: String
        var title: String
    }

    static let home = "home"

    static let builtIn: [Group] = [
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
        if let custom = state.titles[groupId], !custom.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return custom
        }
        return groups(in: state).first(where: { $0.id == groupId })?.title ?? BotsFolderStrings.other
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

    static func sortedKeys(_ keys: [String], groupId: String, state: State) -> [String] {
        guard let order = state.orders[groupId], !order.isEmpty, keys.count > 1 else {
            return keys
        }
        return keys.sorted { left, right in
            let leftIndex = order.firstIndex(of: left) ?? Int.max
            let rightIndex = order.firstIndex(of: right) ?? Int.max
            if leftIndex == rightIndex {
                return left < right
            }
            return leftIndex < rightIndex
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
