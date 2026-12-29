## PR #39 AppDate 0.9.26/code43 C席正式完了・A席引継ぎ

- 発注ID `appdate-python-commit-input-0.9.26-vc43`、実タスクID `6b336e16-c5cc-83e8-9303-ce08302250fd`。固定TASK commit `0fe8b09e34257c96434fd5ff9133196dc49cac5d` / blob `ee203fa8945edf1f249302075aa1212de810ef03`。
- 審査head `47d37e6b4ff3ce2ab031e1ecf60b56ccb08bb63b` と追記前のPR最新headが一致。[ふわろん本人の独立レビュー原文](https://github.com/xiaqui/appdate/pull/39#issuecomment-8182394724) は **PASS**、P0〜P3の指摘なし。管理記録のclaim `dc4b0a9d0650c9cc48d009fc766ffecb8a38b873` とresult `898a8088ab2c74a4da956d06d7d8730bc3c310ba` を照合。
- 審査済みの試験結果はJUnit 198件成功（通常174件を含む、失敗・除外0）、配送ツール36件成功。計装Kotlinコンパイル・debugビルド成功、lintエラー0・警告63件。今回の差分は本記録の追記のみで再試験なし。
- 実機のSAF・永続許可、端末再起動、通知、Pydroid Recent、正式版への上書き、実PAT、実回線での通信断は未確認。短縮SHAの一意性判定はGitHub APIに依存し、模擬422の拒否を確認。実APIでの曖昧SHAの衝突は未確認。
- C席の作業を正式完了し、A席へ引き継ぐ。意図審査・重CI・正式署名・配送・Release・mergeは実施していない。

## PR #39 AppDate 0.9.26/code43 候補・ふわろん本人の独立レビュー待ち

- 発注 `appdate-python-commit-input-0.9.26-vc43`、実タスク `6b336e16-c5cc-83e8-9303-ce08302250fd`。[起動](https://github.com/xiaqui/appdate/pull/39#issuecomment-8179299681)・[受領](https://github.com/xiaqui/appdate/pull/39#issuecomment-8179373578)と管理branchのlock、guard、receiptを照合。固定TASK commit `0fe8b09e34257c96434fd5ff9133196dc49cac5d` / blob `ee203fa8945edf1f249302075aa1212de810ef03`。open Draft、`work/appdate-python-acceptance`、main `bbbf396b46e2f378b3f4b4ffdccec3757bdd3ff0`。配送済み `d448701cecd2a327a579ed023a070b1806a8af39` から開始時の差はTASKのみ。ローカルwork保持のためdetached HEADから対象branchに限定してpush。
- 最新通常Release v0.9.25のAPKは公開SHA-256と一致し署名検証成功、code42・minSdk23。v0.9.26タグなし、Release照会404、取得済み履歴でcode43使用なし。既存のJDK17・Gradle8.9・SDK35とキャッシュを再利用。模擬試験の不足依存とRobolectric用API 23／28／35のJARを取得。
- `beb7d35e925283051af92e31df66f771ce749421` で両画面の入力を共通化。短縮時のみ登録repoの `GET /repos/{owner}/{repo}/commits/{prefix}` でSHA本文を要求し、完全長と先頭一致を確認。公開済み `d448701` を匿名照会して完全SHA応答を確認。曖昧性の判定はGitHub APIに依存。入力URLは開かず、既存の完全SHA固定検証・認証・復旧・保存形式を維持。一覧と展開通知に保存済みSHA-256を追加。`ce02de1d886bb8ddfb05900a52012b998a99d9aa` でURL前後の空白も拒否し、両画面でのエラーからの再入力を検証。

### 軽量試験と未確認事項

- `APPDATE_ROBO_SDK_DIR=/tmp/robo gradle --offline -I docs/verification/appdate-0924/fixtures.gradle :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin`。JUnit XML集計198件成功、失敗・除外0（通常174件を含む）。[入力・API試験](../app/src/test/java/jp/xiaqui/artifact/PythonAcceptanceTest.kt)で全長7〜40、大小文字、別host・repo・userInfo・パス・不正形式、固定API・認証、転送、拒否、不一致を確認。
- [PythonDownloadsFixture](verification/appdate-0924/PythonDownloadsFixture.kt) はAPI 23／35各10件。初回と一覧の3形式、新規・同名上書き、保存SHAとdigestの再読込・表示・通知、404／422／500・応答不一致・照会中止で既存内容と登録を保全、成功通知なし。重複時は完全SHAのURLで通信0、短縮URLで照会1回、再通知なし。旧登録、権限失効、部分書込・中断復旧も回帰。API 28のAPK個別詳細と模擬Wi-Fi取得各1件、Forgejo 2件成功。
- 通常構成の `gradle --offline testDebugUnitTest compileDebugAndroidTestKotlin assembleDebug lintDebug` 成功。JUnit 174件成功、失敗・除外0、lintエラー0・警告63。debug APKはAndroid Debug署名、jp.xiaqui.artifact.store.preview、0.9.26/code43、minSdk23・targetSdk35。`python3 -m unittest discover -s tools` 36件成功。
- 実機のSAF・永続許可、端末再起動、通知、Pydroid Recent、正式版への上書き、実PAT、実回線上の曖昧SHAや通信断は未確認。アプリのHTTPと文書操作は模擬。[実機検収手順](../RELEASE.md)。正式鍵・重CI・配送・mergeは未実施。本人レビューまで停止。

## PR #39 AppDate 0.9.25/code42 候補・独立レビュー依頼前の記録

- 発注 `appdate-python-acceptance-fix-0.9.25-vc42`、receipt実タスク `6b3343be-7298-83e8-84b6-71b9c0cfd0ea`。固定TASK commit `77b6be75b8a255c71b7a55267d4383f321218ec7` / blob `5001559d406e86ebaf36d2ea31028e23d281cf63`。main `bbbf396b46e2f378b3f4b4ffdccec3757bdd3ff0`、旧配送タグ `127f5c41afea7012d9bbbcc4a6f93187bc8d2acc` との差は開始時TASKのみ。PRのopen・Draft・branch、管理branchのlock、guard、receiptを照合。ローカルの既存branch workを保持するため、originから取得した固定headをdetached checkoutし同じ作業branchへpush。
- 最新通常Releaseの0.9.24 APKの署名検証、公開digestとの一致、package、code41、minSdk23を確認。0.9.25タグなし、公開Releaseのタグ照会404、履歴にcode42設定なし。
- `c21ef7f584af256b74f7f166c009008f48575794` 一覧修正。旧版で、登録前に開いた代替画面が保存後も空のままになる条件をAPI 23・35で再現。文書と再読込したSHAが一致し、画面のSHA検査が両方で失敗。旧画面だけに完了を返し、他画面は永続化の変更を購読していなかった。取得中にも一覧を隠していた。開始時の再読込と表示中の変更反映、件数表示を追加。実機報告の原因がこれに限定されるかは未確定。
- `38e8447b38633c05f1a138581787b208a23b134a` 初回は取得元とSHAを確定し、既存の認証・Git照合が通ってから新規作成／既存上書きのSAFを開く。保存先と許可を確認し、復旧用に先に登録先を記録、退避・書込・再読込後にSHAとdigestを確定。失敗時は復旧に必要な行を保持。v1の形式と通知履歴を継続。取得済みバイト列は画面回転時にメモリで保持し、OS選択中のプロセス終了で失われれば書き込まず再試行を案内。

### 軽量試験

- JDK 17、Gradle 8.9、SDK 35。既存環境のactivateとキャッシュを使用。追加の模擬Android依存は既存fixtureのRobolectric 4.14.1と対応SDK JARのみ。ホームへのロック書込不可を回避するためJARを一時領域に置いてオフライン実行。
- `APPDATE_ROBO_SDK_DIR=/tmp/robo gradle --offline -I docs/verification/appdate-0924/fixtures.gradle :app:testDebugUnitTest --tests '*PythonDownloadsFixture' --tests '*Individual*Fixture'` 10件成功、失敗・除外0。[Pythonの試験コード](verification/appdate-0924/PythonDownloadsFixture.kt) でAPI 23／35各4件。登録フォームで3項目入力、新規作成／既存上書き、OS選択要求と模擬応答、直後の一覧、次のSHAだけで更新、画面再生成を確認。選択取消、別フォルダ・連番、同名の既存内容と別取得元、HTTP 500、blob通信断、権限失効、v1直接読込、退避からの復旧、SHAと通知抑止も確認。API 28の個別APK詳細と模擬Wi-Fiの失敗→再試行は各1件成功、対象外HTTP 0。
- `gradle --offline testDebugUnitTest compileDebugAndroidTestKotlin assembleDebug lintDebug` 通常JUnit 172件成功、失敗・除外0。計装Kotlinコンパイル・debugビルド成功、lintはエラー0・警告63件。debug APKはAndroid Debug署名、jp.xiaqui.artifact.store.preview、0.9.25/code42、minSdk23、targetSdk35。`python3 -m unittest discover -s tools` ローカル回帰36件成功。正式鍵・CI・配送の使用なし。
- 未確認は実機のOS選択／永続許可、プロセス・端末再起動、実通信、通知、Pydroid Recent、正式版への上書き。試験はHTTP・DocumentsProvider・ファイル操作を模擬。SAFでOSがURI返却前に作る空文書は残る場合がある。場所と名前を照合できない場合は書込・削除をしない。実機手順は [RELEASE.md](../RELEASE.md)。独立レビュー待ち。旧発注の承認・試験結果は今回に転用しない。

### 独立レビュー差戻し P2 対応

- [ふわろん本人の指摘](https://github.com/xiaqui/appdate/pull/39#issuecomment-8178232289) は `95f23fa98521dd4ba700fc7bc53a0bc78bace86b` の初回保存失敗時の試験不足。製品差分は復旧待ちでも保存済みでもない登録の「未保存」表示のみ。保存処理は変更なし。
- [PythonDownloadsFixture](verification/appdate-0924/PythonDownloadsFixture.kt) で既存文書に対し `prepare → firstSave(create=false)` を実行。最初の書込用オープンで仮登録URIと空のSHA・digestを検査。部分書込（3バイト）と書込後の読返し失敗では、元の全バイト復元・退避解除・登録と許可の解除を確認。初回登録から再試行。
- 読返し時の権限失効では自動復旧不能、再許可前の復旧も失敗。同期書込直後の中断は例外復旧を通らない模擬停止で検証。両方で退避内容と仮登録を保持し、サービス・画面再生成時は復旧待ちでSHA・完了通知なし。必要な再許可後に復旧し、旧内容・未保存表示を確認。登録からSHA指定で再試行。全条件で成功時のみSHA・digest・通知を確認し、同一SHAの再通知なし。
- `APPDATE_ROBO_SDK_DIR=/tmp/robo gradle --offline -I docs/verification/appdate-0924/fixtures.gradle :app:testDebugUnitTest --tests '*PythonDownloadsFixture'` でAPI 23／35各8件（追加4、既存4）計16件成功、失敗・除外0。debugビルド成功。通常JUnit、APK個別、配送ツール、lintは直前候補の結果を参照し、今回は再実行せず。実OSの文書作成・権限変更・プロセス終了・端末再起動・Pydroid Recentは未確認。再レビュー待ち。

### C席正式完了・A席引継ぎ（0.9.25/code42）

- 発注ID `appdate-python-acceptance-fix-0.9.25-vc42`、実タスクID `6b3343be-7298-83e8-84b6-71b9c0cfd0ea`。固定TASK commit `77b6be75b8a255c71b7a55267d4383f321218ec7` / blob `5001559d406e86ebaf36d2ea31028e23d281cf63`。
- 審査head `9c1ac8feead06bbe0c9b606576a3e06a189836e0` に対する[ふわろん本人の独立再レビュー原文](https://github.com/xiaqui/appdate/pull/39#issuecomment-8178335685)は **PASS**。初回上書きの失敗・中断時の登録と復旧を検証し、P2解消。P0〜P3の未解決指摘なし。
- 審査headで実行した模擬Python試験はAPI 23・35各8件、計16件成功。debugビルド成功。
- 前候補 `95f23fa98521dd4ba700fc7bc53a0bc78bace86b` の通常JUnit 172件、APK個別回帰2件、配送ツール回帰36件、計装Kotlinコンパイルの成功とlint結果（エラー0・警告63）を再利用。製品変更は「未保存」表示1行のみで、これらは審査headで再実行していない。
- 実OSでの文書作成・永続許可、プロセス終了後の再起動、端末再起動、Pydroid Recent、正式署名版への上書きは未確認。実機の一覧不表示と模擬再現の原因が同一かも未確認。
- AppDate 0.9.25/code42 のC席作業を正式完了し、A席の意図審査へ引き継ぐ。重CI・正式署名・配送・mergeは未実施。

## PR #39 AppDate 0.9.24/code41 候補

- 発注ID `appdate-python-acceptance-0.9.24-vc41`、実タスク `6b32a360-1f6c-83e8-8e6b-522799c3a098`。固定TASKは commit `e34120d5b3ecc9b389dadfe105c19dd43bca151e` / blob `3f5b580b4dff934516a8e3a7a2f8141a8ccaee50`。基点 main `bbbf396b46e2f378b3f4b4ffdccec3757bdd3ff0`。再開時に作業ツリー、PR、ブランチを照合。

### A 個別の更新確認

- 固定headの実際の個別詳細「更新を確認 / 再試行」を Robolectric（API 28）で操作し、GitHubとForgejoのHTTP接続をfixtureに差し替えて全要求を記録。別登録の既存Releaseキャッシュを用意し、起動時・定期確認を停止。独立した回線確認を混ぜず、個別処理、再描画、保存済み状態のローカル再照合まで確認。
- 成功、Forgejo 500、再試行成功の3回それぞれで、対象GitHubと対象ForgejoのRelease一覧各1件、対象外0件、追加ノート・Asset一覧・APK本体0件。別登録のキャッシュは一致。初回はAPK本体を取得する回線条件を含めなかった。差戻し後の模擬Wi-Fiでの結果を後述する。既存APKの保存照合はローカルのみであることをコードでも確認。Aの製品コード差分なし。
- 作業環境に一時Gradle init、fixture、JUnit XMLを保存（`/workspace/scratch/appdate-a.gradle`、`appdate-a-src/IndividualRefreshFixture.kt`、`appdate-a-result.xml`）。`testDebugUnitTest --tests '*IndividualRefreshFixture'`、1件成功・失敗0。

### B 固定SHAのPython検収

- Aの記録 commit `2b2f5ae834772ba0e22a8b3fd3115f37e196cba7`。Bでは既存APKと別のPython登録を追加。登録済みGitHub repoの40桁commit、treeの通常ディレクトリと通常ファイル、blobのサイズとIDを順に照合。取得先はGitHub APIに固定し、個別PAT／共通PAT／匿名の既存順序を使用。平文を取得・照合するだけで実行しない。
- API 23から同じSAF経路を使用。初回に内部ストレージのDownload直下にある同名ファイルを選び、対象1ファイルの永続読み書き許可を使用する。未作成のファイルは、利用者が同名ファイルを用意してから登録する。確認不能のプロバイダ、異なるファイル名、他フォルダでは保留。広域のストレージ権限の追加なし。
- 書込前に元データをアプリの非バックアップ領域へ確定し、同じ文書を開き直して読み返しと保存状態の記録まで成功させる。実行中に書込・照合・保存状態の記録に失敗したら元データを戻す。強制終了・書込権取消で復旧不能な場合は退避を残し、同じ文書の再許可と明示復旧を案内する。SAFには他プロセスからも不可分な置換の保証がない。中止は保存開始まで受け付ける。
- 保存済みのSHAとファイルdigestが一致する場合は通信なし。不一致時の明示再取得が可能。通知はファイル・SHAの通知記録を先に永続化し、通知直前のプロセス強制終了では通知が欠ける可能性がある。成功状態と対象SHAは画面で確認できる。
- 既存公開0.9.23/code40は公開APK、SHA256SUMS、署名、パッケージ、minSdk 23を照合。0.9.24の既存タグ・公開Releaseなしを再確認し、候補0.9.24/code41に更新。既存のAPK登録・認証・保存・署名設定と配送定義はそのまま。正式署名付き上書きの端末結果とPydroid Recentは検収待ち。
- HTTP／保存の単体fixtureは、本物のPATやリポジトリを使わず、固定パス、SHA、個別・共通・匿名認証、誤内容、転送、中止、書込・読返し・状態記録の失敗と復旧を確認。Robolectric API 23／35の模擬DocumentsProviderで、選択URIの永続許可、HTTP 500での既存内容保護、同名の保存、成功通知、サービス再生成後の再取得・再通知抑止、破損復旧、権限取消を確認。ホスト側ファイルでOSのfstat・pwrite・ftruncateを模擬したため、実DocumentsProviderと物理端末での動作は未確認。ログとXMLは `/workspace/scratch/appdate-b-evidence/` に保存。

- B候補のGitHub・保存回帰を含め、通常JUnit 171件と模擬Android 3件（A 1件、B 2件）を同時に実行し、174件成功。配送ツールのローカル回帰36件成功。通常構成でも `testDebugUnitTest` 171件成功、`compileDebugAndroidTestKotlin`、`assembleDebug`、`lintDebug` 成功。生成APKはAndroid Debug署名で、0.9.24/code41、`jp.xiaqui.artifact.store.preview`、minSdk 23 / targetSdk 35を確認。

### C 会社Forgejoの一括読取

- Bの製品変更 commit `9d22c847909342f5b54587311a1dd2bcb9078311`。
- 一括経路は `GET /api/v1/user/repos?limit=50&page=N` を呼び、応答を設定ownerで絞る。その後、候補のReleaseをrepo別に確認する。一覧は `read:user`、repoメタデータとReleaseは `read:repository` と対象の閲覧権限が必要。Forgejo公式文書の特定repo限定トークンには `read:user` を付与できないため、個別読取に使える既存PATでも一括が403になる条件がある。会社側のバージョンと当該403の実際の原因は未確認。[Forgejoのトークンスコープ](https://forgejo.org/docs/v17.0/user/authentication/token-scope/)
- 現行ページングは応答が50件または `Link` に `rel="next"` がある場合に次ページへ進む。50件すべて他ownerでも続き、50件未満＋nextでも続くことをfixtureで確認した。上限が50未満で `Link` が届かない構成は未確認で、`X-Total-Count` 単独では現行クライアントは続行しない。既存仕様の会社固有の再現根拠はない。[ForgejoのAPIページング](https://forgejo.org/docs/latest/user/api/usage/#pagination)
- HTTP 403は既存PATを用いた「repo URL / owner/repoを手動登録」で個別読取へ移れる。fixtureでは同一の人工PATで一覧403→個別200を確認し、401・429・500も403と区別した。C限定fixture 2件成功。人工応答の再現用ソースと結果は `/workspace/scratch/appdate-a-src/ForgejoScopeFixture.kt`、`/workspace/scratch/appdate-c-evidence/` に保存。
- 会社で判定するには、承認済みの既存読取接続において、会社のForgejo版、対象ownerの可視性、既存トークンの読取スコープ、両GETのHTTP状態、一括応答の `Link` と `X-Total-Count` を、トークン値・社内URLなしで確認する必要がある。提供条件がないため会社での一括実用確認は保留。現行の個別登録を継続利用できる。Cの製品変更、会社側のアクセス試行、PATや権限の変更は未実施。

### 独立レビュー差戻し後の確認

- [ふわろんの差戻し](https://github.com/xiaqui/appdate/pull/39#issuecomment-8160539602) の対象は `75ca3fa198a2544f8cfe4f70bb590eeba1b52f43`。P1は、保存状態記録後・退避解除前に中断したケースを修正。退避中は登録画面でSHAを表示せず、復旧対象と記録済みdigestが異なる場合は書き戻し前にSHAとdigestを永続的に解除する。復旧対象と一致する状態は保持する。復旧は新しい準備完了通知を発行せず、不一致時はファイルの既存表示通知を取り消す。過去に通知したSHAの重複防止記録を保持する。
- API 23／35の模擬環境で、新しい内容・SHAの永続記録と古い退避を種に別サービス・画面を再生成。復旧前のSHA非表示、旧内容への復旧とSHA・digestの解除、失敗した保存の再取得が必要なこと、以前通知したSHAの再通知抑止、未通知SHAの保存成功時1回通知を確認した。状態の永続記録に失敗する模擬では、ファイルの変更前に停止し、退避が残ることを単体試験した。
- P2は自動取得ON・適格な模擬Wi-Fiで個別更新と同じ `checkAndSave` のAPK取得を匿名HTTP fixtureで検証。失敗（APK 500）と再試行成功の各回で、対象のRelease一覧1件・APK本体1件・対象外0件。失敗回に保存なし、成功回の保存APKのSHA-256はdebug APKと一致し、別登録のキャッシュは両回とも一致した。パッケージマネージャーと回線を模擬し、Aの製品コードは変更なし。
- [A/B/Cの再現ソースと手順](verification/appdate-0924/README.md) と [JUnit由来の結果一覧](verification/appdate-0924/fixture-results.json) を保存。Cの会社側条件不足による一括確認保留は継続。実機DocumentsProviderとPydroid Recent、実回線、正式署名版からの上書きは未確認。

- 差戻し後の正式鍵なし再試験は通常JUnit 172件、任意fixture 6件（A 2、B 2、C 2）、配送ツール回帰36件が成功。計装Kotlinコンパイル、debugビルド、lint、差分検査に成功。APKのAndroid Debug署名、0.9.24/code41、minSdk 23、targetSdk 35を再照合した。

### C席正式完了・A席引継ぎ

- 発注ID `appdate-python-acceptance-0.9.24-vc41`、実タスクID `6b32a360-1f6c-83e8-8e6b-522799c3a098`、固定TASK commit `e34120d5b3ecc9b389dadfe105c19dd43bca151e` / blob `3f5b580b4dff934516a8e3a7a2f8141a8ccaee50`。Draft PR #39、`work/appdate-python-acceptance`、0.9.24/code41候補。
- Aの試験記録は `2b2f5ae834772ba0e22a8b3fd3115f37e196cba7`、Bの実装は `9d22c847909342f5b54587311a1dd2bcb9078311`、Cの限定調査は `75ca3fa198a2544f8cfe4f70bb590eeba1b52f43`、差戻し対応は `370f08c0107bcc42ebbebc2fd3657cd4229628ef`。
- 独立再レビューは完全head `370f08c0107bcc42ebbebc2fd3657cd4229628ef` に対してPASS、P0〜P3の未解決指摘なし。P1は復旧したファイルの内容とSHA・通知状態を整合させた。P2は模擬Wi-Fiの個別APK取得で、失敗時・成功時とも対象外HTTP 0件を確認し、A/B/Cのfixture、再現手順、結果を保存した。[ふわろん本人の独立再レビュー原文](https://github.com/xiaqui/appdate/pull/39#issuecomment-8160773957)
- 最終headはこの完了記録を追加した文書のみのコミット。独立再レビューheadとの差分はこのファイルだけで、製品・試験・fixtureの内容が一致するため試験結果を引き継ぐ。通常JUnit 172件、追加fixture 6件、配送ツール回帰36件、計装Kotlinコンパイル、debug APKビルド、lint（0エラー・61警告）、差分検査が成功。debug APKは0.9.24/code41、minSdk 23、targetSdk 35。
- 実機検収はZ3TC（Android 6）と新OSで、ファイル単位の許可、Downloadの同名上書きとPydroid Recentからの手動再オープン、取消・通信断・権限取消時の既存内容保護と復旧、同じSHAの重複取得・通知抑止、0.9.23からの正式署名版上書きと既存APK登録・PAT・保存状態の保持を確認する。実機の操作と回線、正式署名版からの上書きは未確認。会社Forgejoの一括読取は、許可済み読取経路、会社側バージョン・認証スコープ・HTTP応答の確認条件が揃うまで保留。[実機検収項目](../RELEASE.md)

## PR #38 AppDate 0.9.23/code40

- 発注識別子 `PR38/7886621716/3acaae33f0fef1f83ea7d84d9d6396af4931196a/0.9.23-code40`。[Auto Dev 着手記録](https://github.com/xiaqui/appdate/pull/38#issuecomment-7886667957)と実行履歴を照合し、先行回の終了後に[手動引き継ぎ](https://github.com/xiaqui/appdate/pull/38#issuecomment-7889408563)。Auto Dev が反映済みの実装と保存済み修正を引き継いだ。
- 手動一括更新確認と下スワイプに Wi-Fi 待ちを追加。API 23–28 では OFF 時に ON を一度要求し、API 29 以降では OFF 時に OS パネルを開く。ON・未接続時は接続を待つ。接続済みならすぐ既存ワーカーに渡し、実行ロック取得後にも Wi-Fi と開始権を照合する。待機中は回転とパネル往復を処理し、画面離脱・ダイアログ取消・タイムアウトでは保留する。自動・個別・一括ダウンロードの経路は維持した。
- アプリ詳細と保存 APK 確認が共用するパーサーで、版タイトル直下の変更説明と機種名付きの実機検収節を扱う。明示変更節を優先し、管理ヘッダー・全文・読み込み方は既存仕様を維持。C インジケータ版のランチャーアイコンに差し替え、アプリ名・通知小アイコンは維持した。
- `0.9.23/code40` を固定し、同名タグが存在しないことを照合。[RELEASE.md](../RELEASE.md) に接続待ち・取消・回転、XIZEN の両画面表示、上書き更新・ランチャー表示の実機検収手順を記載。
- 初回独立レビュー（実装非参加の `/root/independent_review`、対象 `ceb6d14d4b391122828a56f16a7661aca6f59a9a`）の P1 2件と P2 4件に対応。P1 は実行ロック待ち中の回線切り替えと、画面離脱・OS パネル表示中の起動。P2 は Back／外側タップ取消と ON・未接続時の表示、実行枠競合時の開始表示、版タイトルとフェンスの誤認、XIZEN 固定本文の欠落。実行側での再照合、画面状態と原子的な開始権、取消、版番号を含むタイトルとフェンス長の判定、固定本文での回帰検査を追加した。
- 修正後 head `e22c198b7d49c2d813641c8a2b5758656aef3c9e` で Kotlin 2.0.21・Android 35 API 参照コンパイル（製品・単体・計装）、JUnit 161件、Manifest と指定アイコン12点の座標・色・半径、`git diff --check`、版情報、配送ツール単体36件を確認。
- 独立再レビュー（実装非参加の `/root/pr38_recheck`、対象 `e22c198b7d49c2d813641c8a2b5758656aef3c9e`）で「Wi-Fiパネルを開いた時点で待機が終わり得る」「ロック取得後の確認から初回通信までに回線が切り替わる」「既存の非Markdown検収節が変更説明へ混入する」の3件を受領。実際の Activity の停止前後でパネル往復を追跡し、初回および後続の配布元確認直前で Wi-Fi を再照合し、通信前は確認完了時刻を記録しないよう修正した。既存の非 Markdown 検収節にも同じ見出し判定を適用し、境界と明示節優先を fixture で確認する。
- 次の再レビュー（`/root/pr38_recheck`、対象 `3c9580059cad6bf153c8cead672cc8983991b512`）で上記3件の修正を確認。「最初の通信直前に Wi-Fi を失うと、更新時刻・登録・前回完了結果は保護されますが、集計の最新表示は『中断』に変わり、操作画面は『未開始』と通知します」という追加 P2 に対し、最初の通信前に回線確認で止まったときは集計を作らず前回表示を維持した。
- 独立エージェント（`/root/pr38_recheck`、対象 `bd752a3a3370ab075da16c15d2edaac04922a7ca`）の限定再レビューで「前回の P2 は解消し、今回の限定差分に新たな指摘はありません」と確認。GitHub Copilot（Lite、[初回レビュー](https://github.com/xiaqui/appdate/pull/38#pullrequestreview-6431020573)、対象 `e22c198b7d49c2d813641c8a2b5758656aef3c9e`）からは[Wi-Fi 経路の競合・ライフサイクル試験不足（Low）](https://github.com/xiaqui/appdate/pull/38#discussion_r4993697011)を受領。Android のメインスレッドで実際の待機処理に合成した接続状態を渡し、ON だけでは開始しないこと、画面再生成を模した observer の接続し直し、パネル復帰と拒否、競合での保留、取消とタイムアウト、遅延・重複通知による二重開始防止を検証する計装 fixture を追加した。
- 製品コードの最終変更 `8d4b65b1d1971923661dd0f2d38bcb1fd96f13c0` で Kotlin 2.0.21・Android 35 API 参照コンパイル（製品・単体・計装）と JUnit 163件、差分、版情報を再確認。配送ツール単体36件と Manifest・アイコンの静的照合は差分がないため結果を引き継いだ。
- 計装の限定再レビュー（`/root/pr38_recheck`）を受け、パネルを開いてから Activity が pause するまでの接続通知を fixture に追加。最終試験対象 `3bcc59a42aabefdf16342922f895badd6b08158f` （計装のみ変更）で計装を再コンパイル。製品・単体テスト・配送ツールに差分がなく、前段の結果を適用。独立レビュー原文「接続通知をパネル起動直後の foreground 中に処理し、pause 前・pause 中の起動は0回、復帰後は1回と検査します。変更は計装fixtureのみで、新たな指摘はありません。」
- [Copilot の2回目のレビュー](https://github.com/xiaqui/appdate/pull/38#pullrequestreview-6431044177) は計装 fixture 追加前の `bd752a3a3370ab075da16c15d2edaac04922a7ca` が対象。[ライフサイクルと API 別挙動を検証する fixture の追加（Medium）](https://github.com/xiaqui/appdate/pull/38#discussion_r4993715994) も上記の計装追加で対応した。
- [Copilot の3回目のレビュー](https://github.com/xiaqui/appdate/pull/38#pullrequestreview-6431067565) は `3bcc59a42aabefdf16342922f895badd6b08158f` が対象。概要にネットワーク監視の解除と Activity 参照の懸念が出たため、登録を一回に限定し、終端で監視・保留中コールバック・画面参照を明示的に解放した。計装 fixture で実際の `watch()` を通し、登録・解除が一回ずつであること、接続通知がなくてもポーリングによって一回だけ進むことを検証できるようにした。
- 製品コードの最終変更 `4608f09d8a6635f881f80853b5f884de1f652950` で製品・単体の Kotlin コンパイルと JUnit 163 件が成功。追加 fixture の引数指定を修正した `50db75158d9fdefc6b4e488dfd81d629cd53df41` で全計装コードのコンパイルが成功。前者と後者の製品・単体ソースが同一であることを照合した。
- [最終製品コードの Copilot 再レビュー](https://github.com/xiaqui/appdate/pull/38#pullrequestreview-6431097575) の対象 SHA は `4608f09d8a6635f881f80853b5f884de1f652950`。新規インライン指摘はなく、概要で作業記録と検証証拠の提示を求められた。既存2スレッドは上記計装 fixture とコンパイル確認で対応。実機での OS 動作確認は未実施として残す。
- 製品・試験の最終 SHA `50db75158d9fdefc6b4e488dfd81d629cd53df41` の独立再レビュー（`/root/pr38_recheck`）は「計装fixtureで `attach` のラムダを `value` 引数に明示しただけで、検証内容と製品コードに変更はありません。前回の『未解決指摘なし』を引き継ぎます。」監視の二重登録防止、解除と画面参照の解放、通知がない場合のポーリングは前段の独立再レビューで確認済み。
- 実機・端末での計装実行、正式 Gradle/lint、verify-preview／重 CI、正式署名・配送・Release 公開・merge は未実施。

| 段階 | ローカル SHA | GitHub SHA | 一致した tree SHA |
|---|---|---|---|
| 既存実装 | `404610902884e35296f789ca6b3b51e3af1c8178` | `ceb6d14d4b391122828a56f16a7661aca6f59a9a` | `b039051846d9739fd21973ce65b22b3d4c76c384` |
| 指摘修正 | `b197264df50935c35f99d65b9b5ef87faa9866b9` | `e22c198b7d49c2d813641c8a2b5758656aef3c9e` | `00e18e04c41f00ef7d87fdcbdd3dd24c34744757` |
| 再レビュー指摘修正 | `ab8e27ec9566118c94d86c9b384a0d3ccffa494f` | `3c9580059cad6bf153c8cead672cc8983991b512` | `aff6c58f935abbb56582edf205d28190dd291adf` |
| 未開始時の集計維持 | `0d7a0c65194948603a00d916a6c101e324cc4a9a` | `bd752a3a3370ab075da16c15d2edaac04922a7ca` | `a6968bc0ac959264f2cbb2aa5442cf95cf856f67` |
| Copilot 指摘対応 | `d5ce3f850b916bab0f243765c816d73c7a1ccd61` | `8d4b65b1d1971923661dd0f2d38bcb1fd96f13c0` | `8abd623d5a104774843e4f97e4bb39318cc7c9c7` |
| 計装競合ケース補強 | `aba29f82abd76c645ba7d0fa0d201bdf1a09977e` | `3bcc59a42aabefdf16342922f895badd6b08158f` | `5f639fa8097a0bdddab762827fab75a72d36736a` |
| 監視登録・解除と回帰試験 | `b1bc88ce728c0f491aa3c68a9c79ac262212a492` | `4608f09d8a6635f881f80853b5f884de1f652950` | `3b238acee9171cda9ae0244965e702239d8b8196` |
| 計装 fixture の引数指定 | `746329f74fbaf842699624dc9bf8b5201c59d589` | `50db75158d9fdefc6b4e488dfd81d629cd53df41` | `2264edc5529d0279e4d010a2c5fec15ff6aafa7d` |

ブランチ更新前にリモート head を照合し、`expected_sha` と `force=false` で既存 PR に反映。反映後の tree を再取得して比較した。

## PR #37 自己更新後の版別検収導線の修正に着手

- 手動継続の発注識別子 `PR37/ab81b8d7d536987ee34466db5b4c3871c9214c86/high-4991225479`。前回発注7874705848は完了通知7879895456で終了。本件はTASKの再意図審査にあるHigh 1件に限定し、Auto Devを再発注しない。

## PR #37 自己更新後の版別検収導線の修正完了

- 発注識別子 `PR37/ab81b8d7d536987ee34466db5b4c3871c9214c86/high-4991225479`。[倫の限定差戻し](https://github.com/xiaqui/appdate/pull/37#issuecomment-7880058687)を実施。前回の保存APK自動取得・既閲覧本文の再利用と0.9.22/code39を継続。
- AppDate自身の通常詳細に最新版候補・前回候補の版を明示し、最新版の変更内容・APK操作・明示取得を維持。導入版のパッケージ・versionCode・署名と実際に導入済みのAPKのダイジェストを保存証跡と照合し、保存版のReleaseとAssetが一意の場合に既存の保存APK確認へつなぐ。同一版で検収導線を重複させず、不明・曖昧な場合は確認不能と表示。照合はワーカー上のローカル処理。導線を表示するための通信・永続化・新規画面の追加は0件。
- 最終製品head `134bb6c8be771ab84aed4f92bf1c9ca72dbccf25`（tree `cac7d395cd93a57d8799f0c989fd5e6a47f63621`）で、Kotlin 2.0.21によるAndroid 35 API参照コンパイル（製品・単体・計装）、JUnit 153件、差分・版情報の確認が成功。導入版A／候補B、同一版、証跡なし・署名不一致・曖昧な証跡、無効記録との混在、候補Bの変更本文・更新操作と保存確認Aの検収本文、選択前の通信0件を扱う回帰fixtureを追加し、計装コードのコンパイルを確認した。配送ツールとXMLは変更がないため、配送Python 36件とXML 4件の既存結果を再利用。
- GitHub Copilot（lite）の[初回再レビュー](https://github.com/xiaqui/appdate/pull/37#pullrequestreview-6428191178)で[無効な保存記録が検索全体を止めるHigh](https://github.com/xiaqui/appdate/pull/37#discussion_r4991315108)が出た。無効な行だけを除外し、有効な候補が複数ある場合は確認不能とするよう修正した。版の見出しと本文の対象も固定した。[最終再レビュー](https://github.com/xiaqui/appdate/pull/37#pullrequestreview-6428222822)は上記最終製品headで「No open issues」。Copilotが[元のHigh](https://github.com/xiaqui/appdate/pull/37#discussion_r4991225479)と追加Highを解決済みにした。寸評にはAPI23/24/34・計装の端末実行と実機検証が未実施と記載されており、検収は倫に引き継ぐ。
- [README.md](../README.md)・[RELEASE.md](../RELEASE.md)を更新。端末での計装実行・実機検収、正式Gradle/lint、verify-preview・重CI、正式署名・配送・公開、mergeは未実施。
- GitHubコネクタの `expected_sha`・`force=false` を用い、ローカルとGitHubのtreeを照合。

| 段階 | ローカルSHA | GitHub SHA | 一致したtree SHA |
| --- | --- | --- | --- |
| 着手 | `7d7b86b1a5232ce45b10e314e974f7df243cbe19` | `40488d692bec0a8cc451bcc1555c448468166c94` | `d282ab108071a26a2be6fdedb28df8bcbce31206` |
| 版別検収導線 | `8d6783d7a98fe7a593d6764dc754a4e64aa25029` | `5c8c739780e1b1002d1ea91fa055cfc2d9efc02b` | `4cef421147c4a2e557b0c1073ae3b626d818f4cb` |
| 保存記録除外・版固定 | `71bf34a88d4a936af0f7f0fbf9f90e050456a57f` | `134bb6c8be771ab84aed4f92bf1c9ca72dbccf25` | `cac7d395cd93a57d8799f0c989fd5e6a47f63621` |

## PR #37 保存済みAPKノート差戻し着手

- 発注識別子 `PR37/7874705848/e689fcd68dc3ce78a5f04675670b7ad30595d5f0`。倫の[限定差戻し](https://github.com/xiaqui/appdate/pull/37#issuecomment-7870893156)を今回の手動依頼で引き継ぐ。旧発注7870893524の置換コメントは7874705040。Auto Devが停止中で、対象の稼働中の実行とPR側の着手・完了記録がないことを確認した。同一発注の遅延到着は本記録を優先する。
- 保存APK確認のノート自動取得・選択閲覧済み本文の再利用だけを修正する。アプリ詳細の明示取得とAppDate 0.9.22/code39を維持する。

## PR #37 保存済みAPKノート差戻し対応

- 発注識別子 `PR37/7874705848/e689fcd68dc3ce78a5f04675670b7ad30595d5f0`。[倫の差戻し](https://github.com/xiaqui/appdate/pull/37#issuecomment-7870893156)だけを修正。先行再発注を重複実行せず、既存Draft PRを使用した。
- 保存APK確認に、取得済み・要求中の本文の共有と、未取得の対象Releaseだけの非同期取得（原則1件）を復元した。失敗後は明示再試行のみ。履歴で閲覧した本文も、確認した保存APK・配布元・Release・Asset・認証世代が一致するときに再利用する。アプリ詳細は未取得時に明示取得。既存のOS導線、GitHubの認証fallback、通常確認の最新版限定、プロセス内16件／本文16,384文字と保存形式を維持。
- 製品head `7a70091a50c2c16c6f0042f43057f6f86fa5997f`（tree `31d5777e254bd3534fe3dd26dfcfb397bf425be7`）で、Kotlin 2.0.21のAndroid 35 API参照コンパイル（製品・単体・計装）とJUnit 153件、差分・0.9.22/code39の確認が成功。計装fixtureには保存画面の検収本文・初回1件・復帰/再生成で追加0件、失敗後の明示再試行、詳細側と対象不明時0件、閲覧済み本文と誤対応の対照を追加し、コンパイルを確認した。配送コードとXMLに差分がないため、前回の配送Python 36件・XML 4件の結果を再利用した。
- GitHub Copilot（lite）の[独立レビュー原文](https://github.com/xiaqui/appdate/pull/37#pullrequestreview-6428054815)は上記製品headを対象とする。[High 1件](https://github.com/xiaqui/appdate/pull/37#discussion_r4991225479)は、自己更新後にさらに新版が公開された場合のアプリ詳細で、最新版ではなく導入版に検収表示をひも付ける提案。差戻しは「次の一点（保存APK確認のノート導線回帰）だけ」に限定され、通常詳細の最新版表示を維持すると指定しているため、その版選択は変更していない。保存済みAPK側は台帳の対象版に固定した。アプリ詳細側の指摘はスレッドを開いたまま倫へ引き継ぐ。
- 0.9.22/code39を維持。[README.md](../README.md)・[RELEASE.md](../RELEASE.md)で両画面の取得条件と実機検収項目を明記。正式Gradle/lint、端末計装、実機検収、意図審査、重CI、正式署名・配送・公開、mergeは未実施。
- GitHubコネクタを使用して `expected_sha` と `force=false` を指定し、tree SHAを照合した。

| 段階 | ローカルSHA | GitHub SHA | 一致したtree SHA |
| --- | --- | --- | --- |
| 着手 | `3c2c2aeea09c7c5b56b62b10e655a170dc36db83` | `a23777f358488f3a592ea034fe1be2c9660d2e68` | `9a6693967279be7364bf872d35e5e4e55fe57f79` |
| 差戻し修正 | `ab9967d8dc82256669d1efa838f584f1047100b9` | `7a70091a50c2c16c6f0042f43057f6f86fa5997f` | `31d5777e254bd3534fe3dd26dfcfb397bf425be7` |

## PR #37 AppDate 0.9.22/code39 着手（発注コメントID 7870377543）

- 発注識別子 `PR37/7870377543/0e8c1ae6944b73bbb0d32137e337d2393cb1abbd`。基点main `6da54b3ea6bc47a5346a5a988fdeb08b993d16ff`。最新版と保存済みAPKのノート・検収表示を対象とする。

## PR #37 AppDate 0.9.22/code39 完了（発注コメントID 7870377543）

- 製品・試験・再レビュー対象は [`116da4ccf3965c290b196c56b33b0e347a7ebb13`](https://github.com/xiaqui/appdate/commit/116da4ccf3965c290b196c56b33b0e347a7ebb13)、tree `7dc019c2a15a5fab1a299bfb974d683720d9fd4b`。本節の追記は文書だけ。発注時のheadから20ファイル、+605/-201行（製品コード・版設定 +490/-187行）。
- アプリ詳細は版→変更内容→既存APK操作の順に表示。検収・全文・技術情報は展開できる。保存APK確認は保存時の配布元・Release・Assetでノート対象を固定し、検収を初期展開する。導入状態をインストール成功と復帰時に再確認する。表示名を AppDate Center に訂正。
- GitHub・Forgejoの通常確認で取得した選択版の本文を再利用するため、ノート目的の追加自動要求は0件。明示取得は対象Releaseのメタデータ1件で、GitHub共通PAT拒否時には従来の匿名再試行が最大1件。履歴・Asset全件・APKは追加取得しない。配布元・リポジトリ・認証世代・タグ・Release・Assetごとに通信を共有し、本文16,384文字・結果16件をプロセス内で保持する。永続化の追加は0件。
- 試験は上記製品treeでAndroid 35 API参照のKotlinコンパイル（main・単体・計装）、JUnit 153件、配送Python 36件、main XML 4件の構文、`git diff --check`、`tools/delivery_version.py` の0.9.22/code39を確認した。配送Pythonは変更前の成功結果を配送コード差分がないため再利用。正式Gradle/lint、計装の端末実行、実機検収は未実施。
- 独立レビュー担当は GitHub Copilot（`copilot-pull-request-reviewer[bot]`、lite）。[初回原文](https://github.com/xiaqui/appdate/pull/37#pullrequestreview-6424858118)の対象は `b67f0701d24b6b251214ba69662606ab74db444d`。指摘2件を修正した。[古いcallback](https://github.com/xiaqui/appdate/pull/37#discussion_r4988792473)では現在の対象を再評価する。[Markdown小見出し](https://github.com/xiaqui/appdate/pull/37#discussion_r4988792497)では階層を保ち、同階層または上位で区切る回帰試験を追加した。[修正版への再レビュー](https://github.com/xiaqui/appdate/pull/37#pullrequestreview-6424879840)でCopilotが初回2スレッドを解決済みにした。再レビューの追加2件は、GitHub・Forgejoの通常確認で取得した追跡中の旧Release本文も保存画面へ渡す同じ提案。TASK.md第3節の「通常APIの既存応答を必要な最新版に限って活用」に従い、通常確認で旧版本文を保持する拡張は対象外と判断した。保存済み旧版は台帳の厳密な対応に基づき明示操作で該当Releaseだけを取得する。[GitHubの提案](https://github.com/xiaqui/appdate/pull/37#discussion_r4988812364)／[Forgejoの提案](https://github.com/xiaqui/appdate/pull/37#discussion_r4988812378)。
- 版情報と [RELEASE.md](../RELEASE.md) を更新。実機検収項目にはAndroid 6を含む上書き、両配布元、同一版・未導入・オフライン・回転、標準インストーラの成功・取消・失敗、および起動先からの復帰を記載した。端末検証と意図審査、重いCI、正式署名・配送、Release公開、mergeは倫に引き継ぐ。

GitHubコネクタで `expected_sha` と `force=false` を指定し、ローカルとリモートの内容をtree SHAで照合した。

| 段階 | ローカルコミット | GitHubコミット | 一致したtree |
| --- | --- | --- | --- |
| 着手 | `e1c5d7511165100e8b5a0ae3a2e1b713fa491653` | `7456a89bb139a486400d5297841d68e1e77bf968` | `fa4c710c53241a4e6c25181b8e3d4c768612b2a5` |
| 初回実装 | `67229f14c21148ec86f988e99c66ac5337deecd1` | `b67f0701d24b6b251214ba69662606ab74db444d` | `190ec8620f4b8471a59d721373281029ef80825e` |
| callback・導入状態表示 | `7ba7e224fe54cdb056c3b8d92684b4580f0b6656` | `dc86f6bd2b1272177716990e30ab73ed9d447d4c` | `e95274f8cc84681066d519775e1e6205a8e9251a` |
| 小見出し・回帰試験 | `c04029e28521de63f3ed3911c3b41a59537b590f` | `116da4ccf3965c290b196c56b33b0e347a7ebb13` | `7dc019c2a15a5fab1a299bfb974d683720d9fd4b` |

## 2026-12-19 AppDate 0.9.21/code38 発注準備（倫）

- 基点main `334e66ee33751620d139db10c6fb510ea946c880`、branch `work/appdate-0921-ui`、TASK先頭の①②⑦⑪⑫のみ。社長と逐項確認・承認済み。
- D案の縮小参照をdocs/assetsへ保存。製品実装・軽量試験・独立レビューは未着手。論君は発注コメントID、最新head、段階保存、試験とレビューの証拠を本書に追記する。重CI・正式配送・mergeは倫担当。

### PR #36 端末CI差戻し着手（発注コメントID 7869158115）

- 発注識別子 `PR36/7869157240/0d49caa3b690e40ea2cd8e41bdc069a79c51d74c`。基点main `334e66ee33751620d139db10c6fb510ea946c880`。
- [CI 50499234605](https://github.com/xiaqui/appdate/actions/runs/50499234605) の4項目に限定し、既存PR #36と0.9.21/code38を継続する。

### PR #36 端末CI差戻しの修正（発注コメントID 7869158115）

- [CI 50499234605](https://github.com/xiaqui/appdate/actions/runs/50499234605) のverify成功とAPI23/24/29/34の失敗を照合。API23/34のログで、設定OFF後の75,175回読み込み、承認変更時に伝播した例外、旧文言の検証失敗、API34の削除時保護競合を確認。基点mainと既存製品0.9.21/code38を維持。
- 製品：自動取得ONで始めた解析は従来のグローバルOFFガードと登録別pause・revision・回線・取消のガードを共用。OFF開始時の解析と停止中の明示個別確認も従来どおり。既存fixtureのOFF後0 read・保存なし・再利用回数のassertは維持した。
- 製品：一括取得は承認変更・停止だけ専用の中断として伝播させ、呼出元へ「保留」を返す。一般の回線保留・中断・照合エラーは従来経路を使用。fixtureで本文0 read・保存なしを確認する。
- 試験：詳細画面の待機条件と期待値を承認済みの「アップデート」に合わせた。通知fixtureは対象ActivityのDESTROYEDを待ち、onDestroyの保護解除後に削除する。ログでは失敗時の保護状態を直接取得していないため、終了競合の実機再現は未確認。製品の保護・削除条件は維持。
- 独立レビュー担当 `/root/independent_review`。Copilot専用の依頼経路を接続上確認できなかったため別担当を使用。レビュー原文「未解決のP0・P1・P2はありません。」「通知fixtureは対象Activityの `DESTROYED` を待ってから保存APKを削除します。製品のファイル保護は変更されていません。」レビュー対象 `d47db8a565534def9131791be80098b59b178a8f` → [製品コミット `2d7733efe79f73427701de92ac57988157292fec`](https://github.com/xiaqui/appdate/commit/2d7733efe79f73427701de92ac57988157292fec)、一致したtree `b0b80a316cc845c81382bbe8cc6e158b3695efa0`。着手記録 `b16d937f892488c982614b4dc03c25a79b2fdfdc` → `197dcabbc8d8629cef473c38ed30e58985268347`、一致したtree `c42ac0e86b19d802d47c9b2f01b6a31d809ce78f`。GitHub書き込みはexpected_shaとforce=falseを指定した。

- 最終製品treeでAndroid 35 API参照によるmain・単体・計装Kotlinのコンパイル、JUnit 147件、配送Python 36件、main XML 4件の構文解析、差分チェックに合格。端末計装と実機検収は未実施のため、CIで失敗した4件の端末での再検証は倫の再審査後の新規runに引き継ぐ。本完了記録コミットでは製品・試験・版情報に追加差分なし。

### PR #36 限定差戻し Auto Dev着手（発注コメントID 7868339382）

- 発注識別子 `PR36/7864366178/4dc7a694b5d84c2e5ee3a29afa8b8f09fed1655f`。先行の再発注 7864367480 に着手・完了記録がなく、既存成果から限定差戻しを引き継ぐ。
- 対象はGitHub保存APKのノート照合、非公開の明示インストール経路、通常画面の残存表示。基点main `334e66ee33751620d139db10c6fb510ea946c880`。0.9.21/code38とDraftを維持する。

### PR #36 限定差戻し Auto Dev完了（発注コメントID 7868339382）

- 対象は [倫の限定差戻し](https://github.com/xiaqui/appdate/pull/36#issuecomment-7864366178) の⑪・⑦a・⑦b/c。0.9.21/code38の同じDraft PRを継続。製品コードは開始時比126行追加、44行削除。
- ⑪：保存台帳のAsset identityを承認済みの配布元に対応させ、ReleaseIntegrityの正規化で検証記録と照合する。旧GitHub形式、統合GitHub、改名、Forgejoを確認対象とし、別配布元・重複は通信しない。対象Release既取得時は既存本文を利用し、未取得時の通常1要求と認証fallback時の上限は従来どおり。
- ⑦a：保存ファイルを指定した非公開SavedActivityへの明示要求を、OSへの受け渡し直前に一度だけ消費する。再照合中の画面再生成でも保留要求を保持し、旧画面から返ったAPI23未commitセッションは破棄する。外部共有・通知・保存一覧は手動開始。既存の安全照合、提供元許可、OS同意と結果処理を使用する。
- ⑦b/c：通常詳細では導入版のversionNameを優先し、過去Release詳細はアプリの表示名または人間可読な代替名を使用する。技術詳細・内部の版比較は従来どおり。元の改名実機症状は根因未確定とし、RELEASE.mdの検収に記載。
- 独立レビュー担当 `/root/independent_review`。利用可能な接続にCopilot専用の依頼経路がなく、契約内残量も確認できなかったため別担当を使用。初回指摘のOS起動前再照合中の回転と実入口のfixture不足に対し、受け渡し直前まで要求を保持し、ステージ破棄とActivityの手動・明示経路のfixtureを追加した。最終レビュー原文：**「未解決のP0・P1・P2はありません。」** 「計装試験は未実行で、再照合中に回転するタイミングとAPI23のActivity経路は実行確認していません。」
- GitHub書き込みでは毎回expected_shaとforce=falseを指定し、ローカルとリモートのtreeを照合。着手 `d9c17453897592f22a4f7ac3826fdf9cb998f342` → `f0a9a9f99091f9bcb1727019d47b61f9932dc4cd`（tree `bc7317008ada6690cf8d5e26479c58da4e388079`）。独立レビュー済み製品 `26b3a28ea79f32ad4a7237e133499b20b35f6d44` → [`be15aff5eae5f8b9a579bb0f8eee7206df1d3c6c`](https://github.com/xiaqui/appdate/commit/be15aff5eae5f8b9a579bb0f8eee7206df1d3c6c)（tree `98b86bcebd09534b73785642f1ab42a48d7afed3`）。後続の完了記録は文書のみ。

- 最終製品treeでAndroid 35 API参照のKotlinコンパイル（main、単体、計装）、JUnit 147件、配送Python 36件、main XML 4件の構文解析、差分チェックに合格。前回未実行だったJUnitを今回実行した。計装の端末実行、実機、正式Gradle/lint、重CI・配送は未実施。Z3TCを含む実機検収と倫の意図審査へ引き継ぐ。

### PR #36 AppDate Auto Dev開始

- 発注コメントID `7860902402`、開始head `05ffb27d24122ae1df290012ee636f72d829cc85`、基点main `334e66ee33751620d139db10c6fb510ea946c880`、TASK blob `55540d47b99483d052273263b2b5eada34e9821c`。対象PRのトップレベルConversationコメントがxiaquiによる装飾・空白・改行なしの `WORK_PILOT_START` と完全一致し、branchと本記録に同じ発注IDの開始・完了がないことを確認して着手した。
- 現行TASK先頭の0.9.21/code38（①②⑦⑪⑫）のみを対象とする。自己承認、意図審査、`verify-preview`、重いCI、正式署名・配送、Release公開、mergeは禁止のまま進める。

### PR #36 AppDate Auto Dev完了（発注コメントID 7860902402）

- 実装・独立レビュー固定head：`a64214209b0d08351bf30ce3aa991f507d64ba0c`。0.9.21 / versionCode 38として、①改名成功後のダイアログ廃止、②登録別の更新一時停止、⑦アップデート/インストール導線と表示名整理、⑪保存APK確認の厳密対応Releaseノート、⑫AppDate (Center)名称・Dアイコン・共通タイトルのトップ復帰を実装した。
- 軽量確認：`python3 -m unittest discover -s tools` 36件成功、全main XMLの構文解析成功、`git diff --check` 成功、`tools/delivery_version.py` で `version_code=38` / `version_name=0.9.21` を確認した。追加fixtureはpause永続化/自動対象除外、Release表示名優先、ノートのrelease/tag/asset一致と16KiB上限、top/busy判定を追加した。作業環境にGradle/Android SDKがないため `testDebugUnitTest` とAPI23実機確認は未実施で、倫の後続工程へ明示して引き継ぐ。
- 独立レビュー：別担当がbase `334e66ee33751620d139db10c6fb510ea946c880` から固定headを再レビューし合格。初回指摘の既存StoreActivity再利用時のtop復帰、処理途中pauseの未処理repo通信、試験fixture不足、旧見出し・ActionBar導線を修正後、新規P0/P1/P2なしを確認した。
- 影響：自動/一括処理はpause済みrepoを対象作成時と各repo直前に除外し、個別明示確認だけは通信可能だが自動保存・通知を行わない。Release名は既存API応答だけを利用し追加通信なし。保存APKのノートは既存台帳のsource/release/assetを使い、キャッシュに本文がない場合だけ該当Release IDを1件取得し、失敗・不一致・オフラインでもインストールを妨げない。
- 保存・遷移：追加永続化はregistrationの`paused` booleanだけで、旧データはfalseへ安全に移行する。Release名/本文やノートの新規台帳・全履歴キャッシュは追加していない。共通タイトル復帰は`CLEAR_TOP|SINGLE_TOP`と`top`要求で既存StoreActivityを再利用し、処理中は無効化するためActivity積み増し・処理再起動・追加通信を生じない。新規scheduler、二重走査、正式配送用状態は追加していない。
- 未実施：自己承認、意図審査、`verify-preview`等の重いCI、正式署名、正式配送、Release公開、merge。倫へ引き継ぐ。

### PR #36 意図審査差戻し Auto Dev再開（発注コメントID 7863760433）

- 対象コメントがxiaquiによるトップレベルConversationコメントで、本文が空白・改行・装飾なしの `WORK_PILOT_START` と完全一致することを確認した。開始headは `a776a7aa91dae0f8b5fd3e3975af021ec023c1c9`。PRコメント、branch、既存の本記録に同じ発注IDの開始・完了がないことを確認した。
- 現行TASKの「2026-12-19 倫の意図審査差戻し」だけを対象とし、既存0.9.21/code38実装を維持して⑦a・⑦b/c・⑪・⑫bの不一致と①②の証拠不足を最小修正する。対象外項目、新規PR、実装やり直し、自己承認、意図審査、`verify-preview`、重いCI、正式署名・配送、Release公開、mergeは禁止のまま進める。

### PR #36 意図審査差戻し Auto Dev完了（発注コメントID 7863760433）

- 最終製品・独立レビュー固定headは `4c2a337b585a6d3a85eedf1511a7d291b52f409e`（tree `eea884daae70e6858c86d87e8002c7f40502d735`）。この後の完了記録commitは文書だけで、PR完了通知にbranchの最終headを記す。開始headから14ファイル、+266/-78。0.9.21/code38、applicationId、minSdk23、既存署名・保存形式を維持した。
- ⑦a：明示した「アップデート」「インストール」だけが、取得・検査・保存または保存済み照合後に既存API23 Session/API24+経路を自動開始する。通知・保存APK一覧は従来どおりリリースノートを表示して手動開始。例外回線、提供元許可、OS同意、結果照合は維持し、README/RELEASEを一致させた。
- ⑦b/c・⑫b：内部`app-…`の代わりに承認済み配布元repo名を用い、通常詳細はversionNameを優先する。トップ状態を明示判定し、共通タイトルはトップ上で結線せず、`top()`も完全no-opとした。Release名優先順、内部識別・versionCode比較、既存Activity再利用は維持した。
- ⑪：保存台帳のasset identityから実際のsource/Release/Asset bindingを一意に1件だけ選ぶ。不一致・重複時は通信せず、既存本文がなければそのRelease metadataだけ通常1要求、共通PAT拒否時は既存の安全な匿名fallbackを含め例外最大2要求。別binding、全Asset一覧、履歴、APKへfallbackしない。Release/Asset指紋単位の16件有界プロセス内single-flight/result cacheでA→B→A、再描画、同名path別Release、古いcallbackを分離し、新しい永続台帳は追加していない。
- ①は既存RepoMigrationの同一ID改名・失敗・認証/保存保持fixtureを確認し、元の実機症状の根因は再現できず未確定のまま。②は処理途中pauseを各配布元要求前と一括取得の転送・保存前にも再確認し、後続通信・自動保存・通知を止める。停止中候補を一括から除外し、個別明示確認は使えても自動保存/通知しない。解除後は既存選定へ復帰する。
- 軽量確認：`python3 -m unittest discover -s tools` 36件成功（修正前後とも再実行）、main XML全件構文解析成功、`git diff --check`成功、`tools/delivery_version.py`でcode38/0.9.21を確認。保存元binding順逆転/重複、Release metadata 1要求/Asset pagingなし、A→B→A/同名path別Release、トップ状態、内部ID代替、paused候補のJUnit fixtureを追加した。作業環境にGradle wrapper/Android SDKがないためJUnit、API23/24+実機、Activity再生成・実通信は未実施で、未実施を合格扱いしない。
- 独立レビュー担当は `/root/pr36_rework_review`。初回固定head `66335fb7e68cef55bd96d07498d88a3e74f27ec5` でP1を2件（複数bindingから保存元を一意にしない点、pathだけの単一結果cache）指摘。上記の保存元1件化・指紋別有界cacheへ修正した。再レビュー原文：**「P0/P1/P2なし。再レビュー合格。」** 固定head/treeは本節冒頭。Copilot専用レビュー要求経路はこの実行環境にないため、担当識別可能な別担当レビューを使用した。
- 未実施：自己承認、倫の意図審査、`verify-preview`等の重いCI、正式署名、正式配送、Release公開、merge。倫の再審査へ引き継ぐ。

## 2026-12-09　AppDate 0.9.13/code30　Draft PR #25

- API 23はセッションIDと試行を対応させ、最終成功と元画面の前景復帰を確認する。API 24以降は標準インストーラのActivity結果を試行ごとに受け取る。Android 7のAOSP実装を確認し、旧結果欄の公開ステータス0も成功のActivity結果と組み合わせて扱う。
- 保存APKで検証したパッケージ・versionCode・署名と導入済みアプリを照合し、起動可能な場合だけ一度表示する。回転時は試行をメモリ上で保持し、プロセス終了後は起動案内を復元しない。「起動する」選択後も再照合する。
- 独立レビューでは重大・高優先の指摘なし。API 23の同じ最終結果で通知が重複し得る指摘を受け、最終結果でコールバックを無効化した。起動Activityのない導入済みパッケージをfixtureに追加した。
- 正式鍵なしのCI結果はPRのChecksを参照。OS結果を置き換えたfixtureで試行結果を確認する。実機の回転操作・起動時例外・自己更新は未確認。Z3TCとAPI 24以降の実機検収を行う。正式配送は倫の審査後、マージは実機検収と社長承認後。

## 2026-12-08　AppDate 0.9.12/code29

- 初期値OFFのVPN経由Wi-Fi許可を追加。既定VPNにWi-Fiや非Wi-Fi輸送方式の明示がなく、別の非VPN Wi-Fi接続がある場合のみ、既存APK通信の共通判定で許可する。
- APK転送中も既存のチェック箇所で条件を再判定する。Androidの既定経路で通信し、Firewallの許可設定に従う。
- 単体試験で設定・回線条件、端末fixtureで保存なし解析・保存再利用・転送途中のWi-Fi消失を確認する。実際のVPN下位経路とZ3TCのNoRoot Firewall比較は実機検収項目。鍵なしCIと独立レビュー結果はPRに記録する。

## 2026-12-08　AppDate 0.9.11/code28　Draft PR #23

- 一括取得は解析済みの互換更新かつ未保存に限定。対象の検出はAPKを転送せず、保存済み判定は既存の照合をローカルで実行する。承認後は対象Asset・導入状態を再確認する。
- 一括ボタンとダイアログは同じ候補一覧を使用。確定Wi-Fiでも内訳確認を表示し、判定不能時は既存の今回のみ許可を使う。容量は実バイト数から十進MB、小数第1位で統一。内部上限は536,870,912 bytes。
- 未解析のBubbleだけが残る場合の実機表示、互換更新がある場合の内訳、Wi-Fi状態別のダイアログは0.9.11の実機検収対象。正式鍵なしCIと独立レビュー結果はPRに記録する。

## 2026-12-07　AppDate 0.9.10/code27

- 起動・外部アプリからの復帰時の1時間省略を撤去。実行中の起動確認は集約し、次の独立した確認ではReleaseを再取得する。
- 手動・自動のAPK解析条件を共通化。Wi-Fi時は必要なAPKを解析し、自動保存ON時のみ解析済み一時ファイルを引き継いで保存する。
- 最新APKが未解析の場合、保存済みの単一AppIdentityと端末署名が一致すれば導入版を表示する。更新適格性は引き続き最新APKの検証結果で判定する。
- 鍵なしCIと独立レビューはDraft PRに記録。短時間配送後の復帰、Z3TC NoRoot Firewall、BIG/Hand、実API消費は実機未確認。

## 2026-12-07　0.9.9/code26　Draft PR #21

- v0.9.8統合後のmainを基点にETag専用キャッシュ・条件付き要求・304処理を撤去。通常GETで毎回のJSON応答を処理する。
- 0.9.8では鮮度コンテキストの不一致だけで単独登録・統合GitHub配布元の解析結果が空になっていた。アクセス再確認後に同じ配布元・Release/Asset・名前・サイズ・更新情報・SHA-256と照合条件が一致する場合は保持。旧コンテキストとPAT変更のfixtureを追加。
- Z3TCの実際の原因、0.9.9での実PAT対象外repo、BIG/Hand差・保存整理は実機未確認。認証診断の追加は後続候補。鍵なしCIと独立レビュー結果はPRに記録。

## 2026-12-07　Draft PR #20　AppDate 0.9.8/code25

- 基点 main `04fb0d2c`。公開 v0.9.7 APK実体は code24、applicationId は `jp.xiaqui.artifact.store.preview`。SHA-256 `04414447e3f24d5ee7ca45cf4e169ba5ffae2656d0c3db2407dc2299ae274e8e` と証明書指紋 `dcfd2c8122274ec4148473c96b1853989c8d22e58e445d6ec4889ad5b34dffb2` を確認。
- 個別PAT、共通PAT、匿名の優先順。共通PATが通常の401/403/404の場合だけ匿名を一度試行。一次枠は認証別に待機し、二次制限と種別不明の429はAPI全体で待機する。登録編集時のrepo同一性と旧Release確認にも同じ待機状態を適用。既知の公開APKとSHA256SUMSは検証可能な直接URLから匿名で取得する。
- 起動・復帰時の鮮度は配布元ごとに1時間。暗号化済み認証レコードの変更を検出して再確認する。復帰時のローカル導入状態は通常の画面再描画で更新。Release取得後のAPK検査エラーを区別し、成功したメタデータで再開する。
- 認証付きメタデータのETagと構文検証済みの応答本文をメモリに保持。資格情報とクエリ込みのendpoint単位、最大16件・合計1 MiB。プロセス再起動後や本文欠損時は通常GET。304にもネットワーク要求が1回発生する。匿名には条件付きGETを使わない。
- fixtureの判定値は小規模Release一覧1要求、続く既知の公開APK・SHA256SUMSのAsset API 0要求、短時間復帰のメタデータ追加0要求。手動確認は追加1要求。条件付きGETは初回200と次回304の計2要求で本文取得1回。実API枯渇を誘発する試験は行わない。
- 独立レビューで旧版を経由した空URL・digest、共通PAT拒否後の公開Asset ID取得、未検査APKの復帰、内部再選定、壊れたJSONへの304再利用を確認し修正。保存整理・Wi-Fi・署名・SHA256SUMS・Forgejoは既存端末試験の対象。鍵なしCIの最新結果はPRのChecksを参照。
- 0.9.8実機でのPAT対象外公開repo、BIG/Handの差、古いAPK整理は未確認。正式配送は倫の品質審査後、mergeは社長の実機検収後。

## 2026-12-06 Draft PR #19：倫の差戻し対応

- 審査基点 `87fee56ead41e1fd21c64f426c1a03f838ab7966`。匿名一次枠を検出した応答と、同枠の待機中の両方で、保存済み共通PATを1回だけ選択できるよう修正。同じ匿名枠への再要求を抑え、認証付き枠と二次制限では切り替えない。
- 一次枠待機中に共通PATで取得できたことだけでは、そのrepoを認証優先として記憶しない。匿名枠の回復後は通常の取得順に戻る。公開Assetの匿名直接取得と既存の検証は従来の経路を維持。
- 初回応答・待機中、共通PAT権限拒否、共通PAT枠枯渇・差替え、解除後の復帰、匿名直接取得をfixtureに追加。重複して届いた一次枠・二次制限を別々に保持し、二次制限や種別を特定できない応答が有効な間は切り替えない。BIG／Handの実機403の原因は未確定。

## 2026-12-06 Draft PR #19：0.9.7/code24

- 基点 main `85fc94a730e58b7238fd529d7a9a1527fd759fc5`。作業branch `work/appdate-097-usability`。PR #16は別件。公開版 v0.9.6 実体は code23、minSdk23、既存applicationId、既存証明書SHA-256 `dcfd2c8122274ec4148473c96b1853989c8d22e58e445d6ec4889ad5b34dffb2` を確認した。
- API23でもアプリの既定経路を示す `activeNetwork` を使う。旧APIの `activeNetworkInfo` はVPNの下位経路を返し得るためWi-Fiの証拠にしない。既定経路変更、capabilities未取得、Wi-Fiと別輸送方式が混在するVPNは判定不能として扱う。別Wi-Fiは診断のみ。設定・接続を転送時も確認し、手動許可はその操作で失効する。
- GitHub APK転送は接続・HTTP応答・本文の段階を区別する。APK通信の読み取り無通信上限は30秒、接続は従来の10秒。連続してデータが届く取得には総時間制限を設けない。NoRoot Firewallと読込遅延・VPN誤判定・転送失敗の具体的な因果は未確定。
- 公開Assetの正規URLとGitHubメタデータのSHA-256がそろえばAPK・SHA256SUMSを匿名HTTPSで取得する。両方のSHA-256を確認し、Asset ID経路を残す。一次枠、二次制限、通常403、転送先応答は別扱い。取得済みの公開Assetと他経路は利用できる。既存公開APKとSHA256SUMSの実体を、匿名直接取得して照合した。
- 既知情報から新規にAPKとSHA256SUMSを各1回取得するHTTP fixtureではAsset API 2件から0件。Release一覧を含め各2回取得するfixtureの期待値はAPI 5件から1件。詳細の埋め込みAssetは列挙を省略し、自動更新の直前に解析したAPK実体を選定後の保存で再利用する。
- 保存上限は従来値を維持。新APKの検証後に保存情報を確定し、古いRelease APKを必要な分だけ整理する。最新の互換復旧候補・使用中・準備済み・再取得できない取り込みAPKのみで上限に達した場合は保留。旧履歴を残す。
- 独立レビューで、タグ・ファイル名のURLとAsset IDの結び付け、保存情報とAPKの確定順序、共通PAT経路、一覧更新通知、取得中APKの保護、解析済みAPK再利用を確認し修正。実機Z3TC/Z4T、BIG/Hand、NoRoot Firewall ON/OFFは、倫品質審査後に公開候補で検収する。

## 2026-12-04 最終状態：0.9.6 完了

- 製品PR #17、検収済みhead `3d9e16e719069e5903bbf1b54d74bbda7a56f19d`、merge `42b4c838e248f155fd5145da36337bd29ba19d22`。
- 鍵なしCI 47300582389、API23/29/34合格。配送基盤PR #18を先行統合し、配送run 47312752308成功。通常Release v0.9.6、code23、既存署名維持。
- 社長実機検収合格・「まじおk」でマージ済み。配送済みAPKはそのまま。再配送なし。PR #16は未解決の別件。

--- 

### 実装・関連回帰の保存

Draft PR #17、基準main `55d31003`。実装 `91929e28`、旧GitHub保存識別子・登録統合の回帰を `a7ea4962` に保存。旧予約タグの除外と旧JSON互換を残し、通常確認後の統合・表示名順に変更。ローカル鍵なしビルドと独立レビュー中。

## 0.9.6/code23 配布元統合

基準main `55d310030fec91fde01aabd68f5d357d517f10c6`。現在APKの一致による登録統合、旧保存APK互換、検収専用UIの退役、表示名順を同一Draftで検証する。正式鍵なしのローカル試験を使用する。

# WORK_PROGRESS

## 2026-12-02 設計保存

- 基準main: `8f02613`
- branch: `work/acceptance-releases`
- 対象: マージ前検収APKの識別・明示取得
- Forge参照: PR #32 head `172f2404a9cbeaa88a58dd2791fd6c4a3958984f`

完了した工程は、最新TASK・AGENTS・README、rin共通指示、Forge PR #32と`docs/ACCEPTANCE_SIGNING.md`、AppDateのprovider・通常候補選択・完全性検証・保存・UI経路の確認、および送受信契約の確定である。

予約タグを `appdate-acceptance/v1/pr-<PR>/<40桁source SHA>` とし、同じ完全SHAのtarget、APK 1件、SHA256SUMS 1件、APK実体のpackage/版/署名を一組にする。予約prefixの不正分類は通常候補へ降格させない。検収Releaseは通常の自動処理から隔離し、詳細画面からだけ明示取得する。旧クライアント対策が確立するまで実Release公開は禁止する。

次は分類モデルとprovider解析、永続化、通常選択からの除外、明示UI、導入済み検収・正式昇格・競合表示、回帰fixtureを実装する。続いてunit/lint、API23/24/29/34 CI、独立レビュー、固定署名preview配送を行う。実機検収と明示承認までマージしない。

## 2026-12-02 主要実装保存

- Draft PR: #15
- 設計保存remote head: `56ceb4694fc509e01029f16ab9d4591c4d5e829b`

予約タグの厳密解析、GitHub/Forgejo両providerの分類、分類と取消状態の永続化、通常候補・自動処理からの除外、SHA256SUMS必須ゲート、削除済み検収履歴の保持、アプリ詳細からの明示一覧・取得、保存履歴のPR/source表示、導入APK実体のSHA照合による「検収中」と正式昇格、同一code別実体の停止表示を実装した。0.9.5/code22へ更新し、CI対象branchとAPI23/24/29/34条件を追加した。

分類・通常候補非干渉・取消保持・codecのunit testと、device matrixで動く分類回帰を追加した。次はCIでコンパイル/unit/lint/deviceを実測し、失敗を修正する。合格後に独立レビュー、最終headレビュー、固定署名preview配送を行う。

## 2026-12-02 独立レビュー修正

- 先行CI run `46834315525`: verify、API 23/24/29/34 success
- 独立レビュー: P0なし、P1 5件、P2 1件

通常版と検収版の同一SHA fallback混入、一覧を開くだけで全候補APKを取得する挙動、通常版とのpackage/署名照合不足、同一Release IDの分類変更、配布元解除後の導入済み検収表示欠落をP1として修正した。通信・認証失敗中の前回履歴を現在有効と見せない表示も追加した。

検収一覧はRelease metadataだけで開き、対象詳細の明示操作で1件だけAPK情報とSHA256SUMSを確認する。取得前に通常版の一意なpackage/署名、対応OS、導入済み版との非降格を共通ゲートで照合する。分類変更済みIDは通常候補に戻さず安全停止し、解除済み配布元の履歴は取得不能のまま「検収中」判定にだけ使用する。修正headのCI・再レビュー後にpreviewを配送する。

## 2026-12-02 最終検証

- source head: `2b119fe38e6d781620320122570f8e564c4ae91b`
- CI: run `46863717974`
- verify: unit / lint / 固定署名本体APK / androidTest APK 成功
- device: API 23 / 24 / 29 / 34 成功
- 独立最終再レビュー: P0 / P1 / P2 なし

再レビューで追加された、通常最新版が未解析・複数APKで比較不能な場合の安全停止、通常履歴が検収版だけになった場合の保持app identity、導入済み同codeのAPK実体digest照合も回帰へ含めた。次のdelivery-only commitはこのsource headの検証済みbundleとdevice結果を再利用し、再ビルドせず0.9.5/code22 previewを配送する。PR #15はDraft/openのままとし、実機検収と明示承認までマージしない。

### 2026-12-04 PR #17 再開・最終確認

- 基点main `55d310030fec91fde01aabd68f5d357d517f10c6`。保存済み `ccecad616c8917f53ddc125cb5bbce3f4979f3b9` から再開し、独立レビュー対応を `2ac6e4ea26cba503ffdad960d8f750473dec9674` に保存。最新公開版は [v0.9.5](https://github.com/xiaqui/appdate/releases/tag/v0.9.5)。候補は0.9.6/code23、applicationId `jp.xiaqui.artifact.store.preview`、minSdk 23、targetSdk 35。
- A〜Dの保存済み実装を保持。検収専用の一覧・取得・昇格表示と導入APKの専用ハッシュ取得を退役し、旧予約タグの除外、取消・旧JSONと保存台帳の読み取り、通常APKの実体digest検査は維持。現在APKの同一性による配布元統合と旧GitHub保存識別子互換を保持し、トップ一覧は表示名で整列してから20件ずつ表示する。
- 独立レビューのP2対応。確認済みの一致先からプレリリース設定を引き継ぎ、承認までに更新された配布履歴を古い候補で置き換えない。統合時の版限定選択は通常時と同じ失効条件を使用。同順位で先に並ぶ元が確認失敗した場合も必要なSHA256SUMSの証拠を要求する。旧保存識別子は同じGitHub配布元に限定。詳細の行タップは内容で選び、21件が2ページに分かれる回帰を追加した。別担当による修正後の再レビューでも未解決P0/P1/P2なし。
- 正式鍵なしのローカル検証。Kotlin 2.0.21 / Android SDK 35で本体・JVM・Android計装テストのソースをコンパイル。JUnit 4.13.2で全93件成功。インメモリのAndroid設定を使ったJVM代替実行で、統合後の旧保存APK検索、設定継承と古い承認結果の排除を含む既存・追加回帰2件成功。AAPT2のリソース処理、候補版メタデータ、D8のAPI 23向け本体コード変換を確認。
- Gradle 8.9ではAndroid Gradle Plugin 8.7.3の解決時点で停止したため、Gradleの `testDebugUnitTest` / `lintDebug` / `assembleDebug` / `assembleDebugAndroidTest` は未完了。デバイス接続なしのためAPI 23を含む計装の実行と実機上書きは未確認。配布済みの旧版と同じ署名による上書きの検証は後続の実機検収。
- mainとの差分はTASK許可内の20ファイル。Gradleの変更は候補版2行、workflowに変更なし。正式鍵・旧CI・配送・マージは実施せず、既存 [Draft PR #17](https://github.com/xiaqui/appdate/pull/17) で返す。PR #16の保存済みForgejo APK照合の根因調査は別TODO。

### 2026-12-04 倫による鍵なしCI追加（社長承認）

- PR #17の製品head `3e3259c73371bd773048fa0e76b808c369c2cc2e` から継続。ローカルGradleの依存取得失敗を解消するため、既存GitHub ActionsのJDK17/Gradle8.9/端末試験を利用する。追加許可差分は試験用 `.github/workflows/keyless-check.yml` と既存 `device-checks.sh` の鍵なしモード、および本記録のみ。旧android.yml/stable.yml、製品、正式鍵、配送設定は変更しない。
- PR #17のbranch push限定・contents read・Secrets参照なし。unit/lint/debug本体・計装APKを一度buildし、同一runのテスト専用ArtifactをAPI23/29/34で共用する。既存の全計装・再起動・小画面試験を実行。正式署名済み旧0.4.2との上書き試験だけは鍵なしモードから除外し、実機検収と区別する。旧CI・正式署名・Release・mergeは禁止。
- CI結果は未確定。GitHub上の該当runとheadを照合してから合否を判定する。

### 2026-12-04 鍵なしCI初回結果・UI回帰試験の期待値修正

- [run 47299266364](https://github.com/xiaqui/appdate/actions/runs/47299266364)、head `074e8db955748054cc024fa1fd53440461476e9d`。verify成功（Gradle unit/lint/本体・計装APK組立、Android Debug署名、0.9.6/code23、applicationId/minSdk23確認）。API23/29/34はすべて56件中2件失敗。
- 3 APIで同じ2件：`PostPhaseTest.sortsDisplayNamesBeforeSplittingPages` は表示名順自体が一致しているが、期待値が既存の「 · Android 要確認」表示を欠いていた。`sevenRowsAndDetails` は同じ接尾表示を考慮せず対象行を特定できなかった。UIの既存表示は正しい。両試験の期待値と対象行を実際の既存タイトルに揃え、順序・20件/21件・詳細表示の検証を保持する。製品コード・workflowは変更しない。
- 修正後の鍵なしCIを再実行する。再試験の合格までは品質・配送承認保留。旧CI、正式鍵、Release、mergeは未実施。

## 2026-12-12 意図審査後CI・自動配送とReleaseノート転記

- 基点main `e372f5029ff6a84b7c82d27bd910fa0c1d15f598`。GitHub上の実装・試験対象 `ff5dca8508e368ac4e880706171da9a1f1825a35`。最終headはDraft PRの記載を参照。実装後の差分はREADME、AGENTS、配送運用、作業記録のみ。
- CIは明示的なラベル付与から開始。基盤PRではPython回帰と使い捨て鍵でのrelease variant検証、製品PRでは従来のverifyと4OSの試験を行う。信頼済みmainの配送はGitHub APIと固定head/baseのGit差分から条件を照合する。既存の隔離署名、通常Releaseと手動request経路に接続し、承認SHAの `RELEASE.md` を公開本文へ追加する。手順は [AppDateのCIと正式配送](APPDATE_DELIVERY_JA.md)。
- AppDate PR #25の [run 48108997004](https://github.com/xiaqui/appdate/actions/runs/48108997004) で、GitHub RESTのworkflow ID 440654689、attempt 1、`verify` と `device (23/24/29/34)` のジョブ名、およびジョブの `run_id`・`run_attempt`・`head_sha`・ステップ構造を確認した。XIKING PR #24でCI成功後のbot予約・通常Release・通知、およびPR #23の403修正で付与した権限を確認した。
- 正式鍵なしのPython回帰33件、actionlint、署名・再照合スクリプトの `bash -n`、`git diff --check` に成功。実APKの最小fixtureをSDK35のAAPT2で生成し、既存署名スクリプトと使い捨て鍵でpackage・版・minSdk23・非debuggable、v1/v2署名を検証した。製品の `assembleRelease` はローカルのGradleがAGP 8.7.3を解決できず未完了。
- 別担当の独立レビューで可変PR差分、取消・競合の再照合、手動配送通知、製品パスの分類を指摘。固定SHAのGit差分と、最新PR・コメントの再取得、APK添付直前の再照合、通知の共通化、文書判定の修正を反映した。別担当が33件と静的検査を再実行し、未解決P0〜P2なし。
- 移行前のPR作成・更新起動を避けるため、発火制御を最初に独立コミットし、実装と資料をすべてpushしてからDraft PRを開く。重いActions、正式署名、Release公開、実機検収、mergeは本Workで実施しない。倫の意図審査後に基盤PRの鍵なしGradle CIを行う。AppDateのopen PRにおけるラベル付きrunのPR linkage・run-name、正式配送と通知は次の製品PRで本番確認する。

### 2026-12-12 PR #26 倫のP1指摘修正

- 基盤CI [run 48952929091](https://github.com/xiaqui/appdate/actions/runs/48952929091) はhead `0a6c1e1d3e68ad0a0afc0100bfdc67935b4f9073`、base `e372f5029ff6a84b7c82d27bd910fa0c1d15f598`、attempt 1で成功。実REST応答ではrunの `name` と `display_title` が厳密な動的run-nameであり、workflow詳細APIはID `440654689`、固定name `AppDate keyless check`、path `.github/workflows/keyless-check.yml` だった。
- 配送gateを実応答へ合わせ、live runの `name` と `display_title` はPR番号・head・baseを含むrun-nameとの完全一致を必須にした。workflow詳細の固定ID・name・path、run/envelopeのrepo・event・head/base・単一PR linkageも維持する。基盤merge前でworkflow_run envelopeの実nameは未取得のため、既に照合した動的run-nameまたは固定workflow名の2値だけを許可し、それ以外は停止する。
- 正常2形式と、live run名・envelope名・display titleの改変拒否をfixtureへ追加した。Python回帰34件、actionlint、署名・再照合スクリプトの `bash -n`、`git diff --check` に成功。実run JSONを使った読み取り確認でも正常2形式を受理し、未知名を拒否した。別担当の独立再レビューで未解決P0〜P2なし。修正コードheadは `efb4e941c37ce491916fd6798610805e66f6363d`。重いCIの再起動、正式配送、mergeは実施していない。

### 2026-12-12 PR #26 倫の簡素化指摘修正

- `run_link` でworkflow・PR・head・baseを特定した後、まず完全一致の承認コメントを探索する。承認がないrunは正常終了し、承認があっても `verify-preview` 以外のラベルなら対象外として正常終了する。対象runの不正な表示名だけを停止対象とした。
- 信頼根はworkflow詳細APIの固定ID・path・nameと、live runの厳密な `display_title` に整理した。可変な `run.name`、workflow_run envelopeの表示名、重複していたtitle照合は認可根から除外し、未知workflowと承認要件は厳格なまま維持した。
- 初回選定では5ジョブ・必須ステップ、固定SHA差分、候補版を含む不変条件を一度だけ検査する。署名前・公開前の再照合は、同じ承認と予約、最新main・PR head/base、同じCI run/attempt/success、取消、手動request競合、対象Releaseの有無という可変条件に限定した。ジョブ一覧、固定差分、版を再取得しない回帰を追加した。
- Python回帰35件、`py_compile`、actionlint、署名・再照合スクリプトの `bash -n`、`git diff --check` に成功。別担当の独立再レビューで未解決P0〜P2なし。修正コードheadは `4e4c38e327a5fa92ebba7c1c30a58a2b9160a7ed`。成功済みの基盤CI run 48952929091を再利用し、重いCI、正式署名、Release公開、mergeは実施していない。

## 2026-12-12 0.9.14 更新確認の軽量UI改修：発注準備

- 親相談 appdate.rin、基点main `784d3984d253ceae649bb42d4551410c822fb87d`、branch `work/ordered-refresh-ui`。現行TASK.mdの唯一の実行対象を参照。
- 倫による発注準備のみ。製品実装・試験・独立レビュー・配送は未着手。元発注コメントID・開始headとTASK版は論君が実際の起動時に記録する。

### 2026-12-12 PR #27 AppDate Auto Dev完了

- 元発注コメントID `7648981323`、開始head `7a8f85039c9279bab0ffa32ba7edc6ce844740fa`、基点main・TASK版 `784d3984d253ceae649bb42d4551410c822fb87d`。同一発注の開始・完了記録がないことを確認して着手した。
- 0.9.14/code31へ更新。手動、起動・外部復帰、定期の全件確認で、一覧と同じ表示名順を開始時に一度確定する。確認中はその順序を一覧表示にも保持し、途中の名前変更や20件ページ境界で順序を組み替えない。登録の消失・revision変更は失敗として数え、新規登録は確認対象へ割り込ませない。
- 手動一括確認をアプリケーション単位の既存workerへ移し、専用処理画面へ切り替えず一覧・BatchResults・行状態を再描画する。一括確認・一括取得の重複を既存 `AutoUpdates.running` と `updateCheckLock` で止め、開始・進捗・完了・中断でボタン状態を更新する。詳細へ移っても一覧へ強制復帰せず、ページとスクロール位置を再描画・画面再生成で保持する。手動確認はAPKを自動保存しない。
- API23対応の既存ScrollViewへ一覧先頭からの下スワイプを追加。同じ手動一括確認入口だけを呼び、成立時は子ViewへCANCELを送り、行・ボタンの同時作動を防ぐ。他画面には適用しない。READMEと `RELEASE.md` に変更内容・実機検収項目を記載した。
- 独立レビューで、確認中の名前変更により一覧だけが再整列する問題、自動確認開始時のボタン再描画、無効化済み定期jobによる偽の未完了表示、下スワイプと子View操作の重複を指摘され修正。再レビューで未解決P0・P1・P2なし。修正コードhead `16c2b375729ce5069344e8036dc1df8f73897944`。
- 軽量検証は、Android 35 stubsによるmain Kotlin全ソースと追加instrumentation sourceのコンパイル、表示順・途中名前変更/20件境界・pull gesture・集計の選択回帰4件、配送Python回帰35件、`py_compile`、actionlint、配送shellの `bash -n`、`git diff --check` に成功。Gradle 8.9はAGP 8.7.3を解決できず、正式なunit/lint/build・API23/24/29/34 instrumentationは未実施で、倫の意図審査後の重いCIへ集約する。
- 自己承認、`verify-preview`、重いCI、正式鍵・署名、正式配送、Release公開、mergeは実施していない。Draft PR #27を倫へ返す。

### 2026-12-12 PR #27 倫のP2差戻し修正

- 倫の指摘コメントID `7649362315`、差戻し基点head `689da100e328890ae8c216b227b829a330370e7e`。手動一括確認がexecutor投入前に共用 `running` を確保し、同じ単一executorで先行待機していた起動・定期確認または承認済み手動取得をCAS失敗で捨てる競合を修正した。
- 手動確認の待機予約 `pending` と実行中 `running` を分離した。予約はボタン・下スワイプ・一括取得を直ちに無効化して重複受付を防ぐが、先行処理の `running` 取得を妨げない。FIFOの先行処理が完了してから手動確認が実行へ移り、手動確認でAPKを自動保存しない既存条件も維持する。
- 待機から実行への移行は `running` を先に確保してから `pending` を解除し、移行途中も `busy` が途切れない。executor投入失敗、移行中の例外、通常実行の失敗・中断で予約・実行状態を解除して再試行可能にする。
- Android 35 stubsでmain Kotlin全ソースと単体試験ソースのコンパイルに成功。先行自動処理と手動予約、移行途中の重複拒否、例外復旧を含む対象回帰5件、配送Python回帰35件、`py_compile`、配送shellの `bash -n`、`git diff --check` に成功した。初回完了時のactionlint成功結果を再利用し、正式Gradle unit/lint/buildと4OS instrumentationは起動していない。
- 独立再レビューで移行途中に `pending` と `running` がともにfalseとなる短い窓を指摘され、移行順と回帰試験を修正。再レビュー最終判定は未解決P0・P1・P2なし。修正コードhead `ae612302c9c5b765d573a24a3ef5fc70c8c72eb7`。
- 自己承認、倫の意図審査、`verify-preview`、重いCI、正式鍵・署名、正式配送、Release公開、mergeは実施していない。Draft/openのPR #27を倫へ返す。

### 2026-12-12 PR #27 倫の再審査指摘：受付排他の簡素化

- 倫の再審査コメントID `7651866253`、基点head `72b7c174b1cc81973988f9ae31cd2fbf1216b517`。前回の `PendingManualRefresh` は `running` の値を受付前に読み、workerのhandoff後に古いfalseで二件目を受理できる競合が残っていた。
- handoff用class・callbackを削除し、手動確認専用の `manualRefreshAccepted` を受付CASからworker完了まで保持する構成へ簡素化した。受付判定はこのフラグだけを使い、既存 `running` はworker実行時の共用排他だけに使用する。UIのbusyは両フラグを含み、先行する起動・定期確認や承認済み手動取得を妨げず、待機中から完了まで手動確認の重複を拒否する。
- executor投入失敗ではcatch、worker開始後はCAS失敗・通常例外・中断を含めfinallyで受付を解除する。手動確認のAPK非自動保存、既存の単一executor、一覧内進捗、固定順、下スワイプは変更していない。
- Android 35 stubsでmain Kotlin全ソースと単体試験ソースをコンパイル。古い `running=false` 読取後のworker移行、待機・実行中の重複拒否、失敗後の受付解除を含む対象回帰6件、配送Python回帰35件、`py_compile`、配送shellの `bash -n`、`git diff --check` に成功した。既存のactionlint成功結果を再利用し、正式Gradle unit/lint/buildと4OS instrumentationは起動していない。
- 独立再レビュー最終判定は未解決P0・P1・P2なし。修正コードhead `91418edd46f06c158bf5d6843f498ccef9535b8b`。自己承認、倫の意図審査、`verify-preview`、重いCI、正式鍵・署名、正式配送、Release公開、mergeは実施していない。Draft/openのPR #27を倫へ返す。

### PR #27 倫のCI障害対応

- 初回製品CI run 48987411875: verify成功、全4OSで69件中同一のRefreshUiTest 1件のみ失敗（childCancels=0、期待1）。配送run 48987892942はselectで停止し、署名・公開なし。
- 試験修正 `c450af451f038ab39cb8d237d8f4f09bd7b215eb`: ScrollViewの子ViewにminimumHeightを与え、非空のhit areaとDOWN到達を確認し、密度に合わせたスワイプ距離を使用。製品コード・期待結果は不変。原因仮説は再試験で確認する。
- 修正commitに倫が付けたskip指示により、再付与したverify-previewのlabeledイベント（2026-12-12T15:04:41Z）後も新規CIが生成されなかった。GitHubのpull_requestイベントはHEADのskip指示の対象。本記録commitにはskip指示を付けない。新headを審査・承認し、既存ラベルを再付与して新規runを起動する。workflow変更・旧run再実行・合格条件緩和は行わない。

## 2026-12-13 自動配送の完了通知修正：発注準備

- 親相談 appdate.rin、基点main `ae58a4a2ea41b978846342eddbaabaa73b5ff3ce`、branch `work/delivery-notify-url`。現行TASK.mdの唯一の実行対象（通知のみの基盤PR）を参照。
- 倫の発注準備のみ。実装・試験・独立レビューは未着手。発注ID・開始head・TASK版は論君が実際の起動時に記録する。第二段の起動時・定期確認の重複排除は基盤merge後まで実装しない。

### PR #28 AppDate Auto Dev完了

- 元発注コメントID `7659568522`、開始head `d3ac5737e8faeb81439daee427a64692fe4e1abb`、基点main・TASK版 `ae58a4a2ea41b978846342eddbaabaa73b5ff3ce`。対象PRのコメント・branch・本記録に同一発注の開始・完了がないことを確認して着手した。
- `.github/workflows/release-android-apk.yml` のdeliver jobから、欠落し得る `release_url` job出力とnotifyへの受け渡しを削除した。`tools/auto_delivery.py notify` は、公開照合まで成功したdeliverだけを成功扱いする既存workflow条件を維持し、信頼済み `GITHUB_REPOSITORY` と選定済み `version_name` から正規Release URLを構成する。公開照合、署名、build、選定、予約、対象PR/head/CI/approval照合、重複防止、手動復旧経路は変更していない。実装・試験対象headは `edd0642478193cda32da37f9086ab6a2e2fbdf11`。本完了記録を含む最終headはPR #28の完了通知に記載する。
- `python3 -m unittest discover -s tools` は追加fixtureを含む36件成功。URL出力なしの成功通知、正規URL、一度だけの通知、失敗時の準備完了非表示、既存の予約なし・対象不一致・重複、および手動復旧通知を確認した。`py_compile`、workflow YAML parseと通知配線の静的assert、CLI引数確認、`git diff --check` も成功。actionlintは実行環境になく未実施。
- 独立レビューでも同じ36件・Python構文・workflow YAML配線・差分検査を再実行し、未解決P0・P1・P2なし。deliver失敗・skipはfailure通知となること、自動経路の認可・予約・重複防止、手動復旧通知、外部URLを信用しない構成、公開・署名・配送処理が不変であることを確認した。レビュー指摘による追加修正はない。
- 本番通知成功は次の製品PRの正式配送まで未実証。実PRへの試験コメント、自己承認、倫の意図審査、`verify-preview`、重いCI、正式鍵・署名、正式配送、Release公開、mergeは実施していない。0.9.14の既存Release/APK/tag、製品コード・版、RELEASE.md、request.json、第二段の起動時・定期確認の重複排除には触れていない。Draft PR #28を倫へ返す。

## 2026-12-13 AppDate 0.9.15/code32 起動時・定期確認の重複排除：発注準備

- 親相談 appdate.rin、基点main `63ce56427640400e06729da6a820fb64fdf5a3c7`、branch `work/coalesce-auto-checks`。現行TASK.mdの唯一の実行対象に従う。基盤PR #28の通知修正はmerge済み。
- 異なる自動確認トリガーの近接・実行中の重複のみ、正常完了と同等性の条件を満たせば集約する。完了後30秒以内を近接条件とする。独立した次の起動・復帰、手動操作、失敗/保留/中断、必要な再確認は維持する。
- 倫の発注準備のみ。実装・試験・独立レビューは未着手。発注ID・開始head・TASK版は論君が実際の起動時に記録する。本番の配送完了通知は倫の意図審査・全必須CI合格後の通常配送で実証する。

### PR #29 AppDate Auto Dev完了

- 元発注コメントID `7665381979`、開始head `e6342921cdb4f8991e4691f59b7c53a02d61988a`、基点main・TASK版 `63ce56427640400e06729da6a820fb64fdf5a3c7`。対象PRのコメント・branch・本記録に同一発注の開始・完了がないことを確認し、受領コメントを残して着手した。
- 0.9.15/code32へ更新。STARTUPとPERIODICの異なる自動トリガーだけを対象に、先行処理中に受け付けた要求は処理時間にかかわらず、正常完了後の要求は受領時刻が30秒以内なら、同じ状態の成功結果で1回だけ満たす。要求受領時刻と単調時計を用い、executor待ち時間で期限を延長しない。同種要求、期限外、二度目の再利用、手動操作、失敗・保留・中断、プロセス再生成は独立して実行する。定期jobの `finished`、起動時のreconcile、単一executorと既存排他は維持した。
- 登録・配布元・認証レコード・自動設定・導入状態・通信分類とactive networkをprocess-local identityへまとめ、意味のある変更または安全に読めない状態では省略しない。手動一括/個別確認、一括/個別取得、取り込み、保存APK削除、SHA256SUMS設定変更の受付は世代を更新して成功結果を破棄し、自動確認と競合しても古い成功結果を復活させない。架空の成功時刻・集計・通知は作らない。READMEと `RELEASE.md` に動作と実機検収項目を記載した。
- Android 35 stub環境でmain Kotlin全ソースと単体試験ソースをコンパイルし、JUnit 24件成功。両トリガー順、40秒の先行処理、実行中/完了直後/30秒境界、executor待ち非加算、同種・期限外・状態変更、成功の一回消費、失敗・中断・世代変更・プロセス再生成、手動介入、起動要求保持を確認した。`python3 -m unittest discover -s tools` 36件、`python3 -m py_compile tools/*.py`、`git diff --check` も成功。実API要求や長時間sleepは使っていない。
- 独立レビューの初回で、手動操作後も古い成功結果を再利用できるP1と、同分類Wi-Fi切替のP2候補を検出した。上記の手動受付無効化とactive network識別を追加して再試験し、再レビュー最終判定は未解決P0・P1・P2なし。実装・修正対象headは `9ad0116ff1453cb030017aed792920433140582b`。本完了記録を含む最終headはPR #29の完了通知に記載する。
- 正式なGradle unit/lint/build、API23/24/29/34 instrumentation、実JobService取消、実端末のWi-Fi切替、実登録多数時の所要時間、実Release取得回数、0.9.14からの上書きとデータ保持は未確認で、倫の意図審査後の重いCI・社長実機検収へ引き継ぐ。actionlintは利用環境になく未実施で、workflow差分はない。
- 自己承認、倫の意図審査、`verify-preview`、重いCI、正式鍵・署名、正式配送、Release公開、mergeは実施していない。基盤PR #28の本番通知成功も未実証。Draft/openのPR #29を倫へ返す。

### PR #29 倫の差戻し対応完了

- 再発注コメントID `7665739077`、倫の指摘コメントID `7665737168`、開始head `a7e789c0be773e8e51af6d75d56495eec8baacb6`、基点main・TASK版 `63ce56427640400e06729da6a820fb64fdf5a3c7`。同じ再発注IDの開始・完了記録がないことを確認し、P1/P2の2件だけを修正した。
- 手動一括/個別確認、一括/個別取得、取り込み、保存APK削除は、受付から成功・失敗・取消を含む完了まで一意のoperation IDで保持する。手動operationの開始/終了で世代とepochを進め、既存coverageを破棄する。自動確認中に手動operationが受付・実行・完了しても、active operationまたはepoch不一致により、その自動確認からcoverageを再生成しない。Activity破棄・未開始取消は受付を閉じ、実行開始後はworkerの `finally` まで保持する。終了は冪等。
- STARTUP/復帰とJobServiceの受付から `automaticCheckIdentity` を除き、受付時は単調時刻・trigger・同期連番だけを記録する。カタログ、暗号化済み認証レコード、PackageManager、通信状態を含む同等性照合は単一worker上の実行直前・終了時だけに移した。受付時刻による実行中/30秒境界、両トリガー順、同種要求、失敗・保留・中断、JobServiceの終了/取消、起動時reconcileは維持した。
- Android 35 stub環境でmain Kotlin全ソースと単体試験ソースをコンパイルし、JUnit 25件成功。手動受付後に待機中自動確認が完了してもcoverageが復活しない順序、自動確認中に完了した手動operation、軽量な要求受付データ、既存の両順序・40秒処理・30秒境界・一回消費・失敗/再生成を確認した。配送Python回帰36件、`py_compile`、`git diff --check` も成功。
- 別担当の独立再レビューは未解決P0・P1・P2なし。手動operationの重複・取消、generation読取とfinishの競合、受付メインスレッドからの重い照合撤去、skip時のJobService終了、reconcile、Android 6境界を確認した。修正実装headは `e1a6156fb3db12c4f6e78d5557b4a0f04d40478e`。本記録を含む最終headはPR #29の完了通知に記載する。
- 正式Gradle unit/lint/build、API23/24/29/34 instrumentation、実端末のJobService取消タイミング・Wi-Fi切替、多数登録時性能、実Release取得回数、0.9.14からの上書きとデータ保持は未確認。自己承認、倫の意図審査、`verify-preview`、重いCI、正式鍵・署名、正式配送、Release公開、mergeは実施していない。Draft/openのPR #29を倫へ再返却する。

### PR #29 倫の再差戻し対応完了

- 再発注コメントID `7666100863`、倫の指摘コメントID `7666098337`、開始head `cd1fdf502c9c2dbf3f9eb58d9eaac5b7140c1fc7`、基点main・TASK版 `63ce56427640400e06729da6a820fb64fdf5a3c7`。対象PRのコメント・branch・本記録に同じ再発注IDの開始・完了がないことを確認し、手動operation参照の競合1件だけを修正した。
- MainActivityとStoreActivityに重複していたcoverage参照・開始フラグを撤去し、受付・未開始取消・実行開始・実行終了を共通の同期slotで一操作として管理する。旧workerの終了は自身のoperationだけを除去するため、後から受け付けたoperationの参照を消さない。受付置換、取消、workerの `finally`、executor投入失敗が競合・重複しても、各release callbackとAutoCheckCoalescerのgateを一度だけ解放する。前回修正の軽量受付、両トリガー順、30秒条件、JobService終了・取消、reconcileは変更していない。修正実装headは `11db1084cf7dabaf081166aa1d3ea10a885a3645`。
- Android 35 stub環境でmain Kotlin全ソースと単体試験ソースをコンパイルし、JUnit 27件成功。旧worker終了後に新規pending operationを取り消す差戻し順序、複数started operationの独立した一回解放、全gate解放後の実際の自動確認入口と反対triggerの一回集約を決定的に確認した。配送Python回帰36件、`python3 -m py_compile tools/*.py`、`git diff --check` も成功した。
- 別担当が固定head `11db1084cf7dabaf081166aa1d3ea10a885a3645` を独立再レビューし、未解決P0・P1・P2なし。MainActivityの取消、StoreActivityのshutdownNow、受付置換、開始/取消競合、exactly-once解放とgate残留なし、前回確認済みロジックが差分外であることを確認した。本記録を含む最終headはPR #29の完了通知に記載する。
- 正式Gradle unit/lint/build、API23/24/29/34 instrumentation、実端末のJobService取消・Wi-Fi切替、多数登録時性能、実Release要求回数、0.9.14からの上書きとデータ保持は未確認。自己承認、倫の意図審査、`verify-preview`、重いCI、正式鍵・署名、正式配送、Release公開、mergeは実施していない。Draft/openのPR #29を倫へ再返却する。

## 2026-12-13　AppDate 0.9.16/code33　発注準備

- 社長の「たすk」受領、0.9.15/code32 PR #29の「まじおk」による検収承認・mergeを確認。新規起動時のみ自動確認・復帰時通信なし・種類/成否を問わず前回確認終了から1時間後に定期確認を実装する。
- 基点main/TASK: `f12216b97cb3b51eee8b91f868020f43e7acc606`（TASK blob `25440466fe7a944dc6e9a4e677dcfe311132f142`）、対象branch `work/startup-only-hourly-check`。版0.9.16/code33、未公開tagを確認済み。既存署名・配布物・設定・データ互換を維持。
- 論君はこのbranchのDraft PRに対するxiaquiの新規 `WORK_PILOT_START` コメント受領後に着手。実装・軽量試験・独立レビュー（担当自身のレビュー記録を追跡可能にする）・指摘修正・再試験・進捗/完了記録と通知まで。自己承認、verify-preview、重いCI、正式署名/配送、Release公開、mergeは禁止。発注ID・開始head・最終head・試験結果は受領時/完了時に追記。

### PR #30 AppDate Auto Dev完了

- 元発注コメントID `7667799110`、開始head `825e10da9ff40cb6c4eb19c2d2705381924d2d61`、基点main/TASK版 `f12216b97cb3b51eee8b91f868020f43e7acc606`。対象PRのトップレベルConversationコメントがxiaquiによる装飾・空白・改行なしの `WORK_PILOT_START` と完全一致し、コメント・branch・本記録に同じIDの開始・完了がないことを確認して着手した。
- 0.9.16/code33へ更新。プロセス内の最初の画面表示を一度だけ通すgateへ置き換え、Job/Receiverが先にプロセスを生成しても画面表示まで消費しない。Store/Main/Savedの通常復帰・画面内移動・回転ではRelease通信を起動せず、導入状態・保存APK・通知のローカル照合を維持した。プロセス再生成では新しいgateとなる。
- 起動時・手動一括・手動個別・登録直後の初回確認・定期の実確認終了時刻を一つ保存し、成功・失敗・一部失敗・中断を問わず1時間後以降へ永続単発Jobを予約し直す。開始前skip、ローカル照合、APK解析・一括取得だけは基準を動かさない。実行直前に設定・deadline・busy retryを再確認し、古いJobは新しい終了時刻を越えて通信しない。定期Job自身を置換しないよう `jobFinished` 後に再予約し、別処理中は終了基準を偽装せず15分以内のbounded retryとした。OFFはJob・初期anchor・retryを解除し、再起動・時計後退・実行中プロセス終了も即時loopや架空成功を作らず回収する。6時間周期と30秒集約・状態hashを撤去した。
- Android 35 stub環境でmain Kotlin全ソースと単体試験ソースをコンパイル。Archive/AutoUpdate/TLSのJUnit 38件、配送Python回帰36件、`python3 -m py_compile tools/*.py`、旧6時間周期・30秒集約の残存静的検査、`git diff --check` に成功した。実API要求や1時間sleepは使用していない。実装・レビュー修正headは `24900ebcdd458ea874d2b5ce2e60037ad37e9fab`。
- 別担当が固定head `24900ebcdd458ea874d2b5ce2e60037ad37e9fab` を独立レビュー。初回P1としてAPK-only MANUALの異常終了marker残留と、GitHub登録・Forgejo承認・共通PAT新規repoの初回Release確認が終了基準へ未反映の2件、P2として定期OFF後のbusy retry残留を指摘した。markerをSTARTUP/PERIODICだけへ限定し、各初回確認を共通 `manualCheck` に統合し、OFF時にanchor/retryを消去して修正・再試験した。期限到来Jobが別処理中の場合のbounded retryも追加。再レビューは指摘3件解消、未解決P0・P1・P2なし。
- 正式Gradle unit/lint/build、API23/24/29/34 instrumentation、実端末のJobScheduler・プロセス強制終了・時計変更・Doze/通信制約、実Release要求回数、0.9.15からの上書きとデータ保持は未確認で、倫の意図審査後の重いCI・社長実機検収へ引き継ぐ。対象headのpull_request/push workflow runは0件で、重いCIを起動していない。
- 自己承認、倫の意図審査、`verify-preview`、重いCI、正式鍵・署名、正式配送、Release公開、mergeは実施していない。Draft/openのPR #30を倫へ返す。今回の複合イベント指示に従いGitHub Conversationへの追加通知コメントは投稿せず、PR本文と本記録を完了通知とする。

### PR #30 倫の差戻し対応完了

- 再発注コメントID `7668155638`、倫の指摘コメントID `7668155318`、開始head `7c700ce63ff68310ab521fab0d75a9e256a7f3e5`、基点main/TASK版 `f12216b97cb3b51eee8b91f868020f43e7acc606`。対象PRのトップレベルConversationコメントがxiaquiによる装飾・空白・改行なしの `WORK_PILOT_START` と完全一致し、コメント・branch・本記録に同じ再発注IDの開始・完了がないことを確認した。最新TASKのうち倫が指定した2件だけを修正した。
- 定期Jobの実行をowner tokenで管理し、完了・停止・破棄・投入失敗のcallbackは自身のownerだけを解除・再予約する。さらに `JobInfo` の永続 `PersistableBundle` へ単調なgenerationを保存し、Binder越しで別インスタンスとなる `JobParameters` も `(jobId, generation)` で同じ実行へ対応付けた。旧Jobの遅延停止・完了・破棄callbackは新しい同一job IDのFutureやownerを解除せず、重複callbackも無害とした。
- `MainActivity` のローカル照合を `onResume` へ戻し、`onPause → onResume` だけの復帰でも導入状態・保存APK・通知を照合する。初回表示では照合を1回だけ実行し、Release通信を開始するfirst-screen gateは `onStart` に独立して維持した。
- Android 35 stub環境でmain Kotlin全ソースと単体試験ソースをコンパイルし、Archive/AutoUpdate/TLSのJUnit 40件成功。同一job IDの旧/新generation、Binder copy相当の別Key、旧owner・重複callback、復帰照合を含む。配送Python回帰36件、`python3 -m py_compile tools/*.py`、`git diff --check`、`MainActivity` の照合入口が1箇所である静的検査も成功した。実装・レビュー修正headは `aa1c7dc657dc9dad2fba4e672eefecac0425a0fa`。
- 別担当が固定headを独立レビュー。初回P2としてjob IDだけで旧停止が新ownerを取り違える競合、再レビューP1として `JobParameters` のオブジェクト同一性がBinder越しに保証されない問題を検出した。永続generation方式へ修正して再試験し、最終再レビューは未解決P0・P1・P2なし。倫への引き継ぎを妨げる指摘なし。
- 正式Gradle unit/lint/build、API23/24/29/34 instrumentation、実端末のJobScheduler停止・再受付・プロセス破棄、時計変更・Doze/通信制約、実Release要求回数、0.9.15からの上書きとデータ保持は未確認。自己承認、倫の意図審査、`verify-preview`、重いCI、正式鍵・署名、正式配送、Release公開、mergeは実施していない。Draft/openのPR #30を倫へ再返却する。

### PR #30 倫のCI差戻し対応完了

- 再発注コメントID `7668700016`、倫のCI指摘コメントID `7668699579`、開始head `42e3f924ab5f4fc84d576355401129a91d6daa78`、基点main/TASK版 `f12216b97cb3b51eee8b91f868020f43e7acc606`（TASK blob `25440466fe7a944dc6e9a4e677dcfe311132f142`）。対象PRのトップレベルConversationコメントがxiaquiによる装飾・空白・改行なしの `WORK_PILOT_START` と完全一致し、コメント・branch・本記録に同じ再発注IDの開始・完了がないことを確認した。
- CI run 49083137796はverify成功、API23/24/29/34のdevice jobが全て旧6時間periodic job期待で失敗し、API29では通知fixtureの5秒timeoutも併発していた。製品側は既に永続単発Jobと最新の実確認終了から1時間後の仕様を実装済みであり、製品・workflowは変更せず `AutoUpdateFlowTest.kt` だけを更新した。
- 定期Job試験を、初回anchor、永続・非periodic単発Job、最新の実確認終了による1時間延期、generation前進、期限前の旧Job no-op、OFF時のJob/anchor/retry解除、起動時・取得設定との独立性を検証する決定的な内容へ置換した。API23を含め `minLatencyMillis` を直接確認し、期限前no-opは終了時刻を30分前へ固定して誤実行を見逃さない。androidTest全体を検索し、旧6時間値・旧interval期待の残存がないことを確認した。
- API29通知timeoutは、Catalogに属さない直接 `publishReady` fixtureが、先行試験から非同期で残った正規reconcileにより空集合として取り消される競合が原因だった。fixture作成前にreconcile Jobを取消し、main idleと同じsingle-thread executor上のreconcile barrierで先行queueを排出するようにした。5秒timeout、通知表示、通知タップの検証は維持し、timeout延長や検証削除はしていない。
- Android 35 stub環境でmain Kotlin全ソース、単体試験ソース、変更したinstrumentation sourceをコンパイルし、Archive/AutoUpdate/TLSのJUnit 40件、配送Python回帰36件、`python3 -m py_compile tools/*.py`、`git diff --check` に成功した。固定head `86f0a66e0cae6e4e38eeb406265a9ffd3f039c67` の独立レビュー初回で、期限前no-opの同一millisecond偽陰性とAPI23の遅延未検証をP2として検出し、上記の固定時刻化とAPI条件撤去後に再試験した。再レビュー最終判定は未解決P0・P1・P2なし。
- API23/24/29/34の実instrumentation再実行、正式Gradle unit/lint/build、実端末検証は未実施で、CI成功を主張しない。自己承認、倫の意図審査、`verify-preview`・重いCIの起動/再実行、正式鍵・署名、正式配送、Release公開、mergeは実施していない。Draft/openのPR #30を倫へ再返却する。本記録を含む最終headはPR #30の完了通知に記載する。

## 2026-12-13　AppDate 0.9.17/code34　発注準備

- 社長の「たすk」受領、0.9.16/code33 PR #30検収承認・merge済み。Issue #10の未導入更新APK過剰保護を修正する。
- 基点main/TASK: `4ac036f3382e38af59772818bff43898ee340cd7`（TASK blob `409cab46b018c5e6ebc95ae92948d855a051f08e`）、対象branch `work/retention-update-generations`。0.9.17/code34、未公開tagを確認済み。
- 論君は対象Draft PRへの新規 `WORK_PILOT_START` コメント受領後、最新TASKの現行節だけを実装・軽量試験・独立レビュー・修正・再試験・進捗/完了記録・通知する。開始時に発注IDとheadを、完了時に固定レビューhead・結果・未実施事項を記録。自己承認、verify-preview、重いCI、正式署名/配送、Release公開、mergeは禁止。

### PR #31 AppDate Auto Dev完了

- 元発注コメントID `7672428027`、開始head `e8ceb2076b9c5c20029e9e266ef0d8ea4e74f562`、基点main `4ac036f3382e38af59772818bff43898ee340cd7`、TASK blob `409cab46b018c5e6ebc95ae92948d855a051f08e`。対象PRのトップレベルConversationコメントがxiaquiによる装飾・空白・改行なしの `WORK_PILOT_START` と完全一致し、コメント・branch・本記録に同じ発注IDの開始・完了がないことを確認して着手した。
- 0.9.17/code34へ更新。検証済みの新しい通常Release APKを保存できた後に限り、同じpackage・署名の古い通常世代を整理する。使用中、導入待ち、復旧候補、再取得不能、配布元・ハッシュ・OS互換を確認できないAPKは維持する。導入状態の取得失敗や、同一codeの複数候補・異実体など安全に識別できない系列は整理全体を保留する。未導入アプリでも最高codeを保護し、新規候補は既存最高codeを厳密に上回る場合だけ置換対象とした。
- 新規APKの保存失敗時は旧世代を一切削除しない。旧世代の最初の削除に失敗した場合は新規APKを破棄して旧状態へ戻し、一部削除後に失敗した場合は新規APKと記録済み整理履歴を保持して、再取得可能な候補を同時に失わない。通常世代のcode21/22/23から24への更新、低い・同code・異署名・曖昧候補、未導入手動/自動保存、導入判定例外、初回/部分削除失敗、実APKの同code保存を回帰へ追加した。READMEと `RELEASE.md` に動作・実機検収項目を記載した。
- 軽量検証は、Android 35 stub環境でmain Kotlin全ソース・単体試験・変更したinstrumentation sourceをコンパイルし、Archive/AutoUpdate/TLSのJUnit 45件、配送Python回帰36件、`python3 -m py_compile tools/*.py`、`git diff --check` に成功した。最終修正後は変更3ファイルを増分再コンパイルし、追加ケースを含む `AutoUpdateTest` 30件とPython 36件を再実行して全件成功した。実API要求、実端末、長時間待機は使っていない。
- 別担当が固定head `09661268d4fc4415115d0a02d88ae0c346531a1b` を独立レビュー。初回P1として未導入手動Releaseの最高code保護、P2として削除失敗注入と実APK証拠を指摘し修正。再レビューで同code曖昧候補が一般削除経路へ回るP1を検出し、候補除外後の実行試験で同系列の最新世代だけが整理される残存挙動も検出した。曖昧候補を含むpackage・署名系列の自動整理全体を保留して再試験し、最終再レビューは未解決P0・P1・P2なし、合格となった。
- 正式Gradle unit/lint/build、API23/24/29/34 instrumentation実行、実端末での0.9.16からの上書き・保存上限・削除失敗・ストレージ不足・未導入APK保護は未確認で、倫の意図審査後の重いCIと社長実機検収へ引き継ぐ。自己承認、倫の意図審査、`verify-preview`、重いCI、正式鍵・署名、正式配送、Release公開、mergeは実施していない。Draft/openのPR #31を倫へ返す。

### PR #31 倫の意図審査差戻し対応開始

- 再発注コメントID `7672977017`、倫の指摘コメントID `7672976528`、開始head `e0266dfda7cc1769d2bcc0ca7a5489b9599999fa`。対象PRのコメント・branch・本記録に同じ再発注IDの開始・完了がないことを確認した。
- 最新TASKの0.9.17/code34を維持し、同一実体再利用fixture、検証不能な保存APKの一般整理経路、同code曖昧系列全体の保護、versionName逆転と履歴/readyの回帰だけを修正・再試験・独立レビューする。自己承認、重いCI、正式配送、mergeは禁止のまま維持する。

### PR #31 倫の意図審査差戻し対応完了

- 再発注コメントID `7672977017`、倫の指摘コメントID `7672976528`、開始head `e0266dfda7cc1769d2bcc0ca7a5489b9599999fa`、基点main `4ac036f3382e38af59772818bff43898ee340cd7`、TASK blob `409cab46b018c5e6ebc95ae92948d855a051f08e`。0.9.17/code34と現行TASK範囲を維持した。
- 途中head `3095c5be17a2e83a1b3bfc2ca94d5a2b3c11a30e` に対するGitHub Copilot review `PRR_kwDOVr3gX88AAAABeLz6SQ`（database ID `6320618057`）でHigh 4件・Low 1件を確認し、それ以前の独立レビュー合格は無効扱いとした。保存APK実体を `Installation.describe` して台帳のpackage・署名・versionCode・SDKと一致し、既存proof/ハッシュ・通常Release・OS適合を満たすものだけを一般整理候補にする。解析失敗・台帳不一致・検収版・ハッシュ不一致は保護する。
- 同code曖昧判定を通常候補だけでなく実体から識別できる全保存APKへ広げ、unsafe siblingを含むpackage・署名系列全体を保留する。同一bytesは既存のSHA-256再利用を維持し、別bytesの同package・署名・versionCodeは保存上限の内外を問わず整理前に保留する。導入状態取得失敗、導入済み/新規候補と異なる署名、複数署名で一意に決められない系列を整理候補にしない。
- 架空のversionCodeを与えたAPKコピーを実APK検証と称するfixtureを撤去した。既定経路の実APK解析・同一bytes再利用・実体/台帳/ハッシュ/検収分類の境界試験と、明示的な試験入力を使う決定的な保存fixtureを分離した。後者でBubble相当の導入21・保存21/22/23・版名が0.5.1から0.4.7へ戻る新24を `SavedShelf.save → cleanup → removedAt履歴 → ready` まで一連検証し、別bytes同codeの保存保留も確認する。製品の既定constructorは実端末の `Installation.describe` / `installed` / `absenceKnown` のまま変更していない。
- Android 35 compile-only stub環境でmain Kotlin全ソース・単体試験・androidTest全ソースをコンパイル成功。Archive / AutoUpdate / TLSのJUnit 48件、配送Python回帰36件、`python3 -m py_compile tools/*.py`、`git diff --check` に成功した。実instrumentationと正式Gradle unit/lint/buildは実施していない。
- 別担当 `/root/pr31_independent_review` が固定実装head `db3809db1ad4062767380b42b15685a664cbcedc` を新規に独立再レビューし、Copilot High 4件、試験fixtureの誠実性、versionName逆転、履歴/readyを確認した。最終判定は未解決P0・P1・P2なし、合格。Copilotの各threadは倫が確認できるよう自己解決せず残し、本記録とPR本文を実際のレビュー状態へ更新して引き継ぐ。
- 自己承認、倫の再意図審査、`verify-preview`、重いCI、API23/24/29/34 instrumentation、正式鍵・署名、正式配送、Release公開、merge、実端末検収は実施していない。Draft/openのPR #31を倫へ再返却する。本記録を含む最終headはPR #31の完了通知に記載する。

### PR #31 倫の再意図審査差戻し対応開始

- 再発注コメントID `7677410090`、倫の指摘コメントID `7677409510`、開始head `a23a3cb3fe3f8f3124584878fe1a12685c5ccde2`。対象PRのトップレベルConversationコメントがxiaquiによる装飾・空白・改行なしの `WORK_PILOT_START` と完全一致し、コメント・branch・本記録に同じ再発注IDの開始・完了がないことを確認した。
- 遅延して届いた一致コメントID `7676678667` は、直前の対応完了後に同じ成果を再発注した重複として製品変更を開始せず、本差戻しの履歴へ明示する。Copilot再レビュー `PRR_kwDOVr3gX88AAAABeMd6VA`（database ID `6321306196`）はhead `a23a3cb3fe3f8f3124584878fe1a12685c5ccde2` と一致し、High 4件の解消と新規指摘なし、既存Low 1件のみを確認した。
- その後の倫の再意図審査で、新規package保存時に `SavedShelf.cleanupPlan` の導入状態lookupへincoming packageが含まれず、安全な他package旧世代があっても全体上限時に必ず保留されるP1回帰を確認した。このため、固定実装head `db3809db1ad4062767380b42b15685a664cbcedc` への従前の独立レビュー合格は本対応について無効扱いとする。0.9.17/code34と最新TASK範囲を維持し、実経路回帰、独立再レビュー、必要な修正・再試験だけを行う。自己承認、意図審査、`verify-preview`、重いCI、正式配送、mergeは禁止のまま維持する。

### PR #31 倫の再意図審査差戻し対応完了

- 再発注コメントID `7677410090`、倫の指摘コメントID `7677409510`、開始head `a23a3cb3fe3f8f3124584878fe1a12685c5ccde2`、基点main `4ac036f3382e38af59772818bff43898ee340cd7`、TASK blob `409cab46b018c5e6ebc95ae92948d855a051f08e`。0.9.17/code34と現行TASK範囲を維持した。
- `SavedShelf.cleanupPlan` が保存済みpackageに加えてincoming packageも一度だけ導入状態lookupするよう修正した。これにより、新規packageを24件上限の棚へ保存するときも、安全な他packageの旧通常世代を整理できる。lookup失敗、未導入と断定できない状態、incomingと導入済みアプリの署名不一致は従来どおり整理全体を保留する。
- 実際の `SavedShelf.cleanupPlan` 経路へ、未保存の新規package、全24件、同一署名の安全な旧世代と保護対象の最新世代を構成する回帰を追加した。安全時は旧code 1だけを計画し、計画時に実体を削除しないこと、導入状態不明とincomingの異署名は `UpdateDeferred` で拒否することを固定した。
- Android 35 compile-only stub環境でmain Kotlin全ソース、単体試験、androidTest全ソースをコンパイル成功。Archive / AutoUpdate / TLSのJUnit 48件、配送Python回帰36件、`python3 -m py_compile tools/*.py`、`git diff --check` に成功した。独立レビュー初回はchecksum一覧なしfixtureへexpected hashを誤設定したP1を検出し、正当なno-checksum proofへ修正して同じ検証を再実行した。実instrumentationは実行していない。
- 別担当 `/root/pr31_independent_review` が固定実装head `374dd81acc0fb123356816da087ccb3e801285c6` を独立再レビュー。incoming lookup契約、安全な旧世代の選択、absence unknown・lookup failure・異署名の拒否、proofと台帳hash照合、従前High 4件の維持を確認し、最終判定は「固定head `374dd81a` は未解決P0/P1/P2なし。独立レビュー合格。」となった。
- 自己承認、倫の再意図審査、`verify-preview`、重いCI、正式Gradle unit/lint/build、API23/24/29/34 instrumentation、正式鍵・署名、正式配送、Release公開、merge、実端末検収は実施していない。Draft/openのPR #31を倫へ再返却する。本記録を含む最終headはPR #31の完了通知に記載する。


## 2026-12-14 0.9.18/code35 APK保持仕様簡素化 — 発注準備

- 社長「たすk」。現行TASK.mdの0.9.18節のみ実行対象。基点main `da9de3c6ce2a088b87f2364f98ba30f13ce6826c`。
- 倫がDraft PRを作成し WORK_PILOT_START を一度投稿する。実装・軽量試験・独立レビュー・修正・完了記録と通知は論君担当。自己承認・重CI・署名・配送・mergeは禁止。
- 実装未着手。発注ID・固定レビューhead・結果は実行担当が追記する。

### PR #32 AppDate Auto Dev開始

- 発注コメントID `7692460445`、開始head `2defe465421feb087d3d992213695f695c0792d5`、基点main `da9de3c6ce2a088b87f2364f98ba30f13ce6826c`、TASK blob `58d398868c5076e0c300ee79d4af88b2585d3a43`。対象PRのトップレベルConversationコメントがxiaquiによる装飾・空白・改行なしの `WORK_PILOT_START` と完全一致し、コメント・branch・本記録に同じ発注IDの開始・完了がないことを確認した。
- 現行0.9.18/code35節だけを対象に、通常Release APKの保持を同一packageName・同一署名の最新取得1件へ簡素化する。全24件・512MiB・3世代の固定上限、導入状態・復旧候補による世代保護、無関係packageの保存時解析を撤去し、必要な署名・hash・proof・使用中・由来分類・失敗時保全を維持する。自己承認、意図審査、`verify-preview`、重いCI、正式署名・配送、Release、mergeは禁止のまま進める。

### PR #32 AppDate Auto Dev完了

- 発注コメントID `7692460445`。固定実装・独立レビューhead `a58f1d4830eac19ab9517a88944cd8a4d862bb7a`、基点main `da9de3c6ce2a088b87f2364f98ba30f13ce6826c`、TASK blob `58d398868c5076e0c300ee79d4af88b2585d3a43`。0.9.18/code35の現行節だけを実施した。
- `ApkStore` の1package 3世代・全24件・512 MiB固定上限と、導入状態・復旧候補・全体容量に依存する旧`retentionPlan`を削除した。単体128 MiB上限は維持。正常な上位versionCodeの通常Releaseを保存して台帳を確定した後だけ、台帳で同じpackageNameへ絞った同一署名・再取得可能な旧通常版を整理する。無関係packageのAPK解析・導入lookup・hash・削除をしない。
- 手動下位版は保存済み上位版を消さず、次の正常な上位版保存時に整理可能とした。同一bytes再利用、同code異実体・異署名・台帳なし不明・repo/assetなし取り込み・検収・不正hash・使用中の保護、save-before-delete、removedAt履歴、ready/pendingを維持した。整理の初回・途中失敗でも正常保存済みの新APKを破棄しない。
- Bubble相当code21/22/23→24、使用中保護、手動20→25、同code異実体、同一bytes、同code複数、異package 25件非解析、異署名・取り込み・検収・不正hash・不明候補、保存/取消/整理失敗、ready/履歴を回帰化した。25件以上と疎ファイル合計512 MiB超を固定上限で拒否しない単体試験も追加した。
- Android 35 compile-only stub環境でmain・単体・androidTestの全Kotlinソースをコンパイル成功。Archive / AutoUpdateのJUnit 35件、固定上限撤去のStore JUnit 1件、配送Python回帰36件、版情報・applicationId・minSdk照合、`git diff --check` に成功した。実instrumentationと正式Gradle unit/lint/buildは未実施。
- 別担当 `/root/pr32_independent_review` が初回head `ce400f06153c988c630a76463d60282a21536af1` をレビューし、保護条件が同code曖昧性だけでも通る試験不足P2を1件指摘した。各条件を別codeで個別に踏む試験へ修正し、固定head `a58f1d4830eac19ab9517a88944cd8a4d862bb7a` を再レビュー。最終原文判定は「未解決P0/P1/P2なし。独立レビュー合格」。利用可能なGitHub操作にCopilotレビュー依頼専用経路がなかったため、別担当レビューを採用した。
- 自己承認、倫の意図審査、`verify-preview`、重いCI、正式Gradle build、API23/24/29/34 instrumentation、正式鍵・署名、正式配送、Release公開、merge、実端末検収は実施していない。Draft/openのPR #32を倫へ返却し、本記録を含む最終headは完了通知に記載する。


## 2026-12-14 0.9.19/code36 Release履歴取得簡素化 — 発注準備

- 社長「たすk」。現行TASK.mdの0.9.19節のみ対象。基点main `e3cd371e183504b10dcc96deb4439aa0b3dd8204`。
- 倫がDraft PRを作成し WORK_PILOT_START を一度投稿する。論君は実装・軽量試験・独立レビュー・修正・完了記録と通知まで。自己承認・重CI・署名・配送・merge禁止。
- 実装未着手。発注ID・固定レビューhead・結果は実行担当が追記する。

### PR #33 AppDate Auto Dev着手

- 発注コメントID `7694937427`、開始head `f102cddf7f08abd7a60e4612bd45d400b614e8f2`、基点main `e3cd371e183504b10dcc96deb4439aa0b3dd8204`、TASK blob `fa0841c664b3c2c473849dc205621649981c5e02`。対象PRのトップレベルConversationコメントがxiaquiによる装飾・空白・改行なしの `WORK_PILOT_START` と完全一致し、コメント・branch・本記録に同じ発注IDの開始・完了がないことを確認して着手した。
- 現行0.9.19/code36節だけを対象に、通常更新確認を現行候補までの必要最小限取得へ変更し、過去Release一覧・個別詳細は閲覧時に一時取得する。既存の検証台帳・保存APK・検収版の安全境界を維持し、永続する通常Release全履歴と512 KiB制限を撤去する。自己承認、意図審査、`verify-preview`、重いCI、正式署名・配送、Release公開、mergeは禁止のまま進める。

### PR #33 利用枠保全のため停止（再開待ち）

- 発注コメントID `7694937427`。既存成果を保全した実装checkpointは `7d0b905e1d2dddcb325ae3fba42d6c189f494a91`。0.9.19/code36へ更新し、GitHub/Forgejoの通常確認を対象候補までのページ取得へ分離、過去Release一覧・本文・APK/SHA256SUMS表示を詳細画面の一時取得へ変更、通常履歴512 KiB保存上限を撤去した。部分一覧で未確認の検収Releaseを削除扱いせず、同一Release IDの分類変更は安全停止する実装と回帰を含む。
- 停止指示より前に、Android 35 compile-only stub環境でmain Kotlin全ソースと単体試験をコンパイルし、Release / ReleaseProviders / AcceptanceRelease / Store / AutoUpdate / TLSのJUnit 97件、配送Python 36件、`git diff --check` に成功した。main・単体・androidTest全Kotlinソースもcompile-onlyで成功した。正式Gradle unit/lint/build、実instrumentation、実API、実端末は未実施で、速度改善の実測主張はしていない。
- 独立レビュー、Copilotレビュー、レビュー指摘修正、完了記録・完了通知は未着手。週間利用枠残り3％のため、新規実装・追加調査・追加試験・レビューを開始せず、このcheckpointをpushして停止する。
- 再開時はPR #33のbranch `work/lazy-release-history` を最新化し、この停止記録とcheckpoint以降の差分を確認する。まず固定headを軽量再検証し、独立レビュー（Copilotを利用できなければ別担当）へ渡す。指摘修正と必要最小限の再試験後、最終headを本書へ追記してPRへ完了通知し、倫の意図審査へ引き継ぐ。自己承認、`verify-preview`、重いCI、正式署名・配送、Release公開、mergeは禁止のまま維持する。

### PR #33 再開確認と独立レビュー（2026-12-14）

- 既存発注ID `7694937427` を再利用。bundleから実装 `7d0b905e1d2dddcb325ae3fba42d6c189f494a91` と停止記録 `ff90cfeb66d85ac49c86c2cce8cafe01efe3eb4e` を元のSHAで復元。照合時のリモートは開始head `f102cddf7f08abd7a60e4612bd45d400b614e8f2`。bundleはfast-forward可能。正式なGit書き込み認証の設定が復元反映に必要。
- 停止前のコンパイル・JUnit 97件の結果を引き継ぎ、固定checkpointで `git diff --check` と配送Python 36件を再確認した。重いCI・配送・実端末検収は今回の確認対象外。
- 別担当の独立レビューでP1が未解決。GitHub/Forgejoの列挙順に依存した早期停止で、従来の公開日時順と候補が変わる。既知検収IDが通常版へ分類変更された場合は次の通常候補も取り逃す。部分一覧から外れた検収版が削除・分類変更後も許可され得る。既知のSHA256SUMS不一致が後続通常版公開による履歴縮小で失われ、古い保存proofを再許可し得る。代替配布元が過去版にのみ持つ同一digestを必要時に探索する経路がない。
- P2は、GitHub単独登録で永続Asset判定のsource key不一致、一部履歴/解析の二重保持、一覧で未選択ReleaseのAssetを取得すること、早期終了試験が満杯ページで後続要求を検出しないこと。履歴を縮小する前に既存台帳の検証根拠と検収の安全停止を保ち、公開日時順を保証できない場合の取得範囲を決める必要がある。現checkpointを品質審査合格・実装完了とは扱わない。

### PR #33 復元照合と差戻し対応（2026-12-15）

- GitHubコネクタで3コミットを既存branchに復元。開始headをexpected_shaに指定してfast-forwardし、リモートから取得し直した全treeが元treeと一致した。
  - 実装 `7d0b905e1d2dddcb325ae3fba42d6c189f494a91` → `a8874291e2035763368658003669af10d836f18a`。tree `6a0c7cd6d7779ef699d76b4361e9ffc8a0983caa`。
  - 停止記録 `ff90cfeb66d85ac49c86c2cce8cafe01efe3eb4e` → `46a5df8eb5756e163c6cd5bdbcb765b0ced72a87`。tree `a796099072673a32569d17ac9cfaaf6ccba31d71`。
  - 再開記録 `ce5c91848649618c74179577e75352c305a88019` → `18ebaba27a6a06a257bfcbced8e29dca41b65f7b`。tree `4ff8d7fefaa76a3971b475b5d5bc8f561649ebda`。
- GitHub/Forgejoの一覧順に依存せず、従来の公開日時降順で候補を決める。公開日時順の契約がないので一覧メタデータのページ数削減は見込まず、添付照会と端末保存を絞る。fixtureでは2ページの公開日時逆転を確認し、古い無関係Releaseの添付は照会せず、現行候補の通常履歴は1件。実API時間の測定は未実施。
- 完全な一覧を確認できた場合に検収版の削除を判定する。既知の検収IDの分類変更では安全停止し、後続の通常候補を探す。保存APK・照合証跡に必要な観測済み行と拒否状態を保持し、正常な新しい候補の取得で古い拒否が消えないようにした。
- 代替配布元は一次転送に失敗した場合に限り、承認済み配布元の過去Releaseも同一digestの対象まで探す。一覧に添付が揃わない過去Releaseは選択時に個別取得し、閲覧用の情報・解析結果は通常更新データに保存しない。
- 追加レビューの指摘を修正。Forgejoの `Link` / `X-Total-Count` を読み、要求は既存の配布元URLに固定する。既知の照合失敗は該当Release/Assetのみに適用し、旧データは失敗時のプレリリース設定を復元する。共有URLからの正常な再照合を既存台帳に反映する。
- 固定製品head `baddb0f0b439069f0209de07fd1c011caa0b7a69` のtree `0583cb0504be786b5ac335cb83245fdf900152fe` は検証・再レビューしたローカル `400fde19a52faa940fac613c4ec61aff66f79886` と一致。Android 35 compile-onlyでmain・単体・androidTest全Kotlinのコンパイル、JUnit 135件、配送Python 36件、差分チェックが合格。停止前のJUnit 97件は復元内容の裏付けとして引き継いだ。
- Copilot固有のレビュー依頼経路が利用できなかったため別担当が静的独立再レビュー。「未解決のP0・P1・P2はありません」。コードの変更後に新しい固定headを照合した。
- 正式Gradle/lint、端末instrumentation、実API・実機検収は未実施。倫の意図審査にDraftで返却する。

### PR #33 通常更新確認の通信削減（2026-12-15）

- 社長判断を記載した最新main `7cdce03cc12486ad6104a3b3c3f754d7e6ea0b30`、TASK blob `9ec3d20215fc106ef188866ed052bcbc4e555691` に従い、同じ発注・Draft PRの `57c10ef800ad26ec707989ac0a904c7739e7bf73` を継続した。上の作業記録にある公開日時の全件比較は現行仕様から外れた。
- GitHub・Forgejoとも一覧のAPI順で、draft・検収・APKなし・設定外プレリリースを除く最初の適格候補で終了。満杯ページの後ろに公開日時上の最新版を置いたfixtureでは、0.9.18と差戻し前の全件比較なら一覧2要求、新仕様は1要求。適格なしのページの後ろにある候補は2要求で取得する。過去履歴の閲覧と同一digestの代替探索は別経路。
- 通常Releaseの保持は各配布元の現行候補1件に加え、現存保存APKと検収の確認に必要な行に限定。既存proofを全履歴照会の根拠にしない。部分一覧の外にある対象はIDで照会する。失敗時は前回の確定した添付情報を保持して利用を保留し、再取得後の変更を比較できる。明示的な空添付は確認結果として記録する。
- 製品コード（app/src/mainとapp/build.gradle.kts）の純増は0.9.18 merge `7474988` 比384行、差戻し前 `57c10ef` 比14行。永続保存量は通常候補と検証対象数に依存する。実APIでの通信量・時間と実機は未測定。
- 別担当の独立再レビューは製品head `6cb190ad085312b56982d3e6bbdcf0f5c9d36417`、同一tree `34eaa388438ab23a40b6c89eba8562f13282922b` のローカル `f3392a3c661733fcd0727226d02aa2381f42605a` を対象。指摘の「503で前回の添付を失う」「過去proofを毎回照会」「200の空配列と欠落の混同」を修正。最終原文判定は「未解決のP0・P1・P2はありません」。利用可能なGitHubコネクタにCopilot専用依頼経路がなく、別担当レビューを利用した。
- 最終製品treeでAndroid 35 compile-onlyのmain・単体・androidTest全Kotlin、JUnit 137件、配送Python 36件、差分チェックに合格。正式Gradle/lint・端末instrumentationは今回の軽量検証に含めていない。

### 0.9.20 発注準備（2026-12-15）

- 親相談: appdate.rin。社長「たすk」、Issue #34の③④⑤のみ。PR #33は検収承認・merge済み。TASK main `886c876987e26808c000b5827951e4e1edeaadd6`（blob `8677feb0df883d1ae94c7f5a01ef8b6e54f94efc`）に従う。
- branch `work/unify-check-cleanup`。新規Draft PRの実装対象。製品実装・試験・レビューは未着手。①改名UIと②アプリ別一時停止は対象外。
- 論君は段階保存・軽量試験・独立レビュー・修正・完了通知まで。自己承認・重いCI・正式署名/配送・mergeは禁止。認証失敗時は共通作法に従いGitHub API代替経路を使用し、必要ならbundle保全。

### 0.9.20 開発・独立レビュー（2026-12-15）

- [Draft PR #35](https://github.com/xiaqui/appdate/pull/35) の [発注記録](https://github.com/xiaqui/appdate/pull/35#issuecomment-7722410749) を継続。対象は [Issue #34](https://github.com/xiaqui/appdate/issues/34) の③④⑤。基準main `886c876987e26808c000b5827951e4e1edeaadd6`、作業開始head `1053201fe57648ea95d03328672b121bcb67fe3f`。
- 通常確認の共通処理がAPK解析時の取得結果を保存に再利用する。設定OFFで始めた場合は従来のWi-Fi解析のみ行い、ONからOFFへの切替は転送中のガードで検知する。個別・一括は既存の受付と確認ロックを共用し、回転前に始まった確認を継続する。明示的な一括取得は承認済み候補を使い、確認終了時刻を進めない。
- 復帰時は画面の開始・停止を共有し、実際の前回確認から1時間以上のときだけ受け付ける。実行直前にも設定と期限を再判定する。確認歴なしでは復帰時確認を省き、時計が戻ったときは既存の定期期限計算で基準を現在時刻へ戻す。異常終了は既存のプロセス識別子による回復を使う。
- 保存台帳は読み取りに成功したディレクトリ一覧を基に、実体がない記録を整理する。新しい通常版の保存確定後、既存の保護条件を満たした旧APKの実体を削除してから対応記録を外す。出所確認と通知には実体のあるAPKを使い、独立の検証台帳は変更対象外。製品コードは241行追加、128行削除（純増113行）。自動・手動の別々の更新確認にあった取得・検証・保存と結果記録を共通化した。
- 独立レビュー担当 `independent_review`。Copilot専用の依頼経路と利用条件を接続上で確認できなかったため別担当レビューを利用。初回の「転送途中に自動取得をOFFにしても、解析と保存で再利用するAPK転送が続く」（P1）、「画面回転で開始済みの手動個別確認・自動保存が中断される」（P1）、「1時間未満で復帰しても、キュー待ち中に期限を越えると通信する」（P2）を修正。再レビューの「回転後に同じ個別更新確認を再受付できる」（P2）に対し共通の受付を利用した。軽量コンパイルで判明したネスト型名の修飾も修正した。
- 独立最終レビュー原文（同一treeをリモートに反映）：「前回確認したコミットとの差分は、`StoreActivity` の引数型を実際の宣言 `AutoUpdates.ManualCoverage` に修飾する1行です。動作への影響はなく、未解決のP0・P1・P2はありません。」確認したローカルhead `d61de826340bb328bb4cba264b67e4894c350195`、リモート製品head [`c2f5e5bf61a4923cfc59c6ae88312f271112fc34`](https://github.com/xiaqui/appdate/commit/c2f5e5bf61a4923cfc59c6ae88312f271112fc34)、一致したtree `760e932ca25f93ec7a315857601fbdd0cd0a4bb0`。本記録はその後の文書コミット。
- 軽量検証は最終製品treeで Android 35 API参照によるmain・単体・計装KotlinのコンパイルとJUnit 138件が成功。配送Python単体36件と差分チェック成功。minSdk 23設定と追加箇所のAPI境界を静的に確認。正式Gradle/lint、計装の端末実行、実機、実回線の通信量・時間は未検証。Z3TCを含む上書き検収項目は RELEASE.md に記載。Draftで倫の意図審査へ引き渡す。

| 段階 | ローカルSHA | GitHub SHA | 一致したtree SHA |
| --- | --- | --- | --- |
| 実装・軽量試験 | `d551d3b9ae9fe50c5de81650d2510e11b34f445e` | `b41c7c3febfc7a350870f570263b9a7aa65170d6` | `4dd8e56abb3ebdbab0cac7b47400fcf77eb197c2` |
| 初回レビュー修正 | `075ddc35ae195d3ebeeb427be4dc4df60cfc65f5` | `4e0a805e72814a0c30c8df2a5b50449f85234dcb` | `9132abf6eef15fef744bd7ba860711aa6fdb3383` |
| 回転後の再受付抑止 | `2ec7874ed70f49fd53fa5f0fa94d65e14d7c87d1` | `7b30b9c2180d20438d6b7f47cc54d6c7f5a8d86b` | `b9dadb4ab7d39ee618c4f252631268ff24e8181f` |
| 最終製品 | `d61de826340bb328bb4cba264b67e4894c350195` | `c2f5e5bf61a4923cfc59c6ae88312f271112fc34` | `760e932ca25f93ec7a315857601fbdd0cd0a4bb0` |
