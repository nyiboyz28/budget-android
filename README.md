# Budget app: Android APK

This repository builds a signed APK on GitHub and publishes it under **Releases**.
The screens come from the `web/` folder of your `budget-app` repository and are packed inside the APK, so it works offline.

## Setup (browser only)
1. Create a repository `budget-android` and upload these files. Check that `.github/workflows/release.yml` exists
   (if your computer skipped the hidden folder, use **Add file > Create new file** with that full name).
2. **Settings > Secrets and variables > Actions**

| Tab | Name | Value |
|---|---|---|
| Variables | `WEB_REPO` | `YOURNAME/budget-app` |
| Variables | `API_URL` | `https://YOUR-PROXY.vercel.app/api` |
| Variables | `APP_NAME` | name under the phone icon (optional) |
| Secrets | `KEYSTORE_BASE64` | from your private secrets file |
| Secrets | `KEYSTORE_PASSWORD` | from your private secrets file |
| Secrets | `WEB_REPO_TOKEN` | only if `budget-app` is private: a fine-grained token with read-only Contents access to it |

3. **Actions > Build and release APK > Run workflow**. (The very first automatic run fails if it starts before step 2; just run it again.)
4. On the phone open the repository's **Releases** page, download the `.apk`, and allow installing from your browser.
   If this repository is private, you must be signed in to GitHub to download.

## Notes
* Keep the secrets file backed up. A different signing key cannot update an installed app.
* After changing the web app, run the workflow again to ship a new APK.
* The in-app name, colour and currency follow the owner settings in the web app. The launcher name comes from `APP_NAME`.
* Android 8.0 or newer.
