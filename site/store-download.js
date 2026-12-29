// The setup file for the Microsoft Store. The Store refuses a package URL that redirects, and GitHub redirects each
// release download. Thus this address reads the file of the GitHub release and gives it with no redirect:
//
//   https://banana-shot-editor.app/store/<version>/BananaShot-win-Setup.exe
//
// The path can only select a version. It can never select a different host, repository, or file.
const PATH = /^\/store\/(\d{1,4}\.\d{1,4}\.\d{1,4})\/BananaShot-win-Setup\.exe$/;
const RELEASES = "https://github.com/zipper2110/banana-shot/releases/download";
const PASSED_HEADERS = ["content-length", "content-range", "accept-ranges", "etag", "last-modified"];

/** The URL of the setup file on GitHub for the path of a request, or null for each other path. */
export function setupUrl(pathname) {
  const match = PATH.exec(pathname);
  return match && `${RELEASES}/v${match[1]}/BananaShot-win-Setup.exe`;
}

export async function storeDownload(request, url, fetcher = fetch) {
  if (request.method !== "GET" && request.method !== "HEAD") {
    return new Response("Method not allowed", { status: 405, headers: { allow: "GET, HEAD" } });
  }
  const headers = { "user-agent": "bananashot-site" };
  // A browser or the Store can continue a download that stopped.
  for (const name of ["range", "if-range"]) {
    const value = request.headers.get(name);
    if (value) headers[name] = value;
  }
  // GitHub signs the address of the file only for GET. For HEAD, read the headers of a GET and stop the body.
  const upstream = await fetcher(url, { method: "GET", headers, redirect: "follow" });
  if (![200, 206, 416].includes(upstream.status)) {
    await upstream.body?.cancel();
    return new Response(upstream.status === 404 ? "No such version" : "The download is not available now",
      { status: upstream.status === 404 ? 404 : 502, headers: { "cache-control": "no-store" } });
  }
  const answer = new Headers({
    "content-type": "application/octet-stream",
    "content-disposition": 'attachment; filename="BananaShot-win-Setup.exe"',
    "x-content-type-options": "nosniff",
    "x-robots-tag": "noindex",
  });
  for (const name of PASSED_HEADERS) {
    const value = upstream.headers.get(name);
    if (value) answer.set(name, value);
  }
  if (request.method === "HEAD") {
    await upstream.body?.cancel();
    return new Response(null, { status: upstream.status, headers: answer });
  }
  return new Response(upstream.body, { status: upstream.status, headers: answer });
}
