import { ArrowUpRight, Cpu } from "lucide-react";
import Link from "next/link";
import ExperimentArt, {
  type ExperimentArtKind,
} from "@/components/ExperimentArt";
import styles from "./menu.module.css";

const modules: {
  id: string;
  art: ExperimentArtKind;
  name: string;
  title: string;
  description: string;
}[] = [
  {
    id: "moto",
    art: "moto",
    name: "MotoRush",
    title: "摩托竞速",
    description: "从富士山到上海外滩，在七条赛道压弯超车。",
  },
  {
    id: "arena",
    art: "arena",
    name: "Arena",
    title: "魔法战场",
    description: "组合魔法技能，抵御一波波来袭的敌人。",
  },
  {
    id: "lab",
    art: "physics",
    name: "Wasm Lab",
    title: "实验室",
    description: "压缩图片与视频，体验 3D 物理模拟。",
  },
];

export default function Home() {
  return (
    <main className={styles.menu}>
      <div className={styles.wrap}>
        <div className={styles.bar}>
          <strong>
            <svg viewBox="0 0 13 10" aria-hidden="true" fill="currentColor">
              <path
                fillRule="evenodd"
                d="M2 0h1v1H2zm8 0h1v1h-1zM3 1h1v1H3zm6 0h1v1H9zM3 2h7v1h2v2h1v3h-2V6h-1v2H3V6H2v2H0V5h1V3h2zm0 2v1h2V4zm5 0v1h2V4zM2 8h1v1h2v1H2zm8 0h1v2H8V9h2z"
              />
            </svg>
            Wasm Arcade
          </strong>
          <span>
            <Cpu /> Rust + WebAssembly
          </span>
        </div>
        <h1>选择模块</h1>
        <nav className={styles.cards} aria-label="模块菜单">
          {modules.map(({ id, art, name, title, description }, index) => (
            <Link
              key={id}
              href={`/${id}`}
              prefetch={false}
              className={styles[id]}
            >
              <ExperimentArt kind={art} className={styles.art} />
              <div className={styles.details}>
                <span>
                  0{index + 1} / {name}
                </span>
                <h2>{title}</h2>
                <p>{description}</p>
                <ArrowUpRight aria-hidden="true" />
              </div>
            </Link>
          ))}
        </nav>
      </div>
    </main>
  );
}
