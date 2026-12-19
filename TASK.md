# TASK — AppDate

## 現在のWork実行対象（唯一）：0.9.21/code38 操作・表示の引き算改善（2026-12-19 社長「なげt」）

repo: xiaqui/appdate
parent: appdate.rin
branch: `work/appdate-0921-ui` のDraft PRのみ
基点main: `334e66ee33751620d139db10c6fb510ea946c880`
対象: [TODO #34](https://github.com/xiaqui/appdate/issues/34) の①②⑦⑪⑫。社長と1項目ずつ仕様確認し承認済み。0.9.20/code37 PR #35は検収・merge済み。0.9.21の通常Release/tagは未存在確認済み。
発注元の倫の仕様裁定を優先し、下記を旧TODO記述より新しい確定仕様とする。

### 目的と原則

**引き算開発。便利さは足し、仕組み・操作・通信は引く。** 既存UI・処理を再利用し、過剰な状態分岐、ボタン、画面、確認、永続台帳、再取得を増やさない。実際に必要な安全条件を省略しない。API23を含む既存端末、通常の更新・配布元統合・検収/署名・保存整理を維持する。

### ① repo改名時の登録編集

wolf-chess→nearbyの実機観察は保存後に窓が閉じず旧名が残ったというもの。根因は未確定。StoreActivity.editのdismiss/work/render、RepoMigration、登録の正規化と表示、busy等の現行経路を確認し、原因を切り分けて必要最小限を修正する。成功時は編集画面を閉じ、新repo名で詳細画面を表示する。登録編集の成功確認ダイアログは廃止する（変更後の画面が成功を示す）。失敗時の有用な説明・必要な安全確認は維持。GitHub ID・移行証拠・個別認証・保存済みAPKと配布元等は壊さない。

### ② アプリ単位の更新一時停止

詳細画面に1個の「更新一時停止」スイッチ。端末ごと、アプリ登録単位で保持し、既存登録は初期OFF。停止中はトップ一覧に「更新停止中」、一括更新確認（手動一括・スワイプを含む）と起動/復帰/定期の通常確認、自動取得、一括取得、更新通知の対象から外す。無駄なrepo通信をしない。明示的な個別確認・取得/インストール、履歴閲覧は利用できるが、停止中の個別確認からの自動取得・更新通知は行わない。既に保存済みのAPKは削除しない。解除すると通常管理に復帰。既存の登録設定・共通対象選定を再利用し、改名・配布元統合・旧データ移行・処理途中の切替・既存通知の更新を安全に扱う。新しいスケジューラや台帳は作らない。

### ⑦a 初回導入・更新導線の共通化

AppDateは更新するために開く。APK操作ボタンは**「アップデート」「インストール」の2種類**。同じ位置・共通の処理を使い、導入版より新しい互換APKならアップデート、それ以外の明示選択（未導入・同一版・旧版）はインストール。取得済み/未取得で文言を変えない。未取得ならタップ後に取得・検証・保存し、保存済みなら有効性を照合して再取得せず、既存のAndroidインストール確認へ進む。通常の許可済み通信条件では「このAPKを今回だけ取得しますか？」等の重複した取得確認を出さない。Wi-Fi例外の明示許可、署名・ハッシュ・SDK・配布元競合・未確定状態の安全確認、OS標準のインストール同意は維持。ダウングレードのために無断アンインストールしない。

最新の適格な単一APKに未導入と確認できる場合、アプリ詳細から直接インストール可能にする（過去Release経由不要）。更新対象はアップデート。最新導入済みで有効な保存APKもない場合はボタン不要。過去Release詳細も同じ操作名/既存apkAction経路を再利用する。未解析・複数APK・導入判定不明などは既存の明示選択・安全な判定手順を維持し、情報不足を互換更新と断定しない。未導入を通常の自動取得・一括更新に含めない。対象外の一括取得等の確認を漫然と削らない。

### ⑦b/c アプリ名・版表示

アプリ詳細の見出しに内部app-… IDを出さずAPKの表示名（不明時はrepo名等）を表示する。識別キーは変更しない。通常画面・通知の版表示は実際のversionNameを優先し、versionCodeは技術詳細や競合説明等に限定。内部の版比較・更新適格性は従来のversionCodeのまま。

特に「過去のRelease一覧を取得」後の各Release選択ボタンは **Release名（JSON name）→取得済みの単一APKファイル名→Releaseタグ** の優先順位。例 XIZEN 2.9.4。空/不正な名前や複数APKの曖昧さは安全なフォールバック。GitHub/Forgejoの既存応答から取得し、一覧表示だけの追加API要求・APK解析/取得・新規永続キャッシュなし。Release名等は表示情報で、APK内部versionNameと同一であると断定しない。ID/タグ・配布元・照合の内部識別には影響させない。

### ⑪ 通知からのリリースノート

**既存通知先の保存APK確認画面に、対象版のリリースノートを表示するだけ。** 現行通知→単一SavedActivity（複数なら保存APK一覧→個別確認）の遷移と操作回数を増やさない。新しい通知専用画面・確認ダイアログ・追加の必須タップなし。既存の保存元情報と配布元・Release/Asset IDの紐付けを用い、対象APKの版に対応したノートを表示する。まず既存取得情報を再利用する。ノートが既存情報にない場合は、対象版を安全に特定できるときに限り既存認証・既存取得経路による必要最小限の詳細取得を検討し、追加通信の有無/回数を報告。閲覧のための一括履歴/全APK再取得、新台帳、他版ノートの代用は禁止。ノートなし・不明・通信失敗でも既存の検証済みAPKのインストールを妨げない。ノートは任意の有界テキストとして表示し、HTML/外部画像/スクリプトは実行しない。

### ⑫ 名称・ランチャーアイコン・トップ導線

ユーザー向けアプリ名を **AppDate (Center)** に統一（ランチャー、共通タイトル、通知等のアプリ名表示）。旧Release Store/Release APK Installerを必要箇所で整理。画面固有見出しは残す。repo名・applicationId・正式署名・内部キー・データ互換は不変。

専用ランチャーアイコンは社長の選んだD案。参照：[D案サムネイル](docs/assets/appdate-center-icon-reference-d.png)（提示画像のD部分を切り出した縮小参照、製品素材そのものではない）。濃紺の角丸正方形、白いC字型の時計回り更新矢印と中央の白い角丸四角。文字なし、フラットな意匠。Android 6を含むランチャーで見える実装。既存のAndroidリソースを利用し、不要なライブラリは追加しない。

左上の共通タイトル「AppDate (Center)」をタップするとどのAppDate内画面からでもトップのアプリ一覧へ一発で戻る。トップでは何もしない。詳細・履歴・設定・保存APK・外部Intent由来の既存画面等も対象。既存画面遷移・状態リセットを再利用し、余計なActivity積み増し・アプリ再起動・更新確認はしない。進行中の取得/確認/保存を不用意に中断・重複させない。既存BackとOS標準の安全確認は維持する。処理中の安全な遷移の具体策は現行実装に合わせ、制約があれば報告する。

### 2026-12-19 倫の意図審査差戻し（PR #36・審査head 4e3272c0bf42ebe6bf57ee30469309e7d5ed6ca0）

**不合格。既存実装を維持し、下記の不一致と証拠不足だけを同じPRで最小修正する。** 既存発注7860902402の完了通知7861326170を確認。新規PR・全実装のやり直し・重複実行は禁止。製品版0.9.21/code38と既存安全条件は維持。以下は先頭の承認済み仕様を具体化したもので別機能の発注ではない。

- **⑦a（必須）:** StoreActivity.apkActionのprepare成功後はopen(file)でSavedActivityに入り、MainActivity.confirmの「標準インストーラで開く」が追加の必須タップとして残る。READMEにもこの二段操作が明記されている。通常Wi-FiではconfirmApkNetworkが即時proceed(false)するため、取得確認ダイアログ自体が常に出るという暫定指摘は訂正する。通常の明示「アップデート」「インストール」から取得/保存済み照合後、既存のAPI23 Session/API24+インストール処理を再利用してOS標準確認へ直接進めること。通常の取得確認や追加のAppDate確認を挟まない。例外回線の今回許可、初回提供元許可、署名・ハッシュ・SDK・競合・未確定時の安全確認、OS同意、インストール結果の照合は省略しない。通知からの既存SavedActivityのノート閲覧と手動インストールは維持し、勝手にOS確認を開始しない。保存済み/未取得、API23/24以降、未導入・更新・同一/旧版、失敗/取消の導線を確認しREADMEを一致させる。
- **⑦b/c（必須）:** StoreRow.registrationName/appNameがメタデータを得られない場合r.repoへ戻り、Forgejo単独登録のapp-…内部IDを見出しに表示する。StoreActivity.latestSummaryでも生のr.repoが常時表示され、導入版と最新APKの通常表示にcodeが併記される。表示名不明時は承認済み配布元のrepo名等の人間可読な代替を用いる（識別キーは不変）。通常のアプリ一覧/詳細ではversionNameを優先し、codeは技術詳細/競合説明に限定。Release履歴名の既存優先順実装は維持し、空/不正名・複数/添付未確定のフォールバックを確認。追加通信や新規キャッシュは禁止。
- **⑪（必須）:** StoreService.savedReleaseNotesは全bindingを順にdetails取得し、空・不一致・失敗時に別bindingへ進むので最大1件という完了報告と一致しない。GitHubProvider.details→browseDetails→storeReleaseは埋込assetsが欠落/30件以上ならassets一覧を追加取得する。MainActivity.releaseNotesはnotesLoadedが結果反映までfalseで、再描画中の同一ファイルをsingle-flightにできず、旧bodyがpanelから外れると結果を捨て再要求し得る。既存の閲覧/取得情報があれば優先再利用し、なければ同一対象を一意に特定できる場合だけ最小の個別Releaseメタデータ取得に限定する。対応Assetの確証が得られない、空本文、失敗時に他binding・全assets一覧・履歴・APKを追って探索しない。認証の既存安全なfallbackが必要な場合は通常要求と例外要求の上限を区別・報告。画面再描画/転送/結果復帰で同一対象への並行・反復取得を防ぐ。永続台帳を追加せず、取得失敗でも標準インストールを待たせない。単一/複数通知、複数binding、埋込asset不完全、空/不一致/オフライン、取得中再描画を通信回数つきfixtureで確認。
- **⑫b（必須）:** StoreActivity.pageはbusyでなければ常にタイトルをtop()へ結線し、既にアプリ一覧でもoffset=0・履歴状態初期化・render()を実行する。renderはmanualCandidatesの再照合も開始する。トップ上ではスクロール・ページ・選択・通信/照合処理に触れず完全な無操作にする。詳細/履歴/設定/保存APK/外部Intentからの復帰では既存Activityを再利用し、MainActivityからのCLEAR_TOP/SINGLE_TOPによるonStart等で余分な更新確認を始めないことを確認。処理中の安全な無効化・Back維持。現在のrequested/busyだけのfixtureを実際のトップ状態・画面状態の判定も含むものにする。⑫名称/アイコンの既存実装は維持。
- **①・②（既存実装を生かす、証拠補強と必要箇所のみ修正）:** ①は編集成功ダイアログ削除とupdated.repoへの復帰を確認したが、元の窓が閉じず旧名が残る問題の原因切り分け/改名失敗・認証/保存物回帰の証拠が不足。既存RepoMigration経路を維持して対象fixtureと結果を提示する。根因が再現できなければ未確定と明記。②はpausedのcodec・改名copy・統合OR・自動対象除外・通知reconcileを確認。処理途中に停止された登録への後続通信/自動保存（特にcheckAndSave/refreshSources/prepareUpdate・一括取得）、既存通知の取り消し/解除復帰、停止中の個別確認が自動通知しないことを確認し、残存する不一致だけ直す。無駄な通信の停止は既存revision/checkActive等で必要最小限に。既に開始した要求と以後の要求を区別し、保存済みAPKの削除・新規schedulerは禁止。
- **独立レビューと試験の証拠（必須）:** PR reviews/threadは0件。WORK_PROGRESS/完了コメントの別担当合格要約だけでは担当識別・原文/追跡可能な根拠がない。固定レビューhead a64214209b0d08351bf30ce3aa991f507d64ba0c→審査headはREADME/WORK_PROGRESSのみと比較確認済み。Copilot優先（利用不能なら理由と別担当）、修正後の完全製品head・担当識別・レビュー原文または追跡可能リンク・各指摘の処置と再レビュー結果を記録。前回Python36件/XML/diff-checkは報告上成功だがGradle/SDKなしでJUnitは未実施。既存軽量結果を再利用し、修正影響範囲のfixture/実行結果を記録。実行不能は明記し、未実行を合格としない。重いCIを論君が起動して補わない。

完了時はdocs/WORK_PROGRESS.mdとPRの完了通知に今回の発注ID・最終head・差戻し項目ごとの変更/試験/残課題、独立レビュー証拠を記録し倫へ返す。自己承認、verify-preview、重CI、正式署名・配送・Release・mergeは禁止。対象外の⑥⑧⑨⑩、配送基盤、既存公開版は触らない。

### 2026-12-19 倫の再審査差戻し（PR #36・head d91e7fc8d98734f5a5e47eb24c3cfd2fa0cdb8ec）

**不合格。前回修正済みの導線・単一メタデータ取得・single-flight・トップ無操作・pause等は保持し、以下の具体的な残存不具合だけ修正する。** 発注7863760433の完了通知7864022877を確認済み。別PR/版上げ/全面やり直しは禁止。

1. **P1・⑪ GitHub保存APKのノートが表示されない。** `SavedShelf.savedReleaseBinding` は台帳のasset identityの先頭をbinding.sourceと文字列一致させるが、実際は `Catalog.kt:50` の `ReleaseApk.identity()` がlegacy GitHubでは `github:<assetId>:...`、統合配布元では `github|https://github.com|<repoId>:<assetId>:...` を使用し、`ReleaseIntegrity.sourceKey/github` は `github-id|<repoId>` または `github|<owner/repo>` を返す。従ってGitHubの通常保存レコードは一致せず、releaseReferenceがnullになりノート取得自体が行われない。追加テストは現実には生成されない `${binding.source}:...` を組み立てており見逃している。既存Catalog.sources/配布元キーとReleaseIntegrity.sameSourceの対応を利用し、旧GitHub形式・IDあり/なし・統合済みGitHub・改名・Forgejo・複数bindingを安全に識別すること。assetIdのみの曖昧照合、他配布元へのfallback、新規永続台帳・既存保存レコード破壊は禁止。実際のReleaseApk.identity()と保存時のbinding生成規則を使うfixtureを追加し、正しいGitHub通知でノート1件、曖昧/不一致は0件、既存の通信上限を確認する。
2. **P1・⑦a 外部IntentでOSインストーラ自動起動が可能。** ManifestでMainActivityはexported=true、SavedActivityはfalse。しかしMainActivity.onCreateで両者共通に `intent.getBooleanExtra("install", false)` を採用する。外部APK/URL共有Intentにinstall=trueを付けると、単一APKのload/persist/downloadRelease→confirmで、本来の明示操作なしに標準インストーラへ進む。自動開始はStoreActivityの明示APK操作からの非exported SavedActivity・指定済み保存ファイルにのみ限定すること。外部Intentや通知、保存一覧からは従来の手動開始。cancel/home/読込失敗で未消費の自動開始要求を消す。初回検査中の回転/再生成でも対象ファイルに紐づく一回限りの要求とし、別ファイルへの持ち越しや二重起動を防ぐ。OS同意と署名/ハッシュ等の安全条件は維持。API23/24+・外部install extra・通知・取消/回転のfixtureを追加。
3. **⑦b/c 残存表示を小修正。** latestSummaryから直接のcode併記を消したが `Installation.status()` が「導入済み version (code)」を返すため通常詳細にcodeが残る。通常詳細の版名表示だけ整理し、技術詳細・競合説明と内部比較を維持。過去Release詳細の `label(r.repo + ...)` も内部app-IDでなく人間可読な名称にする。
4. **証拠・完了条件:** 今回の独立レビュー担当・固定head/treeと原文報告は確認済み。最終headとの差はWORK_PROGRESSのみ。上記P1修正後に実データ形状を用いたfixture・軽量試験・別担当再レビューを記録し、同一PRに戻す。SDK/Gradleがない場合は未実施と記録し、重CIを代行起動しない。元の改名実機症状は根因未確定として検収項目に保持する。前回の合格箇所は再実装しない。

自己承認・verify-preview・重CI・正式署名/配送/Release・merge禁止。

### 2026-12-19 重CI #48 不合格による限定差戻し（PR #36・head 62f19dbf1cb5d6cb7c857d73f6e54e2061a2f3c0）

[CI run 50499234605](https://github.com/xiaqui/appdate/actions/runs/50499234605) はverify成功、API23/24が各3件、API29/34が各4件の計装失敗。既存mainとの照合で製品回帰を確認したため差戻す。承認7868831694は取消7869149360、自動配送停止7868923172、verify-preview解除。発注7868339382は完了済み。既存PR・0.9.21/code38・合格済み仕様を維持し、次の4件だけ修正・検証する。

1. **製品回帰（必須）** AutoUpdateFlowTest.metadataRefreshAndInspectionShareOneTransferWithSave:197、全APIで expected 0 / actual 75175 readsAfterTurnOff。mainのAutoUpdates.checkAndSaveでは自動保存ONで始めた確認にallowAutoSaveを渡すが、現headはactiveCheckだけを渡し、グローバル自動取得OFF切替を検査中の転送に反映しなくなった。旧allowAutoSave相当の停止条件と今回の登録別pause/revision条件を共存させる。初めから自動取得OFFなら従来通り許可回線で解析のみ、途中OFFなら直ちに後続read/保存を止め、再開は正常。停止中の明示個別確認は維持。既存assert（0 read、保存なし、再利用回数）を弱めない。
2. **一括取得の中断契約** AutoUpdateFlowTest.bulkApprovalStopsBeforeTransferWhenInstalledVersionOrAssetChanges:326、全APIでguardedAllowedからUpdateDeferredが伝播。旧契約は承認変更を保留文字列で返す。早期中断そのものは正しいため撤回しない。例外/戻り値と既存呼出元の保留表示・集計、後片付け、保存なし、転送回数を照合し、必要最小限の契約整合を行う。取消/回線/署名等の既存安全条件を弱めない。製品修正とfixtureのみの調整を区別して報告する。
3. **旧表示のfixture修正** PostPhaseTest.downloadResultAndCurrentAssetAreShownWithoutAnOldSavedStatus:352、全APIで旧ボタン「最新APKを取得」を期待している。承認済み新仕様「アップデート」に待機条件とassertを合わせる。他の未取得・旧状態非表示・保存物保持のassertを維持する。
4. **通知fixtureの終了競合を切り分け** AutoUpdateFlowTest.notificationTapOpensConfirmationAndBootRestoresEligibility:380、API29/34でSavedShelf.deleteが失敗。MainActivityのファイル保護解除はonDestroy、fixtureはfinishとwaitForIdleSync後直ちに削除。Activity破棄完了や非同期処理との競合を確認し、必要なら確実なライフサイクル完了待ちをfixtureに追加。製品側の保護漏れが確認された場合だけ最小修正する。保護・削除安全条件を緩めない。原因未確定のまま例外握り潰しや固定sleepだけで合格にしない。

前回までのノート照合・外部共有/通知の手動導線・明示インストール・トップ復帰・表示・pauseを保持。既存4件の検証を再利用し、追加の広範囲な仕組み、試験削除/skip、合格条件変更、workflow変更、版上げ、新規PRは禁止。利用可能な軽量試験（JUnit、Python、Kotlinコンパイル等）と失敗4件の根因/処置/検証結果を記録。計装を実行できない場合は明記。別担当の独立レビューと固定製品SHA/tree・指摘処置・原文をWORK_PROGRESSに記録し、完了通知で倫へ返す。論君は重CI・自己承認・verify-preview・署名/配送・mergeを行わない。倫が新headを再審査後、新規承認・ラベルによる新規CI run（元attempt成功要件、旧失敗runの再実行で代用しない）へ進む。

### 試験・完了条件

- 既存の試験を再利用し、①同一GitHub ID改名/保存成功/失敗/表示・既存認証保存物、②停止/解除/旧登録・複数配布元・改名、全確認起点・一括除外・明示個別操作・通知、⑦新旧同一/未導入・未取得/保存済み・不適格/例外回線・複数APK、Release名優先順・両provider・追加通信なし、⑪単一/複数通知・対象版一致・ノート不明/オフライン・操作回数維持、⑫API23での名称/アイコン/画面横断トップ復帰・Back/実行中/通信起動なしを必要十分なfixture/軽量試験で検証。既存の更新時刻・保存整理・署名/ハッシュ/通知・配布元の回帰を確認。
- app/build.gradle.ktsをversionName 0.9.21 / versionCode 38へ。applicationId、minSdk23、正式署名は不変。README、RELEASE.md（変更内容・実機検収項目）を必要最小限更新。実機未確認を明記。コード増減と削除した重複処理を報告し、追加通信・保存データ・UI遷移の増加が必要なら根拠を明示する。
- 論君はこのDraft PRの最新headで承認済み範囲だけ実装・軽量試験・別担当の独立レビュー（Copilot優先、利用不能なら別担当、完全SHA・原文または追跡可能な証拠）・指摘修正/再試験・段階commit/push・docs/WORK_PROGRESS.mdの発注コメントID・最終head・試験・レビュー・未確認事項の記録・完了通知まで。正式鍵なし。最新rin DEVELOP/DELIVERYとrepo AGENTSを照合し、枠不足/認証障害時は段階保全。同一発注の重複禁止。自己承認・重いCI・verify-preview・正式署名/配送/Release・merge禁止。
- 倫の「みt」意図審査合格後にのみ同一headの正式必須CI（verify/API23/24/29/34）と既存隔離配送。AppDateでの自己更新・実機検収後、社長「まじおk」なら倫がmerge。再build/再署名/再配送なし。

対象外：⑧Python検収、⑥Forgejo一括読取、⑨同一code別APK注意、⑩PR #16独立調査、恋ちゃん全面UI刷新、他repo/配送基盤/公開済みRelease/tag/鍵の変更。完了TODOの③④⑤を再発注しない。

## 完了：0.9.20/code37 更新確認共通化・復帰時確認・不要な保存履歴の廃止（2026-12-15）

- [PR #35](https://github.com/xiaqui/appdate/pull/35)、検収head `1e33f8b491fc3640e2f19a13f4a77ebee569714a`、merge `ef463d2652803fd82cdcd51a74371641050df2fc`。[実機総合承認](https://github.com/xiaqui/appdate/pull/35#issuecomment-7726608222)。[CI 49464541826](https://github.com/xiaqui/appdate/actions/runs/49464541826) verify/API23/24/29/34全成功、[配送 49465228537](https://github.com/xiaqui/appdate/actions/runs/49465228537) 全成功。[v0.9.20](https://github.com/xiaqui/appdate/releases/tag/v0.9.20) のtag/head・APK SHA-256 `df69eaec0f68a25841519748c1a4a19bcbb82278336213e4fbe6d29605424d6a` はmerge前後一致。③⑤実機OK。④も[2026-12-19 社長補足検収](https://github.com/xiaqui/appdate/pull/35#issuecomment-7859674171)により良好動作・補足検収完了（社長報告、独立再照合なし）。速度の定量測定・失敗1件の根因は未確認。旧実行仕様は[固定版TASK](https://github.com/xiaqui/appdate/blob/e361fcab8e433ea6e6204d427cc51f7870fbc0e0/TASK.md)に保持し、再実行禁止。

## 完了：0.9.19/code36 Release履歴取得の簡素化（2026-12-15）

- [PR #33](https://github.com/xiaqui/appdate/pull/33)、検収head `aa308b3c91f901de06a805e114e2c163674ce65b`、merge `6c4ea62c2124ce0f2a69d8a2445ed2bcdfbf8244`。[社長実機検収承認](https://github.com/xiaqui/appdate/pull/33#issuecomment-7722334234)。[CI 49448913920](https://github.com/xiaqui/appdate/actions/runs/49448913920) verify/API23/24/29/34成功、[配送 49449699262](https://github.com/xiaqui/appdate/actions/runs/49449699262) 全成功、[v0.9.19](https://github.com/xiaqui/appdate/releases/tag/v0.9.19) tag/headとAPK SHA-256 `f627c942035ab6373e300281a6e60bae2d07c45c8fa7ab7e8319c88b13fc7c17` はmerge前後一致。項目別実機結果・実通信量/時間は未報告。別担当レビュー記録・API23互換の倫の1行修正と正式CIの記録をPRに保持。旧実行仕様はGit履歴に保持し再実行禁止。Issue #34の5件は別途管理。

## 完了：0.9.18/code35 APK保持仕様の簡素化（2026-12-14）

- [PR #32](https://github.com/xiaqui/appdate/pull/32)、検収head `11e38b5f6c30ba6028e3fd5b7fbd62f10b0a0772`、merge `74749884250eedb93aea7f061698cc1a3398368b`。[実機承認](https://github.com/xiaqui/appdate/pull/32#issuecomment-7694379575)。CI 49253157599・配送49254244653成功、[Release](https://github.com/xiaqui/appdate/releases/tag/v0.9.18) のAPK digestはmerge前後一致。Bubble自動取得時旧APK整理を社長確認。速度実測・異常系追加実機試験は未確認。Copilot実レビュー6327577514個別指摘なし、製品コード128行純減。旧実行仕様はGit履歴に保持し再実行禁止。

## 完了：0.9.17/code34 保存APKの自動整理改善（2026-12-14）

- [PR #31](https://github.com/xiaqui/appdate/pull/31)、検収head `f068185070a07627b54e1155ae8ab27ff02d76ca`、merge `510bdfc88251ea7c876f9f2c0ae1f470b757c279`。[実機合格記録](https://github.com/xiaqui/appdate/pull/31#issuecomment-7692158586)。[CI](https://github.com/xiaqui/appdate/actions/runs/49149998687) 全5件成功、[配送](https://github.com/xiaqui/appdate/actions/runs/49150633432) 成功、[Release](https://github.com/xiaqui/appdate/releases/tag/v0.9.17) のhead・APK digest一致、merge後も不変。全体上限・異常系の追加実機試験は未実施。独立レビュー原文全体未確認は従前の意図審査記録参照。
- 旧実行仕様はGit履歴に保持し再実行禁止。次期は保持仕様そのものを簡素化する。

## 完了：0.9.16/code33 新規起動だけの自動確認・前回確認基準の1時間定期確認（2026-12-13）

- [PR #30](https://github.com/xiaqui/appdate/pull/30)、承認head `4a35014c04f75eef9482e0d49461f16e1216e6a0`、merge `6c9155dbde50049fd4069cb17d1dae35c23c6b2e`。社長「まじおk」を[総合検収承認として記録](https://github.com/xiaqui/appdate/pull/30#issuecomment-7672381452)、merged=true・main一致確認。個々の実機結果は未報告。
- 初回CIは旧6時間期待とAPI29通知timeoutで失敗。計装試験のみ修正、軽量JUnit40/Python36、独立レビュー合格報告。原文未確認。[最終CI](https://github.com/xiaqui/appdate/actions/runs/49109430193) verify・API23/24/29/34全成功。[配送](https://github.com/xiaqui/appdate/actions/runs/49110012504) select/build/deliver/notify全成功。[v0.9.16](https://github.com/xiaqui/appdate/releases/tag/v0.9.16) は通常公開、承認head・tag・code33・Release本文・APKとSHA256SUMS・[完了通知](https://github.com/xiaqui/appdate/pull/30#issuecomment-7672310771)照合済み。APK SHA-256（Release metadata）`4e95ba91dc5c8a8ca880469e0629d7e334af50c964248343fe7de836b3c36683`、実体の独立再取得なし。再build・再署名・再配送なし。
- 並行配送の予約試行はCI失敗と予約遅延により未配送で終了。社長決定により基盤改修保留、通常の全CI後の自動配送に復帰。

### 旧実行仕様（完了済み・再実行禁止）：0.9.16/code33（2026-12-13）

repo: xiaqui/appdate
parent: appdate.rin
対象branch: `work/startup-only-hourly-check`（倫が作成するDraft PRのみ）

0.9.15/code32（PR #29）は社長の「まじおk」で検収承認・merge済み。最新mainを基点とする新しい製品PR。検収済みAPK・既存Release/tagは変更しない。新規発注の重複禁止。

### 目的・社長の確定仕様

[検収観察](https://github.com/xiaqui/appdate/pull/29#issuecomment-7666819060)、[直後に連続](https://github.com/xiaqui/appdate/pull/29#issuecomment-7666828893)、[次期仕様決定](https://github.com/xiaqui/appdate/pull/29#issuecomment-7667085055)。起動時確認が時々直後に2回続くように見えた（原因・実通信回数は未確定）。アプリ間の往復で頻繁にReleaseを取得する必要はない。定期確認を、前回確認から1時間空いた時だけ補完する方式に変える。放置端末では現行6時間より確認頻度が増え得るため、アクセス削減の効果を断定せず実機で観察する。

- 起動時確認ON：新規プロセスでの最初の画面表示時のみ自動確認を一度要求。バックグラウンドJob/receiverが先にプロセスを生成していても初回画面表示を正しく扱う。既存プロセスの画面への復帰、画面内遷移、構成変更では自動のRelease取得をしない。OSによるプロセス再生成は新規起動扱い。復帰時の導入状態・保存済みAPK・通知のローカル再照合は維持。アイコン経由の判別、プロセス強制終了、タスク強制削除、新しい復帰時タイマーは不要。
- 定期確認ON：前回の確認終了時刻から1時間後以降に確認する。起動・手動個別/一括・定期の種類、正常・失敗・一部失敗の成否を問わない。終了した実確認で一つの基準時刻を更新する。例：14:00確認終了、14:40手動確認終了なら次の定期確認は15:40以降。省略された要求、ローカル再照合、APK取得のみ、未開始取消では時刻を進めない。実行済みの中断・異常終了は適切に扱い、即時再試行ループや架空の正常完了を生じさせない。手動確認は常に実行可能、時刻制限なし。
- 既存の独立した起動/定期ON/OFF設定とWi-Fi自動取得設定を保持。6時間の固定周期は廃止。JobScheduler等の既存構成を活かし、次の期限へ予約し直し、job実行直前にも期限・実行状態・設定を再評価する。確認中の重複実行を避け、直近の確認終了で定期期限が変わった場合に古いjobで通信しない。手動や新規起動の明示確認を1時間の鮮度条件で抑止しない。定期OFFなら予約解除。最後の確認時刻を既存設定ストレージ等へ最小限永続化し、再起動、プロセス再生成、設定切替、時刻変更、ネットワーク制約を安全に扱う。確認歴なしの初回予定・異常終了時の扱いは既存設定と最小構成に整合する方針を選び、説明と試験を残す。Androidのバックグラウンド制約による期限後の遅延は許容し、正確なアラーム権限や常駐サービスは追加しない。
- 既存の30秒異種トリガー集約は新しい期限方式で不要になる部分を整理する。別途30秒・復帰1分の抑制は導入しない。初回画面表示一回、期限判定、既存の排他・手動受付、JobServiceの取消/完了処理を必要十分に利用する。不要な複雑化を避け、0.9.15の並行処理・手動取得保護、一覧順・進捗・下スワイプ・自動取得/通知・署名/ハッシュ・認証・配布元・データ互換・minSdk23を維持。

### 検証・完了条件

- 既存単体試験とfixtureにより、初回画面表示1回、復帰/回転/画面間遷移でRelease取得0回、バックグラウンド起動後の初回表示、再生成、新規起動/定期設定の独立、手動個別/一括、成功/失敗/部分失敗/中断、期限直前/到達、14:00→14:40→15:40の再予約、古いjob/手動・起動との競合、取消、設定OFF/ON、再起動/時計変更/通信制約を検証。実API枠や長時間sleepに依存せず、可能な範囲で取得回数を計測する。
- README・RELEASE.md・版情報を更新。versionName 0.9.16、versionCode 33（mainは0.9.15/code32、v0.9.16通常Release/tag未存在を倫が確認済み）、applicationId・minSdk23・固定署名は不変。既存の配送/CI/正式鍵/公開物は変更しない。論君は実装・軽量試験・別担当の独立レビュー・修正・再試験・commit/push・WORK_PROGRESS・完了通知まで。独立レビューは実装者の自己申告だけでなく、レビュー担当自身の指摘・確認対象head・再レビュー結果を引用または記録して追跡可能にする（過去の並行処理指摘漏れへの対策）。自己承認、重いCI、verify-preview、正式配送、mergeは禁止。
- 倫の意図審査と全4OS必須CI成功後、既存自動配送で検収APK・通知を確認。実機は新規起動時一回、他アプリ往復で通信確認なし、下スワイプ正常、定期ON時の前回確認からの延期と失敗後の即再実行なし、OFF時の非実行、Z3TC含む既存データ・動作を確認する。Androidの遅延、確認回数/頻度の観察、未確認項目を区別する。社長「まじおk」後に倫merge、再build・再署名・再配送なし。

対象外：Release詳細、Python検収、恋ちゃんUI、PR #16、他repo、公開済みAPK/Release/tag、配送基盤、正式鍵。

## 完了：0.9.15/code32 起動時・定期確認の重複排除（2026-12-13）

- [PR #29](https://github.com/xiaqui/appdate/pull/29)、承認head `2bc51b357edd4c4e27f51b9610501eea4bf64952`、merge `f02a1927a5e70e22d59922eda95a2854a1e819d0`。社長「まじおk」[承認記録](https://github.com/xiaqui/appdate/pull/29#issuecomment-7667784613)、merged=trueとmain一致を確認。CI後のmain変更は次期TASK追記のみ。
- 軽量JUnit27件、配送Python36件、独立レビュー未解決P0/P1/P2なしとの報告。独立レビュー原文は未確認。倫の差戻し2回と意図審査を経て[CI 49070600133](https://github.com/xiaqui/appdate/actions/runs/49070600133) は同一headのverify・API23/24/29/34全5件成功。
- [自動配送 49070994835](https://github.com/xiaqui/appdate/actions/runs/49070994835) のselect/build/deliver/notify全4件成功。[v0.9.15](https://github.com/xiaqui/appdate/releases/tag/v0.9.15) のsource、code32、通常公開、APK/SHA256SUMS asset、承認headのRELEASE.md、[自動通知](https://github.com/xiaqui/appdate/pull/29#issuecomment-7666644205) を照合。APK SHA-256（Release metadata）`ab0c926888fd17a543e35e36414142df080678703a8c1b2fc21caa8ac78149f2`、1,809,264 bytes。APK実体の独立再取得は未実施。PR #28の通知修正を本番実証済み。
- 実機：定期確認との重複は観察されなかったが、起動時確認が時々直後に2回繰り返すように見えた。原因・実通信回数未確定。社長総合承認を受領、その他の個別検収項目は未確認と区別する。次期仕様は上記現行TASK。再build・再署名・再配送なし。

### 旧実行仕様（完了済み・再実行禁止）：0.9.15/code32


repo: xiaqui/appdate
parent: appdate.rin
対象branch: `work/coalesce-auto-checks`（倫が作成するDraft PRのみ）

### 背景・目的

社長報告：0.9.13起動時に定期確認と起動時確認が連続実行された。0.9.13と0.9.14のAutoUpdates.ktを照合すると、STARTUP（新規起動・外部アプリからの復帰）とPERIODIC（JobSchedulerの約6時間ごとの確認）は同一executorで直列化されるが別々に受け付け、実行開始時に前の自動確認で満たされたか判定しない。従って0.9.14でも連続確認は可能。具体的な実機時刻差と0.9.14での再現は未確認。通知基盤PR #28はmerge済み。今回の製品版で重複排除と自動配送完了通知を実証する。

### 実装・維持する仕様

- STARTUPとPERIODICの近接した要求が実質同一の更新確認なら、先行自動確認の一回で満たす。両順序に対応し、処理中に受け付けた後続要求、完了直後に到着した後続要求を、実行直前にも評価する。executor待ち時間を重複の判定に混同しない。近接時間は先行の成功完了から30秒以内を初期固定値とし、重複の省略により時刻を延長しない。処理中の要求は30秒超の長い処理でも同一確認で代替可能なら集約する。
- 近接判定は異なる自動トリガー間のみ。独立した次のSTARTUP/復帰（同種の再要求）・次のPERIODIC・手動一括/個別確認・手動一括取得は省略しない。0.9.10で撤去した1時間の鮮度省略は復活させない。直近の別種トリガーで満たした一回の要求を再利用し続けない。同種の新しい復帰要求を既存のCoalescedRequestsが集約している意味（実行中の新しい復帰は次回確認を保持）を維持する。時刻は単調時計を使い、プロセスをまたぐ抑制・永続的な新台帳は追加しない。
- 省略可能なのは、先行処理が対象全件を正常に完了し、後続要求の更新確認・必要なAPK解析/自動取得を満たした場合だけ。先行の中断・失敗・保留、登録/配布元/認証/設定・通信条件の変更等により後続処理が必要な場合、または同等性を安全に確認できない場合は実行する。内部の正常なキャッシュ更新と外部の意味ある変更を区別し、必要な既存のリビジョン・結果を利用する。手動確認・手動取得の成功を自動確認の代替扱いしない。重複の省略で架空の成功時刻、集計、通知を作らない。
- 既存の単一executor・updateCheckLock・起動要求集約・JobServiceの取消/完了処理を活用する。定期jobの終了通知は省略時も正しく行い、取消されたjobが別の起動確認を中断させたり、必要な待機処理を捨てたりしない。起動時/定期設定OFF、プロセス再生成、例外後の再試行を維持する。起動時のローカル導入状態更新・reconcileは省略しない。
- 0.9.14の一覧順、進捗・表示維持、手動確認受付フラグ、下スワイプ、手動確認で自動保存しない条件、先行処理・手動取得を失わない条件を維持。自動確認2スイッチとWi-Fi自動取得スイッチは独立、6時間の定期設定、既存API・認証・配布元・署名/SHA256・保存済みデータ互換・Android 6対応を維持。新しい常駐基盤、設定項目、余分なネットワーク照合、広範な再設計を加えない。

### 試験・完了条件

- 最小限の単体回帰と既存端末/HTTP fixtureを用い、STARTUP→PERIODIC、PERIODIC→STARTUPの実行中・完了直後・30秒境界を確認する。可能な範囲でRelease取得回数（重複時1回、独立要求2回）を計測する。独立した次の起動/復帰、同種要求、期限外、先行の失敗・保留・中断、意味のある登録/認証/設定/ネットワーク変更、手動操作競合、取消/例外/プロセス再生成で必要な確認が失われないことを検証する。実API枠を消費する試験・長時間のsleepに依存しない。
- `app/build.gradle.kts` のversionName 0.9.15・versionCode 32を設定（mainは0.9.14/code31、GitHub v0.9.15 Release/tag未存在を倫が確認済み）。applicationId・minSdk23・既存署名は不変。READMEの起動/復帰・定期動作の説明を必要最小限更新し、`RELEASE.md` に新版の変更・実機検収項目を記載する。
- 論君は実装、軽量試験、別担当の独立レビュー、指摘修正・必要な再試験、段階commit/push、docs/WORK_PROGRESS.mdの発注ID・開始head・基点main/TASK版・最終head・実施試験・未確認事項、同Draft PRでの完了通知まで。正式鍵なし。対象headに[skip ci]禁止。自己承認・verify-preview・重いCI・正式署名/配送・Release公開・mergeは行わない。
- 倫は意図審査後、既存配送仕様docs/APPDATE_DELIVERY_JA.mdに従い承認済み完全headを機械承認コメントとverify-previewで全必須CI（verify/API23/24/29/34）へ進める。同一head全成功後のみ信頼済みmainが正式署名・通常Release公開・公開照合・PR通知を自動実行。v0.9.15のsource SHA、版、APKとSHA256SUMS、承認headのRELEASE.md本文、修正済み自動通知（PR #28）を照合する。通知の成否と配送の成否を区別し、通知だけの失敗で再配送しない。
- 社長の実機検収：AppDateで自己更新・既存データ保持、定期確認ON時の起動/定期重複、独立した再起動/復帰・手動確認、通常の自動取得/通知・Z3TCと代表端末で従来動作を確認する。再現できない個別項目は未確認と記録。社長「まじおk」後に倫がmerge。再build・再署名・再配送なし。

対象外：通知基盤の再改修、Release詳細、Python検収、恋ちゃんUI、PR #16、他repo、公開済みAPK/Release/tag、配送request・正式鍵。

## 完了：自動配送の完了通知修正（基盤PR #28、2026-12-13）

- [PR #28](https://github.com/xiaqui/appdate/pull/28)、承認head `4f3de31e0386c5b0340814c601cfa200d4d68e33`、merge `9dd573c59ec3174de1ff7c9cf6dd98182c16ef5a`。社長「まじおk」の承認記録は[コメント7665316373](https://github.com/xiaqui/appdate/pull/28#issuecomment-7665316373)。merged=true・main一致を確認。
- Auto Dev発注7659568522、軽量Python回帰36件成功、独立レビュー未解決P0/P1/P2なし、倫の意図審査合格。[基盤CI 49053066508](https://github.com/xiaqui/appdate/actions/runs/49053066508) は同一headでverify成功（配送回帰・使い捨て鍵release variant署名）、deviceは基盤のみのため対象外。actionlint未実施。
- 通知側の正規URL生成を利用し、欠落し得るrelease_urlのjob間依存を削除。既存公開照合・署名・予約・重複防止は不変。製品版0.9.14/code31、正式鍵・request・公開済みAPK/Releaseは維持。再build・再署名・再配送なし。本番通知は次の製品配送で実証する。

### 旧実行仕様（完了済み・再実行禁止）

repo: xiaqui/appdate
parent: appdate.rin
対象branch: `work/delivery-notify-url`（倫が作成するDraft PRのみ）

### 目的・範囲

0.9.14/code31（PR #27）は検収・merge済み。自動配送run [48999517388](https://github.com/xiaqui/appdate/actions/runs/48999517388) はselect/build/deliver成功、notifyのみ失敗。deliverの `release_url` job出力がGitHub Actionsのsecret判定で省略され、`tools/auto_delivery.py notify` の `Verified Release URL does not match this delivery` で停止した。今回の第一段はこの通知だけ直す基盤PR。次の製品PR（起動時・定期確認の重複排除）で本番の自動通知も実証する。両者を混ぜない。

- 信頼済みGitHub repo名と既存の選定済みversion_nameから通知側で正規Release URLを構成する。通知の成否を、署名jobからの欠落し得るURL出力に依存させない。現行 `.github/workflows/release-android-apk.yml` のnotify、`tools/auto_delivery.py` のnotify/CLI、関連する既存試験に限定して最小構成を選ぶ。不要になったURL受け渡しを整理してよいが、公開側の実体照合・成功判定は変更しない。
- deliverが公開照合まで成功した場合だけ「AppDateの実機検収準備完了」と正規Release URL、対象head、配送run、該当するCI runを記録する。失敗・未実行時は停止報告のみ。既存の信頼済みmain/イベント、選定情報、手動request照合、自動配送予約・重複防止・PR対象の条件を維持する。未検証のURLを新たな入力として信用しない。
- 新しい秘密、マスク回避、台帳、認証、手動設定、追加のネットワーク照合は導入しない。成功済みの選定・CI承認・署名・ビルド・公開・APK照合を変更しない。製品コード、版、RELEASE.md、request.json、公開済みRelease/APK/tag、正式鍵、他repo/PR #16は対象外。

### 検証・返却条件

- 既存Python回帰（`python3 -m unittest discover -s tools`）、変更箇所の静的検査・actionlint（利用可能な既存環境）、差分確認を実施。URL出力を受け取れなくてもdeliver成功なら正規URLで一度だけ通知すること、deliver失敗/skip時に準備完了を出さないこと、既存予約なし・対象不一致・重複時の挙動、および手動復旧経路の通知契約を短いfixtureで確認。実PRへの試験コメント・本番配送の再実行は行わない。
- 論君は段階commit/push、独立レビューと必要修正、docs/WORK_PROGRESS.mdに発注ID・開始head・基点main/TASK版・最終head・試験結果・未確認項目を記録し、同じDraft PRで完了通知して倫へ返す。自己承認、verify-preview、重いCI、正式署名、配送、mergeは行わない。対象headのcommitに[skip ci]を入れない。
- 倫が差分・独立レビュー・軽量試験を意図審査し、必要な基盤用鍵なしCI（verify、4OSは製品PRで実行）を起動する。合格後、社長のmerge承認を受けて統合。製品APKの新規公開・既公開版の再配送はなし。本番通知成功は次の製品PRの配送まで未実証と明記する。

## 完了：0.9.14 更新確認の順序・一覧内進捗・下スワイプ（2026-12-13）

- [PR #27](https://github.com/xiaqui/appdate/pull/27)、0.9.14/code31。承認・検収対象head `10f99c52fc7a28c404e3ec603b716e994e72cfea`、merge `1e3aed4cbf427d58cf3f1596240b297c33f1a280`。一覧順を手動・起動/復帰・定期確認で共用。手動確認中の一覧維持・進捗・ボタン無効、下スワイプ確認。手動確認の受付フラグを完了まで保持し、先行自動確認・取得を失わない構成へ簡素化。
- AppDate Auto Devの初回発注（コメントID 7648981323）・受領・実装・軽量試験・独立レビュー・完了通知は成功。倫の2回の差戻しで受付競合を修正。論君の報告と差分を審査済み。
- 初回CIでは新規RefreshUiTestだけが4OS共通で失敗。倫が試験の子Viewの高さ・DOWN到達・密度を修正。修正commitのskip ciによるラベル起動阻害は非skipの記録commitで解消。次のCIはMaven Central HTTP 429で停止し、1時間後の単発予約で再開。最終[CI 48998977328](https://github.com/xiaqui/appdate/actions/runs/48998977328) attempt 1、verify＋API23/24/29/34全5 job成功。
- [自動配送 48999517388](https://github.com/xiaqui/appdate/actions/runs/48999517388) のselect/build/deliver成功。既存固定鍵・旧版互換・公開照合、[v0.9.14](https://github.com/xiaqui/appdate/releases/tag/v0.9.14) のtag/source、APK・SHA256SUMS、承認headのRELEASE.md全文転記を確認。APK SHA-256 `33d61a870f498633f701d32d12e477a5bfd87abd921bdca328669b254c723670`、1,801,072 bytes。
- 社長の「まじおk」を総合実機検収・merge承認として受領、merged=trueとmain一致を確認。端末別の操作結果・データ保持などの個別実機結果は未記録。公開済みAPKは変更しない。再build・再署名・再配送なし。

## 経緯：自動配送の完了通知（PR #28で修正済み、PR #29で本番実証済み）

製品の正式配送・公開照合は成功したが、配送run 48999517388全体はnotify失敗でfailure。deliver jobのログに `Skip output 'release_url' since it may contain secret.`、notifyに `Verified Release URL does not match this delivery`。正常なRelease URLがjob間出力で欠落し、通知だけが停止した。PRには倫の手動確認・社長承認の記録済み（コメント7659413603）。自動通知の完全成功とは扱わない。

次回は既存の成功した配送を変えず、通知処理だけを最小構成にする。信頼済みrepo名・確定版から通知側で正規Release URLを組み立て、公開照合成功・既存の配送予約・対象PR/head/版・重複防止を維持する方向。欠落し得るURLのjob出力に依存しない設計を優先し、無理なsecretマスク回避、新しい認証/台帳/手動設定、既公開v0.9.14の再配送は不要。具体実装と基盤検証はPR #28で完了。

## 完了：意図審査後CI・自動配送とRELEASE.md転記の先行基盤改修（2026-12-12）

- PR #26、最終審査head `fd8768b423ff5543f8ed1e7309f8e30ac28a63cb`、merge `5e2edc0018e963304c892002fb6c9cfd22e33774`。社長の明示承認を受け倫がmerge。製品コード・版・正式鍵・既存Release・request.jsonは変更なし。当時の最新通常版はv0.9.13/code30。
- 基盤CI [48952929091](https://github.com/xiaqui/appdate/actions/runs/48952929091) 成功（head `0a6c1e1d3e68ad0a0afc0100bfdc67935b4f9073`、使い捨て鍵release variant成功、基盤のみのため4OS device試験は対象外）。後続の配送判定・簡素化修正は論君報告のPython35件・静的検査・独立再レビューと倫の差分審査で確認し、既存基盤CIを再利用。最新headでの重いCI再実行なし。
- [配送運用](docs/APPDATE_DELIVERY_JA.md)、[作業記録](docs/WORK_PROGRESS.md)。この基盤PRでは実機検収用APKの公開なし。PR #27で4OS製品CI・正式自動配送・本文転記の本番実証成功、通知のみ残課題。
- AppDate Auto Devは2026-12-12有効化を確認。初回発注はPR #27で完了。Release詳細・Python検収は後続。PR #16は独立調査として保持。

## 後続計画（現在のWork実行対象外）

軽量UI、通知不具合修正、起動/定期確認の重複排除・1時間基準、保存APK整理、Release詳細表示、更新確認共通化は0.9.20までにmerge済み。Python検収、恋ちゃんUIなど未発注事項は[総合索引 #34](https://github.com/xiaqui/appdate/issues/34)で管理する。以下の旧計画は経緯の保全用であり、現行の実装指示ではない。各段階は倫が現行状態を確認してTASKを切替。製品PRではRELEASE.md、意図審査、全4OS CI、自動通常配送、通知、AppDate自己更新・既存データ保持、社長まじおk、倫merge、再配送なしを確認する。

Pythonはdocs/ROADMAP_PYTHON_ACCEPTANCE_JA.mdを参照、Download同名上書き・保存成功通知。以下の旧工程Bの仕様は後続として保全する。

### 完了・旧仕様置換済み：保存APKの自動整理改善（#10終了、再発注禁止）

- [Issue #10の追加TODO](https://github.com/xiaqui/appdate/issues/10#issuecomment-7669597201)を次回優先。Bubbleのcode21導入・22/23未導入更新・24取得（版名0.4.7）の保存上限事例を再現し、同一package/署名の最新有効更新を残して古い再取得可能な更新を安全に整理する。新APKの正常保存を条件とし、使用中・復旧候補・再取得不能・識別/検証不明は保護する。失敗時の既存APK保持・履歴・署名/ハッシュ境界・既存上限を維持。社長の「たすk」を受領し冒頭の現行TASKへ移管済み。重複発注しない。

### 完了：AppDate Release詳細表示（0.9.19 PR #33。以下は旧案、再発注禁止）

- 配送基盤統合と先行UI改修の検収・mergeを確認し、最新mainから新規branch・製品Draft PRを作成する。未使用の版番号を確認し、ルートの `RELEASE.md` を当該版の変更内容・実機検収項目に更新する。READMEとAGENTSに必要最小限の更新ノート運用を記載する（工程Aと重複させない）。
- GitHubReleases.historyとForgejo側ReleaseProviders.historyが既に取得しているRelease JSONのbodyを、StoreReleaseの追加オプション項目に保持する。追加API要求や別ダウンロードを発生させない。CatalogCodecの保存/読込・旧データ移行・統合配布元の選択を通して、本文を実際に表示しているReleaseの配布元とIDに結び付ける。欠落・null・空・非文字列は本文なし。本文の更新があってもAPKの既存identity、検査結果、保存済み判定、優先配布元、更新可否に影響させない。
- StoreActivity.assetsのRelease詳細のAPK一覧より上に「リリースノート」等の見出しと本文を表示する。日本語・改行・箇条書きの読みやすい簡潔なテキスト表示で十分。本文なしの旧Releaseも正常に開ける。Markdownはテキスト扱いとし、HTML/WebView、外部画像取得、スクリプト実行、新規Markdown依存ライブラリを導入しない。既存の操作ボタンとスクロールを維持する。
- 本文は任意情報として有界に保存・表示する。1件あたりの上限と履歴全体の妥当な上限を小さく決め、新しいReleaseを優先し、省略時は表示で分かるようにする。GitHub履歴の既存512KiB制限等を確認し、本文の追加だけで従来成功した履歴取得・更新確認が失敗しないようにする。古い本文や巨大な第三者Release本文のために既存APK履歴を削除しない。既存通信量・データ互換・Wi-Fi制限・署名/SHA-256照合は維持する。
- 既存fixtureを活用し、GitHub・Forgejoの本文取得、旧Catalogの本文なしからの移行、保存/再起動、同じReleaseの本文更新、配布元の異なる同名タグ/ID、欠落/null/巨大/特殊文字、取得失敗時の既存情報保持、APK候補・一括取得・保存済みの判定不変を確認する。余分なAPIアクセスなしを確認する。正式鍵なし軽量試験・独立レビュー、段階commit/push、WORK_PROGRESSを記録してDraft PRで倫へ返す。倫の意図審査後に全必須CIを起動する。
- 倫の意図審査・全必須CI成功後の自動正式配送で当該headのノートが通常Release本文に掲載されることを確認する。実機検収はZ3TCと代表端末で、新版導入後、AppDate自身のRelease詳細で変更内容と検収項目が読めること、既存GitHub/Forgejoの本文なし・旧Release詳細の操作が維持されること。実機で会社Forgejoの本文ありReleaseを確認できる場合は確認し、なければfixtureと実機未確認を区別する。社長「まじおk」の後に倫が製品PRをmergeする。再build・再署名・再配送なし。

### 対象外・共通制約

新しい配布基盤、PR本文取得のための追加認証、リリース履歴の一括編集、別アプリの変更、アンインストール・ダウングレード・データ退避、恋ちゃんUI刷新、PR #16は実施しない。現在のapplicationId・minSdk23・固定署名・既存データを維持する。必要十分の検証を既存環境で行い、配送の簡素化原則を守る。

## 完了済み状態：0.9.13 実機検収・マージ完了（2026-12-09）

- [PR #25](https://github.com/xiaqui/appdate/pull/25)、承認済みhead `867aff3e19ecc60c6c52a6a4126d1b63527c115c`。[正式鍵なしCI](https://github.com/xiaqui/appdate/actions/runs/48108997004) 全5 job成功、[配送](https://github.com/xiaqui/appdate/actions/runs/48110792158) 成功、[v0.9.13](https://github.com/xiaqui/appdate/releases/tag/v0.9.13) 通常公開・承認head一致・code30・APK SHA-256 `97ae95884189e8fb09b41ae366d0ba588e4ad1e090c3c7f7bf04c7faf83ddcfa` を確認。独立レビュー・再レビューはPR本文に記録、GitHubのレビュー投稿・スレッドなし。社長「まじおk」で承認head指定merge、merged=true、merge commit `361c2ad4cfb8047340fcbe7a044aa99e60f83a26` を確認。既公開APK・配送指示を維持し、再ビルド・再署名・再配送しない。
- 実機検収：社長から「z3tc でも起動できた」「まじおk」と報告。Android 6（API23）のインストール後起動導線の成功および総合承認を記録する。対象アプリ名・版、他の端末の具体的結果、閉じる・キャンセル・提供元設定・回転・自己更新・起動時例外等の個別実機結果は未記録。API23/24/29/34の結果fixture・導入情報照合等のCI合格と、個別の実機合格は区別する。追加作業を勝手に開始しない。

### 旧実行仕様（完了済み・再実行禁止）：0.9.13 インストール成功後の起動確認ダイアログ（2026-12-08、社長承認）

repo: xiaqui/appdate
parent: appdate.rin

0.9.12/code29はPR #24で実機検収・merge済み。最新mainから新規branch・Draft PRを作成し、0.9.13/code30を候補に未使用版を確認する。社長から論君への実装指示を受けて着手する。推奨モデルはSol中。既存独立TODO・PR #16、他repoは対象外。

#### 目的

AppDateからAPKをインストールしてOSのインストーラから戻った直後、そのアプリを起動するか選べるようにする。更新後の実機検収でホーム画面からアプリを探し直す手間をなくす。現在はMainActivity/SavedActivityのonActivityResult（API24以降）またはSessionResultのPackageInstaller結果（API23）で結果を通知するが、起動確認はない。既存の標準インストーラ・確認画面を活用した小規模改善とする。

#### 必須仕様

- AppDateで利用者が明示的に開始した新規インストール・上書き更新が成功し、AppDateのインストール元画面に戻った際に、対象が起動可能なら確認ダイアログを一度だけ表示する。表示案：タイトル「インストール完了」、本文「<アプリ名> <導入版>\nアプリを起動しますか？」、選択肢「閉じる」「起動する」。アプリ名・版は対象APKの検証済み情報または照合済みの導入情報を使用する。戻る/外側タップも起動しない扱いとする。別画面や新設定を作らない。
- MainActivityの既存INSTALL結果とAndroid 6（API23）のSessionResult/PackageInstallerの最終結果を使用する。開始時に検証済み対象packageName・versionCode・署名と今回の試行を対応させ、結果の対象を取り違えない。API23ではセッションIDと結果を対応させ、STATUS_PENDING_USER_ACTIONは成功ではなく、最終STATUS_SUCCESSを受けたことと前景復帰の両条件を満たしてから表示する。コールバック先の既存非exported境界を維持する。API24以降も既存の成功・失敗通知の解釈を確認し、成功と確認できる場合のみ表示する。PackageManagerの導入済みpackage・versionCode・空でない署名を対象APKと照合する。既に同版が導入されているだけでは今回のインストール成功と扱わない。結果通知なし、キャンセル、失敗、提供元許可画面からの復帰、無関係なインストールや通常起動には表示しない。
- PackageManager.getLaunchIntentForPackage等の既存Android APIで対象パッケージの起動可否を確認し、起動可能な場合に限って提示する。「起動する」を押した時だけ対象アプリを開く。起動直前にも対象と起動Intentを確認し、アンインストール・無効化・起動失敗時は既存画面に留まり分かる表示にする。任意の外部Intent/URIを起動する仕組みにはしない。利用者の明示選択なく起動しない。前景でない時にダイアログ・起動画面を強制表示しない。
- 既存のActivity復帰・状態保存を利用し、結果到着と復帰の順序差、画面回転/Activity再生成・重複コールバック・再度onResumeで同じ試行の確認が繰り返されないよう最小限の状態管理を行う。別のインストール試行は別扱いとする。AppDate自身の更新などでプロセスが終了し成功結果を確実に関連付けられない場合は表示を強制しない。古い試行を次の通常起動に持ち越さない。新規の恒久台帳・サービス・権限・バックグラウンド起動機構は追加しない。
- 閉じる/起動後の復帰では既存の保存済みAPK確認画面と更新確認・保存済みAPKの保護/整理・通知の処理を維持する。標準インストーラの選択・API23セッションによるインストール・署名/ハッシュ照合・提供元許可・ダウンロード・VPN設定・一括取得・既存のデータ・配送基盤は変更しない。既存の成功/失敗表示を必要以上に重複させず、失敗の情報は失わない。

#### 検証・完了条件

- 既存のインストール結果処理と端末試験を活用して、新規/更新成功、同版再インストールの成功、キャンセル/失敗/結果不明（同版が既に導入済みの場合も）、提供元許可画面からの戻り、署名/版/対象不一致、起動Intentなし、起動時例外、重複通知・回転/復帰、異なる試行の対応を確認する。API23の最終セッション結果と前景復帰の順序の両方、API24以降の既存結果処理を重点にする。必要な小規模fixtureを追加し、実際のOSインストール操作を代替した試験と実機検収を区別する。
- 実機検収はZ3TC（Android 6）と代表的なAPI24以降の端末。AppDateで別アプリを更新し、標準インストーラから戻ると対象名と版を示す確認が一度表示され、「起動する」で当該アプリが起動、「閉じる」でAppDateに留まることを確認する。キャンセル時は表示されないこと、通常のアプリ復帰時に再表示されないことも確認する。起動可能でないアプリ・自己更新の未確認条件は区別して記録する。
- 差分は既存インストール結果・起動確認UI・必要最小限の状態管理・試験・README・版更新に限定する。既存環境・成功済み検証を活用し、正式鍵なし単体/lint/build・既存API23/24/29/34 CI、独立レビューと修正、段階commit/push、WORK_PROGRESS更新、Draft PRで倫に返す。正式配送は倫の品質審査後、mergeは実機検収・社長のまじおk後のみ。既存applicationId・minSdk23・正式署名・データ互換と公開済みAPKを維持し、merge後の再配送を行わない。

## 完了済み状態：0.9.12 実機検収・マージ完了（2026-12-08）

- [PR #24](https://github.com/xiaqui/appdate/pull/24)、承認済みhead `60de6c74379b7ce91c000a55bb745a9a065b59eb`。[正式鍵なしCI](https://github.com/xiaqui/appdate/actions/runs/47880265395) 全5 job成功、[配送](https://github.com/xiaqui/appdate/actions/runs/47881521906) 成功、[v0.9.12](https://github.com/xiaqui/appdate/releases/tag/v0.9.12) 通常公開・承認head一致・code29・APK SHA-256 `138b6d9b01a00413a817fdc55be9d1698ddeea1f38bc518838b373f991f67062` を確認。独立レビュー対応はPR本文・作業記録に記載、GitHubのレビュー投稿・スレッドなし。社長「まじおk」で承認head指定merge、merged=true、merge commit `e9f53ad3871d6e6ccd53276910a63bbd1b813982` を確認。既公開APK・配送指示を維持し、再ビルド・再署名・再配送しない。
- Hand相当の端末（03:05〜03:07）：0.9.12導入、VPN鍵マークを維持したままBubbleのAPK要確認から最新0.4.0・未導入へ変化、成功6→7、失敗0、保留2→1。一括取得0件無効を確認。未導入アプリの解析・一括取得対象除外は正常。
- Z3TC（03:12〜03:15）：0.9.12導入。03:12手動確認で成功6・失敗0・保留2、Bubble導入0.4.0・最新未確認。03:13自動確認でBubble 0.4.0→0.4.1の更新候補、一括取得1件。03:15自動確認で同じ更新候補・一括取得0件無効、VPN鍵マーク・取得通知アイコンを確認。自動保存に進んだ挙動と整合。主要改修の実機検収を社長が最終承認。
- 未確認事項：各画面の設定値そのもの、Androidの実際のNetworkCapabilities/VPN下位経路・モバイル通信なしの実測、Bubble 0.4.1の保存APK詳細および上書き導入、BIGでの0.9.12、今回版でのFirewall OFF比較。Wolf ChessのAPK検査失敗1件は従来からの別件で原因未確認。通信経路を強制変更したりFirewallを迂回したりしない実装を維持する。追加作業は開始しない。

### 旧実行仕様（完了済み・再実行禁止）：0.9.12 VPN経由のWi-Fi許可オプション（2026-12-08、社長指示）

0.9.11/code28はPR #23で実機検収・merge済み。統合後の最新mainから新規branch・Draft PRを作成し、0.9.12/code29を候補に未使用版を確認する。社長から論君への実装指示を受けて着手する。PR #16、ipmsg、他repoの作業は対象外。

#### 目的

NoRoot FirewallでAppDateの通信を許可していても、Z3TCなどではAndroidの既定通信経路がVPNとなり、Wi-Fiか判定できず新規APK解析・自動保存が保留される。Firewall OFFで解析が進む実機結果がある。現行AutoUpdates.ktのclassifyNetwork/networkStateとStoreService.refreshOnNetwork/requireApkNetworkがこの制限を行う。端末の実際のNetworkCapabilitiesは未採取。VPNの下位経路をOSが保証できない場合に、モバイル通信を使わない利用者の明示設定で限定的に補う。Firewallを停止・迂回することは目的としない。

#### 必須仕様

- 既存の自動更新設定にチェックボックスを一つ追加する。表示案「VPN経由のWi-Fi通信を許可する（モバイル通信なし）」。説明に「NoRoot Firewall等を使用し、モバイル通信を使わない環境向け。VPNの実際の経路がWi-Fiであることを保証できないため、モバイル通信を使用しないことを利用者が確認して有効にする」と明記する。初期値OFF、既存AutoSettingsに保存し、旧版更新時もOFF。既存3設定の意味・値を維持する。
- OFF時は現行の判定・操作をそのまま維持する。ON時に限り、接続中の既定経路がVPNであり、Wi-Fiか判定不能で、別の非VPN Wi-Fiネットワークの接続をOSから確認でき、既定経路にモバイル等の非Wi-Fi輸送方式の明示がない場合は、APK取得のWi-Fi条件を満たしたものとして扱う。明示的なモバイル・混在経路、VPNでない判定不能、既定経路/能力の取得失敗、Wi-Fi消失・確認不能・切断では例外を適用しない。通常の確定Wi-Fiは従来どおり。別Wi-Fiの存在だけではVPNの下位経路を証明できないことを保持し、設定は利用者の明示判断に基づく例外として扱う。従量制Wi-Fiかどうかを追加条件にしない。
- 現行の共通通信判定に最小限の例外を設け、手動・起動/復帰・定期のAPK解析、自動保存、手動取得時のWi-Fi条件判定を一致させる。転送中も既存の確認箇所で設定・接続・輸送方式を再評価し、例外条件消失時は保留する（独立した手動の今回のみ許可は従来どおり）。自動保存OFFなら解析のみ、ONなら互換更新を保存・通知する既存仕様を維持する。0.9.11の一括取得対象、内訳確認ダイアログ、MB表記を維持し、設定ONでも一括取得の内訳確認は省略しない。
- Releaseメタデータ確認、既存の認証・署名・ハッシュ・保存制限・配布元・ネットワーク接続先は変更しない。VPNバイパス、物理Wi-Fiへの強制バインド、Firewallルール変更、VPNサービス、新規通信経路・権限・スケジューラ・複雑な推測判定の追加は禁止。実際の通信はAndroidの既定経路と利用者/Firewallの許可設定に従う。IP Messengerの送受信経路調査は別件で扱う。

#### 検証・完了条件

- 既存判定の単体試験を活用し、設定OFFの全従来条件、ONのVPN-only＋非VPN Wi-Fi接続、VPN＋Wi-Fi確定、VPN＋モバイル/混在、VPNのみでWi-Fiなし、能力不明、非VPN判定不能、未接続、設定切替・Wi-Fi消失による転送保留を確認する。設定初期値・永続化・既存設定の互換、Android 6（API23）で利用可能なAPIを確認する。回線判定は安全側とし、単体fixtureを実機保証と混同しない。
- 既存HTTP/端末fixtureで、設定ONの該当VPN条件では自動保存OFFでも解析し、ONでは互換更新を保存できること、条件を満たさない場合は解析/自動保存を保留すること、既存の手動今回のみ許可・署名検証・APK再利用・一括取得件数と確認ダイアログが正常であることを確認する。実機では特にZ3TCのNoRoot Firewall ON・AppDate通信許可・Wi-Fi接続・モバイル通信なしでチェックOFF時保留、ON時解析と保存（自動保存設定に従う）を比較し、Firewall OFFでも従来動作することを確認する。実際のVPN経路が確認できない場合は未確認と記録する。
- 差分は既存設定・共通Wi-Fi条件・表示説明・関連試験・READMEと必要な版更新に限定する。正式鍵なし単体/lint/build・既存API23/24/29/34 CI、独立レビュー・修正、段階commit/push・WORK_PROGRESS更新・Draft PRで倫へ返す。正式配送は倫の品質審査後、mergeは実機検収・社長のまじおk後。既存applicationId・minSdk23・正式署名・データ互換・公開済みAPKを維持し、merge後の再配送を行わない。

## 完了済み状態：0.9.11 実機検収・マージ完了（2026-12-08）

- [PR #23](https://github.com/xiaqui/appdate/pull/23)、承認済みhead `b9da21325629e4d4c09593bda9854b40db9715b7`。[正式鍵なしCI](https://github.com/xiaqui/appdate/actions/runs/47861637165) 全5 job成功、[配送](https://github.com/xiaqui/appdate/actions/runs/47865076884) 成功、[v0.9.11](https://github.com/xiaqui/appdate/releases/tag/v0.9.11) 通常公開・承認head一致・code28・APK SHA-256 `3ffa651808ebb5b72a07caac7278fed3567adba3d10afa39089b9cef4a9dcfa4` を確認。独立レビューの指摘対応はPR本文・作業記録に記載、GitHubのレビュー投稿・スレッドなし。社長「まじおk」で承認head指定merge、merged=true、merge commit `b5903f64b95e2f9e3f5cdb25339f4a176429f077` を確認。既公開APK・配送指示を維持し、再ビルド・再署名・再配送しない。
- Z3TC実機（01:34〜01:37）：0.9.11導入、未取得の更新0件で無効、続いてBubble 0.3.9→0.4.0だけが未取得1件として表示。未導入OctoDroidと検査失敗Wolf Chessは対象外。確認ダイアログの件数・アプリ名・導入版→最新版・個別76.8 MB・合計約76.8 MBを確認。取得後は確認1/1・準備完了1・失敗0・保留0、ボタン0件無効。保存済みBubble 0.4.0/code15・インストール待ち保護、保存一覧上限約536.9 MBを画面で確認。主要改修の実機検収合格、社長最終承認。
- 未確認：BIG/Handの0.9.11実機動作、Wi-Fi判定不能時の確認ダイアログ実機表示、未解析のみの実機候補除外、複数件ダイアログ実機表示、Bubbleの上書きインストール完了。Wolf ChessのAPK検査失敗の原因は未確認（0.9.10でも発生）。候補判定・承認後変更・保存済み判定・容量換算等は正式鍵なしCIの試験で確認済み。追加作業を勝手に開始しない。

### 旧実行仕様（完了済み・再実行禁止）：0.9.11 一括取得対象の厳密化・容量表示の軽微改善（2026-12-07合意、2026-12-08着手条件成立）

**0.9.10の実機検収・社長のまじおk・PR #22のmergeは完了済み。** 0.9.10の配送済みAPK・承認済みPR headは変更しない。統合後の最新mainを基点に新規branch・Draft PRを作成し、0.9.11/code28を候補に未使用版を確認する。旧PR #22の継続・既公開APKの上書きは禁止。社長から論君への実装指示を受けて着手する。

#### 目的と実機所見

0.9.10の実機で更新候補0件でも「未取得の更新を一括ダウンロード」が有効となり、約74 MiBの取得確認後にBubbleのAPKが保存されなかった。社長は導入済みアプリの更新以外を一括ダウンロードしたくない。現行AutoUpdates.manualCandidatesは未解析APK（info == null）も候補にするため、解析だけの転送を誘発する。保存されなかった個別理由は未確認。未解析APKの解析は更新確認側の仕事とし、一括ダウンロードを解析の代替にしない。

#### 必須仕様（変更範囲は以下のみ）

- 一括ダウンロード対象は、現在の正常な更新確認結果から、単一の最新APKが解析済みであり、既存updateEligibleによって導入済み同一アプリに対する署名一致・対応OS・versionCode増加の互換更新と確定し、かつ有効な保存済みAPKがないものに限定する。AutoUpdates.manualCandidatesのinfo == nullによる候補入りを撤去する。未導入・同一版・旧版・未解析・判定不能・複数APK・署名不一致・OS非対応・確認失敗・配布元選択未確定・保存済みは対象外。既存の保存済み判定・検証を利用し、キャッシュの未整備だけで保存済みAPKを再取得することがないよう確認する。対象確定に新規APK転送を行わない。
- 既存の更新確認（手動・起動/復帰・定期）、必要なAPK解析、詳細画面の明示的な個別解析/取得、自動保存、NoRoot Firewall/VPN/Wi-Fi条件、PAT・Release取得・キャッシュ・署名・ハッシュ・保存整理を変更しない。未解析時は更新確認側の既存経路で解析し、Wi-Fi判定不能等で解析できない場合は未確定のまま一括ダウンロード対象外とする。
- ボタン名は「未取得の更新を一括ダウンロード（N件）」。件数はダイアログおよび実行に用いる候補と一致し、0件時は無効。既存の処理中無効化を維持する。
- 確認ダイアログはWi-Fiの有無にかかわらず、対象ごとのアプリ名・導入版→最新版・APK容量（MB）と合計容量（MB）を表示する。既存の通信許可・今回のみの明示許可を維持する。同じ候補スナップショットで件数・内容・容量を算出し、承認後は既存のapprovedManualCandidates/対象Asset同一性・実行前の更新適格性再確認を利用する。確認後に対象や版が変わったものは無断で取得しない。既存の最終検証・保留・失敗処理を維持する。新規画面や別の取得経路を作らない。
- 利用者向け容量表示をMiBからMB（1 MB = 1,000,000 bytes）へ統一する。単位文字列を置換するだけでなく、実バイト数から換算し、各APKと合計を同一方針で丸める。例えば76,827,017 bytesは76.8 MB（概算）。保存上限512 MiBは内部の536,870,912 bytesを維持し、画面上は約536.9 MB等、実際の上限と矛盾しない表記にする。実バイト数・保存上限・通信制限・旧データ・検証値は変更しない。表示箇所を検索し、必要最小限の共通表示関数を既存構成で使用する。
- 先行提案の「更新・未解析APKの一括取得」への改名や、解析のみの一括処理・追加の結果分類UIは採用しない。通常の更新APK保存の失敗・保留・完了表示を維持する。

#### 検証・完了条件

- 対象判定の短いfixture/単体試験：導入済み・互換更新・未保存だけが候補。未解析（今回のBubble相当）、未導入、同一版、旧版、署名不一致、OS非対応、複数APK、確認失敗、配布元選択保留、保存済み・保存確認状態の変化を除外し、候補の抽出とダイアログを開く操作にAPK転送を伴わないことを確認。承認後にAssetまたは導入状態が変化した際の無断取得なしも確認。
- 対象件数とダイアログ内訳の一致、0件無効、MB換算・合計・内部保存上限不変、Wi-Fi確定/判定不能時の既存確認、個別取得・更新確認・自動保存の回帰を確認する。実機検収では未解析のBubbleのみなら0件無効、互換更新があるときは件数・名称・版・容量が一致することを重点確認する。
- 差分は上記の小規模な候補判定・表示・関連試験と必要な版更新に限定。既存環境・直近成功済み検証を活用し、正式鍵なしの単体/lint/build・既存API23/24/29/34 CIと独立レビュー、途中commit/push・WORK_PROGRESS更新・Draft PRで倫に返す。正式配送は倫の品質審査後、mergeは社長の実機検収・まじおk後のみ。別件PR #16・配送基盤・他repoは変更しない。

## 完了済み状態：0.9.10 実機検収・マージ完了（2026-12-08）

- [PR #22](https://github.com/xiaqui/appdate/pull/22) の承認済みhead `4755102fe9cd1fee4e268348d7a80fd22ca52b65`、[正式鍵なしCI](https://github.com/xiaqui/appdate/actions/runs/47800546421) 全5 job成功、[配送](https://github.com/xiaqui/appdate/actions/runs/47807480215) 成功、[v0.9.10](https://github.com/xiaqui/appdate/releases/tag/v0.9.10) 通常公開・head一致・code27・APK SHA-256 `e3c9965839b83ff14a622a0ac703dd958ada093a5a6bc4ae26210f829c90c23d` を再確認。独立レビュー・修正はPR本文とWORK_PROGRESSに記録、GitHubのレビュー投稿・スレッドはなし。社長の「まじおk」により承認済みhead指定でmerge、GitHub merged=trueとmerge commit `f1069a3934bda65acf08b825fb3342cce157658b` を確認。既公開APKと配送指示は維持し、再ビルド・再署名・再配送しない。
- Hand（12/07 23:13〜23:56）：Firewall通信許可後に失敗0・保留2。IP Messenger 0.6.0公開後、23:52に導入0.5.1・最新版未解析、Firewall停止後23:54に0.6.0更新候補を確認（自動保存OFF・取得通知なし）。自動保存ONでホーム経由復帰、23:56に再確認・通知。短時間の新版発見、導入版表示、確認と自動保存の分離を検収。
- Z3TC（12/08 00:04〜00:05）：0.9.10導入確認。Firewall ONで成功5・同一4・失敗0・保留3、Forge Mobile 0.6.2/code12同一版、ForgejoとGitHub両配布元の確認成功、以前のAPK照合不能は再発なし。Bubble導入0.3.8とIP Messenger導入0.5.1を最新未解析でも表示。OFFでBubble 0.3.9とIP Messenger 0.6.0の更新候補を検出、通知と一括取得ボタン無効を確認。Wolf ChessのAPK検査失敗1件の原因は未確認。
- BIG（12/08 00:47〜00:48）：0.9.10導入、成功9・更新3・失敗1。Bubble 0.3.7→0.3.9、Forge Mobile 0.6.1→0.6.2、IP Messenger 0.5.1→0.6.0。3件更新準備完了通知、Bubble/IP Messengerの自動保存・インストール待ち保護表示、一括取得ボタン無効を実機画面で確認。失敗1件の詳細・各更新APKの上書きインストール結果は未確認。実運用でのAPI消費実測は未実施。
- 3端末で今回の重点検収合格、社長最終承認。未解析APKを一括取得対象に含める既存挙動・確認ダイアログ内訳・MB表記は上記0.9.11へ引き継ぐ。今回のマージ対象を変更しない。

### 旧実行仕様（完了済み・再実行禁止）：0.9.10 更新確認・APK解析・保存の分離と簡素化（2026-12-07、社長承認済み）

目的：短時間に新版を繰り返し配送・実機検収する社長の運用に合わせ、AppDateを開くたびに現在のRelease情報を確認できるようにする。手動・自動の確認結果の不合理な差を解消する。既存の安全性を維持し、不要な時間制御と分岐を減らす。0.9.9/code26はPR #21でmerge済み。統合後の最新mainを基点に新規branch・Draft PRを作成し、0.9.10/code27を候補に未使用版を確認する。旧PR #21を継続しない。PR #16と他repoは変更しない。

#### 必須仕様

- 起動・外部アプリからの復帰時の自動更新確認（設定ON）、手動個別・一括確認、既存定期確認は、同じRelease情報取得・必要なAPK解析・導入版比較を実行する。起動時の1時間以内のRelease確認省略を撤去し、独立した次の起動/復帰では直前に確認済みでも新しいReleaseを発見できること。画面内遷移や構成変更だけでは新規起動扱いしない。既存ロック・実行中要求の集約を活用し、重複・並行通信だけを抑制する。実行中にすでに同じ確認で満たされた重複要求を不要に繰り返さず、終了後の新しい明示確認を時間制限で抑制しない。手動操作の完了・中断・再試行の意味を保持する。
- StoreService.refresh/refreshSourcesの起動専用の時間判定・reuse分岐を整理する。fetched/checked等の取得・確認日時、失敗時の前回情報表示、認証/配布元/内容に関する安全な解析再利用のためのコンテキストは維持する。ETagや別のTTL、新しい設定、キャッシュ、スケジューラ、永続状態機構を追加しない。一次/二次API制限・サーバー指定待機は引き続き尊重し、認証切替で二次制限を回避しない。共通PAT優先（個別設定は優先）、公開APK/SHA256SUMS直接取得、旧キャッシュ補完、Forgejo経路は維持する。
- APK解析条件を手動・自動で共通化する。Wi-Fi条件が満たされるときは、自動取得設定のON/OFFに関係なく必要な未解析/変更APKを解析する。既に同一内容・配布元・Release/Asset・照合条件で検証済みの解析結果は0.9.9の安全な再利用を維持し、不要な再転送をしない。Wi-Fi判定不能・通信不可では必要な新規解析を保留し、既存の安全条件と手動取得の今回のみ許可を維持する。解析途中の通信経路変化時も既存のWi-Fi検査を守る。VPN判定、従量制判定、Firewall迂回は追加しない。
- 自動取得設定は更新APKの自動保存のみを制御する。OFFでも自動確認・必要な解析・一覧更新は動作するが、解析用一時APKを保存済み更新APKとして残したり自動取得通知を発行したりしない。ONなら既存CheckedDownload等で解析済みの一時APKを再利用して保存し、同じAPKを二重転送しない。手動更新確認だけでは自動保存せず、既存の手動一括ダウンロード・個別取得は維持する。保存上限・既存整理・通知・OSの導入確認を維持する。設定説明は解析と保存の差が伝わるよう必要最小限修正する。
- 最新APKが未解析でも、既存Registration.appIdentity（検証済みpackageName・署名）を利用して端末上の導入版をローカル確認・表示する。現行最新APKの解析結果が使える場合は従来どおり。フォールバックは表示専用とし、既知の単一アプリ同一性と端末の署名一致を確認できる場合に限る。複数/曖昧なアプリ、同一性不明、署名不一致、PackageManager照会不可では未確認のままとし、推測やrepo名からpackageNameを生成しない。未解析の最新APKを既知の同一アプリ・更新可能・同一版とみなさない。例：導入0.3.7 → 最新未確認 / APK要確認。インストーラ復帰時の導入状態のローカル更新も維持する。配布元選択や更新適格性、APK署名/ハッシュ/版/OS/照合条件は緩和しない。

#### 検証・完了条件

- HTTP/端末fixtureで、1時間以内に別の起動・復帰で新規Releaseを取得すること、手動・自動の確認条件が一致すること、実行中の重複を集約しつつ次の独立した確認が省略されないことを確認。自動確認OFF・定期設定・既存手動操作、複数配布元、認証変更後の再確認、API制限時の既存待機を回帰する。通常小規模repoの確認原則1要求、同一APK再解析転送0回、既知公開Asset追加Asset API 0回をfixtureで計測。実APIの枠を故意に枯渇させない。
- Wi-Fi時に自動取得OFFでも未解析APKの解析・導入版比較が行われ、保存・新規取得通知をしないこと。ON時の解析と保存の二重取得なし、Wi-Fi判定不能時の解析保留、既知同一APK解析結果の保持（Z3TC回帰）、同一性/内容/照合条件の変更時の再検査を確認。
- 最新未解析でも既知単一アプリの導入版を正しく表示すること。署名不一致・複数APK/複数アプリ・不明identity・照会不能時の誤表示や誤更新判定がないこと。取得失敗・保留を成功扱いしない。0.9.9で確認済みのETag撤去、認証、直接取得、保存整理、Forgejo、Android 6互換、署名・ハッシュ・データ互換を維持。
- 変更範囲は上記に限定し、新たな複雑化を禁止。必要な版更新、README/既存試験の修正、段階commit/push・WORK_PROGRESS更新、正式鍵なし単体/lint/build・API23/24/29/34 CI・独立レビューと修正を行い、Draft PRで倫へ返す。正式配送・Release公開は倫の品質審査後、mergeは社長の実機検収とまじおk後。既公開APKの上書き、merge後の再ビルド・再署名・再配送は禁止。既存applicationId・minSdk23・正式署名・端末データを維持する。
- 実機検収：短時間に新版配送→AppDate復帰で新しい版を発見、手動/起動自動の結果一致、取得OFFでの解析・導入版表示、Z3TC NoRoot Firewall有効下の既知APK照合、BIG/Hand等の通常確認。API消費実測、未確認条件は明記する。

## 完了済み状態：0.9.9 実機検収・マージ完了（2026-12-07）

- 社長実機報告：Z3TCのNoRoot Firewall有効下で0.9.9導入、15:25起動時自動確認8件成功・失敗0、一括取得2件準備完了・失敗/保留0。Forge Mobile 0.6.2/code12の導入版・最新表示正常、Forgejo/GitHub両配布元確認成功。以前の照合エラーは再発なし。VPN経由の新規APK解析の成否と以前の障害の根因は未確定。社長「まじおk」。
- [PR #21](https://github.com/xiaqui/appdate/pull/21) 承認済みhead `f1a215f990ab82eafd0f9a6ab6bc13b829d1e21c`、[鍵なしCI](https://github.com/xiaqui/appdate/actions/runs/47684484495) 全5 job成功、[配送](https://github.com/xiaqui/appdate/actions/runs/47687133713) 成功、[v0.9.9](https://github.com/xiaqui/appdate/releases/tag/v0.9.9) 通常公開・head一致・code26・APK SHA-256 `5fd5856c2856d209f8a881401d8901d15101608ea809f6250fdf86b3e966ae6d` 確認。社長承認でmerge `f7b808b6def3ff9a891f2b499c6821071c06f14f`、GitHub merged=true確認。既公開APK・配送指示は維持。再ビルド・再署名・再配送しない。
- 09:22の別端末では起動自動確認成功8件・失敗0でもAppDate/Bubble/XIKINGがAPK要確認・導入未確認。コード上、自動取得OFFでは自動解析を省略し、最新版の解析済みpackageNameがないと導入版を照会しない。端末の実設定は未確認。社長の短時間実機検収用途では1時間の鮮度省略が不利なため、0.9.10の上記設計に引き継ぐ。以下の旧仕様は履歴であり再実行禁止。

### 旧実行仕様（完了済み・再実行禁止）：0.9.9 ETag撤去・APK解析情報の回帰確認（2026-12-07、社長承認済み）

目的：公開APKの取得を匿名REST API枠に依存させず、既存PATとキャッシュを活用して日常更新の停止を減らす。0.9.7/code24は2026-12-07に社長の実機検収・まじおkを経てPR #19をmerge済み。既公開APKを上書きせず、現在の実行対象は本節のみとする。0.9.8/code25は公開済み。BIGのPAT再登録・一括更新で復旧し、XIKING上書き成功を社長が確認した。0.9.8のPR #20は社長のまじおkでmerge済み。0.9.9は統合後の最新mainから新規branch・Draft PRを作成し、ETag関連を撤去する。旧PR #20のbranchで作業を継続しない。加えてZ3TCのAPK解析情報保持の回帰を調査し、不必要な無効化が確認された場合のみ最小修正する。新版は0.9.9/code26を候補に未使用版を確認する。PR #16および他repoは変更しない。

#### 必須仕様

- GitHubのRelease/Assetメタデータ取得では、既存の個別PATを従来どおり優先し、個別PATがなければ保存済み共通PATを先に利用する。PATなしでは匿名API。公開repoのためにPAT追加・対象repoの再選択・権限拡大を求めない。fine-grained PATの対象外公開repoも読み取り可能な場合があるが、実際の権限・応答で判断する。共通PATの期限切れ・認証/権限拒否では公開情報を匿名で取得できる場合に限り一度だけ既存のフォールバックを許す。privateの拒否を公開扱いしない。個別PATの明示設定を勝手に上書きしない。一次枠と二次制限を分け、二次制限時に認証切替で回避しない。同じ利用枠への連続要求は止め、Retry-After/resetを尊重する。PAT値を保存済み認証領域以外・ログ・URLへ出さない。
- 公開APKとSHA256SUMSは、確認済みRelease/Assetの正規browser_download_urlと必要なdigestを用いた匿名HTTPS直接取得を維持・優先する。PAT付きで取得した公開メタデータからも直接取得できる。直接取得の条件不足や匿名取得不可の場合のみ既存Asset ID API経路を用いる。privateのAPK/照合ファイルは正当なPAT付きAsset APIで取得し、200または転送を処理する。Authorizationは信頼済みGitHub APIへの初回要求のみ、github.com直接URLや転送先には送らない。公開・非公開をURLの存在だけから断定しない。repo/Release/Assetの同一性、サイズ・SHA-256・必要なSHA256SUMS・package・署名・版・OS・Wi-Fi条件と既存の複数配布元競合判定を維持する。Forgejoの経路は変更しない。
- 0.9.6以前のキャッシュの直接URL等不足を、API利用可能なときに対象Releaseの確認で補完する。取得済みメタデータはAPK転送/解析の失敗で捨てず、未検査・前回確認・失敗を表示上区別する。認証変更/配布元変更/Asset変更時の古い照合情報の誤再利用を防ぐ。ただしRelease情報の鮮度失効と検証済みAPK解析情報の失効は区別し、同一配布元・同一Release/Asset・同一内容・照合条件の維持を確認できる場合、鮮度コンテキストの変更だけを理由に解析結果を捨てない。URLの推測やスクレイピングをしない。既存キャッシュ・履歴・検証済みAPKを活用し、既知公開Assetの保存に不要なAPI要求を行わない。
- 起動・外部アプリからの復帰時は既存の確認時刻を使い、最近成功した配布元の自動API確認を省略する。鮮度の初期案は1時間。手動の個別/一括更新確認、新規登録/配布元・認証変更後の必要確認は維持し、サーバー指定待機は守る。復帰中に重複した要求は実行直前にも鮮度を再判定する。インストーラ復帰時の導入状態表示はローカルで更新し、通信省略のため遅らせない。未取得/失敗分を成功扱いせず、制限中でも確認済み情報・保存APK・利用可能な別配布元を使えること。
- 社長決定：ETag/If-None-Matchによる条件付きGETを撤去する。GitHubReleases/GitHubRateLimitsのETag専用応答本文キャッシュ・304再利用分岐・関連上限管理・ETag専用fixtureおよび現行README説明だけを整理し、通常の認証付き/匿名GETに戻す。既存CatalogのRelease/Asset情報・鮮度・解析結果・APKキャッシュ・認証別rate-limit待機を撤去しない。ETag削除のための代替キャッシュや新しい仕組みを作らない。
- 全履歴の取得分離と固定名SHA256SUMSによる変更検知は後続候補のまま。今回、最新Releaseの意味・プレリリース選択・既存履歴仕様を勝手に変えない。新規PAT、設定画面、権限、外部proxy、静的manifest、中央管理基盤、永続監査台帳は追加しない。
- 0.9.7の古いAPK自動整理を維持し、保存の回帰を確認。実機検収で具体的な保存拒否が判明した場合のみ原因に応じて最小修正を検討する。旧APKの一斉削除やインストール済みアプリ・データ・PAT・履歴の消去は禁止。

#### 検証・完了条件

- HTTP fixtureで既存共通PAT優先、個別PAT優先、PATなし公開repo、fine-grained PAT選択対象外相当の公開repo、期限切れ/権限拒否、private、一次/二次枠、解除後復帰、公開APKとSHA256SUMS直接取得のAPI 0回、private API 200/302、転送先Authorizationなし、旧キャッシュ補完、メタデータ成功後のAPK失敗からの再開、ETag専用状態・If-None-Match送信・304再利用がなく、通常GETで動作することを確認。PAT値や署名付きURLのログなし。短時間復帰の追加API 0回、手動確認維持、通常小規模repoのメタデータ確認原則1要求を目標に計測。実APIの枠を故意に枯渇させない。
- 既存の保存整理・署名/ハッシュ・データ互換・Wi-Fi・Forgejoを関連回帰。最新headの正式鍵なし単体/lint/build、既存API23/24/29/34 CI、独立レビューと修正、段階commit/push・WORK_PROGRESS更新・Draft PRで倫へ返す。既存applicationId・minSdk23・正式署名を維持する。正式配送・Release公開は倫の品質審査後のみ、mergeは社長の実機検収とまじおk後のみ。再ビルド・再署名・再配送なし。実機のPAT対象外公開repo読み取り・BIG/Hand差・古いAPK整理は未確認なら明記する。

参考：GitHub公式 [PAT](https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens)、[REST API best practices](https://docs.github.com/en/rest/using-the-rest-api/best-practices-for-using-the-rest-api)、[Release assets](https://docs.github.com/en/rest/releases/assets)。Pro調査とPR #19の実機所見は下の完了記録を参照。今回の変更範囲は次節の最小化指示に限定する。

#### 倫の実装指示：ETag撤去とAPK解析情報の回帰確認（2026-12-07、0.9.9）

- 社長実機報告：BIGは共通PATを入れ直した後、一括更新で成功3/失敗7から成功9/失敗1へ回復。XIKING 0.3.9のAPK保存と上書きインストール成功。PAT再登録で直ったと社長が確認した。匿名一次枠の解除予定より前に復旧したが、元の認証拒否の根因と実際の要求経路は未確定。残り1件の失敗原因も未確認。
- 社長判断：共通PAT優先、公開Asset直接取得、起動/復帰時の重複確認省略、Release情報保持・再利用、旧キャッシュ補完、保存整理は維持。ETagはPAT優先と1時間の鮮度制御がある本規模では追加効果が限定的と判断し撤去する。実機でETag単独の効果を計測したわけではない。
- 対象は品質審査・実機検収済み0.9.8を含む統合後の最新mainから作る新規Draft PR。変更はETag専用実装・試験・説明の撤去、下記のAPK解析情報保持の確認と必要最小限の回帰修正、必要な版更新に限る。通常GET・JSONの既存検証・認証優先順・匿名fallback・一次/二次制限・直接取得の検証・1時間鮮度・旧情報補完・既存保存整理に回帰がないことを既存試験とHTTP fixtureで確認し、短時間復帰の追加API 0回・既知公開Assetの追加API 0回を維持する。既公開v0.9.8を上書きしない。0.9.9/code26を候補に版衝突を確認する。
- 下記の認証診断・複数配布元の追加改修差戻しは今回取り消す。認証失敗時の最初の応答が表示から消える点は既知の弱点として後続TODOに留め、再発時に検討する。新しい診断機構、配布元選択変更、認証仕様変更、VPN/Wi-Fi判定変更、他の最適化は実装しない。
- 差分を最小に保ち、途中保存・正式鍵なしCI・独立レビュー後に倫へ返す。再審査合格まで正式配送・Release公開・merge禁止。既存PR #16、他repo、配送基盤・鍵・公開済みAPK・登録データには触れない。

#### 追加の実機所見と最小修正範囲：Z3TCのForge APK解析情報保持（2026-12-07、社長承認済み）

- Z3TCの02:44更新確認：Forge Mobile 0.6.2/code12導入済み、Forgejo確認成功、GitHub確認成功だが「APK照合不能（未解析または複数APK）」、統合配布元の更新判定が停止。GitHubの取得可能な最新ReleaseにはAPKが1件のみで、未解析の可能性が高い。NoRoot Firewall停止で復旧し、再有効化後もForgeエラーは消失したと社長が報告。VPN接続中のXIKING手動取得では「既定の通信経路がWi-Fiか確認できません」の既存警告も確認。端末には従量制Wi-Fi設定があるが、この設定の変更は行っていない。根因は未確定。
- 0.9.7と0.9.8のStoreService.refresh/refreshSources、retainedInspection、freshnessContext、Catalogの解析情報保持、ReleaseProviders.resolveSourcesを比較する。0.9.8の鮮度コンテキスト導入で既存の検証済み解析情報が不要に破棄され、Wi-Fi判定不能で再解析されず、同一APKでも統合配布元が未解析扱いになる可能性をfixtureで検証する。旧版からの移行時の空コンテキスト、認証の再登録、手動/自動確認、既存の解析情報あり/なしを区別する。推測を根因として断定しない。
- 回帰を確認した場合に限り、Release情報の鮮度・アクセス権の再確認と、APK内容に結び付いた検証済み解析情報の保持を既存の状態管理の範囲で分離する。必要な認証変更後のメタデータ再取得は維持する。同一配布元・Release/Asset・名前・サイズ・更新情報・検証済みdigest・SHA256SUMS等の既存照合条件が維持され、現行メタデータと対応することを確認できる場合にのみ解析結果を保持する。内容変更、同一性不明、照合条件変更、真の未解析、複数APK、認証拒否、署名不一致、同版競合等を成功扱いしない。既存の認証・アクセス制御、取得/導入時の検証、安全な停止条件は緩和しない。追加の永続キャッシュ、状態機構、配布元強制選択は作らない。
- 回帰試験：同一APKの解析済み状態から0.9.7→0.9.8相当の鮮度コンテキスト移行、および認証再登録後の正常メタデータ取得を再現し、APK解析が許可されない通信条件でも安全に再利用可能な結果が失われないこと、不要なAPK転送が生じないことを確認。内容または照合条件変更・未解析・異なる配布元・認証失敗では再利用しないか前回情報として区別すること、VPN下でWi-Fi判定不能なら既存の手動今回のみ許可と自動取得保留を維持することを確認する。真に未解析の配布元による安全停止は維持する。
- VPNをWi-Fi扱いする判定変更、従量制判定の追加、NoRoot Firewall迂回、端末設定変更を前提とした修正は今回対象外。回帰が再現できない、または安全に最小修正できない場合は無理な実装をせず、根因未確定と検証結果を倫に報告する。実機NoRoot ON/OFF比較は社長検収で確認する。ETag撤去以外の新規機能は追加しない。

## 完了済み状態：0.9.8 実機検収・マージ完了（2026-12-07）

- 社長の実機報告：Z3TCの既報の一時的なForge解析問題以外の端末では問題なし。「0.9.8はまじおk」。BIGのPAT再登録・一括更新による復旧、XIKINGの保存・上書き成功を確認済み。Z3TCの根因は未確定のまま0.9.9の限定調査へ引き継ぐ。
- [PR #20](https://github.com/xiaqui/appdate/pull/20) の承認済みhead `e89769fda085eb3845fcb24e04eba23adca0f67b`、[鍵なしCI](https://github.com/xiaqui/appdate/actions/runs/47674067908) 全5 job成功、[既公開v0.9.8](https://github.com/xiaqui/appdate/releases/tag/v0.9.8) の対象head一致・通常公開・APK SHA-256 `ad00502e33d146894bcb659555d35a07639cc8cb63e711c0f9105244e5420b10` を再確認。mainの差分はTASKと既存配送指示のみ。社長承認によりmerge `709eb9cae6eaf2c89664108270f5238ac7f0bda5`、GitHub merged=true確認済み。
- 0.9.8の既公開APK・配送指示は維持する。merge後の再ビルド・再署名・再配送は禁止。0.9.9は別の新規PR・未使用版とし、ETag撤去・APK解析情報の回帰確認以外を追加しない。旧差戻し指示は履歴であり再実行禁止。

### 0.9.8実機検収差戻しの履歴（取り消し・再実行禁止）


- 品質審査済みhead `e89769fda085eb3845fcb24e04eba23adca0f67b`、鍵なしCI 47674067908全5 job合格、通常Release v0.9.8/code25公開済み。実機検収は不合格・merge保留。既存Draft PR #20を継続し、製品修正が必要なら既公開版を上書きせず0.9.9/code26以降の未使用版を確認して使用する。
- BIG実機：02:13 XIKINGのForgejo確認成功、GitHub Release一覧・匿名404、配布元選択なし。GitHubのxiaqui/xikingは接続でprivateと確認済み。社長は共通PATの選択対象からXIKINGを外していないと報告。02:18一括確認は成功3・失敗7、複数公開repoも403。02:20 Bubbleは02:17にRelease情報取得済みだが、今回はRelease一覧・匿名403（一次枠）、02:34以降再試行表示。Handは社長報告ではBIGほど不安定でない。02:17取得の認証方式、BIGの共通PAT保存/読出し/送信状態、最初の認証応答、実通信か待機中の拒否かは未確定。
- **認証経路の診断欠落を優先修正。** GitHubReleases.readは共通PATで通常401/403/404を受けるとcommon=nullで再試行し、最初の応答を表示から失う。匿名403/404だけではPAT未設定と認証拒否後のfallbackを区別できない。既存認証画面/詳細エラーを最小限改善し、個別/共通PATの有無・読出し可否、実際に選択した認証方式、最初のHTTP状態と匿名fallbackの結果、一次/二次枠、要求未送信の待機を区別する。成功時も認証方式を簡潔に確認可能にする。PAT値・認証ヘッダ・トークンのハッシュ・署名付きURL・IPを表示/記録しない。既存設定・登録を保持し、PAT再入力や権限拡大、全repo再列挙を調査の前提にしない。
- BIGで共通PATが選ばれない/拒否される理由を、保存認証・repo別認証の優先順・各要求の実経路・既存キャッシュ・応答で切り分ける。公開repoの匿名fallbackは正当な場合だけ維持し、privateと確認済みのrepoで認証拒否を匿名404にすり替えない。匿名枠待機中も最初の認証エラーを失わない。同一認証の確定的な失効等で無意味な再試行を繰り返さない。認証切替で二次制限を回避しない。原因未確定のままBIGのPATが無効と断定しない。
- XIKINGの複数配布元について、Forgejo成功・GitHub失敗時に候補が保留になる理由を実際のsource resolutionと検査状態から調査する。同一性・SHA256SUMS・版・署名・競合・未解析の既存安全条件は緩和しない。条件を満たす既知の正常APK/配布元が利用可能な場合は既存fallbackを機能させ、保留が必要なら具体的理由を示す。配布元の自動解除や強制選択を行わない。
- fixtureで共通PATなし、共通PAT成功、401/403/404から匿名成功/404/一次枠停止、個別PAT、既知private、待機中未送信、認証変更後の復帰を再現し、元の失敗と最終結果が識別可能であること、不要な匿名要求を抑えることを確認。公開直接取得API 0回、鮮度管理、ETag、保存整理、Forgejoの関連回帰を維持。最小修正、段階保存、最新headの鍵なしCI・独立再レビュー後に倫へ返す。正式配送・Release公開・mergeは再審査合格まで禁止。

## 完了済み状態：0.9.7 実機検収・マージ完了（2026-12-07）

- 社長実機報告：「自動で一番古いのが消されて自動ダウンロードされて通知きた」「まじおk」。古いAPKの自動整理・自動取得・通知の一連の動作を実機合格とする。
- [PR #19](https://github.com/xiaqui/appdate/pull/19) の品質審査済みhead `a98906aa3f0db9ae596a61777b977fea1f78b2fa` と [鍵なしCI 47651829950](https://github.com/xiaqui/appdate/actions/runs/47651829950) の全5 job成功、[配送run 47652834805](https://github.com/xiaqui/appdate/actions/runs/47652834805) 成功を再確認。社長承認によりmerge `fd8bfdca5cbc937ae205e960739a5426601a33d1`、GitHubのmerged=true確認済み。
- BIGのXIKING APK保存時の匿名API一次枠403は未解消（再試行表示2026-12-07 01:27）。API制限の追加対策は上の0.9.8実行仕様に引き継ぐ。今回の実機報告は全端末・全条件の合格を意味しない。0.9.7の既公開APK・配送指示は維持し、再ビルド・再署名・再配送しない。
- 以下の0.9.7旧TASK・差戻し・検収記録は履歴であり再実行禁止。

### 0.9.7 旧実行仕様（完了済み・再実行禁止）

- 社長実機報告：Release Store 0.9.6で昨日から読み込みが終わらないように見えることがある。Z3TCのbubbleは12:48の一括確認で「APK要確認・導入/最新未確認」、12:52の個別画面ではv0.3.3/code8、導入済み0.3.2/code7、Android 6+、更新候補まで解析成功。ただし保存時にWi-Fiではないと表示される。長時間の処理が実際に停止したか、Wi-Fi接続中の誤判定か、通信経路が非Wi-Fiだったかは未確定。bubbleの正式配送は正常終了（https://github.com/xiaqui/bubble/actions/runs/47604832789）。配布物の再発行や登録削除で回避しない。
- 「動いてなんぼ」、既存資産維持、最小構成を最優先。最新main・AGENTS.md・README・既存TASK/通信調査記録・xiaqui/rinの指示を確認。別件PR #16は変更しない。新規branch・Draft PR。0.9.7/code24を候補とし、最新公開版との衝突確認。既存applicationId・minSdk23・正式鍵・データ互換を維持。
- AutoUpdates.ktのnetworkState/requireApkNetwork/downloadAllowed/networkDiagnosticと、StoreActivity.ktの手動個別・一括取得の警告、StoreServiceの解析・保存・転送経路を追跡する。現行はactiveNetworkのcapabilitiesだけでINTERNETとTRANSPORT_WIFIを判定する。API23/24の既定経路、capabilities未取得・更新競合、VPN、別Wi-Fiの存在、通信中の切替を検証し、端末のWi-Fi状態と実通信経路を混同しない。既存のanonymous診断active/internet/validated/otherWifiを活用。根因未確定のまま断定しない。
- 追加実機所見（12:54）：社長がNoRoot Firewallとの関連を確認。写真のステータスバーには鍵（VPN）とWi-Fiのアイコンが同時に見える一方、個別APK保存時に「Wi-Fiに接続していません」と表示。VPN経由でactiveNetworkがTRANSPORT_VPNとして見え、物理Wi-Fiと一致しない可能性を第一に検証する。Firewall ON/OFFの比較、VPN経由Wi-FiとVPN経由モバイルを分ける。VPNの背後の通信経路が確定できない場合は判定不能として扱い、手動の今回のみ許可で進める。Firewallの無効化・VPNの迂回・別ネットワークへの強制bindをアプリの解決策にしない。読み込みの遅延との因果は別途未確定。
- 実際にWi-Fi経由で取得可能な場合の不要な警告・保留を解消する。API23/24で正規の互換手段を最小限検討する。別Wi-Fiの存在だけでモバイル通信を許可しない。自動取得は従来どおりWi-Fi限定、手動取得の明示許可はその回だけ。通信なし・非Wi-Fi・判定不能・転送/TLS失敗を区別し、Wi-Fiでないと誤断定しない。既存のTLS/認証/署名/ハッシュ/標準インストーラの信頼境界を維持。新しい恒常設定・権限・管理基盤を不要に追加しない。
- 追加実機所見：bubble v0.3.3の個別保存で「APK通信失敗（APK転送先・タイムアウト）。」を確認。GitHubReleases.ktでは転送hop>0のAsset通信中のSocketTimeoutExceptionをこの表示に分類しており、Release一覧取得成功・APK情報解析成功とは別の転送失敗。接続10秒・読み取り15秒のどちらで発生したか、HTTP応答待ちか本文読み取り中か、NoRoot Firewallとの因果は未確定。VPN経由の転送先ホスト許可/到達性・リダイレクトと接続/応答/本文段階を区別し、既存の診断を最小限改善する。署名付きURLや認証情報を記録しない。正常な長時間転送と無通信タイムアウトを混同せず、必要ならAPKに限り適切な待機時間と手動再試行を検討する。無制限待機、無制限再試行、VPN迂回、TLS緩和は禁止。
- 一覧取得・APKダウンロード・APK解析・保存のどこで待つのかを確認。既存接続/読み取りタイムアウトと処理全体の終了・取消・例外後のbusy解除を調査する。実際に進行している場合は既存UIに最小限の段階・進捗を表示する。必要性が確認された場合だけ全体の待機上限や回復を追加し、大きい正常APKを不当に拒否しない。二重取得・重複解析を避け、既存キャッシュ・登録・PAT・保存履歴を保持。単体・既存端末試験を活用し、追加の過剰設計は禁止。
- 追加実機所見：AppDateトップのbubble最新版表示が0.3.3のまま、個別詳細では0.3.4が表示され、トップへ戻ると0.3.4へ反映された。取得済みの最新状態が一覧へ適時反映されない可能性。StoreActivityのbatchListener（phaseの終了時のみ、busy中等は描画しない）、onResume、renderPreservingScroll、個別更新、AutoUpdatesによるメタデータ/解析/保存状態の更新と通知順を確認し、一覧と詳細が同じ最新確定済み状態を使うよう最小修正する。未確認の新Releaseを先取り表示する必要はない。処理完了後に画面遷移しなくても一覧を更新し、busy中に通知を取りこぼした場合も終了時に反映する。スクロール・画面選択・操作状態を保ち、常時ポーリングや再ダウンロードは追加しない。自動確認中/完了・詳細取得後の戻り・保存後・失敗後・表示中のバックグラウンド更新を回帰確認。今回の実機報告だけでは取得時刻差、キャッシュ、再描画通知のどれが根因かは未確定。
- 保存上限の仕様変更（社長指示）：上限で日常更新が止まるため、AppDateの管理する保存APKを必要な分だけ古い順に自動整理する。現行の1パッケージ3世代・全24件・512MiB・単体128MiBを当面維持し、同一パッケージの世代上限ならそのパッケージの最古保存分、全体件数/容量上限なら全体の最古保存分を優先。手動/自動取得の区別だけで古いRelease APKを削除対象から除外しない。保存日時を基本に安定した順序で選ぶ。通常の手動保存・自動取得・一括取得に同じ整理規則を適用し、上限未満で不要な削除をしない。
- 整理するのはAppDate管理下のAPK実体と対応する保存情報のみ。端末にインストール済みのアプリ・アプリデータ・登録・PAT・Release履歴・利用者の元ファイルは削除しない。現在取得/検査/インストールに使用中のAPK、未導入の更新準備済みAPK、再取得できない手動取込の唯一のコピーは保護する。最新の互換復旧候補は可能な限り維持し、他に整理候補がない場合の扱いは実機運用を踏まえ報告する。新APKの検証失敗だけで古い正常APKを失わないよう、可能な限り取得・検証成功後の確定保存時に既存整理機構を流用する。空き容量不足や単体上限等で安全に整理できない場合だけ具体的理由を示す。UI/READMEの旧手動限定説明を更新し、整理した件数を簡潔に表示。新規設定・管理台帳は増やさない。
- 保存整理の回帰：同一パッケージ4世代目、全体25件目、512MiB超過、複数削除が必要な場合、手動取得済みの古いAPK、使用中/未導入保護、取得失敗、保存情報と実体の整合、履歴・導入アプリ・外部元ファイル保持、上限未満で削除なしを検証。既存の保存・照合・標準インストーラを維持。上限値自体の緩和は今回の必須要件にしない。
- 追加実機所見（2026-12-06、社長指示）：Public repoの利用中に「403 API利用制限」が発生。今回の0.9.7の実装・検証対象に含める。PATなしでPublic repoを日常利用できることを優先し、API枠の増加ではなく呼出し削減を第一とする。現行GitHubReleases.ktのreadは個別PATがなければ匿名で開始し、401/403/404/429後に共通PATを試す。追加実機報告：共通PATの対象からPublic repoを外した後、BIGでは「Asset本体・匿名」の403 API利用制限、Handでは正常取得。BIGの失敗段階と認証方式は判明したが、具体的なasset・一次枠/二次制限・共通PATへの再試行有無およびHandが実通信かキャッシュ利用かは未確認。両端末の結果を比較し、PAT対象外のPublic repoでの直接取得を重点検収とする。PAT設定の再変更や登録・保存履歴の削除を検収の前提にしない。既存診断のstage/modeとレスポンスのX-RateLimit-Remaining、X-RateLimit-Reset、Retry-After等を必要な範囲で確認し、通常の403権限拒否や転送先エラーをAPI枠枯渇と混同しない。
- Release情報取得・Asset列挙・checksum取得・APK解析/保存・手動/自動/一括更新のAPI呼出しを追跡し、既存キャッシュと取得済みRelease/Asset情報を再利用して重複呼出しを減らす。同一確認処理内の重複をまず除去し、必要な最新版・対象Release/Assetの確認と既存の履歴/統合/競合判定を維持する。条件付きGET等は実効性と既存互換性を確認して必要な場合のみ採用。Public repoでは確認済みRelease情報に含まれる正規のbrowser_download_urlからAPKとSHA256SUMSを匿名HTTPSで直接取得する方式を優先検討・採用し、不要なAsset API経由をなくす。URLの推測・未確認assetへの置換・非公式スクレイピングはしない。直接取得が成立しない場合の既存API経路は必要な範囲で維持し、private repo・Forgejoの認証/配布契約は変更しない。PATは任意で既存登録を維持し、公開repoへのPAT登録を必須にしない。共通PATが設定済みの場合の無駄な匿名失敗→再試行も減らすが、認証情報を公開ダウンロード先やリダイレクト先へ転送しない。TLS・対象repo/Release/Assetの同一性・必要なchecksum・package/署名/版・Wi-Fi制約は維持する。
- API利用制限時は同じ制限枠への無意味な連続再試行・一括処理中の同種リクエスト連発を止め、取得済み情報を保持する。既知の正常な保存APK・別配布元・API不要の確認済み公開assetの取得は既存の検証条件を満たす範囲で利用可能にし、全アプリを一律停止しない。古い情報は未更新と区別し、未取得の最新版を確定表示しない。解除時刻/待機時間がヘッダから判明する場合は日本時間等で簡潔に表示し、不明なら断定しない。Retry-Afterと枠回復時刻に従い既存の次回確認/手動再試行で正常復帰する。固定の過剰な待機、制限回避のIP/トークン切替連打、新規権限・常時監視・独自台帳・外部proxyは追加しない。
- API制限の検証：既存HTTP fixture等でPATなしPublic repoの初回/繰返し/一括確認・詳細・保存時のAPIリクエスト数を変更前後で計測し、実際に減ること、公開APKと必要なSHA256SUMSの正規直接取得、匿名403枠枯渇・429・二次制限・通常403の区別、同じ枠の連続要求抑止、解除後の復帰、既知APKの利用・別配布元継続、個別/共通PATとprivate/Forgejoの回帰を確認する。枠枯渇の再現は模擬応答を基本とし、本番APIを故意に連打して枠を使い切らない。社長の現在の403は有用な実機検収条件とし、まだ制限中なら表示・利用可能な取得/保存経路を確認し、解除後は通常確認と更新が復帰することを検収する。実際の制限が解消済みなら再現を強制せず、模擬試験と通常実機確認を区別する。PAT値・署名付きURL・IP等は記録しない。
- API23/24/29等のWi-Fi・非Wi-Fi・切断・VPN/別経路・判定不能、手動許可と自動取得、遅い正常転送・停止・失敗後の再試行を回帰検証。Z3TC/Z4T等でAppDate更新、bubbleの一覧確認・個別解析・手動保存・自動取得、必要なら匿名診断を実機で確認する。PAT・SSID・IP・秘密を記録しない。実機未検証は明示。
- 段階commit/pushと進捗記録、既存CI・正式鍵なしの自動試験・使い捨て鍵による検証・独立レビュー・Draft PRまで完走。通知低減だけの追加試験は不要。倫の品質審査後のみ既存mainの配送指示で正式署名・通常Release、社長の実機検収とまじおk後にmerge。再build・再署名・再配送なし。bubbleその他のrepo・過去Release・配送基盤を変更しない。

### 倫の品質審査差戻し（2026-12-06、PR #19）

- 審査head `87fee56ead41e1fd21c64f426c1a03f838ab7966`、鍵なしCI [47647580646](https://github.com/xiaqui/appdate/actions/runs/47647580646) はverifyおよびAPI23/24/29/34の全5 job成功。鍵なしCIのmain向けPR汎用化は確認済み。公開Asset直接取得・API削減・通信判定・保存整理の既存実装を維持する。製品PRは既存Draft #19を継続する。
- **P1：匿名APIの一次枠枯渇が、共通PATで取得可能な別repoまで停止させる回帰。** GitHubReleases.ktのreadではcommonScopeが未記憶なら匿名で開始するが、rateLimits.requireAvailable/checkResponseがImportFailureを投げるため従来の共通PATフォールバックより先に終了する。commonReposはプロセス内記憶のみ。アプリ再起動後にPublic repoが匿名一次枠を使い切った場合、共通PATだけで登録済みPrivate repoも初回確認できない。共通PATを保存済みでも匿名枠の解除を待つことになり、今回の「利用可能な別配布元継続」「private repoの認証契約維持」に反する。BIGの実機403そのものの原因と断定しない。
- 既存の共通PAT利用契約を維持し、匿名一次枠の停止と認証付き一次枠の停止を混同しない。同一枠への連続要求は止めたまま、保存済みの正当な認証経路があるrepoでは利用可能な認証経路を選択できるよう最小修正する。共通PAT未設定・権限拒否・PAT更新・共通PAT枠自体が枯渇した場合も区別する。二次制限を回避するためのトークン切替、PATの追加要求、無制限再試行、新たな永続台帳は禁止。匿名公開Assetの直接取得・既存署名/ハッシュ検証は変更しない。
- fixtureで共通PATのみ・プロセス初期状態を再現し、Public repoで匿名一次枠403を検出した直後と、既に匿名枠が停止中の場合の双方で、共通PATが許可したPrivate repoを取得できることを確認。同一枠への再要求がないこと、PATなしPublic repoの停止/復帰、通常403と二次制限、認証付き枯渇、公開Asset直接取得、既存個別PAT/Forgejoを回帰確認。必要最小限の修正・段階保存・最新headの鍵なしCI・独立再レビューを経て倫へ返す。正式鍵使用・正式配送・Release公開・mergeは再審査合格まで禁止。

### 0.9.7実機検収の優先順位（2026-12-06時点の履歴）

- PR #19のhead `a98906aa3f0db9ae596a61777b977fea1f78b2fa` は品質再審査合格、正式配送run 47652834805成功。0.9.7/code24はBIGに導入済み。マージ承認は未取得。既公開版を上書きしない。
- 最優先は古い保存APKの自動整理の実機確認。実装済みのSavedShelf.cleanupPlan/UpdatePolicy.retentionPlanを再利用し、通常の保存時に3世代・24件・512MiB上限で必要な分だけ古いRelease APKを整理すること、手動取得分も対象であることを確認する。上限未満では削除しない。導入済みアプリ・データ・履歴・PAT・使用中/未導入/再取得不能のAPKは保護。正常な保存が上限でなお止まる場合は実際の拒否理由を特定し、過剰な保護だけを最小修正候補とする。検収のためだけの大量取得・手動全削除は不要。現行の整理は新規保存時に実行し、起動時の全件一掃ではない。
- 実機API所見：BIGの0.9.7でBubbleのRelease一覧・匿名一次枠403、解除予定22:22表示、前回情報の保持、制限中の取得済み情報からの直接ダウンロード成功。BIG/Handのブラウザの匿名core枠は双方残0、同一reset。Handは正常確認が多いがAppDate内部の認証/キャッシュ差は未確定。XIKING v0.3.9はAsset本体・匿名一次枠403で保存失敗。GitHubの対象ReleaseにはAPKとSHA256SUMSの直接URL・digestが存在し、旧キャッシュ不足等が有力だが端末データ上の根因は未確定。解除後の再取得と保存を確認する。
- Pro調査に基づく後続改善候補（次節で社長承認済みの範囲を実行仕様化。現行PRの検収とは分離）：起動/復帰時の短時間重複確認省略（1時間を初期検討値、手動確認維持）、取得成功したReleaseメタデータの保持とAPK解析の再試行分離、旧キャッシュの対象Release情報補完。次いで既存PATのメタデータ取得活用・認証付きETag、通常確認と全履歴取得の分離を検討。SHA256SUMSの固定名直接取得による変更検知は対応配布元限定の将来候補。新規基盤・必須PAT・設定増設を避ける。0.9.7実機検収と後続実装の承認を混同しない。

## 完了済み状態：0.9.6 実機検収・配送・マージ完了（2026-12-04）

以下は完了済みの履歴。冒頭の現在のWork実行対象のみ実行する。

- 製品 [PR #17](https://github.com/xiaqui/appdate/pull/17)：品質審査済みhead `3d9e16e719069e5903bbf1b54d74bbda7a56f19d`、鍵なしCI [47300582389](https://github.com/xiaqui/appdate/actions/runs/47300582389) 合格。
- 配送基盤 [PR #18](https://github.com/xiaqui/appdate/pull/18)：GitHub通常Releaseへの最小構成を先行統合。新しい署名設定なし。署名付き自動テスト・旧昇格経路を退役。
- [v0.9.6](https://github.com/xiaqui/appdate/releases/tag/v0.9.6)（code23）を [配送run 47312752308](https://github.com/xiaqui/appdate/actions/runs/47312752308) で公開。既存正式署名を維持。APK SHA-256 `7a151a733ba3ebdbe18743d0c9ce2a9bfbcc45a87ace3a2006584d9768f3f3c9`。
- 社長の実機報告：旧署名履歴による保留解消、既存重複の自動統合、保存履歴維持、表示順OK、通常動作異常なし。「まじおk」で承認。
- 製品merge `42b4c838e248f155fd5145da36337bd29ba19d22`。公開済みAPKと配送指示は変更しない。merge後の再ビルド・再署名・再公開・昇格なし。PR #16は別件として保持。

## 完了済みの配送基盤導入記録（再実行禁止）

社長の「いいよ 続けて」「ハマらないように気をつけて続けて」により、製品実装後の配送基盤をXIKINGの実証済み構成から最小導入し、合格済みPR #17の通常Release配送まで進める。現在のWork実行対象はなし。下の製品実装指示を再実行しない。

- [PR #17](https://github.com/xiaqui/appdate/pull/17) の品質合格head `3d9e16e719069e5903bbf1b54d74bbda7a56f19d`、[鍵なしCI 47300582389](https://github.com/xiaqui/appdate/actions/runs/47300582389) 成功。製品・版0.9.6/code23を変更しない。製品PRは社長の実機検収・「まじおk」までDraft/未マージ。
- 配送基盤だけを最新mainから別PRで導入する。従来のGitHub署名Secrets・既存署名指紋・applicationId・minSdk23/targetSdk35・通常Releaseの版名形式を維持。XIKINGの信頼済みmain起動、指定SHAの鍵なしrelease build、別jobでの正式署名、通常Release公開を流用する。AppDateは公開repoのためGitHubだけ。旧正式鍵付きテストworkflowと昇格workflowを退役。基盤PRは製品PRと分けて検証・統合し、新しい指示があるまで配送を発火させない。
- 既存通常Releaseの最新APKを1件だけ取得し、実体のpackage・署名・版を確認して新候補が増加していることを照合する。旧0.9.5/code22の署名指紋を固定維持。正式鍵なしの署名隔離テストにダミー鍵を利用可。新規Secrets・Environment・変数・台帳・履歴監査・会社経路・手動承認項目は追加しない。旧Release・タグ・端末データは保持。
- 基盤検証・統合後、合格済みhead宛てに `.github/release/request.json` を発行。通常ReleaseにSHA256SUMSとAPKを公開し、実機の上書き・登録・PAT・保存APK・重複統合は社長が確認する。マージ後の再ビルド・再署名・昇格なし。PR #16は別件。

## 完了済みの製品実装記録（再実行禁止）：0.9.6 配布元統合・簡素化・一覧順の改善（2026-12-04、社長承認・倫設計確定）

repo: xiaqui/appdate

**実装着手前のPro設計審査を完了し、倫が最小設計を採用。社長承認により以下の製品改修・正式鍵なしの検証・独立レビュー・Draft PR提出を実行してよい。** 旧審査待ちの指示は失効。本節だけを実行し、下の履歴・別TODOを再実行しない。CI起動・正式配送・マージは後述の別承認まで禁止。

### 最優先原則（社長決裁）：動いてなんぼ

**AppDateは開発の要であり、端末に更新を届けることが第一義である。** 安全装置や整合性確認それ自体を成果にせず、日常利用で正常なAPKを確実に取得・更新できることを優先する。厳密さを少し譲れる箇所では、無用な拒否・手間・通信・設定を減らす。既存の承認済み配布元と通常のAndroid更新の信頼モデルを使い、過去の全配布履歴を再証明させない。新たな複雑化を厳禁とする。

- 統合の都合で更新を止めない。統合が保留になっても、そのことだけを理由に既存登録や承認済み配布元の通常確認・取得・保存済みAPK利用を止めない。他のアプリも従来どおり利用できる。保留の解消を日常更新の前提条件にしない。
- 古いdebug署名、配布元間の版番号差、単なる優先順位の差、owner/内部キーの差は統合拒否理由にしない。確認済みの現在APKの解析結果を再利用し、統合のためだけの全元再取得・全履歴監査・新しい確認ゲートを追加しない。
- 緩和するのは余分な統合・管理上の制約であり、実際のAPK改変、対象package・署名・versionCode・対応OS・必要なSHA256SUMSの不一致を許可することではない。既存の認証origin/TLS・通信許可・標準インストーラ・同版別SHAの既存競合処理は維持。既知の不正なAPKを正常扱いしない。実際のデータ消失・誤統合を防ぐために必要な条件だけを残す。
- 新規DB、移行台帳、状態フラグ、独自ロック、ジョブ、サービス、管理画面、PAT、手動確認項目、追加設定、特例の連鎖は禁止。既存機能・通常操作・最小の互換処理で実現する。必要性が具体的に実証されない防御や再調査は追加しない。

### 現行の前提・採用した審査結論

- 審査基点main `44a7070aa9d5c402d9ec9bae0483358d6f44c370`。現行正式版0.9.5/code22（[v0.9.5](https://github.com/xiaqui/appdate/releases/tag/v0.9.5)）、PR #15統合済み。候補0.9.6/code23。着手時に最新の公開版と単調増加を確認し、既存applicationId `jp.xiaqui.artifact.store.preview`・正式署名・minSdk23を維持する。ダウングレードや過去Asset置換は禁止。
- 正本は [XIKING TASK第19節](https://github.com/xiaqui/xiking/blob/main/TASK.md) と [配送仕様](https://github.com/xiaqui/xiking/blob/main/docs/XIKING_DELIVERY.md)。正式鍵なし開発・自動テスト・独立レビュー→「みt」・倫品質審査→正式署名・通常Release→AppDate通常更新・実機検収→「まじおk」→GitHub merge。マージ後の昇格・再ビルド・再署名・再配送、検収専用Releaseは不要。XIKING 0.3.2でGitHub、0.3.3で会社経路を実運用確認済み（会社側は社長報告・実機画面による）。このTASKで他repoの配送基盤は変更しない。
- [0.9.4/0.9.5実APKソース差分](https://github.com/xiaqui/appdate/compare/dd431b21c1e727494f304a15023f40b22d01fe5e...2b119fe38e6d781620322570f8e564c4ae91b)、[PR #15](https://github.com/xiaqui/appdate/pull/15)、[PR #16](https://github.com/xiaqui/appdate/pull/16)を審査済み。**0.9.4への一括巻戻しではなく、最新mainから不要な検収専用処理を選んで除去する案を採用。** 正常な署名判定・保存互換・通常APKの実体digest更新を維持する。設計の再審査・再選定は不要。
- Pro審査で現行コードのP2を3件確認：全解析履歴による統合拒否、既存二行が収束しない、旧GitHub保存Asset識別子を複数元化すると候補検索で見失う。下記A〜Dで解消する。確認されていないP0/P1の事故を前提に仕組みを追加しない。

### 実機観察と静的確認（2026-12-04 JST）


1. 0.9.4ではXIKINGの会社配布元登録が通り、0.9.5の別端末状態では sugi/xiking の承認時に「同じpackageNameの署名が一致しないため統合を保留しました。」。Forge Mobileの配布元承認は成功。拒否端末は導入0.3.2、GitHub通常Release xiking-vc-4の0.3.2を同一版と表示。GitHub旧 v0.2.0-phase2-preview（Asset XI-OH-Phase2-preview-debug.apk、APK内版0.1.0/code1、jp.xi_oh）の解析情報が残り、詳細に「署名不一致の可能性・導入済み0.3.2」と表示された。GitHubの旧Release本文もdebug署名と明記。現在の正式配布物と古いdebug署名を混同しない。
2. Catalog.addSourceの全解析履歴に対する署名拒否条件は0.9.4/0.9.5で同一。最新版が一致していても古い解析済みAPKが違う署名なら拒否する。上記の実機証拠と一致する。0.9.5固有の退行と断定しない。端末のキャッシュ差は要因候補。
3. 別の実機状態として、AppDate 0.9.5でXIKINGが2行。会社単独登録 app-<hash> は xiking-vc-5／0.3.3を導入済み0.3.3と「同一版」、GitHub単独 xiaqui/xiking は0.3.2を導入済み0.3.3に対し「旧版（ダウングレード制限）」と表示。compareInstalledの分岐から現在両元の解析済み署名は導入APKと一致していると判断できる。発生順序・端末内全台帳は未確認。既存重複がある状態からも直る必要がある。
4. 一覧はCatalog.names()の内部キー昇順。会社単独のハッシュキーと既存GitHubキーで表示位置が分かれる。既登録の「アプリ一覧の表示名順」TODOを今回候補に取り込む。

### 確定実装仕様

#### A. 0.9.5の不要な検収専用機構を退役

- 検収版入口・一覧・専用取得・検収中/正式昇格済み/検収競合表示・そのためだけの導入APKハッシュ取得と同一性処理を撤去する。現行mainの通常更新機能、`StoreService.inspect` の通常APK実体SHAと履歴/解析キーへの反映は残す。
- 既存の `appdate-acceptance/` 除外、旧分類・binding・取消履歴のJSON読取り/再保存、同一Release IDで分類変更された場合の通常版への混入防止、旧検収物の通常代替取得への混入防止を既存の最小限の互換処理として維持する。旧取消proofを通常proofとして許可しない。旧保存APK・台帳を消さない。一般の `store-preview-*` 等のprereleaseは従来どおり。能動的な検収機構を互換処理の名目で残さない。
- 現行の通常Releaseは通常の更新対象とする。PR番号・source SHA・昇格状態を日常更新の新しい必須条件にしない。既存Release・タグ・Git履歴は変更しない。

#### B. 現在APKの同一性による配布元統合

- `Catalog.findApp/addSource` と既存の `sourceCandidates/resolveSources` を利用する。通常の確認で得た現在の対象Release（既存のpreview設定を尊重）の実体解析済み単一APKのpackageName・空でない署名を比較する。候補抽出だけで未解析の元を見落とさず、実際に比較する現在APKを特定する。古い解析情報・debug署名は履歴として保持するが統合の拒否条件から外す。XIKINGのGitHub 0.3.2と会社0.3.3は現在のpackage・署名が一致すれば統合する。
- 対象の現在APKの異署名・別package・署名不明・未解析・複数APKで同一性を判断できない場合、または実際に複数の統合先が該当して一意に決まらない場合に限って当該統合を保留する。通信失敗で現在の同一性が確認できない場合も現状を保持し通常の再確認を待つ。追加の通信は要求しない。確認済みの配布なしや古い履歴だけで異署名と判断しない。無関係な未解析登録を全体の停止条件にせず、複数一致を未登録として新しい重複行にしない。
- 新規source自体が確認済み・利用者承認済みなら、既存行との統合可否とそのsourceの利用可否を分離する。統合先の情報不足だけで正常な配布元を使えなくしない。統合待ちは既存の独立登録・通常確認経路で保持して収束させる。同一source keyの二重登録と無断承認は不可。新しい例外処理や専用登録画面は作らない。
- アプリ同一性と更新候補選択を分ける。異なるversionCodeは当然許容する。同じpackage・署名で同一versionCode/別SHAなら、統合自体を拒否せず既存の競合保留・版限定明示選択を使う。最大versionCode、優先順位、同一SHA代替、導入APKとの署名/OS/版検査は維持する。今回、通常取得の既存安全条件を新たに厳格化しない。

#### C. 既存重複登録の解消と再発防止

- GitHub→Forgejo、Forgejo→GitHub（手動/共通PAT再取得）、既に二行ある状態を扱う。現在APKの同一性が確認でき、両配布元が承認済みで統合先が一意なら、通常の登録・更新確認で一つのアプリ行へ収束させる。起動後の手作業・再登録・データ消去は不要。
- GitHub登録キーとrepo IDを残し、会社source key・認証参照・承認・全履歴/解析を既存の配布元一覧に合流する。既存 `repoDataLock` 内で最新状態を確認し、`store-v1` の一回の保存に統合後登録、旧会社キー→GitHubキーの既存alias、旧会社行の除去を含める。既存aliasも維持する。削除するのは統合済みの重複登録行だけ。APK実体、保存台帳・proof、保護/pending、PAT、必須SHA256SUMS設定を移設/消去/書換えない。既存 `RepoMigration.rename` による認証移行は使わない。
- 優先順位は通常の数値と各行内の相対順を保つ。同値は残すGitHub行側を先にする。単純な順位差は保留にしない。共通PAT/個別PAT、source key・repository ID・Release/Asset IDの名前空間を維持。解除済みの元は履歴ごと保持し勝手に承認しない。既存の有効な版限定選択を維持し、失効は既存判定に従う。
- **実質的な設定衝突だけ保留する。** preview表示の許可が異なって双方の設定をそのまま表現できない場合、同じ版で矛盾する有効な明示選択、同一source keyの認証・承認等の実質的な衝突がある場合は、勝手に設定を上書きせず双方を保持する。解消には既存設定を使い、必要なら既存結果表示に短く理由を示す。版差・履歴量・表示名・単なる優先順位差や古い記録の存在を衝突扱いしない。保留中も独立した正常更新は従来どおり。
- 既存 `updateCheckLock` と処理境界を使う。自動・一括確認の各行処理/集計の途中では統合せず、対象一覧確定前または全件処理後、GitHub追加/Forgejo承認の初回確認後、個別更新確認の完了時に必要な統合を行う。既存revision照合で古い書込みを拒否。旧キーを表示中ならaliasで現在の詳細へ解決するが、古い操作の無条件な引継ぎはしない。新たなロック・台帳・常設ジョブは追加しない。
- `legacySource` への変換・既存source再承認で旧解析/履歴を失わない。最新候補だけで上書きしない。統合済み旧 `app-<hash>` のaliasを新規作成の入口で尊重して再発防止。 `Catalog.get` の全体の意味は変更しない。
- `SavedShelf.candidates` の旧GitHub保存APK検索互換を修正する。同じcanonical登録・GitHub配布元に属する旧 `github:<legacyIdentity>` と変換後の `github|https://github.com|<ID>:<legacyIdentity>` を既存候補検索で対応づける。旧台帳の書換え・APK再取得を強制しない。以後のサイズ/実体SHA/package/署名/必要なchecksum/proofの検証は変更しない。sourceが違う記録や数値IDだけの一致を誤流用しない。

#### D. 一覧の表示名順

- `StoreRow` の既存の素のアプリ名決定を表示とソートで共用し、Android対応OSの後置表示はソートキーから外す。未確認時は既存代替名。標準 `java.text.Collator` の日本語・SECONDARY・CANONICAL_DECOMPOSITION、同名は既存登録キーをtie-breakにして安定させる。
- トップの表示用全件リストだけを既存20件ページ分割前に並べ替える。 `Catalog.names()`、確認順・集計・配布元順位・既存UI動作は維持。名前キャッシュや並べ替え設定・画面を作らない。表示名の解析完了/実際の変更による並び替えは許容する。

### 許可差分（これ以外は原則変更禁止）

`app/src/main/java/jp/xiaqui/artifact/` の次のファイルの指定部分のみ：
- `AcceptanceRelease.kt`：Aの能動的な検収専用機構の撤去と旧互換の維持。
- `Catalog.kt`：B/Cの現在同一性・検索/追加・履歴保持・登録統合・alias再発防止。
- `ReleaseProviders.kt`：Bの小さな共通判定。既存選択規則は維持。
- `StoreService.kt`：Aの不要呼出し撤去、B/Cの候補作成・承認・通常確認境界の必要修正。
- `StoreActivity.kt`：Aの検収UI撤去、Cの通常処理境界・旧参照解決、Dの表示順。
- `AutoUpdates.kt`：Cの処理境界での統合呼出し。既存通知・件数・取得方針は維持。
- `StoreRow.kt`：Dの名前決定共用。
- `SavedShelf.kt`：Cの旧識別子互換、Aの不要な検収表示/新規記録の整理のみ。
- `Installation.kt`：検収専用 `installedDigest` を削除。
- 関連する既存単体・Androidテスト、必要最小限の追加回帰テスト。 `app/build.gradle.kts` は候補versionName/codeの2行のみ。README・`docs/ACCEPTANCE_RELEASE_CONTRACT.md` の退役表示と製品仕様の整合、`docs/WORK_PROGRESS.md` の進捗記録のみ。

Pro概算：検収機構180〜220行削減、統合等100〜200行増、ソート20〜40行増。行数を目的とせず、実際の差分で増減と必要性を説明する。許可範囲外の変更が不可欠な場合は根拠と最小案を倫に返す。新機構を黙って追加しない。

### 対象外・既知のブロッカー

- **PR #16の保存済みForgejo APKのSHA256SUMS拒否は独立TODOのまま。** 0.9.5の `ReleaseIntegrity.permits` のCHECKSUM_ERROR履歴全体への波及は確認済みだが、実機の根因は未確定。単なる0.9.4の先頭限定への巻戻しは必要な拒否まで失い得る。今回 `ReleaseIntegrity` の検証方式を変更せず、保存proofの復旧機構を作らない。Cの旧Asset識別子互換は別の具体的欠陥のため修正する。通常機能の妨げとなる既知問題は隠さず記録するが、別TODOの完全解決を今回の完了条件にしない。
- 既存のPAT、TLS、手動/起動時/定期確認、一括取得、Wi-Fi制限、通知、保存/整理、SHA256SUMS、履歴・インストール確認、repo改名、外部APK/ZIP取込、Android 6以降の互換を維持。名称変更・下スワイプ・Nearby Games・他TODO・他repo・会社環境・署名設定・配送基盤は変更禁止。
- **正式鍵なしの検証を厳守する。** 現行 `.github/workflows/android.yml` は正式鍵復元後にテスト/buildを実行し、旧preview/昇格経路と旧版固定条件が残る。現行原則に反するため今回は起動/変更禁止。既存ローカル環境等で鍵なしの `testDebugUnitTest` / `lintDebug` / `assembleDebug` / 利用可能な関連Android試験を実施。新branchは旧workflowのpush対象外とし、dispatch・旧配送用のcommit文言/タグ・ラベル等で起動しない。正式鍵を参照・復元しない。必要な鍵なしCI・正式配送経路は倫が製品改修とは別に確定する。古いAGENTS/READMEの配送手順を実行命令にしない。CIやローカル環境不足は実施済みと未実施を分け、製品実装・独立レビュー・中間保存を止めない。

### 検証・合格条件

既存テスト・fixture・環境を再利用して以下の関連回帰を実施する。調査のやり直し、無関係な全組合せ、不要な環境構築は禁止。

1. 現在の署名一致＋旧debug履歴が統合できる。現在の異署名/未解析/複数APKは誤統合しない。preview設定を尊重する。版差や単なる順位差で拒否しない。統合保留だけで既存通常更新が止まらないこと。
2. 両登録順・既存二行・共通PAT再取得・再登録・再起動・中断/古い書込み、実質設定衝突時の非破壊保持。 `ReleaseProvidersTest`、`ForgejoConflictFlowTest`、`RepoImportFlowTest`、`RepoMigrationTest` 等を再利用。
3. 0.9.4/0.9.5相当の既存JSON/端末データからの上書き互換。認証・sourceごとの履歴/解析・優先順位・選択・必須hash・保存APK/台帳/保護状態を保持し、旧GitHub保存済みAPKを不要な再取得なしで認識する。 `ReleaseIntegrityFlowTest`、`AutoUpdateFlowTest` 等を再利用。
4. 旧予約タグ・取消bindingの通常候補/通常proofへの混入防止、一般prerelease維持、同版別SHA・実体改変・必要一覧欠落/不一致拒否、正常な通常更新/保存済みAPK利用。旧検収専用UI/状態の試験だけを退役し、安全境界の回帰は保持する。
5. 表示名順・同名・未確認名・21件以上のページ跨ぎ、既存詳細への行タップ、確認順/集計不変、小画面/API23互換。 `StoreTest`、`PostPhaseTest` を利用し、`sevenRowsAndDetails` の固定2行目仮定は内容で対象行を探すように直す。
6. 独立レビューで実際のP0/P1/P2を修正し、必要性のない新たな厳格化を拒む。全差分・版・既存機能保持・検証結果を照合。CI/実機未実施は明記する。後続の実機検収は重複状態の端末へ上書きし、通常確認で一行へ収束、両元・認証・保存APK保持、通常更新・取得成功を確認する。利用者による登録削除やデータ消去を前提にしない。

### Workの実行・途中保存・終了

最新main、AGENTS、README、共通正本、現行TASKと既存PRを確認し、新しい `work/appdate-096-source-unification` branch/Draft PRを1本だけ作成する。PR #16はそのまま保持。設計審査は済んでいるので実装に進む。A〜Dの実装、関連回帰、独立レビュー/修正の各工程で同じbranchにcommit/pushし、`docs/WORK_PROGRESS.md` にbase/head・結果・残工程を記録してremote照合する。早期にDraft PRを作り、枠切れ時は最後の保存地点から再開。中間保存だけで止めない。

最終報告は完了項目、実際の差分・削除した機構・残した互換処理、鍵なし試験、独立レビュー、実機/CI未確認とブロッカーを簡潔に記載。**今回はDraft PRで倫へ返すまで。** 旧CIの起動、正式鍵の利用、配送指示、Release、会社環境/設定変更、他repo書込み、mainの製品変更、mergeは禁止。倫の品質審査後の適切な通常Release配送と社長の実機検収・「まじおk」まで製品PRをマージしない。

---

以下は既存の履歴・保留・独立TODOであり、現在の実行指示ではない。旧検収専用設計を復活させず、上の確定実行範囲を優先する。

## 完了済み・退役予定の旧作業記録（再実行禁止）：PR #15 マージ前検収APKの識別・明示取得（2026-12-02）

PR #15は統合済み、0.9.5正式配送済み。以下は当時の指示の記録であり、現行配送仕様では新規の検収専用Releaseを必要としない。

ユーザー承認済み。Forge PR #32（参照head 172f2404a9cbeaa88a58dd2791fd6c4a3958984f、未マージ）の署名分離・同一APK正式昇格設計に対応する受信側の先行改修。最新mainから独立PRを作成する。0.9.4/code21正式版と既存機能を保持する。

### 仕様
- 最新rin README/DEVELOP/DELIVERY、当repo AGENTS/README、最新main・PR/CI、Forge PR #32の最新headと docs/ACCEPTANCE_SIGNING.md を確認。Forge側の通常配送ゲート・Release契約も読取り参照し、送受信の識別契約を明文化する。会社実環境・他repoは変更しない。
- 同じ非公開repo内で通常配送とマージ前検収を機械的に区別する最小構成を第一候補とする。既存の通常配送も prerelease を使用するので、prerelease属性だけで検収版を判定しない。明示的な専用タグ名前空間と機械可読分類、PR番号・完全source SHA・package・版・asset/SHAの対応を設計。曖昧、不一致、不正分類は安全停止し、検収候補を通常候補へ降格しない。従来のAppDate自身のpreview・既存アプリの旧Releaseを誤除外しない。Forge側と共有する具体的な契約・fixtureを文書化する。
- 新方式の検収版は既定で通常更新候補・自動確認による更新判定・自動/一括取得・通常通知・通常配布元統合/代替・履歴の最新版判定から分離する。通常版の確認/取得を妨げない。既存のアプリ詳細等から明示的に検収版一覧を開き、PR・版・SHA・配布元を識別して対象を選択、取得・インストールできる最小限のUIとする。常設トップ欄・新規PAT・別アプリ登録・全面UI改修を要求しない。
- 検収版は同じapplicationId・正式署名・次の正式versionCodeを使用する想定。既存のpackage/署名/OS/版・Wi-Fi・認証origin・ユーザー確認を維持し、SHA256SUMSを必須として取得実体とインストール直前を照合する。保存状態・履歴・通知・キャッシュも検収分類と対象SHA/assetに結び付け、再起動や配布元変更で通常扱いへ混入させない。異なるSHAへの無断代替やダウングレード・自動インストールは禁止。
- 正式昇格後は同じversionCodeかつ同じAPK実体なら導入済み同一版と認識し、再取得・再インストールを強要しない。同一code別実体は競合として安全停止。取消、head更新、削除、認証失敗・通信断、旧キャッシュ・既存データ移行も扱う。受信側でPRの現行状態や取消を独立確認できない場合は限界を明記し、未確認状態を承認済みと偽らない。
- 旧AppDate 0.9.4は非draftのAPKを通常候補に含め得る。新分類の実Release公開は、旧クライアントの誤取得を防ぐ運用または安全な配布境界が確立するまで禁止。今回の検証は匿名fixtureで行い、Forgeの本番検収Releaseや署名環境は変更しない。通常配送ゲート側の除外・正式昇格はForgeの後続工程として具体的な契約を渡す。専用サーバー・台帳・追加認証は極力不要とする。

### UI・操作イメージ（ユーザー承認済み、2026-12-02追加）

通常利用時の画面・一覧順・更新導線は極力変更しない。新規画面を常設せず、既存のアプリ詳細に検収版への入口を一つ設ける。以下は塞王戦を例にした目標イメージであり、版番号・SHA・文言は実データに従い、既存UIの部品や配置に自然に合わせる。

```text
塞王戦
導入版  0.3.1
最新版  0.3.1
状態    同一版
配布元  会社Forgejo（優先） / GitHub（予備）
[更新確認] [保存済みAPK] [検収版 1件]

検収版一覧
0.3.2  PR #4  履歴操作・PRUNE改善
配布元 / source 923b79b…
署名・ハッシュの確認状態
[取得して検収]

検収版インストール後
導入版  0.3.2（検収版）
最新版  0.3.1
状態    検収中

同一APKが正式昇格した後
導入版  0.3.2
最新版  0.3.2
状態    同一版
```

- 検収版入口はアプリ詳細内に限定し、候補がある場合は件数を表示。候補なしの場合は不要な操作欄を増やさない。ただし導入済み検収版や確認失敗の状態は隠さない。候補件数の取得は既存Release確認を再利用し、不要な通信を増やさない。
- 検収版一覧では版・PR番号・短縮source SHA・配布元・取得状態を簡潔に示し、完全SHAと検証詳細は必要時に確認可能とする。署名済みという配布元の主張とAPK実体の検証成功を区別し、取得前に成功マークを出さない。既存の取得・保存済みAPK詳細・標準インストーラを再利用する。
- 検収版導入後も「最新版」は通常配送版のまま。導入版に「（検収版）」を付け、状態を「検収中」とする。検収中を通常更新対象・旧版導入・異常な版後退として誤表示しない。実際の導入APKと検収記録を照合できる場合だけこの状態を確定し、外部インストール・記録欠落・実体不明は推測しない。検収取消・新しい通常版・別実体競合は適切に表示する。
- 同一APKの正式昇格を確認したら通常の「同一版」表示へ戻す。再取得・再インストールを要求しない。版・署名だけで同一バイト列と断定せず、検証済みハッシュ等の根拠を用いる。
- Android 6/7の小画面・横向き・既存の文字サイズで操作できること。上記の通常→明示検収→導入済み検収→正式昇格の4状態をfixture・UI回帰・実機検収手順に含める。通常利用者に検収専用トップ画面や設定を強制しない。細部のレイアウトは既存UIに合わせ、全面改修はしない。

### 完了条件
- GitHub/Forgejo両provider、通常版と検収版混在、検収のみ、旧prerelease互換、分類不正・欠落・競合、通常自動/一括/通知/代替の非干渉、明示取得、必須ハッシュ失敗、保存後改変、再起動、正式昇格同一実体、同一code別実体、既存設定/PAT/履歴保持を回帰検証する。
- API23/24/29/34の必要な検証、unit/lint、独立レビュー、CI、必要最小限のAppDate自身の検収APK配送まで進める。既存のAppDate検収配送経路・固定署名・applicationIdを維持し、AGENTSの版単調増加を遵守する。既存最新配布を確認して次版を決める。既存CIの再利用条件を維持し、無意味な重複ビルド/試験をしない。署名鍵の既存セキュリティ境界を緩めない。安全な配送が不可能なら理由を記録し停止。
- 設計、主要実装、回帰、レビュー等の工程ごとに同じDraft PRへcommit/pushし、進捗・実測・残工程を保存、remote照合する。P0/P1解消、P2修正または根拠記録。実機検収と明示承認までマージ禁止。名称AppDate Centerへの変更、下スワイプ、他のUI改善・既存別TODO、Forge側の実装・本番設定は対象外。

## 実機検収・明示承認（2026-11-30）
0.9.4/code21、配送head 44de8b0120af0a5de7e9f2b1151b94915a335b84。ユーザー実機報告：①上書き・データ保持、②未取得/保存済み整合、③一括取得完了（1/1、準備1、失敗0、保留0）、④詳細からOverlay更新、⑤会社Forgejo Forge Mobile 0.6.1/code11の通知・必須SHA256SUMS設定で更新、⑥AppDate自身の一覧欠落時拒否、確認済み既存機能は合格。取得中表示は写真未確認。ハッシュ不一致の実機試験、同一SHA代替・復旧はユーザー指示により後日、未検収のまま記録する。Nearby Games既知問題は別TODO。ユーザー『報告とまじおk』により今回の統合を承認。正式配送は検収済み同一APKを再ビルドせず昇格。名称AppDate Centerは後続。

PR #12 → #13 → #14 をmainへ統合済み。検収済みAPKを再ビルドせず [正式版 v0.9.4](https://github.com/xiaqui/appdate/releases/tag/v0.9.4) に昇格した。[昇格CI](https://github.com/xiaqui/appdate/actions/runs/46445162054) 成功。正式APKのSHA-256は検収版と一致。次工程は指示待ち。

## 旧作業記録（再実行禁止）：PR #14 保存状態整合・更新操作導線・受信APK完全性検証（2026-11-29）

推奨モデル：astra中。最新main・AGENTS・xiaqui/rin共通指示・PR #12/#13/#14のhead、CI、レビュー、配送を再取得し、既存PR #14を継続する。0.9.3/code20（確認時head 7c240d732d6dd4a72f7c2553dbe95e6b4d1a0e77）は配送済み、PR報告ではAPI23/24/29/34成功、独立レビュー未解決P0/P1/P2なし。完了済み実装を繰り返さない。

### 0.9.3実機検収記録
- ②限定PAT一括403の説明・個別登録導線、③PAT再入力なしの個別登録、④候補名・版・既存アプリへの追加・チェック表示、⑤選択と承認（ユーザーOK）、⑥Forgejo優先/GitHub予備の統合、⑦再登録候補0・配布元2件維持、⑧Forgejo APK取得・保存・上書き更新は合格。
- Forge Mobile 0.5.2/code8→0.6.0/code10。14:08両配布元確認成功、14:14 Forgejo Release APK保存、14:16導入0.6.0・同一版表示。旧GitHub版0.5.3も保持。一括取得後の2件更新準備完了通知も確認。
- ①全端末の既存設定・履歴保持、⑨同一SHAの予備元への障害時代替、⑩復旧後の優先元復帰、⑪既存機能の回帰は未完了。0.9.2でCA未追加Z3TCのTLS取得・Overlay更新成功、Z4TのTLS改善確認済み。wolf-chess確認失敗は既存別TODO。代替試験は同一SHAの配布物が両元に存在する場合に実施し、異なる版・SHAへの無断代替は禁止。

### 今回の追加修正
1. 最新APK保存状態の整合：14:08 Forgejo 0.6.0を最新と表示する詳細で「自動/一括取得：保存済み」だったが、14:13保存一覧で確認できたForge APKは旧GitHub 0.5.3。手動一括取得後14:14に0.6.0が追加された。旧版状態の残留等を疑うが原因未確定。実際の保存ファイル・選択中の配布物・package/署名/versionCode/SHAとの整合を調査し、未取得・保存済み・インストール待ちを正確に表示。配布元切替・同一SHA再利用・旧版保持・ファイル欠落・取得失敗を検証。
2. 更新導線：詳細画面の最新APKが保存済みかつ更新可能なら、保存一覧や長いReleaseタグを探さず直接APK詳細・標準インストーラへ進める操作を追加。未取得なら適切な取得操作へ案内。署名・版・ユーザー確認・Wi-Fi制限を維持し、自動インストールは禁止。
3. 一括ダウンロードの完了可視化：通知は正常だがアプリ内で終了が分かりにくい。既存集計領域等を利用し、取得中・完了・対象なし・一部失敗を区別し件数を表示。更新確認の集計と混同せず、トップに不要な常設進捗欄を増やさない。通知も維持。
4. API23/24/29/34で回帰検証、限定PAT・候補表示・重複防止・TLS・代替/復旧・署名・保存世代管理を維持。独立レビュー、CI、版単調増加、固定署名、必要最小限の新検収APK配送まで完走。実機検収と明示承認までPR #12/#13/#14はマージしない。後続課題は対象外。

### 追加必須：受信APKの完全性検証（Forge自動配送契約、2026-11-29）
- 現在のPR #14に追加する。Forgeの最新main TASK.md第1節、PR #24（確認時head 7317362f1dfa45fce8be65163ed1b3834c5e7c7e）、同headのdocs/FORGEJO_ANDROID_DELIVERY_JA.md「受信側の検証契約」を参照。main側配送文書は旧方式のためPR headの新契約を優先。Forge側は標準Actions Tokenで直接プレリリースを作成し、付随ファイルを先に、署名済みAPKを最後に添付する。送信側の実体再取得は必須でなく、受信側で照合する。Forge PR #24は未マージ、会社実環境未検収。
- GitHub/Forgejo共通の検証機構をActivityから独立して実装。同じReleaseのAPKと添付SHA256SUMSを既存配布元認証で取得し、保存したAPK実体のSHA-256を計算して正確なasset名の期待値と照合する。Forge契約はASCII一行、64桁小文字16進、半角空白2個、最終署名済みAPKの正確なファイル名、末尾LF。共通機構では複数APKの一意な対応も安全に扱う。入力サイズ上限、厳密な構文、重複asset/記載、危険な名前、別Release混入を検査。PATのorigin制限、TLS、Wi-Fi制限を維持し、追加PAT/Secret/認証操作を要求しない。
- 検証必須経路は一覧の存在だけで判定せず、信頼できる配布元設定等により明示的に識別し永続化する。Forge新方式の配布経路を必須にできること。既存Releaseとの互換性のため、一覧を提供しない旧経路は既存署名検証を維持するが、一覧が存在する場合の取得失敗・不正・欠落・重複・不一致を旧経路扱いに降格しない。必須経路で一覧が消失しても省略禁止。既存Forge旧Releaseの扱い、設定移行、必須化の境界を文書化し、安全な既定を設計する。
- 一致と既存署名/package/version/OS検証の成功後のみ更新準備完了・インストール許可。手動、自動、一括、通知、詳細画面、保存済みAPK、キャッシュ、再インストール、同一SHA代替の全経路で共通ゲートを適用。検証情報を配布元・Release/asset識別子・ファイル名・期待SHAと結び付け、インストール直前に実際に渡すファイルを再照合。旧キャッシュの未検証状態やファイル差替え、途中失敗、再起動で迂回させない。必須経路の失敗はインストール禁止、通知も成功扱いしない。検証済み期待値を安全に保持できる場合のオフライン再利用を設計し、照合不能なら停止。既存の保存世代・登録・履歴を無断削除しない。
- 同一SHA代替・復旧は既存の優先順位を維持し、別版/別SHAや検証なしへの降格を禁止。SHA256SUMSはAPKと一覧を同時改変できる主体への独立した真正性保証ではないため、既存署名検証を絶対に緩めない。通常UIに常設表示を増やさず、失敗理由は既存詳細・結果表示に統合。
- 正常、旧Release一覧なし、必須一覧なし、一覧取得401/403/404/通信失敗、不正構文、対象欠落/重複、複数asset、ハッシュ不一致、保存後改変、旧キャッシュ、再起動、全インストール入口、代替/復旧、署名不一致、GitHub/Forgejo認証境界をテスト。Forge契約fixtureを用いAPI23/24/29/34で回帰、独立レビューと最終headのCodexレビュー完了・未解決P0/P1/P2なしを確認し、新検収APK配送まで完走。会社実サーバーへの書込み・他repo変更・無断mergeは禁止。既存の保存状態/更新導線/一括取得表示修正も保持する。

### 旧作業記録（再実行禁止）：限定PAT・承認画面修正
0.9.3で実装・配送済み。上記②〜⑦の実機結果を正本とする。限定PATで一括列挙403の場合は保存済みPATで個別登録へ案内し、read:user・全repo権限を必須にしない。候補0件時は承認画面を出さず、候補の可視化と個別除外を維持する。

### 解決済み実機記録（対応不要）：VPN経由の通信警告（2026-11-29）
- Z3TCのWi-Fi運用中にモバイル通信の今回限り許可ダイアログが表示された。ユーザーの実機切り分けによりVPNが原因と判明。今回の修正対象から除外し、現行の安全側の通信制限を維持する。追加実装・再ビルド・再検証は不要。

### 後続順序（今回の実行対象外）
1. 統合版の実機合格・明示承認後に正式リリース。
2. astra中：既存セキュリティTODO（署名実行範囲・branch保護・一般配布非debug化）を独立PRで実施。設定変更は必要な権限と承認を確認。
3. sol中：名称・APK名のAppDate統一（applicationId・署名維持）、下スワイプ更新。
4. UI全面改修は別工程。更新対象上部・通常一覧固定順・アイコン・詳細の分離を基本とする。
5. Nearby Gamesの複数APK解析失敗とバリアント選択は別TODO。Issue #9、外部Intent、新OS対応等の既存後続課題も保全する。

後続工程は検収後に倫が現在の実行対象を切り替える。今回のWorkで先走って着手しない。

---


## 旧作業記録（再実行禁止）：起動時確認と一括集計の整合修正（2026-11-23）

**本節は旧作業記録。以下の旧PR #6・CIブロッカー・「現在のWork実行対象」記述は完了済みの履歴であり、再実行しない。** PR #4/#5/#6/#7はmain統合済み、正式v0.8.1公開済み。最新main、AGENTS.md、README.md、docs/HANDOFF_2026-11-22_JA.md、関連実装・テスト、xiaqui/rinの最新共通指示を再取得してから着手する。

### 背景・確認済み事実
- 旧プレリリース経由で正式v0.8.1を上書きした直後、トップに「成功7（更新1・同一3）／失敗1」と表示。Wi-Fi障害から復旧して一括確認を再実行すると「更新0・同一4」へ変化した。更新1件の対象は未特定で、AppDate自身と断定しない。
- 最終検収preview `store-preview-fa230d039ad8` と正式v0.8.1は同一APK（versionCode 13、同一SHA-256）。同じAPKを「新しい版」と誤判定していた証拠はない。versionCode・packageName・署名に基づく既存判定を維持する。
- 現行 `AutoUpdates.startup()` は `startupDue()` の15分抑制があり、`StoreActivity.onResume()` から呼ばれる。一括集計は `StoreActivity.checkAll()` / `batchSummary()` が `batch-result/summary` に文字列保存し、起動時自動確認では更新されない。自動確認が走っても古い集計が現在の状態に見える。

### 実装仕様
1. **起動時自動確認ONなら毎回確認**：15分経過条件を撤廃する。OFFなら自動確認しない。アプリの実際の起動・復帰のイベント境界を明示し、少なくとも新規起動とインストーラからの復帰で確認を実行する。単なる画面内再描画で無限再実行しない。既存処理中の多重要求は安全に一本化または順序制御し、実行中を理由に必要な最新確認が永久に失われないようにする。既存の定期確認スイッチ（初期OFF）とWi-Fi自動取得スイッチ（初期ON）は独立維持。
2. **手動・自動の集計を共通化**：両経路で「成功／更新／同一／失敗」を同じ判定・件数定義で計算し、完了後のトップ表示を最新の確認結果へ更新する。既存の「未導入・判定不能・複数APK・OS非対応」を更新件数に含めない。成功件数は更新・同一以外の成功状態も含み得ることを維持する。更新中・中断・通信失敗・部分成功を区別し、古い成功情報を最新結果と偽らない。
3. **集計の意味と鮮度を明示**：確認方法（自動／手動）、最終確認時刻、確認中・完了・失敗・未完了を明示する。保存済み集計の旧形式は安全に読み替えるか「前回の確認結果」と表示する。自動確認の完了時に画面へ反映するが、操作中のページ・スクロール・一覧の固定順を不意に変更しない。Activityライフサイクルとバックグラウンド更新によるUI競合を検証する。
4. **通信・データ保全**：通信断、GitHub API制限、認証失敗時に登録/PAT/Release履歴/保存APKを消さない。失敗は明示し、成功済みキャッシュは「前回」情報として利用可能にする。自動確認の連続起動でAPI呼び出しが増える点を踏まえ、既存の安全な通信・認証・中断制御を再利用する。無断インストール・新たな自動削除は導入しない。
5. **検証**：毎起動ON/OFF、15分以内の再起動、インストーラ復帰、実行中の再入、手動と自動の同一集計、導入旧版→更新、導入同一版、未導入、判定不能、部分失敗、オフライン→復旧、previewと正式が同一APKの場合、旧集計保存値からの移行をテスト。unit/lint、GitHub Actionsの既存verify/device（原則API 23/29/34）、独立レビューを実施。Work環境でSDK再構築や不要なAPK再ビルドを繰り返さない。
6. **Git/配送**：最新mainから新しい実装ブランチ・PRを作る。旧PR #6は再利用しない。既存applicationId・固定署名・minSdk23・設定/PAT/データを保持。異なるAPKを新規配送する場合はAGENTS.mdに従いversionCode/versionNameを増やし、必要最小限の検収用previewをReleaseへ1件配送する。SHA・署名・source SHA・OS検証結果を記録。**社長の実機検収と明示的マージ承認まではマージしない。**
7. **対象外**：全面UI改修、名称統一、下スワイプ、Issue #9、外部Intent、他repo変更。今回の集計と起動時確認に必要な最小限の表示変更のみ許可する。

### CI workflow の移行・実行範囲（追加確認 2026-11-23）
- 現行 `.github/workflows/android.yml` はpush監視対象とpreview配送条件が旧マージ済みブランチ `work/auto-update-notify` に固定されている。新しい実装ブランチでpush時にCIが自動実行され、検収用previewを配送できるように変更する。旧PR #6専用のpreviewタイトル・説明文も新PRに合わせ、旧ブランチへの誤配送を防ぐ。
- **通常CIのdevice matrixはAPI 23/29/34の3種類を維持**する。API 23/29/30/31/33/34/35の7種類は、手動 `full_matrix=true` または明示的 `[full-matrix]` の場合のみ。新ブランチ対応を理由に全OS検証をデフォルト化しない。
- verifyで署名済みAPKを一度生成し、deviceジョブは同一APKを再利用する既存構成を維持。ソース同一性を厳密に検証したCIのみの変更ではbundle再利用可能とし、ソース変更時は古いAPKを使い回さない。旧ブランチ名を参照する再利用候補の検索も、新ブランチで正しく機能するよう確認する。
- 新ブランチのpushで3OS CIが起動すること、手動7OS指定の選択、preview配送条件、誤配送防止を検証する。既存のversionCode単調増加・署名・Releaseゲートを緩めない。

### 追加優先：同一APKの配送時はdevice再試験を省略（2026-11-23）
- PR #12 のrun 45060907909ではverifyとAPI 23/29/34 deviceが成功。その後、アプリソース非変更の配送headでverifyはskip・bundle reuse成功にもかかわらずdevice 3件が再実行された。**この無駄を以後省くよう、論君はPR #12の `.github/workflows/android.yml` 自体を修正する。記録だけで終わらない。**
- 再利用元runの署名済みAPK bundleのSHA-256・署名・versionCode・source identityと、対象APIのdeviceジョブ成功結果を照合し、検証用スクリプト・baseline・OS matrix・テスト条件が同一である場合、device 3件をskipする。単にverify成功だけでdevice合格とみなさない。元runの実際のジョブ成功と条件一致を確認する。
- deviceがskipでも、上記再利用ゲートを通った場合に限りpreview配送を許可する。ソースや検証条件が変わった、検証済みrunが見つからない、artifact期限切れ、照合不能、明示的再検証／full_matrix指定の場合はdeviceを実行（または安全側で停止）。既存の3OS通常／7OS明示指定を維持。
- APKを再ビルドせず、同じAPKの同じOS検証を繰り返さず、既存のRelease版・署名ゲートを緩めない。検証結果の再利用元run ID、APK digest、OS別成功、skip理由をActions summaryに記録し、正常配送を一度実証する。**新たな検証なしにテスト成功と偽装しない。**
- この改善はPR #12の追加作業。社長の実機検収・マージ承認までPRはOPENを維持する。

### 完了条件
- ONで15分未満の再起動を含め起動ごとに確認し、OFFでは開始しない。
- 手動／自動の完了結果が同じ定義で集計され、旧「更新1」が根拠なく残り続けない。
- 途中失敗・通信断でも古い結果を「現在」と誤認させず、既存データを保持する。
- テスト・CI・レビューと必要な検収APK配送まで実施し、PRを実機検収待ちで止める。

### Z4T Android 7：APK取得・Wi-Fi待ち判定の実機不具合（2026-11-24、要原因調査）

- **実機事実**：Z4T（Android 7）でAppDate 0.8系を試験。GitHub repo取得12件・登録追加7件・APK履歴確認12件は完了する一方、初回更新確認は**成功0／失敗7／再試行7**。全repoで導入版・最新版が未確認となる。旧版でもAPK取得の「通信・ファイル読取失敗」が発生していたとの報告があるため、PR #12固有の退行と決めつけない。
- **詳細画面の一次証拠**：`xiaqui/appdate` で「今回の確認 2026/11/24 00:37：成功」「最終成功 2026/11/24 00:37」、しかしAPKは「未解析・判定不能」。同画面に **「自動／一括取得：Wi-Fi待ち・通信切断のため取得を保留しました。」** と表示。トップの「失敗7」と個別の「成功」の意味の差も確認する。
- **再試行後**：トップは再び「成功0／失敗7」、各行「確認失敗」、導入・最新とも未確認。ユーザー報告ではWi-Fi接続中で自動取得設定ON、Chromeでは同じRelease APKをダウンロードできる。**Wi-Fi判定誤り／転送失敗の誤分類／APK取得のリダイレクト・TLS・読取失敗**をログとコードで切り分ける。現時点で原因は未確定。
- **比較対照**：Z3TC（Android 6）ではrepo・APK履歴取得成功、初回更新確認は成功6／再試行1。Z4Tのみ全件失敗。Android 6/7一般の非対応と推定しない。
- **調査指示**：`AutoUpdates` のWi-Fi判定・転送中callback、APK解析/Asset取得、通信例外の表示への変換を調査。Android 7のネットワーク状態API・権限・タイミングを重点点検し、GitHub API取得成功とAsset取得失敗を分けて扱う。必要なら**トークン・署名付きURL等の秘密を含まない**診断ログを追加。原因が確認できるまで推測で通信制限を解除しない。
- **別件セキュリティ**：Z3TC/Z4Tの初回導入時、PlayプロテクトがRelease Storeを「ユーザーの許可なく有害な可能性があるアプリをインストールする可能性」と警告し、Z4Tでは導入後にアンインストール要求も表示。スキャン一時OFFで導入できたが、**誤検知と断定しない**。APKインストールのユーザー同意・権限・署名を点検し、必要ならGoogleへ審査依頼。保護機能の恒久OFFを解決策にしない。
- **作業境界**：今回の検収結果を保存するためのTODO。PR #12は実機検収待ちでマージしない。原因調査と修正は別途着手し、変更時は既存署名・データ・Wi-Fi制限を保持し、API 23/24/29/34の適切な試験とZ4T再検収を要求する。

### PR #13 継続実装：旧AndroidのTLS信頼互換性修正（2026-11-28、着手承認済み）

- 0.8.4実機検収：Z4Tでは手動・自動とも「APK転送先・TLS」で失敗。ISRG Root X1導入済みZ3TCでは取得成功、未導入の別Z3TCでは全件失敗し、同端末への証明書追加後に成功へ転じた。Z4Tは同証明書追加後も同じTLSエラー。ユーザー報告に基づく実機結果であり、Z3TCのCA不足は強く支持されるが、Z4Tの直接原因と配信先チェーンは未確定。上記旧Wi-Fi仮説を今回のTLS失敗の確定原因としない。
- PR #13の最新head、targetSdk、実際の配布variantのManifest/Network Security Config、API23/24のTrustManager、リダイレクト先の証明書チェーンと例外原因を確認する。Android 7でのユーザーCA信頼既定値の変更を重点調査する。
- 公式ISRG Root X1の同梱を含む安全な恒久対策を実装する。公式配布元と証明書fingerprintを照合し、必要な信頼範囲に限定してシステムCAと併用する。API23ではNetwork Security Configだけでは効かない点を考慮し、安全な互換実装を検証する。証明書・ホスト名・有効期限検証を無効化しない。全ユーザーCAの無条件信頼、trust-all、HTTPへの降格は禁止。端末への手動CA導入を前提にしない。
- GitHub API/Asset/redirectとForgejoの通信設計で互換性を確保し、別originへのPAT漏洩を防ぐ。会社Forgejo対応Workと重複修正を避け、PR #13をTLS修正の正本として依存・統合順を明示する。既存PR #12/#13の成果、Wi-Fi制限、署名、登録・履歴・設定を保持する。
- API23/24で追加CAなしの正常チェーン、未知CA・期限切れ・ホスト名不一致の拒否、リダイレクト、手動/自動取得を検証し、通常API29/34回帰、独立レビュー、固定署名の新規検収preview配送まで完走する。実機ではZ4TとCA未導入状態のZ3TCで取得成功を確認する。既存CAを無断削除しない。CI成功を実機成功とみなさず、明示承認までマージしない。
- 状態：0.8.4診断結果取得済み、恒久修正未着手。会社Forgejo対応と並行可能。Work指示は「TASKのPR #13 TLS互換性修正を完走」。

### 実機検収で確認した表示改善候補（TODO・現PR #12の実装対象外）

- **前回の集計結果の鮮度表示**（2026-11-23、Android実機で確認）：AppDate 0.8.1→0.8.3へ自己更新した直後、トップに前回の「更新4件」が一時表示された。その後、15:07の起動時自動確認完了で「更新3件・同一1件」、AppDate自身は「導入0.8.3→最新0.8.3 同一版」に更新された。確認完了後の判定は正常。表示切替前のキャッシュが最新結果と誤認される余地がある。
- **希望仕様**：保存済み集計を表示する間は「前回の確認結果」と明示し、可能ならその確認時刻を併記する。新しい自動／手動確認中は前回結果を保持しつつ「確認中」と区別し、完了後に最新の集計へ置き換える。失敗・中断時にも前回結果を現在の結果と偽らない。
- **実装前確認**：PR #12の現行UIに既にある「自動確認（保存済）」「確認中」等の表示を実機で再確認し、既存実装と重複しない最小変更に絞る。確認完了前後のスクロール位置・一覧順・登録/PAT/保存APKを維持。テストは自己更新直後の旧集計→自動確認完了の遷移を含める。
- **扱い**：検収中の観察に基づくUX改善候補。**PR #12の修正完了・マージ判断とは分離**し、別途承認されたときに実装する。今回の現象だけで判定ロジックの不具合とは断定しない。

---

## 旧作業記録（再実行禁止）：会社Forgejo対応（2026-11-28）

ユーザー承認により、PR #12/#13の実機検収と独立して着手可能な新規タスクとする。上記既存タスクの「唯一」は従来の起動時確認タスク内の範囲を指し、本節の明示的な並行着手を妨げない。Workへの指示は「TASKの会社Forgejo対応を完走」。既存PRの再実装・無断マージは禁止。

### PR #14 0.9.0 実機検収追加修正（2026-11-28、優先）

- BIGでForgejo owner sugiのrepo取得2、候補1、保留1（xikobanはAPK配布履歴なし）、配布元1件承認を確認。Forge Mobileは既存GitHub行に統合され、Forgejo優先・GitHub予備、双方の確認成功を実機確認。organization権限なしで登録成功との検収経過。取得・更新・障害時代替の合格は未確認。
- 承認後の起動時確認は成功7／失敗1。Forge詳細では双方の確認成功にもかかわらず「同じversionCodeのAPK内容を配布元間で確認できません。自動取得を停止しました。」と表示。SHA不明と実際の不一致を区別し、原因をコード・実APKで調査する。独立ビルドでは同一versionCode・同一署名でもSHAが異なり得る。
- 同一packageName・署名互換・同一versionCodeの異なるAPKは、競合内容を明示し、ユーザーが明示的に優先配布元の候補を選択できるようにする。SHA不明を一致とみなさず、未承認の競合候補の自動取得を禁止。障害時に同一APKとして代替する場合のSHA一致条件は維持する。署名不一致・ダウングレード防止は緩めない。既存の優先順位設定と競合解決の関係を明示する。
- 競合・通信失敗で既知のアプリ名、対応OS、導入版、履歴、保存APKを失わない。「配布なし」と競合・照合不能を区別し、配布元別確認成功と全体の選択失敗を区別する。「登録が確認中に変更されました」の表示も確認し、承認後の再確認競合や古い結果の上書きを防ぐ。
- Forgejo登録結果（repo取得数、保留理由等）は登録操作時の結果画面に限定し、トップへ常駐させない。既存の固定順・簡潔なトップを維持する。
- PR #14の既存実装・CI成果を保全し、PR #13 TLS修正と依存順を調整する。0.9.0のversionCode 17を踏まえて新規配送版の単調増加を守る。競合、SHA不明、明示選択、同一APK代替、復旧、表示保持、登録中の確認競合を回帰検証し、独立レビュー・CI・検収APK配送まで進める。実機検収・明示承認までマージしない。
- 状態：登録・統合・優先順位は実機確認済み。更新判定・UI要修正。TLSは別途PR #13で調査着手のWork報告あり、実装push未確認。利用枠回復後は保存済み成果を再取得して継続し、完了済み工程を再実装しない。

### 目的・初期仕様
- GitHubと自社運用ForgejoのRelease APKを同一AppDateで登録・確認・取得・更新できるようにする。Codeberg等にも展開できる汎用Forgejo接続とし、会社固有URL・認証情報は公開repoに記載しない。初期対象はRelease AssetのAPKのみ。Actions Artifact、Package Registry、移行・mirror操作は対象外。
- 接続先設定でGitHub/Forgejoの種別、サーバー基底URL（サブパス含む）、認証を管理する。GitHub既存設定はそのまま利用可能とし、Forgejoはサーバー・アカウント単位のPATを一度登録する。公開repoは可能なら認証なし、非公開repoは適切な読取権限で利用。URL入力による手動登録と、認証後のアクセス可能repo自動取得（ページネーション、APK配布履歴による既存フィルタ相当）を提供する。自動登録失敗でも既存登録を削除しない。
- アプリと配布元を分離する。アプリの同一性はAPK実体のpackageNameと署名証明書の一致（既存の署名互換判定を維持）で確認し、versionCodeは版の比較に用いる。配布元はprovider＋正規化したサーバー基底URL＋repository IDで識別し、Release/Asset IDも配布元で名前空間を分ける。repo名だけで統合しない。既存GitHub登録・認証・履歴・保存APKを非破壊移行する。

### PAT登録からのowner指定・一括登録／統合
- Forgejo接続先URL・PAT・対象owner（ユーザーまたは組織）を設定し、PAT登録後に対象owner配下のアクセス可能repoをページネーション込みで自動取得する。ownerは設定可能とし、会社固有のowner名・URLをコードや公開文書に固定しない。対象owner指定時は他ownerのrepoを混入させない。既存GitHubの自動登録は維持する。
- 対象owner配下が移行repoのみの場合も、APK配布履歴の有無とAPK実体のpackageName・署名を確認する。既存GitHub登録と一致するものは配布元追加候補、未登録の適格repoは新規登録候補、未解析・不一致・取得失敗は保留として区別する。repo名の一致だけでは統合しない。
- 候補をまとめて提示し、一括承認（個別除外可能）で既存アプリにForgejo配布元を追加し、Forgejo優先・GitHub予備に設定できる。承認前に優先順位を変更しない。既存の手動設定を再取得で上書きせず、重複登録しない。登録後は既存の初回更新確認フローへ接続する。
- owner指定、組織/ユーザーの列挙、ページネーション、部分失敗、同名異署名、一括承認・個別除外、再取得時の冪等性と既存優先順位保持を検証する。

### 複数配布元・移行・障害時フォールバック（初期対応に含める）

#### 2026-11-28 再レビューで補足した安全条件
- 同一versionCodeの代替取得は、API提供digestまたは一時取得したAPK実体から計算したSHA-256が一致した場合だけ許可する。digest未提供を同一と推測しない。内容不明・不一致は競合として自動選択を停止する。
- 認証失効時も承認済み予備元へ代替できるが、失敗元と認証エラーを明示し、配布元が全て成功したように表示しない。障害や認証失効を理由に保存済み優先順位を書き換えず、復旧後の次回確認で通常の版・順位規則へ戻す。
- 配布元解除は取得対象から外す操作とし、配布元別履歴・保存APKを削除しない。再承認可能にする。接続設定/PAT解除と、アプリからの配布元解除を分離する。
- Forgejo自動列挙は `/api/v1/user/repos` 相当をページングしてownerを厳密に絞るため、原則 `read:user` と `read:repository` を要求する。手動repo URL登録は `read:repository` だけでも利用可能にする。PAT scope不足を「配布なし」と扱わない。
- APIとAssetは登録した同一HTTPS origin（サブパス含む）だけを許可し、API redirectを拒否する。PATをredirect先・他originへ転送しない。会社サーバー固有値は公開記録へ残さない。
- 検収APKの統合順はPR #12 → PR #13 → 会社Forgejo対応とし、PR #12/#13の機能と通信診断を失わない。各PRの実機検収・明示承認前にmergeしない。
- 一つのアプリに複数の承認済み配布元と優先順位を保持する。例：IP Messengerの既存GitHub配布から会社Forgejoへ移行する際、同一packageName・同一署名のAPKを確認してForgejoを追加し、Forgejoを優先、GitHubを予備に設定できる。逆方向への一時切替も可能。初回の配布元追加・統合・優先順位変更はユーザーの明示操作とし、未承認の配布元への自動切替は禁止。
- 更新確認では承認済み配布元を確認し、既存のRelease選択・OS適合・署名検証条件を満たす候補のうち最大versionCodeを優先する。同一版かつ同一APKなら優先順位の高い配布元から取得する。Forgejoにだけ新版があればForgejo、GitHubにだけ新版があればGitHubを利用する。版名や公開日時だけで新旧を判定しない。
- 優先配布元の通信障害・認証失効・Asset取得失敗時は、承認済みの予備配布元から安全に確認・取得できる。同一版の取得代替はAPK SHA-256一致を確認し、復旧後は通常の版・優先順位ルールへ自動復帰する。障害で設定済み優先順位を書き換えない。既知の新版より古い候補しか確認できない場合は新版の存在と取得不能を表示し、勝手に古い候補へ切り替えない。導入版より古い版への自動ダウングレードは禁止。Wi-Fi制限・ユーザーによるインストール承認は全経路で維持する。
- 同じpackageNameでも署名不一致なら統合・更新候補化しない。同じversionCodeでAPK内容（SHA-256）が異なる場合は競合として明示し、自動取得・更新対象の選択を停止してユーザー確認を求める。未解析・照合不能の候補を一致とみなさない。
- トップ一覧・更新件数・通知はアプリ単位で一件にまとめ、既存の固定順を維持する。詳細画面で承認済み配布元、優先順位、今回の確認/取得元、配布元別の確認結果・時刻・障害を表示し、手動で優先順位変更・配布元追加/解除が可能。片方の障害でも他方の成功を失敗扱いにしないが、全配布元確認済みと偽らず部分確認を明示する。
- 過去のReleaseと保存済みAPKは配布元をまたいで同じアプリの履歴として参照でき、元の配布元情報を保持する。同一APKは重複保存を避け、既存の世代保持方針を維持する。配布元追加・切替・解除や一時障害だけを理由に既存履歴・保存APKを削除しない。
- provider別のrepo列挙・Release/Asset API・認証・ダウンロードを分離し、APK解析、署名照合、保存、更新判定、Wi-Fi制限、通知、標準インストーラ、集計を共用する。Forgejo APIの実際のバージョン差・認証・private asset・redirect仕様は実装前に確認する。PATを別originへ転送せず、TLS検証を無効化しない。社内CA等が必要なら安全な信頼設定を別途提案し、平文認証を既定にしない。ログ・通知・CIに秘密や社内URLを出さない。
- UIは既存の更新エリア・固定順一覧を維持し、登録・認証画面に必要最小限の接続先選択を追加。配布元の識別は詳細画面中心とし、トップに余計な進行表示を増やさない。サーバー障害は接続先ごとに分離し、他サーバーの更新確認を継続する。

### 実装・検証・配送
- 最新main、PR #12/#13のhead・差分・検収状況、AGENTS、README、関連コード、xiaqui/rin共通指示を確認。xiaqui/forgeのForgejo API・認証実装は参考にしてよいが別repoは変更しない。新規独立ブランチ/PRで進める。未マージPRの機能を検収APKから失わないよう必要な依存関係を明示し、統合順を記録する。既存PRの承認・マージを代行しない。
- GitHub回帰、Forgejo公開/非公開、複数サーバー、同名repo、改名、複数asset、認証失効、部分失敗、リダイレクト、署名不一致、旧データ移行、Wi-Fi制限、Android 6/7の通信診断をテスト。複数配布元についてはGitHub→Forgejo移行、Forgejo障害→GitHub代替→Forgejo復旧、双方の新版/旧版差、同一版同一APK、同一版異内容、署名不一致、未承認配布元、部分確認、履歴保持、通知・件数の重複防止を追加検証する。会社サーバーへ接続できないCIではmock/fixtureを使い、実接続合格と偽らない。実機では会社Forgejoの登録・取得・上書き更新とGitHub混在を確認する。Z4TのGitHub障害は別タスクとして診断結果を保全する。
- minSdk23、既存applicationId・固定xiaqui署名を維持。通常CI API23/29/34に加え今回の通信関連はAPI24も確認。独立レビューとP0/P1/P2解消、既存の安全な署名・CI再利用・版単調増加規約に従う。検収用previewは必要最小限の1件をGitHub Releasesに配送し、SHA・CI・署名・検収手順を報告する。実機検収と明示承認までマージしない。
- 会社Forgejoの実URL・バージョン・証明書構成・PAT権限は未確認。実装時に安全に確認し、必要な実機設定だけユーザーに依頼する。未確認事項を推測で固定しない。

状態：仕様登録済み・実装未着手。PR #12/#13の検収と並行実施可。

## 過去の作業記録（以下は履歴。新規実行しない）

## 最優先ブロッカー：PR #6 Actions device全滅の根本修正とCI無駄削減（2026-11-22）

**この節を先に完走してから、下記の既存PR #6実装・実機検収タスクに戻る。別PRを作らず、既存ブランチ `work/auto-update-notify` とPR #6を更新。実機合格前のmerge禁止。アプリ本体の機能・データ・署名・applicationIdは変更しない。**

### 現状と確実な手掛かり
- `52bc46e` のActions run `44992026161` はverify成功、device（API 23/29/34）失敗。先行run `44991601777` もverify成功・device 7件失敗。previewはdevice依存で配送されない。過去run `44990807656` のverify失敗は別の既修正問題。**最初に各runの失敗ログ本文・終了コード・該当コマンドを取得し、推測で修正しない。**
- `.github/workflows/device-checks.sh` 最終行が `grep 'versionCode=12 '` に固定されているのに、`app/build.gradle.kts` は **0.8.1 / versionCode 13**。これは少なくとも確実な不整合。さらに `gradle connectedDebugAndroidTest` が配送APKと別にビルド・インストールし、署名・同一APK検収を混同する危険がある。**ログで最初の失敗点を確認**し、最終行だけ直して終わりにしない。
- `.github/workflows/android.yml` はverify→device→previewで、workflowの修正ごとにverify（unit/lint/build/署名検査・Release全件APK比較）とエミュレータを再実行する。通常device matrixは **API 23/29/34（Android 6/10/14）** とする。

### Workへの実行指示
1. 最新 `xiaqui/rin` README/PERSONAL/STYLE、当repo AGENTS/README/TASK、最新main、PR #6 head、workflow、device-checks、release scripts、run 44992026161/44991601777の**失敗ログ本文**を確認。既存成果とSHAを保全。GitHub上の最新状態を優先し、無駄なAndroid SDK構築・ビルド環境再構築をしない。
2. device全失敗の**共通原因をログで特定**し、環境・テスト・アプリのどの段階か切り分ける。特に固定versionCode=12、旧版0.4.2からの上書き、`gradle connectedDebugAndroidTest`、installDebugによるAPK差し替え、adb reboot後の起動待ち、スクリーンショット抽出、Android 14の権限/計装差を検証。失敗原因ごとに最小修正し、テスト結果を偽装・skipして緑にしない。
3. **CIを用途別に分離**：ソース/ビルド設定変更時のみunit/lint/署名済みAPK生成・メタデータ/版検査を実施し、SHA-256・source SHA・applicationId・versionCode・署名fingerprintをmanifestとして成果物に保存。deviceスクリプトやworkflowだけの変更時は、**同じソース・同じ署名の既存成功済みAPKとmanifestを再利用**してdeviceを実行できる明示的な経路を設ける。workflow_dispatch等でrun ID / artifact IDを指定する方式でもよいが、参照元runの成功、コミットのソース同一性、SHA-256、署名、版を検証し、不一致なら停止。期限切れ・不明・権限不足なら再利用せず安全に停止または明示的な再ビルドに切り替える。既存APKと異なるソースの混用は禁止。
4. **テスト段階の無駄を削減**：通常deviceはAPI 23/29/34のみ。全OSマトリクスは必要時の手動/リリース前検証に分離。成功済みdeviceジョブは同一runのfailed jobs再実行で再利用し、workflow変更時も不要なverifyを回さない。Gradleの重複ビルドを減らし、deviceはverifyで生成した**そのAPK**の上書き・データ保持を検証。計装用APKの別途ビルドが不可避なら明示して区別する。失敗時はどの段階で止まったか要約を残す。Artifactの保存期限と容量に注意し、ReleaseをCIキャッシュ代わりに乱発しない。
5. **版検査を堅牢化**：固定versionCode/versionName/APKファイル名の重複記述を極力排し、GradleとAPK実体から動的取得。公開済みReleaseの版照合はpackageName・署名・versionCode・APK SHAを確認し、ページネーション、過去Asset取得失敗、同名異内容、異なるapplicationIdを安全に扱う。毎回全Release APKをダウンロードする方式は廃止・最小化し、必要な最新/最大版の信頼できるメタデータまたはキャッシュと整合性検証を設計。失敗を無視して配送しない。**0.8.1 / code 13を根拠なく再度上げない**。異なるAPKを新規配送する場合だけAGENTSの単調増加規則に従う。
6. 修正を段階的に検証する。最初に失敗した1台（API 23等）の原因を解消し、その後API 23/29/34を通す。deviceだけの変更で再ビルドを繰り返さない。必要なrunのみ起動し、同一原因の失敗が続くときは停止してログ解析へ戻る。GitHub Actionsでverify/device/previewの結果、APK SHA、所要時間・重複ジョブ削減を確認する。
7. previewは**検収用APKを必要最小限の1件のみ**、すべてのゲート通過後に既存経路で配送。過去の公開Assetを上書きしない。検収APKとCI検証APKのバイナリ同一性を証明し、Release URL、SHA-256、署名、source SHA、versionCode、API別結果、実機検収項目、残課題をPR #6/README/作業記録へ記載。**社長の実機合格・明示的merge承認までPR #6はOPEN。**
8. 独立レビューを実施しP0/P1を解消。新機能、UI改修、Issue #9、別repo変更を混ぜない。作業途中で止まる場合も再開可能な状態と具体的な未完了事項を残す。

**完了条件：** 原因をログと修正差分で説明できること、API 23/29/34のdevice成功、verifyの不要な再実行を回避できる再利用経路の実証、検収APKの正しい配送、PR #6未マージ。単にテストを減らして成功扱いにするのは不可。

### 2026-11-22 実施結果

- run `44992026161` / `44991601777` は全OSとも計装、再起動、スクリーンショット、0.4.2上書き、`upgrade-sentinel`保持まで成功し、最後の固定値 `versionCode=12`だけが0.8.1/code 13と不一致で終了コード1になっていた。Android 14固有障害やデータ消失ではない。
- verifyで署名済み本体APKと計装APKを一度だけ生成し、source SHA/ソースidentity/applicationId/version/証明書/SHA-256/sizeをmanifestへ保存する。deviceはGradleを実行せず、この本体APKそのものを導入・上書き検証する。版確認はmanifestの実値を使用する。
- 通常matrixをAPI 23/29/34へ限定。run `44993297128` はverifyと3OS deviceが成功。run `44993805366` はworkflowだけの変更に対してrun `44993297128`のbundleを再利用し、`verify=skipped`、`reuse=success`、API 23/29/34 device成功を確認した。
- 公開版照合は毎回全APKを取得せず、既存0.8.0最大code 12のRelease digest台帳と、今後添付する小さいmanifestをページネーション取得する。applicationId・証明書・versionCode・APK SHAが不整合なら配送を停止する。
- 検収APKは0.8.1/code 13、source `cd92f9a5e7b30c10c0c4ca863fa5aa857f2238ad`、APK SHA-256 `28cc3ebe4dc65bd38928652cc6c6e53f9cc7c65888266c52ea0b6bc7d752d864`、証明書SHA-256 `dcfd2c8122274ec4148473c96b1853989c8d22e58e445d6ec4889ad5b34dffb2`。run `44994826850`で同bundleを再利用して3OS成功後、Release再取得・バイト一致まで確認し、`store-preview-fa230d039ad8`へAPK 1件と検証manifestを配送した。PR #6は実機検収・merge承認待ちのままOPENとする。

## 旧作業記録（再実行禁止）：既存PR #6 自動更新機能＋Issue #8 個別設定の統合・検収APK配送

**社長の2026-11-21承認：PR #6の自動更新本体とIssue #8の3つの独立ON/OFF設定を、一連の作業として既存PR #6に仕上げる。実機検収前にmergeしない。** PR #4/#5/#7はmainへ統合済み。完了済み機能を再実装しない。正式repoは `xiaqui/appdate`。旧名 `xiaqui/artifact` のURL・remoteを作業先にしない。

1. 最新 `xiaqui/rin` README.md / PERSONAL.md / STYLE.md、当repo AGENTS.md / README.md / TASK.md、Issue #8、PR #6の最新head・差分・レビュー・CI・既存作業記録、最新mainを取得する。originとGitHub repository IDを照合し、旧branchの成果・テストを保全する。**新しいPRを作らず既存PR #6を更新**し、mainのPR #4/#5/#7を安全に取り込む。古いhandoffやPR本文の旧URL・旧SHAを現在地とみなさない。
2. PR #6で実装済みの起動時更新確認、約6時間ごとのバックグラウンド確認、Wi-Fi限定APK自動取得、更新準備通知と通知からの操作、手動一括取得、APK検査・保存管理、導入済み版照合、対応minSdk表示を、最新mainに適合させて検証・修正する。既存の初回PAT登録→APK配布repo自動追加→初回確認→トップ遷移を維持し、初回フローを二重実行しない。サイレントインストールは禁止し、インストール最終確認はユーザー操作とOSに委ねる。
3. **Issue #8を同じPR #6に実装**し、設定に以下3項目をそれぞれ独立したスイッチとして設ける。
   - 起動時の自動更新確認：初期値 **ON**
   - バックグラウンドの定期更新確認（約6時間ごと）：初期値 **OFF**
   - Wi-Fi接続時のAPK自動取得：初期値 **ON**
   起動時と定期確認は独立制御。定期OFF時はJobScheduler等の予約を解除し、ONで適切に再登録。自動取得OFFでも更新検出・一覧・手動ダウンロードは維持。自動取得ONでもWi-Fi以外ではダウンロードしない。旧版の「自動更新全体の一時停止」設定との優先順位・移行、既存設定値の保存、再起動・プロセス再生成後の保持を検証し、ユーザーの明示的なOFFを初期値で上書きしない。バックグラウンド制約・権限・通知はAndroid 6〜10で安全に扱う。
4. 自動確認・自動取得・手動確認・初回PAT登録の同時実行、通信断、Wi-Fi切替、GitHub API制限、認証失効、複数repo、容量不足、再試行、通知タップを検証する。APKの実体・packageName・versionCode・署名・出所IDを確認し、署名不一致や未検証APKをインストール可能と誤認させない。PAT・登録・Release履歴・既存保存APKを消さない。秘密をログや通知に出さない。既存の保存上限・自動整理方針と競合する場合はデータ保全を優先し、無断削除を導入しない。
5. Android API 23〜29を対象にunit/lint/必要な計装テストを追加・実行し、GitHub Actionsで固定署名・API 23/29・旧版からの上書きとデータ保持を確認する。独立レビューでP0/P1/P2を修正・再レビューする。Work内でAndroid SDKを再構築して利用枠を浪費せず、既存Actionsを優先する。CIが失敗したら環境要因と実装不具合を分離して報告する。
6. 最新head由来の**検収用preview APKを必要最小限の1件**、既存GitHub Releases経路で配送する。applicationId、versionName/code、minSdk、source SHA、APK SHA-256、署名証明書SHA-256、上書き可否を記録し、PR #6とREADME/作業記録を更新する。旧名URLや過去APKを最新成果物として再利用しない。
7. 社長へ実機検収項目を絞って提示する：①既存データ保持の上書き、②起動時ON/OFF、③定期OFFで予約されないこととON時の動作、④Wi-Fi自動取得ON/OFFとモバイル通信での抑止、⑤更新準備通知からの操作、⑥手動確認・手動取得・既存登録/PAT/保存APK保持。実機でしか判断できない項目とソース・CIで確認済みの項目を区別する。**社長の実機合格とmerge承認（まじおk）までPR #6はOPENのまま保持**する。
8. Issue #9のPython資産取得、下スワイプ更新、アプリ名/AppDateへの全面名称統一、UI全面改修、別repoへの変更、新規機能は混入させない。Issue #8はPR #6での実装対象として参照し、完了後に重複する未着手TODOを残さない。

## 2026-11-21 実機検収で確定：未導入アプリは更新扱いしない（PR #6への小修正）

社長の実機で、未導入の OctoDroid Debug（「未導入 → 最新 4.6.15」）を登録中は集計が「更新1」、登録削除後は「更新0」になった。未導入アプリが更新件数に含まれる挙動を修正する。**画面構成・表示文言の全面改修は後工程に回す。**

1. 更新件数・更新対象の抽出・一括ダウンロード対象・自動取得・更新準備通知・バックグラウンド処理では、**端末に導入済みで、かつ導入版より新しい配布版が確認できるアプリだけ**を「更新あり」と扱う。未導入は更新件数に含めない。
2. **未導入アプリはユーザーがそのアプリのインストールを明示的に開始するまで、APKの自動取得、更新通知、自動インストール誘導、一括更新処理の対象にしない。** 登録・Release情報の参照・一覧表示と、ユーザーによる個別の明示的なダウンロード／インストール操作は維持する。
3. 導入状態不明・版比較不能・署名やpackageNameの照合不能を安易に「更新あり」としない。既存登録・PAT・保存APK・履歴を保持する。
4. 現行PR #6の実装・テストを調査し、必要最小限の集計／対象判定修正と回帰テストを同PRに追加する。未導入のみ、導入済み旧版、同一版、導入状態不明、複数APK、登録削除後の再集計を確認する。既存CI・検収APKの方針、**実機合格前にmergeしない**条件を維持する。

## 2026-11-22 実機検収追加：Android 14導入判定修正とAndroid 6〜最新OSの継続対応

**方針：AppDateは配布・更新の共通基盤。minSdk 23（Android 6）を維持しつつ、新しいAndroidにも対応する。実機で確認できるのはAndroid 6〜10とAndroid 14のみ。11〜13および15以降はエミュレーター／CIで補完し、実機未検証と明記する。最新OSの正式対応範囲は調査・検証結果に基づき決定し、未検証の動作を保証しない。**

### A. PR #6マージ前の優先修正（P1候補）
- **再現手順（Xperia Ace III / Android 14）**：旧AppDateでPAT登録→一括更新確認→AppDate自身だけ0.8.0へ上書き→AppDateのアプリデータを削除→PAT再登録・自動repo取得・更新確認。IP Messengerは実際には導入済みだが「導入 未確認／判定不能」。AppDate経由でIP Messenger 0.5.1をインストールするとOSは既存アプリへの更新として扱い、重複アプリはできず、AppDateで再確認しても「未確認」のまま。Forge／OctoDroid／Overlayはこの端末には未導入。AppDate自身は導入済みと認識する。
- Android 11以降のパッケージ可視性制限、現行targetSdk・Manifestのqueries、PackageManager API、Release APKからのpackageName取得・保存台帳との照合、初回PAT登録後の判定、更新確認後の再判定を調査する。**原因を決めつけず**ログ・テストで特定する。
- 導入済み／未導入／未確認を厳密に区別する。未確認を未導入や更新ありとして扱わない。導入済み旧版のみ更新対象とし、未導入・未確認は自動取得／通知／一括更新から除外。ただし未確認を放置して更新を見逃す問題を解消し、判定不能時は再確認可能にする。
- Android 14でIP Messenger導入済み→0.5.1同一版、未導入のForge等→未導入、AppDate自身→導入済みを正しく判定することを実機検収条件に加える。既存のAndroid 6〜10を回帰させず、既存PAT・登録・保存APKを保全する。
- **既存PR #6に修正**し、CI／レビュー／新headの必要最小限の検収APKを経て、社長の実機合格「まじおk」まではマージしない。

### B. PR #6の後続・独立基盤整備
1. minSdk 23を維持し、Android 6〜最新安定版のOS差異を整理する。targetSdkの引き上げは互換性・ストア／配布要件・権限の影響を調査して**別工程で段階的に**実施し、PR #6に無理に混ぜない。
2. パッケージ可視性、通知権限（Android 13以降）、バックグラウンド処理・JobScheduler、Wi-Fi制約、提供元別APKインストール許可、FileProvider／URI、署名・バージョン判定をOS別に検証。サイレントインストールは禁止。
3. CI／エミュレーターはAndroid 11・12・13を重点補完し、15以降は利用可能なSDK・環境で検証。Android 6〜10および14の**実機試験は社長担当**。実機未検証のOSは明記し、エミュレーター成功を実機成功と表現しない。
4. WorkのローカルSDK再構築で利用枠を浪費せず、既存GitHub Actionsとテストを優先。変更は既存の安定動作・署名・アップグレード経路・データ保持を壊さず段階的に進める。
5. このB項は**後続TODO**。現在の唯一のWork実行対象はPR #6のまま。PR #6合格後に着手順と対象PRを決める。

## 完了状態の整理
- PR #4：2026-11-21実機合格・main統合済み。
- PR #5：2026-11-21実機合格・main統合済み（merge commit `5b833b5fa9531c4ad4ba829060d8808d94ab8ef6`）。
- PR #7：main統合済み。
- PR #6：現在の唯一のWork実行対象。Issue #8の設定を含めて仕上げ、実機合格前はマージしない。

## 完了済み：PR #4の自動登録フィルタ

**既存PR #4（`work/pat-repo-auto-import`）** に、`docs/TASK_PAT_REPO_AUTO_IMPORT_JA.md` の2026-11-16改訂仕様を実装する。最新の `xiaqui/rin` README/STYLE、当repoのAGENTS.md、最新main、PR #4の最新headと差分を確認する。新規PRを乱立させず**PR #4を更新**すること。

**確定条件：公開/非公開を問わず、過去のGitHub ReleasesにAPK assetが一つ以上あるrepoだけを自動追加する。** 最新Releaseだけで判定せず、ページネーションと401/403/404/429・部分失敗・未確認状態を区別する。既存の手動登録、個別PAT、Release履歴、APK、現存登録は自動削除しない。repo同一性はGitHub IDで確認し、PR #7でmainに入った改名保護を壊さない。

1. 完了済み工程の再実装や環境構築を繰り返さず、PR #4の最新headを現在のmainに安全に追従させ、競合を解消する。
2. 対象絞り込みを実装し、Android 6/10の境界、単体/計装テスト、lint、Actions CI、独立レビューとP0/P1/P2修正まで進める。
3. 必要な場合に限って固定署名preview APKをGitHub Releaseへ一つ配送し、ビルド元SHA・署名・上書き互換性を検証する。
4. 成果をcommit/pushしPR #4に反映。社長の実機再検収前にmergeしない。既存の登録を一括削除する処理は追加しない。


### 2026-11-21 実機検収を受けたPR #4追加修正（今回の優先作業）

社長の実機では、共通PAT登録後の自動repo取得が **取得12／新規追加7／APK配布履歴なし5／判定保留0** で完了し、トップ画面に7件（appdate、forge、sh4a、ipmsg、overlay、wolf-chess、xiking）が表示された。**APK配布履歴による自動登録と一覧反映は実機確認済み**。ただし、PAT登録後は認証設定画面に留まり、トップ画面の各行が「導入 不明 → 最新 未確認」のままで、別途「一括更新確認」が必要だった。これを同じ初回設定フローとして仕上げる。

1. 共通PATの登録・変更に伴う自動repo登録の**成功後、新規登録されたrepoのRelease情報・最新バージョンを既存の更新確認処理で自動確認**する。必要なインストール済みアプリとの照合も行い、完了後はトップ画面に確認結果を表示する。ユーザーに手動の「一括更新確認」を要求しない。
2. **PAT登録 → APK履歴で自動登録 → 新規登録分の初回更新確認 → トップ画面へ遷移**を自然な一連の操作にする。登録ゼロ件や部分失敗でも操作不能にしない。再取得操作では既存登録を重複追加せず、新規追加分を対象とする。既存登録の一括更新確認は従来どおり利用できる。
3. repo登録とRelease確認は**独立した処理・失敗境界**にする。確認の通信失敗・API制限・中断で成功済み登録、PAT、保存APK、履歴を取り消したり消したりしない。失敗したrepoは未確認／再試行可能と表示する。通信が遅い場合もUIを固めない。
4. **APK本体の無条件自動ダウンロードやサイレントインストールはしない。** PR #6の定期確認・Wi-Fi自動取得・通知をPR #4へ取り込まない。将来の設定と競合しないよう更新確認の既存ロジックを再利用する。
5. 最新mainとPR #4の最新headを再取得して、**既存PR #4のブランチに追加**する。PR #7の改名保護を維持。Android 6〜10、初回PAT登録、再登録、既存登録あり、ネットワーク障害、画面遷移、データ保持をテストし、Actions CI・独立レビューを行う。
6. 必要なら固定署名の新しい検収APKをGitHub Releasesに**一つだけ**配送する。社長はまず現データを消さずに上書きして登録・認証・保存データ保持を検証し、その後データ消去による初回フロー検収を行う。**実機検収前にマージしない。**

## 並行して保全する作業

- **PR #5** スクリーンショット撮影修正：旧headを保持してmain取り込み・競合解消済み。通常画面は撮影可能、PAT入力ダイアログのみ保護。検証APKと実機スクショ検収が未完了のため**マージ保留**。
- **PR #6** 自動更新確認、Wi-Fi取得、通知：既存の実装と検証成果を保持。PR #4と混ぜない。main追従・独立レビュー・配送・実機検収が必要。
- **PR #7** 改名対応：CI、実機検収合格によりmainへマージ済み。繰り返さない。
- **後続独立タスク**：アプリ表示名/APKをAppDateに統一（packageNameと署名は変更しない）。配布元はGitHub repository ID、アプリはAndroid packageName、配布物はRelease/Asset IDという3層管理へ安全に移行する。

社長への指示は原則「TASKに従って完走」の一言でよい。別タスクへ移るときは、本書の「現在のWork実行対象」を明示的に差し替え、古いタスクを誤って再実行しない。

## セキュリティ調査対応TODO（2026-11-23、現行PR #12の対象外）

社長の横断調査結果に基づく**次回以降の独立タスク候補**。現在のWork実行対象（PR #12の起動時確認/集計/CI効率化）には追加しない。既存の認証、保存APK、署名、release、Actionsの検証実績を維持する。個別の脆弱性が実証されたと断定せず、まず現行コード・workflow・GitHub設定を確認する。

- [ ] **高優先：mainと署名対象branchの保護**。ipmsg・overlay・appdate・market-weatherの四repoでbranch protection/rulesetsを確認。AppDateのmainと署名・preview deliveryに使用する実際のrefsを特定し、必要なレビュー・CI・force push/branch削除制限・workflow変更の承認を設定する。WorkのPR検収用previewを必要以上に止めない設計とし、Settingsでの設定は明示権限・GitHubプラン可用性を確認して別実施。
- [ ] **高優先：署名実行範囲を限定**。PR・任意branch・fork・pull_request_target・workflow_run・workflow_dispatch・reusable jobの信頼境界を調査し、固定署名用Secretsを持つjobが任意の未信頼コードを実行しないようイベント/ref/権限・environmentを限定する。通常の単体/デバイスCIを維持し、検収用preview配布経路は信頼できる承認境界を経て実行。鍵/トークンをログやArtifactへ出さない。
- [ ] **P1：一般配布を非debug化**。現行のDebug variantを前提とする署名・リリース経路の実情を確認し、一般配布だけrelease variantへ移行する。Preview/実機検収と正式版の**同一APKバイナリ昇格**・versionCode単調増加・既存署名・package・データ保持・API23を維持する。Android debuggable/manifest/署名とAPK再ダウンロードhashを検証。単なる名称変更ではない。
- [ ] **既存PRとの分離**：PR #12は現在のTASKに従って完走し、本項目は次の個別PR/承認タスクで扱う。Review/CI/端末検収前のmerge禁止と無用なReleaseを抑える規約は維持。

**状態：TODO登録のみ。**

## 独立TODO：複数配布元の保存APK・SHA256SUMS照合不整合（2026-12-02）

**状態：原因未確定、調査待ち。PR #15 の主目的には混ぜない。Forgeの検収配送基盤整備を止めず、後続または別Workで並行調査可能。** 本項は自動実行対象ではなく、別途着手指示を受けて開始する。調査の結果、0.9.5固有の重大な退行と判明した場合はPR #15への修正または既に統合済みなら緊急の独立修正を提案する。

### 実機観察
- AppDate 0.9.4から0.9.5/code22（PR #15、検収配送head `9ff0ae3b491d9bd2b237684a52a7968151d3ddb3`）へ上書き。登録・既存設定・保存APK保持、起動時確認、通常表示を確認。自己更新時にインストーラが落ちたように見えたが0.9.5は導入済みであり、クラッシュの確証はない。Playプロテクトは試験時一時停止中だったが、原因とは確定していない。
- Forge MobileはGitHubと会社Forgejoの両方を一つのアプリに登録（会社優先、GitHub予備）。ユーザーによればこの端末ではForgeのみ両配布元登録。導入0.6.0、会社最新0.6.2。SHA256SUMS設定は「添付時に照合」。
- 20:58頃、Forge 0.6.2の保存済みAPKを確認（0.6.0も保持）。21:07頃、双方の更新確認成功、0.6.0→0.6.2が更新候補。続く一括取得は保存上限により保留1件。既に0.6.2が保存されているのに有効な保存済み候補として利用されなかった疑い。
- 保存した0.6.2のAPK詳細から標準インストーラで開こうとすると「保存APKのSHA256SUMSを照合できません。該当Releaseから再取得してください。」と拒否。保存0.6.2のみ削除して再取得したところ、0.6.2への上書きインストール成功。再取得での回復は確認済みだが、削除前のAPK実体や台帳は未採取であり、不一致の具体的理由・発生時点は不明。
- 「添付時に照合」は添付済みSHA256SUMSの検証を免除しない。既知の添付消失も拒否する。「照合必須」は初めから一覧を提供しないReleaseも拒否する。設定緩和や配布元の削除を解決策にしない。

### 追加切り分け：取得元と自動／手動の差（2026-12-02、ユーザー確認）

- Forge Mobileはユーザーによれば会社Forgejoを恒久的なビルド・配送主系として運用しており、0.6.2/code12はGitHub側には存在しないはずとのこと。GitHub Releasesの実際の一覧も調査開始時に照合する。拒否された保存APKは画面上「Forgejo Release」と確認済み。再取得後に成功したAPKも会社Forgejo由来とユーザーが認識している。両方とも同一版であり、GitHubから誤取得したという仮説の優先度を下げる。ただし削除前後のAPKハッシュ・Release/Asset ID・proof実体の一致は未確認。
- 最優先の比較は、同一会社Forgejo Release・同一APKを自動取得した場合と手動取得した場合の差。保存時のbindings、requiredProofs、integrity.remember/permits、pending/automatic、取得時のcatalog snapshot、再確認後のmetadata、0.9.4→0.9.5更新を比較し、どの時点で保存済み認識とインストール可否が失われるかを特定する。自動取得→再確認→保存上限保留→照合拒否→手動再取得成功という実機経路を優先再現する。
- 次に同じForgejo APKを対象としたまま、GitHub旧版の登録あり／なし、GitHub側の確認成功／失敗、優先元・予備元のproof追加の有無を比較する。GitHub旧Release情報が会社Forgejo APKの検証状態に干渉するかを調べる。取得元の違いと複数配布元による状態管理の違いを混同しない。
- 既存の独立TODO扱いと優先順位を維持し、根因確定前にPR #15へ修正を混ぜない。検証を緩めない。

### 倫による静的差分レビュー（同日）
比較：正式タグ `v0.9.4` 対 PR #15 head `9ff0ae3b491d9bd2b237684a52a7968151d3ddb3`。
- SavedShelf.kt：通常保存候補検索、sameAsset、authorizedHash、verified/verifiedAcrossSources、容量管理、既存レコードのbindings読取は基本的に同一。追加は検収PR/source記録・表示。既存から複数配布元のproofを一つのAPKへ統合し、authorizedHashで全proofのpermitsと期待hashを要求する。いずれかのproofが無効になると保存済みAPKが再利用不能となり、再取得・容量保留に至り得る。
- ReleaseIntegrity.kt：ReleaseBindingにnullableなacceptanceを追加（旧JSONに項目がなくてもnull）。permitsの通常経路で、CHECKSUM_ERRORを持つ配布元について拒否条件が「history.firstOrNull()?.id == binding.releaseId」から「history.any { release -> release.id == binding.releaseId }」へ広がった。古い通常Releaseも含め、別Releaseに由来するエラーが保存済みproofを巻き込む可能性があり、0.9.5固有の要確認差分。検収版にはcurrent/classification照合も追加。checksum metadata（ID・サイズ・URL・updated）の一致条件は従来から存在。
- StoreService.kt：通常選択から検収分類を除外、同一SHA代替の分類を制限、検収の検証条件を追加。通常版の既存保存検索・必要proof生成と再取得経路は概ね従来どおり。Installation.ktの追加はinstalledDigestであり、通常インストーラへの受渡し自体に差分なし。
- 判断：既存の複数配布元・保存proof管理に由来する可能性を第一に調査するが、permitsの拒否範囲変更やカタログ移行等による0.9.5退行も除外できない。静的比較のみで再現・根因確定はしていない。再取得成功と通常機能合格を踏まえ、現時点で配送基盤整備の停止条件とはしない。

### 独立調査の仕様・完了条件
1. 最新mainとPR #15状態を確認し、0.9.4/0.9.5の匿名fixtureを同じ条件で比較。単一配布元を対照に、GitHub旧版＋Forgejo新版、同一SHA両元・別SHA両元、優先元変更、通信/認証失敗と復旧、自己更新前後の保存台帳を再現。実機の削除済み旧証拠を得られたと仮定しない。
2. SavedShelf.candidates/verified/authorizedHash/verifiedAcrossSources、ReleaseIntegrity.permits/needed/observe/offlineProof、StoreServiceのsaved/requiredProofs/fallbackとCatalogのsource ID移行・履歴保持を追跡。proofのsource/releaseId/assetId/name/checksum metadata/expected SHA、asset identity/digest、保存レコードと実体のどれが不整合かを特定する。別Release由来CHECKSUM_ERRORの過剰適用、同一実体の複数proof統合後の失効、旧JSON migration、metadata更新、取得時の古いsnapshot/並行更新も個別に検証する。
3. 既に保存された実体が安全に照合できるなら再取得せず認識する。実体が正常でもproofが失効・欠落している場合、信頼できる現行ReleaseのSHA256SUMSを取得し、APK実体と再照合して検証情報のみ安全に復旧できるか検討。証拠不足や不一致は停止し、保存上限・再取得必要・照合拒否の理由を区別する。自動削除・認証緩和・不明proofの無条件許可は禁止。
4. 既存のpackage/署名/OS/版/ハッシュ/認証origin/Wi-Fiと検収分類・取消・通常候補分離を維持。通常/検収のproof混入を防止する。再取得で回復しただけでは原因解消扱いにしない。秘密・PAT・会社URLはログや公開fixtureへ出さない。
5. 根因と発生版を記録し、必要なら独立PRで最小修正。両版比較、移行、複数配布元、容量上限、添付時/必須設定、欠落/不一致/保存後改変、再起動・インストール入口の回帰、CI・独立レビュー・必要な検収APKを実施。完了済み試験は重複させず、実機検収・明示承認前にマージしない。根因が確定できない場合は未確定のまま記録し、次回の再現時に採取すべき匿名診断情報を提示する。


## 独立TODO：アプリ一覧の表示名順（2026-12-04）

**状態：0.9.6確定実装仕様Dへ移管。今回のWorkで実装する。独立の重複着手は不要。**

- 現状：`Catalog.names()` は内部登録キーの文字列昇順（`Catalog.kt`）。`StoreActivity` はその順で一覧表示する。GitHub登録済みアプリへ会社Forgejo配布元を統合すると既存の `owner/repo` キーを保持し、Forgejo単独の新規登録は `app-<ハッシュ値>` キーとなるため、表示名や配布元repo名の順にはならない。
- 改善候補：トップのアプリ一覧をアプリ表示名順にする。GitHub／Forgejoのowner・内部識別子・優先配布元によって表示順が変わらないようにする。表示名未確認時の代替名、同名アプリの安定した順序、文字種の照合方法は実装前に確定する。
- 既存の登録キー・統合・配布元優先順位・更新判定・認証・保存APK・ページ分割を保持し、一覧表示の変更だけに限定する。実装は冒頭の確定仕様Dに従う。既存PRや配送基盤へ混入しない。

## 独立TODO：通知からの更新導線とリリースノート（2026-12-17）

- 社長実機報告：XIZENの更新内容は会社ForgejoのRelease本文にもAppDateにも存在するが、通知から更新した際には表示箇所を通らなかった可能性がある。欠落や原因は未確定。
- 更新通知・取得完了通知からの遷移先、通常詳細画面とインストール入口を比較し、対象版のリリースノートを自然に確認できる導線を検討する。通知からの迅速な更新を不必要に妨げず、追加確認の強制や画面構成は別途相談。GitHub/Forgejo、保存済みAPK、複数配布元、API23以降の既存安全検査を維持する。
- TODO登録のみ。現在のWork実行対象・既存PR・製品コードは変更しない。
