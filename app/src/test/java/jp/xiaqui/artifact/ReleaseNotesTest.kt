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

            1. Z3TCでColor × Boardの通常密度と高密度を試します。少し休止した直後の最初のRollと連続Rollについて、反応、着地、鏡像の目、白黒境界と接地感を旧2.9.9の記録・所感と比べます。Casino × Boardの透過・白い目・鏡像と、Color × Line／Tile／Feltの操作・外観も確認します。
            2. PauseでTimeを∞に設定してプレイへ戻り、条件を反映してからViewを開きます。旧版と同程度のGrid・密度・Zoom・Tilt・Rotate・向きに揃え、FPS・Frame平均／最大・CPU平均／最大を間隔を空けて複数回控えます。静止画面では鏡像の描画経路が従来と同じため、Roll時の差がViewの数値に現れない場合があります。Roll途中を止めたViewの値は補助指標です。入力から表示までの遅延やGPU完了時間を直接は測れません。
            3. Z4 Tabletでも外観と操作を確認します。端末・OS・版・source SHA・設定、確認できれば解像度とEGL構成、計測値とRoll体感を別々に記録します。

            2.9.10の実機検収は未実施です。旧版の比較には記録済みの実測・所感を使います。[2.9.9実測資料](https://github.com/xiaqui/xizen/blob/44daad7a3565f5b1d21c9404442d47e260e864db/docs/DEVICE_RENDER_MEASUREMENTS_2026-12-20_JA.md) · [TASK 26作業記録](docs/WORK_PROGRESS_TASK26.md)
        """.trimIndent()
        val sections = noteSections(ReleaseNoteText(body), "jp.xiaqui.xizen")
        assertTrue(sections.changes.startsWith("Boardの全配色でRollの投影影を省きます。"))
        assertTrue(sections.acceptance.startsWith("1. Z3TCでColor × Boardの通常密度と高密度を試します。少し休止した直後"))
        assertTrue(sections.acceptance.contains("入力から表示までの遅延やGPU完了時間を直接は測れません。"))
        assertTrue(sections.acceptance.contains("3. Z4 Tabletでも外観と操作を確認します。端末・OS・版・source SHA"))
        assertTrue(sections.acceptance.endsWith("[TASK 26作業記録](docs/WORK_PROGRESS_TASK26.md)"))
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
        val misleading = "# お知らせ\n本文です。\n## 社内の実機検収\n- 誤認しない"
        assertEquals(NoteSections("", "", ""), noteSections(ReleaseNoteText(misleading), null))
        val fenced = "# XIZEN 2.9.10\n```\n## Z3TCの実機検収\n- 誤検出\n```"
        assertEquals(NoteSections("", "", ""), noteSections(ReleaseNoteText(fenced), null))
        val longerFence = "# XIZEN 2.9.10\n````\n```\n## Z3TCの実機検収\n- 誤検出\n````"
        assertEquals(NoteSections("", "", ""), noteSections(ReleaseNoteText(longerFence), null))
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

    @Test fun plainAcceptanceHeadingEndsFallbackAndEmptyExplicitChangesWin() {
        val body = "## リリースノート\n# App 1.0\n更新説明\n実機検収：\n起動する"
        assertEquals(NoteSections("更新説明", "起動する", ""), noteSections(ReleaseNoteText(body), null))
        val explicit = body.replace("実機検収：", "## 変更内容\n実機検収：")
        assertEquals(NoteSections("", "起動する", ""), noteSections(ReleaseNoteText(explicit), null))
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
