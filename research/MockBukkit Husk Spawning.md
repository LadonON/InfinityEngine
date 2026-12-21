# Husk spawning on Paper 26.3

2026-12-20

The local Gradle artifact org.mockbukkit.mockbukkit:mockbukkit-v26.3:4.134.1 throws UnimplementedOperationException in MobMock.setDespawnInPeacefulOverride. JUnit treats it as an aborted test. WorldMock.spawn uses private mockEntity methods, so overriding createEntity cannot supply a husk with this setting. Use a test world for Husk spawns and check the requested TriState directly. Only Paper can prove actual peaceful despawning.

Sources include javap output for MobMock, WorldMock and HuskMock in that jar and the MobSpawnTest XML stack trace at MobManager.prepare.
