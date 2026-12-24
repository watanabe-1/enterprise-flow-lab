# 欠品と棚卸の基本設計

[本人の判断](../requirements/phase-2-5-goal.md#本人に確認する会社方針)と[期待値](../curriculum/stock-count-scenarios.md)に基づく。対象は倉庫・棚・SKU・個体の組。数量品の個体欄は空とする。

|対象|操作と担当|確定時の期待値|
|---|---|---|
|#43 欠品|倉庫が引当済みSOで発見数を報告|SOはHOLD、引当済数を全数解除し、対象の販売可能数を凍結中は0と表示する。帳簿の合計は変えない|
|#44 再引当|営業が同じSOで別棚を選択|全数確保でRESERVED。元の調査が継続中でも出荷できる。個体変更時は変更前のシリアルとの一致と明示確認を必須とする|
|#45 棚卸|倉庫が棚を指定し、確定した基準と実測を突合|0個も記録。差異があれば再計数し、一致しない場合は確認を続ける。循環棚卸は複数の棚をまとめ、進捗は対象ごとに追う|
|#46 調査|倉庫が原因と根拠を申告し、差異のみ別人の管理者が承認|誤格納は対になる棚を照合して同時に訂正。紛失時だけでなく破損や記録漏れの扱いを明示。未解決の対象は凍結を維持する|

金額と仕訳を更新せず、後から確定日、原因、担当、元伝票を照会できるようにする。

破損は実測一致かつ対象が未引当のとき、指定数だけ販売可能から隔離へ振り替える。合計は不変。記録漏れの実習では未反映の差異伝票（AD）を元伝票に使う。場所・商品・個体・符号付き数量が一致し、通常承認前のものだけを対象とし、棚卸承認時に同じ取引内で反映済みにする。いずれも事前に根拠を記録し、別人の承認まで残高を動かさない。

## 状態と権限

[OpenAPI](logistics.yaml) の POST /api/logistics/counts に action と UUID の key を送る。参照は GET /api/logistics。倉庫と管理者は調査票を照会できる。営業には受注に関連する履歴と凍結表示を提供し、調査根拠は返さない。

|担当|操作と入力|遷移と制約|
|---|---|---|
|倉庫|SHORTAGE に ref（SO）と found|RESERVED から HOLD へ。発見数は0以上受注数未満。SC を FROZEN で開始|
|営業|REASSIGN に ref（SO）、bin、個体変更時は serial、previousSerial と confirmed=true|HOLD から RESERVED へ。別棚に不足があれば保留を維持。通常の CANCEL は受注自体の取消|
|倉庫|SPOT または CYCLE に warehouse、sku、必要な serial、単一 bin または重複のない bins（2〜50棚）|棚ごとに FROZEN。共通の batch は先頭の SC 番号|
|倉庫|COUNT と RECOUNT に ref（SC）、quantity、個品1個なら serial|初回一致で MATCHED、差異で RECOUNT。前回と異なれば DISPUTED を経て再確認。連続一致で MATCHED か DIFFERENCE|
|倉庫|RESOLVE に ref（SC）、cause と evidence（1〜100文字）|UNKNOWN は凍結維持。MATCH と FALSE_ALARM は差異0で CLOSED。それ以外は REVIEW|
|管理者|APPROVE に ref（SC）|申請者と別の人が REVIEW を CLOSED にする。誤格納は不足側からのみ|

MISPLACED は同一倉庫・同一商品・同一個体で超過と不足の絶対値が等しい別棚の SC を paired に指定。LOSS は不足のみ。DAMAGE は隔離数を quantity、OMISSION は AD を original に指定する。減算で引当や検収待ち、隔離分は消費できない。入力不正400、未認証401、権限違反403、凍結・状態違反・キーの内容相違409、履歴保存失敗500。同じ操作者・操作・キーと内容なら初回の番号と状態を返す。

## データと取引境界

~~~mermaid
erDiagram
  logistics_doc ||--o| stock_count : "調査番号"
  inventory_balance ||--o{ stock_count : "棚と商品と個体"
  logistics_doc ||--|{ logistics_event : "操作履歴"
  stock_count o|--o| stock_count : "誤格納の相手"
~~~

V9 の stock_count は number が主キー。closed_at が空の間、倉庫・棚・SKU・個体の組を一意にする。baseline は凍結時の未格納・隔離・未引当・引当済の合計。counted と recounted は未記入なら NULL、差異は最新実測から基準を引いた値。各回の実測と操作者、時刻は履歴に残る。V10 は damaged と一意の original を追加。元の SO は SC 伝票の source、承認者は approved_by、確定日は承認履歴の日本時間の業務日から取得する。

~~~mermaid
sequenceDiagram
  participant W as 倉庫
  participant S as 営業
  participant D as 物流APIとDB
  participant A as 管理者
  W->>D: 欠品報告
  D-->>W: 受注保留・解除・凍結・履歴を一括確定
  par 受注の継続
    S->>D: 別棚の全数再引当
    W->>D: 引当済の別棚から出荷
  and 元棚の調査
    W->>D: 計数・再計数・根拠と原因
    A->>D: 差異承認
    D-->>A: 残高・履歴・解除を一括確定
  end
~~~

[排他設計](../adr/0015-stock-counts.md)と[数量の期待値](../requirements/phase-2-5-goal.md#最初に再現する取引)を参照。会計連携では棚間移動・隔離と減耗を分ける。欠品報告と引当解除の時点では損失を認識しない。
