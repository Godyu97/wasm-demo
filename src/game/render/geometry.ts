import * as T from "three";
import { mergeGeometries } from "three/addons/utils/BufferGeometryUtils.js";
import { RoundedBoxGeometry } from "three/addons/geometries/RoundedBoxGeometry.js";

export const TAU = 2 * Math.PI;
export function random(seed: number) {
  return () => {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
    return seed / 4294967296;
  };
}
export function texture(width: number, height: number, draw: (ctx: CanvasRenderingContext2D) => void) {
  const canvas = document.createElement("canvas");
  canvas.width = width;
  canvas.height = height;
  draw(canvas.getContext("2d")!);
  const tex = new T.CanvasTexture(canvas);
  tex.anisotropy = 4;
  tex.colorSpace = T.SRGBColorSpace;
  return tex;
}
export function radial(color: string) {
  return texture(128, 128, (c) => {
    const g = c.createRadialGradient(64, 64, 1, 64, 64, 64);
    g.addColorStop(0, color);
    g.addColorStop(0.24, color + "9a");
    g.addColorStop(0.6, color + "36");
    g.addColorStop(1, color + "00");
    c.fillStyle = g;
    c.fillRect(0, 0, 128, 128);
  });
}
export type Vec = [number, number, number];
export const v = (p: Vec) => new T.Vector3(...p);
const up = new T.Vector3(0, 1, 0);

// Batch by material and articulation pivot. Hundreds of small parts share a draw call.
export class Parts {
  private pieces: T.BufferGeometry[] = [];
  add(g: T.BufferGeometry, color: T.ColorRepresentation, pos?: Vec, rot?: Vec) {
    const geo = g.index ? g.toNonIndexed() : g;
    if (rot) geo.applyQuaternion(new T.Quaternion().setFromEuler(new T.Euler(...rot)));
    if (pos) geo.translate(...pos);
    const shade = new T.Color(color);
    const n = geo.attributes.position.count,
      rgb = new Float32Array(n * 3);
    for (let i = 0; i < n; i++) shade.toArray(rgb, i * 3);
    geo.setAttribute("color", new T.BufferAttribute(rgb, 3));
    this.pieces.push(geo);
    return this;
  }
  box(pos: Vec, size: Vec, color: T.ColorRepresentation, rot?: Vec, round = 0) {
    return this.add(
      round ? new RoundedBoxGeometry(...size, 1, round) : new T.BoxGeometry(...size),
      color,
      pos,
      rot,
    );
  }
  oval(pos: Vec, size: Vec, color: T.ColorRepresentation, rot?: Vec, n = 16) {
    return this.add(new T.SphereGeometry(1, n, Math.max(6, n / 2)).scale(...size), color, pos, rot);
  }
  rod(a: Vec, b: Vec, r: number, color: T.ColorRepresentation, r2 = r, n = 9) {
    const axis = v(b).sub(v(a));
    const mid = v(a).lerp(v(b), 0.5);
    const geo = new T.CylinderGeometry(r2, r, axis.length(), n).applyQuaternion(
      new T.Quaternion().setFromUnitVectors(up, axis.normalize()),
    );
    return this.add(geo, color, mid.toArray());
  }
  mesh(material: T.Material) {
    return new T.Mesh(mergeGeometries(this.pieces), material);
  }
}

export class Triangles {
  pos: number[] = [];
  rgb: number[] = [];
  uv: number[] = [];
  push(p: T.Vector3, c: T.Color, u = 0, w = 0) {
    this.pos.push(p.x, p.y, p.z);
    this.rgb.push(c.r, c.g, c.b);
    this.uv.push(u, w);
  }
  triangle(a: T.Vector3, b: T.Vector3, c: T.Vector3, color: T.Color) {
    this.push(a, color);
    this.push(b, color);
    this.push(c, color);
  }
  quad(
    a: T.Vector3,
    b: T.Vector3,
    c: T.Vector3,
    d: T.Vector3,
    col: T.Color,
    u = 0,
    w = 0,
    u2 = 1,
    w2 = 1,
  ) {
    this.push(a, col, u, w);
    this.push(b, col, u2, w);
    this.push(c, col, u2, w2);
    this.push(c, col, u2, w2);
    this.push(d, col, u, w2);
    this.push(a, col, u, w);
  }
  mesh(mat: T.Material) {
    const geo = new T.BufferGeometry();
    geo.setAttribute("position", new T.Float32BufferAttribute(this.pos, 3));
    geo.setAttribute("color", new T.Float32BufferAttribute(this.rgb, 3));
    geo.setAttribute("uv", new T.Float32BufferAttribute(this.uv, 2));
    geo.computeVertexNormals();
    return new T.Mesh(geo, mat);
  }
}
export function disposeTree(root: T.Object3D) {
  const materials = new Set<T.Material>(),
    geometries = new Set<T.BufferGeometry>(),
    textures = new Set<T.Texture>();
  root.traverse((o) => {
    if (o instanceof T.Mesh || o instanceof T.Points || o instanceof T.Sprite) {
      if (o instanceof T.InstancedMesh) o.dispose();
      if (!(o instanceof T.Sprite)) geometries.add(o.geometry);
      for (const m of Array.isArray(o.material) ? o.material : [o.material]) materials.add(m);
    }
  });
  for (const geo of geometries) geo.dispose();
  for (const m of materials) {
    for (const t of Object.values(m)) if (t instanceof T.Texture) textures.add(t);
    m.dispose();
  }
  for (const t of textures) t.dispose();
}
