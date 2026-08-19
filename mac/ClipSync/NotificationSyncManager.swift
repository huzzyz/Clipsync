import Foundation
import UserNotifications
import CryptoKit

class NotificationSyncManager {
    static let shared = NotificationSyncManager()

    private var activeNotifications: [String: SyncedNotification] = [:]
    // ponytail: bounded cache, clear oldest when over 512
    private let maxCached = 512

    func handleNotificationEvent(jsonData: Data) {
        guard let json = try? JSONSerialization.jsonObject(with: jsonData) as? [String: Any],
              let event = json["event"] as? String else { return }

        switch event {
        case "posted", "updated":
            guard let notifJson = json["notification"] as? [String: Any] else { return }
            let notif = SyncedNotification(json: notifJson)
            activeNotifications[notif.notificationKey] = notif
            trimCache()
            postMacNotification(notif, isUpdate: event == "updated")

        case "removed":
            guard let key = json["notificationKey"] as? String else { return }
            activeNotifications.removeValue(forKey: key)
            removeMacNotification(key: key)

        case "snapshot":
            guard let notifJson = json["notification"] as? [String: Any] else { return }
            let notif = SyncedNotification(json: notifJson)
            activeNotifications[notif.notificationKey] = notif
            trimCache()

        default:
            break
        }
    }

    func getActiveNotification(key: String) -> SyncedNotification? {
        return activeNotifications[key]
    }

    private func postMacNotification(_ notif: SyncedNotification, isUpdate: Bool) {
        let content = UNMutableNotificationContent()
        content.title = notif.appName ?? notif.packageName
        content.body = buildBody(notif)
        if let subtitle = notif.subText {
            content.subtitle = subtitle
        }
        content.sound = isUpdate ? nil : .default
        content.categoryIdentifier = "ANDROID_NOTIFICATION"
        content.userInfo = [
            "type": "android_notification",
            "notificationKey": notif.notificationKey,
            "packageName": notif.packageName
        ]

        let request = UNNotificationRequest(
            identifier: notif.notificationKey,
            content: content,
            trigger: nil
        )
        UNUserNotificationCenter.current().add(request)
    }

    private func removeMacNotification(key: String) {
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: [key])
    }

    private func buildBody(_ notif: SyncedNotification) -> String {
        var parts: [String] = []
        if let title = notif.title { parts.append(title) }
        if let text = notif.bigText ?? notif.text { parts.append(text) }
        return parts.joined(separator: "\n")
    }

    private func trimCache() {
        if activeNotifications.count > maxCached {
            let sortedKeys = activeNotifications
                .sorted { $0.value.postTime < $1.value.postTime }
                .prefix(activeNotifications.count - maxCached)
                .map { $0.key }
            for key in sortedKeys {
                activeNotifications.removeValue(forKey: key)
            }
        }
    }

    // MARK: - Mac → Android commands

    func sendDismissCommand(notificationKey: String) {
        let command: [String: Any] = [
            "command": "dismiss",
            "commandId": UUID().uuidString,
            "notificationKey": notificationKey,
            "sentAt": Int(Date().timeIntervalSince1970 * 1000)
        ]
        sendEncryptedCommand(command)
    }

    func sendActionCommand(notificationKey: String, actionToken: String) {
        let command: [String: Any] = [
            "command": "action",
            "commandId": UUID().uuidString,
            "notificationKey": notificationKey,
            "actionToken": actionToken,
            "sentAt": Int(Date().timeIntervalSince1970 * 1000)
        ]
        sendEncryptedCommand(command)
    }

    func sendReplyCommand(notificationKey: String, actionToken: String, replyText: String) {
        let command: [String: Any] = [
            "command": "reply",
            "commandId": UUID().uuidString,
            "notificationKey": notificationKey,
            "actionToken": actionToken,
            "replyText": replyText,
            "sentAt": Int(Date().timeIntervalSince1970 * 1000)
        ]
        sendEncryptedCommand(command)
    }

    private func sendEncryptedCommand(_ command: [String: Any]) {
        guard let keyHex = KeychainHelper.load(account: "encryption_key"),
              let jsonData = try? JSONSerialization.data(withJSONObject: command) else { return }

        guard let encrypted = encryptAESGCM(data: jsonData, hexKey: keyHex) else { return }

        let base64 = encrypted.base64EncodedString()
        let envelope: [String: Any] = [
            "type": "notification_command",
            "v": 1,
            "enc": base64
        ]

        WakeupReceiver.shared.pushToAndroid(json: envelope)
    }

    private func encryptAESGCM(data: Data, hexKey: String) -> Data? {
        let keyBytes = hexStringToBytes(hexKey)
        guard keyBytes.count == 32 else { return nil }
        let key = SymmetricKey(data: keyBytes)

        guard let sealedBox = try? AES.GCM.seal(data, using: key) else { return nil }
        return sealedBox.nonce + sealedBox.ciphertext + sealedBox.tag
    }

    private func hexStringToBytes(_ hex: String) -> Data {
        var data = Data()
        var chars = hex.makeIterator()
        while let c1 = chars.next(), let c2 = chars.next() {
            guard let byte = UInt8(String([c1, c2]), radix: 16) else { continue }
            data.append(byte)
        }
        return data
    }
}

// MARK: - Model

struct SyncedNotification {
    let notificationKey: String
    let packageName: String
    let appName: String?
    let postTime: Int64
    let title: String?
    let text: String?
    let bigText: String?
    let subText: String?
    let category: String?
    let groupKey: String?
    let isGroupSummary: Bool
    let isClearable: Bool
    let isOngoing: Bool
    let visibility: Int
    let actions: [SyncedNotificationAction]

    init(json: [String: Any]) {
        notificationKey = json["notificationKey"] as? String ?? ""
        packageName = json["packageName"] as? String ?? ""
        appName = json["appName"] as? String
        postTime = json["postTime"] as? Int64 ?? 0
        title = json["title"] as? String
        text = json["text"] as? String
        bigText = json["bigText"] as? String
        subText = json["subText"] as? String
        category = json["category"] as? String
        groupKey = json["groupKey"] as? String
        isGroupSummary = json["isGroupSummary"] as? Bool ?? false
        isClearable = json["isClearable"] as? Bool ?? true
        isOngoing = json["isOngoing"] as? Bool ?? false
        visibility = json["visibility"] as? Int ?? 0
        actions = (json["actions"] as? [[String: Any]] ?? []).map { SyncedNotificationAction(json: $0) }
    }
}

struct SyncedNotificationAction {
    let token: String
    let sourceIndex: Int
    let title: String
    let semanticAction: Int?
    let allowsReply: Bool
    let remoteInputKeys: [String]

    init(json: [String: Any]) {
        token = json["token"] as? String ?? ""
        sourceIndex = json["sourceIndex"] as? Int ?? 0
        title = json["title"] as? String ?? ""
        semanticAction = json["semanticAction"] as? Int
        allowsReply = json["allowsReply"] as? Bool ?? false
        remoteInputKeys = json["remoteInputKeys"] as? [String] ?? []
    }
}
