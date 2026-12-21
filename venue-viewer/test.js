// Offline browser-route parity smoke test. Uses only Node's standard library.
const fs = require('fs');
const vm = require('vm');
const assert = require('assert');
const path = require('path');
const html = fs.readFileSync(path.join(__dirname, 'index.html'), 'utf8');
const script = html.match(/<script>([\s\S]*?)<\/script>/)[1].split("$('packFile').onchange")[0];
const pack = JSON.parse(fs.readFileSync(path.join(__dirname, '../app/src/main/assets/campus.accesspack'), 'utf8'));
const context = { console };
vm.runInNewContext(`${script}\npack=${JSON.stringify(pack)};pin=snap(5,18);`, context);
for (const destination of ['library', 'restroom']) {
  const result = vm.runInNewContext(`({accessible:route('${destination}','accessible'),shortest:route('${destination}','shortest')})`, context);
  assert(result.accessible && result.shortest, `${destination} routes missing`);
  assert(result.accessible.meters > result.shortest.meters, `${destination} profiles should differ`);
  assert(result.accessible.hazards.length === 0, `${destination} accessible route has marked hazard`);
  assert(result.shortest.hazards.length > 0, `${destination} shortest route must display hazard`);
  console.log(destination, 'accessible', result.accessible.meters.toFixed(2), 'shortest', result.shortest.meters.toFixed(2), 'hazards', result.shortest.hazards.join(','));
}
console.log('viewer route smoke PASS');
