import "./globals.css";
import type { ReactNode } from "react";

export const metadata = { title: "商品マスタ | Enterprise Flow Lab" };

export default function Layout({ children }: { children: ReactNode }) {
  return (
    <html lang="ja">
      <body>{children}</body>
    </html>
  );
}
