import "./globals.css";

export const metadata = {
  title: "Wasm Arcade",
  description: "使用 Rust 和 WebAssembly 构建的游戏与实验。",
};
export default function Layout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="zh-CN">
      <body>{children}</body>
    </html>
  );
}
