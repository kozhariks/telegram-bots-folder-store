import Foundation
import TelegramCore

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
        var iphoneFolders: Bool

        static let empty = State(overrides: [:], customGroups: [], dock: nil, shapes: [:], iphoneFolders: true)

        init(overrides: [String: String], customGroups: [CustomGroup], dock: [String]?, shapes: [String: String], iphoneFolders: Bool) {
            self.overrides = overrides
            self.customGroups = customGroups
            self.dock = dock
            self.shapes = shapes
            self.iphoneFolders = iphoneFolders
        }

        init(from decoder: Decoder) throws {
            let container = try decoder.container(keyedBy: CodingKeys.self)
            self.overrides = try container.decodeIfPresent([String: String].self, forKey: .overrides) ?? [:]
            self.customGroups = try container.decodeIfPresent([CustomGroup].self, forKey: .customGroups) ?? []
            self.dock = try container.decodeIfPresent([String].self, forKey: .dock)
            self.shapes = try container.decodeIfPresent([String: String].self, forKey: .shapes) ?? [:]
            self.iphoneFolders = try container.decodeIfPresent(Bool.self, forKey: .iphoneFolders) ?? true
        }
    }

    struct CustomGroup: Codable, Equatable {
        let id: String
        var title: String
    }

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
        var result = builtIn
        for custom in state.customGroups {
            result.append(Group(id: custom.id, title: custom.title, custom: true))
        }
        return result
    }

    static func title(for groupId: String, state: State) -> String {
        return groups(in: state).first(where: { $0.id == groupId })?.title ?? "Other"
    }

    static func shape(for groupId: String, state: State) -> String {
        let shape = state.shapes[groupId]
        if shape == "large" || shape == "xxl" {
            return shape ?? "compact"
        }
        return "compact"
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
        if let override = state.overrides[key], groups(in: state).contains(where: { $0.id == override }) {
            return override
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
