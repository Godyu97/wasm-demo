import "./globals.css";
export const metadata = {
  title: "Wasm Lab · WebAssembly 实验室",
  description: "通过 Rust WebAssembly 在浏览器中压缩图片、模拟三维刚体运动。",
};
export default function Layout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="zh-CN">
      <body>{children}</body>
    </html>
  );
}
