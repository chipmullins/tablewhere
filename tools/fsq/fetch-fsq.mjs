#!/usr/bin/env node
// Step 1 of the match-rate test: Foursquare OS Places food and drink places
// in an area, from the dataset on Hugging Face (Apache 2.0).
//
//   HF_TOKEN=hf_... node tools/fsq/fetch-fsq.mjs
//
// The dataset is gated: sign in at huggingface.co, accept the terms on
// huggingface.co/datasets/foursquare/fsq-os-places, and make a "Read" token
// (Settings > Access Tokens). DuckDB reads only the columns and row groups it
// needs, but it still pulls a few GB the first time; expect several minutes.
//
// Options: --area lexington (default) | --bbox south,west,north,east
//          --release dt=2026-01-12 (default: the newest)
//          --source DIR (read DIR/places/... and DIR/categories/... instead; for testing)
// Writes tools/fsq/data/<area>-fsq.json.
import { writeFileSync, mkdirSync } from "node:fs";
import { DuckDBInstance } from "@duckdb/node-api";
import { areaFromArgs, arg, dataPath } from "./areas.mjs";

const DATASET = "foursquare/fsq-os-places";
const area = areaFromArgs();
const token = process.env.HF_TOKEN;
let source = arg("--source", null);

if (!source) {
  if (!token) {
    console.error("Set HF_TOKEN first (see the top of this file), e.g.\n  HF_TOKEN=hf_xxx node tools/fsq/fetch-fsq.mjs");
    process.exit(1);
  }
  let release = arg("--release", null);
  if (!release) {
    const res = await fetch(`https://huggingface.co/api/datasets/${DATASET}/tree/main/release`,
      { headers: { Authorization: `Bearer ${token}` } });
    if (res.status === 401 || res.status === 403) {
      console.error("Hugging Face refused the token. Accept the dataset's terms on its page, and use a Read token.");
      process.exit(1);
    }
    if (!res.ok) throw new Error(`Couldn't list releases: ${res.status} ${await res.text()}`);
    const dirs = (await res.json()).filter((e) => e.type === "directory").map((e) => e.path.split("/").pop());
    release = dirs.filter((d) => /^dt=\d{4}-\d{2}-\d{2}$/.test(d)).sort().pop();
    if (!release) throw new Error("No releases found on Hugging Face. Pass --release dt=YYYY-MM-DD.");
  }
  source = `hf://datasets/${DATASET}/release/${release}`;
  console.log(`Release: ${release}`);
}

const db = await (await DuckDBInstance.create(":memory:")).connect();
const run = async (sql) => (await db.runAndReadAll(sql)).getRowObjectsJson();
const quote = (s) => `'${String(s).replace(/'/g, "''")}'`;

if (source.startsWith("hf://")) {
  await run("INSTALL httpfs; LOAD httpfs;");
  await run(`CREATE TEMPORARY SECRET hf (TYPE huggingface, TOKEN ${quote(token)});`);
}

// Food and drink categories, with their full paths ("Dining and Drinking > Restaurant > …").
console.log("Reading categories…");
await run(`
  CREATE TABLE cats AS
  SELECT category_id, category_label
  FROM read_parquet(${quote(`${source}/categories/parquet/*.parquet`)})
  WHERE level1_category_name = 'Dining and Drinking'`);
const [{ n: catCount }] = await run("SELECT count(*)::INTEGER AS n FROM cats");
if (!catCount) throw new Error("No 'Dining and Drinking' categories found; the schema may have changed.");

const where = area.country
  ? `country = ${quote(area.country)}`
  : `latitude BETWEEN ${Number(area.bbox.south)} AND ${Number(area.bbox.north)}
     AND longitude BETWEEN ${Number(area.bbox.west)} AND ${Number(area.bbox.east)}`;
console.log(`Reading places in ${area.name} (this is the slow part${area.country ? "; a whole country can take an hour" : ""})…`);

// DuckDB does the filtering and writes one place per line straight to disk,
// so even the whole US never has to fit in memory here.
mkdirSync(dataPath(""), { recursive: true });
const out = dataPath(`${area.name}-fsq.jsonl`);
await run(`
  COPY (
    WITH food AS (
      SELECT fsq_place_id AS id, name, CAST(latitude AS DOUBLE) AS lat, CAST(longitude AS DOUBLE) AS lon,
             address, UNNEST(fsq_category_ids) AS cid
      FROM read_parquet(${quote(`${source}/places/parquet/*.parquet`)})
      WHERE ${where}
        AND date_closed IS NULL
        AND latitude IS NOT NULL AND longitude IS NOT NULL
        AND NOT regexp_matches(coalesce(array_to_string(unresolved_flags, ','), ''), 'closed|doesnt_exist|delete')
    )
    SELECT id, any_value(name) AS name, any_value(lat) AS lat, any_value(lon) AS lon,
           any_value(address) AS address, list(category_label) AS categories
    FROM food JOIN cats ON cats.category_id = food.cid
    GROUP BY id
  ) TO ${quote(out)} (FORMAT json)`);
const [{ n }] = await run(`SELECT count(*)::INTEGER AS n FROM read_json_auto(${quote(out)})`);
writeFileSync(dataPath(`${area.name}-fsq.meta.json`), JSON.stringify({ area: area.name, bbox: area.bbox || null,
  country: area.country || null, source, fetched: new Date().toISOString(), places: n }, null, 1));
console.log(`Wrote ${n} Foursquare food and drink places to ${out}.`);
console.log("Next: node build-tiles.mjs --area " + area.name);
