import type { CSSProperties } from "react";
import Image from "next/image";
import styles from "./ExperimentArt.module.css";

export type ExperimentArtKind = "photo" | "video" | "physics" | "arena" | "moto";

export const EXPERIMENT_ART_TINTS: Record<ExperimentArtKind, string> = {
  photo: "#8DEACE",
  video: "#94C7FF",
  physics: "#FFDC72",
  arena: "#C6ACFF",
  moto: "#FF976E",
};

export interface ExperimentArtProps {
  kind: ExperimentArtKind;
  tint?: string;
  className?: string;
  alt?: string;
  sizes?: string;
}

export default function ExperimentArt({
  kind,
  tint,
  className,
  alt = "",
  sizes = "(max-width: 900px) 100vw, 360px",
}: ExperimentArtProps) {
  const style = {
    "--art-tint": tint ?? EXPERIMENT_ART_TINTS[kind],
  } as CSSProperties;

  return (
    <div
      className={className ? `${styles.root} ${className}` : styles.root}
      style={style}
    >
      <Image
        src={`/art/art_${kind}.svg`}
        alt={alt}
        fill
        sizes={sizes}
        className={styles.img}
        draggable={false}
      />
    </div>
  );
}
