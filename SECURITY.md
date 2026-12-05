# Security

## Reporting

Report a vulnerability privately through GitHub: this repository, **Security**, **Report a vulnerability**. Please do
not open a public issue for it.

## Supported versions

Only the latest release.

## Design notes

| Topic | How Andito handles it |
| --- | --- |
| Accessibility service | `HomeKeyService` brings Andito to the front when the TV's own home screen comes up. It watches only which app is in front, reads no window content, takes no keys and sends nothing anywhere. It runs in a small process of its own. After two starts of Andito that did not finish, it steps aside, so a faulty build cannot lock the TV in a loop |
| Home screen | Andito never disables the TV's own home screen. Switching "Use as home screen" off, or uninstalling Andito, leaves the TV exactly as it was |
| Updates | Andito reads `esteemworks-app.json` from this repository's latest release. Before it hands an APK to Android's installer, it checks the file's SHA-256 against that release file and its signing certificate against the certificate of the installed Andito. Android checks the signature once more |
| The family's app manager | "Get EsteemWorks" loads the manager from its own latest release with the same two checks. Once the manager is installed, Andito installs nothing itself and leaves its updates to the manager |
| Signing key | Kept outside the repository and backed up. The release workflow fails if an APK is signed with any other key |
| Permissions | `READ_TV_LISTINGS` for the rows of other apps, network for program pictures and updates, `REQUEST_INSTALL_PACKAGES` for updates you start, read access to pictures only when you choose "My pictures". `WRITE_SECURE_SETTINGS` is optional and can only be granted over ADB |
| Taken from others at runtime | Nothing. The pictures of programs come from the addresses the apps on the TV name for them |
