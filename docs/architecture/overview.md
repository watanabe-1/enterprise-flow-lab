# システム構成と境界

実線の最上段が Phase 0。下段は将来の同一Spring Bootプロセス内の業務モジュール。初回の依存は catalog のみ。

```mermaid
flowchart LR
  Browser --> Next["Next.js SSR"] -->|REST| API["Spring MVC / catalog"] -->|MyBatis| PG[(PostgreSQL)]
  subgraph plan["将来のバックエンド"]
    Planning --> Purchasing --> Inventory
    Sales --> Inventory
    Purchasing --> Payables
    Sales --> Receivables
    Inventory --> Accounting
    Payables --> Accounting
    Receivables --> Accounting
    Accounting --> Analytics
  end
```

Java は lab.flow の直下を業務別に分ける。catalog が商品属性、inventory が在庫数量を所有する。他領域のテーブルは直接更新せず、公開ユースケースを呼ぶ。商品の照会と取引先管理はMyBatisを使用する。物流の明示SQLはSpring JDBCで実行し、複数更新はアプリケーションサービスでトランザクションを区切る。ドメイン規則をHTTPやSQLから独立させる。製造・人事・固定資産も固有の台帳を所有し会計とイベントで連携する。

## 業務横断シナリオ（将来設計）

```mermaid
sequenceDiagram
  participant P as 調達
  participant W as 倉庫
  participant S as 販売
  participant F as 債権債務・会計
  P->>P: 購買依頼・承認・発注
  P->>W: 入荷予定
  W->>W: 入荷・検収・在庫増
  W->>F: 検収確定（商品・買掛金）
  S->>W: 受注・引当依頼
  W->>W: 引当・出荷・在庫減
  W->>S: 出荷実績
  S->>F: 出荷確定（売上・売掛金・原価）
  F->>F: 請求・入金消込・支払消込
  F->>F: 締め・財務諸表・経営分析
```

```mermaid
erDiagram
  PRODUCT ||--o{ DOCUMENT_LINE : identifies
  DOCUMENT_LINE ||--o{ BUSINESS_EVENT : emits
  BUSINESS_EVENT ||--o{ STOCK_MOVEMENT : records
  BUSINESS_EVENT ||--o{ JOURNAL : posts
  JOURNAL ||--|{ JOURNAL_LINE : contains
  ACCOUNT ||--o{ JOURNAL_LINE : classifies
```

現行の申請と入出庫は[発注申請](../specifications/purchase-requests.md)と[物流の実装図](../specifications/logistics.md)を参照。[会計連携](../specifications/accounting.md)は単価ありのSKUを対象とする。分納ごとにイベントIDを発行し、元伝票行ID・操作者・業務日・記録時刻を保持。物は在庫履歴、情報は元伝票、金銭は仕訳と決済明細から同じイベントへ戻れるようにする。仕訳はイベントIDと仕訳種別で重複防止。取消は元を参照して反対仕訳にする。

引当は利用可能数を超える数量の要求を条件付きUPDATEで拒否（要求数と同数なら許可）。複数行は倉庫・SKU順にロック。初期は在庫・伝票・仕訳を同期コミットし一部失敗なら全体を戻す。外部配信時に同一トランザクションでOutboxへ記録し、再送・重複排除を検証。独立配備や障害隔離の必要性が測定できた時にサービス分割と補償処理を再検討。

[出荷速報](../specifications/shipment-stream.md)では新規出荷の配信待ちを同じ取引で保存する。Kafka、BeamとFlinkは[比較実験](../../experiments/shipments/README.md)に限り、通常業務にブローカー接続を要求しない。

[補充判断](../specifications/replenishment.md)は同一DBの履歴を参照する読み取り専用API。書き込み側とは問い合わせと計算を分け、後日の出荷を評価用にのみ取得する。[時点復元の設計判断](../adr/0019-planning-cutoff.md)を参照。
