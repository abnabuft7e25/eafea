package com.example.blackhole;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

public final class BlackHoleManager {

    // ---------- Tuning: everything you might want to change is here ----------
    static final int CHUNK_COUNT = 50;           // chunks erased per black hole
    static final int SEARCH_RADIUS = 6;          // chunks scanned around the target to pick the nearest 50
    static final int SKY_HEIGHT = 110;           // blocks above the target where the black hole floats
    static final int CHARGE_TICKS = 25;          // delay before the ground starts to change
    static final int PULL_TICKS = 25;            // ground turns black, from the middle outward
    static final int DIG_DEPTH = 32;             // blocks erased below the surface
    static final int DIG_PER_TICK = 4000;        // blocks erased per tick (higher = faster, more lag)
    static final int MIN_Y_MARGIN = 5;           // never dig into the bedrock layers

    private static final int UPDATE_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** Set by the client when it loads, so the sky effect can start there too. */
    static Consumer<BlockPos> clientHook;

    private static Event active;

    private BlackHoleManager() {}

    /** Called on the client when the remote is used. */
    static void notifyClient(BlockPos target) {
        if (clientHook != null) {
            clientHook.accept(target);
        }
    }

    /** Starts the erasing on the server. Returns false if one is already running. */
    public static boolean start(ServerLevel level, BlockPos target) {
        if (active != null) return false;
        active = new Event(level, target);
        return true;
    }

    public static void tick() {
        if (active != null && !active.tick()) {
            active = null;
        }
    }

    public static void reset() {
        active = null;
    }

    private static List<ChunkPos> pickChunks(ChunkPos center) {
        List<ChunkPos> chunks = new ArrayList<>();
        for (int dx = -SEARCH_RADIUS; dx <= SEARCH_RADIUS; dx++) {
            for (int dz = -SEARCH_RADIUS; dz <= SEARCH_RADIUS; dz++) {
                chunks.add(new ChunkPos(center.x() + dx, center.z() + dz));
            }
        }
        chunks.sort(Comparator.comparingInt((ChunkPos p) -> {
            int ex = p.x() - center.x();
            int ez = p.z() - center.z();
            return ex * ex + ez * ez;
        }));
        return new ArrayList<>(chunks.subList(0, CHUNK_COUNT));
    }

    private static final class Event {
        private enum Phase { CHARGE, PULL, DIG }

        private final ServerLevel level;
        private final RandomSource random;
        private final int centerX;
        private final int centerZ;
        private final int skyY;
        private final double skyX;
        private final double skyZ;

        // Terrain columns, sorted from the middle outward
        private final int count;
        private final int pullPerTick;
        private final int[] colX;
        private final int[] colZ;
        private final int[] surfaceY;
        private final int[] floorY;
        private final int[] curY;

        private Phase phase = Phase.CHARGE;
        private int age = 0;
        private int cursor = 0;

        Event(ServerLevel level, BlockPos target) {
            this.level = level;
            this.random = level.getRandom();
            this.centerX = target.getX();
            this.centerZ = target.getZ();
            this.skyY = Math.min(level.getMaxY() - 16, target.getY() + SKY_HEIGHT);
            this.skyX = centerX + 0.5;
            this.skyZ = centerZ + 0.5;

            // 1) Collect every column in the nearest loaded chunks
            List<ChunkPos> chunks = pickChunks(new ChunkPos(target.getX() >> 4, target.getZ() >> 4));
            int max = chunks.size() * 256;
            int[] xs = new int[max];
            int[] zs = new int[max];
            int[] tops = new int[max];
            int[] floors = new int[max];
            int minFloor = level.getMinY() + MIN_Y_MARGIN;
            int n = 0;
            for (ChunkPos chunk : chunks) {
                if (!level.hasChunk(chunk.x(), chunk.z())) continue; // skip unloaded chunks
                for (int dx = 0; dx < 16; dx++) {
                    for (int dz = 0; dz < 16; dz++) {
                        int x = chunk.getMinBlockX() + dx;
                        int z = chunk.getMinBlockZ() + dz;
                        int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                        xs[n] = x;
                        zs[n] = z;
                        tops[n] = top;
                        floors[n] = Math.max(minFloor, top - DIG_DEPTH);
                        n++;
                    }
                }
            }

            // 2) Sort by distance from the target so the erasure spreads outward from the middle
            long[] keys = new long[n];
            for (int i = 0; i < n; i++) {
                long dx = xs[i] - centerX;
                long dz = zs[i] - centerZ;
                keys[i] = ((dx * dx + dz * dz) << 20) | i;
            }
            Arrays.sort(keys);

            this.count = n;
            this.pullPerTick = Math.max(1, (n + PULL_TICKS - 1) / PULL_TICKS);
            this.colX = new int[n];
            this.colZ = new int[n];
            this.surfaceY = new int[n];
            this.floorY = new int[n];
            this.curY = new int[n];
            for (int k = 0; k < n; k++) {
                int i = (int) (keys[k] & 0xFFFFF);
                colX[k] = xs[i];
                colZ[k] = zs[i];
                surfaceY[k] = tops[i];
                floorY[k] = floors[i];
                curY[k] = tops[i];
            }

            level.playSound(null, skyX, skyY, skyZ, SoundEvents.PORTAL_TRAVEL, SoundSource.WEATHER, 4f, 0.5f);
        }

        /** Advances the event by one tick. Returns false once it has finished. */
        boolean tick() {
            age++;
            switch (phase) {
                case CHARGE -> {
                    if (age >= CHARGE_TICKS) {
                        phase = Phase.PULL;
                    }
                }
                case PULL -> {
                    int end = Math.min(count, cursor + pullPerTick);
                    for (; cursor < end; cursor++) {
                        level.setBlock(new BlockPos(colX[cursor], surfaceY[cursor], colZ[cursor]),
                                Blocks.OBSIDIAN.defaultBlockState(), UPDATE_FLAGS);
                    }
                    suckParticles(12);
                    if (cursor >= count) {
                        phase = Phase.DIG;
                        cursor = 0;
                    }
                }
                case DIG -> {
                    int budget = DIG_PER_TICK;
                    while (cursor < count && budget > 0) {
                        if (curY[cursor] > floorY[cursor]) {
                            level.setBlock(new BlockPos(colX[cursor], curY[cursor], colZ[cursor]),
                                    Blocks.AIR.defaultBlockState(), UPDATE_FLAGS);
                            curY[cursor]--;
                            budget--;
                        } else {
                            cursor++;
                        }
                    }
                    suckParticles(12);
                    if (cursor >= count) {
                        level.playSound(null, skyX, skyY, skyZ, SoundEvents.GENERIC_EXPLODE,
                                SoundSource.WEATHER, 4f, 0.6f);
                        return false; // finished: the remote can be used again
                    }
                }
            }
            return true;
        }

        /** Particles that stream up from the ground already taken into the hole. */
        private void suckParticles(int amount) {
            if (cursor <= 0) return;
            for (int n = 0; n < amount; n++) {
                int k = random.nextInt(cursor);
                double x = colX[k] + 0.5;
                double y = curY[k] + 1.0;
                double z = colZ[k] + 0.5;
                double dx = skyX - x;
                double dy = skyY - y;
                double dz = skyZ - z;
                double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                level.sendParticles(ParticleTypes.REVERSE_PORTAL, true, true, x, y, z, 0,
                        dx / len, dy / len, dz / len, 0.6);
            }
        }
    }
}
