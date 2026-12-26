# 月次集計と照合の設計

[Phase 4目標](../requirements/phase-4-goal.md)、[会計の記帳単位](accounting.md)、[ジョブのADR](../adr/0017-daily-job.md)を参照。

## 対象の固定と集計

[入力固定](../../backend/src/main/java/lab/flow/accounting/CloseSnapshot.java)は期間行をロックした取引で対象月末までの仕訳を保存する。元の仕訳や残高は変更しない。同じ月の再送で保存済みの入力を上書きしない。期首は対象月の開始日より前の残高で、当月の取引額とは別に扱う。

~~~mermaid
erDiagram
  close_run ||--o{ close_input : "対象月末までの仕訳"
  close_run ||--o{ close_day : "集計済みの業務日"
  close_day ||--|{ close_line : "科目別借貸"
  ledger_account ||--o{ close_line : "科目"
~~~

|表|項目と制約|
|---|---|
|close_run|対象月末が主キー。開始者と開始時刻を保存する|
|close_input|月末と元仕訳IDの組が主キー。業務日、借貸、金額、元伝票、SKU、個体、取引先、所有数増減、実績または決済の参照を保持する|
|close_day|対象月末・業務日で一意。仕訳件数、取引額、日別確定時刻。無取引日も0件で記録する|
|close_line|対象月末・日・勘定科目で一意。借方・貸方の合計はそれぞれ非負の整数円|

~~~mermaid
sequenceDiagram
  participant B as 日次ジョブ
  participant D as PostgreSQL
  B->>D: 対象月の処理行をロック
  B->>D: 未集計の最初の日を特定
  alt 未集計日あり
    B->>D: 日別件数・取引額と科目明細を保存
    D-->>B: 同時に確定し、失敗時は当日分を取消
  else 全日完了
    D-->>B: 処理終了
  end
~~~

[monthlyClose](../../backend/src/main/java/lab/flow/accounting/DailyCloseJob.java) は対象月末 periodEnd と試行識別子 attempt を受け取り、dailyBalances を繰り返す。日別の集計結果が入っている日を飛ばし、進捗のない日から始める。計算途中の入力変更は再試行で取り込まない。

## 金額の読み方

- close_trial は借方正の期首残高に当月借方を足して貸方を引く。例えば買掛金は期首0＋借方7,000−貸方10,000で−3,000。貸方残3,000円を表す。
- close_items は月末までの伝票・取引先別の売掛金、買掛金、返金債務。close_inventory はSKU・個体別の所有数と評価金額。
- close_expected は元仕訳から一括で日別・科目別に計算する。close_problems は日別、科目別、元仕訳、物流実績、所有数量、決済、未決済額、試算残高の差分を返す。集計途中は未処理日も差分になる。異常を0円で置き換えない。
- CSVはUTF-8 BOM付き、改行CRLF。区分、対象日、科目、件数、期首残高、借方、貸方、月末残高を順に並べる。日次行は件数と取引額、月次行は科目ごとの期首・借貸・月末。該当しない列は空欄で、自由記述と担当者名は含めない。

対象は学習用の少量取引。月ごとに期首までの仕訳も複製するため、長期運用前に保存量と集計時間を測り、前月の確定残高を引き継ぐ方式と比較する。
