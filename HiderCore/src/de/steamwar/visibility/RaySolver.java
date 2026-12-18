/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2025 SteamWar.de-Serverteam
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

import de.steamwar.hullhider.HullRegion;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;

/**
 * 26-direction ray flood solver (axis rays branch into diagonals; diagonal rays continue straight).
 * Always solves the whole region (ignores {@code targets}).
 */
public final class RaySolver implements VisibilitySolver {

    private static final IntVector[] NO_BRANCHES = new IntVector[0];
    private static final IntConsumer IGNORE = index -> {
    };

    private final HullRegion region;
    private final boolean groundVisible;
    private final IntVector[] directions;

    private byte[] fullFaces = new byte[0]; // The faces of each block that are fully covered, see Faces
    private final BitSet visibility;
    private final HashMap<IntVector, BitSet> visibilityDirections = new HashMap<>(); // The blocks the rays of each direction got inside
    private final HashMap<IntVector, IntVector[]> branches = new HashMap<>(); // The diagonal directions a ray along a single axis branches into
    private final StepBeside[] stepsBeside; // The steps that can lead into or past a block, see uncoverBeside()

    /**
     * @param groundVisible whether the bottom layer of the region is uncovered (if the region does not reach the ground)
     */
    public RaySolver(HullRegion region, boolean groundVisible) {
        this.region = region;
        this.groundVisible = groundVisible;
        this.visibility = new BitSet(region.volume());

        directions = IntStream.range(0, 27)
                .mapToObj(v -> new IntVector(v % 3 - 1, (v / 3) % 3 - 1, v / 9 - 1))
                .toArray(IntVector[]::new);

        for (IntVector direction : directions) {
            visibilityDirections.put(direction, new BitSet(region.volume()));
            branches.put(direction, direction.sqLength() == 1
                    ? Arrays.stream(directions).filter(v -> v.sqLength() >= 2 && dot(v, direction) == 1).toArray(IntVector[]::new)
                    : NO_BRANCHES);
        }
        stepsBeside = computeStepsBeside();
    }

    @Override
    public void solve(OcclusionGrid grid, BitSet targets) {
        fullFaces = grid.raw();
        visibility.clear();
        for (BitSet directionalVisibility : visibilityDirections.values()) {
            directionalVisibility.clear();
        }

        forEachBorder((root, direction) -> startRay(IGNORE, root, direction));
    }

    @Override
    public void update(OcclusionGrid grid, int[] opened, IntConsumer newlyVisible) {
        fullFaces = grid.raw();
        for (int id : opened) {
            IntVector root = new IntVector(region.indexX(id), region.indexY(id), region.indexZ(id));

            // Rays inside the block that could not leave it
            for (Map.Entry<IntVector, BitSet> directionalVisibility : visibilityDirections.entrySet()) {
                if (directionalVisibility.getValue().get(id)) {
                    directionalVisibility.getValue().clear(id);
                    uncoverBlocks(newlyVisible, root, directionalVisibility.getKey());
                }
            }
            // Rays that could not get into the block or past it
            uncoverBeside(newlyVisible, root);
            forEachBorderStart(root, direction -> startRay(newlyVisible, root, direction));
        }
    }

    @Override
    public boolean isVisible(int index) {
        return visibility.get(index);
    }

    @Override
    public int visibleCount() {
        return visibility.cardinality();
    }

    /**
     * Continues the rays inside the blocks in front of the block, or of which a diagonal ray moves past the block.
     */
    private void uncoverBeside(IntConsumer uncovered, IntVector root) {
        for (StepBeside step : stepsBeside) {
            int x = root.x - step.part.x;
            int y = root.y - step.part.y;
            int z = root.z - step.part.z;
            if (!region.contains(x, y, z)) continue;

            int id = region.toIndex(x, y, z);
            for (BitSet ray : step.rays) {
                if (ray.get(id)) {
                    uncoverNext(uncovered, new IntVector(x, y, z), step.direction, step.directionalVisibility, step.branchDirections);
                    break;
                }
            }
        }
    }

    /**
     * The block lies in front of or beside the start of a step if it is the start moved along some or all axes of the direction.
     * The rays of the direction and the rays along a single axis branching into it take the step.
     */
    private StepBeside[] computeStepsBeside() {
        List<StepBeside> steps = new ArrayList<>();
        for (IntVector direction : directions) {
            if (direction.sqLength() == 0) continue;

            BitSet[] rays = Arrays.stream(directions)
                    .filter(ray -> ray.equals(direction) || ray.sqLength() == 1 && direction.sqLength() > 1 && dot(ray, direction) == 1)
                    .map(visibilityDirections::get)
                    .toArray(BitSet[]::new);
            for (IntVector part : directions) {
                if (part.sqLength() > 0 && isPartOf(part, direction)) {
                    steps.add(new StepBeside(direction, part, visibilityDirections.get(direction), branches.get(direction), rays));
                }
            }
        }
        return steps.toArray(new StepBeside[0]);
    }

    private record StepBeside(IntVector direction, IntVector part, BitSet directionalVisibility, IntVector[] branchDirections, BitSet[] rays) {
    }

    private static boolean isPartOf(IntVector part, IntVector direction) {
        return (part.x == 0 || part.x == direction.x)
                && (part.y == 0 || part.y == direction.y)
                && (part.z == 0 || part.z == direction.z);
    }

    private static int dot(IntVector a, IntVector b) {
        return a.x * b.x + a.y * b.y + a.z * b.z;
    }

    // The rays forEachBorder starts at the block
    private void forEachBorderStart(IntVector block, Consumer<IntVector> f) {
        if (groundVisible && block.y == region.getMinY()) f.accept(new IntVector(0, 1, 0));
        if (block.y == region.getMaxY() - 1) f.accept(new IntVector(0, -1, 0));
        if (block.z == region.getMinZ()) f.accept(new IntVector(0, 0, 1));
        if (block.z == region.getMaxZ() - 1) f.accept(new IntVector(0, 0, -1));
        if (block.x == region.getMinX()) f.accept(new IntVector(1, 0, 0));
        if (block.x == region.getMaxX() - 1) f.accept(new IntVector(-1, 0, 0));
    }

    private void forEachBorder(BiConsumer<IntVector, IntVector> f) {
        for (int x = region.getMinX(); x < region.getMaxX(); x++) {
            for (int z = region.getMinZ(); z < region.getMaxZ(); z++) {
                if (groundVisible) {
                    f.accept(new IntVector(x, region.getMinY(), z), new IntVector(0, 1, 0));
                }
                f.accept(new IntVector(x, region.getMaxY() - 1, z), new IntVector(0, -1, 0));
            }
        }

        for (int x = region.getMinX(); x < region.getMaxX(); x++) {
            for (int y = region.getMinY(); y < region.getMaxY(); y++) {
                f.accept(new IntVector(x, y, region.getMinZ()), new IntVector(0, 0, 1));
                f.accept(new IntVector(x, y, region.getMaxZ() - 1), new IntVector(0, 0, -1));
            }
        }

        for (int z = region.getMinZ(); z < region.getMaxZ(); z++) {
            for (int y = region.getMinY(); y < region.getMaxY(); y++) {
                f.accept(new IntVector(region.getMinX(), y, z), new IntVector(1, 0, 0));
                f.accept(new IntVector(region.getMaxX() - 1, y, z), new IntVector(-1, 0, 0));
            }
        }
    }

    /**
     * Starts a ray at the border of the region, coming from outside.
     */
    private void startRay(IntConsumer uncovered, IntVector block, IntVector direction) {
        if (faceFull(block.x, block.y, block.z, -direction.x, -direction.y, -direction.z)) {
            reveal(uncovered, block.toId(region));
        } else {
            uncoverBlocks(uncovered, block, direction);
        }
    }

    private void uncoverBlocks(IntConsumer uncovered, IntVector block, IntVector direction) {
        uncoverBlocks(uncovered, block, direction, visibilityDirections.get(direction), branches.get(direction));
    }

    /**
     * Continues a ray that got inside the block.
     */
    private void uncoverBlocks(IntConsumer uncovered, IntVector block, IntVector direction, BitSet directionalVisibility, IntVector[] branchDirections) {
        if (block.notInRegion(region)) return;

        int id = block.toId(region);
        if (directionalVisibility.get(id)) return;
        directionalVisibility.set(id);
        reveal(uncovered, id);

        uncoverNext(uncovered, block, direction, directionalVisibility, branchDirections);
        for (IntVector branchDirection : branchDirections) {
            uncoverNext(uncovered, block, branchDirection, visibilityDirections.get(branchDirection), NO_BRANCHES);
        }
    }

    private void uncoverNext(IntConsumer uncovered, IntVector block, IntVector direction, BitSet directionalVisibility, IntVector[] branchDirections) {
        int x = block.x + direction.x;
        int y = block.y + direction.y;
        int z = block.z + direction.z;
        // The cheap checks first: most blocks were already reached from this direction
        if (!region.contains(x, y, z) || directionalVisibility.get(region.toIndex(x, y, z))) return;

        if (canMove(block.x, block.y, block.z, direction.x, direction.y, direction.z, true)) {
            uncoverBlocks(uncovered, new IntVector(x, y, z), direction, directionalVisibility, branchDirections);
            return;
        }

        // The ray might still reach the face of the next block, mostly it is visible already
        int id = region.toIndex(x, y, z);
        if (!visibility.get(id) && canMove(block.x, block.y, block.z, direction.x, direction.y, direction.z, false)) {
            reveal(uncovered, id);
        }
    }

    private void reveal(IntConsumer uncovered, int id) {
        if (!visibility.get(id)) {
            visibility.set(id);
            uncovered.accept(id);
        }
    }

    /**
     * A ray moves along the single axes of its direction one after another, in any order that does not pass a full face.
     * So a diagonal ray does not pass between blocks that only touch at an edge or corner.
     *
     * @param enter whether the ray has to get inside the target block, otherwise reaching its face suffices
     */
    private boolean canMove(int x, int y, int z, int dx, int dy, int dz, boolean enter) {
        if (dx == 0 && dy == 0 && dz == 0) return true;

        // The blocks in between have to be entered
        return (dx != 0 && canCross(x, y, z, dx, 0, 0, enter || dy != 0 || dz != 0) && canMove(x + dx, y, z, 0, dy, dz, enter))
                || (dy != 0 && canCross(x, y, z, 0, dy, 0, enter || dx != 0 || dz != 0) && canMove(x, y + dy, z, dx, 0, dz, enter))
                || (dz != 0 && canCross(x, y, z, 0, 0, dz, enter || dx != 0 || dy != 0) && canMove(x, y, z + dz, dx, dy, 0, enter));
    }

    /**
     * @return whether a ray inside the block can leave it to the neighbouring block in the single-axis direction (and enter it)
     */
    private boolean canCross(int x, int y, int z, int dx, int dy, int dz, boolean enter) {
        return !faceFull(x, y, z, dx, dy, dz) && (!enter || !faceFull(x + dx, y + dy, z + dz, -dx, -dy, -dz));
    }

    private boolean faceFull(int x, int y, int z, int dx, int dy, int dz) {
        return (fullFaces[region.toIndex(x, y, z)] & Faces.face(dx, dy, dz)) != 0;
    }

    private record IntVector(int x, int y, int z) {

        boolean notInRegion(HullRegion region) {
            return !region.contains(x, y, z);
        }

        int toId(HullRegion region) {
            return region.toIndex(x, y, z);
        }

        int sqLength() {
            return x * x + y * y + z * z;
        }

        @Override
        public int hashCode() {
            return y << 24 ^ x << 12 ^ z;
        }
    }
}
