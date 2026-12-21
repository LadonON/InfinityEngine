# Install an InfinityEngine bundle

Use Java 25 or newer, Paper 26.3, and the Paper build of BetterModel 3.8.0. The InfinityEngine release ships a plugin JAR, its matching resource pack ZIP, and `SHA256SUMS`. Keep the JAR and ZIP from the same release. The bundle manifest records the expected pack hashes.

## First install

1. Stop Paper. Put the BetterModel and InfinityEngine JARs in `plugins/`.
2. Before starting Paper, set the following in `plugins/BetterModel/config.yml`. Merge the keys into the existing file if you already have BetterModel installed.

   ```yaml
   namespace: bettermodel
   pack:
     use-obfuscation: false
   ```

   BetterModel reads these settings before InfinityEngine initializes. The resource pack uses the resulting item model names.
3. Choose how to serve the ZIP. To use an existing pack host, publish the ZIP there and set `resource-pack` and `resource-pack-sha1` in Paper's `server.properties`. Use the SHA-1 in the JAR's `bundle/manifest.properties`.
4. Start Paper. InfinityEngine installs the bundled definitions and BetterModel imports the models during the same startup. Run `/ie list mobs` to check for Vaelen, Blightbone Hound, and Cinderwake. The Cinderwake Arena menu opens with `/arena menu`. Set `arena-menu` and the Cinderwake spawn definition to coordinates in your prepared arena before players use its entry button.

## Serve the pack from InfinityEngine

InfinityEngine's optional host is disabled by default. Place the matching ZIP in `plugins/infinityengine/`, then enable hosting in `plugins/infinityengine/config.yml`. Put the URL that players can reach in `public-url`. Its path is the path the host serves.

```yaml
resource-pack-host:
  enabled: true
  bind-address: 127.0.0.1
  port: 8766
  public-url: http://127.0.0.1:8766/pack.zip
  max-downloads: 4
  required: false
```

Loopback is for tests or a reverse proxy on the same machine. For remote players, configure a reachable address or a proxy and permit traffic to the chosen endpoint. Clear Paper's `resource-pack` when switching to InfinityEngine hosting so players receive one request. InfinityEngine verifies both hashes and opens the listener only for the matching ZIP.

## Upgrade or roll back

Stop Paper and back up both plugins' data directories and the release files. Replace the plugin JAR and pack ZIP together, or update the external pack URL and SHA-1. Restart Paper. The installer updates previous bundle files that still match their installed checksums, and keeps local edits and your existing config. Review the startup warnings for any local model changes that need to be rebuilt into your pack.

To roll back, stop Paper and restore the earlier JAR, ZIP, and data directories from the same backup. Restore the earlier external URL and SHA-1 if you manage pack hosting separately.
