// The setup file for the Microsoft Store (site/store-download.js).
import assert from "node:assert/strict";
import { test } from "node:test";
import { setupUrl, storeDownload } from "../store-download.js";

const PATH = "/store/2.0.0/BananaShot-win-Setup.exe";
const GITHUB = "https://github.com/zipper2110/banana-shot/releases/download/v2.0.0/BananaShot-win-Setup.exe";
const request = (method = "GET", headers = {}) => new Request(`https://banana-shot-editor.app${PATH}`, { method, headers });

test("only the path of a version gives a GitHub address", () => {
  assert.equal(setupUrl(PATH), GITHUB);
  for (const path of ["/store/", "/store/latest/BananaShot-win-Setup.exe", "/store/2.0/BananaShot-win-Setup.exe",
    "/store/2.0.0/other.exe", "/store/../2.0.0/BananaShot-win-Setup.exe", `${PATH}/`, `/x${PATH}`, "/download/"]) {
    assert.equal(setupUrl(path), null, path);
  }
});

test("a download gives the file with its size and no redirect", async () => {
  let call;
  const answer = await storeDownload(request("GET", { range: "bytes=0-2" }), GITHUB, async (url, options) => {
    call = { url, options };
    return new Response("abc", { status: 206, headers: { "content-length": "3", "content-range": "bytes 0-2/9", "set-cookie": "x=1" } });
  });
  assert.equal(call.url, GITHUB);
  assert.equal(call.options.headers.range, "bytes=0-2");
  assert.equal(answer.status, 206);
  assert.equal(answer.headers.get("content-range"), "bytes 0-2/9");
  assert.equal(answer.headers.get("set-cookie"), null);
  assert.equal(await answer.text(), "abc");
});

test("HEAD reads the headers with GET and gives no body", async () => {
  let method;
  const answer = await storeDownload(request("HEAD"), GITHUB, async (url, options) => {
    method = options.method;
    return new Response("abc", { headers: { "content-length": "3" } });
  });
  assert.equal(method, "GET");
  assert.equal(answer.status, 200);
  assert.equal(answer.headers.get("content-length"), "3");
  assert.equal(await answer.text(), "");
});

test("an unknown version is 404, a GitHub failure is 502, and POST is 405", async () => {
  const status = async (method, upstream) =>
    (await storeDownload(request(method), GITHUB, async () => new Response("x", { status: upstream }))).status;
  assert.equal(await status("GET", 404), 404);
  assert.equal(await status("GET", 503), 502);
  assert.equal(await status("POST", 200), 405);
});
