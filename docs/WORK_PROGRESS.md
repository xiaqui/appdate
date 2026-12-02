# WORK_PROGRESS

## 2026-12-02 設計保存

- 基準main: `8f02613`
- branch: `work/acceptance-releases`
- 対象: マージ前検収APKの識別・明示取得
- Forge参照: PR #32 head `172f2404a9cbeaa88a58dd2791fd6c4a3958984f`

完了した工程は、最新TASK・AGENTS・README、rin共通指示、Forge PR #32と`docs/ACCEPTANCE_SIGNING.md`、AppDateのprovider・通常候補選択・完全性検証・保存・UI経路の確認、および送受信契約の確定である。

予約タグを `appdate-acceptance/v1/pr-<PR>/<40桁source SHA>` とし、同じ完全SHAのtarget、APK 1件、SHA256SUMS 1件、APK実体のpackage/版/署名を一組にする。予約prefixの不正分類は通常候補へ降格させない。検収Releaseは通常の自動処理から隔離し、詳細画面からだけ明示取得する。旧クライアント対策が確立するまで実Release公開は禁止する。

次は分類モデルとprovider解析、永続化、通常選択からの除外、明示UI、導入済み検収・正式昇格・競合表示、回帰fixtureを実装する。続いてunit/lint、API23/24/29/34 CI、独立レビュー、固定署名preview配送を行う。実機検収と明示承認までマージしない。
