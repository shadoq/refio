// Rays bent step by step with the photon equation of a Schwarzschild hole.
import type { Reference } from "./types";

const SHADER = `#version 300 es
precision highp float;
uniform vec2 size; uniform vec3 eye; uniform mat3 view; uniform float t, inner, outer, doppler, exposure, mass; uniform int steps;
out vec4 color;
float hash(vec3 p) { return fract(sin(dot(p, vec3(127.1, 311.7, 74.7))) * 43758.5453); }
void main() {
  vec3 p = eye, light = vec3(0.0);
  vec3 v = view * normalize(vec3((gl_FragCoord.xy - 0.5 * size) / size.y * 2.0 * tan(radians(25.0)), -1.0));
  vec3 h = cross(p, v);
  float h2 = dot(h, h);
  bool captured = false;
  for (int i = 0; i < steps; i++) {
    float r = length(p);
    if (r < mass) { captured = true; break; }
    if (r > 80.0 && dot(p, v) > 0.0) break;
    float dt = max(0.04, 0.09 * (r - mass * 0.8));
    v += -1.5 * mass * h2 * p / pow(r, 5.0) * dt;
    vec3 q = p + v * dt;
    if (p.y * q.y < 0.0) {
      vec3 hit = mix(p, q, p.y / (p.y - q.y));
      float d = length(hit);
      if (d > inner && d < outer) {
        float a = atan(hit.z, hit.x) + t * 3.0 / pow(d, 1.5);
        float beam = pow(1.0 + doppler * 0.6 * dot(normalize(vec3(-hit.z, 0.0, hit.x)), -normalize(v)), 3.0);
        light += vec3(1.0, 0.7, 0.4) * (0.8 + 0.3 * sin(a * 6.0) * sin(d * 5.0)) * beam;
      }
    }
    p = q;
  }
  if (!captured) { vec3 s = floor(normalize(v) * 90.0); if (hash(s) > 0.985) light += vec3(0.8); }
  color = vec4(1.0 - exp(-light * exposure), 1.0);
}`;

/* eslint-disable */
function hole(shader: string): void {
  const canvas = document.querySelector("canvas")!;
  const gl = canvas.getContext("webgl2", { preserveDrawingBuffer: true })!;
  const program = gl.createProgram()!;
  const vertex = "#version 300 es\nvoid main() { gl_Position = vec4(vec2(gl_VertexID & 1, gl_VertexID >> 1) * 4.0 - 1.0, 0.0, 1.0); }";
  for (const [type, source] of [[gl.VERTEX_SHADER, vertex], [gl.FRAGMENT_SHADER, shader]] as const) {
    const s = gl.createShader(type)!;
    gl.shaderSource(s, source);
    gl.compileShader(s);
    if (!gl.getShaderParameter(s, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(s)!);
    gl.attachShader(program, s);
  }
  gl.linkProgram(program);
  gl.useProgram(program);
  const at = (name: string) => gl.getUniformLocation(program, name);
  let settings: any = {}, camera: any = {};
  // Impact parameter in, angle between the incoming and the outgoing ray out.
  function deflection(b: number): number | null {
    let p = [-3000, b], v = [1, 0];
    const h2 = b * b;
    const pull = (q: number[]) => { const k = -1.5 * h2 / Math.hypot(q[0], q[1]) ** 5; return [q[0] * k, q[1] * k]; };
    for (let i = 0; i < 1e6; i++) {
      const r = Math.hypot(p[0], p[1]);
      if (r < 1) return null;
      if (r > 3000 && p[0] * v[0] + p[1] * v[1] > 0) break;
      const dt = 0.002 * r, a = pull(p);
      const half = [v[0] + a[0] * dt / 2, v[1] + a[1] * dt / 2];
      p = [p[0] + half[0] * dt, p[1] + half[1] * dt];
      const c = pull(p);
      const next = [half[0] + c[0] * dt / 2, half[1] + c[1] * dt / 2];
      turned += Math.atan2(v[1] * next[0] - v[0] * next[1], v[0] * next[0] + v[1] * next[1]);
      v = next;
    }
    const out = turned;
    turned = 0;
    return out;
  }
  let turned = 0;
  (window as any).bench = {
    deflection(b: number) { turned = 0; return deflection(b); },
    configure(s: any) { settings = s; },
    setCamera(c: any) { camera = c; },
    setUiVisible(on: boolean) { document.getElementById("panel")!.hidden = !on; },
    renderAt(t: number) {
      const [e, a] = [camera.elevation * Math.PI / 180, camera.azimuth * Math.PI / 180];
      const back = [Math.cos(e) * Math.sin(a), Math.sin(e), Math.cos(e) * Math.cos(a)];
      const right = [Math.cos(a), 0, -Math.sin(a)];
      const up = [back[1] * right[2] - back[2] * right[1], back[2] * right[0] - back[0] * right[2], back[0] * right[1] - back[1] * right[0]];
      gl.uniform2f(at("size"), canvas.width, canvas.height);
      gl.uniform3fv(at("eye"), back.map((x) => x * camera.distance));
      gl.uniformMatrix3fv(at("view"), false, [...right, ...up, ...back]);
      for (const [name, value] of Object.entries({ t, inner: settings.diskInner, outer: settings.diskOuter, doppler: settings.dopplerStrength, exposure: settings.exposure, mass: settings.mass })) gl.uniform1f(at(name), value as number);
      gl.uniform1i(at("steps"), settings.steps);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
      return new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(() => done(null))));
    },
    stats: () => ({ fps: 60, scale: 1 }),
  };
}
/* eslint-enable */

export const reference: Reference = {
  html: `<!doctype html><title>reference</title><body style="margin:0;background:#000"><canvas width="640" height="400" style="width:100vw;height:100vh;display:block"></canvas>
<div id="panel" style="position:fixed;top:0">${'<input type="range">'.repeat(7)}</div>
<script>const __name = (f) => f;(${hole.toString()})(${JSON.stringify(SHADER)});</script>`,
};
