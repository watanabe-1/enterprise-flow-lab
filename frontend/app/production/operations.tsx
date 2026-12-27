import OperationForms from "../operation-forms";
const options: Record<string, [string, string, string]> = {
  IMPORT: [
    "輸入契約を登録",
    "order usd rate",
    "入荷前に、発注単価と一致する換算条件を登録します。円換算は商品1個ごとに四捨五入します。",
  ],
  PAY_USD: [
    "外貨で支払う",
    "receipt rate",
    "検収済みの入荷1件を全額決済します。決済額は数量を掛けてから円に四捨五入します。取消はできません。",
  ],
  BOM: [
    "部品表を登録",
    "product component per standard",
    "数量管理の製品と部品を有償取引に固定します。登録後は変更できません。",
  ],
  PLAN: [
    "製造を指図",
    "product quantity partner warehouse bin",
    "部品表のある製品と加工先の仕入先コードを指定します。",
  ],
  START: ["製造に着手", "number", "着手時に材料は引き当てません。"],
  SUPPLY: [
    "外注先へ材料を支給",
    "number",
    "着手済み指図の材料を全数払い出します。支給後は外注検収で製品を受け入れます。",
  ],
  INSPECT: [
    "外注完成分を検収",
    "number quantity fee",
    "今回の完成数とその分の加工費を入力します。未完成分は仕掛品として残ります。",
  ],
  FINISH: [
    "完成を記録",
    "number labor overhead",
    "指図の全数量を完成させます。加工費は指図全体の金額です。材料払出と製品受入を同時に記帳します。",
  ],
};
const labels: Record<string, string> = {
  order: "発注番号",
  usd: "USD単価",
  rate: "レート（円／USD）",
  receipt: "入荷番号",
  product: "製品コード",
  component: "部品コード",
  per: "製品1個の必要数",
  standard: "標準単価（円）",
  quantity: "製造数",
  partner: "加工先",
  warehouse: "倉庫",
  bin: "棚番",
  number: "製造指図番号",
  labor: "加工労務費（円）",
  fee: "今回の加工費（円）",
  overhead: "間接費（円）",
};
export default function Operations({ actions, login }: { actions: string[]; login: string }) {
  return (
    <OperationForms
      actions={actions}
      login={login}
      path="production"
      options={options}
      labels={labels}
    />
  );
}
