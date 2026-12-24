# 発注申請の基本設計

[Phase 1.5](../requirements/phase-1-5-goal.md)で決めた社内手続き。画面の使い方は[実習](../development/requests.md)、項目と応答は[OpenAPI](purchase-requests.yaml)を参照する。

## 業務の境界

画面では申請者が商品と数量を指定する。例はAC-001を2個。サーバーで認証済みの主体を識別する。操作者や所属、承認済み状態をブラウザの入力から採用しない。承認者は申請時点の内容を確認し、自分の申請を承認できない。商品管理者の権限で代行することもできない。

~~~mermaid
stateDiagram-v2
    [*] --> Pending : 申請と履歴を確定
    Pending --> Approved : 別人の承認と履歴を確定
    state "承認待ち" as Pending
    state "承認済み" as Approved
~~~

応答消失後の再送は新しい状態遷移に数えない。認可拒否や保存失敗でも遷移しない。承認は社内の判断であり、発注先への送信、入荷、引当、仕訳を伴わない。

## 権限表

|ログイン名|所属|申請|一覧と履歴|承認|
|---|---|---|---|---|
|purchasing|EAST|可|本人分|不可|
|approver|EAST|可|本人分と申請時EASTの伝票|申請時EASTの別人分|
|west|WEST|可|本人分と申請時WESTの伝票|申請時WESTの別人分|
|倉庫・販売・経理・商品管理者|購買所属なし|不可|不可|不可|

[承認の判断](../adr/0012-approval.md)に従い、署名済みトークンの購買ロールと固定ログイン名を使う。画面は /api/me の purchasing と一覧の member で操作を絞る。別タブで利用者が変わった場合、画面の中継処理は送信前に403を返す。業務APIは毎回自身で認可する。

## ER図とテーブル定義

~~~mermaid
erDiagram
    product ||--o{ purchase_request : sku
    purchasing_member ||--o{ purchase_request : applicant
    purchase_request ||--|{ purchase_event : number
~~~

[V4](../../backend/src/main/resources/db/migration/V4__purchase_request.sql)で作成し、[V5](../../backend/src/main/resources/db/migration/V5__approval_members.sql)で承認担当を追加する。previous_state以外は必須。

|テーブル|列と型|制約・保存する意味|
|---|---|---|
|purchasing_member|login text, organization text, can_approve boolean|主キーlogin、現在の所属と承認権限|
|purchase_request|number text, applicant text, organization text, request_key uuid|主キーnumber、申請者はloginを参照。申請時の所属を保存。申請者とキーの組は一意|
|同上|sku varchar(32), quantity integer, state text, submitted_at timestamptz|商品を参照。正の数量、PENDINGまたはAPPROVED、申請時刻|
|purchase_event|id bigint, number text, sku varchar(32), actor text, organization text|自動生成主キーid、申請番号を参照。操作時の品番・担当・所属を複写|
|同上|occurred_at timestamptz, previous_state text, current_state text|記録時刻。未作成から承認待ち、承認待ちから承認済みの2通り。番号と遷移先の組は一意|

## API契約

|操作|要求例|成功|代表的な失敗|
|---|---|---|---|
|申請|POST /api/purchase-requests に依頼キー、SKU、数量を送信|初回201。確定済みの同一依頼の再送は200と元の番号|入力不正400、同じキーの内容相違409|
|照会|GET /api/purchase-requests|200。閲覧できる申請だけを返す|未認証401、権限不足403|
|承認|POST /api/purchase-requests/{number}/approve|200。承認済みに遷移|本人承認403、承認済みの再承認409|
|履歴|GET /api/purchase-requests/{number}/history|200。申請から順に操作と前後の状態を返す|存在しない、または閲覧対象外の番号は404|

入力不正の例は数量0に対する `{"field":"quantity","code":"invalid"}`。他人のキーや伝票番号を知っていても申請内容を取得できないようにする。トークン、依頼内容、SQLや内部例外をエラーに含めない。

## トランザクション境界

~~~mermaid
sequenceDiagram
    participant U as 担当者
    participant A as 申請API
    participant D as PostgreSQL
    U->>A: 申請または承認
    A->>A: 署名・購買ロール・入力を照合
    A->>D: トランザクション開始
    A->>D: 所属・権限・申請状態・商品を確認
    A->>D: 新規申請または条件付き承認更新
    A->>D: 操作履歴の追加
    alt 履歴保存成功
        A->>D: COMMIT
        A-->>U: 伝票番号と状態
    else 履歴保存失敗
        A->>D: ROLLBACK
        A-->>U: 保存失敗
    end
~~~

図は新しい操作が成立する経路を示す。再送を識別した場合は元の結果を参照し、申請や履歴を追加しない。[採番と再送](../adr/0011-request-numbers.md)ではPO系列で欠番を許す。並行した同一依頼は一意制約で片方だけを登録し、敗者は次のSELECTで元の番号と現在状態を返す。承認では申請をFOR UPDATEで読み、待機後に状態を再判定する。所属の確認はトランザクション内で行う。商品廃止と操作判定の競合は、同じトランザクションで商品行を参照し、[PostgreSQLの行ロック](https://www.postgresql.org/docs/17/explicit-locking.html)で判定から確定までの変更を防ぐ。画面で入力している間はロックを保持しない。

[廃止条件と履歴](../adr/0013-request-history.md)に従い、廃止確定後の新規申請と未承認分の承認は409を返す。過去分は照会できる。[検証シナリオ](../curriculum/request-scenarios.md)の各行を、応答・申請件数・履歴件数の3点で照合する。
