import LiyueCore
import SwiftUI

/// On the tasks page: opens the bulk download, and shows how far it is while there is one.
struct BulkCard: View {
    let open: () -> Void
    @EnvironmentObject private var downloads: Downloads
    var body: some View {
        if downloads.bulk == nil {
            Button(action: open) {
                HStack(spacing: 12) {
                    icon
                    text(Text(tr("多个关键词，每个下载几首", "Several keywords, a few songs for each")))
                    Image(systemName: "chevron.right").font(.caption).foregroundStyle(.tertiary)
                }.padding(14).background(Color.card, in: RoundedRectangle(cornerRadius: 16)).contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityIdentifier("bulk")
        } else {
            HStack(spacing: 12) {
                if downloads.bulkActive { ProgressView().frame(width: 28) } else { icon }
                text(Text(downloads.bulkText)).accessibilityElement(children: .combine).accessibilityIdentifier("bulk-status")
                Button(downloads.bulkActive ? tr("停止", "Stop") : tr("知道了", "OK")) { downloads.stopBulk() }
                    .font(.subheadline.weight(.semibold)).foregroundStyle(downloads.bulkActive ? Color.red : .accent).accessibilityIdentifier("bulk-stop")
            }.padding(14).background(Color.card, in: RoundedRectangle(cornerRadius: 16))
        }
    }
    private var icon: some View { Image(systemName: "square.and.arrow.down.on.square").font(.title3).foregroundStyle(.accent).frame(width: 28) }
    private func text(_ detail: Text) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(tr("批量下载", "Bulk download")).font(.subheadline.weight(.semibold))
            detail.font(.caption).foregroundStyle(.secondary).lineLimit(4)
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct BulkView: View {
    @EnvironmentObject private var downloads: Downloads
    @Environment(\.dismiss) private var dismiss
    @State private var words = ""
    @AppStorage("bulkEach") private var each = 5

    var body: some View {
        let list = Bulk.keywords(words)
        NavigationStack {
            Form {
                Section {
                    TextEditor(text: $words).frame(height: 140).autocorrectionDisabled().textInputAutocapitalization(.never).accessibilityIdentifier("bulk-words")
                } header: { Text(tr("歌手、作品或歌名，每行一个", "Artists, shows or songs, one per line")).textCase(nil) } footer: {
                    Text(tr("自动挑最匹配的单曲，跳过整集、合集、翻唱、现场和已有的歌，同一首只下一个版本。", "Picks the best matching single songs, one version of each. Skips full episodes, compilations, covers, live versions and songs you have."))
                }
                Section {
                    Picker(tr("每个关键词几首", "Songs per keyword"), selection: $each) { ForEach([3, 5, 10, 20], id: \.self) { Text("\($0)").tag($0) } }.pickerStyle(.segmented)
                } header: { Text(tr("每个关键词几首", "Songs per keyword")).textCase(nil) } footer: { Text(size(list.count * each)).accessibilityIdentifier("bulk-most") }
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle(tr("批量下载", "Bulk download")).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(tr("取消", "Cancel")) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(tr("开始下载", "Download")) { downloads.startBulk(list, each: each); dismiss() }.disabled(list.isEmpty).accessibilityIdentifier("bulk-start")
                }
            }
        }
        .onAppear { words = UserDefaults.standard.string(forKey: "bulkWords") ?? "" }
        .onDisappear { UserDefaults.standard.set(words, forKey: "bulkWords") }
    }

    /// YouTube's audio takes about 4 MB for a song of four minutes.
    private func size(_ songs: Int) -> String {
        (songs == 0 ? "" : tr("最多 \(songs) 首，约 \(songs * 4) MB。", "Up to \(songs) songs, about \(songs * 4) MB. "))
            + tr("iOS 会暂停后台应用：下载时请停在里乐里，或者放着歌。", "iOS pauses apps in the background: stay in Liyue while it downloads, or keep music playing.")
    }
}
