import XCTest

final class LiyueUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launchEnvironment["LIYUE_DEMO"] = "1"
        app.launchArguments = ["-language", "en"]
    }

    private func shot(_ name: String) {
        let a = XCTAttachment(screenshot: app.screenshot()); a.name = name; a.lifetime = .keepAlways; add(a)
    }
    private func screen(_ name: String) {
        let title = app.staticTexts["screen"]
        let ok = expectation(for: NSPredicate(format: "label == %@", name), evaluatedWith: title)
        wait(for: [ok], timeout: 6)
    }

    func testSwipingBetweenTabs() {
        app.launch()
        screen("Search"); shot("1-search")
        for name in ["Discover", "Tasks", "Library"] { app.swipeLeft(); screen(name); sleep(1); shot("2-" + name) }
        app.swipeRight(); screen("Tasks")
        app.buttons["tab-search"].tap(); screen("Search")
    }

    func testPlayingLocalSongs() {
        app.launch()
        app.buttons["tab-library"].tap(); screen("Library")
        XCTAssertTrue(app.staticTexts["count"].label.hasPrefix("2 songs"))
        app.buttons["play-all"].tap()
        app.buttons["mini"].tap()
        let now = app.staticTexts["now"]
        XCTAssertTrue(now.waitForExistence(timeout: 5))
        XCTAssertEqual(now.label, "测试音 B")
        waitForStart(); shot("3-player")
        XCTAssertEqual(app.staticTexts["duration"].label, "0:12")
        // The second song follows by itself, also while the app is in the background.
        XCUIDevice.shared.press(.home); sleep(13); app.activate()
        XCTAssertEqual(now.label, "测试音 A")
        app.buttons["queue"].tap(); sleep(1); shot("4-queue")
        app.buttons["close"].tap()
    }

    func testLanguage() {
        // A launch argument would override the choice made in the settings.
        app.launchArguments = []
        app.launch()
        app.buttons["settings"].tap()
        XCTAssertTrue(app.buttons["中文"].waitForExistence(timeout: 5)); shot("5-settings")
        app.buttons["中文"].tap(); app.buttons["done"].tap()
        screen("搜索"); shot("6-chinese")
    }

    private func playTheTones() {
        app.buttons["tab-library"].tap(); screen("Library")
        app.buttons["play-all"].tap()
    }
    /// A simulator that is busy may take a while to begin.
    private func waitForStart() {
        let ok = expectation(for: NSPredicate(format: "label != '0:00'"), evaluatedWith: app.staticTexts["position"])
        wait(for: [ok], timeout: 30)
    }
    /// Waits until the first tone is over and stops in the second.
    private func stopInTheSecond() {
        let ok = expectation(for: NSPredicate(format: "label CONTAINS '测试音 A'"), evaluatedWith: app.buttons["mini"])
        wait(for: [ok], timeout: 45)
        app.buttons["toggle"].tap()
    }
    private func waitFor(_ what: XCUIElement, _ label: String, _ seconds: Double = 5) {
        let ok = expectation(for: NSPredicate(format: "exists == true AND label == %@", label), evaluatedWith: what)
        wait(for: [ok], timeout: seconds)
    }
    /// Starts the app again the way a user does: with everything it has saved.
    private func relaunch() { app.terminate(); app.launchEnvironment = [:]; app.launch() }

    /// The song must go on while its sound is changed, and the next one must follow with the new sound.
    func testEqualizerWhilePlaying() {
        app.launch(); playTheTones()
        app.buttons["mini"].tap(); app.buttons["Repeat"].tap(); app.buttons["equalizer"].tap()
        let rock = app.buttons["eq-rock"], note = app.staticTexts["eq-note"]
        XCTAssertTrue(rock.waitForExistence(timeout: 5)); XCTAssertTrue(app.buttons["eq-off"].isSelected)
        func filtered() -> Int { Int(note.value as? String ?? "") ?? -1 }
        XCTAssertEqual(filtered(), 0, "nothing is changed while it is off")
        rock.tap()
        for _ in 0..<30 where filtered() < 20_000 { sleep(1) }
        XCTAssertTrue(rock.isSelected); shot("9-equalizer")
        let first = filtered(); sleep(2)
        XCTAssertGreaterThan(filtered(), first + 40_000, "the sound must run through the filters")
        app.sliders["1 kHz"].adjust(toNormalizedSliderPosition: 0.2); XCTAssertFalse(rock.isSelected)
        rock.tap(); app.buttons["done"].tap()
        func running() {
            let before = app.staticTexts["position"].label; sleep(2)
            XCTAssertNotEqual(app.staticTexts["position"].label, before, "the song must be running"); XCTAssertTrue(app.buttons["Pause"].firstMatch.exists)
        }
        running()
        // Each tone takes 12 seconds, so waiting for both shows at least one change of song.
        for name in ["测试音 A", "测试音 B"] { waitFor(app.staticTexts["now"], name, 20); running() }
        shot("10-player-equalizer")
        relaunch()
        app.buttons["mini"].tap(); app.buttons["equalizer"].tap()
        XCTAssertTrue(rock.waitForExistence(timeout: 5)); XCTAssertTrue(rock.isSelected, "the sound is kept")
    }

    /// Temporary: times the ways to start and filter a song in the simulator.
    func testMeasure() {
        app.launchEnvironment["LIYUE_MEASURE"] = "1"
        app.launch()
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: 400))
        let text = app.alerts.staticTexts.allElementsBoundByIndex.map(\.label).joined(separator: "\n")
        let a = XCTAttachment(string: text); a.name = "measured"; a.lifetime = .keepAlways; add(a)
        text.split(separator: "\n").forEach { print("TEST " + $0) }
    }

    func testStatistics() {
        app.launch()
        app.buttons["tab-library"].tap(); screen("Library"); sleep(1); shot("11-library")
        app.buttons["stats"].tap()
        XCTAssertTrue(app.staticTexts["Not enough data yet"].waitForExistence(timeout: 5)); shot("12-stats-empty")
        app.buttons["done"].tap()
        // One song to its end, a moment of the next.
        app.buttons["play-all"].tap(); stopInTheSecond()
        app.buttons["stats"].tap()
        waitFor(app.staticTexts["stat-plays"], "1"); waitFor(app.staticTexts["stat-songs"], "1"); waitFor(app.staticTexts["stat-streak"], "1 day")
        waitFor(app.staticTexts["artist-0"], "里乐"); shot("13-stats")
        app.buttons["period-all"].tap(); waitFor(app.staticTexts["stat-plays"], "1")
        relaunch()
        app.buttons["tab-library"].tap(); screen("Library"); app.buttons["stats"].tap()
        waitFor(app.staticTexts["stat-plays"], "1")
    }

    /// Only the screen and the stop button: what it finds is tested in LiyueCore, and YouTube refuses data centres.
    func testBulkDownload() {
        app.launch()
        app.buttons["tab-tasks"].tap(); screen("Tasks"); sleep(1); shot("14-tasks")
        app.buttons["bulk"].tap()
        let words = app.textViews["bulk-words"]
        XCTAssertTrue(words.waitForExistence(timeout: 5)); XCTAssertFalse(app.buttons["bulk-start"].isEnabled)
        words.tap(); words.typeText("Adele\nColdplay")
        app.buttons["10"].tap()
        XCTAssertTrue(app.staticTexts["bulk-most"].label.hasPrefix("Up to 20 songs")); shot("15-bulk")
        app.buttons["bulk-start"].tap()
        let stop = app.buttons["bulk-stop"]
        XCTAssertTrue(stop.waitForExistence(timeout: 5)); shot("16-bulk-running")
        stop.tap()
        // Songs that YouTube refused before the tap stay in the list as failed.
        XCTAssertTrue(app.buttons["bulk"].waitForExistence(timeout: 5)); XCTAssertFalse(app.staticTexts["Waiting…"].exists); shot("17-bulk-stopped")
    }

    func testNewScreensInChinese() {
        app.launchArguments = ["-language", "zh"]
        app.launch()
        app.buttons["tab-tasks"].tap(); app.buttons["bulk"].tap(); sleep(1); shot("18-bulk-zh"); app.buttons["取消"].tap()
        app.buttons["tab-library"].tap(); screen("曲库"); sleep(1); shot("19-library-zh")
        app.buttons["play-all"].tap(); stopInTheSecond()
        app.buttons["stats"].tap(); XCTAssertTrue(app.staticTexts["stat-plays"].waitForExistence(timeout: 5)); shot("20-stats-zh"); app.buttons["done"].tap()
        app.buttons["mini"].tap(); app.buttons["equalizer"].tap(); sleep(1); shot("21-equalizer-zh")
    }

    /// Needs the network. YouTube may refuse a data centre, so only the search itself is required.
    func testSearchOnline() throws {
        app.launch()
        let field = app.textFields["query"]
        field.tap(); field.typeText("Adele Hello\n")
        let first = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'song-'")).firstMatch
        try XCTSkipUnless(first.waitForExistence(timeout: 25), "no answer from the search")
        shot("7-results")
        first.tap(); app.buttons["mini"].tap(); sleep(25); shot("8-streaming")
    }
}
