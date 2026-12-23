# 商品マスタの基本設計

[業務規則と境界値](../requirements/product.md)を[OpenAPI契約](products.yaml)に落とし込む。契約はPhase 1の目標状態を表す。M03で登録・照会、M04で認証・認可、M05で変更・廃止と監査、M06で操作画面を接続する。

## 担当者の操作

購買・倉庫・販売・経理は商品を検索し、詳細で個品ごとに管理するかを確認する。管理者は新品を登録し、品名を訂正し、取扱終了時に廃止する。新規取引では有効な品番を使う。既存伝票から廃止品を追うため、明示的な検索では廃止品も表示する。操作による仕訳や在庫移動はない。

~~~mermaid
flowchart LR
    A[ログイン] --> B[商品一覧・検索]
    B --> C[商品詳細]
    B --> D[新規登録]
    D -->|登録成功| B
    C --> E[名称編集]
    C --> F[廃止確認]
    E -->|保存| B
    F -->|確定| B
    D -->|入力エラー・重複| D
~~~

検索はSKU・名称の部分一致で絞り込み、詳細は選択した行を表示する。全ロールに廃止品の参照権限があるため、少量データの実習では `includeRetired=true` で取得し、画面では明示的に選択した場合だけ廃止品を表示する。大量化前にサーバー側検索とページングへ移行する。競合時は古い画面で自動再送せず、再取得して最新の内容を確かめる。通信障害と該当ゼロを区別する。

## テーブルと整合性

登録・変更・廃止の版、監査、競合時の例と検証方法は[ADR 0010](../adr/0010-product-history.md)を参照する。

~~~mermaid
erDiagram
    product ||--o{ product_audit : "操作履歴"
    product {
        varchar sku PK
        varchar name
        boolean serialized
        bigint version
        boolean retired
    }
    product_audit {
        bigint id PK
        varchar sku FK
        text actor
        timestamptz occurred_at
        text operation
        jsonb before_data
        jsonb after_data
    }
~~~

既存列は[照会仕様](catalog.md)を参照。商品は全列必須。版は0、廃止フラグはfalseから開始する。変更・廃止のたびに版を1増やす。履歴は採番ID、SKU、認証済み主体、DB時刻、操作種別、操作前後の商品を保存する。登録時の操作前だけNULLを許す。既存5商品の過去の操作は推測して補わない。

~~~mermaid
sequenceDiagram
    participant UI as 画面
    participant API as Spring MVC
    participant DB as PostgreSQL
    UI->>API: 登録内容
    API->>API: 認証・認可・入力検査
    API->>DB: 商品をINSERT
    alt SKU重複
        DB-->>API: 追加0件
        API-->>UI: 409
    else 登録可能
        API->>DB: 同じ取引で監査をINSERT
        alt 監査失敗
            API->>DB: ROLLBACK
            API-->>UI: 5xx
        else 成功
            API->>DB: COMMIT
            API-->>UI: 201
        end
    end
~~~

## 契約のレビュー例

管理者で未使用のAC-002を登録する。次の各行でレスポンスと保存件数を照合する。認証前は401、参照者の登録は403で保存しない。

|要求|期待する応答|DBと画面|
|---|---|---|
|POST /api/products に `{"sku":"AC-002","name":"USBケーブル","serialized":false}`|201、`{"sku":"AC-002","name":"USBケーブル","serialized":false,"version":0,"retired":false}`|1件追加。数量管理として表示|
|同じPOSTを再送|409、`{"field":"sku","code":"duplicate"}`|追加ゼロ。SKU欄に使用済みと表示|
|SKUだけをAC--002に変更して送信|400、`{"field":"sku","code":"invalid"}`|追加ゼロ。入力を保持して区切りを訂正|
|serializedを省略|400、`{"field":"serialized","code":"invalid"}`|追加ゼロ。管理方法を選択|
|GET /api/products|200、上記201の商品を含む配列|SKU昇順。該当なしは空配列|

[Bean Validation](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-validation.html)でSKUは必須・長さ・全体一致、名称は空白検査と最大長、区分はBooleanの必須検査を行う。未指定とfalseを区別する。形式が正しくても同時登録は起こるため、重複の確定にはDBの主キーを使う。障害は5xxとして処理し、SQLや内部例外を表示しない。

[OpenAPI 3.1.1](https://spec.openapis.org/oas/v3.1.1.html)の契約を先にレビューし、実装後は実HTTPテストで照合する。確認問題は「別々の接続で同時に未登録と判定されたとき、どの処理が重複を防ぐか」。
