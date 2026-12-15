import Foundation

struct LiveKitJoin: Decodable {
    let url: String
    let room: String
    let token: String
}

struct CallInfo: Decodable {
    let id: String
    let state: String
    let end_reason: String?
}

private struct CallResponse: Decodable {
    let call: CallInfo
    let livekit: LiveKitJoin?
}

enum CallApiError: Error, LocalizedError {
    case noCredential
    case http(Int, String)

    var errorDescription: String? {
        switch self {
        case .noCredential: return "No device credential saved; open the app and sign in"
        case let .http(code, body): return "HTTP \(code): \(body)"
        }
    }
}

/// Backend calls made by the plugin with the device credential
/// (`Authorization: Device <id>.<secret>`), never with the user's access token.
enum CallApi {
    private static let session: URLSession = {
        let cfg = URLSessionConfiguration.ephemeral
        cfg.timeoutIntervalForRequest = 8
        cfg.waitsForConnectivity = false
        return URLSession(configuration: cfg)
    }()

    private static func request(_ method: String, _ path: String) async throws -> CallResponse {
        guard let cred = CredentialStore.load() else { throw CallApiError.noCredential }
        let base = cred.apiBaseUrl.hasSuffix("/") ? String(cred.apiBaseUrl.dropLast()) : cred.apiBaseUrl
        guard let url = URL(string: base + path) else { throw CallApiError.http(0, "bad URL") }
        var req = URLRequest(url: url)
        req.httpMethod = method
        req.setValue("Device \(cred.deviceId).\(cred.deviceSecret)", forHTTPHeaderField: "Authorization")
        let (data, resp) = try await session.data(for: req)
        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
        guard code == 200 else {
            throw CallApiError.http(code, String(data: data, encoding: .utf8) ?? "")
        }
        return try JSONDecoder().decode(CallResponse.self, from: data)
    }

    static func state(_ callId: String) async throws -> CallInfo {
        try await request("GET", "/api/v1/calls/\(callId)").call
    }

    static func accept(_ callId: String) async throws -> LiveKitJoin {
        let r = try await request("POST", "/api/v1/calls/\(callId)/accept")
        guard let lk = r.livekit else { throw CallApiError.http(200, "no LiveKit join info") }
        return lk
    }

    static func decline(_ callId: String) async throws {
        _ = try await request("POST", "/api/v1/calls/\(callId)/decline")
    }

    static func hangup(_ callId: String) async throws {
        _ = try await request("POST", "/api/v1/calls/\(callId)/hangup")
    }
}
