# Budget app: Android APK

This repository builds a signed APK on GitHub and publishes it under **Releases**.
The screens come from the `web/` folder of your `budget-app` repository and are packed inside the APK, so it works offline.

## Setup (browser only)
1. Create a repository `budget-android` (public or private) and upload these files. Check that `.github/workflows/release.yml` exists
   (if your computer skipped the hidden folder, use **Add file > Create new file** with that full name).
2. **Settings > Secrets and variables > Actions**

| Tab | Name | Value |
|---|---|---|
| Variables | `WEB_REPO` | `YOURNAME/budget-app` |
| Variables | `API_URL` | `https://budget-app-4u.vercel.app/api` (your Vercel address + `/api`) |
| Variables | `APP_NAME` | name under the phone icon (optional) |
| Secrets | `KEYSTORE_BASE64` | from your private secrets file |
| Secrets | `KEYSTORE_PASSWORD` | from your private secrets file |
| Secrets | `WEB_REPO_TOKEN` | **required**, because `budget-app` is private (see below) |

### Create `WEB_REPO_TOKEN`
GitHub profile picture > **Settings > Developer settings > Personal access tokens > Fine-grained tokens > Generate new token**.
Repository access: **Only select repositories** > `budget-app`. Permissions: **Contents: Read-only**. Copy the token into the secret.
When it expires, the build fails at checkout: create a new one and update the secret.

3. **Actions > Build and release APK > Run workflow**. (The very first automatic run fails if it starts before step 2; just run it again.)
4. On the phone open the repository's **Releases** page, download the `.apk`, and allow installing from your browser.
   If this repository is private, you must be signed in to GitHub to download.

## Public or private?
| | Public | Private |
|---|---|---|
| Who can download the APK | anyone with the link | only you and invited people, signed in to GitHub |
| Build minutes | free on standard runners | counted against your monthly free allowance |

In a public repository your secrets stay hidden, but anyone can unpack the APK and read the app's screen code and API address.
Your data is still protected by login, and registration is closed unless you open it.

## App updates
1. Run the build workflow. A new APK appears under **Releases**.
2. In the website open **Admin > releases > From GitHub**, pick the version and save.
   Turn on **Required** to force older versions to update.
3. Phones check on start and download automatically (can be turned off in the app). Android always asks the user to confirm the install.
   The first time, the user must also allow this app to install apps.

Automatic update and the website download link need this repository to be **public**.

## Change the icon or name from the admin panel
Android fixes the home-screen icon and name inside the APK, so they change by building a new APK, which the admin panel can start for you.
1. In the website: **Admin > app > Branding**: choose the app name and **Phone app icon**, then save.
2. **Admin > releases > Build APK**: it starts the build, publishes the result and phones update.
One-time setup:
* Android repo secret `RELEASE_TOKEN`: any random text of 32+ characters. Add the **same** value as a Worker secret `RELEASE_TOKEN` in Cloudflare.
* Worker secret `GITHUB_TOKEN`: GitHub > Settings > Developer settings > Fine-grained tokens, only `budget-android`, permissions **Actions: Read and write** and **Metadata: read**.
The repository must be public for phones to download the APK automatically.

## Notes
* Keep the secrets file backed up. A different signing key cannot update an installed app.
* After changing the web app, run the workflow again to ship a new APK.
* The in-app name, colour and currency follow the owner settings in the web app. The launcher name comes from `APP_NAME`.
* Android 8.0 or newer.
