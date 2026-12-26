# 出荷速報と確定値の照合

[Phase 5の目標](../requirements/phase-5-goal.md)・[設計判断](../adr/0018-shipment-stream.md)・[実験手順](../../experiments/shipments/README.md)

## どの数を比較するか

日本時間の出荷業務日、倉庫、SKUをキーに、SHIP実績とSHIPMENT伝票が対応する出荷を数える。現行の出荷伝票は1伝票1明細。出荷時点の数量は伝票のquantity、Outboxの数量は実績の予約減少量の絶対値。双方を照合する。最新の伝票状態だけで絞ると一部返品された出荷を見落とす。出荷後に返品しても当日の出荷総数は変わらない。

[月締め](closing.md)のclose_dayは仕訳件数と金額を持つ。出荷1件で売上と原価の2仕訳が発生し、単価なしの出荷に仕訳は発生しない。物流の確定値は実績と伝票の結合から独立に計算する。締済月で会計・集計が変化しないことを別途検証する。

~~~mermaid
sequenceDiagram
  participant W as 倉庫
  participant DB as PostgreSQL
  participant P as 配信処理
  participant K as Kafka
  participant F as 比較実験
  W->>DB: 出荷・在庫・Outbox・対象品の仕訳を同時確定
  P->>DB: 未送信の行をロック
  P->>K: 伝票番号をキーに送信
  K-->>P: 受領確認
  alt 送信済み記録の前に中断
    P->>DB: 送信側の取引を取消
    P->>K: 次のプロセスから再送
  end
  P->>DB: 送信済み時刻を確定
  DB-->>F: 物流原本からファイルと日別期待値を生成
  K-->>F: 終端を固定して先頭から受信
  F->>DB: 到着ごとの判定と集計差異を保存
~~~

## 記録の対応

|記録|識別と用途|
|---|---|
|[shipment_outbox](../../backend/src/main/resources/db/migration/V17__shipment_outbox.sql)|実績IDが主キー、伝票番号が一意。送信済み時刻が空の行が配信待ち。出荷実績を削除すると連動するため、実習用以外で実績を削除しない|
|[shipment_source](../../experiments/shipments/history.sql)|比較専用DBのビュー。物流実績から業務日・発生時刻・倉庫・SKU、伝票から出荷数量を取得。実験中に新規取引を行わない|
|arrivals|連番、段階、経路、ファイル行番号またはKafkaオフセット、受信記録時刻、原文、伝票番号、判定。APPLIEDの一意制約は経路と伝票番号の組。経路同士の合算はしない|
|quarantine|内容相違と未知の伝票を抽出するビュー。原文・到着ごとの理由が残る。同じ不正入力の再読込も別の処理記録になる|
|comparison_result|試験段階ごとの時刻、確定値、速報値、未到着の原文明細。集計値は業務日、倉庫、SKU、伝票数、数量の順|

## 入力と判定

ファイルはUTF-8、1行1出荷。Kafkaのメッセージ値も同じ形式。左から出荷番号、実績ID、業務日、倉庫、SKU、数量、発生時刻（UTC）を縦棒で区切る。下記のIDは説明用。区切り文字・改行を含まない架空データだけを使用する。

~~~text
GI-STREAM-3|123|2024-02-28|E01|STREAM-LAB|3|2024-02-28T14:59:00Z
~~~

1. 伝票番号が原本に存在しなければUNKNOWN。原本と1項目でも異なればCONFLICT。どちらも集計から除外する。正しい出荷が既に届いていても内容の比較を省かない。
2. 一致した最初の到着をAPPLIED、同じ経路の再到着をDUPLICATEとして記録。到着の時刻やオフセットは業務上の識別子にしない。
3. [比較処理](../../experiments/shipments/src/main/java/lab/Comparison.java)は各段階でKafkaの末尾位置を取得し、先頭から直前まで読む。過去の受信履歴も含め、正しい原文を重複ありでBeamに渡す。ファイルは原本から作り、取込明細と原本が一致することを確認する。
4. [Beam変換](../../experiments/shipments/src/main/java/lab/Totals.java)は経路別にDistinctで同一原文をまとめ、業務日・倉庫・SKUごとにGroupByKeyで集めて件数と数量を算出。Flinkのローカル実行で、遅着前・遅着後・再読込後の有限入力を毎回集計する。キーごとの途中状態はジョブ内に限定し、再処理に必要な履歴はDBに残す。

この実験の遅着は後の業務日の出荷を先に受信し、後続の比較で以前の業務日の出荷を追加する方式。無期限の入力、ウォーターマークに基づく確定、Flinkの障害復旧、複数パーティションの並列処理は未検証。業務の締め日は変更しない。
