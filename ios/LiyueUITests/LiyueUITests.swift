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
        sleep(3); shot("3-player")
        XCTAssertNotEqual(app.staticTexts["position"].label, "0:00", "the song must be running")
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
        XCTAssertTrue(app.staticTexts["中文"].waitForExistence(timeout: 5)); shot("5-settings")
        app.staticTexts["中文"].tap(); app.buttons["done"].tap()
        screen("搜索"); shot("6-chinese")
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
