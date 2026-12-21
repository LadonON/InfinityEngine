# InfinityEngine bundle release automation

Researched 2026-12-21 for Paper 26.3, pack format 97.

The build can assemble the plugin and pack from the committed source, selected BetterModel item roots, and a Gradle JAR. No Paper server download or local test world is needed. The same job checks the artifact hashes before uploading the pair and `SHA256SUMS`; an independent tag-triggered job downloads those exact artifacts and checks the hashes again.

The build job uses read-only GitHub permissions. Only the tag-triggered release job has `contents: write`. `gh release create --verify-tag --draft` requires an existing tag and makes a draft for review. The workflow checks the tag against the version built into `plugin.yml` before draft creation. Manual runs retain the artifacts on the workflow run.

## Sources

- [GitHub Actions artifact documentation](https://docs.github.com/en/actions/tutorials/store-and-share-data)
- [GitHub CLI release creation options](https://cli.github.com/manual/gh_release_create)
- `resourcepacks/mobs/pack.mcmeta` and the named BetterModel assets under `assets/bettermodel`

## Not confirmed

The workflow needs a GitHub run to prove the hosted jobs work. A Gradle build and local bundle assembly do not exercise draft creation or a clean Paper install.
