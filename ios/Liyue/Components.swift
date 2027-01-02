import LiyueCore
import SwiftUI

struct Artwork: View {
    let url: URL?
    var size: CGFloat?
    var body: some View {
        // The picture fills the square without influencing its size.
        Color.white.opacity(0.07).aspectRatio(1, contentMode: .fit)
            .overlay {
                AsyncImage(url: url) { $0.resizable().scaledToFill() } placeholder: {
                    Image(systemName: "music.note").font(.system(size: (size ?? 180) * 0.35)).foregroundStyle(.tertiary)
                }
            }
            .frame(width: size, height: size)
            .clipShape(RoundedRectangle(cornerRadius: (size ?? 300) > 100 ? 22 : 10)).accessibilityHidden(true)
    }
}

struct Chip: View {
    let text: String
    var selected = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(text).font(.subheadline.weight(.medium)).lineLimit(1).padding(.horizontal, 14).padding(.vertical, 8)
                .foregroundStyle(selected ? Color.black : .primary)
                .background(selected ? Color.accent : .clear, in: Capsule())
                .overlay(Capsule().strokeBorder(.white.opacity(selected ? 0 : 0.3)))
        }.buttonStyle(.plain).accessibilityAddTraits(selected ? .isSelected : [])
    }
}

struct Pill: View {
    let text: String, icon: String
    var main = true
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Label(text, systemImage: icon).font(.subheadline.weight(.semibold)).lineLimit(1).padding(.horizontal, 18).padding(.vertical, 11)
                .foregroundStyle(main ? Color.black : .primary).background(main ? Color.accent : Color.white.opacity(0.12), in: Capsule())
        }.buttonStyle(.plain)
    }
}

struct EmptyNote: View {
    let icon, title, text: String
    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: icon).font(.system(size: 42)).foregroundStyle(.accent)
            Text(title).font(.title3.bold())
            Text(text).font(.subheadline).foregroundStyle(.secondary).multilineTextAlignment(.center)
        }.frame(maxWidth: .infinity).padding(.horizontal, 32).padding(.vertical, 70)
    }
}

/// A song in a list: tap to play, button to save; a long press or the dots show the rest.
struct TrackRow: View {
    let track: Track
    var detail: String?
    /// The playlist it is shown in.
    var list: UUID?
    let play: () -> Void
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var player: Player
    @EnvironmentObject private var downloads: Downloads
    @EnvironmentObject private var dialogs: SongDialogs
    @Environment(\.searchFor) private var searchFor

    var body: some View {
        let isCurrent = player.current?.id == track.id
        let menu = SongMenu(track, player: player, library: library, downloads: downloads, dialogs: dialogs, searchFor: searchFor, play: play, list: list)
        HStack(spacing: 12) {
            Button(action: play) {
                HStack(spacing: 12) {
                    Artwork(url: track.artwork, size: 52)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(track.title).font(.subheadline.weight(.semibold)).lineLimit(2).foregroundStyle(isCurrent ? Color.accent : .primary)
                        HStack(spacing: 6) {
                            if let v = versionOf(track.title), v != .mv {
                                Text(v.label).font(.caption2).padding(.horizontal, 5).padding(.vertical, 1).background(.white.opacity(0.12), in: Capsule())
                            }
                            Text(detail ?? [track.site ?? "", track.artist, clock(Double(track.seconds))].filter { !$0.isEmpty }.joined(separator: " · "))
                                .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                        }
                    }
                    Spacer(minLength: 0)
                }.contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityIdentifier("song-\(track.id)")
            status
            Menu { menu } label: { Image(systemName: "ellipsis").frame(width: 32, height: 44).contentShape(Rectangle()) }
                .foregroundStyle(.secondary).accessibilityLabel(tr("更多", "More"))
        }
        .padding(10).background(Color.card, in: RoundedRectangle(cornerRadius: 16))
        .contentShape(.contextMenuPreview, RoundedRectangle(cornerRadius: 16)).contextMenu { menu }
    }

    @ViewBuilder private var status: some View {
        if library.song(track.id) != nil {
            let on = library.favourites.contains(track.id)
            Button { library.toggleFavourite(track.id) } label: { Image(systemName: on ? "heart.fill" : "heart").frame(width: 32, height: 44).contentShape(Rectangle()) }
                .foregroundStyle(on ? Color.accent : .secondary).accessibilityLabel(on ? tr("取消收藏", "Unfavourite") : tr("收藏", "Favourite"))
        } else {
            switch downloads.state(track.id) {
            case .waiting: ProgressView().frame(width: 32)
            case .running(let p): ProgressView(value: p).progressViewStyle(.circular).frame(width: 32)
            default:
                Button { downloads.add([track]) } label: { Image(systemName: "arrow.down.circle").font(.title3).frame(width: 32, height: 44).contentShape(Rectangle()) }
                    .foregroundStyle(.accent).accessibilityLabel(tr("下载", "Download"))
            }
        }
    }
}
