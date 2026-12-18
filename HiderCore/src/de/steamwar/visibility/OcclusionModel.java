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

package de.steamwar.visibility;

import de.steamwar.techhider.ObfuscationConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Arrays;

/**
 * Maps block states to occluding {@link Faces} masks (per-instance cache, not thread-safe).
 */
public final class OcclusionModel {

    private static final byte UNKNOWN = -1;

    private final ObfuscationConfig obfuscation;
    private byte[] facesByState;

    public OcclusionModel(ObfuscationConfig obfuscation) {
        this.obfuscation = obfuscation;
    }

    public int faces(BlockState state) {
        if (facesByState == null) {
            facesByState = new byte[Block.BLOCK_STATE_REGISTRY.size()];
            Arrays.fill(facesByState, UNKNOWN);
        }

        int id = Block.getId(state);
        if (facesByState[id] == UNKNOWN) {
            facesByState[id] = (byte) computeFaces(state);
        }
        return facesByState[id];
    }

    // The faces that hide what is behind them, mostly as the client culls them
    private int computeFaces(BlockState state) {
        // Hidden blocks are replaced by an occluding block, the same decision as the techhider's
        if (obfuscation.hidesBlock(state.getBlock()) || obfuscation.hidesBlockState(state)) return Faces.ALL;
        // Opaque to the eye, although the client does not cull the faces behind it
        if (state.is(Blocks.POWDER_SNOW)) return Faces.ALL;

        VoxelShape shape;
        if (state.canOcclude()) {
            shape = state.getOcclusionShape();
        } else if (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof TrapDoorBlock) {
            // Their panel covers a face, although the client does not cull the faces behind them
            shape = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } else {
            return Faces.NONE;
        }

        int faces = Faces.NONE;
        for (Direction direction : Direction.values()) {
            if (Block.isFaceFull(shape, direction)) {
                faces |= Faces.face(direction.getStepX(), direction.getStepY(), direction.getStepZ());
            }
        }
        return faces;
    }
}
