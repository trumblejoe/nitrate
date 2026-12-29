# Dev signing key

`dev.jks` signs dev builds from the Release workflow when the repository has no real signing key
in its secrets. It is **not secret** (password `raven-dev`, alias `raven-dev`), like Android's
debug key: its only job is to stay the same between builds so each one installs over the last.

Builds signed with it use their own application IDs (`dev.raven.app.dev`, `dev.raven.tv.dev`),
so they can never replace an app signed with the real release key. Only install them from this
repository's Releases page.

The certificate in it still says "Nitrate dev builds", what Raven was called when it was made. A new
one would give every Android device a new id, and Raven finds a device's own backup by that id.
