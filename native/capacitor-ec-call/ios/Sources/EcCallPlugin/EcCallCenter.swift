import AVFoundation
import CallKit
import Foundation
import LiveKit
import PushKit

/// Owns PushKit, CallKit and the LiveKit room. Started from AppDelegate at launch, so
/// a VoIP push that launches the app in the background is handled before any UI loads.
///
/// Apple rule (iOS 26 SDK): every VoIP push must be reported to CallKit, or the system
/// terminates the app. `handleIncomingPush` reports first and only then does any I/O.
public final class EcCallCenter: NSObject {
    public static let shared = EcCallCenter()

    let log = EventLog()
    var onEvent: ((CallEventRecord) -> Void)?

    private var registry: PKPushRegistry?
    private let provider: CXProvider
    private let controller = CXCallController()
    private var tokenWaiters: [(String) -> Void] = []
    private(set) var voipToken: String?

    private struct ActiveCall {
        let uuid: UUID
        let callId: String
        let outgoing: Bool
        var answered = false
        var join: LiveKitJoin?
    }
    private var calls: [UUID: ActiveCall] = [:]
    private var room: Room?
    private var pollTask: Task<Void, Never>?

    private override init() {
        let config = CXProviderConfiguration()
        config.supportsVideo = false
        config.maximumCallGroups = 1
        config.maximumCallsPerCallGroup = 1
        config.supportedHandleTypes = [.generic]
        config.includesCallsInRecents = false
        provider = CXProvider(configuration: config)
        super.init()
        provider.setDelegate(self, queue: nil)
        // CallKit owns the audio session; LiveKit's engine starts only in didActivate.
        AudioManager.shared.audioSession.isAutomaticConfigurationEnabled = false
        try? AudioManager.shared.setEngineAvailability(.none)
    }

    /// Call from AppDelegate.application(_:didFinishLaunchingWithOptions:).
    public func start() {
        guard registry == nil else { return }
        let r = PKPushRegistry(queue: .main)
        r.delegate = self
        r.desiredPushTypes = [.voIP]
        registry = r
    }

    func record(_ type: String, _ callId: String? = nil, _ detail: String? = nil) {
        let rec = CallEventRecord(type: type, callId: callId,
                                  at: Int64(Date().timeIntervalSince1970 * 1000), detail: detail)
        log.append(rec)
        DispatchQueue.main.async { self.onEvent?(rec) }
    }

    func waitForToken(_ done: @escaping (String) -> Void) {
        DispatchQueue.main.async {
            if let t = self.voipToken { done(t) } else { self.tokenWaiters.append(done) }
        }
    }

    /// "sandbox" for Xcode development builds, "production" for TestFlight and App Store.
    static func apnsEnvironment() -> String {
        guard let path = Bundle.main.path(forResource: "embedded", ofType: "mobileprovision"),
              let raw = try? String(contentsOfFile: path, encoding: .isoLatin1),
              let keyRange = raw.range(of: "<key>aps-environment</key>") else { return "production" }
        let rest = raw[keyRange.upperBound...]
        guard let s = rest.range(of: "<string>"), let e = rest.range(of: "</string>") else {
            return "production"
        }
        return rest[s.upperBound..<e.lowerBound] == "development" ? "sandbox" : "production"
    }

    // MARK: Incoming

    private func handleIncomingPush(_ payload: [AnyHashable: Any], completion: @escaping () -> Void) {
        let callId = payload["call_id"] as? String ?? ""
        let callerName = payload["caller_name"] as? String ?? "Colleague"
        let callerId = payload["caller_id"] as? String ?? callId
        let uuid = UUID(uuidString: callId) ?? UUID()
        record("push_received", callId)

        let update = CXCallUpdate()
        update.remoteHandle = CXHandle(type: .generic, value: callerId)
        update.localizedCallerName = callerName
        update.hasVideo = false
        update.supportsHolding = false
        update.supportsGrouping = false
        update.supportsUngrouping = false
        update.supportsDTMF = false

        // Report first, unconditionally: this is what keeps iOS from terminating us.
        provider.reportNewIncomingCall(with: uuid, update: update) { [weak self] error in
            guard let self else { completion(); return }
            if let error {
                // e.g. Do Not Disturb, blocked, or a duplicate push for the same call.
                self.record("error", callId, "reportNewIncomingCall: \(error.localizedDescription)")
                completion()
                return
            }
            self.record("ringing_shown", callId)
            self.calls[uuid] = ActiveCall(uuid: uuid, callId: callId, outgoing: false)
            completion()
            if let exp = payload["expires_at"] as? String,
               let date = ISO8601DateFormatter.withFractions.date(from: exp)
                   ?? ISO8601DateFormatter().date(from: exp),
               date < Date() {
                self.record("ended", callId, "push arrived after the call expired")
                self.provider.reportCall(with: uuid, endedAt: nil, reason: .unanswered)
                self.calls[uuid] = nil
                return
            }
            self.startPolling(uuid)
        }
    }

    /// Stops ringing when the caller cancels or the call times out, and ends an active
    /// call the other side hung up. Phase 5 replaces polling with the WebSocket.
    private func startPolling(_ uuid: UUID) {
        pollTask?.cancel()
        pollTask = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 1_500_000_000)
                guard let self, let call = self.calls[uuid] else { return }
                guard let info = try? await CallApi.state(call.callId) else { continue }
                if info.state == "ended" {
                    await MainActor.run { self.remoteEnded(uuid, reason: info.end_reason) }
                    return
                }
            }
        }
    }

    private func remoteEnded(_ uuid: UUID, reason: String?) {
        guard let call = calls[uuid] else { return }
        let cx: CXCallEndedReason
        switch reason {
        case "no_answer": cx = .unanswered
        case "cancelled": cx = .remoteEnded
        case "declined": cx = .declinedElsewhere
        default: cx = .remoteEnded
        }
        record("ended", call.callId, "remote: \(reason ?? "unknown")")
        provider.reportCall(with: uuid, endedAt: Date(), reason: cx)
        cleanup(uuid)
    }

    private func cleanup(_ uuid: UUID) {
        calls[uuid] = nil
        pollTask?.cancel()
        pollTask = nil
        let r = room
        room = nil
        Task { await r?.disconnect() }
    }

    // MARK: Outgoing (caller side)

    func startOutgoing(callId: String, remoteName: String, join: LiveKitJoin,
                       completion: @escaping (Error?) -> Void) {
        let uuid = UUID(uuidString: callId) ?? UUID()
        calls[uuid] = ActiveCall(uuid: uuid, callId: callId, outgoing: true, answered: true, join: join)
        let handle = CXHandle(type: .generic, value: remoteName)
        let action = CXStartCallAction(call: uuid, handle: handle)
        controller.request(CXTransaction(action: action)) { [weak self] error in
            if let error { self?.calls[uuid] = nil }
            completion(error)
        }
    }

    func endCall(callId: String, completion: @escaping (Error?) -> Void) {
        guard let uuid = calls.values.first(where: { $0.callId == callId })?.uuid else {
            completion(nil)
            return
        }
        controller.request(CXTransaction(action: CXEndCallAction(call: uuid)), completion: completion)
    }

    // MARK: Media

    private func connectRoom(_ join: LiveKitJoin, callId: String) async throws {
        let r = Room(delegate: self)
        room = r
        try await r.connect(url: join.url, token: join.token,
                            connectOptions: ConnectOptions(autoSubscribe: true))
        record("media_connected", callId, "room \(join.room)")
    }
}

extension ISO8601DateFormatter {
    static let withFractions: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f
    }()
}

// MARK: PushKit

extension EcCallCenter: PKPushRegistryDelegate {
    public func pushRegistry(_ registry: PKPushRegistry,
                             didUpdate pushCredentials: PKPushCredentials, for type: PKPushType) {
        let token = pushCredentials.token.map { String(format: "%02x", $0) }.joined()
        voipToken = token
        let waiters = tokenWaiters
        tokenWaiters.removeAll()
        waiters.forEach { $0(token) }
    }

    public func pushRegistry(_ registry: PKPushRegistry,
                             didInvalidatePushTokenFor type: PKPushType) {
        voipToken = nil
        record("log", nil, "VoIP token invalidated")
    }

    public func pushRegistry(_ registry: PKPushRegistry,
                             didReceiveIncomingPushWith payload: PKPushPayload,
                             for type: PKPushType,
                             completion: @escaping () -> Void) {
        guard type == .voIP else { completion(); return }
        handleIncomingPush(payload.dictionaryPayload, completion: completion)
    }
}

// MARK: CallKit

extension EcCallCenter: CXProviderDelegate {
    public func providerDidReset(_ provider: CXProvider) {
        for uuid in Array(calls.keys) { cleanup(uuid) }
    }

    public func provider(_ provider: CXProvider, perform action: CXStartCallAction) {
        guard let call = calls[action.callUUID], let join = call.join else { action.fail(); return }
        provider.reportOutgoingCall(with: action.callUUID, startedConnectingAt: Date())
        Task { @MainActor in
            do {
                try await connectRoom(join, callId: call.callId)
                provider.reportOutgoingCall(with: action.callUUID, connectedAt: Date())
                action.fulfill()
            } catch {
                record("error", call.callId, "connect: \(error.localizedDescription)")
                action.fail()
            }
        }
    }

    public func provider(_ provider: CXProvider, perform action: CXAnswerCallAction) {
        guard let call = calls[action.callUUID] else { action.fail(); return }
        record("answered", call.callId)
        pollTask?.cancel()
        Task { @MainActor in
            do {
                let join = try await CallApi.accept(call.callId)
                record("accept_ok", call.callId)
                calls[action.callUUID]?.answered = true
                try await connectRoom(join, callId: call.callId)
                action.fulfill()
                startPolling(action.callUUID)  // notices the caller hanging up
            } catch {
                record("error", call.callId, "answer: \(error.localizedDescription)")
                action.fail()
                cleanup(action.callUUID)
            }
        }
    }

    public func provider(_ provider: CXProvider, perform action: CXEndCallAction) {
        guard let call = calls[action.callUUID] else { action.fulfill(); return }
        Task { @MainActor in
            if !call.outgoing {
                if call.answered {
                    try? await CallApi.hangup(call.callId)
                } else {
                    try? await CallApi.decline(call.callId)
                    record("declined", call.callId)
                }
            }
            record("ended", call.callId, "local")
            cleanup(action.callUUID)
            action.fulfill()
        }
    }

    public func provider(_ provider: CXProvider, perform action: CXSetMutedCallAction) {
        Task { @MainActor in
            try? await room?.localParticipant.setMicrophone(enabled: !action.isMuted)
            action.fulfill()
        }
    }

    public func provider(_ provider: CXProvider, didActivate audioSession: AVAudioSession) {
        do {
            try audioSession.setCategory(.playAndRecord, mode: .voiceChat, options: [.allowBluetooth])
            try AudioManager.shared.setEngineAvailability(.default)
        } catch {
            record("error", nil, "audio session: \(error.localizedDescription)")
        }
        Task { @MainActor in try? await self.room?.localParticipant.setMicrophone(enabled: true) }
    }

    public func provider(_ provider: CXProvider, didDeactivate audioSession: AVAudioSession) {
        try? AudioManager.shared.setEngineAvailability(.none)
    }
}

// MARK: LiveKit

extension EcCallCenter: RoomDelegate {
    public func room(_ room: Room, participantDidDisconnect participant: RemoteParticipant) {
        // One-to-one: the other person left, so the call is over.
        DispatchQueue.main.async {
            guard let uuid = self.calls.keys.first else { return }
            self.remoteEnded(uuid, reason: "completed")
        }
    }
}
