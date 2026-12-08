import {cp, mkdir, rm, writeFile} from "node:fs/promises";

const origin = process.env.RADAR_BACKEND_URL ?? "";
const backend = URL.parse(origin);
if (backend?.protocol !== "https:" || origin !== backend.origin) {
    throw new Error("RADAR_BACKEND_URL must be one canonical HTTPS origin without a trailing slash");
}

const source = new URL("../src/main/resources/static/", import.meta.url);
const output = new URL("../target/vercel/", import.meta.url);
await mkdir(new URL("../target/", import.meta.url), {recursive: true});
await rm(output, {recursive: true, force: true});
await cp(source, output, {recursive: true});
await writeFile(new URL("js/runtime-config.js", output),
    "export const backendOrigin = " + JSON.stringify(backend.origin) + ";\n");
