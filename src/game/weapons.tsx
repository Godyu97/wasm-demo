import {
  CircleDashed,
  Cross,
  Droplet,
  Footprints,
  HandFist,
  Link as Chain,
  Radio,
  Zap,
} from "lucide-react";
export const weaponNames = ["拳击", "飞踢", "铁链", "球棒"];
export const itemNames = ["空", "氮气", "油渍", "脉冲", "修复"];

function Bat() {
  return (
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      <path d="M3 21 9 15C10 14 16 4 18 3c3-2 6 1 4 4-2 2-11 7-12 9l-6 6M2 20l3 3" />
    </svg>
  );
}
export const weaponIcons = [HandFist, Footprints, Chain, Bat],
  itemIcons = [CircleDashed, Zap, Droplet, Radio, Cross];
