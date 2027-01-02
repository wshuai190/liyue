import LiyueCore
import SwiftUI

@main struct LiyueApp: App {
    @StateObject private var library: Library
    @StateObject private var player: Player
    @StateObject private var downloads: Downloads
    /// Changing it rebuilds every screen, so all texts follow a new language.
    @AppStorage("language") private var language = "system"

    init() {
        let library = Library()
        #if DEBUG
        Demo.fill(library)
        #endif
        _library = StateObject(wrappedValue: library)
        _player = StateObject(wrappedValue: Player(library: library))
        _downloads = StateObject(wrappedValue: Downloads(library: library))
    }

    var body: some Scene {
        WindowGroup {
            RootView().id(language)
                .environmentObject(library).environmentObject(player).environmentObject(downloads)
                .preferredColorScheme(.dark).tint(.accent)
        }
    }
}

enum Tab: Int, CaseIterable {
    case search, discover, tasks, library
    var title: String {
        switch self {
        case .search: return tr("搜索", "Search")
        case .discover: return tr("发现", "Discover")
        case .tasks: return tr("任务", "Tasks")
        case .library: return tr("曲库", "Library")
        }
    }
    var icon: String {
        switch self {
        case .search: return "magnifyingglass"
        case .discover: return "safari.fill"
        case .tasks: return "arrow.down.to.line"
        case .library: return "music.note.list"
        }
    }
}

struct RootView: View {
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var player: Player
    @EnvironmentObject private var downloads: Downloads
    @State private var tab = Tab.search
    @State private var query = ""
    @State private var showPlayer = false
    @State private var showSettings = false
    @State private var mini = MiniPlace.saved

    var body: some View {
        let hasSong = player.current != nil || player.loading != nil
        VStack(spacing: 0) {
            HStack {
                Text(tab.title).font(.largeTitle.bold()).accessibilityIdentifier("screen")
                Spacer()
                Button { showSettings = true } label: { Image(systemName: "gearshape").font(.title3) }
                    .foregroundStyle(.secondary).accessibilityLabel(tr("设置", "Settings")).accessibilityIdentifier("settings")
            }.padding(.horizontal, 20).padding(.top, 8).padding(.bottom, 4)
            TabView(selection: $tab) {
                SearchView(query: $query).tag(Tab.search)
                DiscoverView { query = $0; tab = .search }.tag(Tab.discover)
                TasksView().tag(Tab.tasks)
                LibraryView().tag(Tab.library)
            }.tabViewStyle(.page(indexDisplayMode: .never))
                .overlay { if hasSong, mini.aside { Bubble(place: $mini) { showPlayer = true }.transition(.opacity) } }
            if hasSong, !mini.aside {
                MiniPlayer { showPlayer = true } aside: { right in
                    withAnimation(.spring(response: 0.35, dampingFraction: 0.85)) { mini = MiniPlace(aside: true, right: right) }
                }.transition(.opacity)
            }
            tabBar
        }
        .background(Color.base.ignoresSafeArea())
        .ignoresSafeArea(.keyboard, edges: .bottom)
        .sheet(isPresented: $showPlayer) { PlayerView() }
        .sheet(isPresented: $showSettings) { SettingsView() }
        .alert(tr("提示", "Notice"), isPresented: Binding(get: { notice != nil && !showPlayer }, set: { if !$0 { clearNotice() } })) {
            Button(tr("好", "OK")) {}
        } message: { Text(notice ?? "") }
        .songDialogs()
        .environment(\.searchFor) { text in showPlayer = false; query = text; tab = .search }
        .onChange(of: mini) { $0.save() }
    }

    private var notice: String? { player.message ?? library.problem }
    private func clearNotice() { player.message = nil; library.problem = nil }

    private var tabBar: some View {
        HStack(spacing: 0) {
            ForEach(Tab.allCases, id: \.self) { t in
                Button { withAnimation { tab = t } } label: {
                    VStack(spacing: 3) {
                        Image(systemName: t.icon).font(.system(size: 19, weight: .medium)).frame(height: 22)
                            .overlay(alignment: .topTrailing) {
                                if t == .tasks, downloads.openCount > 0 {
                                    Text("\(downloads.openCount)").font(.caption2.bold()).fixedSize().padding(.horizontal, 5).background(Color.red, in: Capsule())
                                        .foregroundStyle(.white).offset(x: 14, y: -5)
                                }
                            }
                        Text(t.title).font(.caption2.weight(.medium))
                    }
                    .frame(maxWidth: .infinity).frame(height: 52)
                    .foregroundStyle(tab == t ? Color.accent : .secondary)
                    .background(tab == t ? Color.white.opacity(0.08) : .clear, in: Capsule())
                }.buttonStyle(.plain).accessibilityIdentifier("tab-\(t)").accessibilityAddTraits(tab == t ? .isSelected : [])
            }
        }
        .padding(6).background(Color.card, in: Capsule()).overlay(Capsule().strokeBorder(.white.opacity(0.1), lineWidth: 0.5))
        .padding(.horizontal, 16).padding(.vertical, 6)
    }
}

extension Color {
    static let base = Color(red: 0.051, green: 0.055, blue: 0.071)
    static let card = Color(red: 0.098, green: 0.106, blue: 0.129)
    static let accent = Color(red: 0.43, green: 0.9, blue: 0.6)
}
extension ShapeStyle where Self == Color {
    static var accent: Color { Color.accent }
}
