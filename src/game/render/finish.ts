import * as T from "three";
import type { Road } from "../simulation";
import { Parts, texture } from "./geometry";

function chequers(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  cols: number,
  rows: number,
  step: number,
) {
  for (let i = 0; i < cols; i++)
    for (let j = 0; j < rows; j++) {
      ctx.fillStyle = (i + j) % 2 === 0 ? "#16121d" : "#fbf9ef";
      ctx.fillRect(x + i * step, y + j * step, step, step);
    }
}

export function finishLine(road: Road) {
  const gate = new T.Group();
  const banner = texture(1024, 128, (c) => {
    c.fillStyle = "#14101e";
    c.fillRect(0, 0, 1024, 128);
    chequers(c, 0, 0, 7, 4, 32);
    chequers(c, 800, 0, 7, 4, 32);
    c.textAlign = "center";
    c.textBaseline = "middle";
    c.font = "italic 900 87px Arial, sans-serif";
    c.fillStyle = "#ff6923";
    c.fillText("FINISH", 512, 70);
    c.fillStyle = "white";
    c.fillText("FINISH", 510, 65);
  });
  const gantry = new Parts();
  const lights = new Parts();
  for (const d of [-1, 1]) {
    gantry.box([d * 8.9, 3.6, 0], [0.76, 7.2, 1.13], 0x141322);
    for (let i = 0; i < 5; i++) {
      lights.box([d * 8.9, 2.6 + i * 0.72, 0.583], [0.68, 0.25, 0.04], 0xff4a08, [0, 0, d * 0.28]);
    }
  }
  gantry.box([0, 7.51, 0], [18.5, 2.4, 1.14], 0x151423);
  lights.box([0, 6.31, 0], [18.52, 0.12, 1.22], 0xff550b);
  gate.add(
    gantry.mesh(new T.MeshLambertMaterial({ vertexColors: true })),
    lights.mesh(new T.MeshBasicMaterial({ vertexColors: true, color: new T.Color(3, 2, 1) })),
  );
  const flag = new T.Mesh(new T.PlaneGeometry(17.6, 2.2), new T.MeshBasicMaterial({ map: banner }));
  flag.position.set(0, 7.52, 0.59);
  const stripe = texture(1024, 64, (c) => chequers(c, 0, 0, 32, 2, 32));
  const line = new T.Mesh(new T.PlaneGeometry(16.1, 1.02), new T.MeshBasicMaterial({ map: stripe }));
  line.rotation.x = -Math.PI / 2 + road.sample(-4.5, 5);
  line.position.y = 0.015;
  gate.add(line, flag);
  road.point(-4.5, 0, 0, gate.position);
  gate.rotation.y = road.yaw(-4.5);
  gate.scale.x = (road.width + 0.9) / 8.5;
  return gate;
}
