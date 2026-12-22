import * as T from "three";

// Albedo swatches keep the track readable if an optional file fails to decode.
const swatch = {
  harbour: "#163552",
  facades: "#1b223d",
  concrete: "#696970",
  "concrete-normal": "#8080ff",
  "leather-normal": "#8080ff",
  asphalt: "#504e4b",
  "asphalt-normal": "#8080ff",
  cliff: "#92684b",
  "cliff-normal": "#8080ff",
  sunset: "#98a1bd",
  worlds: "#638aa6",
  moon: "#b0b4bb",
};
type Asset = keyof typeof swatch;
type Source = HTMLImageElement | HTMLCanvasElement;

// Cache decoded images for this canvas only. Each stage owns its GPU textures
// and can dispose of them independently, including after changing paint.
export class Artwork {
  private images = new Map<Asset, Source>();
  private pending = new Map<Asset, Promise<void>>();

  load(showroom: boolean, track: number) {
    const files: Asset[] = showroom
      ? ["harbour", "concrete", "concrete-normal"]
      : ["asphalt", "asphalt-normal", "leather-normal", "facades"];
    if (!showroom && track === 0) files.push("sunset");
    if (!showroom && (track === 0 || track === 4)) files.push("cliff", "cliff-normal");
    if (!showroom && track >= 3) files.push("worlds");
    if (!showroom && track === 2) files.push("moon");
    return Promise.all(
      files.map((name) => {
        if (!this.pending.has(name)) this.pending.set(name, this.request(name));
        return this.pending.get(name);
      }),
    );
  }

  private async request(name: Asset) {
    const image = new Image();
    image.src = `/moto/${name}.webp`;
    try {
      await image.decode();
      this.images.set(name, image);
    } catch {
      const flat = document.createElement("canvas");
      flat.width = flat.height = 1;
      const ctx = flat.getContext("2d")!;
      ctx.fillStyle = swatch[name];
      ctx.fillRect(0, 0, 1, 1);
      this.images.set(name, flat);
    }
  }

  map(name: Asset, x = 1, y = 1) {
    const texture = new T.Texture(this.images.get(name));
    if (!name.endsWith("-normal")) texture.colorSpace = T.SRGBColorSpace;
    texture.wrapS = texture.wrapT = T.RepeatWrapping;
    texture.repeat.set(x, y);
    texture.anisotropy = 4;
    texture.needsUpdate = true;
    return texture;
  }
}
