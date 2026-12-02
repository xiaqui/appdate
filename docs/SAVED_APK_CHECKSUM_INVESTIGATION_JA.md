# 保存したForgejo APKのSHA256SUMS照合拒否に関する調査

2026-12-02。対象は通常版Forge Mobile 0.6.2/code12。**実機の根因と初発版は未確定**。記録された拒否文言から、保存実体のSHA-256はその時点の保存台帳と一致し、その次の配布元証明の判定で拒否されたところまで絞れる。これは配布者の期待SHAとの一致まで証明するものではない。

## 調査基準と証拠

|対象|確認内容|
|---|---|
|AppDate 0.9.4/code21|正式タグ `v0.9.4`、`175369922bf362626efcaeabc1673216edf8df57`|
|AppDate 0.9.5/code22|[PR #15](https://github.com/xiaqui/appdate/pull/15) の配送head `9ff0ae3b491d9bd2b237684a52a7968151d3ddb3`。調査時点でマージ済み。main `c9630f6b0edea4d760cef36361e56282d4057542` は実機検収済み版の正式昇格|
|実機観察|[TASKの記録](https://github.com/xiaqui/appdate/blob/c9630f6b0edea4d760cef36361e56282d4057542/TASK.md)。20:58頃に0.6.2保存済み。21:07頃に両元確認成功・更新候補、その後一括取得で保存上限保留1件。保存詳細から照合拒否、0.6.2のみ削除・再取得後に上書き成功。上限保留の対象ファイルや到達分岐を示す台帳はない|
|GitHub配布物|[ForgeのRelease一覧](https://github.com/xiaqui/forge/releases) をAPIで100件指定して5件取得。全件prerelease。タグ記載の各commitの `app/build.gradle.kts` は、新しい順に0.5.3/9、0.4.0/5、0.3.1/4、0.3.0/3、0.2.0/2。0.6.2/12の公開Releaseを裏付ける項目はなかった。版はソース設定で確認。過去の削除物・端末のキャッシュ・実APKの解析結果までは示さない|
|再現の範囲|両版のソース差分と、末尾の同一入力による判定モデルを確認。匿名バイト列・仮のIDを使用。会社Forgejoへの接続、Android上の製品実行、削除済み台帳の復元は行っていない|

## 同一Forgejo Releaseの自動取得と手動取得

|段階|自動 `prepareUpdate`|手動 `save`|
|---|---|---|
|選択|今回の確認が有効な選択元、単一APK、導入版・署名・対応OSを確認|画面で選んだRelease/Asset、登録revisionを確認。検収版には別の分類・同一性検査|
|保存済み検索|共通の `saved → verified`。利用可能なら `markPending`|同じ検索。利用可能なら `pin`（自動整理対象から外す）|
|取得・証明|共通の `fetch` で要求元を識別し、条件付きの予備元証明を加え、一覧の対象名と実体SHAを検証。`integrity.remember` の後に保存|同じ。取得済み期待値の記憶と各ファイルの `bindings` は別の記録。解析目的のfetchでもrememberされるため、記憶があるだけでは保存成功を意味しない|
|新規保存|同じ `proofs` を `shelf.save` に渡す。`automatic/pending=true`、安全な自動整理を検討|同じ証明を渡す。新規では両フラグfalse、上限超過は手動整理の案内|
|導入|保存詳細では `forInstall → authorizedHash`。インストール待ち列の `ready` も証明を確認|同じ保存詳細の検査。pin/pendingは証明の有効条件に入らない|

同じ登録snapshot・同じ履歴・通常Release・新規保存なら、自動だけがForgejoの証明を省略する分岐は見つからない。自動取得時と再取得時でsnapshot、過去に統合された証明、または添付一覧の識別情報が変わると、同じ版名でも比較の前提が変わる。画面の「Forgejo Release」は保存時の表示名で、統合後も全証明の出所や実際のダウンロード経路を列挙しない。[StoreService.kt](https://github.com/xiaqui/appdate/blob/9ff0ae3b491d9bd2b237684a52a7968151d3ddb3/app/src/main/java/jp/xiaqui/artifact/StoreService.kt#L304)

## 保存済み検索とインストール拒否の区別

- `candidates` は登録名＋asset identity（配布元、asset ID、サイズ、digest、updated）、または `sameAsset`（正規化した配布元、release/asset ID、名前、一覧metadata）で検索する。照合対象の一覧はID・サイズ・URL・更新時刻の値全体を比較する。APKのdigest補完でidentityだけが変わっても、binding経由で候補を拾える。
- `verified` はサイズ、既知のpackage・署名・code、照合が必要な取得元の証明、`requiredProofs` の包含、実体SHAを検査する。ここで候補外になるだけでは、詳細画面の拒否文言は説明できない。
- `authorizedHash` はまずファイル全体をハッシュする。台帳SHAと異なれば「保存後にAPKの内容が変わりました」。今回の「保存APKのSHA256SUMSを照合できません」はその後でのみ出る。①bindingsが空で旧記録に証明が必要、②いずれかのbindingを `permits` が拒否、③非nullのexpectedと実体SHAが不一致、のいずれか。ファイル消失・署名不一致も別の判定になる。[SavedShelf.kt](https://github.com/xiaqui/appdate/blob/9ff0ae3b491d9bd2b237684a52a7968151d3ddb3/app/src/main/java/jp/xiaqui/artifact/SavedShelf.kt#L61)
- `verifiedAcrossSources` も全証明を確認する。package・署名・code・SHAが同じ実体を再利用すると、既存bindingsと今回のbindingsをsource/release/assetキーで統合する。一方が後で失効すれば両検索で失敗し得る。新しい証明で上書きする前に既存レコードの認可が必要なので、失効レコードを保存し直すだけではその場で修復されない。
- 新規保存に進むと、全体24件・512 MiB・同一package 3件のいずれかの制限と整理可能性を確認する。無効な記録・pending・唯一の互換復旧世代等は自動整理対象にならない。0.6.0と0.6.2の2件が見えたという観察だけでは、どの上限に達したかは判定できない。[UpdatePolicy.kt](https://github.com/xiaqui/appdate/blob/9ff0ae3b491d9bd2b237684a52a7968151d3ddb3/app/src/main/java/jp/xiaqui/artifact/UpdatePolicy.kt)

## GitHub旧Releaseが作用する条件と版差

|条件|両版での結果、または差|
|---|---|
|Forgejo単独、またはGitHubが旧code・別SHAで両元成功|通常候補は最高codeが先。低優先または旧codeのGitHubを登録しただけではForgejoのbindingsに加わらない。sourceを含むキーにより、両元で数値IDが一致しても別物|
|GitHubの通信・認証失敗と復旧|通信失敗だけではForgejoの保存証明は失効しない。より優先される失敗元または明示選択元の既知digestが選んだAPKと一致し、一覧がある／必要な場合に限り `failedSourceProofs` が記憶済み `offlineProof` を要求する。履歴が旧版別SHAならこの経路は通らない。offlineProofはbinding全体・期待値・permits一致を要求|
|同一code・同一SHA／別SHA、優先順を交換|同一SHAなら使用可能な元から優先順で選ぶだけで、毎回両元証明が付くわけではない。実ダウンロード失敗時の同一SHA代替や既存実体の統合等で初めて追加され得る。別SHAなら明示選択がない限り競合保留。低いcodeの優先度を上げても高いcodeを逆転しない|
|CHECKSUM_ERROR|配布元選択では承認済みのいずれかに検証エラーがあれば自動取得を停止。一方、保存詳細のpermitsはそのbindingと同じsourceだけを見る。両者を分ける。単なるHTTPエラーや一覧の一時的な取得不能もCHECKSUM_ERRORとは別扱い|
|同じsourceの別ReleaseでCHECKSUM_ERROR、正常な保存Releaseが履歴2件目以降|**版固有の拒否拡大を確認**。0.9.4は履歴先頭IDだけを比較、0.9.5は履歴内の全IDを対象にする。エラー自体には対象release/assetの識別子がないため、保存版の一覧・実体が正常でも0.9.5だけ拒否できる。単一元でも発生可能。実機の「双方の確認成功」と同じsnapshotならこの条件は成立しない|
|一覧metadataが変わる、または既知添付が消失|同じsource/release/assetが現行履歴にある場合、一覧ID・サイズ・URL・時刻の1項目だけの変化でも旧proofは両版で失効する。履歴から通常asset自体が消えた場合は `current.all` の空集合がtrueになり得るため「消えれば必ず拒否」とは限らない。0.9.5の検収bindingはcurrent・分類一致を別途要求|

`observe` は一覧添付を見たrelease ID・tagを配布元別に記録する。`needed` は必須設定と既知添付を区別し、GitHub名からrepository IDへの旧markerも考慮する。Forgejoは独立のsource key。旧式GitHub名を正規化できても、offlineProofは正規化キーで取得後、保存したbindingと要求bindingの値そのものを比較する。0.9.4の通常binding JSONにはacceptanceがなく、0.9.5はnullとして読む。通常タグのcatalogはcurrent既定true。上書き更新だけで通常証明が一律無効になる差分は見つからない。Androidの既存preferencesを使った移行試験は未実施。[0.9.4の判定](https://github.com/xiaqui/appdate/blob/175369922bf362626efcaeabc1673216edf8df57/app/src/main/java/jp/xiaqui/artifact/ReleaseIntegrity.kt)・[0.9.5の判定](https://github.com/xiaqui/appdate/blob/9ff0ae3b491d9bd2b237684a52a7968151d3ddb3/app/src/main/java/jp/xiaqui/artifact/ReleaseIntegrity.kt#L177)

## 実機経路を説明できる仮説

1. **Forgejoの一覧metadataの変化**。時刻だけをt1→t2に変えると、自動保存済みの実体は同じでも、再確認後の旧bindingは拒否される。新しい一覧で照合済みの取得は可能で、保護されたファイルで上限に達していれば新規保存は保留。旧レコード削除後の手動取得ではt2の証明で保存できる。付録はこの一連の判定を両版で再現した。実機で時刻等が実際に変わった証拠はない。
2. **過去に統合した別元証明の失効、または旧台帳の証明不足**。元表示がForgejoのままでも症状は成立する。ただし調査時のGitHub公開物は低いcodeであり、0.6.2と同一実体を両元で保持した証拠はない。優先度は同一Forgejo内の差より低い。
3. **確認と取得の時系列**。`refreshSources` は配布元ごとに結果を反映し、catalogは選択元履歴と元ごとの履歴を持つ。失敗時に元の履歴が残る経路もある。`aggregate` はrevisionを更新し、`replaceSourceState` は同じ元への古い書き戻しを検査する。保存時は手動が最終revision再確認と保存を同一ロック内で行う。自動はvalidate後に適格性・allowedを経てsaveする。saveでもpermitsを検査するため、古いsnapshotだけで不正証明が保存できるとは言えない。保存**後**のrefreshは両経路で証明の有効性を変え得る。実際の並行実行・タイミングは未確認。[Catalog.kt](https://github.com/xiaqui/appdate/blob/9ff0ae3b491d9bd2b237684a52a7968151d3ddb3/app/src/main/java/jp/xiaqui/artifact/Catalog.kt#L274)

## 再取得せず復旧するための最小修正案

現行版は有効な証明が残るファイルをそのまま利用できる。一時エラーのみであれば、次の確認でエラーが消え、必要な全証明が再び有効になる可能性もある。失効した一覧metadataを更新して保存詳細から再認可する専用経路は見つからない。次の実装候補は **APKを新規保存する前の、既存ファイルの再照合**。

1. 登録revisionと現行の承認済みsource・release/asset ID・対象名・通常/検収分類を固定する。候補実体を保護し、台帳SHA、サイズ、package、署名、code、対応OSを再検査。信頼できる元へ対応付けられない旧台帳は保留する。
2. 現在の認証originとWi-Fi方針で必要な各元の現行SHA256SUMSだけを取得する。厳格な既存パーサーで対象名の期待SHAを取り出し、保存実体を再ハッシュして全てと照合する。添付時照合でも既知添付の消失を拒否し、必須設定では最初から添付のないものも拒否する。旧proofの黙示削除、同一版名だけによる別元への付替えは行わない。
3. 成功時のみロック下で実体とsnapshotを再確認し、同一ファイルの検証台帳を更新する。補助キャッシュと台帳が別保存なので、中断・再試行時にも全条件を満たしたレコードだけを承認する。pending・手動保護・保存枠を維持する。検収取消・分類変更、矛盾する期待値、実体改変、認証失敗では停止。インストール入口でも従来の検査を通す。
4. 別Releaseへのエラー波及には、失敗をsource/release/assetに帰属できる形で保持し、当該証明・代替元、検収取消の拒否を維持する。単に0.9.4の先頭限定へ戻すと、古いRelease自身が不正な場合の拒否まで失う。再利用不能、一覧再照合が必要、照合不一致、保存上限の理由を分けて示す。

影響は保存済み候補表示、インストール待ち、手動インストーラ起動、同一実体の重複保存と保存枠に及ぶ。OSインストーラのクラッシュやPlayプロテクトとの関係を示す証拠はない。

### 次回、削除前に残す匿名情報

自動保存直後・各元の再確認後・一括取得保留時・保存詳細拒否時の4点を同一の匿名ファイルIDで結ぶ。各点で①操作・時刻・アプリ版・revision・選択元・各元の確認結果/履歴順、②保存実体と台帳/期待SHAの一致関係、③bindingsとrequiredProofsのsource/release/asset・対象名・一覧ID/サイズ/URL同一性/更新時刻・分類、④automatic/pending・具体的な拒否分岐・件数/バイト数/同一package数・保護理由を記録する。URL・repo名・ファイル名・署名・識別子は対応関係が追える別名で十分。PAT、ヘッダー、会社URL、台帳全体の添付は不要。これにより「同じ元の一覧が更新された」「追加証明だけ失効」「旧版へのエラー波及」を判別できる。

## 付録　隔離した判定モデルの再実行

以下をPython 3で実行する。製品のKotlin/Androidテストではなく、通常Release・単一APK・一致するpackage/署名に限定した式の移植。F/Gは別配布元で、意図的に数値IDを衝突させた。二元証明の行は統合済み状態を入力する。JSON往復は旧レコードのデータ形状のみを模す。HTTP、UI、並行処理、Android移行は対象外。全assert成功を確認。特に `bound older release` の出力は `ok deny`、metadataの4行はすべて `deny deny`、現行proofではすべて `ok ok`。

```python
from hashlib import sha256
from copy import deepcopy
import json

body = b"anonymous Forgejo fixture\n"
h = sha256(body).hexdigest()
def proof(s):
    return dict(source=s, release=62, asset=8, name="sample.apk",
                sums=[10, 77, "fixture-list", "t1"], expected=h)
F, G = proof("F"), proof("G")
def source(p):
    return dict(history=[p["release"]], error="", asset=deepcopy(p), needed=True)
base = {"F": source(F), "G": source(G)}
def auth(ver, proofs, catalog, data=body, legacy_needs=False):
    actual = sha256(data).hexdigest()
    if actual != h: return "bytes"
    if not proofs: return "deny" if legacy_needs else "ok"
    for p in proofs:
        s = catalog[p["source"]]
        if p["sums"] is None:
            if s["needed"] or p["expected"] is not None: return "deny"
            continue
        history = s["history"] if ver == 5 else s["history"][:1]
        if s["error"] == "CHECKSUM_ERROR" and p["release"] in history: return "deny"
        a = s["asset"]
        if p["release"] in s["history"] and a["asset"] == p["asset"]:
            if (a["name"], a["sums"]) != (p["name"], p["sums"]): return "deny"
        if p["expected"] != actual: return "deny"
    return "ok"

def case(label, proofs, cat, result, **kw):
    pair = tuple(auth(v, proofs, cat, **kw) for v in (4, 5))
    assert pair == result, (label, pair)
    print(label, *pair)
ok, no = ("ok", "ok"), ("deny", "deny")
case("single", [F], {"F": base["F"]}, ok)
case("old GitHub, no binding", [F], base, ok)
for mode in ("automatic", "manual"):
    ledger = json.loads(json.dumps(dict(bindings=[F], automatic=mode=="automatic",
                                        pending=mode=="automatic")))
    case(mode+" / old JSON", ledger["bindings"], base, ok)
c = deepcopy(base)
c["G"]["error"] = "HTTP 401"
case("GitHub unavailable", [F, G], c, ok)
c["G"]["error"] = "CHECKSUM_ERROR"
case("unbound source error", [F], c, ok)
case("bound source error", [F, G], c, no)
c["G"]["history"] = [63, 62]
case("bound older release", [F, G], c, ("ok", "deny"))
c["G"]["error"] = ""
case("source recovered", [F, G], c, ok)
for i, val in enumerate((11, 78, "fixture-list-2", "t2")):
    c = deepcopy(base)
    c["F"]["asset"]["sums"][i] = val
    case("metadata "+str(i), [F], c, no)
    case("current proof "+str(i), [c["F"]["asset"]], c, ok)
case("old expected", [dict(F, expected="0"*64)], base, no)
case("changed bytes", [F], base, ("bytes", "bytes"), data=body+b"x")
case("missing binding / known attachment", [], base, no, legacy_needs=True)
case("missing binding / optional unknown", [], base, ok)

# Normal releases, one inspected APK per source, same package and signer.
def select(rows):
    if any(r[3] == "CHECKSUM_ERROR" for r in rows): return None
    top = [r for r in rows if r[1] == max(x[1] for x in rows)]
    if len({r[2] for r in top}) != 1: return None  # no explicit choice
    return next((r[0] for r in top if not r[3]), None)  # priority order
f = ("F", 12, h, "")
old = ("G", 9, "1"*64, "")
for rows, winner in (([f, old], "F"), ([old, f], "F"),
                     ([(*old[:3], "HTTP 401"), f], "F"),
                     ([("G", 12, h, ""), f], "G"),
                     ([f, ("G", 12, h, "")], "F"),
                     ([f, ("G", 12, "1"*64, "")], None)):
    assert select(rows) == winner

# Three protected records for the same package; small files, sufficient free bytes.
for ver in (4, 5):
    c = deepcopy(base)
    old_rows = [F]
    assert auth(ver, old_rows, c) == "ok"       # automatic save at t1
    c["F"]["asset"]["sums"][3] = "t2"          # refresh succeeded
    new = c["F"]["asset"]
    assert auth(ver, old_rows, c) == "deny"     # reuse and install fail
    count = 3
    assert not count < 3                        # new save deferred
    count -= 1                                  # model the reported deletion
    assert count < 3 and auth(ver, [new], c) == "ok"

# Proposed revalidation, no APK transfer; list contains one unambiguous ASCII line.
line = (h + "  sample.apk\n").encode("ascii")
assert len(line) == 77 and sha256(body).hexdigest() == line[:64].decode()
assert sha256(body+b"x").hexdigest() != line[:64].decode()
print("selection, retention sequence, local rehash: OK")
```
