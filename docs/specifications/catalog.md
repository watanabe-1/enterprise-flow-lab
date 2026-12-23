# P0 商品照会

商品識別子と倉庫で必要な追跡単位を確認するローカル専用の参照画面。認証なし。数量・金額・更新・監査・仕訳は対象外。

|product 列（JSONキーも同じ）|型|制約・意味|
|---|---|---|
|sku|varchar(32)|主キー、英大文字・数字・ハイフンからなる1文字以上|
|name|varchar(100)|必須、前後の半角空白を除き空不可|
|serialized|boolean|必須、true なら個品管理|

`GET /api/products` 引数なし。200 application/json、SKU昇順の全件配列。要素例は `{"sku":"PH-001","name":"スマートフォン","serialized":true}`。0件は空配列。DB障害は5xxまたは起動失敗。大規模化前にページングを導入する。

```mermaid
sequenceDiagram
  participant B as ブラウザ
  participant N as Next.js
  participant A as Spring MVC
  participant D as PostgreSQL
  B->>N: GET /
  N->>A: GET /api/products
  A->>D: MyBatis SELECT ORDER BY sku
  D-->>A: 行集合
  A-->>N: JSON
  N-->>B: 商品一覧HTML
```

毎回サーバーから取得する。空なら未登録、非成功応答・4秒超過なら取得失敗を表示する。画面はエラー表示でもHTTP 200になり得るため、疎通テストでは表の内容も検査する。確認問題は「画面だけ表示されてもDB接続成功と判断できない理由は何か」。
