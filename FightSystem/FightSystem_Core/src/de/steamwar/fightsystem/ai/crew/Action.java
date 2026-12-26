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

package de.steamwar.fightsystem.ai.crew;

import de.steamwar.fightsystem.ai.nav.Cell;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.inventory.ItemStack;

import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * One of the few things a bot can do.
 *
 * @param state only present for {@link Kind#CHANGE} and {@link Kind#REQUIRE}, for example {@code delay=3}, and for {@link Kind#REPAIR} the whole block
 * @param until when to stop repeating it, null to do it once
 */
public record Action(Kind kind, Cell cell, String state, Until until) {

    /**
     * Another block which has to get into a state.
     *
     * @param delayTicks time it needs to react
     */
    public record Until(Cell cell, String state, int delayTicks) {
    }

    public enum Outcome {
        /** The bot changed something */
        DONE,
        /** Everything was already as wanted */
        UNNECESSARY,
        FAILED
    }

    /**
     * Those which can be part of a recipe are named like their command.
     */
    public enum Kind {
        PLACE_TNT {
            @Override
            Outcome run(CrewAI bot, Block block, String state) {
                if (block.getType() == Material.TNT) return Outcome.UNNECESSARY;
                if (bot.getTnt() == 0) return Outcome.FAILED;
                return place(bot, block, () -> {
                    bot.addTnt(-1);
                    return Material.TNT.createBlockData();
                });
            }
        },
        /** Any building block of the kit */
        PLACE_BLOCK {
            @Override
            Outcome run(CrewAI bot, Block block, String state) {
                if (BlockSupply.isBuildingBlock(block.getType())) return Outcome.UNNECESSARY;
                if (bot.getBlocks().amount() == 0) return Outcome.FAILED;
                return place(bot, block, () -> bot.getBlocks().use().createBlockData());
            }
        },
        /** Put back a destroyed block */
        REPAIR {
            @Override
            Outcome run(CrewAI bot, Block block, String state) {
                if (!block.isReplaceable()) return Outcome.UNNECESSARY;

                BlockData data = Bukkit.createBlockData(state);
                if (!BlockHands.canRepair(block, data, bot.getBlocks())) return Outcome.FAILED;
                return place(bot, block, () -> bot.getBlocks().use(data));
            }
        },
        /** Break the block, which drops as usual */
        PLACE_AIR {
            @Override
            Outcome run(CrewAI bot, Block block, String state) {
                if (block.getType().isAir() || block.isLiquid()) return Outcome.UNNECESSARY;
                if (!bot.mayBuild(block)) return Outcome.FAILED;

                ItemStack tool = BlockHands.fastestTool(block, bot.getItems());
                int ticks = BlockHands.breakTicks(block, tool);
                if (ticks < 0) return Outcome.FAILED;

                bot.swing();
                if (bot.countAttempt() == 0) {
                    bot.pause(ticks);
                    return null;
                }
                block.breakNaturally(tool);
                return Outcome.DONE;
            }
        },
        /** Take TNT out of a cannon, other blocks are left alone */
        UNLOAD {
            @Override
            Outcome run(CrewAI bot, Block block, String state) {
                if (block.getType() != Material.TNT) return Outcome.UNNECESSARY;

                bot.swing();
                block.setType(Material.AIR);
                bot.addTnt(1);
                return Outcome.DONE;
            }
        },
        /** Look whether the block has the state */
        REQUIRE {
            @Override
            Outcome run(CrewAI bot, Block block, String state) {
                return BlockHands.fulfills(block, state) ? Outcome.UNNECESSARY : Outcome.FAILED;
            }
        },
        /** Look whether a trigger is still there */
        INSPECT {
            @Override
            Outcome run(CrewAI bot, Block block, String state) {
                return block.isReplaceable() ? Outcome.FAILED : Outcome.UNNECESSARY;
            }
        },
        /** Look for TNT which should be gone by now, there is nothing to do if it is */
        CHECK {
            @Override
            Outcome run(CrewAI bot, Block block, String state) {
                return block.getType() == Material.TNT ? Outcome.DONE : Outcome.UNNECESSARY;
            }
        },
        /** Click once, or step on it if it is a pressure plate */
        TRIGGER {
            @Override
            Outcome run(CrewAI bot, Block block, String state) {
                if (!BlockHands.click(block)) return Outcome.FAILED;

                bot.swing();
                return Outcome.DONE;
            }
        },
        /** Click until the block has the wanted state */
        CHANGE {
            @Override
            Outcome run(CrewAI bot, Block block, String state) {
                int clicks = bot.countAttempt();
                if (BlockHands.matches(block, state)) return clicks == 0 ? Outcome.UNNECESSARY : Outcome.DONE;
                if (clicks >= MAX_CLICKS || !BlockHands.adjust(block, state)) return Outcome.FAILED;

                bot.swing();
                return BlockHands.matches(block, state) ? Outcome.DONE : null;
            }
        },
        /** Fill up the own TNT from a container */
        TAKE_TNT {
            @Override
            Outcome run(CrewAI bot, Block block, String state) {
                int stacks = bot.countAttempt();
                int taken = BlockHands.takeTnt(block, bot.missingTnt());
                if (taken == 0) return stacks == 0 ? Outcome.FAILED : Outcome.DONE;

                bot.addTnt(taken);
                return null;
            }
        },
        WALK,
        /** Only go where the block can be reached */
        APPROACH,
        /** Get away from the cannons, where to does not matter */
        STEP_ASIDE,
        /** Get out of reach of ignited TNT, or behind something */
        FLEE,
        /** Get out of a pit with the help of TNT, back to the trigger above */
        ESCAPE;

        private static final int MAX_CLICKS = 32;

        /**
         * Called as soon as the bot is where it has to be, and touches the block or sees it if that is enough.
         *
         * @return null if it is not finished yet and has to be called again
         */
        Outcome run(CrewAI bot, Block block, String state) {
            return Outcome.DONE;
        }

        private static Outcome place(CrewAI bot, Block block, Supplier<BlockData> supply) {
            if (!bot.mayBuild(block) || !block.isReplaceable() || !BlockHands.isHeld(block, neighbour -> true)) return Outcome.FAILED;
            if (bot.isObstructed(block)) return null;

            bot.swing();
            block.setBlockData(supply.get());
            return Outcome.DONE;
        }
    }

    public Action(Kind kind, Cell cell) {
        this(kind, cell, null);
    }

    public Action(Kind kind, Cell cell, String state) {
        this(kind, cell, state, null);
    }

    /**
     * @return whether it is enough to see the block
     */
    public boolean isLook() {
        return kind == Kind.REQUIRE || kind == Kind.INSPECT || kind == Kind.CHECK;
    }

    /**
     * @return whether it brings the machine into a certain state, without firing anything
     */
    public boolean isSetting() {
        return kind == Kind.CHANGE || until != null;
    }

    /**
     * @return whether the bot has to touch the block for it, everything else is only about getting somewhere
     */
    public boolean isTouching() {
        return kind.compareTo(Kind.WALK) < 0 && !isLook();
    }

    /**
     * @return whether the block may be in the way of others afterwards
     */
    public boolean isPlacing() {
        return kind == Kind.PLACE_TNT || kind == Kind.PLACE_BLOCK;
    }

    public Action map(UnaryOperator<Cell> mapper) {
        return new Action(kind, mapper.apply(cell), state, until == null ? null : new Until(mapper.apply(until.cell), until.state, until.delayTicks));
    }

    /**
     * @return all blocks which matter for it
     */
    public Stream<Cell> cells() {
        return until == null ? Stream.of(cell) : Stream.of(cell, until.cell);
    }

    /**
     * @return null if it is not finished yet and has to be called again
     */
    Outcome run(CrewAI bot) {
        Block block = BlockHands.block(cell);
        if (until == null) return kind.run(bot, block, state);

        int repeated = bot.countAttempt();
        if (BlockHands.fulfills(BlockHands.block(until.cell), until.state)) return repeated == 0 ? Outcome.UNNECESSARY : Outcome.DONE;
        if (repeated >= Kind.MAX_CLICKS || kind.run(bot, block, state) == Outcome.FAILED) return Outcome.FAILED;

        bot.pause(until.delayTicks);
        return null;
    }
}
