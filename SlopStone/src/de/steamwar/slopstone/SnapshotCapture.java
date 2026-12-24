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

import io.papermc.paper.configuration.GlobalConfiguration;
import io.papermc.paper.configuration.WorldConfiguration;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.entity.projectile.arrow.SpectralArrow;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrowableItemProjectile;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEgg;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.block.Block;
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
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gameevent.vibrations.VibrationInfo;
import net.minecraft.world.level.gameevent.vibrations.VibrationSelector;
import net.minecraft.world.level.gameevent.vibrations.VibrationSystem;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.ScheduledTick;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** Reads the tick state of a region from Paper, on the main thread between two ticks */
public final class SnapshotCapture {

    /** Block entities sent as containers (SNAPSHOT.md, "Block entities") */
    static final Set<BlockEntityType<?>> CONTAINERS = Set.of(BlockEntityTypes.CHEST, BlockEntityTypes.TRAPPED_CHEST,
            BlockEntityTypes.BARREL, BlockEntityTypes.SHULKER_BOX, BlockEntityTypes.HOPPER, BlockEntityTypes.DISPENSER,
            BlockEntityTypes.DROPPER);

    /** Block entities sent with their own data. The loader updates the in-place ones instead of replacing them. */
    static final Set<BlockEntityType<?>> OWN_DATA = Set.of(BlockEntityTypes.LECTERN, BlockEntityTypes.FURNACE,
            BlockEntityTypes.BLAST_FURNACE, BlockEntityTypes.SMOKER, BlockEntityTypes.BREWING_STAND, BlockEntityTypes.JUKEBOX,
            BlockEntityTypes.DECORATED_POT, BlockEntityTypes.CHISELED_BOOKSHELF, BlockEntityTypes.CRAFTER,
            BlockEntityTypes.COMMAND_BLOCK, BlockEntityTypes.SCULK_SENSOR, BlockEntityTypes.CALIBRATED_SCULK_SENSOR,
            BlockEntityTypes.SCULK_SHRIEKER);

    /** Decorated pots keep their sherds, command blocks their command */
    static final Set<BlockEntityType<?>> IN_PLACE = Set.of(BlockEntityTypes.DECORATED_POT, BlockEntityTypes.COMMAND_BLOCK);

    private final ServerLevel level;
    private final BoundingBox box;
    private final Map<BlockState, Integer> paletteIndex = new IdentityHashMap<>();
    private final List<String> palette = new ArrayList<>();
    private final ComponentJson components;

    private SnapshotCapture(ServerLevel level, BoundingBox box) {
        this.level = level;
        this.box = box;
        this.components = new ComponentJson(level.registryAccess());
    }

    /**
     * Why a region cannot be captured. ENTITY carries the entity type as detail, the others none.
     */
    public record Refusal(Reason reason, String detail) {

        public enum Reason {
            REDSTONE,
            ENTITY,
            INCENDIARY,
            DAYLIGHT_DETECTOR
        }
    }

    private static final Set<EntityType<?>> SIMULATED = Set.of(EntityTypes.ITEM, EntityTypes.FALLING_BLOCK, EntityTypes.TNT,
            EntityTypes.SMALL_FIREBALL, EntityTypes.ARROW, EntityTypes.SPECTRAL_ARROW, EntityTypes.SNOWBALL, EntityTypes.EGG,
            EntityTypes.WIND_CHARGE);

    static boolean isSimulated(Entity entity) {
        return SIMULATED.contains(entity.getType());
    }

    /**
     * Arrows the service cannot simulate, it simulates them as dispensers shoot them: critical, piercing or without
     * physics. They are left out of the snapshot and stay untouched on load.
     */
    static boolean isIgnored(Entity entity) {
        return entity instanceof AbstractArrow arrow && (arrow.isCritArrow() || arrow.getPierceLevel() > 0 || arrow.isNoPhysics());
    }

    /** Entities the snapshot carries and loading replaces */
    static boolean isCaptured(Entity entity) {
        return isSimulated(entity) && !isIgnored(entity);
    }

    /** How many entities in the box capture leaves out (isIgnored) */
    public static int ignored(ServerLevel level, BoundingBox box) {
        return (int) entitiesIn(level, box).stream().filter(SnapshotCapture::isIgnored).count();
    }

    static boolean isTransferred(BlockEntity blockEntity) {
        return blockEntity instanceof PistonMovingBlockEntity || blockEntity instanceof ComparatorBlockEntity
                || CONTAINERS.contains(blockEntity.getType()) || OWN_DATA.contains(blockEntity.getType());
    }

    /** Entities whose position is in the box, in the order of ServerLevel.entityTickList */
    static List<Entity> entitiesIn(ServerLevel level, BoundingBox box) {
        List<Entity> entities = new ArrayList<>();
        level.entityTickList.forEach(entity -> {
            if (!entity.isRemoved() && contains(box, entity.position())) entities.add(entity);
        });
        return entities;
    }

    static boolean contains(BoundingBox box, Vec3 pos) {
        return pos.x >= box.minX() && pos.x < box.maxX() + 1
                && pos.y >= box.minY() && pos.y < box.maxY() + 1
                && pos.z >= box.minZ() && pos.z < box.maxZ() + 1;
    }

    static List<LevelChunk> chunksIn(ServerLevel level, BoundingBox box) {
        List<LevelChunk> chunks = new ArrayList<>();
        for (int chunkX = box.minX() >> 4; chunkX <= box.maxX() >> 4; chunkX++) {
            for (int chunkZ = box.minZ() >> 4; chunkZ <= box.maxZ() >> 4; chunkZ++) {
                chunks.add(level.getChunk(chunkX, chunkZ));
            }
        }
        return chunks;
    }

    /** Null if the region can be submitted */
    public static Refusal refusal(ServerLevel level, BoundingBox box) {
        if (level.paperConfig().misc.redstoneImplementation != WorldConfiguration.Misc.RedstoneImplementation.EIGENCRAFT) {
            return new Refusal(Refusal.Reason.REDSTONE, null);
        }
        for (Entity entity : entitiesIn(level, box)) {
            if (entity instanceof Player || entity instanceof Display || entity instanceof Marker || entity instanceof Interaction || entity instanceof ItemFrame) continue;
            if (!isSimulated(entity)) return new Refusal(Refusal.Reason.ENTITY, EntityType.getKey(entity.getType()).getPath());
            if (entity instanceof PrimedTnt tnt && tnt.isIncendiary) return new Refusal(Refusal.Reason.INCENDIARY, null);
        }
        for (LevelChunk chunk : chunksIn(level, box)) {
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                if (blockEntity.getType() == BlockEntityTypes.DAYLIGHT_DETECTOR && box.isInside(blockEntity.getBlockPos())) {
                    return new Refusal(Refusal.Reason.DAYLIGHT_DETECTOR, null);
                }
            }
        }
        return null;
    }

    /** rules: what plugins change about the region (Snapshot.Rules) */
    public static Snapshot capture(ServerLevel level, BoundingBox box, Snapshot.Rules rules) {
        return new SnapshotCapture(level, box).capture(rules);
    }

    private Snapshot capture(Snapshot.Rules rules) {
        List<LevelChunk> chunks = chunksIn(level, box);
        int[] blocks = blocks();
        List<Snapshot.BlockEntity> blockEntities = blockEntities(chunks);
        List<Snapshot.Tick> blockTicks = new ArrayList<>();
        List<Snapshot.Tick> fluidTicks = new ArrayList<>();
        for (LevelChunk chunk : chunks) {
            addTicks(blockTicks, (LevelChunkTicks<Block>) chunk.getBlockTicks(), block -> BuiltInRegistries.BLOCK.getKey(block).toString());
            addTicks(fluidTicks, (LevelChunkTicks<Fluid>) chunk.getFluidTicks(), fluid -> BuiltInRegistries.FLUID.getKey(fluid).toString());
        }

        List<Snapshot.BlockEvent> blockEvents = new ArrayList<>();
        for (BlockEventData event : level.blockEvents) {
            if (!box.isInside(event.pos())) continue;
            blockEvents.add(new Snapshot.BlockEvent(event.pos(), BuiltInRegistries.BLOCK.getKey(event.block()).toString(), event.paramA(), event.paramB()));
        }
        List<Snapshot.TorchToggle> torchToggles = new ArrayList<>();
        if (level.redstoneUpdateInfos != null) {
            for (RedstoneTorchBlock.Toggle toggle : level.redstoneUpdateInfos) {
                if (box.isInside(toggle.pos)) torchToggles.add(new Snapshot.TorchToggle(toggle.pos, toggle.when));
            }
        }

        List<Snapshot.Entity> entities = new ArrayList<>();
        List<Snapshot.ItemFrame> itemFrames = new ArrayList<>();
        for (Entity entity : entitiesIn(level, box)) {
            if (isCaptured(entity)) entities.add(entity(entity));
            if (entity instanceof ItemFrame frame) {
                itemFrames.add(new Snapshot.ItemFrame(frame.getPos().immutable(), frame.getDirection().get3DDataValue(),
                        item(frame.getItem()), frame.getRotation(), frame.fixed));
            }
        }

        GameRules gameRules = level.getGameRules();
        Snapshot.ServerConfig config = new Snapshot.ServerConfig(GlobalConfiguration.get().unsupportedSettings.allowHeadlessPistons,
                level.paperConfig().environment.optimizeExplosions, level.spigotConfig.itemMerge,
                level.paperConfig().entities.behavior.onlyMergeItemsHorizontally, level.spigotConfig.maxTntTicksPerTick);
        return new Snapshot(new BlockPos(box.minX(), box.minY(), box.minZ()), box.getXSpan(), box.getYSpan(), box.getZSpan(),
                level.getGameTime(), MinecraftServer.currentTick, level.subTickCount, ServerLevel.ENTITY_COUNTER.get() + 1,
                gameRules.get(GameRules.BLOCK_DROPS), gameRules.get(GameRules.WATER_SOURCE_CONVERSION),
                gameRules.get(GameRules.LAVA_SOURCE_CONVERSION), level.getServer().getMaxChainedNeighborUpdates(),
                config, rules, level.getDefaultClockTime(), gameRules.get(GameRules.ADVANCE_TIME), !level.dimensionType().hasFixedTime(),
                palette, blocks, blockEntities, blockTicks, fluidTicks, blockEvents, torchToggles, entities, itemFrames);
    }

    private int state(BlockState state) {
        return paletteIndex.computeIfAbsent(state, s -> {
            palette.add(BlockStateParser.serialize(s));
            return palette.size() - 1;
        });
    }

    private int[] blocks() {
        int sizeX = box.getXSpan();
        int sizeZ = box.getZSpan();
        int[] blocks = new int[sizeX * box.getYSpan() * sizeZ];
        int chunksX = (box.maxX() >> 4) - (box.minX() >> 4) + 1;
        int chunksZ = (box.maxZ() >> 4) - (box.minZ() >> 4) + 1;
        LevelChunk[] chunks = new LevelChunk[chunksX * chunksZ];
        int i = 0;
        for (int y = box.minY(); y <= box.maxY(); y++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int x = box.minX(); x <= box.maxX(); x++) {
                    int chunkIndex = ((x >> 4) - (box.minX() >> 4)) * chunksZ + (z >> 4) - (box.minZ() >> 4);
                    LevelChunk chunk = chunks[chunkIndex];
                    if (chunk == null) {
                        chunk = level.getChunk(x >> 4, z >> 4);
                        chunks[chunkIndex] = chunk;
                    }
                    blocks[i++] = state(chunk.getBlockState(x, y, z));
                }
            }
        }
        return blocks;
    }

    /** First the ticking ones in the order of Level.blockEntityTickers, then the others */
    private List<Snapshot.BlockEntity> blockEntities(List<LevelChunk> chunks) {
        List<Snapshot.BlockEntity> blockEntities = new ArrayList<>();
        Set<BlockPos> done = new HashSet<>();
        for (TickingBlockEntity ticker : level.blockEntityTickers) {
            if (ticker.isRemoved() || !box.isInside(ticker.getPos())) continue;
            BlockEntity blockEntity = level.getChunkAt(ticker.getPos()).getBlockEntities().get(ticker.getPos());
            if (blockEntity != null && isTransferred(blockEntity) && done.add(blockEntity.getBlockPos())) {
                blockEntities.add(blockEntity(blockEntity));
            }
        }
        for (LevelChunk chunk : chunks) {
            for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                if (!box.isInside(blockEntity.getBlockPos()) || !isTransferred(blockEntity)) continue;
                if (done.add(blockEntity.getBlockPos())) blockEntities.add(blockEntity(blockEntity));
            }
        }
        return blockEntities;
    }

    private Snapshot.BlockEntity blockEntity(BlockEntity blockEntity) {
        BlockPos pos = blockEntity.getBlockPos().immutable();
        if (blockEntity instanceof PistonMovingBlockEntity piston) {
            // The fields, not the NBT: saveAdditional writes progressO as the progress
            return new Snapshot.MovingPiston(pos, state(piston.getMovedState()), piston.getDirection().get3DDataValue(),
                    piston.isExtending(), piston.isSourcePiston(), piston.progress, piston.progressO, piston.lastTicked);
        }
        return switch (blockEntity) {
            case ComparatorBlockEntity comparator -> new Snapshot.Comparator(pos, comparator.getOutputSignal());
            case LecternBlockEntity lectern -> new Snapshot.Lectern(pos, item(lectern.getBook()), lectern.getPage());
            case AbstractFurnaceBlockEntity furnace -> {
                List<Snapshot.RecipeUse> recipesUsed = new ArrayList<>(furnace.recipesUsed.size());
                for (Reference2IntMap.Entry<ResourceKey<Recipe<?>>> entry : furnace.recipesUsed.reference2IntEntrySet()) {
                    recipesUsed.add(new Snapshot.RecipeUse(entry.getKey().identifier().toString(), entry.getIntValue()));
                }
                yield new Snapshot.Furnace(pos, slots(furnace), furnace.cookingTimer, furnace.cookingTotalTime,
                        furnace.litTimeRemaining, furnace.litTotalTime, recipesUsed);
            }
            case BrewingStandBlockEntity brewingStand -> new Snapshot.BrewingStand(pos, slots(brewingStand), brewingStand.brewTime, brewingStand.fuel);
            case JukeboxBlockEntity jukebox -> new Snapshot.Jukebox(pos, item(jukebox.getTheItem()),
                    jukebox.getSongPlayer().isPlaying() ? jukebox.getSongPlayer().getTicksSinceSongStarted() : null);
            case DecoratedPotBlockEntity pot -> new Snapshot.DecoratedPot(pos, item(pot.item));
            case ChiseledBookShelfBlockEntity bookshelf -> new Snapshot.ChiseledBookshelf(pos, slots(bookshelf), bookshelf.getLastInteractedSlot());
            case CrafterBlockEntity crafter -> {
                List<Integer> disabled = new ArrayList<>();
                for (int slot = 0; slot < crafter.getContainerSize(); slot++) {
                    if (crafter.isSlotDisabled(slot)) disabled.add(slot);
                }
                yield new Snapshot.Crafter(pos, slots(crafter), crafter.craftingTicksRemaining, disabled, crafter.isTriggered());
            }
            case CommandBlockEntity command -> new Snapshot.CommandBlock(pos, command.getCommandBlock().getSuccessCount(),
                    command.isPowered(), command.isAutomatic(), command.wasConditionMet());
            case SculkSensorBlockEntity sensor -> sculk(pos, sensor.getVibrationData(), sensor.getLastVibrationFrequency(), sensor.rangeOverride, 0);
            case SculkShriekerBlockEntity shrieker -> sculk(pos, shrieker.getVibrationData(), 0, null, shrieker.warningLevel);
            case HopperBlockEntity hopper -> new Snapshot.Container(pos, slots(hopper), hopper.cooldownTime, hopper.tickedGameTime);
            default -> new Snapshot.Container(pos, slots((Container) blockEntity), -1, 0);
        };
    }

    private Snapshot.Sculk sculk(BlockPos pos, VibrationSystem.Data data, int lastVibrationFrequency, Integer rangeOverride, int warningLevel) {
        VibrationInfo current = data.getCurrentVibration();
        Optional<VibrationSelector.VibrationEvent> candidate = data.getSelectionStrategy().currentVibrationData;
        return new Snapshot.Sculk(pos, lastVibrationFrequency, rangeOverride, warningLevel, current == null ? null : vibration(current),
                data.getTravelTimeInTicks(), candidate.map(c -> vibration(c.event())).orElse(null), candidate.map(VibrationSelector.VibrationEvent::tick).orElse(0L));
    }

    // The source as the receiving sensor will see it: an entity that is gone by then reads as none
    private Snapshot.Vibration vibration(VibrationInfo info) {
        String event = BuiltInRegistries.GAME_EVENT.getKey(info.gameEvent().value()).toString();
        Entity source = info.getEntity(level).orElse(null);
        return switch (source) {
            case null -> new Snapshot.Vibration(event, info.distance(), info.pos(), Snapshot.SOURCE_NONE, 0, false);
            case Player ignored -> new Snapshot.Vibration(event, info.distance(), info.pos(), Snapshot.SOURCE_PLAYER, 0, false);
            default -> new Snapshot.Vibration(event, info.distance(), info.pos(), Snapshot.SOURCE_ENTITY, source.getId(), source.dampensVibrations());
        };
    }

    private List<Snapshot.Item> slots(Container container) {
        List<Snapshot.Item> slots = new ArrayList<>(container.getContainerSize());
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            slots.add(item(container.getItem(slot)));
        }
        return slots;
    }

    private Snapshot.Item item(ItemStack stack) {
        if (stack.isEmpty()) return Snapshot.Item.EMPTY;
        return new Snapshot.Item(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount(), components.encode(stack.getComponentsPatch()));
    }

    private <T> void addTicks(List<Snapshot.Tick> ticks, LevelChunkTicks<T> container, Function<T, String> id) {
        container.getAll().forEach(tick -> {
            if (box.isInside(tick.pos())) ticks.add(tick(tick, id));
        });
    }

    private static <T> Snapshot.Tick tick(ScheduledTick<T> tick, Function<T, String> id) {
        return new Snapshot.Tick(tick.pos(), id.apply(tick.type()), tick.triggerTick(), tick.priority().getValue(), tick.subTickOrder());
    }

    private Snapshot.Entity entity(Entity entity) {
        int flags = 0;
        if (entity.onGround()) flags |= Snapshot.ON_GROUND;
        if (entity.horizontalCollision) flags |= Snapshot.HORIZONTAL_COLLISION;
        if (entity.verticalCollision) flags |= Snapshot.VERTICAL_COLLISION;
        if (entity.verticalCollisionBelow) flags |= Snapshot.VERTICAL_COLLISION_BELOW;
        if (entity.onGroundNoBlocks) flags |= Snapshot.ON_GROUND_NO_BLOCKS;
        if (entity.noPhysics) flags |= Snapshot.NO_PHYSICS;
        if (entity.firstTick) flags |= Snapshot.FIRST_TICK;
        if (entity.wasTouchingWater) flags |= Snapshot.WAS_TOUCHING_WATER;

        List<Snapshot.Movement> movements = new ArrayList<>(entity.movementThisTick.size());
        for (Entity.Movement movement : entity.movementThisTick) {
            movements.add(new Snapshot.Movement(movement.from(), movement.to(), movement.axisDependentOriginalMovement().isPresent()));
        }

        AABB bb = entity.getBoundingBox();
        double[] pistonDeltas = entity.pistonDeltas;
        // Paper 26.3 has no preserveMotion any more, it always keeps the motion
        return new Snapshot.Entity(entity.getId(), entity.position(), new Vec3(entity.xo, entity.yo, entity.zo),
                entity.getDeltaMovement(), bb.minX, bb.minY, bb.minZ, bb.maxX, bb.maxY, bb.maxZ, entity.fallDistance,
                entity.getFluidHeight(FluidTags.WATER), entity.getFluidHeight(FluidTags.LAVA),
                entity.tickCount, entity.getRemainingFireTicks(), flags, entity.isTemporarilyActive, true,
                entity.mainSupportingBlockPos.map(BlockPos::immutable).orElse(null), entity.activatedTick,
                entity.activatedImmunityTick, movements, entity.stuckSpeedMultiplier,
                new Vec3(pistonDeltas[0], pistonDeltas[1], pistonDeltas[2]), entity.pistonDeltasGameTime, kind(entity));
    }

    private static int pickup(AbstractArrow.Pickup pickup) {
        return switch (pickup) {
            case DISALLOWED -> Snapshot.PICKUP_DISALLOWED;
            case ALLOWED -> Snapshot.PICKUP_ALLOWED;
            case CREATIVE_ONLY -> Snapshot.PICKUP_CREATIVE_ONLY;
        };
    }

    private Snapshot.EntityKind kind(Entity entity) {
        return switch (entity) {
            case ItemEntity item -> new Snapshot.ItemEntity(item(item.getItem()), item.age, item.pickupDelay, item.health, item.despawnRate);
            case FallingBlockEntity fallingBlock -> new Snapshot.FallingBlock(state(fallingBlock.getBlockState()), fallingBlock.time,
                    fallingBlock.dropItem, fallingBlock.cancelDrop, fallingBlock.hurtEntities, fallingBlock.fallDamagePerDistance,
                    fallingBlock.fallDamageMax, fallingBlock.getStartPos());
            case PrimedTnt tnt -> new Snapshot.PrimedTnt(tnt.getFuse(), tnt.explosionPower);
            case SmallFireball fireball -> new Snapshot.SmallFireball(fireball.accelerationPower, fireball.hasBeenShot);
            case AbstractArrow arrow -> new Snapshot.Arrow(arrow instanceof SpectralArrow, arrow.isInGround(), arrow.inGroundTime,
                    arrow.life, arrow.shakeTime, arrow.lastState == null ? -1 : state(arrow.lastState), pickup(arrow.pickup),
                    item(arrow.getPickupItemStackOrigin()), arrow.hasBeenShot);
            case ThrowableItemProjectile thrown -> new Snapshot.Thrown(thrown instanceof ThrownEgg, item(thrown.getItem()), thrown.hasBeenShot);
            case WindCharge windCharge -> new Snapshot.WindCharge(windCharge.accelerationPower, windCharge.noDeflectTicks, windCharge.hasBeenShot);
            default -> throw new IllegalArgumentException("Not a simulated entity: " + entity);
        };
    }
}
