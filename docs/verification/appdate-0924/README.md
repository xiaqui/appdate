# PR #39 のローカル再現試験

Android SDK 35、JDK 17、Gradle 8.9 を使い、repoのルートで実行します。Robolectric 4.14.1 と API 23・28・35 の模擬フレームワークは通常の依存取得で解決されます。オフライン時は Gradle の依存をキャッシュし、必要な `android-all-instrumented` JAR のディレクトリを `APPDATE_ROBO_SDK_DIR` に指定して Gradle に `--offline` を付けます。GitHub・Forgejoの実APIへの接続、実PAT、正式鍵は不要です。initスクリプトはこのコマンドのみに適用されます。

```sh
env -u ANDROID_KEYSTORE_FILE -u ANDROID_KEYSTORE_PASSWORD \
    -u ANDROID_KEY_ALIAS -u ANDROID_KEY_PASSWORD \
    gradle -I docs/verification/appdate-0924/fixtures.gradle \
    :app:testDebugUnitTest --tests '*Fixture'
```

- **A 個別詳細。** [IndividualRefreshFixture.kt](IndividualRefreshFixture.kt) は API 28 の個別詳細のボタン、GitHub／Forgejoの承認済み2配布元、別登録のキャッシュ、成功／Forgejo 500／再試行、再描画とローカル再照合を通します。
- **A APK経路。** [IndividualApkWifiFixture.kt](IndividualApkWifiFixture.kt) は自動取得ON、適格な模擬Wi-Fi、選んだ登録1件で個別操作と同じ `checkAndSave` を呼びます。AppDateのdebug APKを人工HTTP応答のバイト列に使い、パッケージマネージャーの導入済み版と署名情報を模擬します。アーカイブのサイズ・SHA-256・SDK・保存確認はアプリのコードを通します。
- **B Python検収。** [PythonDownloadsFixture.kt](PythonDownloadsFixture.kt) は API 23／35 の模擬DocumentsProviderで保存・再生成・通知・権限取消を確認します。OSのファイル操作はホストファイルで模擬します。差戻しの回帰では、登録SHA記録後・退避削除前の状態を作成し、別のサービスとActivityで復旧待ち表示、旧バイト列の復元、新SHAの消去、通知の抑止、明示再取得を確認します。
- **C Forgejo。** [ForgejoScopeFixture.kt](ForgejoScopeFixture.kt) は50件またはnextリンクによる継続、ownerの絞り込み、限定一覧403→同じ人工PATの個別200、401／429／500を検証します。

この再試験の [結果一覧](fixture-results.json) は JUnit XML からテスト名と成否を抽出したものです。再実行結果の原本は `app/build/test-results/testDebugUnitTest/TEST-*.xml` に生成されます。[WORK_PROGRESS](../../WORK_PROGRESS.md) で確認できます。実機のDocumentsProvider、Pydroid Recent、正式署名APKへの上書き、実回線のWi-Fi・会社Forgejoは実機・実環境の検収項目です。
