import SwiftUI

struct MiniPlayerView: View {
    @ObservedObject private var audio = AudioPlaybackManager.shared
    @ObservedObject private var theme = DynamicThemeManager.shared

    let onTapOpen: () -> Void
    @State private var horizontalDragX: CGFloat = 0

    var body: some View {
        if let track = audio.currentTrack {
            let safeDur = max(1, audio.duration > 0 ? audio.duration : Double(track.durationSeconds))
            let progress = min(1.0, max(0.0, audio.currentTime / safeDur))

            VStack(spacing: 0) {
                HStack(spacing: 12) {
                    TrackArtworkView(track: track, size: 46, cornerRadius: 10)

                    VStack(alignment: .leading, spacing: 2) {
                        Text(track.title)
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(.white)
                            .lineLimit(1)
                        Text(track.artist)
                            .font(.system(size: 12))
                            .foregroundStyle(.white.opacity(0.68))
                            .lineLimit(1)
                    }

                    Spacer()

                    Button {
                        audio.togglePlayPause()
                    } label: {
                        Group {
                            if audio.isLoadingStream {
                                ProgressView()
                                    .tint(.white)
                            } else {
                                Image(systemName: audio.isPlaying ? "pause.fill" : "play.fill")
                                    .font(.system(size: 18, weight: .bold))
                                    .foregroundStyle(.white)
                            }
                        }
                        .frame(width: 36, height: 36)
                    }

                    Button {
                        audio.playNext()
                    } label: {
                        Image(systemName: "forward.fill")
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(.white.opacity(0.88))
                            .frame(width: 34, height: 36)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .contentShape(Rectangle())
                .onTapGesture(perform: onTapOpen)

                GeometryReader { geo in
                    ZStack(alignment: .leading) {
                        Rectangle()
                            .fill(Color.white.opacity(0.10))
                        Rectangle()
                            .fill(theme.primaryAccent)
                            .frame(width: geo.size.width * progress)
                    }
                }
                .frame(height: 2.5)
            }
            .background(.ultraThinMaterial)
            .background(theme.backgroundTint.opacity(0.55))
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .strokeBorder(Color.white.opacity(0.14), lineWidth: 0.8)
            )
            .shadow(color: Color.black.opacity(0.45), radius: 16, x: 0, y: 8)
            .offset(x: horizontalDragX)
            .simultaneousGesture(
                DragGesture(minimumDistance: 22)
                    .onChanged { value in
                        let dx = value.translation.width
                        let dy = value.translation.height
                        if abs(dx) > abs(dy) * 1.25 {
                            horizontalDragX = max(-72, min(72, dx * 0.45))
                        }
                    }
                    .onEnded { value in
                        let dx = value.translation.width
                        let dy = value.translation.height
                        let projected = value.predictedEndTranslation.width
                        if abs(dx) > abs(dy) * 1.2 && (abs(dx) > 54 || abs(projected) > 120) {
                            if dx < 0 {
                                audio.playNext()
                            } else {
                                audio.playPrevious()
                            }
                        }
                        withAnimation(.spring(response: 0.28, dampingFraction: 0.82)) {
                            horizontalDragX = 0
                        }
                    }
            )
            .padding(.horizontal, 10)
        }
    }
}
