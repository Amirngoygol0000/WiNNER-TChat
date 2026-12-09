# Cloudflare connection through GitHub Actions

This repository includes a manual workflow at `.github/workflows/cloudflare-verify.yml`. It calls the Cloudflare API directly with the supported `Authorization: Bearer` header, avoiding the current Composio Cloudflare connector's incorrect `X-Auth-Key` mapping.

## 1. Create a scoped Cloudflare API Token

In the Cloudflare dashboard, open **My Profile → API Tokens → Create Token**. Create a custom token scoped only to the account that will host WINNER AI. For the verification workflow, grant the relevant read/write permissions for Workers Scripts and D1 (Workers Scripts Edit and D1 Write are suitable for the planned deployment; do not use the Global API Key). Add Account Settings Read only if your later setup requires it. Do not share the token in chat or commit it to this repository.

## 2. Add the token as a GitHub Actions secret

Open this repository on GitHub, then **Settings → Secrets and variables → Actions → New repository secret**.

- Name: `CLOUDFLARE_API_TOKEN`
- Secret: paste the API Token value

Save it. The value is masked by GitHub Actions and is not stored in source files.

## 3. Add the Cloudflare Account ID as a repository variable

On the same **Secrets and variables → Actions** page, open **Variables → New repository variable**.

- Name: `CLOUDFLARE_ACCOUNT_ID`
- Value: the Account ID shown in the Cloudflare dashboard for the intended account

Save it. This is an account identifier, not a credential.

## 4. Run the verification

Open the repository's **Actions** tab, choose **Verify Cloudflare API Token**, select **Run workflow**, and run it on `main`.

The workflow verifies that the token is active, then checks whether the token can list Workers scripts and D1 databases for the selected account. It reports counts only; it does not print the token or modify Cloudflare resources.

If it fails with an authorization/permission error, adjust the token's account scope and permissions in Cloudflare, then update the GitHub secret. Never replace it with the Global API Key.

## Important

This workflow verifies the secure connection only. It does not yet deploy the WINNER AI backend. The backend still needs a Cloudflare Workers/D1-compatible implementation and integration tests before deployment can be considered complete.
