# Security

## Reporting a vulnerability

Please don't open a public issue for a security problem.

Use GitHub's private reporting on the repository:
**[Report a vulnerability](https://github.com/aethux/Concord-Music/security/advisories/new)**

That keeps the report private until there is a fix. Please include what you did, what happened, the
app version from Settings → About, and the Android version and phone model.

## What counts

Things worth reporting privately:

- Anything that leaks Apple Music tokens, session cookies, or the Discord client secret.
- A way to reach another user's data, or to write to someone's Apple library without their action.
- Credential or token handling in logs, crash reports or exported files.
- Insecure storage of the API keys baked into the build.
- A dependency with a known vulnerability that the app actually uses.

Ordinary bugs — a crash, a wrong label, a song that will not play — are normal issues, not security
ones. Open those publicly.

## Supported versions

Only the latest release is patched. Concord is at 0.1.x; there are no long-term branches.

## How credentials are meant to work here

- `local.properties` holds developer keys and is never committed. CI passes the same values as
  repository secrets.
- Apple Music session material belongs in the app's encrypted preferences, never in a log line, a
  crash report or a screenshot.
- The release keystore stays out of git, and the debug keystore is generated fresh in CI.
- If you find a key in the repository history, report it privately rather than opening an issue; the
  key has to be rotated, not just deleted.
