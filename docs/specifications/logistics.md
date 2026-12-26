# 物流の受入設計

[Phase 2の数量例](../requirements/phase-2-goal.md)に沿って、伝票・残高・履歴の各層で検証する。業務日は日本時間、記録時刻には時差を持たせる。数量演習のSKUは金額を更新しない。単価ありのSKUは[会計仕様](accounting.md)に従う。

欠品時の引当解除・再引当と棚卸中の制約は[棚卸の基本設計](stock-counts.md)に従う。販売可能数には凍結中の未引当数量を含めない。

## 取引先 #25

管理者は法人と仕入先・得意先の役割を登録する。役割ごとに開始日と終了日を含む期間を指定し、停止は該当役割だけに適用する。法人名を一元管理し、伝票から参照するIDを維持する。分離ID案に比べ、部門間の名寄せが不要になる。複数法人を統合する場合はID移行方法を再検討する。

|入力と操作|期待値|
|---|---|
|葉月機材を仕入先に指定、帆丘設計を得意先に指定|それぞれ有効。逆の指定を拒否|
|同一法人に両役割を付与して仕入先を停止|新規発注は不可、受注は可能、元発注の照会は可能|
|開始日前・終了日後、期間逆転、権限外の保守|期間外の利用を拒否。逆転は400、権限不足は403で更新なし|

## 倉庫・棚番 #26

倉庫と棚番の組を一意にする。E01のA-01とW01のB-01を使う。別倉庫でのA-01は許可し、E01内の重複は拒否する。未検収、隔離、良品の在庫区分を棚の識別と分ける。未検収と隔離は個品・数量とも販売可能数に含めない。

## 入荷以降の試験順

1. 承認待ちからの発注と別人の確定を拒否する。承認済みから発注し、分納ごとにGR番号を発行する。10個のうち6個が到着した直後は残4個、引当可能0個。5個追加は拒否し、4個で完納。再送は元番号。検収・格納の再実行で残高を増やさない。
2. 明細ごとに全数引当し、不足分は保留する。2接続で最後の1個を取り合い、片方だけを確定する。成功分の取消と出荷を別のケースで試す。
3. 梱包前の出荷を拒否し、出荷ごとにGI番号を発行する。PH-001の出荷個体を指定して返品する。別個体と過剰返品を拒否し、検査合格後のみ再販する。
4. [廃止後の3ケース](../adr/0013-request-history.md)を独立して試す。倉庫担当は対象と理由を指定し管理者が別人である場合だけ整理・差異を承認する。履歴書込みを失敗させ、伝票・数量・成功履歴が変わらないことを確かめる。

## 業務境界と順序

~~~mermaid
sequenceDiagram
    participant P as 購買
    participant W as 倉庫
    participant S as 営業
    participant I as 在庫
    P->>W: 承認済みPOに仕入先と入荷先を指定
    W->>I: GRごとに到着を記録し検収・格納
    S->>I: 受注ごとに全数引当を依頼
    alt 販売可能数が十分
        I-->>W: 引当済み明細
        W->>I: ピッキング・梱包・GI出荷
        W->>I: 元のGIを指定して返品・検査
    else 不足
        I-->>S: 保留
    end
~~~

~~~mermaid
erDiagram
    partner ||--|{ partner_role : roles
    warehouse ||--|{ shelf : bins
    shelf ||--o{ inventory_balance : location
    shelf ||--o{ logistics_doc : location
    product ||--o{ inventory_balance : sku
    product ||--o{ logistics_doc : sku
    purchase_request o|--o| logistics_doc : approved
    partner o|--o{ logistics_doc : party
    logistics_doc o|--o{ logistics_doc : source
    logistics_doc ||--|{ logistics_event : number
~~~

|表・項目|制約と責務|
|---|---|
|[partner / partner_role](../../backend/src/main/resources/db/migration/V6__partners.sql)|法人IDと名称。役割は法人IDと種別を複合主キーとし、開始日・終了日・停止フラグを保守。名称の異なる同一IDの上書きは禁止|
|[warehouse / shelf](../../backend/src/main/resources/db/migration/V7__shelves.sql)|倉庫コードと名称、倉庫コード・棚番の複合主キー|
|[logistics_doc](../../backend/src/main/resources/db/migration/V8__logistics.sql)|1伝票1明細。番号が主キー。種類、元番号、申請番号、担当者、取引先、場所、SKU、個体、数量、処理済数、状態、理由。処理済数は発注なら到着数、出荷なら返品数|
|inventory_balance|倉庫・棚・SKU・個体の組が主キー。数量品の個体欄は空文字。未格納、隔離、販売可能、引当済みの各残数は非負。個品は1個ずつ受け入れる|
|logistics_event|連番、担当者・操作・キー、要求内容、対象番号、参照番号、操作前後の状態、業務日、記録時刻、場所・品番・個体、4区分の増減。要求内容とキーは照会に出さない|

## 操作と状態

[OpenAPI](logistics.yaml)の POST /api/logistics は全操作で action と UUID の key を送る。ref は画面で操作する元伝票番号。個品は数量1と個体番号で1明細を作る。数量品は個体番号を省略する。営業と倉庫は出荷明細を共有する。停止は新規取引に適用し、過去伝票と確定済み残件を維持する。

|担当・閲覧範囲|操作と追加入力|状態と在庫への影響|
|---|---|---|
|購買・本人の発注|ORDER に申請ref、partner、warehouse、bin|承認済みで商品が有効な場合に OPEN。発注だけでは増減ゼロ|
|倉庫・全物流伝票|RECEIVE に発注ref、quantity、個品はserial|GRをWAITINGで作成し未格納を加算。発注はPARTIALまたはRECEIVED|
|倉庫|ACCEPT または REJECT にGRのref、合格後 STORE に同じref|合格CHECKEDから格納STOREDで未格納を販売可能に振替。不良REJECTEDは隔離。自動再発注なし|
|営業・受注、出荷、返品|SALE にpartner、warehouse、bin、sku、quantity、個品はserial。RESERVE にSOのref|NEWから全数確保でRESERVED、不足ならHOLD。再試行も不足なら409で保留維持|
|営業|CANCEL にSOのref|出荷前ならCANCELLED。引当済みなら全数解放|
|倉庫|PICK → PACK → SHIP にSOのref|RESERVED → PICKED → PACKED → SHIPPED。出荷時にGIを発行し引当済みから減算|
|倉庫|RETURN にGIのref、partner、sku、quantity、個品はserial|出荷と一致する残数内でRTを発行しQUARANTINEDに隔離。GIはPART_RETURNEDまたはRETURNED|
|倉庫|RELEASE または DEFECT にRTのref|良品かつ有効品はRESTOCKEDにし販売可能に戻す。不良はDEFECTIVEで隔離維持|
|倉庫と管理者・管理者は差異伝票を照会|ADJUST にwarehouse、bin、sku、符号付きquantity、reason、個品はserial。別人の管理者がAUTHORIZEにADのref|PROPOSED → ADJUSTED。申請時は不変。承認時に販売可能な残数を補正。廃止品は減少のみ|

例として `{"action":"RECEIVE","key":"12121212-3456-4789-8345-678912345678","ref":"PO-1","quantity":6}` に対し、初回と再送で同じ `{"number":"GR-1","state":"WAITING"}` を返す。番号は例。形式不正は400、未認証401、営業の入荷操作403、超過や状態違反409、DB障害500。結果不明時は同一内容・同一キーで再送する。

更新境界と排他は[ADR 0014](../adr/0014-inventory.md)を参照。画面は取引中にロックを保持しない。照会は一貫したスナップショットを使う。学習用の少量データを前提に一覧を取得し、大量化時にページングと集計範囲を検討する。
