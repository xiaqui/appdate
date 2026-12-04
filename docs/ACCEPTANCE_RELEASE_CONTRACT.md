> **0.9.6で退役**。以下は0.9.5の契約記録です。0.9.6は検収専用の表示・取得・昇格判定を終了し、通常Releaseを更新に使います。旧予約タグ・取消済み記録を通常の候補・取得証拠から除外し、既存台帳を読み書きする互換性は維持します。

# マージ前検収 Release の受信契約

AppDate は通常配送とマージ前検収を、Release の `prerelease` 属性ではなく次の予約タグで区別する。

```
appdate-acceptance/v1/pr-<PR番号>/<40桁の小文字source SHA>
```

- `target_commitish` はタグ内と同じ完全 source SHA とする。
- Release は非 draft とし、APK asset は1個だけ、`SHA256SUMS` は1個だけ添付する。
- `SHA256SUMS` は既存契約どおりAPKの正確なasset名とSHA-256を結び付ける。
- packageName、versionName、versionCode、署名はAPK実体から取得する。タグのPR番号・source SHA、Release/asset ID、APK実体のpackage/版/署名、`SHA256SUMS`のasset/SHAを一組として保存・表示する。
- 予約prefixを使いながら構文、完全SHA、target、asset個数、一覧が不正なReleaseは検収版エラーとして隔離する。通常候補へ降格しない。
- 予約prefixを使わない従来Releaseは従来どおり通常候補として扱う。既存のAppDate previewや一般的なprereleaseはこの分類に含めない。

検収版は通常の最新版判定、自動確認の更新候補、自動/一括取得、通常通知、通常配布元の代替候補から除外する。アプリ詳細の明示的な「検収版」入口だけから取得する。取得とインストール直前に既存のpackage、署名、OS、版、Wi-Fi、origin、ユーザー確認に加えて`SHA256SUMS`を必須照合する。

同じversionCodeと同じ検証済みSHAの通常版が公開された場合は、検収済み実体の正式昇格として扱う。同じversionCodeでSHAが異なる場合は競合として停止する。削除・取消された検収Releaseは通常候補へ移さず、端末に残る履歴を取消状態として表示する。AppDateだけではPRのレビュー状態や取消理由を独立に証明できないため、Releaseの存在と分類を現在状態の根拠とし、取得済み履歴を承認済みとは表示しない。

旧AppDateは予約タグを通常候補として解釈し得る。新方式の実Releaseは、対象端末が本対応版へ更新され、Forge側の通常配送ゲートも予約prefixを正式版基準から除外するまで公開しない。

