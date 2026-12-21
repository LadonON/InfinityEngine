# Bundle resource pack hosting

Researched 2026-12-21 for Paper 26.3 build 277 and this project's pack format 97.

## Answer

- Send the bundle pack from the Bukkit join listener with Adventure's `Player.sendResourcePacks`. The installed Adventure 5.2.0 API has `ResourcePackInfo.resourcePackInfo(UUID, URI, String)` and `ResourcePackRequest.resourcePackRequest().packs(info).replace(false).required(required).build()`. `replace(false)` preserves other packs. Use a lowercase hexadecimal SHA-1 of the exact bytes served. A separate SHA-256 in the bundle manifest can identify the release pair. Register sends only when the configured host is enabled and ready. When it is disabled, the operator can set Paper's external resource-pack URL and digest in `server.properties`.
- The installed Minecraft 26.3 downloader opens an `HttpURLConnection` and reads its input stream and content length without setting a method. The resulting request is GET. A matching cached pack can suppress the GET. Use a clean client cache or a genuinely new pack for a download test. Paper's `PlayerResourcePackStatusEvent` exposes the matching pack UUID through `getID()` and distinguishes `DOWNLOADED` from `SUCCESSFULLY_LOADED`.
- JDK 25 `HttpServer` dispatches exchanges through its configured executor. Set a dedicated executor before `start()`. A semaphore with `tryAcquire()` around the body transfer caps concurrent downloads and lets a handler return 503 when it cannot get a permit. Release permits in `finally`. Also bound the listener backlog. An unbounded executor queue can grow independently of the download cap. `stop(0)` closes the listener and active connections without a grace period. Shut down the executor separately.
- Register a fixed route for the ZIP and verify that the incoming path is an exact match because HTTP contexts match prefixes. Send its byte length with GET. HEAD can report the same `Content-Length` without a body by setting the header and calling `sendResponseHeaders(200, -1)`. Limit requests to GET and HEAD. Close the exchange after writing the response so resources are released even when clients disconnect.
- Serve the same bytes that were verified against the bundled manifest. Inspect the ZIP and compute hashes from a worker. Use the configured public URL in the request because the listener's bind address may be usable only on the host machine.

## Sources

- [Paper 26.3 build 277 Player API](https://jd.papermc.io/paper/26.3/org/bukkit/entity/Player.html)
- [JDK 25 HttpServer](https://docs.oracle.com/en/java/javase/25/docs/api/jdk.httpserver/com/sun/net/httpserver/HttpServer.html)
- [JDK 25 HttpExchange](https://docs.oracle.com/en/java/javase/25/docs/api/jdk.httpserver/com/sun/net/httpserver/HttpExchange.html)
- Installed `adventure-api-5.2.0.jar`, `ResourcePackInfo` and `ResourcePackRequest.Builder` signatures from `javap`.
- Installed Fabric Minecraft 26.3 JAR, `net.minecraft.util.HttpUtil.downloadFile` bytecode from `javap`.
- Installed `paper-api-26.3.build.277-stable.jar`, `PlayerResourcePackStatusEvent` signatures and status enum from `javap`.

## Not confirmed

The new plug-in host has not run on a server yet. Verify that an uncached Fabric 26.3 client accepts the pack and reports `SUCCESSFULLY_LOADED`, that HTTP responses match the release ZIP, and that excess simultaneous downloads leave the server ticking normally. Repeat with hosting disabled and Paper configured to use a separate HTTP host. Check that no listener remains after a clean server shutdown.
