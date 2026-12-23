#!/usr/bin/env node
// Writes the aircraft models shown on the details card from the bundled 3D page, so both draw the same shapes.
// Run it after rebuilding app/src/main/assets/airspace:   node scripts/build-models.js
//   skytag/models.txt  per shape: "#name", then a line per flat face: tone, then x y z for each corner (thousandths)
//   skytag/shapes.tsv  ICAO type code -> shape
const fs = require('fs'), path = require('path'), root = path.join(__dirname, '..', 'app', 'src', 'main');
const html = fs.readFileSync(path.join(root, 'assets/airspace/index.html'), 'utf8');
const from = html.indexOf('function modelBuilder()'), to = html.indexOf('// body radius and half-length of each class', from);
if (from < 0 || to < 0) throw new Error('model code not found in the page');
class Geo { constructor() { this.a = {}; } setAttribute(k, v) { this.a[k] = v; } }
const THREE = { InstancedBufferGeometry: Geo, Float32BufferAttribute: class { constructor(a) { this.array = a; } } };
const SHAPES = new Function('THREE', html.slice(from, to) + '; return SHAPES;')(THREE);

const r = (v) => Math.round(v * 1000), out = [];
for (const [name, s] of Object.entries(SHAPES)) {
  if (name === 'nodir') continue;
  const p = s.geo.a.position.array, n = s.geo.a.normal.array, t = s.geo.a.tone.array, faces = [];
  for (let i = 0; i < t.length; i += 3) {
    const tri = [0, 1, 2].map((k) => [0, 1, 2].map((j) => r(p[(i + k) * 3 + j])).join(' ')), nor = [0, 1, 2].map((j) => n[i * 3 + j]);
    const last = faces[faces.length - 1];
    // The page builds four-sided faces and end caps as fans; join them back so their inner edges aren't drawn.
    if (last && last.tone === t[i] && last.nor.every((v, j) => Math.abs(v - nor[j]) < 0.02) && last.pts[0] === tri[0] && last.pts[last.pts.length - 1] === tri[1]) last.pts.push(tri[2]);
    else faces.push({ tone: t[i], nor, pts: tri });
  }
  out.push('#' + name, ...faces.map((f) => [r(f.tone), ...f.pts].join(' ')));
  console.log(name.padEnd(8), t.length / 3, 'triangles ->', faces.length, 'faces');
}
const res = path.join(root, 'resources/skytag');
fs.writeFileSync(path.join(res, 'models.txt'), out.join('\n') + '\n');
const types = JSON.parse(fs.readFileSync(path.join(root, 'assets/airspace/data/aircraft-types.json'), 'utf8'));
fs.writeFileSync(path.join(res, 'shapes.tsv'), Object.entries(types).filter(([, v]) => v[1] !== 'other').map(([k, v]) => k + '\t' + v[1]).join('\n') + '\n');
