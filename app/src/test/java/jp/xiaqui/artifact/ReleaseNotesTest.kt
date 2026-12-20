package jp.xiaqui.artifact

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executor

class ReleaseNotesTest {
    @Test fun separatesRecognizedSectionsAndDoesNotChangeTheFullNote() {
        val body = "App heading\r\n## 変更点\r\n- 描画改善\r\n\r\n## 運用\r\n別件\r\n実機検収ポイント：\r\n- 起動する"
        val source = ReleaseNoteText(body)
        assertEquals(NoteSections("- 描画改善", "- 起動する", ""), noteSections(source, null))
        assertEquals(body, source.text)
        val fenced = ReleaseNoteText("```\n## 変更点\n誤検出\n```")
        assertEquals(NoteSections("", "", ""), noteSections(fenced, null))
    }

    @Test fun keepsNestedHeadingsAndStopsAtPeerOrParentHeadings() {
        val body = """
            # AppDate 0.9.22
            ## 変更内容
            ### UI
            - 画面を改善
            #### 詳細
            - 折り畳みを追加
            ## 運用
            - 変更内容に含めない
            ## 実機検収
            ### 更新後
            - 起動する
            # 資料
            - 検収に含めない
        """.trimIndent()
        val sections = noteSections(ReleaseNoteText(body), null)
        assertEquals("UI\n- 画面を改善\n詳細\n- 折り畳みを追加", sections.changes)
        assertEquals("更新後\n- 起動する", sections.acceptance)
    }

    @Test fun xizenReleaseWrapperSeparatesPlainChangesAndDeviceAcceptance() {
        val body = """
            Source: ${"a".repeat(40)}

            Package: jp.xiaqui.xizen
            Version code: 30

            APK SHA-256: ${"b".repeat(64)}

            Reviewed PR: https://github.com/xiaqui/xizen/pull/22

            ## リリースノート

            # XIZEN 2.9.10（versionCode 30）BoardのRoll描画軽量化

            Boardの全配色でRollの投影影を省きます。Color・Dark・Monoの鏡像はRoll中も1パスで描きます。半透明Casinoの深度・色パスは従来どおりです。Tile・FeltではRoll影が出ます。

            ## Xperia Z3 Tablet Compact・Xperia Z4 Tabletの実機検収

            1. Z3TCでColor × Boardの通常密度と高密度を試します。
            2. PauseでTimeを∞に設定してプレイへ戻ります。
            3. Z4 Tabletでも外観と操作を確認します。
        """.trimIndent()
        val sections = noteSections(ReleaseNoteText(body), "jp.xiaqui.xizen")
        assertTrue(sections.changes.startsWith("Boardの全配色でRollの投影影を省きます。"))
        assertEquals("1. Z3TCでColor × Boardの通常密度と高密度を試します。\n" +
            "2. PauseでTimeを∞に設定してプレイへ戻ります。\n" +
            "3. Z4 Tabletでも外観と操作を確認します。", sections.acceptance)
        assertTrue(sections.technical.contains("Reviewed PR:"))
        assertFalse(sections.changes.contains("Source:"))
        assertFalse(sections.changes.contains("実機検収"))
    }

    @Test fun plainReleaseTitleCanSupplyChangesButOrdinaryExternalTextCannot() {
        val release = """
            # XIZEN 2.9.10

            - Rollの描画を改善します。

            ## Z3TCの実機検収ポイント
            - Rollを確認します。
        """.trimIndent()
        assertEquals("- Rollの描画を改善します。",
            noteSections(ReleaseNoteText(release), null).changes)
        assertEquals("- Rollを確認します。",
            noteSections(ReleaseNoteText(release), null).acceptance)

        val ordinary = "# お知らせ\n本文です。\n## 運用\n実機検収は未実施です。"
        assertEquals(NoteSections("", "", ""), noteSections(ReleaseNoteText(ordinary), null))
        val fenced = "# XIZEN 2.9.10\n```\n## Z3TCの実機検収\n- 誤検出\n```"
        assertEquals(NoteSections("", "", ""), noteSections(ReleaseNoteText(fenced), null))
    }

    @Test fun explicitChangesStillWinOverTheReleaseTitleFallback() {
        val body = """
            ## リリースノート
            # App 1.0
            この説明は採用しません。
            ## 変更内容
            - 明示した変更
            ## Tabletの実機検収
            - 起動する
        """.trimIndent()
        assertEquals(NoteSections("- 明示した変更", "- 起動する", ""),
            noteSections(ReleaseNoteText(body), null))
    }

    @Test fun classifiesOnlyTheCompleteDeliveryHeaderForTheSamePackage() {
        val body = "Source: " + "a".repeat(40) + "\n\nPackage: example.app\nVersion code: 4\n\nAPK SHA-256: " + "b".repeat(64)
        assertEquals(NoteSections("", "", body), noteSections(ReleaseNoteText(body), "example.app"))
        assertEquals("", noteSections(ReleaseNoteText(body), "other.app").technical)
        assertEquals("", noteSections(ReleaseNoteText("Source: external\nPackage: example.app"), "example.app").technical)
    }

    @Test fun distinguishesMissingEmptyAndTruncatedApiBodies() {
        assertNull(jsonReleaseNote(JSONObject()))
        assertNull(jsonReleaseNote(JSONObject().put("body", JSONObject.NULL)))
        assertEquals(ReleaseNoteText(""), jsonReleaseNote(JSONObject().put("body", "")))
        val note = requireNotNull(jsonReleaseNote(JSONObject().put("body", "x".repeat(RELEASE_NOTE_LIMIT + 1))))
        assertEquals(RELEASE_NOTE_LIMIT, note.text.length)
        assertTrue(note.truncated)
    }

    @Test fun releaseKeyIsScopedToRepositoryAuthTagAndAsset() {
        val source = DistributionSource("github-key", PROVIDER_GITHUB, "https://github.com", 10, "owner/repo", 100)
        val binding = ReleaseBinding("github-id|10", 11, 12, "release.apk", null)
        val key = releaseNoteKey(source, binding, "v1", "auth-a")
        assertNotEquals(key, releaseNoteKey(source.copy(repository = "owner/other"), binding, "v1", "auth-a"))
        assertNotEquals(key, releaseNoteKey(source, binding, "v1", "auth-b"))
        assertNotEquals(key, releaseNoteKey(source, binding, "v2", "auth-a"))
        assertNotEquals(key, releaseNoteKey(source, binding.copy(assetId = 13), "v1", "auth-a"))
    }

    @Test fun ordinaryRefreshWinsOverAnOutstandingManualNoteRequest() {
        val notes = LatestSingleFlight<String>()
        val tasks = mutableListOf<Runnable>()
        val results = mutableListOf<String>()
        notes.request("same", Executor { tasks.add(it) }, { "old" }, results::add)
        assertTrue(notes.observe("same", results::add))
        notes.remember("same", "fresh")
        assertEquals("fresh", notes.value("same"))
        tasks.single().run()
        assertEquals(listOf("fresh", "fresh"), results)
    }
}
