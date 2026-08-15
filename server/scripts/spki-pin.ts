// Prints the SPKI pin for a TLS endpoint — bake it into the client build with
// -PrespectSpkiPin=<pin>. Run against your live https auth URL:
//   deno run --allow-net scripts/spki-pin.ts https://auth.yourdomain.com

import { b64, sha256B64 } from "../src/crypto.ts";

const url = Deno.args[0] ?? "https://auth.yourdomain.com";
if (!url.startsWith("https://")) {
  console.error("use the https:// URL clients will connect to");
  Deno.exit(1);
}

const conn = await Deno.connectTls({
  hostname: new URL(url).hostname,
  port: 443,
});
const tls = conn.handshake();
const cert = tls.peerCertificates[0];
conn.close();

if (!cert) {
  console.error("no certificate presented");
  Deno.exit(1);
}

// SPKI = DER of the subject public key
const spki = cert.publicKey.raw;
const pin = b64(await sha256B64(spki));

console.log("SPKI pin (base64url):");
console.log(pin);
console.log();
console.log("bake into the client build:");
console.log(`  ./gradlew build -PrespectSpkiPin=${pin}`);
