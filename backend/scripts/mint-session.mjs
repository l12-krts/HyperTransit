// Mints a session token for CI screenshots, signed with this run's own SESSION_SECRET.
// Usage: SESSION_SECRET=… node scripts/mint-session.mjs ci@hypertransit.test
// Only useful against a backend started with the same secret (the CI runner's own); never ship one.
import { SignJWT } from "jose";

const email = process.argv[2];
const secret = process.env.SESSION_SECRET;
if (!email || !secret) {
  console.error("usage: SESSION_SECRET=… node scripts/mint-session.mjs <email>");
  process.exit(1);
}
const token = await new SignJWT({})
  .setProtectedHeader({ alg: "HS256" })
  .setSubject(email.toLowerCase())
  .setIssuedAt()
  .setExpirationTime("2h")
  .setIssuer("hypertransit")
  .sign(new TextEncoder().encode(secret));
process.stdout.write(token);
