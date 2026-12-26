BLACK HOLE REMOTE v5
Minecraft 26.3 + Fabric. Source code plus a GitHub build setup.

WHAT IT DOES
Right-click the Black Hole Remote. A black hole appears in the sky above
where you're looking. Light really bends around it, and its disk glows,
calculated from the physics each frame. The 50 nearest chunks turn black,
the ground pulls up into the hole, and the terrain is erased from the
middle outward. About 8 seconds. You can use the remote again as soon as
it ends. Overworld only. No chat messages.

NOTES
- The sky effect shows for the player who uses the remote.
- The first use pauses briefly while the light paths are calculated.
- The effect is drawn with Minecraft's built-in colour shader, not a
  custom GLSL file.

BUILD VERSIONS
Fabric Loom 1.19.4, Gradle 9.8.0, Java 25, Fabric Loader 0.19.5,
Fabric API 0.166.2+26.3, Minecraft 26.3.

GET THE JAR (GitHub builds it for free)
1. Upload the contents of this folder to a GitHub repository.
2. Make sure .github/workflows/build.yml is in the repository.
3. Open the Actions tab. When "Build mod jar" is green, download the
   blackhole-jar artifact and unzip it. The mod is blackhole-2.0.0.jar.

INSTALL
Put the jar and Fabric API 0.166.2+26.3 in the mods folder of a Fabric
profile for Minecraft 26.3.

GET THE ITEM
   /give @p blackhole:black_hole_remote
Or craft it: echo shards in a cross around a nether star.

TUNING
   BlackHoleSky.java:    TILT (disk angle), WORLD_SHADOW_RADIUS (size),
                         DURATION (how long the sky effect lasts)
   BlackHoleManager.java: DIG_PER_TICK (erase speed), DIG_DEPTH (depth)

WARNING: this permanently erases terrain. Test in a throwaway world first.
