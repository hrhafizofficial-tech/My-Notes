// Cross-device Web Crypto API implementation compatible with Android CryptoManager (PBKDF2-HMAC-SHA256 + AES-256-GCM)

const b64ToBytes = (b64) => Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
const bytesToB64 = (bytes) => btoa(String.fromCharCode(...new Uint8Array(bytes)));

export async function sha256Hex(bytes) {
  const hash = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(hash))
    .map((b) => b.toString(16).padStart(2, "0"))
    .join("");
}

export async function deriveKek(passphrase, saltBytes, iterations = 210000) {
  const enc = new TextEncoder();
  const baseKey = await crypto.subtle.importKey(
    "raw",
    enc.encode(passphrase),
    "PBKDF2",
    false,
    ["deriveKey"]
  );
  return crypto.subtle.deriveKey(
    { name: "PBKDF2", salt: saltBytes, iterations, hash: "SHA-256" },
    baseKey,
    { name: "AES-GCM", length: 256 },
    false,
    ["encrypt", "decrypt"]
  );
}

export async function unwrapDek(envelope, passphrase) {
  const salt = b64ToBytes(envelope.saltBase64);
  const iv = b64ToBytes(envelope.ivBase64);
  const wrapped = b64ToBytes(envelope.wrappedDekBase64);
  const kek = await deriveKek(passphrase, salt, envelope.iterations || 210000);
  const dekBuffer = await crypto.subtle.decrypt({ name: "AES-GCM", iv }, kek, wrapped);
  return new Uint8Array(dekBuffer);
}

export async function decryptBackupPackage(pkg, passphrase) {
  const env =
    pkg.keyEnvelopes.find((e) => e.keyVersion === pkg.keyVersion) ||
    pkg.keyEnvelopes[pkg.keyEnvelopes.length - 1];
  if (!env) throw new Error("No key envelope found in backup");

  const dekBytes = await unwrapDek(env, passphrase);
  const dekKey = await crypto.subtle.importKey("raw", dekBytes, { name: "AES-GCM" }, false, ["decrypt"]);
  const iv = b64ToBytes(pkg.encryptedBlob.ivBase64);
  const cipherText = b64ToBytes(pkg.encryptedBlob.cipherTextBase64);
  const plainBuf = await crypto.subtle.decrypt({ name: "AES-GCM", iv }, dekKey, cipherText);
  const plainBytes = new Uint8Array(plainBuf);
  const actualSha = await sha256Hex(plainBytes);
  if (actualSha.toLowerCase() !== pkg.encryptedBlob.plaintextSha256.toLowerCase()) {
    throw new Error("Backup integrity checksum mismatch");
  }
  return JSON.parse(new TextDecoder().decode(plainBytes));
}
