// Publishes the latest release details to Supabase (fs_docs "appSettings/updateInfo").
// The app can read this row but only the service key can write it.
const url = process.env.SUPABASE_URL;
const key = process.env.SUPABASE_SERVICE_ROLE_KEY;
const version = process.env.RELEASE_VERSION;
const tag = process.env.RELEASE_TAG;
const downloadUrl = process.env.RELEASE_DOWNLOAD_URL;

if (!key) {
  console.log("::warning::SUPABASE_SERVICE_ROLE_KEY secret is not set, so Supabase update info was not changed.");
  process.exit(0);
}
if (!url || !version || !tag || !downloadUrl) throw new Error("Missing release metadata");

const now = new Date().toISOString();
const data = {
  version,
  downloadUrl,
  url: downloadUrl,
  apkUrl: downloadUrl,
  releaseTag: tag,
  releaseName: `FHL ELECTRONICS v6.1 ${tag}`,
  appName: "FHL ELECTRONICS v6.1",
  displayVersion: `v${version}`,
  releasedAt: now,
  source: "github-actions",
};

const response = await fetch(`${url}/rest/v1/fs_docs?on_conflict=path`, {
  method: "POST",
  headers: {
    apikey: key,
    // New "sb_secret_" keys go in apikey only; the older JWT service_role key also needs Authorization.
    ...(key.startsWith("sb_") ? {} : { authorization: `Bearer ${key}` }),
    "content-type": "application/json",
    prefer: "resolution=merge-duplicates,return=minimal",
  },
  body: JSON.stringify([{ path: "appSettings/updateInfo", data, updated_at: now }]),
});
if (!response.ok) {
  throw new Error(`Supabase update info failed: ${response.status} ${(await response.text()).slice(0, 300)}`);
}
console.log(`Supabase updateInfo synchronized for ${version} (${tag})`);
