# Alpha Movies 1.0.17 (18) distribution builds

App name: Alpha Movies  
Package name: com.alphamovies.app  
Website URL: https://alphamovies.com.ng/

The direct APK and direct AAB use the site's checkout, plans and bank transfer
confirmation. Distribute these outside Google Play. The Play AAB is viewing-only
and requires the Alpha Android WordPress companion. Keep shared page caches
disabled for app requests. Neither edition initiates Google Play purchases.

Both packages contain Google Play Billing 9.2.1 plus the Alpha Play client.
PLAY_BILLING_ENABLED is false in this release. The factory returns no client,
so the app makes no Play billing connections, prompts or restore requests.
Changing the WordPress setting alone cannot enable the native client.

## GitHub Secrets to Add

Go to your GitHub repository:

Settings → Secrets and variables → Actions → New repository secret

Add these 4 secrets exactly:

1. ALPHA_MOVIES_KEYSTORE_BASE64
2. ALPHA_MOVIES_KEYSTORE_PASSWORD
3. ALPHA_MOVIES_KEY_ALIAS
4. ALPHA_MOVIES_KEY_PASSWORD

The values are inside the private file named:

PRIVATE_SIGNING_KEYS_DO_NOT_SHARE.txt

## How to Build

After adding the secrets:

1. Push the project to GitHub.
2. Open the repository on GitHub.
3. Go to Actions.
4. Open Build signed Alpha Movies releases.
5. Click Run workflow.
6. Select the artifact for the intended channel:
   - alpha-movies-direct-apk: signed installer for direct distribution.
   - alpha-movies-direct-aab: bundle for non-Play distribution.
   - alpha-movies-playstore-aab: viewing-only Google Play bundle.

Only use the viewing-only bundle for Google Play. The workflow does not publish a release.

## Important

Do not lose the signing key. Google Play updates must be signed with the same key unless you use Play App Signing key reset.
Do not share PRIVATE_SIGNING_KEYS_DO_NOT_SHARE.txt publicly.
Do not commit the JKS keystore file to a public GitHub repository.
