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

/// Home-screen style grid of Mini Apps for a Bots folder.
/// Tap → bot chat; long-press → Mini App.
/// Apps are grouped by purpose. Edit moves an app, pins it to the dock, or creates a group.
final class BotsFolderStoreNode: ASDisplayNode, UICollectionViewDataSource, UICollectionViewDelegateFlowLayout {
    private struct Item: Equatable {
        let peer: EnginePeer
        let unread: Int

        static func ==(lhs: Item, rhs: Item) -> Bool {
            return lhs.peer.id == rhs.peer.id && lhs.unread == rhs.unread
        }
    }

    private enum Screen: Equatable {
        case home
        case group(String)
    }

    private enum Entry {
        case app(Item)
        case group(BotsFolderStoreCatalog.Group, preview: [Item], unread: Int)
    }

    private let context: AccountContext
    private var presentationData: PresentationData

    var openBotChat: ((EnginePeer) -> Void)?
    var openBotApp: ((EnginePeer) -> Void)?

    private let emptyLabel: ImmediateTextNode
    private let titleLabel: ImmediateTextNode
    private let backButton: UIButton
    private let editButton: UIButton
    private var collectionView: UICollectionView?
    private var items: [Item] = []
    private var state: BotsFolderStoreCatalog.State = .empty
    private var screen: Screen = .home
    private var editingLayout = false

    private var disposable: Disposable?
    private var validLayout: (CGSize, UIEdgeInsets)?

    private static let columns: CGFloat = 4.0
    private static let horizontalInset: CGFloat = 12.0
    private static let cellSpacing: CGFloat = 8.0
    private static let headerHeight: CGFloat = 36.0
    private static let dockLimit = 4

    init(context: AccountContext, presentationData: PresentationData) {
        self.context = context
        self.presentationData = presentationData
        self.state = BotsFolderStoreCatalog.load(accountId: context.account.peerId.toInt64())

        self.emptyLabel = ImmediateTextNode()
        self.emptyLabel.isUserInteractionEnabled = false
        self.emptyLabel.maximumNumberOfLines = 0
        self.emptyLabel.textAlignment = .center

        self.titleLabel = ImmediateTextNode()
        self.titleLabel.isUserInteractionEnabled = false
        self.titleLabel.maximumNumberOfLines = 1

        self.backButton = UIButton(type: .system)
        self.editButton = UIButton(type: .system)

        super.init()

        self.setViewBlock({
            return UITracingLayerView()
        })
        self.backgroundColor = .clear
        self.addSubnode(self.emptyLabel)
        self.addSubnode(self.titleLabel)
        self.updateEmptyText()
    }

    deinit {
        self.disposable?.dispose()
    }

    override func didLoad() {
        super.didLoad()

        let layout = UICollectionViewFlowLayout()
        layout.minimumInteritemSpacing = Self.cellSpacing
        layout.minimumLineSpacing = Self.cellSpacing
        layout.scrollDirection = .vertical

        let collectionView = UICollectionView(frame: self.bounds, collectionViewLayout: layout)
        collectionView.backgroundColor = .clear
        collectionView.alwaysBounceVertical = true
        collectionView.showsVerticalScrollIndicator = false
        collectionView.contentInsetAdjustmentBehavior = .never
        collectionView.dataSource = self
        collectionView.delegate = self
        collectionView.register(BotsFolderStoreCell.self, forCellWithReuseIdentifier: BotsFolderStoreCell.reuseId)
        collectionView.register(BotsFolderGroupCell.self, forCellWithReuseIdentifier: BotsFolderGroupCell.reuseId)
        collectionView.register(BotsFolderSectionHeader.self, forSupplementaryViewOfKind: UICollectionView.elementKindSectionHeader, withReuseIdentifier: BotsFolderSectionHeader.reuseId)
        self.view.addSubview(collectionView)
        self.collectionView = collectionView

        let longPress = UILongPressGestureRecognizer(target: self, action: #selector(self.handleLongPress(_:)))
        collectionView.addGestureRecognizer(longPress)

        self.backButton.setTitle("Back", for: .normal)
        self.backButton.addTarget(self, action: #selector(self.handleBack), for: .touchUpInside)
        self.view.addSubview(self.backButton)

        self.editButton.addTarget(self, action: #selector(self.handleEdit), for: .touchUpInside)
        self.view.addSubview(self.editButton)
        self.updateHeader()

        self.reload()
    }

    func updatePresentationData(_ presentationData: PresentationData) {
        self.presentationData = presentationData
        self.updateEmptyText()
        self.updateHeader()
        self.collectionView?.reloadData()
        if let (size, insets) = self.validLayout {
            self.updateLayout(size: size, insets: insets, transition: .immediate)
        }
    }

    func updateLayout(size: CGSize, insets: UIEdgeInsets, transition: ContainedViewLayoutTransition) {
        self.validLayout = (size, insets)

        let headerY = insets.top
        transition.updateFrame(view: self.backButton, frame: CGRect(x: 8.0, y: headerY, width: 64.0, height: Self.headerHeight))
        transition.updateFrame(view: self.editButton, frame: CGRect(x: size.width - 72.0, y: headerY, width: 64.0, height: Self.headerHeight))
        let titleSize = self.titleLabel.updateLayout(CGSize(width: max(1.0, size.width - 160.0), height: Self.headerHeight))
        transition.updateFrame(node: self.titleLabel, frame: CGRect(origin: CGPoint(x: floor((size.width - titleSize.width) / 2.0), y: headerY + floor((Self.headerHeight - titleSize.height) / 2.0)), size: titleSize))

        var collectionInsets = insets
        collectionInsets.top += Self.headerHeight
        let collectionFrame = CGRect(origin: CGPoint(), size: size)
        if let collectionView = self.collectionView {
            transition.updateFrame(view: collectionView, frame: collectionFrame)
            collectionView.contentInset = collectionInsets
            collectionView.scrollIndicatorInsets = collectionInsets
        }

        let emptySize = self.emptyLabel.updateLayout(CGSize(width: max(1.0, size.width - 48.0), height: size.height))
        let emptyFrame = CGRect(
            origin: CGPoint(x: floor((size.width - emptySize.width) / 2.0), y: floor((size.height - emptySize.height) / 2.0)),
            size: emptySize
        )
        transition.updateFrame(node: self.emptyLabel, frame: emptyFrame)

        self.emptyLabel.isHidden = !self.items.isEmpty
        self.collectionView?.isHidden = self.items.isEmpty
        self.editButton.isHidden = self.items.isEmpty
    }

    func reload() {
        self.disposable?.dispose()

        let context = self.context
        let recentApps = context.engine.peers.recentApps()
        let chatList = context.account.viewTracker.tailChatListView(groupId: .root, count: 200)

        self.disposable = (combineLatest(queue: .mainQueue(), recentApps, chatList)
        |> mapToSignal { recentIds, chatListView -> Signal<[Item], NoError> in
            var orderedIds: [EnginePeer.Id] = []
            var seen = Set<EnginePeer.Id>()

            for id in recentIds {
                if !seen.contains(id) {
                    seen.insert(id)
                    orderedIds.append(id)
                }
            }

            for entry in chatListView.0.entries.reversed() {
                if case let .MessageEntry(messageEntry) = entry {
                    let peerId = messageEntry.index.messageIndex.id.peerId
                    if peerId.namespace == Namespaces.Peer.CloudUser, !seen.contains(peerId) {
                        seen.insert(peerId)
                        orderedIds.append(peerId)
                    }
                }
            }

            if orderedIds.isEmpty {
                return .single([])
            }

            return context.engine.data.subscribe(
                EngineDataMap(orderedIds.map { TelegramEngine.EngineData.Item.Peer.Peer(id: $0) }),
                EngineDataMap(orderedIds.map { TelegramEngine.EngineData.Item.Messages.PeerUnreadState(id: $0) })
            )
            |> map { peers, unreadStates -> [Item] in
                var result: [Item] = []
                for id in orderedIds {
                    guard let maybePeer = peers[id], let peer = maybePeer else {
                        continue
                    }
                    guard case let .user(user) = peer, user.botInfo != nil else {
                        continue
                    }
                    let unreadState = unreadStates[id]
                    var unread = unreadState?.count ?? 0
                    if unread <= 0, unreadState?.isMarkedUnread == true {
                        unread = 1
                    }
                    result.append(Item(peer: peer, unread: max(0, unread)))
                }
                return result
            }
        }
        |> deliverOnMainQueue).startStrict(next: { [weak self] items in
            guard let self else {
                return
            }
            self.items = items
            if case let .group(groupId) = self.screen, !self.visibleGroups().contains(where: { $0.id == groupId }) {
                self.screen = .home
            }
            self.emptyLabel.isHidden = !items.isEmpty
            self.collectionView?.isHidden = items.isEmpty
            self.updateHeader()
            self.collectionView?.reloadData()
            if let (size, insets) = self.validLayout {
                self.updateLayout(size: size, insets: insets, transition: .immediate)
            }
        })
    }

    private var accountId: Int64 {
        return self.context.account.peerId.toInt64()
    }

    private func persist() {
        BotsFolderStoreCatalog.save(self.state, accountId: self.accountId)
        self.collectionView?.reloadData()
        self.updateHeader()
    }

    private func item(for key: String) -> Item? {
        return self.items.first(where: { BotsFolderStoreCatalog.peerKey($0.peer.id) == key })
    }

    private func dockItems() -> [Item] {
        let keys: [String]
        if let dock = self.state.dock {
            keys = dock
        } else {
            keys = self.items.prefix(Self.dockLimit).map { BotsFolderStoreCatalog.peerKey($0.peer.id) }
        }
        var result: [Item] = []
        for key in keys {
            if let item = self.item(for: key) {
                result.append(item)
            }
            if result.count == Self.dockLimit {
                break
            }
        }
        return result
    }

    private func members(of groupId: String) -> [Item] {
        return self.items.filter { BotsFolderStoreCatalog.groupId(for: $0.peer, state: self.state) == groupId }
    }

    private func visibleGroups() -> [BotsFolderStoreCatalog.Group] {
        return BotsFolderStoreCatalog.groups(in: self.state).filter { group in
            group.custom || !self.members(of: group.id).isEmpty
        }
    }

    private func entries(in section: Int) -> [Entry] {
        switch self.screen {
        case .home:
            if section == 0 {
                return self.dockItems().map { .app($0) }
            }
            return self.visibleGroups().map { group in
                let members = self.members(of: group.id)
                let unread = members.reduce(0) { $0 + $1.unread }
                return .group(group, preview: Array(members.prefix(4)), unread: unread)
            }
        case let .group(groupId):
            return self.members(of: groupId).map { .app($0) }
        }
    }

    private func updateEmptyText() {
        self.emptyLabel.attributedText = NSAttributedString(
            string: "No apps yet\nOpen a Mini App once — it will appear here",
            font: Font.regular(15.0),
            textColor: self.presentationData.theme.list.itemSecondaryTextColor,
            paragraphAlignment: .center
        )
    }

    private func updateHeader() {
        let accent = self.presentationData.theme.list.itemAccentColor
        self.backButton.setTitleColor(accent, for: .normal)
        self.editButton.setTitleColor(accent, for: .normal)
        self.editButton.setTitle(self.editingLayout ? "Done" : "Edit", for: .normal)
        switch self.screen {
        case .home:
            self.backButton.isHidden = true
            self.titleLabel.attributedText = NSAttributedString(
                string: self.editingLayout ? "Edit Home" : "Apps",
                font: Font.semibold(16.0),
                textColor: self.presentationData.theme.list.itemPrimaryTextColor
            )
        case let .group(groupId):
            self.backButton.isHidden = false
            self.titleLabel.attributedText = NSAttributedString(
                string: BotsFolderStoreCatalog.title(for: groupId, state: self.state),
                font: Font.semibold(16.0),
                textColor: self.presentationData.theme.list.itemPrimaryTextColor
            )
        }
        self.titleLabel.isHidden = self.items.isEmpty
        self.editButton.isHidden = self.items.isEmpty
    }

    @objc private func handleBack() {
        self.screen = .home
        self.updateHeader()
        self.collectionView?.reloadData()
        self.collectionView?.setContentOffset(CGPoint(x: 0.0, y: -(self.collectionView?.contentInset.top ?? 0.0)), animated: false)
    }

    @objc private func handleEdit() {
        if self.editingLayout {
            self.editingLayout = false
            self.updateHeader()
            self.collectionView?.reloadData()
            return
        }
        self.editingLayout = true
        self.updateHeader()
        self.collectionView?.reloadData()
        self.presentEditMenu()
    }

    private func presentEditMenu() {
        let sheet = UIAlertController(title: "Edit Home", message: "Tap an app to move it or pin it to the dock.", preferredStyle: .actionSheet)
        sheet.addAction(UIAlertAction(title: "New Group", style: .default, handler: { [weak self] _ in
            self?.promptNewGroup(moving: nil)
        }))
        sheet.addAction(UIAlertAction(title: "Done", style: .cancel, handler: { [weak self] _ in
            self?.editingLayout = false
            self?.updateHeader()
            self?.collectionView?.reloadData()
        }))
        self.present(sheet)
    }

    @objc private func handleLongPress(_ gesture: UILongPressGestureRecognizer) {
        guard gesture.state == .began, !self.editingLayout, let collectionView = self.collectionView else {
            return
        }
        let point = gesture.location(in: collectionView)
        guard let indexPath = collectionView.indexPathForItem(at: point) else {
            return
        }
        let entries = self.entries(in: indexPath.section)
        guard indexPath.item < entries.count, case let .app(item) = entries[indexPath.item] else {
            return
        }
        self.openBotApp?(item.peer)
    }

    private func presentAppActions(_ item: Item) {
        let sheet = UIAlertController(title: item.peer.compactDisplayTitle, message: nil, preferredStyle: .actionSheet)
        let key = BotsFolderStoreCatalog.peerKey(item.peer.id)
        let dockKeys = self.dockItems().map { BotsFolderStoreCatalog.peerKey($0.peer.id) }
        if dockKeys.contains(key) {
            sheet.addAction(UIAlertAction(title: "Remove from Dock", style: .default, handler: { [weak self] _ in
                self?.removeFromDock(key)
            }))
        } else {
            sheet.addAction(UIAlertAction(title: "Pin to Dock", style: .default, handler: { [weak self] _ in
                self?.pinToDock(key)
            }))
        }
        sheet.addAction(UIAlertAction(title: "Move to Group", style: .default, handler: { [weak self] _ in
            self?.presentGroupPicker(for: item)
        }))
        sheet.addAction(UIAlertAction(title: "Cancel", style: .cancel))
        self.present(sheet)
    }

    private func presentGroupPicker(for item: Item) {
        let sheet = UIAlertController(title: "Move to Group", message: nil, preferredStyle: .actionSheet)
        let current = BotsFolderStoreCatalog.groupId(for: item.peer, state: self.state)
        for group in BotsFolderStoreCatalog.groups(in: self.state) where group.id != current {
            sheet.addAction(UIAlertAction(title: group.title, style: .default, handler: { [weak self] _ in
                self?.move(item, to: group.id)
            }))
        }
        sheet.addAction(UIAlertAction(title: "New Group", style: .default, handler: { [weak self] _ in
            self?.promptNewGroup(moving: item)
        }))
        if self.state.overrides[BotsFolderStoreCatalog.peerKey(item.peer.id)] != nil {
            sheet.addAction(UIAlertAction(title: "Use Automatic Group", style: .default, handler: { [weak self] _ in
                guard let self else { return }
                self.state.overrides.removeValue(forKey: BotsFolderStoreCatalog.peerKey(item.peer.id))
                self.persist()
            }))
        }
        sheet.addAction(UIAlertAction(title: "Cancel", style: .cancel))
        self.present(sheet)
    }

    private func promptNewGroup(moving item: Item?) {
        let alert = UIAlertController(title: "New Group", message: nil, preferredStyle: .alert)
        alert.addTextField { field in
            field.placeholder = "Group name"
            field.autocapitalizationType = .words
        }
        alert.addAction(UIAlertAction(title: "Cancel", style: .cancel))
        alert.addAction(UIAlertAction(title: "Create", style: .default, handler: { [weak self, weak alert] _ in
            guard let self else { return }
            let title = alert?.textFields?.first?.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            guard !title.isEmpty else { return }
            let id = "custom-\(UUID().uuidString)"
            self.state.customGroups.append(BotsFolderStoreCatalog.CustomGroup(id: id, title: title))
            if let item {
                self.state.overrides[BotsFolderStoreCatalog.peerKey(item.peer.id)] = id
            }
            self.persist()
        }))
        self.present(alert)
    }

    private func move(_ item: Item, to groupId: String) {
        self.state.overrides[BotsFolderStoreCatalog.peerKey(item.peer.id)] = groupId
        if case let .group(openId) = self.screen, openId != groupId, self.members(of: openId).isEmpty, !(BotsFolderStoreCatalog.groups(in: self.state).first(where: { $0.id == openId })?.custom ?? false) {
            self.screen = .home
        }
        self.persist()
    }

    private func pinToDock(_ key: String) {
        var dock = self.state.dock ?? self.dockItems().map { BotsFolderStoreCatalog.peerKey($0.peer.id) }
        dock.removeAll(where: { $0 == key })
        dock.insert(key, at: 0)
        if dock.count > Self.dockLimit {
            dock = Array(dock.prefix(Self.dockLimit))
        }
        self.state.dock = dock
        self.persist()
    }

    private func removeFromDock(_ key: String) {
        var dock = self.state.dock ?? self.dockItems().map { BotsFolderStoreCatalog.peerKey($0.peer.id) }
        dock.removeAll(where: { $0 == key })
        self.state.dock = dock
        self.persist()
    }

    private func present(_ controller: UIViewController) {
        if let popover = controller.popoverPresentationController {
            popover.sourceView = self.editButton
            popover.sourceRect = self.editButton.bounds
        }
        var responder: UIResponder? = self.view
        while let current = responder {
            if let viewController = current as? UIViewController {
                viewController.present(controller, animated: true)
                return
            }
            responder = current.next
        }
        self.view.window?.rootViewController?.present(controller, animated: true)
    }

    func numberOfSections(in collectionView: UICollectionView) -> Int {
        switch self.screen {
        case .home:
            return 2
        case .group:
            return 1
        }
    }

    func collectionView(_ collectionView: UICollectionView, numberOfItemsInSection section: Int) -> Int {
        return self.entries(in: section).count
    }

    func collectionView(_ collectionView: UICollectionView, cellForItemAt indexPath: IndexPath) -> UICollectionViewCell {
        let entries = self.entries(in: indexPath.section)
        let entry = entries[indexPath.item]
        switch entry {
        case let .app(item):
            let cell = collectionView.dequeueReusableCell(withReuseIdentifier: BotsFolderStoreCell.reuseId, for: indexPath) as! BotsFolderStoreCell
            cell.configure(
                context: self.context,
                presentationData: self.presentationData,
                peer: item.peer,
                unread: item.unread
            )
            cell.contentView.alpha = self.editingLayout ? 0.72 : 1.0
            return cell
        case let .group(group, preview, unread):
            let cell = collectionView.dequeueReusableCell(withReuseIdentifier: BotsFolderGroupCell.reuseId, for: indexPath) as! BotsFolderGroupCell
            cell.configure(
                context: self.context,
                presentationData: self.presentationData,
                title: group.title,
                preview: preview.map { $0.peer },
                unread: unread
            )
            return cell
        }
    }

    func collectionView(_ collectionView: UICollectionView, didSelectItemAt indexPath: IndexPath) {
        let entries = self.entries(in: indexPath.section)
        guard indexPath.item < entries.count else {
            return
        }
        switch entries[indexPath.item] {
        case let .app(item):
            if self.editingLayout {
                self.presentAppActions(item)
            } else {
                self.openBotChat?(item.peer)
            }
        case let .group(group, _, _):
            self.screen = .group(group.id)
            self.updateHeader()
            self.collectionView?.reloadData()
        }
    }

    func collectionView(_ collectionView: UICollectionView, viewForSupplementaryElementOfKind kind: String, at indexPath: IndexPath) -> UICollectionReusableView {
        let header = collectionView.dequeueReusableSupplementaryView(ofKind: kind, withReuseIdentifier: BotsFolderSectionHeader.reuseId, for: indexPath) as! BotsFolderSectionHeader
        let title: String
        if case .home = self.screen {
            title = indexPath.section == 0 ? "Recent" : "Groups"
        } else {
            title = ""
        }
        header.configure(title: title, presentationData: self.presentationData)
        return header
    }

    func collectionView(_ collectionView: UICollectionView, layout collectionViewLayout: UICollectionViewLayout, referenceSizeForHeaderInSection section: Int) -> CGSize {
        if case .home = self.screen, !self.entries(in: section).isEmpty {
            return CGSize(width: collectionView.bounds.width, height: 28.0)
        }
        return .zero
    }

    func collectionView(_ collectionView: UICollectionView, layout collectionViewLayout: UICollectionViewLayout, sizeForItemAt indexPath: IndexPath) -> CGSize {
        let width = collectionView.bounds.width
        let available = max(1.0, width - Self.horizontalInset * 2.0 - Self.cellSpacing * (Self.columns - 1.0))
        let side = floor(available / Self.columns)
        return CGSize(width: side, height: side + 28.0)
    }

    func collectionView(_ collectionView: UICollectionView, layout collectionViewLayout: UICollectionViewLayout, insetForSectionAt section: Int) -> UIEdgeInsets {
        return UIEdgeInsets(top: 4.0, left: Self.horizontalInset, bottom: 10.0, right: Self.horizontalInset)
    }
}

private final class BotsFolderSectionHeader: UICollectionReusableView {
    static let reuseId = "BotsFolderSectionHeader"
    private let label = UILabel()

    override init(frame: CGRect) {
        super.init(frame: frame)
        self.label.font = UIFont.systemFont(ofSize: 13.0, weight: .semibold)
        self.addSubview(self.label)
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        self.label.frame = CGRect(x: 16.0, y: 4.0, width: max(1.0, self.bounds.width - 32.0), height: 20.0)
    }

    func configure(title: String, presentationData: PresentationData) {
        self.label.text = title
        self.label.textColor = presentationData.theme.list.itemSecondaryTextColor
    }
}

private final class BotsFolderGroupCell: UICollectionViewCell {
    static let reuseId = "BotsFolderGroupCell"

    private let plate = UIView()
    private var avatarNodes: [AvatarNode] = []
    private let titleNode = ImmediateTextNode()
    private let badgeBackground = ASImageNode()
    private let badgeText = ImmediateTextNode()

    override init(frame: CGRect) {
        super.init(frame: frame)
        self.plate.layer.cornerRadius = 16.0
        self.plate.clipsToBounds = true
        self.contentView.addSubview(self.plate)
        for _ in 0 ..< 4 {
            let avatar = AvatarNode(font: avatarPlaceholderFont(size: 13.0))
            self.avatarNodes.append(avatar)
            self.plate.addSubview(avatar.view)
        }
        self.titleNode.maximumNumberOfLines = 2
        self.titleNode.textAlignment = .center
        self.titleNode.isUserInteractionEnabled = false
        self.contentView.addSubview(self.titleNode.view)
        self.badgeBackground.displaysAsynchronously = false
        self.badgeBackground.displayWithoutProcessing = true
        self.badgeText.isUserInteractionEnabled = false
        self.contentView.addSubview(self.badgeBackground.view)
        self.contentView.addSubview(self.badgeText.view)
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func configure(context: AccountContext, presentationData: PresentationData, title: String, preview: [EnginePeer], unread: Int) {
        let iconSide = min(self.bounds.width, max(48.0, self.bounds.width - 8.0))
        self.plate.frame = CGRect(x: floor((self.bounds.width - iconSide) / 2.0), y: 0.0, width: iconSide, height: iconSide)
        self.plate.backgroundColor = presentationData.theme.list.itemBlocksBackgroundColor.withAlphaComponent(0.72)

        let gap: CGFloat = 4.0
        let mini = floor((iconSide - gap * 3.0) / 2.0)
        for index in 0 ..< 4 {
            let avatar = self.avatarNodes[index]
            let column = CGFloat(index % 2)
            let row = CGFloat(index / 2)
            avatar.frame = CGRect(x: gap + column * (mini + gap), y: gap + row * (mini + gap), width: mini, height: mini)
            if index < preview.count {
                avatar.isHidden = false
                avatar.setPeer(
                    context: context,
                    theme: presentationData.theme,
                    peer: preview[index],
                    emptyColor: presentationData.theme.list.mediaPlaceholderColor,
                    clipStyle: .roundedRect,
                    synchronousLoad: false,
                    displayDimensions: CGSize(width: mini, height: mini)
                )
            } else {
                avatar.isHidden = true
            }
        }

        self.titleNode.attributedText = NSAttributedString(
            string: title,
            font: Font.regular(11.0),
            textColor: presentationData.theme.list.itemPrimaryTextColor,
            paragraphAlignment: .center
        )
        let titleSize = self.titleNode.updateLayout(CGSize(width: self.bounds.width, height: 28.0))
        self.titleNode.frame = CGRect(
            origin: CGPoint(x: floor((self.bounds.width - titleSize.width) / 2.0), y: iconSide + 4.0),
            size: titleSize
        )

        if unread > 0 {
            let badgeString = unread > 99 ? "99+" : "\(unread)"
            self.badgeText.attributedText = NSAttributedString(
                string: badgeString,
                font: Font.semibold(11.0),
                textColor: presentationData.theme.list.itemCheckColors.foregroundColor
            )
            let textSize = self.badgeText.updateLayout(CGSize(width: 40.0, height: 20.0))
            let badgeWidth = max(18.0, textSize.width + 10.0)
            let badgeHeight: CGFloat = 18.0
            let badgeFrame = CGRect(
                origin: CGPoint(x: self.plate.frame.maxX - badgeWidth + 4.0, y: self.plate.frame.minY - 2.0),
                size: CGSize(width: badgeWidth, height: badgeHeight)
            )
            self.badgeBackground.image = generateStretchableFilledCircleImage(
                diameter: badgeHeight,
                color: presentationData.theme.list.itemCheckColors.fillColor
            )
            self.badgeBackground.frame = badgeFrame
            self.badgeText.frame = CGRect(
                origin: CGPoint(
                    x: badgeFrame.minX + floor((badgeWidth - textSize.width) / 2.0),
                    y: badgeFrame.minY + floor((badgeHeight - textSize.height) / 2.0)
                ),
                size: textSize
            )
            self.badgeBackground.isHidden = false
            self.badgeText.isHidden = false
        } else {
            self.badgeBackground.isHidden = true
            self.badgeText.isHidden = true
        }
    }
}

private final class BotsFolderStoreCell: UICollectionViewCell {
    static let reuseId = "BotsFolderStoreCell"

    private let avatarNode: AvatarNode
    private let titleNode: ImmediateTextNode
    private let badgeBackground: ASImageNode
    private let badgeText: ImmediateTextNode

    override init(frame: CGRect) {
        self.avatarNode = AvatarNode(font: avatarPlaceholderFont(size: 28.0))
        self.titleNode = ImmediateTextNode()
        self.titleNode.maximumNumberOfLines = 2
        self.titleNode.textAlignment = .center
        self.titleNode.isUserInteractionEnabled = false

        self.badgeBackground = ASImageNode()
        self.badgeBackground.displaysAsynchronously = false
        self.badgeBackground.displayWithoutProcessing = true
        self.badgeBackground.isUserInteractionEnabled = false

        self.badgeText = ImmediateTextNode()
        self.badgeText.isUserInteractionEnabled = false
        self.badgeText.textAlignment = .center

        super.init(frame: frame)

        self.contentView.addSubview(self.avatarNode.view)
        self.contentView.addSubview(self.titleNode.view)
        self.contentView.addSubview(self.badgeBackground.view)
        self.contentView.addSubview(self.badgeText.view)
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    func configure(context: AccountContext, presentationData: PresentationData, peer: EnginePeer, unread: Int) {
        let iconSide = min(self.bounds.width, max(48.0, self.bounds.width - 8.0))
        let iconSize = CGSize(width: iconSide, height: iconSide)

        self.avatarNode.setPeer(
            context: context,
            theme: presentationData.theme,
            peer: peer,
            emptyColor: presentationData.theme.list.mediaPlaceholderColor,
            clipStyle: .roundedRect,
            synchronousLoad: false,
            displayDimensions: iconSize
        )
        self.avatarNode.frame = CGRect(origin: CGPoint(x: floor((self.bounds.width - iconSide) / 2.0), y: 0.0), size: iconSize)

        let title = peer.compactDisplayTitle
        self.titleNode.attributedText = NSAttributedString(
            string: title,
            font: Font.regular(11.0),
            textColor: presentationData.theme.list.itemPrimaryTextColor,
            paragraphAlignment: .center
        )
        let titleSize = self.titleNode.updateLayout(CGSize(width: self.bounds.width, height: 28.0))
        self.titleNode.frame = CGRect(
            origin: CGPoint(x: floor((self.bounds.width - titleSize.width) / 2.0), y: iconSide + 4.0),
            size: titleSize
        )

        if unread > 0 {
            let badgeString: String
            if unread > 99 {
                badgeString = "99+"
            } else {
                badgeString = "\(unread)"
            }
            self.badgeText.attributedText = NSAttributedString(
                string: badgeString,
                font: Font.semibold(11.0),
                textColor: presentationData.theme.list.itemCheckColors.foregroundColor
            )
            let textSize = self.badgeText.updateLayout(CGSize(width: 40.0, height: 20.0))
            let badgeWidth = max(18.0, textSize.width + 10.0)
            let badgeHeight: CGFloat = 18.0
            let badgeFrame = CGRect(
                origin: CGPoint(x: self.avatarNode.frame.maxX - badgeWidth + 4.0, y: self.avatarNode.frame.minY - 2.0),
                size: CGSize(width: badgeWidth, height: badgeHeight)
            )
            self.badgeBackground.image = generateStretchableFilledCircleImage(
                diameter: badgeHeight,
                color: presentationData.theme.list.itemCheckColors.fillColor
            )
            self.badgeBackground.frame = badgeFrame
            self.badgeText.frame = CGRect(
                origin: CGPoint(
                    x: badgeFrame.minX + floor((badgeWidth - textSize.width) / 2.0),
                    y: badgeFrame.minY + floor((badgeHeight - textSize.height) / 2.0)
                ),
                size: textSize
            )
            self.badgeBackground.isHidden = false
            self.badgeText.isHidden = false
        } else {
            self.badgeBackground.isHidden = true
            self.badgeText.isHidden = true
        }
    }
}
