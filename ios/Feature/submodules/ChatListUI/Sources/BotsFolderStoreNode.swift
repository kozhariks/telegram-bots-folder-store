import Foundation
import UIKit
import AsyncDisplayKit
import Display
import TelegramCore
import SwiftSignalKit
import TelegramPresentationData
import AccountContext
import AvatarNode
import LocalizedPeerData
import TelegramUIPreferences

/// Mini App home screen for a bots-only folder.
/// Tap opens the Mini App. Long-press on an icon opens the chat.
/// Hold an empty spot for two seconds to edit.
public final class BotsFolderStoreNode: ASDisplayNode, UIScrollViewDelegate, UIGestureRecognizerDelegate, UITextFieldDelegate {
    private struct Item: Equatable {
        let peer: EnginePeer
        let unread: Int
        var key: String { BotsFolderStoreCatalog.peerKey(peer.id) }
        static func ==(lhs: Item, rhs: Item) -> Bool {
            return lhs.peer.id == rhs.peer.id && lhs.unread == rhs.unread
        }
    }

    private enum CellKind {
        case group(String)
        case app(String)
        case spacer
        case hold(String)
    }

    private struct Cell {
        let kind: CellKind
        let column: Int
        let row: Int
        let span: Int
        let rows: Int
        var frame: CGRect
        var iconFrame: CGRect
    }

    private let context: AccountContext
    private var presentationData: PresentationData
    public var openBotChat: ((EnginePeer) -> Void)?
    public var openBotApp: ((EnginePeer) -> Void)?
    public var onEditingChanged: ((Bool) -> Void)?
    public var openChatSettings: (() -> Void)?
    public var openWallpaper: (() -> Void)?
    /// Used when the host screen has no navigation button of its own.
    public var showsInlineSettings = false

    private let wallpaperView = UIImageView()
    private let blurView = UIVisualEffectView(effect: UIBlurEffect(style: .regular))
    private let toneView = UIView()
    private var wallpaperMotionLink: CADisplayLink?
    private let emptyLabel = ImmediateTextNode()
    private let searchField = UITextField()
    private let doneButton = UIButton(type: .system)
    private let settingsButton = UIButton(type: .system)
    private let editBar = UIView()
    private let wallpaperButton = UIButton(type: .system)
    private let effectsButton = UIButton(type: .system)
    private let barSettingsButton = UIButton(type: .system)
    private var effectsSheet: UIView?
    private var wallpaperPickSession: BotsHomeWallpaperPickSession?
    private let dockHint = UILabel()
    private let dock = UIVisualEffectView(effect: UIBlurEffect(style: .systemChromeMaterial))
    private let scrollView = UIScrollView()
    private let contentView = UIView()
    private var cells: [Cell] = []
    private var cellViews: [UIView] = []
    private var dockIcons: [BotsFolderIconView] = []
    private var overlay: UIView?
    private var overlayDim: UIView?
    private var overlayPanel: UIView?
    private var overlayScroll: UIScrollView?
    private var overlayIconsSettled = false
    private var overlayGroupId: String?
    private var overlayIcons: [BotsFolderIconView] = []
    private var overlaySourceView: UIView?
    private var overlayMorph: UIView?
    private var overlayMorphSource = CGRect.zero
    private var overlayClosing = false
    private var shapeSheet: BotsFolderShapeSheet?
    private var items: [Item] = []
    private var state: BotsFolderStoreCatalog.State = .empty
    private var editingLayout = false
    private var disposable: Disposable?
    private var searchDisposable: Disposable?
    private var validLayout: (CGSize, UIEdgeInsets)?
    private var searchQuery = ""
    private var hostSearchActive = false

    public var isEditingHome: Bool {
        return self.editingLayout
    }

    public func setAppSearch(_ query: String, active: Bool) {
        self.hostSearchActive = active
        self.searchQuery = active ? query.trimmingCharacters(in: .whitespacesAndNewlines) : ""
        if !active {
            self.searchDisposable?.dispose()
            self.storeResults = []
            self.searchField.text = ""
            self.rebuild()
            return
        }
        self.searchField.isHidden = false
        self.searchField.text = self.searchQuery
        self.searchField.becomeFirstResponder()
        self.runStoreSearch()
        self.rebuild()
    }

    public func refreshAppearance() {
        self.reloadWallpaper()
    }
    private var storeResults: [EnginePeer] = []
    private var searchRows: [UIView] = []

    private var editHoldTimer: Foundation.Timer?
    private var editHoldPoint = CGPoint.zero
    private var pressStartedEditing = false
    private var dragKey: String?
    private var dragGroupId: String?
    private var dragGhost: UIView?
    private var dragStart = CGPoint.zero
    private var dragMoved = false
    private var dragFromEdit = false
    private var originCellIndex: Int?
    private var dragHighlightIndex: Int?
    private var dockInsertIndex = -1
    private var settleKey: String?
    private var settleGroupId: String?

    private static let columns = 4
    private static let dockLimit = 5
    private static let editHold: TimeInterval = 0.5
    private static let inset: CGFloat = 12
    private static let cellHeight: CGFloat = 100

    public init(context: AccountContext, presentationData: PresentationData) {
        self.context = context
        self.presentationData = presentationData
        BotsFolderStrings.update(languageCode: presentationData.strings.primaryComponent.languageCode)
        self.state = BotsFolderStoreCatalog.load(accountId: context.account.peerId.toInt64())
        super.init()
        self.setViewBlock({ UITracingLayerView() })
        self.backgroundColor = .clear
        self.emptyLabel.maximumNumberOfLines = 0
        self.emptyLabel.textAlignment = .center
        self.addSubnode(self.emptyLabel)
        self.updateEmptyText()
    }

    deinit {
        self.disposable?.dispose()
        self.searchDisposable?.dispose()
        self.editHoldTimer?.invalidate()
        self.wallpaperMotionLink?.invalidate()
        if BotsFolderStoreHelper.blocksFolderSwipe {
            BotsFolderStoreHelper.blocksFolderSwipe = false
        }
    }

    override public func didLoad() {
        super.didLoad()
        self.wallpaperView.contentMode = .scaleAspectFill
        self.wallpaperView.clipsToBounds = true
        self.view.addSubview(self.wallpaperView)
        self.blurView.isUserInteractionEnabled = false
        self.view.addSubview(self.blurView)
        self.toneView.isUserInteractionEnabled = false
        self.view.addSubview(self.toneView)

        self.scrollView.backgroundColor = .clear
        self.scrollView.alwaysBounceVertical = true
        self.scrollView.showsVerticalScrollIndicator = false
        self.scrollView.contentInsetAdjustmentBehavior = .never
        self.scrollView.delaysContentTouches = false
        self.scrollView.delegate = self
        self.scrollView.addSubview(self.contentView)
        self.view.addSubview(self.scrollView)

        self.searchField.placeholder = BotsFolderStrings.search
        self.searchField.borderStyle = .none
        self.searchField.backgroundColor = UIColor.white.withAlphaComponent(0.22)
        self.searchField.layer.cornerRadius = 12
        self.searchField.leftView = UIView(frame: CGRect(x: 0, y: 0, width: 12, height: 36))
        self.searchField.leftViewMode = .always
        self.searchField.clearButtonMode = .whileEditing
        self.searchField.returnKeyType = .search
        self.searchField.delegate = self
        self.searchField.addTarget(self, action: #selector(self.searchChanged), for: .editingChanged)
        self.view.addSubview(self.searchField)

        self.dock.clipsToBounds = true
        self.dock.layer.cornerRadius = 28
        self.view.addSubview(self.dock)
        for _ in 0 ..< Self.dockLimit {
            let icon = BotsFolderIconView()
            icon.isHidden = true
            icon.isUserInteractionEnabled = false
            self.dock.contentView.addSubview(icon)
            self.dockIcons.append(icon)
        }

        self.dockHint.text = BotsFolderStrings.dockHint
        self.dockHint.font = UIFont.systemFont(ofSize: 12)
        self.dockHint.textAlignment = .center
        self.dockHint.textColor = UIColor.white.withAlphaComponent(0.92)
        self.dockHint.isHidden = true
        self.view.addSubview(self.dockHint)

        self.doneButton.setTitle(BotsFolderStrings.done, for: .normal)
        self.doneButton.titleLabel?.font = UIFont.systemFont(ofSize: 14, weight: .semibold)
        self.doneButton.setTitleColor(.white, for: .normal)
        self.doneButton.backgroundColor = UIColor(red: 0.16, green: 0.62, blue: 1, alpha: 1)
        self.doneButton.layer.cornerRadius = 16
        self.doneButton.addTarget(self, action: #selector(self.finishEditing), for: .touchUpInside)
        self.doneButton.isHidden = true
        self.view.addSubview(self.doneButton)

        self.settingsButton.setTitle(BotsFolderStrings.settings, for: .normal)
        self.settingsButton.titleLabel?.font = UIFont.systemFont(ofSize: 16, weight: .semibold)
        self.settingsButton.setTitleColor(.white, for: .normal)
        self.settingsButton.addTarget(self, action: #selector(self.openSettingsFromEdit), for: .touchUpInside)
        self.settingsButton.isHidden = true
        self.view.addSubview(self.settingsButton)

        self.editBar.isHidden = true
        self.view.addSubview(self.editBar)
        self.configureBarButton(self.wallpaperButton, title: BotsFolderStrings.wallpaper, action: #selector(self.openWallpaperFromEdit))
        self.configureBarButton(self.effectsButton, title: BotsFolderStrings.effects, action: #selector(self.openEffectsFromEdit))
        self.configureBarButton(self.barSettingsButton, title: BotsFolderStrings.settings, action: #selector(self.openSettingsFromEdit))
        self.editBar.addSubview(self.wallpaperButton)
        self.editBar.addSubview(self.effectsButton)
        self.editBar.addSubview(self.barSettingsButton)

        let tap = UITapGestureRecognizer(target: self, action: #selector(self.handleTap(_:)))
        tap.delegate = self
        self.view.addGestureRecognizer(tap)
        let press = UILongPressGestureRecognizer(target: self, action: #selector(self.handlePress(_:)))
        press.minimumPressDuration = 0.45
        press.delegate = self
        self.view.addGestureRecognizer(press)
        let hold = UILongPressGestureRecognizer(target: self, action: #selector(self.handleEditHold(_:)))
        hold.minimumPressDuration = 0.01
        hold.delegate = self
        hold.cancelsTouchesInView = false
        self.view.addGestureRecognizer(hold)

        self.reloadWallpaper()
        self.reload()
    }

    public func updatePresentationData(_ presentationData: PresentationData) {
        self.presentationData = presentationData
        BotsFolderStrings.update(languageCode: presentationData.strings.primaryComponent.languageCode)
        self.searchField.placeholder = BotsFolderStrings.search
        self.dockHint.text = BotsFolderStrings.dockHint
        self.doneButton.setTitle(BotsFolderStrings.done, for: .normal)
        self.settingsButton.setTitle(BotsFolderStrings.settings, for: .normal)
        self.updateEmptyText()
        self.searchField.textColor = presentationData.theme.list.itemPrimaryTextColor
        if let (size, insets) = self.validLayout {
            self.updateLayout(size: size, insets: insets, transition: .immediate)
        }
        self.rebuild()
    }

    public func updateLayout(size: CGSize, insets: UIEdgeInsets, transition: ContainedViewLayoutTransition) {
        self.validLayout = (size, insets)
        self.wallpaperView.frame = CGRect(origin: .zero, size: size)
        self.blurView.frame = self.wallpaperView.frame
        self.toneView.frame = self.wallpaperView.frame
        self.reloadWallpaper()
        let searchTop = insets.top + 6
        self.searchField.frame = CGRect(x: 16, y: searchTop, width: size.width - 32, height: 36)
        self.doneButton.sizeToFit()
        let doneWidth = max(76, self.doneButton.bounds.width)
        self.doneButton.frame = CGRect(x: size.width - doneWidth - 12, y: searchTop + 2, width: doneWidth, height: 32)
        self.settingsButton.sizeToFit()
        let settingsWidth = max(72, self.settingsButton.bounds.width + 8)
        self.settingsButton.frame = CGRect(x: size.width - settingsWidth - 12, y: insets.top - 36, width: settingsWidth, height: 32)
        self.settingsButton.isHidden = true
        self.searchField.isHidden = self.editingLayout
        if self.editingLayout {
            self.searchField.frame.size.width = max(80, size.width - doneWidth - 36)
        }

        let dockHeight: CGFloat = 92
        let dockBottom = insets.bottom + 10
        let dockFrame = CGRect(x: 12, y: size.height - dockBottom - dockHeight, width: size.width - 24, height: dockHeight)
        transition.updateFrame(view: self.dock, frame: dockFrame)
        self.editBar.frame = dockFrame
        let gap: CGFloat = 10
        let barWidth = floor((dockFrame.width - gap * 2) / 3)
        self.wallpaperButton.frame = CGRect(x: 0, y: 26, width: barWidth, height: 40)
        self.effectsButton.frame = CGRect(x: barWidth + gap, y: 26, width: barWidth, height: 40)
        self.barSettingsButton.frame = CGRect(x: (barWidth + gap) * 2, y: 26, width: barWidth, height: 40)
        self.editBar.isHidden = !self.editingLayout
        self.dockHint.frame = CGRect(x: 16, y: dockFrame.minY - 22, width: size.width - 32, height: 18)

        var contentInsets = insets
        contentInsets.top = self.searchField.frame.maxY + 8
        contentInsets.bottom = dockHeight + dockBottom + (self.editingLayout ? 36 : 16)
        self.scrollView.frame = CGRect(origin: .zero, size: size)
        self.scrollView.contentInset = contentInsets
        self.scrollView.scrollIndicatorInsets = contentInsets

        let emptySize = self.emptyLabel.updateLayout(CGSize(width: max(1, size.width - 48), height: size.height))
        transition.updateFrame(node: self.emptyLabel, frame: CGRect(x: floor((size.width - emptySize.width) / 2), y: floor((size.height - emptySize.height) / 2), width: emptySize.width, height: emptySize.height))
        self.layoutDock()
        self.rebuild()
        self.overlay?.frame = CGRect(origin: .zero, size: size)
        self.shapeSheet?.frame = CGRect(origin: .zero, size: size)
    }

    public func reload() {
        self.disposable?.dispose()
        let context = self.context
        self.disposable = (combineLatest(queue: .mainQueue(), context.engine.peers.recentApps(), context.account.viewTracker.tailChatListView(groupId: .root, count: 200))
        |> mapToSignal { recentIds, chatListView -> Signal<[Item], NoError> in
            var orderedIds: [EnginePeer.Id] = []
            var seen = Set<EnginePeer.Id>()
            for id in recentIds where seen.insert(id).inserted { orderedIds.append(id) }
            for entry in chatListView.0.entries.reversed() {
                if case let .MessageEntry(messageEntry) = entry {
                    let peerId = messageEntry.index.messageIndex.id.peerId
                    if peerId.namespace == Namespaces.Peer.CloudUser, seen.insert(peerId).inserted { orderedIds.append(peerId) }
                }
            }
            if orderedIds.isEmpty { return .single([]) }
            return context.engine.data.subscribe(
                EngineDataMap(orderedIds.map { TelegramEngine.EngineData.Item.Peer.Peer(id: $0) }),
                EngineDataMap(orderedIds.map { TelegramEngine.EngineData.Item.Messages.PeerUnreadState(id: $0) })
            )
            |> map { peers, unreadStates -> [Item] in
                orderedIds.compactMap { id in
                    guard let peer = peers[id] ?? nil, case let .user(user) = peer, user.botInfo != nil else { return nil }
                    let unreadState = unreadStates[id]
                    var unread = unreadState?.count ?? 0
                    if unread <= 0, unreadState?.isMarkedUnread == true { unread = 1 }
                    return Item(peer: peer, unread: max(0, unread))
                }
            }
        }
        |> deliverOnMainQueue).startStrict(next: { [weak self] items in
            guard let self else { return }
            self.items = items.filter { !BotsFolderStoreCatalog.isHiddenApp($0.key, state: self.state) }
            if BotsFolderStoreCatalog.noteVisibleApps(self.items.map(\.key), state: &self.state) {
                BotsFolderStoreCatalog.save(self.state, accountId: self.context.account.peerId.toInt64())
            }
            self.rebuild()
            if let (size, insets) = self.validLayout {
                self.updateLayout(size: size, insets: insets, transition: .immediate)
            }
        })
    }

    public func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
        return true
    }

    public func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        if self.shapeSheet != nil || self.searchField.isFirstResponder {
            return false
        }
        if let view = touch.view, view.isDescendant(of: self.searchField) || view.isDescendant(of: self.doneButton) {
            return false
        }
        if let sheet = self.effectsSheet, let view = touch.view, view.isDescendant(of: sheet), view !== sheet {
            return false
        }
        return true
    }

    private func persist() {
        BotsFolderStoreCatalog.save(self.state, accountId: self.context.account.peerId.toInt64())
        self.rebuild()
    }

    private func visibleItems() -> [Item] {
        return self.items.filter { !BotsFolderStoreCatalog.isHiddenApp($0.key, state: self.state) }
    }

    private func item(for key: String) -> Item? {
        return self.visibleItems().first { $0.key == key }
    }

    private func isDocked(_ key: String) -> Bool {
        return self.state.dock?.contains(key) == true
    }

    private func dockKeys() -> [String] {
        guard let dock = self.state.dock else { return [] }
        return dock.filter { self.item(for: $0) != nil }.prefix(Self.dockLimit).map { $0 }
    }

    private func members(of groupId: String) -> [Item] {
        let keys = self.visibleItems().compactMap { item -> String? in
            if self.isDocked(item.key) { return nil }
            return BotsFolderStoreCatalog.groupId(for: item.peer, state: self.state) == groupId ? item.key : nil
        }
        var unread: [String: Int] = [:]
        for item in self.visibleItems() {
            unread[item.key] = item.unread
        }
        return BotsFolderStoreCatalog.sortedKeys(keys, groupId: groupId, state: self.state, unread: unread).compactMap { self.item(for: $0) }
    }

    private func looseApps() -> [Item] {
        return self.visibleItems().filter { item in
            !self.isDocked(item.key) && BotsFolderStoreCatalog.groupId(for: item.peer, state: self.state) == BotsFolderStoreCatalog.home
        }
    }

    private func homeSlots(movingKey: String? = nil) -> [String] {
        let allowed = Set(self.looseApps().map(\.key))
        let saved = self.state.orders[BotsFolderStoreCatalog.home] ?? []
        var slots: [String] = []
        var placed = Set<String>()
        for id in saved {
            if id.isEmpty || id == "0" {
                // Empty saved cells are packed away so apps fill the holes.
            } else if id == movingKey {
                slots.append(id)
                placed.insert(id)
            } else if allowed.contains(id), placed.insert(id).inserted {
                slots.append(id)
            } else if !placed.contains(id) {
                // Drop stale ids instead of leaving an empty cell.
            }
        }
        for item in self.looseApps() where placed.insert(item.key).inserted {
            slots.append(item.key)
        }
        while slots.last == "" { slots.removeLast() }
        return slots
    }

    private func rebuild() {
        guard self.isNodeLoaded else { return }
        let searching = self.hostSearchActive || !self.searchQuery.isEmpty
        let empty = self.visibleItems().isEmpty
        self.emptyLabel.isHidden = searching || !empty
        self.scrollView.isHidden = empty && !searching
        self.searchField.isHidden = empty && !self.hostSearchActive
        self.dock.isHidden = empty || searching
        self.doneButton.isHidden = !self.editingLayout || searching
        self.dockHint.isHidden = !self.editingLayout || searching || empty
        self.layoutDock()
        if searching {
            self.renderSearch()
            return
        }
        self.searchRows.forEach { $0.removeFromSuperview() }
        self.searchRows.removeAll()
        self.layoutGrid()
    }

    private func layoutGrid() {
        self.cellViews.forEach { $0.removeFromSuperview() }
        self.cellViews.removeAll()
        self.cells.removeAll()
        guard let (size, _) = self.validLayout else { return }
        let width = size.width
        let available = max(1, width - Self.inset * 2)
        let columnWidth = floor(available / CGFloat(Self.columns))

        var groups: [(CellKind, Int, Int)] = []
        for group in BotsFolderStoreCatalog.groups(in: self.state) {
            let members = self.members(of: group.id)
            if members.isEmpty && !group.custom { continue }
            if members.count == 1 {
                groups.append((.app(members[0].key), 1, 1))
                continue
            }
            groups.append((.group(group.id), BotsFolderStoreCatalog.span(for: group.id, state: self.state), BotsFolderStoreCatalog.stackRows(for: group.id, state: self.state)))
        }

        for item in self.looseApps() {
            if !groups.contains(where: { if case let .app(key) = $0.0 { return key == item.key }; return false }) {
                groups.append((.app(item.key), 1, 1))
            }
        }
        var loose = self.orderedHomeItems(groups)
        if self.editingLayout {
            var extra = Self.columns - (loose.count % Self.columns)
            if extra == Self.columns { extra = 0 }
            extra += Self.columns
            for _ in 0 ..< extra {
                loose.append((.spacer, 1, 1))
            }
        }

        var occupied: [String?] = []
        func firstFit(span: Int, rows: Int) -> Int {
            var slot = 0
            while true {
                let column = slot % Self.columns
                if column + span > Self.columns {
                    slot += Self.columns - column
                    continue
                }
                var free = true
                for row in 0 ..< rows where free {
                    for columnOffset in 0 ..< span {
                        let index = slot + row * Self.columns + columnOffset
                        if index < occupied.count, occupied[index] != nil {
                            free = false
                            break
                        }
                    }
                }
                if free { return slot }
                slot += 1
            }
        }

        var placed: [(CellKind, Int, Int, Int)] = []
        for item in loose {
            let slot = firstFit(span: item.1, rows: item.2)
            let needed = slot + (item.2 - 1) * Self.columns + item.1
            while occupied.count < needed { occupied.append(nil) }
            let mark = "1"
            for row in 0 ..< item.2 {
                for column in 0 ..< item.1 {
                    occupied[slot + row * Self.columns + column] = mark
                }
            }
            placed.append((item.0, slot % Self.columns, slot / Self.columns, item.1))
            _ = item.2
        }

        let rowCount = max(1, Int(ceil(Double(occupied.count) / Double(Self.columns))))
        for entry in placed {
            let rows: Int
            if case let .group(groupId) = entry.0 {
                rows = BotsFolderStoreCatalog.stackRows(for: groupId, state: self.state)
            } else {
                rows = 1
            }
            let frame = CGRect(
                x: Self.inset + CGFloat(entry.1) * columnWidth,
                y: CGFloat(entry.2) * Self.cellHeight,
                width: columnWidth * CGFloat(entry.3),
                height: Self.cellHeight * CGFloat(rows)
            )
            var iconFrame = CGRect(x: frame.midX - 30, y: frame.minY + 6, width: 60, height: 60)
            if case .group = entry.0 {
                iconFrame = self.plateFrame(in: frame, groupId: {
                    if case let .group(groupId) = entry.0 { return groupId }
                    return ""
                }())
            }
            let cell = Cell(kind: entry.0, column: entry.1, row: entry.2, span: entry.3, rows: rows, frame: frame, iconFrame: iconFrame)
            self.cells.append(cell)
            if let view = self.view(for: cell) {
                view.frame = frame
                self.contentView.addSubview(view)
                self.cellViews.append(view)
            }
        }
        for index in 0 ..< occupied.count where occupied[index] == nil {
            let column = index % Self.columns
            let row = index / Self.columns
            let frame = CGRect(
                x: Self.inset + CGFloat(column) * columnWidth,
                y: CGFloat(row) * Self.cellHeight,
                width: columnWidth,
                height: Self.cellHeight
            )
            let cell = Cell(kind: .spacer, column: column, row: row, span: 1, rows: 1, frame: frame, iconFrame: frame)
            self.cells.append(cell)
            if let view = self.view(for: cell) {
                view.frame = frame
                self.contentView.addSubview(view)
                self.cellViews.append(view)
            }
        }
        let contentHeight = CGFloat(rowCount) * Self.cellHeight + 12
        self.contentView.frame = CGRect(x: 0, y: 0, width: width, height: contentHeight)
        self.scrollView.contentSize = CGSize(width: width, height: contentHeight)
        self.applyJiggle()
        if let settleKey = self.settleKey, let view = self.cellViews.enumerated().first(where: { index, _ in
            if case let .app(key) = self.cells[index].kind { return key == settleKey }
            return false
        })?.element {
            view.transform = CGAffineTransform(scaleX: 0.72, y: 0.72)
            view.alpha = 0.35
            UIView.animate(withDuration: 0.22) {
                view.transform = .identity
                view.alpha = 1
            }
            self.settleKey = nil
        }
        if let settleGroupId = self.settleGroupId, let view = self.cellViews.enumerated().first(where: { index, _ in
            if case let .group(groupId) = self.cells[index].kind { return groupId == settleGroupId }
            return false
        })?.element {
            view.transform = CGAffineTransform(scaleX: 1.08, y: 1.08)
            UIView.animate(withDuration: 0.22) { view.transform = .identity }
            self.settleGroupId = nil
        }
    }

    private func plateFrame(in frame: CGRect, groupId: String) -> CGRect {
        let form = BotsFolderStoreCatalog.form(for: groupId, state: self.state)
        let shape = BotsFolderStoreCatalog.shape(for: groupId, state: self.state)
        if form == "stack" {
            let plateWidth = min(frame.width - 16, 64)
            let plateHeight = max(96, frame.height - 52)
            return CGRect(x: frame.minX + floor((frame.width - plateWidth) / 2), y: frame.minY + 4, width: plateWidth, height: plateHeight)
        }
        let side: CGFloat
        if shape == "xxl" {
            side = min(frame.width - 24, 168)
        } else if shape == "large" {
            side = min(frame.width - 16, 156)
        } else {
            side = 64
        }
        return CGRect(x: frame.minX + floor((frame.width - side) / 2), y: frame.minY + 4, width: side, height: side)
    }

    private func view(for cell: Cell) -> UIView? {
        switch cell.kind {
        case .spacer, .hold:
            if (self.editingLayout || self.dragKey != nil), case .spacer = cell.kind {
                return self.slotView(for: cell, hot: self.isHotCell(cell))
            }
            return nil
        case let .app(key):
            if key == self.dragKey {
                return self.slotView(for: cell, hot: true)
            }
            guard let item = self.item(for: key) else { return nil }
            let icon = BotsFolderIconView()
            icon.frame = CGRect(x: 0, y: 0, width: cell.frame.width, height: cell.frame.height)
            icon.isUserInteractionEnabled = false
            icon.configure(context: self.context, presentationData: self.presentationData, peer: item.peer, unread: item.unread, editing: self.editingLayout, showTitle: true, fresh: BotsFolderStoreCatalog.isFresh(item.key, state: self.state))
            return icon
        case let .group(groupId):
            let members = self.members(of: groupId)
            let plate = BotsFolderPlateView()
            plate.frame = CGRect(x: 0, y: 0, width: cell.frame.width, height: cell.frame.height)
            plate.isUserInteractionEnabled = false
            plate.configure(
                context: self.context,
                presentationData: self.presentationData,
                title: BotsFolderStoreCatalog.title(for: groupId, state: self.state),
                preview: members.map(\.peer),
                unread: members.reduce(0) { $0 + $1.unread },
                shape: BotsFolderStoreCatalog.shape(for: groupId, state: self.state),
                form: BotsFolderStoreCatalog.form(for: groupId, state: self.state),
                editing: self.editingLayout,
                fresh: members.contains { BotsFolderStoreCatalog.isFresh($0.key, state: self.state) }
            )
            return plate
        }
    }

    private func dockColumns(_ shownCount: Int) -> Int {
        if shownCount <= 0 {
            return 4
        }
        if shownCount < 4 {
            return shownCount
        }
        return min(Self.dockLimit, shownCount)
    }

    private func layoutDock() {
        let keys = self.dockKeys()
        var shown = keys
        let dragging = self.dragKey
        if self.dockInsertIndex >= 0, let dragging, shown.count < Self.dockLimit, !shown.contains(dragging) {
            let insert = max(0, min(self.dockInsertIndex, shown.count))
            shown.insert("", at: insert)
        }
        let columns = self.dockColumns(shown.count)
        let width = self.dock.bounds.width
        let inner = max(1, width - 16)
        let cell = max(1, inner / CGFloat(columns))
        let gap = max(0, (inner - cell * CGFloat(columns)) / 2)
        var slot = 0
        for index in 0 ..< self.dockIcons.count {
            let icon = self.dockIcons[index]
            if slot < shown.count, !shown[slot].isEmpty, let item = self.item(for: shown[slot]) {
                icon.isHidden = false
                icon.frame = CGRect(x: 8 + gap + CGFloat(slot) * cell, y: 8, width: cell, height: 78)
                icon.configure(context: self.context, presentationData: self.presentationData, peer: item.peer, unread: 0, editing: self.editingLayout, showTitle: true)
                slot += 1
            } else if slot < shown.count {
                icon.isHidden = true
                slot += 1
            } else {
                icon.isHidden = true
            }
        }
        self.dock.isHidden = self.editingLayout || self.visibleItems().isEmpty || self.hostSearchActive || !self.searchQuery.isEmpty || (keys.isEmpty && self.dragKey == nil && self.dockInsertIndex < 0)
        self.editBar.isHidden = !self.editingLayout
    }

    private func applyJiggle() {
        for view in self.cellViews + self.dockIcons {
            view.layer.removeAnimation(forKey: "jiggle")
            guard self.editingLayout else { continue }
            let animation = CAKeyframeAnimation(keyPath: "transform.rotation")
            animation.values = [-0.03, 0.03, -0.03]
            animation.duration = 0.18
            animation.repeatCount = .infinity
            view.layer.add(animation, forKey: "jiggle")
        }
    }

    @objc private func finishEditing() {
        self.setEditing(false)
    }

    @objc private func openSettingsFromEdit() {
        self.showHomeSettingsSheet()
    }

    private func showHomeSettingsSheet() {
        self.hideEffectsSheet()
        let sheet = UIView(frame: self.view.bounds)
        sheet.backgroundColor = UIColor.black.withAlphaComponent(0.35)
        let panel = UIView(frame: CGRect(x: 16, y: self.view.bounds.height - 220, width: self.view.bounds.width - 32, height: 108))
        panel.backgroundColor = UIColor(white: 0.11, alpha: 0.96)
        panel.layer.cornerRadius = 22
        let title = UILabel(frame: CGRect(x: 16, y: 14, width: panel.bounds.width - 32, height: 22))
        title.text = BotsFolderStrings.settings
        title.textColor = .white
        title.font = UIFont.systemFont(ofSize: 16, weight: .semibold)
        title.textAlignment = .center
        panel.addSubview(title)
        let label = UILabel(frame: CGRect(x: 16, y: 52, width: panel.bounds.width - 84, height: 32))
        label.text = BotsFolderStrings.iphoneGroups
        label.textColor = .white
        label.font = UIFont.systemFont(ofSize: 15)
        panel.addSubview(label)
        let toggle = UISwitch(frame: CGRect(x: panel.bounds.width - 68, y: 52, width: 51, height: 32))
        toggle.isOn = BotsFolderStoreCatalog.iphoneFoldersEnabled()
        toggle.addTarget(self, action: #selector(self.toggleIphoneGroups(_:)), for: .valueChanged)
        panel.addSubview(toggle)
        sheet.addSubview(panel)
        let tap = UITapGestureRecognizer(target: self, action: #selector(self.hideEffectsSheetTap))
        tap.delegate = self
        sheet.addGestureRecognizer(tap)
        self.view.addSubview(sheet)
        self.effectsSheet = sheet
    }

    @objc private func toggleIphoneGroups(_ sender: UISwitch) {
        BotsFolderStoreCatalog.setIphoneFoldersEnabled(sender.isOn)
        self.rebuild()
        self.layoutDock()
        if self.editingLayout {
            self.editBar.isHidden = false
            self.view.bringSubviewToFront(self.editBar)
            if let sheet = self.effectsSheet {
                self.view.bringSubviewToFront(sheet)
            }
        }
    }

    @objc private func openWallpaperFromEdit() {
        if let openWallpaper = self.openWallpaper {
            openWallpaper()
        } else {
            self.pickWallpaper()
        }
    }

    public func pickWallpaper() {
        guard let host = self.hostController() else { return }
        let session = BotsHomeWallpaperPickSession(node: self)
        self.wallpaperPickSession = session
        session.start(from: host)
    }

    @objc private func openEffectsFromEdit() {
        self.showEffectsSheet()
    }

    private func configureBarButton(_ button: UIButton, title: String, action: Selector) {
        button.setTitle(title, for: .normal)
        button.titleLabel?.font = UIFont.systemFont(ofSize: 13, weight: .semibold)
        button.setTitleColor(.white, for: .normal)
        button.backgroundColor = UIColor(white: 0.11, alpha: 0.82)
        button.layer.cornerRadius = 16
        button.addTarget(self, action: action, for: .touchUpInside)
    }

    private func slotView(for cell: Cell, hot: Bool) -> UIView {
        let slot = BotsHomeSlotView(frame: CGRect(x: 0, y: 0, width: cell.frame.width, height: cell.frame.height))
        slot.hot = hot
        return slot
    }

    private func isHotCell(_ cell: Cell) -> Bool {
        guard let index = self.cells.firstIndex(where: { $0.frame == cell.frame && $0.column == cell.column && $0.row == cell.row }) else {
            return false
        }
        return index == self.originCellIndex || index == self.dragHighlightIndex
    }

    private func updateDragHighlights(at point: CGPoint) {
        let next = self.cells.firstIndex { $0.frame.contains(self.contentView.convert(point, from: self.view)) }
        if next != self.dragHighlightIndex {
            self.dragHighlightIndex = next
            self.rebuild()
        }
    }

    private func showEffectsSheet() {
        self.hideEffectsSheet()
        let sheet = UIView(frame: self.view.bounds)
        sheet.backgroundColor = UIColor.black.withAlphaComponent(0.35)
        let panel = UIView(frame: CGRect(x: 16, y: self.view.bounds.height - 220, width: self.view.bounds.width - 32, height: 108))
        panel.backgroundColor = UIColor(white: 0.11, alpha: 0.96)
        panel.layer.cornerRadius = 22
        let title = UILabel(frame: CGRect(x: 16, y: 14, width: panel.bounds.width - 32, height: 22))
        title.text = BotsFolderStrings.effects
        title.textColor = .white
        title.font = UIFont.systemFont(ofSize: 16, weight: .semibold)
        title.textAlignment = .center
        panel.addSubview(title)
        let blur = UILabel(frame: CGRect(x: 16, y: 52, width: panel.bounds.width - 84, height: 32))
        blur.text = BotsFolderStrings.wallpaperBlurToggle
        blur.textColor = .white
        blur.font = UIFont.systemFont(ofSize: 15)
        panel.addSubview(blur)
        let blurSwitch = UISwitch(frame: CGRect(x: panel.bounds.width - 68, y: 52, width: 51, height: 32))
        blurSwitch.isOn = BotsFolderStoreHelper.isWallpaperBlur()
        blurSwitch.addTarget(self, action: #selector(self.toggleWallpaperBlur), for: .valueChanged)
        panel.addSubview(blurSwitch)
        sheet.addSubview(panel)
        let tap = UITapGestureRecognizer(target: self, action: #selector(self.hideEffectsSheetTap))
        tap.delegate = self
        sheet.addGestureRecognizer(tap)
        self.view.addSubview(sheet)
        self.effectsSheet = sheet
    }

    @objc private func hideEffectsSheetTap() {
        self.hideEffectsSheet()
    }

    private func hideEffectsSheet() {
        self.effectsSheet?.removeFromSuperview()
        self.effectsSheet = nil
    }

    @objc private func toggleWallpaperBlur() {
        BotsFolderStoreHelper.setWallpaperBlur(!BotsFolderStoreHelper.isWallpaperBlur())
        self.reloadWallpaper()
        self.showEffectsSheet()
    }

    private func showAppMenu(_ peer: EnginePeer) {
        guard let host = self.hostController() else {
            self.launchChat(peer)
            return
        }
        let alert = UIAlertController(title: peer.compactDisplayTitle, message: nil, preferredStyle: .actionSheet)
        alert.addAction(UIAlertAction(title: BotsFolderStrings.openApp, style: .default, handler: { [weak self] _ in
            self?.launchApp(peer)
        }))
        alert.addAction(UIAlertAction(title: BotsFolderStrings.openChat, style: .default, handler: { [weak self] _ in
            self?.launchChat(peer)
        }))
        alert.addAction(UIAlertAction(title: BotsFolderStrings.deleteAndBlock, style: .destructive, handler: { [weak self] _ in
            self?.confirmDeleteApp(peer)
        }))
        alert.addAction(UIAlertAction(title: BotsFolderStrings.cancel, style: .cancel))
        host.present(alert, animated: true)
    }

    private func hostController() -> UIViewController? {
        var responder: UIResponder? = self.view
        while let current = responder {
            if let controller = current as? UIViewController {
                return controller
            }
            responder = current.next
        }
        return nil
    }

    public func setEditing(_ editing: Bool) {
        guard self.editingLayout != editing else { return }
        self.editingLayout = editing
        BotsFolderStoreHelper.blocksFolderSwipe = editing
        self.onEditingChanged?(editing)
        self.searchField.resignFirstResponder()
        if editing && self.hostSearchActive {
            self.setAppSearch("", active: false)
        }
        if !editing {
            self.hideEffectsSheet()
        }
        if let (size, insets) = self.validLayout {
            self.updateLayout(size: size, insets: insets, transition: .immediate)
        } else {
            self.rebuild()
        }
        if editing {
            UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        }
    }

    @objc private func handleTap(_ gesture: UITapGestureRecognizer) {
        let point = gesture.location(in: self.view)
        if self.overlay != nil {
            if self.editingLayout, self.handleMinus(at: point) { return }
            if let overlay = self.overlay, overlay.bounds.contains(point), self.overlayIcon(at: point) == nil {
                self.closeOverlay()
            } else if let peer = self.overlayIcon(at: point), !self.editingLayout {
                self.launchApp(peer)
                self.closeOverlay()
            }
            return
        }
        if self.editingLayout, self.handleMinus(at: point) { return }
        if self.hostSearchActive || !self.searchQuery.isEmpty {
            if let peer = self.searchPeer(at: point) {
                self.launchApp(peer)
            }
            return
        }
        if let dockPeer = self.dockPeer(at: point) {
            if !self.editingLayout { self.launchApp(dockPeer) }
            return
        }
        if let cell = self.cell(at: point, hitsIcon: true) {
            switch cell.kind {
            case let .app(key):
                if !self.editingLayout, let item = self.item(for: key) {
                    self.launchApp(item.peer)
                }
            case let .group(groupId):
                self.openGroup(groupId)
            case .spacer, .hold:
                break
            }
            return
        }
        if self.editingLayout {
            self.setEditing(false)
        }
    }

    @objc private func handlePress(_ gesture: UILongPressGestureRecognizer) {
        let point = gesture.location(in: self.view)
        switch gesture.state {
        case .began:
            self.pressStartedEditing = self.editingLayout
            self.cancelEditHold()
            if self.overlay != nil {
                if self.editingLayout, let peer = self.overlayIcon(at: point) {
                    self.beginDrag(key: BotsFolderStoreCatalog.peerKey(peer.id), fromDock: false, at: point)
                    self.overlay?.isHidden = true
                } else if let peer = self.overlayIcon(at: point) {
                    self.showAppMenu(peer)
                }
                return
            }
            if let peer = self.dockPeer(at: point) ?? self.appPeer(at: point) {
                self.beginDrag(key: BotsFolderStoreCatalog.peerKey(peer.id), fromDock: self.dockPeer(at: point) != nil, at: point)
                return
            }
            if let groupId = self.groupId(at: point) {
                self.beginGroupDrag(groupId, at: point)
            }
        case .changed:
            if self.dragKey != nil || self.dragGroupId != nil {
                self.moveDrag(to: point)
            }
        case .ended, .cancelled, .failed:
            if self.dragGroupId != nil {
                self.finishGroupDrag(at: point)
            } else if self.dragKey != nil {
                self.finishDrag(at: point)
            }
        default:
            break
        }
    }

    @objc private func handleEditHold(_ gesture: UILongPressGestureRecognizer) {
        let point = gesture.location(in: self.view)
        switch gesture.state {
        case .began:
            if self.editingLayout || self.overlay != nil || self.shapeSheet != nil || !self.searchQuery.isEmpty {
                return
            }
            if self.appPeer(at: point) != nil || self.groupId(at: point) != nil || self.dockPeer(at: point) != nil {
                return
            }
            self.armEditHold(at: point)
        case .changed:
            if self.editHoldTimer != nil {
                let dx = point.x - self.editHoldPoint.x
                let dy = point.y - self.editHoldPoint.y
                if dx * dx + dy * dy > 24 * 24 {
                    self.cancelEditHold()
                }
            }
        case .ended, .cancelled, .failed:
            self.cancelEditHold()
        default:
            break
        }
    }

    private func armEditHold(at point: CGPoint) {
        self.editHoldPoint = point
        self.editHoldTimer?.invalidate()
        self.editHoldTimer = Foundation.Timer.scheduledTimer(withTimeInterval: Self.editHold, repeats: false) { [weak self] _ in
            self?.setEditing(true)
        }
    }

    private func cancelEditHold() {
        self.editHoldTimer?.invalidate()
        self.editHoldTimer = nil
    }

    private func beginDrag(key: String, fromDock: Bool, at point: CGPoint) {
        guard let item = self.item(for: key) else { return }
        self.dragFromEdit = self.editingLayout
        self.dragKey = key
        self.dragStart = point
        self.dragMoved = false
        self.originCellIndex = self.cells.firstIndex { cell in
            if case let .app(appKey) = cell.kind { return appKey == key }
            return false
        }
        _ = fromDock
        self.scrollView.isScrollEnabled = false
        self.rebuild()
        let ghost = BotsFolderIconView()
        ghost.configure(context: self.context, presentationData: self.presentationData, peer: item.peer, unread: item.unread, editing: true, showTitle: true)
        ghost.frame = CGRect(x: 0, y: 0, width: 72, height: 92)
        ghost.transform = CGAffineTransform(scaleX: 1.08, y: 1.08)
        self.view.addSubview(ghost)
        self.dragGhost = ghost
        self.moveDrag(to: point)
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
    }

    private func moveDrag(to point: CGPoint) {
        let dx = point.x - self.dragStart.x
        let dy = point.y - self.dragStart.y
        if dx * dx + dy * dy > 64 {
            self.dragMoved = true
        }
        self.dragGhost?.center = CGPoint(x: point.x, y: point.y - 8)
        self.updateDragHighlights(at: point)
        let next = self.dockContains(point) ? self.dockIndex(at: point.x) : -1
        if next != self.dockInsertIndex {
            self.dockInsertIndex = next
            self.layoutDock()
        }
    }

    private func finishDrag(at point: CGPoint) {
        let key = self.dragKey
        self.dragKey = nil
        self.dragGhost?.removeFromSuperview()
        self.dragGhost = nil
        self.scrollView.isScrollEnabled = true
        self.closeOverlay()
        guard let key, let item = self.item(for: key) else {
            self.dockInsertIndex = -1
            self.layoutDock()
            return
        }
        let moved = self.dragMoved
        let fromEdit = self.dragFromEdit
        self.originCellIndex = nil
        self.dragMoved = false
        if !moved && !fromEdit {
            self.dockInsertIndex = -1
            self.layoutDock()
            self.rebuild()
            self.showAppMenu(item.peer)
            return
        }
        self.drop(item: item, at: point)
        self.dockInsertIndex = -1
        self.layoutDock()
    }

    private func drop(item: Item, at point: CGPoint) {
        if self.dockContains(point) {
            self.pinToDock(item.key)
            return
        }
        if self.isDocked(item.key) {
            self.removeFromDock(item.key)
        }
        if let groupId = self.groupId(at: point) {
            BotsFolderStoreCatalog.markPlaced(item.key, state: &self.state)
            self.state.overrides[item.key] = groupId
            var order = self.members(of: groupId).map(\.key).filter { $0 != item.key }
            order.append(item.key)
            BotsFolderStoreCatalog.setOrder(groupId, ids: order, state: &self.state)
            self.settleGroupId = groupId
            self.persist()
            return
        }
        if self.homeCell(at: point) != nil {
            self.placeHomeToken("a:" + item.key, at: point)
            return
        }
        if BotsFolderStoreCatalog.groupId(for: item.peer, state: self.state) == BotsFolderStoreCatalog.home {
            self.persist()
            return
        }
        self.placeHomeApp(item, slot: -1)
    }

    private func placeHomeApp(_ item: Item, slot: Int) {
        BotsFolderStoreCatalog.markPlaced(item.key, state: &self.state)
        self.state.overrides[item.key] = BotsFolderStoreCatalog.home
        var slots = self.homeSlots(movingKey: item.key)
        let from = slots.firstIndex(of: item.key)
        if let from { slots[from] = "" }
        var target = slot
        if target < 0 { target = slots.count }
        while slots.count <= target { slots.append("") }
        let displaced = slots[target]
        slots[target] = item.key
        if !displaced.isEmpty && displaced != item.key {
            if let from {
                slots[from] = displaced
            } else if let free = slots.firstIndex(of: "") {
                slots[free] = displaced
            } else {
                slots.append(displaced)
            }
        }
        while slots.last == "" { slots.removeLast() }
        BotsFolderStoreCatalog.setOrder(BotsFolderStoreCatalog.home, ids: slots, state: &self.state)
        self.settleKey = item.key
        self.persist()
    }

    private func homeToken(_ kind: CellKind) -> String? {
        switch kind {
        case let .group(groupId):
            return "g:" + groupId
        case let .app(key):
            return "a:" + key
        case .spacer, .hold:
            return nil
        }
    }

    private func orderedHomeItems(_ available: [(CellKind, Int, Int)]) -> [(CellKind, Int, Int)] {
        var byToken: [String: (CellKind, Int, Int)] = [:]
        var fallback: [String] = []
        for item in available {
            guard let token = self.homeToken(item.0), byToken[token] == nil else { continue }
            byToken[token] = item
            fallback.append(token)
        }
        let saved = self.state.orders["home-layout"] ?? []
        var layout: [String] = []
        var seen = Set<String>()
        for token in saved {
            if token.isEmpty {
                layout.append("")
            } else if byToken[token] != nil && seen.insert(token).inserted {
                layout.append(token)
            } else if !seen.contains(token) {
                layout.append("")
            }
        }
        for token in fallback where seen.insert(token).inserted {
            layout.append(token)
        }
        while layout.last == "" { layout.removeLast() }
        self.state.orders["home-layout"] = layout
        return layout.map { token in
            if token.isEmpty {
                return (.spacer, 1, 1)
            }
            return byToken[token] ?? (.spacer, 1, 1)
        }
    }

    private func placeHomeToken(_ token: String, at point: CGPoint) {
        if token.hasPrefix("a:") {
            let key = String(token.dropFirst(2))
            BotsFolderStoreCatalog.markPlaced(key, state: &self.state)
            self.state.overrides[key] = BotsFolderStoreCatalog.home
            self.settleKey = key
        } else if token.hasPrefix("g:") {
            self.settleGroupId = String(token.dropFirst(2))
        }
        var layout = self.state.orders["home-layout"] ?? []
        let from = layout.firstIndex(of: token)
        var target = self.homeLayoutIndex(at: point)
        if let from {
            layout[from] = ""
        }
        if target < 0 {
            target = layout.count
        }
        while layout.count <= target {
            layout.append("")
        }
        let displaced = layout[target]
        if let from, target == from {
            layout[from] = token
        } else if displaced.isEmpty || displaced == token {
            layout[target] = token
        } else if let from {
            layout[target] = token
            layout[from] = displaced
        } else {
            layout.insert(token, at: target)
        }
        while layout.last == "" { layout.removeLast() }
        self.state.orders["home-layout"] = layout
        self.persist()
    }

    private func homeLayoutIndex(at point: CGPoint) -> Int {
        guard let cell = self.homeCell(at: point) else {
            return self.state.orders["home-layout"]?.count ?? 0
        }
        let ordered = self.cells.sorted { left, right in
            if left.row != right.row { return left.row < right.row }
            return left.column < right.column
        }
        var index = 0
        for candidate in ordered {
            if candidate.row == cell.row && candidate.column == cell.column {
                return index
            }
            if case .hold = candidate.kind {
                continue
            }
            index += 1
        }
        return self.state.orders["home-layout"]?.count ?? 0
    }

    private func beginGroupDrag(_ groupId: String, at point: CGPoint) {
        self.dragGroupId = groupId
        self.dragStart = point
        self.dragMoved = false
        self.dragFromEdit = self.editingLayout
        self.scrollView.isScrollEnabled = false
        let ghost = UILabel()
        ghost.text = BotsFolderStoreCatalog.title(for: groupId, state: self.state)
        ghost.textAlignment = .center
        ghost.font = UIFont.systemFont(ofSize: 13, weight: .semibold)
        ghost.textColor = self.presentationData.theme.list.itemPrimaryTextColor
        ghost.backgroundColor = UIColor.white.withAlphaComponent(0.28)
        ghost.layer.cornerRadius = 16
        ghost.clipsToBounds = true
        let span = CGFloat(BotsFolderStoreCatalog.span(for: groupId, state: self.state))
        ghost.frame = CGRect(x: 0, y: 0, width: 72 * span, height: 72)
        self.view.addSubview(ghost)
        self.dragGhost = ghost
        self.moveDrag(to: point)
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
    }

    private func finishGroupDrag(at point: CGPoint) {
        let groupId = self.dragGroupId
        let moved = self.dragMoved
        let fromEdit = self.dragFromEdit
        self.dragGroupId = nil
        self.dragGhost?.removeFromSuperview()
        self.dragGhost = nil
        self.dragMoved = false
        self.scrollView.isScrollEnabled = true
        guard let groupId else { return }
        if !moved {
            if fromEdit {
                self.showShapeSheet(groupId)
            }
            return
        }
        self.placeHomeToken("g:" + groupId, at: point)
    }

    private func launchApp(_ peer: EnginePeer) {
        let key = BotsFolderStoreCatalog.peerKey(peer.id)
        let wasFresh = BotsFolderStoreCatalog.isFresh(key, state: self.state)
        BotsFolderStoreCatalog.markOpened(key, state: &self.state)
        BotsFolderStoreCatalog.save(self.state, accountId: self.context.account.peerId.toInt64())
        self.openBotApp?(peer)
        if wasFresh {
            self.rebuild()
        }
    }

    private func launchChat(_ peer: EnginePeer) {
        let key = BotsFolderStoreCatalog.peerKey(peer.id)
        let wasFresh = BotsFolderStoreCatalog.isFresh(key, state: self.state)
        BotsFolderStoreCatalog.markOpened(key, state: &self.state)
        BotsFolderStoreCatalog.save(self.state, accountId: self.context.account.peerId.toInt64())
        self.openBotChat?(peer)
        if wasFresh {
            self.rebuild()
        }
    }

    private func pinToDock(_ key: String) {
        BotsFolderStoreCatalog.markPlaced(key, state: &self.state)
        var dock = self.state.dock ?? []
        let moving = dock.contains(key)
        if !moving && dock.count >= Self.dockLimit {
            self.persist()
            return
        }
        dock.removeAll { $0 == key }
        var index = self.dockInsertIndex < 0 ? dock.count : self.dockInsertIndex
        index = max(0, min(index, dock.count))
        dock.insert(key, at: index)
        self.state.dock = dock
        if self.state.overrides[key] == BotsFolderStoreCatalog.home {
            // Docked apps leave the home grid; the saved slot can stay empty.
        }
        self.persist()
    }

    private func removeFromDock(_ key: String) {
        guard var dock = self.state.dock else { return }
        dock.removeAll { $0 == key }
        self.state.dock = dock
    }

    private func homeSlot(at point: CGPoint) -> Int? {
        guard let cell = self.homeCell(at: point) else { return nil }
        switch cell.kind {
        case .spacer:
            return self.looseIndex(of: cell)
        case let .app(key):
            if self.item(for: key).map({ BotsFolderStoreCatalog.groupId(for: $0.peer, state: self.state) }) == BotsFolderStoreCatalog.home {
                return self.looseIndex(of: cell)
            }
            return nil
        case .hold, .group:
            return nil
        }
    }

    private func looseIndex(of cell: Cell) -> Int {
        var index = 0
        for candidate in self.cells {
            if candidate.row == cell.row && candidate.column == cell.column && candidate.span == cell.span {
                break
            }
            if self.isHomeLoose(candidate) { index += 1 }
        }
        return index
    }

    private func isHomeLoose(_ cell: Cell) -> Bool {
        switch cell.kind {
        case .spacer:
            return true
        case let .app(key):
            guard let item = self.item(for: key) else { return false }
            return BotsFolderStoreCatalog.groupId(for: item.peer, state: self.state) == BotsFolderStoreCatalog.home
        case .group, .hold:
            return false
        }
    }

    private func homeCell(at point: CGPoint) -> Cell? {
        let local = self.scrollView.convert(point, from: self.view)
        var best: Cell?
        var bestDistance = CGFloat.greatestFiniteMagnitude
        for cell in self.cells {
            if local.x < cell.frame.minX || local.x > cell.frame.maxX { continue }
            var rowTop = cell.frame.minY
            var rowBottom = cell.frame.maxY
            for other in self.cells where abs(other.frame.minY - cell.frame.minY) <= 2 {
                rowTop = min(rowTop, other.frame.minY)
                rowBottom = max(rowBottom, other.frame.maxY)
            }
            if local.y < rowTop || local.y > rowBottom { continue }
            let dx = local.x - cell.frame.midX
            let dy = local.y - (rowTop + rowBottom) / 2
            let distance = dx * dx + dy * dy
            if distance < bestDistance {
                bestDistance = distance
                best = cell
            }
        }
        return best
    }

    private func cell(at point: CGPoint, hitsIcon: Bool) -> Cell? {
        let local = self.contentView.convert(point, from: self.view)
        for cell in self.cells.reversed() {
            let hit = hitsIcon ? cell.iconFrame : cell.frame
            if hit.contains(local) {
                if case .hold = cell.kind {
                    return self.cells.first { candidate in
                        if case let .group(groupId) = candidate.kind, case let .hold(holdId) = cell.kind {
                            return groupId == holdId
                        }
                        return false
                    }
                }
                return cell
            }
        }
        return nil
    }

    private func appPeer(at point: CGPoint) -> EnginePeer? {
        guard let cell = self.cell(at: point, hitsIcon: true), case let .app(key) = cell.kind else { return nil }
        return self.item(for: key)?.peer
    }

    private func groupId(at point: CGPoint) -> String? {
        guard let cell = self.cell(at: point, hitsIcon: true), case let .group(groupId) = cell.kind else { return nil }
        return groupId
    }

    private func dockPeer(at point: CGPoint) -> EnginePeer? {
        guard !self.dock.isHidden, self.dock.frame.contains(point) else { return nil }
        let local = self.dock.convert(point, from: self.view)
        for icon in self.dockIcons where !icon.isHidden && icon.frame.contains(local) {
            return icon.peer
        }
        return nil
    }

    private func dockContains(_ point: CGPoint) -> Bool {
        return !self.dock.isHidden && point.y >= self.dock.frame.minY - 36 && point.y <= self.view.bounds.height
    }

    private func dockIndex(at x: CGFloat) -> Int {
        let keys = self.dockKeys()
        let columns = self.dockColumns(keys.count + (self.dockInsertIndex >= 0 && keys.count < Self.dockLimit ? 1 : 0))
        let inner = max(1, self.dock.bounds.width - 16)
        let cell = max(1, inner / CGFloat(max(1, columns)))
        let gap = max(0, (inner - cell * CGFloat(columns)) / 2)
        let local = x - self.dock.frame.minX - 8 - gap
        var index = Int(floor(local / cell))
        if index < 0 { index = 0 }
        if index > keys.count { index = keys.count }
        return index
    }

    private func handleMinus(at point: CGPoint) -> Bool {
        if self.overlay != nil {
            for icon in self.overlayIcons where icon.minusContains(point, in: self.view) {
                if let peer = icon.peer {
                    self.confirmDeleteApp(peer)
                    return true
                }
            }
            return false
        }
        for icon in self.dockIcons where !self.dock.isHidden && !icon.isHidden && icon.minusContains(point, in: self.view) {
            if let peer = icon.peer {
                self.confirmDeleteApp(peer)
                return true
            }
        }
        let local = self.contentView.convert(point, from: self.view)
        for (index, cell) in self.cells.enumerated() {
            guard index < self.cellViews.count else { continue }
            let view = self.cellViews[index]
            if let icon = view as? BotsFolderIconView, icon.minusContains(local, in: self.contentView), case let .app(key) = cell.kind, let item = self.item(for: key) {
                self.confirmDeleteApp(item.peer)
                return true
            }
            if let plate = view as? BotsFolderPlateView, plate.minusContains(local, in: self.contentView), case let .group(groupId) = cell.kind {
                self.confirmDeleteGroup(groupId)
                return true
            }
        }
        return false
    }

    private func confirmDeleteApp(_ peer: EnginePeer) {
        let alert = UIAlertController(title: BotsFolderStrings.deleteAndBlock, message: peer.compactDisplayTitle, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: BotsFolderStrings.cancel, style: .cancel))
        alert.addAction(UIAlertAction(title: BotsFolderStrings.deleteAndBlock, style: .destructive, handler: { [weak self] _ in
            guard let self else { return }
            let key = BotsFolderStoreCatalog.peerKey(peer.id)
            BotsFolderStoreCatalog.hideApp(key, state: &self.state)
            self.items.removeAll { $0.key == key }
            let block = self.context.engine.privacy.requestUpdatePeerIsBlocked(peerId: peer.id, isBlocked: true)
            let remove = self.context.engine.peers.removePeerChat(peerId: peer.id, reportChatSpam: false)
            let _ = (block |> then(remove) |> deliverOnMainQueue).start()
            self.persist()
            if let groupId = self.overlayGroupId {
                self.openGroup(groupId)
            }
        }))
        self.present(alert)
    }

    private func confirmDeleteGroup(_ groupId: String) {
        let alert = UIAlertController(title: BotsFolderStrings.deleteFolder, message: BotsFolderStoreCatalog.title(for: groupId, state: self.state), preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: BotsFolderStrings.cancel, style: .cancel))
        alert.addAction(UIAlertAction(title: BotsFolderStrings.deleteFolder, style: .destructive, handler: { [weak self] _ in
            guard let self else { return }
            for item in self.members(of: groupId) {
                BotsFolderStoreCatalog.markPlaced(item.key, state: &self.state)
                self.state.overrides[item.key] = BotsFolderStoreCatalog.home
            }
            BotsFolderStoreCatalog.dissolveGroup(groupId, state: &self.state)
            self.closeOverlay()
            self.persist()
        }))
        self.present(alert)
    }

    private func present(_ alert: UIAlertController) {
        var responder: UIResponder? = self.view
        while let current = responder {
            if let controller = current as? UIViewController {
                controller.present(alert, animated: true)
                return
            }
            responder = current.next
        }
    }

    private func openGroup(_ groupId: String) {
        self.closeOverlay(animated: false)
        let members = self.members(of: groupId)
        let overlay = UIView(frame: self.view.bounds)
        let dim = UIView(frame: overlay.bounds)
        dim.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        dim.backgroundColor = UIColor.black.withAlphaComponent(0.34)
        dim.alpha = 0
        overlay.addSubview(dim)
        self.overlayDim = dim
        let panel = UIView()
        panel.clipsToBounds = true
        panel.layer.cornerRadius = 28
        panel.layer.cornerCurve = .circular
        let blur = UIVisualEffectView(effect: UIBlurEffect(style: .systemUltraThinMaterial))
        blur.frame = panel.bounds
        blur.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        blur.isUserInteractionEnabled = false
        panel.addSubview(blur)
        let title = UILabel()
        title.text = BotsFolderStoreCatalog.title(for: groupId, state: self.state)
        title.font = UIFont.systemFont(ofSize: 17, weight: .semibold)
        title.textAlignment = .center
        title.textColor = .white
        title.layer.shadowColor = UIColor.black.cgColor
        title.layer.shadowOpacity = 0.45
        title.layer.shadowRadius = 3
        title.layer.shadowOffset = CGSize(width: 0, height: 1)
        let hint = UILabel()
        hint.text = BotsFolderStrings.newAppsHint
        hint.font = UIFont.systemFont(ofSize: 13)
        hint.textAlignment = .center
        hint.textColor = UIColor.white.withAlphaComponent(0.86)
        hint.numberOfLines = 2
        hint.isHidden = groupId != BotsFolderStoreCatalog.newGroup
        let scroll = UIScrollView()
        scroll.delegate = self
        scroll.clipsToBounds = true
        scroll.isScrollEnabled = true
        scroll.alwaysBounceVertical = members.count > 16
        scroll.delaysContentTouches = false
        scroll.canCancelContentTouches = true
        scroll.showsVerticalScrollIndicator = members.count > 16
        panel.addSubview(title)
        panel.addSubview(hint)
        panel.addSubview(scroll)
        self.overlayScroll = scroll
        self.overlayIconsSettled = false
        overlay.addSubview(panel)
        self.view.addSubview(overlay)
        self.overlay = overlay
        self.overlayPanel = panel
        self.overlayGroupId = groupId
        self.overlayClosing = false
        self.overlayIcons = members.map { item in
            let icon = BotsFolderIconView()
            icon.isUserInteractionEnabled = false
            icon.configure(context: self.context, presentationData: self.presentationData, peer: item.peer, unread: item.unread, editing: self.editingLayout, showTitle: true, fresh: BotsFolderStoreCatalog.isFresh(item.key, state: self.state))
            scroll.addSubview(icon)
            return icon
        }
        let width = min(self.view.bounds.width - 32, 360)
        let rows = max(1, Int(ceil(Double(members.count) / 4.0)))
        let scrollHeight = min(CGFloat(rows) * 96 + 8, 360)
        let hintHeight: CGFloat = hint.isHidden ? 0 : 32
        let header = 56 + hintHeight
        let target = CGRect(x: floor((self.view.bounds.width - width) / 2), y: floor((self.view.bounds.height - scrollHeight - header) / 2), width: width, height: scrollHeight + header)
        panel.frame = target
        title.frame = CGRect(x: 12, y: 12, width: width - 24, height: 24)
        hint.frame = CGRect(x: 12, y: 36, width: width - 24, height: hintHeight)
        scroll.frame = CGRect(x: 8, y: 44 + hintHeight, width: width - 16, height: scrollHeight)
        let iconWidth = floor(scroll.bounds.width / 4)
        for (index, icon) in self.overlayIcons.enumerated() {
            icon.frame = CGRect(x: CGFloat(index % 4) * iconWidth, y: CGFloat(index / 4) * 96, width: iconWidth, height: 90)
            let visible = icon.frame.minY < scroll.bounds.height
            icon.alpha = visible ? 0 : 1
            icon.transform = visible ? CGAffineTransform(scaleX: 0.72, y: 0.72) : .identity
        }
        scroll.contentSize = CGSize(width: scroll.bounds.width, height: CGFloat(rows) * 96)
        let sourceView = self.groupView(groupId)
        self.overlaySourceView = sourceView
        let fromIcon = BotsFolderStoreCatalog.iphoneFoldersEnabled()
        self.scrollView.transform = .identity
        if fromIcon, let source = self.groupSource(groupId) {
            panel.alpha = 0
            panel.transform = .identity
            panel.layer.cornerRadius = 28
            sourceView?.alpha = 0
            let morph = self.makeFolderMorph(groupId: groupId, source: source)
            overlay.addSubview(morph)
            self.overlayMorph = morph
            self.overlayMorphSource = source
            for icon in self.overlayIcons {
                icon.alpha = 1
                icon.transform = .identity
            }
            UIView.animate(withDuration: 0.46, delay: 0, usingSpringWithDamping: 0.88, initialSpringVelocity: 0.2, options: [.allowUserInteraction, .curveEaseOut]) {
                dim.alpha = 1
                morph.frame = target
                morph.layer.cornerRadius = 28
                self.setFolderMorphPreview(morph, visible: false)
                self.scrollView.transform = CGAffineTransform(scaleX: 0.955, y: 0.955)
            }
            UIView.animate(withDuration: 0.18, delay: 0.28, options: [.curveEaseOut, .allowUserInteraction]) {
                panel.alpha = 1
                morph.alpha = 0
            }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in
                guard let self, self.overlayScroll === scroll else { return }
                self.overlayIconsSettled = true
                self.revealOverlayIcons()
                self.overlayMorph?.isHidden = true
            }
        } else {
            panel.alpha = 0
            panel.transform = CGAffineTransform(scaleX: 0.94, y: 0.94)
            UIView.animate(withDuration: 0.52, delay: 0, usingSpringWithDamping: 0.84, initialSpringVelocity: 0.35, options: [.allowUserInteraction]) {
                dim.alpha = 1
                panel.alpha = 1
                panel.center = CGPoint(x: target.midX, y: target.midY)
                panel.transform = .identity
                panel.layer.cornerRadius = 28
                self.scrollView.transform = CGAffineTransform(scaleX: 0.955, y: 0.955)
                sourceView?.alpha = 0
            }
            for (index, icon) in self.overlayIcons.enumerated() where icon.alpha < 1 {
                UIView.animate(withDuration: 0.26, delay: 0.16 + Double(index) * 0.02, options: [.curveEaseOut, .allowUserInteraction]) {
                    icon.alpha = 1
                    icon.transform = .identity
                }
            }
            let settle = 0.16 + Double(max(0, self.overlayIcons.count - 1)) * 0.02 + 0.3
            DispatchQueue.main.asyncAfter(deadline: .now() + settle) { [weak self] in
                guard let self, self.overlayScroll === scroll else { return }
                self.overlayIconsSettled = true
                self.revealOverlayIcons()
            }
        }
    }

    private func makeFolderMorph(groupId: String, source: CGRect) -> UIView {
        let morph = UIView(frame: source)
        morph.clipsToBounds = true
        morph.layer.cornerRadius = min(source.width, source.height) * 0.28
        morph.layer.cornerCurve = .continuous
        let blur = UIVisualEffectView(effect: UIBlurEffect(style: .systemUltraThinMaterial))
        blur.frame = morph.bounds
        blur.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        blur.isUserInteractionEnabled = false
        morph.addSubview(blur)
        if let image = self.folderPlateImage(groupId: groupId, source: source) {
            let preview = UIImageView(image: image)
            preview.frame = morph.bounds
            preview.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            preview.contentMode = .scaleAspectFill
            preview.clipsToBounds = true
            preview.tag = 71
            morph.addSubview(preview)
        }
        return morph
    }

    private func folderPlateImage(groupId: String, source: CGRect) -> UIImage? {
        guard let cell = self.groupView(groupId), source.width > 1, source.height > 1 else { return nil }
        let local = cell.convert(source, from: self.view)
        let format = UIGraphicsImageRendererFormat.default()
        format.opaque = false
        let renderer = UIGraphicsImageRenderer(size: source.size, format: format)
        return renderer.image { context in
            context.cgContext.translateBy(x: -local.minX, y: -local.minY)
            cell.layer.render(in: context.cgContext)
        }
    }

    private func setFolderMorphPreview(_ morph: UIView?, visible: Bool) {
        morph?.viewWithTag(71)?.alpha = visible ? 1 : 0
    }

    public func scrollViewDidScroll(_ scrollView: UIScrollView) {
        if scrollView === self.overlayScroll, scrollView.contentOffset.y > 0.5 || scrollView.isDragging || scrollView.isDecelerating || self.overlayIconsSettled {
            self.revealOverlayIcons()
        }
    }

    private func revealOverlayIcons() {
        for icon in self.overlayIcons {
            icon.layer.removeAllAnimations()
            icon.alpha = 1
            icon.transform = .identity
        }
    }

    private func groupSource(_ groupId: String) -> CGRect? {
        guard let cell = self.cells.first(where: {
            if case let .group(id) = $0.kind { return id == groupId }
            return false
        }) else { return nil }
        return self.contentView.convert(cell.iconFrame, to: self.view)
    }

    private func groupView(_ groupId: String) -> UIView? {
        for (index, cell) in self.cells.enumerated() {
            if case let .group(id) = cell.kind, id == groupId, index < self.cellViews.count {
                return self.cellViews[index]
            }
        }
        return nil
    }

    private func closeOverlay() {
        self.closeOverlay(animated: true)
    }

    private func closeOverlay(animated: Bool) {
        guard let overlay = self.overlay, !self.overlayClosing else {
            if !animated {
                self.removeOverlayNow()
            }
            return
        }
        guard animated, let panel = self.overlayPanel else {
            self.removeOverlayNow()
            return
        }
        self.overlayClosing = true
        let source = self.overlayGroupId.flatMap { self.groupSource($0) } ?? (self.overlayMorphSource.isEmpty ? nil : self.overlayMorphSource)
        let sourceView = self.overlaySourceView
        if BotsFolderStoreCatalog.iphoneFoldersEnabled(), let source, let morph = self.overlayMorph {
            morph.isHidden = false
            morph.alpha = 0
            morph.frame = panel.frame
            morph.layer.cornerRadius = 28
            UIView.animate(withDuration: 0.14, delay: 0, options: [.curveEaseIn, .beginFromCurrentState]) {
                panel.alpha = 0
                morph.alpha = 1
            }
            UIView.animate(withDuration: 0.34, delay: 0.08, options: [.curveEaseInOut, .beginFromCurrentState]) {
                self.overlayDim?.alpha = 0
                self.scrollView.transform = .identity
                morph.frame = source
                morph.layer.cornerRadius = min(source.width, source.height) * 0.28
                self.setFolderMorphPreview(morph, visible: true)
            } completion: { [weak self] _ in
                guard let self, self.overlay === overlay else { return }
                sourceView?.alpha = 1
                self.removeOverlayNow()
            }
            return
        }
        UIView.animate(withDuration: 0.12, delay: 0, options: [.curveEaseIn, .beginFromCurrentState]) {
            for icon in self.overlayIcons {
                icon.alpha = 0
            }
        }
        UIView.animate(withDuration: 0.36, delay: 0, options: [.curveEaseInOut, .beginFromCurrentState]) {
            self.overlayDim?.alpha = 0
            self.scrollView.transform = .identity
            sourceView?.alpha = 1
            panel.alpha = 0
            panel.transform = CGAffineTransform(scaleX: 0.96, y: 0.96)
        } completion: { [weak self] _ in
            guard let self, self.overlay === overlay else { return }
            self.removeOverlayNow()
        }
    }

    private func removeOverlayNow() {
        self.scrollView.transform = .identity
        self.overlaySourceView?.alpha = 1
        self.overlaySourceView = nil
        self.overlay?.removeFromSuperview()
        self.overlay = nil
        self.overlayDim = nil
        self.overlayPanel = nil
        self.overlayMorph = nil
        self.overlayMorphSource = .zero
        self.overlayScroll = nil
        self.overlayIconsSettled = false
        self.overlayGroupId = nil
        self.overlayIcons.removeAll()
        self.overlayClosing = false
    }

    private func overlayIcon(at point: CGPoint) -> EnginePeer? {
        for icon in self.overlayIcons {
            let frame = icon.convert(icon.bounds, to: self.view)
            let iconRect = CGRect(x: frame.midX - 28, y: frame.minY, width: 56, height: 56)
            if iconRect.contains(point) {
                return icon.peer
            }
        }
        return nil
    }

    private func showShapeSheet(_ groupId: String) {
        self.closeOverlay()
        self.shapeSheet?.removeFromSuperview()
        let sheet = BotsFolderShapeSheet(frame: self.view.bounds)
        let members = self.members(of: groupId)
        sheet.present(
            context: self.context,
            presentationData: self.presentationData,
            title: BotsFolderStoreCatalog.title(for: groupId, state: self.state),
            preview: members.map(\.peer),
            shape: BotsFolderStoreCatalog.shape(for: groupId, state: self.state),
            form: BotsFolderStoreCatalog.form(for: groupId, state: self.state),
            canDelete: BotsFolderStoreCatalog.isCustomGroup(groupId, state: self.state) && members.isEmpty,
            onCancel: { [weak self] in
                self?.shapeSheet?.removeFromSuperview()
                self?.shapeSheet = nil
            },
            onDone: { [weak self] title, shape, form in
                guard let self else { return }
                self.state.shapes[groupId] = shape
                self.state.forms[groupId] = "square"
                BotsFolderStoreCatalog.setTitle(groupId, title: title, state: &self.state)
                self.shapeSheet?.removeFromSuperview()
                self.shapeSheet = nil
                self.persist()
            },
            onDelete: { [weak self] in
                guard let self else { return }
                BotsFolderStoreCatalog.removeCustomGroup(groupId, state: &self.state)
                self.shapeSheet?.removeFromSuperview()
                self.shapeSheet = nil
                self.persist()
            }
        )
        self.view.addSubview(sheet)
        self.shapeSheet = sheet
    }

    @objc private func searchChanged() {
        self.searchQuery = self.searchField.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        self.runStoreSearch()
        self.rebuild()
    }

    private func runStoreSearch() {
        self.searchDisposable?.dispose()
        self.storeResults = []
        if self.searchQuery.isEmpty {
            return
        }
        let query = self.searchQuery
        self.searchDisposable = (self.context.engine.contacts.searchRemotePeers(query: query)
        |> deliverOnMainQueue).startStrict(next: { [weak self] mine, global in
            guard let self, self.searchQuery == query else { return }
            var seen = Set<EnginePeer.Id>()
            var found: [EnginePeer] = []
            for result in mine + global {
                let peer = result.peer
                guard case let .user(user) = peer, user.botInfo != nil, seen.insert(peer.id).inserted else { continue }
                if self.visibleItems().contains(where: { $0.peer.id == peer.id }) { continue }
                found.append(peer)
            }
            self.storeResults = found
            self.rebuild()
        })
    }

    public func textFieldShouldReturn(_ textField: UITextField) -> Bool {
        textField.resignFirstResponder()
        return true
    }

    private func renderSearch() {
        self.cellViews.forEach { $0.removeFromSuperview() }
        self.cellViews.removeAll()
        self.searchRows.forEach { $0.removeFromSuperview() }
        self.searchRows.removeAll()
        let needle = self.searchQuery.lowercased()
        let mine = self.visibleItems().filter { $0.peer.compactDisplayTitle.lowercased().contains(needle) }
        var y: CGFloat = 8
        y = self.addSearchSection(title: BotsFolderStrings.myApps, peers: mine.map(\.peer), y: y)
        y = self.addSearchSection(title: BotsFolderStrings.inStore, peers: self.storeResults, y: y)
        self.contentView.frame = CGRect(x: 0, y: 0, width: self.scrollView.bounds.width, height: y + 12)
        self.scrollView.contentSize = self.contentView.bounds.size
    }

    private func addSearchSection(title: String, peers: [EnginePeer], y: CGFloat) -> CGFloat {
        var cursor = y
        if peers.isEmpty { return cursor }
        let header = UILabel(frame: CGRect(x: 16, y: cursor, width: self.scrollView.bounds.width - 32, height: 24))
        header.text = title
        header.font = UIFont.systemFont(ofSize: 13, weight: .semibold)
        header.textColor = self.presentationData.theme.list.itemSecondaryTextColor
        self.contentView.addSubview(header)
        self.searchRows.append(header)
        cursor += 28
        for peer in peers {
            let row = BotsFolderSearchRow(frame: CGRect(x: 12, y: cursor, width: self.scrollView.bounds.width - 24, height: 52))
            row.configure(context: self.context, presentationData: self.presentationData, peer: peer)
            row.isUserInteractionEnabled = false
            self.contentView.addSubview(row)
            self.searchRows.append(row)
            cursor += 56
        }
        return cursor + 8
    }

    private func searchPeer(at point: CGPoint) -> EnginePeer? {
        let local = self.contentView.convert(point, from: self.view)
        for row in self.searchRows {
            if let row = row as? BotsFolderSearchRow, row.frame.contains(local) {
                return row.peer
            }
        }
        return nil
    }

    private func reloadWallpaper() {
        let active = BotsFolderStoreHelper.isWallpaperActive()
        self.wallpaperView.image = active ? BotsFolderStoreHelper.wallpaperImage() : nil
        self.wallpaperView.isHidden = !active
        self.blurView.isHidden = !active || !BotsFolderStoreHelper.isWallpaperBlur()
        let tone = BotsFolderStoreHelper.wallpaperTone()
        if tone > 0.01 {
            self.toneView.backgroundColor = UIColor.white.withAlphaComponent(tone * 0.47)
        } else if tone < -0.01 {
            self.toneView.backgroundColor = UIColor.black.withAlphaComponent(-tone * 0.43)
        } else {
            self.toneView.backgroundColor = .clear
        }
        self.toneView.isHidden = !active
        if active && BotsFolderStoreHelper.isWallpaperMotion() {
            if self.wallpaperMotionLink == nil {
                let link = CADisplayLink(target: self, selector: #selector(self.tickWallpaperMotion))
                link.add(to: .main, forMode: .common)
                self.wallpaperMotionLink = link
            }
        } else {
            self.wallpaperMotionLink?.invalidate()
            self.wallpaperMotionLink = nil
            self.wallpaperView.transform = .identity
        }
    }

    @objc private func tickWallpaperMotion() {
        let t = CGFloat(CACurrentMediaTime().truncatingRemainder(dividingBy: 18) / 18) * .pi * 2
        self.wallpaperView.transform = CGAffineTransform(translationX: sin(t) * 6, y: cos(t) * 4).scaledBy(x: 1.03, y: 1.03)
    }

    private func updateEmptyText() {
        self.emptyLabel.attributedText = NSAttributedString(string: BotsFolderStrings.emptyHome, font: Font.regular(15), textColor: self.presentationData.theme.list.itemSecondaryTextColor, paragraphAlignment: .center)
    }
}

private final class BotsHomeTileBorderView: UIView {
    var radius: CGFloat = 15

    override init(frame: CGRect) {
        super.init(frame: frame)
        self.isUserInteractionEnabled = false
        self.backgroundColor = .clear
        self.isOpaque = false
        self.contentMode = .redraw
    }

    required init?(coder: NSCoder) { fatalError() }

    override func draw(_ rect: CGRect) {
        let scale = max(UIScreen.main.scale, 1)
        let line = 1 / scale
        let path = UIBezierPath(roundedRect: self.bounds.insetBy(dx: line / 2, dy: line / 2), cornerRadius: max(0, self.radius - line / 2))
        UIColor.white.withAlphaComponent(0.55).setStroke()
        path.lineWidth = line
        path.stroke()
    }
}

private final class BotsHomeSlotView: UIView {
    var hot = false {
        didSet { self.setNeedsDisplay() }
    }

    override init(frame: CGRect) {
        super.init(frame: frame)
        self.isUserInteractionEnabled = false
        self.backgroundColor = .clear
        self.isOpaque = false
        self.contentMode = .redraw
    }

    required init?(coder: NSCoder) { fatalError() }

    override func draw(_ rect: CGRect) {
        let scale = max(UIScreen.main.scale, 1)
        let line = (self.hot ? 2 : 1) / scale
        let side: CGFloat = 60
        let originX = (((self.bounds.width - side) / 2) * scale).rounded() / scale
        let tile = CGRect(x: originX, y: 4, width: side, height: side)
        let radius = floor(side * 0.25)
        let path = UIBezierPath(roundedRect: tile.insetBy(dx: line / 2, dy: line / 2), cornerRadius: max(0, radius - line / 2))
        UIColor.white.withAlphaComponent(self.hot ? 0.28 : 0.16).setFill()
        path.fill()
    }
}

private final class BotsFolderPlateView: UIView {
    private let plate = UIVisualEffectView(effect: UIBlurEffect(style: .systemChromeMaterial))
    private let border = BotsHomeTileBorderView()
    private var icons: [UIView] = []
    private let titleLabel = UILabel()
    private let badge = UILabel()
    private let minus = UIView()
    private var configuredContext: AccountContext?
    private var configuredPresentation: PresentationData?
    private var preview: [EnginePeer] = []
    private var shape = "compact"
    private var form = "square"
    private var fresh = false
    private var unread = 0

    override init(frame: CGRect) {
        super.init(frame: frame)
        self.clipsToBounds = false
        self.plate.clipsToBounds = true
        self.plate.layer.cornerRadius = 16
        self.plate.layer.cornerCurve = .circular
        self.addSubview(self.plate)
        self.addSubview(self.border)
        self.titleLabel.font = UIFont.systemFont(ofSize: 11)
        self.titleLabel.textAlignment = .center
        self.titleLabel.lineBreakMode = .byTruncatingTail
        self.addSubview(self.titleLabel)
        self.badge.font = UIFont.systemFont(ofSize: 11, weight: .bold)
        self.badge.textAlignment = .center
        self.badge.textColor = .white
        self.badge.backgroundColor = UIColor.systemBlue
        self.badge.clipsToBounds = true
        self.addSubview(self.badge)
        self.minus.backgroundColor = UIColor(white: 0.95, alpha: 0.92)
        self.minus.layer.cornerRadius = 8
        self.minus.isHidden = true
        let bar = UIView(frame: CGRect(x: 4, y: 7.2, width: 8, height: 1.6))
        bar.backgroundColor = UIColor(white: 0.36, alpha: 1)
        self.minus.addSubview(bar)
        self.addSubview(self.minus)
    }

    required init?(coder: NSCoder) { fatalError() }

    func configure(context: AccountContext, presentationData: PresentationData, title: String, preview: [EnginePeer], unread: Int, shape: String, form: String, editing: Bool, fresh: Bool = false) {
        self.configuredContext = context
        self.configuredPresentation = presentationData
        self.preview = preview
        self.shape = shape
        self.form = "square"
        self.fresh = fresh
        self.unread = unread
        self.titleLabel.text = title
        applyBotsHomeTitleStyle(self.titleLabel, presentationData: presentationData)
        self.badge.isHidden = unread <= 0 && !fresh
        self.badge.text = unread > 0 ? (unread > 99 ? "99+" : "\(unread)") : ""
        self.minus.isHidden = !editing
        self.border.isHidden = true
        self.setNeedsLayout()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard let context = self.configuredContext, let presentationData = self.configuredPresentation else { return }
        let plateRect: CGRect
        if self.form == "stack" {
            let width = min(self.bounds.width - 16, 64)
            let height = max(96, self.bounds.height - 52)
            plateRect = CGRect(x: floor((self.bounds.width - width) / 2), y: 4, width: width, height: height)
        } else {
            let side: CGFloat
            if self.shape == "xxl" {
                side = min(self.bounds.width - 24, 168)
            } else if self.shape == "large" {
                side = min(self.bounds.width - 16, 156)
            } else {
                side = 64
            }
            plateRect = CGRect(x: floor((self.bounds.width - side) / 2), y: 4, width: side, height: side)
        }
        self.plate.frame = plateRect
        let radius: CGFloat = self.shape == "compact" && self.form != "stack" ? 16 : 22
        self.plate.layer.cornerRadius = radius
        self.plate.layer.cornerCurve = .circular
        self.border.frame = plateRect
        self.border.radius = radius
        self.border.setNeedsDisplay()
        self.icons.forEach { $0.removeFromSuperview() }
        self.icons.removeAll()
        let limit = self.form == "stack" ? 4 : (self.shape == "large" ? 7 : 9)
        let shown = Array(self.preview.prefix(limit))
        if self.form == "stack" {
            let count = max(1, shown.count)
            let pad: CGFloat = 8
            let gap: CGFloat = 5
            let section = (plateRect.height - pad * 2 - gap * CGFloat(count - 1)) / CGFloat(count)
            let icon = max(14, min(plateRect.width - pad * 2, section))
            for (index, peer) in shown.enumerated() {
                let view = self.avatar(peer: peer, context: context, presentationData: presentationData, side: icon)
                view.frame = CGRect(x: plateRect.minX + (plateRect.width - icon) / 2, y: plateRect.minY + pad + CGFloat(index) * (section + gap) + (section - icon) / 2, width: icon, height: icon)
                self.addSubview(view)
                self.icons.append(view)
            }
        } else if self.shape == "large" {
            let gap = max(6, plateRect.width / 16)
            let big = (plateRect.width - gap * 3) / 2
            let spots = [(0, 0), (1, 0), (0, 1)]
            for index in 0 ..< min(3, shown.count) {
                let view = self.avatar(peer: shown[index], context: context, presentationData: presentationData, side: big)
                view.frame = CGRect(x: plateRect.minX + gap + CGFloat(spots[index].0) * (big + gap), y: plateRect.minY + gap + CGFloat(spots[index].1) * (big + gap), width: big, height: big)
                self.addSubview(view)
                self.icons.append(view)
            }
            let miniGap = max(3, big / 12)
            let mini = max(12, (big - miniGap) / 2)
            for index in 0 ..< min(4, max(0, shown.count - 3)) {
                let view = self.avatar(peer: shown[index + 3], context: context, presentationData: presentationData, side: mini)
                let column = index % 2
                let row = index / 2
                view.frame = CGRect(x: plateRect.minX + gap + big + gap + CGFloat(column) * (mini + miniGap), y: plateRect.minY + gap + big + gap + CGFloat(row) * (mini + miniGap), width: mini, height: mini)
                self.addSubview(view)
                self.icons.append(view)
            }
        } else {
            let pad = max(7, plateRect.width * 0.12)
            let gap = max(3, plateRect.width * 0.06)
            let mini = max(12, (plateRect.width - pad * 2 - gap * 2) / 3)
            for (index, peer) in shown.enumerated() {
                let view = self.avatar(peer: peer, context: context, presentationData: presentationData, side: mini)
                let column = index % 3
                let row = index / 3
                view.frame = CGRect(x: plateRect.minX + pad + CGFloat(column) * (mini + gap), y: plateRect.minY + pad + CGFloat(row) * (mini + gap), width: mini, height: mini)
                self.addSubview(view)
                self.icons.append(view)
            }
        }
        self.titleLabel.frame = CGRect(x: 4, y: plateRect.maxY + 4, width: self.bounds.width - 8, height: 16)
        if self.unread <= 0 && self.fresh {
            self.badge.frame = CGRect(x: plateRect.maxX - 8, y: plateRect.minY - 2, width: 10, height: 10)
            self.badge.layer.cornerRadius = 5
        } else {
            let badgeWidth = max(18, self.badge.intrinsicContentSize.width + 8)
            self.badge.frame = CGRect(x: plateRect.maxX - badgeWidth + 2, y: plateRect.minY - 2, width: badgeWidth, height: 18)
            self.badge.layer.cornerRadius = 9
        }
        self.minus.frame = CGRect(x: plateRect.minX - 4, y: plateRect.minY - 4, width: 16, height: 16)
        self.bringSubviewToFront(self.border)
        self.bringSubviewToFront(self.minus)
        self.bringSubviewToFront(self.badge)
    }

    func minusContains(_ point: CGPoint, in view: UIView) -> Bool {
        guard !self.minus.isHidden else { return false }
        let frame = self.minus.convert(self.minus.bounds, to: view).insetBy(dx: -8, dy: -8)
        return frame.contains(point)
    }

    private func avatar(peer: EnginePeer, context: AccountContext, presentationData: PresentationData, side: CGFloat) -> UIView {
        let node = AvatarNode(font: avatarPlaceholderFont(size: 12))
        node.frame = CGRect(x: 0, y: 0, width: side, height: side)
        node.setPeer(context: context, theme: presentationData.theme, peer: peer, emptyColor: presentationData.theme.list.mediaPlaceholderColor, clipStyle: .roundedRect, synchronousLoad: false, displayDimensions: CGSize(width: max(side, 1), height: max(side, 1)))
        return node.view
    }
}

private final class BotsFolderIconView: UIView {
    private(set) var peer: EnginePeer?
    private let avatar = AvatarNode(font: avatarPlaceholderFont(size: 20))
    private let border = BotsHomeTileBorderView()
    private let title = UILabel()
    private let badge = UILabel()
    private let minus = UIView()
    private var configuredContext: AccountContext?
    private var configuredPresentation: PresentationData?
    private var showTitle = true
    private var unread = 0
    private var fresh = false

    override init(frame: CGRect) {
        super.init(frame: frame)
        self.clipsToBounds = false
        self.addSubview(self.avatar.view)
        self.addSubview(self.border)
        self.title.font = UIFont.systemFont(ofSize: 11)
        self.title.textAlignment = .center
        self.title.lineBreakMode = .byTruncatingTail
        self.addSubview(self.title)
        self.badge.font = UIFont.systemFont(ofSize: 11, weight: .bold)
        self.badge.textAlignment = .center
        self.badge.textColor = .white
        self.badge.backgroundColor = UIColor.systemBlue
        self.badge.clipsToBounds = true
        self.addSubview(self.badge)
        self.minus.backgroundColor = UIColor(white: 0.95, alpha: 0.92)
        self.minus.layer.cornerRadius = 8
        self.minus.isHidden = true
        let bar = UIView(frame: CGRect(x: 4, y: 7.2, width: 8, height: 1.6))
        bar.backgroundColor = UIColor(white: 0.36, alpha: 1)
        self.minus.addSubview(bar)
        self.addSubview(self.minus)
    }

    required init?(coder: NSCoder) { fatalError() }

    func configure(context: AccountContext, presentationData: PresentationData, peer: EnginePeer, unread: Int, editing: Bool, showTitle: Bool, fresh: Bool = false) {
        self.peer = peer
        self.configuredContext = context
        self.configuredPresentation = presentationData
        self.showTitle = showTitle
        self.unread = unread
        self.fresh = fresh
        self.title.text = peer.compactDisplayTitle
        applyBotsHomeTitleStyle(self.title, presentationData: presentationData)
        self.title.isHidden = !showTitle
        self.badge.isHidden = unread <= 0 && !fresh
        self.badge.text = unread > 0 ? (unread > 99 ? "99+" : "\(unread)") : ""
        self.minus.isHidden = !editing
        self.border.isHidden = true
        self.setNeedsLayout()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard let peer = self.peer, let context = self.configuredContext, let presentationData = self.configuredPresentation else { return }
        let side = min(60, max(28, self.bounds.width - 8))
        let scale = UIScreen.main.scale
        let originX = (((self.bounds.width - side) / 2) * scale).rounded() / scale
        self.avatar.frame = CGRect(x: originX, y: 4, width: side, height: side)
        self.avatar.setPeer(context: context, theme: presentationData.theme, peer: peer, emptyColor: presentationData.theme.list.mediaPlaceholderColor, clipStyle: .roundedRect, synchronousLoad: false, displayDimensions: CGSize(width: side, height: side))
        self.border.frame = self.avatar.frame
        self.border.radius = floor(side * 0.25)
        self.border.setNeedsDisplay()
        self.title.frame = CGRect(x: 2, y: self.avatar.frame.maxY + 3, width: self.bounds.width - 4, height: 16)
        if self.unread <= 0 && self.fresh {
            self.badge.frame = CGRect(x: self.avatar.frame.maxX - 8, y: self.avatar.frame.minY - 2, width: 10, height: 10)
            self.badge.layer.cornerRadius = 5
        } else {
            let badgeWidth = max(18, self.badge.intrinsicContentSize.width + 8)
            self.badge.frame = CGRect(x: self.avatar.frame.maxX - badgeWidth + 4, y: self.avatar.frame.minY - 3, width: badgeWidth, height: 18)
            self.badge.layer.cornerRadius = 9
        }
        self.minus.frame = CGRect(x: self.avatar.frame.minX - 5, y: self.avatar.frame.minY - 5, width: 16, height: 16)
        self.bringSubviewToFront(self.border)
        self.bringSubviewToFront(self.minus)
        self.bringSubviewToFront(self.badge)
    }

    func minusContains(_ point: CGPoint, in view: UIView) -> Bool {
        guard !self.minus.isHidden else { return false }
        let frame = self.minus.convert(self.minus.bounds, to: view).insetBy(dx: -8, dy: -8)
        return frame.contains(point)
    }
}

private final class BotsFolderSearchRow: UIView {
    private(set) var peer: EnginePeer?
    private let avatar = AvatarNode(font: avatarPlaceholderFont(size: 16))
    private let title = UILabel()

    override init(frame: CGRect) {
        super.init(frame: frame)
        self.addSubview(self.avatar.view)
        self.title.font = UIFont.systemFont(ofSize: 16)
        self.addSubview(self.title)
    }

    required init?(coder: NSCoder) { fatalError() }

    func configure(context: AccountContext, presentationData: PresentationData, peer: EnginePeer) {
        self.peer = peer
        self.avatar.frame = CGRect(x: 4, y: 6, width: 40, height: 40)
        self.avatar.setPeer(context: context, theme: presentationData.theme, peer: peer, emptyColor: presentationData.theme.list.mediaPlaceholderColor, clipStyle: .roundedRect, synchronousLoad: false, displayDimensions: CGSize(width: 40, height: 40))
        self.title.text = peer.compactDisplayTitle
        applyBotsHomeTitleStyle(self.title, presentationData: presentationData)
        self.title.frame = CGRect(x: 54, y: 0, width: self.bounds.width - 62, height: self.bounds.height)
    }
}

private final class BotsFolderShapeSheet: UIView, UITextFieldDelegate {
    private let dim = UIView()
    private let card = UIView()
    private let nameField = UITextField()
    private let preview = BotsFolderPlateView()
    private var shape = "compact"
    private var form = "square"
    private var shapeButtons: [UIButton] = []
    private var previewPeers: [EnginePeer] = []
    private var context: AccountContext?
    private var presentationData: PresentationData?
    private var onCancel: (() -> Void)?
    private var onDone: ((String, String, String) -> Void)?
    private var onDelete: (() -> Void)?
    private let deleteButton = UIButton(type: .system)

    override init(frame: CGRect) {
        super.init(frame: frame)
        self.dim.backgroundColor = UIColor.black.withAlphaComponent(0.45)
        self.dim.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(self.cancel)))
        self.addSubview(self.dim)
        self.card.backgroundColor = .systemBackground
        self.card.layer.cornerRadius = 28
        self.card.layer.maskedCorners = [.layerMinXMinYCorner, .layerMaxXMinYCorner]
        self.addSubview(self.card)
        self.nameField.borderStyle = .roundedRect
        self.nameField.delegate = self
        self.card.addSubview(self.nameField)
        self.card.addSubview(self.preview)
        self.deleteButton.setTitle(BotsFolderStrings.deleteFolder, for: .normal)
        self.deleteButton.setTitleColor(.systemRed, for: .normal)
        self.deleteButton.addTarget(self, action: #selector(self.deleteFolder), for: .touchUpInside)
        self.card.addSubview(self.deleteButton)
    }

    required init?(coder: NSCoder) { fatalError() }

    func present(context: AccountContext, presentationData: PresentationData, title: String, preview: [EnginePeer], shape: String, form: String, canDelete: Bool, onCancel: @escaping () -> Void, onDone: @escaping (String, String, String) -> Void, onDelete: @escaping () -> Void) {
        self.context = context
        self.presentationData = presentationData
        self.previewPeers = preview
        self.shape = shape
        self.form = "square"
        self.onCancel = onCancel
        self.onDone = onDone
        self.onDelete = onDelete
        self.nameField.text = title
        self.deleteButton.isHidden = !canDelete
        self.card.backgroundColor = presentationData.theme.list.plainBackgroundColor
        self.nameField.textColor = presentationData.theme.list.itemPrimaryTextColor
        self.rebuildChoices()
        self.refreshPreview()
        self.setNeedsLayout()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        self.dim.frame = self.bounds
        let height = min(self.bounds.height - 40, 500)
        self.card.frame = CGRect(x: 0, y: self.bounds.height - height, width: self.bounds.width, height: height)
        self.nameField.frame = CGRect(x: 16, y: 56, width: self.bounds.width - 32, height: 40)
        self.preview.frame = CGRect(x: 16, y: 108, width: self.bounds.width - 32, height: 180)
        let buttonWidth = (self.bounds.width - 48) / 3
        for (index, button) in self.shapeButtons.enumerated() {
            button.frame = CGRect(x: 16 + CGFloat(index) * (buttonWidth + 8), y: 300, width: buttonWidth, height: 44)
        }
        self.deleteButton.frame = CGRect(x: 16, y: 360, width: self.bounds.width - 32, height: 36)
        self.card.viewWithTag(91)?.frame = CGRect(x: 8, y: 8, width: 44, height: 36)
        self.card.viewWithTag(92)?.frame = CGRect(x: self.bounds.width - 52, y: 8, width: 44, height: 36)
        self.card.viewWithTag(93)?.frame = CGRect(x: 56, y: 8, width: self.bounds.width - 112, height: 36)
    }

    private func rebuildChoices() {
        self.shapeButtons.forEach { $0.removeFromSuperview() }
        self.shapeButtons.removeAll()
        let shapes = [("compact", BotsFolderStrings.sizeRegular), ("large", BotsFolderStrings.sizeLarge), ("xxl", "XXL")]
        for (id, title) in shapes {
            let button = UIButton(type: .system)
            button.setTitle(title, for: .normal)
            button.tag = id == "compact" ? 0 : id == "large" ? 1 : 2
            button.addTarget(self, action: #selector(self.chooseShape(_:)), for: .touchUpInside)
            self.card.addSubview(button)
            self.shapeButtons.append(button)
        }
        let cancel = UIButton(type: .system)
        cancel.setTitle("✕", for: .normal)
        cancel.frame = CGRect(x: 8, y: 8, width: 44, height: 36)
        cancel.addTarget(self, action: #selector(self.cancel), for: .touchUpInside)
        cancel.tag = 91
        self.card.viewWithTag(91)?.removeFromSuperview()
        self.card.addSubview(cancel)
        let done = UIButton(type: .system)
        done.setTitle("✓", for: .normal)
        done.tag = 92
        done.addTarget(self, action: #selector(self.done), for: .touchUpInside)
        self.card.viewWithTag(92)?.removeFromSuperview()
        self.card.addSubview(done)
        let title = UILabel()
        title.text = BotsFolderStrings.editGroup
        title.font = UIFont.systemFont(ofSize: 17, weight: .semibold)
        title.textAlignment = .center
        title.tag = 93
        self.card.viewWithTag(93)?.removeFromSuperview()
        self.card.addSubview(title)
        self.setNeedsLayout()
    }

    override func layoutIfNeeded() {
        super.layoutIfNeeded()
    }

    private func refreshPreview() {
        guard let context = self.context, let presentationData = self.presentationData else { return }
        self.preview.configure(context: context, presentationData: presentationData, title: self.nameField.text ?? "", preview: self.previewPeers, unread: 0, shape: self.shape, form: "square", editing: false)
        for button in self.shapeButtons {
            let id = button.tag == 0 ? "compact" : button.tag == 1 ? "large" : "xxl"
            button.tintColor = id == self.shape ? UIColor.systemBlue : presentationData.theme.list.itemPrimaryTextColor
        }
    }

    @objc private func chooseShape(_ sender: UIButton) {
        self.shape = sender.tag == 0 ? "compact" : sender.tag == 1 ? "large" : "xxl"
        self.refreshPreview()
    }

    @objc private func cancel() { self.onCancel?() }
    @objc private func done() { self.onDone?(self.nameField.text ?? "", self.shape, "square") }
    @objc private func deleteFolder() { self.onDelete?() }

    func textFieldShouldReturn(_ textField: UITextField) -> Bool {
        textField.resignFirstResponder()
        self.refreshPreview()
        return true
    }
}

private final class BotsHomeWallpaperPickSession: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
    private weak var node: BotsFolderStoreNode?

    init(node: BotsFolderStoreNode) {
        self.node = node
    }

    func start(from host: UIViewController) {
        let picker = UIImagePickerController()
        picker.sourceType = .photoLibrary
        picker.delegate = self
        host.present(picker, animated: true)
    }

    func imagePickerControllerDidCancel(_ picker: UIImagePickerController) {
        picker.dismiss(animated: true)
    }

    func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
        let image = info[.originalImage] as? UIImage
        picker.dismiss(animated: true) { [weak self] in
            guard let image else { return }
            _ = BotsFolderStoreHelper.saveWallpaper(
                image,
                blur: BotsFolderStoreHelper.isWallpaperBlur(),
                motion: BotsFolderStoreHelper.isWallpaperMotion(),
                tone: BotsFolderStoreHelper.wallpaperTone()
            )
            self?.node?.refreshAppearance()
        }
    }
}

private func applyBotsHomeTitleStyle(_ label: UILabel, presentationData: PresentationData) {
    if BotsFolderStoreHelper.isWallpaperActive() {
        label.textColor = .white
        label.layer.shadowColor = UIColor.black.cgColor
        label.layer.shadowOpacity = 0.8
        label.layer.shadowRadius = 2
        label.layer.shadowOffset = CGSize(width: 0, height: 1)
        label.layer.masksToBounds = false
    } else {
        label.textColor = presentationData.theme.list.itemPrimaryTextColor
        label.layer.shadowOpacity = 0
    }
}
