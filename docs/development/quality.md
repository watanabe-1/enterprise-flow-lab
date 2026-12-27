# 商品管理・発注申請・入出庫の品質基準

## クラウドでの検証

結合検査では[総合演習](../requirements/phase-25-cycle.md)の専用DBに対する `EnterpriseCycleTest` の実行件数と `Cycle verified` を確認する。通常のAPIビルドでの条件付きスキップと区別する。

続けて[復旧試験](../requirements/phase-26-recovery.md)の HOLD、復元先の `CycleReadbackTest` 1件成功、`Cycle recovery verified` の数値、最後に結合検査全体の成功を確認する。

通常は[CI](../../.github/workflows/ci.yml)のGitHubホスト型Ubuntuランナーで実行する。PCのDocker、JDK、Bunは不要。Push前に `git status --short`、`git diff --cached`、未送信のコミットと送信先を確認する。認証情報や実データは送信しない。作業ブランチへのPushには本人の許可が必要。

1. PRがある場合はその更新時のCIを確認する。PRのない作業ブランチはPushだけでは起動しない。送信済みブランチで次を実行する。履歴の先頭が別のコミットなら結果を流用しない。
2. 実行ページの対象SHAと `git rev-parse HEAD` を照合する。PRの検査ではPRの最新ヘッドと対応を確認する。fast、integration、images、終了処理の結果を読み、失敗・中止・未実行を区別する。
3. 失敗時は対象ステップのログを確認し、修正を別コミットで検証する。認証や利用枠で止まった場合は条件を報告する。PCでの代替実行は本人の希望がある場合に限る。

```sh
git status -sb
git rev-parse HEAD
gh workflow run ci.yml --ref "$(git branch --show-current)"
gh run list --workflow ci.yml --branch "$(git branch --show-current)" --event workflow_dispatch --limit 5
```

対象の実行番号で `gh run view RUN_ID --json headSha,status,conclusion,jobs,url` を確認する。[手動起動の仕様](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow)と[料金条件](https://docs.github.com/en/actions/concepts/billing-and-usage)を参照。公開リポジトリの標準ランナーを使う。非公開化、追加課金、ランナーの変更は事前に確認する。

Codexで編集と差分レビューを行い、コミット前に変更点と送信先をプレビューする。Codex Cloudへの接続は不要。検証結果の正本はGitHub Actionsの実行URLと対象SHAとする。

## 共通の操作

以下はCI内部のコマンドと、本人がローカル実習を希望した場合の手順。

リポジトリのルートで実行する。ホストにGit、[aquaのCLI](tool-versions.md)、Linuxコンテナを実行できるDocker Composeが必要。Windows PowerShellとUbuntuのCIで同じスクリプトを呼ぶ。Dev Container内での開発手順は[こちら](local.md)。

|目的|コマンド|期待値|
|---|---|---|
|全検査| `node scripts/verify.mjs` |下記のfast、integration、imagesが順に成功|
|変更中の個別検査| [業務別の変更ガイド](../modules/README.md#変更中の検証) |商品画面、営業日、補充計算・設計境界をDB起動なしで確認。営業日は画面とJavaの両方を実行する。[並列実行できる組み合わせ](agent-review.md)は商品画面と補充の各1本|
|静的検査・単体| `node scripts/verify.mjs fast` |固定依存を取得し、整形・文書・Git規約・Actions・画面単体・型・秘密情報を確認|
|結合・E2E| `node scripts/verify.mjs integration` |開発イメージ構築、DB起動、Maven verify、画面ビルド、Bun監査、5件照合、Chromium操作に成功|
|イメージ検査| `node scripts/verify.mjs images` |integration後に停止済みも含めてKeycloak・Kafkaを含む5イメージとAPI・出荷演習の依存JARの検査結果が出る。[対応基準](../../SECURITY.md)で判定|
|障害調査・終了| `node scripts/verify.mjs logs`、`node scripts/verify.mjs down` |検証用サービスだけを対象にする。ボリュームは維持|
|整形・再検査| `node scripts/format.mjs --write`、`node scripts/format.mjs` |事前にfrontendでbun install --frozen-lockfile。再整形で差分なし|

既定の作業ツリーの検証用Compose名はefl-quality、ポートは28080、23000、28180。通常開発用のDBとは別に初回作成し、以後は再利用する。同じCompose名の検証は直列にする。[追加作業ツリー](agent-review.md#検証環境の分離)では専用名と動的ポートを使う。CIは新規ランナーで空DBを検証する。初回だけ.envと認証ファイルを作成し、既存の値は上書きしない。別のクローンで同名の検証用ボリュームを使う場合は資格情報の不一致に注意する。手元の.envをコピーして公開しない。

## CIの結合試験の時間とメモリ

ブラウザ操作後の集計11件を1回のpsqlで読み、項目名と期待値を行ごとに比較する。出荷速報でも6回の照合を2回にまとめる。SQLエラー時の停止、差異行の検出、会計の故障注入と復旧確認を維持し、Compose経由のpsql起動を計14回減らす。

Kafkaの起動中に独立したDBで月締めを進め、配信前にブローカーの正常性を確認する。月締めにはKeycloakの認証が必要。CIは月締め成功後に検証用の画面・API・Keycloakを停止し、比較用JVMと同時に使うメモリを減らす。コンテナは残して後続の5イメージ検査に使う。通常の実習では3サービスを維持する。

手元でCIを再現するときだけ `EFL_STOP_AFTER_FIXTURE=true` を設定して `node scripts/verify.mjs integration` を実行する。比較前に毎回 `node scripts/verify.mjs down` で検証コンテナを終了し、ボリュームは残す。実行時間は全体と各スクリプトの開始時刻から求め、出荷速報の比較用コンテナ起動後に `docker stats --no-stream` でefl-qualityの各サービスを確認する。停止を取り消すには環境変数を外してintegrationを再実行する。

以下は旧基点15b2b2eの測定。[統合後の監査結果](../technologies/register.md)と区別する。2026-12-27にWindows、Docker Engine 29.10.1、Dockerのメモリ7.412 GiBで各1回測定。結合試験は345秒から272秒、うちブラウザのcatalog試験と照合は37秒から34秒、出荷速報は120秒から81秒。変更していない起動区間も26秒短く、キャッシュや負荷の差を含む。GitHub Actionsの全体時間とピークメモリは未測定。

出荷比較中の画面・API・Keycloakは変更前に計約1.54 GiB、変更後は停止済み。APIの停止時は終了コード137で、DockerのOOMKilledはfalse。5イメージの検査は成功し、HIGH・CRITICAL合計37件（DB 3、API 21、画面12、Keycloak 1、Kafka 0）。[前回の配布保留](../requirements/phase-9-10-review.md)を継続し、次回月次更新時またはイメージ変更時の早い方で修正版と到達可能性を再確認する。次回PRで結合試験時間と停止後の検査を再確認し、問題があれば該当変更を取り消す。

## Phase 17〜20の検査

integration は作業用イメージのビルドと不足するE2Eイメージの取得を同時に開始し、両方の成功を待つ。月締め再試行後、出荷速報試験の直前に [稼働状態](../../scripts/operations.mjs)を確認する。起動時の確認と合わせた時点監視で、継続監視は対象外。通常起動時にも `node scripts/operations.mjs` で現在のComposeプロジェクトのDB、API、画面、認証を確認できる。停止・欠落・重複・不健康なら終了コードが非ゼロになる。対象のログと最後に成功した試験を確認し、変更に原因があれば修正して再実行する。

[検出基準](../../SECURITY.md)と稼働判定はfastで単体試験を行う。integration の [ProductionTest](../../backend/src/test/java/lab/flow/inventory/ProductionTest.java) は既存の月締め用データをトランザクション内で使い、材料、完成品、外貨決済、原価差異と異常系を確認する。[会計照合](../../scripts/accounting-check.sql)は製造と外貨の差異も返す。実施記録は[こちら](../requirements/phase-17-20-review.md)。

## 別サーバーへの復元

fast に復旧条件の単体試験を含める。DB停止を伴う[Phase 16 の総合演習](../../experiments/recovery/README.md)は共通検査と分ける。退避時点・支払直後・再送後を区別し、復元直後に欠けている決済と最終差異を記録する。

## 再配備の追加検査

fastは初期5商品とDB照合の単体試験を含む。マニフェスト変更時は `bun test experiments/redeploy/manifest.test.mjs` で構成とイメージの版を照合し、[専用環境の手順](../../experiments/redeploy/README.md)で再配備を実測する。特権ノードの起動と障害注入は通常のCIでは実行しない。

## 配備判定の追加検査

fastでイメージID、検出差分、配備拒否と復元の単体試験を実行する。[Phase 8の実習](../../experiments/delivery/README.md)は通常のCIから分離する。実習で障害を注入した後は旧版の復元を確認し、失敗候補の終了コードを成功に書き換えない。

## 出荷実績の測定と復元

fastで測定コードの整形、integrationで実績集計の実DB境界と補充判断を検査する。負荷測定と復元は共通検査の終了後に[専用手順](../../experiments/performance/README.md)で行う。計測時には規模ごとに両倉庫の数量、計画、資源、復元後の全行一致を記録する。

## コーディング規約

UTF-8・LF・空白2字を基本とする。式やメソッドが長くなったら責務を分ける。英語の識別子、日本語の業務用語とエラー表示を使う。

|対象|規約と検査|
|---|---|
|Java|クラスはUpperCamelCase、メソッドはlowerCamelCase。業務別のパッケージ、コンストラクタ注入、明示SQL。Prettier Java、コンパイル、JUnitで検証|
|TypeScript・React・JS・CSS|コンポーネントはUpperCamelCase、変数はlowerCamelCase。strictを維持し、空・例外を区別する。PrettierとTypeScriptで確認。JSのテストは実行検証|
|SQL・XML|テーブル・列はsnake_case。値はバインドする。適用済みSQLは整形対象外。FlywayとPostgreSQLでDDL・制約、MavenでPOMを検証。MyBatis XML追加時は実DBでマッピングを検証|
|YAML・JSON|ActionsとDependabotのYAML、Dev Container・画面直下のJSONはPrettierで確認。Actionsは4種の検査を併用。Composeはconfigで評価。aqua・ロック・生成物は各管理ツールの形式を優先|
|Markdown|見出しに階層を設け、文書は相対リンクにする。docs.mjsは通常のインライン相対リンクと単純な見出しIDを検査。外部URL、参照形式、複雑な装飾付き見出しは人がレビュー|
|Dockerfile・シェル|ベースの版を明記し秘密情報を焼き込まない。両ビルドターゲットを構築。GitフックはPOSIX sh、失敗時は非ゼロ終了。シェルの構文と引用符はレビューし、正常・拒否の両方を確認|

## テスト戦略

### Phase 1からの移行検査

検証用の `node scripts/verify.mjs integration` では、[PhaseOneMigrationTest](../../backend/src/test/java/lab/flow/PhaseOneMigrationTest.java) が実行ごとに専用の空スキーマを作り、Flyway V1〜V3でPhase 1を再現する。初期5件に廃止済み商品とその監査履歴を追加し、最新版までの移行と再実行を行う。6商品と監査1件の全列が保持され、再実行で追加適用が0件なら成功する。後処理はその実行で新規作成したスキーマだけを対象とする。

V3からV4・V5を適用した時点で承認待ちと承認済みを各1件、申請・承認の履歴を計3件追加する。最新版への移行と再実行の前後で、これらの全列も比較する。さらにV8まで適用し、調整済みの3個から1個を引き当てた状態を再現する。伝票2件、残高1件、履歴4件の全列を移行の前後で照合する。DBプロセスの再起動と再接続は別途、開発用DBから分離して検証する。

### 層別の検証

テスト名は操作と期待結果が分かる名前にする。手順ごとに失敗した層を特定し、同じテストで修正前後を比較する。

- **単体**　Bun Testでサーバー側の取得先だけを差し替え、0件・503・タイムアウト・2種の管理方法・エスケープを検査する。空なら表と未登録表示、障害なら再読込の案内を期待する。永続データを変更しない。
- **API・DB**　JUnitが実HTTPで一覧の件数と順序を確認する。検証用DBでだけ書き込みテストを有効にし、5ロールの権限、並行登録と同時編集、監査の制約違反によるロールバックを確認する。テストごとに固有のSKUを生成して後処理する。
- **発注申請**　実HTTPで並行申請・同時承認・所属制約・商品廃止・履歴失敗を検証する。Chromiumで保存後の応答を破棄し、再読込・同一依頼の再送・別人承認を行い、廃止後も申請1件と履歴2件をSQLで確認する。
- **入出庫**　[物流API試験](../../backend/src/test/java/lab/flow/LogisticsApiTest.java)で権限・再送・並行操作・障害・廃止を検査する。Chromium試験は検証用SKUの最初の入荷履歴だけ制約違反にし、再送前の未入荷数と残高を確認する。検証専用のシーケンスは失敗時も進むため再送で復旧できる。営業2画面の引当、欠品報告の応答消失と再送、紛失・誤格納の承認、計4件の出荷、履歴と残高の一致を確認し、専用制約・シーケンスと試験データを片付ける。
- **商品保守**　[実習](products.md)の登録・名称変更・廃止をPlaywrightで実行する。検証専用スクリプトで未使用のSKUを発行し、履歴の順序と版を検査してそのSKUの検証データだけを片付ける。
- **疎通・E2E**　SQLで取得した全行をJSONと照合し、SSR表の商品名・管理区分も確認する。Playwrightは実APIから得た順にChromiumのセルを照合する。再読み込み後も5行、個品3件。Next.jsの読み上げ用通知を誤検出しないよう、業務エラーはmain内を検査する。
- **測定**　Bunの関数・行カバレッジとJaCoCoのクラス別CSVを検査ログに出す。JavaはLINE_COVEREDをLINE_MISSEDとの合計で割る。画面の対象はテストが読み込んだモジュールだけ。割合だけで合否を決めず、追加分岐の未検査理由をPRに書く。
- **回帰と発展**　修正した不具合には再現テストを残す。P1でSKU重複登録・権限不足、P2で残1個の同時引当、P4で締め中断と再開、P9でk6による負荷測定と復元時間を検証する。P0はAPI取得失敗と再読込、再起動時の重複防止を対象にする。

## 在庫と引当の照合

[在庫照合SQL](../../scripts/inventory-check.sql)は倉庫・棚・SKU・個体ごとに、残高4区分を履歴の累積と比較する。引当済数は引当済み・ピッキング済み・梱包済みの受注明細合計とも比較する。初期残ゼロの実習環境で結果が0行なら一致。片側にしかない残数も検出する。棚卸で数えた現物との比較は別に行う。

[棚卸の実習](stock-counts.md)では試験用の棚を追加し、同一SKUで紛失と誤格納を順に再現する。各操作後の画面と[履歴の累計](../../scripts/browser.mjs)を別々に検査する。実HTTP試験では専用SKUの履歴保存だけを失敗させ、差異の両側が戻ることと同じキーでの再試行を検証する。

## 会計の照合

[会計操作](accounting.md)の単価ありSKUを数量演習用と分ける。Chromiumで入金の応答を捨てて再送し、補助元帳、試算表、BS、PL、営業CFを確認する。試験用の仕訳7件、累計41,000円、残4個を検査し、[照合SQL](../../scripts/accounting-check.sql)で物流・仕訳・消込・預金の不一致を検出する。実HTTPでは競合、自己再送、部分返品、原価の丸め、原価仕訳保存失敗時のロールバックを検証する。

## 月締めの照合

[再開手順](closing.md)に従い、実HTTPで権限・競合・未計上・金額差異・締済期間を検証する。Chromiumで通常実行と日次明細の故障注入を別々に行い、再開前後の履歴、再出力、[一括計算](../../scripts/closing-check.sql)との一致を確認する。

## 出荷速報の照合

integrationの最後に[比較実験](../../experiments/shipments/README.md)を実行する。通常環境ではKafkaは不要。検証環境では実験ごとにDBとトピックを保持する。月締め前に作った4出荷を締めた後に配信し、隔離・遅着・再読込を経て、在庫、伝票、仕訳、締めの11表が変わらないことを検査する。

## 補充判断の検査

[実習](replenishment.md)に沿い、実DBで基準日以降の情報を変え、過去の提案全体を比較する。実HTTPで権限と期間、Chromiumで担当ごとの表示と日数変更を検査。月締め後の参照前後に業務12表を比較し、発注の自動登録や締めの変更がないことを確認する。
