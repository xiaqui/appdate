# AppDate 引き継ぎ — 2026-12-29 23:39 JST

## 最新状態（旧記録より優先）

- main製品統合済みは0.9.23/code40。製品PR [#39](https://github.com/xiaqui/appdate/pull/39) はDraft/open、未merge、branch work/appdate-python-acceptance、確認head 5cd9a8c298af53a2c913d9f68239f27771246fc7。
- 0.9.24/code41：個別APK更新の対象外HTTP 0件（fixture）、Python検収導入。CI 52362705275・配送52363820722成功。社長実機で単発保存成功、一覧に出ない、同名ファイル事前用意が面倒との報告。総合承認なし。
- 0.9.25/code42：初回の新規作成/既存上書き、登録永続化・一覧表示の改善。配送head d448701cecd2a327a579ed023a070b1806a8af39、CI 52475078374・配送52475833309成功（[通知](https://github.com/xiaqui/appdate/pull/39#issuecomment-8178618495)）。実機の個別結果は本スレッドでは未確認。
- **0.9.26/code43：正式配送成功、実機検収待ち。** 初回/次回とも完全SHA、7〜39桁短縮SHA、同一repoの正規GitHub commit URLを受付。短縮のみ固定APIで完全SHAへ解決しprefix照合、保存後完全SHAとSHA-256を表示・通知。入力URLに直接アクセス/PAT転送しない。別repo/host・branch/tag・不正入力を拒否。
- C席発注 appdate-python-commit-input-0.9.26-vc43、Codex task 6b336e16-c5cc-83e8-9303-ce08302250fd、固定TASK 0fe8b09e34257c96434fd5ff9133196dc49cac5d。独立PASS [#8182394724](https://github.com/xiaqui/appdate/pull/39#issuecomment-8182394724)、正式完了 [#8188506774](https://github.com/xiaqui/appdate/pull/39#issuecomment-8188506774)、A席意図PASS [#8188545212](https://github.com/xiaqui/appdate/pull/39#issuecomment-8188545212)、CI 52540109716、配送52541306380 [成功通知](https://github.com/xiaqui/appdate/pull/39#issuecomment-8188862034)、[Release v0.9.26](https://github.com/xiaqui/appdate/releases/tag/v0.9.26)。JUnit198、配送ツール36成功、lint0エラー63警告、debug build/計装compile成功との記録。今回は試験再実行なし。
- 次は社長実機検収。Z3TCと新OSで初回新規作成/既存上書き、一覧永続化、短縮SHA/URL、同名更新、Pydroid Recent、通知重複抑止、既存APK/PAT維持を確認。[検収項目](https://github.com/xiaqui/appdate/blob/5cd9a8c298af53a2c913d9f68239f27771246fc7/RELEASE.md)。実OS SAF・実PAT・実回線等未確認。まじおkまでmerge禁止。最新headと配送headを再照合してからmerge。旧発注・CI・配送の重複禁止。
- Pythonは専用一覧のままでよい。AppDateは取得・保存・通知のみ、審査は倫、実行はPydroid手動。PR監視・自動実行・APK一覧統合は対象外。
- Forgejo一括読み取りは会社認証条件不足で保留、個別登録維持。PR #16低優先、起動復帰Wi-Fi ONはBubble側復帰優先で保留。恋ちゃんUI全面刷新は独立提案・採用前実装禁止。LAN転送はIPMSGの職域。開発進捗管理は職域拡大を避ける。
- 実行仕様はPR #39 branchのTASK.mdを優先。mainの旧TASKを再実行しない。本引継ぎはmainの文書のみ更新し、配送済みPR headを変更しない。

## 以前の引き継ぎ（履歴）

# AppDate Center — 次スレッド引き継ぎ（2026-12-21 JST）

対象: xiaqui/appdate / appdate.rin。実装担当は appdate.sol（原則Sol中）。本書は引き継ぎであり、新規発注ではない。

## 現在地

- 安定版 **0.9.23 / versionCode 40**。 [PR #38](https://github.com/xiaqui/appdate/pull/38) は社長「まじおk」・merge完了。製品merge時main: `f32904041f33728bef3591957508c9d229135573`。本引き継ぎはその後の文書のみの更新。次回は最新mainを再取得する。
- 検収source/tag v0.9.23: `fe40939d98a07b3496a71ece3241a415b6acb96c`。merge時にsourceとのファイル差分ゼロを確認。正式[Release](https://github.com/xiaqui/appdate/releases/tag/v0.9.23) のAPKは ReleaseStore-0.9.23.apk、1,870,760 bytes、SHA-256 `4432a252aee4dd36e0ec2b7a48a9358b7a1147f110083ec1d2372c56985565a5`。SHA256SUMS 90 bytes、digest `62585911a0d57e740ee837cc8e54002c7b484fab9d42e657bd0b4105bd114b9f`。GitHub APIの公開digest照合、再ビルド・再配送なし。APK実体の独立ダウンロード検証は未実施。
- applicationId jp.xiaqui.artifact.store.preview、minSdk23、targetSdk35、表示名 AppDate Center。固定鍵は既存隔離配送経路を継続。
- [CI 50648928749](https://github.com/xiaqui/appdate/actions/runs/50648928749) verify/API23/24/29/34の5ジョブ、[正式配送50649610545](https://github.com/xiaqui/appdate/actions/runs/50649610545) select/build/deliver/notifyの4ジョブとも初回成功。[実機総合承認](https://github.com/xiaqui/appdate/pull/38#issuecomment-7891217230)。端末別・各異常系の実機結果は未報告。CIの模擬Wi-Fi試験を物理端末でのON確認と混同しない。
- 現在の新規Work実行対象なし。open PRは独立調査 [#16](https://github.com/xiaqui/appdate/pull/16) のみ（確認時点）。旧TASKは再実行しない。

## 最新版までの重要仕様

- 0.9.21：repo改名・アプリ単位の更新停止・初回インストール導線・名称/トップ戻り等。
- 0.9.22：アプリ詳細は版・変更内容・操作ボタン優先、検収/全文は折り畳み。保存APK確認は対象版の検収を優先、自動取得と取得済み本文再利用。通常詳細の未取得本文は明示取得。自己更新後は導入版と最新版の検収対象を混同しない。OS標準インストーラ、署名・ハッシュ・PAT・保存互換を維持。
- 0.9.23：トップの一括更新確認と下スワイプ限定でWi-Fi接続待ち。API23–28はOFFならONを一度要求、API29+はOSパネル。接続済みなら即開始、30秒で保留、モバイルへ勝手にフォールバックせず、終了後自動OFFしない。回転・取消・離脱・競合・VPN例外に対応。起動・復帰・定期・個別確認・一括ダウンロードは従来どおり。ReleaseNotes.ktでXIZEN 2.9.10のタイトル直下平文と機種名付き検収節を切り出し、両画面へ反映。原文と版固定を保持。指定Cインジケータの[参照画像](assets/appdate-center-icon-reference-c-indicator.png)に基づく静的Vectorランチャーアイコン採用、通知小アイコン維持。
- 起動時/定期は独立設定。復帰時確認は起動時確認設定を尊重し前回実確認終了から1時間経過が条件。定期も前回確認を基準とする。現行の細部はソースを優先する。

## 未着手・保留

[TODO索引 #34](https://github.com/xiaqui/appdate/issues/34) を入口にする。①②⑦⑪⑫はPR #36–38で対応済み、古いチェック欄を未実装と誤認しない。残件：⑥会社Forgejo一括読取（個別登録可、低優先度）、⑧Python検収・Work完了監視・Pydroid連携 [#9](https://github.com/xiaqui/appdate/issues/9)、⑨同一versionCode別APK注意 [#11](https://github.com/xiaqui/appdate/issues/11)、⑩保存済みForgejo APK照合拒否の根因調査 #16。採否・着手順は別途社長判断。

**⑬ 起動・復帰時のWi-Fi自動ONは保留。** 社長の目的はBubbleでBookLiveのversion check回避のためWi-Fiを切りっぱなしにすることへの対策だった。Bubble側でチェック通過後に元のWi-Fi状態へ復帰させる方針を優先。方法・タイミング・OS制約は未検証。Bubble側で解決できれば⑬を廃止、必要なら改めてAppDateの追加仕様を相談。0.9.23の手動一括Wi-Fi機能は維持する。Bubbleの実装・発注は今回なし。

Gradleキャッシュ整備は別候補。以前のMaven429やキャッシュmissを踏まえ、信頼済みmainでのキャッシュ基準を検討する。署名側は隔離維持、試験弱体化や無条件リトライはしない。過去障害の原因を一律キャッシュと断定しない。今回PR #37/#38のCIは初回成功したため緊急変更しない。

## 開発・復旧の注意

- 最新の xiaqui/rin README と各指定資料、当repo AGENTS/TASK/README、[配送正本](APPDATE_DELIVERY_JA.md)、Issue/PR/Actions/Releaseを確認。現行短縮命令: たすk=TASK保存のみ、なげt=Auto Dev発注、みt=意図審査と必要CI、すm=CI照合・検収準備、まじおk=実機承認後merge。論君は軽量試験・独立レビュー・修正・完了記録まで。重CI/正式配送/自己承認/mergeは禁止。
- PR #38の最初の発注7884880659はAuto Dev一時停止により未着手。社長が再開し、置換発注7886621716で着手・実装pushまでは成功、軽量試験・レビュー前に停止。手動Workが先行実行の終了を確認し、head ceb6d14d4b391122828a56f16a7661aca6f59a9a の成果から[引継ぎ](https://github.com/xiaqui/appdate/pull/38#issuecomment-7889408563)・完走。停止根因（枠・時間等）は未確定。現行Auto Devの設定・稼働状態を独立に保証しない。未完了なら既存実行/差分を確認して残工程のみ再開し、二重発注しない。
- 論君の最終報告ではJUnit163、配送Python36、製品/単体/計装コンパイル成功。Copilot実レビュー4回、2スレッド解決。最終レビュー概要はNeeds a closer look（記録・検証証拠）であり、無条件合格と表現しない。[WORK_PROGRESS](WORK_PROGRESS.md) の追加fixture・別担当再レビュー・完了記録と倫の[意図審査](https://github.com/xiaqui/appdate/pull/38#issuecomment-7890084365) で照合。正式CIは別途全成功。
- 通常配送は最新版の製品PR完全headに機械承認コメント→次の秒以降にverify-previewラベル→必須CI→信頼済みmainの隔離署名・通常Release・公開照合・PR通知。検収後に同じheadをmerge。文書pushでは重CI/配送を起動しない。既存Releaseの上書き・再署名・同版再配送は不要。
- 2026-11-22の旧引継ぎは履歴であり、旧preview昇格方式・6時間定期・スレッド名等を復活させない。

次回は社長が選択した未完了項目だけを最新main基点でTASK化する。今回の引き継ぎ保存は文書のみであり、新規実装・CI・配送・発注は行わない。
