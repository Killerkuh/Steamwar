/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.steamwar.slopstone;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** The tick state of one region in the binary format of SNAPSHOT.md, as plain data */
public record Snapshot(BlockPos min, int sizeX, int sizeY, int sizeZ, long gameTime, int serverTick, long subTickCount,
                int nextEntityId, boolean doTileDrops, boolean waterSourceConversion, boolean lavaSourceConversion,
                int maxChainedNeighborUpdates, ServerConfig config, Rules rules, long dayTime, boolean daylightCycle,
                boolean naturalDimension, List<String> palette, int[] blocks, List<BlockEntity> blockEntities,
                List<Tick> blockTicks, List<Tick> fluidTicks, List<BlockEvent> blockEvents,
                List<TorchToggle> torchToggles, List<Entity> entities, List<ItemFrame> itemFrames) {

    private static final int MAGIC = 0x54525750; // "TRWP"
    private static final int VERSION = 2;

    /** Server and world configuration the simulation follows (SNAPSHOT.md, "Header and options") */
    record ServerConfig(boolean allowHeadlessPistons, boolean optimizeExplosions, double itemMergeRadius,
                        boolean onlyMergeItemsHorizontally, int maxTntPerTick) {
    }

    /**
     * What plugins change about the region: explosions do not break blocks in protectedBoxes (they still absorb the
     * explosion and are not dropped or primed), and itemSpawns false cancels every item entity spawn
     */
    public record Rules(List<BoundingBox> protectedBoxes, boolean itemSpawns) {

        public static final Rules NONE = new Rules(List.of(), true);
    }

    /** Index into {@link #blocks}: x fastest, then z, then y */
    int index(int x, int y, int z) {
        return (y * sizeZ + z) * sizeX + x;
    }

    sealed interface BlockEntity {

        BlockPos pos();
    }

    record MovingPiston(BlockPos pos, int movedState, int direction, boolean extending, boolean isSourcePiston,
                        float progress, float progressO, long lastTicked) implements BlockEntity {
    }

    record Comparator(BlockPos pos, int output) implements BlockEntity {
    }

    record Container(BlockPos pos, List<Item> slots, int cooldownTime, long tickedGameTime) implements BlockEntity {
    }

    record Lectern(BlockPos pos, Item book, int page) implements BlockEntity {
    }

    /** Furnace, blast furnace or smoker */
    record Furnace(BlockPos pos, List<Item> slots, int cookingTimeSpent, int cookingTotalTime, int litTimeRemaining,
                   int litTotalTime, List<RecipeUse> recipesUsed) implements BlockEntity {
    }

    record RecipeUse(String recipe, int count) {
    }

    record BrewingStand(BlockPos pos, List<Item> slots, int brewTime, int fuel) implements BlockEntity {
    }

    /** ticksSinceSongStarted is null when no song is playing */
    record Jukebox(BlockPos pos, Item record, Long ticksSinceSongStarted) implements BlockEntity {
    }

    record DecoratedPot(BlockPos pos, Item item) implements BlockEntity {
    }

    record ChiseledBookshelf(BlockPos pos, List<Item> slots, int lastInteractedSlot) implements BlockEntity {
    }

    record Crafter(BlockPos pos, List<Item> slots, int craftingTicksRemaining, List<Integer> disabledSlots,
                   boolean triggered) implements BlockEntity {
    }

    record CommandBlock(BlockPos pos, int successCount, boolean powered, boolean auto,
                        boolean conditionMet) implements BlockEntity {
    }

    /**
     * Sculk sensor, calibrated sculk sensor or sculk shrieker. rangeOverride (Paper's listener range), current and
     * selector are null if absent, selectorTick is the game time the selector's candidate was added at.
     */
    record Sculk(BlockPos pos, int lastVibrationFrequency, Integer rangeOverride, int warningLevel, Vibration current,
                 int travelTime, Vibration selector, long selectorTick) implements BlockEntity {
    }

    // Vibration.source values
    static final int SOURCE_NONE = 0;
    static final int SOURCE_ENTITY = 1;
    static final int SOURCE_PLAYER = 2;

    /** A VibrationInfo, sourceId (an entity id, not necessarily in the snapshot) and dampensVibrations only for SOURCE_ENTITY */
    record Vibration(String event, float distance, Vec3 pos, int source, int sourceId, boolean dampensVibrations) {
    }

    /** An item stack, id is "" for an empty one, components is the component patch as JSON or "" */
    record Item(String id, int count, String components) {

        static final Item EMPTY = new Item("", 0, "");
    }

    record Tick(BlockPos pos, String type, long triggerTick, int priority, long subTickOrder) {
    }

    record BlockEvent(BlockPos pos, String block, int paramA, int paramB) {
    }

    record TorchToggle(BlockPos pos, long when) {
    }

    record Movement(Vec3 from, Vec3 to, boolean axisIndependent) {
    }

    // Flag bits of Entity.flags
    static final int ON_GROUND = 1;
    static final int HORIZONTAL_COLLISION = 1 << 1;
    static final int VERTICAL_COLLISION = 1 << 2;
    static final int VERTICAL_COLLISION_BELOW = 1 << 3;
    static final int ON_GROUND_NO_BLOCKS = 1 << 4;
    static final int NO_PHYSICS = 1 << 5;
    static final int FIRST_TICK = 1 << 6;
    static final int WAS_TOUCHING_WATER = 1 << 7;

    /** supportingBlock is null if there is none */
    record Entity(int id, Vec3 pos, Vec3 oldPos, Vec3 delta, double minX, double minY, double minZ, double maxX,
                  double maxY, double maxZ, double fallDistance, double waterHeight, double lavaHeight, int tickCount,
                  int remainingFireTicks, int flags, boolean temporarilyActive, boolean preserveMotion,
                  BlockPos supportingBlock,
                  long activatedTick, long activatedImmunityTick, List<Movement> movements,
                  Vec3 stuckSpeedMultiplier, Vec3 pistonDeltas, long pistonDeltasGameTime, EntityKind kind) {

        boolean flag(int bit) {
            return (flags & bit) != 0;
        }
    }

    sealed interface EntityKind {

        int type();
    }

    /** Projectile.hasBeenShot: whether it emitted PROJECTILE_SHOOT already */
    sealed interface ProjectileKind extends EntityKind {

        boolean hasBeenShot();
    }

    record ItemEntity(Item item, int age, int pickupDelay, int health, int despawnRate) implements EntityKind {

        @Override
        public int type() {
            return 0;
        }
    }

    record FallingBlock(int state, int time, boolean dropItem, boolean cancelDrop, boolean hurtEntities,
                        float fallDamagePerDistance, int fallDamageMax, BlockPos startPos) implements EntityKind {

        @Override
        public int type() {
            return 1;
        }
    }

    record PrimedTnt(int fuse, float explosionPower) implements EntityKind {

        @Override
        public int type() {
            return 2;
        }
    }

    record SmallFireball(double accelerationPower, boolean hasBeenShot) implements ProjectileKind {

        @Override
        public int type() {
            return 3;
        }
    }

    // Arrow.pickup values
    static final int PICKUP_DISALLOWED = 0;
    static final int PICKUP_ALLOWED = 1;
    static final int PICKUP_CREATIVE_ONLY = 2;

    /** Arrow (also tipped) or spectral arrow, lastState is a palette index or -1 */
    record Arrow(boolean spectral, boolean inGround, int inGroundTime, int life, int shakeTime, int lastState,
                 int pickup, Item pickupItem, boolean hasBeenShot) implements ProjectileKind {

        @Override
        public int type() {
            return spectral ? 5 : 4;
        }
    }

    /** Snowball or egg */
    record Thrown(boolean egg, Item item, boolean hasBeenShot) implements ProjectileKind {

        @Override
        public int type() {
            return egg ? 7 : 6;
        }
    }

    record WindCharge(double accelerationPower, int noDeflectTicks, boolean hasBeenShot) implements ProjectileKind {

        @Override
        public int type() {
            return 8;
        }
    }

    /** An item frame or glow item frame, direction as Direction.get3DDataValue */
    record ItemFrame(BlockPos pos, int direction, Item item, int rotation, boolean fixed) {
    }

    void write(DataOutputStream out) throws IOException {
        out.writeInt(MAGIC);
        out.writeShort(VERSION);
        writePos(out, min);
        out.writeInt(sizeX);
        out.writeInt(sizeY);
        out.writeInt(sizeZ);
        out.writeLong(gameTime);
        out.writeInt(serverTick);
        out.writeLong(subTickCount);
        out.writeInt(nextEntityId);
        out.writeBoolean(doTileDrops);
        out.writeBoolean(waterSourceConversion);
        out.writeBoolean(lavaSourceConversion);
        out.writeInt(maxChainedNeighborUpdates);
        out.writeBoolean(config.allowHeadlessPistons());
        out.writeBoolean(config.optimizeExplosions());
        out.writeDouble(config.itemMergeRadius());
        out.writeBoolean(config.onlyMergeItemsHorizontally());
        out.writeInt(config.maxTntPerTick());
        out.writeBoolean(rules.itemSpawns());
        writeList(out, rules.protectedBoxes(), (o, box) -> {
            writePos(o, new BlockPos(box.minX(), box.minY(), box.minZ()));
            writePos(o, new BlockPos(box.maxX(), box.maxY(), box.maxZ()));
        });
        out.writeLong(dayTime);
        out.writeBoolean(daylightCycle);
        out.writeBoolean(naturalDimension);
        writeList(out, palette, Snapshot::writeString);
        writeBlocks(out);
        writeList(out, blockEntities, Snapshot::writeBlockEntity);
        writeList(out, blockTicks, Snapshot::writeTick);
        writeList(out, fluidTicks, Snapshot::writeTick);
        writeList(out, blockEvents, (o, event) -> {
            writePos(o, event.pos());
            writeString(o, event.block());
            o.writeInt(event.paramA());
            o.writeInt(event.paramB());
        });
        writeList(out, torchToggles, (o, toggle) -> {
            writePos(o, toggle.pos());
            o.writeLong(toggle.when());
        });
        writeList(out, entities, Snapshot::writeEntity);
        writeList(out, itemFrames, (o, frame) -> {
            writePos(o, frame.pos());
            o.writeByte(frame.direction());
            writeItem(o, frame.item());
            o.writeByte(frame.rotation());
            o.writeBoolean(frame.fixed());
        });
    }

    private void writeBlocks(DataOutputStream out) throws IOException {
        int runs = 0;
        for (int i = 0; i < blocks.length; i++) {
            if (i == 0 || blocks[i] != blocks[i - 1]) runs++;
        }
        out.writeInt(runs);
        int start = 0;
        for (int i = 1; i <= blocks.length; i++) {
            if (i == blocks.length || blocks[i] != blocks[start]) {
                out.writeInt(blocks[start]);
                out.writeInt(i - start);
                start = i;
            }
        }
    }

    private static void writeBlockEntity(DataOutputStream out, BlockEntity blockEntity) throws IOException {
        switch (blockEntity) {
            case MovingPiston piston -> {
                out.writeByte(0);
                writePos(out, piston.pos());
                out.writeInt(piston.movedState());
                out.writeByte(piston.direction());
                out.writeBoolean(piston.extending());
                out.writeBoolean(piston.isSourcePiston());
                out.writeFloat(piston.progress());
                out.writeFloat(piston.progressO());
                out.writeLong(piston.lastTicked());
            }
            case Comparator comparator -> {
                out.writeByte(1);
                writePos(out, comparator.pos());
                out.writeInt(comparator.output());
            }
            case Container container -> {
                out.writeByte(2);
                writePos(out, container.pos());
                writeList(out, container.slots(), Snapshot::writeItem);
                out.writeInt(container.cooldownTime());
                out.writeLong(container.tickedGameTime());
            }
            case Lectern lectern -> {
                out.writeByte(3);
                writePos(out, lectern.pos());
                writeItem(out, lectern.book());
                out.writeInt(lectern.page());
            }
            case Furnace furnace -> {
                out.writeByte(4);
                writePos(out, furnace.pos());
                writeList(out, furnace.slots(), Snapshot::writeItem);
                out.writeInt(furnace.cookingTimeSpent());
                out.writeInt(furnace.cookingTotalTime());
                out.writeInt(furnace.litTimeRemaining());
                out.writeInt(furnace.litTotalTime());
                writeList(out, furnace.recipesUsed(), (o, use) -> {
                    writeString(o, use.recipe());
                    o.writeInt(use.count());
                });
            }
            case BrewingStand brewingStand -> {
                out.writeByte(5);
                writePos(out, brewingStand.pos());
                writeList(out, brewingStand.slots(), Snapshot::writeItem);
                out.writeInt(brewingStand.brewTime());
                out.writeInt(brewingStand.fuel());
            }
            case Jukebox jukebox -> {
                out.writeByte(6);
                writePos(out, jukebox.pos());
                writeItem(out, jukebox.record());
                out.writeBoolean(jukebox.ticksSinceSongStarted() != null);
                if (jukebox.ticksSinceSongStarted() != null) out.writeLong(jukebox.ticksSinceSongStarted());
            }
            case DecoratedPot pot -> {
                out.writeByte(7);
                writePos(out, pot.pos());
                writeItem(out, pot.item());
            }
            case ChiseledBookshelf bookshelf -> {
                out.writeByte(8);
                writePos(out, bookshelf.pos());
                writeList(out, bookshelf.slots(), Snapshot::writeItem);
                out.writeInt(bookshelf.lastInteractedSlot());
            }
            case Crafter crafter -> {
                out.writeByte(9);
                writePos(out, crafter.pos());
                writeList(out, crafter.slots(), Snapshot::writeItem);
                out.writeInt(crafter.craftingTicksRemaining());
                writeList(out, crafter.disabledSlots(), DataOutputStream::writeInt);
                out.writeBoolean(crafter.triggered());
            }
            case CommandBlock commandBlock -> {
                out.writeByte(10);
                writePos(out, commandBlock.pos());
                out.writeInt(commandBlock.successCount());
                out.writeBoolean(commandBlock.powered());
                out.writeBoolean(commandBlock.auto());
                out.writeBoolean(commandBlock.conditionMet());
            }
            case Sculk sculk -> {
                out.writeByte(11);
                writePos(out, sculk.pos());
                out.writeInt(sculk.lastVibrationFrequency());
                out.writeBoolean(sculk.rangeOverride() != null);
                if (sculk.rangeOverride() != null) out.writeInt(sculk.rangeOverride());
                out.writeInt(sculk.warningLevel());
                out.writeBoolean(sculk.current() != null);
                if (sculk.current() != null) writeVibration(out, sculk.current());
                out.writeInt(sculk.travelTime());
                out.writeBoolean(sculk.selector() != null);
                if (sculk.selector() != null) {
                    writeVibration(out, sculk.selector());
                    out.writeLong(sculk.selectorTick());
                }
            }
        }
    }

    private static void writeVibration(DataOutputStream out, Vibration vibration) throws IOException {
        writeString(out, vibration.event());
        out.writeFloat(vibration.distance());
        writeVec(out, vibration.pos());
        out.writeByte(vibration.source());
        if (vibration.source() == SOURCE_ENTITY) {
            out.writeInt(vibration.sourceId());
            out.writeBoolean(vibration.dampensVibrations());
        }
    }

    private static void writeTick(DataOutputStream out, Tick tick) throws IOException {
        writePos(out, tick.pos());
        writeString(out, tick.type());
        out.writeLong(tick.triggerTick());
        out.writeByte(tick.priority());
        out.writeLong(tick.subTickOrder());
    }

    private static void writeEntity(DataOutputStream out, Entity entity) throws IOException {
        out.writeByte(entity.kind().type());
        out.writeInt(entity.id());
        writeVec(out, entity.pos());
        writeVec(out, entity.oldPos());
        writeVec(out, entity.delta());
        out.writeDouble(entity.minX());
        out.writeDouble(entity.minY());
        out.writeDouble(entity.minZ());
        out.writeDouble(entity.maxX());
        out.writeDouble(entity.maxY());
        out.writeDouble(entity.maxZ());
        out.writeDouble(entity.fallDistance());
        out.writeDouble(entity.waterHeight());
        out.writeDouble(entity.lavaHeight());
        out.writeInt(entity.tickCount());
        out.writeInt(entity.remainingFireTicks());
        out.writeByte(entity.flags());
        out.writeBoolean(entity.temporarilyActive());
        out.writeBoolean(entity.preserveMotion());
        out.writeBoolean(entity.supportingBlock() != null);
        if (entity.supportingBlock() != null) writePos(out, entity.supportingBlock());
        out.writeLong(entity.activatedTick());
        out.writeLong(entity.activatedImmunityTick());
        writeList(out, entity.movements(), (o, movement) -> {
            writeVec(o, movement.from());
            writeVec(o, movement.to());
            o.writeBoolean(movement.axisIndependent());
        });
        writeVec(out, entity.stuckSpeedMultiplier());
        writeVec(out, entity.pistonDeltas());
        out.writeLong(entity.pistonDeltasGameTime());
        switch (entity.kind()) {
            case ItemEntity item -> {
                writeItem(out, item.item());
                out.writeInt(item.age());
                out.writeInt(item.pickupDelay());
                out.writeInt(item.health());
                out.writeInt(item.despawnRate());
            }
            case FallingBlock fallingBlock -> {
                out.writeInt(fallingBlock.state());
                out.writeInt(fallingBlock.time());
                out.writeBoolean(fallingBlock.dropItem());
                out.writeBoolean(fallingBlock.cancelDrop());
                out.writeBoolean(fallingBlock.hurtEntities());
                out.writeFloat(fallingBlock.fallDamagePerDistance());
                out.writeInt(fallingBlock.fallDamageMax());
                writePos(out, fallingBlock.startPos());
            }
            case PrimedTnt tnt -> {
                out.writeInt(tnt.fuse());
                out.writeFloat(tnt.explosionPower());
            }
            case SmallFireball fireball -> out.writeDouble(fireball.accelerationPower());
            case Arrow arrow -> {
                out.writeBoolean(arrow.inGround());
                out.writeInt(arrow.inGroundTime());
                out.writeInt(arrow.life());
                out.writeInt(arrow.shakeTime());
                out.writeInt(arrow.lastState());
                out.writeByte(arrow.pickup());
                writeItem(out, arrow.pickupItem());
            }
            case Thrown thrown -> writeItem(out, thrown.item());
            case WindCharge windCharge -> {
                out.writeDouble(windCharge.accelerationPower());
                out.writeInt(windCharge.noDeflectTicks());
            }
        }
        if (entity.kind() instanceof ProjectileKind projectile) out.writeBoolean(projectile.hasBeenShot());
    }

    private static void writeItem(DataOutputStream out, Item item) throws IOException {
        writeString(out, item.id());
        out.writeInt(item.count());
        writeString(out, item.components());
    }

    static void writeString(DataOutputStream out, String string) throws IOException {
        byte[] bytes = string.getBytes(StandardCharsets.UTF_8);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    static void writeUuid(DataOutputStream out, UUID uuid) throws IOException {
        out.writeLong(uuid.getMostSignificantBits());
        out.writeLong(uuid.getLeastSignificantBits());
    }

    private static void writePos(DataOutputStream out, BlockPos pos) throws IOException {
        out.writeInt(pos.getX());
        out.writeInt(pos.getY());
        out.writeInt(pos.getZ());
    }

    private static void writeVec(DataOutputStream out, Vec3 vec) throws IOException {
        out.writeDouble(vec.x);
        out.writeDouble(vec.y);
        out.writeDouble(vec.z);
    }

    private static <T> void writeList(DataOutputStream out, List<T> list, Writer<T> writer) throws IOException {
        out.writeInt(list.size());
        for (T element : list) {
            writer.write(out, element);
        }
    }

    static Snapshot read(DataInputStream in) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("Not a region snapshot");
        int version = in.readUnsignedShort();
        if (version != VERSION) throw new IOException("Unsupported snapshot version " + version);
        BlockPos min = readPos(in);
        int sizeX = in.readInt();
        int sizeY = in.readInt();
        int sizeZ = in.readInt();
        long gameTime = in.readLong();
        int serverTick = in.readInt();
        long subTickCount = in.readLong();
        int nextEntityId = in.readInt();
        boolean doTileDrops = in.readBoolean();
        boolean waterSourceConversion = in.readBoolean();
        boolean lavaSourceConversion = in.readBoolean();
        int maxChainedNeighborUpdates = in.readInt();
        ServerConfig config = new ServerConfig(in.readBoolean(), in.readBoolean(), in.readDouble(), in.readBoolean(), in.readInt());
        boolean itemSpawns = in.readBoolean();
        List<BoundingBox> protectedBoxes = readList(in, i -> BoundingBox.fromCorners(readPos(i), readPos(i)));
        long dayTime = in.readLong();
        boolean daylightCycle = in.readBoolean();
        boolean naturalDimension = in.readBoolean();
        List<String> palette = readList(in, Snapshot::readString);
        int[] blocks = readBlocks(in, Math.multiplyExact(Math.multiplyExact(sizeX, sizeY), sizeZ));
        return new Snapshot(min, sizeX, sizeY, sizeZ, gameTime, serverTick, subTickCount, nextEntityId, doTileDrops,
                waterSourceConversion, lavaSourceConversion, maxChainedNeighborUpdates, config,
                new Rules(protectedBoxes, itemSpawns), dayTime, daylightCycle, naturalDimension, palette, blocks,
                readList(in, Snapshot::readBlockEntity),
                readList(in, Snapshot::readTick),
                readList(in, Snapshot::readTick),
                readList(in, i -> new BlockEvent(readPos(i), readString(i), i.readInt(), i.readInt())),
                readList(in, i -> new TorchToggle(readPos(i), i.readLong())),
                readList(in, Snapshot::readEntity),
                readList(in, i -> new ItemFrame(readPos(i), i.readUnsignedByte(), readItem(i), i.readUnsignedByte(), i.readBoolean())));
    }

    private static int[] readBlocks(DataInputStream in, int volume) throws IOException {
        int[] blocks = new int[volume];
        int runs = in.readInt();
        int filled = 0;
        for (int run = 0; run < runs; run++) {
            int state = in.readInt();
            int length = in.readInt();
            if (length < 0 || length > volume - filled) throw new IOException("Block runs exceed the region");
            Arrays.fill(blocks, filled, filled + length, state);
            filled += length;
        }
        if (filled != volume) throw new IOException("Block runs do not cover the region");
        return blocks;
    }

    private static BlockEntity readBlockEntity(DataInputStream in) throws IOException {
        int kind = in.readUnsignedByte();
        BlockPos pos = readPos(in);
        return switch (kind) {
            case 0 -> new MovingPiston(pos, in.readInt(), in.readUnsignedByte(), in.readBoolean(), in.readBoolean(), in.readFloat(), in.readFloat(), in.readLong());
            case 1 -> new Comparator(pos, in.readInt());
            case 2 -> new Container(pos, readList(in, Snapshot::readItem), in.readInt(), in.readLong());
            case 3 -> new Lectern(pos, readItem(in), in.readInt());
            case 4 -> new Furnace(pos, readList(in, Snapshot::readItem), in.readInt(), in.readInt(), in.readInt(), in.readInt(),
                    readList(in, i -> new RecipeUse(readString(i), i.readInt())));
            case 5 -> new BrewingStand(pos, readList(in, Snapshot::readItem), in.readInt(), in.readInt());
            case 6 -> new Jukebox(pos, readItem(in), in.readBoolean() ? in.readLong() : null);
            case 7 -> new DecoratedPot(pos, readItem(in));
            case 8 -> new ChiseledBookshelf(pos, readList(in, Snapshot::readItem), in.readInt());
            case 9 -> new Crafter(pos, readList(in, Snapshot::readItem), in.readInt(), readList(in, DataInputStream::readInt), in.readBoolean());
            case 10 -> new CommandBlock(pos, in.readInt(), in.readBoolean(), in.readBoolean(), in.readBoolean());
            case 11 -> {
                int lastVibrationFrequency = in.readInt();
                Integer rangeOverride = in.readBoolean() ? in.readInt() : null;
                int warningLevel = in.readInt();
                Vibration current = in.readBoolean() ? readVibration(in) : null;
                int travelTime = in.readInt();
                Vibration selector = null;
                long selectorTick = 0;
                if (in.readBoolean()) {
                    selector = readVibration(in);
                    selectorTick = in.readLong();
                }
                yield new Sculk(pos, lastVibrationFrequency, rangeOverride, warningLevel, current, travelTime, selector, selectorTick);
            }
            default -> throw new IOException("Unknown block entity kind " + kind);
        };
    }

    private static Vibration readVibration(DataInputStream in) throws IOException {
        String event = readString(in);
        float distance = in.readFloat();
        Vec3 pos = readVec(in);
        int source = in.readUnsignedByte();
        return switch (source) {
            case SOURCE_NONE, SOURCE_PLAYER -> new Vibration(event, distance, pos, source, 0, false);
            case SOURCE_ENTITY -> new Vibration(event, distance, pos, source, in.readInt(), in.readBoolean());
            default -> throw new IOException("Unknown vibration source " + source);
        };
    }

    private static Tick readTick(DataInputStream in) throws IOException {
        return new Tick(readPos(in), readString(in), in.readLong(), in.readByte(), in.readLong());
    }

    private static Entity readEntity(DataInputStream in) throws IOException {
        int type = in.readUnsignedByte();
        int id = in.readInt();
        Vec3 pos = readVec(in);
        Vec3 oldPos = readVec(in);
        Vec3 delta = readVec(in);
        double minX = in.readDouble();
        double minY = in.readDouble();
        double minZ = in.readDouble();
        double maxX = in.readDouble();
        double maxY = in.readDouble();
        double maxZ = in.readDouble();
        double fallDistance = in.readDouble();
        double waterHeight = in.readDouble();
        double lavaHeight = in.readDouble();
        int tickCount = in.readInt();
        int remainingFireTicks = in.readInt();
        int flags = in.readUnsignedByte();
        boolean temporarilyActive = in.readBoolean();
        boolean preserveMotion = in.readBoolean();
        BlockPos supportingBlock = in.readBoolean() ? readPos(in) : null;
        long activatedTick = in.readLong();
        long activatedImmunityTick = in.readLong();
        List<Movement> movements = readList(in, i -> new Movement(readVec(i), readVec(i), i.readBoolean()));
        Vec3 stuckSpeedMultiplier = readVec(in);
        Vec3 pistonDeltas = readVec(in);
        long pistonDeltasGameTime = in.readLong();
        EntityKind kind = switch (type) {
            case 0 -> new ItemEntity(readItem(in), in.readInt(), in.readInt(), in.readInt(), in.readInt());
            case 1 -> new FallingBlock(in.readInt(), in.readInt(), in.readBoolean(), in.readBoolean(), in.readBoolean(), in.readFloat(), in.readInt(), readPos(in));
            case 2 -> new PrimedTnt(in.readInt(), in.readFloat());
            case 3 -> new SmallFireball(in.readDouble(), in.readBoolean());
            case 4, 5 -> new Arrow(type == 5, in.readBoolean(), in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readUnsignedByte(), readItem(in), in.readBoolean());
            case 6, 7 -> new Thrown(type == 7, readItem(in), in.readBoolean());
            case 8 -> new WindCharge(in.readDouble(), in.readInt(), in.readBoolean());
            default -> throw new IOException("Unknown entity type " + type);
        };
        return new Entity(id, pos, oldPos, delta, minX, minY, minZ, maxX, maxY, maxZ, fallDistance, waterHeight,
                lavaHeight, tickCount, remainingFireTicks, flags, temporarilyActive, preserveMotion, supportingBlock, activatedTick,
                activatedImmunityTick, movements, stuckSpeedMultiplier, pistonDeltas, pistonDeltasGameTime, kind);
    }

    private static Item readItem(DataInputStream in) throws IOException {
        return new Item(readString(in), in.readInt(), readString(in));
    }

    static String readString(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0) throw new IOException("Negative string length");
        return new String(in.readNBytes(length), StandardCharsets.UTF_8);
    }

    static UUID readUuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    static BlockPos readPos(DataInputStream in) throws IOException {
        return new BlockPos(in.readInt(), in.readInt(), in.readInt());
    }

    private static Vec3 readVec(DataInputStream in) throws IOException {
        return new Vec3(in.readDouble(), in.readDouble(), in.readDouble());
    }

    private static <T> List<T> readList(DataInputStream in, Reader<T> reader) throws IOException {
        int size = in.readInt();
        if (size < 0) throw new IOException("Negative list length");
        List<T> list = new ArrayList<>(Math.min(size, 1024));
        for (int i = 0; i < size; i++) {
            list.add(reader.read(in));
        }
        return list;
    }

    @FunctionalInterface
    private interface Writer<T> {

        void write(DataOutputStream out, T value) throws IOException;
    }

    @FunctionalInterface
    private interface Reader<T> {

        T read(DataInputStream in) throws IOException;
    }
}
