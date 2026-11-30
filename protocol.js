export const MODULES = Object.freeze(["launcher", "backend", "frontend", "desktop-host", "chromium", "runtime", "updater"]);
const HASH = /^[a-f0-9]{64}$/;
const SEQUENCE = /^[1-9][0-9]{0,17}$/;
const encoder = new TextEncoder();
export async function digest(bytes) {
  return Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256", bytes)), b => b.toString(16).padStart(2, "0")).join("");
}
export function version(sequence) { return "0.1." + (BigInt(sequence) / 2n) + "-beta"; }
export function parseRequest(text) {
  const request = JSON.parse(text);
  if (!request || request.schema !== "edupixel.offline-request.v1" ||
      !["x86", "x64"].includes(request.architecture) || typeof request.sequence !== "string" ||
      !SEQUENCE.test(request.sequence) || BigInt(request.sequence) % 2n !== 0n ||
      !request.modules || typeof request.modules !== "object" ||
      Object.keys(request.modules).length !== MODULES.length ||
      !MODULES.every(name => Object.hasOwn(request.modules, name) &&
          (request.modules[name] === null || (typeof request.modules[name] === "string" && HASH.test(request.modules[name])))))
    throw new Error("Invalid EduPixel update request.");
  return request;
}
export async function parseManifest(bytes, signature, trust, arch) {
  const key = await crypto.subtle.importKey("spki", trust, "Ed25519", false, ["verify"]);
  if (signature.byteLength !== 64 || !await crypto.subtle.verify("Ed25519", key, signature, bytes))
    throw new Error("Invalid release signature.");
  const lines = new TextDecoder("utf-8", {fatal:true}).decode(bytes).split("\n");
  if (lines.shift() !== "EDUPIXEL-MODULAR-2" || lines.shift() !== arch || lines.pop() !== "")
    throw new Error("Invalid release manifest.");
  const sequence = lines.shift();
  if (!SEQUENCE.test(sequence) || BigInt(sequence) % 2n !== 0n) throw new Error("Invalid release sequence.");
  const modules = MODULES.map(name => {
    const [module, hash, length, extra] = (lines.shift() || "").split(" ");
    const size = Number(length);
    if (module !== name || !HASH.test(hash) || extra !== undefined || !/^[1-9][0-9]*$/.test(length) ||
        !Number.isSafeInteger(size) || size > 2147483648) throw new Error("Invalid module inventory.");
    return {name, hash, size, inventory:[]};
  });
  const paths = new Set();
  for (const line of lines) {
    const [name, hash, size, path, extra] = line.split("\t");
    const module = modules.find(m => m.name === name);
    if (!module || !HASH.test(hash) || !/^(0|[1-9][0-9]*)$/.test(size) || !path ||
        extra !== undefined || paths.has(path.toLowerCase())) throw new Error("Invalid file inventory.");
    paths.add(path.toLowerCase());
    module.inventory.push(line + "\n");
  }
  for (const module of modules) {
    if (!module.inventory.length) throw new Error("Empty module inventory.");
    module.fingerprint = await digest(encoder.encode(module.inventory.sort().join("")));
  }
  return {sequence, modules};
}
export function plan(request, target) {
  return target.modules.map(module => ({...module, required:request.modules[module.name] !== module.fingerprint}));
}
