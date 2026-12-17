# My Notes — Companion PC Web App

Zero-backend, static HTML/ES-Module companion web app that connects directly from your browser to Google Drive (`drive.file` scope).

## Running Locally or on Any Free Static Host
- **Local PC:** `python3 -m http.server 8080 --directory web`
- **Static Hosting:** Upload the `web/` folder to any free static host (Cloudflare Pages, GitHub Pages, Netlify, or Vercel).
- Configure your Google Cloud Web OAuth Client ID's **Authorized JavaScript Origins** to match your origin (e.g., `http://localhost:8080`). No Client Secret is stored in the browser.
