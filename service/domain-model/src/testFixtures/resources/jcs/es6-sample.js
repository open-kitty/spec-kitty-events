// Writes "<16 hex digits of the binary64 bits>,<ECMAScript Number::toString>" per line, for Es6NumbersTest.
let seed = 0x2545F4914F6CDD1Dn;
function next() { seed ^= seed << 13n; seed &= (1n<<64n)-1n; seed ^= seed >> 7n; seed ^= seed << 17n; seed &= (1n<<64n)-1n; return seed; }
const buf = new DataView(new ArrayBuffer(8));
const out = [];
function add(x) { buf.setFloat64(0, x); const h = buf.getBigUint64(0).toString(16).padStart(16,'0'); out.push(h + ',' + String(x)); }
const edges = [Number.MIN_VALUE, -Number.MIN_VALUE, Number.MAX_VALUE, -Number.MAX_VALUE, Number.EPSILON, 2**53-1, 2**53, 2**53+2, 1e21, 1e20, 999999999999999900000, 1e-6, 1e-7, 0.1, 0.2, 0.3, 1/3, 123456789012345680000, 5e-324, 2.2250738585072014e-308, 2.225073858507201e-308, 1, -1, 1.5, 100, 1e100, 1e-100];
edges.forEach(add);
let n = 0;
while (n < 3000) { buf.setBigUint64(0, next()); const x = buf.getFloat64(0); if (Number.isFinite(x)) { add(x); n++; } }
for (let i = 0; i < 1000; i++) { const digits = Number(next() % 1000000n); const exp = Number(next() % 40n) - 20; add(Number(digits + 'e' + exp)); }
process.stdout.write(out.join('\n') + '\n');
