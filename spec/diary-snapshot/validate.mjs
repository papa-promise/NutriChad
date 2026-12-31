#!/usr/bin/env node
// allow: SIZE_OK — self-contained dependency-free parser + schema subset + semantic/totals validator for this standalone spec directory.
// Dependency-free validator for the NutriChad per-day diary snapshot spec.
// - validates the Draft 2020-12 JSON Schema subset used by nutrichad-diary-day.schema.json
// - enforces the semantic invariants documented in SPEC.md
// - checks canonical minified UTF-8 serialization and the 64 KiB budget
import { readFileSync } from "node:fs";
import { fileURLToPath, pathToFileURL } from "node:url";
import { dirname, join } from "node:path";

export const NUTRIENT_KEYS = [
  "kcal", "protein_g", "fat_g", "carbs_g", "alcohol_g", "fiber_g", "sugars_g", "salt_g",
  "sodium_mg", "saturated_fat_g", "polyols_g", "potassium_mg", "calcium_mg", "magnesium_mg",
  "iron_mg", "vitamin_d_ug", "vitamin_c_mg", "vitamin_b12_ug", "caffeine_mg"
];
export const MEAL_IDS = ["breakfast", "lunch", "dinner", "snack"];
export const MAX_UTF8_BYTES = 65536;
export const MAX_ESCAPED_UTF8_BYTES = 6 * MAX_UTF8_BYTES;
const FORMAT_ID = "nutrichad.diary-day";
const SCHEMA_VERSION = "1.0";
const DECIMAL_RE = /^(?:0|[1-9][0-9]*)(?:\.[0-9]{0,41}[1-9])?$/;
const DATE_RE = /^([0-9]{4})-([0-9]{2})-([0-9]{2})$/;
const TS_RE = /^([0-9]{4})-([0-9]{2})-([0-9]{2})T([0-9]{2}):([0-9]{2}):([0-9]{2})(?:\.([0-9]{1,9}))?(Z|([+-])([0-9]{2}):([0-9]{2}))$/;
const ZONE_RE = /^(?:[A-Za-z][A-Za-z0-9_+\-]*(?:\/[A-Za-z0-9_+\-]+)*|Z|[+-][0-9]{2}:[0-9]{2})$/;
const has = (o, k) => Object.prototype.hasOwnProperty.call(o, k);
const cpLen = s => [...s].length;

// ---------- strict JSON parser: duplicate keys and unpaired surrogates are rejected ----------
export function parseJsonStrict(text) {
  let i = 0;
  const fail = (code, msg) => { const e = new Error(msg); e.code = code; e.pos = i; throw e; };
  const ws = () => { while (i < text.length && " \t\r\n".includes(text[i])) i++; };
  const parseString = () => {
    if (text[i] !== '"') fail("parse_invalid", "expected string");
    i++;
    let out = "";
    while (i < text.length) {
      const ch = text[i++];
      if (ch === '"') return out;
      if (ch === "\\") {
        const e = text[i++];
        if (e === '"' || e === "\\" || e === "/") out += e;
        else if (e === "b") out += "\b";
        else if (e === "f") out += "\f";
        else if (e === "n") out += "\n";
        else if (e === "r") out += "\r";
        else if (e === "t") out += "\t";
        else if (e === "u") {
          const h = text.slice(i, i + 4);
          if (!/^[0-9A-Fa-f]{4}$/.test(h)) fail("parse_invalid", "bad unicode escape");
          i += 4;
          const cu = parseInt(h, 16);
          if (cu >= 0xD800 && cu <= 0xDBFF) {
            if (text.slice(i, i + 2) !== "\\u") fail("unpaired_surrogate", "high surrogate without pair");
            const h2 = text.slice(i + 2, i + 6);
            if (!/^[0-9A-Fa-f]{4}$/.test(h2)) fail("parse_invalid", "bad low surrogate");
            const lo = parseInt(h2, 16);
            if (lo < 0xDC00 || lo > 0xDFFF) fail("unpaired_surrogate", "high surrogate without low pair");
            i += 6;
            out += String.fromCharCode(cu, lo);
          } else if (cu >= 0xDC00 && cu <= 0xDFFF) {
            fail("unpaired_surrogate", "lone low surrogate");
          } else out += String.fromCharCode(cu);
        } else fail("parse_invalid", "bad escape");
      } else {
        if (ch.charCodeAt(0) < 0x20) fail("parse_invalid", "raw control character");
        out += ch;
      }
    }
    fail("parse_invalid", "unterminated string");
  };
  const parseValue = () => {
    ws();
    const ch = text[i];
    if (ch === "{") {
      i++; const obj = Object.create(null); const seen = new Set(); ws();
      if (text[i] === "}") { i++; return obj; }
      while (true) {
        ws(); const key = parseString();
        if (seen.has(key)) fail("duplicate_json_key", "duplicate object key: " + key);
        seen.add(key); ws();
        if (text[i++] !== ":") fail("parse_invalid", "expected ':'");
        obj[key] = parseValue(); ws();
        const c = text[i++];
        if (c === "}") return obj;
        if (c !== ",") fail("parse_invalid", "expected ',' or '}'");
      }
    }
    if (ch === "[") {
      i++; const arr = []; ws();
      if (text[i] === "]") { i++; return arr; }
      while (true) {
        arr.push(parseValue()); ws();
        const c = text[i++];
        if (c === "]") return arr;
        if (c !== ",") fail("parse_invalid", "expected ',' or ']'");
      }
    }
    if (ch === '"') return parseString();
    if (text.startsWith("true", i)) { i += 4; return true; }
    if (text.startsWith("false", i)) { i += 5; return false; }
    if (text.startsWith("null", i)) { i += 4; return null; }
    const m = /^-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?/.exec(text.slice(i));
    if (m) { i += m[0].length; const n = Number(m[0]); if (!Number.isFinite(n)) fail("parse_invalid", "bad number"); return n; }
    fail("parse_invalid", "unexpected token at " + i);
  };
  const v = parseValue(); ws();
  if (i !== text.length) fail("parse_invalid", "trailing content");
  return v;
}

// ---------- decimal arithmetic (nonnegative, exact; division uses scale 24 HALF_UP) ----------
export function parseDec(s) {
  if (typeof s !== "string" || !DECIMAL_RE.test(s)) throw new Error("bad decimal: " + s);
  const [a, b = ""] = s.split(".");
  return { int: BigInt(a + b), scale: b.length };
}
export function decStr(d) {
  let { int, scale } = d;
  let s = int.toString();
  if (scale === 0) return s;
  if (s.length <= scale) s = "0".repeat(scale - s.length + 1) + s;
  let out = s.slice(0, s.length - scale) + "." + s.slice(s.length - scale);
  out = out.replace(/\.?0+$/, "");
  return out === "" ? "0" : out;
}
export function decAdd(a, b) {
  const scale = Math.max(a.scale, b.scale);
  const ai = a.int * 10n ** BigInt(scale - a.scale);
  const bi = b.int * 10n ** BigInt(scale - b.scale);
  return { int: ai + bi, scale };
}
export function decMul(a, b) { return { int: a.int * b.int, scale: a.scale + b.scale }; }
export function decDivHalfUp24(a, b) {
  if (b.int === 0n) throw new Error("division by zero");
  const shift = b.scale + 24 - a.scale;
  let num = a.int, den = b.int;
  if (shift >= 0) num *= 10n ** BigInt(shift); else den *= 10n ** BigInt(-shift);
  let q = num / den, r = num % den;
  if (r * 2n >= den) q += 1n;
  return { int: q, scale: 24 };
}
export function decCmp(a, b) {
  const scale = Math.max(a.scale, b.scale);
  const ai = a.int * 10n ** BigInt(scale - a.scale);
  const bi = b.int * 10n ** BigInt(scale - b.scale);
  return ai < bi ? -1 : ai > bi ? 1 : 0;
}

// ---------- calendar + timestamp helpers ----------
export function validDate(s) {
  const m = DATE_RE.exec(s); if (!m) return false;
  const y = +m[1], mo = +m[2], d = +m[3];
  if (y < 1 || mo < 1 || mo > 12 || d < 1) return false;
  const leap = (y % 4 === 0 && y % 100 !== 0) || y % 400 === 0;
  const dim = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31][mo - 1];
  return d <= dim;
}
export function canonicalTimestamp(s) {
  const m = TS_RE.exec(s); if (!m || !validDate(s.slice(0, 10))) return null;
  const h = +m[4], mi = +m[5], sec = +m[6];
  if (h > 23 || mi > 59 || sec > 59) return null;
  let off = "Z";
  if (m[8] !== "Z") {
    const oh = +m[10], om = +m[11];
    if (oh > 18 || om > 59) return null;
    if (oh !== 0 || om !== 0) off = m[9] + m[10] + ":" + m[11];
  }
  const frac = m[7] ? "." + m[7].replace(/0+$/, "") : "";
  if (frac === ".") return null;
  return m[1] + "-" + m[2] + "-" + m[3] + "T" + m[4] + ":" + m[5] + ":" + m[6] + frac + off;
}
export function validZone(z) {
  if (!ZONE_RE.test(z)) return false;
  const off = /^([+-])([0-9]{2}):([0-9]{2})$/.exec(z);
  if (off) return +off[2] <= 18 && +off[3] <= 59;
  if (z === "Z") return true;
  try { new Intl.DateTimeFormat("en-US", { timeZone: z }).format(0); return true; } catch { return false; }
}

// ---------- canonical serialization ----------
export function escapeCanonical(s) {
  let out = "";
  for (const ch of s) {
    const cp = ch.codePointAt(0);
    if (ch === '"') out += '\\"';
    else if (ch === "\\") out += "\\\\";
    else if (ch === "\b") out += "\\b";
    else if (ch === "\t") out += "\\t";
    else if (ch === "\n") out += "\\n";
    else if (ch === "\f") out += "\\f";
    else if (ch === "\r") out += "\\r";
    else if (cp < 0x20) out += "\\u" + cp.toString(16).padStart(4, "0");
    else if (cp === 0x2028) out += "\\u2028";
    else if (cp === 0x2029) out += "\\u2029";
    else out += ch;
  }
  return '"' + out + '"';
}
function canonicalExtension(v) {
  if (v === null) return "null";
  if (typeof v === "string") return escapeCanonical(v);
  if (typeof v === "boolean") return v ? "true" : "false";
  if (Array.isArray(v)) return "[" + v.map(canonicalExtension).join(",") + "]";
  if (v && typeof v === "object") {
    const keys = Object.keys(v).sort();
    return "{" + keys.map(k => escapeCanonical(k) + ":" + canonicalExtension(v[k])).join(",") + "}";
  }
  return JSON.stringify(v);
}
function canonicalNutrients(map) {
  const out = {};
  for (const k of NUTRIENT_KEYS) if (has(map, k)) out[k] = map[k];
  return out;
}
function canonicalPartial(arr) {
  if (!arr || arr.length === 0) return undefined;
  const set = new Set(arr);
  return NUTRIENT_KEYS.filter(k => set.has(k));
}
function canonicalPortion(p) { return { amount: p.amount, unit: p.unit }; }
function canonicalEntry(e) {
  const q = canonicalPortion(e.quantity), r = canonicalPortion(e.reference);
  const out = { id: e.id, name: e.name, meal: e.meal, order: e.order };
  if (e.kind === "compacted") out.kind = "compacted";
  if (has(e, "moved_from")) out.moved_from = e.moved_from;
  out.quantity = q; out.reference = r; out.conversion_factor = e.conversion_factor;
  if (has(e, "base_quantity")) {
    const derived = decMul(parseDec(q.amount), parseDec(e.conversion_factor));
    if (decCmp(derived, parseDec(e.base_quantity)) !== 0) out.base_quantity = e.base_quantity;
  }
  out.logged_at = canonicalTimestamp(e.logged_at) ?? e.logged_at;
  out.consumed_at = canonicalTimestamp(e.consumed_at) ?? e.consumed_at;
  out.zone = e.zone;
  out.reference_nutrients = canonicalNutrients(e.reference_nutrients);
  const p = canonicalPartial(e.partial);
  if (p) out.partial = p;
  if (e.nutrient_overrides && Object.keys(e.nutrient_overrides).length > 0) out.nutrient_overrides = canonicalNutrients(e.nutrient_overrides);
  return out;
}
function canonicalGroup(g) {
  const out = { nutrients: canonicalNutrients(g.nutrients) };
  const p = canonicalPartial(g.partial);
  if (p) out.partial = p;
  return out;
}
export function canonicalSnapshot(d) {
  const out = {};
  if (has(d, "format")) out.format = d.format;
  if (has(d, "schema_version")) out.schema_version = d.schema_version;
  if (has(d, "mirror")) out.mirror = { provider: d.mirror.provider, account_id: d.mirror.account_id, field_code: d.mirror.field_code };
  if (has(d, "date")) out.date = d.date;
  if (has(d, "revision")) out.revision = d.revision;
  if (has(d, "parent_revision")) out.parent_revision = d.parent_revision;
  if (Array.isArray(d.meals)) out.meals = d.meals.map(m => ({ id: m.id, type: m.type, name: m.name, order: m.order }));
  if (Array.isArray(d.entries)) out.entries = [...d.entries].sort((a, b) => (a.order ?? 0) - (b.order ?? 0)).map(canonicalEntry);
  if (Array.isArray(d.tombstones)) {
    out.tombstones = [...d.tombstones].sort((a, b) => (a.id < b.id ? -1 : a.id > b.id ? 1 : 0)).map(t => {
      const o = { id: t.id, reason: t.reason };
      if (has(t, "moved_to")) o.moved_to = t.moved_to;
      return o;
    });
  }
  if (d.totals) {
    const meals = {};
    for (const id of ["breakfast", "lunch", "dinner", "snack", "unassigned"]) {
      if (d.totals.meals && has(d.totals.meals, id)) meals[id] = canonicalGroup(d.totals.meals[id]);
    }
    out.totals = { day: canonicalGroup(d.totals.day), meals };
  }
  if (d.extensions && Object.keys(d.extensions).length > 0) {
    const keys = Object.keys(d.extensions).sort();
    out.extensions = Object.fromEntries(keys.map(k => [k, d.extensions[k]]));
  }
  return out;
}
export function canonicalStringifySnapshot(d) {
  const flat = canonicalSnapshot(d);
  const walk = (v, inExt) => {
    if (v === null) return "null";
    if (typeof v === "string") return escapeCanonical(v);
    if (typeof v === "boolean") return v ? "true" : "false";
    if (typeof v === "number") return JSON.stringify(v);
    if (Array.isArray(v)) return "[" + v.map(x => walk(x, inExt)).join(",") + "]";
    if (inExt) return canonicalExtension(v);
    return "{" + Object.keys(v).map(k => escapeCanonical(k) + ":" + walk(v[k], k === "extensions")).join(",") + "}";
  };
  return walk(flat, false);
}

// ---------- totals derivation ----------
function stateOfNutrient(map, key) {
  if (!has(map, key)) return { state: "omitted" };
  const v = map[key];
  if (v === null) return { state: "unknown" };
  if (v === "n/a") return { state: "na" };
  return { state: "known", value: parseDec(v) };
}
export function consumedValues(entry) {
  const A = parseDec(entry.reference.amount);
  const B = has(entry, "base_quantity") ? parseDec(entry.base_quantity) : decMul(parseDec(entry.quantity.amount), parseDec(entry.conversion_factor));
  const partial = new Set(entry.partial ?? []);
  const out = {};
  for (const key of NUTRIENT_KEYS) {
    if (entry.nutrient_overrides && has(entry.nutrient_overrides, key)) {
      out[key] = { state: "known", value: parseDec(entry.nutrient_overrides[key]), partial: partial.has(key) };
      continue;
    }
    const st = stateOfNutrient(entry.reference_nutrients, key);
    if (st.state === "known") {
      const scaled = decDivHalfUp24(decMul(st.value, B), A);
      out[key] = { state: "known", value: scaled, partial: partial.has(key) };
    } else {
      out[key] = { ...st, partial: false };
    }
  }
  return out;
}
export function deriveGroup(entries) {
  const per = entries.map(consumedValues);
  const nutrients = {};
  const partial = [];
  for (const key of NUTRIENT_KEYS) {
    const vals = per.map(p => p[key]);
    const known = vals.filter(v => v.state === "known");
    if (known.length > 0) {
      let sum = { int: 0n, scale: 0 };
      for (const v of known) sum = decAdd(sum, v.value);
      nutrients[key] = decStr(sum);
      if (vals.some(v => v.state === "unknown" || v.state === "omitted" || v.partial)) partial.push(key);
    } else if (vals.some(v => v.state === "unknown")) {
      nutrients[key] = null;
    } else if (vals.some(v => v.state === "na")) {
      nutrients[key] = "n/a";
    }
  }
  return partial.length ? { nutrients, partial } : { nutrients };
}
export function deriveTotals(entries) {
  const day = deriveGroup(entries);
  const meals = {};
  for (const id of [...MEAL_IDS, "unassigned"]) {
    meals[id] = deriveGroup(entries.filter(e => (id === "unassigned" ? e.meal === null : e.meal === id)));
  }
  return { day, meals };
}

// ---------- Draft 2020-12 subset validator ----------
function typeOk(v, t) {
  if (t === "null") return v === null;
  if (t === "string") return typeof v === "string";
  if (t === "boolean") return typeof v === "boolean";
  if (t === "array") return Array.isArray(v);
  if (t === "object") return v !== null && typeof v === "object" && !Array.isArray(v);
  if (t === "integer") return typeof v === "number" && Number.isInteger(v);
  if (t === "number") return typeof v === "number" && Number.isFinite(v);
  return false;
}
function deepEq(a, b) {
  if (a === b) return true;
  if (typeof a !== typeof b || a === null || b === null) return false;
  if (Array.isArray(a)) return Array.isArray(b) && a.length === b.length && a.every((x, i) => deepEq(x, b[i]));
  if (typeof a === "object") {
    const ka = Object.keys(a), kb = Object.keys(b);
    return ka.length === kb.length && ka.every(k => has(b, k) && deepEq(a[k], b[k]));
  }
  return false;
}
function resolveRef(root, ref) {
  if (!ref.startsWith("#/")) throw new Error("unsupported $ref " + ref);
  return ref.slice(2).split("/").reduce((o, k) => o[k.replace(/~1/g, "/").replace(/~0/g, "~")], root);
}
export function validateSchema(value, schema, root = schema, p = "$") {
  const errs = [];
  const add = (code, msg, path = p) => errs.push({ code, msg, path });
  if (schema.$ref) return validateSchema(value, resolveRef(root, schema.$ref), root, p);
  if (has(schema, "type")) {
    const types = Array.isArray(schema.type) ? schema.type : [schema.type];
    if (!types.some(t => typeOk(value, t))) { add("schema_type", "expected " + types.join("|"), p); return errs; }
  }
  if (has(schema, "const") && !deepEq(value, schema.const)) add("schema_const", "expected const " + JSON.stringify(schema.const), p);
  if (has(schema, "enum") && !schema.enum.some(e => deepEq(value, e))) add("schema_enum", "not in enum", p);
  if (typeof value === "string") {
    if (schema.minLength !== undefined && cpLen(value) < schema.minLength) add("schema_minLength", "too short", p);
    if (schema.maxLength !== undefined && cpLen(value) > schema.maxLength) add("schema_maxLength", "too long", p);
    if (schema.pattern && !new RegExp(schema.pattern).test(value)) add("schema_pattern", "pattern mismatch", p);
  }
  if (typeof value === "number") {
    if (schema.minimum !== undefined && value < schema.minimum) add("schema_minimum", "below minimum", p);
    if (schema.maximum !== undefined && value > schema.maximum) add("schema_maximum", "above maximum", p);
  }
  if (Array.isArray(value)) {
    if (schema.minItems !== undefined && value.length < schema.minItems) add("schema_minItems", "too few items", p);
    if (schema.maxItems !== undefined && value.length > schema.maxItems) add("schema_maxItems", "too many items", p);
    if (schema.uniqueItems && value.some((x, i) => value.slice(0, i).some(y => deepEq(x, y)))) add("schema_uniqueItems", "duplicate array item", p);
    if (schema.items) value.forEach((x, i) => errs.push(...validateSchema(x, schema.items, root, p + "[" + i + "]")));
  }
  if (value && typeof value === "object" && !Array.isArray(value)) {
    const props = schema.properties || {};
    for (const req of schema.required || []) if (!has(value, req)) add("schema_required", "missing " + req, p + "." + req);
    for (const k of Object.keys(value)) {
      if (has(props, k)) errs.push(...validateSchema(value[k], props[k], root, p + "." + k));
      else if (schema.additionalProperties === false) add("schema_additionalProperties", "unexpected property " + k, p + "." + k);
      else if (schema.additionalProperties && typeof schema.additionalProperties === "object") errs.push(...validateSchema(value[k], schema.additionalProperties, root, p + "." + k));
      if (schema.propertyNames) {
        const pn = validateSchema(k, schema.propertyNames, root, p + "." + k);
        if (pn.length) errs.push(...pn.map(e => ({ ...e, msg: "property name: " + e.msg })));
      }
    }
  }
  if (schema.allOf) for (const s of schema.allOf) errs.push(...validateSchema(value, s, root, p));
  if (schema.anyOf) {
    const ok = schema.anyOf.some(s => validateSchema(value, s, root, p).length === 0);
    if (!ok) add("schema_anyOf", "no anyOf branch matched", p);
  }
  if (schema.oneOf) {
    const n = schema.oneOf.filter(s => validateSchema(value, s, root, p).length === 0).length;
    if (n !== 1) add("schema_oneOf", "expected exactly one branch", p);
  }
  if (schema.not && validateSchema(value, schema.not, root, p).length === 0) add("schema_not", "matched forbidden schema", p);
  if (schema.if) {
    const cond = validateSchema(value, schema.if, root, p).length === 0;
    if (cond && schema.then) errs.push(...validateSchema(value, schema.then, root, p));
    if (!cond && schema.else) errs.push(...validateSchema(value, schema.else, root, p));
  }
  return errs;
}

// ---------- version + semantic validation ----------
export function checkVersion(doc) {
  const errs = [];
  if (!doc || typeof doc !== "object" || Array.isArray(doc)) return errs;
  if (doc.format !== FORMAT_ID) errs.push({ code: "unsupported_format", msg: "format must be " + FORMAT_ID, path: "$.format" });
  if (typeof doc.schema_version !== "string") errs.push({ code: "malformed_version", msg: "schema_version must be a string major.minor", path: "$.schema_version" });
  else {
    const m = /^([0-9]+)\.([0-9]+)$/.exec(doc.schema_version);
    if (!m) errs.push({ code: "malformed_version", msg: "schema_version must be major.minor", path: "$.schema_version" });
    else if (+m[1] > 1 || (+m[1] === 1 && +m[2] > 0)) errs.push({ code: "unsupported_newer_schema", msg: "unsupported newer schema_version " + doc.schema_version, path: "$.schema_version" });
    else if (+m[1] < 1) errs.push({ code: "unsupported_older_schema", msg: "unsupported older schema_version " + doc.schema_version, path: "$.schema_version" });
    else if (doc.schema_version !== SCHEMA_VERSION) errs.push({ code: "unsupported_schema_version", msg: "unsupported schema_version", path: "$.schema_version" });
  }
  return errs;
}
export function semanticErrors(doc) {
  const errs = [];
  const add = (code, msg, path = "$") => errs.push({ code, msg, path });
  if (!doc || typeof doc !== "object" || Array.isArray(doc)) return errs;
  // Extensions are opaque but explicit secret-bearing keys violate the format.
  // This is a narrow structural guard, not a detector of arbitrary embedded secrets.
  const forbidden = new Set(["apikey", "accesstoken", "refreshtoken", "password", "authorization", "clientsecret", "privatekey", "devicepath", "providerpayload"]);
  const inspectExtensions = (v, path) => {
    if (Array.isArray(v)) v.forEach((item, i) => inspectExtensions(item, path + "[" + i + "]"));
    else if (v && typeof v === "object") for (const [k, item] of Object.entries(v)) {
      const next = path + "." + k;
      if (forbidden.has(k.toLowerCase().replace(/[^a-z0-9]/g, ""))) add("forbidden_extension_key", "extension contains a reserved secret or provider field", next);
      inspectExtensions(item, next);
    }
  };
  if (doc.extensions) inspectExtensions(doc.extensions, "$.extensions");
  if (!validDate(doc.date)) add("date_invalid", "not a real YYYY-MM-DD date", "$.date");
  if (typeof doc.parent_revision === "string" && doc.parent_revision === doc.revision) add("revision_parent_cycle", "parent_revision equals revision", "$.parent_revision");

  if (Array.isArray(doc.meals)) {
    if (doc.meals.length !== 4) add("meal_definition_invalid", "meals must contain exactly four definitions", "$.meals");
    else doc.meals.forEach((m, i) => {
      if (m.id !== MEAL_IDS[i] || m.type !== MEAL_IDS[i] || m.order !== i) add("meal_definition_invalid", "meal definitions must be breakfast,lunch,dinner,snack in order 0..3", "$.meals[" + i + "]");
      if (typeof m.name === "string" && cpLen(m.name) > 60) add("meal_name_too_long", "meal name exceeds 60 code points", "$.meals[" + i + "].name");
    });
  }

  const ids = new Set();
  const entries = Array.isArray(doc.entries) ? doc.entries : [];
  entries.forEach((e, i) => {
    if (ids.has(e.id)) add("duplicate_entry_id", "duplicate entry id " + e.id, "$.entries[" + i + "].id");
    ids.add(e.id);
  });
  const tombIds = new Set();
  const tombstones = Array.isArray(doc.tombstones) ? doc.tombstones : [];
  tombstones.forEach((t, i) => {
    if (tombIds.has(t.id)) add("duplicate_tombstone_id", "duplicate tombstone id " + t.id, "$.tombstones[" + i + "].id");
    if (ids.has(t.id)) add("entry_tombstone_id_overlap", "id is both active and tombstoned: " + t.id, "$.tombstones[" + i + "].id");
    tombIds.add(t.id);
    if (t.reason === "moved") {
      if (!validDate(t.moved_to)) add("moved_to_invalid", "moved_to is not a valid date", "$.tombstones[" + i + "].moved_to");
      else if (t.moved_to === doc.date) add("moved_to_same_date", "move destination equals snapshot date", "$.tombstones[" + i + "].moved_to");
    }
  });
  const orders = entries.map(e => e.order);
  const sortedOrders = [...orders].sort((a, b) => a - b);
  if (!sortedOrders.every((v, i) => v === i)) add("order_not_dense", "entry order values must be dense 0..N-1", "$.entries");
  if (!orders.every((v, i) => i === 0 || orders[i - 1] < v)) add("entries_not_sorted", "entries must be sorted by ascending order", "$.entries");
  const tids = tombstones.map(t => t.id);
  if (!tids.every((v, i) => i === 0 || tids[i - 1] < v)) add("tombstones_not_sorted", "tombstones must be sorted by id", "$.tombstones");

  entries.forEach((e, i) => {
    const p = "$.entries[" + i + "]";
    const qAmt = parseDec(e.quantity.amount), refAmt = parseDec(e.reference.amount), factor = parseDec(e.conversion_factor);
    if (qAmt.int === 0n) add("nonpositive_amount", "quantity.amount must be > 0", p + ".quantity.amount");
    if (refAmt.int === 0n) add("nonpositive_amount", "reference.amount must be > 0", p + ".reference.amount");
    if (factor.int === 0n) add("nonpositive_amount", "conversion_factor must be > 0", p + ".conversion_factor");
    const limit = parseDec("100000000");
    if (decCmp(qAmt, limit) >= 0) add("value_out_of_range", "quantity.amount must be < 100000000", p + ".quantity.amount");
    if (decCmp(refAmt, limit) >= 0) add("value_out_of_range", "reference.amount must be < 100000000", p + ".reference.amount");
    if (decCmp(factor, limit) >= 0) add("value_out_of_range", "conversion_factor must be < 100000000", p + ".conversion_factor");
    if (e.quantity.unit === e.reference.unit && e.conversion_factor !== "1") add("same_unit_factor_not_one", "same unit requires conversion_factor 1", p + ".conversion_factor");
    if (has(e, "base_quantity")) {
      const bq = parseDec(e.base_quantity);
      if (bq.int === 0n) add("nonpositive_amount", "base_quantity must be > 0", p + ".base_quantity");
      const derived = decMul(qAmt, factor);
      if (decCmp(bq, derived) === 0) add("base_quantity_redundant", "base_quantity duplicates quantity.amount * conversion_factor", p + ".base_quantity");
    }
    for (const [key, v] of Object.entries(e.reference_nutrients || {})) {
      if (typeof v === "string" && v !== "n/a") {
        if (e.kind === "compacted" ? v.split(".")[0].length > 50 : decCmp(parseDec(v), limit) >= 0) add("value_out_of_range", "reference_nutrients." + key + " exceeds the source storage range", p + ".reference_nutrients." + key);
      }
    }
    for (const [key, v] of Object.entries(e.nutrient_overrides || {})) {
      if (decCmp(parseDec(v), limit) >= 0) add("value_out_of_range", "nutrient_overrides." + key + " must be < 100000000", p + ".nutrient_overrides." + key);
    }
    for (const key of e.partial ?? []) {
      if (!has(e.reference_nutrients, key) || typeof e.reference_nutrients[key] !== "string" || e.reference_nutrients[key] === "n/a")
        add("partial_without_known_value", "partial " + key + " has no known reference value", p + ".partial");
    }
    const logged = canonicalTimestamp(e.logged_at);
    const consumed = canonicalTimestamp(e.consumed_at);
    if (!logged) add("timestamp_invalid", "invalid logged_at", p + ".logged_at");
    else if (logged !== e.logged_at) add("timestamp_noncanonical", "logged_at is not canonical", p + ".logged_at");
    if (!consumed) add("timestamp_invalid", "invalid consumed_at", p + ".consumed_at");
    else if (consumed !== e.consumed_at) add("timestamp_noncanonical", "consumed_at is not canonical", p + ".consumed_at");
    if (!validZone(e.zone)) add("zone_invalid", "invalid IANA/offset zone", p + ".zone");
    if (has(e, "moved_from")) {
      if (!validDate(e.moved_from)) add("moved_from_invalid", "invalid moved_from date", p + ".moved_from");
      else if (e.moved_from === doc.date) add("moved_from_same_date", "moved_from equals snapshot date", p + ".moved_from");
    }
  });

  try {
    const derived = deriveTotals(entries);
    const normGroup = g => {
      const o = { nutrients: canonicalNutrients(g.nutrients) };
      const p = canonicalPartial(g.partial);
      if (p) o.partial = p;
      return JSON.stringify(o);
    };
    if (doc.totals) {
      if (normGroup(doc.totals.day || {}) !== normGroup(derived.day)) add("totals_mismatch", "totals.day does not match derived totals", "$.totals.day");
      for (const id of [...MEAL_IDS, "unassigned"]) {
        const stored = doc.totals.meals?.[id] || {};
        if (normGroup(stored) !== normGroup(derived.meals[id])) add("totals_mismatch", "totals.meals." + id + " does not match derived totals", "$.totals.meals." + id);
      }
      const groups = [["$.totals.day", doc.totals.day], ...[...MEAL_IDS, "unassigned"].map(id => ["$.totals.meals." + id, doc.totals.meals?.[id]])];
      for (const [path, group] of groups) {
        for (const key of group?.partial ?? []) {
          if (!has(group.nutrients || {}, key) || typeof group.nutrients[key] !== "string" || group.nutrients[key] === "n/a")
            add("partial_without_known_value", "total partial " + key + " has no known value", path + ".partial");
        }
      }
    }
  } catch (e) {
    add("totals_mismatch", "totals derivation failed: " + e.message, "$.totals");
  }

  const canonical = canonicalStringifySnapshot(doc);
  if (canonical !== doc.__raw) add("non_canonical_serialization", "bytes are not the canonical minified serialization", "$");
  const bytes = Buffer.byteLength(doc.__raw ?? canonical, "utf8");
  if (bytes > MAX_UTF8_BYTES) add("payload_too_large", "snapshot is " + bytes + " UTF-8 bytes; limit " + MAX_UTF8_BYTES, "$");
  const escaped = Buffer.byteLength(JSON.stringify(doc.__raw ?? canonical), "utf8");
  if (escaped > MAX_ESCAPED_UTF8_BYTES) add("payload_escaped_too_large", "escaped request value is " + escaped + " UTF-8 bytes; limit " + MAX_ESCAPED_UTF8_BYTES, "$");
  return errs;
}

// ---------- public validation ----------
let cachedSchema;
function schema() {
  if (!cachedSchema) cachedSchema = JSON.parse(readFileSync(join(dirname(fileURLToPath(import.meta.url)), "nutrichad-diary-day.schema.json"), "utf8"));
  return cachedSchema;
}
export function validateText(text, { requireCanonical = true } = {}) {
  const errors = [];
  if (text.charCodeAt(0) === 0xFEFF) errors.push({ code: "parse_invalid", msg: "UTF-8 BOM is not allowed", path: "$" });
  let doc;
  try { doc = parseJsonStrict(text); } catch (e) { errors.push({ code: e.code || "parse_invalid", msg: e.message, path: "$" }); return { ok: false, errors, bytes: Buffer.byteLength(text, "utf8") }; }
  const versionErrs = checkVersion(doc);
  if (versionErrs.length) return { ok: false, errors: versionErrs.concat(errors), bytes: Buffer.byteLength(text, "utf8") };
  const schemaErrs = validateSchema(doc, schema());
  if (schemaErrs.length) return { ok: false, errors: schemaErrs.concat(errors), bytes: Buffer.byteLength(text, "utf8") };
  Object.defineProperty(doc, "__raw", { value: text, enumerable: false });
  const sem = semanticErrors(doc);
  errors.push(...sem);
  if (!requireCanonical) errors.splice(0, errors.length, ...errors.filter(e => e.code !== "non_canonical_serialization"));
  return { ok: errors.length === 0, errors, bytes: Buffer.byteLength(text, "utf8"), doc };
}
export function validateBytes(buffer) {
  try {
    const text = new TextDecoder("utf-8", { fatal: true, ignoreBOM: true }).decode(buffer);
    return validateText(text);
  } catch (e) {
    return { ok: false, errors: [{ code: "invalid_utf8", msg: "not valid UTF-8", path: "$" }], bytes: buffer.length };
  }
}

// ---------- conflict detection (same-date three-way diff) ----------
export function conflictDetection(base, local, remote) {
  const stateMap = doc => {
    const m = new Map();
    for (const e of doc.entries || []) {
      const { order, ...rest } = e;
      m.set(e.id, { kind: "active", content: JSON.stringify(canonicalEntry({ ...rest, order: 0 })) });
    }
    for (const t of doc.tombstones || []) {
      m.set(t.id, { kind: "tombstone", reason: t.reason, moved_to: t.moved_to, content: JSON.stringify({ id: t.id, reason: t.reason, ...(has(t, "moved_to") ? { moved_to: t.moved_to } : {}) }) });
    }
    return m;
  };
  const b = stateMap(base), l = stateMap(local), r = stateMap(remote);
  const ids = [...new Set([...b.keys(), ...l.keys(), ...r.keys()])].sort();
  const conflicts = [];
  const eq = (x, y) => !x || !y ? !x && !y : x.kind === y.kind && x.content === y.content;
  if (![local, remote].every(d => d.date === base.date && deepEq(d.mirror, base.mirror))) return [{ id: "$snapshot", code: "scope_conflict" }];
  const group = [base, local, remote];
  for (let i = 0; i < group.length; i++) for (let j = i + 1; j < group.length; j++) {
    if (group[i].revision === group[j].revision && canonicalStringifySnapshot(group[i]) !== canonicalStringifySnapshot(group[j])) return [{ id: "$snapshot", code: "revision_content_mismatch" }];
  }
  const diverges = (before, left, right) => !deepEq(left,before) && !deepEq(right,before) && !deepEq(left,right);
  for (const id of MEAL_IDS) {
    const name = doc => doc.meals.find(m => m.id === id)?.name;
    if (diverges(name(base), name(local), name(remote))) conflicts.push({ id: "meal:" + id, code: "meal_name_conflict" });
  }
  // Only compare relative order of surviving common IDs, not their dense indices.
  const common = new Set(base.entries.filter(e => l.get(e.id)?.kind === "active" && r.get(e.id)?.kind === "active").map(e => e.id));
  const order = doc => doc.entries.filter(e => common.has(e.id)).map(e => e.id);
  if (diverges(order(base), order(local), order(remote))) conflicts.push({ id: "$order", code: "entry_order_conflict" });
  const namespaces = [...new Set(group.flatMap(d => Object.keys(d.extensions ?? {})))].sort();
  for (const key of namespaces) {
    if (diverges(base.extensions?.[key], local.extensions?.[key], remote.extensions?.[key])) conflicts.push({ id: "extension:" + key, code: "extension_conflict" });
  }
  for (const id of ids) {
    const bs = b.get(id), ls = l.get(id), rs = r.get(id);
    if (bs && (!ls || !rs)) { conflicts.push({ id, code: "missing_deletion_marker" }); continue; }
    const localChanged = !eq(ls, bs), remoteChanged = !eq(rs, bs);
    if (!localChanged || !remoteChanged) continue;
    if (eq(ls, rs)) continue;
    let code = "conflict";
    if (ls?.kind === "active" && rs?.kind === "active") code = "entry_conflict";
    else if ((ls?.kind === "tombstone" && ls.reason === "deleted" && rs?.kind === "active") ||
             (rs?.kind === "tombstone" && rs.reason === "deleted" && ls?.kind === "active")) code = "delete_edit_conflict";
    else if (ls?.kind === "tombstone" && rs?.kind === "tombstone" && ls.reason === "moved" && rs.reason === "moved") code = "move_conflict";
    else if ((ls?.kind === "tombstone" && ls.reason === "moved" && rs?.kind === "active") ||
             (rs?.kind === "tombstone" && rs.reason === "moved" && ls?.kind === "active")) code = "move_edit_conflict";
    conflicts.push({ id, code });
  }
  return conflicts;
}

// ---------- CLI ----------
function main() {
  const here = dirname(fileURLToPath(import.meta.url));
  const fixtureDir = join(here, "fixtures");
  const manifest = JSON.parse(readFileSync(join(fixtureDir, "manifest.json"), "utf8"));
  let failed = 0, passed = 0;
  const report = [];
  const runValid = (rel) => {
    const res = validateBytes(readFileSync(join(here, rel)));
    if (res.ok) { passed++; report.push("PASS valid   " + rel); }
    else { failed++; report.push("FAIL valid   " + rel + ": " + res.errors.map(e => e.code + "@" + e.path).join("; ")); }
    return res;
  };
  for (const item of manifest.valid) runValid(item.path);
  for (const item of manifest.invalid) {
    const res = validateBytes(readFileSync(join(here, item.path)));
    const codes = res.errors.map(e => e.code);
    if (!res.ok && codes.includes(item.code)) { passed++; report.push("PASS invalid " + item.path + " -> " + item.code); }
    else { failed++; report.push("FAIL invalid " + item.path + ": wanted " + item.code + ", got " + (res.ok ? "VALID" : codes.join(","))); }
  }
  for (const item of manifest.conflicts) {
    try {
      const load = rel => {
        const res = validateBytes(readFileSync(join(here, rel)));
        if (!res.ok) throw new Error(rel + ": " + res.errors.map(e => e.code).join(","));
        return res.doc;
      };
      const got = conflictDetection(load(item.base), load(item.local), load(item.remote));
      const want = item.expected;
      const same = got.length === want.length && got.every((g, i) => g.id === want[i].id && g.code === want[i].code);
      if (same) { passed++; report.push("PASS conflict " + item.name + " -> " + got.map(c => c.code + ":" + c.id).join(",")); }
      else { failed++; report.push("FAIL conflict " + item.name + ": wanted " + JSON.stringify(want) + ", got " + JSON.stringify(got)); }
    } catch (e) { failed++; report.push("FAIL conflict " + item.name + ": " + e.message); }
  }
  console.log(report.join("\n"));
  console.log("\n" + passed + " passed, " + failed + " failed");
  if (failed) process.exitCode = 1;
}
if (import.meta.url === pathToFileURL(process.argv[1] || "").href) main();
