import Foundation
import Observation
import WrAnalytics
import WrData
import WrModels
import WrNetwork
import WrStorage

/// Single source of truth for where the user is in the app (space choice, auth, main app) and
/// for the services shared by the feature modules.
@Observable
public final class AppSession {
    public enum Phase: Equatable {
        /// First launch or after "Switch space": pick the private or the open space.
        case spaceChoice
        /// Open space without a valid session.
        case signedOut
        /// Registered but the email was not confirmed yet.
        case emailConfirmation(email: String)
        /// Signed in, but no workspace (team) was selected.
        case chooseWorkspace
        /// Signed in, but the backend didn't say yet that the user is premium (or said not):
        /// the cloud account needs a subscription. The paywall offers the private space instead.
        case paywall
        /// First-run setup of the private space (the Mac app): local AI, then the folder.
        case offlineSetup(OfflineSetupStep)
        /// The workspace just chosen is brought to the device before the documents are shown.
        case syncingWorkspace
        case ready
    }

    /// The setup screens shown after choosing the private space, like the desktop app in Compose.
    public enum OfflineSetupStep: Equatable, Sendable {
        case localAi
        case localFolder
    }

    public private(set) var phase: Phase
    public private(set) var spaceType: SpaceType?
    public private(set) var user: User?
    /// The last answer of the backend about the subscription of the signed in user; nil until
    /// it was asked, e.g. at launch.
    public private(set) var subscription: SubscriptionStatus?
    public private(set) var workspace: Workspace? {
        didSet { if oldValue?.id != workspace?.id { loadWorkspaceFolder() } }
    }
    /// Folder the user picked for the private space; nil for the default location.
    public private(set) var privateSpaceFolder: URL?
    /// The folder of the computer the current workspace is saved to and synced with as JSON
    /// files, like the local folder of the Compose desktop app; nil until the user picks one.
    /// Each workspace has its own.
    public private(set) var workspaceFolder: URL?
    /// Bumped when the private space moves, so screens holding a repository reload.
    public private(set) var documentsVersion = 0
    /// Whether a document is opening or a folder expanding, for the spinner by the folders of the side menu.
    public let contentLoad = ContentLoadActivity()
    /// The AI work running in the background (slides of a presentation being changed…), for the AI tasks indicator.
    public let aiTasks = AiTasks()
    public var colorTheme: ColorTheme {
        didSet { preferences.set(colorTheme.rawValue, for: .colorTheme) }
    }
    /// Who runs the AI commands. Apple Intelligence unless the user picks the cloud AI.
    public var aiProvider: AiProvider {
        didSet { preferences.set(aiProvider.rawValue, for: .aiProvider) }
    }

    /// Where Ollama or llmman answers. `LOCAL_AI_URL` in the environment overrides it.
    public var localAiURL: URL {
        didSet {
            preferences.set(localAiURL.absoluteString, for: .localAiURL)
            rebuildLocalAi()
        }
    }
    /// The model of the local AI; nil until one is picked.
    public var localAiModel: String? {
        didSet {
            preferences.set(localAiModel, for: .localAiModel)
            rebuildLocalAi()
        }
    }
    public private(set) var ollamaAPI: OllamaAPI
    /// The local AI when a model is picked.
    public private(set) var ollamaAi: OllamaAi?
    public let localAiConfig: LocalAiConfigController

    public let client: APIClient
    public let authAPI: AuthAPI
    public let workspacesAPI: WorkspacesAPI
    public let aiAPI: AiAPI
    public let appleIntelligence: AppleIntelligenceAi
    public let preferences: Preferences
    public let analytics: AnalyticsTracker
    /// The usage-tracking opt-in of the online user, asked once per user (`RootView`) and
    /// changed in the account settings.
    public let trackingConsent: TrackingConsentController
    private let tokenStore: TokenStore
    @ObservationIgnored private let isAppleIntelligenceAvailable: () -> Bool
    private var localDocuments: LocalDocumentsRepository
    @ObservationIgnored private let offlineSetupSteps: [OfflineSetupStep]
    @ObservationIgnored private var syncedDocuments: SyncedDocumentsRepository?
    /// Where the app goes once the paywall learns the user is premium: the workspace picker
    /// after signing in; nil to resolve it from what is stored, e.g. at launch.
    @ObservationIgnored private var phaseAfterPaywall: Phase?
    /// Bumped whenever the signed in account changes (sign in, sign out, expired session), so an
    /// answer about the subscription of the previous account is dropped.
    @ObservationIgnored private var sessionGeneration = 0

    public init(
        tokenStore: TokenStore = KeychainTokenStore(),
        preferences: Preferences = Preferences(),
        transport: HTTPTransport = URLSession.shared,
        localDocuments: LocalDocumentsRepository? = nil,
        offlineSetupSteps: [OfflineSetupStep] = [],
        isAppleIntelligenceAvailable: @escaping () -> Bool = { AppleIntelligenceAi.isAvailable },
        analytics: AnalyticsTracker = Analytics.shared,
        trackingConsentStore: TrackingConsentStore = UserDefaultsTrackingConsentStore()
    ) {
        self.tokenStore = tokenStore
        self.isAppleIntelligenceAvailable = isAppleIntelligenceAvailable
        self.preferences = preferences
        self.offlineSetupSteps = offlineSetupSteps
        self.analytics = analytics
        trackingConsent = TrackingConsentController(tracker: analytics, store: trackingConsentStore)
        if let localDocuments {
            self.localDocuments = localDocuments
        } else {
            let (repository, folder) = Self.openPrivateSpace(preferences: preferences)
            self.localDocuments = repository
            privateSpaceFolder = folder
        }

        let client = APIClient(transport: transport, tokenStore: tokenStore)
        self.client = client
        authAPI = AuthAPI(client: client, tokenStore: tokenStore)
        workspacesAPI = WorkspacesAPI(client: client)
        aiAPI = AiAPI(client: client)
        appleIntelligence = AppleIntelligenceAi()

        spaceType = preferences.string(.spaceType).flatMap(SpaceType.init(rawValue:))
        user = preferences.codable(User.self, .currentUser)
        workspace = preferences.codable(Workspace.self, .selectedWorkspace)
        colorTheme = preferences.string(.colorTheme).flatMap(ColorTheme.init(rawValue:)) ?? .system
        aiProvider = preferences.string(.aiProvider).flatMap(AiProvider.init(rawValue:)) ?? .appleIntelligence

        let localAiURL = ProcessInfo.processInfo.environment["LOCAL_AI_URL"].flatMap(URL.init(string:))
            ?? preferences.string(.localAiURL).flatMap(URL.init(string:))
            ?? OllamaAPI.defaultURL
        let localAiModel = preferences.string(.localAiModel)
        self.localAiURL = localAiURL
        self.localAiModel = localAiModel
        ollamaAPI = OllamaAPI(baseURL: localAiURL)
        ollamaAi = localAiModel.map { OllamaAi(api: OllamaAPI(baseURL: localAiURL), model: $0) }
        let autoConfigAPI = LocalAiAutoConfigAPI(client: client)
        localAiConfig = LocalAiConfigController(url: localAiURL, selectedModel: localAiModel) {
            await autoConfigAPI.config()
        }

        phase = .spaceChoice
        phase = resolvePhase()
        // The private space promises "no telemetry"; only the open space is tracked, and only
        // once cold start has resolved which one this is.
        analytics.setEnabled(spaceType == .online)
        refreshTrackingConsent()
        loadWorkspaceFolder()

        client.onSessionExpired = { [weak self] in
            self?.sessionExpired()
        }
        localAiConfig.onChange = { [weak self] url, model in
            guard let self else { return }
            if localAiURL != url { self.localAiURL = url }
            if localAiModel != model { self.localAiModel = model }
        }
    }

    public var isOnline: Bool { spaceType == .online && tokenStore.accessToken != nil }

    /// Documents of the current workspace. The private space lives on the device; the open space
    /// is kept in a local cache per workspace and synced with the backend.
    public var documents: DocumentsRepository {
        guard spaceType == .online, let workspace, workspace.id != Workspace.localId else { return localDocuments }

        if let syncedDocuments, syncedDocuments.workspaceId == workspace.id {
            return syncedDocuments
        }
        let repository = SyncedDocumentsRepository(
            local: .cache(forWorkspace: workspace.id),
            remote: RemoteDocumentsRepository(client: client, workspaceId: workspace.id),
            api: SyncAPI(client: client, workspaceId: workspace.id)
        )
        syncedDocuments = repository
        return repository
    }

    /// Runs the AI commands of the editor and of the documents list; nil when no AI can answer.
    /// Apple Intelligence runs on the device, so it also works in the private space and offline.
    /// The cloud AI is used when picked in the open space, or when Apple Intelligence isn't
    /// available on this device.
    public var aiClient: AiStreaming? { resolvedAi?.client }

    /// The AI that answers right now, with the provider it belongs to: the one picked, or the
    /// one it falls back to.
    public var resolvedAi: (provider: AiProvider, client: AiStreaming)? {
        let appleIntelligenceReady = isAppleIntelligenceAvailable()
        // The cloud AI needs a session and a workspace of the open space.
        let cloudReady = isOnline && workspace.map { $0.id != Workspace.localId } == true
        switch aiProvider {
        case .appleIntelligence:
            if appleIntelligenceReady { return (.appleIntelligence, appleIntelligence) }
            return cloudReady ? (.cloud, aiAPI) : nil
        case .cloud:
            if cloudReady { return (.cloud, aiAPI) }
            return appleIntelligenceReady ? (.appleIntelligence, appleIntelligence) : nil
        case .ollama:
            if let ollamaAi { return (.ollama, ollamaAi) }
            if appleIntelligenceReady { return (.appleIntelligence, appleIntelligence) }
            return cloudReady ? (.cloud, aiAPI) : nil
        }
    }

    /// Image uploads; nil outside the open space, where images stay on the device.
    public var imageUploader: ImageUploading? {
        isOnline ? MediaAPI(client: client) : nil
    }

    /// The writing agent of the editor (suggestions while writing, folders for a root document,
    /// pictures drawn by the cloud); nil outside an online workspace, since only the backend
    /// answers it.
    public var writingAgent: WritingAgentAPI? {
        guard isOnline, let workspace, workspace.id != Workspace.localId else { return nil }
        return WritingAgentAPI(client: client)
    }

    /// The equations of the cloud (reading a drawing, rendering LaTeX); nil outside an online
    /// workspace, since only the backend reads and renders them.
    public var equations: EquationAPI? {
        guard isOnline, let workspace, workspace.id != Workspace.localId else { return nil }
        return EquationAPI(client: client)
    }

    /// The header pictures of the current workspace, drawn by the cloud; nil outside an online
    /// workspace, since only the backend draws and keeps them.
    public var headerImages: HeaderImagesAPI? {
        guard isOnline, let workspace, workspace.id != Workspace.localId else { return nil }
        return HeaderImagesAPI(client: client, workspaceId: workspace.id)
    }

    /// Publishing for documents of the current workspace; nil outside the open space.
    public var publishing: DocumentPublishing? {
        guard isOnline, let workspace, workspace.id != Workspace.localId else { return nil }
        return PublishingAPI(client: client, workspaceId: workspace.id)
    }

    /// The presentations Claude Code writes as web pages and publishes; nil outside an online
    /// workspace, since the backend keeps the pages.
    public var webPresentations: WebPresentationPublishing? {
        guard isOnline, let workspace, workspace.id != Workspace.localId else { return nil }
        return WebPresentationsAPI(client: client, workspaceId: workspace.id)
    }

    /// The cards of the published presentations in the documents menu: a local copy, synced with
    /// the backend, so they show offline. Nil outside an online workspace.
    public var presentationCards: WebPresentationsRepository? {
        guard spaceType == .online, let workspace, workspace.id != Workspace.localId else { return nil }
        // Kept in the workspace's own cache, like its documents, never in the private space.
        guard let store = (documents as? SyncedDocumentsRepository)?.local else { return nil }
        return WebPresentationsRepository(store: store, api: webPresentations, workspaceId: workspace.id)
    }

    // MARK: - Space

    public func chooseOfflineSpace() {
        setSpace(.offline)
        workspace = .local
        preferences.setCodable(Workspace.local, for: .selectedWorkspace)
        // Saved before the setup screens, like `useOffline` of the Compose app: quitting in the
        // middle of the setup lands in the app next time.
        choosePrivateSpaceAi()
        phase = shownOfflineSetupSteps.first.map(Phase.offlineSetup) ?? .ready
    }

    /// The AI that Set up AI starts with, chosen before the screen shows so it doesn't change
    /// (and animate) while it appears: iOS only has Apple Intelligence, and on the Mac a local
    /// AI is the choice when Apple Intelligence isn't available.
    private func choosePrivateSpaceAi() {
        #if os(iOS)
        if aiProvider == .ollama { aiProvider = .appleIntelligence }
        #else
        if aiProvider == .appleIntelligence, !isAppleIntelligenceAvailable() { aiProvider = .ollama }
        #endif
    }

    /// Continues to the next setup screen of the private space, or to the app.
    public func advanceOfflineSetup() {
        guard case .offlineSetup(let step) = phase else { return }
        let steps = shownOfflineSetupSteps
        guard let index = steps.firstIndex(of: step) else {
            phase = .ready
            return
        }
        let next = steps.index(after: index)
        phase = next < steps.endIndex ? .offlineSetup(steps[next]) : .ready
    }

    /// Back to the previous setup screen, or to "Choose your space" from the first one.
    public func retreatOfflineSetup() {
        guard case .offlineSetup(let step) = phase else { return }
        let steps = shownOfflineSetupSteps
        if let index = steps.firstIndex(of: step), index > steps.startIndex {
            phase = .offlineSetup(steps[steps.index(before: index)])
        } else {
            switchSpace()
        }
    }

    /// The setup screens that have something to choose. On iPhone and iPad the AI step only
    /// offers Apple Intelligence, which is shown only when it's available (D1/M6): without it
    /// the step is skipped and the private space opens with the AI off.
    private var shownOfflineSetupSteps: [OfflineSetupStep] {
        #if os(iOS)
        let hasAppleIntelligence = isAppleIntelligenceAvailable()
        return offlineSetupSteps.filter { $0 != .localAi || hasAppleIntelligence }
        #else
        return offlineSetupSteps
        #endif
    }

    // MARK: - Private space folder

    /// Keeps the private space in `url` (a folder the user picked), or back in the default
    /// location with nil. Documents already in the previous location are not moved.
    public func setPrivateSpaceFolder(_ url: URL?) throws {
        guard let url else {
            preferences.remove(.privateSpaceFolderBookmark)
            localDocuments = LocalDocumentsRepository(composeDatabase: LocalDocumentsRepository.composeDatabaseLocation)
            privateSpaceFolder = nil
            documentsVersion += 1
            return
        }

        let bookmark = try PrivateSpaceFolder.bookmark(for: url)
        guard let resolved = PrivateSpaceFolder.resolve(bookmark) else { throw PrivateSpaceFolder.UnreadableFolder() }
        let repository = try LocalDocumentsRepository.inUserFolder(
            resolved.url,
            composeDatabase: LocalDocumentsRepository.composeDatabaseLocation
        )
        preferences.set(bookmark, for: .privateSpaceFolderBookmark)
        localDocuments = repository
        privateSpaceFolder = resolved.url
        documentsVersion += 1
    }

    // MARK: - Workspace folder

    /// Saves the current workspace to its folder and syncs it with it; nil while there is no
    /// workspace.
    public var workspaceFolderSync: WorkspaceFolderSync? {
        guard let workspace, let store = documents as? WorkspaceFolderStore else { return nil }
        return WorkspaceFolderSync(store: store, workspaceId: workspace.id)
    }

    /// Keeps the files of the current workspace in `url`, a folder the user picked, or in no
    /// folder with nil. Nothing is written until the user saves or syncs.
    public func setWorkspaceFolder(_ url: URL?) throws {
        guard let workspace else { return }
        var bookmarks = workspaceFolderBookmarks
        if let url {
            let bookmark = try PrivateSpaceFolder.bookmark(for: url)
            guard let resolved = PrivateSpaceFolder.resolve(bookmark) else { throw PrivateSpaceFolder.UnreadableFolder() }
            bookmarks[workspace.id] = bookmark
            releaseWorkspaceFolder()
            workspaceFolder = resolved.url
        } else {
            bookmarks[workspace.id] = nil
            releaseWorkspaceFolder()
        }
        workspaceFolderBookmarks = bookmarks
    }

    private var workspaceFolderBookmarks: [String: Data] {
        get { preferences.codable([String: Data].self, .workspaceFolderBookmarks) ?? [:] }
        set { preferences.setCodable(newValue.isEmpty ? nil : newValue, for: .workspaceFolderBookmarks) }
    }

    /// The folder saved for the current workspace, or none when it can't be opened anymore
    /// (the bookmark is then forgotten, like the private space folder).
    private func loadWorkspaceFolder() {
        releaseWorkspaceFolder()
        guard let workspace else { return }
        var bookmarks = workspaceFolderBookmarks
        guard let bookmark = bookmarks[workspace.id] else { return }
        guard let resolved = PrivateSpaceFolder.resolve(bookmark) else {
            bookmarks[workspace.id] = nil
            workspaceFolderBookmarks = bookmarks
            return
        }
        if resolved.isStale, let fresh = try? PrivateSpaceFolder.bookmark(for: resolved.url) {
            bookmarks[workspace.id] = fresh
            workspaceFolderBookmarks = bookmarks
        }
        workspaceFolder = resolved.url
    }

    /// Lets go of the folder's security scope, taken by `PrivateSpaceFolder.resolve`.
    private func releaseWorkspaceFolder() {
        #if os(macOS)
        workspaceFolder?.stopAccessingSecurityScopedResource()
        #endif
        workspaceFolder = nil
    }

    public func chooseOnlineSpace() {
        setSpace(.online)
        phase = resolvePhase()
    }

    /// Back to the "Choose your space" screen. Signed in users stay signed in.
    public func switchSpace() {
        setSpace(nil)
        phase = .spaceChoice
    }

    /// From the private space: go to the login screen of the open space.
    public func signIn() {
        setSpace(.online)
        workspace = nil
        preferences.remove(.selectedWorkspace)
        phase = resolvePhase()
    }

    // MARK: - Auth

    /// Asks the backend whether the user is premium before going on: the workspace picker when
    /// so, the paywall when not or when the backend can't tell (never past it on an error).
    public func loggedIn(_ user: User) async {
        sessionGeneration += 1
        setUser(user)
        preferences.remove(.pendingEmail)
        setSpace(.online)
        subscription = nil
        phaseAfterPaywall = .chooseWorkspace
        do {
            _ = try await checkSubscription()
        } catch {
            // The paywall shows the error and asks again.
            if isOnline { phase = .paywall }
        }
    }

    /// Asks the backend whether the signed in user is premium. Premium: the stored user is
    /// marked premium (later launches don't ask again) and the app goes on past the paywall.
    /// Not premium: the paywall. Throws when the backend can't tell, leaving the phase as is.
    @discardableResult
    public func checkSubscription() async throws -> SubscriptionStatus {
        let generation = sessionGeneration
        let status = try await authAPI.subscription()
        // Signed out or signed in again while waiting: nothing to decide anymore.
        guard isCurrent(generation) else { return status }

        subscription = status
        if status.premium {
            await markPremium(tier: status.tier, generation: generation)
            guard isCurrent(generation) else { return status }
            phase = phaseAfterPaywall ?? resolvePhase(premiumConfirmed: true)
            phaseAfterPaywall = nil
        } else {
            phase = .paywall
        }
        return status
    }

    public func needsEmailConfirmation(email: String) {
        preferences.set(email, for: .pendingEmail)
        phase = .emailConfirmation(email: email)
    }

    /// Leaves the email confirmation screen without confirming.
    public func cancelEmailConfirmation() {
        preferences.remove(.pendingEmail)
        phase = .signedOut
    }

    /// The workspace of the open space is synced whole before the documents are shown, like
    /// the Compose app does after the login; the next launch goes straight to them.
    public func select(workspace: Workspace) {
        self.workspace = workspace
        preferences.setCodable(workspace, for: .selectedWorkspace)
        phase = spaceType == .online && workspace.id != Workspace.localId ? .syncingWorkspace : .ready
    }

    /// The sync after choosing the workspace ended, or goes on in the background.
    public func workspaceSynced() {
        guard phase == .syncingWorkspace else { return }
        phase = .ready
    }

    /// Whether the local copy of the current workspace can be erased and synced again: an
    /// online workspace only, the private space has no other copy.
    public var canResyncWorkspace: Bool {
        documents is SyncedDocumentsRepository
    }

    /// Erases the local copy of the open workspace and brings it whole from the backend again,
    /// through the same sync screen as after choosing the workspace. Changes not sent yet are lost.
    public func eraseAndResyncWorkspace() async throws {
        guard let synced = documents as? SyncedDocumentsRepository else { return }
        try await synced.eraseLocalCopy()
        documentsVersion += 1
        phase = .syncingWorkspace
    }

    /// Opens the workspace picker again, from Settings.
    public func changeWorkspace() {
        phase = .chooseWorkspace
    }

    public func updateUser(_ user: User) {
        setUser(user)
    }

    /// Signing out goes back to "Choose your space", like after the first launch.
    public func logout() async {
        await authAPI.logout()
        clearOnlineSession()
        switchSpace()
    }

    public func deleteAccount() async throws {
        try await authAPI.deleteAccount()
        clearOnlineSession()
        switchSpace()
    }

    // MARK: - Private

    private func sessionExpired() {
        guard spaceType == .online else { return }
        tokenStore.clear()
        clearOnlineSession()
    }

    private func clearOnlineSession() {
        sessionGeneration += 1
        // The AI work of the account that leaves stops with it.
        aiTasks.cancelAll()
        setUser(nil)
        subscription = nil
        phaseAfterPaywall = nil
        workspace = nil
        syncedDocuments = nil
        preferences.remove(.selectedWorkspace)
        phase = spaceType == .online ? .signedOut : resolvePhase()
    }

    private func rebuildLocalAi() {
        ollamaAPI = OllamaAPI(baseURL: localAiURL)
        ollamaAi = localAiModel.flatMap { $0.isEmpty ? nil : OllamaAi(api: ollamaAPI, model: $0) }
    }

    private func setSpace(_ space: SpaceType?) {
        spaceType = space
        preferences.set(space?.rawValue, for: .spaceType)
        analytics.setEnabled(space == .online)
        refreshTrackingConsent()
    }

    /// Loads the decision of the user of the open space; none in the private space.
    private func refreshTrackingConsent() {
        trackingConsent.userChanged(spaceType == .online ? user?.id : nil)
    }

    /// Whether the account that asked something of the backend in `generation` is still the one
    /// signed in.
    private func isCurrent(_ generation: Int) -> Bool {
        generation == sessionGeneration && spaceType == .online && tokenStore.accessToken != nil
    }

    /// Stores the user as premium, fetching it first when the device has none stored. Nothing is
    /// stored when the account changed meanwhile.
    private func markPremium(tier: String?, generation: Int) async {
        let premiumTier = tier.flatMap { $0.uppercased() == "PREMIUM" ? $0 : nil } ?? "PREMIUM"
        if let user {
            setUser(user.withTier(premiumTier))
        } else if let current = try? await authAPI.currentUser(), isCurrent(generation) {
            setUser(current.withTier(premiumTier))
        }
    }

    private func setUser(_ user: User?) {
        let changed = self.user?.id != user?.id
        self.user = user
        preferences.setCodable(user, for: .currentUser)
        if changed { refreshTrackingConsent() }
    }

    /// The private space from the folder saved before, or the default one when there is none
    /// or it can't be opened anymore (the bookmark is then forgotten).
    private static func openPrivateSpace(preferences: Preferences) -> (LocalDocumentsRepository, URL?) {
        if let bookmark = preferences.data(.privateSpaceFolderBookmark) {
            if let resolved = PrivateSpaceFolder.resolve(bookmark) {
                if resolved.isStale, let fresh = try? PrivateSpaceFolder.bookmark(for: resolved.url) {
                    preferences.set(fresh, for: .privateSpaceFolderBookmark)
                }
                if let repository = try? LocalDocumentsRepository.inUserFolder(
                    resolved.url,
                    composeDatabase: LocalDocumentsRepository.composeDatabaseLocation
                ) {
                    return (repository, resolved.url)
                }
            }
            preferences.remove(.privateSpaceFolderBookmark)
        }
        return (LocalDocumentsRepository(composeDatabase: LocalDocumentsRepository.composeDatabaseLocation), nil)
    }

    /// `premiumConfirmed`: the backend just said the user is premium, even if the user couldn't
    /// be stored with the tier.
    private func resolvePhase(premiumConfirmed: Bool = false) -> Phase {
        switch spaceType {
        case nil:
            return .spaceChoice
        case .offline:
            if workspace == nil {
                workspace = .local
            }
            return .ready
        case .online:
            if let pendingEmail = preferences.string(.pendingEmail) {
                return .emailConfirmation(email: pendingEmail)
            }
            guard tokenStore.accessToken != nil else { return .signedOut }
            // A workspace is only chosen past the paywall: a user who has one is let in without
            // asking (the app opens offline). One who signed in but never got past the paywall
            // (the app was closed on it) sees it again; the stored tier isn't trusted, the paywall
            // asks the backend and lets a premium user straight through. Same rule as the Compose
            // app (`LoginStatus.SUBSCRIPTION_REQUIRED`).
            if let workspace, workspace.id != Workspace.localId { return .ready }
            guard premiumConfirmed else { return .paywall }
            return .chooseWorkspace
        }
    }
}
