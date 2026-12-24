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

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityFluidInteraction;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.entity.projectile.arrow.SpectralArrow;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEgg;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.BlockEntityTypes;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.ChiseledBookShelfBlockEntity;
import net.minecraft.world.level.block.entity.CommandBlockEntity;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.DecoratedPotBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.entity.SculkSensorBlockEntity;
import net.minecraft.world.level.block.entity.SculkShriekerBlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gameevent.vibrations.VibrationInfo;
import net.minecraft.world.level.gameevent.vibrations.VibrationSystem;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.ScheduledTick;
import net.minecraft.world.ticks.TickPriority;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityRemoveEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Replaces the tick state of a region with a result, on the main thread between two ticks
 * (SNAPSHOT.md, "Loading a result").
 */
public final class SnapshotLoader {

    private static final int BLOCK_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;

    private final ServerLevel level;
    private final BoundingBox box;
    private final Snapshot result;
    private final ComponentJson components;
    private final long gameShift;
    private final long serverShift;
    private BlockState[] palette;
    // The loaded entities by snapshot id, for vibration sources
    private final Map<Integer, Entity> entitiesById = new HashMap<>();

    private SnapshotLoader(ServerLevel level, BoundingBox box, Snapshot result) {
        this.level = level;
        this.box = box;
        this.result = result;
        this.components = new ComponentJson(level.registryAccess());
        this.gameShift = level.getGameTime() - result.gameTime();
        this.serverShift = MinecraftServer.currentTick - result.serverTick();
    }

    /** Throws IllegalArgumentException before changing anything if the result does not fit the region or the server */
    public static void load(ServerLevel level, BoundingBox box, Snapshot result) {
        new SnapshotLoader(level, box, result).load();
    }

    private record PendingTick(boolean fluid, Object type, BlockPos pos, long triggerTick, TickPriority priority, long subTickOrder) {
    }

    private record PendingBlockEvent(BlockPos pos, Block block, int paramA, int paramB) {
    }

    private void load() {
        if (!result.min().equals(new BlockPos(box.minX(), box.minY(), box.minZ())) || result.sizeX() != box.getXSpan()
                || result.sizeY() != box.getYSpan() || result.sizeZ() != box.getZSpan()) {
            throw new IllegalArgumentException("The result does not cover the region");
        }

        // Resolve everything first, a broken result must not leave a half loaded region
        palette = new BlockState[result.palette().size()];
        for (int i = 0; i < palette.length; i++) {
            palette[i] = parseState(result.palette().get(i));
        }
        for (int state : result.blocks()) {
            stateAt(state);
        }
        // Entities first: vibrations in sculk block entities refer to them
        List<Entity> entities = new ArrayList<>(result.entities().size());
        for (Snapshot.Entity data : result.entities()) {
            Entity entity = entity(data);
            entities.add(entity);
            entitiesById.put(data.id(), entity);
        }
        List<BlockEntity> blockEntities = new ArrayList<>(result.blockEntities().size());
        for (Snapshot.BlockEntity blockEntity : result.blockEntities()) {
            blockEntities.add(blockEntity(blockEntity));
        }
        List<PendingTick> ticks = new ArrayList<>();
        for (Snapshot.Tick tick : result.blockTicks()) {
            ticks.add(pendingTick(tick, false, BuiltInRegistries.BLOCK.getOptional(Identifier.parse(tick.type()))));
        }
        for (Snapshot.Tick tick : result.fluidTicks()) {
            ticks.add(pendingTick(tick, true, BuiltInRegistries.FLUID.getOptional(Identifier.parse(tick.type()))));
        }
        List<PendingBlockEvent> blockEvents = new ArrayList<>(result.blockEvents().size());
        for (Snapshot.BlockEvent event : result.blockEvents()) {
            Block block = BuiltInRegistries.BLOCK.getOptional(Identifier.parse(event.block()))
                    .orElseThrow(() -> new IllegalArgumentException("Unknown block " + event.block()));
            blockEvents.add(new PendingBlockEvent(event.pos(), block, event.paramA(), event.paramB()));
        }

        // 1. Remove the simulated state, players, item frames and visual entities stay
        for (Entity entity : SnapshotCapture.entitiesIn(level, box)) {
            if (SnapshotCapture.isCaptured(entity)) entity.discard(EntityRemoveEvent.Cause.PLUGIN);
        }
        level.getBlockTicks().clearArea(box);
        level.getFluidTicks().clearArea(box);
        level.blockEvents.removeIf(event -> box.isInside(event.pos()));
        if (level.redstoneUpdateInfos != null) level.redstoneUpdateInfos.removeIf(toggle -> box.isInside(toggle.pos));
        List<BlockPos> removed = new ArrayList<>();
        for (LevelChunk chunk : SnapshotCapture.chunksIn(level, box)) {
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                if (box.isInside(blockEntity.getBlockPos()) && SnapshotCapture.isTransferred(blockEntity)
                        && !SnapshotCapture.IN_PLACE.contains(blockEntity.getType())) {
                    removed.add(blockEntity.getBlockPos());
                }
            }
        }
        removed.forEach(level::removeBlockEntity);

        // 2. Blocks without updates, onPlace or drops
        int i = 0;
        for (int y = box.minY(); y <= box.maxY(); y++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int x = box.minX(); x <= box.maxX(); x++) {
                    BlockState state = palette[result.blocks()[i++]];
                    if (level.getChunk(x >> 4, z >> 4).getBlockState(x, y, z) != state) {
                        level.setBlock(new BlockPos(x, y, z), state, BLOCK_FLAGS);
                    }
                }
            }
        }

        // 3. Block entities in order, so their tickers are appended in that order. Removing first drops the ticker
        // setBlock may have created, which would otherwise be rebound in place. Decorated pots and command blocks
        // without tickers are updated in place, so they keep their sherds and command.
        for (BlockEntity blockEntity : blockEntities) {
            BlockEntity existing = level.getBlockEntity(blockEntity.getBlockPos());
            if (SnapshotCapture.IN_PLACE.contains(blockEntity.getType()) && existing != null && existing.getType() == blockEntity.getType()) {
                copyInPlace(blockEntity, existing);
                level.blockEntityChanged(existing.getBlockPos());
                continue;
            }
            level.removeBlockEntity(blockEntity.getBlockPos());
            level.setBlockEntity(blockEntity);
        }

        // 4.-6. Shifted ticks, renumbered from Paper's subTickCount in their order
        ticks.sort(Comparator.comparingLong(PendingTick::subTickOrder));
        for (PendingTick tick : ticks) {
            long subTickOrder = level.nextSubTickCount();
            if (tick.fluid()) {
                level.getFluidTicks().schedule(new ScheduledTick<>((Fluid) tick.type(), tick.pos(), tick.triggerTick(), tick.priority(), subTickOrder));
            } else {
                level.getBlockTicks().schedule(new ScheduledTick<>((Block) tick.type(), tick.pos(), tick.triggerTick(), tick.priority(), subTickOrder));
            }
        }
        for (PendingBlockEvent event : blockEvents) {
            level.blockEvent(event.pos(), event.block(), event.paramA(), event.paramB());
        }
        if (!result.torchToggles().isEmpty() && level.redstoneUpdateInfos == null) level.redstoneUpdateInfos = new ArrayDeque<>();
        for (Snapshot.TorchToggle toggle : result.torchToggles()) {
            level.redstoneUpdateInfos.add(new RedstoneTorchBlock.Toggle(toggle.pos(), toggle.when() + gameShift));
        }

        // 7. Entities in order with fresh ids. Loading is not a spawn: without a spawn reason, addEntity fires no spawn
        // events (EntitySpawnEvent, ItemSpawnEvent, ProjectileLaunchEvent) that plugins could cancel or act on.
        for (Entity entity : entities) {
            entity.spawnReason = CreatureSpawnEvent.SpawnReason.CUSTOM;
            level.addDuringTeleport(entity);
        }
    }

    private BlockState parseState(String state) {
        try {
            return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, state, false).blockState();
        } catch (CommandSyntaxException e) {
            throw new IllegalArgumentException("Unknown block state " + state, e);
        }
    }

    private BlockState stateAt(int index) {
        if (index < 0 || index >= palette.length) throw new IllegalArgumentException("Palette index out of range: " + index);
        return palette[index];
    }

    private BlockState stateAt(BlockPos pos) {
        if (!box.isInside(pos)) throw new IllegalArgumentException("Outside of the region: " + pos);
        return stateAt(result.blocks()[result.index(pos.getX() - box.minX(), pos.getY() - box.minY(), pos.getZ() - box.minZ())]);
    }

    private PendingTick pendingTick(Snapshot.Tick tick, boolean fluid, Optional<?> type) {
        if (type.isEmpty()) throw new IllegalArgumentException("Unknown tick type " + tick.type());
        if (!box.isInside(tick.pos())) throw new IllegalArgumentException("Tick outside of the region: " + tick.pos());
        return new PendingTick(fluid, type.get(), tick.pos(), tick.triggerTick() + gameShift, TickPriority.byValue(tick.priority()), tick.subTickOrder());
    }

    private BlockEntity blockEntity(Snapshot.BlockEntity data) {
        BlockPos pos = data.pos();
        BlockState state = stateAt(pos);
        BlockEntity blockEntity = switch (data) {
            case Snapshot.MovingPiston piston -> {
                PistonMovingBlockEntity entity = new PistonMovingBlockEntity(pos, state, stateAt(piston.movedState()),
                        Direction.from3DDataValue(piston.direction()), piston.extending(), piston.isSourcePiston());
                entity.progress = piston.progress();
                entity.progressO = piston.progressO();
                entity.lastTicked = piston.lastTicked() + gameShift;
                yield entity;
            }
            case Snapshot.Comparator comparator -> {
                ComparatorBlockEntity entity = new ComparatorBlockEntity(pos, state);
                entity.setOutputSignal(comparator.output());
                yield entity;
            }
            case Snapshot.Container container -> {
                BlockEntity entity = fill(newBlockEntity(pos, state, SnapshotCapture.CONTAINERS), container.slots());
                if (entity instanceof HopperBlockEntity hopper) {
                    hopper.cooldownTime = container.cooldownTime();
                    hopper.tickedGameTime = container.tickedGameTime() + gameShift;
                }
                yield entity;
            }
            case Snapshot.Lectern lectern -> {
                LecternBlockEntity entity = newBlockEntity(pos, state, BlockEntityTypes.LECTERN);
                // Without a level the book is not resolved and no page change is signalled. setPage clamps,
                // an empty lectern stays at page 0.
                ItemStack book = item(lectern.book());
                if (!book.isEmpty()) {
                    entity.setBook(book);
                    entity.setPage(lectern.page());
                }
                yield entity;
            }
            case Snapshot.Furnace furnace -> {
                AbstractFurnaceBlockEntity entity = fill(newBlockEntity(pos, state,
                        Set.of(BlockEntityTypes.FURNACE, BlockEntityTypes.BLAST_FURNACE, BlockEntityTypes.SMOKER)), furnace.slots());
                entity.cookingTimer = furnace.cookingTimeSpent();
                entity.cookingTotalTime = furnace.cookingTotalTime();
                entity.litTimeRemaining = furnace.litTimeRemaining();
                entity.litTotalTime = furnace.litTotalTime();
                for (Snapshot.RecipeUse use : furnace.recipesUsed()) {
                    entity.recipesUsed.put(ResourceKey.create(Registries.RECIPE, Identifier.parse(use.recipe())), use.count());
                }
                yield entity;
            }
            case Snapshot.BrewingStand brewingStand -> {
                BrewingStandBlockEntity entity = fill(newBlockEntity(pos, state, BlockEntityTypes.BREWING_STAND), brewingStand.slots());
                entity.brewTime = brewingStand.brewTime();
                entity.fuel = brewingStand.fuel();
                // As BrewingStandBlockEntity.loadAdditional: the brew finishes with the ingredient it started with
                if (entity.brewTime > 0) entity.ingredient = entity.getItem(3).getItem();
                yield entity;
            }
            case Snapshot.Jukebox jukebox -> {
                JukeboxBlockEntity entity = newBlockEntity(pos, state, BlockEntityTypes.JUKEBOX);
                Long ticks = jukebox.ticksSinceSongStarted();
                entity.setSongItemWithoutPlaying(item(jukebox.record()), ticks == null ? 0 : ticks);
                if (ticks == null) entity.getSongPlayer().song = null;
                yield entity;
            }
            case Snapshot.DecoratedPot pot -> {
                DecoratedPotBlockEntity entity = newBlockEntity(pos, state, BlockEntityTypes.DECORATED_POT);
                entity.item = item(pot.item());
                yield entity;
            }
            case Snapshot.ChiseledBookshelf bookshelf -> {
                ChiseledBookShelfBlockEntity entity = fill(newBlockEntity(pos, state, BlockEntityTypes.CHISELED_BOOKSHELF), bookshelf.slots());
                entity.lastInteractedSlot = bookshelf.lastInteractedSlot();
                yield entity;
            }
            case Snapshot.Crafter crafter -> {
                CrafterBlockEntity entity = fill(newBlockEntity(pos, state, BlockEntityTypes.CRAFTER), crafter.slots());
                entity.craftingTicksRemaining = crafter.craftingTicksRemaining();
                for (int slot : crafter.disabledSlots()) {
                    if (slot < 0 || slot >= entity.getContainerSize() || !entity.getItem(slot).isEmpty()) {
                        throw new IllegalArgumentException("Cannot disable crafter slot " + slot + " at " + pos);
                    }
                    entity.setSlotState(slot, false);
                }
                entity.setTriggered(crafter.triggered());
                yield entity;
            }
            case Snapshot.Sculk sculk -> {
                BlockEntity entity = newBlockEntity(pos, state, Set.of(BlockEntityTypes.SCULK_SENSOR,
                        BlockEntityTypes.CALIBRATED_SCULK_SENSOR, BlockEntityTypes.SCULK_SHRIEKER));
                VibrationSystem.Data vibrations = ((VibrationSystem) entity).getVibrationData();
                vibrations.setCurrentVibration(sculk.current() == null ? null : vibration(sculk.current()));
                vibrations.setTravelTimeInTicks(sculk.travelTime());
                if (sculk.selector() != null) {
                    vibrations.getSelectionStrategy().addCandidate(vibration(sculk.selector()), sculk.selectorTick() + gameShift);
                }
                // As VibrationSystem.Data.CODEC: the particle of a vibration in flight is sent again
                vibrations.setReloadVibrationParticle(true);
                if (entity instanceof SculkSensorBlockEntity sensor) {
                    sensor.setLastVibrationFrequency(sculk.lastVibrationFrequency());
                    sensor.rangeOverride = sculk.rangeOverride();
                } else {
                    ((SculkShriekerBlockEntity) entity).warningLevel = sculk.warningLevel();
                }
                yield entity;
            }
            case Snapshot.CommandBlock command -> {
                // The fallback if the server has no command block here: it has no command
                CommandBlockEntity entity = newBlockEntity(pos, state, BlockEntityTypes.COMMAND_BLOCK);
                entity.getCommandBlock().setSuccessCount(command.successCount());
                entity.powered = command.powered();
                entity.auto = command.auto();
                entity.conditionMet = command.conditionMet();
                yield entity;
            }
        };
        if (!blockEntity.getType().isValid(state)) throw new IllegalArgumentException("Block entity does not fit the block at " + pos);
        return blockEntity;
    }

    /**
     * The source is the loaded entity with that snapshot id. Gone entities and players (the service does not know which
     * one) load as no source.
     */
    private VibrationInfo vibration(Snapshot.Vibration data) {
        Holder<GameEvent> event = BuiltInRegistries.GAME_EVENT.get(Identifier.parse(data.event()))
                .orElseThrow(() -> new IllegalArgumentException("Unknown game event " + data.event()));
        if (!(data.distance() >= 0) || !Double.isFinite(data.pos().x) || !Double.isFinite(data.pos().y) || !Double.isFinite(data.pos().z)) {
            throw new IllegalArgumentException("Invalid vibration " + data);
        }
        Entity source = data.source() == Snapshot.SOURCE_ENTITY ? entitiesById.get(data.sourceId()) : null;
        return new VibrationInfo(event, data.distance(), data.pos(), source);
    }

    private void copyInPlace(BlockEntity from, BlockEntity to) {
        switch (from) {
            case DecoratedPotBlockEntity pot -> ((DecoratedPotBlockEntity) to).item = pot.item;
            case CommandBlockEntity command -> {
                CommandBlockEntity target = (CommandBlockEntity) to;
                target.getCommandBlock().setSuccessCount(command.getCommandBlock().getSuccessCount());
                target.powered = command.powered;
                target.auto = command.auto;
                target.conditionMet = command.conditionMet;
            }
            default -> throw new IllegalStateException("Not updated in place: " + from.getType());
        }
    }

    private <T extends BlockEntity> T newBlockEntity(BlockPos pos, BlockState state, BlockEntityType<?> type) {
        return newBlockEntity(pos, state, Set.of(type));
    }

    @SuppressWarnings("unchecked")
    private <T extends BlockEntity> T newBlockEntity(BlockPos pos, BlockState state, Set<BlockEntityType<?>> types) {
        BlockEntity blockEntity = state.getBlock() instanceof EntityBlock block ? block.newBlockEntity(pos, state) : null;
        if (blockEntity == null || !types.contains(blockEntity.getType())) {
            throw new IllegalArgumentException("Block entity does not fit the block at " + pos);
        }
        return (T) blockEntity;
    }

    // Filled before it has a level: Container.setItem would update comparators through setChanged otherwise
    private <T extends BlockEntity> T fill(T blockEntity, List<Snapshot.Item> slots) {
        Container container = (Container) blockEntity;
        if (container.getContainerSize() != slots.size()) throw new IllegalArgumentException("Wrong slot count at " + blockEntity.getBlockPos());
        for (int slot = 0; slot < slots.size(); slot++) {
            ItemStack stack = item(slots.get(slot));
            // ChiseledBookShelfBlockEntity.setItem removes from the slot for an empty stack, a new one is empty already
            if (!stack.isEmpty()) container.setItem(slot, stack);
        }
        return blockEntity;
    }

    private ItemStack item(Snapshot.Item data) {
        if (data.id().isEmpty()) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.getOptional(Identifier.parse(data.id()))
                .orElseThrow(() -> new IllegalArgumentException("Unknown item " + data.id()));
        return new ItemStack(item.builtInRegistryHolder(), data.count(), components.decode(data.components()));
    }

    private Entity entity(Snapshot.Entity data) {
        Entity entity = switch (data.kind()) {
            case Snapshot.ItemEntity kind -> {
                ItemEntity item = new ItemEntity(EntityTypes.ITEM, level);
                item.setItem(item(kind.item()));
                item.age = kind.age();
                item.pickupDelay = kind.pickupDelay();
                item.health = kind.health();
                item.despawnRate = kind.despawnRate();
                yield item;
            }
            case Snapshot.FallingBlock kind -> {
                FallingBlockEntity fallingBlock = new FallingBlockEntity(EntityTypes.FALLING_BLOCK, level);
                fallingBlock.blockState = stateAt(kind.state());
                fallingBlock.time = kind.time();
                fallingBlock.dropItem = kind.dropItem();
                fallingBlock.cancelDrop = kind.cancelDrop();
                fallingBlock.hurtEntities = kind.hurtEntities();
                fallingBlock.fallDamagePerDistance = kind.fallDamagePerDistance();
                fallingBlock.fallDamageMax = kind.fallDamageMax();
                fallingBlock.setStartPos(kind.startPos());
                yield fallingBlock;
            }
            case Snapshot.PrimedTnt kind -> {
                PrimedTnt tnt = new PrimedTnt(EntityTypes.TNT, level);
                tnt.setFuse(kind.fuse());
                tnt.explosionPower = kind.explosionPower();
                yield tnt;
            }
            case Snapshot.SmallFireball kind -> {
                SmallFireball fireball = new SmallFireball(EntityTypes.SMALL_FIREBALL, level);
                fireball.accelerationPower = kind.accelerationPower();
                yield fireball;
            }
            case Snapshot.Arrow kind -> {
                AbstractArrow arrow = kind.spectral() ? new SpectralArrow(EntityTypes.SPECTRAL_ARROW, level) : new Arrow(EntityTypes.ARROW, level);
                // Before the common fields: setInGround shakes the arrow unless it is in its first tick
                arrow.setInGround(kind.inGround());
                arrow.inGroundTime = kind.inGroundTime();
                arrow.life = kind.life();
                arrow.lastState = kind.lastState() < 0 ? null : stateAt(kind.lastState());
                arrow.pickup = switch (kind.pickup()) {
                    case Snapshot.PICKUP_DISALLOWED -> AbstractArrow.Pickup.DISALLOWED;
                    case Snapshot.PICKUP_ALLOWED -> AbstractArrow.Pickup.ALLOWED;
                    case Snapshot.PICKUP_CREATIVE_ONLY -> AbstractArrow.Pickup.CREATIVE_ONLY;
                    default -> throw new IllegalArgumentException("Unknown arrow pickup " + kind.pickup());
                };
                arrow.setPickupItemStack(item(kind.pickupItem()));
                yield arrow;
            }
            case Snapshot.Thrown kind -> {
                ThrowableItemProjectile thrown = kind.egg() ? new ThrownEgg(EntityTypes.EGG, level) : new Snowball(EntityTypes.SNOWBALL, level);
                thrown.setItem(item(kind.item()));
                yield thrown;
            }
            case Snapshot.WindCharge kind -> {
                WindCharge windCharge = new WindCharge(EntityTypes.WIND_CHARGE, level);
                windCharge.accelerationPower = kind.accelerationPower();
                windCharge.noDeflectTicks = kind.noDeflectTicks();
                yield windCharge;
            }
        };

        entity.setPos(data.pos());
        entity.setBoundingBox(new AABB(data.minX(), data.minY(), data.minZ(), data.maxX(), data.maxY(), data.maxZ()));
        entity.xo = entity.xOld = data.oldPos().x;
        entity.yo = entity.yOld = data.oldPos().y;
        entity.zo = entity.zOld = data.oldPos().z;
        entity.setDeltaMovement(data.delta());
        entity.fallDistance = data.fallDistance();
        setFluidHeight(entity, Fluids.WATER, data.waterHeight());
        setFluidHeight(entity, Fluids.LAVA, data.lavaHeight());
        entity.tickCount = data.tickCount();
        entity.setRemainingFireTicks(data.remainingFireTicks());
        entity.onGround = data.flag(Snapshot.ON_GROUND);
        entity.horizontalCollision = data.flag(Snapshot.HORIZONTAL_COLLISION);
        entity.verticalCollision = data.flag(Snapshot.VERTICAL_COLLISION);
        entity.verticalCollisionBelow = data.flag(Snapshot.VERTICAL_COLLISION_BELOW);
        entity.onGroundNoBlocks = data.flag(Snapshot.ON_GROUND_NO_BLOCKS);
        entity.noPhysics = data.flag(Snapshot.NO_PHYSICS);
        entity.firstTick = data.flag(Snapshot.FIRST_TICK);
        entity.wasTouchingWater = data.flag(Snapshot.WAS_TOUCHING_WATER);
        entity.isTemporarilyActive = data.temporarilyActive();
        entity.mainSupportingBlockPos = Optional.ofNullable(data.supportingBlock());
        entity.activatedTick = data.activatedTick() + serverShift;
        entity.activatedImmunityTick = data.activatedImmunityTick() + serverShift;
        entity.movementThisTick.clear();
        for (Snapshot.Movement movement : data.movements()) {
            // The snapshot does not carry the movement before collisions, it only decides the order of the axes
            Optional<Vec3> axisOrder = movement.axisIndependent() ? Optional.of(movement.to().subtract(movement.from())) : Optional.empty();
            entity.movementThisTick.add(new Entity.Movement(movement.from(), movement.to(), axisOrder));
        }
        entity.stuckSpeedMultiplier = data.stuckSpeedMultiplier();
        entity.pistonDeltas[0] = data.pistonDeltas().x;
        entity.pistonDeltas[1] = data.pistonDeltas().y;
        entity.pistonDeltas[2] = data.pistonDeltas().z;
        entity.pistonDeltasGameTime = data.pistonDeltasGameTime() + gameShift;
        if (entity instanceof AbstractArrow arrow) arrow.shakeTime = ((Snapshot.Arrow) data.kind()).shakeTime();
        if (data.kind() instanceof Snapshot.ProjectileKind projectile) ((Projectile) entity).hasBeenShot = projectile.hasBeenShot();
        return entity;
    }

    // A new entity has no trackers yet
    private static void setFluidHeight(Entity entity, Fluid fluid, double height) {
        if (height == 0) return;
        EntityFluidInteraction.Tracker tracker = new EntityFluidInteraction.Tracker(fluid.builtInRegistryHolder());
        tracker.height = height;
        entity.fluidInteraction.fluidTrackers.add(tracker);
    }
}
