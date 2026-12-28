// Reading a screenshot as numbers. The canvas itself cannot be asked: a WebGL context
// returns nothing once the frame has been composited, a screenshot always works.
import type { Page } from "playwright";

export interface Pixels {
  width: number;
  height: number;
  // RGB triplets, row by row.
  data: Uint8Array;
}

// Decoded by the browser that took it, in a page of its own so that nothing the artifact
// did to its globals can interfere.
export async function screenshotPixels(page: Page): Promise<Pixels> {
  const png = await page.screenshot({ timeout: 30_000 });
  const reader = await page.context().newPage();
  try {
    const out = await reader.evaluate(async (base64) => {
      const image = new Image();
      image.src = `data:image/png;base64,${base64}`;
      await image.decode();
      const canvas = document.createElement("canvas");
      canvas.width = image.width;
      canvas.height = image.height;
      const g = canvas.getContext("2d")!;
      g.drawImage(image, 0, 0);
      const rgba = g.getImageData(0, 0, image.width, image.height).data;
      let text = "";
      for (let i = 0; i < rgba.length; i += 4) text += String.fromCharCode(rgba[i], rgba[i + 1], rgba[i + 2]);
      return { width: image.width, height: image.height, data: btoa(text) };
    }, png.toString("base64"));
    return { width: out.width, height: out.height, data: Uint8Array.from(Buffer.from(out.data, "base64")) };
  } finally {
    await reader.close();
  }
}

export interface Region {
  // Fractions of the picture, 0..1.
  x0: number;
  y0: number;
  x1: number;
  y1: number;
}

export const WHOLE: Region = { x0: 0, y0: 0, x1: 1, y1: 1 };

export function meanColor(p: Pixels, r: Region = WHOLE): { r: number; g: number; b: number; luma: number } {
  const sum = [0, 0, 0];
  let n = 0;
  for (let y = Math.floor(r.y0 * p.height); y < Math.ceil(r.y1 * p.height); y++) {
    for (let x = Math.floor(r.x0 * p.width); x < Math.ceil(r.x1 * p.width); x++) {
      const i = (y * p.width + x) * 3;
      for (let c = 0; c < 3; c++) sum[c] += p.data[i + c];
      n++;
    }
  }
  const [red, green, blue] = sum.map((s) => s / Math.max(1, n));
  return { r: red, g: green, b: blue, luma: 0.2126 * red + 0.7152 * green + 0.0722 * blue };
}

// Share of pixels that changed visibly between two pictures of the same size.
export function changedShare(a: Pixels, b: Pixels, threshold = 24): number {
  if (a.width !== b.width || a.height !== b.height) return 1;
  let changed = 0;
  const n = a.width * a.height;
  for (let i = 0; i < n; i++) {
    const d =
      Math.abs(a.data[i * 3] - b.data[i * 3]) +
      Math.abs(a.data[i * 3 + 1] - b.data[i * 3 + 1]) +
      Math.abs(a.data[i * 3 + 2] - b.data[i * 3 + 2]);
    if (d > threshold) changed++;
  }
  return changed / n;
}
