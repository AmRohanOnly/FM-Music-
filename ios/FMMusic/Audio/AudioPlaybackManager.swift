import Foundation
import AVFoundation
import CoreMedia
import MediaPlayer
import Combine
import SwiftUI

@MainActor
final class AudioPlaybackManager: ObservableObject {
    static let shared = AudioPlaybackManager()

    @Published private(set) var currentTrack: MusicTrack?
    @Published private(set) var isPlaying: Bool = false
    @Published private(set) var isLoadingStream: Bool = false
    @Published var errorMessage: String?

    @Published var currentTime: TimeInterval = 0
    @Published private(set) var duration: TimeInterval = 0

    @Published private(set) var queue: [MusicTrack] = []
    @Published private(set) var currentIndex: Int = -1
    @Published var repeatMode: RepeatMode = .off
    @Published var shuffleMode: ShuffleMode = .off

    @Published var volume: Float = 1.0 {
        didSet {
            let clamped = min(1.0, max(0.0, volume))
            if clamped != volume { volume = clamped; return }
            player?.volume = isMuted ? 0 : clamped
        }
    }
    @Published var isMuted: Bool = false {
        didSet {
            player?.isMuted = isMuted
            player?.volume = isMuted ? 0 : volume
        }
    }
    @Published var playbackSpeed: Double = 1.0 {
        didSet {
            let clamped = min(2.0, max(0.5, playbackSpeed))
            if clamped != playbackSpeed { playbackSpeed = clamped; return }
            LibraryStore.shared.playbackSpeed = clamped
            if isPlaying {
                player?.rate = Float(clamped)
            }
            updateNowPlayingInfo(elapsed: currentTime)
        }
    }

    @Published private(set) var activeStreamInfo: PlayerStreamInfo?
    @Published private(set) var sleepTimerRemainingSeconds: Int?
    @Published var radioTuner: RadioTunerMode = .all

    private var pendingInitialSeekSeconds: Double = 0
    private var lastResumeSaveSeconds: Double = -10

    @Published private(set) var lyricsResult: LyricsResult?
    @Published private(set) var isLoadingLyrics: Bool = false
    @Published var lyricsLanguageMode: LyricsLanguageMode = .original {
        didSet {
            if currentTrack != nil {
                loadLyrics(for: currentTrack, forceRefresh: false)
            }
        }
    }

    private var player: AVPlayer?
    private var timeObserver: Any?
    private var endObserver: NSObjectProtocol?
    private var failObserver: NSObjectProtocol?
    private var statusObservation: NSKeyValueObservation?
    private var rateObservation: NSKeyValueObservation?

    private var unshuffledQueue: [MusicTrack] = []
    private var playGeneration: UInt64 = 0
    private var seekGeneration: UInt64 = 0
    private var isUserScrubbing = false
    private var retriedCurrentStream = false

    private var radioTask: Task<Void, Never>?
    private var lyricsTask: Task<Void, Never>?
    private var sleepTimerTask: Task<Void, Never>?
    private var fadeInTask: Task<Void, Never>?
    private var currentArtworkTrackId: String?
    private var cachedNowPlayingArtwork: MPMediaItemArtwork?

    private init() {
        playbackSpeed = LibraryStore.shared.playbackSpeed
        configureAudioSession()
        configureRemoteCommands()
        observeSystemAudioNotifications()
    }

    // MARK: - Audio Session & Remote Command Center

    private func configureAudioSession() {
        let session = AVAudioSession.sharedInstance()
        do {
            try session.setCategory(.playback, mode: .default, options: [])
            try session.setActive(true)
        } catch {
            // Audio session activation will retry on play
        }
    }

    private func configureRemoteCommands() {
        let center = MPRemoteCommandCenter.shared()
        center.playCommand.isEnabled = true
        center.playCommand.addTarget { [weak self] _ in
            Task { @MainActor in
                self?.resume()
            }
            return .success
        }

        center.pauseCommand.isEnabled = true
        center.pauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in
                self?.pause()
            }
            return .success
        }

        center.togglePlayPauseCommand.isEnabled = true
        center.togglePlayPauseCommand.addTarget { [weak self] _ in
            Task { @MainActor in
                self?.togglePlayPause()
            }
            return .success
        }

        center.nextTrackCommand.isEnabled = true
        center.nextTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in
                self?.playNext()
            }
            return .success
        }

        center.previousTrackCommand.isEnabled = true
        center.previousTrackCommand.addTarget { [weak self] _ in
            Task { @MainActor in
                self?.playPrevious()
            }
            return .success
        }

        center.changePlaybackPositionCommand.isEnabled = true
        center.changePlaybackPositionCommand.addTarget { [weak self] event in
            guard let posEvent = event as? MPChangePlaybackPositionCommandEvent else {
                return .commandFailed
            }
            Task { @MainActor in
                self?.seek(to: posEvent.positionTime)
            }
            return .success
        }
    }

    private func observeSystemAudioNotifications() {
        NotificationCenter.default.addObserver(
            forName: AVAudioSession.interruptionNotification,
            object: nil,
            queue: .main
        ) { [weak self] note in
            guard let userInfo = note.userInfo,
                  let typeVal = userInfo[AVAudioSessionInterruptionTypeKey] as? UInt,
                  let type = AVAudioSession.InterruptionType(rawValue: typeVal) else { return }
            let optionsVal = userInfo[AVAudioSessionInterruptionOptionKey] as? UInt ?? 0
            let options = AVAudioSession.InterruptionOptions(rawValue: optionsVal)
            Task { @MainActor in
                guard let self else { return }
                switch type {
                case .began:
                    self.pause()
                case .ended:
                    if options.contains(.shouldResume) {
                        self.resume()
                    }
                @unknown default:
                    break
                }
            }
        }

        NotificationCenter.default.addObserver(
            forName: AVAudioSession.routeChangeNotification,
            object: nil,
            queue: .main
        ) { [weak self] note in
            guard let userInfo = note.userInfo,
                  let reasonVal = userInfo[AVAudioSessionRouteChangeReasonKey] as? UInt,
                  let reason = AVAudioSession.RouteChangeReason(rawValue: reasonVal) else { return }
            if reason == .oldDeviceUnavailable {
                Task { @MainActor in
                    self?.pause()
                }
            }
        }
    }

    // MARK: - Playback Queue Entry Points

    func playTrack(_ rawTrack: MusicTrack, inQueue customQueue: [MusicTrack]? = nil, initialTimeSeconds: Double? = nil) {
        let store = LibraryStore.shared
        if let previous = currentTrack {
            store.saveResumePosition(for: previous, positionSeconds: currentTime, durationSeconds: duration)
        }
        let track = store.normalizedTrack(rawTrack)
        let savedResume = initialTimeSeconds ?? store.resumePositionSeconds(for: track.id) ?? 0
        pendingInitialSeekSeconds = savedResume > 1 ? savedResume : 0
        lastResumeSaveSeconds = -10

        if let customQueue, !customQueue.isEmpty {
            let normalized = deduplicated(customQueue.map { store.normalizedTrack($0) })
            if shuffleMode == .off {
                queue = normalized
                unshuffledQueue = normalized
            } else {
                unshuffledQueue = normalized
                queue = buildShuffledQueue(around: track, source: normalized)
            }
        } else if !queue.contains(where: { $0.id == track.id }) {
            queue.append(track)
            unshuffledQueue.append(track)
        }

        if let idx = queue.firstIndex(where: { $0.id == track.id }) {
            currentIndex = idx
        } else {
            queue.insert(track, at: 0)
            currentIndex = 0
        }

        startPlayback(for: track, forceRefreshStream: false)
    }

    func playRadio(startingWith rawTrack: MusicTrack) {
        let store = LibraryStore.shared
        if let previous = currentTrack {
            store.saveResumePosition(for: previous, positionSeconds: currentTime, durationSeconds: duration)
        }
        let track = store.normalizedTrack(rawTrack)
        pendingInitialSeekSeconds = 0
        lastResumeSaveSeconds = -10
        unshuffledQueue = [track]
        queue = [track]
        currentIndex = 0
        startPlayback(for: track, forceRefreshStream: false)

        guard !track.isLocalTrack else { return }
        let vid = track.youtubeId.isEmpty ? track.id : track.youtubeId
        let mode = radioTuner
        radioTask?.cancel()
        let generation = playGeneration
        radioTask = Task { [weak self] in
            let suggestions = await InnerTubeClientService.shared.fetchUpNextSuggestions(
                videoId: vid,
                seedTrack: track,
                tunerMode: mode
            )
            guard !Task.isCancelled else { return }
            await MainActor.run {
                guard let self, self.playGeneration == generation else { return }
                let existing = Set(self.queue.map(\.id))
                let fresh = suggestions
                    .map { LibraryStore.shared.normalizedTrack($0) }
                    .filter { !existing.contains($0.id) }
                self.unshuffledQueue.append(contentsOf: fresh)
                self.queue.append(contentsOf: fresh)
            }
        }
    }

    func setRadioTuner(_ mode: RadioTunerMode) {
        radioTuner = mode
        guard let seed = currentTrack, !seed.isLocalTrack else { return }
        let vid = seed.youtubeId.isEmpty ? seed.id : seed.youtubeId
        let generation = playGeneration
        radioTask?.cancel()
        radioTask = Task { [weak self] in
            let suggestions = await InnerTubeClientService.shared.fetchUpNextSuggestions(
                videoId: vid,
                seedTrack: seed,
                tunerMode: mode
            )
            guard !Task.isCancelled else { return }
            await MainActor.run {
                guard let self, self.playGeneration == generation,
                      let current = self.currentTrack, current.id == seed.id else { return }
                let keepCount = max(1, min(self.queue.count, self.currentIndex + 1))
                let playedPrefix = Array(self.queue.prefix(keepCount))
                let playedIds = Set(playedPrefix.map(\.id))
                let fresh = suggestions
                    .map { LibraryStore.shared.normalizedTrack($0) }
                    .filter { !playedIds.contains($0.id) }
                guard !fresh.isEmpty else { return }
                self.queue = playedPrefix + fresh
                self.unshuffledQueue = self.queue
            }
        }
    }

    func insertNext(_ rawTrack: MusicTrack) {
        let track = LibraryStore.shared.normalizedTrack(rawTrack)
        if queue.isEmpty || currentIndex < 0 {
            playTrack(track)
            return
        }
        queue.removeAll { $0.id == track.id && $0.id != currentTrack?.id }
        if track.id == currentTrack?.id { return }
        let targetIdx = min(queue.count, max(0, currentIndex + 1))
        queue.insert(track, at: targetIdx)
        if !unshuffledQueue.contains(where: { $0.id == track.id }) {
            unshuffledQueue.append(track)
        }
    }

    func appendToQueue(_ rawTrack: MusicTrack) {
        let track = LibraryStore.shared.normalizedTrack(rawTrack)
        if queue.isEmpty || currentIndex < 0 {
            playTrack(track)
            return
        }
        if !queue.contains(where: { $0.id == track.id }) {
            queue.append(track)
        }
        if !unshuffledQueue.contains(where: { $0.id == track.id }) {
            unshuffledQueue.append(track)
        }
    }

    func removeFromQueue(at index: Int) {
        guard queue.indices.contains(index), index != currentIndex else { return }
        let removed = queue.remove(at: index)
        unshuffledQueue.removeAll { $0.id == removed.id }
        if index < currentIndex {
            currentIndex -= 1
        }
    }

    func moveUpcomingQueueItems(fromOffsets source: IndexSet, toOffset destination: Int) {
        let nextStart = min(queue.count, max(0, currentIndex + 1))
        guard nextStart < queue.count else { return }
        let shiftedSource = IndexSet(source.map { $0 + nextStart })
        let shiftedDestination = min(queue.count, max(nextStart, destination + nextStart))
        let activeId = currentTrack?.id
        queue.move(fromOffsets: shiftedSource, toOffset: shiftedDestination)
        if let activeId, let updatedIdx = queue.firstIndex(where: { $0.id == activeId }) {
            currentIndex = updatedIdx
        }
        if shuffleMode == .off {
            unshuffledQueue = queue
        }
    }

    func clearUpcomingQueue() {
        guard let current = currentTrack else {
            queue.removeAll()
            unshuffledQueue.removeAll()
            currentIndex = -1
            return
        }
        queue = [current]
        unshuffledQueue = [current]
        currentIndex = 0
    }

    // MARK: - Transport Controls

    func togglePlayPause() {
        if isPlaying {
            pause()
        } else {
            resume()
        }
    }

    func pause() {
        player?.pause()
        isPlaying = false
        if let track = currentTrack {
            LibraryStore.shared.saveResumePosition(for: track, positionSeconds: currentTime, durationSeconds: duration)
        }
        updateNowPlayingInfo(elapsed: currentTime)
    }

    func resume() {
        configureAudioSession()
        if let player {
            player.play()
            if playbackSpeed != 1.0 {
                player.rate = Float(playbackSpeed)
            }
            isPlaying = true
            updateNowPlayingInfo(elapsed: currentTime)
        } else if let current = currentTrack {
            startPlayback(for: current, forceRefreshStream: false)
        }
    }

    func beginScrubbing() {
        isUserScrubbing = true
    }

    func endScrubbing(at seconds: TimeInterval) {
        isUserScrubbing = false
        seek(to: seconds)
    }

    func seek(to seconds: TimeInterval) {
        guard let player else { return }
        let safeDuration = duration > 0 ? duration : TimeInterval(currentTrack?.durationSeconds ?? 0)
        let target = max(0, min(seconds, safeDuration > 0 ? safeDuration : seconds))
        seekGeneration &+= 1
        let expectedSeek = seekGeneration
        currentTime = target
        let cmTarget = CMTime(seconds: target, preferredTimescale: 600)
        player.seek(to: cmTarget, toleranceBefore: .zero, toleranceAfter: .zero) { [weak self] _ in
            Task { @MainActor in
                guard let self, self.seekGeneration == expectedSeek else { return }
                self.updateNowPlayingInfo(elapsed: target)
            }
        }
    }

    func playNext(automatic: Bool = false) {
        guard !queue.isEmpty else { return }
        if repeatMode == .one && automatic {
            seek(to: 0)
            resume()
            return
        }

        if let outgoing = currentTrack, !automatic {
            LibraryStore.shared.saveResumePosition(for: outgoing, positionSeconds: currentTime, durationSeconds: duration)
        }
        pendingInitialSeekSeconds = 0

        let nextIdx = currentIndex + 1
        if queue.indices.contains(nextIdx) {
            currentIndex = nextIdx
            startPlayback(for: queue[nextIdx], forceRefreshStream: false)
        } else if repeatMode == .all {
            currentIndex = 0
            startPlayback(for: queue[0], forceRefreshStream: false)
        } else if !automatic {
            currentIndex = 0
            startPlayback(for: queue[0], forceRefreshStream: false)
        } else {
            // Auto-fetch Up Next suggestions when reaching the end naturally
            guard let seed = currentTrack, !seed.isLocalTrack else {
                isPlaying = false
                return
            }
            let vid = seed.youtubeId.isEmpty ? seed.id : seed.youtubeId
            let mode = radioTuner
            let gen = playGeneration
            Task { [weak self] in
                let suggestions = await InnerTubeClientService.shared.fetchUpNextSuggestions(
                    videoId: vid,
                    seedTrack: seed,
                    tunerMode: mode
                )
                await MainActor.run {
                    guard let self, self.playGeneration == gen else { return }
                    let existing = Set(self.queue.map(\.id))
                    let fresh = suggestions
                        .map { LibraryStore.shared.normalizedTrack($0) }
                        .filter { !existing.contains($0.id) }
                    if let first = fresh.first {
                        self.queue.append(contentsOf: fresh)
                        self.unshuffledQueue.append(contentsOf: fresh)
                        self.currentIndex = self.queue.firstIndex(where: { $0.id == first.id }) ?? (self.queue.count - fresh.count)
                        self.startPlayback(for: first, forceRefreshStream: false)
                    } else {
                        self.isPlaying = false
                    }
                }
            }
        }
    }

    func playPrevious() {
        if currentTime > 3.5 {
            seek(to: 0)
            return
        }
        guard !queue.isEmpty else { return }
        let prevIdx = currentIndex - 1
        if queue.indices.contains(prevIdx) {
            currentIndex = prevIdx
            startPlayback(for: queue[prevIdx], forceRefreshStream: false)
        } else if repeatMode == .all, let last = queue.last {
            currentIndex = queue.count - 1
            startPlayback(for: last, forceRefreshStream: false)
        } else {
            seek(to: 0)
        }
    }

    func cycleRepeatMode() {
        switch repeatMode {
        case .off: repeatMode = .all
        case .all: repeatMode = .one
        case .one: repeatMode = .off
        }
    }

    func toggleShuffleMode() {
        if shuffleMode == .off {
            shuffleMode = LibraryStore.shared.smartShuffleEnabled ? .smart : .standard
            if unshuffledQueue.isEmpty { unshuffledQueue = queue }
            if let current = currentTrack {
                queue = buildShuffledQueue(around: current, source: unshuffledQueue)
                currentIndex = queue.firstIndex(where: { $0.id == current.id }) ?? 0
            }
        } else {
            shuffleMode = .off
            if !unshuffledQueue.isEmpty {
                queue = unshuffledQueue
                if let current = currentTrack {
                    currentIndex = queue.firstIndex(where: { $0.id == current.id }) ?? 0
                }
            }
        }
    }

    // MARK: - Sleep Timer

    func setSleepTimer(minutes: Int?) {
        sleepTimerTask?.cancel()
        sleepTimerTask = nil
        guard let minutes, minutes > 0 else {
            sleepTimerRemainingSeconds = nil
            return
        }
        sleepTimerRemainingSeconds = minutes * 60
        sleepTimerTask = Task { [weak self] in
            while let self, let remaining = self.sleepTimerRemainingSeconds, remaining > 0 {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                if Task.isCancelled { return }
                let next = remaining - 1
                self.sleepTimerRemainingSeconds = next
                if next <= 0 {
                    self.pause()
                    self.sleepTimerRemainingSeconds = nil
                    return
                }
            }
        }
    }

    // MARK: - Internal AVPlayer Resolution & Lifecycle

    private func startPlayback(for track: MusicTrack, forceRefreshStream: Bool) {
        playGeneration &+= 1
        let expectedGen = playGeneration

        currentTrack = track
        errorMessage = nil
        currentTime = 0
        duration = TimeInterval(max(0, track.durationSeconds))
        if !forceRefreshStream && pendingInitialSeekSeconds <= 0 {
            if let saved = LibraryStore.shared.resumePositionSeconds(for: track.id), saved > 2 {
                pendingInitialSeekSeconds = saved
            }
        }
        lastResumeSaveSeconds = -10
        if !forceRefreshStream {
            retriedCurrentStream = false
        }

        DynamicThemeManager.shared.updateForTrack(track)
        LibraryStore.shared.recordTrackPlayed(track)
        loadLyrics(for: track, forceRefresh: false)
        loadNowPlayingArtworkIfNeeded(for: track)

        if let offlineURL = LibraryStore.shared.offlineAudioURL(for: track) {
            isLoadingStream = false
            activeStreamInfo = PlayerStreamInfo(
                videoId: track.youtubeId,
                streamUrl: offlineURL.absoluteString,
                mimeType: track.isLocalTrack ? "audio/local" : "audio/offline",
                bitrate: 256_000,
                contentLength: 0,
                expiresInSeconds: 86_400,
                source: track.isLocalTrack ? "Local File" : "Offline Saved",
                headers: [:],
                extractedAtDate: Date()
            )
            beginAVPlayer(url: offlineURL, headers: [:], generation: expectedGen)
            return
        }

        guard !track.isLocalTrack else {
            isLoadingStream = false
            isPlaying = false
            errorMessage = "Local audio file is missing on device."
            return
        }

        let vid = track.youtubeId.isEmpty ? track.id : track.youtubeId
        guard !vid.isEmpty else {
            isLoadingStream = false
            isPlaying = false
            errorMessage = "Track cannot be played (missing video ID)."
            return
        }

        isLoadingStream = true
        isPlaying = false
        updateNowPlayingInfo(elapsed: 0)

        Task { [weak self] in
            guard let self else { return }
            let streamInfo = await InnerTubeClientService.shared.extractPlayerStream(
                videoId: vid,
                forceRefresh: forceRefreshStream
            )
            guard self.playGeneration == expectedGen else { return }

            guard let streamInfo, let streamURL = URL(string: streamInfo.streamUrl) else {
                self.isLoadingStream = false
                self.isPlaying = false
                self.errorMessage = "Could not load stream for \(track.title)."
                return
            }

            self.activeStreamInfo = streamInfo
            self.beginAVPlayer(url: streamURL, headers: streamInfo.headers, generation: expectedGen)
        }
    }

    private func effectiveTargetVolume() -> Float {
        if isMuted { return 0 }
        let normScale: Float = LibraryStore.shared.loudnessNormalizationEnabled
            ? ((currentTrack?.isPodcast == true) ? 1.0 : 0.84)
            : 1.0
        return min(1.0, max(0.0, volume * normScale))
    }

    func applyEffectiveVolume() {
        guard let player else { return }
        player.isMuted = isMuted
        player.volume = effectiveTargetVolume()
    }

    private func startSmoothFadeInIfNeeded(generation: UInt64) {
        fadeInTask?.cancel()
        fadeInTask = nil
        let fadeSec = LibraryStore.shared.crossfadeSeconds
        guard fadeSec > 0, !isMuted, pendingInitialSeekSeconds <= 1, let avPlayer = player else {
            applyEffectiveVolume()
            return
        }
        let target = effectiveTargetVolume()
        guard target > 0.05 else {
            applyEffectiveVolume()
            return
        }
        let durationSec = min(Double(fadeSec) * 0.45, 2.2)
        let steps = 12
        let stepNs = UInt64((durationSec / Double(steps)) * 1_000_000_000)
        avPlayer.volume = 0.04
        fadeInTask = Task { [weak self] in
            for i in 1...steps {
                try? await Task.sleep(nanoseconds: stepNs)
                guard !Task.isCancelled else { return }
                await MainActor.run {
                    guard let self, self.playGeneration == generation, let p = self.player, !self.isMuted else { return }
                    let frac = Float(i) / Float(steps)
                    p.volume = min(1.0, max(0.0, self.effectiveTargetVolume() * frac))
                }
            }
        }
    }

    private func beginAVPlayer(url: URL, headers: [String: String], generation: UInt64) {
        fadeInTask?.cancel()
        teardownCurrentPlayerObservers()
        configureAudioSession()

        let assetOptions: [String: Any] = headers.isEmpty ? [:] : ["AVURLAssetHTTPHeaderFieldsKey": headers]
        let asset = AVURLAsset(url: url, options: assetOptions)
        let item = AVPlayerItem(asset: asset)
        item.preferredForwardBufferDuration = 12

        let avPlayer: AVPlayer
        if let existing = player {
            existing.replaceCurrentItem(with: item)
            avPlayer = existing
        } else {
            avPlayer = AVPlayer(playerItem: item)
            avPlayer.automaticallyWaitsToMinimizeStalling = true
            player = avPlayer
        }

        startSmoothFadeInIfNeeded(generation: generation)

        statusObservation = item.observe(\.status, options: [.new]) { [weak self] observedItem, _ in
            Task { @MainActor in
                guard let self, self.playGeneration == generation else { return }
                switch observedItem.status {
                case .readyToPlay:
                    self.isLoadingStream = false
                    let itemSeconds = CMTimeGetSeconds(observedItem.duration)
                    if itemSeconds.isFinite && itemSeconds > 0 {
                        self.duration = itemSeconds
                    }
                    if self.pendingInitialSeekSeconds > 1 {
                        let target = self.pendingInitialSeekSeconds
                        self.pendingInitialSeekSeconds = 0
                        let validCeiling = itemSeconds.isFinite && itemSeconds > 15 ? (itemSeconds - 10) : Double.greatestFiniteMagnitude
                        if target < validCeiling {
                            self.seek(to: target)
                        }
                    }
                    self.updateNowPlayingInfo(elapsed: self.currentTime)
                case .failed:
                    self.handlePlaybackFailure(generation: generation)
                default:
                    break
                }
            }
        }

        rateObservation = avPlayer.observe(\.rate, options: [.new]) { [weak self] observedPlayer, _ in
            Task { @MainActor in
                guard let self, self.playGeneration == generation else { return }
                self.isPlaying = observedPlayer.rate > 0.01
            }
        }

        endObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemDidPlayToEndTime,
            object: item,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                guard let self, self.playGeneration == generation else { return }
                if let ended = self.currentTrack {
                    LibraryStore.shared.dismissContinueListening(trackId: ended.id)
                }
                self.playNext(automatic: true)
            }
        }

        failObserver = NotificationCenter.default.addObserver(
            forName: .AVPlayerItemFailedToPlayToEndTime,
            object: item,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                guard let self, self.playGeneration == generation else { return }
                self.handlePlaybackFailure(generation: generation)
            }
        }

        let interval = CMTime(seconds: 0.25, preferredTimescale: 600)
        timeObserver = avPlayer.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak self] cmTime in
            let secs = CMTimeGetSeconds(cmTime)
            guard secs.isFinite else { return }
            Task { @MainActor in
                guard let self, self.playGeneration == generation, !self.isUserScrubbing else { return }
                self.currentTime = max(0, secs)
                if let itemDur = self.player?.currentItem?.duration {
                    let durSecs = CMTimeGetSeconds(itemDur)
                    if durSecs.isFinite && durSecs > 1 {
                        self.duration = durSecs
                    }
                }
                if abs(secs - self.lastResumeSaveSeconds) >= 5, let track = self.currentTrack {
                    self.lastResumeSaveSeconds = secs
                    LibraryStore.shared.saveResumePosition(
                        for: track,
                        positionSeconds: secs,
                        durationSeconds: self.duration
                    )
                }
                let fadeOutSec = Double(LibraryStore.shared.crossfadeSeconds)
                if fadeOutSec > 0, self.duration > 20, !self.isMuted, let p = self.player {
                    let window = min(fadeOutSec * 0.55, 3.0)
                    let remaining = self.duration - secs
                    if remaining > 0 && remaining <= window {
                        let ratio = Float(max(0.08, remaining / window))
                        p.volume = min(1.0, max(0.0, self.effectiveTargetVolume() * ratio))
                    }
                }
            }
        }

        avPlayer.play()
        if playbackSpeed != 1.0 {
            avPlayer.rate = Float(playbackSpeed)
        }
        isPlaying = true
        updateNowPlayingInfo(elapsed: 0)
    }

    private func handlePlaybackFailure(generation: UInt64) {
        guard playGeneration == generation, let track = currentTrack else { return }
        if !retriedCurrentStream && !track.isLocalTrack {
            retriedCurrentStream = true
            startPlayback(for: track, forceRefreshStream: true)
        } else {
            isLoadingStream = false
            isPlaying = false
            errorMessage = "Playback failed for \(track.title)."
        }
    }

    private func teardownCurrentPlayerObservers() {
        statusObservation?.invalidate()
        statusObservation = nil
        rateObservation?.invalidate()
        rateObservation = nil
        if let endObserver {
            NotificationCenter.default.removeObserver(endObserver)
            self.endObserver = nil
        }
        if let failObserver {
            NotificationCenter.default.removeObserver(failObserver)
            self.failObserver = nil
        }
        if let timeObserver, let player {
            player.removeTimeObserver(timeObserver)
            self.timeObserver = nil
        }
    }

    // MARK: - Lyrics & Lock Screen Metadata

    func loadLyrics(for track: MusicTrack?, forceRefresh: Bool = false) {
        lyricsTask?.cancel()
        guard let track else {
            lyricsResult = nil
            isLoadingLyrics = false
            return
        }
        isLoadingLyrics = true
        let trackId = track.id
        let mode = lyricsLanguageMode
        let durMs = Int64((duration > 0 ? duration : Double(track.durationSeconds)) * 1000)

        lyricsTask = Task { [weak self] in
            let result = await LyricsRepository.shared.fetchLyrics(
                track: track,
                durationMs: durMs,
                languageMode: mode,
                forceRefresh: forceRefresh
            )
            guard !Task.isCancelled else { return }
            await MainActor.run {
                guard let self, self.currentTrack?.id == trackId else { return }
                self.lyricsResult = result
                self.isLoadingLyrics = false
            }
        }
    }

    private func loadNowPlayingArtworkIfNeeded(for track: MusicTrack) {
        if currentArtworkTrackId != track.id {
            currentArtworkTrackId = track.id
            cachedNowPlayingArtwork = nil
        }
        guard let url = track.resolvedThumbnailURL else { return }
        let trackId = track.id
        Task { [weak self] in
            guard let img = await ArtworkCacheManager.shared.loadImage(for: url, maxPixelSize: 600) else { return }
            await MainActor.run {
                guard let self, self.currentTrack?.id == trackId else { return }
                self.cachedNowPlayingArtwork = MPMediaItemArtwork(boundsSize: img.size) { _ in img }
                self.updateNowPlayingInfo(elapsed: self.currentTime)
            }
        }
    }

    private func updateNowPlayingInfo(elapsed: TimeInterval) {
        guard let track = currentTrack else {
            MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
            return
        }
        var info: [String: Any] = [
            MPMediaItemPropertyTitle: track.title,
            MPMediaItemPropertyArtist: track.artist,
            MPMediaItemPropertyAlbumTitle: track.album,
            MPMediaItemPropertyPlaybackDuration: duration > 0 ? duration : Double(track.durationSeconds),
            MPNowPlayingInfoPropertyElapsedPlaybackTime: elapsed,
            MPNowPlayingInfoPropertyPlaybackRate: isPlaying ? playbackSpeed : 0.0
        ]
        if let artwork = cachedNowPlayingArtwork {
            info[MPMediaItemPropertyArtwork] = artwork
        }
        MPNowPlayingInfoCenter.default().nowPlayingInfo = info
    }

    // MARK: - Queue Helpers

    private func buildShuffledQueue(around current: MusicTrack, source: [MusicTrack]) -> [MusicTrack] {
        var remaining = source.filter { $0.id != current.id }
        if shuffleMode == .smart {
            let store = LibraryStore.shared
            remaining.sort { a, b in
                let aScore = (store.isFavorite(a.id) ? 3 : 0) + min(4, store.playCount(for: a.id)) + Int.random(in: 0...4)
                let bScore = (store.isFavorite(b.id) ? 3 : 0) + min(4, store.playCount(for: b.id)) + Int.random(in: 0...4)
                return aScore > bScore
            }
        } else {
            remaining.shuffle()
        }
        return [current] + remaining
    }

    private func deduplicated(_ tracks: [MusicTrack]) -> [MusicTrack] {
        var seen = Set<String>()
        return tracks.filter { track in
            if seen.contains(track.id) { return false }
            seen.insert(track.id)
            return true
        }
    }
}
