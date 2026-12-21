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

/// iOS-style Mini App home screen.
/// Tap an icon to open the Mini App. Long-press opens the chat.
/// A group expands from its icon when iPhone-style groups are on.
public final class BotsFolderStoreNode: ASDisplayNode, UICollectionViewDataSource, UICollectionViewDelegateFlowLayout {
    private struct Item: Equatable {
        let peer: EnginePeer
        let unread: Int
        static func ==(lhs: Item, rhs: Item) -> Bool {
            return lhs.peer.id == rhs.peer.id && lhs.unread == rhs.unread
        }
    }

    private let context: AccountContext
    private var presentationData: PresentationData
    public var openBotChat: ((EnginePeer) -> Void)?
    public var openBotApp: ((EnginePeer) -> Void)?

    private let emptyLabel = ImmediateTextNode()
    private let editButton = UIButton(type: .system)
    private let dock = UIVisualEffectView(effect: UIBlurEffect(style: .systemChromeMaterial))
    private var dockButtons: [BotsFolderIconView] = []
    private var collectionView: UICollectionView?
    private var overlay: BotsFolderGroupOverlay?
    private var items: [Item] = []
    private var state: BotsFolderStoreCatalog.State = .empty
    private var editingLayout = false
    private var disposable: Disposable?
    private var validLayout: (CGSize, UIEdgeInsets)?

    private static let columns: CGFloat = 4
    private static let inset: CGFloat = 18
    private static let spacing: CGFloat = 14
    private static let dockLimit = 4

    public init(context: AccountContext, presentationData: PresentationData) {
        self.context = context
        self.presentationData = presentationData
        self.state = BotsFolderStoreCatalog.load(accountId: context.account.peerId.toInt64())
        super.init()
        self.setViewBlock({ UITracingLayerView() })
        self.backgroundColor = .clear
        self.emptyLabel.maximumNumberOfLines = 0
        self.emptyLabel.textAlignment = .center
        self.addSubnode(self.emptyLabel)
        self.updateEmptyText()
    }

    deinit { self.disposable?.dispose() }

    override public func didLoad() {
        super.didLoad()
        let layout = UICollectionViewFlowLayout()
        layout.minimumInteritemSpacing = Self.spacing
        layout.minimumLineSpacing = 18
        let collectionView = UICollectionView(frame: self.bounds, collectionViewLayout: layout)
        collectionView.backgroundColor = .clear
        collectionView.alwaysBounceVertical = true
        collectionView.showsVerticalScrollIndicator = false
        collectionView.contentInsetAdjustmentBehavior = .never
        collectionView.dataSource = self
        collectionView.delegate = self
        collectionView.register(BotsFolderGroupCell.self, forCellWithReuseIdentifier: BotsFolderGroupCell.reuseId)
        self.view.addSubview(collectionView)
        self.collectionView = collectionView

        self.dock.clipsToBounds = true
        self.dock.layer.cornerRadius = 28
        self.view.addSubview(self.dock)
        for _ in 0 ..< Self.dockLimit {
            let icon = BotsFolderIconView()
            icon.isHidden = true
            icon.onTap = { [weak self] peer in self?.openBotApp?(peer) }
            icon.onLongPress = { [weak self] peer in self?.openBotChat?(peer) }
            self.dock.contentView.addSubview(icon)
            self.dockButtons.append(icon)
        }

        self.editButton.setTitle("Edit", for: .normal)
        self.editButton.titleLabel?.font = UIFont.systemFont(ofSize: 16, weight: .semibold)
        self.editButton.addTarget(self, action: #selector(self.toggleEdit), for: .touchUpInside)
        self.view.addSubview(self.editButton)
        self.reload()
    }

    public func updatePresentationData(_ presentationData: PresentationData) {
        self.presentationData = presentationData
        self.updateEmptyText()
        self.collectionView?.reloadData()
        self.layoutDock()
        if let (size, insets) = self.validLayout {
            self.updateLayout(size: size, insets: insets, transition: .immediate)
        }
    }

    public func updateLayout(size: CGSize, insets: UIEdgeInsets, transition: ContainedViewLayoutTransition) {
        self.validLayout = (size, insets)
        let dockHeight: CGFloat = 86
        let dockFrame = CGRect(x: 16, y: size.height - insets.bottom - dockHeight - 8, width: size.width - 32, height: dockHeight)
        transition.updateFrame(view: self.dock, frame: dockFrame)
        self.layoutDock()
        transition.updateFrame(view: self.editButton, frame: CGRect(x: size.width - 72, y: insets.top + 4, width: 60, height: 32))
        var contentInsets = insets
        contentInsets.top += 40
        contentInsets.bottom += dockHeight + 24
        if let collectionView = self.collectionView {
            transition.updateFrame(view: collectionView, frame: CGRect(origin: .zero, size: size))
            collectionView.contentInset = contentInsets
            collectionView.scrollIndicatorInsets = contentInsets
        }
        let emptySize = self.emptyLabel.updateLayout(CGSize(width: max(1, size.width - 48), height: size.height))
        transition.updateFrame(node: self.emptyLabel, frame: CGRect(x: floor((size.width - emptySize.width) / 2), y: floor((size.height - emptySize.height) / 2), width: emptySize.width, height: emptySize.height))
        let empty = self.items.isEmpty
        self.emptyLabel.isHidden = !empty
        self.collectionView?.isHidden = empty
        self.dock.isHidden = empty
        self.editButton.isHidden = empty
        self.editButton.setTitleColor(self.presentationData.theme.list.itemAccentColor, for: .normal)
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
            self.items = items
            self.collectionView?.reloadData()
            self.layoutDock()
            if let (size, insets) = self.validLayout {
                self.updateLayout(size: size, insets: insets, transition: .immediate)
            }
        })
    }

    private func persist() {
        BotsFolderStoreCatalog.save(self.state, accountId: self.context.account.peerId.toInt64())
        self.collectionView?.reloadData()
        self.layoutDock()
    }

    private func visibleGroups() -> [BotsFolderStoreCatalog.Group] {
        BotsFolderStoreCatalog.groups(in: self.state).filter { $0.custom || !self.members(of: $0.id).isEmpty }
    }

    private func members(of groupId: String) -> [Item] {
        self.items.filter { BotsFolderStoreCatalog.groupId(for: $0.peer, state: self.state) == groupId }
    }

    private func dockItems() -> [Item] {
        let keys = self.state.dock ?? self.items.prefix(Self.dockLimit).map { BotsFolderStoreCatalog.peerKey($0.peer.id) }
        return keys.compactMap { key in self.items.first(where: { BotsFolderStoreCatalog.peerKey($0.peer.id) == key }) }.prefix(Self.dockLimit).map { $0 }
    }

    private func layoutDock() {
        let items = self.dockItems()
        let width = self.dock.bounds.width
        let icon: CGFloat = 52
        let gap = max(8, (width - icon * CGFloat(Self.dockLimit)) / CGFloat(Self.dockLimit + 1))
        for index in 0 ..< self.dockButtons.count {
            let button = self.dockButtons[index]
            let x = gap + CGFloat(index) * (icon + gap)
            button.frame = CGRect(x: x, y: 10, width: icon, height: 66)
            if index < items.count {
                button.isHidden = false
                button.configure(context: self.context, presentationData: self.presentationData, peer: items[index].peer, unread: items[index].unread, editing: false, showTitle: false)
            } else {
                button.isHidden = true
            }
        }
    }

    @objc private func toggleEdit() {
        self.editingLayout.toggle()
        self.editButton.setTitle(self.editingLayout ? "Done" : "Edit", for: .normal)
        self.collectionView?.reloadData()
    }

    private func openGroup(_ group: BotsFolderStoreCatalog.Group, from cell: UICollectionViewCell?) {
        let members = self.members(of: group.id)
        let overlay = self.overlay ?? BotsFolderGroupOverlay()
        self.overlay = overlay
        if overlay.superview == nil { self.view.addSubview(overlay) }
        overlay.frame = self.bounds
        let source = cell?.convert(cell?.bounds ?? .zero, to: self.view) ?? CGRect(x: self.bounds.midX, y: self.bounds.midY, width: 60, height: 60)
        overlay.present(
            title: group.title,
            items: members.map { ($0.peer, $0.unread) },
            context: self.context,
            presentationData: self.presentationData,
            source: source,
            zoom: BotsFolderStoreCatalog.iphoneFoldersEnabled(),
            onOpenApp: { [weak self] peer in self?.openBotApp?(peer) },
            onOpenChat: { [weak self] peer in self?.openBotChat?(peer) },
            onClose: { [weak overlay] in overlay?.dismissOverlay() }
        )
    }

    public func collectionView(_ collectionView: UICollectionView, numberOfItemsInSection section: Int) -> Int {
        self.visibleGroups().count
    }

    public func collectionView(_ collectionView: UICollectionView, cellForItemAt indexPath: IndexPath) -> UICollectionViewCell {
        let cell = collectionView.dequeueReusableCell(withReuseIdentifier: BotsFolderGroupCell.reuseId, for: indexPath) as! BotsFolderGroupCell
        let group = self.visibleGroups()[indexPath.item]
        let members = self.members(of: group.id)
        cell.configure(
            context: self.context,
            presentationData: self.presentationData,
            title: members.count == 1 ? (members[0].peer.compactDisplayTitle) : group.title,
            preview: members.prefix(9).map { $0.peer },
            unread: members.reduce(0) { $0 + $1.unread },
            large: members.count > 1 && BotsFolderStoreCatalog.shape(for: group.id, state: self.state) != "compact",
            editing: self.editingLayout,
            singleApp: members.count == 1
        )
        return cell
    }

    public func collectionView(_ collectionView: UICollectionView, didSelectItemAt indexPath: IndexPath) {
        let group = self.visibleGroups()[indexPath.item]
        let members = self.members(of: group.id)
        if members.count == 1, !self.editingLayout {
            self.openBotApp?(members[0].peer)
            return
        }
        if self.editingLayout {
            self.state.shapes[group.id] = BotsFolderStoreCatalog.shape(for: group.id, state: self.state) == "large" ? "compact" : "large"
            self.persist()
            return
        }
        self.openGroup(group, from: collectionView.cellForItem(at: indexPath))
    }

    public func collectionView(_ collectionView: UICollectionView, layout collectionViewLayout: UICollectionViewLayout, sizeForItemAt indexPath: IndexPath) -> CGSize {
        let width = collectionView.bounds.width
        let available = max(1, width - Self.inset * 2 - Self.spacing * (Self.columns - 1))
        let side = floor(available / Self.columns)
        let group = self.visibleGroups()[indexPath.item]
        let shape = BotsFolderStoreCatalog.shape(for: group.id, state: self.state)
        if shape == "xxl" {
            return CGSize(width: side * 4 + Self.spacing * 3, height: side * 2 + 42)
        }
        if shape == "large" {
            return CGSize(width: side * 2 + Self.spacing, height: side * 2 + 36)
        }
        return CGSize(width: side, height: side + 28)
    }

    public func collectionView(_ collectionView: UICollectionView, layout collectionViewLayout: UICollectionViewLayout, insetForSectionAt section: Int) -> UIEdgeInsets {
        UIEdgeInsets(top: 8, left: Self.inset, bottom: 8, right: Self.inset)
    }

    private func updateEmptyText() {
        self.emptyLabel.attributedText = NSAttributedString(string: "No apps yet\nOpen a Mini App once — it will appear here", font: Font.regular(15), textColor: self.presentationData.theme.list.itemSecondaryTextColor, paragraphAlignment: .center)
    }
}

private final class BotsFolderGroupOverlay: UIView {
    private let dim = UIView()
    private let panel = UIVisualEffectView(effect: UIBlurEffect(style: .systemUltraThinMaterial))
    private let titleLabel = UILabel()
    private let grid = UIScrollView()
    private var icons: [BotsFolderIconView] = []

    override init(frame: CGRect) {
        super.init(frame: frame)
        self.dim.backgroundColor = UIColor.black.withAlphaComponent(0.28)
        self.dim.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(self.dismissOverlay)))
        self.addSubview(self.dim)
        self.panel.clipsToBounds = true
        self.panel.layer.cornerRadius = 32
        self.panel.layer.cornerCurve = .continuous
        self.grid.alwaysBounceVertical = true
        self.grid.showsVerticalScrollIndicator = true
        self.addSubview(self.panel)
        self.titleLabel.font = UIFont.systemFont(ofSize: 16, weight: .semibold)
        self.titleLabel.textAlignment = .center
        self.panel.contentView.addSubview(self.titleLabel)
        self.panel.contentView.addSubview(self.grid)
    }

    required init?(coder: NSCoder) { fatalError() }

    func present(title: String, items: [(EnginePeer, Int)], context: AccountContext, presentationData: PresentationData, source: CGRect, zoom: Bool, onOpenApp: @escaping (EnginePeer) -> Void, onOpenChat: @escaping (EnginePeer) -> Void, onClose: @escaping () -> Void) {
        self.titleLabel.text = title
        self.titleLabel.textColor = presentationData.theme.list.itemPrimaryTextColor
        self.icons.forEach { $0.removeFromSuperview() }
        self.icons = items.map { item in
            let icon = BotsFolderIconView()
            icon.onTap = { onOpenApp($0); onClose() }
            icon.onLongPress = { onOpenChat($0); onClose() }
            self.grid.addSubview(icon)
            return icon
        }
        self.layoutPanel(source: source, animated: false)
        for (index, item) in items.enumerated() where index < self.icons.count {
            self.icons[index].configure(context: context, presentationData: presentationData, peer: item.0, unread: item.1, editing: false, showTitle: true)
        }
        self.dim.alpha = 0
        if zoom {
            self.panel.transform = CGAffineTransform(scaleX: 0.18, y: 0.18)
            self.panel.center = CGPoint(x: source.midX, y: source.midY)
        } else {
            self.panel.alpha = 0
        }
        UIView.animate(withDuration: 0.42, delay: 0, usingSpringWithDamping: 0.82, initialSpringVelocity: 0.4, options: [.curveEaseOut]) {
            self.dim.alpha = 1
            self.panel.alpha = 1
            self.panel.transform = .identity
            self.layoutPanel(source: source, animated: false)
        }
    }

    @objc func dismissOverlay() {
        UIView.animate(withDuration: 0.22, animations: {
            self.dim.alpha = 0
            self.panel.alpha = 0
            self.panel.transform = CGAffineTransform(scaleX: 0.86, y: 0.86)
        }, completion: { _ in
            self.removeFromSuperview()
        })
    }

    private func layoutPanel(source: CGRect, animated: Bool) {
        _ = source
        _ = animated
        self.dim.frame = self.bounds
        let width = min(self.bounds.width - 28, 340)
        let rows = max(1, Int(ceil(Double(self.icons.count) / 4.0)))
        let visibleRows = min(rows, 3)
        let height = min(self.bounds.height - 80, CGFloat(72 + visibleRows * 86))
        self.panel.bounds = CGRect(x: 0, y: 0, width: width, height: height)
        self.panel.center = CGPoint(x: self.bounds.midX, y: self.bounds.midY - 20)
        self.titleLabel.frame = CGRect(x: 16, y: 14, width: width - 32, height: 24)
        self.grid.frame = CGRect(x: 12, y: 48, width: width - 24, height: height - 60)
        let iconW = floor((self.grid.bounds.width - 18) / 4)
        for (index, icon) in self.icons.enumerated() {
            let column = index % 4
            let row = index / 4
            icon.frame = CGRect(x: CGFloat(column) * (iconW + 6), y: CGFloat(row) * 82, width: iconW, height: 76)
        }
        self.grid.contentSize = CGSize(width: self.grid.bounds.width, height: CGFloat(rows) * 82)
    }
}

private final class BotsFolderGroupCell: UICollectionViewCell {
    static let reuseId = "BotsFolderGroupCell"
    private let plate = UIVisualEffectView(effect: UIBlurEffect(style: .systemChromeMaterial))
    private var icons: [BotsFolderIconView] = []
    private let titleLabel = UILabel()
    private let badge = UILabel()

    override init(frame: CGRect) {
        super.init(frame: frame)
        self.plate.clipsToBounds = true
        self.plate.layer.cornerRadius = 18
        self.contentView.addSubview(self.plate)
        for _ in 0 ..< 9 {
            let icon = BotsFolderIconView()
            icon.isUserInteractionEnabled = false
            self.plate.contentView.addSubview(icon)
            self.icons.append(icon)
        }
        self.titleLabel.font = UIFont.systemFont(ofSize: 11)
        self.titleLabel.textAlignment = .center
        self.titleLabel.numberOfLines = 2
        self.contentView.addSubview(self.titleLabel)
        self.badge.font = UIFont.systemFont(ofSize: 11, weight: .bold)
        self.badge.textAlignment = .center
        self.badge.textColor = .white
        self.badge.backgroundColor = UIColor.systemBlue
        self.badge.clipsToBounds = true
        self.contentView.addSubview(self.badge)
    }
    required init?(coder: NSCoder) { fatalError() }

    func configure(context: AccountContext, presentationData: PresentationData, title: String, preview: [EnginePeer], unread: Int, large: Bool, editing: Bool, singleApp: Bool = false) {
        self.titleLabel.text = title
        self.titleLabel.textColor = presentationData.theme.list.itemPrimaryTextColor
        let plateSide = singleApp ? min(self.bounds.width - 8, 60) : (large ? min(self.bounds.width - 8, 148) : min(self.bounds.width - 6, 68))
        self.plate.frame = CGRect(x: floor((self.bounds.width - (large && !singleApp ? self.bounds.width - 8 : plateSide)) / 2), y: 0, width: large && !singleApp ? self.bounds.width - 8 : plateSide, height: large && !singleApp ? 68 : plateSide)
        self.plate.layer.cornerRadius = singleApp ? 14 : 16
        let columns = singleApp ? 1 : (large ? 6 : 3)
        let inset: CGFloat = singleApp ? 0 : 5
        let mini = singleApp ? self.plate.bounds.width : floor((self.plate.bounds.width - inset * 2) / CGFloat(columns))
        for index in 0 ..< self.icons.count {
            let icon = self.icons[index]
            if index < preview.count && index < (singleApp ? 1 : (large ? 6 : 9)) && mini > 8 {
                icon.isHidden = false
                if singleApp {
                    icon.frame = self.plate.bounds
                } else {
                    let column = index % columns
                    let row = index / columns
                    icon.frame = CGRect(x: inset + CGFloat(column) * mini, y: inset + CGFloat(row) * mini, width: mini - 2, height: mini - 2)
                }
                icon.configure(context: context, presentationData: presentationData, peer: preview[index], unread: 0, editing: false, showTitle: false)
            } else {
                icon.isHidden = true
            }
        }
        self.titleLabel.frame = CGRect(x: 0, y: self.plate.frame.maxY + 4, width: self.bounds.width, height: 28)
        self.badge.isHidden = unread <= 0
        self.badge.text = unread > 99 ? "99+" : "\(unread)"
        self.badge.frame = CGRect(x: self.plate.frame.maxX - 16, y: -2, width: max(18, self.badge.intrinsicContentSize.width + 8), height: 18)
        self.badge.layer.cornerRadius = 9
        self.contentView.layer.removeAnimation(forKey: "jiggle")
        if editing {
            let animation = CAKeyframeAnimation(keyPath: "transform.rotation")
            animation.values = [-0.03, 0.03, -0.03]
            animation.duration = 0.18
            animation.repeatCount = .infinity
            self.contentView.layer.add(animation, forKey: "jiggle")
        }
    }
}

private final class BotsFolderIconView: UIView {
    var onTap: ((EnginePeer) -> Void)?
    var onLongPress: ((EnginePeer) -> Void)?
    private var peer: EnginePeer?
    private var configuredContext: AccountContext?
    private var configuredPresentation: PresentationData?
    private var configuredUnread = 0
    private var configuredShowTitle = false
    private let avatar = AvatarNode(font: avatarPlaceholderFont(size: 20))
    private let title = UILabel()

    override init(frame: CGRect) {
        super.init(frame: frame)
        self.addSubview(self.avatar.view)
        self.title.font = UIFont.systemFont(ofSize: 11)
        self.title.textAlignment = .center
        self.title.numberOfLines = 2
        self.addSubview(self.title)
        self.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(self.tapped)))
        let press = UILongPressGestureRecognizer(target: self, action: #selector(self.pressed(_:)))
        press.minimumPressDuration = 0.35
        self.addGestureRecognizer(press)
    }
    required init?(coder: NSCoder) { fatalError() }

    func configure(context: AccountContext, presentationData: PresentationData, peer: EnginePeer, unread: Int, editing: Bool, showTitle: Bool) {
        _ = editing
        self.peer = peer
        self.configuredContext = context
        self.configuredPresentation = presentationData
        self.configuredUnread = unread
        self.configuredShowTitle = showTitle
        self.title.text = peer.compactDisplayTitle
        self.title.textColor = presentationData.theme.list.itemPrimaryTextColor
        self.setNeedsLayout()
        self.layoutIfNeeded()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard let peer = self.peer, let context = self.configuredContext, let presentationData = self.configuredPresentation else {
            return
        }
        let side = self.configuredShowTitle ? min(max(self.bounds.width, 1), 56) : min(max(self.bounds.width, 1), max(self.bounds.height, 1))
        self.avatar.frame = CGRect(x: floor((self.bounds.width - side) / 2), y: 0, width: side, height: side)
        self.avatar.setPeer(context: context, theme: presentationData.theme, peer: peer, emptyColor: presentationData.theme.list.mediaPlaceholderColor, clipStyle: .roundedRect, synchronousLoad: false, displayDimensions: CGSize(width: max(side, 1), height: max(side, 1)))
        self.title.isHidden = !self.configuredShowTitle
        self.title.frame = CGRect(x: 0, y: side + 2, width: self.bounds.width, height: 28)
        _ = self.configuredUnread
    }

    @objc private func tapped() { if let peer { self.onTap?(peer) } }
    @objc private func pressed(_ gesture: UILongPressGestureRecognizer) {
        if gesture.state == .began, let peer { self.onLongPress?(peer) }
    }
}
