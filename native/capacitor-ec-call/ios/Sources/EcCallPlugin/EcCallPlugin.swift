import AVFoundation
import Capacitor
import Foundation
import UserNotifications

@objc(EcCallPlugin)
public class EcCallPlugin: CAPPlugin, CAPBridgedPlugin {
    public let identifier = "EcCallPlugin"
    public let jsName = "EcCall"
    public let pluginMethods: [CAPPluginMethod] = [
        CAPPluginMethod(name: "checkPermissions", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "requestPermissions", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "openFullScreenIntentSettings", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getPushRegistration", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "saveDeviceCredential", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "clearDeviceCredential", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "joinOutgoingCall", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "leaveCall", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "getEventLog", returnType: CAPPluginReturnPromise),
        CAPPluginMethod(name: "clearEventLog", returnType: CAPPluginReturnPromise)
    ]

    private let center = EcCallCenter.shared

    override public func load() {
        center.start()  // no-op if AppDelegate already started it
        center.onEvent = { [weak self] rec in
            self?.notifyListeners("callEvent", data: rec.dictionary)
        }
    }

    private func micStatus() -> String {
        switch AVAudioSession.sharedInstance().recordPermission {
        case .granted: return "granted"
        case .denied: return "denied"
        default: return "prompt"
        }
    }

    override public func checkPermissions(_ call: CAPPluginCall) {
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            let n: String
            switch settings.authorizationStatus {
            case .authorized, .provisional, .ephemeral: n = "granted"
            case .denied: n = "denied"
            default: n = "prompt"
            }
            call.resolve(["notifications": n, "microphone": self.micStatus()])
        }
    }

    override public func requestPermissions(_ call: CAPPluginCall) {
        AVAudioSession.sharedInstance().requestRecordPermission { _ in
            UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in
                self.checkPermissions(call)
            }
        }
    }

    @objc func openFullScreenIntentSettings(_ call: CAPPluginCall) {
        call.resolve()  // Android only; CallKit needs no such permission.
    }

    @objc func getPushRegistration(_ call: CAPPluginCall) {
        center.waitForToken { token in
            call.resolve(["platform": "ios", "pushToken": token,
                          "apnsEnv": EcCallCenter.apnsEnvironment()])
        }
    }

    @objc func saveDeviceCredential(_ call: CAPPluginCall) {
        guard let base = call.getString("apiBaseUrl"), let id = call.getString("deviceId"),
              let secret = call.getString("deviceSecret") else {
            call.reject("apiBaseUrl, deviceId and deviceSecret are required")
            return
        }
        do {
            try CredentialStore.save(DeviceCredential(apiBaseUrl: base, deviceId: id, deviceSecret: secret))
            call.resolve()
        } catch {
            call.reject(error.localizedDescription)
        }
    }

    @objc func clearDeviceCredential(_ call: CAPPluginCall) {
        CredentialStore.clear()
        call.resolve()
    }

    @objc func joinOutgoingCall(_ call: CAPPluginCall) {
        guard let callId = call.getString("callId"), let url = call.getString("url"),
              let token = call.getString("token") else {
            call.reject("callId, url and token are required")
            return
        }
        let name = call.getString("remoteName") ?? "Colleague"
        let join = LiveKitJoin(url: url, room: "call-\(callId)", token: token)
        DispatchQueue.main.async {
            self.center.startOutgoing(callId: callId, remoteName: name, join: join) { error in
                if let error { call.reject(error.localizedDescription) } else { call.resolve() }
            }
        }
    }

    @objc func leaveCall(_ call: CAPPluginCall) {
        guard let callId = call.getString("callId") else { call.reject("callId is required"); return }
        DispatchQueue.main.async {
            self.center.endCall(callId: callId) { error in
                if let error { call.reject(error.localizedDescription) } else { call.resolve() }
            }
        }
    }

    @objc func getEventLog(_ call: CAPPluginCall) {
        call.resolve(["events": center.log.all().map { $0.dictionary }])
    }

    @objc func clearEventLog(_ call: CAPPluginCall) {
        center.log.clear()
        call.resolve()
    }
}
