// SPDX-License-Identifier: AGPL-3.0-or-later
// 把摩托车手把的蓝牙 AVRCP 媒体键（◀ / ▶ / ★）映射到 CarPlay 投屏界面。
//
// 原理与开源项目 OpenCfMoto-ios 的 HandlebarRemote 一致：iOS 只把蓝牙媒体键
// 投递给“正在播放”（Now Playing）的 App，而成为 Now Playing 需要一个非混音
// 的 .playback 会话并且真的在播放。因此捕获开启时会播放一段几乎听不见的
// 静音循环，并注册 MPRemoteCommandCenter。代价是 iPhone 上其它音乐 App 会被
// 暂停——这是用户明确接受的取舍（“不控制音乐，只要控制投屏界面”）。
//
// 按键手势：◀ / ▶ 单击 = 旋钮上/下，★ 单击 = 确认；双击 ◀ / ▶ = 返回/主页，
// 双击 ★ 被吞掉（避免误触）。

import Foundation
import AVFoundation
import MediaPlayer

/// 跨线程共享的“需要独占音频焦点”标志。BackgroundKeepAlive / CarPlayAudio
/// 在非隔离上下文中读取，因此不能放进 @MainActor 的类里。
final class HandlebarAudioFlag {
    static let shared = HandlebarAudioFlag()
    private let lock = NSLock()
    private var value = false
    var needsExclusiveAudio: Bool {
        lock.lock(); defer { lock.unlock() }
        return value
    }
    func set(_ newValue: Bool) {
        lock.lock(); value = newValue; lock.unlock()
    }
}

@MainActor
final class HandlebarCapture {
    static let shared = HandlebarCapture()

    /// 全局标志的便捷入口（非隔离）。
    nonisolated static var needsExclusiveAudio: Bool {
        HandlebarAudioFlag.shared.needsExclusiveAudio
    }
    private nonisolated static func setNeedsExclusiveAudio(_ value: Bool) {
        HandlebarAudioFlag.shared.set(value)
    }

    private enum Kind: String {
        case select, forward, backward
    }

    private static let doubleTapWindow: TimeInterval = 0.6

    private var commandTargets: [(MPRemoteCommand, Any)] = []
    private var observers: [NSObjectProtocol] = []
    private var volumeObservation: NSKeyValueObservation?
    private var player: AVAudioPlayer?
    private var lastPress: (kind: Kind, at: TimeInterval)?
    private var lastVolume: Float?

    /// 音量键（AVRCP absolute volume）不会作为媒体命令投递，只能靠 outputVolume
    /// 变化观察。钱江手把的 SELECT 键走这条路。
    private static let volumeStep: Float = 0.0625

    private(set) var isEnabled = false
    private(set) var isClaimed = false

    var onControl: ((CarPlayControl) -> Void)?
    var onLog: ((String) -> Void)?

    // MARK: - 生命周期

    func enable() throws {
        guard !isEnabled else { return }
        isEnabled = true
        Self.setNeedsExclusiveAudio(true)
        registerCommands()
        startObservers()
        do {
            try claim()
        } catch {
            disable()
            throw error
        }
        startVolumeObservation()
        let routes = AVAudioSession.sharedInstance().currentRoute.outputs.map { $0.portType.rawValue }.joined(separator: ",")
        onLog?(CWL("手把按键捕获已开启（SELECT 移动，ENTER 确认）"))
        onLog?(CWL("诊断：当前音频路由 {1}（蓝牙 A2DP 才能收到手把媒体键）", [routes]))
    }

    func disable() {
        guard isEnabled else { return }
        isEnabled = false
        Self.setNeedsExclusiveAudio(false)
        unregisterCommands()
        stopObservers()
        volumeObservation?.invalidate(); volumeObservation = nil
        lastVolume = nil
        player?.stop(); player = nil
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        if isClaimed {
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
        isClaimed = false
        lastPress = nil
        onLog?(CWL("手把按键捕获已关闭"))
    }

    /// 音频中断结束后重新抢占；别人正在播放时不抢。
    func reclaimIfPossible() {
        guard isEnabled, !isClaimed else { return }
        guard !AVAudioSession.sharedInstance().isOtherAudioPlaying else {
            onLog?(CWL("其它音频正在播放，暂不抢占手把按键"))
            return
        }
        try? claim()
    }

    private func claim() throws {
        let session = AVAudioSession.sharedInstance()
        // 非混音：这是成为 Now Playing 的必要条件。
        try session.setCategory(.playback, mode: .default, options: [])
        try session.setActive(true)
        let p: AVAudioPlayer
        if let existing = player {
            p = existing
        } else {
            p = try AVAudioPlayer(data: Self.silentWAV, fileTypeHint: AVFileType.wav.rawValue)
            p.numberOfLoops = -1
        }
        p.volume = 0.01
        p.prepareToPlay()
        guard p.play() else { throw CaptureError.silentLoopFailed }
        player = p
        isClaimed = true
        publishNowPlaying()
        onLog?(CWL("已取得 Now Playing，手把按键已指向投屏界面"))
    }

    private enum CaptureError: LocalizedError {
        case silentLoopFailed
        var errorDescription: String? {
            switch self {
            case .silentLoopFailed: return CWL("系统拒绝播放静音循环")
            }
        }
    }

    private func publishNowPlaying() {
        MPNowPlayingInfoCenter.default().nowPlayingInfo = [
            MPMediaItemPropertyTitle: "CarWithin",
            MPMediaItemPropertyArtist: CWL("手把控制：◀ ▶ 移动 · ★ 确认"),
            MPMediaItemPropertyAlbumTitle: "CarWithin",
            MPMediaItemPropertyPlaybackDuration: 3600,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: 0,
            MPNowPlayingInfoPropertyPlaybackRate: 1,
        ]
    }

    // MARK: - 媒体键注册

    private func registerCommands() {
        let center = MPRemoteCommandCenter.shared()
        func add(_ command: MPRemoteCommand, _ kind: Kind, _ label: String, enabled: Bool = true) {
            command.isEnabled = enabled
            let target = command.addTarget { _ in
                Self.handle(kind, label: label)
                return .success
            }
            commandTargets.append((command, target))
        }
        // 传输键
        add(center.playCommand, .select, "play")
        add(center.pauseCommand, .select, "pause")
        add(center.togglePlayPauseCommand, .select, "togglePlayPause")
        add(center.stopCommand, .select, "stop")
        add(center.nextTrackCommand, .forward, "nextTrack")
        add(center.previousTrackCommand, .backward, "previousTrack")
        add(center.skipForwardCommand, .forward, "skipForward")
        add(center.skipBackwardCommand, .backward, "skipBackward")
        // 其它可能被仪表当作按键发出的命令——全部监听并记录，仅诊断
        add(center.seekForwardCommand, .forward, "seekForward")
        add(center.seekBackwardCommand, .backward, "seekBackward")
        add(center.likeCommand, .select, "like")
        add(center.dislikeCommand, .select, "dislike")
        add(center.bookmarkCommand, .select, "bookmark")
        center.changePlaybackPositionCommand.isEnabled = false
    }

    private func unregisterCommands() {
        for (command, target) in commandTargets {
            command.removeTarget(target)
            command.isEnabled = false
        }
        commandTargets.removeAll()
    }

    nonisolated private static func handle(_ kind: Kind, label: String) {
        Task { @MainActor in shared.pressed(kind, label: label) }
    }

    private func pressed(_ kind: Kind, label: String) {
        guard isEnabled else { return }
        onLog?(CWL("收到手把原始按键：{1}", [label]))
        let now = ProcessInfo.processInfo.systemUptime
        let double = lastPress?.kind == kind && now - (lastPress?.at ?? 0) < Self.doubleTapWindow
        lastPress = (kind, now)

        let control: CarPlayControl?
        switch (kind, double) {
        case (.select, false):  control = .select       // ENTER（play）= 确认
        case (.select, true):   control = nil
        case (.forward, false): control = .knobNext     // SELECT / 下一曲 = 光标下移一格
        case (.forward, true):  control = nil
        case (.backward, false): control = .knobPrevious
        case (.backward, true):  control = nil
        }
        guard let control else { return }
        onControl?(control)
    }

    // MARK: - 音频会话通知

    private func startObservers() {
        let center = NotificationCenter.default
        let session = AVAudioSession.sharedInstance()
        observers.append(center.addObserver(forName: AVAudioSession.interruptionNotification, object: session, queue: .main) { [weak self] note in
            guard let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
                  AVAudioSession.InterruptionType(rawValue: raw) == .ended else { return }
            Task { @MainActor [weak self] in self?.reclaimIfPossible() }
        })
        observers.append(center.addObserver(forName: AVAudioSession.mediaServicesWereResetNotification, object: session, queue: .main) { [weak self] _ in
            Task { @MainActor [weak self] in self?.player = nil; self?.reclaimIfPossible() }
        })
        // 诊断：音频路由变化决定 AVRCP 媒体键是否会投递给本 App
        observers.append(center.addObserver(forName: AVAudioSession.routeChangeNotification, object: session, queue: .main) { [weak self] note in
            let outputs = session.currentRoute.outputs.map { $0.portType.rawValue }.joined(separator: ",")
            Task { @MainActor [weak self] in
                self?.onLog?(CWL("诊断：音频路由变化 → {1}", [outputs]))
            }
        })
    }

    private func stopObservers() {
        observers.forEach(NotificationCenter.default.removeObserver)
        observers = []
    }

    // MARK: - SELECT 键（AVRCP 音量）

    private func startVolumeObservation() {
        let session = AVAudioSession.sharedInstance()
        lastVolume = session.outputVolume
        volumeObservation = session.observe(\.outputVolume, options: [.new]) { [weak self] _, change in
            guard let volume = change.newValue else { return }
            Task { @MainActor in self?.volumeChanged(volume) }
        }
    }

    /// 钱江手把的 SELECT 键是 AVRCP 绝对音量键：按一下音量 ±1 档（1/16）。
    /// 每次变化视为一次"移动到下一项"——CarPlay 旋钮会按行遍历（左→右、上→下），
    /// 到页尾自动翻到下一页，最后一页末尾回绕到第一项。
    /// 音量不回写（无私有 API），所以按 SELECT 会真的改变系统音量——这是 observable 的代价。
    private func volumeChanged(_ volume: Float) {
        guard isEnabled, let old = lastVolume else { lastVolume = volume; return }
        lastVolume = volume
        let delta = volume - old
        guard abs(delta) >= Self.volumeStep / 2 else { return }
        let steps = max(1, Int((abs(delta) / Self.volumeStep).rounded()))
        onLog?(CWL("收到手把 SELECT（音量{1}，{2} 档）", [delta > 0 ? CWL("增大") : CWL("减小"), String(describing: steps)]))
        for _ in 0..<min(steps, 4) {
            onControl?(.knobNext)
        }
    }

    // MARK: - 静音循环

    /// 1 秒 8kHz 单声道 16-bit 静音 WAV。
    private static let silentWAV: Data = {
        let rate: UInt32 = 8_000, samples = rate
        let dataBytes = samples * 2
        var wav = Data()
        func u32(_ v: UInt32) { withUnsafeBytes(of: v.littleEndian) { wav.append(contentsOf: $0) } }
        func u16(_ v: UInt16) { withUnsafeBytes(of: v.littleEndian) { wav.append(contentsOf: $0) } }
        wav.append(contentsOf: Array("RIFF".utf8)); u32(36 + dataBytes); wav.append(contentsOf: Array("WAVE".utf8))
        wav.append(contentsOf: Array("fmt ".utf8)); u32(16); u16(1); u16(1); u32(rate); u32(rate * 2); u16(2); u16(16)
        wav.append(contentsOf: Array("data".utf8)); u32(dataBytes)
        wav.append(Data(count: Int(dataBytes)))
        return wav
    }()

    deinit {
        Self.setNeedsExclusiveAudio(false)
    }
}
