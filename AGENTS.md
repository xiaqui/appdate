# 開発

作業開始時は `xiaqui/rin` の最新README.md・STYLE.mdと、当repoの最新main、`TASK.md`、README.md、関連文書、既存PRを確認する。

## 一言指示の解釈

社長からWorkへ **「TASKに従って完走」** と指示された場合、`TASK.md` の「現在のWork実行対象（唯一）」に書かれたタスクだけを、そこに記載された検証・レビュー・PR作成・必要な検収APK配送まで進める。指示の全文を社長にコピーさせたり、過去のTASKを推測実行したりしない。マージ・実機検収・GitHubリポジトリ名変更等の権限はTASKに明記された範囲を守る。実装済みや他PRの作業は重複しない。

Android 6（API 23）以降のAPI境界を確認し、ファイル処理や取得処理をActivityから独立させる。検証コマンドと実機検収項目はREADME.mdに記載する。検収APKはGitHub Releasesへ必要な場合のみ公開し、Actions ArtifactはCI内の受け渡しに使用する。公開リポジトリでもPAT・署名鍵・個人情報をコミット・ログへ出さない。

## APKのバージョンと配送（必須）

論君は正式鍵なしの実装・軽量試験・別担当の独立レビューを終え、Draft PRで倫へ返す。倫が意図審査後に製品PRの完全headへ機械承認コメントを投稿し、`verify-preview` ラベルを新たに付ける。同一headの必須CIが通れば、信頼済みmainが隔離署名・通常Release公開・公開照合・PR通知まで進める。手動復旧は既存のmain上の `.github/release/request.json`（pr・head・host=github・issued）を使う。手順は [CIと配送](docs/APPDATE_DELIVERY_JA.md) を参照。実機検収と社長「まじおk」の後に倫が製品PRをマージする。製品更新時は論君がルートの `RELEASE.md` に版名・変更内容・実機検収項目を記載し、倫が審査する。

新しいAPKは既存版よりversionCodeを増加。applicationId、正式署名、minSdk23、端末データ互換を維持し、既存Releaseやタグを上書きしない。最新通常APKの実体と署名・版を確認し、審査時に既存配送版も確認する。新たな履歴台帳や必須設定を追加しない。配送先は当面GitHubのみ。既存署名Secrets（KEYSTORE_* または STORE_PREVIEW_* の一式）を維持する。
