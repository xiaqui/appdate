# AppDateのCIと正式配送

## 審査後の検証

- 論君は軽量試験と独立レビューを終えてDraft PRを倫へ返す。PR作成・更新・再オープン・普通のコメント・文書pushでは重いCIを起動しない。
- 倫は同一リポジトリの open PR が最新 `main` を含むことを確認し、同じ完全headを審査する。製品PRの自動配送には、`xiaqui` のUserとして本文が完全一致する次の3行を投稿する。余分な空白や改行を入れず、投稿済みの承認を編集・削除しない。

  ```text
  APPDATE_RELEASE_APPROVED
  pr=<PR番号>
  head=<小文字40桁の完全head SHA>
  ```

- 承認コメント時刻より後の秒に、`xiaqui` が既存 `verify-preview` ラベルを新たに付ける。付与済みなら一度外す。基盤PRの検証には承認コメントは不要で、倫の意図審査後にラベルを付ける。GitHubの時刻は秒単位なのでCI作成と同じ秒のコメントは承認条件を満たさない。
- 基盤PRではPython回帰と使い捨て鍵によるrelease variantの署名検査を行う。製品PRでは単体・lint・debug APK・計装APKの生成と検査、および同じrunのAPKによるAPI 23/24/29/34の各端末検証に合格する必要がある。手動dispatchは `xiaqui` がmain上で製品向けの鍵なし検証を行うために使える。
- 承認を取り消す場合は同じPRに新しいコメントを投稿し、上の1行目だけを `APPDATE_RELEASE_CANCELLED` に置換する。承認と同じ秒の取消も有効。headやmainが変わった場合は対象を再審査する。

## 通常Releaseと復旧

信頼済みmainの配送workflowは、ラベル付きCIの元のattemptについてGitHub APIのworkflow、PR、記録されたbase/head、全必須ジョブとステップを照合する。承認SHAとbaseの固定差分に配送基盤変更がなく、版が上がり、承認・Release・手動指示の状態が一致する場合だけ、PRコメントに一度予約する。署名前・Release作成前・APK添付直前に照合を繰り返す。CIの成果物やキャッシュは署名側へ渡さない。別の読み取り専用jobが承認SHAから未署名APK一つをbuildし、同じ配送runの短期Artifactで既存署名jobへ渡す。

手動復旧は倫が `.github/release/request.json` の既存4項目を審査済みPRに合わせて発行する。自動配送のrunが終わり、対象Release・APKの状態を確認してから発行する。両経路が共通の署名・公開ジョブのロックを使う。同じ承認を別runに流用したり配送workflowを再実行したりしても再配送は開始しない。自動の再着手が必要なら倫が新しい承認を発行してラベルを付け直す。公開の成否が不明な場合、またはチェックサムだけ添付された場合は、先に対象Releaseを調べる。

両経路とも最新通常APKのpackage・署名・versionCodeを比較し、既存鍵で署名する。Release `v<versionName>` へ `SHA256SUMS` を先に、`ReleaseStore-<versionName>.apk` を最後に追加し、本文・タグ・添付を照合する。「AppDateの実機検収準備完了」は公開照合成功後に対象headとRelease URL付きでPRへ届く。停止時は理由または配送runを残す。PRを安全に特定できない場合や通知の書き込みに失敗した場合はActions runが失敗する。

製品更新の `RELEASE.md` には版名・変更内容・実機検収項目を書く。承認SOURCE_SHAのルートにある通常ファイルを8 KiB以下のUTF-8として読み、従来のSource・Package・Version code・APK SHA-256に追記する。欠損、空、不正、上限超過、読み取り不能の場合は理由を記録して従来の本文で配送する。

社長はAppDateの通常更新から実機検収し、「まじおk」後に倫が製品PRをマージする。基盤PRは製品APKの配送なしで、倫の鍵なしCIと社長の「まじおk」後にマージする。

ローカルの配送回帰は `python3 -m unittest discover -s tools`。審査後CIのジョブ・権限・保留条件は `keyless-check.yml` と `release-android-apk.yml` を参照。
