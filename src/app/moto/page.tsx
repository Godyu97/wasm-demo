import Game from "@/game/Game";
export const viewport = { viewportFit: "cover" };
export const metadata = {
  title: "MotoRush — Neon Overdrive",
  description: "Neon motorcycle combat racing across seven circuits, from Mount Fuji to the Brooklyn Bridge.",
};
export default function MotoPage() {
  return <Game />;
}
