import "./globals.css";

export const metadata = {
  title: "MotoRush — Pacific Coast",
  description: "An original, browser-native 3D combat motorcycle race along the Pacific Coast.",
};
export default function Layout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en">
      <body>{children}</body>
    </html>
  );
}
